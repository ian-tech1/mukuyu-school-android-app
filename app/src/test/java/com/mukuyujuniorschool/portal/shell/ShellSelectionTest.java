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
        s.termId = "t1"; s.termLabel = "Term 1"; s.periodExplicit = false;
        assertTrue(s.healPeriod("y2026", "2026", "t3", "Term 3"));
        assertEquals("2026", s.yearLabel); assertEquals("Term 3", s.termLabel);
        s.periodExplicit = true;
        assertFalse(s.healPeriod("y1990", "1990", "t1", "Term 1"));
        assertEquals("2026", s.yearLabel);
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
