package com.mukuyujuniorschool.portal.overview;

import com.mukuyujuniorschool.portal.marks.MarksCalculator;
import com.mukuyujuniorschool.portal.reports.ReportCalculator;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Master parity slice F: Analysis position-by selector (Total marks
 * default / Total subject points), CAT vs Average, competition
 * ties, missing marks excluded never zero, subject positions, and
 * the shared grading-band boundaries. Synthetic data only.
 * Website reference: analysis-view.tsx + analysis-merit-rows.ts +
 * subject-position.ts + model.ts bandFor/buildBoards.
 */
public final class AnalysisRankingGradingTest {

    // ---- fixture -------------------------------------------------

    private static OverviewAnalytics.NamedRow named(String id,
            String name, int sort) {
        OverviewAnalytics.NamedRow row =
                new OverviewAnalytics.NamedRow(id, name);
        row.sortOrder = sort;
        return row;
    }

    private static void learner(OverviewAnalytics.Input input,
            String id, String name, String roll) {
        OverviewAnalytics.LearnerRow row =
                new OverviewAnalytics.LearnerRow();
        row.id = id;
        row.name = name;
        row.admissionNumber = "ADM-" + id;
        row.gender = "FEMALE";
        row.gradeId = "g7";
        row.streamId = "s7n";
        row.status = "active";
        row.roll = roll;
        input.learners.add(row);
    }

    private static void mark(OverviewAnalytics.Input input,
            String learner, String subject, String exam, Double score) {
        OverviewAnalytics.MarkRow row = new OverviewAnalytics.MarkRow();
        row.learnerId = learner;
        row.subjectId = subject;
        row.examId = exam;
        row.yearId = "y2026";
        row.termId = "t2";
        row.score = score;
        input.marks.add(row);
    }

    /** Both CATs the same score, so subject average = score. */
    private static void both(OverviewAnalytics.Input input,
            String learner, String subject, double score) {
        mark(input, learner, subject, "e1", score);
        mark(input, learner, subject, "e2", score);
    }

    /**
     * Subjects Mathematics/English/Kiswahili/Science/Art (Art never
     * scored). Average mode totals:
     *   B 100+100+100+71 = 371 marks, 30 points
     *   A = C 90*4 = 360 marks, 32 points (tie)
     *   E maths CAT2 only 50 = 50 marks, 5 points
     *   F recorded zeros = 0 marks, 4 points (BE2 each)
     *   D no marks at all
     * So Total marks ranks B first; Total points ranks A/C first.
     */
    private static OverviewAnalytics.Input input() {
        OverviewAnalytics.Input input = new OverviewAnalytics.Input();
        input.currentYearId = "y2026";
        input.currentTermId = "t2";
        input.grades.add(named("g7", "Grade 7", 0));
        OverviewAnalytics.NamedRow north = named("s7n", "NORTH", 0);
        north.gradeId = "g7";
        input.streams.add(north);
        String[] subjects = {"maths", "eng", "kis", "sci", "art"};
        String[] names = {"Mathematics", "English", "Kiswahili",
                "Science", "Art"};
        for (int i = 0; i < subjects.length; i++) {
            OverviewAnalytics.NamedRow subject =
                    named(subjects[i], names[i], i);
            subject.shortName = subjects[i].toUpperCase();
            input.subjects.add(subject);
        }
        input.exams.add(named("e1", "CAT 1", 0));
        input.exams.add(named("e2", "CAT 2", 1));
        input.years.add(named("y2026", "2026", 0));
        input.terms.add(named("t2", "Term 2", 0));
        input.bands = MarksCalculator.SEEDED_BANDS;

        learner(input, "a", "Learner A", "1");
        learner(input, "b", "Learner B", "2");
        learner(input, "c", "Learner C", "3");
        learner(input, "d", "Learner D", "4");
        learner(input, "e", "Learner E", "5");
        learner(input, "f", "Learner F", "6");
        for (String subject : new String[]{"maths", "eng", "kis",
                "sci"}) {
            both(input, "a", subject, 90);
            both(input, "c", subject, 90);
            both(input, "f", subject, 0);
        }
        both(input, "b", "maths", 100);
        both(input, "b", "eng", 100);
        both(input, "b", "kis", 100);
        both(input, "b", "sci", 71);
        mark(input, "e", "maths", "e2", 50.0);
        return input;
    }

