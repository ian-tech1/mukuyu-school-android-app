package com.mukuyujuniorschool.portal.overview;

import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.Board;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.Ctx;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.Input;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.LearnerRow;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.MarkRow;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.NamedRow;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.Row;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.Section;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics.Tile;
import com.mukuyujuniorschool.portal.parity.ParityAnalytics;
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
 * Pure Analysis calculations mirroring analysis-view.tsx (filters,
 * KPI Info tiles, Subject/Stream means charts, Stream performance
 * summary, Advanced learner analytics 18 insights, ranking table),
 * from the same Room rows as the Overview. Missing marks excluded.
 */
public final class AnalysisAnalytics {
    static final double TIE_EPSILON = 1e-9;
    static boolean tied(double a, double b) {
        return Math.abs(a - b) <= TIE_EPSILON;
    }

    private AnalysisAnalytics() { }

    public static final class Scope {
        public String yearId;
        public String termId;
        public String gradeId;
        /** Null = All streams. */
        public String streamId;
        /**
         * Null = Average (of CATs); else the selected exam id.
         * "__unset__" = portal default (first active exam).
         */
        public String examId;
        /**
         * Custom weighted calculation: examId -> weight (any
         * positive scale, e.g. percents). When non-null and at
         * least one entry is a finite positive weight for an
         * active exam, custom mode replaces the examId selection:
         * each subject score is the weighted mean over the
         * learner's recorded exams only (missing exams excluded
         * and the remaining weights renormalised, never zero).
         * Zero/negative/NaN/infinite weights and weights for
         * inactive exams are ignored; with no valid weight the
         * existing examId (CAT / Average) behaviour applies.
         */
        public Map<String, Double> customWeights;
        /** "marks" (Total marks) or "points" (Total subject points). */
        public String rankingMode = "marks";
    }

    public static final class LearnerRowOut {
        public Board board;
        public Double value;
        public Double rankingScore;
        public Double totalMarks;
        public Integer totalPoints;
        public int position;
        /** Level of the selected assessment mean (not Average). */
        public String level;
        public Integer levelPoints;
        public List<Double> subjectScores = new ArrayList<Double>();
        public List<Integer> subjectPoints = new ArrayList<Integer>();
        public List<String> subjectLevels = new ArrayList<String>();
    }

    /**
     * Subject position (portal subject-position.ts
     * rankSubjectsByMean, carried in the merit PDF analytics):
     * subjects ranked by descending mean with competition ties;
     * unscored subjects are unranked (position 0, shown "—") and
     * sort last by name. The ranking basis follows the
     * position-by selector: mean marks in Total marks mode, mean
     * subject points in Total subject points mode (the portal
     * points-analytics subjectPositions). Means are over recorded
     * scores only for the selected CAT / Average mode.
     */
    public static final class SubjectPosition {
        public String name;
        public Double meanMarks;
        public Double meanPoints;
        /** Band code of meanMarks, or null when unscored. */
        public String level;
        /** Competition position; 0 = unranked (no recorded marks). */
        public int position;
    }

    public static final class StreamRow {
        public String name;
        public Double mean;
        public int learnerCount;
        public String topLearner;
    }

    public static final class Result {
        public String gradeName;
        public String streamName;
        public String termLabel;
        public String yearLabel;
        public String examLabel;
        public String rankingLabel;
        public List<NamedRow> subjects;
        public List<NamedRow> exams;
        public List<NamedRow> grades;
        public List<NamedRow> streams;
        public List<NamedRow> years;
        public List<NamedRow> terms;
        public List<Row> termTiles;
        public List<LearnerRowOut> rows;
        public List<Tile> kpiTiles;
        public List<ParityAnalytics.GroupMean> subjectMeans;
        /** Ranked subject positions for the selected modes. */
        public List<SubjectPosition> subjectPositions;
        public List<ParityAnalytics.GroupMean> streamMeans;
        public List<StreamRow> streamSummary;
        public List<Tile> advancedInsights;
        public Section topSupport;
        public Section subjectCoverage;
        public Section awards;
        public Section scoreDistribution;
        public String trend;
        public String learnersNeedingReview;
        public Double rankingMean;
        public int learnerCount;
        /** Resolved scope actually computed (defaults applied). */
        public String yearId;
        public String termId;
        public String gradeId;
        public String streamId;
        /**
         * Resolved CAT/Average selection. In custom mode this is
         * only the fallback selection; {@link #customMode},
         * {@link #customWeights} and {@link #examLabel} describe
         * the calculation actually computed.
         */
        public String examId;
        /** True when custom weighted calculation was applied. */
        public boolean customMode;
        /**
         * Resolved custom weights actually applied (active exams
         * only, finite positive, in exam order), or null when not
         * in custom mode.
         */
        public Map<String, Double> customWeights;
        /** Portal PeriodBar line. */
        public String periodLine;
    }

    private static boolean containsId(List<NamedRow> rows, String id) {
        if (id == null || rows == null) return false;
        for (NamedRow row : rows) if (id.equals(row.id)) return true;
        return false;
    }

