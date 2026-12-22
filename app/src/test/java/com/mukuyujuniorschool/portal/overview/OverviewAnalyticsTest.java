package com.mukuyujuniorschool.portal.overview;

import com.mukuyujuniorschool.portal.marks.MarksCalculator;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Portal-exact Overview/Analysis calculations from plain Room rows
 * (dashboard-view.tsx + analysis-view.tsx +
 * school-intelligence-center.tsx). Missing marks are excluded, never
 * zero; seeded bands EE1 90 .. BE2 1; learner mean = mean of subject
 * averages; school mean = mean of learner means.
 */
public final class OverviewAnalyticsTest {

    private static OverviewAnalytics.LearnerRow learner(String id,
            String name, String grade, String stream, String status,
            String gender, String roll) {
        OverviewAnalytics.LearnerRow row =
                new OverviewAnalytics.LearnerRow();
        row.id = id;
        row.name = name;
        row.admissionNumber = "ADM-" + id;
        row.gender = gender;
        row.dateOfBirth = "2012-01-01";
        row.gradeId = grade;
        row.streamId = stream;
        row.status = status;
        row.cohortYear = "2026";
        row.roll = roll;
        row.hasParentLink = true;
        return row;
    }

    private static OverviewAnalytics.MarkRow mark(String learner,
            String subject, String exam, String year, String term,
            Double score) {
        return mark(learner, subject, exam, year, term, score, null, null);
    }

    private static OverviewAnalytics.MarkRow mark(String learner,
            String subject, String exam, String year, String term,
            Double score, String gradeId, String streamId) {
        OverviewAnalytics.MarkRow row = new OverviewAnalytics.MarkRow();
        row.learnerId = learner;
        row.subjectId = subject;
        row.examId = exam;
        row.yearId = year;
        row.termId = term;
        row.score = score;
        row.gradeId = gradeId;
        row.streamId = streamId;
        return row;
    }

    private static OverviewAnalytics.NamedRow named(String id, String name,
            int sort) {
        OverviewAnalytics.NamedRow row =
                new OverviewAnalytics.NamedRow(id, name);
        row.sortOrder = sort;
        return row;
    }