    private static AnalysisAnalytics.Scope scope(String examId,
                                                 String rankingMode) {
        AnalysisAnalytics.Scope scope = new AnalysisAnalytics.Scope();
        scope.yearId = "y2026";
        scope.termId = "t2";
        scope.gradeId = "g7";
        scope.streamId = null;
        scope.examId = examId;
        scope.rankingMode = rankingMode;
        return scope;
    }

    private static AnalysisAnalytics.LearnerRowOut row(
            AnalysisAnalytics.Result result, String id) {
        for (AnalysisAnalytics.LearnerRowOut row : result.rows) {
            if (id.equals(row.board.learner.id)) return row;
        }
        throw new AssertionError("no row " + id);
    }

    // ---- position-by selector ------------------------------------

    @Test
    public void totalMarksIsDefaultAndTiesShareCompetitionPosition() {
        // Default Scope rankingMode is marks; examId null = Average.
        AnalysisAnalytics.Result result = AnalysisAnalytics.compute(
                input(), scope(null, new AnalysisAnalytics.Scope()
                        .rankingMode));
        assertEquals("Total marks", result.rankingLabel);
        assertEquals("b", result.rows.get(0).board.learner.id);
        assertEquals(1, row(result, "b").position);
        assertEquals(371.0, row(result, "b").rankingScore, 0.001);
        // A and C tie at 360: both position 2, next position 4.
        assertEquals(2, row(result, "a").position);
        assertEquals(2, row(result, "c").position);
        assertEquals(4, row(result, "e").position);
        assertEquals(5, row(result, "f").position);
        // Recorded zeros rank at total 0; no marks = unranked.
        assertEquals(0.0, row(result, "f").totalMarks, 0.001);
        assertNull(row(result, "d").totalMarks);
        assertNull(row(result, "d").rankingScore);
        assertEquals(0, row(result, "d").position);
        assertEquals("d", result.rows.get(result.rows.size() - 1)
                .board.learner.id);
        // Ranking mean excludes the unmarked learner, keeps the 0.
        assertEquals((371 + 360 + 360 + 50 + 0) / 5.0,
                result.rankingMean, 0.001);
    }

    @Test
    public void totalPointsReordersPreviewMeritAndCsv() {
        AnalysisAnalytics.Result result = AnalysisAnalytics.compute(
                input(), scope(null, "points"));
        assertEquals("Total subject points", result.rankingLabel);
        assertEquals(1, row(result, "a").position);
        assertEquals(1, row(result, "c").position);
        assertEquals(32.0, row(result, "a").rankingScore, 0.001);
        assertEquals(3, row(result, "b").position);
        assertEquals(30.0, row(result, "b").rankingScore, 0.001);
        assertEquals(4, row(result, "e").position);
        // Recorded zeros earn BE2 points (1 per subject), as online.
        assertEquals(Integer.valueOf(4), row(result, "f").totalPoints);
        assertEquals("BE2", row(result, "f").subjectLevels.get(0));
        assertNull(row(result, "d").totalPoints);
        assertEquals(0, row(result, "d").position);
        // Merit CSV follows the same order/positions (PDF/XLSX use
        // the same rows via the preview matrix).
        String csv = AnalysisAnalytics.meritCsv(result);
        String[] lines = csv.split("\n");
        assertTrue(lines[1].startsWith("1,"));
        assertTrue(lines[1].contains("Learner A")
                || lines[1].contains("Learner C"));
        assertTrue(lines[3].startsWith("3,"));
        assertTrue(lines[3].contains("Learner B"));
        assertTrue(lines[6].startsWith(","));
        assertTrue(lines[6].contains("Learner D"));
    }

