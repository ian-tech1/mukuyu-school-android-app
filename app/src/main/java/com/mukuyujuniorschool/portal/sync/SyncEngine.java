package com.mukuyujuniorschool.portal.sync;

import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.SyncStateEntity;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Sync engine orchestration (design section 7): resumable bootstrap with
 * manifest/page hash verification, mandatory delta pull from the
 * bootstrap snapshot sequence before completion, delta pull loop,
 * outbox push (only when flag + server capability allow), and checkpoint
 * acknowledgement after durable apply. The durable cursor advances only
 * after a page transaction commits; interrupted work resumes from the
 * persisted cursor, and no state requires clear-data.
 *
 * Flag-gated: with the engine flag off every entry point is a no-op.
 * The engine never marks bootstrap complete or last-sync on assertion:
 * only after the final bootstrap page, the reconciling delta and a
 * server checkpoint acknowledgement.
 *
 * <p>Bootstrap completion is validated, never trusted: a page that
 * claims {@code complete} while the per-entity received counts are
 * still short of the manifest keeps paging while the server offers a
 * cursor, and fails as an integrity error naming applied/expected
 * when it does not. Genuine completion is recorded as the manifest's
 * explicit {@code pagesComplete} flag (committed synchronously)
 * before the sync state clears its cursor, and checkpoint completion
 * requires that flag plus satisfied counts - never mere cursor
 * nullness. Transient page failures (network, 5xx, 429) retry with
 * backoff inside the run so a brief connection blip does not abort a
 * long download; the persisted cursor always resumes where the last
 * committed page left off, including partial downloads left by older
 * builds.
 */
public final class SyncEngine {
    public interface ProgressListener {
        void onProgress(String stage, int appliedRows, int expectedRows);
    }

    /**
     * Persists a server-rotated device token (pull directive
     * {@code rotate_token}). The engine calls {@code /auth/refresh}
     * itself and hands the replacement here to be wrapped and stored
     * against this account's enrolment before the new token is used
     * for push/checkpoint. Throwing means the replacement could not
     * be stored: the run then reports auth-required instead of
     * silently continuing on a token the server may have retired.
     */
    public interface TokenRotator {
        void onTokenRotated(String newDeviceToken,
                            String tokenExpiresAt,
                            String deviceId) throws Exception;
    }

    public static final class SyncOutcome {
        public boolean ran;
        public boolean bootstrapCompletedNow;
        public int bootstrapRowsApplied;
        public int pullChangesApplied;
        public int conflictsRecorded;
        public int skippedUnmapped;
        public OutboxProcessor.PushOutcome push;
        public String errorCode;
        public String errorMessage;
        public String requestId;
        public boolean authRequired;
        public boolean needsRebootstrap;
        public boolean upgradeRequired;
        public boolean transientFailure;
        /**
         * An authenticated bootstrap/pull/checkpoint request succeeded
         * this run, even if queued work remains outstanding. Session
         * renewal keys off this, not errorCode == null: push being
         * unavailable must not lapse offline authorisation while
         * pull/checkpoint authenticate every run.
         */
        public boolean serverContactConfirmed;
        /** Clean stale rows tombstoned by the re-bootstrap sweep. */
        public int sweptStaleRows;
        public boolean directivesRotateToken;
        public boolean directivesCapabilitiesChanged;
        /** True once a rotate_token directive was honoured and the
         *  replacement token persisted via the TokenRotator. */
        public boolean tokenRotated;
    }

    private static final int BOOTSTRAP_PAGE_SIZE = 500;
    private static final int PULL_PAGE_SIZE = 500;
    private static final int MAX_PAGES_PER_RUN = 200;
    /** Retries per page for transient failures before giving up the run. */
    static final int MAX_PAGE_RETRIES = 4;
    private static final long PAGE_RETRY_BASE_MS = 500L;
    private static final long PAGE_RETRY_MAX_MS = 30000L;
    private static final long RETRY_AFTER_CAP_MS = 120000L;

    /** Sleep seam so tests record backoff instead of waiting. */
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final MukuyuNativeDatabase db;
    private final String accountId;
    private final String schoolId;
    private final NativeSyncFlags flags;
    private final NativeSyncClient client;
    private final SyncManifestStore manifestStore;
    private ProgressListener progressListener;
    private TokenRotator tokenRotator;
    private Sleeper sleeper = new Sleeper() {
        @Override public void sleep(long millis) throws InterruptedException {
            Thread.sleep(millis);
        }
    };

    public SyncEngine(MukuyuNativeDatabase db, String accountId, String schoolId,
                      NativeSyncFlags flags, NativeSyncClient client,
                      SyncManifestStore manifestStore) {
        this.db = db;
        this.accountId = accountId;
        this.schoolId = schoolId == null ? "" : schoolId;
        this.flags = flags;
        this.client = client;
        this.manifestStore = manifestStore;
    }

    public void setProgressListener(ProgressListener listener) {
        this.progressListener = listener;
    }

    public void setTokenRotator(TokenRotator rotator) {
        this.tokenRotator = rotator;
    }

    void setSleeper(Sleeper sleeper) {
        if (sleeper != null) this.sleeper = sleeper;
    }

    public SyncStatus status(boolean enrolled) {
        return SyncStatus.read(db, accountId, flags.engineEnabled(), enrolled);
    }

    /**
     * One full sync pass. Blocking; call from WorkManager or a background
     * executor, never the main thread.
     */
    private static final Object SYNC_LOCK = new Object();

    public SyncOutcome syncNow(String deviceToken) {
        synchronized (SYNC_LOCK) {
            return syncNowLocked(deviceToken);
        }
    }