    /**
     * Grade 7 (NORTH/SOUTH) + Grade 8 (NORTH), Mathematics/English,
     * CAT 1/CAT 2, Term 2 2026 current.
     * Learner means: One 85, Two 35, Three 60 (English missing),
     * Four 90, Five 100 (archived; portal Overview does not filter
     * status).
     */
    private static OverviewAnalytics.Input input() {
        OverviewAnalytics.Input input = new OverviewAnalytics.Input();
        input.today = "2026-12-21";
        input.currentYearId = "y2026";
        input.currentTermId = "t2";
        input.closingDate = "2026-12-04";
        input.openingDate = "2027-01-05";
        OverviewAnalytics.NamedRow g7 = named("g7", "Grade 7", 0);
        g7.level = 7;
        OverviewAnalytics.NamedRow g8 = named("g8", "Grade 8", 1);
        g8.level = 8;
        input.grades.add(g7);
        input.grades.add(g8);
        OverviewAnalytics.NamedRow north = named("s7n", "NORTH", 0);
        north.gradeId = "g7";
        north.classTeacherLabel = "Teacher A";
        OverviewAnalytics.NamedRow south = named("s7s", "SOUTH", 1);
        south.gradeId = "g7";
        OverviewAnalytics.NamedRow g8stream = named("s8n", "NORTH", 2);
        g8stream.gradeId = "g8";
        input.streams.add(north);
        input.streams.add(south);
        input.streams.add(g8stream);
        OverviewAnalytics.NamedRow maths = named("maths", "Mathematics", 0);
        maths.shortName = "MATH";
        OverviewAnalytics.NamedRow eng = named("eng", "English", 1);
        eng.shortName = "ENG";
        input.subjects.add(maths);
        input.subjects.add(eng);
        input.exams.add(named("e1", "CAT 1", 0));
        input.exams.add(named("e2", "CAT 2", 1));
        OverviewAnalytics.NamedRow y2026 = named("y2026", "2026", 1);
        y2026.isCurrent = true;
        input.years.add(named("y2025", "2025", 0));
        input.years.add(y2026);
        input.terms.add(named("t1", "Term 1", 0));
        input.terms.add(named("t2", "Term 2", 1));
        input.bands = MarksCalculator.SEEDED_BANDS;

        input.learners.add(learner("l1", "Learner One", "g7", "s7n",
                "active", "FEMALE", "2"));
        input.learners.add(learner("l2", "Learner Two", "g7", "s7n",
                "active", "MALE", "1"));
        input.learners.add(learner("l3", "Learner Three", "g7", "s7s",
                "active", "FEMALE", "3"));
        input.learners.add(learner("l4", "Learner Four", "g8", "s8n",
                "active", "MALE", "1"));
        input.learners.add(learner("l5", "Learner Five", "g7", "s7n",
                "archived", "MALE", "4"));

        // Term 2 2026.
        input.marks.add(mark("l1", "maths", "e1", "y2026", "t2", 70.0));
        input.marks.add(mark("l1", "maths", "e2", "y2026", "t2", 90.0));
        input.marks.add(mark("l1", "eng", "e1", "y2026", "t2", 90.0));
        input.marks.add(mark("l1", "eng", "e2", "y2026", "t2", 90.0));
        input.marks.add(mark("l2", "maths", "e1", "y2026", "t2", 20.0));
        input.marks.add(mark("l2", "maths", "e2", "y2026", "t2", 40.0));
        input.marks.add(mark("l2", "eng", "e1", "y2026", "t2", 40.0));
        input.marks.add(mark("l3", "maths", "e1", "y2026", "t2", 60.0));
        input.marks.add(mark("l3", "maths", "e2", "y2026", "t2", 60.0));
        input.marks.add(mark("l3", "eng", "e1", "y2026", "t2", null));
        input.marks.add(mark("l4", "maths", "e1", "y2026", "t2", 90.0));
        input.marks.add(mark("l4", "maths", "e2", "y2026", "t2", 90.0));
        input.marks.add(mark("l4", "eng", "e1", "y2026", "t2", 90.0));
        input.marks.add(mark("l4", "eng", "e2", "y2026", "t2", 90.0));
        input.marks.add(mark("l5", "maths", "e1", "y2026", "t2", 100.0));
        input.marks.add(mark("l5", "maths", "e2", "y2026", "t2", 100.0));
        input.marks.add(mark("l5", "eng", "e1", "y2026", "t2", 100.0));
        input.marks.add(mark("l5", "eng", "e2", "y2026", "t2", 100.0));
        // Term 1 (must not leak into Term 2 figures).
        input.marks.add(mark("l1", "maths", "e1", "y2026", "t1", 10.0));
        // Past year, stamped class (mean-by-year + past-year scope).
        input.marks.add(mark("l1", "maths", "e1", "y2025", "t2", 50.0,
                "g7", "s7n"));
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

    private static OverviewAnalytics.Scope allScope() {
        OverviewAnalytics.Scope scope = scope();
        scope.gradeId = null;
        scope.streamId = null;
        scope.interventionGradeId = null;
        return scope;
    }

    @Test
    public void kpisUsePortalBoardSemanticsInsideScope() {
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope());
        // Status is not filtered online: archived Learner Five counts.
        assertEquals(3, result.learnerCount);
        assertEquals(1, result.archivedInScope);
        assertEquals("7: 3", result.learnersHint);
        // Mean of learner means (85 + 35 + 100) / 3, not mark-weighted.
        assertEquals(220.0 / 3.0, result.schoolMean, 0.001);
        assertEquals("Average across recorded marks · Term 2",
                result.schoolMeanHint);
        // Top class/stream are inside the selected scope only.
        assertEquals("Grade 7", result.topClassLabel);
        assertEquals("Mean 73.33", result.topClassHint);
        assertEquals("Grade 7 NORTH", result.topStreamLabel);
        assertEquals("Mean 73.33", result.topStreamHint);
        // Mark entry: 11 of 12 cells (Learner Two English CAT 2).
        assertEquals("11 of 12 expected scores are in (92%).",
                result.markEntryLine);
        assertEquals(11, result.recordedMarks);
        assertEquals(12, result.expectedMarks);
        assertEquals("Closing 2026-12-04 · Opening 2027-01-05"
                + " · current term", result.periodLine);
    }

