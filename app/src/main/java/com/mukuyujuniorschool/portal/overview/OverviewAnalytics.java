package com.mukuyujuniorschool.portal.overview;

import com.mukuyujuniorschool.portal.marks.MarksCalculator;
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
 * Pure Overview calculations mirroring the online portal
 * (dashboard-view.tsx + school-intelligence-center.tsx + model.ts
 * buildBoards/learnersForYear), from rows the repository read out of
 * the local Room replica. No Android or Room types here.
 *
 * <p>Portal semantics, verbatim: a learner's avgMean is the mean of
 * subject averages (subject average = mean across the active exams,
 * missing marks excluded, never zero); the school mean is the mean of
 * learner avgMeans; Top class / Top stream are the best grade/stream
 * means inside the selected grade/stream scope; fmt() is two
 * decimals. Learners follow learnersForYear: the active year uses the
 * live class, past years use the grade/stream stamped on that year's
 * marks (Room has no placements entity yet, so explicit placements
 * cannot be honoured offline — see AUDIT.md). Status is not filtered
 * in the Overview scope, exactly as online; Interventions apply their
 * own grade scope + active-only toggle.
 */
public final class OverviewAnalytics {
    private OverviewAnalytics() { }

    // ------------------------------------------------------------------
    // Inputs (plain rows mapped from Room entities by the repository)
    // ------------------------------------------------------------------

    public static final class Scope {
        public String yearId;
        public String termId;
        /** Null = All grades (portal gradeFilter "all"). */
        public String gradeId;
        /** Null = All streams. */
        public String streamId;
        /** Interventions grade scope; null = all grades. */
        public String interventionGradeId;
        public boolean interventionActiveOnly = true;
        /** Portal isAdmin(me.role): gates the mark-entry teacher line. */
        public boolean isAdmin;
        /** Signed-in staff id for the teacher workspace card. */
        public String myStaffId;
    }

    public static final class LearnerRow {
        public String id;
        public String name;
        public String admissionNumber;
        public String gender;
        public String dateOfBirth;
        public String gradeId;
        public String streamId;
        public String status;
        public String cohortYear;
        public String roll;
        public boolean hasParentLink;

        public boolean isActive() {
            return status == null || status.trim().isEmpty()
                    || "active".equalsIgnoreCase(status.trim());
        }

        LearnerRow copy() {
            LearnerRow row = new LearnerRow();
            row.id = id; row.name = name;
            row.admissionNumber = admissionNumber; row.gender = gender;
            row.dateOfBirth = dateOfBirth; row.gradeId = gradeId;
            row.streamId = streamId; row.status = status;
            row.cohortYear = cohortYear; row.roll = roll;
            row.hasParentLink = hasParentLink;
            return row;
        }
    }

    public static final class MarkRow {
        public String learnerId;
        public String subjectId;
        public String examId;
        public String yearId;
        public String termId;
        /** Grade/stream stamped when the mark was recorded. */
        public String gradeId;
        public String streamId;
        /** Null = missing, excluded from every mean. */
        public Double score;
    }

    public static final class AttendanceRow {
        public String learnerId;
        public String status;
        public String date;
    }

    public static final class NamedRow {
        public String id;
        public String name;
        public boolean active = true;
        public int sortOrder;
        /** Streams only: owning grade. */
        public String gradeId;
        /** Streams only. */
        public String classTeacherLabel;
        /** Grades only: portal level (KPI hint prefix). */
        public Integer level;
        /** Subjects only: portal shortName (Room code, else name). */
        public String shortName;
        /** Years only. */
        public boolean isCurrent;

        public NamedRow(String id, String name) {
            this.id = id;
            this.name = name;
        }

        public String shortLabel() {
            return shortName == null || shortName.trim().isEmpty()
                    ? name : shortName;
        }
    }

    public static final class StaffRow {
        public String id;
        public String name;
        public String role;
        public boolean active;
        public boolean deputy;
    }

    public static final class AssignmentRow {
        public String staffId;
        public String gradeId;
        public String streamId;
        public String subjectId;
        public String kind;
    }

    public static final class HomeworkRow {
        public String id;
        public String title;
        public String subjectId;
        public String gradeId;
        public String streamId;
        public String yearId;
        public String termId;
        public String dueDate;
        public Map<String, Integer> progressByStatus =
                new LinkedHashMap<String, Integer>();
    }

    public static final class TextbookRow {
        public String learnerId;
        public String title;
        public String dueDate;
    }

    public static final class TermAssessmentRow {
        public String yearId;
        public String termId;
        public String examId;
        public boolean active;
    }

    public static final class PlacementRow {
        public String learnerId;
        public String yearId;
        public String gradeId;
        public String streamId;
    }

    public static final class Input {
        public List<TermAssessmentRow> termAssessments =
                new ArrayList<TermAssessmentRow>();
        public List<PlacementRow> placements =
                new ArrayList<PlacementRow>();
        public List<LearnerRow> learners = new ArrayList<LearnerRow>();
        public List<MarkRow> marks = new ArrayList<MarkRow>();
        public List<AttendanceRow> attendance = new ArrayList<AttendanceRow>();
        public List<NamedRow> grades = new ArrayList<NamedRow>();
        public List<NamedRow> streams = new ArrayList<NamedRow>();
        public List<NamedRow> subjects = new ArrayList<NamedRow>();
        public List<NamedRow> exams = new ArrayList<NamedRow>();
        public List<NamedRow> years = new ArrayList<NamedRow>();
        public List<NamedRow> terms = new ArrayList<NamedRow>();
        public List<MarksCalculator.Band> bands = MarksCalculator.SEEDED_BANDS;
        /** Band code -> points (Room grading_bands.points). */
        public Map<String, Integer> bandPoints =
                new LinkedHashMap<String, Integer>();
        public List<StaffRow> staff = new ArrayList<StaffRow>();
        public List<AssignmentRow> assignments = new ArrayList<AssignmentRow>();
        public List<HomeworkRow> homework = new ArrayList<HomeworkRow>();
        public List<TextbookRow> textbooks = new ArrayList<TextbookRow>();
        public int guardianCount;
        public int unreadNotifications;
        public int unreadNewsletters;
        public Map<String, Integer> meetingStatusCounts =
                new LinkedHashMap<String, Integer>();
        public Map<String, Integer> feedbackStatusCounts =
                new LinkedHashMap<String, Integer>();
        public int documentsCount;
        public int timetableEntries;
        public int pendingUploads;
        public int outboxPending;
        public int outboxFailed;
        public int openConflicts;
        /** yyyy-MM-dd in the school timezone. */
        public String today;
        /** Term calendar for the selected year/term, when synced. */
        public String closingDate;
        public String openingDate;
        public String currentYearId;
        public String currentTermId;
    }

