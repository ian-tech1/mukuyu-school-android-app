package com.mukuyujuniorschool.portal.reports;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

/** Worked examples pinning report formulae and unavailable-data rules. */
public final class ReportCalculatorTest {
    private static ReportCalculator.Learner learner(
            String id, String name, String streamId) {
        ReportCalculator.Learner learner = new ReportCalculator.Learner();
        learner.id = id;
        learner.fullName = name;
        learner.gradeId = "g1";
        learner.gradeName = "Grade 7";
        learner.streamId = streamId;
        learner.streamName = streamId;
        return learner;
    }

    private static List<ReportCalculator.Subject> subjects() {
        return Arrays.asList(
                new ReportCalculator.Subject("maths", "Mathematics"),
                new ReportCalculator.Subject("eng", "English"));
    }

    private static List<ReportCalculator.Exam> exams() {
        return Arrays.asList(
                new ReportCalculator.Exam("cat1", "CAT 1"),
                new ReportCalculator.Exam("cat2", "CAT 2"));
    }

    private static ReportCalculator.Mark mark(
            String learner, String subject, String exam, Double score) {
        return new ReportCalculator.Mark(learner, subject, exam, score, "recorded");
    }

    /**
     * Parity vector (Phase 0 section 4.1): Maths 80/60 (avg 70),
     * English 90/missing (avg 90) -> CAT1 total 170 mean 85, CAT2
     * total 60 mean 60, avgTotal 160, avgMean 80. Missing is excluded,
     * never zero: English average is 90, not 45.
     */
    @Test
    public void parityVectorMissingExcluded() throws Exception {
        ReportCalculator.ClassReport report = ReportCalculator.build(
                subjects(), exams(), ReportCalculator.seededBands(),
                Collections.singletonList(learner("l1", "Amina Test", "st1")),
                Arrays.asList(
                        mark("l1", "maths", "cat1", 80.0),
                        mark("l1", "maths", "cat2", 60.0),
                        mark("l1", "eng", "cat1", 90.0)),
                null, null, true, true);
        ReportCalculator.LearnerReport amina = report.forLearner("l1");
        assertEquals(70.0, amina.subjects.get(0).average, 0.001);
        assertEquals("ME1", amina.subjects.get(0).level);
        assertEquals(90.0, amina.subjects.get(1).average, 0.001);
        assertEquals("EE1", amina.subjects.get(1).level);
        assertNull(amina.subjects.get(1).scores.get(1));
        assertEquals(170.0, amina.examTotals.get(0), 0.001);
        assertEquals(85.0, amina.examMeans.get(0), 0.001);
        assertEquals(60.0, amina.examTotals.get(1), 0.001);
        assertEquals(60.0, amina.examMeans.get(1), 0.001);
        assertEquals(160.0, amina.avgTotal, 0.001);
        assertEquals(80.0, amina.avgMean, 0.001);
        assertEquals("EE2", amina.overallLevel);
        assertEquals(Integer.valueOf(1), amina.streamPosition);
        assertEquals(80.0, report.streamPeriodAverage, 0.001);
    }

    @Test
    public void seededBandBoundaries() {
        List<ReportCalculator.Band> bands = ReportCalculator.seededBands();
        assertEquals("EE1", ReportCalculator.bandFor(90.0, bands).code);
        assertEquals("EE2", ReportCalculator.bandFor(89.9, bands).code);
        assertEquals("EE2", ReportCalculator.bandFor(75.0, bands).code);
        assertEquals("ME1", ReportCalculator.bandFor(58.0, bands).code);
        assertEquals("ME2", ReportCalculator.bandFor(41.0, bands).code);
        assertEquals("AE1", ReportCalculator.bandFor(31.0, bands).code);
        assertEquals("AE2", ReportCalculator.bandFor(21.0, bands).code);
        assertEquals("BE1", ReportCalculator.bandFor(11.0, bands).code);
        assertEquals("BE2", ReportCalculator.bandFor(1.0, bands).code);
        // Matches MarksCalculator: below the lowest band, no level.
        assertNull(ReportCalculator.bandFor(0.0, bands));
        assertNull(ReportCalculator.bandFor(null, bands));
    }

