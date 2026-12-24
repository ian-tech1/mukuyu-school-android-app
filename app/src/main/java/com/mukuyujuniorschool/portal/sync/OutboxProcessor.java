package com.mukuyujuniorschool.portal.sync;

import android.database.Cursor;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.SupportSQLiteStatement;
import com.mukuyujuniorschool.portal.structured.ConflictEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.OutboxOperationEntity;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Pushes due outbox operations in batches (design section 7): at most
 * 50 operations or about 512 KB client-side, inside the server caps.
 * Per-operation acknowledgement handling:
 * applied/duplicate -> operation pruned, local row marked clean with the
 * server version/hash; conflict -> conflicts store, local value kept and
 * badged conflicted, never overwritten; rejected/permission -> blocked
 * with a human reason, retained; deferred -> waits for its dependency;
 * transient whole-batch failure -> failed with exponential backoff;
 * auth failure -> operations preserved for online re-login.
 * Operation UUIDs and payloads are stable across retries, so a lost
 * response replays as a server-side duplicate, not a second record;
 * claims, acknowledgements and retries are guarded on the exact
 * content sent, so an older send can never delete, clean or
 * reschedule a newer edit queued behind it.
 */
public final class OutboxProcessor {
    static final int MAX_BATCH_OPERATIONS = 50;
    static final int MAX_BATCH_BYTES = 512 * 1024;
    /** Drain bound per sync run: at most 20 batches (1000 operations). */
    static final int MAX_BATCHES_PER_RUN = 20;
    /** Pause before re-trying a push endpoint the server has not enabled. */
    static final long PUSH_UNAVAILABLE_BACKOFF_MS = 5 * 60 * 1000L;
    /** Retry-After is honoured up to this bound, never beyond it. */
    static final long MAX_RETRY_AFTER_MS = 6 * 60 * 60 * 1000L;
    /** Claim lease: an in_flight row older than this is reclaimable. */
    static final long CLAIM_LEASE_MS = 10 * 60 * 1000L;

    public static final class PushOutcome {
        public int attempted;
        public int applied;
        public int duplicates;
        public int conflicts;
        public int blocked;
        public int deferred;
        /** Server-deferred results (retryable); local dependency waits excluded. */
        public int serverDeferred;
        public int transientFailures;
        public boolean authRequired;
        public boolean pushUnavailable;
        /** Batch refused with 409: preserve queue, re-bootstrap. */
        public boolean needsRebootstrap;
        /** Batch refused with 426: preserve queue, upgrade app. */
        public boolean upgradeRequired;
        /**
         * Due work remains after this run hit the drain bound
         * (20 batches / 1000 ops): the caller must treat the run as
         * transient/incomplete, never as fully synced.
         */
        public boolean moreDueWork;
        public String errorCode;
        public String errorMessage;
        public String requestId;
    }

    private final MukuyuNativeDatabase db;
    private final String accountId;
    private final NativeSyncClient client;

    public OutboxProcessor(MukuyuNativeDatabase db, String accountId, NativeSyncClient client) {
        this.db = db;
        this.accountId = accountId;
        this.client = client;
    }

    /** Recover operations claimed by a process that died mid-push. */
    public int reclaimStaleClaims(long nowMs) {
        String cutoff = SyncTime.format(nowMs - CLAIM_LEASE_MS);
        SupportSQLiteDatabase sql = db.getOpenHelper().getWritableDatabase();
        Cursor cursor = sql.query(
                "SELECT COUNT(*) FROM outbox_operations WHERE account_id = ?"
                        + " AND state = 'in_flight'"
                        + " AND (claimed_at IS NULL OR claimed_at <= ?)",
                new Object[]{accountId, cutoff});
        int count = 0;
        try {
            if (cursor.moveToFirst()) count = cursor.getInt(0);
        } finally {
            cursor.close();
        }
        if (count > 0) {
            // The claim may have reached the server before the process
            // died: stamp the row so OutboxWriter never coalesces a
            // newer edit into it under the same operation id.
            sql.execSQL("UPDATE outbox_operations SET state = 'pending', claimed_at = NULL,"
                            + " last_error_code = 'CLAIM_RECLAIMED',"
                            + " last_error_message = 'A previous send was interrupted;"
                            + " this change will be retried exactly as first sent.',"
                            + " updated_at = ? WHERE account_id = ? AND state = 'in_flight'"
                            + " AND (claimed_at IS NULL OR claimed_at <= ?)",
                    new Object[]{SyncTime.format(nowMs), accountId, cutoff});
        }
        return count;
    }