    // ------------------------------------------------------------------
    // Outputs
    // ------------------------------------------------------------------

    public static final class Tile {
        public final String title;
        public final String value;
        public final String detail;
        public final boolean available;

        public Tile(String title, String value, String detail,
                    boolean available) {
            this.title = title;
            this.value = value;
            this.detail = detail;
            this.available = available;
        }
    }

    /** One label/value row inside a portal card; barPercent null = no bar. */
    public static final class Row {
        public final String label;
        public final String value;
        public final Double barPercent;
        public final String detail;

        public Row(String label, String value) {
            this(label, value, null, null);
        }

        public Row(String label, String value, Double barPercent,
                   String detail) {
            this.label = label;
            this.value = value;
            this.barPercent = barPercent;
            this.detail = detail;
        }
    }

    /** A portal card: serif title, optional sub, rows, optional footer. */
    public static final class Section {
        public final String title;
        public String sub;
        public String footer;
        public String emptyText;
        public final List<Row> rows = new ArrayList<Row>();

        public Section(String title) {
            this.title = title;
        }
    }

    /** Interleaved Data-quality block: tile grid or card, portal order. */
    public static final class Block {
        public final List<Tile> tiles;
        public final Section section;

        private Block(List<Tile> tiles, Section section) {
            this.tiles = tiles;
            this.section = section;
        }

        static Block tiles(List<Tile> tiles) {
            return new Block(tiles, null);
        }

        static Block card(Section section) {
            return new Block(null, section);
        }
    }

    /** Portal LearnerBoard + decorate() overall position. */
    public static final class Board {
        public LearnerRow learner;
        public String gradeName;
        public String streamName;
        /** subjectId -> average across active exams (null = no marks). */
        public final Map<String, Double> subjectAvgs =
                new LinkedHashMap<String, Double>();
        /** subjectId -> (examId -> score or null). */
        public final Map<String, Map<String, Double>> byExam =
                new LinkedHashMap<String, Map<String, Double>>();
        /** examId -> mean across subjects for that exam. */
        public final Map<String, Double> examMeans =
                new LinkedHashMap<String, Double>();
        public Double avgMean;
        public Double avgTotal;
        public String level;
        public Integer levelPoints;
        public Integer totalPoints;
        public int position;
        public int outOf;
        public int recordedCells;
        public int expectedCells;
        public int coveragePercent;

        public String classLabel() {
            return joinLabels(gradeName, streamName);
        }
    }

    public static final class LearnerSummary {
        public String learnerId;
        public String name;
        public String classLabel;
        public Double average;
        public String band;
        public int recordedMarks;
        public int recordedSubjects;
        public int expectedSubjects;
        public int presentDays;
        public int absentDays;
        public int recordedDays;
        public String weakestSubject;
        public Double weakestSubjectMean;
        public int subjectsBelowSupport;
    }

    public static final class YearTile {
        public String label;
        public Double mean;
        public boolean selected;
    }

    public static final class Result {
        public String scopeLabel;
        public String interventionScopeLabel;
        public String termLabel;
        public String yearLabel;
        public String gradeScopeLabel;
        public String streamScopeLabel;
        /** Portal PeriodBar line: Closing … · Opening … [· current term]. */
        public String periodLine;
        /** Portal teacher-workspace assignment labels, in order. */
        public List<String> teacherAssignmentLabels =
                new ArrayList<String>();
        // KPI tiles (portal labels/hints verbatim)
        public int learnerCount;
        public String learnersHint;
        public Double schoolMean;
        public String schoolMeanHint;
        public String topClassLabel;
        public Double topClassMean;
        public String topClassHint;
        public String topStreamLabel;
        public Double topStreamMean;
        public String topStreamHint;
        // Overview section
        public List<YearTile> meanByYearTiles;
        public List<ParityAnalytics.GroupMean> meanByYear;
        public String awardsTitle;
        public List<Row> awardRows;
        public int recordedMarks;
        public int expectedMarks;
        public Integer completionPercent;
        public int subjectCount;
        public int examCount;
        public String markEntryLine;
        /** Admin-only portal line; null for other roles. */
        public String openSubjectsLine;
        // Performance
        public String focusGradeName;
        public List<ParityAnalytics.GroupMean> focusSubjectMeans;
        public Board leadingLearner;
        public List<ParityAnalytics.GroupMean> examMeans;
        public String improvedTitle;
        public List<String> improvedRows;
        public List<String> concernRows;
        public List<Board> focusBoards;
        public List<NamedRow> gradeOptions;
        public List<NamedRow> streamOptions;
        public List<String> statusOptions;
        public List<String> cohortOptions;
        // Data quality (portal order, tiles interleaved with cards)
        public List<Block> dataQualityBlocks;
        public List<Tile> dataQualityTiles;
        // Interventions
        public List<Tile> interventionTiles;
        public String intelligenceScopeLine;
        public List<String[]> interventionExportRows;
        public List<Section> advancedCards;
        public List<Tile> insights;
        public List<Tile> roleCoverageTiles;
        public List<String> roleCoverageLines;
        public List<Tile> unavailableTiles;
        public List<LearnerSummary> needsSupport;
        public List<LearnerSummary> watchlist;
        public List<LearnerSummary> interventionLearners;
        public double supportThreshold;
        public double watchThreshold;
        // Legacy aggregates kept for CSV/other callers
        public List<ParityAnalytics.GroupMean> subjectMeans;
        public List<ParityAnalytics.GroupMean> gradeMeans;
        public List<ParityAnalytics.GroupMean> streamMeans;
        public List<LearnerSummary> topLearners;
        public List<LearnerSummary> bottomLearners;
        public Map<String, Integer> bandDistribution;
        public int incompleteLearners;
        public int noMarksLearners;
        public int archivedInScope;
    }

    // ------------------------------------------------------------------
    // Shared board machinery (also used by AnalysisAnalytics)
    // ------------------------------------------------------------------

    static final class Ctx {
        Input input;
        Scope scope;
        List<MarksCalculator.Band> bands;
        List<NamedRow> subjects;
        List<NamedRow> exams;
        Map<String, String> gradeNames;
        Map<String, String> streamNames;
        Map<String, String> subjectNames;
        Map<String, NamedRow> gradeById;
        Map<String, NamedRow> streamById;
        List<LearnerRow> scoped;
        List<Board> boards;
        List<Board> ranked;
        List<MarkRow> periodMarks;
        List<MarkRow> scopedMarks;
    }

