package com.mukuyujuniorschool.portal.conflicts;


import android.database.Cursor;
import androidx.sqlite.db.SupportSQLiteDatabase;
import com.mukuyujuniorschool.portal.structured.ConflictEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.OutboxOperationEntity;
import com.mukuyujuniorschool.portal.sync.NativeSyncClient;
import com.mukuyujuniorschool.portal.sync.OutboxWriter;
import com.mukuyujuniorschool.portal.sync.RowApplier;
import com.mukuyujuniorschool.portal.sync.SyncEntityRegistry;
import com.mukuyujuniorschool.portal.sync.SyncTime;
import java.util.List;
import org.json.JSONObject;

/**
 * A8 conflict resolution + retry, on top of the A5 sync engine.
 *
 * Keep mine: the local value is re-queued as a push operation based on
 * the server version/hash from the conflict, so the next push (S7
 * contract, flag + server capability gated in SyncEngine) applies it
 * on top of the current server row instead of conflicting again. A
 * fresh operation UUID is minted: the conflicted attempt may already
 * be in the server idempotency ledger and rebasing changes the
 * payload, so reusing its ID would be rejected as key reuse.
 *
 * Use school system: the server row is applied locally through the A5
 * RowApplier allow-list, the queued local operation is discarded, and
 * the conflict is marked resolved. A server delete tombstones the
 * local row. Nothing is silently overwritten without this choice.
 *
 * Flag-gated/inert: nothing constructs this in production yet; the
 * shell (A6) wires it when provisioning (A7) enables native sync.
 */
public final class ConflictResolver {
    public static final class Counts {
        public int pending;
        public int failed;
        public int conflicts;
        public int blocked;
    }

    private final MukuyuNativeDatabase db;
    private final String accountId;
    private final String schoolId;

    public ConflictResolver(MukuyuNativeDatabase db, String accountId, String schoolId) {
        this.db = db;
        this.accountId = accountId;
        this.schoolId = schoolId == null ? "" : schoolId;
    }

    public Counts counts() {
        Counts counts = new Counts();
        counts.pending = db.syncDao().outboxCountByState(accountId, OutboxWriter.STATE_PENDING)
                + db.syncDao().outboxCountByState(accountId, OutboxWriter.STATE_IN_FLIGHT);
        counts.failed = db.syncDao().outboxCountByState(accountId, OutboxWriter.STATE_FAILED);
        counts.blocked = db.syncDao().outboxCountByState(accountId, OutboxWriter.STATE_BLOCKED);
        counts.conflicts = openConflicts(500, 0).size();
        return counts;
    }

    public List<ConflictEntity> openConflicts(int limit, int offset) {
        return db.syncDao().openConflictsPage(accountId, limit, offset);
    }