    public static Result compute(Input input, Scope scope) {
        if (input == null) input = new Input();
        if (scope == null) scope = new Scope();
        Ctx ctx = new Ctx();
        ctx.input = input;
        ctx.bands = OverviewAnalytics.bandsOf(input);
        ctx.subjects = OverviewAnalytics.sortedBySort(input.subjects);
        ctx.gradeNames = OverviewAnalytics.names(input.grades);
        ctx.streamNames = OverviewAnalytics.names(input.streams);
        ctx.subjectNames = OverviewAnalytics.names(input.subjects);
        ctx.gradeById = new HashMap<String, NamedRow>();
        for (NamedRow grade : input.grades) ctx.gradeById.put(grade.id, grade);
        ctx.streamById = new HashMap<String, NamedRow>();
        for (NamedRow stream : input.streams) {
            ctx.streamById.put(stream.id, stream);
        }

        // Portal defaults: current year/term, second grade, first
        // active exam (Average only when chosen or no exams).
        // Missing/stale profile period uses the shell gateway's
        // shared fallback (latest non-future year/term with
        // recorded marks), not years.get(0) (future year, name
        // DESC) or terms.get(0) (Term 1).
        if (!containsId(input.years, scope.yearId)
                || !containsId(input.terms, scope.termId)) {
            List<PeriodFallback.Row> yearRows =
                    new ArrayList<PeriodFallback.Row>();
            for (NamedRow row : input.years) {
                yearRows.add(new PeriodFallback.Row(row.id,
                        row.name, row.sortOrder, row.isCurrent));
            }
            List<PeriodFallback.Row> termRows =
                    new ArrayList<PeriodFallback.Row>();
            for (NamedRow row : input.terms) {
                termRows.add(new PeriodFallback.Row(row.id,
                        row.name, row.sortOrder, false));
            }
            Set<String> markPeriods = new HashSet<String>();
            for (MarkRow mark : input.marks) {
                if (mark.score != null) {
                    markPeriods.add(PeriodFallback.periodKey(
                            mark.yearId, mark.termId));
                }
            }
            String[] period = PeriodFallback.resolve(yearRows,
                    termRows, input.currentYearId,
                    input.currentTermId, markPeriods, input.today);
            if (!containsId(input.years, scope.yearId)) {
                scope.yearId = period[0];
            }
            if (!containsId(input.terms, scope.termId)) {
                scope.termId = period[1];
            }
        }
        String defaultTermId = null;
        if (containsId(input.terms, input.currentTermId)) {
            defaultTermId = input.currentTermId;
        } else if (!input.terms.isEmpty()) {
            // Latest term by sort order, never Term 1 by default
            // (matches StructuredShellDataGateway).
            NamedRow latest = input.terms.get(0);
            for (NamedRow term : input.terms) {
                if (term.sortOrder >= latest.sortOrder) latest = term;
            }
            defaultTermId = latest.id;
        }
        if (!containsId(input.terms, scope.termId)) {
            scope.termId = defaultTermId;
        }
        if ((scope.gradeId == null
                || !containsId(input.grades, scope.gradeId))
                && !input.grades.isEmpty()) {
            scope.gradeId = input.grades.size() > 1
                    ? input.grades.get(1).id : input.grades.get(0).id;
        }
        if (scope.streamId != null
                && !containsId(input.streams, scope.streamId)) {
            scope.streamId = null;
        }
        // Exams for the resolved period (after year/term defaults,
        // so a null current period still honours the default
        // term's term_assessments).
        ctx.exams = OverviewAnalytics.activeExams(input,
                scope.yearId, scope.termId);
        if ("__unset__".equals(scope.examId)) {
            scope.examId = ctx.exams.isEmpty() ? null
                    : ctx.exams.get(0).id;
        } else if (scope.examId != null) {
            // Stale/deleted/inactive-for-this-term exam (saved
            // settings, term switch): resolve to the first active
            // exam instead of blanking every row while labelling
            // it "Average".
            boolean active = false;
            for (NamedRow exam : ctx.exams) {
                if (scope.examId.equals(exam.id)) active = true;
            }
            if (!active) {
                scope.examId = ctx.exams.isEmpty() ? null
                        : ctx.exams.get(0).id;
            }
        }

        // Custom weighted mode only when at least one finite
        // positive weight names an active exam; otherwise the
        // resolved examId (CAT / Average) behaviour is untouched.
        final Map<String, Double> weights =
                resolveWeights(scope.customWeights, ctx.exams);

        Result out = new Result();
        out.yearId = scope.yearId;
        out.termId = scope.termId;
        out.gradeId = scope.gradeId;
        out.streamId = scope.streamId;
        out.examId = scope.examId;
        out.customMode = weights != null;
        out.customWeights = weights;
        out.periodLine = "Closing "
                + (OverviewAnalytics.blank(input.closingDate)
                        ? "not set" : input.closingDate)
                + " \u00b7 Opening "
                + (OverviewAnalytics.blank(input.openingDate)
                        ? "not set" : input.openingDate)
                + (scope.yearId != null
                        && scope.yearId.equals(input.currentYearId)
                        && scope.termId != null
                        && scope.termId.equals(input.currentTermId)
                        ? " \u00b7 current term" : "");
        out.subjects = ctx.subjects;
        out.exams = ctx.exams;
        out.grades = input.grades;
        out.years = input.years;
        out.terms = input.terms;
        out.streams = new ArrayList<NamedRow>();
        for (NamedRow stream : input.streams) {
            if (scope.gradeId != null
                    && scope.gradeId.equals(stream.gradeId)) {
                out.streams.add(stream);
            }
        }
        out.gradeName = OverviewAnalytics.name(ctx.gradeNames,
                scope.gradeId, "Class");
        out.streamName = scope.streamId == null ? "All streams"
                : OverviewAnalytics.name(ctx.streamNames, scope.streamId,
                        "All streams");
        out.termLabel = OverviewAnalytics.name(
                OverviewAnalytics.names(input.terms), scope.termId, "Term");
        out.yearLabel = OverviewAnalytics.name(
                OverviewAnalytics.names(input.years), scope.yearId, "");
        out.examLabel = weights != null
                ? customLabel(weights, ctx.exams)
                : scope.examId == null ? "Average"
                : OverviewAnalytics.name(
                        OverviewAnalytics.names(input.exams), scope.examId,
                        "Average");
        boolean pointsMode = "points".equals(scope.rankingMode);
        out.rankingLabel = pointsMode ? "Total subject points"
                : "Total marks";

        List<LearnerRow> yearLearners =
                OverviewAnalytics.learnersForYear(input, scope.yearId);
        Set<String> gradeIds = new HashSet<String>();
        List<LearnerRow> learners = new ArrayList<LearnerRow>();
        for (LearnerRow learner : yearLearners) {
            // Inactive/archived/transferred learners are not part
            // of the class analysis (roster, means, positions,
            // downloads), matching mark lists and report cards.
            if (!learner.isActive()) continue;
            if (scope.gradeId != null
                    && scope.gradeId.equals(learner.gradeId)) {
                gradeIds.add(learner.id);
                if (scope.streamId == null
                        || scope.streamId.equals(learner.streamId)) {
                    learners.add(learner);
                }
            }
        }
        List<MarkRow> periodMarks = new ArrayList<MarkRow>();
        for (MarkRow mark : input.marks) {
            if (OverviewAnalytics.matches(mark.yearId, scope.yearId)
                    && OverviewAnalytics.matches(mark.termId, scope.termId)
                    && gradeIds.contains(mark.learnerId)
                    && (mark.gradeId == null
                            || mark.gradeId.equals(scope.gradeId))) {
                periodMarks.add(mark);
            }
        }
        ctx.scoped = learners;
        ctx.periodMarks = periodMarks;
        ctx.scopedMarks = periodMarks;
        List<Board> boards = OverviewAnalytics.buildBoards(input, learners,
                periodMarks, ctx.subjects, ctx.exams, ctx.bands,
                ctx.gradeNames, ctx.streamNames);
        ctx.boards = boards;
        ctx.ranked = OverviewAnalytics.rankedBoards(boards);
        out.learnerCount = learners.size();

        // Ranking rows (rankMeritRows + firstRankByScore).
        out.rows = new ArrayList<LearnerRowOut>();
        for (Board board : boards) {
            LearnerRowOut row = new LearnerRowOut();
            row.board = board;
            row.value = valueOf(board, scope.examId, weights,
                    ctx.subjects);
            row.level = row.value == null ? null
                    : OverviewAnalytics.bandCodeFor(row.value, ctx.bands);
            row.levelPoints = OverviewAnalytics.pointsFor(
                    input, ctx.bands, row.value);
            row.totalMarks = totalMarks(board, scope.examId, weights,
                    ctx.subjects);
            row.totalPoints = totalPoints(input, ctx, board,
                    scope.examId, weights);
            row.rankingScore = pointsMode
                    ? (row.totalPoints == null ? null
                            : (double) row.totalPoints)
                    : row.totalMarks;
            for (NamedRow subject : ctx.subjects) {
                Double score = subjectScore(board, subject,
                        scope.examId, weights);
                row.subjectScores.add(score);
                row.subjectPoints.add(OverviewAnalytics.pointsFor(
                        input, ctx.bands, score));
                row.subjectLevels.add(score == null ? null
                        : OverviewAnalytics.bandCodeFor(score,
                                ctx.bands));
            }
            out.rows.add(row);
        }
        Collections.sort(out.rows, new Comparator<LearnerRowOut>() {
            @Override public int compare(LearnerRowOut a,
                                         LearnerRowOut b) {
                double av = a.rankingScore == null ? -1 : a.rankingScore;
                double bv = b.rankingScore == null ? -1 : b.rankingScore;
                return Double.compare(bv, av);
            }
        });
        int rankPosition = 0; Double previousScore = null;
        for (int i = 0; i < out.rows.size(); i++) {
            LearnerRowOut row = out.rows.get(i);
            if (row.rankingScore == null) { row.position = 0; continue; }
            if (previousScore == null
                    || !tied(row.rankingScore, previousScore)) {
                rankPosition = i + 1; previousScore = row.rankingScore;
            }
            row.position = rankPosition;
        }
        List<Double> rankingScores = new ArrayList<Double>();
        for (LearnerRowOut row : out.rows) {
            rankingScores.add(row.rankingScore);
        }
        out.rankingMean = OverviewAnalytics.meanOfValues(rankingScores);

        // Term tiles (termBook): mean per term in the selected year.
        out.termTiles = new ArrayList<Row>();
        List<String> trendParts = new ArrayList<String>();
        for (NamedRow term : input.terms) {
            List<MarkRow> termMarks = new ArrayList<MarkRow>();
            for (MarkRow mark : input.marks) {
                if (OverviewAnalytics.matches(mark.yearId, scope.yearId)
                        && term.id != null && term.id.equals(mark.termId)
                        && gradeIds.contains(mark.learnerId)
                        && (mark.gradeId == null
                                || mark.gradeId.equals(scope.gradeId))) {
                    termMarks.add(mark);
                }
            }
            List<Board> termBoards = OverviewAnalytics.buildBoards(
                    input, learners, termMarks, ctx.subjects, ctx.exams,
                    ctx.bands, ctx.gradeNames, ctx.streamNames);
            Double mean = OverviewAnalytics.meanOfBoards(termBoards);
            out.termTiles.add(new Row(term.name,
                    OverviewAnalytics.fmt(mean), null,
                    term.id != null && term.id.equals(scope.termId)
                            ? "selected" : ""));
            trendParts.add(term.name + ": " + OverviewAnalytics.fmt(mean));
        }
        StringBuilder trend = new StringBuilder();
        for (String part : trendParts) {
            if (trend.length() > 0) trend.append(" \u00b7 ");
            trend.append(part);
        }
        out.trend = trend.toString();

        // Stream comparison (all streams of the grade).
        out.streamSummary = new ArrayList<StreamRow>();
        out.streamMeans = new ArrayList<ParityAnalytics.GroupMean>();
        for (NamedRow stream : out.streams) {
            List<LearnerRow> streamLearners = new ArrayList<LearnerRow>();
            Set<String> streamIds = new HashSet<String>();
            for (LearnerRow learner : yearLearners) {
                if (!learner.isActive()) continue;
                if (scope.gradeId != null
                        && scope.gradeId.equals(learner.gradeId)
                        && stream.id != null
                        && stream.id.equals(learner.streamId)) {
                    streamLearners.add(learner);
                    streamIds.add(learner.id);
                }
            }
            List<MarkRow> streamMarks = new ArrayList<MarkRow>();
            for (MarkRow mark : periodMarks) {
                if (streamIds.contains(mark.learnerId)) {
                    streamMarks.add(mark);
                }
            }
            List<Board> streamBoards = OverviewAnalytics.buildBoards(
                    input, streamLearners, streamMarks, ctx.subjects,
                    ctx.exams, ctx.bands, ctx.gradeNames, ctx.streamNames);
            List<Double> values = new ArrayList<Double>();
            Board leader = null;
            Double leaderValue = null;
            for (Board board : streamBoards) {
                Double value = valueOf(board, scope.examId, weights,
                        ctx.subjects);
                values.add(value);
                if (value != null && (leaderValue == null
                        || value > leaderValue)) {
                    leaderValue = value;
                    leader = board;
                }
            }
            StreamRow row = new StreamRow();
            row.name = stream.name;
            row.mean = OverviewAnalytics.meanOfValues(values);
            row.learnerCount = streamBoards.size();
            row.topLearner = leader == null ? "\u2014"
                    : leader.learner.name;
            out.streamSummary.add(row);
            ParityAnalytics.GroupMean mean =
                    new ParityAnalytics.GroupMean(stream.id, stream.name);
            mean.mean = row.mean;
            mean.recorded = row.learnerCount;
            out.streamMeans.add(mean);
        }

        // Subject means chart (mode-aware, 1dp like the portal chart).
        out.subjectMeans = new ArrayList<ParityAnalytics.GroupMean>();
        for (NamedRow subject : ctx.subjects) {
            List<Double> values = new ArrayList<Double>();
            for (Board board : boards) {
                values.add(subjectScore(board, subject, scope.examId,
                        weights));
            }
            Double mean = OverviewAnalytics.meanOfValues(values);
            ParityAnalytics.GroupMean row =
                    new ParityAnalytics.GroupMean(subject.id,
                            subject.shortLabel());
            row.mean = mean == null ? null
                    : Math.round(mean * 10) / 10.0;
            for (Double value : values) if (value != null) row.recorded++;
            out.subjectMeans.add(row);
        }

        // Subject positions: same recorded scores as the ranking
        // rows, so CAT/Average and marks/points selectors move
        // them together with learner positions.
        out.subjectPositions = new ArrayList<SubjectPosition>();
        for (int s = 0; s < ctx.subjects.size(); s++) {
            List<Double> marks = new ArrayList<Double>();
            List<Double> points = new ArrayList<Double>();
            for (LearnerRowOut row : out.rows) {
                marks.add(row.subjectScores.get(s));
                Integer point = row.subjectPoints.get(s);
                points.add(point == null ? null
                        : (double) point.intValue());
            }
            SubjectPosition subject = new SubjectPosition();
            subject.name = ctx.subjects.get(s).name;
            subject.meanMarks = OverviewAnalytics.meanOfValues(marks);
            subject.meanPoints =
                    OverviewAnalytics.meanOfValues(points);
            subject.level = OverviewAnalytics.bandCodeFor(
                    subject.meanMarks, ctx.bands);
            out.subjectPositions.add(subject);
        }
        Collections.sort(out.subjectPositions,
                new Comparator<SubjectPosition>() {
                    @Override public int compare(SubjectPosition a,
                                                 SubjectPosition b) {
                        Double av = pointsMode ? a.meanPoints
                                : a.meanMarks;
                        Double bv = pointsMode ? b.meanPoints
                                : b.meanMarks;
                        if (av == null || bv == null) {
                            if (av == bv) {
                                return String.valueOf(a.name)
                                        .compareTo(String.valueOf(
                                                b.name));
                            }
                            return av == null ? 1 : -1;
                        }
                        int byMean = Double.compare(bv, av);
                        return byMean != 0 ? byMean
                                : String.valueOf(a.name).compareTo(
                                        String.valueOf(b.name));
                    }
                });
        Double previousMean = null;
        int previousPosition = 0;
        for (int i = 0; i < out.subjectPositions.size(); i++) {
            SubjectPosition subject = out.subjectPositions.get(i);
            Double mean = pointsMode ? subject.meanPoints
                    : subject.meanMarks;
            if (mean == null) {
                subject.position = 0;
                continue;
            }
            if (previousMean == null || !tied(mean, previousMean)) {
                previousMean = mean;
                previousPosition = i + 1;
            }
            subject.position = previousPosition;
        }

        // KPI Info tiles.
        LearnerRowOut topRow = null;
        for (LearnerRowOut row : out.rows) {
            if (row.value != null) { topRow = row; break; }
        }
        StreamRow bestStream = null;
        for (StreamRow row : out.streamSummary) {
            if (bestStream == null
                    || (row.mean == null ? 0 : row.mean)
                            > (bestStream.mean == null ? 0
                                    : bestStream.mean)) {
                bestStream = row;
            }
        }
        Double girls = genderMean(boards, scope, "FEMALE", weights,
                ctx.subjects);
        Double boys = genderMean(boards, scope, "MALE", weights,
                ctx.subjects);
        out.kpiTiles = new ArrayList<Tile>();
        out.kpiTiles.add(OverviewAnalytics.tile(
                out.rankingLabel + " mean",
                fmtDigits(out.rankingMean, pointsMode ? 0 : 2), ""));
        out.kpiTiles.add(OverviewAnalytics.tile("Top learner",
                topRow == null ? "\u2014" : topRow.board.learner.name,
                topRow == null ? "No recorded marks"
                        : out.rankingLabel + ": "
                                + fmtDigits(topRow.rankingScore,
                                        pointsMode ? 0 : 2)));
        out.kpiTiles.add(OverviewAnalytics.tile("Top stream",
                bestStream == null ? "\u2014" : bestStream.name,
                bestStream == null ? ""
                        : OverviewAnalytics.fmt(bestStream.mean)));
        out.kpiTiles.add(OverviewAnalytics.tile("Girls / boys",
                OverviewAnalytics.fmt(girls) + " / "
                        + OverviewAnalytics.fmt(boys), ""));

        advanced(ctx, out, scope, boards, girls, boys, weights);
        return out;
    }