    private SyncOutcome syncNowLocked(String deviceToken) {
        SyncOutcome outcome = new SyncOutcome();
        if (!flags.engineEnabled()) return outcome;
        if (deviceToken == null || deviceToken.isEmpty()) {
            outcome.authRequired = true;
            outcome.errorCode = "DEVICE_TOKEN_INVALID";
            outcome.errorMessage =
                    "This device is not enrolled. Sign in online; offline work is kept.";
            return outcome;
        }
        outcome.ran = true;
        SyncStateEntity state = loadOrCreateState();
        state.lastAttemptAt = SyncTime.nowIso();
        saveState(state);
        try {
            NativeSyncClient.Capabilities capabilities = client.capabilities();
            if (capabilities.protocolMinSupported > SyncEntityRegistry.PROTOCOL_VERSION) {
                throw upgradeRequired();
            }
            state = healInconsistentBootstrapState(state, capabilities.registryVersion);
            if (!state.bootstrapComplete) {
                bootstrap(deviceToken, state, outcome);
            }
            // A failing pull must never starve the outbox: queued
            // offline changes (marks, attendance) still push in this
            // run, then the pull failure is rethrown so the real
            // reason surfaces in SyncStatus instead of the change
            // waiting silently for days (Ian, 2026-12-21: 1 change
            // waiting since 20 Dec while online).
            Exception pullFailure = null;
            try {
                pullAll(deviceToken, state, outcome);
            } catch (NativeSyncClient.ApiException | IOException
                    | RowApplier.IntegrityException failure) {
                if (!loadOrCreateState().bootstrapComplete) throw failure;
                pullFailure = failure;
            }
            // Pull directives are instructions, not decoration: honour
            // them before push/checkpoint. rotate_token refreshes and
            // persists the replacement token; capabilities_changed
            // re-reads capabilities so push gating/protocol checks use
            // current server state, not the stale start-of-run copy.
            // A directive failure never stamps success (see below).
            String activeToken = deviceToken;
            Exception directiveFailure = null;
            try {
                DirectiveResult directed = honourDirectives(
                        activeToken, capabilities, outcome);
                activeToken = directed.token;
                capabilities = directed.capabilities;
            } catch (NativeSyncClient.ApiException | IOException failure) {
                directiveFailure = failure;
            }
            // A directive failure must not starve the outbox either:
            // push still attempts with the current token (the server
            // refuses safely if it is dead/withdrawn), and the
            // directive failure is thrown below before any checkpoint
            // or success stamp.
            if (flags.pushEnabled() && capabilities.featurePush) {
                OutboxProcessor processor = new OutboxProcessor(db, accountId, client);
                outcome.push = processor.pushDue(activeToken, parseEpoch(state),
                        state.dataScopeVersion, System.currentTimeMillis());
                if (outcome.push.authRequired) {
                    outcome.authRequired = true;
                    outcome.errorCode = outcome.push.errorCode;
                    outcome.errorMessage = outcome.push.errorMessage;
                }
                if (outcome.push.needsRebootstrap) {
                    outcome.needsRebootstrap = true;
                    if (outcome.errorCode == null) {
                        outcome.errorCode = outcome.push.errorCode;
                        outcome.errorMessage = outcome.push.errorMessage;
                    }
                }
                if (outcome.push.upgradeRequired) {
                    outcome.upgradeRequired = true;
                    if (outcome.errorCode == null) {
                        outcome.errorCode = outcome.push.errorCode;
                        outcome.errorMessage = outcome.push.errorMessage;
                    }
                }
                if (outcome.push.moreDueWork) {
                    // Drain bound hit with due work left: transient,
                    // so WorkManager retries and no success stamp.
                    outcome.transientFailure = true;
                    if (outcome.errorCode == null) {
                        outcome.errorCode = outcome.push.errorCode;
                        outcome.errorMessage = outcome.push.errorMessage;
                    }
                }
                if (outcome.push.transientFailures > 0
                        || outcome.push.serverDeferred > 0) {
                    // A 429/5xx/network push failure is transient even
                    // though pull and checkpoint may succeed: it must
                    // drive WorkManager retry and must not be papered
                    // over by the success bookkeeping below.
                    outcome.transientFailure = true;
                    if (outcome.errorCode == null) {
                        outcome.errorCode = outcome.push.errorCode != null
                                ? outcome.push.errorCode : "PUSH_DEFERRED";
                        outcome.errorMessage = outcome.push.errorMessage != null
                                ? outcome.push.errorMessage
                                : "Some changes are waiting for the school system"
                                        + " to accept them; they will retry.";
                    }
                }
                if (pullFailure == null && !outcome.push.authRequired
                        && !outcome.push.needsRebootstrap
                        && !outcome.push.upgradeRequired
                        && outcome.push.applied + outcome.push.duplicates > 0) {
                    // Reconcile server versions/hashes after push.
                    pullAll(activeToken, state, outcome);
                    // Directives on the reconciling pull count too:
                    // rotate before checkpoint so the checkpoint (and
                    // every later run) uses the persisted replacement.
                    try {
                        DirectiveResult directed = honourDirectives(
                                activeToken, capabilities, outcome);
                        activeToken = directed.token;
                        capabilities = directed.capabilities;
                    } catch (NativeSyncClient.ApiException
                            | IOException failure) {
                        directiveFailure = failure;
                    }
                }
            }
            // Push-proved auth/rebootstrap/upgrade states outrank a
            // pull failure: rethrowing the pull error first overwrote
            // authRequired/needsRebootstrap in recordApiFailure (or
            // recorded NETWORK over a dead token), so the worker
            // timer-retried instead of surfacing re-login and the
            // bootstrap reset for a 409 never happened.
            if (outcome.needsRebootstrap || outcome.upgradeRequired) {
                // 409/426 push refusal: queued work is preserved;
                // reset bootstrap for 409 so the next run re-downloads,
                // persist the real error, and never checkpoint/stamp.
                if (outcome.needsRebootstrap) {
                    resetBootstrap(loadOrCreateState());
                }
                persistError(state, outcome.errorCode,
                        outcome.errorMessage);
                return outcome;
            }
            if (outcome.push != null && outcome.push.authRequired) {
                // Do not checkpoint (or clear the error) with a token
                // the push just proved invalid; queued work and the
                // auth-required state are preserved for re-login.
                persistError(state, outcome.errorCode, outcome.errorMessage);
                return outcome;
            }
            if (pullFailure instanceof NativeSyncClient.ApiException) {
                throw (NativeSyncClient.ApiException) pullFailure;
            }
            if (pullFailure instanceof IOException) {
                throw (IOException) pullFailure;
            }
            if (pullFailure instanceof RowApplier.IntegrityException) {
                throw (RowApplier.IntegrityException) pullFailure;
            }
            if (directiveFailure instanceof NativeSyncClient.ApiException) {
                throw (NativeSyncClient.ApiException) directiveFailure;
            }
            if (directiveFailure instanceof IOException) {
                throw (IOException) directiveFailure;
            }
            checkpoint(activeToken, state, outcome);
            int outstanding = outstandingWorkCount();
            if (outcome.transientFailure
                    || outstanding > 0
                    || (outcome.push != null && outcome.push.pushUnavailable)) {
                // Pull/checkpoint completed, but queued work did not
                // reach the server (pending/in-flight/failed/unknown/
                // conflicted/blocked still outstanding, push disabled
                // or unavailable, drain bound, backoff): record the
                // real reason and leave lastSuccessfulSyncAt at the
                // last fully confirmed sync instead of claiming this
                // run synced or clearing the recorded error.
                String code = outcome.errorCode;
                String message = outcome.errorMessage;
                if (code == null && outcome.push != null) {
                    code = outcome.push.errorCode;
                    message = outcome.push.errorMessage;
                }
                if (code == null && outstanding > 0) {
                    code = "WORK_OUTSTANDING";
                    message = outstanding + " change(s) are still "
                            + "waiting to sync on this phone.";
                    // Timer-retry only work that can progress by
                    // itself; conflicted/blocked need a decision.
                    outcome.transientFailure =
                            outstandingRetryableCount() > 0;
                }
                persistError(state, code, message);
                if (outcome.errorCode == null) {
                    outcome.errorCode = code;
                    outcome.errorMessage = message;
                }
                return outcome;
            }
            state = loadOrCreateState();
            state.lastSuccessfulSyncAt = SyncTime.nowIso();
            state.lastErrorCode = null;
            state.lastErrorMessage = null;
            saveState(state);
        } catch (NativeSyncClient.ApiException e) {
            recordApiFailure(state, e, outcome);
        } catch (IntegrityRuntime e) {
            // Page transaction already rolled back; cursor not advanced.
            outcome.errorCode = "INTEGRITY_FAILED";
            outcome.errorMessage = e.getCause() == null ? null : e.getCause().getMessage();
            outcome.transientFailure = false;
            persistError(state, outcome.errorCode, outcome.errorMessage);
        } catch (RowApplier.IntegrityException e) {
            outcome.errorCode = "INTEGRITY_FAILED";
            outcome.errorMessage = e.getMessage();
            outcome.transientFailure = false;
            persistError(state, outcome.errorCode, outcome.errorMessage);
        } catch (IOException e) {
            outcome.errorCode = "NETWORK";
            outcome.errorMessage = "No connection to the school system.";
            outcome.transientFailure = true;
            persistError(state, outcome.errorCode, outcome.errorMessage);
        }
        return outcome;
    }

