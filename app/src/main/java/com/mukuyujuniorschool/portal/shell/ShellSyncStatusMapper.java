package com.mukuyujuniorschool.portal.shell;

import com.mukuyujuniorschool.portal.sync.SyncStatus;
import com.mukuyujuniorschool.portal.sync.SyncTime;

/**
 * Maps the sync engine's durable {@link SyncStatus} onto the shell
 * header's formatter state. Pure and unit-tested. Honesty rules: never
 * SYNCED while work is outstanding or conflicts are open (the engine
 * phase already guarantees this; the mapper must not weaken it), and a
 * device with no enrolment says "not set up", never "synced".
 */
public final class ShellSyncStatusMapper {
    private ShellSyncStatusMapper() { }

    public static SyncStatusFormatter.State stateFor(SyncStatus status, boolean online) {
        if (status == null) return SyncStatusFormatter.State.NOT_SET_UP;
        switch (status.phase) {
            case DISABLED:
            case NOT_ENROLLED:
                return SyncStatusFormatter.State.NOT_SET_UP;
            case BOOTSTRAP_INCOMPLETE:
            case NEEDS_REBOOTSTRAP:
                return SyncStatusFormatter.State.NEEDS_REBOOTSTRAP;
            case CONFLICTS:
                return SyncStatusFormatter.State.CONFLICTS;
            case BLOCKED:
            case PROTOCOL_TOO_OLD:
                return SyncStatusFormatter.State.BLOCKED;
            case AUTH_REQUIRED:
                return SyncStatusFormatter.State.AUTH_REQUIRED;
            case PENDING:
                return online
                        ? SyncStatusFormatter.State.PENDING
                        : SyncStatusFormatter.State.OFFLINE;
            case TRANSIENT_ERROR:
                return online
                        ? SyncStatusFormatter.State.ERROR
                        : SyncStatusFormatter.State.OFFLINE;
            case SYNCED:
            default:
                return status.isFullySynced()
                        ? SyncStatusFormatter.State.SYNCED
                        : SyncStatusFormatter.State.PENDING;
        }
    }

    /** Pending headline count: queued + failed (both still owed). */
    public static int pendingCount(SyncStatus status) {
        return status == null ? 0 : status.outstanding();
    }

    public static int conflictCount(SyncStatus status) {
        return status == null ? 0 : status.conflicts;
    }

    public static int blockedCount(SyncStatus status) {
        return status == null ? 0 : status.blocked;
    }

    /** Epoch ms of last server-confirmed sync, or null if never. */
    public static Long lastSyncEpochMs(SyncStatus status) {
        if (status == null || status.lastSuccessfulSyncAt == null) return null;
        long parsed = SyncTime.parseIso(status.lastSuccessfulSyncAt);
        return parsed < 0 ? null : parsed;
    }
}
