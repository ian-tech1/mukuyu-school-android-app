package com.mukuyujuniorschool.portal.overview;

import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.Block;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.Board;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.BoardGroup;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.Ctx;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.LearnerRow;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.MarkRow;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.NamedRow;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.Result;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.Row;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.Section;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.Tile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Data-quality and Interventions computations, mirroring
 * dashboard-view.tsx (Data quality + Advanced school intelligence)
 * and school-intelligence-center.tsx (21 tiles) title-for-title and
 * in portal order. All values from the Room rows in the context;
 * missing marks excluded, never zero.
 */
final class OverviewSections {
    private OverviewSections() { }

    // ------------------------------------------------------------------
    // Data quality
    // ------------------------------------------------------------------

    static void dataQuality(Ctx ctx, Result out) {
        List<Block> blocks = new ArrayList<Block>();
        List<Tile> allTiles = new ArrayList<Tile>();

        // Subject insights sorted by mean desc (portal subjectInsights).
        List<SubjectStat> subjectStats = subjectStats(ctx);
        List<SubjectStat> byMean = new ArrayList<SubjectStat>(subjectStats);
        Collections.sort(byMean, new Comparator<SubjectStat>() {
            @Override public int compare(SubjectStat a, SubjectStat b) {
                return Double.compare(b.mean == null ? -1 : b.mean,
                        a.mean == null ? -1 : a.mean);
            }
        });
        Set<String> withMarks = new HashSet<String>();
        for (MarkRow mark : ctx.scopedMarks) {
            if (mark.score != null) withMarks.add(mark.learnerId);
        }
        List<LearnerRow> withoutMarks = new ArrayList<LearnerRow>();
        for (LearnerRow learner : ctx.scoped) {
            if (!withMarks.contains(learner.id)) withoutMarks.add(learner);
        }
        List<String[]> missingRows = missingRows(ctx);
        int averageCompletion = 0;
        if (!subjectStats.isEmpty()) {
            int sum = 0;
            for (SubjectStat stat : subjectStats) sum += stat.percent;
            averageCompletion = Math.round(
                    (float) sum / subjectStats.size());
        }
        SubjectStat strongest = byMean.isEmpty() ? null : byMean.get(0);
        SubjectStat weakest = null;
        for (SubjectStat stat : byMean) {
            if (stat.mean != null) weakest = stat;
        }

        List<Tile> tiles1 = new ArrayList<Tile>();
        tiles1.add(OverviewAnalytics.tile("Learners with marks",
                withMarks.size() + "/" + ctx.scoped.size(),
                "Learners with at least one recorded score"));
        tiles1.add(OverviewAnalytics.tile("Learners awaiting marks",
                Integer.toString(withoutMarks.size()),
                "No recorded score in the selected period"));
        tiles1.add(OverviewAnalytics.tile("Mark completion",
                averageCompletion + "%",
                "Average completion across subjects"));
        tiles1.add(OverviewAnalytics.tile("Missing score cells",
                Integer.toString(missingRows.size()),
                "Expected learner, subject and assessment entries"));
        tiles1.add(OverviewAnalytics.tile("Strongest subject",
                strongest == null ? "\u2014"
                        : strongest.subject.shortLabel(),
                strongest == null || strongest.mean == null
                        ? "No marks yet"
                        : "Mean " + OverviewAnalytics.fmt(strongest.mean)));
        tiles1.add(OverviewAnalytics.tile("Subject needing support",
                weakest == null ? "\u2014"
                        : weakest.subject.shortLabel(),
                weakest == null || weakest.mean == null
                        ? "No marks yet"
                        : "Mean " + OverviewAnalytics.fmt(weakest.mean)));
        blocks.add(Block.tiles(tiles1));
        allTiles.addAll(tiles1);

        // Grade performance ranking (grades with learners, mean desc).
        Section gradeRanking = new Section("Grade performance ranking");
        gradeRanking.emptyText = "No grade data available.";
        List<BoardGroup> gradeGroups =
                OverviewAnalytics.boardGroups(ctx, true);
        List<BoardGroup> rankedGrades = new ArrayList<BoardGroup>();
        for (BoardGroup group : gradeGroups) {
            if (group.count > 0) rankedGrades.add(group);
        }
        sortGroupsDesc(rankedGrades);
        for (int i = 0; i < rankedGrades.size(); i++) {
            BoardGroup group = rankedGrades.get(i);
            gradeRanking.rows.add(new Row(
                    (i + 1) + ". " + group.label,
                    OverviewAnalytics.fmt(group.mean),
                    clampPercent(group.mean), null));
        }
        blocks.add(Block.card(gradeRanking));

        Section subjectPerformance = new Section("Subject performance");
        for (SubjectStat stat : byMean) {
            subjectPerformance.rows.add(new Row(stat.subject.name,
                    OverviewAnalytics.fmt(stat.mean) + " ("
                            + stat.recordedLearners + " learners)"));
        }
        blocks.add(Block.card(subjectPerformance));

        Section distribution = new Section("Performance distribution");
        distribution.sub = "Learners grouped by average percentage.";
        String[] bands = {"80\u2013100", "60\u201379", "41\u201359",
                "0\u201340"};
        double[][] ranges = {{80, 101}, {60, 80}, {41, 60}, {0, 41}};
        for (int i = 0; i < bands.length; i++) {
            int count = 0;
            for (Board board : ctx.ranked) {
                if (board.avgMean >= ranges[i][0]
                        && board.avgMean < ranges[i][1]) count++;
            }
            distribution.rows.add(new Row(bands[i] + "%",
                    Integer.toString(count), null, "learners"));
        }
        blocks.add(Block.card(distribution));

        Section completion = new Section("Subject mark completion");
        for (SubjectStat stat : subjectStats) {
            completion.rows.add(new Row(stat.subject.shortLabel(),
                    stat.percent + "% \u00b7 " + stat.entered + "/"
                            + stat.expected,
                    (double) stat.percent, null));
        }
        blocks.add(Block.card(completion));

        Section noMarks = new Section("Learners with no recorded marks");
        noMarks.emptyText = "Every learner has at least one recorded mark.";
        for (int i = 0; i < withoutMarks.size() && i < 8; i++) {
            LearnerRow learner = withoutMarks.get(i);
            noMarks.rows.add(new Row(learner.name + " \u00b7 "
                    + OverviewAnalytics.name(ctx.gradeNames,
                            learner.gradeId, "\u2014") + " "
                    + OverviewAnalytics.name(ctx.streamNames,
                            learner.streamId, ""), ""));
        }
        blocks.add(Block.card(noMarks));

        Section priorities = new Section("Mark-entry priorities");
        priorities.emptyText =
                "No missing marks detected for the selected period.";
        for (int i = 0; i < missingRows.size() && i < 8; i++) {
            String[] row = missingRows.get(i);
            priorities.rows.add(new Row(
                    row[0] + " \u00b7 " + row[1] + " \u00b7 " + row[2],
                    ""));
        }
        blocks.add(Block.card(priorities));

        // Tiles row 2.
        List<Double> averages = new ArrayList<Double>();
        for (Board board : ctx.ranked) averages.add(board.avgMean);
        int passCount = 0;
        for (Double avg : averages) if (avg >= 41) passCount++;
        int passRate = averages.isEmpty() ? 0
                : Math.round(100f * passCount / averages.size());
        List<Board> partial = partialCoverage(ctx);
        List<BoardGroup> streamGroups =
                OverviewAnalytics.boardGroups(ctx, false);
        int streamsWithLearners = 0;
        for (BoardGroup group : streamGroups) {
            if (group.count > 0) streamsWithLearners++;
        }
        Set<String> cohorts = new HashSet<String>();
        for (LearnerRow learner : ctx.scoped) {
            cohorts.add(OverviewAnalytics.blank(learner.cohortYear)
                    ? "Unspecified" : learner.cohortYear);
        }
        List<Tile> tiles2 = new ArrayList<Tile>();
        tiles2.add(OverviewAnalytics.tile("Pass rate", passRate + "%",
                passCount + " of " + averages.size()
                        + " learners with results at 41% or above"));
        tiles2.add(OverviewAnalytics.tile("Median learner mean",
                OverviewAnalytics.fmt(median(averages)),
                "Middle score; less affected by extreme scores"));
        tiles2.add(OverviewAnalytics.tile("Grade performance gap",
                gapLabel(gradeMeans(rankedGrades)),
                "Difference between highest and lowest grade mean"));
        List<Double> examMeans = new ArrayList<Double>();
        for (NamedRow exam : ctx.exams) {
            List<Double> values = new ArrayList<Double>();
            for (Board board : ctx.boards) {
                values.add(board.examMeans.get(exam.id));
            }
            Double mean = OverviewAnalytics.meanOfValues(values);
            if (mean != null) examMeans.add(mean);
        }
        tiles2.add(OverviewAnalytics.tile("Assessment mean gap",
                gapLabel(examMeans),
                "Difference between highest and lowest assessment mean"));
        int needingSupport = 0;
        for (Board board : ctx.ranked) {
            if (board.avgMean < 41) needingSupport++;
        }
        tiles2.add(OverviewAnalytics.tile("Learners needing support",
                Integer.toString(needingSupport),
                "Learners averaging below 41%"));
        tiles2.add(OverviewAnalytics.tile("Partial mark records",
                Integer.toString(partial.size()),
                "Learners with some, but not all, expected marks"));
        tiles2.add(OverviewAnalytics.tile("Streams with learners",
                Integer.toString(streamsWithLearners),
                "Streams represented in current learner list"));
        tiles2.add(OverviewAnalytics.tile("Learner cohorts",
                Integer.toString(cohorts.size()),
                "Different cohort years represented"));
        blocks.add(Block.tiles(tiles2));
        allTiles.addAll(tiles2);

        Section topFive = new Section("Top five learners");
        topFive.emptyText = "No scored learners yet.";
        for (int i = 0; i < ctx.ranked.size() && i < 5; i++) {
            Board board = ctx.ranked.get(i);
            topFive.rows.add(new Row((i + 1) + ". " + board.learner.name,
                    OverviewAnalytics.fmt(board.avgMean), null,
                    OverviewAnalytics.blank(board.learner.admissionNumber)
                            ? "No admission number"
                            : board.learner.admissionNumber));
        }
        blocks.add(Block.card(topFive));

        Section gender = new Section("Performance by gender");
        gender.footer = "Gender values not recognised as boys or girls "
                + "are excluded from this comparison.";
        for (String[] group : new String[][]{{"Girls", "FEMALE"},
                {"Boys", "MALE"}}) {
            List<Double> values = new ArrayList<Double>();
            for (Board board : ctx.ranked) {
                if (genderMatches(board.learner.gender, group[1])) {
                    values.add(board.avgMean);
                }
            }
            gender.rows.add(new Row(group[0],
                    OverviewAnalytics.fmt(
                            OverviewAnalytics.meanOfValues(values)),
                    null, values.size()
                            + " learners with recorded results"));
        }
        blocks.add(Block.card(gender));

        Section enrolment = new Section("Stream enrolment");
        enrolment.emptyText = "No stream enrolment data.";
        List<BoardGroup> enrolmentGroups = new ArrayList<BoardGroup>();
        for (BoardGroup group : streamGroups) {
            if (group.count > 0) enrolmentGroups.add(group);
        }
        Collections.sort(enrolmentGroups, new Comparator<BoardGroup>() {
            @Override public int compare(BoardGroup a, BoardGroup b) {
                return b.count - a.count;
            }
        });
        for (int i = 0; i < enrolmentGroups.size() && i < 6; i++) {
            BoardGroup group = enrolmentGroups.get(i);
            enrolment.rows.add(new Row(group.label,
                    Integer.toString(group.count),
                    ctx.scoped.isEmpty() ? 0.0
                            : 100.0 * group.count / ctx.scoped.size(),
                    null));
        }
        blocks.add(Block.card(enrolment));

        Section status = new Section("Learner record status");
        Map<String, Integer> statusCounts =
                new LinkedHashMap<String, Integer>();
        for (LearnerRow learner : ctx.scoped) {
            String key = OverviewAnalytics.blank(learner.status)
                    ? "Unknown" : learner.status;
            Integer count = statusCounts.get(key);
            statusCounts.put(key, count == null ? 1 : count + 1);
        }
        for (Map.Entry<String, Integer> entry : statusCounts.entrySet()) {
            status.rows.add(new Row(entry.getKey(),
                    Integer.toString(entry.getValue())));
        }
        blocks.add(Block.card(status));

        Section incomplete = new Section("Learners with incomplete marks");
        incomplete.emptyText =
                "No partially completed learner mark records detected.";
        for (int i = 0; i < partial.size() && i < 8; i++) {
            Board board = partial.get(i);
            incomplete.rows.add(new Row(board.learner.name,
                    board.coveragePercent + "%"));
        }
        blocks.add(Block.card(incomplete));

        Section cohort = new Section("Cohort overview");
        cohort.emptyText = "No cohort data available.";
        Map<String, Integer> cohortCounts =
                new LinkedHashMap<String, Integer>();
        for (LearnerRow learner : ctx.scoped) {
            String key = OverviewAnalytics.blank(learner.cohortYear)
                    ? "Unspecified" : learner.cohortYear;
            Integer count = cohortCounts.get(key);
            cohortCounts.put(key, count == null ? 1 : count + 1);
        }
        List<Map.Entry<String, Integer>> cohortRows =
                new ArrayList<Map.Entry<String, Integer>>(
                        cohortCounts.entrySet());
        Collections.sort(cohortRows,
                new Comparator<Map.Entry<String, Integer>>() {
                    @Override public int compare(
                            Map.Entry<String, Integer> a,
                            Map.Entry<String, Integer> b) {
                        return b.getValue() - a.getValue();
                    }
                });
        for (int i = 0; i < cohortRows.size() && i < 6; i++) {
            cohort.rows.add(new Row(cohortRows.get(i).getKey(),
                    cohortRows.get(i).getValue() + " learners"));
        }
        blocks.add(Block.card(cohort));

        // Tiles row 3.
        int complete = 0;
        for (Board board : ctx.boards) {
            if (board.expectedCells > 0
                    && board.recordedCells == board.expectedCells) {
                complete++;
            }
        }
        int high = 0;
        int below = 0;
        for (Board board : ctx.ranked) {
            if (board.avgMean >= 80) high++;
            if (board.avgMean < 41) below++;
        }
        int recordedEntries = 0;
        Set<String> subjectIds = new HashSet<String>();
        for (NamedRow subject : ctx.subjects) subjectIds.add(subject.id);
        Set<String> examIds = new HashSet<String>();
        for (NamedRow exam : ctx.exams) examIds.add(exam.id);
        for (MarkRow mark : ctx.scopedMarks) {
            if (mark.score != null && subjectIds.contains(mark.subjectId)
                    && examIds.contains(mark.examId)) recordedEntries++;
        }
        int averageClassSize = ctx.input.grades.isEmpty() ? 0
                : Math.round((float) ctx.scoped.size()
                        / ctx.input.grades.size());
        SubjectStat mostHigh = null;
        for (SubjectStat stat : subjectStats) {
            if (mostHigh == null || stat.high > mostHigh.high) {
                mostHigh = stat;
            }
        }
        List<Tile> tiles3 = new ArrayList<Tile>();
        tiles3.add(OverviewAnalytics.tile("Fully marked learners",
                Integer.toString(complete),
                "All expected subject and assessment cells entered"));
        tiles3.add(OverviewAnalytics.tile("High achievers",
                Integer.toString(high),
                "Learner averages of 80% or higher"));
        tiles3.add(OverviewAnalytics.tile("Below target",
                Integer.toString(below),
                "Learner averages below 41%"));
        tiles3.add(OverviewAnalytics.tile("Recorded mark entries",
                Integer.toString(recordedEntries),
                "Valid subject and assessment records in this period"));
        tiles3.add(OverviewAnalytics.tile("Active assessments",
                Integer.toString(ctx.exams.size()),
                "Assessments expected this term"));
        tiles3.add(OverviewAnalytics.tile("Average grade size",
                Integer.toString(averageClassSize),
                "Learners per configured grade, rounded"));
        tiles3.add(OverviewAnalytics.tile("Subject with most high scores",
                mostHigh == null ? "\u2014"
                        : mostHigh.subject.shortLabel(),
                mostHigh == null || mostHigh.recordedLearners == 0
                        ? "No marks yet"
                        : mostHigh.high
                                + " learner subject averages at 80%+"));
        tiles3.add(OverviewAnalytics.tile("Learners with no scores",
                Integer.toString(withoutMarks.size()),
                "No marks recorded in the selected period"));
        blocks.add(Block.tiles(tiles3));
        allTiles.addAll(tiles3);

        Section passRates = new Section("Subject pass-rate comparison");
        passRates.sub =
                "Pass threshold: 41% of recorded subject averages.";
        List<SubjectStat> byRate = new ArrayList<SubjectStat>(subjectStats);
        Collections.sort(byRate, new Comparator<SubjectStat>() {
            @Override public int compare(SubjectStat a, SubjectStat b) {
                return b.rate() - a.rate();
            }
        });
        for (SubjectStat stat : byRate) {
            passRates.rows.add(new Row(stat.subject.shortLabel(),
                    stat.recordedLearners == 0 ? "\u2014"
                            : stat.rate() + "% (" + stat.passed + "/"
                                    + stat.recordedLearners + ")",
                    (double) stat.rate(), null));
        }
        SubjectStat strongestPass = null;
        SubjectStat weakestPass = null;
        for (SubjectStat stat : byRate) {
            if (stat.recordedLearners > 0) {
                if (strongestPass == null) strongestPass = stat;
                weakestPass = stat;
            }
        }
        passRates.footer = "Highest recorded pass rate: "
                + (strongestPass == null ? "No data"
                        : strongestPass.subject.name)
                + " \u00b7 Lowest: "
                + (weakestPass == null ? "No data"
                        : weakestPass.subject.name) + ".";
        blocks.add(Block.card(passRates));

        Section gradeCoverage = new Section("Marks coverage by grade");
        gradeCoverage.emptyText = "No grade data available.";
        List<BoardGroup> coverageGroups = new ArrayList<BoardGroup>();
        for (BoardGroup group : gradeGroups) {
            if (group.count > 0) coverageGroups.add(group);
        }
        Collections.sort(coverageGroups, new Comparator<BoardGroup>() {
            @Override public int compare(BoardGroup a, BoardGroup b) {
                return coveragePercent(ctx, a) - coveragePercent(ctx, b);
            }
        });
        for (BoardGroup group : coverageGroups) {
            int percent = coveragePercent(ctx, group);
            gradeCoverage.rows.add(new Row(
                    group.label + " (" + group.count + ")",
                    percent + "%", (double) percent, null));
        }
        blocks.add(Block.card(gradeCoverage));

        Section mostMissing = new Section("Subjects with most missing marks");
        List<SubjectStat> byMissing =
                new ArrayList<SubjectStat>(subjectStats);
        Collections.sort(byMissing, new Comparator<SubjectStat>() {
            @Override public int compare(SubjectStat a, SubjectStat b) {
                return b.missingLearners - a.missingLearners;
            }
        });
        for (int i = 0; i < byMissing.size() && i < 6; i++) {
            SubjectStat stat = byMissing.get(i);
            mostMissing.rows.add(new Row(stat.subject.name,
                    stat.missingLearners + " learners missing"));
        }
        blocks.add(Block.card(mostMissing));

        Section bestGradePass = new Section("Best grade pass rate");
        bestGradePass.emptyText = "No graded results yet.";
        List<Object[]> gradePass = new ArrayList<Object[]>();
        for (BoardGroup group : gradeGroups) {
            int scored = 0;
            int passed = 0;
            for (Board board : group.boards) {
                if (board.avgMean == null) continue;
                scored++;
                if (board.avgMean >= 41) passed++;
            }
            if (scored > 0) {
                gradePass.add(new Object[]{group.label,
                        Math.round(100f * passed / scored), scored});
            }
        }
        Collections.sort(gradePass, new Comparator<Object[]>() {
            @Override public int compare(Object[] a, Object[] b) {
                return (Integer) b[1] - (Integer) a[1];
            }
        });
        for (int i = 0; i < gradePass.size() && i < 5; i++) {
            bestGradePass.rows.add(new Row((String) gradePass.get(i)[0],
                    gradePass.get(i)[1] + "% (" + gradePass.get(i)[2]
                            + " learners)"));
        }
        blocks.add(Block.card(bestGradePass));

        Section strengths =
                new Section("Learner subject strengths and next steps");
        strengths.sub = "Shows the strongest and weakest recorded subject "
                + "average for each learner.";
        strengths.emptyText =
                "At least two subjects with marks are needed.";
        List<Board> strengthBoards = new ArrayList<Board>();
        for (Board board : ctx.boards) {
            if (subjectAvgCount(ctx, board) >= 2) strengthBoards.add(board);
        }
        for (int i = 0; i < strengthBoards.size() && i < 8; i++) {
            Board board = strengthBoards.get(i);
            String[] extremes = extremes(ctx, board);
            strengths.rows.add(new Row(board.learner.name, "", null,
                    "Strength: " + extremes[0] + " \u00b7 Focus: "
                            + extremes[1]));
        }
        blocks.add(Block.card(strengths));

        Section consistent = new Section("Most consistent learners");
        consistent.sub = "Smallest difference between their highest and "
                + "lowest subject averages, with at least three subjects "
                + "recorded.";
        consistent.emptyText = "Not enough multi-subject results yet.";
        List<Board> consistentBoards = new ArrayList<Board>();
        for (Board board : ctx.boards) {
            if (subjectAvgCount(ctx, board) >= 3) {
                consistentBoards.add(board);
            }
        }
        Collections.sort(consistentBoards, new Comparator<Board>() {
            @Override public int compare(Board a, Board b) {
                return Double.compare(range(ctx, a), range(ctx, b));
            }
        });
        for (int i = 0; i < consistentBoards.size() && i < 5; i++) {
            Board board = consistentBoards.get(i);
            consistent.rows.add(new Row(board.learner.name,
                    String.format(Locale.US, "%.1f pt range",
                            range(ctx, board))));
        }
        blocks.add(Block.card(consistent));

        Section gaps = new Section("Largest subject performance gaps");
        gaps.sub = "Learners who may benefit from targeted support in "
                + "their weakest subject.";
        gaps.emptyText = "Not enough subject results yet.";
        List<Board> gapBoards = new ArrayList<Board>(strengthBoards);
        Collections.sort(gapBoards, new Comparator<Board>() {
            @Override public int compare(Board a, Board b) {
                return Double.compare(range(ctx, b), range(ctx, a));
            }
        });
        for (int i = 0; i < gapBoards.size() && i < 5; i++) {
            Board board = gapBoards.get(i);
            String[] extremes = extremes(ctx, board);
            gaps.rows.add(new Row(board.learner.name + " \u00b7 "
                    + String.format(Locale.US, "%.1f pts",
                            range(ctx, board)), "", null,
                    extremes[0] + " \u00b7 " + extremes[1]));
        }
        blocks.add(Block.card(gaps));

        out.dataQualityBlocks = blocks;
        out.dataQualityTiles = allTiles;
    }

