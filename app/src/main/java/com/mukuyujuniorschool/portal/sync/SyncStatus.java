package com.mukuyujuniorschool.portal.sync;

import android.database.Cursor;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.SyncStateEntity;

/**
 * Honest sync status snapshot for UI (design sections 1.3, 6, 7):
 * pending/failed/conflict/blocked counts, last server-confirmed sync,
 * bootstrap completeness and the current phase. Derived from durable
 * local state only, so it works with no network and never claims
 * "synced" while work is queued or conflicts are open.
 */
public final class SyncStatus {
    public enum Phase {
        DISABLED,
        NOT_ENROLLED,
        BOOTSTRAP_INCOMPLETE,
        SYNCED,
        PENDING,
        CONFLICTS,
        BLOCKED,
        AUTH_REQUIRED,
        NEEDS_REBOOTSTRAP,
        PROTOCOL_TOO_OLD,
        TRANSIENT_ERROR
    }

    public final Phase phase;
    public final boolean bootstrapComplete;
    public final int pending;
    public final int failed;
    public final int conflicts;
    public final int blocked;
    public final String lastSuccessfulSyncAt;
    public final String lastAttemptAt;
    public final String lastErrorCode;
    public final String lastErrorMessage;
    public final long cursorSeq;
    public final String epoch;

    SyncStatus(Phase phase, boolean bootstrapComplete, int pending, int failed,
               int conflicts, int blocked, String lastSuccessfulSyncAt,
               String lastAttemptAt, String lastErrorCode, String lastErrorMessage,
               long cursorSeq, String epoch) {
        this.phase = phase;
        this.bootstrapComplete = bootstrapComplete;
        this.pending = pending;
        this.failed = failed;
        this.conflicts = conflicts;
        this.blocked = blocked;
        this.lastSuccessfulSyncAt = lastSuccessfulSyncAt;
        this.lastAttemptAt = lastAttemptAt;
        this.lastErrorCode = lastErrorCode;
        this.lastErrorMessage = lastErrorMessage;
        this.cursorSeq = cursorSeq;
        this.epoch = epoch;
    }

    public int outstanding() { return pending + failed; }

    /**
     * True only when bootstrap is complete, nothing is outstanding
     * (pending/failed/conflicted/blocked) and no error is recorded.
     */
    public boolean isFullySynced() {
        return bootstrapComplete && outstanding() == 0 && conflicts == 0
                && blocked == 0 && lastErrorCode == null;
    }

    public static SyncStatus read(MukuyuNativeDatabase db, String accountId,
                                  boolean engineEnabled, boolean enrolled) {
        if (!engineEnabled) {
            return new SyncStatus(Phase.DISABLED, false, 0, 0, 0, 0,
                    null, null, null, null, 0, null);
        }
        if (!enrolled || accountId == null) {
            return new SyncStatus(Phase.NOT_ENROLLED, false, 0, 0, 0, 0,
                    null, null, null, null, 0, null);
        }
        SyncStateEntity state = db.syncDao().syncState(accountId);
        int pending = db.syncDao().outboxCountByState(accountId, OutboxWriter.STATE_PENDING)
                + db.syncDao().outboxCountByState(accountId, OutboxWriter.STATE_IN_FLIGHT)
                // An operation in a state this build does not know is
                // still owed work: count it pending so status can
                // never read Synced over it.
                + unknownStateCount(db, accountId);
        // Queued document uploads are owed work too: they live in a
        // separate queue (never sync push), so without counting them
        // status read SYNCED while an offline upload still waited.
        int pendingUploads = uploadCount(db, accountId,
                "state NOT IN ('failed', 'done')");
        int failed = db.syncDao().outboxCountByState(accountId, OutboxWriter.STATE_FAILED)
                + uploadCount(db, accountId, "state = 'failed'");
        pending += pendingUploads;
        int blocked = db.syncDao().outboxCountByState(accountId, OutboxWriter.STATE_BLOCKED);
        int conflicts = conflictCount(db, accountId);
        boolean complete = state != null && state.bootstrapComplete;
        Phase phase;
        String errorCode = state == null ? null : state.lastErrorCode;
        if ("DEVICE_TOKEN_INVALID".equals(errorCode)
                || "INVALID_CREDENTIALS".equals(errorCode)) {
            phase = Phase.AUTH_REQUIRED;
        } else if ("REBOOTSTRAP_REQUIRED".equals(errorCode)
                || "EPOCH_CHANGED".equals(errorCode)
                || "RESCOPE_REQUIRED".equals(errorCode)) {
            phase = Phase.NEEDS_REBOOTSTRAP;
        } else if ("UPGRADE_REQUIRED".equals(errorCode)) {
            phase = Phase.PROTOCOL_TOO_OLD;
        } else if (!complete) {
            phase = Phase.BOOTSTRAP_INCOMPLETE;
        } else if (conflicts > 0) {
            phase = Phase.CONFLICTS;
        } else if (blocked > 0) {
            phase = Phase.BLOCKED;
        } else if (pending + failed > 0) {
            phase = Phase.PENDING;
        } else if (errorCode != null) {
            phase = Phase.TRANSIENT_ERROR;
        } else {
            phase = Phase.SYNCED;
        }
        return new SyncStatus(phase, complete, pending, failed, conflicts, blocked,
                state == null ? null : state.lastSuccessfulSyncAt,
                state == null ? null : state.lastAttemptAt,
                errorCode,
                state == null ? null : state.lastErrorMessage,
                state == null ? 0 : state.cursorSeq,
                state == null ? null : state.epoch);
    }

    static int openConflictCount(MukuyuNativeDatabase db, String accountId) {
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT COUNT(*) FROM conflicts WHERE account_id = ? AND state = 'open'",
                new Object[]{accountId});
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    /**
     * Distinct conflicts: open conflict records plus conflicted
     * operations that have no open record. A push conflict creates
     * both rows for the same operation, so adding the two counts
     * double-reported every conflict.
     */
    static int conflictCount(MukuyuNativeDatabase db, String accountId) {
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT COUNT(*) FROM outbox_operations o"
                        + " WHERE o.account_id = ? AND o.state = 'conflicted'"
                        + " AND NOT EXISTS (SELECT 1 FROM conflicts c"
                        + " WHERE c.account_id = o.account_id AND c.state = 'open'"
                        + " AND c.operation_id = o.operation_id)",
                new Object[]{accountId});
        try {
            int orphaned = cursor.moveToFirst() ? cursor.getInt(0) : 0;
            return openConflictCount(db, accountId) + orphaned;
        } finally {
            cursor.close();
        }
    }

    private static int uploadCount(MukuyuNativeDatabase db, String accountId,
                                   String stateFilter) {
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT COUNT(*) FROM document_uploads WHERE account_id = ?"
                        + " AND " + stateFilter,
                new Object[]{accountId});
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    private static int unknownStateCount(MukuyuNativeDatabase db, String accountId) {
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT COUNT(*) FROM outbox_operations WHERE account_id = ?"
                        + " AND state NOT IN ('pending', 'in_flight', 'failed',"
                        + " 'blocked', 'conflicted')",
                new Object[]{accountId});
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }
}
