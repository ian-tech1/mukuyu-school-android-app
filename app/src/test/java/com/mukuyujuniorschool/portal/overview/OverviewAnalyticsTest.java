package com.mukuyujuniorschool.portal.overview;

import com.mukuyujuniorschool.portal.marks.MarksCalculator;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Scoped Overview KPIs + Interventions from plain rows. Missing marks
 * are excluded, never zero; seeded bands EE1 90 .. BE2 1.
 */
public final class OverviewAnalyticsTest {

    private static OverviewAnalytics.LearnerRow learner(String id,
            String name, String grade, String stream, String status,
            String gender) {
        OverviewAnalytics.LearnerRow row = new OverviewAnalytics.LearnerRow();
        row.id = id;
        row.name = name;
        row.admissionNumber = "ADM-" + id;
        row.gender = gender;
        row.dateOfBirth = "2012-01-01";
        row.gradeId = grade;
        row.streamId = stream;
        row.status = status;
        row.hasParentLink = true;
        return row;
    }

    private static OverviewAnalytics.MarkRow mark(String learner,
            String subject, String exam, String year, String term,
            Double score) {
        OverviewAnalytics.MarkRow row = new OverviewAnalytics.MarkRow();
        row.learnerId = learner;
        row.subjectId = subject;
        row.examId = exam;
        row.yearId = year;
        row.termId = term;
        row.score = score;
        return row;
    }

    private static OverviewAnalytics.NamedRow named(String id, String name) {
        return new OverviewAnalytics.NamedRow(id, name);
    }

    /** Two grades, two streams in grade 7, two subjects, one exam. */
    private static OverviewAnalytics.Input input() {
        OverviewAnalytics.Input input = new OverviewAnalytics.Input();
        input.today = "2026-12-21";
        input.grades.add(named("g7", "Grade 7"));
        input.grades.add(named("g8", "Grade 8"));
        OverviewAnalytics.NamedRow north = named("s7n", "NORTH");
        north.gradeId = "g7";
        north.classTeacherLabel = "Teacher A";
        OverviewAnalytics.NamedRow south = named("s7s", "SOUTH");
        south.gradeId = "g7";
        OverviewAnalytics.NamedRow g8stream = named("s8n", "NORTH");
        g8stream.gradeId = "g8";
        input.streams.add(north);
        input.streams.add(south);
        input.streams.add(g8stream);
        input.subjects.add(named("maths", "Mathematics"));
        input.subjects.add(named("eng", "English"));
        input.exams.add(named("e1", "End term"));
        input.years.add(named("y2025", "2025"));
        input.years.add(named("y2026", "2026"));
        input.terms.add(named("t1", "Term 1"));
        OverviewAnalytics.NamedRow t2 = named("t2", "Term 2");
        t2.sortOrder = 1;
        input.terms.get(0).sortOrder = 0;
        input.terms.add(t2);
        input.bands = MarksCalculator.SEEDED_BANDS;

        input.learners.add(learner("l1", "Learner One", "g7", "s7n",
                "active", "FEMALE"));
        input.learners.add(learner("l2", "Learner Two", "g7", "s7n",
                "active", "MALE"));
        input.learners.add(learner("l3", "Learner Three", "g7", "s7s",
                "active", "FEMALE"));
        input.learners.add(learner("l4", "Learner Four", "g8", "s8n",
                "active", "MALE"));
        input.learners.add(learner("l5", "Learner Five", "g7", "s7n",
                "archived", "MALE"));

        // Term 2 2026: l1 mean 80, l2 mean 40 (needs support),
        // l3 mean 60, l4 mean 90, archived l5 excluded everywhere.
        input.marks.add(mark("l1", "maths", "e1", "y2026", "t2", 70.0));
        input.marks.add(mark("l1", "eng", "e1", "y2026", "t2", 90.0));
        input.marks.add(mark("l2", "maths", "e1", "y2026", "t2", 30.0));
        input.marks.add(mark("l2", "eng", "e1", "y2026", "t2", 50.0));
        input.marks.add(mark("l3", "maths", "e1", "y2026", "t2", 60.0));
        input.marks.add(mark("l3", "eng", "e1", "y2026", "t2", null));
        input.marks.add(mark("l4", "maths", "e1", "y2026", "t2", 90.0));
        input.marks.add(mark("l4", "eng", "e1", "y2026", "t2", 90.0));
        input.marks.add(mark("l5", "maths", "e1", "y2026", "t2", 100.0));
        // Previous term for trend insights: l1 was 60, l2 was 60.
        input.marks.add(mark("l1", "maths", "e1", "y2026", "t1", 60.0));
        input.marks.add(mark("l2", "maths", "e1", "y2026", "t1", 60.0));
        // Earlier year for mean-by-year.
        input.marks.add(mark("l1", "maths", "e1", "y2025", "t2", 50.0));
        return input;
    }

    private static OverviewAnalytics.Scope scope() {
        OverviewAnalytics.Scope scope = new OverviewAnalytics.Scope();
        scope.yearId = "y2026";
        scope.termId = "t2";
        scope.gradeId = "g7";
        scope.streamId = "s7n";
        scope.interventionGradeId = "g7";
        scope.interventionActiveOnly = true;
        return scope;
    }