    static final class SubjectStat {
        NamedRow subject;
        Double mean;
        int recordedLearners;
        int entered;
        int expected;
        int percent;
        int passed;
        int high;
        int missingLearners;

        int rate() {
            return recordedLearners == 0 ? 0
                    : Math.round(100f * passed / recordedLearners);
        }
    }

    static List<SubjectStat> subjectStats(Ctx ctx) {
        List<SubjectStat> stats = new ArrayList<SubjectStat>();
        Set<String> examIds = new HashSet<String>();
        for (NamedRow exam : ctx.exams) examIds.add(exam.id);
        for (NamedRow subject : ctx.subjects) {
            SubjectStat stat = new SubjectStat();
            stat.subject = subject;
            List<Double> values = new ArrayList<Double>();
            for (Board board : ctx.boards) {
                Double avg = board.subjectAvgs.get(subject.id);
                if (avg == null) {
                    stat.missingLearners++;
                } else {
                    values.add(avg);
                    if (avg >= 41) stat.passed++;
                    if (avg >= 80) stat.high++;
                }
            }
            stat.mean = OverviewAnalytics.meanOfValues(values);
            stat.recordedLearners = values.size();
            stat.expected = ctx.scoped.size() * ctx.exams.size();
            for (MarkRow mark : ctx.scopedMarks) {
                if (mark.score != null
                        && subject.id != null
                        && subject.id.equals(mark.subjectId)
                        && examIds.contains(mark.examId)) {
                    stat.entered++;
                }
            }
            stat.percent = stat.expected == 0 ? 0
                    : Math.min(100, Math.round(
                            100f * stat.entered / stat.expected));
            stats.add(stat);
        }
        return stats;
    }

