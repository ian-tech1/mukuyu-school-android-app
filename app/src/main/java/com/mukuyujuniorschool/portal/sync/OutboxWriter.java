package com.mukuyujuniorschool.portal.sync;

import android.database.Cursor;
import androidx.sqlite.db.SupportSQLiteDatabase;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.OutboxOperationEntity;
import java.util.UUID;
import org.json.JSONObject;

/**
 * Durable outbox writes (design section 7). The data change and the
 * outbox row must commit in the same Room transaction: callers pass the
 * local mutation as a Runnable executed inside that transaction, so a
 * crash cannot produce one without the other.
 *
 * Coalescing: an unsent upsert for the same record replaces the payload
 * and retains the operation UUID, sequence and base version/hash (the
 * idempotency key the server may already have seen is never recycled
 * for different content once sent; in_flight rows are not coalesced).
 * Create-then-delete before send cancels both. Ordering uses the
 * persisted per-device sequence, never the wall clock.
 */
public final class OutboxWriter {
    public static final String KIND_UPSERT = "upsert";
    public static final String KIND_DELETE = "delete";
    public static final String STATE_PENDING = "pending";
    public static final String STATE_IN_FLIGHT = "in_flight";
    public static final String STATE_BLOCKED = "blocked";
    public static final String STATE_FAILED = "failed";
    public static final String STATE_CONFLICTED = "conflicted";

    private final MukuyuNativeDatabase db;
    private final String accountId;
    private final String schoolId;

    public OutboxWriter(MukuyuNativeDatabase db, String accountId, String schoolId) {
        this.db = db;
        this.accountId = accountId;
        this.schoolId = schoolId == null ? "" : schoolId;
    }

    public static final class EnqueueResult {
        /** Operation id, or null when create+delete cancelled out. */
        public final String operationId;
        public final boolean coalesced;
        public final boolean cancelled;

        EnqueueResult(String operationId, boolean coalesced, boolean cancelled) {
            this.operationId = operationId;
            this.coalesced = coalesced;
            this.cancelled = cancelled;
        }
    }

    /**
     * Enqueue one operation atomically with {@code localMutation}.
     *
     * @param data full-row payload for upserts (not a diff), null for deletes
     * @param baseVersion server version the edit is based on, null for creates
     * @param dependsOn operation id that must be acknowledged first, or null
     */
    public EnqueueResult enqueue(final String entity, final String kind, final String entityKey,
                                 final JSONObject data, final Long baseVersion,
                                 final String baseHash, final String dependsOn,
                                 final Runnable localMutation) {
        final EnqueueResult[] holder = new EnqueueResult[1];
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                if (localMutation != null) localMutation.run();
                holder[0] = enqueueInTransaction(entity, kind, entityKey, data,
                        baseVersion, baseHash, dependsOn);
            }
        });
        return holder[0];
    }

    private EnqueueResult enqueueInTransaction(String entity, String kind, String entityKey,
                                               JSONObject data, Long baseVersion,
                                               String baseHash, String dependsOn) {
        SupportSQLiteDatabase sql = db.getOpenHelper().getWritableDatabase();
        Cursor cursor = sql.query(
                "SELECT operation_id, kind, state FROM outbox_operations"
                        + " WHERE account_id = ? AND entity = ? AND entity_key = ?"
                        + " AND state IN ('pending', 'failed') ORDER BY seq LIMIT 1",
                new Object[]{accountId, entity, entityKey});
        String existingId = null;
        String existingKind = null;
        try {
            if (cursor.moveToFirst()) {
                existingId = cursor.getString(0);
                existingKind = cursor.getString(1);
            }
        } finally {
            cursor.close();
        }
        String now = SyncTime.nowIso();
        if (existingId != null) {
            if (KIND_DELETE.equals(kind) && KIND_UPSERT.equals(existingKind)
                    && baseVersion == null) {
                // Created offline and deleted before first send: cancel both.
                db.syncDao().deleteOutbox(accountId, existingId);
                return new EnqueueResult(null, false, true);
            }
            if (!kind.equals(existingKind)) {
                // Flip a pending delete<->upsert into ONE operation
                // retaining id/seq/base (exactly-once identity),
                // instead of queueing a second operation for the same
                // stable key behind the first. No baseVersion check:
                // a pending delete is by construction server-known
                // (create-then-delete cancelled above), and the flip
                // keeps the existing row's base even when the caller
                // could not see the tombstoned record to pass it.
                sql.execSQL("UPDATE outbox_operations SET kind = ?,"
                                + " payload_json = ?, updated_at = ?"
                                + " WHERE account_id = ? AND operation_id = ?",
                        new Object[]{kind, data == null ? "{}" : data.toString(),
                                now, accountId, existingId});
                return new EnqueueResult(existingId, true, false);
            }
            if (KIND_UPSERT.equals(kind) && KIND_UPSERT.equals(existingKind)) {
                OutboxOperationEntity existing =
                        db.syncDao().outboxOperation(accountId, existingId);
                if (existing != null) {
                    existing.payloadJson = data == null ? "{}" : data.toString();
                    existing.updatedAt = now;
                    // Retain operationId/seq/base: idempotency identity.
                    sql.execSQL("UPDATE outbox_operations SET payload_json = ?,"
                                    + " updated_at = ? WHERE account_id = ? AND operation_id = ?",
                            new Object[]{existing.payloadJson, now, accountId, existingId});
                    return new EnqueueResult(existingId, true, false);
                }
            }
        }
        OutboxOperationEntity row = new OutboxOperationEntity();
        row.operationId = UUID.randomUUID().toString();
        row.accountId = accountId;
        row.schoolId = schoolId;
        row.seq = db.syncDao().maxOutboxSeq(accountId) + 1;
        row.entity = entity;
        row.kind = kind;
        row.entityKey = entityKey;
        row.baseVersion = baseVersion;
        row.baseHash = baseHash;
        row.payloadJson = data == null ? "{}" : data.toString();
        row.dependsOn = dependsOn;
        row.state = STATE_PENDING;
        row.attempts = 0;
        row.origin = "native";
        row.clientCreatedAt = now;
        row.updatedAt = now;
        long inserted = db.syncDao().insertOutbox(row);
        if (inserted == -1) {
            // UUID collision is practically impossible; surface, don't drop.
            throw new IllegalStateException("Outbox insert was ignored for a new operation.");
        }
        return new EnqueueResult(row.operationId, false, false);
    }

    public int pendingCount() {
        return db.syncDao().outboxCountByState(accountId, STATE_PENDING)
                + db.syncDao().outboxCountByState(accountId, STATE_FAILED)
                + db.syncDao().outboxCountByState(accountId, STATE_IN_FLIGHT);
    }
}