    @Test
    public void catModeMissingIsNeverZeroButRecordedZeroRanks() {
        AnalysisAnalytics.Result result = AnalysisAnalytics.compute(
                input(), scope("e1", "marks"));
        assertEquals("CAT 1", result.examLabel);
        // E has CAT 2 marks only: no CAT 1 total, no position.
        assertNull(row(result, "e").totalMarks);
        assertNull(row(result, "e").rankingScore);
        assertEquals(0, row(result, "e").position);
        // F sat CAT 1 and scored 0: total 0, ranked above unmarked.
        assertEquals(0.0, row(result, "f").totalMarks, 0.001);
        assertTrue(row(result, "f").position > 0);
        assertEquals(1, row(result, "b").position);
        // Points mode in CAT 1: E unranked too, F has 4 points.
        AnalysisAnalytics.Result points = AnalysisAnalytics.compute(
                input(), scope("e1", "points"));
        assertNull(row(points, "e").totalPoints);
        assertEquals(0, row(points, "e").position);
        assertEquals(Integer.valueOf(4), row(points, "f").totalPoints);
        // Whole-term Average includes E's single recorded subject;
        // missing subjects are excluded, not averaged as zero.
        AnalysisAnalytics.Result average = AnalysisAnalytics.compute(
                input(), scope(null, "marks"));
        assertEquals(50.0, row(average, "e").totalMarks, 0.001);
        assertEquals(50.0, row(average, "e").value, 0.001);
    }

    // ---- subject positions ----------------------------------------

    @Test
    public void subjectPositionsTieAndUnscoredUnranked() {
        AnalysisAnalytics.Result result = AnalysisAnalytics.compute(
                input(), scope(null, "marks"));
        List<AnalysisAnalytics.SubjectPosition> positions =
                result.subjectPositions;
        assertEquals(5, positions.size());
        // English = Kiswahili mean 70 tie at 1; Mathematics 66 is 3
        // (competition ranking skips 2); Science 62.75 is 4.
        assertEquals(1, positions.get(0).position);
        assertEquals(1, positions.get(1).position);
        assertEquals(70.0, positions.get(0).meanMarks, 0.001);
        assertEquals("Mathematics", positions.get(2).name);
        assertEquals(3, positions.get(2).position);
        assertEquals(66.0, positions.get(2).meanMarks, 0.001);
        assertEquals("Science", positions.get(3).name);
        assertEquals(4, positions.get(3).position);
        // Art has no recorded marks: last, unranked, no mean/level.
        assertEquals("Art", positions.get(4).name);
        assertEquals(0, positions.get(4).position);
        assertNull(positions.get(4).meanMarks);
        assertNull(positions.get(4).level);
        List<String> lines =
                AnalysisAnalytics.subjectPositionLines(result);
        assertTrue(lines.get(0).contains("mean marks"));
        assertTrue(lines.get(5).startsWith("\u2014. Art"));
    }

    @Test
    public void subjectPositionsFollowPointsSelector() {
        // X mean marks 89 (points 7) beats Y 82.5 on marks, but
        // Y mean points 7.5 beats X on points: selector flips them.
        OverviewAnalytics.Input input = new OverviewAnalytics.Input();
        input.currentYearId = "y2026";
        input.currentTermId = "t2";
        input.grades.add(named("g7", "Grade 7", 0));
        OverviewAnalytics.NamedRow north = named("s7n", "NORTH", 0);
        north.gradeId = "g7";
        input.streams.add(north);
        input.subjects.add(named("x", "Subject X", 0));
        input.subjects.add(named("y", "Subject Y", 1));
        input.exams.add(named("e1", "CAT 1", 0));
        input.years.add(named("y2026", "2026", 0));
        input.terms.add(named("t2", "Term 2", 0));
        input.bands = MarksCalculator.SEEDED_BANDS;
        learner(input, "l1", "Learner One", "1");
        learner(input, "l2", "Learner Two", "2");
        mark(input, "l1", "x", "e1", 89.0);
        mark(input, "l2", "x", "e1", 89.0);
        mark(input, "l1", "y", "e1", 90.0);
        mark(input, "l2", "y", "e1", 75.0);

        AnalysisAnalytics.Result marks = AnalysisAnalytics.compute(
                input, scope("e1", "marks"));
        assertEquals("Subject X", marks.subjectPositions.get(0).name);
        assertEquals(1, marks.subjectPositions.get(0).position);
        assertEquals("Subject Y", marks.subjectPositions.get(1).name);

        AnalysisAnalytics.Result points = AnalysisAnalytics.compute(
                input, scope("e1", "points"));
        assertEquals("Subject Y", points.subjectPositions.get(0).name);
        assertEquals(7.5, points.subjectPositions.get(0).meanPoints,
                0.001);
        assertEquals("Subject X", points.subjectPositions.get(1).name);
        assertTrue(AnalysisAnalytics.subjectPositionLines(points)
                .get(0).contains("mean subject points"));
    }