    private static List<String[]> missingRows(Ctx ctx) {
        Set<String> have = new HashSet<String>();
        for (MarkRow mark : ctx.scopedMarks) {
            if (mark.score != null) {
                have.add(mark.learnerId + "|" + mark.subjectId + "|"
                        + mark.examId);
            }
        }
        List<String[]> rows = new ArrayList<String[]>();
        for (LearnerRow learner : ctx.scoped) {
            for (NamedRow subject : ctx.subjects) {
                for (NamedRow exam : ctx.exams) {
                    if (!have.contains(learner.id + "|" + subject.id
                            + "|" + exam.id)) {
                        rows.add(new String[]{learner.name,
                                subject.shortLabel(), exam.name});
                    }
                }
            }
        }
        return rows;
    }

    private static List<Board> partialCoverage(Ctx ctx) {
        List<Board> partial = new ArrayList<Board>();
        for (Board board : ctx.boards) {
            if (board.recordedCells > 0
                    && board.recordedCells < board.expectedCells) {
                partial.add(board);
            }
        }
        Collections.sort(partial, new Comparator<Board>() {
            @Override public int compare(Board a, Board b) {
                return a.coveragePercent - b.coveragePercent;
            }
        });
        return partial;
    }

    private static int coveragePercent(Ctx ctx, BoardGroup group) {
        int expected = group.count * ctx.subjects.size()
                * ctx.exams.size();
        if (expected == 0) return 0;
        int entered = 0;
        for (Board board : group.boards) entered += board.recordedCells;
        return Math.min(100, Math.round(100f * entered / expected));
    }

