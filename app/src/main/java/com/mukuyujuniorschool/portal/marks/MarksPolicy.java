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
 * or deadlines. Parent/student roles never enter marks. When no
 * mark-control row has synced yet, entry is blocked (fail closed)
 * rather than guessed open.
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
            return new Decision(false,
                    "Mark entry settings for this exam have not synced to this "
                            + "device yet. Connect once, then try again.");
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