    @Test
    public void kpisFollowYearTermGradeStreamScope() {
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope());
        // Active learners in Grade 7 NORTH only (archived excluded).
        assertEquals(2, result.learnerCount);
        assertEquals(1, result.archivedInScope);
        // (70+90+30+50)/4, archived 100 and other streams excluded.
        assertEquals(60.0, result.schoolMean, 0.001);
        assertEquals(4, result.recordedMarks);
        assertEquals(4, result.expectedMarks);
        // Top class compares grades this term: Grade 8 mean 90.
        assertEquals("Grade 8", result.topClassLabel);
        assertEquals(90.0, result.topClassMean, 0.001);
        // Top stream compares streams in Grade 7: SOUTH 60 (missing
        // English excluded) vs NORTH 60 -> tie broken by label, both 60.
        assertEquals(60.0, result.topStreamMean, 0.001);
        assertTrue(result.topStreamLabel.startsWith("Grade 7 "));
    }

    @Test
    public void changingScopeChangesKpis() {
        OverviewAnalytics.Scope scope = scope();
        scope.streamId = "s7s";
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope);
        assertEquals(1, result.learnerCount);
        // Only the recorded 60 counts; missing English is not zero.
        assertEquals(60.0, result.schoolMean, 0.001);
        assertEquals(1, result.recordedMarks);
        assertEquals(2, result.expectedMarks);
        assertEquals(1, result.incompleteLearners);

        scope.yearId = "y2025";
        result = OverviewAnalytics.compute(input(), scope);
        assertNull(result.schoolMean);
        assertEquals(0, result.recordedMarks);
    }

    @Test
    public void meanByYearUsesGradeStreamScopeAcrossTerms() {
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope());
        assertEquals(2, result.meanByYear.size());
        assertEquals("2025", result.meanByYear.get(0).label);
        assertEquals(50.0, result.meanByYear.get(0).mean, 0.001);
        assertEquals("2026", result.meanByYear.get(1).label);
        // Term 1 + Term 2 marks for Grade 7 NORTH active learners.
        assertEquals((70 + 90 + 30 + 50 + 60 + 60) / 6.0,
                result.meanByYear.get(1).mean, 0.001);
    }

    @Test
    public void interventionsGradeScopeAndActiveOnly() {
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope());
        assertEquals(21, result.interventionTiles.size());
        assertEquals(10, result.insights.size());
        // Grade 7 active: l2 (40) needs support, nobody on watchlist
        // (l3 is 60, at/above ME1 58).
        assertEquals(1, result.needsSupport.size());
        assertEquals("l2", result.needsSupport.get(0).learnerId);
        assertEquals(0, result.watchlist.size());
        assertEquals(41.0, result.supportThreshold, 0.001);
        assertEquals(58.0, result.watchThreshold, 0.001);

        OverviewAnalytics.Scope all = scope();
        all.interventionGradeId = null;
        all.interventionActiveOnly = false;
        OverviewAnalytics.Result allResult =
                OverviewAnalytics.compute(input(), all);
        // Archived learner joins the interventions population.
        assertEquals(5, allResult.interventionLearners.size());
        assertEquals("All grades", allResult.interventionScopeLabel);
    }

    @Test
    public void trendInsightsComparePreviousTerm() {
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope());
        // l2: 60 -> 40 biggest drop; l1: 60 -> 80 most improved.
        OverviewAnalytics.Tile drop = result.insights.get(0);
        assertTrue(drop.available);
        assertEquals("-20.0", drop.value);
        assertTrue(drop.detail.contains("Learner Two"));
        OverviewAnalytics.Tile improved = result.insights.get(1);
        assertEquals("+20.0", improved.value);
        assertTrue(improved.detail.contains("Learner One"));
    }

    @Test
    public void unavailableTilesAreHonest() {
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope());
        assertEquals(3, result.unavailableTiles.size());
        for (OverviewAnalytics.Tile tile : result.unavailableTiles) {
            assertFalse(tile.available);
            assertEquals("Unavailable", tile.value);
        }
        // No staff directory in the fixture -> role coverage says so.
        assertTrue(result.roleCoverageLines.get(0)
                .contains("No staff directory"));
        // No attendance rows -> attendance concern unavailable, not 0.
        OverviewAnalytics.Tile attendance = result.interventionTiles.get(10);
        assertFalse(attendance.available);
    }

    @Test
    public void attendanceIsFractionNeverPercent() {
        OverviewAnalytics.Input input = input();
        for (int day = 1; day <= 4; day++) {
            OverviewAnalytics.AttendanceRow row =
                    new OverviewAnalytics.AttendanceRow();
            row.learnerId = "l2";
            row.status = day <= 3 ? "absent" : "present";
            row.date = "2026-12-0" + day;
            input.attendance.add(row);
        }
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input, scope());
        OverviewAnalytics.Tile concern = result.interventionTiles.get(10);
        assertTrue(concern.available);
        assertEquals("1", concern.value);
        assertTrue(concern.detail.contains("1/4 learner-days present"));
        assertFalse(concern.detail.contains("%"));
    }

    @Test
    public void csvExportContainsScopeTilesAndWatchlist() {
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope());
        String csv = OverviewAnalytics.toCsv(result);
        assertTrue(csv.contains("Term 2"));
        assertTrue(csv.contains("Grade 7"));
        assertTrue(csv.contains("1. Learner risk watchlist"));
        assertTrue(csv.contains("Learner Two"));
        assertTrue(csv.contains("Unavailable"));
        // Formula-injection guard.
        assertEquals("'=1+1", OverviewAnalytics.csvCell("=1+1"));
        assertEquals("\"a,b\"", OverviewAnalytics.csvCell("a,b"));
    }

    @Test
    public void emptyInputNeverInventsNumbers() {
        OverviewAnalytics.Result result = OverviewAnalytics.compute(
                new OverviewAnalytics.Input(), scope());
        assertEquals(0, result.learnerCount);
        assertNull(result.schoolMean);
        assertNull(result.topClassLabel);
        assertNull(result.topStreamLabel);
        assertEquals(21, result.interventionTiles.size());
        assertEquals(10, result.insights.size());
    }
}