    @Test
    public void subjectPositionsReachXlsxFooter() throws Exception {
        AnalysisAnalytics.Result result = AnalysisAnalytics.compute(
                input(), scope(null, "points"));
        com.mukuyujuniorschool.portal.reports.MarkListFileWriter.Sheet
                sheet = new com.mukuyujuniorschool.portal.reports
                        .MarkListFileWriter.Sheet();
        sheet.headers = new String[]{"Pos", "Learner"};
        sheet.rows = new ArrayList<String[]>();
        sheet.rows.add(new String[]{"1", "Learner A"});
        sheet.footerLines =
                AnalysisAnalytics.subjectPositionLines(result);
        byte[] xlsx = com.mukuyujuniorschool.portal.reports
                .MarkListFileWriter.xlsxBytes(sheet);
        StringBuilder xml = new StringBuilder();
        java.util.zip.ZipInputStream zip =
                new java.util.zip.ZipInputStream(
                        new java.io.ByteArrayInputStream(xlsx));
        byte[] buffer = new byte[4096];
        int read;
        while (zip.getNextEntry() != null) {
            while ((read = zip.read(buffer)) > 0) {
                xml.append(new String(buffer, 0, read, "UTF-8"));
            }
        }
        assertTrue(xml.toString().contains(
                "Subject positions (ranked by mean subject points)"));
        assertTrue(xml.toString().contains("Art"));
        // CSV writer carries the same footer lines.
        assertTrue(com.mukuyujuniorschool.portal.reports
                .MarkListFileWriter.csv(sheet)
                .contains("Subject positions"));
    }

    // ---- shared grading boundaries --------------------------------

    @Test
    public void gradingBandBoundariesMatchSeededBands() {
        List<MarksCalculator.Band> bands =
                MarksCalculator.SEEDED_BANDS;
        Object[][] cases = {
                {100.0, "EE1"}, {90.0, "EE1"}, {89.999, "EE2"},
                {75.0, "EE2"}, {74.999, "ME1"},
                {58.0, "ME1"}, {57.999, "ME2"},
                {41.0, "ME2"}, {40.999, "AE1"},
                {31.0, "AE1"}, {30.999, "AE2"},
                {21.0, "AE2"}, {20.999, "BE1"},
                {11.0, "BE1"}, {10.999, "BE2"},
                {1.0, "BE2"}, {0.999, "BE2"}, {0.0, "BE2"},
        };
        List<ReportCalculator.Band> reportBands =
                ReportCalculator.seededBands();
        OverviewAnalytics.Input input = new OverviewAnalytics.Input();
        for (Object[] item : cases) {
            double score = (Double) item[0];
            String code = (String) item[1];
            assertEquals("score " + score, code,
                    OverviewAnalytics.bandCodeFor(score, bands));
            // Report card grading agrees at every boundary.
            assertEquals("report score " + score, code,
                    ReportCalculator.bandFor(score, reportBands).code);
            assertEquals("points " + score,
                    ReportCalculator.bandFor(score, reportBands).points,
                    OverviewAnalytics.pointsFor(input, bands, score));
        }
        // Missing / NaN / no bands: no level, never graded as zero.
        assertNull(OverviewAnalytics.bandCodeFor(null, bands));
        assertNull(OverviewAnalytics.bandCodeFor(Double.NaN, bands));
        assertNull(OverviewAnalytics.bandCodeFor(50.0,
                new ArrayList<MarksCalculator.Band>()));
        assertNull(OverviewAnalytics.bandCodeFor(50.0, null));
        assertNull(OverviewAnalytics.pointsFor(input, bands, null));
        // Admin-edited bands in any order, lowest-band fallback.
        List<MarksCalculator.Band> custom =
                new ArrayList<MarksCalculator.Band>();
        custom.add(new MarksCalculator.Band("LOW", 20));
        custom.add(new MarksCalculator.Band("HIGH", 80));
        assertEquals("HIGH",
                OverviewAnalytics.bandCodeFor(80.0, custom));
        assertEquals("LOW",
                OverviewAnalytics.bandCodeFor(79.999, custom));
        assertEquals("LOW",
                OverviewAnalytics.bandCodeFor(0.0, custom));
    }

