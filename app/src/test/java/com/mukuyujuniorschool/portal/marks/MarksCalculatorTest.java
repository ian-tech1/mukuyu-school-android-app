package com.mukuyujuniorschool.portal.marks;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

/** Worked examples pinning the verified formulae. */
public final class MarksCalculatorTest {
    private static List<Double> scores(Double... values) {
        return Arrays.asList(values);
    }

    @Test
    public void seededBandBoundaries() {
        assertEquals("EE1", MarksCalculator.gradeFor(90.0, MarksCalculator.SEEDED_BANDS));
        assertEquals("EE1", MarksCalculator.gradeFor(100.0, MarksCalculator.SEEDED_BANDS));
        assertEquals("EE2", MarksCalculator.gradeFor(89.9, MarksCalculator.SEEDED_BANDS));
        assertEquals("EE2", MarksCalculator.gradeFor(75.0, MarksCalculator.SEEDED_BANDS));
        assertEquals("ME1", MarksCalculator.gradeFor(58.0, MarksCalculator.SEEDED_BANDS));
        assertEquals("ME2", MarksCalculator.gradeFor(41.0, MarksCalculator.SEEDED_BANDS));
        assertEquals("AE1", MarksCalculator.gradeFor(31.0, MarksCalculator.SEEDED_BANDS));
        assertEquals("AE2", MarksCalculator.gradeFor(21.0, MarksCalculator.SEEDED_BANDS));
        assertEquals("BE1", MarksCalculator.gradeFor(11.0, MarksCalculator.SEEDED_BANDS));
        assertEquals("BE2", MarksCalculator.gradeFor(1.0, MarksCalculator.SEEDED_BANDS));
        assertEquals("BE2", MarksCalculator.gradeFor(0.0, MarksCalculator.SEEDED_BANDS));
        assertEquals("BE2", MarksCalculator.gradeFor(0.5, MarksCalculator.SEEDED_BANDS));
        assertNull(MarksCalculator.gradeFor(null, MarksCalculator.SEEDED_BANDS));
    }

    @Test
    public void missingMarksExcludedNeverZero() {
        // Worked example: 80 and 60 recorded, one missing.
        // Total 140, average 70 (not 140/3=46.7), grade ME1.
        MarksCalculator.LearnerResult result = MarksCalculator.result(
                "l1", "Amina", scores(80.0, null, 60.0), MarksCalculator.SEEDED_BANDS);
        assertEquals(2, result.recordedCount);
        assertEquals(140.0, result.total, 0.001);
        assertEquals(70.0, result.average, 0.001);
        assertEquals("ME1", result.grade);
    }

    @Test
    public void noMarksMeansNoAverageNoGradeUnranked() {
        MarksCalculator.LearnerResult empty = MarksCalculator.result(
                "l2", "Baraka", scores(null, null), MarksCalculator.SEEDED_BANDS);
        assertNull(empty.average);
        assertNull(empty.grade);
        List<MarksCalculator.LearnerResult> merit = MarksCalculator.rank(Arrays.asList(
                empty,
                MarksCalculator.result("l1", "Amina", scores(50.0),
                        MarksCalculator.SEEDED_BANDS)));
        assertEquals("Amina", merit.get(0).fullName);
        assertEquals(1, merit.get(0).position);
        assertEquals(0, merit.get(1).position);
    }

    @Test
    public void competitionPositionsWithTies() {
        // Totals 90, 80, 160, 70 -> order C,A,B,D positions 1,2,3,4.
        List<MarksCalculator.LearnerResult> merit = MarksCalculator.rank(Arrays.asList(
                MarksCalculator.result("a", "A", scores(90.0), MarksCalculator.SEEDED_BANDS),
                MarksCalculator.result("b", "B", scores(80.0), MarksCalculator.SEEDED_BANDS),
                MarksCalculator.result("c", "C", scores(70.0, 90.0),
                        MarksCalculator.SEEDED_BANDS),
                MarksCalculator.result("d", "D", scores(70.0), MarksCalculator.SEEDED_BANDS)));
        assertEquals("C", merit.get(0).fullName);
        assertEquals(1, merit.get(0).position);
        assertEquals(2, merit.get(1).position);
        assertEquals(3, merit.get(2).position);
        assertEquals(4, merit.get(3).position);
    }

    @Test
    public void rankingUsesTotalMarksNotAverage() {
        List<MarksCalculator.LearnerResult> merit = MarksCalculator.rank(Arrays.asList(
                MarksCalculator.result("a", "OneSubject", scores(100.0), MarksCalculator.SEEDED_BANDS),
                MarksCalculator.result("b", "FiveSubjects", scores(80.0,80.0,80.0,80.0,80.0), MarksCalculator.SEEDED_BANDS)));
        assertEquals("FiveSubjects", merit.get(0).fullName);
        assertEquals(1, merit.get(0).position);
        assertEquals(2, merit.get(1).position);
    }

    @Test
    public void classAverageExcludesLearnersWithoutMarks() {
        List<MarksCalculator.LearnerResult> results = Arrays.asList(
                MarksCalculator.result("a", "A", scores(80.0), MarksCalculator.SEEDED_BANDS),
                MarksCalculator.result("b", "B", scores(60.0), MarksCalculator.SEEDED_BANDS),
                MarksCalculator.result("c", "C", scores((Double) null),
                        MarksCalculator.SEEDED_BANDS));
        assertEquals(70.0, MarksCalculator.classAverage(results), 0.001);
    }

    @Test
    public void parseScoreValidation() {
        assertNull(MarksCalculator.parseScore(""));
        assertNull(MarksCalculator.parseScore("  "));
        assertEquals(74.5, MarksCalculator.parseScore("74.5"), 0.001);
        try {
            MarksCalculator.parseScore("101");
            fail("101 must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            MarksCalculator.parseScore("abc");
            fail("text must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