    private static List<Double> gradeMeans(List<BoardGroup> groups) {
        List<Double> means = new ArrayList<Double>();
        for (BoardGroup group : groups) {
            if (group.mean != null) means.add(group.mean);
        }
        return means;
    }

    private static String gapLabel(List<Double> means) {
        if (means.size() < 2) return "\u2014";
        double max = means.get(0);
        double min = means.get(0);
        for (Double mean : means) {
            max = Math.max(max, mean);
            min = Math.min(min, mean);
        }
        return String.format(Locale.US, "%.1f pts", max - min);
    }

    static Double median(List<Double> values) {
        if (values == null || values.isEmpty()) return null;
        List<Double> sorted = new ArrayList<Double>(values);
        Collections.sort(sorted);
        int mid = sorted.size() / 2;
        return sorted.size() % 2 == 1 ? sorted.get(mid)
                : (sorted.get(mid - 1) + sorted.get(mid)) / 2;
    }

    static boolean genderMatches(String gender, String wanted) {
        if (gender == null) return false;
        String value = gender.trim().toUpperCase(Locale.US);
        if ("FEMALE".equals(wanted)) {
            return value.contains("FEMALE") || value.contains("GIRL")
                    || "F".equals(value) || "G".equals(value);
        }
        return "MALE".equals(value) || "BOY".equals(value)
                || "M".equals(value);
    }