    static List<NamedRow> sortedBySort(List<NamedRow> rows) {
        List<NamedRow> out = new ArrayList<NamedRow>(
                rows == null ? new ArrayList<NamedRow>() : rows);
        Collections.sort(out, new Comparator<NamedRow>() {
            @Override public int compare(NamedRow a, NamedRow b) {
                int bySort = a.sortOrder - b.sortOrder;
                return bySort != 0 ? bySort
                        : String.valueOf(a.name)
                                .compareTo(String.valueOf(b.name));
            }
        });
        return out;
    }

    static List<NamedRow> activeExams(Input input) {
        return activeExams(input, input.currentYearId, input.currentTermId);
    }

    /**
     * Portal activeExamsForPeriod: when term_assessments are
     * configured for the period, only active exams count; none
     * configured means every exam (website rule).
     */
    static List<NamedRow> activeExams(Input input, String yearId,
                                      String termId) {
        List<NamedRow> all = sortedBySort(input.exams);
        if (yearId != null && termId != null
                && input.termAssessments != null) {
            Set<String> configured = new HashSet<String>();
            Set<String> activeIds = new HashSet<String>();
            for (TermAssessmentRow row : input.termAssessments) {
                if (yearId.equals(row.yearId)
                        && termId.equals(row.termId)) {
                    configured.add(row.examId);
                    if (row.active) activeIds.add(row.examId);
                }
            }
            if (!configured.isEmpty()) {
                List<NamedRow> active = new ArrayList<NamedRow>();
                for (NamedRow exam : all) {
                    if (activeIds.contains(exam.id)) active.add(exam);
                }
                return active;
            }
        }
        List<NamedRow> active = new ArrayList<NamedRow>();
        for (NamedRow exam : all) if (exam.active) active.add(exam);
        return active.isEmpty() ? all : active;
    }

    static List<MarksCalculator.Band> bandsOf(Input input) {
        return input.bands == null || input.bands.isEmpty()
                ? MarksCalculator.SEEDED_BANDS : input.bands;
    }

    /**
     * Shared grading lookup, web model.ts bandFor verbatim: the
     * highest band whose minimum the score reaches (1e-9 epsilon),
     * else the LOWEST band — a recorded 0 still grades BE2 with its
     * point, exactly as online and on the report card
     * (ReportCalculator.bandFor). Only a missing/NaN score or an
     * empty band list has no level; missing is never graded as zero.
     * MarksCalculator.gradeFor differs below the lowest band (null);
     * Overview/Analysis must not use it for levels or points.
     */
    public static String bandCodeFor(Double score,
                                     List<MarksCalculator.Band> bands) {
        if (score == null || score.isNaN() || bands == null
                || bands.isEmpty()) {
            return null;
        }
        MarksCalculator.Band best = null;
        MarksCalculator.Band lowest = null;
        for (MarksCalculator.Band band : bands) {
            if (lowest == null || band.minScore < lowest.minScore) {
                lowest = band;
            }
            if (score + 1e-9 >= band.minScore
                    && (best == null || band.minScore > best.minScore)) {
                best = band;
            }
        }
        return (best != null ? best : lowest).code;
    }

    static Integer pointsFor(Input input, List<MarksCalculator.Band> bands,
                             Double score) {
        if (score == null) return null;
        String code = bandCodeFor(score, bands);
        if (code == null) return null;
        Integer points = input.bandPoints == null
                ? null : input.bandPoints.get(code);
        if (points != null) return points;
        // Seeded portal points when Room has no points column values.
        if ("EE1".equals(code)) return 8;
        if ("EE2".equals(code)) return 7;
        if ("ME1".equals(code)) return 6;
        if ("ME2".equals(code)) return 5;
        if ("AE1".equals(code)) return 4;
        if ("AE2".equals(code)) return 3;
        if ("BE1".equals(code)) return 2;
        if ("BE2".equals(code)) return 1;
        return null;
    }

    /**
     * learnersForYear approximation: active year (or unknown current
     * year) uses the live class; other years only include learners
     * with grade/stream-stamped marks that year, in the stamped class.
     */
    static List<LearnerRow> learnersForYear(Input input, String yearId) {
        boolean activeYear = yearId == null
                || input.currentYearId == null
                || yearId.equals(input.currentYearId);
        List<LearnerRow> out = new ArrayList<LearnerRow>();
        // Explicit placements (registry v4) win over live class and
        // over mark stamps, exactly as website learnersForYear.
        Map<String, PlacementRow> placed =
                new HashMap<String, PlacementRow>();
        if (yearId != null && input.placements != null) {
            for (PlacementRow row : input.placements) {
                if (yearId.equals(row.yearId)) {
                    placed.put(row.learnerId, row);
                }
            }
        }
        if (activeYear && placed.isEmpty()) {
            for (LearnerRow learner : input.learners) out.add(learner);
            return out;
        }
        // Per-learner chain, exactly as website learnersForYear:
        // placement -> mark-stamped grade/stream -> (active year only)
        // live class. Partial placements must not drop learners the
        // website includes via their mark stamps in a historical year.
        Map<String, String[]> stamped = new HashMap<String, String[]>();
        if (input.marks != null) {
            for (MarkRow mark : input.marks) {
                if (yearId != null && yearId.equals(mark.yearId) && mark.gradeId != null
                        && mark.streamId != null
                        && !stamped.containsKey(mark.learnerId)) {
                    stamped.put(mark.learnerId,
                            new String[]{mark.gradeId, mark.streamId});
                }
            }
        }
        for (LearnerRow learner : input.learners) {
            PlacementRow placement = placed.get(learner.id);
            if (placement != null) {
                LearnerRow copy = learner.copy();
                copy.gradeId = placement.gradeId;
                copy.streamId = placement.streamId;
                out.add(copy);
                continue;
            }
            String[] stamp = stamped.get(learner.id);
            if (stamp != null) {
                LearnerRow copy = learner.copy();
                copy.gradeId = stamp[0];
                copy.streamId = stamp[1];
                out.add(copy);
            } else if (activeYear) {
                out.add(learner);
            }
            // No placement/stamp in a non-active year: not in cohort.
        }
        return out;
    }

