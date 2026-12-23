package com.mukuyujuniorschool.portal.shell;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class ShellSelectionTest {
    private ShellSelection completeMarks() {
        ShellSelection selection = new ShellSelection();
        selection.setGrade("g1", "Grade 7");
        selection.setStream("st1", "East");
        selection.subjectId = "s1";
        selection.subjectLabel = "Mathematics";
        selection.examId = "e1";
        selection.examLabel = "Midterm";
        selection.yearId = "y1";
        selection.yearLabel = "2026";
        selection.termId = "t1";
        selection.termLabel = "Term 1";
        selection.date = "2026-12-18";
        selection.learnerId = "l1";
        selection.learnerLabel = "Amina Test";
        return selection;
    }

    @Test
    public void completenessIsPerSurface() {
        ShellSelection selection = completeMarks();
        assertTrue(selection.completeForMarks());
        assertTrue(selection.completeForAttendance());
        assertTrue(selection.completeForReport());

        selection.subjectId = null;
        assertFalse(selection.completeForMarks());
        assertTrue(selection.missingForMarks().contains("subject"));
        // Attendance does not need a subject.
        assertTrue(selection.completeForAttendance());
    }

    @Test
    public void changingGradeClearsStreamAndLearner() {
        ShellSelection selection = completeMarks();
        selection.setGrade("g2", "Grade 8");
        assertNull(selection.streamId);
        assertNull(selection.learnerId);
        assertFalse(selection.completeForMarks());
    }

    @Test
    public void changingStreamClearsLearnerOnly() {
        ShellSelection selection = completeMarks();
        selection.setStream("st2", "West");
        assertNull(selection.learnerId);
        assertEquals("g1", selection.gradeId);
        assertTrue(selection.completeForMarks());
        assertFalse(selection.completeForReport());
    }

    @Test
    public void titlesUseLabels() {
        ShellSelection selection = completeMarks();
        assertEquals("Grade 7 East · Mathematics · Midterm · Term 1 2026",
                selection.marksTitle());
        assertEquals("Attendance · Grade 7 East · 2026-12-18",
                selection.attendanceTitle());
    }

    @Test
    public void staleAutoPeriodHealsToActiveButExplicitPickKept() {
        ShellSelection s = completeMarks();
        s.yearId = "y1990"; s.yearLabel = "1990";
        s.termId = "t1"; s.termLabel = "Term 1";
        s.yearExplicit = false; s.termExplicit = false;
        assertTrue(s.healPeriod("y2026", "2026", "t3", "Term 3"));
        assertEquals("2026", s.yearLabel); assertEquals("Term 3", s.termLabel);
        s.yearExplicit = true; s.termExplicit = true;
        assertFalse(s.healPeriod("y1990", "1990", "t1", "Term 1"));
        assertEquals("2026", s.yearLabel);
        assertEquals("Term 3", s.termLabel);
    }

    @Test
    public void explicitYearOnlyStillHealsTermToActive() {
        // Picking a year must not lock a stale auto term.
        ShellSelection s = completeMarks();
        s.yearId = "y2025"; s.yearLabel = "2025"; s.yearExplicit = true;
        s.termId = "t1"; s.termLabel = "Term 1"; s.termExplicit = false;
        assertTrue(s.healPeriod("y2026", "2026", "t3", "Term 3"));
        assertEquals("2025", s.yearLabel);
        assertEquals("Term 3", s.termLabel);
    }

    @Test
    public void explicitTermOnlyStillHealsYearToActive() {
        // Picking a term must not lock a stale auto year (1990).
        ShellSelection s = completeMarks();
        s.yearId = "y1990"; s.yearLabel = "1990"; s.yearExplicit = false;
        s.termId = "t2"; s.termLabel = "Term 2"; s.termExplicit = true;
        assertTrue(s.healPeriod("y2026", "2026", "t3", "Term 3"));
        assertEquals("2026", s.yearLabel);
        assertEquals("Term 2", s.termLabel);
    }

    @Test
    public void staleExplicitIdsClearForDefaultButValidAndEmptyKept() {
        ShellSelection s = completeMarks();
        s.yearId = "yGone"; s.yearLabel = "Gone"; s.yearExplicit = true;
        s.termId = "tGone"; s.termLabel = "Gone"; s.termExplicit = true;
        assertTrue(s.clearStaleExplicitYear(
                java.util.Arrays.asList("y2026")));
        assertNull(s.yearId); assertNull(s.yearLabel);
        assertFalse(s.yearExplicit);
        assertTrue(s.clearStaleExplicitTerm(
                java.util.Arrays.asList("t3")));
        assertNull(s.termId); assertFalse(s.termExplicit);
        // Cleared fields now heal to the active defaults.
        assertTrue(s.healPeriod("y2026", "2026", "t3", "Term 3"));
        assertEquals("2026", s.yearLabel);
        assertEquals("Term 3", s.termLabel);
        // A still-present explicit pick, and empty (unsynced)
        // options, clear nothing.
        s.yearExplicit = true; s.termExplicit = true;
        assertFalse(s.clearStaleExplicitYear(
                java.util.Arrays.asList("y2026")));
        assertFalse(s.clearStaleExplicitTerm(
                java.util.Collections.<String>emptyList()));
        assertEquals("2026", s.yearLabel);
        assertEquals("Term 3", s.termLabel);
    }

    @Test
    public void copyKeepsYearAndTermExplicitIndependently() {
        ShellSelection s = completeMarks();
        s.yearExplicit = true; s.termExplicit = false;
        ShellSelection copy = s.copy();
        assertTrue(copy.yearExplicit);
        assertFalse(copy.termExplicit);
    }

    @Test
    public void internalRoutesAndExternalModuleNamesAreStable() {
        assertTrue(ShellRoutes.isInternalRoute(ShellRoutes.SYNC_CENTRE));
        assertTrue(ShellRoutes.isInternalRoute(ShellRoutes.CONFLICTS));
        assertTrue(ShellRoutes.isInternalRoute(ShellRoutes.FIRST_SYNC));
        assertTrue(ShellRoutes.isInternalRoute(ShellRoutes.ATTENDANCE));
        assertFalse(ShellRoutes.isInternalRoute("marks"));
        assertEquals("com.mukuyujuniorschool.portal.learners.LearnersModule",
                ShellRoutes.externalModuleClassFor("learners"));
        assertEquals("com.mukuyujuniorschool.portal.reports.ReportsModule",
                ShellRoutes.externalModuleClassFor("reports"));
        assertNull(ShellRoutes.externalModuleClassFor("marks"));
    }
}