    static int subjectAvgCount(Ctx ctx, Board board) {
        int count = 0;
        for (NamedRow subject : ctx.subjects) {
            if (board.subjectAvgs.get(subject.id) != null) count++;
        }
        return count;
    }

    static double range(Ctx ctx, Board board) {
        Double min = null;
        Double max = null;
        for (NamedRow subject : ctx.subjects) {
            Double avg = board.subjectAvgs.get(subject.id);
            if (avg == null) continue;
            min = min == null ? avg : Math.min(min, avg);
            max = max == null ? avg : Math.max(max, avg);
        }
        return min == null ? 0 : max - min;
    }

    /** [strongest "Name (fmt)", weakest "Name (fmt)"] */
    static String[] extremes(Ctx ctx, Board board) {
        NamedRow strongest = null;
        NamedRow weakest = null;
        Double strongestAvg = null;
        Double weakestAvg = null;
        for (NamedRow subject : ctx.subjects) {
            Double avg = board.subjectAvgs.get(subject.id);
            if (avg == null) continue;
            if (strongestAvg == null || avg > strongestAvg) {
                strongestAvg = avg;
                strongest = subject;
            }
            if (weakestAvg == null || avg < weakestAvg) {
                weakestAvg = avg;
                weakest = subject;
            }
        }
        return new String[]{
                (strongest == null ? "\u2014" : strongest.name) + " ("
                        + OverviewAnalytics.fmt(strongestAvg) + ")",
                (weakest == null ? "\u2014" : weakest.name) + " ("
                        + OverviewAnalytics.fmt(weakestAvg) + ")"};
    }

    static void sortGroupsDesc(List<BoardGroup> groups) {
        Collections.sort(groups, new Comparator<BoardGroup>() {
            @Override public int compare(BoardGroup a, BoardGroup b) {
                return Double.compare(b.mean == null ? -1 : b.mean,
                        a.mean == null ? -1 : a.mean);
            }
        });
    }

    static Double clampPercent(Double mean) {
        if (mean == null) return 0.0;
        return Math.max(0, Math.min(100, mean));
    }

    // ------------------------------------------------------------------
    // Interventions: 21 intelligence tiles + 10 advanced + role coverage
    // ------------------------------------------------------------------

