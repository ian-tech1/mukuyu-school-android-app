package com.mukuyujuniorschool.portal.marks;

/**
 * Offline enforcement of mark-control settings, mirroring the
 * website (model.ts canEnterMark/canViewMark + actor.ts
 * resolveMarkControl): the server re-checks on push, and the device
 * must not queue marks the school has already closed.
 *
 * Rules: super_admin and deputy bypass locks/deadlines/flags.
 * Admins need adminsCanEnter, or adminsCanEditLocked when the
 * entry/edit lock (incl. passed deadline) applies. Teachers need a
 * subject-teacher/HOD assignment with subjectTeachersCanEnter, or a
 * class-teacher assignment with classTeachersCanEnter AND
 * classTeachersAllSubjects; when locked, the matching
 * *CanEditLocked flag. A DOS assignment may enter/view while
 * unlocked. Parent/student never enter; view is scoped elsewhere.
 *
 * Null semantics match the website: enter/view flags missing/null
 * mean true ({@code !== false}); edit-locked flags missing/null
 * mean false ({@code Boolean(...)}). A missing mark-control row is
 * the online default: everything open, no deadline (device report
 * 2026-12-20 — fail-closed blocked authorised saves).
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

    /** Detailed mark-control flags; null = website default. */
    public static final class Flags {
        public Boolean adminsCanEnter;
        public Boolean subjectTeachersCanEnter;
        public Boolean classTeachersCanEnter;
        public Boolean classTeachersAllSubjects;
        public Boolean adminsCanViewMarks;
        public Boolean subjectTeachersCanViewMarks;
        public Boolean classTeachersCanViewMarks;
        public Boolean adminsCanEditLocked;
        public Boolean subjectTeachersCanEditLocked;
        public Boolean classTeachersCanEditLocked;
    }

    private MarksPolicy() { }

    private static boolean enterFlag(Boolean value) {
        return !Boolean.FALSE.equals(value);
    }

    private static boolean lockedFlag(Boolean value) {
        return Boolean.TRUE.equals(value);
    }

    public static Decision canSave(String role, boolean isDeputy,
                                   boolean controlKnown,
                                   boolean entryOpen, boolean editOpen,
                                   Long deadlineMs, long nowMs,
                                   boolean isEdit,
                                   boolean subjectAssigned,
                                   boolean classAssigned,
                                   boolean dosAssigned,
                                   Flags flags) {
        if (isDeputy || "super_admin".equals(role)) {
            return new Decision(true, null);
        }
        if (!"teacher".equals(role) && !"admin".equals(role)) {
            return new Decision(false, "Your role cannot enter marks.");
        }
        if (!controlKnown) {
            entryOpen = true;
            editOpen = true;
            deadlineMs = null;
            flags = null;
        }
        boolean deadlinePassed = deadlineMs != null && nowMs >= deadlineMs;
        boolean locked = deadlinePassed || (isEdit ? !editOpen : !entryOpen);
        if ("admin".equals(role)) {
            boolean allowed = locked
                    ? flags != null && lockedFlag(flags.adminsCanEditLocked)
                    : flags == null || enterFlag(flags.adminsCanEnter);
            return allowed ? new Decision(true, null)
                    : new Decision(false, locked
                            ? "These marks are locked. Ask the super admin "
                                    + "to unlock them or allow admins to "
                                    + "edit locked marks."
                            : "Admins are not allowed to enter marks for "
                                    + "this exam.");
        }
        // teacher
        if (!subjectAssigned && !classAssigned && !dosAssigned) {
            return new Decision(false,
                    "You are not assigned to this class and subject.");
        }
        boolean allowed;
        if (locked) {
            allowed = flags != null && ((subjectAssigned
                    && lockedFlag(flags.subjectTeachersCanEditLocked))
                    || (classAssigned
                    && lockedFlag(flags.classTeachersCanEditLocked)));
        } else {
            allowed = dosAssigned
                    || (subjectAssigned && (flags == null
                            || enterFlag(flags.subjectTeachersCanEnter)))
                    || (classAssigned && (flags == null
                            || (enterFlag(flags.classTeachersCanEnter)
                            && enterFlag(flags.classTeachersAllSubjects))));
        }
        if (allowed) return new Decision(true, null);
        if (deadlinePassed) {
            return new Decision(false,
                    "The deadline for these marks has passed. "
                            + "Ask an admin to reopen entry.");
        }
        if (locked) {
            return new Decision(false, isEdit
                    ? "Editing these marks is locked. Ask an admin to "
                            + "unlock them."
                    : "Mark entry for this exam is closed. Ask an admin "
                            + "to open it.");
        }
        return new Decision(false,
                "Mark entry for this exam is not open for your role. "
                        + "Ask an admin to check the mark settings.");
    }

    /** Website canViewMark: hide the marks list where not viewable. */
    public static boolean canView(String role, boolean isDeputy,
                                  boolean subjectAssigned,
                                  boolean classAssigned,
                                  boolean dosAssigned,
                                  Flags flags) {
        if (isDeputy || "super_admin".equals(role)) return true;
        if ("admin".equals(role)) {
            return flags == null || enterFlag(flags.adminsCanViewMarks);
        }
        if (!"teacher".equals(role)) return false; // family never sees staff sheet
        return dosAssigned
                || (subjectAssigned && (flags == null
                        || enterFlag(flags.subjectTeachersCanViewMarks)))
                || (classAssigned && (flags == null
                        || enterFlag(flags.classTeachersCanViewMarks)));
    }

    /** Legacy entry point (assignment kind unknown): subject-assigned. */
    public static Decision canSave(String role, boolean controlKnown,
                                   boolean entryOpen, boolean editOpen,
                                   Long deadlineMs, long nowMs,
                                   boolean isEdit, boolean assigned) {
        return canSave(role, false, controlKnown, entryOpen, editOpen,
                deadlineMs, nowMs, isEdit, assigned, false, false, null);
    }
}
