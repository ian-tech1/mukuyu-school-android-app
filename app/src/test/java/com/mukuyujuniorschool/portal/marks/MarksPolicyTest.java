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
        // Admin does not bypass locks or deadlines.
        assertFalse(MarksPolicy.canSave("admin", true, false, false, null, NOW,
                false, false).allowed);
        assertFalse(MarksPolicy.canSave("super_admin", true, true, true,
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
    public void unknownControlFailsClosedAndFamilyRolesBlocked() {
        assertFalse(MarksPolicy.canSave("teacher", false, true, true, null, NOW,
                false, true).allowed);
        assertFalse(MarksPolicy.canSave("parent", true, true, true, null, NOW,
                false, true).allowed);
        assertFalse(MarksPolicy.canSave(null, true, true, true, null, NOW,
                false, true).allowed);
    }
}