    @Test
    public void staleExamResolvesAndLevelFollowsSelectedCat() {
        // Saved exam deleted/inactive: resolve to first active exam,
        // never blank rows labelled Average.
        AnalysisAnalytics.Result stale = AnalysisAnalytics.compute(
                input(), scope("deleted-exam", "marks"));
        assertEquals("e1", stale.examId);
        assertEquals("CAT 1", stale.examLabel);
        // E has CAT2 maths only: in CAT1 she is unmarked (value
        // null, no level), not average-levelled.
        AnalysisAnalytics.LearnerRowOut e = row(stale, "e");
        assertNull(e.value);
        assertNull(e.level);
        assertEquals(0, e.position);
        // B CAT1 mean 92.75 -> EE1 selected level.
        assertEquals("EE1", row(stale, "b").level);
        // CSV level is the selected-CAT level too.
        assertTrue(AnalysisAnalytics.meritCsv(stale).contains("EE1"));
    }

    @Test
    public void stalePeriodHealsToCurrentYearAndLatestTerm() {
        // Persisted 1990/deleted period + stale profile ids must
        // heal to the current year and latest term, not blank.
        OverviewAnalytics.Input input = input();
        input.years.add(named("y1990", "1990", 9));
        input.terms.add(named("t1", "Term 1", 0));
        input.terms.add(named("t3", "Term 3", 2));
        for (OverviewAnalytics.NamedRow year : input.years) {
            if ("y2026".equals(year.id)) year.isCurrent = true;
        }
        input.currentYearId = "deleted-year";
        input.currentTermId = "deleted-term";
        AnalysisAnalytics.Scope scope = scope(null, "marks");
        scope.yearId = "y1990-stale";
        scope.termId = "t-deleted";
        scope.gradeId = "g-deleted";
        scope.streamId = "s-deleted";
        AnalysisAnalytics.Result healed =
                AnalysisAnalytics.compute(input, scope);
        assertEquals("y2026", healed.yearId);
        assertEquals("t3", healed.termId);
        assertEquals("g7", healed.gradeId);
        assertNull(healed.streamId);
        // Valid explicit period is preserved, never healed away.
        AnalysisAnalytics.Scope explicit = scope(null, "marks");
        explicit.yearId = "y1990";
        explicit.termId = "t1";
        AnalysisAnalytics.Result kept =
                AnalysisAnalytics.compute(input, explicit);
        assertEquals("y1990", kept.yearId);
        assertEquals("t1", kept.termId);
    }

    @Test
    public void inactiveLearnersExcludedFromAnalysis() {
        OverviewAnalytics.Input input = input();
        // B is top in Average; marking B inactive removes the row,
        // the count and the stream summary, and A/C become first.
        for (OverviewAnalytics.LearnerRow learner : input.learners) {
            if ("b".equals(learner.id)) learner.status = "archived";
        }
        AnalysisAnalytics.Result result = AnalysisAnalytics.compute(
                input, scope(null, "marks"));
        assertEquals(5, result.learnerCount);
        assertEquals(5, result.rows.size());
        for (AnalysisAnalytics.LearnerRowOut row : result.rows) {
            assertTrue(!"b".equals(row.board.learner.id));
        }
        assertEquals(1, row(result, "a").position);
        assertEquals(5, result.streamSummary.get(0).learnerCount);
        assertTrue(!AnalysisAnalytics.meritCsv(result)
                .contains("Learner B"));
    }
}
