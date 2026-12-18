package com.mukuyujuniorschool.portal.offlineauth;

/**
 * Logout and single-active-account safe-switch logic (Phase 1 design
 * section 4.6), expressed over callbacks so it does not depend on the A2
 * structured database or the A5 sync engine being merged yet.
 *
 * <p>Invariants enforced here:
 * <ul>
 *   <li>Logout clears session state only. Records and pending work are
 *       preserved; logout never deletes enrolment or queued changes.</li>
 *   <li>Logout with pending work requires explicit confirmation after a
 *       warning carrying the counts.</li>
 *   <li>Account switch is blocked by default while pending, conflicted, or
 *       blocked work exists. The offered options are sync now, export
 *       pending work, or cancel. There is deliberately no discard option:
 *       marks/attendance must never be discarded by a switch flow
 *       (per-operation discard with an audit note is a separate, later
 *       flow).</li>
 * </ul>
 *
 * <p>Inert: not wired into any activity or login flow yet.
 */
public final class AccountLifecycle {

    private AccountLifecycle() {
    }

    /** Counts of unsynced local work, supplied by the data layer (A2/A5). */
    public static final class PendingCounts {
        public final int pending;
        public final int conflicted;
        public final int blocked;

        public PendingCounts(int pending, int conflicted, int blocked) {
            if (pending < 0 || conflicted < 0 || blocked < 0) {
                throw new IllegalArgumentException("Pending counts cannot be negative");
            }
            this.pending = pending;
            this.conflicted = conflicted;
            this.blocked = blocked;
        }

        public int total() {
            return pending + conflicted + blocked;
        }

        public boolean hasWork() {
            return total() > 0;
        }
    }

    /** Supplies current pending-work counts. Implemented by A2/A5 later. */
    public interface PendingWorkProvider {
        PendingCounts pendingCounts();
    }

    /** Clears session state only; must not delete records or pending work. */
    public interface SessionClearer {
        void clearSession();
    }

    public enum LogoutStatus {
        LOGGED_OUT,
        /** Pending work exists; warn with counts and ask again with confirmation. */
        NEEDS_CONFIRMATION_PENDING_WORK
    }

    public static final class LogoutResult {
        public final LogoutStatus status;
        public final PendingCounts counts;
        /** True when the UI must warn that unsynced work remains on the device. */
        public final boolean warnPendingWork;

        private LogoutResult(LogoutStatus status, PendingCounts counts) {
            this.status = status;
            this.counts = counts;
            this.warnPendingWork = counts.hasWork();
        }
    }

    /**
     * Logs out, clearing session state only. If pending/conflicted/blocked
     * work exists and {@code confirmedWithPendingWork} is false, nothing is
     * cleared and {@link LogoutStatus#NEEDS_CONFIRMATION_PENDING_WORK} is
     * returned with the counts for the warning dialog.
     */
    public static LogoutResult logout(PendingWorkProvider pendingWork,
                                      SessionClearer sessionClearer,
                                      boolean confirmedWithPendingWork) {
        if (pendingWork == null || sessionClearer == null) {
            throw new IllegalArgumentException("pendingWork and sessionClearer are required");
        }
        PendingCounts counts = pendingWork.pendingCounts();
        if (counts == null) counts = new PendingCounts(0, 0, 0);
        if (counts.hasWork() && !confirmedWithPendingWork) {
            return new LogoutResult(LogoutStatus.NEEDS_CONFIRMATION_PENDING_WORK, counts);
        }
        sessionClearer.clearSession();
        return new LogoutResult(LogoutStatus.LOGGED_OUT, counts);
    }

    /** Options offered when a switch is blocked. No discard option, by design. */
    public enum SwitchOption {
        SYNC_NOW,
        EXPORT_PENDING_WORK,
        CANCEL
    }

    public enum SwitchStatus {
        ALLOWED,
        BLOCKED_PENDING_WORK
    }

    public static final class SwitchDecision {
        public final SwitchStatus status;
        public final PendingCounts counts;
        /** Options to present; empty when the switch is allowed. */
        public final SwitchOption[] options;

        private SwitchDecision(SwitchStatus status, PendingCounts counts, SwitchOption[] options) {
            this.status = status;
            this.counts = counts;
            this.options = options;
        }
    }

    /**
     * Decides whether the single active account may be switched. Blocked by
     * default whenever any pending, conflicted, or blocked work exists.
     */
    public static SwitchDecision evaluateSwitch(PendingWorkProvider pendingWork) {
        if (pendingWork == null) {
            throw new IllegalArgumentException("pendingWork is required");
        }
        PendingCounts counts = pendingWork.pendingCounts();
        if (counts == null) counts = new PendingCounts(0, 0, 0);
        if (!counts.hasWork()) {
            return new SwitchDecision(SwitchStatus.ALLOWED, counts, new SwitchOption[0]);
        }
        return new SwitchDecision(SwitchStatus.BLOCKED_PENDING_WORK, counts,
                new SwitchOption[]{SwitchOption.SYNC_NOW, SwitchOption.EXPORT_PENDING_WORK,
                        SwitchOption.CANCEL});
    }
}