    /**
     * Push every due operation, batch by batch, until none are due, a
     * transient/auth/unavailable failure stops the run, or the batch
     * bound is hit (remaining work stays queued and counted pending).
     * Draining matters: one batch per sync left every operation past
     * the first 50 — and every dependent of an operation acked in
     * that batch — waiting for the next periodic run.
     */
    public PushOutcome pushDue(String deviceToken, long epoch, String dataScopeVersion,
                               long nowMs) {
        PushOutcome outcome = new PushOutcome();
        reclaimStaleClaims(nowMs);
        java.util.Set<String> locallyDeferred = new java.util.HashSet<String>();
        boolean stoppedEarly = false;
        for (int batchIndex = 0; batchIndex < MAX_BATCHES_PER_RUN; batchIndex++) {
            if (!pushOneBatch(deviceToken, epoch, dataScopeVersion, nowMs,
                    outcome, locallyDeferred)) {
                stoppedEarly = true;
                break;
            }
        }
        outcome.deferred += locallyDeferred.size();
        if (!stoppedEarly) {
            // Drain bound reached with every batch succeeding: if due
            // work still remains (>1000 ops), say so instead of
            // letting the run stamp a full sync.
            outcome.moreDueWork = hasDueWork(nowMs);
            if (outcome.moreDueWork && outcome.errorCode == null) {
                outcome.errorCode = "PUSH_DRAIN_INCOMPLETE";
                outcome.errorMessage = "More changes are still waiting "
                        + "to send; they will continue syncing.";
            }
        }
        return outcome;
    }