    @Test
    public void allGradesAllStreamsScopeWorks() {
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), allScope());
        assertEquals(5, result.learnerCount);
        assertEquals("7: 4 · 8: 1", result.learnersHint);
        assertEquals(74.0, result.schoolMean, 0.001);
        assertEquals("Grade 8", result.topClassLabel);
        assertEquals("Mean 90.00", result.topClassHint);
        assertEquals("Grade 8 NORTH", result.topStreamLabel);
        assertEquals("All grades", result.gradeScopeLabel);
        assertEquals("All streams", result.streamScopeLabel);
    }

    @Test
    public void missingMarksExcludedNeverZero() {
        OverviewAnalytics.Scope scope = scope();
        scope.streamId = "s7s";
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope);
        assertEquals(1, result.learnerCount);
        // Only Mathematics 60 counts; missing English is not zero.
        assertEquals(60.0, result.schoolMean, 0.001);
        assertEquals("2 of 4 expected scores are in (50%).",
                result.markEntryLine);
    }

    @Test
    public void meanByYearSameTermAndScopeAllYears() {
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope());
        assertEquals(2, result.meanByYearTiles.size());
        assertEquals("2025", result.meanByYearTiles.get(0).label);
        assertEquals(50.0, result.meanByYearTiles.get(0).mean, 0.001);
        assertFalse(result.meanByYearTiles.get(0).selected);
        assertEquals("2026", result.meanByYearTiles.get(1).label);
        // Term 2 only; the Term 1 mark of 10 must not leak in.
        assertEquals(220.0 / 3.0, result.meanByYearTiles.get(1).mean,
                0.001);
        assertTrue(result.meanByYearTiles.get(1).selected);
    }

    @Test
    public void awardsExactRowsAndTies() {
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), allScope());
        assertEquals("Class and school awards · Term 2 2026",
                result.awardsTitle);
        List<String> labels = new ArrayList<String>();
        for (OverviewAnalytics.Row row : result.awardRows) {
            labels.add(row.label);
        }
        assertEquals("[Best boy North:, Best boy South:, "
                + "Best boy overall:, Best girl North:, Best girl South:, "
                + "Best girl overall:, Best student overall:, "
                + "Best in Mathematics:, Best in English:]",
                labels.toString());
        assertEquals("Learner Five", result.awardRows.get(0).value);
        assertEquals("—", result.awardRows.get(1).value);
        assertEquals("Learner One", result.awardRows.get(3).value);
        assertEquals("Learner Three", result.awardRows.get(4).value);
        assertEquals("Learner Five (100.00)",
                result.awardRows.get(7).value);
    }

    @Test
    public void markEntryAdminLine() {
        OverviewAnalytics.Scope scope = scope();
        scope.isAdmin = true;
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope);
        assertEquals("Subjects with no subject teacher yet: "
                + "Mathematics, English.", result.openSubjectsLine);

        OverviewAnalytics.Input input = input();
        OverviewAnalytics.AssignmentRow assignment =
                new OverviewAnalytics.AssignmentRow();
        assignment.staffId = "staff1";
        assignment.subjectId = "maths";
        assignment.kind = "subject_teacher";
        input.assignments.add(assignment);
        OverviewAnalytics.AssignmentRow hod =
                new OverviewAnalytics.AssignmentRow();
        hod.staffId = "staff2";
        hod.subjectId = "eng";
        hod.kind = "hod";
        input.assignments.add(hod);
        result = OverviewAnalytics.compute(input, scope);
        assertEquals("Every subject has a subject teacher or head of "
                + "department.", result.openSubjectsLine);

        // Non-admin: no line at all, as online.
        result = OverviewAnalytics.compute(input(), scope());
        assertNull(result.openSubjectsLine);
    }

    @Test
    public void dataQualityExactTitlesAndOrder() {
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope());
        List<String> titles = new ArrayList<String>();
        for (OverviewAnalytics.Block block : result.dataQualityBlocks) {
            if (block.tiles != null) {
                for (OverviewAnalytics.Tile tile : block.tiles) {
                    titles.add(tile.title);
                }
            }
            if (block.section != null) titles.add(block.section.title);
        }
        assertEquals("[Learners with marks, Learners awaiting marks, "
                + "Mark completion, Missing score cells, "
                + "Strongest subject, Subject needing support, "
                + "Grade performance ranking, Subject performance, "
                + "Performance distribution, Subject mark completion, "
                + "Learners with no recorded marks, "
                + "Mark-entry priorities, Pass rate, "
                + "Median learner mean, Grade performance gap, "
                + "Assessment mean gap, Learners needing support, "
                + "Partial mark records, Streams with learners, "
                + "Learner cohorts, Top five learners, "
                + "Performance by gender, Stream enrolment, "
                + "Learner record status, "
                + "Learners with incomplete marks, Cohort overview, "
                + "Fully marked learners, High achievers, Below target, "
                + "Recorded mark entries, Active assessments, "
                + "Average grade size, "
                + "Subject with most high scores, "
                + "Learners with no scores, "
                + "Subject pass-rate comparison, "
                + "Marks coverage by grade, "
                + "Subjects with most missing marks, "
                + "Best grade pass rate, "
                + "Learner subject strengths and next steps, "
                + "Most consistent learners, "
                + "Largest subject performance gaps]",
                titles.toString());
    }

    @Test
    public void interventionsExact21AndAdvanced10() {
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope());
        List<String> tiles = new ArrayList<String>();
        for (OverviewAnalytics.Tile tile : result.interventionTiles) {
            tiles.add(tile.title);
        }
        assertEquals("[Learner census, Active learner count, "
                + "Gender balance, Cohort spread, Stream balance, "
                + "Grade balance, Mark completion, Missing-mark queue, "
                + "Pass-rate monitor, High-achiever count, Support queue, "
                + "Top learner, Grade performance, Exam participation, "
                + "Subject coverage, Leadership coverage, "
                + "Duplicate admission audit, Missing admission audit, "
                + "Incomplete learner profiles, Report readiness, "
                + "Intervention export]", tiles.toString());
        List<String> advanced = new ArrayList<String>();
        for (OverviewAnalytics.Section section : result.advancedCards) {
            advanced.add(section.title);
        }
        // Portal cards are numbered "1. …" to "10. …".
        assertEquals("[1. Learner risk watchlist, "
                + "2. Subject performance volatility, "
                + "3. Gender performance gap, "
                + "4. Stream performance equity, "
                + "5. Class-teacher assignment audit, "
                + "6. Subject leadership audit, "
                + "7. Director of studies coverage, "
                + "8. Learner profile completeness, "
                + "9. Duplicate admission-number alert, "
                + "10. Targeted subject intervention & high potential]",
                advanced.toString());
        List<String> coverage = new ArrayList<String>();
        for (OverviewAnalytics.Tile tile : result.roleCoverageTiles) {
            coverage.add(tile.title);
        }
        assertEquals("[Class teacher coverage, "
                + "Subject teacher / HOD coverage, DOS stream coverage]",
                coverage.toString());
        // Support queue export: Learner Two (35) below 41.
        String csv = OverviewAnalytics.interventionCsv(result);
        assertTrue(csv.startsWith("Learner,Grade,Average\r\n"));
        assertTrue(csv.contains("Learner Two"));
        assertTrue(result.intelligenceScopeLine.startsWith("Scope: "));
    }

    @Test
    public void unavailableTilesAreHonest() {
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope());
        assertEquals(3, result.unavailableTiles.size());
        for (OverviewAnalytics.Tile tile : result.unavailableTiles) {
            assertFalse(tile.available);
        }
        assertEquals("Fees interventions",
                result.unavailableTiles.get(0).title);
        assertEquals("Mail follow-up",
                result.unavailableTiles.get(1).title);
        assertEquals("Support and counselling cases",
                result.unavailableTiles.get(2).title);
    }

    @Test
    public void teacherAssignmentLabelsPortalOrder() {
        OverviewAnalytics.Input input = input();
        OverviewAnalytics.AssignmentRow classTeacher =
                new OverviewAnalytics.AssignmentRow();
        classTeacher.staffId = "me";
        classTeacher.kind = "class_teacher";
        classTeacher.streamId = "s7n";
        input.assignments.add(classTeacher);
        OverviewAnalytics.AssignmentRow subject =
                new OverviewAnalytics.AssignmentRow();
        subject.staffId = "me";
        subject.kind = "hod";
        subject.subjectId = "maths";
        subject.streamId = "s7s";
        input.assignments.add(subject);
        OverviewAnalytics.AssignmentRow dos =
                new OverviewAnalytics.AssignmentRow();
        dos.staffId = "me";
        dos.kind = "dos";
        input.assignments.add(dos);
        OverviewAnalytics.Scope scope = scope();
        scope.myStaffId = "me";
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input, scope);
        assertEquals("[Grade 7 · NORTH · class teacher, "
                + "Mathematics · HOD · Grade 7 · SOUTH, "
                + "Director of studies · school-wide]",
                result.teacherAssignmentLabels.toString());
    }

    @Test
    public void focusCsvAndFormulaGuard() {
        OverviewAnalytics.Result result =
                OverviewAnalytics.compute(input(), scope());
        String csv = OverviewAnalytics.focusCsv(result,
                result.focusBoards);
        assertTrue(csv.startsWith(
                "Learner,Admission number,Grade,Stream,Mean\n"));
        assertTrue(csv.contains("Learner One"));
        assertEquals("'=1+1", OverviewAnalytics.csvCell("=1+1"));
        assertEquals("\"a,b\"", OverviewAnalytics.csvCell("a,b"));
        assertEquals("73.33", OverviewAnalytics.fmt(220.0 / 3.0));
        assertEquals("—", OverviewAnalytics.fmt((Double) null));
    }

    @Test
    public void emptyInputNeverInventsNumbers() {
        OverviewAnalytics.Result result = OverviewAnalytics.compute(
                new OverviewAnalytics.Input(), scope());
        assertEquals(0, result.learnerCount);
        assertNull(result.schoolMean);
        assertNull(result.topClassLabel);
        assertNull(result.topStreamLabel);
        assertEquals("No learners in this selection",
                result.learnersHint);
        assertEquals(21, result.interventionTiles.size());
        assertEquals(10, result.advancedCards.size());
    }

    // ---- Analysis ----

    private static AnalysisAnalytics.Scope analysisScope() {
        AnalysisAnalytics.Scope scope = new AnalysisAnalytics.Scope();
        scope.yearId = "y2026";
        scope.termId = "t2";
        scope.gradeId = "g7";
        scope.streamId = null;
        scope.examId = null;
        scope.rankingMode = "marks";
        return scope;
    }

    @Test
    public void analysisAverageTotalMarksRanking() {
        AnalysisAnalytics.Result result =
                AnalysisAnalytics.compute(input(), analysisScope());
        assertEquals(4, result.rows.size());
        // Total marks (sum of subject averages): Five 200, One 170,
        // Two 70, Three 60.
        assertEquals("Learner Five", result.rows.get(0).board.learner.name);
        assertEquals(1, result.rows.get(0).position);
        assertEquals(200.0, result.rows.get(0).rankingScore, 0.001);
        assertEquals("Learner One", result.rows.get(1).board.learner.name);
        assertEquals(170.0, result.rows.get(1).rankingScore, 0.001);
        assertEquals("Learner Two", result.rows.get(2).board.learner.name);
        assertEquals(70.0, result.rows.get(2).rankingScore, 0.001);
        assertEquals("Learner Three",
                result.rows.get(3).board.learner.name);
        assertEquals(60.0, result.rows.get(3).rankingScore, 0.001);
        assertEquals("Total marks", result.rankingLabel);
        // KPI tiles exact labels/order.
        assertEquals("Total marks mean", result.kpiTiles.get(0).title);
        assertEquals("Top learner", result.kpiTiles.get(1).title);
        assertEquals("Learner Five", result.kpiTiles.get(1).value);
        assertEquals("Top stream", result.kpiTiles.get(2).title);
        assertEquals("Girls / boys", result.kpiTiles.get(3).title);
        // Stream summary: NORTH mean of values (85+35+100)/3.
        assertEquals("NORTH", result.streamSummary.get(0).name);
        assertEquals(3, result.streamSummary.get(0).learnerCount);
        assertEquals(220.0 / 3.0, result.streamSummary.get(0).mean,
                0.001);
        assertEquals("Learner Five", result.streamSummary.get(0).topLearner);
    }

    @Test
    public void analysisExamModeTiesSharePosition() {
        AnalysisAnalytics.Scope scope = analysisScope();
        scope.examId = "e1";
        AnalysisAnalytics.Result result =
                AnalysisAnalytics.compute(input(), scope);
        // CAT 1 totals: Five 200, One 160, Two 60, Three 60 (tie).
        assertEquals(3, result.rows.get(2).position);
        assertEquals(3, result.rows.get(3).position);
        assertEquals("CAT 1", result.examLabel);
    }

    @Test
    public void analysisPointsRanking() {
        AnalysisAnalytics.Scope scope = analysisScope();
        scope.rankingMode = "points";
        AnalysisAnalytics.Result result =
                AnalysisAnalytics.compute(input(), scope);
        assertEquals("Total subject points", result.rankingLabel);
        assertEquals("Total subject points mean",
                result.kpiTiles.get(0).title);
        // Five: 8+8=16; One: EE2 7 + EE1 8 = 15.
        assertEquals(16.0, result.rows.get(0).rankingScore, 0.001);
        assertEquals(15.0, result.rows.get(1).rankingScore, 0.001);
        assertEquals(Integer.valueOf(7),
                result.rows.get(1).subjectPoints.get(0));
        assertEquals("EE2", result.rows.get(1).subjectLevels.get(0));
    }

    @Test
    public void analysisDefaultsSecondGradeFirstExam() {
        AnalysisAnalytics.Scope scope = new AnalysisAnalytics.Scope();
        scope.examId = "__unset__";
        AnalysisAnalytics.Result result =
                AnalysisAnalytics.compute(input(), scope);
        assertEquals("y2026", result.yearId);
        assertEquals("t2", result.termId);
        assertEquals("g8", result.gradeId);
        assertEquals("e1", result.examId);
        assertTrue(result.periodLine.endsWith("· current term"));
    }

    @Test
    public void analysisAdvanced18AndMeritCsv() {
        AnalysisAnalytics.Result result =
                AnalysisAnalytics.compute(input(), analysisScope());
        List<String> titles = new ArrayList<String>();
        for (OverviewAnalytics.Tile tile : result.advancedInsights) {
            titles.add(tile.title);
        }
        assertEquals("[Marks coverage, Learners at risk, High achievers, "
                + "No recorded marks, Strongest subject, Priority subject, "
                + "Score spread, Stream performance gap, CAT improvement, "
                + "Female / male mean, Class average, Top learner, "
                + "Median learner score, Pass rate, Subject mark coverage, "
                + "Subject mean spread, Below class mean, "
                + "Strongest assessment]", titles.toString());
        String csv = AnalysisAnalytics.meritCsv(result);
        assertTrue(csv.startsWith("Position,Roll,Admission Number,Name,"
                + "Gender,Stream,MATH,ENG,Mean,Total Points,Total Marks,"
                + "Level\n"));
        assertTrue(csv.contains("Learner Five"));
        assertEquals("Top and support learners", result.topSupport.title);
        assertEquals("Subject coverage", result.subjectCoverage.title);
        assertEquals("Class awards and subject leaders",
                result.awards.title);
        assertEquals("Score distribution",
                result.scoreDistribution.title);
    }

    @Test
    public void partialPlacementsFallBackToMarkStampsForHistoricalYear() {
        // Website learnersForYear resolves per learner: placement ->
        // mark stamp -> active-year live class. One placement existing
        // must not drop a learner included via mark stamps.
        OverviewAnalytics.Input input = new OverviewAnalytics.Input();
        input.currentYearId = "year-2026";
        input.learners.add(learner("l1", "AMINA TEST", "g8", "g8n", "active", "female", "1"));
        input.learners.add(learner("l2", "BRIAN TEST", "g8", "g8n", "active", "male", "2"));
        input.learners.add(learner("l3", "CYNTHIA TEST", "g8", "g8n", "active", "female", "3"));
        OverviewAnalytics.PlacementRow placement = new OverviewAnalytics.PlacementRow();
        placement.learnerId = "l1"; placement.yearId = "year-2025";
        placement.gradeId = "g7"; placement.streamId = "g7s";
        input.placements.add(placement);
        input.marks.add(mark("l2", "math", "cat1", "year-2025", "term1", 50.0, "g7", "g7n"));
        List<OverviewAnalytics.LearnerRow> out =
                OverviewAnalytics.learnersForYear(input, "year-2025");
        assertEquals(2, out.size());
        assertEquals("g7s", out.get(0).streamId);
        assertEquals("l2", out.get(1).id);
        assertEquals("g7n", out.get(1).streamId);
    }
}