    /**
     * Valid custom weights for the active exams, in exam order,
     * or null when custom mode does not apply (no weights, or
     * every weight zero/negative/NaN/infinite or naming an exam
     * that is not active in this period).
     */
    private static Map<String, Double> resolveWeights(
            Map<String, Double> requested, List<NamedRow> exams) {
        if (requested == null || requested.isEmpty()) return null;
        Map<String, Double> resolved =
                new LinkedHashMap<String, Double>();
        for (NamedRow exam : exams) {
            Double weight = exam.id == null ? null
                    : requested.get(exam.id);
            if (weight != null && !weight.isNaN()
                    && !weight.isInfinite() && weight > 0) {
                resolved.put(exam.id, weight);
            }
        }
        return resolved.isEmpty() ? null : resolved;
    }

    /** "Custom (CAT 1 40% · CAT 2 60%)", percents normalised. */
    private static String customLabel(Map<String, Double> weights,
                                      List<NamedRow> exams) {
        double total = 0;
        for (Double weight : weights.values()) total += weight;
        StringBuilder label = new StringBuilder("Custom (");
        boolean first = true;
        for (NamedRow exam : exams) {
            Double weight = weights.get(exam.id);
            if (weight == null) continue;
            if (!first) label.append(" \u00b7 ");
            first = false;
            label.append(exam.name).append(' ')
                    .append(fmtPercent(100.0 * weight / total))
                    .append('%');
        }
        return label.append(')').toString();
    }

