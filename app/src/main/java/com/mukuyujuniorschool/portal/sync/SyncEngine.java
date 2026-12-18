package com.mukuyujuniorschool.portal.sync;

import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.SyncStateEntity;
import java.io.IOException;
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
 */
public final class SyncEngine {
    public interface ProgressListener {
        void onProgress(String stage, int appliedRows, int expectedRows);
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
        public boolean directivesRotateToken;
        public boolean directivesCapabilitiesChanged;
    }

    private static final int BOOTSTRAP_PAGE_SIZE = 500;
    private static final int PULL_PAGE_SIZE = 500;
    private static final int MAX_PAGES_PER_RUN = 200;

    private final MukuyuNativeDatabase db;
    private final String accountId;
    private final String schoolId;
    private final NativeSyncFlags flags;
    private final NativeSyncClient client;
    private final SyncManifestStore manifestStore;
    private ProgressListener progressListener;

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

    public SyncStatus status(boolean enrolled) {
        return SyncStatus.read(db, accountId, flags.engineEnabled(), enrolled);
    }

    /**
     * One full sync pass. Blocking; call from WorkManager or a background
     * executor, never the main thread.
     */
    public SyncOutcome syncNow(String deviceToken) {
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
            if (!state.bootstrapComplete) {
                bootstrap(deviceToken, state, outcome);
            }
            pullAll(deviceToken, state, outcome);
            if (flags.pushEnabled() && capabilities.featurePush) {
                OutboxProcessor processor = new OutboxProcessor(db, accountId, client);
                outcome.push = processor.pushDue(deviceToken, parseEpoch(state),
                        state.dataScopeVersion, System.currentTimeMillis());
                if (outcome.push.authRequired) {
                    outcome.authRequired = true;
                    outcome.errorCode = outcome.push.errorCode;
                    outcome.errorMessage = outcome.push.errorMessage;
                }
                if (outcome.push.applied + outcome.push.duplicates > 0) {
                    // Reconcile server versions/hashes after push.
                    pullAll(deviceToken, state, outcome);
                }
            }
            checkpoint(deviceToken, state);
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

    private void bootstrap(String deviceToken, SyncStateEntity state, SyncOutcome outcome)
            throws IOException, NativeSyncClient.ApiException, RowApplier.IntegrityException {
        RowApplier applier = new RowApplier(db, accountId, schoolId);
        SyncManifestStore.Manifest manifest = manifestStore.load(accountId);
        String cursor = state.bootstrapCursor;
        if (cursor == null && manifest != null && manifest.completedAt == null
                && state.cursorSeq > 0 && manifest.snapshotSeq == state.cursorSeq) {
            // Pages finished in a previous run; delta reconciliation is
            // handled by pullAll, then completion is recorded there.
            return;
        }
        for (int page = 0; page < MAX_PAGES_PER_RUN; page++) {
            NativeSyncClient.BootstrapPage bootstrapPage = client.bootstrap(
                    deviceToken, cursor, BOOTSTRAP_PAGE_SIZE, state.dataScopeVersion);
            verifyBootstrapPage(bootstrapPage);
            if (manifest == null || cursor == null) {
                manifest = new SyncManifestStore.Manifest();
                manifest.epoch = bootstrapPage.epoch;
                manifest.snapshotSeq = bootstrapPage.snapshotSeq;
                manifest.dataScopeVersion = bootstrapPage.dataScopeVersion;
                manifest.manifestHash = bootstrapPage.manifestHash;
                manifest.counts.putAll(bootstrapPage.counts);
                manifest.capturedAt = SyncTime.nowIso();
            } else if (!sameManifest(manifest, bootstrapPage)) {
                throw new RowApplier.IntegrityException(
                        "Bootstrap manifest changed mid-download; restart offline setup.");
            }
            final NativeSyncClient.BootstrapPage pageToApply = bootstrapPage;
            final RowApplier.ApplyResult[] holder = new RowApplier.ApplyResult[1];
            // Applied counts are accumulated locally and merged into the
            // manifest only after the page transaction commits, so a
            // rolled-back page never inflates the persisted manifest.
            final java.util.Map<String, Integer> pageCounts =
                    new java.util.HashMap<String, Integer>();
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
                    for (NativeSyncClient.BootstrapRow row : pageToApply.rows) {
                        RowApplier.ApplyResult applied;
                        try {
                            applied = applier.applyBootstrapRow(row);
                        } catch (RowApplier.IntegrityException e) {
                            throw new IntegrityRuntime(e);
                        }
                        total.add(applied);
                        if (applied.applied > 0 || applied.skippedUnmapped > 0) {
                            Integer soFar = pageCounts.get(row.entity);
                            pageCounts.put(row.entity,
                                    (soFar == null ? 0 : soFar) + 1);
                        }
                    }
                    holder[0] = total;
                }
            });
            for (java.util.Map.Entry<String, Integer> entry
                    : pageCounts.entrySet()) {
                Integer soFar = manifest.appliedCounts.get(entry.getKey());
                manifest.appliedCounts.put(entry.getKey(),
                        (soFar == null ? 0 : soFar) + entry.getValue());
            }
            outcome.bootstrapRowsApplied += holder[0].applied;
            outcome.conflictsRecorded += holder[0].conflictsRecorded;
            outcome.skippedUnmapped += holder[0].skippedUnmapped;
            manifestStore.save(accountId, manifest);
            state.epoch = Long.toString(bootstrapPage.epoch);
            state.dataScopeVersion = bootstrapPage.dataScopeVersion;
            state.cursorSeq = bootstrapPage.snapshotSeq;
            state.bootstrapCursor = bootstrapPage.nextCursor;
            // Not complete until delta reconciliation + checkpoint.
            state.bootstrapComplete = false;
            saveState(state);
            notifyProgress("bootstrap", manifest.totalApplied(), manifest.totalExpected());
            if (bootstrapPage.complete) {
                outcome.bootstrapCompletedNow = true;
                return;
            }
            cursor = bootstrapPage.nextCursor;
            if (cursor == null) {
                throw new RowApplier.IntegrityException(
                        "Bootstrap page was incomplete but gave no resume cursor.");
            }
        }
        throw new IOException("Bootstrap did not finish within one sync run; it will resume.");
    }

    private void pullAll(String deviceToken, SyncStateEntity state, SyncOutcome outcome)
            throws IOException, NativeSyncClient.ApiException, RowApplier.IntegrityException {
        RowApplier applier = new RowApplier(db, accountId, schoolId);
        for (int page = 0; page < MAX_PAGES_PER_RUN; page++) {
            Long epoch = state.epoch == null ? null : parseEpoch(state);
            NativeSyncClient.PullPage pullPage = client.pull(deviceToken, state.cursorSeq,
                    epoch, state.dataScopeVersion, PULL_PAGE_SIZE);
            verifyPullPage(pullPage);
            final NativeSyncClient.PullPage pageToApply = pullPage;
            final RowApplier.ApplyResult[] holder = new RowApplier.ApplyResult[1];
            // Same rule as bootstrap: an integrity failure escapes the
            // transaction so the page rolls back whole and the cursor
            // below is never advanced past partly-applied changes.
            db.runInTransaction(new Runnable() {
                @Override public void run() {
                    RowApplier.ApplyResult total = new RowApplier.ApplyResult();
                    for (NativeSyncClient.PullChange change : pageToApply.changes) {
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
            // Cursor advances only after the page transaction committed.
            state.cursorSeq = pullPage.nextSeq;
            state.epoch = Long.toString(pullPage.epoch);
            if (pullPage.dataScopeVersion != null) {
                state.dataScopeVersion = pullPage.dataScopeVersion;
            }
            saveState(state);
            for (String directive : pullPage.directives) {
                if ("rotate_token".equals(directive)) outcome.directivesRotateToken = true;
                if ("capabilities_changed".equals(directive)) {
                    outcome.directivesCapabilitiesChanged = true;
                }
                if ("rebootstrap_required".equals(directive)
                        || "rescope_required".equals(directive)) {
                    state.bootstrapComplete = false;
                    state.bootstrapCursor = null;
                    saveState(state);
                    outcome.needsRebootstrap = true;
                    throw new NativeSyncClient.ApiException("REBOOTSTRAP_REQUIRED",
                            "Your offline data needs a fresh download. Offline work is kept.",
                            409, false, 0, pullPage.requestId, pullPage.serverTime, null);
                }
            }
            notifyProgress("pull", outcome.pullChangesApplied, 0);
            if (!pullPage.hasMore) return;
        }
        throw new IOException("Delta pull did not finish within one sync run; it will resume.");
    }

    private void checkpoint(String deviceToken, SyncStateEntity state)
            throws IOException, NativeSyncClient.ApiException {
        boolean completingBootstrap = !state.bootstrapComplete
                && state.bootstrapCursor == null && state.cursorSeq > 0;
        client.checkpoint(deviceToken, parseEpoch(state), state.cursorSeq,
                completingBootstrap || state.bootstrapComplete);
        if (completingBootstrap) {
            state.bootstrapComplete = true;
            saveState(state);
            SyncManifestStore.Manifest manifest = manifestStore.load(accountId);
            if (manifest != null && manifest.completedAt == null) {
                manifest.completedAt = SyncTime.nowIso();
                manifestStore.save(accountId, manifest);
            }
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
        if (page.pageHash == null) return;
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
        outcome.errorCode = e.code;
        outcome.errorMessage = e.getMessage();
        outcome.requestId = e.requestId;
        outcome.authRequired = e.isAuthFailure();
        outcome.needsRebootstrap = e.needsRebootstrap();
        outcome.upgradeRequired = e.isUpgradeRequired();
        outcome.transientFailure = e.retryable;
        if (outcome.needsRebootstrap) {
            state.bootstrapComplete = false;
            state.bootstrapCursor = null;
            saveState(state);
        }
        persistError(state, e.code, e.getMessage());
    }

    private void persistError(SyncStateEntity state, String code, String message) {
        SyncStateEntity fresh = loadOrCreateState();
        fresh.lastErrorCode = code;
        fresh.lastErrorMessage = message;
        fresh.lastAttemptAt = SyncTime.nowIso();
        saveState(fresh);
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
