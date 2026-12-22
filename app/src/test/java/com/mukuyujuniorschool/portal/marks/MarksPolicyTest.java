package com.mukuyujuniorschool.portal.marks;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class MarksPolicyTest {
    private static final long NOW = 1000000L;

    @Test
    public void assignedTeacherCanEnterWhenOpen() {
        assertTrue(MarksPolicy.canSave("teacher", true, true, true, null, NOW,
                false, true).allowed);
    }

    @Test
    public void unassignedTeacherBlockedAdminBypassesAssignmentOnly() {
        assertFalse(MarksPolicy.canSave("teacher", true, true, true, null, NOW,
                false, false).allowed);
        assertTrue(MarksPolicy.canSave("admin", true, true, true, null, NOW,
                false, false).allowed);
        // Admin does not bypass locks without the edit-locked flag;
        // super_admin bypasses locks/deadlines (website isPowerful).
        assertFalse(MarksPolicy.canSave("admin", true, false, false, null, NOW,
                false, false).allowed);
        assertTrue(MarksPolicy.canSave("super_admin", true, true, true,
                NOW - 1, NOW, false, false).allowed);
    }

    @Test
    public void locksDistinguishEntryFromEdit() {
        assertFalse(MarksPolicy.canSave("teacher", true, false, true, null, NOW,
                false, true).allowed);
        assertTrue(MarksPolicy.canSave("teacher", true, false, true, null, NOW,
                true, true).allowed);
        assertFalse(MarksPolicy.canSave("teacher", true, true, false, null, NOW,
                true, true).allowed);
    }

    @Test
    public void missingControlUsesOnlineDefaultOpen() {
        // No settings row for the exam (the common case online):
        // entry/edit open, no deadline — authorised saves must not
        // block offline. Role/assignment still checked.
        assertTrue(MarksPolicy.canSave("teacher", false, false, false,
                NOW - 1, NOW, false, true).allowed);
        assertTrue(MarksPolicy.canSave("teacher", false, false, false,
                null, NOW, true, true).allowed);
        assertTrue(MarksPolicy.canSave("super_admin", false, false, false,
                null, NOW, false, false).allowed);
        assertFalse(MarksPolicy.canSave("teacher", false, true, true, null,
                NOW, false, false).allowed);
    }

    @Test
    public void familyRolesBlocked() {
        assertFalse(MarksPolicy.canSave("parent", true, true, true, null, NOW,
                false, true).allowed);
        assertFalse(MarksPolicy.canSave(null, true, true, true, null, NOW,
                false, true).allowed);
    }

    private static MarksPolicy.Flags flags() {
        return new MarksPolicy.Flags();
    }

    @Test
    public void detailedFlagMatrix() {
        // Null flags = website defaults: enter/view open, locked shut.
        assertTrue(MarksPolicy.canSave("admin", false, true, true, true,
                null, NOW, false, false, false, false, flags()).allowed);
        assertFalse(MarksPolicy.canSave("admin", false, true, false, false,
                null, NOW, false, false, false, false, flags()).allowed);
        MarksPolicy.Flags adminLocked = flags();
        adminLocked.adminsCanEditLocked = true;
        assertTrue(MarksPolicy.canSave("admin", false, true, false, false,
                null, NOW, true, false, false, false,
                adminLocked).allowed);
        MarksPolicy.Flags adminNoEnter = flags();
        adminNoEnter.adminsCanEnter = false;
        assertFalse(MarksPolicy.canSave("admin", false, true, true, true,
                null, NOW, false, false, false, false,
                adminNoEnter).allowed);
        // Subject teacher flag off; class teacher needs both flags.
        MarksPolicy.Flags noSubject = flags();
        noSubject.subjectTeachersCanEnter = false;
        assertFalse(MarksPolicy.canSave("teacher", false, true, true, true,
                null, NOW, false, true, false, false, noSubject).allowed);
        assertTrue(MarksPolicy.canSave("teacher", false, true, true, true,
                null, NOW, false, false, true, false, flags()).allowed);
        MarksPolicy.Flags classNotAll = flags();
        classNotAll.classTeachersAllSubjects = false;
        assertFalse(MarksPolicy.canSave("teacher", false, true, true, true,
                null, NOW, false, false, true, false,
                classNotAll).allowed);
        // DOS enters unlocked, not locked; deputy bypasses all.
        assertTrue(MarksPolicy.canSave("teacher", false, true, true, true,
                null, NOW, false, false, false, true, flags()).allowed);
        assertFalse(MarksPolicy.canSave("teacher", false, true, false, false,
                null, NOW, false, false, false, true, flags()).allowed);
        assertTrue(MarksPolicy.canSave("teacher", true, true, false, false,
                NOW - 1, NOW, true, false, false, false,
                flags()).allowed);
        // Teacher edit-locked flag.
        MarksPolicy.Flags subjectLocked = flags();
        subjectLocked.subjectTeachersCanEditLocked = true;
        assertTrue(MarksPolicy.canSave("teacher", false, true, true, false,
                null, NOW, true, true, false, false,
                subjectLocked).allowed);
        // Deadline at exactly now is passed (website <=).
        assertFalse(MarksPolicy.canSave("teacher", false, true, true, true,
                NOW, NOW, false, true, false, false, flags()).allowed);
    }

    @Test
    public void viewFlagMatrix() {
        assertTrue(MarksPolicy.canView("super_admin", false,
                false, false, false, flags()));
        assertTrue(MarksPolicy.canView("admin", false,
                false, false, false, flags()));
        MarksPolicy.Flags noAdminView = flags();
        noAdminView.adminsCanViewMarks = false;
        assertFalse(MarksPolicy.canView("admin", false,
                false, false, false, noAdminView));
        assertTrue(MarksPolicy.canView("teacher", false,
                true, false, false, flags()));
        MarksPolicy.Flags noSubjectView = flags();
        noSubjectView.subjectTeachersCanViewMarks = false;
        assertFalse(MarksPolicy.canView("teacher", false,
                true, false, false, noSubjectView));
        assertTrue(MarksPolicy.canView("teacher", false,
                false, false, true, noSubjectView));
        assertFalse(MarksPolicy.canView("teacher", false,
                false, false, false, flags()));
    }
}