    private static String fmtPercent(double percent) {
        if (Math.abs(percent - Math.rint(percent)) < 0.05) {
            return Long.toString(Math.round(percent));
        }
        String text = String.format(Locale.US, "%.1f", percent);
        return text.endsWith(".0")
                ? text.substring(0, text.length() - 2) : text;
    }

    /**
     * One subject score in the selected mode. Custom mode is the
     * weighted mean over recorded exams only: missing exams are
     * excluded and the remaining weights renormalised (a recorded
     * zero counts with its full weight); no recorded weighted
     * exam means no score, never zero.
     */
    private static Double subjectScore(Board board, NamedRow subject,
            String examId, Map<String, Double> weights) {
        if (weights == null) {
            return examId == null
                    ? board.subjectAvgs.get(subject.id)
                    : board.byExam.get(subject.id).get(examId);
        }
        Map<String, Double> byExam = board.byExam.get(subject.id);
        if (byExam == null) return null;
        double weighted = 0;
        double recordedWeight = 0;
        for (Map.Entry<String, Double> entry : weights.entrySet()) {
            Double score = byExam.get(entry.getKey());
            if (score != null) {
                weighted += entry.getValue() * score;
                recordedWeight += entry.getValue();
            }
        }
        return recordedWeight == 0 ? null
                : weighted / recordedWeight;
    }

