package com.mukuyujuniorschool.portal.marks;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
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

    @Test
    public void typedPlainUsesMaximumProgrammaticPercentPreserved() {
        // Teacher typed 34 with maximum 50: obtained/maximum.
        assertEquals("34/50",
                MarksEntryView.effectiveScoreText("34", 50, true));
        // Imported / filled-from-previous 68 is already a
        // percentage: never reinterpreted as 68/50.
        assertEquals("68",
                MarksEntryView.effectiveScoreText("68", 50, false));
        assertEquals("43",
                MarksEntryView.effectiveScoreText("43", 70, false));
        // Explicit fractions and maximum 100 are themselves either way.
        assertEquals("30/70",
                MarksEntryView.effectiveScoreText("30/70", 50, true));
        assertEquals("30/70",
                MarksEntryView.effectiveScoreText("30/70", 50, false));
        assertEquals("34",
                MarksEntryView.effectiveScoreText("34", 100, true));
        assertEquals("",
                MarksEntryView.effectiveScoreText(" ", 50, true));
    }

    @Test
    public void unchangedCountIncludesUntouchedRows() {
        // entries() submits dirty rows only, so the sheet-wide
        // unchanged total is untouched rows plus any submitted
        // row the repository found equal.
        assertEquals(3, MarksEntryView.countUnchanged(3,
                java.util.Arrays.asList(false, false, false)));
        assertEquals(2, MarksEntryView.countUnchanged(3,
                java.util.Arrays.asList(true, false, false)));
        assertEquals(0, MarksEntryView.countUnchanged(0,
                java.util.Collections.<Boolean>emptyList()));
    }

    @Test
    public void noChangeSaveDoesNotClaimSync() {
        assertFalse(MarksEntryView.saveHasChanges(0, 0));
        assertTrue(MarksEntryView.saveHasChanges(1, 0));
        assertTrue(MarksEntryView.saveHasChanges(0, 1));
        String noChange = MarksEntryView.saveStatusText(0, 0, 12, true);
        assertTrue(noChange.contains("No changes to save"));
        assertTrue(noChange.contains("Nothing was queued to sync"));
        assertFalse(noChange.contains("Syncing"));
        assertFalse(noChange.contains("Waiting to sync"));
        assertTrue(MarksEntryView.saveStatusText(2, 0, 10, true)
                .contains("Syncing automatically now."));
        assertTrue(MarksEntryView.saveStatusText(0, 1, 10, false)
                .contains("Waiting to sync until you are online."));
    }

    @Test
    public void filledValueDirtyOnlyWhenDifferentFromStored() {
        assertFalse(MarksEntryView.filledIsDirty("42.9", "42.9"));
        assertFalse(MarksEntryView.filledIsDirty(" 42.9 ", "42.9"));
        assertTrue(MarksEntryView.filledIsDirty("43", "42.9"));
        assertTrue(MarksEntryView.filledIsDirty("43", ""));
        assertFalse(MarksEntryView.filledIsDirty(null, null));
        assertEquals("42.857143",
                MarksEntryView.formatScore(30.0 / 70.0 * 100.0));
        assertEquals("42.9", MarksEntryView.formatScore(42.9));
    }

    @Test
    public void clearedMarkReentryCountsAsEntryNotEdit() {
        // No row / never-server-known tombstone (created and
        // cleared offline) / delete already synced: fresh entry,
        // so entry-open + edit-closed allows it and entry-closed
        // + edit-open does not smuggle it in as an edit.
        com.mukuyujuniorschool.portal.structured.MarkEntity row =
                new com.mukuyujuniorschool.portal.structured.MarkEntity();
        assertFalse(MarksRepository.countsAsEdit(
                (com.mukuyujuniorschool.portal.structured.MarkEntity) null));
        row.isTombstone = true;
        row.serverVersion = 0;
        row.syncState = "pending";
        assertFalse(MarksRepository.countsAsEdit(row));
        row.serverVersion = 3;
        row.syncState = "clean";
        assertFalse(MarksRepository.countsAsEdit(row));
        // Delete still pending against a server-known mark: the
        // server mark still exists, so re-entering edits it.
        row.syncState = "pending";
        assertTrue(MarksRepository.countsAsEdit(row));
        // A live mark is always an edit.
        row.isTombstone = false;
        row.serverVersion = 0;
        row.syncState = "clean";
        assertTrue(MarksRepository.countsAsEdit(row));
    }
}