    private static final class DirectiveResult {
        final String token;
        final NativeSyncClient.Capabilities capabilities;
        DirectiveResult(String token,
                        NativeSyncClient.Capabilities capabilities) {
            this.token = token;
            this.capabilities = capabilities;
        }
    }

    /**
     * Act on pull directives recorded in the outcome. Flags are
     * consumed (cleared) once honoured so a second pull in the same
     * run only re-triggers on a fresh directive. Failures propagate:
     * the caller records them and never stamps success, because a
     * server that asked for rotation/capability refresh has not been
     * obeyed yet. Queued work is untouched either way.
     */
    private DirectiveResult honourDirectives(
            String activeToken,
            NativeSyncClient.Capabilities capabilities,
            SyncOutcome outcome)
            throws IOException, NativeSyncClient.ApiException {
        if (outcome.directivesRotateToken
                || manifestStore.pendingTokenRotation(accountId)) {
            if (tokenRotator == null) {
                // No persistence seam wired: continuing would strand
                // the replacement token. Fail transiently so the
                // directive is retried by a correctly wired caller
                // instead of being silently dropped.
                throw new IOException("Device token rotation is"
                        + " pending; sync will retry.");
            }
            NativeSyncClient.LoginResult refreshed =
                    client.refresh(activeToken);
            String actorId = refreshed.actor == null ? null
                    : refreshed.actor.optString("id", null);
            if (refreshed.deviceToken == null
                    || refreshed.deviceToken.isEmpty()
                    || (actorId != null && !actorId.isEmpty()
                            && !actorId.equals(accountId))) {
                // A replacement for another account must never be
                // stored under this enrolment.
                throw new NativeSyncClient.ApiException(
                        "DEVICE_TOKEN_INVALID",
                        "Sign in online again; offline work is kept.",
                        401, false, 0, refreshed.requestId,
                        refreshed.serverTime, null);
            }
            try {
                tokenRotator.onTokenRotated(refreshed.deviceToken,
                        refreshed.tokenExpiresAt, refreshed.deviceId);
            } catch (Exception persistFailure) {
                // The server may already have retired the old token
                // and the replacement is lost: honest auth-required,
                // never a success stamp on a dead enrolment.
                throw new NativeSyncClient.ApiException(
                        "DEVICE_TOKEN_INVALID",
                        "Sign in online again; offline work is kept.",
                        401, false, 0, refreshed.requestId,
                        refreshed.serverTime, null);
            }
            activeToken = refreshed.deviceToken;
            outcome.directivesRotateToken = false;
            outcome.tokenRotated = true;
            manifestStore.setPendingTokenRotation(accountId, false);
        }
        if (outcome.directivesCapabilitiesChanged) {
            NativeSyncClient.Capabilities fresh = client.capabilities();
            if (fresh.protocolMinSupported
                    > SyncEntityRegistry.PROTOCOL_VERSION) {
                throw upgradeRequired();
            }
            capabilities = fresh;
            outcome.directivesCapabilitiesChanged = false;
        }
        return new DirectiveResult(activeToken, capabilities);
    }