    /** Learner value: mean of the subject scores in this mode. */
    private static Double valueOf(Board board, String examId,
            Map<String, Double> weights, List<NamedRow> subjects) {
        if (weights == null) {
            return examId == null ? board.avgMean
                    : board.examMeans.get(examId);
        }
        List<Double> values = new ArrayList<Double>();
        for (NamedRow subject : subjects) {
            values.add(subjectScore(board, subject, examId, weights));
        }
        return OverviewAnalytics.meanOfValues(values);
    }

    private static Double totalMarks(Board board, String examId,
            Map<String, Double> weights, List<NamedRow> subjects) {
        if (weights != null) {
            double total = 0;
            boolean any = false;
            for (NamedRow subject : subjects) {
                Double score = subjectScore(board, subject, examId,
                        weights);
                if (score != null) {
                    total += score;
                    any = true;
                }
            }
            return any ? total : null;
        }
        if (examId == null) return board.avgTotal;
        double total = 0;
        boolean any = false;
        for (Map<String, Double> byExam : board.byExam.values()) {
            Double score = byExam.get(examId);
            if (score != null) {
                total += score;
                any = true;
            }
        }
        // No recorded mark in this CAT = no total (position "—",
        // excluded from the ranking mean), never a ranked zero.
        // A learner whose recorded CAT marks really sum to 0 keeps
        // total 0 and ranks. (The website buildBoards totals map
        // yields 0 here; the verified missing-never-zero rule wins.)
        return any ? total : null;
    }

    private static Integer totalPoints(Input input, Ctx ctx, Board board,
            String examId, Map<String, Double> weights) {
        int total = 0;
        boolean any = false;
        for (NamedRow subject : ctx.subjects) {
            Double score = subjectScore(board, subject, examId,
                    weights);
            Integer points = OverviewAnalytics.pointsFor(input, ctx.bands,
                    score);
            if (points != null) {
                total += points;
                any = true;
            }
        }
        return any ? total : null;
    }

    private static Double genderMean(List<Board> boards, Scope scope,
            String gender, Map<String, Double> weights,
            List<NamedRow> subjects) {
        List<Double> values = new ArrayList<Double>();
        for (Board board : boards) {
            if (gender.equals(board.learner.gender)) {
                values.add(valueOf(board, scope.examId, weights,
                        subjects));
            }
        }
        return OverviewAnalytics.meanOfValues(values);
    }

    public static String fmtDigits(Double value, int digits) {
        if (value == null || value.isNaN()) return "\u2014";
        return String.format(Locale.US, "%." + digits + "f", value);
    }

    /**
     * Learner value for the advanced insights: the custom
     * weighted value in custom mode, otherwise the existing
     * whole-term average (CAT selection never changed these
     * tiles, and still does not).
     */
    private static Double analysisValue(Ctx ctx, Board board,
            Scope scope, Map<String, Double> weights) {
        return weights == null ? board.avgMean
                : valueOf(board, scope.examId, weights, ctx.subjects);
    }

