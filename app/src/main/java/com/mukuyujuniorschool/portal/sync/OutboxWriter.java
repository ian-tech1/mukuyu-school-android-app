package com.mukuyujuniorschool.portal.sync;

import android.database.Cursor;
import androidx.sqlite.db.SupportSQLiteDatabase;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.OutboxOperationEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.json.JSONObject;

/**
 * Durable outbox writes (design section 7). The data change and the
 * outbox row must commit in the same Room transaction: callers pass the
 * local mutation as a Runnable executed inside that transaction, so a
 * crash cannot produce one without the other.
 *
 * Coalescing: a provably unsent operation for the same record absorbs
 * the newer edit, retaining the operation UUID, sequence and base
 * version/hash. An operation that may already have reached the server
 * (failed, in flight, or returned to pending after a send) is never
 * mutated under its id — the server ledger rejects a changed payload
 * under a seen id — so the newer edit queues behind it under a fresh
 * id with a dependency on it. Create-then-delete before first send
 * cancels both. Ordering uses the persisted per-device sequence,
 * never the wall clock.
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

    /** One existing outbox row for the same record, oldest first. */
    private static final class ExistingOp {
        String operationId;
        String kind;
        String state;
        int attempts;
        String claimedAt;
        String lastErrorCode;
        String lastErrorMessage;
        String dependsOn;
        Long baseVersion;

        boolean mayHaveReachedServer() {
            return OutboxWriter.mayHaveReachedServer(state, attempts, claimedAt,
                    lastErrorCode, lastErrorMessage);
        }

        boolean isTerminal() {
            return STATE_BLOCKED.equals(state) || STATE_CONFLICTED.equals(state);
        }
    }

    /**
     * True when an operation may already have reached the server, so
     * its id must never be reused for different content: the server
     * ledger keys idempotency on operationId + payload hash and
     * rejects a changed payload under a seen id
     * (IDEMPOTENCY_KEY_REUSE), which would strand the newer edit as
     * blocked. Failed/in-flight/blocked/conflicted rows were sent (or
     * claimed for sending); a pending row with attempts, a claim stamp
     * or a recorded error was sent and returned to pending (auth
     * failure, push unavailable, stale-claim reclaim). Only a pending
     * row with none of those marks is provably unsent.
     */
    static boolean mayHaveReachedServer(String state, int attempts, String claimedAt,
                                        String lastErrorCode, String lastErrorMessage) {
        if (!STATE_PENDING.equals(state)) return true;
        return attempts > 0 || claimedAt != null
                || lastErrorCode != null || lastErrorMessage != null;
    }

    private EnqueueResult enqueueInTransaction(String entity, String kind, String entityKey,
                                               JSONObject data, Long baseVersion,
                                               String baseHash, String dependsOn) {
        SupportSQLiteDatabase sql = db.getOpenHelper().getWritableDatabase();
        List<ExistingOp> existing = new ArrayList<ExistingOp>();
        Cursor cursor = sql.query(
                "SELECT operation_id, kind, state, attempts, claimed_at,"
                        + " last_error_code, last_error_message, depends_on, base_version"
                        + " FROM outbox_operations"
                        + " WHERE account_id = ? AND entity = ? AND entity_key = ?"
                        + " ORDER BY seq",
                new Object[]{accountId, entity, entityKey});
        try {
            while (cursor.moveToNext()) {
                ExistingOp op = new ExistingOp();
                op.operationId = cursor.getString(0);
                op.kind = cursor.getString(1);
                op.state = cursor.getString(2);
                op.attempts = cursor.getInt(3);
                op.claimedAt = cursor.getString(4);
                op.lastErrorCode = cursor.getString(5);
                op.lastErrorMessage = cursor.getString(6);
                op.dependsOn = cursor.getString(7);
                op.baseVersion = cursor.isNull(8) ? null : cursor.getLong(8);
                existing.add(op);
            }
        } finally {
            cursor.close();
        }
        String now = SyncTime.nowIso();
        ExistingOp latest = existing.isEmpty() ? null : existing.get(existing.size() - 1);
        if (latest != null && !latest.mayHaveReachedServer()) {
            // Provably unsent: coalesce into it, retaining id/seq/base.
            if (KIND_DELETE.equals(kind) && KIND_UPSERT.equals(latest.kind)
                    && baseVersion == null && existing.size() == 1) {
                // Created offline and deleted before first send: cancel both.
                db.syncDao().deleteOutbox(accountId, latest.operationId);
                return new EnqueueResult(null, false, true);
            }
            // An earlier non-terminal operation for this record may
            // still be applied first; chain behind it (this row is
            // unsent, so recording the dependency cannot recycle an id
            // the server has seen) so ordering holds and the processor
            // can rebase this edit onto that acknowledgement.
            String chainBehind = null;
            if (dependsOn == null && latest.dependsOn == null) {
                for (int i = existing.size() - 2; i >= 0; i--) {
                    if (!existing.get(i).isTerminal()) {
                        chainBehind = existing.get(i).operationId;
                        break;
                    }
                }
            }
            if (kind.equals(latest.kind) && KIND_DELETE.equals(kind)) {
                if (chainBehind != null) {
                    sql.execSQL("UPDATE outbox_operations SET depends_on = ?,"
                                    + " updated_at = ?"
                                    + " WHERE account_id = ? AND operation_id = ?",
                            new Object[]{chainBehind, now, accountId, latest.operationId});
                }
                return new EnqueueResult(latest.operationId, true, false);
            }
            // Upsert-over-upsert and delete<->upsert flips alike: one
            // operation retaining id/seq/base (exactly-once identity),
            // instead of queueing a second operation for the same
            // stable key behind the first. No baseVersion check: a
            // pending delete is by construction server-known
            // (create-then-delete cancelled above), and the flip keeps
            // the existing row's base even when the caller could not
            // see the tombstoned record to pass it.
            if (chainBehind != null) {
                sql.execSQL("UPDATE outbox_operations SET kind = ?,"
                                + " payload_json = ?, depends_on = ?, updated_at = ?"
                                + " WHERE account_id = ? AND operation_id = ?",
                        new Object[]{kind, data == null ? "{}" : data.toString(),
                                chainBehind, now, accountId, latest.operationId});
            } else {
                sql.execSQL("UPDATE outbox_operations SET kind = ?,"
                                + " payload_json = ?, updated_at = ?"
                                + " WHERE account_id = ? AND operation_id = ?",
                        new Object[]{kind, data == null ? "{}" : data.toString(),
                                now, accountId, latest.operationId});
            }
            return new EnqueueResult(latest.operationId, true, false);
        }
        // No coalescing target. When the latest operation may already
        // have reached the server (failed, in flight, or returned to
        // pending after a send), it is left byte-for-byte untouched so
        // its retry replays as applied/duplicate, and this edit queues
        // behind it under a fresh id. The processor rebases it onto
        // the older acknowledgement, so a lost response cannot turn
        // the user's own sequential edits into a conflict. A terminal
        // (blocked/conflicted) latest operation is not chained behind:
        // this enqueue is its resolution/supersession and must be free
        // to push.
        String effectiveDependsOn = dependsOn;
        if (effectiveDependsOn == null && latest != null && !latest.isTerminal()) {
            effectiveDependsOn = latest.operationId;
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
        row.dependsOn = effectiveDependsOn;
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