    private void bootstrap(String deviceToken, SyncStateEntity state, SyncOutcome outcome)
            throws IOException, NativeSyncClient.ApiException, RowApplier.IntegrityException {
        RowApplier applier = new RowApplier(db, accountId, schoolId);
        SyncManifestStore.Manifest manifest = manifestStore.load(accountId);
        String cursor = state.bootstrapCursor;
        if (manifest != null && manifest.pagesComplete
                && shortfalls(manifest, applier).isEmpty()) {
            // Every page already received and validated in a previous
            // run (possibly one that died before checkpoint). Delta
            // reconciliation (pullAll) and checkpoint finish the job;
            // never re-download.
            if (cursor != null) {
                state.bootstrapCursor = null;
                saveState(state);
            }
            outcome.sweptStaleRows += applier.sweepStaleCleanRows(
                    manifest.counts.keySet());
            outcome.bootstrapCompletedNow = true;
            return;
        }
        if (cursor == null && manifest != null && manifest.completedAt == null
                && state.cursorSeq > 0 && manifest.snapshotSeq == state.cursorSeq
                && shortfalls(manifest, applier).isEmpty()) {
            // Legacy partial state from before pagesComplete existed:
            // counts already satisfy the manifest, so only delta
            // reconciliation + checkpoint remain. Record the explicit
            // flag now so completion no longer rests on cursor nullness.
            manifest.pagesComplete = true;
            saveManifestOrThrow(manifest);
            outcome.bootstrapCompletedNow = true;
            return;
        }
        boolean resumed = cursor != null;
        boolean seenCleared = false;
        for (int page = 0; page < MAX_PAGES_PER_RUN; page++) {
            NativeSyncClient.BootstrapPage bootstrapPage =
                    bootstrapPageWithRetry(deviceToken, cursor, state.dataScopeVersion);
            verifyBootstrapPage(bootstrapPage);
            outcome.serverContactConfirmed = true;
            if (!seenCleared && !resumed) {
                // Fresh download: seen keys from an older attempt must
                // not protect rows this snapshot no longer contains.
                applier.clearBootstrapSeen();
                seenCleared = true;
            }
            if (manifest == null || cursor == null) {
                // Fresh download (or the manifest write was lost by an
                // older build while a cursor survived). When resuming
                // without a manifest, seed received counts from local
                // rows so validation compares against what is actually
                // stored instead of restarting the count at zero.
                manifest = new SyncManifestStore.Manifest();
                manifest.epoch = bootstrapPage.epoch;
                manifest.snapshotSeq = bootstrapPage.snapshotSeq;
                manifest.dataScopeVersion = bootstrapPage.dataScopeVersion;
                manifest.manifestHash = bootstrapPage.manifestHash;
                manifest.registryVersion = bootstrapPage.registryVersion > 0
                        ? bootstrapPage.registryVersion
                        : SyncEntityRegistry.REGISTRY_VERSION;
                manifest.counts.putAll(bootstrapPage.counts);
                manifest.capturedAt = SyncTime.nowIso();
                if (resumed) seedAppliedFromLocal(manifest, applier);
            } else if (!sameManifest(manifest, bootstrapPage)) {
                // The snapshot changed under our cursor. The rows
                // already stored stay (upserts are idempotent), but
                // this manifest/cursor pair can never complete: reset
                // both so the next run restarts the download cleanly
                // instead of failing the same way forever.
                resetBootstrap(state);
                throw new RowApplier.IntegrityException(
                        "Bootstrap manifest changed mid-download; the download"
                                + " will restart from the beginning on the next"
                                + " attempt. Records already downloaded are kept.");
            }
            final NativeSyncClient.BootstrapPage pageToApply = bootstrapPage;
            final RowApplier.ApplyResult[] holder = new RowApplier.ApplyResult[1];
            // Every received row counts toward the manifest, including
            // unknown entities and rows recorded as conflicts: they
            // were delivered, and excluding them made progress and
            // completion validation undercount forever. Counts merge
            // into the manifest only after the page transaction
            // commits, so a rolled-back page never inflates it.
            final Map<String, Integer> pageCounts =
                    new java.util.HashMap<String, Integer>();
            final List<NativeSyncClient.BootstrapRow> sortedRows =
                    sortedBootstrapRows(bootstrapPage.rows);
            // Integrity failures must escape this transaction: catching
            // one inside the loop would commit the rows applied so far
            // and then advance the bootstrap cursor past a page that
            // was only partly stored. Letting IntegrityRuntime propagate
            // rolls the whole page back; syncNow records the failure and
            // the persisted cursor still points at this page, so the
            // next run retries it whole.
            db.runInTransaction(new Runnable() {
                @Override public void run() {
                    RowApplier.ApplyResult total = new RowApplier.ApplyResult();
                    for (NativeSyncClient.BootstrapRow row : sortedRows) {
                        applier.recordBootstrapSeen(row.entity, row.key);
                        RowApplier.ApplyResult applied;
                        try {
                            applied = applier.applyBootstrapRow(row);
                        } catch (RowApplier.IntegrityException e) {
                            throw new IntegrityRuntime(e);
                        }
                        total.add(applied);
                        Integer soFar = pageCounts.get(row.entity);
                        pageCounts.put(row.entity, (soFar == null ? 0 : soFar) + 1);
                    }
                    holder[0] = total;
                }
            });
            for (Map.Entry<String, Integer> entry : pageCounts.entrySet()) {
                int merged = manifest.appliedFor(entry.getKey()) + entry.getValue();
                Integer expected = manifest.counts.get(entry.getKey());
                // Cap at the manifest count: a page replayed after a
                // crash between the manifest and state writes must not
                // inflate received counts past what was promised.
                if (expected != null) merged = Math.min(merged, expected);
                manifest.appliedCounts.put(entry.getKey(), merged);
            }
            outcome.bootstrapRowsApplied += holder[0].applied;
            outcome.conflictsRecorded += holder[0].conflictsRecorded;
            outcome.skippedUnmapped += holder[0].skippedUnmapped;
            List<String> shortfalls = shortfalls(manifest, applier);
            boolean countsDone = shortfalls.isEmpty();
            // Manifest first, synchronously, then state: a crash
            // between the two replays this page (idempotent upserts,
            // capped counts) instead of losing the manifest update.
            if (countsDone && bootstrapPage.complete) {
                // Sweep before stamping pagesComplete: rows the
                // snapshot no longer contains (deleted/scoped away
                // before the snapshot) are tombstoned now, because
                // delta pull can never deliver those deletes. Seen
                // keys survive until checkpoint so a crash here
                // replays the page and sweeps idempotently.
                outcome.sweptStaleRows += applier.sweepStaleCleanRows(
                        manifest.counts.keySet());
            }
            manifest.pagesComplete = countsDone && bootstrapPage.complete;
            saveManifestOrThrow(manifest);
            state.epoch = Long.toString(bootstrapPage.epoch);
            state.dataScopeVersion = bootstrapPage.dataScopeVersion;
            state.cursorSeq = bootstrapPage.snapshotSeq;
            // Not complete until delta reconciliation + checkpoint.
            state.bootstrapComplete = false;
            if (countsDone && bootstrapPage.complete) {
                // Genuine completion: durably clear the cursor even if
                // the server still offers one.
                state.bootstrapCursor = null;
                saveState(state);
                notifyProgress("bootstrap", manifest.totalApplied(),
                        manifest.totalExpected());
                outcome.bootstrapCompletedNow = true;
                return;
            }
            if (bootstrapPage.complete && !countsDone
                    && bootstrapPage.nextCursor == null) {
                // Server says done but rows are missing and there is
                // nowhere to page to. Name applied/expected, and reset
                // cursor+manifest so the next attempt re-downloads
                // instead of being stuck on this snapshot forever.
                String detail = joinShortfalls(shortfalls);
                resetBootstrap(state);
                throw new RowApplier.IntegrityException(
                        "Bootstrap download ended early: received "
                                + manifest.totalApplied() + " of "
                                + manifest.totalExpected() + " records ("
                                + detail + "). The download will restart on"
                                + " the next attempt; records already"
                                + " downloaded are kept.");
            }
            // Either more pages are promised, or the server claimed
            // completion early while counts are short but still
            // offers a cursor: keep paging either way.
            cursor = bootstrapPage.nextCursor;
            if (cursor == null) {
                String detail = joinShortfalls(shortfalls);
                resetBootstrap(state);
                throw new RowApplier.IntegrityException(
                        "Bootstrap page was incomplete but gave no resume"
                                + " cursor (received " + manifest.totalApplied()
                                + " of " + manifest.totalExpected() + " records"
                                + (detail.isEmpty() ? "" : ": " + detail)
                                + "). The download will restart on the next"
                                + " attempt; records already downloaded are kept.");
            }
            state.bootstrapCursor = cursor;
            saveState(state);
            notifyProgress("bootstrap", manifest.totalApplied(), manifest.totalExpected());
            resumed = true;
        }
        throw new IOException("Bootstrap did not finish within one sync run; it will resume.");
    }

