package com.mukuyujuniorschool.portal.marks;


/**
 * Offline enforcement of mark locks, deadlines and assignments
 * (design: server re-checks on push; the device must not queue work the
 * school has already closed). Pure logic, unit-tested.
 *
 * Rules: a passed deadline blocks everyone; entry-closed blocks new
 * marks; edit-closed blocks changing an existing mark; teachers must be
 * assigned to the class/subject (an assignment with no subject covers
 * the whole class); admin/super_admin bypass assignment but not locks
 * or deadlines. Parent/student roles never enter marks.
 *
 * <p>Missing mark-control row = online default, NOT a lock: the
 * portal's {@code markControlFor} returns entryAllowed/editAllowed
 * true with no deadline when no settings row exists for the
 * year/term/exam (most exams have no row until an admin locks one).
 * The previous fail-closed behaviour blocked authorised offline
 * saves on READY devices whose exam simply had no settings row
 * (device report 2026-12-20). Role/assignment are still checked,
 * known locks/deadlines are still enforced, and the server
 * re-checks everything on push.
 */
public final class MarksPolicy {
    public static final class Decision {
        public final boolean allowed;
        public final String reason;
        Decision(boolean allowed, String reason) {
            this.allowed = allowed;
            this.reason = reason;
        }
    }

    private MarksPolicy() { }

    public static Decision canSave(String role, boolean controlKnown,
                                   boolean entryOpen, boolean editOpen,
                                   Long deadlineMs, long nowMs,
                                   boolean isEdit, boolean assigned) {
        if (!"teacher".equals(role) && !"admin".equals(role)
                && !"super_admin".equals(role)) {
            return new Decision(false, "Your role cannot enter marks.");
        }
        if (!controlKnown) {
            // Online default for an exam with no settings row:
            // entry and edit open, no deadline. Caller-passed
            // entryOpen/editOpen/deadline are meaningless here.
            entryOpen = true;
            editOpen = true;
            deadlineMs = null;
        }
        if (deadlineMs != null && nowMs > deadlineMs) {
            return new Decision(false,
                    "The deadline for these marks has passed. "
                            + "Ask an admin to reopen entry.");
        }
        if (isEdit && !editOpen) {
            return new Decision(false,
                    "Editing these marks is locked. Ask an admin to unlock them.");
        }
        if (!isEdit && !entryOpen) {
            return new Decision(false,
                    "Mark entry for this exam is closed. Ask an admin to open it.");
        }
        if ("teacher".equals(role) && !assigned) {
            return new Decision(false,
                    "You are not assigned to this class and subject.");
        }
        return new Decision(true, null);
    }
}