    /**
     * Competition positions 1, 2, 2, 4 with an unscored learner
     * unranked; outOf includes the unscored learner (5), while
     * subject outOf counts only scored learners.
     */
    @Test
    public void competitionPositionsAndOutOfRules() throws Exception {
        List<ReportCalculator.Learner> cohort = Arrays.asList(
                learner("a", "A Test", "st1"), learner("b", "B Test", "st1"),
                learner("c", "C Test", "st1"), learner("d", "D Test", "st1"),
                learner("e", "E Test", "st1"));
        ReportCalculator.ClassReport report = ReportCalculator.build(
                Collections.singletonList(subjects().get(0)),
                Collections.singletonList(exams().get(0)),
                ReportCalculator.seededBands(), cohort,
                Arrays.asList(
                        mark("a", "maths", "cat1", 90.0),
                        mark("b", "maths", "cat1", 80.0),
                        mark("c", "maths", "cat1", 80.0),
                        mark("d", "maths", "cat1", 70.0)),
                null, null, true, true);
        assertEquals(Integer.valueOf(1), report.forLearner("a").streamPosition);
        assertEquals(Integer.valueOf(2), report.forLearner("b").streamPosition);
        assertEquals(Integer.valueOf(2), report.forLearner("c").streamPosition);
        assertEquals(Integer.valueOf(4), report.forLearner("d").streamPosition);
        assertNull(report.forLearner("e").streamPosition);
        assertEquals(5, report.forLearner("a").streamOutOf);
        assertEquals(5, report.forLearner("a").gradeOutOf);
        assertEquals(4, report.forLearner("a").subjects.get(0).subjectOutOf);
        // Period average over the full cohort, unscored excluded:
        // (90 + 80 + 80 + 70) / 4 = 80.
        assertEquals(80.0, report.gradePeriodAverage, 0.001);
    }

    @Test
    public void incompleteCohortOmitsPositionsAndAverages() throws Exception {
        ReportCalculator.ClassReport report = ReportCalculator.build(
                subjects(), exams(), ReportCalculator.seededBands(),
                Collections.singletonList(learner("l1", "Amina Test", "st1")),
                Collections.singletonList(mark("l1", "maths", "cat1", 80.0)),
                null, null, false, false);
        ReportCalculator.LearnerReport amina = report.forLearner("l1");
        assertEquals(80.0, amina.avgMean, 0.001);
        assertNull(amina.streamPosition);
        assertNull(amina.gradePosition);
        assertNull(amina.subjects.get(0).subjectPosition);
        assertNull(report.streamPeriodAverage);
        assertNull(report.gradePeriodAverage);
    }

    @Test
    public void unavailableDataThrowsInsteadOfFakeReport() throws Exception {
        try {
            ReportCalculator.build(
                    Collections.<ReportCalculator.Subject>emptyList(), exams(),
                    ReportCalculator.seededBands(),
                    Collections.singletonList(learner("l1", "A Test", "st1")),
                    null, null, null, true, true);
            fail("no subjects must be unavailable");
        } catch (ReportUnavailableException expected) {
            // expected
        }
        try {
            ReportCalculator.build(
                    subjects(), exams(), ReportCalculator.seededBands(),
                    Collections.<ReportCalculator.Learner>emptyList(),
                    null, null, null, true, true);
            fail("empty cohort must be unavailable");
        } catch (ReportUnavailableException expected) {
            // expected
        }
        try {
            ReportCalculator.build(
                    subjects(), exams(), ReportCalculator.seededBands(),
                    Collections.singletonList(learner("l1", "A Test", "st1")),
                    Arrays.asList(
                            mark("l1", "maths", "cat1", 80.0),
                            mark("l1", "maths", "cat1", 81.0)),
                    null, null, true, true);
            fail("duplicate mark must be unavailable");
        } catch (ReportUnavailableException expected) {
            // expected
        }
        try {
            ReportCalculator.build(
                    subjects(), exams(), ReportCalculator.seededBands(),
                    Collections.singletonList(learner("l1", "A Test", "st1")),
                    Collections.singletonList(mark("l1", "maths", "cat1", 101.0)),
                    null, null, true, true);
            fail("out-of-range mark must be unavailable");
        } catch (ReportUnavailableException expected) {
            // expected
        }
    }

    @Test
    public void periodMustBeExplicit() {
        try {
            new ReportPeriod(null, "t1", Arrays.asList("cat1"));
            fail("missing year must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            new ReportPeriod("y1", "t1", Collections.<String>emptyList());
            fail("missing exams must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        ReportPeriod period = new ReportPeriod(
                "y1", "t1", Arrays.asList("cat1", "cat1", "cat2"));
        assertEquals(2, period.examIds.size());
    }
}