    private void pullAll(String deviceToken, SyncStateEntity state, SyncOutcome outcome)
            throws IOException, NativeSyncClient.ApiException, RowApplier.IntegrityException {
        RowApplier applier = new RowApplier(db, accountId, schoolId);
        // Delta reconciliation after bootstrap starts from the
        // snapshot sequence. When the durable cursor already covers
        // the snapshot (bootstrap just finished and a previous run
        // already pulled past it), there is nothing to reconcile.
        SyncManifestStore.Manifest manifest = manifestStore.load(accountId);
        // Strictly past the snapshot only: bootstrap leaves
        // cursorSeq == snapshotSeq, and a re-bootstrap still carries
        // lastSuccessfulSyncAt from before the reset, so >= skipped
        // the mandatory delta reconciliation entirely and the run
        // then checkpointed and stamped success over changes made
        // after the snapshot. == must pull (idempotent when empty).
        if (!state.bootstrapComplete && manifest != null && manifest.pagesComplete
                && state.cursorSeq > manifest.snapshotSeq
                && state.lastSuccessfulSyncAt != null) {
            return;
        }
        for (int page = 0; page < MAX_PAGES_PER_RUN; page++) {
            long sinceSeq = state.cursorSeq;
            Long epoch = state.epoch == null ? null : parseEpoch(state);
            NativeSyncClient.PullPage pullPage = pullPageWithRetry(
                    deviceToken, sinceSeq, epoch, state.dataScopeVersion);
            verifyPullPage(pullPage);
            if (epoch != null && pullPage.epoch != epoch.longValue()) {
                // Delta from a different epoch (server restore/reset)
                // must never apply onto this epoch's rows/cursor,
                // even if the server omitted the 409/directive.
                resetBootstrap(state);
                outcome.needsRebootstrap = true;
                throw new NativeSyncClient.ApiException("EPOCH_CHANGED",
                        "Your offline data needs a fresh download."
                                + " Offline work is kept.",
                        409, false, 0, pullPage.requestId,
                        pullPage.serverTime, null);
            }
            outcome.serverContactConfirmed = true;
            final NativeSyncClient.PullPage pageToApply = pullPage;
            final RowApplier.ApplyResult[] holder = new RowApplier.ApplyResult[1];
            final List<NativeSyncClient.PullChange> sortedChanges =
                    sortedPullChanges(pullPage.changes);
            // Same rule as bootstrap: an integrity failure escapes the
            // transaction so the page rolls back whole and the cursor
            // below is never advanced past partly-applied changes.
            db.runInTransaction(new Runnable() {
                @Override public void run() {
                    RowApplier.ApplyResult total = new RowApplier.ApplyResult();
                    for (NativeSyncClient.PullChange change : sortedChanges) {
                        try {
                            total.add(applier.applyPullChange(change));
                        } catch (RowApplier.IntegrityException e) {
                            throw new IntegrityRuntime(e);
                        }
                    }
                    holder[0] = total;
                }
            });
            outcome.pullChangesApplied += holder[0].applied + holder[0].tombstoned;
            outcome.conflictsRecorded += holder[0].conflictsRecorded;
            outcome.skippedUnmapped += holder[0].skippedUnmapped;
            // Cursor advances only after the page transaction
            // committed, and never backwards: a regressed nextSeq
            // (stale replica, replayed page) must not rewind the
            // durable cursor and re-apply or lose changes.
            state.cursorSeq = Math.max(sinceSeq, pullPage.nextSeq);
            state.epoch = Long.toString(pullPage.epoch);
            if (pullPage.dataScopeVersion != null) {
                state.dataScopeVersion = pullPage.dataScopeVersion;
            }
            // Persist a rotation directive before advancing the
            // cursor past its page: if honouring it fails (or the
            // process dies), the next run must retry even when the
            // server does not re-send the directive.
            if (pullPage.directives.contains("rotate_token")) {
                manifestStore.setPendingTokenRotation(accountId, true);
            }
            saveState(state);
            for (String directive : pullPage.directives) {
                if ("rotate_token".equals(directive)) outcome.directivesRotateToken = true;
                if ("capabilities_changed".equals(directive)) {
                    outcome.directivesCapabilitiesChanged = true;
                }
                if ("rebootstrap_required".equals(directive)
                        || "rescope_required".equals(directive)) {
                    resetBootstrap(state);
                    outcome.needsRebootstrap = true;
                    throw new NativeSyncClient.ApiException("REBOOTSTRAP_REQUIRED",
                            "Your offline data needs a fresh download. Offline work is kept.",
                            409, false, 0, pullPage.requestId, pullPage.serverTime, null);
                }
            }
            notifyProgress("pull", outcome.pullChangesApplied, 0);
            if (!pullPage.hasMore) return;
            if (pullPage.nextSeq <= sinceSeq) {
                // Server claims more pages but the cursor did not
                // move; looping would spin on the same page.
                throw new IOException("Delta pull made no progress; it will resume.");
            }
        }
        throw new IOException("Delta pull did not finish within one sync run; it will resume.");
    }

    private void checkpoint(String deviceToken, SyncStateEntity state,
                            SyncOutcome outcome)
            throws IOException, NativeSyncClient.ApiException,
            RowApplier.IntegrityException {
        SyncManifestStore.Manifest manifest = manifestStore.load(accountId);
        // Completion rests on the explicit pages-complete flag plus
        // satisfied per-entity counts, never on cursor nullness: a
        // null cursor also occurs before bootstrap starts and after
        // several failure paths.
        boolean completingBootstrap = !state.bootstrapComplete
                && manifest != null && manifest.pagesComplete
                && manifest.countsSatisfied();
        client.checkpoint(deviceToken, parseEpoch(state), state.cursorSeq,
                completingBootstrap || state.bootstrapComplete);
        outcome.serverContactConfirmed = true;
        if (completingBootstrap) {
            // Manifest completion stamp first (synchronous commit),
            // then the state flag: a crash between them is healed on
            // the next run instead of leaving bootstrapComplete=true
            // beside an incomplete manifest forever.
            if (manifest.completedAt == null) {
                manifest.completedAt = SyncTime.nowIso();
                saveManifestOrThrow(manifest);
            }
            state.bootstrapComplete = true;
            state.bootstrapCursor = null;
            saveState(state);
            new RowApplier(db, accountId, schoolId).clearBootstrapSeen();
            outcome.bootstrapCompletedNow = true;
        }
    }

