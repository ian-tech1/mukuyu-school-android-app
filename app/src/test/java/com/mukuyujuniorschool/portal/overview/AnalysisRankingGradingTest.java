package com.mukuyujuniorschool.portal.overview;

import com.mukuyujuniorschool.portal.marks.MarksCalculator;
import com.mukuyujuniorschool.portal.reports.ReportCalculator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
        // heal to the current year and the latest term WITH
        // recorded marks (fixture marks are y2026/t2), not to the
        // empty latest term t3 -- healing into an empty period
        // is the "0 marks" failure Ian reported. This matches
        // PeriodFallback's data-led contract
        // (staleProfileFallsBackToLatestYearWithMarks).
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
        assertEquals("t2", healed.termId);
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
        // With no recorded marks anywhere, healing falls back to
        // the latest term overall (t3), never Term 1.
        input.marks.clear();
        AnalysisAnalytics.Scope staleAgain = scope(null, "marks");
        staleAgain.yearId = "y1990-stale";
        staleAgain.termId = "t-deleted";
        AnalysisAnalytics.Result noMarks =
                AnalysisAnalytics.compute(input, staleAgain);
        assertEquals("y2026", noMarks.yearId);
        assertEquals("t3", noMarks.termId);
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

    // ---- custom weighted calculation ------------------------------

    private static Map<String, Double> weights(Object... pairs) {
        Map<String, Double> weights = new HashMap<String, Double>();
        for (int i = 0; i < pairs.length; i += 2) {
            weights.put((String) pairs[i], (Double) pairs[i + 1]);
        }
        return weights;
    }

    private static AnalysisAnalytics.Scope customScope(
            Map<String, Double> weights, String rankingMode) {
        AnalysisAnalytics.Scope scope = scope("e1", rankingMode);
        scope.customWeights = weights;
        return scope;
    }

    /**
     * Mathematics/English, CAT 1 + CAT 2, weights 40/60:
     *   P maths 80/50 -> 62, eng 60/missing -> 60 renormalised
     *   Q maths missing/90 -> 90 renormalised,
     *     eng recorded 0/100 -> 60 (the zero counts at 40%)
     *   R 100/100 both subjects -> 100, 100
     *   T CAT 1 only 50/50 -> 50, 50 renormalised
     *   S no marks
     * Values/totals: R 100/200, Q 75/150, P 61/122, T 50/100.
     * Points: R 16, Q 8+6=14, P 6+6=12, T 5+5=10.
     */
    private static OverviewAnalytics.Input customInput() {
        OverviewAnalytics.Input input = new OverviewAnalytics.Input();
        input.currentYearId = "y2026";
        input.currentTermId = "t2";
        input.grades.add(named("g7", "Grade 7", 0));
        OverviewAnalytics.NamedRow north = named("s7n", "NORTH", 0);
        north.gradeId = "g7";
        input.streams.add(north);
        input.subjects.add(named("maths", "Mathematics", 0));
        input.subjects.add(named("eng", "English", 1));
        input.exams.add(named("e1", "CAT 1", 0));
        input.exams.add(named("e2", "CAT 2", 1));
        input.years.add(named("y2026", "2026", 0));
        input.terms.add(named("t2", "Term 2", 0));
        input.bands = MarksCalculator.SEEDED_BANDS;
        learner(input, "p", "Learner P", "1");
        learner(input, "q", "Learner Q", "2");
        learner(input, "r", "Learner R", "3");
        learner(input, "s", "Learner S", "4");
        learner(input, "t", "Learner T", "5");
        mark(input, "p", "maths", "e1", 80.0);
        mark(input, "p", "maths", "e2", 50.0);
        mark(input, "p", "eng", "e1", 60.0);
        mark(input, "q", "maths", "e2", 90.0);
        mark(input, "q", "eng", "e1", 0.0);
        mark(input, "q", "eng", "e2", 100.0);
        both(input, "r", "maths", 100);
        both(input, "r", "eng", 100);
        mark(input, "t", "maths", "e1", 50.0);
        mark(input, "t", "eng", "e1", 50.0);
        return input;
    }

    @Test
    public void customWeightsRenormaliseMissingAndCountZero() {
        // examId stays CAT 1 in the scope: valid weights win.
        AnalysisAnalytics.Result result = AnalysisAnalytics.compute(
                customInput(),
                customScope(weights("e1", 40.0, "e2", 60.0), "marks"));
        assertTrue(result.customMode);
        assertEquals(40.0, result.customWeights.get("e1"), 0.001);
        assertEquals(60.0, result.customWeights.get("e2"), 0.001);
        assertEquals("Custom (CAT 1 40% \u00b7 CAT 2 60%)",
                result.examLabel);

        // Per-subject weighted scores (missing renormalised,
        // recorded zero counted, never treated as missing).
        assertEquals(62.0, row(result, "p").subjectScores.get(0),
                0.001);
        assertEquals(60.0, row(result, "p").subjectScores.get(1),
                0.001);
        assertEquals(90.0, row(result, "q").subjectScores.get(0),
                0.001);
        assertEquals(60.0, row(result, "q").subjectScores.get(1),
                0.001);
        assertEquals(50.0, row(result, "t").subjectScores.get(0),
                0.001);
        assertNull(row(result, "s").subjectScores.get(0));

        // Learner value = mean of subject weighted scores;
        // total marks = their sum; points/level from weighted.
        assertEquals(61.0, row(result, "p").value, 0.001);
        assertEquals(122.0, row(result, "p").totalMarks, 0.001);
        assertEquals(Integer.valueOf(12), row(result, "p").totalPoints);
        assertEquals("ME1", row(result, "p").level);
        assertEquals(75.0, row(result, "q").value, 0.001);
        assertEquals(150.0, row(result, "q").totalMarks, 0.001);
        assertEquals(Integer.valueOf(14), row(result, "q").totalPoints);
        assertEquals(100.0, row(result, "r").value, 0.001);
        assertEquals(200.0, row(result, "r").totalMarks, 0.001);
        assertNull(row(result, "s").value);
        assertNull(row(result, "s").totalMarks);
        assertNull(row(result, "s").totalPoints);
        assertEquals(0, row(result, "s").position);

        // Positions by total marks, then by total points.
        assertEquals(1, row(result, "r").position);
        assertEquals(2, row(result, "q").position);
        assertEquals(3, row(result, "p").position);
        assertEquals(4, row(result, "t").position);
        AnalysisAnalytics.Result points = AnalysisAnalytics.compute(
                customInput(),
                customScope(weights("e1", 40.0, "e2", 60.0),
                        "points"));
        assertEquals(16.0, row(points, "r").rankingScore, 0.001);
        assertEquals(1, row(points, "r").position);
        assertEquals(2, row(points, "q").position);
        assertEquals(3, row(points, "p").position);
        assertEquals(4, row(points, "t").position);
        assertEquals(0, row(points, "s").position);

        // Subject/stream/gender values follow the custom mode.
        assertEquals(75.5, result.subjectMeans.get(0).mean, 0.001);
        assertEquals(67.5, result.subjectMeans.get(1).mean, 0.001);
        assertEquals(71.5, result.streamSummary.get(0).mean, 0.001);
        assertEquals("Learner R",
                result.streamSummary.get(0).topLearner);
        assertEquals("71.50 / \u2014", result.kpiTiles.get(3).value);
        assertEquals("Mathematics",
                result.subjectPositions.get(0).name);
        assertEquals(1, result.subjectPositions.get(0).position);
        assertEquals(2, result.subjectPositions.get(1).position);
        // Ranking mean over ranked totals only.
        assertEquals((200 + 150 + 122 + 100) / 4.0,
                result.rankingMean, 0.001);
        // Merit CSV carries the weighted mean/total.
        assertTrue(AnalysisAnalytics.meritCsv(result)
                .contains("Learner P"));
        assertTrue(AnalysisAnalytics.meritCsv(result)
                .contains("61.00"));
    }

    @Test
    public void customWeightsScaleInvariantAndSingleExam() {
        // 2:3 is the same calculation as 40:60, same label.
        AnalysisAnalytics.Result scaled = AnalysisAnalytics.compute(
                customInput(),
                customScope(weights("e1", 2.0, "e2", 3.0), "marks"));
        assertEquals("Custom (CAT 1 40% \u00b7 CAT 2 60%)",
                scaled.examLabel);
        assertEquals(122.0, row(scaled, "p").totalMarks, 0.001);

        // Zero weight is ignored: CAT 2 only. P English has no
        // CAT 2 mark, so that subject is missing (not zero) and
        // P's value/total come from Mathematics alone.
        AnalysisAnalytics.Result single = AnalysisAnalytics.compute(
                customInput(),
                customScope(weights("e1", 0.0, "e2", 100.0), "marks"));
        assertTrue(single.customMode);
        assertEquals(1, single.customWeights.size());
        assertEquals("Custom (CAT 2 100%)", single.examLabel);
        assertEquals(50.0, row(single, "p").subjectScores.get(0),
                0.001);
        assertNull(row(single, "p").subjectScores.get(1));
        assertEquals(50.0, row(single, "p").value, 0.001);
        assertEquals(50.0, row(single, "p").totalMarks, 0.001);
        assertEquals(95.0, row(single, "q").value, 0.001);
        // T sat CAT 1 only: unmarked in this custom mode.
        assertNull(row(single, "t").value);
        assertEquals(0, row(single, "t").position);
    }

    @Test
    public void customWeightsOnSharedFixtureKeepTiesAndZero() {
        AnalysisAnalytics.Result result = AnalysisAnalytics.compute(
                input(),
                customScope(weights("e1", 40.0, "e2", 60.0), "marks"));
        assertTrue(result.customMode);
        assertEquals(1, row(result, "b").position);
        assertEquals(371.0, row(result, "b").totalMarks, 0.001);
        assertEquals(2, row(result, "a").position);
        assertEquals(2, row(result, "c").position);
        // E's CAT 2-only Mathematics renormalises to 50, not 30.
        assertEquals(50.0, row(result, "e").totalMarks, 0.001);
        assertEquals(4, row(result, "e").position);
        // Recorded zeros rank at total 0; no marks stays unranked.
        assertEquals(0.0, row(result, "f").totalMarks, 0.001);
        assertEquals(5, row(result, "f").position);
        assertNull(row(result, "d").totalMarks);
        assertEquals(0, row(result, "d").position);

        AnalysisAnalytics.Result points = AnalysisAnalytics.compute(
                input(),
                customScope(weights("e1", 40.0, "e2", 60.0),
                        "points"));
        assertEquals(1, row(points, "a").position);
        assertEquals(1, row(points, "c").position);
        assertEquals(3, row(points, "b").position);
        assertEquals(Integer.valueOf(5), row(points, "e").totalPoints);
        assertEquals(4, row(points, "e").position);
        assertEquals(Integer.valueOf(4), row(points, "f").totalPoints);
        assertEquals(5, row(points, "f").position);
    }

    @Test
    public void invalidCustomWeightsFallBackToExamSelection() {
        Map<String, Double>[] invalid = new Map[]{
                weights("e1", 0.0, "e2", -60.0),
                weights("e1", Double.NaN, "e2", Double.POSITIVE_INFINITY),
                weights("deleted-exam", 50.0),
                weights(),
        };
        for (Map<String, Double> bad : invalid) {
            AnalysisAnalytics.Result cat = AnalysisAnalytics.compute(
                    input(), customScope(bad, "marks"));
            assertFalse(cat.customMode);
            assertNull(cat.customWeights);
            assertEquals("CAT 1", cat.examLabel);
            // Plain CAT 1 behaviour: E (CAT 2 only) unranked.
            assertNull(row(cat, "e").totalMarks);
            assertEquals(0, row(cat, "e").position);
            assertEquals(1, row(cat, "b").position);
        }
        // Invalid weights with Average selected stay Average.
        AnalysisAnalytics.Scope average = scope(null, "marks");
        average.customWeights = weights("e1", -1.0);
        AnalysisAnalytics.Result avg = AnalysisAnalytics.compute(
                input(), average);
        assertFalse(avg.customMode);
        assertEquals("Average", avg.examLabel);
        assertEquals(50.0, row(avg, "e").totalMarks, 0.001);

        // One valid weight among invalid ones still applies,
        // with the invalid entries dropped from the label.
        AnalysisAnalytics.Result mixed = AnalysisAnalytics.compute(
                customInput(), customScope(
                        weights("e1", 40.0, "e2", Double.NaN),
                        "marks"));
        assertTrue(mixed.customMode);
        assertEquals("Custom (CAT 1 100%)", mixed.examLabel);
        assertEquals(70.0, row(mixed, "p").value, 0.001);
        assertNull(row(mixed, "q").subjectScores.get(0));
        assertEquals(0.0, row(mixed, "q").subjectScores.get(1),
                0.001);
    }
}