    private static void advanced(Ctx ctx, Result out, Scope scope,
            List<Board> boards, Double girls, Double boys,
            final Map<String, Double> weights) {
        int possible = boards.size() * ctx.subjects.size()
                * ctx.exams.size();
        int entered = 0;
        for (Board board : boards) entered += board.recordedCells;
        int coverage = possible == 0 ? 0
                : Math.round(100f * entered / possible);
        int atRisk = 0;
        int unscored = 0;
        int high = 0;
        List<Double> scores = new ArrayList<Double>();
        for (Board board : boards) {
            Double value = analysisValue(ctx, board, scope, weights);
            if (value == null) {
                unscored++;
            } else {
                scores.add(value);
                if (value < 50) atRisk++;
                if (value >= 80) high++;
            }
        }
        ParityAnalytics.GroupMean strongest = null;
        ParityAnalytics.GroupMean priority = null;
        for (ParityAnalytics.GroupMean mean : out.subjectMeans) {
            if (strongest == null
                    || (mean.mean == null ? 0 : mean.mean)
                            > (strongest.mean == null ? 0
                                    : strongest.mean)) {
                strongest = mean;
            }
            if (mean.mean != null && mean.mean > 0
                    && (priority == null
                            || mean.mean < priority.mean)) {
                priority = mean;
            }
        }
        double spread = 0;
        if (!scores.isEmpty()) {
            double max = scores.get(0);
            double min = scores.get(0);
            for (Double score : scores) {
                max = Math.max(max, score);
                min = Math.min(min, score);
            }
            spread = max - min;
        }
        double streamGap = 0;
        if (out.streamSummary.size() > 1) {
            double max = 0;
            double min = Double.MAX_VALUE;
            for (StreamRow row : out.streamSummary) {
                double mean = row.mean == null ? 0 : row.mean;
                max = Math.max(max, mean);
                min = Math.min(min, mean);
            }
            streamGap = max - min;
        }
        List<Double> examMeans = new ArrayList<Double>();
        List<String> examNames = new ArrayList<String>();
        for (NamedRow exam : ctx.exams) {
            List<Double> values = new ArrayList<Double>();
            for (Board board : boards) {
                values.add(board.examMeans.get(exam.id));
            }
            examMeans.add(OverviewAnalytics.meanOfValues(values));
            examNames.add(exam.name);
        }
        Double catDelta = examMeans.size() > 1
                && examMeans.get(0) != null && examMeans.get(1) != null
                ? examMeans.get(1) - examMeans.get(0) : null;
        Double classMean = weights == null
                ? OverviewAnalytics.meanOfBoards(boards)
                : OverviewAnalytics.meanOfValues(scores);
        Board top = ctx.ranked.isEmpty() ? null : ctx.ranked.get(0);
        if (weights != null) {
            top = null;
            Double topValue = null;
            for (Board board : boards) {
                Double value = analysisValue(ctx, board, scope,
                        weights);
                if (value != null && (topValue == null
                        || value > topValue)) {
                    topValue = value;
                    top = board;
                }
            }
        }
        int passCount = 0;
        for (Double score : scores) if (score >= 50) passCount++;
        Integer passRate = scores.isEmpty() ? null
                : Math.round(100f * passCount / scores.size());
        int subjectCoverage = 0;
        if (!ctx.subjects.isEmpty() && !boards.isEmpty()) {
            int recordedSubjects = 0;
            for (Board board : boards) {
                if (weights == null) {
                    recordedSubjects += OverviewSections
                            .subjectAvgCount(ctx, board);
                } else {
                    for (NamedRow subject : ctx.subjects) {
                        if (subjectScore(board, subject, scope.examId,
                                weights) != null) {
                            recordedSubjects++;
                        }
                    }
                }
            }
            subjectCoverage = Math.round(100f * recordedSubjects
                    / (ctx.subjects.size() * boards.size()));
        }
        double subjectSpread = 0;
        List<Double> subjectMeanValues = new ArrayList<Double>();
        for (ParityAnalytics.GroupMean mean : out.subjectMeans) {
            if (mean.mean != null && mean.mean > 0) {
                subjectMeanValues.add(mean.mean);
            }
        }
        if (subjectMeanValues.size() > 1) {
            double max = subjectMeanValues.get(0);
            double min = subjectMeanValues.get(0);
            for (Double mean : subjectMeanValues) {
                max = Math.max(max, mean);
                min = Math.min(min, mean);
            }
            subjectSpread = max - min;
        }
        int belowClassMean = 0;
        if (classMean != null) {
            for (Double score : scores) {
                if (score < classMean) belowClassMean++;
            }
        }
        String bestExamName = null;
        Double bestExamMean = null;
        for (int i = 0; i < examMeans.size(); i++) {
            if (examMeans.get(i) != null && (bestExamMean == null
                    || examMeans.get(i) > bestExamMean)) {
                bestExamMean = examMeans.get(i);
                bestExamName = examNames.get(i);
            }
        }

        List<Tile> insights = new ArrayList<Tile>();
        insights.add(OverviewAnalytics.tile("Marks coverage",
                coverage + "%", entered + " of " + possible
                        + " expected score cells entered"));
        insights.add(OverviewAnalytics.tile("Learners at risk",
                Integer.toString(atRisk),
                "Mean below 50; review support needs"));
        insights.add(OverviewAnalytics.tile("High achievers",
                Integer.toString(high), "Mean of 80 or above"));
        insights.add(OverviewAnalytics.tile("No recorded marks",
                Integer.toString(unscored),
                "No scored subjects in this period"));
        insights.add(OverviewAnalytics.tile("Strongest subject",
                strongest == null ? "\u2014" : strongest.label,
                strongest == null ? "No scores yet"
                        : "Mean " + OverviewAnalytics.fmt(strongest.mean)));
        insights.add(OverviewAnalytics.tile("Priority subject",
                priority == null ? "\u2014" : priority.label,
                priority == null ? "No scores yet"
                        : "Mean " + OverviewAnalytics.fmt(priority.mean)
                                + "; consider intervention"));
        insights.add(OverviewAnalytics.tile("Score spread",
                OverviewAnalytics.fmt(spread),
                "Difference between highest and lowest learner mean"));
        insights.add(OverviewAnalytics.tile("Stream performance gap",
                OverviewAnalytics.fmt(streamGap),
                "Difference between highest and lowest stream means"));
        insights.add(OverviewAnalytics.tile("CAT improvement",
                catDelta == null ? "\u2014"
                        : (catDelta > 0 ? "+" : "")
                                + OverviewAnalytics.fmt(catDelta),
                examNames.size() > 1
                        ? examNames.get(0) + " compared with "
                                + examNames.get(1)
                        : "Add another CAT to compare"));
        insights.add(OverviewAnalytics.tile("Female / male mean",
                OverviewAnalytics.fmt(girls) + " / "
                        + OverviewAnalytics.fmt(boys),
                girls != null && boys != null
                        ? "Difference "
                                + OverviewAnalytics.fmt(girls - boys)
                        : "Not enough gender-separated scores"));
        insights.add(OverviewAnalytics.tile("Class average",
                OverviewAnalytics.fmt(classMean),
                boards.size() + " learners in the selected grade/stream"));
        insights.add(OverviewAnalytics.tile("Top learner",
                top == null ? "\u2014" : top.learner.name,
                top == null ? "No recorded marks"
                        : "Mean " + OverviewAnalytics.fmt(
                                valueOf(top, scope.examId, weights,
                                        ctx.subjects))));
        insights.add(OverviewAnalytics.tile("Median learner score",
                OverviewAnalytics.fmt(OverviewSections.median(scores)),
                "Middle score after ordering learner averages"));
        insights.add(OverviewAnalytics.tile("Pass rate",
                passRate == null ? "\u2014" : passRate + "%",
                passCount + " of " + scores.size()
                        + " scored learners at 50 or above"));
        insights.add(OverviewAnalytics.tile("Subject mark coverage",
                subjectCoverage + "%",
                "Learner-subject averages recorded in the selected class"));
        insights.add(OverviewAnalytics.tile("Subject mean spread",
                OverviewAnalytics.fmt(subjectSpread),
                "Difference between strongest and weakest subject means"));
        insights.add(OverviewAnalytics.tile("Below class mean",
                Integer.toString(belowClassMean),
                "Learners whose average is below the class mean"));
        insights.add(OverviewAnalytics.tile("Strongest assessment",
                bestExamName == null ? "\u2014" : bestExamName,
                bestExamMean == null ? "No assessment means available"
                        : "Mean " + OverviewAnalytics.fmt(bestExamMean)));
        out.advancedInsights = insights;

        out.topSupport = new Section("Top and support learners");
        List<Board> rankedByValue = new ArrayList<Board>();
        for (Board board : boards) {
            if (valueOf(board, scope.examId, weights,
                    ctx.subjects) != null) {
                rankedByValue.add(board);
            }
        }
        Collections.sort(rankedByValue, new Comparator<Board>() {
            @Override public int compare(Board a, Board b) {
                return Double.compare(
                        valueOf(b, scope.examId, weights,
                                ctx.subjects),
                        valueOf(a, scope.examId, weights,
                                ctx.subjects));
            }
        });
        StringBuilder top5 = new StringBuilder();
        int topPosition = 0;
        Double previousValue = null;
        for (int i = 0; i < rankedByValue.size() && i < 5; i++) {
            Board board = rankedByValue.get(i);
            Double value = valueOf(board, scope.examId, weights,
                    ctx.subjects);
            if (previousValue == null || !tied(value, previousValue)) {
                topPosition = i + 1;
                previousValue = value;
            }
            if (top5.length() > 0) top5.append("\n");
            // Custom positions follow the weighted value; CAT /
            // Average keep the board position as before.
            top5.append(weights == null ? board.position
                            : topPosition)
                    .append(". ")
                    .append(board.learner.name).append(" \u2014 ")
                    .append(OverviewAnalytics.fmt(value));
        }
        StringBuilder bottom5 = new StringBuilder();
        for (int i = rankedByValue.size() - 1, shown = 0;
                i >= 0 && shown < 5; i--, shown++) {
            Board board = rankedByValue.get(i);
            if (bottom5.length() > 0) bottom5.append("\n");
            bottom5.append(board.learner.name).append(" \u2014 ")
                    .append(OverviewAnalytics.fmt(
                            valueOf(board, scope.examId, weights,
                                    ctx.subjects)));
        }
        out.topSupport.rows.add(new Row("Top 5", top5.toString()));
        out.topSupport.rows.add(new Row("Bottom 5", bottom5.toString()));

        out.subjectCoverage = new Section("Subject coverage");
        for (NamedRow subject : ctx.subjects) {
            int scored = 0;
            for (Board board : boards) {
                Double score = weights == null
                        ? board.subjectAvgs.get(subject.id)
                        : subjectScore(board, subject, scope.examId,
                                weights);
                if (score != null) scored++;
            }
            int pct = boards.isEmpty() ? 0
                    : Math.round(100f * scored / boards.size());
            out.subjectCoverage.rows.add(new Row(subject.name,
                    pct + "%", (double) pct, null));
        }

        out.awards = new Section("Class awards and subject leaders");
        out.awards.rows.add(new Row("Best boy North:",
                names(bestRows(ctx, boards, scope, weights,
                        "MALE", "north"))));
        out.awards.rows.add(new Row("Best boy South:",
                names(bestRows(ctx, boards, scope, weights,
                        "MALE", "south"))));
        out.awards.rows.add(new Row("Best boy overall:",
                names(bestRows(ctx, boards, scope, weights,
                        "MALE", null))));
        out.awards.rows.add(new Row("Best girl North:",
                names(bestRows(ctx, boards, scope, weights,
                        "FEMALE", "north"))));
        out.awards.rows.add(new Row("Best girl South:",
                names(bestRows(ctx, boards, scope, weights,
                        "FEMALE", "south"))));
        out.awards.rows.add(new Row("Best girl overall:",
                names(bestRows(ctx, boards, scope, weights,
                        "FEMALE", null))));
        out.awards.rows.add(new Row("Best student overall:",
                names(bestRows(ctx, boards, scope, weights,
                        null, null))));
        for (NamedRow subject : ctx.subjects) {
            Double best = null;
            for (Board board : boards) {
                Double score = weights == null
                        ? board.subjectAvgs.get(subject.id)
                        : subjectScore(board, subject, scope.examId,
                                weights);
                if (score != null && (best == null || score > best)) {
                    best = score;
                }
            }
            List<String> names = new ArrayList<String>();
            if (best != null) {
                for (Board board : boards) {
                    Double score = weights == null
                            ? board.subjectAvgs.get(subject.id)
                            : subjectScore(board, subject,
                                    scope.examId, weights);
                    if (score != null && tied(score, best)) {
                        names.add(board.learner.name);
                    }
                }
            }
            out.awards.rows.add(new Row("Best in " + subject.name + ":",
                    (names.isEmpty() ? "\u2014"
                            : OverviewAnalytics.joinComma(names))
                            + (best == null ? ""
                                    : " (" + OverviewAnalytics.fmt(best)
                                            + ")")));
        }

        out.scoreDistribution = new Section("Score distribution");
        String[] labels = {"Below 40", "40\u201359", "60\u201379", "80+"};
        double[][] ranges = {{0, 40}, {40, 60}, {60, 80}, {80, 101}};
        for (int i = 0; i < labels.length; i++) {
            int count = 0;
            for (Board board : boards) {
                Double value = analysisValue(ctx, board, scope,
                        weights);
                if (value != null
                        && value >= ranges[i][0]
                        && value < ranges[i][1]) count++;
            }
            out.scoreDistribution.rows.add(new Row(labels[i],
                    Integer.toString(count),
                    boards.isEmpty() ? 0.0
                            : 100.0 * count / boards.size(), null));
        }

        List<String> review = new ArrayList<String>();
        for (Board board : boards) {
            Double value = analysisValue(ctx, board, scope, weights);
            if (value != null && value < 50
                    && review.size() < 8) {
                review.add(board.learner.name + " ("
                        + OverviewAnalytics.fmt(value) + ")");
            }
        }
        StringBuilder reviewText = new StringBuilder();
        for (String item : review) {
            if (reviewText.length() > 0) reviewText.append(" \u00b7 ");
            reviewText.append(item);
        }
        out.learnersNeedingReview = review.isEmpty()
                ? "No learners currently fall below the intervention "
                        + "threshold."
                : reviewText.toString();
    }