    /**
     * Repair state/manifest disagreement left by older builds (async
     * manifest writes, completion inferred from cursor nullness)
     * before deciding what this run must do:
     * <ul>
     *   <li>bootstrapComplete but manifest missing/incomplete: rebuild
     *       the manifest completion from local counts when they agree
     *       with what the manifest promised; otherwise clear the flag
     *       and re-bootstrap (stored rows and offline work are kept,
     *       upserts are idempotent).</li>
     *   <li>pages complete but state flag not yet set: left for
     *       checkpoint to finish after delta reconciliation.</li>
     *   <li>partial download with a persisted cursor: untouched, so
     *       bootstrap resumes from that cursor instead of restarting
     *       from zero.</li>
     * </ul>
     */
    private SyncStateEntity healInconsistentBootstrapState(SyncStateEntity state,
                                                           int serverRegistryVersion)
            throws RowApplier.IntegrityException {
        SyncManifestStore.Manifest manifest = manifestStore.load(accountId);
        rejectInvalidManifest(manifest);
        // Registry upgrade: a v1-complete (or v1-cursor) device must
        // re-bootstrap once to baseline the 11 v2 entities, whose
        // pre-existing rows have no change-log entries. Stored rows,
        // PIN and pending outbox work are preserved; upserts are
        // idempotent. Only when the server actually offers v2, so a
        // v1 server never loops the download.
        if (serverRegistryVersion >= SyncEntityRegistry.REGISTRY_VERSION
                && manifest != null
                && manifest.registryVersion < SyncEntityRegistry.REGISTRY_VERSION
                && (state.bootstrapComplete || state.bootstrapCursor != null
                        || manifest.pagesComplete)) {
            resetBootstrap(state);
            return state;
        }
        if (!state.bootstrapComplete) return state;
        if (manifest != null && manifest.completedAt != null) {
            // A durable completion stamp means checkpoint already ran
            // under an older build; backfill the explicit flag instead
            // of re-downloading because counts moved since bootstrap.
            if (!manifest.pagesComplete) {
                manifest.pagesComplete = true;
                manifestStore.save(accountId, manifest);
            }
            // But a stamp is not proof the rows are stored: builds
            // that could not store every record type (guardian
            // contacts, admission settings) completed the download,
            // dropped those rows, and left PARTIAL_SCOPE forever
            // because sync skipped bootstrap and delta pull never
            // re-delivers unchanged rows. When a known record type
            // is locally short of the manifest, repair by safe
            // re-bootstrap in this same run: stored records, pending
            // outbox work and the PIN are preserved, upserts are
            // idempotent. Unknown record types do not trigger this
            // (re-downloading cannot store them either; readiness
            // names them as needing an app update).
            RowApplier applier = new RowApplier(db, accountId, schoolId);
            if (!localCountsAgree(manifest, applier)) {
                resetBootstrap(state);
            }
            return state;
        }
        RowApplier applier = new RowApplier(db, accountId, schoolId);
        if (manifest != null && localCountsAgree(manifest, applier)) {
            manifest.pagesComplete = true;
            if (manifest.completedAt == null) {
                manifest.completedAt = SyncTime.nowIso();
            }
            // Seed received counts from local rows where the lost
            // manifest write left them short.
            seedAppliedFromLocal(manifest, applier);
            if (manifestStore.save(accountId, manifest)) {
                return state;
            }
        }
        // Cannot prove the download was complete: re-bootstrap. The
        // cursor is cleared so the download restarts, but every
        // stored record and pending offline change is preserved.
        state.bootstrapComplete = false;
        state.bootstrapCursor = null;
        state.cursorSeq = 0;
        saveState(state);
        manifestStore.clear(accountId);
        return state;
    }