    static void interventions(Ctx ctx, Result out) {
        // School intelligence center scope: own grade + active-only,
        // period marks from Room (portal reuses overview-scoped marks;
        // computing from the full period set is the honest offline
        // equivalent when the two scopes differ).
        List<LearnerRow> scoped = new ArrayList<LearnerRow>();
        Set<String> scopedIds = new HashSet<String>();
        for (LearnerRow learner : ctx.input.learners) {
            if (!OverviewAnalytics.matches(learner.gradeId,
                    ctx.scope.interventionGradeId)) continue;
            if (ctx.scope.interventionActiveOnly
                    && !learner.isActive()) continue;
            scoped.add(learner);
            scopedIds.add(learner.id);
        }
        List<MarkRow> marks = new ArrayList<MarkRow>();
        for (MarkRow mark : ctx.periodMarks) {
            if (scopedIds.contains(mark.learnerId)) marks.add(mark);
        }
        List<Board> boards = OverviewAnalytics.buildBoards(ctx.input,
                scoped, marks, ctx.subjects, ctx.exams, ctx.bands,
                ctx.gradeNames, ctx.streamNames);
        List<Board> ranked = OverviewAnalytics.rankedBoards(boards);

        int expected = scoped.size() * ctx.subjects.size()
                * ctx.exams.size();
        Set<String> markKeys = new HashSet<String>();
        for (MarkRow mark : marks) {
            if (mark.score != null) {
                markKeys.add(mark.learnerId + "|" + mark.subjectId
                        + "|" + mark.examId);
            }
        }
        int entered = 0;
        for (LearnerRow learner : scoped) {
            for (NamedRow subject : ctx.subjects) {
                for (NamedRow exam : ctx.exams) {
                    if (markKeys.contains(learner.id + "|" + subject.id
                            + "|" + exam.id)) entered++;
                }
            }
        }
        int completion = expected == 0 ? 0
                : Math.round(100f * entered / expected);
        int support = 0;
        int high = 0;
        int complete = 0;
        int participating = 0;
        Board top = ranked.isEmpty() ? null : ranked.get(0);
        for (Board board : boards) {
            if (board.avgMean != null && board.avgMean < 41) support++;
            if (board.avgMean != null && board.avgMean >= 80) high++;
            boolean allSubjects = true;
            boolean anySubject = false;
            for (NamedRow subject : ctx.subjects) {
                if (board.subjectAvgs.get(subject.id) == null) {
                    allSubjects = false;
                } else {
                    anySubject = true;
                }
            }
            if (allSubjects && !ctx.subjects.isEmpty()) complete++;
            if (anySubject) participating++;
        }
        int activeCount = 0;
        for (LearnerRow learner : ctx.input.learners) {
            if (learner.isActive()) activeCount++;
        }
        int boys = 0;
        int girls = 0;
        Set<String> cohortSet = new HashSet<String>();
        Set<String> streamSet = new HashSet<String>();
        Set<String> gradeSet = new HashSet<String>();
        Map<String, Integer> admissionCounts =
                new HashMap<String, Integer>();
        int missingAdmission = 0;
        int incompleteProfiles = 0;
        for (LearnerRow learner : scoped) {
            if ("MALE".equals(learner.gender)) boys++;
            if ("FEMALE".equals(learner.gender)) girls++;
            if (!OverviewAnalytics.blank(learner.cohortYear)) {
                cohortSet.add(learner.cohortYear);
            }
            streamSet.add(learner.streamId);
            gradeSet.add(learner.gradeId);
            if (OverviewAnalytics.blank(learner.admissionNumber)) {
                missingAdmission++;
            } else {
                Integer count = admissionCounts.get(
                        learner.admissionNumber);
                admissionCounts.put(learner.admissionNumber,
                        count == null ? 1 : count + 1);
            }
            if (OverviewAnalytics.blank(learner.gender)
                    || OverviewAnalytics.blank(learner.cohortYear)) {
                incompleteProfiles++;
            }
        }
        int duplicates = 0;
        for (Integer count : admissionCounts.values()) {
            if (count > 1) duplicates++;
        }
        Set<String> assignedSubjects = new HashSet<String>();
        for (OverviewAnalytics.AssignmentRow assignment
                : ctx.input.assignments) {
            if (assignment.subjectId != null
                    && ("subject_teacher".equals(assignment.kind)
                            || "hod".equals(assignment.kind))) {
                assignedSubjects.add(assignment.subjectId);
            }
        }
        int subjectCoverage = 0;
        for (NamedRow subject : ctx.subjects) {
            boolean any = false;
            for (Board board : boards) {
                if (board.subjectAvgs.get(subject.id) != null) {
                    any = true;
                    break;
                }
            }
            if (any) subjectCoverage++;
        }
        int passMonitor = 0;
        for (Board board : boards) {
            if (board.avgMean != null && board.avgMean >= 41) {
                passMonitor++;
            }
        }
        String gradePerformance = "\u2014";
        for (NamedRow grade : ctx.input.grades) {
            List<Board> gradeBoards = new ArrayList<Board>();
            for (Board board : boards) {
                if (grade.id != null
                        && grade.id.equals(board.learner.gradeId)) {
                    gradeBoards.add(board);
                }
            }
            Double mean = OverviewAnalytics.meanOfBoards(gradeBoards);
            if (mean != null) {
                gradePerformance = grade.name + " "
                        + OverviewAnalytics.fmt1(mean);
                break;
            }
        }

        List<Tile> tiles = new ArrayList<Tile>();
        tiles.add(OverviewAnalytics.tile("Learner census",
                Integer.toString(scoped.size()),
                "Total learners in the selected scope"));
        tiles.add(OverviewAnalytics.tile("Active learner count",
                Integer.toString(activeCount),
                "Learners currently marked active"));
        tiles.add(OverviewAnalytics.tile("Gender balance",
                boys + " boys / " + girls + " girls",
                "Boys and girls distribution"));
        tiles.add(OverviewAnalytics.tile("Cohort spread",
                Integer.toString(cohortSet.size()),
                "Year-of-entry distribution"));
        tiles.add(OverviewAnalytics.tile("Stream balance",
                Integer.toString(streamSet.size()),
                "Learners by stream"));
        tiles.add(OverviewAnalytics.tile("Grade balance",
                Integer.toString(gradeSet.size()),
                "Learners by grade"));
        tiles.add(OverviewAnalytics.tile("Mark completion",
                completion + "%",
                "Recorded marks against expected marks"));
        tiles.add(OverviewAnalytics.tile("Missing-mark queue",
                Integer.toString(Math.max(0, expected - entered)),
                "Learner-subject-exam cells still open"));
        tiles.add(OverviewAnalytics.tile("Pass-rate monitor",
                passMonitor + "/" + boards.size(),
                "Subject averages at or above 41%"));
        tiles.add(OverviewAnalytics.tile("High-achiever count",
                Integer.toString(high),
                "Learners averaging at least 80%"));
        tiles.add(OverviewAnalytics.tile("Support queue",
                Integer.toString(support),
                "Learners averaging below 41%"));
        tiles.add(OverviewAnalytics.tile("Top learner",
                top == null ? "\u2014" : top.learner.name,
                "Highest current average"));
        tiles.add(OverviewAnalytics.tile("Grade performance",
                gradePerformance, "Average by grade"));
        tiles.add(OverviewAnalytics.tile("Exam participation",
                participating + "/" + scoped.size(),
                "Learners with recorded exam marks"));
        tiles.add(OverviewAnalytics.tile("Subject coverage",
                subjectCoverage + "/" + ctx.subjects.size(),
                "Subjects with at least one mark"));
        tiles.add(OverviewAnalytics.tile("Leadership coverage",
                assignedSubjects.size() + "/" + ctx.subjects.size(),
                "Subjects with a teacher/HOD assignment"));
        tiles.add(OverviewAnalytics.tile("Duplicate admission audit",
                Integer.toString(duplicates),
                "Duplicate admission numbers"));
        tiles.add(OverviewAnalytics.tile("Missing admission audit",
                Integer.toString(missingAdmission),
                "Active learners without admission numbers"));
        tiles.add(OverviewAnalytics.tile("Incomplete learner profiles",
                Integer.toString(incompleteProfiles),
                "Active learners missing demographic data"));
        tiles.add(OverviewAnalytics.tile("Report readiness",
                complete + "/" + boards.size(),
                "Learners with complete subject marks"));
        List<String[]> exportRows = new ArrayList<String[]>();
        for (Board board : boards) {
            if (board.avgMean != null && board.avgMean < 41) {
                exportRows.add(new String[]{board.learner.name,
                        board.gradeName == null ? "" : board.gradeName,
                        OverviewAnalytics.fmt(board.avgMean)});
            }
        }
        tiles.add(OverviewAnalytics.tile("Intervention export",
                exportRows.size() + " rows",
                "Download a support list for follow-up"));
        out.interventionTiles = tiles;
        out.interventionExportRows = exportRows;
        out.intelligenceScopeLine = "Scope: " + scoped.size()
                + " learner(s) \u00b7 " + ctx.subjects.size()
                + " subject(s) \u00b7 " + ctx.exams.size()
                + " exam(s). Report readiness counts learners with "
                + "every subject average recorded.";

        // Watchlist summaries for CSV/compat callers.
        out.needsSupport = new ArrayList<OverviewAnalytics.LearnerSummary>();
        out.watchlist = new ArrayList<OverviewAnalytics.LearnerSummary>();
        out.interventionLearners =
                new ArrayList<OverviewAnalytics.LearnerSummary>();
        List<Board> ascending = new ArrayList<Board>(ranked);
        Collections.reverse(ascending);
        for (Board board : ascending) {
            OverviewAnalytics.LearnerSummary summary =
                    OverviewAnalytics.summary(ctx, board);
            out.interventionLearners.add(summary);
            if (board.avgMean < out.supportThreshold) {
                out.needsSupport.add(summary);
            } else if (board.avgMean < out.watchThreshold) {
                out.watchlist.add(summary);
            }
        }

        advancedCards(ctx, out);
        out.unavailableTiles = new ArrayList<Tile>();
        out.unavailableTiles.add(OverviewAnalytics.unavailable(
                "Fees interventions",
                "Unavailable: the portal has no fees module yet, so "
                        + "there is nothing to sync or compute offline."));
        out.unavailableTiles.add(OverviewAnalytics.unavailable(
                "Mail follow-up",
                "Unavailable offline: the mail log is not synced to "
                        + "this device."));
        out.unavailableTiles.add(OverviewAnalytics.unavailable(
                "Support and counselling cases",
                "Unavailable offline: support/emergency case records "
                        + "are not synced to this device."));
    }

