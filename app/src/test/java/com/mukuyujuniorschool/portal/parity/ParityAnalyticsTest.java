package com.mukuyujuniorschool.portal.parity;

import com.mukuyujuniorschool.portal.marks.MarksCalculator;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class ParityAnalyticsTest {
    private static ParityAnalytics.Score score(String learner, String subject,
            String subjectName, Double value) {
        ParityAnalytics.Score score =
                new ParityAnalytics.Score(learner, subject, value);
        score.subjectName = subjectName;
        return score;
    }

    @Test
    public void missingMarksAreExcludedNeverZero() {
        assertEquals(80.0, ParityAnalytics.mean(
                Arrays.asList(70.0, null, 90.0)), 0.001);
        assertNull(ParityAnalytics.mean(Arrays.asList(null, null)));
        assertNull(ParityAnalytics.mean(null));
        assertEquals("\u2014", ParityAnalytics.formatMean(null));
    }

    @Test
    public void subjectMeansBestFirstUnrecordedLast() {
        List<ParityAnalytics.GroupMean> means = ParityAnalytics.subjectMeans(
                Arrays.asList(
                        score("l1", "maths", "Mathematics", 80.0),
                        score("l2", "maths", "Mathematics", 60.0),
                        score("l1", "eng", "English", 90.0),
                        score("l1", "sci", "Science", null)));
        assertEquals("English", means.get(0).label);
        assertEquals(90.0, means.get(0).mean, 0.001);
        assertEquals("Mathematics", means.get(1).label);
        assertEquals(70.0, means.get(1).mean, 0.001);
        assertEquals(2, means.get(1).recorded);
        assertEquals("Science", means.get(2).label);
        assertNull(means.get(2).mean);
    }

    @Test
    public void meritLeavesLearnersWithoutMarksUnranked() {
        Map<String, String> names = new LinkedHashMap<String, String>();
        names.put("l1", "Amina");
        names.put("l2", "Baraka");
        names.put("l3", "Chao");
        List<MarksCalculator.LearnerResult> merit = ParityAnalytics.merit(
                names,
                Arrays.asList(
                        score("l1", "maths", "Mathematics", 80.0),
                        score("l2", "maths", "Mathematics", 80.0),
                        score("l3", "maths", "Mathematics", null)),
                MarksCalculator.SEEDED_BANDS);
        assertEquals(1, merit.get(0).position);
        assertEquals(1, merit.get(1).position);
        assertEquals("Chao", merit.get(2).fullName);
        assertEquals(0, merit.get(2).position);
        assertNull(merit.get(2).average);
    }

    @Test
    public void bandDistributionAndIncompleteCounts() {
        Map<String, String> names = new LinkedHashMap<String, String>();
        names.put("l1", "Amina");
        names.put("l2", "Baraka");
        List<MarksCalculator.LearnerResult> merit = ParityAnalytics.merit(
                names,
                Arrays.asList(
                        score("l1", "maths", "Mathematics", 95.0),
                        score("l1", "eng", "English", 95.0),
                        score("l2", "maths", "Mathematics", 50.0)),
                MarksCalculator.SEEDED_BANDS);
        Map<String, Integer> distribution = ParityAnalytics.bandDistribution(
                merit, MarksCalculator.SEEDED_BANDS);
        assertEquals(Integer.valueOf(1), distribution.get("EE1"));
        assertEquals(Integer.valueOf(1), distribution.get("ME2"));
        assertEquals(Integer.valueOf(0), distribution.get("BE2"));
        assertEquals(1, ParityAnalytics.incompleteLearners(merit, 2));
        assertEquals(0, ParityAnalytics.incompleteLearners(merit, 0));
    }

    @Test
    public void periodMeansKeepFirstSeenOrder() {
        ParityAnalytics.Score first = score("l1", "maths", "Mathematics", 60.0);
        first.periodLabel = "Term 1 2026";
        ParityAnalytics.Score second = score("l1", "maths", "Mathematics", 80.0);
        second.periodLabel = "Term 2 2026";
        List<ParityAnalytics.GroupMean> means =
                ParityAnalytics.periodMeans(Arrays.asList(first, second));
        assertEquals("Term 1 2026", means.get(0).label);
        assertEquals("Term 2 2026", means.get(1).label);
    }

    @Test
    public void genderMeansAndLabels() {
        ParityAnalytics.Score girl = score("l1", "maths", "Mathematics", 70.0);
        girl.gender = "FEMALE";
        ParityAnalytics.Score boy = score("l2", "maths", "Mathematics", 50.0);
        boy.gender = "MALE";
        List<ParityAnalytics.GroupMean> means =
                ParityAnalytics.genderMeans(Arrays.asList(girl, boy));
        assertEquals("Female", means.get(0).label);
        assertEquals(70.0, means.get(0).mean, 0.001);
        assertEquals("Male", means.get(1).label);
        assertEquals("Not recorded", ParityAnalytics.genderLabel(null));
    }

    @Test
    public void completionAndAttendanceLabels() {
        assertEquals(Integer.valueOf(50),
                ParityAnalytics.completionPercent(5, 10));
        assertNull(ParityAnalytics.completionPercent(0, 0));
        assertEquals("18/20 days present",
                ParityAnalytics.attendanceFraction(18, 20));
        assertTrue(ParityAnalytics.attendanceFraction(0, 0)
                .contains("No attendance"));
        assertEquals("Super admin", ParityAnalytics.roleLabel("super_admin"));
        assertEquals("Teacher", ParityAnalytics.roleLabel("teacher"));
    }

    @Test
    public void streamMeansBestFirstMissingExcluded() {
        ParityAnalytics.Score a = score("l1", "maths", "Mathematics", 80.0);
        a.gradeId = "g7"; a.gradeName = "Grade 7";
        a.streamId = "north"; a.streamName = "North";
        ParityAnalytics.Score b = score("l2", "maths", "Mathematics", null);
        b.gradeId = "g7"; b.gradeName = "Grade 7";
        b.streamId = "north"; b.streamName = "North";
        ParityAnalytics.Score c = score("l3", "maths", "Mathematics", 40.0);
        c.gradeId = "g7"; c.gradeName = "Grade 7";
        c.streamId = "south"; c.streamName = "South";
        List<ParityAnalytics.GroupMean> means =
                ParityAnalytics.streamMeans(Arrays.asList(a, b, c));
        assertEquals("Grade 7 North", means.get(0).label);
        assertEquals(80.0, means.get(0).mean, 0.001);
        assertEquals(1, means.get(0).recorded);
        assertEquals("Grade 7 South", means.get(1).label);
    }
}
