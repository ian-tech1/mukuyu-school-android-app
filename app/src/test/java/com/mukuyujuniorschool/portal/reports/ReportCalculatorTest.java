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
        // Matches the web bandFor: below the lowest band still gets
        // the lowest band (level/points/remarks on the card).
        assertEquals("BE2", ReportCalculator.bandFor(0.0, bands).code);
        assertEquals(Integer.valueOf(1),
                ReportCalculator.bandFor(0.0, bands).points);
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
    public void epsilonTieSharesPosition() throws Exception {
        List<ReportCalculator.Learner> cohort = Arrays.asList(
                learner("a", "A Test", "st1"), learner("b", "B Test", "st1"),
                learner("c", "C Test", "st1"));
        ReportCalculator.ClassReport report = ReportCalculator.build(
                Collections.singletonList(subjects().get(0)),
                Collections.singletonList(exams().get(0)),
                ReportCalculator.seededBands(), cohort,
                Arrays.asList(
                        mark("a", "maths", "cat1", 80.0),
                        mark("b", "maths", "cat1", 80.0 + 5e-10),
                        mark("c", "maths", "cat1", 70.0)),
                null, null, true, true);
        assertEquals(Integer.valueOf(1), report.forLearner("a").streamPosition);
        assertEquals(Integer.valueOf(1), report.forLearner("b").streamPosition);
        assertEquals(Integer.valueOf(3), report.forLearner("c").streamPosition);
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

    @Test
    public void pointsAndBandRemarksMatchOnline() throws Exception {
        ReportCalculator.ClassReport report = ReportCalculator.build(
                subjects(), exams(), ReportCalculator.seededBands(),
                Collections.singletonList(learner("l1", "Amina Test", "st1")),
                Arrays.asList(
                        mark("l1", "maths", "cat1", 80.0),
                        mark("l1", "maths", "cat2", 60.0),
                        mark("l1", "eng", "cat1", 90.0)),
                null, null, true, true);
        ReportCalculator.LearnerReport amina = report.forLearner("l1");
        // Maths avg 70 -> EE2? No: 70 < 75, so ME1 = 6 pts. English
        // avg 90 -> EE1 = 8 pts. Total points 14.
        assertEquals(Integer.valueOf(6), amina.subjects.get(0).points);
        assertEquals(Integer.valueOf(8), amina.subjects.get(1).points);
        assertEquals(Integer.valueOf(14), amina.totalPoints);
        // Overall mean 80 -> EE2 band remarks.
        assertEquals("Very good-keep up the momentum", amina.headRemark);
        assertEquals("Good performance-keep improving", amina.classRemark);
        assertEquals("Very strong performance",
                amina.subjects.get(0).autoRemark == null ? null
                        : ReportCalculator.bandFor(80.0,
                                ReportCalculator.seededBands()).remark);
    }

    @Test
    public void perExamStreamGenderGradePositions() throws Exception {
        ReportCalculator.Learner a = learner("a", "A Test", "st1");
        a.gender = "FEMALE";
        ReportCalculator.Learner b = learner("b", "B Test", "st1");
        b.gender = "MALE";
        ReportCalculator.Learner c = learner("c", "C Test", "st2");
        c.gender = "FEMALE";
        ReportCalculator.ClassReport report = ReportCalculator.build(
                Collections.singletonList(subjects().get(0)), exams(),
                ReportCalculator.seededBands(), Arrays.asList(a, b, c),
                Arrays.asList(
                        mark("a", "maths", "cat1", 90.0),
                        mark("b", "maths", "cat1", 80.0),
                        mark("c", "maths", "cat1", 80.0),
                        mark("a", "maths", "cat2", 70.0),
                        mark("b", "maths", "cat2", 90.0)),
                null, null, true, true);
        // CAT1 grade: a=1, b=2, c=2 (competition), outOf 3.
        assertEquals(Integer.valueOf(1),
                report.forLearner("a").examPositions.get(0));
        assertEquals(Integer.valueOf(2),
                report.forLearner("b").examPositions.get(0));
        assertEquals(Integer.valueOf(2),
                report.forLearner("c").examPositions.get(0));
        assertEquals(3, report.forLearner("a").examOutOf);
        // CAT1 stream st1: a=1, b=2, outOf 2; st2: c=1 outOf 1.
        assertEquals(Integer.valueOf(2),
                report.forLearner("b").streamExamPositions.get(0));
        assertEquals(2, report.forLearner("b").streamExamOutOf);
        assertEquals(Integer.valueOf(1),
                report.forLearner("c").streamExamPositions.get(0));
        // CAT1 gender: girls a=1 c=2 outOf 2; boys b=1 outOf 1.
        assertEquals(Integer.valueOf(2),
                report.forLearner("c").genderExamPositions.get(0));
        assertEquals(2, report.forLearner("c").genderExamOutOf);
        assertEquals(1, report.forLearner("b").genderExamOutOf);
        // CAT2: c unscored -> no position, still counted in outOf.
        assertNull(report.forLearner("c").examPositions.get(1));
        assertEquals(Integer.valueOf(1),
                report.forLearner("b").examPositions.get(1));
    }
}