    private static List<Board> bestRows(Ctx ctx, List<Board> boards,
            Scope scope, Map<String, Double> weights, String gender,
            String streamWord) {
        Double best = null;
        List<Board> filtered = new ArrayList<Board>();
        for (Board board : boards) {
            if (gender != null
                    && !gender.equals(board.learner.gender)) continue;
            if (streamWord != null) {
                String stream = board.streamName == null ? ""
                        : board.streamName.toLowerCase(Locale.US);
                if (!stream.contains(streamWord)) continue;
            }
            Double value = valueOf(board, scope.examId, weights,
                    ctx.subjects);
            if (value == null) continue;
            filtered.add(board);
            if (best == null || value > best) best = value;
        }
        List<Board> out = new ArrayList<Board>();
        if (best == null) return out;
        for (Board board : filtered) {
            if (Double.compare(valueOf(board, scope.examId, weights,
                    ctx.subjects), best) == 0) {
                out.add(board);
            }
        }
        return out;
    }

    private static String names(List<Board> boards) {
        List<String> names = new ArrayList<String>();
        for (Board board : boards) names.add(board.learner.name);
        return names.isEmpty() ? "\u2014"
                : OverviewAnalytics.joinComma(names);
    }

    /**
     * Subject-position lines for the Preview tab and the PDF/XLSX
     * analytics footer (one definition, so preview = download):
     * "1. Mathematics — mean marks 72.50 · mean points 6.25 · ME1",
     * unscored subjects "—. English — no marks".
     */
    public static List<String> subjectPositionLines(Result result) {
        List<String> lines = new ArrayList<String>();
        if (result == null || result.subjectPositions == null) {
            return lines;
        }
        lines.add("Subject positions (ranked by "
                + ("Total subject points".equals(result.rankingLabel)
                        ? "mean subject points" : "mean marks")
                + "):");
        for (SubjectPosition subject : result.subjectPositions) {
            if (subject.position == 0) {
                lines.add("\u2014. " + subject.name + " \u2014 no marks");
            } else {
                lines.add(subject.position + ". " + subject.name
                        + " \u2014 mean marks "
                        + OverviewAnalytics.fmt(subject.meanMarks)
                        + " \u00b7 mean points "
                        + OverviewAnalytics.fmt(subject.meanPoints)
                        + (subject.level == null ? ""
                                : " \u00b7 " + subject.level));
            }
        }
        return lines;
    }