    /** Any due (pending/failed, backoff elapsed) operation left? */
    private boolean hasDueWork(long nowMs) {
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT COUNT(*) FROM outbox_operations"
                        + " WHERE account_id = ?"
                        + " AND state IN ('pending', 'failed')"
                        + " AND (next_attempt_at IS NULL"
                        + " OR next_attempt_at <= ?)"
                        + " AND (depends_on IS NULL OR depends_on = ''"
                        + " OR NOT EXISTS (SELECT 1 FROM outbox_operations dep"
                        + " WHERE dep.account_id = outbox_operations.account_id"
                        + " AND dep.operation_id = outbox_operations.depends_on))",
                new Object[]{accountId, SyncTime.format(nowMs)});
        try {
            return cursor.moveToFirst() && cursor.getInt(0) > 0;
        } finally {
            cursor.close();
        }
    }

    /**
     * One batch. Returns true when another batch may make progress
     * (operations were attempted and none failed transiently), false
     * when the run must stop.
     */
    private boolean pushOneBatch(String deviceToken, long epoch, String dataScopeVersion,
                                 long nowMs, PushOutcome outcome,
                                 java.util.Set<String> locallyDeferred) {
        // Fetch well past one batch so dependents of a blocked
        // operation at the head of the queue cannot starve later
        // independent operations in the same run.
        List<OutboxOperationEntity> due =
                db.syncDao().dueOutbox(accountId, SyncTime.format(nowMs),
                        MAX_BATCH_OPERATIONS * 10);
        List<OutboxOperationEntity> batch = new ArrayList<OutboxOperationEntity>();
        int bytes = 0;
        for (OutboxOperationEntity row : due) {
            if (batch.size() >= MAX_BATCH_OPERATIONS) break;
            if (row.dependsOn != null && !row.dependsOn.isEmpty()
                    && db.syncDao().outboxOperation(accountId, row.dependsOn) != null) {
                locallyDeferred.add(row.operationId);
                continue; // dependency not yet acknowledged
            }
            if (!isPayloadParseable(row)) {
                // Never push an empty substitute for a corrupt payload:
                // that could overwrite server fields with nothing.
                if (updateStateGuarded(row, OutboxWriter.STATE_BLOCKED,
                        row.attempts + 1, null, null, "PAYLOAD_CORRUPT",
                        "This queued change could not be read on this device;"
                                + " it is kept here and was not sent.",
                        SyncTime.format(nowMs), false)) {
                    outcome.blocked++;
                    markRowStateIfNoNewer(row, "blocked");
                }
                continue;
            }
            int size = row.payloadJson == null ? 0 : row.payloadJson.length();
            if (!batch.isEmpty() && bytes + size > MAX_BATCH_BYTES) break;
            bytes += size;
            batch.add(row);
        }
        if (batch.isEmpty()) return false;

        String now = SyncTime.format(nowMs);
        List<NativeSyncClient.PushOperation> operations =
                new ArrayList<NativeSyncClient.PushOperation>();
        List<OutboxOperationEntity> claimed = new ArrayList<OutboxOperationEntity>();
        for (OutboxOperationEntity row : batch) {
            // Claim atomically against the exact snapshot being sent:
            // if a newer edit coalesced into this row after the due
            // query, the guard fails and the row is left for the next
            // batch instead of pushing stale content and then acking
            // (deleting) the newer payload under the same id. The
            // state guard also stops two processors claiming one row.
            if (!claim(row, now)) {
                locallyDeferred.add(row.operationId);
                continue;
            }
            claimed.add(row);
            operations.add(toPushOperation(row));
        }
        if (claimed.isEmpty()) return false;
        outcome.attempted += claimed.size();

        List<NativeSyncClient.PushResult> results;
        try {
            results = client.push(deviceToken, epoch, dataScopeVersion, operations);
        } catch (NativeSyncClient.ApiException e) {
            return handleBatchFailure(claimed, e, nowMs, outcome);
        } catch (IOException e) {
            handleTransient(claimed, "NETWORK", "No connection to the school system.", nowMs);
            outcome.transientFailures += claimed.size();
            outcome.errorCode = "NETWORK";
            outcome.errorMessage = "No connection to the school system.";
            return false;
        }

        Map<String, NativeSyncClient.PushResult> resultById =
                new HashMap<String, NativeSyncClient.PushResult>();
        for (NativeSyncClient.PushResult result : results) {
            // First acknowledgement wins: a duplicated result entry
            // must not overwrite a conflict/rejection with a later
            // applied (or vice versa) for the same operation.
            if (result.operationId != null
                    && !resultById.containsKey(result.operationId)) {
                resultById.put(result.operationId, result);
            }
        }
        boolean transientSeen = false;
        for (OutboxOperationEntity row : claimed) {
            NativeSyncClient.PushResult result = resultById.get(row.operationId);
            if (result == null || result.status == null
                    || !isResultForRow(row, result)) {
                // No (matching) acknowledgement: it stays queued. An
                // ack naming a different entity/key must never delete
                // this operation or stamp its row with that version.
                // Draining continues: the retry is future-scheduled,
                // so one unacked operation cannot starve later
                // independent operations in this run.
                scheduleRetry(row, "NO_ACK",
                        "The school system did not confirm this change yet.", nowMs);
                outcome.transientFailures++;
                continue;
            }
            if (applyResult(row, result, nowMs, outcome)) transientSeen = true;
        }
        return !transientSeen;
    }

    private boolean claim(OutboxOperationEntity row, String now) {
        SupportSQLiteDatabase sql = db.getOpenHelper().getWritableDatabase();
        SupportSQLiteStatement statement = sql.compileStatement(
                "UPDATE outbox_operations SET state = 'in_flight', claimed_at = ?,"
                        + " updated_at = ? WHERE account_id = ? AND operation_id = ?"
                        + " AND state IN ('pending', 'failed') AND kind = ?"
                        + " AND payload_json = ? AND depends_on IS ?");
        try {
            statement.bindString(1, now);
            statement.bindString(2, now);
            statement.bindString(3, accountId);
            statement.bindString(4, row.operationId);
            statement.bindString(5, row.kind);
            statement.bindString(6, row.payloadJson == null ? "" : row.payloadJson);
            if (row.dependsOn == null) statement.bindNull(7);
            else statement.bindString(7, row.dependsOn);
            return statement.executeUpdateDelete() == 1;
        } finally {
            closeQuietly(statement);
        }
    }

    /**
     * State transition guarded on the row still holding the exact
     * content that was sent, so a late acknowledgement/retry for an
     * older send can never overwrite, delete or reschedule a newer
     * edit. {@code requireInFlight} is true for post-send transitions.
     */
    private boolean updateStateGuarded(OutboxOperationEntity row, String state,
                                       int attempts, String nextAttemptAt,
                                       String claimedAt, String errorCode,
                                       String errorMessage, String updatedAt,
                                       boolean requireInFlight) {
        SupportSQLiteDatabase sql = db.getOpenHelper().getWritableDatabase();
        SupportSQLiteStatement statement = sql.compileStatement(
                "UPDATE outbox_operations SET state = ?, attempts = ?,"
                        + " next_attempt_at = ?, claimed_at = ?,"
                        + " last_error_code = ?, last_error_message = ?, updated_at = ?"
                        + " WHERE account_id = ? AND operation_id = ? AND kind = ?"
                        + " AND payload_json = ?"
                        + (requireInFlight ? " AND state = 'in_flight'"
                                : " AND state IN ('pending', 'failed')"));
        try {
            bindNullable(statement, 1, state);
            statement.bindLong(2, attempts);
            bindNullable(statement, 3, nextAttemptAt);
            bindNullable(statement, 4, claimedAt);
            bindNullable(statement, 5, errorCode);
            bindNullable(statement, 6, errorMessage);
            bindNullable(statement, 7, updatedAt);
            statement.bindString(8, accountId);
            statement.bindString(9, row.operationId);
            statement.bindString(10, row.kind);
            statement.bindString(11, row.payloadJson == null ? "" : row.payloadJson);
            return statement.executeUpdateDelete() == 1;
        } finally {
            closeQuietly(statement);
        }
    }

    /** SupportSQLiteStatement.close() declares IOException; a failed
     *  close after the guarded update must not mask its result. */
    private static void closeQuietly(SupportSQLiteStatement statement) {
        try {
            statement.close();
        } catch (IOException ignored) {
            // Statement already executed; nothing recoverable here.
        }
    }

    private static void bindNullable(SupportSQLiteStatement statement, int index,
                                     String value) {
        if (value == null) statement.bindNull(index);
        else statement.bindString(index, value);
    }

    /** Ack identity: entity/key, when sent, must match the operation. */
    static boolean isResultForRow(OutboxOperationEntity row,
                                  NativeSyncClient.PushResult result) {
        return (result.entity == null || result.entity.equals(row.entity))
                && (result.key == null || result.key.equals(row.entityKey));
    }

    static boolean isPayloadParseable(OutboxOperationEntity row) {
        if (row.payloadJson == null || row.payloadJson.isEmpty()) {
            return OutboxWriter.KIND_DELETE.equals(row.kind);
        }
        try {
            new JSONObject(row.payloadJson);
            return true;
        } catch (JSONException e) {
            return false;
        }
    }

    /**
     * Effective per-operation status. A {@code duplicate} replay
     * carries the stored first-attempt result: when that attempt was
     * a conflict or rejection (lost response), the replay still has
     * its code/server fields, and treating it as applied would delete
     * the operation and mark the row clean — silently losing the
     * edit. Applied results carry no code.
     */
    static String effectiveStatus(NativeSyncClient.PushResult result) {
        if (!"duplicate".equals(result.status)) return result.status;
        if (result.code == null) return "duplicate";
        if ("deferred".equals(result.code)
                || "retryable".equals(result.code)
                || "rate_limited".equals(result.code)) return "deferred";
        return result.serverVersion != null || result.serverData != null
                ? "conflict" : "rejected";
    }

    /** Returns true when the result is transient (stop draining). */
    private boolean applyResult(final OutboxOperationEntity row,
                                final NativeSyncClient.PushResult result,
                                final long nowMs, PushOutcome outcome) {
        String status = effectiveStatus(result);
        if ("applied".equals(status) || "duplicate".equals(status)) {
            db.runInTransaction(new Runnable() {
                @Override public void run() {
                    deleteSentOperation(row);
                    rebaseDependents(row, result.version, result.hash);
                    markRowAfterAck(row, result.version, result.hash);
                }
            });
            if ("applied".equals(status)) outcome.applied++; else outcome.duplicates++;
            return false;
        } else if ("conflict".equals(status)) {
            final boolean[] transitioned = new boolean[1];
            db.runInTransaction(new Runnable() {
                @Override public void run() {
                    ConflictEntity conflict = new ConflictEntity();
                    conflict.id = row.operationId;
                    conflict.accountId = accountId;
                    conflict.operationId = row.operationId;
                    conflict.entity = row.entity;
                    conflict.entityKey = row.entityKey;
                    conflict.localJson = row.payloadJson;
                    conflict.serverJson =
                            result.serverData == null ? null : result.serverData.toString();
                    conflict.serverVersion = result.serverVersion;
                    conflict.serverHash = result.serverHash;
                    conflict.serverChangedBy = result.serverChangedBy;
                    conflict.state = "open";
                    conflict.createdAt = SyncTime.format(nowMs);
                    db.syncDao().upsertConflict(conflict);
                    transitioned[0] = updateStateGuarded(row,
                            OutboxWriter.STATE_CONFLICTED, row.attempts + 1, null, null,
                            result.code == null ? "VERSION_CONFLICT" : result.code,
                            result.message, SyncTime.format(nowMs), true);
                    if (transitioned[0]) markRowStateIfNoNewer(row, "conflicted");
                }
            });
            outcome.conflicts++;
            return false;
        } else if ("deferred".equals(status)) {
            scheduleRetry(row, result.code == null ? "DEFERRED" : result.code,
                    result.message, nowMs);
            outcome.deferred++;
            outcome.serverDeferred++;
            // Not a drain stop: the retry is future-scheduled, and
            // stopping here let one repeatedly-deferred operation
            // starve every independent operation behind its batch.
            // SyncEngine still flags the run transient for retry.
            return false;
        } else { // rejected or anything unknown: blocked, retained, human reason
            db.runInTransaction(new Runnable() {
                @Override public void run() {
                    if (updateStateGuarded(row, OutboxWriter.STATE_BLOCKED,
                            row.attempts + 1, null, null,
                            result.code == null ? "REJECTED" : result.code,
                            result.message, SyncTime.format(nowMs), true)) {
                        markRowStateIfNoNewer(row, "blocked");
                    }
                }
            });
            outcome.blocked++;
            return false;
        }
    }

    /**
     * Delete the acknowledged operation only if it still holds the
     * exact content that was sent. If it changed (or was already
     * removed), the newer content stays queued under its own state.
     */
    private void deleteSentOperation(OutboxOperationEntity row) {
        SupportSQLiteDatabase sql = db.getOpenHelper().getWritableDatabase();
        SupportSQLiteStatement statement = sql.compileStatement(
                "DELETE FROM outbox_operations WHERE account_id = ?"
                        + " AND operation_id = ? AND state = 'in_flight'"
                        + " AND kind = ? AND payload_json = ?");
        try {
            statement.bindString(1, accountId);
            statement.bindString(2, row.operationId);
            statement.bindString(3, row.kind);
            statement.bindString(4, row.payloadJson == null ? "" : row.payloadJson);
            statement.executeUpdateDelete();
        } finally {
            closeQuietly(statement);
        }
    }

    /**
     * A newer edit chained behind this operation was written against
     * the pre-ack base version. Now that this operation is confirmed
     * applied at {@code version}, rebase the still-unsent dependent
     * onto it so the user's own sequential edits apply cleanly
     * instead of conflicting with each other. Only provably unsent
     * dependents are rebased: changing the base of an operation the
     * server may have seen would change its idempotency payload hash.
     */
    private void rebaseDependents(OutboxOperationEntity row, Long version, String hash) {
        if (version == null) return;
        SupportSQLiteDatabase sql = db.getOpenHelper().getWritableDatabase();
        SupportSQLiteStatement statement = sql.compileStatement(
                "UPDATE outbox_operations SET base_version = ?, base_hash = ?"
                        + " WHERE account_id = ? AND depends_on = ?"
                        + " AND entity = ? AND entity_key = ?"
                        + " AND state = 'pending' AND attempts = 0"
                        + " AND claimed_at IS NULL AND last_error_code IS NULL"
                        + " AND last_error_message IS NULL");
        try {
            statement.bindLong(1, version.longValue());
            bindNullable(statement, 2, hash);
            statement.bindString(3, accountId);
            statement.bindString(4, row.operationId);
            statement.bindString(5, row.entity);
            statement.bindString(6, row.entityKey);
            statement.executeUpdateDelete();
        } finally {
            closeQuietly(statement);
        }
    }

    /** Returns true when another batch may proceed (never on failure). */
    private boolean handleBatchFailure(List<OutboxOperationEntity> batch,
                                       NativeSyncClient.ApiException e, long nowMs,
                                       PushOutcome outcome) {
        outcome.errorCode = e.effectiveCode();
        outcome.errorMessage = e.getMessage();
        outcome.requestId = e.requestId;
        if (e.isAuthFailure()) {
            // Preserve the outbox exactly; online re-login is required.
            // The error stamp marks these rows as possibly-seen, so a
            // newer edit chains behind them instead of mutating them.
            for (OutboxOperationEntity row : batch) {
                updateStateGuarded(row, OutboxWriter.STATE_PENDING, row.attempts,
                        row.nextAttemptAt, null, e.code, e.getMessage(),
                        SyncTime.format(nowMs), true);
            }
            outcome.authRequired = true;
            return false;
        }
        if (e.needsRebootstrap() || e.isUpgradeRequired()) {
            // 409/426 whole-batch refusal: preserve every operation
            // exactly (pending, error-stamped so newer edits chain
            // behind), never block or drop them. The engine resets
            // bootstrap / surfaces upgrade and does not stamp success.
            for (OutboxOperationEntity row : batch) {
                updateStateGuarded(row, OutboxWriter.STATE_PENDING,
                        row.attempts, row.nextAttemptAt, null, e.code,
                        e.getMessage(), SyncTime.format(nowMs), true);
            }
            outcome.needsRebootstrap = e.needsRebootstrap();
            outcome.upgradeRequired = e.isUpgradeRequired();
            return false;
        }
        if (e.isPushUnavailable()) {
            // Push endpoint not built/enabled/refused server-side
            // (403/404/501).
            // Operations stay queued; never reported as applied. Back
            // off briefly so every foreground sync does not re-hit a
            // missing endpoint, without hiding work for long once the
            // server enables push.
            String nextAttempt = SyncTime.format(nowMs + PUSH_UNAVAILABLE_BACKOFF_MS);
            for (OutboxOperationEntity row : batch) {
                updateStateGuarded(row, OutboxWriter.STATE_PENDING, row.attempts,
                        nextAttempt, null, e.code, e.getMessage(),
                        SyncTime.format(nowMs), true);
            }
            outcome.pushUnavailable = true;
            return false;
        }
        if (e.retryable || e.httpStatus >= 500 || e.httpStatus == 429) {
            long floorMs = e.retryAfterSeconds > 0
                    ? Math.min(MAX_RETRY_AFTER_MS, e.retryAfterSeconds * 1000L) : 0;
            for (OutboxOperationEntity row : batch) {
                scheduleRetry(row, e.code, e.getMessage(), nowMs, floorMs);
            }
            outcome.transientFailures += batch.size();
            return false;
        }
        // Whole-request validation/protocol failure: block with reason.
        for (OutboxOperationEntity row : batch) {
            if (updateStateGuarded(row, OutboxWriter.STATE_BLOCKED, row.attempts + 1,
                    null, null, e.code, e.getMessage(), SyncTime.format(nowMs), true)) {
                markRowStateIfNoNewer(row, "blocked");
            }
            outcome.blocked++;
        }
        return false;
    }

    private void handleTransient(List<OutboxOperationEntity> batch, String code,
                                 String message, long nowMs) {
        for (OutboxOperationEntity row : batch) scheduleRetry(row, code, message, nowMs);
    }

    private void scheduleRetry(OutboxOperationEntity row, String code, String message,
                               long nowMs) {
        scheduleRetry(row, code, message, nowMs, 0);
    }

    private void scheduleRetry(OutboxOperationEntity row, String code, String message,
                               long nowMs, long floorMs) {
        int attempts = row.attempts + 1;
        long delay = Math.max(floorMs,
                SyncBackoff.jitteredDelayMs(attempts, row.operationId));
        updateStateGuarded(row, OutboxWriter.STATE_FAILED, attempts,
                SyncTime.format(nowMs + delay), null, code, message,
                SyncTime.format(nowMs), true);
    }

    private NativeSyncClient.PushOperation toPushOperation(OutboxOperationEntity row) {
        NativeSyncClient.PushOperation op = new NativeSyncClient.PushOperation();
        op.operationId = row.operationId;
        op.entity = row.entity;
        op.kind = row.kind;
        op.key = row.entityKey;
        op.baseVersion = baseVersionForWire(row.baseVersion);
        op.baseHash = baseHashForWire(row.baseHash);
        op.data = extractData(row.payloadJson);
        if (row.dependsOn != null && !row.dependsOn.isEmpty()) op.dependsOn.add(row.dependsOn);
        op.clientCreatedAt = row.clientCreatedAt;
        return op;
    }

    /**
     * Wire form of the base version: the server contract requires a
     * non-negative integer (0 = create / no base row) and rejects a
     * JSON null per-operation, which would block every offline create
     * forever. Deterministic, so retries hash identically.
     */
    static Long baseVersionForWire(Long baseVersion) {
        return baseVersion == null ? Long.valueOf(0L) : baseVersion;
    }

    /**
     * Wire form of the base hash: the server accepts only a lowercase
     * SHA-256 hex string or null. A malformed stored hash (legacy
     * import) is sent as null rather than rejected per-operation;
     * version comparison still guards against stale bases.
     */
    static String baseHashForWire(String baseHash) {
        if (baseHash == null || baseHash.length() != 64) return null;
        for (int i = 0; i < baseHash.length(); i++) {
            char c = baseHash.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return null;
        }
        return baseHash;
    }

    /**
     * Outbox payload is the full-row data object. Legacy-imported rows
     * (A3) wrap it in a contract-shaped envelope with a data member;
     * unwrap those so both generations push identically.
     */
    static JSONObject extractData(String payloadJson) {
        if (payloadJson == null || payloadJson.isEmpty()) return new JSONObject();
        try {
            JSONObject parsed = new JSONObject(payloadJson);
            JSONObject data = parsed.optJSONObject("data");
            if (data != null && parsed.has("operationId") && parsed.has("entity")) {
                return data;
            }
            return parsed;
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    /**
     * Record an acknowledgement on the local row. The server
     * version/hash always advance to the acked values, but the row is
     * marked clean only when no operation for the same record remains
     * queued: an ack for an older send must not clean (and thereby
     * expose to pull overwrite) a newer edit still waiting to push.
     */
    private void markRowAfterAck(OutboxOperationEntity row, Long version, String hash) {
        SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(row.entity);
        if (def == null || !def.isMapped() || def.pkColumns.length == 0) return;
        String[] keyParts = SyncEntityRegistry.parseEntityKey(row.entityKey);
        if (keyParts.length < def.pkColumns.length) return;
        String remaining = latestRemainingState(row);
        String syncState = remaining == null ? "clean"
                : OutboxWriter.STATE_CONFLICTED.equals(remaining) ? "conflicted"
                : OutboxWriter.STATE_BLOCKED.equals(remaining) ? "blocked"
                : "pending";
        StringBuilder sql = new StringBuilder("UPDATE ").append(def.table)
                .append(" SET sync_state = ?, last_synced_at = ?");
        List<Object> args = new ArrayList<Object>();
        args.add(syncState);
        args.add(SyncTime.nowIso());
        if (version != null) {
            sql.append(", server_version = ?");
            args.add(version);
        }
        if (hash != null) {
            sql.append(", server_hash = ?, base_hash = ?");
            args.add(hash);
            args.add(hash);
        }
        sql.append(" WHERE account_id = ?");
        args.add(accountId);
        appendPk(def, keyParts, sql, args);
        db.getOpenHelper().getWritableDatabase().execSQL(sql.toString(), args.toArray());
    }

    /** State of the newest operation still queued for this record, or null. */
    private String latestRemainingState(OutboxOperationEntity row) {
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT state FROM outbox_operations WHERE account_id = ?"
                        + " AND entity = ? AND entity_key = ? ORDER BY seq DESC LIMIT 1",
                new Object[]{accountId, row.entity, row.entityKey});
        try {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        } finally {
            cursor.close();
        }
    }

    /**
     * Mark the row conflicted/blocked for this operation only when no
     * newer operation for the same record is queued behind it; the
     * newer edit's pending state must not be overwritten by an older
     * operation's outcome.
     */
    private void markRowStateIfNoNewer(OutboxOperationEntity row, String state) {
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT COUNT(*) FROM outbox_operations WHERE account_id = ?"
                        + " AND entity = ? AND entity_key = ? AND seq > ?",
                new Object[]{accountId, row.entity, row.entityKey, row.seq});
        boolean newerExists;
        try {
            newerExists = cursor.moveToFirst() && cursor.getInt(0) > 0;
        } finally {
            cursor.close();
        }
        if (!newerExists) markRowState(row, state);
    }

    private void markRowState(OutboxOperationEntity row, String state) {
        SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(row.entity);
        if (def == null || !def.isMapped() || def.pkColumns.length == 0) return;
        String[] keyParts = SyncEntityRegistry.parseEntityKey(row.entityKey);
        if (keyParts.length < def.pkColumns.length) return;
        StringBuilder sql = new StringBuilder("UPDATE ").append(def.table)
                .append(" SET sync_state = ? WHERE account_id = ?");
        List<Object> args = new ArrayList<Object>();
        args.add(state);
        args.add(accountId);
        appendPk(def, keyParts, sql, args);
        db.getOpenHelper().getWritableDatabase().execSQL(sql.toString(), args.toArray());
    }

    private void appendPk(SyncEntityRegistry.EntityDef def, String[] keyParts,
                          StringBuilder sql, List<Object> args) {
        for (int i = 0; i < def.pkColumns.length; i++) {
            sql.append(" AND ").append(def.pkColumns[i]).append(" = ?");
            String value = keyParts[i];
            if ("grading_bands".equals(def.entity) && i == 0) {
                value = RowApplier.gradingBandId(value);
            }
            args.add(value);
        }
    }
}
