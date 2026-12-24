package com.mukuyujuniorschool.portal.reports;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertArrayEquals;

public final class PathwayCohortTest {
    @Test
    public void pathwayEstimateScalesTo75AndRanks() {
        List<PathwayCalculator.Subject> subjects = Arrays.asList(
                new PathwayCalculator.Subject("math", "Mathematics", "MAT"),
                new PathwayCalculator.Subject("sci", "Integrated Science", "SCI"),
                new PathwayCalculator.Subject("eng", "English", "ENG"),
                new PathwayCalculator.Subject("kis", "Kiswahili", "KIS"),
                new PathwayCalculator.Subject("art", "Creative Arts", "ART"));
        List<PathwayCalculator.Mark> marks = Arrays.asList(
                new PathwayCalculator.Mark("l1", "math", "y1", "t1", "g7", 80.0),
                new PathwayCalculator.Mark("l1", "sci", "y1", "t1", "g7", 60.0),
                new PathwayCalculator.Mark("l1", "eng", "y1", "t1", "g7", 100.0),
                new PathwayCalculator.Mark("l1", "kis", "y1", "t1", "g7", 100.0),
                new PathwayCalculator.Mark("l1", "art", "y1", "t1", "g7", 40.0),
                // Missing mark excluded, never zero.
                new PathwayCalculator.Mark("l1", "math", "y1", "t2", "g7", null));
        Map<String, Integer> levels = new HashMap<String, Integer>();
        levels.put("g7", 7);
        PathwayCalculator.Estimate estimate = PathwayCalculator.estimate(
                "l1", marks, subjects, levels, "2026-12-20T00:00:00Z");
        assertNotNull(estimate);
        assertEquals(52.5, estimate.stem, 0.0001);          // avg 70 -> /75
        assertEquals(75.0, estimate.socialSciences, 0.0001);
        assertEquals(30.0, estimate.artsSports, 0.0001);
        assertEquals("socialSciences", estimate.ranking.get(0));
        assertTrue(estimate.coverage.contains("Grades 7"));
        assertNull(PathwayCalculator.estimate("nobody", marks, subjects,
                levels, ""));
    }

    @Test
    public void cohortCompletenessNeedsManifestAndScope() {
        CohortCompleteness.Result admin = CohortCompleteness.evaluate(
                "super_admin", true, true, 100, 100, false);
        assertTrue(admin.streamComplete);
        assertTrue(admin.gradeComplete);
        CohortCompleteness.Result parent = CohortCompleteness.evaluate(
                "parent", true, true, 2, 2, false);
        assertFalse(parent.streamComplete);
        assertFalse(parent.gradeComplete);
        CohortCompleteness.Result teacher = CohortCompleteness.evaluate(
                "teacher", true, true, 40, 40, true);
        assertTrue(teacher.streamComplete);
        assertFalse(teacher.gradeComplete);
        CohortCompleteness.Result incomplete = CohortCompleteness.evaluate(
                "admin", true, true, 100, 99, false);
        assertFalse(incomplete.streamComplete);
        CohortCompleteness.Result noManifest = CohortCompleteness.evaluate(
                "admin", false, false, null, 100, false);
        assertFalse(noManifest.gradeComplete);
    }

    @Test
    public void classTeacherGateNeedsExactGradeStreamAndActiveYear() {
        // Exact target in the active year: proves stream only.
        assertTrue(CohortCompleteness.isExactClassTeacherAssignment(
                "class_teacher", "g7", "north", "g7", "north", true));
        assertTrue(CohortCompleteness.isExactClassTeacherAssignment(
                "class", "g7", "north", "g7", "north", true));
        // Another stream / grade / kind proves nothing here.
        assertFalse(CohortCompleteness.isExactClassTeacherAssignment(
                "class_teacher", "g7", "south", "g7", "north", true));
        assertFalse(CohortCompleteness.isExactClassTeacherAssignment(
                "class_teacher", "g8", "north", "g7", "north", true));
        assertFalse(CohortCompleteness.isExactClassTeacherAssignment(
                "subject_teacher", "g7", "north", "g7", "north", true));
        // Null assignment grade/stream is not a wildcard.
        assertFalse(CohortCompleteness.isExactClassTeacherAssignment(
                "class_teacher", null, null, "g7", "north", true));
        assertFalse(CohortCompleteness.isExactClassTeacherAssignment(
                "class_teacher", "g7", null, "g7", "north", true));
        // Assignments carry no year: historical year never proved.
        assertFalse(CohortCompleteness.isExactClassTeacherAssignment(
                "class_teacher", "g7", "north", "g7", "north", false));
    }

    @Test
    public void activeYearMustBeProvedNotAssumed() {
        assertTrue(CohortCompleteness.isActiveYear("y2", "y2", false));
        // Profile wins over a stale isCurrent marker.
        assertFalse(CohortCompleteness.isActiveYear("y1", "y2", true));
        assertTrue(CohortCompleteness.isActiveYear("y2", null, true));
        assertFalse(CohortCompleteness.isActiveYear("y1", null, false));
        assertFalse(CohortCompleteness.isActiveYear(null, null, true));
        assertFalse(CohortCompleteness.isActiveYear("y2", " ", false));
    }

    @Test
    public void historicalPlacementNeverFallsBackToCurrentClass() {
        // Synced placement wins in any year.
        assertArrayEquals(new String[]{"g6", "south"},
                CohortCompleteness.resolvePlacement(
                        "g6", "south", "g7", "north", false));
        assertArrayEquals(new String[]{"g6", "south"},
                CohortCompleteness.resolvePlacement(
                        "g6", "south", "g7", "north", true));
        // Current class only for the proved active year.
        assertArrayEquals(new String[]{"g7", "north"},
                CohortCompleteness.resolvePlacement(
                        null, null, "g7", "north", true));
        // Historical year, no placement: unresolved, no substitute.
        assertNull(CohortCompleteness.resolvePlacement(
                null, null, "g7", "north", false));
        // Partial placement is not a placement.
        assertNull(CohortCompleteness.resolvePlacement(
                "g6", null, "g7", "north", false));
        assertNull(CohortCompleteness.resolvePlacement(
                null, null, null, null, true));
    }
}