    static List<Board> buildBoards(Input input, List<LearnerRow> learners,
            List<MarkRow> marks, List<NamedRow> subjects,
            List<NamedRow> exams, List<MarksCalculator.Band> bands,
            Map<String, String> gradeNames,
            Map<String, String> streamNames) {
        Map<String, Double> index = new HashMap<String, Double>();
        for (MarkRow mark : marks) {
            if (mark.score == null) continue;
            index.put(mark.learnerId + "|" + mark.subjectId + "|"
                    + mark.examId, mark.score);
        }
        List<Board> boards = new ArrayList<Board>();
        for (LearnerRow learner : learners) {
            Board board = new Board();
            board.learner = learner;
            board.gradeName = name(gradeNames, learner.gradeId, null);
            board.streamName = name(streamNames, learner.streamId, null);
            board.expectedCells = subjects.size() * exams.size();
            List<Double> subjectAvgs = new ArrayList<Double>();
            int totalPoints = 0;
            boolean anyPoints = false;
            for (NamedRow subject : subjects) {
                Map<String, Double> byExam =
                        new LinkedHashMap<String, Double>();
                List<Double> scores = new ArrayList<Double>();
                for (NamedRow exam : exams) {
                    Double score = index.get(learner.id + "|"
                            + subject.id + "|" + exam.id);
                    byExam.put(exam.id, score);
                    if (score != null) {
                        scores.add(score);
                        board.recordedCells++;
                    }
                }
                board.byExam.put(subject.id, byExam);
                Double avg = meanOfValues(scores);
                board.subjectAvgs.put(subject.id, avg);
                if (avg != null) {
                    subjectAvgs.add(avg);
                    Integer points = pointsFor(input, bands, avg);
                    if (points != null) {
                        totalPoints += points;
                        anyPoints = true;
                    }
                }
            }
            for (NamedRow exam : exams) {
                List<Double> scores = new ArrayList<Double>();
                for (NamedRow subject : subjects) {
                    Double score = board.byExam.get(subject.id)
                            .get(exam.id);
                    if (score != null) scores.add(score);
                }
                board.examMeans.put(exam.id, meanOfValues(scores));
            }
            board.avgMean = meanOfValues(subjectAvgs);
            if (!subjectAvgs.isEmpty()) {
                double total = 0;
                for (Double avg : subjectAvgs) total += avg;
                board.avgTotal = total;
            }
            board.level = bandCodeFor(board.avgMean, bands);
            board.levelPoints = pointsFor(input, bands, board.avgMean);
            board.totalPoints = anyPoints ? totalPoints : null;
            board.coveragePercent = board.expectedCells == 0 ? 0
                    : (int) Math.round(100.0 * board.recordedCells
                            / board.expectedCells);
            boards.add(board);
        }
        // decorate(): competition positions on avgMean, outOf = boards.
        List<Board> ranked = rankedBoards(boards);
        int position = 0;
        Double previous = null;
        for (int i = 0; i < ranked.size(); i++) {
            Board board = ranked.get(i);
            if (previous == null
                    || Double.compare(board.avgMean, previous) != 0) {
                position = i + 1;
                previous = board.avgMean;
            }
            board.position = position;
        }
        for (Board board : boards) board.outOf = boards.size();
        return boards;
    }

    static List<Board> rankedBoards(List<Board> boards) {
        List<Board> ranked = new ArrayList<Board>();
        for (Board board : boards) {
            if (board.avgMean != null) ranked.add(board);
        }
        Collections.sort(ranked, new Comparator<Board>() {
            @Override public int compare(Board a, Board b) {
                int byMean = Double.compare(b.avgMean, a.avgMean);
                return byMean != 0 ? byMean
                        : String.valueOf(a.learner.id)
                                .compareTo(String.valueOf(b.learner.id));
            }
        });
        return ranked;
    }

    static Double meanOfValues(List<Double> values) {
        double total = 0;
        int count = 0;
        if (values != null) {
            for (Double value : values) {
                if (value == null) continue;
                total += value;
                count++;
            }
        }
        return count == 0 ? null : total / count;
    }

    static Double meanOfBoards(List<Board> boards) {
        List<Double> values = new ArrayList<Double>();
        for (Board board : boards) values.add(board.avgMean);
        return meanOfValues(values);
    }

    /** Portal fmt(): two decimals, em dash for missing. */
    public static String fmt(Double value) {
        if (value == null || value.isNaN()) return "\u2014";
        return String.format(Locale.US, "%.2f", value);
    }

    public static String fmt(double value) {
        return fmt(Double.valueOf(value));
    }

    static String fmt1(Double value) {
        if (value == null || value.isNaN()) return "\u2014";
        return String.format(Locale.US, "%.1f", value);
    }

    static boolean matches(String value, String filter) {
        return filter == null || filter.equals(value);
    }

    static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    static Map<String, String> names(List<NamedRow> rows) {
        Map<String, String> map = new LinkedHashMap<String, String>();
        if (rows != null) {
            for (NamedRow row : rows) {
                if (row.id != null) map.put(row.id, row.name);
            }
        }
        return map;
    }

    static String name(Map<String, String> map, String id,
                       String fallback) {
        if (id == null) return fallback;
        String value = map.get(id);
        return blank(value) ? fallback : value;
    }