    /** Portal Merit list · CSV export, from Room rows. */
    public static String meritCsv(Result result) {
        StringBuilder csv = new StringBuilder();
        csv.append("Position,Roll,Admission Number,Name,Gender,Stream");
        for (NamedRow subject : result.subjects) {
            csv.append(',').append(OverviewAnalytics.csvCell(
                    subject.shortLabel()));
        }
        csv.append(",Mean,Total Points,Total Marks,Level\n");
        for (LearnerRowOut row : result.rows) {
            Board board = row.board;
            csv.append(row.position == 0 ? "" : row.position).append(',')
                    .append(OverviewAnalytics.csvCell(
                            board.learner.roll)).append(',')
                    .append(OverviewAnalytics.csvCell(
                            board.learner.admissionNumber)).append(',')
                    .append(OverviewAnalytics.csvCell(
                            board.learner.name)).append(',')
                    .append(OverviewAnalytics.csvCell(
                            board.learner.gender)).append(',')
                    .append(OverviewAnalytics.csvCell(
                            board.streamName));
            for (Double score : row.subjectScores) {
                csv.append(',').append(score == null ? ""
                        : String.format(Locale.US, "%.2f", score));
            }
            csv.append(',').append(row.value == null ? ""
                            : String.format(Locale.US, "%.2f", row.value))
                    .append(',').append(row.totalPoints == null ? ""
                            : row.totalPoints)
                    .append(',').append(row.totalMarks == null ? ""
                            : String.format(Locale.US, "%.2f",
                                    row.totalMarks))
                    .append(',').append(OverviewAnalytics.csvCell(
                            row.level))
                    .append('\n');
        }
        return csv.toString();
    }
}