    /**
     * Prepare every waiting change to send NOW: failed operations go
     * back to pending and any backoff (next_attempt_at) on pending or
     * failed operations is cleared, so the next sync run sends them
     * immediately. Waiting (pending) is not failed — "Retry sending
     * now" must send waiting changes too (Ian, 2026-12-21: 1 waiting,
     * retry toasted "No failed changes to retry"). Returns how many
     * operations are ready to send. Blocked/conflicted operations are
     * untouched: they need a decision, not a retry.
     */
    public int prepareSendNow() {
        final int[] ready = new int[1];
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                SupportSQLiteDatabase sql = writable();
                String now = SyncTime.nowIso();
                sql.execSQL("UPDATE outbox_operations SET state = 'pending',"
                                + " next_attempt_at = NULL, claimed_at = NULL,"
                                + " updated_at = ? WHERE account_id = ?"
                                + " AND state = 'failed'",
                        new Object[]{now, accountId});
                sql.execSQL("UPDATE outbox_operations"
                                + " SET next_attempt_at = NULL, updated_at = ?"
                                + " WHERE account_id = ? AND state = 'pending'"
                                + " AND next_attempt_at IS NOT NULL",
                        new Object[]{now, accountId});
                Cursor cursor = sql.query(
                        "SELECT COUNT(*) FROM outbox_operations"
                                + " WHERE account_id = ? AND state = 'pending'",
                        new Object[]{accountId});
                try {
                    ready[0] = cursor.moveToFirst() ? cursor.getInt(0) : 0;
                } finally {
                    cursor.close();
                }
            }
        });
        return ready[0];
    }

    /** Re-queue failed operations for immediate retry. Returns how many. */
    public int retryFailed() {
        final int[] moved = new int[1];
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                SupportSQLiteDatabase sql = writable();
                Cursor cursor = sql.query(
                        "SELECT COUNT(*) FROM outbox_operations WHERE account_id = ?"
                                + " AND state = 'failed'",
                        new Object[]{accountId});
                try {
                    moved[0] = cursor.moveToFirst() ? cursor.getInt(0) : 0;
                } finally {
                    cursor.close();
                }
                if (moved[0] > 0) {
                    sql.execSQL("UPDATE outbox_operations SET state = 'pending',"
                                    + " next_attempt_at = NULL, claimed_at = NULL,"
                                    + " updated_at = ? WHERE account_id = ? AND state = 'failed'",
                            new Object[]{SyncTime.nowIso(), accountId});
                }
            }
        });
        return moved[0];
    }

    /**
     * Keep the local value: rebase the EARLIEST queued operation for
     * the record on the server row, under a fresh operation ID,
     * preserving its kind (a queued delete stays a delete) and
     * payload; later queued edits stay chained behind it. This covers
     * pull-side conflicts (no operationId) where queued work exists:
     * minting a new upsert from the local row would duplicate the
     * queue and silently turn a delete into an upsert. An in-flight
     * operation cannot be rebased (it may already be on the wire):
     * fail loudly instead of mutating it.
     */
    public void keepMine(final ConflictEntity conflict) {
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                java.util.List<OutboxOperationEntity> queued =
                        queuedOpsFor(conflict);
                OutboxOperationEntity op = null;
                if (!queued.isEmpty()) {
                    op = queued.get(0);
                } else if (conflict.operationId != null
                        && !conflict.operationId.isEmpty()) {
                    op = db.syncDao().outboxOperation(accountId,
                            conflict.operationId);
                }
                if (op != null) {
                    if (OutboxWriter.STATE_IN_FLIGHT.equals(op.state)) {
                        throw new IllegalStateException(
                                "This change is being sent right now. "
                                + "Wait for sync to finish, then review "
                                + "it again.");
                    }
                    // Fresh operation ID: the conflicted attempt may
                    // already be in the server idempotency ledger, and
                    // rebasing changes the payload (base version/hash),
                    // so reusing the ID would be rejected as
                    // IDEMPOTENCY_KEY_REUSE and strand the edit.
                    // Dependents chained behind it follow the new ID.
                    // Kind and payload are untouched (delete stays
                    // delete).
                    String newOperationId = java.util.UUID.randomUUID().toString();
                    writable().execSQL(
                            "UPDATE outbox_operations SET operation_id = ?,"
                                    + " state = 'pending', attempts = 0,"
                                    + " base_version = ?, base_hash = ?,"
                                    + " next_attempt_at = NULL, claimed_at = NULL,"
                                    + " last_error_code = NULL, last_error_message = NULL,"
                                    + " updated_at = ?"
                                    + " WHERE account_id = ? AND operation_id = ?",
                            new Object[]{newOperationId,
                                    conflict.serverVersion, conflict.serverHash,
                                    SyncTime.nowIso(), accountId, op.operationId});
                    writable().execSQL(
                            "UPDATE outbox_operations SET depends_on = ?"
                                    + " WHERE account_id = ? AND depends_on = ?",
                            new Object[]{newOperationId, accountId,
                                    op.operationId});
                    // The conflict record may name a later operation;
                    // it is superseded by the rebased earliest one.
                    if (conflict.operationId != null
                            && !conflict.operationId.isEmpty()
                            && !conflict.operationId.equals(op.operationId)) {
                        writable().execSQL(
                                "UPDATE outbox_operations SET state = 'pending',"
                                        + " next_attempt_at = NULL,"
                                        + " claimed_at = NULL, updated_at = ?"
                                        + " WHERE account_id = ?"
                                        + " AND operation_id = ?"
                                        + " AND state = 'conflicted'",
                                new Object[]{SyncTime.nowIso(), accountId,
                                        conflict.operationId});
                    }
                } else {
                    // Pull-side conflict, nothing queued: re-send the
                    // local row as a fresh upsert.
                    JSONObject data = localRowData(conflict);
                    if (data == null) {
                        throw new IllegalStateException(
                                "This record can no longer be re-sent from this device. "
                                        + "Use the school system version, then edit it again.");
                    }
                    new OutboxWriter(db, accountId, schoolId).enqueue(
                            conflict.entity, OutboxWriter.KIND_UPSERT, conflict.entityKey,
                            data, conflict.serverVersion, conflict.serverHash, null, null);
                }
                markRowState(conflict, "pending");
                resolve(conflict);
            }
        });
    }

    /**
     * Queued operations for the conflict's record, earliest first
     * (seq order). Includes every non-terminal state so in-flight
     * work is seen and refused, never silently rebased/discarded.
     */
    private java.util.List<OutboxOperationEntity> queuedOpsFor(
            ConflictEntity conflict) {
        java.util.List<OutboxOperationEntity> ops =
                new java.util.ArrayList<OutboxOperationEntity>();
        Cursor cursor = writable().query(
                "SELECT operation_id FROM outbox_operations"
                        + " WHERE account_id = ? AND entity = ?"
                        + " AND entity_key = ?"
                        + " AND state IN ('pending','in_flight','failed',"
                        + "'conflicted','blocked')"
                        + " ORDER BY seq ASC",
                new Object[]{accountId, conflict.entity,
                        conflict.entityKey});
        try {
            while (cursor.moveToNext()) {
                OutboxOperationEntity op = db.syncDao().outboxOperation(
                        accountId, cursor.getString(0));
                if (op != null) ops.add(op);
            }
        } finally {
            cursor.close();
        }
        return ops;
    }

    /** Use the school system version locally and discard the local change. */
    public void useServer(final ConflictEntity conflict) {
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                boolean pullConflict = conflict.operationId == null
                        || conflict.operationId.isEmpty();
                java.util.List<OutboxOperationEntity> queued =
                        queuedOpsFor(conflict);
                for (OutboxOperationEntity op : queued) {
                    if (OutboxWriter.STATE_IN_FLIGHT.equals(op.state)) {
                        throw new IllegalStateException(
                                "This change is being sent right now. "
                                + "Wait for sync to finish, then review "
                                + "it again.");
                    }
                }
                if (!pullConflict) {
                // Never silently discard a newer queued edit for the
                // same row: only the conflicted operation itself is
                // the user's to discard here. (Pull-side conflicts
                // have no named operation: choosing the school
                // version discards the queued local edits for the
                // record, which is exactly the choice being made.)
                Cursor newer = writable().query(
                        "SELECT COUNT(*) FROM outbox_operations"
                                + " WHERE account_id = ? AND entity = ?"
                                + " AND entity_key = ? AND operation_id != ?"
                                + " AND state IN ('pending','in_flight',"
                                + "'failed','conflicted','blocked')",
                        new Object[]{accountId, conflict.entity,
                                conflict.entityKey,
                                conflict.operationId == null
                                        ? "" : conflict.operationId});
                try {
                    if (newer.moveToFirst() && newer.getInt(0) > 0) {
                        throw new IllegalStateException(
                                "A newer change to this record is still"
                                        + " waiting to sync. Sync or review"
                                        + " it before using the school"
                                        + " system version.");
                    }
                } finally {
                    newer.close();
                }
                }
                try {
                    if (conflict.serverJson == null) {
                        tombstone(conflict);
                    } else {
                        JSONObject data = new JSONObject(conflict.serverJson);
                        fillKeyFields(conflict, data);
                        NativeSyncClient.PullChange change = new NativeSyncClient.PullChange();
                        change.entity = conflict.entity;
                        change.key = conflict.entityKey;
                        change.op = "upsert";
                        change.version = conflict.serverVersion;
                        change.data = data;
                        // Explicit user choice: overwrite the dirty
                        // local row (a pull must not, this must).
                        // Server data may be partial, so the server
                        // hash is stored as base identity without
                        // hash-verifying the merged row.
                        new RowApplier(db, accountId, schoolId)
                                .applyServerResolution(change,
                                        conflict.serverHash);
                    }
                } catch (Exception e) {
                    throw new IllegalStateException(
                            "Could not apply the school system version: " + e.getMessage(), e);
                }
                if (pullConflict) {
                    // Discard every queued local edit for the record;
                    // dependents of a discarded op are in the same
                    // record queue and go with it.
                    for (OutboxOperationEntity op : queued) {
                        db.syncDao().deleteOutbox(accountId, op.operationId);
                    }
                } else {
                    db.syncDao().deleteOutbox(accountId, conflict.operationId);
                }
                resolve(conflict);
            }
        });
    }

    private void resolve(ConflictEntity conflict) {
        conflict.state = "resolved";
        conflict.resolvedAt = SyncTime.nowIso();
        db.syncDao().upsertConflict(conflict);
    }

    private void fillKeyFields(ConflictEntity conflict, JSONObject data) throws Exception {
        SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(conflict.entity);
        if (def == null) return;
        String[] parts = SyncEntityRegistry.parseEntityKey(conflict.entityKey);
        for (int i = 0; i < def.keyFields.length && i < parts.length; i++) {
            if (!data.has(def.keyFields[i])) data.put(def.keyFields[i], parts[i]);
        }
    }

    private void tombstone(ConflictEntity conflict) {
        SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(conflict.entity);
        if (def == null || !def.isMapped() || def.pkColumns.length == 0) return;
        String[] parts = SyncEntityRegistry.parseEntityKey(conflict.entityKey);
        StringBuilder sql = new StringBuilder("UPDATE ").append(def.table)
                .append(" SET is_tombstone = 1, sync_state = 'clean' WHERE account_id = ?");
        Object[] args = new Object[parts.length + 1];
        args[0] = accountId;
        for (int i = 0; i < def.pkColumns.length && i < parts.length; i++) {
            sql.append(" AND ").append(def.pkColumns[i]).append(" = ?");
            args[i + 1] = parts[i];
        }
        writable().execSQL(sql.toString(), args);
    }

    private void markRowState(ConflictEntity conflict, String state) {
        SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(conflict.entity);
        if (def == null || !def.isMapped() || def.pkColumns.length == 0) return;
        String[] parts = SyncEntityRegistry.parseEntityKey(conflict.entityKey);
        StringBuilder sql = new StringBuilder("UPDATE ").append(def.table)
                .append(" SET sync_state = ? WHERE account_id = ?");
        Object[] args = new Object[parts.length + 2];
        args[0] = state;
        args[1] = accountId;
        for (int i = 0; i < def.pkColumns.length && i < parts.length; i++) {
            sql.append(" AND ").append(def.pkColumns[i]).append(" = ?");
            args[i + 2] = parts[i];
        }
        writable().execSQL(sql.toString(), args);
    }

    /**
     * Rebuild a full-row payload from the local table for the entities
     * Phase 2 edits offline. Returns null for anything else (fail
     * closed rather than pushing a partial row).
     */
    private JSONObject localRowData(ConflictEntity conflict) {
        String[][] columns;
        if ("marks".equals(conflict.entity)) {
            columns = new String[][]{
                    {"learner_id", "learnerId"}, {"subject_id", "subjectId"},
                    {"exam_id", "examId"}, {"score", "score"}, {"year_id", "yearId"},
                    {"term_id", "termId"}, {"grade_id", "gradeId"},
                    {"stream_id", "streamId"}, {"status", "status"}};
        } else if ("daily_attendance".equals(conflict.entity)) {
            columns = new String[][]{
                    {"learner_id", "learnerId"}, {"attendance_date", "attendanceDate"},
                    {"grade_id", "gradeId"}, {"stream_id", "streamId"},
                    {"status", "status"}, {"note", "note"}};
        } else if ("learners".equals(conflict.entity)) {
            columns = new String[][]{
                    {"id", "id"}, {"full_name", "fullName"}, {"grade_id", "gradeId"},
                    {"stream_id", "streamId"}, {"status", "status"},
                    {"admission_number", "admissionNumber"}, {"gender", "gender"}};
        } else {
            return null;
        }
        SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(conflict.entity);
        String[] parts = SyncEntityRegistry.parseEntityKey(conflict.entityKey);
        StringBuilder select = new StringBuilder("SELECT ");
        for (int i = 0; i < columns.length; i++) {
            if (i > 0) select.append(", ");
            select.append(columns[i][0]);
        }
        select.append(" FROM ").append(def.table).append(" WHERE account_id = ?");
        Object[] args = new Object[parts.length + 1];
        args[0] = accountId;
        for (int i = 0; i < def.pkColumns.length && i < parts.length; i++) {
            select.append(" AND ").append(def.pkColumns[i]).append(" = ?");
            args[i + 1] = parts[i];
        }
        Cursor cursor = writable().query(select.toString(), args);
        try {
            if (!cursor.moveToFirst()) return null;
            JSONObject data = new JSONObject();
            for (int i = 0; i < columns.length; i++) {
                if (cursor.isNull(i)) {
                    data.put(columns[i][1], JSONObject.NULL);
                } else if ("score".equals(columns[i][1])) {
                    data.put(columns[i][1], cursor.getDouble(i));
                } else {
                    data.put(columns[i][1], cursor.getString(i));
                }
            }
            return data;
        } catch (Exception e) {
            return null;
        } finally {
            cursor.close();
        }
    }

    private SupportSQLiteDatabase writable() {
        return db.getOpenHelper().getWritableDatabase();
    }
}