    /**
     * True when every mapped entity's local row count reaches the
     * manifest count and every unmapped/unknown entity was received
     * in full (those have no local table to check).
     */
    private boolean localCountsAgree(SyncManifestStore.Manifest manifest,
                                     RowApplier applier) {
        for (Map.Entry<String, Integer> entry : manifest.counts.entrySet()) {
            SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(entry.getKey());
            if (def != null && def.isMapped()) {
                if (applier.localCount(entry.getKey()) < entry.getValue()) {
                    return false;
                }
            } else if (manifest.appliedFor(entry.getKey()) < entry.getValue()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Per-entity shortfalls combining received counts with local row
     * counts for mapped entities, so duplicate deliveries cannot mask
     * rows that never landed in the database.
     */
    private List<String> shortfalls(SyncManifestStore.Manifest manifest,
                                    RowApplier applier) {
        List<String> shortfalls = new ArrayList<String>();
        for (Map.Entry<String, Integer> entry : manifest.counts.entrySet()) {
            int applied = manifest.appliedFor(entry.getKey());
            int effective = applied;
            SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(entry.getKey());
            if (def != null && def.isMapped()) {
                effective = Math.min(applied, applier.localCount(entry.getKey()));
            }
            if (effective < entry.getValue()) {
                shortfalls.add(entry.getKey() + " " + applied + "/"
                        + entry.getValue());
            }
        }
        return shortfalls;
    }

    private void seedAppliedFromLocal(SyncManifestStore.Manifest manifest,
                                      RowApplier applier) {
        for (Map.Entry<String, Integer> entry : manifest.counts.entrySet()) {
            SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(entry.getKey());
            if (def == null || !def.isMapped()) continue;
            int local = applier.localCount(entry.getKey());
            int seeded = Math.min(Math.max(manifest.appliedFor(entry.getKey()), local),
                    entry.getValue());
            manifest.appliedCounts.put(entry.getKey(), seeded);
        }
    }

    /** Clear cursor + manifest so the next run re-downloads cleanly. */
    private void resetBootstrap(SyncStateEntity state) {
        state.bootstrapComplete = false;
        state.bootstrapCursor = null;
        state.cursorSeq = 0;
        saveState(state);
        manifestStore.clear(accountId);
        new RowApplier(db, accountId, schoolId).clearBootstrapSeen();
    }

    private void saveManifestOrThrow(SyncManifestStore.Manifest manifest)
            throws IOException, RowApplier.IntegrityException {
        String invalid = manifest == null ? "manifest missing"
                : manifest.validationError();
        if (invalid != null) {
            // A structurally invalid manifest is an integrity
            // failure, never a network failure.
            throw new RowApplier.IntegrityException(
                    "Download record is invalid (" + invalid
                    + "); it will be downloaded again. Offline work "
                    + "is kept.");
        }
        if (!manifestStore.save(accountId, manifest)) {
            throw new IOException("Could not save the download progress on"
                    + " this phone; it will resume from the last saved page.");
        }
    }

    private static String joinShortfalls(List<String> shortfalls) {
        StringBuilder out = new StringBuilder();
        for (String shortfall : shortfalls) {
            if (out.length() > 0) out.append(", ");
            out.append(shortfall);
        }
        return out.toString();
    }

    /**
     * Apply parents before children within a page (stable, so server
     * order is kept inside one dependency rank) instead of failing
     * foreign keys when a page lists a learner before its grade.
     */
    static List<NativeSyncClient.BootstrapRow> sortedBootstrapRows(
            List<NativeSyncClient.BootstrapRow> rows) {
        List<NativeSyncClient.BootstrapRow> sorted =
                new ArrayList<NativeSyncClient.BootstrapRow>(rows);
        Collections.sort(sorted, new Comparator<NativeSyncClient.BootstrapRow>() {
            @Override public int compare(NativeSyncClient.BootstrapRow a,
                                         NativeSyncClient.BootstrapRow b) {
                return rank(a.entity) - rank(b.entity);
            }
        });
        return sorted;
    }

    static List<NativeSyncClient.PullChange> sortedPullChanges(
            List<NativeSyncClient.PullChange> changes) {
        List<NativeSyncClient.PullChange> sorted =
                new ArrayList<NativeSyncClient.PullChange>(changes);
        Collections.sort(sorted, new Comparator<NativeSyncClient.PullChange>() {
            @Override public int compare(NativeSyncClient.PullChange a,
                                         NativeSyncClient.PullChange b) {
                return rank(a.entity) - rank(b.entity);
            }
        });
        return sorted;
    }

    private static int rank(String entity) {
        SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(entity);
        // Unknown entities are skipped on apply; order them last.
        return def == null ? Integer.MAX_VALUE : def.dependencyRank;
    }

    // ---- transient page retry -------------------------------------

    private NativeSyncClient.BootstrapPage bootstrapPageWithRetry(
            String deviceToken, String cursor, String dataScopeVersion)
            throws IOException, NativeSyncClient.ApiException {
        for (int attempt = 0; ; attempt++) {
            try {
                return client.bootstrap(deviceToken, cursor,
                        BOOTSTRAP_PAGE_SIZE, dataScopeVersion);
            } catch (IOException failure) {
                if (attempt >= MAX_PAGE_RETRIES) throw failure;
                sleepBeforeRetry(attempt, 0);
            } catch (NativeSyncClient.ApiException failure) {
                if (!isTransient(failure) || attempt >= MAX_PAGE_RETRIES) {
                    throw failure;
                }
                sleepBeforeRetry(attempt, failure.retryAfterSeconds);
            }
        }
    }

    private NativeSyncClient.PullPage pullPageWithRetry(
            String deviceToken, long sinceSeq, Long epoch, String dataScopeVersion)
            throws IOException, NativeSyncClient.ApiException {
        for (int attempt = 0; ; attempt++) {
            try {
                return client.pull(deviceToken, sinceSeq, epoch,
                        dataScopeVersion, PULL_PAGE_SIZE);
            } catch (IOException failure) {
                if (attempt >= MAX_PAGE_RETRIES) throw failure;
                sleepBeforeRetry(attempt, 0);
            } catch (NativeSyncClient.ApiException failure) {
                if (!isTransient(failure) || attempt >= MAX_PAGE_RETRIES) {
                    throw failure;
                }
                sleepBeforeRetry(attempt, failure.retryAfterSeconds);
            }
        }
    }

    static boolean isTransient(NativeSyncClient.ApiException failure) {
        return failure.retryable || failure.httpStatus == 429
                || failure.httpStatus >= 500;
    }

    /**
     * Exponential backoff; a server Retry-After is respected. One
     * longer than the in-run cap ends the run as transient instead of
     * retrying earlier than the server asked: WorkManager/periodic
     * scheduling owns the longer wait.
     */
    void sleepBeforeRetry(int attempt, long retryAfterSeconds) throws IOException {
        long delay = Math.min(PAGE_RETRY_MAX_MS,
                PAGE_RETRY_BASE_MS << Math.min(attempt, 5));
        if (retryAfterSeconds > 0) {
            if (retryAfterSeconds * 1000L > RETRY_AFTER_CAP_MS) {
                throw new IOException("The school system asked this device"
                        + " to wait before retrying; sync will resume later.");
            }
            delay = Math.max(delay, retryAfterSeconds * 1000L);
        }
        try {
            sleeper.sleep(delay);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Sync was interrupted; it will resume.");
        }
    }

    private void verifyBootstrapPage(NativeSyncClient.BootstrapPage page)
            throws RowApplier.IntegrityException {
        try {
            JSONObject manifestJson = new JSONObject();
            manifestJson.put("epoch", page.epoch);
            manifestJson.put("snapshotSeq", page.snapshotSeq);
            manifestJson.put("dataScopeVersion", page.dataScopeVersion);
            JSONObject counts = new JSONObject();
            for (Map.Entry<String, Integer> entry : page.counts.entrySet()) {
                counts.put(entry.getKey(), entry.getValue().intValue());
            }
            manifestJson.put("counts", counts);
            String computedManifest =
                    CanonicalJson.sha256Hex(CanonicalJson.canonicalize(manifestJson));
            if (page.manifestHash == null || !computedManifest.equalsIgnoreCase(page.manifestHash)) {
                throw new RowApplier.IntegrityException(
                        "Bootstrap manifest hash mismatch; refusing partial data.");
            }
            JSONArray rows = new JSONArray();
            for (NativeSyncClient.BootstrapRow row : page.rows) {
                JSONObject entry = new JSONObject();
                entry.put("entity", row.entity);
                entry.put("key", row.key);
                entry.put("version", row.version);
                entry.put("hash", row.hash == null ? JSONObject.NULL : row.hash);
                rows.put(entry);
            }
            String computedPage =
                    CanonicalJson.sha256Hex(CanonicalJson.canonicalize(rows));
            if (page.pageHash == null || !computedPage.equalsIgnoreCase(page.pageHash)) {
                throw new RowApplier.IntegrityException(
                        "Bootstrap page hash mismatch; refusing partial data.");
            }
        } catch (JSONException e) {
            throw new RowApplier.IntegrityException("Unreadable bootstrap page.");
        }
    }

    private void verifyPullPage(NativeSyncClient.PullPage page)
            throws RowApplier.IntegrityException {
        if (page.pageHash == null
                || !page.pageHash.trim().matches("[0-9a-fA-F]{64}")) {
            throw new RowApplier.IntegrityException(
                    "Delta page proof missing or malformed; cursor not advanced.");
        }
        try {
            JSONArray changes = new JSONArray();
            for (NativeSyncClient.PullChange change : page.changes) {
                JSONObject entry = new JSONObject();
                entry.put("seq", change.seq);
                entry.put("entity", change.entity);
                entry.put("key", change.key);
                entry.put("op", change.op);
                entry.put("version",
                        change.version == null ? JSONObject.NULL : change.version);
                entry.put("hash", change.hash == null ? JSONObject.NULL : change.hash);
                changes.put(entry);
            }
            String computed = CanonicalJson.sha256Hex(CanonicalJson.canonicalize(changes));
            if (!computed.equalsIgnoreCase(page.pageHash)) {
                throw new RowApplier.IntegrityException(
                        "Delta page hash mismatch; cursor not advanced.");
            }
        } catch (JSONException e) {
            throw new RowApplier.IntegrityException("Unreadable delta page.");
        }
    }

    private boolean sameManifest(SyncManifestStore.Manifest manifest,
                                 NativeSyncClient.BootstrapPage page) {
        return manifest.epoch == page.epoch
                && manifest.snapshotSeq == page.snapshotSeq
                && equals(manifest.manifestHash, page.manifestHash)
                && equals(manifest.dataScopeVersion, page.dataScopeVersion);
    }

    private static boolean equals(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private NativeSyncClient.ApiException upgradeRequired() {
        return new NativeSyncClient.ApiException("UPGRADE_REQUIRED",
                "This app version is too old for offline sync. Please update the app;"
                        + " offline work on this device is kept.",
                426, false, 0, null, null, null);
    }

    private void recordApiFailure(SyncStateEntity state, NativeSyncClient.ApiException e,
                                  SyncOutcome outcome) {
        outcome.errorCode = e.effectiveCode();
        outcome.errorMessage = e.getMessage();
        outcome.requestId = e.requestId;
        // OR, never overwrite: a later failure (e.g. the reconciling
        // pull) must not clear a push-proved auth/rebootstrap state.
        outcome.authRequired = outcome.authRequired || e.isAuthFailure();
        outcome.needsRebootstrap =
                outcome.needsRebootstrap || e.needsRebootstrap();
        outcome.upgradeRequired =
                outcome.upgradeRequired || e.isUpgradeRequired();
        // 429/5xx are transient even when the error body omits the
        // retryable flag (the client only forces it for 5xx).
        outcome.transientFailure = isTransient(e);
        if (outcome.needsRebootstrap) {
            resetBootstrap(state);
        }
        persistError(state, e.effectiveCode(), e.getMessage());
    }

    private void persistError(SyncStateEntity state, String code, String message) {
        SyncStateEntity fresh = loadOrCreateState();
        fresh.lastErrorCode = code;
        fresh.lastErrorMessage = message;
        fresh.lastAttemptAt = SyncTime.nowIso();
        saveState(fresh);
    }

    /**
     * Every operation still owed: pending, in-flight, failed,
     * conflicted, blocked and any state this build does not know,
     * plus queued document uploads (separate queue, never sync
     * push). A run may stamp last-success / clear the error only
     * at zero.
     */
    int outstandingWorkCount() {
        android.database.Cursor cursor = db.getOpenHelper()
                .getWritableDatabase().query(
                        "SELECT (SELECT COUNT(*) FROM outbox_operations"
                                + " WHERE account_id = ?)"
                                + " + (SELECT COUNT(*) FROM document_uploads"
                                + " WHERE account_id = ?"
                                + " AND state <> 'done')",
                        new Object[]{accountId, accountId});
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    /** Pending/in-flight/failed/unknown work a retry can progress. */
    int outstandingRetryableCount() {
        android.database.Cursor cursor = db.getOpenHelper()
                .getWritableDatabase().query(
                        "SELECT (SELECT COUNT(*) FROM outbox_operations"
                                + " WHERE account_id = ?"
                                + " AND state NOT IN ('conflicted',"
                                + " 'blocked')"
                                // Dependents of a terminal (blocked/
                                // conflicted) operation can never progress
                                // by retrying; counting them retryable
                                // rescheduled sync forever.
                                + " AND NOT EXISTS (SELECT 1"
                                + " FROM outbox_operations dep"
                                + " WHERE dep.account_id ="
                                + " outbox_operations.account_id"
                                + " AND dep.operation_id ="
                                + " outbox_operations.depends_on"
                                + " AND dep.state IN ('conflicted',"
                                + " 'blocked')))"
                                + " + (SELECT COUNT(*) FROM document_uploads"
                                + " WHERE account_id = ?"
                                + " AND state <> 'done')",
                        new Object[]{accountId, accountId});
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    /**
     * Reject a structurally invalid stored manifest instead of
     * trusting its flags: reset bootstrap (rows/outbox preserved)
     * and fail the run with the reason.
     */
    private void rejectInvalidManifest(
            SyncManifestStore.Manifest manifest)
            throws RowApplier.IntegrityException {
        if (manifest == null) return;
        String error = manifest.validationError();
        if (error != null) {
            resetBootstrap(loadOrCreateState());
            throw new RowApplier.IntegrityException(
                    "Download record is invalid (" + error
                    + "); it will be downloaded again. Offline work "
                    + "is kept.");
        }
    }

    private SyncStateEntity loadOrCreateState() {
        SyncStateEntity state = db.syncDao().syncState(accountId);
        if (state == null) {
            state = new SyncStateEntity();
            state.id = "sync:" + accountId;
            state.accountId = accountId;
            state.schoolId = schoolId;
            state.cursorSeq = 0;
            state.bootstrapComplete = false;
        }
        return state;
    }

    private void saveState(SyncStateEntity state) {
        db.syncDao().upsertSyncState(state);
    }

    private long parseEpoch(SyncStateEntity state) {
        if (state.epoch == null) return 0;
        try {
            return Long.parseLong(state.epoch);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void notifyProgress(String stage, int applied, int expected) {
        if (progressListener != null) progressListener.onProgress(stage, applied, expected);
    }

    /** Unwraps integrity failures thrown inside Room transactions. */
    static final class IntegrityRuntime extends RuntimeException {
        IntegrityRuntime(RowApplier.IntegrityException cause) { super(cause); }
    }
}
