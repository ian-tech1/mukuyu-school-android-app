package com.mukuyujuniorschool.portal.sync;

import android.database.Cursor;
import androidx.sqlite.db.SupportSQLiteDatabase;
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
 * auth failure -> operations preserved untouched for online re-login.
 * Operation UUIDs are stable across retries, so a lost response replays
 * as a server-side duplicate, not a second record.
 */
public final class OutboxProcessor {
    static final int MAX_BATCH_OPERATIONS = 50;
    static final int MAX_BATCH_BYTES = 512 * 1024;
    /** Claim lease: an in_flight row older than this is reclaimable. */
    static final long CLAIM_LEASE_MS = 10 * 60 * 1000L;

    public static final class PushOutcome {
        public int attempted;
        public int applied;
        public int duplicates;
        public int conflicts;
        public int blocked;
        public int deferred;
        public int transientFailures;
        public boolean authRequired;
        public boolean pushUnavailable;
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
            sql.execSQL("UPDATE outbox_operations SET state = 'pending', claimed_at = NULL,"
                            + " updated_at = ? WHERE account_id = ? AND state = 'in_flight'"
                            + " AND (claimed_at IS NULL OR claimed_at <= ?)",
                    new Object[]{SyncTime.format(nowMs), accountId, cutoff});
        }
        return count;
    }

    public PushOutcome pushDue(String deviceToken, long epoch, String dataScopeVersion,
                               long nowMs) {
        PushOutcome outcome = new PushOutcome();
        reclaimStaleClaims(nowMs);
        List<OutboxOperationEntity> due =
                db.syncDao().dueOutbox(accountId, SyncTime.format(nowMs), MAX_BATCH_OPERATIONS * 2);
        List<OutboxOperationEntity> batch = new ArrayList<OutboxOperationEntity>();
        int bytes = 0;
        for (OutboxOperationEntity row : due) {
            if (batch.size() >= MAX_BATCH_OPERATIONS) break;
            if (row.dependsOn != null && !row.dependsOn.isEmpty()
                    && db.syncDao().outboxOperation(accountId, row.dependsOn) != null) {
                outcome.deferred++;
                continue; // dependency not yet acknowledged
            }
            int size = row.payloadJson == null ? 0 : row.payloadJson.length();
            if (!batch.isEmpty() && bytes + size > MAX_BATCH_BYTES) break;
            bytes += size;
            batch.add(row);
        }
        if (batch.isEmpty()) return outcome;

        String now = SyncTime.format(nowMs);
        List<NativeSyncClient.PushOperation> operations =
                new ArrayList<NativeSyncClient.PushOperation>();
        Map<String, OutboxOperationEntity> byId = new HashMap<String, OutboxOperationEntity>();
        for (OutboxOperationEntity row : batch) {
            db.syncDao().updateOutboxState(accountId, row.operationId,
                    OutboxWriter.STATE_IN_FLIGHT, row.attempts, row.nextAttemptAt, now,
                    row.lastErrorCode, row.lastErrorMessage, now);
            operations.add(toPushOperation(row));
            byId.put(row.operationId, row);
        }
        outcome.attempted = batch.size();

        List<NativeSyncClient.PushResult> results;
        try {
            results = client.push(deviceToken, epoch, dataScopeVersion, operations);
        } catch (NativeSyncClient.ApiException e) {
            handleBatchFailure(batch, e, nowMs, outcome);
            return outcome;
        } catch (IOException e) {
            handleTransient(batch, "NETWORK", "No connection to the school system.", nowMs);
            outcome.transientFailures = batch.size();
            outcome.errorCode = "NETWORK";
            outcome.errorMessage = "No connection to the school system.";
            return outcome;
        }

        Map<String, NativeSyncClient.PushResult> resultById =
                new HashMap<String, NativeSyncClient.PushResult>();
        for (NativeSyncClient.PushResult result : results) {
            if (result.operationId != null) resultById.put(result.operationId, result);
        }
        for (OutboxOperationEntity row : batch) {
            NativeSyncClient.PushResult result = resultById.get(row.operationId);
            if (result == null || result.status == null) {
                // No acknowledgement for this operation: it stays queued.
                scheduleRetry(row, "NO_ACK",
                        "The school system did not confirm this change yet.", nowMs);
                outcome.transientFailures++;
                continue;
            }
            applyResult(row, result, nowMs, outcome);
        }
        return outcome;
    }

    private void applyResult(OutboxOperationEntity row, NativeSyncClient.PushResult result,
                             long nowMs, PushOutcome outcome) {
        String status = result.status;
        if ("applied".equals(status) || "duplicate".equals(status)) {
            db.runInTransaction(new Runnable() {
                @Override public void run() {
                    db.syncDao().deleteOutbox(accountId, row.operationId);
                    markRowClean(row, result.version, result.hash);
                }
            });
            if ("applied".equals(status)) outcome.applied++; else outcome.duplicates++;
        } else if ("conflict".equals(status)) {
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
                    db.syncDao().updateOutboxState(accountId, row.operationId,
                            OutboxWriter.STATE_CONFLICTED, row.attempts + 1, null, null,
                            result.code == null ? "VERSION_CONFLICT" : result.code,
                            result.message, SyncTime.format(nowMs));
                    markRowState(row, "conflicted");
                }
            });
            outcome.conflicts++;
        } else if ("deferred".equals(status)) {
            scheduleRetry(row, result.code == null ? "DEFERRED" : result.code,
                    result.message, nowMs);
            outcome.deferred++;
        } else { // rejected or anything unknown: blocked, retained, human reason
            db.runInTransaction(new Runnable() {
                @Override public void run() {
                    db.syncDao().updateOutboxState(accountId, row.operationId,
                            OutboxWriter.STATE_BLOCKED, row.attempts + 1, null, null,
                            result.code == null ? "REJECTED" : result.code,
                            result.message, SyncTime.format(nowMs));
                    markRowState(row, "blocked");
                }
            });
            outcome.blocked++;
        }
    }

    private void handleBatchFailure(List<OutboxOperationEntity> batch,
                                    NativeSyncClient.ApiException e, long nowMs,
                                    PushOutcome outcome) {
        outcome.errorCode = e.code;
        outcome.errorMessage = e.getMessage();
        outcome.requestId = e.requestId;
        if (e.isAuthFailure()) {
            // Preserve the outbox exactly; online re-login is required.
            for (OutboxOperationEntity row : batch) {
                db.syncDao().updateOutboxState(accountId, row.operationId,
                        OutboxWriter.STATE_PENDING, row.attempts, row.nextAttemptAt, null,
                        e.code, e.getMessage(), SyncTime.format(nowMs));
            }
            outcome.authRequired = true;
            return;
        }
        if ("NOT_FOUND".equals(e.code) || "SYNC_DISABLED".equals(e.code)
                || e.httpStatus == 404 || e.httpStatus == 501) {
            // Push endpoint not built/enabled server-side yet (S7).
            // Operations stay queued; never reported as applied.
            for (OutboxOperationEntity row : batch) {
                db.syncDao().updateOutboxState(accountId, row.operationId,
                        OutboxWriter.STATE_PENDING, row.attempts, row.nextAttemptAt, null,
                        e.code, e.getMessage(), SyncTime.format(nowMs));
            }
            outcome.pushUnavailable = true;
            return;
        }
        if (e.retryable || e.httpStatus >= 500 || e.httpStatus == 429) {
            long floorMs = e.retryAfterSeconds > 0 ? e.retryAfterSeconds * 1000L : 0;
            for (OutboxOperationEntity row : batch) {
                scheduleRetry(row, e.code, e.getMessage(), nowMs, floorMs);
            }
            outcome.transientFailures = batch.size();
            return;
        }
        // Whole-request validation/protocol failure: block with reason.
        for (OutboxOperationEntity row : batch) {
            db.syncDao().updateOutboxState(accountId, row.operationId,
                    OutboxWriter.STATE_BLOCKED, row.attempts + 1, null, null,
                    e.code, e.getMessage(), SyncTime.format(nowMs));
            outcome.blocked++;
        }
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
        db.syncDao().updateOutboxState(accountId, row.operationId,
                OutboxWriter.STATE_FAILED, attempts,
                SyncTime.format(nowMs + delay), null, code, message,
                SyncTime.format(nowMs));
    }

    private NativeSyncClient.PushOperation toPushOperation(OutboxOperationEntity row) {
        NativeSyncClient.PushOperation op = new NativeSyncClient.PushOperation();
        op.operationId = row.operationId;
        op.entity = row.entity;
        op.kind = row.kind;
        op.key = row.entityKey;
        op.baseVersion = row.baseVersion;
        op.baseHash = row.baseHash;
        op.data = extractData(row.payloadJson);
        if (row.dependsOn != null && !row.dependsOn.isEmpty()) op.dependsOn.add(row.dependsOn);
        op.clientCreatedAt = row.clientCreatedAt;
        return op;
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

    private void markRowClean(OutboxOperationEntity row, Long version, String hash) {
        SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(row.entity);
        if (def == null || !def.isMapped() || def.pkColumns.length == 0) return;
        String[] keyParts = SyncEntityRegistry.parseEntityKey(row.entityKey);
        if (keyParts.length < def.pkColumns.length) return;
        StringBuilder sql = new StringBuilder("UPDATE ").append(def.table)
                .append(" SET sync_state = 'clean', last_synced_at = ?");
        List<Object> args = new ArrayList<Object>();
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