    private static void advancedCards(Ctx ctx, Result out) {
        List<Section> cards = new ArrayList<Section>();

        Section risk = new Section("1. Learner risk watchlist");
        risk.sub = "Prioritises learners below 41% for intervention.";
        risk.emptyText =
                "No at-risk learners identified from recorded marks.";
        List<Board> atRisk = new ArrayList<Board>();
        for (Board board : ctx.ranked) {
            if (board.avgMean < 41) atRisk.add(board);
        }
        Collections.sort(atRisk, new Comparator<Board>() {
            @Override public int compare(Board a, Board b) {
                return Double.compare(a.avgMean, b.avgMean);
            }
        });
        for (int i = 0; i < atRisk.size() && i < 8; i++) {
            Board board = atRisk.get(i);
            String level = board.avgMean < 25 ? "Urgent"
                    : board.avgMean < 35 ? "High" : "Watch";
            risk.rows.add(new Row(board.learner.name + " \u00b7 " + level,
                    OverviewAnalytics.fmt(board.avgMean)));
        }
        cards.add(risk);

        Section volatility = new Section("2. Subject performance volatility");
        volatility.sub =
                "Largest difference between assessment means by subject.";
        volatility.emptyText =
                "Record more than one assessment to compare volatility.";
        List<Object[]> gaps = new ArrayList<Object[]>();
        for (NamedRow subject : ctx.subjects) {
            List<Double> means = new ArrayList<Double>();
            for (NamedRow exam : ctx.exams) {
                List<Double> values = new ArrayList<Double>();
                for (Board board : ctx.boards) {
                    values.add(board.byExam.get(subject.id)
                            .get(exam.id));
                }
                Double mean = OverviewAnalytics.meanOfValues(values);
                if (mean != null) means.add(mean);
            }
            if (means.size() > 1) {
                double max = means.get(0);
                double min = means.get(0);
                for (Double mean : means) {
                    max = Math.max(max, mean);
                    min = Math.min(min, mean);
                }
                gaps.add(new Object[]{subject.name, max - min});
            }
        }
        Collections.sort(gaps, new Comparator<Object[]>() {
            @Override public int compare(Object[] a, Object[] b) {
                return Double.compare((Double) b[1], (Double) a[1]);
            }
        });
        for (int i = 0; i < gaps.size() && i < 5; i++) {
            volatility.rows.add(new Row((String) gaps.get(i)[0],
                    String.format(Locale.US, "%.1f pts",
                            (Double) gaps.get(i)[1])));
        }
        cards.add(volatility);

        Section genderGap = new Section("3. Gender performance gap");
        List<Double> girls = new ArrayList<Double>();
        List<Double> boys = new ArrayList<Double>();
        for (Board board : ctx.ranked) {
            if (genderMatches(board.learner.gender, "FEMALE")) {
                girls.add(board.avgMean);
            }
            if (genderMatches(board.learner.gender, "MALE")) {
                boys.add(board.avgMean);
            }
        }
        Double girlsMean = OverviewAnalytics.meanOfValues(girls);
        Double boysMean = OverviewAnalytics.meanOfValues(boys);
        genderGap.rows.add(new Row(
                girlsMean == null || boysMean == null ? "\u2014"
                        : String.format(Locale.US, "%.1f pts",
                                Math.abs(girlsMean - boysMean)),
                "", null,
                "Girls: " + OverviewAnalytics.fmt(girlsMean)
                        + " mean (" + girls.size() + " learners) \u00b7 "
                        + "Boys: " + OverviewAnalytics.fmt(boysMean)
                        + " mean (" + boys.size() + " learners)"));
        cards.add(genderGap);

        Section equity = new Section("4. Stream performance equity");
        equity.sub = "Compare means across streams to spot where support "
                + "may be needed.";
        equity.emptyText = "No stream results yet.";
        List<BoardGroup> streams = new ArrayList<BoardGroup>();
        for (BoardGroup group
                : OverviewAnalytics.boardGroups(ctx, false)) {
            if (group.mean != null) streams.add(group);
        }
        sortGroupsDesc(streams);
        for (int i = 0; i < streams.size() && i < 6; i++) {
            equity.rows.add(new Row(streams.get(i).label,
                    OverviewAnalytics.fmt(streams.get(i).mean)));
        }
        cards.add(equity);

        // Assignment audits over populated streams in scope.
        Set<String> populatedStreams = new HashSet<String>();
        for (LearnerRow learner : ctx.scoped) {
            populatedStreams.add(learner.streamId);
        }
        List<NamedRow> populated = new ArrayList<NamedRow>();
        for (NamedRow stream : ctx.input.streams) {
            if (populatedStreams.contains(stream.id)) populated.add(stream);
        }
        Set<String> classTeacherStreams = new HashSet<String>();
        Set<String> dosStreams = new HashSet<String>();
        Set<String> assignedSubjects = new HashSet<String>();
        for (OverviewAnalytics.AssignmentRow assignment
                : ctx.input.assignments) {
            if ("class_teacher".equals(assignment.kind)
                    && assignment.streamId != null) {
                classTeacherStreams.add(assignment.streamId);
            }
            if ("dos".equals(assignment.kind)
                    && assignment.streamId != null) {
                dosStreams.add(assignment.streamId);
            }
            if (assignment.subjectId != null
                    && ("subject_teacher".equals(assignment.kind)
                            || "hod".equals(assignment.kind))) {
                assignedSubjects.add(assignment.subjectId);
            }
        }
        List<NamedRow> noClassTeacher = new ArrayList<NamedRow>();
        List<NamedRow> noDos = new ArrayList<NamedRow>();
        for (NamedRow stream : populated) {
            if (!classTeacherStreams.contains(stream.id)) {
                noClassTeacher.add(stream);
            }
            if (!dosStreams.contains(stream.id)) noDos.add(stream);
        }
        List<NamedRow> noLeadership = new ArrayList<NamedRow>();
        for (NamedRow subject : ctx.subjects) {
            if (!assignedSubjects.contains(subject.id)) {
                noLeadership.add(subject);
            }
        }

        cards.add(auditCard(ctx, "5. Class-teacher assignment audit",
                noClassTeacher.size(),
                "Populated stream(s) without a class-teacher assignment.",
                streamNames(ctx, noClassTeacher, 6),
                "All populated streams have an assignment."));
        cards.add(auditCard(ctx, "6. Subject leadership audit",
                noLeadership.size(),
                "Subject(s) without a subject teacher or HOD assignment.",
                subjectNames(noLeadership, 8),
                "Every subject has a subject teacher or HOD assignment."));
        cards.add(auditCard(ctx, "7. Director of studies coverage",
                noDos.size(),
                "Populated stream(s) without a DOS assignment.",
                streamNames(ctx, noDos, 6),
                "All populated streams have a DOS assignment."));

        List<LearnerRow> incompleteProfiles = new ArrayList<LearnerRow>();
        for (LearnerRow learner : ctx.scoped) {
            if (OverviewAnalytics.blank(learner.admissionNumber)
                    || OverviewAnalytics.blank(learner.cohortYear)
                    || OverviewAnalytics.blank(learner.streamId)
                    || OverviewAnalytics.blank(learner.gradeId)) {
                incompleteProfiles.add(learner);
            }
        }
        List<String> incompleteNames = new ArrayList<String>();
        for (int i = 0; i < incompleteProfiles.size() && i < 6; i++) {
            incompleteNames.add(incompleteProfiles.get(i).name);
        }
        cards.add(auditCard(ctx, "8. Learner profile completeness",
                incompleteProfiles.size(),
                "Learner profiles missing admission number, cohort year, "
                        + "grade, or stream.",
                OverviewAnalytics.joinComma(incompleteNames),
                "All learner profiles have the key fields."));

        Map<String, List<LearnerRow>> admissionGroups =
                new LinkedHashMap<String, List<LearnerRow>>();
        for (LearnerRow learner : ctx.scoped) {
            String key = learner.admissionNumber == null ? ""
                    : learner.admissionNumber.trim()
                            .toUpperCase(Locale.US);
            if (key.isEmpty()) continue;
            List<LearnerRow> group = admissionGroups.get(key);
            if (group == null) {
                group = new ArrayList<LearnerRow>();
                admissionGroups.put(key, group);
            }
            group.add(learner);
        }
        List<String> duplicateLines = new ArrayList<String>();
        int duplicateCount = 0;
        for (Map.Entry<String, List<LearnerRow>> entry
                : admissionGroups.entrySet()) {
            if (entry.getValue().size() <= 1) continue;
            duplicateCount++;
            if (duplicateLines.size() < 5) {
                List<String> names = new ArrayList<String>();
                for (LearnerRow learner : entry.getValue()) {
                    names.add(learner.name);
                }
                duplicateLines.add(entry.getKey() + ": "
                        + OverviewAnalytics.joinComma(names));
            }
        }
        StringBuilder duplicateText = new StringBuilder();
        for (String line : duplicateLines) {
            if (duplicateText.length() > 0) duplicateText.append(" \u00b7 ");
            duplicateText.append(line);
        }
        cards.add(auditCard(ctx, "9. Duplicate admission-number alert",
                duplicateCount,
                "Admission number(s) assigned to more than one learner.",
                duplicateText.toString(),
                "No duplicate admission numbers found."));

        Section targeted = new Section(
                "10. Targeted subject intervention & high potential");
        targeted.sub = "Subjects with most learners below 41%, plus "
                + "high-performing learners who have a subject needing "
                + "support.";
        List<Object[]> weakSubjects = new ArrayList<Object[]>();
        for (NamedRow subject : ctx.subjects) {
            int below = 0;
            for (Board board : ctx.boards) {
                Double avg = board.subjectAvgs.get(subject.id);
                if (avg != null && avg < 41) below++;
            }
            weakSubjects.add(new Object[]{subject.name, below});
        }
        Collections.sort(weakSubjects, new Comparator<Object[]>() {
            @Override public int compare(Object[] a, Object[] b) {
                return (Integer) b[1] - (Integer) a[1];
            }
        });
        for (int i = 0; i < weakSubjects.size() && i < 5; i++) {
            targeted.rows.add(new Row((String) weakSubjects.get(i)[0],
                    weakSubjects.get(i)[1] + " below 41%"));
        }
        List<String> highPotential = new ArrayList<String>();
        for (Board board : ctx.ranked) {
            if (board.avgMean < 75) continue;
            boolean weak = false;
            for (NamedRow subject : ctx.subjects) {
                Double avg = board.subjectAvgs.get(subject.id);
                if (avg != null && avg < 41) weak = true;
            }
            if (weak && highPotential.size() < 6) {
                highPotential.add(board.learner.name + " ("
                        + OverviewAnalytics.fmt(board.avgMean) + ")");
            }
        }
        targeted.footer = "High potential needing support\n"
                + (highPotential.isEmpty()
                        ? "No matching learners in current results."
                        : OverviewAnalytics.joinComma(highPotential));
        cards.add(targeted);

        out.advancedCards = cards;
        out.insights = new ArrayList<Tile>();
        for (Section card : cards) {
            out.insights.add(OverviewAnalytics.tile(card.title,
                    card.rows.isEmpty() ? "\u2014" : card.rows.get(0).label,
                    card.sub == null ? "" : card.sub));
        }

        out.roleCoverageTiles = new ArrayList<Tile>();
        out.roleCoverageTiles.add(OverviewAnalytics.tile(
                "Class teacher coverage",
                Math.max(0, populated.size() - noClassTeacher.size())
                        + "/" + populated.size(),
                noClassTeacher.size() + " missing"));
        out.roleCoverageTiles.add(OverviewAnalytics.tile(
                "Subject teacher / HOD coverage",
                Math.max(0, ctx.subjects.size() - noLeadership.size())
                        + "/" + ctx.subjects.size(),
                noLeadership.size() + " missing"));
        out.roleCoverageTiles.add(OverviewAnalytics.tile(
                "DOS stream coverage",
                Math.max(0, populated.size() - noDos.size())
                        + "/" + populated.size(),
                noDos.size() + " missing"));
        out.roleCoverageLines = new ArrayList<String>();
        for (Tile tile : out.roleCoverageTiles) {
            out.roleCoverageLines.add(tile.title + ": " + tile.value
                    + " (" + tile.detail + ")");
        }
    }

    private static Section auditCard(Ctx ctx, String title, int count,
            String detail, String names, String emptyNames) {
        Section card = new Section(title);
        card.rows.add(new Row(Integer.toString(count), "", null,
                detail + "\n" + (OverviewAnalytics.blank(names)
                        ? emptyNames : names)));
        return card;
    }

    private static String streamNames(Ctx ctx, List<NamedRow> streams,
                                      int limit) {
        List<String> names = new ArrayList<String>();
        for (int i = 0; i < streams.size() && i < limit; i++) {
            NamedRow stream = streams.get(i);
            String grade = OverviewAnalytics.name(ctx.gradeNames,
                    stream.gradeId, "");
            names.add((OverviewAnalytics.blank(grade) ? ""
                    : grade + " ") + stream.name);
        }
        return OverviewAnalytics.joinComma(names);
    }

    private static String subjectNames(List<NamedRow> subjects, int limit) {
        List<String> names = new ArrayList<String>();
        for (int i = 0; i < subjects.size() && i < limit; i++) {
            names.add(subjects.get(i).name);
        }
        return OverviewAnalytics.joinComma(names);
    }
}