    static String joinLabels(String... parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (blank(part)) continue;
            if (out.length() > 0) out.append(" \u00b7 ");
            out.append(part.trim());
        }
        return out.toString();
    }

    static String joinComma(List<String> parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (out.length() > 0) out.append(", ");
            out.append(part);
        }
        return out.toString();
    }

    static Tile tile(String title, String value, String detail) {
        return new Tile(title, value, detail, true);
    }

    static Tile unavailable(String title, String detail) {
        return new Tile(title, "Unavailable", detail, false);
    }

    // ------------------------------------------------------------------
    // Computation
    // ------------------------------------------------------------------

    public static Result compute(Input input, Scope scope) {
        if (input == null) input = new Input();
        if (scope == null) scope = new Scope();
        Ctx ctx = new Ctx();
        ctx.input = input;
        ctx.scope = scope;
        ctx.bands = bandsOf(input);
        ctx.subjects = sortedBySort(input.subjects);
        ctx.exams = activeExams(input, scope.yearId != null
                ? scope.yearId : input.currentYearId,
                scope.termId != null ? scope.termId : input.currentTermId);
        ctx.gradeNames = names(input.grades);
        ctx.streamNames = names(input.streams);
        ctx.subjectNames = names(input.subjects);
        ctx.gradeById = new LinkedHashMap<String, NamedRow>();
        for (NamedRow grade : input.grades) ctx.gradeById.put(grade.id, grade);
        ctx.streamById = new LinkedHashMap<String, NamedRow>();
        for (NamedRow stream : input.streams) {
            ctx.streamById.put(stream.id, stream);
        }

        Result out = new Result();
        out.gradeOptions = new ArrayList<NamedRow>(input.grades);
        out.subjectCount = ctx.subjects.size();
        out.examCount = ctx.exams.size();
        out.supportThreshold = bandMin(ctx.bands, "ME2", 41);
        out.watchThreshold = bandMin(ctx.bands, "ME1", 58);
        out.termLabel = name(names(input.terms), scope.termId, "Term");
        out.yearLabel = name(names(input.years), scope.yearId, "");
        out.gradeScopeLabel = scope.gradeId == null ? "All grades"
                : name(ctx.gradeNames, scope.gradeId, "All grades");
        out.streamScopeLabel = scope.streamId == null ? "All streams"
                : name(ctx.streamNames, scope.streamId, "All streams");
        out.scopeLabel = out.gradeScopeLabel + " \u00b7 "
                + out.streamScopeLabel;
        out.interventionScopeLabel = scope.interventionGradeId == null
                ? "All grades"
                : name(ctx.gradeNames, scope.interventionGradeId,
                        "All grades");

        // Portal scope: learnersForYear filtered by grade/stream.
        List<LearnerRow> yearLearners =
                learnersForYear(input, scope.yearId);
        ctx.scoped = new ArrayList<LearnerRow>();
        Set<String> scopedIds = new HashSet<String>();
        for (LearnerRow learner : yearLearners) {
            if (!matches(learner.gradeId, scope.gradeId)
                    || !matches(learner.streamId, scope.streamId)) continue;
            ctx.scoped.add(learner);
            scopedIds.add(learner.id);
            if (!learner.isActive()) out.archivedInScope++;
        }
        out.learnerCount = ctx.scoped.size();

        ctx.periodMarks = new ArrayList<MarkRow>();
        for (MarkRow mark : input.marks) {
            if (matches(mark.yearId, scope.yearId)
                    && matches(mark.termId, scope.termId)) {
                ctx.periodMarks.add(mark);
            }
        }
        ctx.scopedMarks = new ArrayList<MarkRow>();
        for (MarkRow mark : ctx.periodMarks) {
            if (scopedIds.contains(mark.learnerId)) {
                ctx.scopedMarks.add(mark);
            }
        }
        ctx.boards = buildBoards(input, ctx.scoped, ctx.scopedMarks,
                ctx.subjects, ctx.exams, ctx.bands, ctx.gradeNames,
                ctx.streamNames);
        ctx.ranked = rankedBoards(ctx.boards);
        out.focusBoards = ctx.ranked;
        out.schoolMean = meanOfBoards(ctx.boards);
        out.schoolMeanHint = "Average across recorded marks \u00b7 "
                + out.termLabel;
        out.learnersHint = learnersHint(ctx);

        // Top class / Top stream inside the selected scope (portal).
        BoardGroup topClass = topGroup(ctx, true);
        if (topClass != null) {
            out.topClassLabel = topClass.label;
            out.topClassMean = topClass.mean;
        }
        out.topClassHint = out.topClassMean == null ? "No marks yet"
                : "Mean " + fmt(out.topClassMean);
        BoardGroup topStream = topGroup(ctx, false);
        if (topStream != null) {
            out.topStreamLabel = topStream.label;
            out.topStreamMean = topStream.mean;
        }
        out.topStreamHint = out.topStreamMean == null ? ""
                : "Mean " + fmt(out.topStreamMean);

        // Mark entry this term (portal MarkProgress).
        Set<String> have = new HashSet<String>();
        for (MarkRow mark : ctx.scopedMarks) {
            if (mark.score != null) {
                have.add(mark.learnerId + "|" + mark.subjectId + "|"
                        + mark.examId);
            }
        }
        int filled = 0;
        int total = 0;
        for (LearnerRow learner : ctx.scoped) {
            for (NamedRow subject : ctx.subjects) {
                for (NamedRow exam : ctx.exams) {
                    total++;
                    if (have.contains(learner.id + "|" + subject.id
                            + "|" + exam.id)) filled++;
                }
            }
        }
        out.recordedMarks = filled;
        out.expectedMarks = total;
        int progress = total == 0 ? 0
                : (int) Math.round(100.0 * filled / total);
        out.completionPercent = total == 0 ? null : progress;
        out.markEntryLine = filled + " of " + total
                + " expected scores are in (" + progress + "%).";
        if (scope.isAdmin) {
            List<String> open = new ArrayList<String>();
            for (NamedRow subject : ctx.subjects) {
                boolean assigned = false;
                for (AssignmentRow assignment : input.assignments) {
                    if (subject.id != null
                            && subject.id.equals(assignment.subjectId)
                            && ("subject_teacher".equals(assignment.kind)
                                    || "hod".equals(assignment.kind))) {
                        assigned = true;
                        break;
                    }
                }
                if (!assigned) open.add(subject.name);
            }
            out.openSubjectsLine = open.isEmpty()
                    ? "Every subject has a subject teacher or head of "
                            + "department."
                    : "Subjects with no subject teacher yet: "
                            + joinComma(open) + ".";
        }

        out.meanByYearTiles = meanByYearTiles(ctx);
        out.meanByYear = new ArrayList<ParityAnalytics.GroupMean>();
        for (YearTile tile : out.meanByYearTiles) {
            ParityAnalytics.GroupMean mean =
                    new ParityAnalytics.GroupMean(tile.label, tile.label);
            mean.mean = tile.mean;
            out.meanByYear.add(mean);
        }
        out.awardsTitle = "Class and school awards \u00b7 "
                + out.termLabel + " " + out.yearLabel;
        out.awardRows = awardRows(ctx);

        // Performance: focus grade subject means + leading learner.
        NamedRow focusGrade = focusGrade(ctx);
        out.focusGradeName = focusGrade == null ? "Grade"
                : focusGrade.name;
        List<Board> focusBoards = new ArrayList<Board>();
        for (Board board : ctx.boards) {
            if (focusGrade != null
                    && focusGrade.id.equals(board.learner.gradeId)) {
                focusBoards.add(board);
            }
        }
        out.focusSubjectMeans = subjectChart(ctx, focusBoards);
        out.subjectMeans = subjectChart(ctx, ctx.boards);
        out.leadingLearner = ctx.ranked.isEmpty() ? null : ctx.ranked.get(0);
        out.examMeans = new ArrayList<ParityAnalytics.GroupMean>();
        for (NamedRow exam : ctx.exams) {
            List<Double> values = new ArrayList<Double>();
            for (Board board : ctx.boards) {
                values.add(board.examMeans.get(exam.id));
            }
            ParityAnalytics.GroupMean mean =
                    new ParityAnalytics.GroupMean(exam.id, exam.name);
            mean.mean = meanOfValues(values);
            for (Double value : values) if (value != null) mean.recorded++;
            out.examMeans.add(mean);
        }
        improvedAndConcern(ctx, out);
        focusFilterOptions(ctx, out);
        legacyAggregates(ctx, out);

        out.periodLine = "Closing "
                + (blank(input.closingDate) ? "not set" : input.closingDate)
                + " \u00b7 Opening "
                + (blank(input.openingDate) ? "not set" : input.openingDate)
                + (scope.yearId != null
                        && scope.yearId.equals(input.currentYearId)
                        && scope.termId != null
                        && scope.termId.equals(input.currentTermId)
                        ? " \u00b7 current term" : "");
        out.teacherAssignmentLabels = teacherAssignmentLabels(ctx);

        OverviewSections.dataQuality(ctx, out);
        OverviewSections.interventions(ctx, out);
        return out;
    }

    /** Portal TeacherWorkspace assignment labels, verbatim order. */
    private static List<String> teacherAssignmentLabels(Ctx ctx) {
        List<String> labels = new ArrayList<String>();
        String me = ctx.scope.myStaffId;
        if (me == null) return labels;
        for (AssignmentRow assignment : ctx.input.assignments) {
            if (!me.equals(assignment.staffId)
                    || !"class_teacher".equals(assignment.kind)
                    || assignment.streamId == null) continue;
            labels.add(streamLabel(ctx, assignment.streamId)
                    + " \u00b7 class teacher");
        }
        for (AssignmentRow assignment : ctx.input.assignments) {
            if (!me.equals(assignment.staffId)
                    || !("subject_teacher".equals(assignment.kind)
                            || "hod".equals(assignment.kind))
                    || assignment.subjectId == null) continue;
            String subject = name(ctx.subjectNames, assignment.subjectId,
                    "Assigned subject");
            labels.add(subject + " \u00b7 "
                    + ("hod".equals(assignment.kind) ? "HOD"
                            : "subject teacher")
                    + (assignment.streamId == null ? ""
                            : " \u00b7 "
                                    + streamLabel(ctx,
                                            assignment.streamId)));
        }
        for (AssignmentRow assignment : ctx.input.assignments) {
            if (!me.equals(assignment.staffId)
                    || !"dos".equals(assignment.kind)) continue;
            labels.add("Director of studies"
                    + (assignment.streamId == null ? " \u00b7 school-wide"
                            : " \u00b7 "
                                    + streamLabel(ctx,
                                            assignment.streamId)));
        }
        return labels;
    }

    private static String streamLabel(Ctx ctx, String streamId) {
        NamedRow stream = ctx.streamById.get(streamId);
        if (stream == null) return "Assigned class";
        return name(ctx.gradeNames, stream.gradeId, "Class")
                + " \u00b7 " + stream.name;
    }

    private static String learnersHint(Ctx ctx) {
        List<String> parts = new ArrayList<String>();
        for (NamedRow grade : ctx.input.grades) {
            int count = 0;
            for (LearnerRow learner : ctx.scoped) {
                if (grade.id != null && grade.id.equals(learner.gradeId)) {
                    count++;
                }
            }
            if (count == 0) continue;
            String level = grade.level == null ? grade.name
                    : String.valueOf(grade.level);
            parts.add(level + ": " + count);
        }
        if (parts.isEmpty()) return "No learners in this selection";
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (out.length() > 0) out.append(" \u00b7 ");
            out.append(part);
        }
        return out.toString();
    }

    static final class BoardGroup {
        String key;
        String label;
        int count;
        Double mean;
        List<Board> boards = new ArrayList<Board>();
    }

    /** Groups of scoped boards by grade (byGrade=true) or stream. */
    static List<BoardGroup> boardGroups(Ctx ctx, boolean byGrade) {
        Map<String, BoardGroup> groups =
                new LinkedHashMap<String, BoardGroup>();
        List<NamedRow> order = byGrade ? ctx.input.grades
                : ctx.input.streams;
        for (NamedRow row : order) {
            BoardGroup group = new BoardGroup();
            group.key = row.id;
            if (byGrade) {
                group.label = row.name;
            } else {
                String grade = name(ctx.gradeNames, row.gradeId, "");
                group.label = blank(grade) ? row.name
                        : grade + " " + row.name;
            }
            groups.put(row.id, group);
        }
        for (Board board : ctx.boards) {
            String key = byGrade ? board.learner.gradeId
                    : board.learner.streamId;
            BoardGroup group = groups.get(key);
            if (group == null) continue;
            group.boards.add(board);
            group.count++;
        }
        List<BoardGroup> out = new ArrayList<BoardGroup>();
        for (BoardGroup group : groups.values()) {
            group.mean = meanOfBoards(group.boards);
            out.add(group);
        }
        return out;
    }

    private static BoardGroup topGroup(Ctx ctx, boolean byGrade) {
        BoardGroup best = null;
        for (BoardGroup group : boardGroups(ctx, byGrade)) {
            if (!byGrade && group.count == 0) continue;
            if (best == null
                    || (group.mean == null ? -1 : group.mean)
                            > (best.mean == null ? -1 : best.mean)) {
                best = group;
            }
        }
        return best;
    }

    private static NamedRow focusGrade(Ctx ctx) {
        if (ctx.scope.gradeId != null) {
            NamedRow grade = ctx.gradeById.get(ctx.scope.gradeId);
            if (grade != null) return grade;
        }
        NamedRow g8 = ctx.gradeById.get("g8");
        if (g8 != null) return g8;
        return ctx.input.grades.isEmpty() ? null : ctx.input.grades.get(0);
    }

    /** Portal chart data: subject shortName, mean rounded to 1dp. */
    static List<ParityAnalytics.GroupMean> subjectChart(Ctx ctx,
            List<Board> boards) {
        List<ParityAnalytics.GroupMean> out =
                new ArrayList<ParityAnalytics.GroupMean>();
        for (NamedRow subject : ctx.subjects) {
            List<Double> values = new ArrayList<Double>();
            for (Board board : boards) {
                values.add(board.subjectAvgs.get(subject.id));
            }
            Double mean = meanOfValues(values);
            ParityAnalytics.GroupMean row = new ParityAnalytics.GroupMean(
                    subject.id, subject.shortLabel());
            row.mean = mean == null ? null
                    : Math.round(mean * 10) / 10.0;
            for (Double value : values) if (value != null) row.recorded++;
            out.add(row);
        }
        return out;
    }

    private static List<YearTile> meanByYearTiles(Ctx ctx) {
        List<YearTile> tiles = new ArrayList<YearTile>();
        for (NamedRow year : ctx.input.years) {
            List<LearnerRow> learners = new ArrayList<LearnerRow>();
            Set<String> ids = new HashSet<String>();
            for (LearnerRow learner
                    : learnersForYear(ctx.input, year.id)) {
                if (matches(learner.gradeId, ctx.scope.gradeId)
                        && matches(learner.streamId, ctx.scope.streamId)) {
                    learners.add(learner);
                    ids.add(learner.id);
                }
            }
            List<MarkRow> marks = new ArrayList<MarkRow>();
            for (MarkRow mark : ctx.input.marks) {
                if (year.id != null && year.id.equals(mark.yearId)
                        && matches(mark.termId, ctx.scope.termId)
                        && ids.contains(mark.learnerId)) {
                    marks.add(mark);
                }
            }
            List<Board> boards = buildBoards(ctx.input, learners, marks,
                    ctx.subjects, ctx.exams, ctx.bands, ctx.gradeNames,
                    ctx.streamNames);
            YearTile tile = new YearTile();
            tile.label = year.name;
            tile.mean = meanOfBoards(boards);
            tile.selected = year.id != null
                    && year.id.equals(ctx.scope.yearId);
            tiles.add(tile);
        }
        return tiles;
    }

    private static List<Board> topRows(List<Board> boards) {
        Double best = null;
        for (Board board : boards) {
            if (board.avgMean != null
                    && (best == null || board.avgMean > best)) {
                best = board.avgMean;
            }
        }
        List<Board> out = new ArrayList<Board>();
        if (best == null) return out;
        for (Board board : boards) {
            if (board.avgMean != null
                    && Double.compare(board.avgMean, best) == 0) {
                out.add(board);
            }
        }
        return out;
    }

    private static String displayNames(List<Board> boards) {
        List<String> names = new ArrayList<String>();
        for (Board board : boards) names.add(board.learner.name);
        return names.isEmpty() ? "\u2014" : joinComma(names);
    }

    private static List<Row> awardRows(Ctx ctx) {
        List<Row> rows = new ArrayList<Row>();
        rows.add(new Row("Best boy North:",
                displayNames(topRows(filterBoards(ctx, "MALE", "north")))));
        rows.add(new Row("Best boy South:",
                displayNames(topRows(filterBoards(ctx, "MALE", "south")))));
        rows.add(new Row("Best boy overall:",
                displayNames(topRows(filterBoards(ctx, "MALE", null)))));
        rows.add(new Row("Best girl North:",
                displayNames(topRows(filterBoards(ctx, "FEMALE", "north")))));
        rows.add(new Row("Best girl South:",
                displayNames(topRows(filterBoards(ctx, "FEMALE", "south")))));
        rows.add(new Row("Best girl overall:",
                displayNames(topRows(filterBoards(ctx, "FEMALE", null)))));
        rows.add(new Row("Best student overall:",
                displayNames(topRows(ctx.ranked))));
        for (NamedRow subject : ctx.subjects) {
            Double best = null;
            for (Board board : ctx.boards) {
                Double score = board.subjectAvgs.get(subject.id);
                if (score != null && (best == null || score > best)) {
                    best = score;
                }
            }
            List<String> names = new ArrayList<String>();
            if (best != null) {
                for (Board board : ctx.boards) {
                    Double score = board.subjectAvgs.get(subject.id);
                    if (score != null
                            && Double.compare(score, best) == 0) {
                        names.add(board.learner.name);
                    }
                }
            }
            rows.add(new Row("Best in " + subject.name + ":",
                    (names.isEmpty() ? "\u2014" : joinComma(names))
                            + (best == null ? ""
                                    : " (" + fmt(best) + ")")));
        }
        return rows;
    }

    static List<Board> filterBoards(Ctx ctx, String gender,
                                    String streamWord) {
        List<Board> out = new ArrayList<Board>();
        for (Board board : ctx.ranked) {
            if (gender != null
                    && !gender.equals(board.learner.gender)) continue;
            if (streamWord != null) {
                String stream = board.streamName == null ? ""
                        : board.streamName.toLowerCase(Locale.US);
                if (!stream.contains(streamWord)) continue;
            }
            out.add(board);
        }
        return out;
    }

    private static void improvedAndConcern(Ctx ctx, Result out) {
        out.improvedRows = new ArrayList<String>();
        out.concernRows = new ArrayList<String>();
        if (ctx.exams.size() >= 2) {
            String first = ctx.exams.get(0).id;
            String second = ctx.exams.get(1).id;
            List<Object[]> deltas = new ArrayList<Object[]>();
            for (Board board : ctx.boards) {
                Double before = board.examMeans.get(first);
                Double after = board.examMeans.get(second);
                if (before != null && after != null) {
                    deltas.add(new Object[]{board.learner.name,
                            after - before});
                }
            }
            Collections.sort(deltas, new Comparator<Object[]>() {
                @Override public int compare(Object[] a, Object[] b) {
                    return Double.compare((Double) b[1], (Double) a[1]);
                }
            });
            boolean smallestDrop = !deltas.isEmpty()
                    && (Double) deltas.get(0)[1] < 0;
            out.improvedTitle = smallestDrop
                    ? "Smallest drop, CAT 1 to CAT 2"
                    : "Most improved, CAT 1 to CAT 2";
            for (int i = 0; i < deltas.size() && i < 5; i++) {
                double delta = (Double) deltas.get(i)[1];
                out.improvedRows.add(deltas.get(i)[0] + "  \u00b7  "
                        + (delta >= 0 ? "+" : "")
                        + String.format(Locale.US, "%.1f", delta));
            }
        } else {
            out.improvedTitle = "Most improved, CAT 1 to CAT 2";
        }
        List<Board> concern = new ArrayList<Board>();
        for (Board board : ctx.ranked) {
            if (board.avgMean < 41) concern.add(board);
        }
        // Portal: ranked.filter(<41).slice(-5).reverse()
        List<Board> worst = concern.subList(
                Math.max(0, concern.size() - 5), concern.size());
        for (int i = worst.size() - 1; i >= 0; i--) {
            Board board = worst.get(i);
            out.concernRows.add(board.learner.name + "  \u00b7  "
                    + fmt(board.avgMean)
                    + (board.level == null ? "" : " " + board.level));
        }
    }

    private static void focusFilterOptions(Ctx ctx, Result out) {
        Set<String> gradeIds = new HashSet<String>();
        Set<String> streamIds = new HashSet<String>();
        Set<String> statuses = new HashSet<String>();
        Set<String> cohorts = new HashSet<String>();
        for (LearnerRow learner : ctx.scoped) {
            gradeIds.add(learner.gradeId);
            streamIds.add(learner.streamId);
            statuses.add(blank(learner.status) ? "Unknown"
                    : learner.status);
            cohorts.add(blank(learner.cohortYear) ? "Unspecified"
                    : learner.cohortYear);
        }
        out.streamOptions = new ArrayList<NamedRow>();
        for (NamedRow stream : ctx.input.streams) {
            if (streamIds.contains(stream.id)) {
                out.streamOptions.add(stream);
            }
        }
        out.statusOptions = new ArrayList<String>(statuses);
        Collections.sort(out.statusOptions);
        out.cohortOptions = new ArrayList<String>(cohorts);
        Collections.sort(out.cohortOptions);
    }

    private static void legacyAggregates(Ctx ctx, Result out) {
        out.gradeMeans = new ArrayList<ParityAnalytics.GroupMean>();
        for (BoardGroup group : boardGroups(ctx, true)) {
            ParityAnalytics.GroupMean mean =
                    new ParityAnalytics.GroupMean(group.key, group.label);
            mean.mean = group.mean;
            mean.recorded = group.count;
            out.gradeMeans.add(mean);
        }
        out.streamMeans = new ArrayList<ParityAnalytics.GroupMean>();
        for (BoardGroup group : boardGroups(ctx, false)) {
            if (group.count == 0) continue;
            ParityAnalytics.GroupMean mean =
                    new ParityAnalytics.GroupMean(group.key, group.label);
            mean.mean = group.mean;
            mean.recorded = group.count;
            out.streamMeans.add(mean);
        }
        out.bandDistribution = new LinkedHashMap<String, Integer>();
        for (MarksCalculator.Band band : ctx.bands) {
            out.bandDistribution.put(band.code, 0);
        }
        out.topLearners = new ArrayList<LearnerSummary>();
        out.bottomLearners = new ArrayList<LearnerSummary>();
        for (Board board : ctx.boards) {
            if (board.level != null) {
                Integer count = out.bandDistribution.get(board.level);
                out.bandDistribution.put(board.level,
                        count == null ? 1 : count + 1);
            }
            if (board.avgMean == null) out.noMarksLearners++;
            if (board.recordedCells < board.expectedCells
                    && board.expectedCells > 0) {
                out.incompleteLearners++;
            }
        }
        for (int i = 0; i < ctx.ranked.size() && i < 5; i++) {
            out.topLearners.add(summary(ctx, ctx.ranked.get(i)));
        }
        for (int i = ctx.ranked.size() - 1, shown = 0;
                i >= 0 && shown < 5; i--, shown++) {
            out.bottomLearners.add(summary(ctx, ctx.ranked.get(i)));
        }
    }

    static LearnerSummary summary(Ctx ctx, Board board) {
        LearnerSummary summary = new LearnerSummary();
        summary.learnerId = board.learner.id;
        summary.name = board.learner.name;
        summary.classLabel = board.classLabel();
        summary.average = board.avgMean;
        summary.band = board.level;
        summary.recordedMarks = board.recordedCells;
        summary.expectedSubjects = ctx.subjects.size();
        for (NamedRow subject : ctx.subjects) {
            Double avg = board.subjectAvgs.get(subject.id);
            if (avg == null) continue;
            summary.recordedSubjects++;
            if (avg < 41) summary.subjectsBelowSupport++;
            if (summary.weakestSubjectMean == null
                    || avg < summary.weakestSubjectMean) {
                summary.weakestSubjectMean = avg;
                summary.weakestSubject = subject.name;
            }
        }
        return summary;
    }

    private static double bandMin(List<MarksCalculator.Band> bands,
                                  String code, double fallback) {
        for (MarksCalculator.Band band : bands) {
            if (code.equals(band.code)) return band.minScore;
        }
        return fallback;
    }

    // ------------------------------------------------------------------
    // CSV export (portal focus-board export + intelligence export)
    // ------------------------------------------------------------------

    public static String focusCsv(Result result, List<Board> rows) {
        StringBuilder csv = new StringBuilder();
        csv.append("Learner,Admission number,Grade,Stream,Mean\n");
        for (Board board : rows) {
            csv.append(csvCell(board.learner.name)).append(',')
                    .append(csvCell(board.learner.admissionNumber))
                    .append(',')
                    .append(csvCell(board.gradeName == null ? ""
                            : board.gradeName)).append(',')
                    .append(csvCell(board.streamName == null ? ""
                            : board.streamName)).append(',')
                    .append(board.avgMean == null ? ""
                            : String.format(Locale.US, "%.1f",
                                    board.avgMean))
                    .append('\n');
        }
        return csv.toString();
    }

    public static String interventionCsv(Result result) {
        StringBuilder csv = new StringBuilder();
        csv.append("Learner,Grade,Average\r\n");
        if (result.interventionExportRows != null) {
            for (String[] row : result.interventionExportRows) {
                csv.append(csvCell(row[0])).append(',')
                        .append(csvCell(row[1])).append(',')
                        .append(csvCell(row[2])).append("\r\n");
            }
        }
        return csv.toString();
    }

    /** Full overview CSV kept for the command-card export fallback. */
    public static String toCsv(Result result) {
        StringBuilder csv = new StringBuilder();
        csv.append("Mukuyu Junior School - Overview and interventions\n");
        row(csv, "Scope", result.scopeLabel);
        row(csv, "Interventions scope", result.interventionScopeLabel);
        csv.append("\nSection,Measure,Value,Detail\n");
        row(csv, "KPI", "Learners in selected scope",
                Integer.toString(result.learnerCount), result.learnersHint);
        row(csv, "KPI", "School mean", fmt(result.schoolMean),
                result.schoolMeanHint);
        row(csv, "KPI", "Top class",
                result.topClassLabel == null ? "" : result.topClassLabel,
                result.topClassHint);
        row(csv, "KPI", "Top stream",
                result.topStreamLabel == null ? "" : result.topStreamLabel,
                result.topStreamHint);
        if (result.interventionTiles != null) {
            for (Tile tile : result.interventionTiles) {
                row(csv, "Interventions", tile.title, tile.value,
                        tile.detail);
            }
        }
        if (result.advancedCards != null) {
            for (Section card : result.advancedCards) {
                for (Row line : card.rows) {
                    row(csv, "Advanced school intelligence & governance",
                            card.title, line.label, line.value);
                }
            }
        }
        if (result.dataQualityTiles != null) {
            for (Tile tile : result.dataQualityTiles) {
                row(csv, "Data quality", tile.title, tile.value,
                        tile.detail);
            }
        }
        return csv.toString();
    }

    private static void row(StringBuilder csv, String... cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) csv.append(',');
            csv.append(csvCell(cells[i]));
        }
        csv.append('\n');
    }

    static String csvCell(String value) {
        if (value == null) return "";
        String cell = value;
        if (!cell.isEmpty() && "=+-@".indexOf(cell.charAt(0)) >= 0) {
            cell = "'" + cell;
        }
        if (cell.contains(",") || cell.contains("\"")
                || cell.contains("\n")) {
            cell = "\"" + cell.replace("\"", "\"\"") + "\"";
        }
        return cell;
    }
}
