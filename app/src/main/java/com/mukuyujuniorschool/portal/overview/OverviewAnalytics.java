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
 * Pure Overview calculations: scoped KPIs, Performance/Data-quality
 * aggregates and the Interventions tiles/insights, all from rows the
 * repository read out of the local Room replica. No Android or Room
 * types here so every rule is unit-tested on the JVM.
 *
 * <p>Scope semantics (the portal filter card: year, term, grade,
 * stream). Learners in scope, School mean, subject/exam means, awards,
 * mark-entry progress, distribution and mean-by-year follow the full
 * selected scope. Top class compares grades in the selected
 * year/term; Top stream compares streams in the selected grade and
 * year/term, so neither tile degenerates into a copy of School mean
 * when a stream is selected. Interventions follow their own grade
 * scope (null = all grades) plus the active-only toggle, in the
 * selected year/term.
 *
 * <p>Verified rules preserved: missing marks are excluded, never
 * counted as zero; a group with no recorded marks has a null mean,
 * never 0; grading bands come from the caller (Room bands, seeded
 * EE1 90 .. BE2 1 fallback in MarksRepository); attendance is shown
 * as a fraction of recorded days, never a percentage. Tiles with no
 * local data source are marked unavailable instead of inventing a
 * number.
 */
public final class OverviewAnalytics {
    private OverviewAnalytics() { }

    // ------------------------------------------------------------------
    // Inputs (plain rows mapped from Room entities by the repository)
    // ------------------------------------------------------------------

    public static final class Scope {
        public String yearId;
        public String termId;
        public String gradeId;
        public String streamId;
        /** Interventions grade scope; null = all grades. */
        public String interventionGradeId;
        public boolean interventionActiveOnly = true;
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
        public boolean hasParentLink;

        public boolean isActive() {
            return status == null || status.trim().isEmpty()
                    || "active".equalsIgnoreCase(status.trim());
        }
    }

    public static final class MarkRow {
        public String learnerId;
        public String subjectId;
        public String examId;
        public String yearId;
        public String termId;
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

        public NamedRow(String id, String name) {
            this.id = id;
            this.name = name;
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
        /** Progress status -> learner count, as synced. */
        public Map<String, Integer> progressByStatus =
                new LinkedHashMap<String, Integer>();
    }

    public static final class TextbookRow {
        public String learnerId;
        public String title;
        public String dueDate;
    }

    public static final class Input {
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

    public static final class Result {
        public String scopeLabel;
        public String interventionScopeLabel;
        // KPIs
        public int learnerCount;
        public int archivedInScope;
        public Double schoolMean;
        public String topClassLabel;
        public Double topClassMean;
        public String topStreamLabel;
        public Double topStreamMean;
        // Overview / Performance aggregates
        public int recordedMarks;
        public int expectedMarks;
        public Integer completionPercent;
        public int subjectCount;
        public int examCount;
        public List<ParityAnalytics.GroupMean> subjectMeans;
        public List<ParityAnalytics.GroupMean> gradeMeans;
        public List<ParityAnalytics.GroupMean> streamMeans;
        public List<ParityAnalytics.GroupMean> examMeans;
        public List<ParityAnalytics.GroupMean> meanByYear;
        public List<LearnerSummary> topLearners;
        public List<LearnerSummary> bottomLearners;
        public Map<String, Integer> bandDistribution;
        public int incompleteLearners;
        public int noMarksLearners;
        // Interventions
        public List<Tile> interventionTiles;
        public List<Tile> unavailableTiles;
        public List<Tile> insights;
        public List<Tile> dataQualityTiles;
        public List<String> roleCoverageLines;
        public List<LearnerSummary> needsSupport;
        public List<LearnerSummary> watchlist;
        public List<LearnerSummary> interventionLearners;
        public List<NamedRow> gradeOptions;
        public double supportThreshold;
        public double watchThreshold;
    }

    // ------------------------------------------------------------------
    // Computation
    // ------------------------------------------------------------------

    public static Result compute(Input input, Scope scope) {
        if (input == null) input = new Input();
        if (scope == null) scope = new Scope();
        List<MarksCalculator.Band> bands = input.bands == null
                || input.bands.isEmpty()
                ? MarksCalculator.SEEDED_BANDS : input.bands;

        Map<String, String> gradeNames = names(input.grades);
        Map<String, String> streamNames = names(input.streams);
        Map<String, String> subjectNames = names(input.subjects);
        Map<String, String> examNames = names(input.exams);
        Map<String, String> yearNames = names(input.years);
        Map<String, String> termNames = names(input.terms);
        Map<String, LearnerRow> learnerById = new HashMap<String, LearnerRow>();
        for (LearnerRow learner : input.learners) {
            if (learner.id != null) learnerById.put(learner.id, learner);
        }
        List<NamedRow> activeSubjects = activeOrAll(input.subjects);
        List<NamedRow> activeExams = activeOrAll(input.exams);
        int subjectCount = activeSubjects.size();
        int examCount = Math.max(1, activeExams.size());

        Result out = new Result();
        out.gradeOptions = new ArrayList<NamedRow>(input.grades);
        out.subjectCount = subjectCount;
        out.examCount = examCount;
        out.supportThreshold = bandMin(bands, "ME2", 41);
        out.watchThreshold = bandMin(bands, "ME1", 58);
        out.scopeLabel = joinLabels(
                name(termNames, scope.termId, null),
                name(yearNames, scope.yearId, null),
                scope.gradeId == null ? "All grades"
                        : name(gradeNames, scope.gradeId, "Selected grade"),
                scope.streamId == null ? "All streams"
                        : name(streamNames, scope.streamId, "Selected stream"));
        out.interventionScopeLabel = scope.interventionGradeId == null
                ? "All grades"
                : name(gradeNames, scope.interventionGradeId, "Selected grade");

        // Overview scope: active learners in the selected grade/stream.
        List<LearnerRow> scoped = new ArrayList<LearnerRow>();
        Set<String> scopedIds = new HashSet<String>();
        for (LearnerRow learner : input.learners) {
            if (!matches(learner.gradeId, scope.gradeId)
                    || !matches(learner.streamId, scope.streamId)) continue;
            if (learner.isActive()) {
                scoped.add(learner);
                scopedIds.add(learner.id);
            } else {
                out.archivedInScope++;
            }
        }
        out.learnerCount = scoped.size();

        List<MarkRow> periodMarks = new ArrayList<MarkRow>();
        int orphanPeriodMarks = 0;
        int missingScoreRows = 0;
        for (MarkRow mark : input.marks) {
            if (!matches(mark.yearId, scope.yearId)
                    || !matches(mark.termId, scope.termId)) continue;
            periodMarks.add(mark);
            if (!learnerById.containsKey(mark.learnerId)) orphanPeriodMarks++;
            if (mark.score == null) missingScoreRows++;
        }
        List<MarkRow> scopedMarks = filterMarks(periodMarks, scopedIds);
        out.schoolMean = meanOf(scopedMarks);
        out.recordedMarks = distinctRecorded(scopedMarks);
        out.expectedMarks = scoped.size() * subjectCount * examCount;
        out.completionPercent = ParityAnalytics.completionPercent(
                out.recordedMarks, out.expectedMarks);

        // Top class: grades compared in the selected year/term.
        Set<String> activeIds = new HashSet<String>();
        for (LearnerRow learner : input.learners) {
            if (learner.isActive()) activeIds.add(learner.id);
        }
        List<MarkRow> activePeriodMarks = filterMarks(periodMarks, activeIds);
        out.gradeMeans = groupMeans(activePeriodMarks, learnerById,
                gradeNames, GROUP_GRADE);
        ParityAnalytics.GroupMean topClass = firstWithMean(out.gradeMeans);
        if (topClass != null) {
            out.topClassLabel = topClass.label;
            out.topClassMean = topClass.mean;
        }
        // Top stream: streams compared in the selected grade.
        List<MarkRow> gradePeriodMarks = new ArrayList<MarkRow>();
        for (MarkRow mark : activePeriodMarks) {
            LearnerRow learner = learnerById.get(mark.learnerId);
            if (learner != null && matches(learner.gradeId, scope.gradeId)) {
                gradePeriodMarks.add(mark);
            }
        }
        out.streamMeans = groupMeans(gradePeriodMarks, learnerById,
                streamNames, GROUP_STREAM, gradeNames);
        ParityAnalytics.GroupMean topStream = firstWithMean(out.streamMeans);
        if (topStream != null) {
            out.topStreamLabel = topStream.label;
            out.topStreamMean = topStream.mean;
        }

        out.subjectMeans = withAllSubjects(
                groupMeans(scopedMarks, learnerById, subjectNames,
                        GROUP_SUBJECT), activeSubjects);
        out.examMeans = groupMeans(scopedMarks, learnerById, examNames,
                GROUP_EXAM);
        out.meanByYear = meanByYear(input, scopedIds, yearNames);

        Map<String, AttendanceAgg> attendance = attendanceByLearner(input);
        List<LearnerSummary> scopedSummaries = summaries(scoped, scopedMarks,
                subjectNames, gradeNames, streamNames, bands, subjectCount,
                out.supportThreshold, attendance);
        sortByAverageDesc(scopedSummaries);
        out.topLearners = firstWithAverage(scopedSummaries, 5);
        List<LearnerSummary> ascending =
                new ArrayList<LearnerSummary>(scopedSummaries);
        sortByAverageAsc(ascending);
        out.bottomLearners = firstWithAverage(ascending, 5);
        out.bandDistribution = bandDistribution(scopedSummaries, bands);
        for (LearnerSummary summary : scopedSummaries) {
            if (summary.recordedMarks == 0) out.noMarksLearners++;
            if (subjectCount > 0
                    && summary.recordedSubjects < subjectCount) {
                out.incompleteLearners++;
            }
        }

        // Interventions scope: own grade scope + active-only toggle.
        List<LearnerRow> intervention = new ArrayList<LearnerRow>();
        Set<String> interventionIds = new HashSet<String>();
        for (LearnerRow learner : input.learners) {
            if (!matches(learner.gradeId, scope.interventionGradeId)) continue;
            if (scope.interventionActiveOnly && !learner.isActive()) continue;
            intervention.add(learner);
            interventionIds.add(learner.id);
        }
        List<MarkRow> interventionMarks =
                filterMarks(periodMarks, interventionIds);
        List<LearnerSummary> summaries = summaries(intervention,
                interventionMarks, subjectNames, gradeNames, streamNames,
                bands, subjectCount, out.supportThreshold, attendance);
        sortByAverageAsc(summaries);
        out.interventionLearners = summaries;
        out.needsSupport = new ArrayList<LearnerSummary>();
        out.watchlist = new ArrayList<LearnerSummary>();
        for (LearnerSummary summary : summaries) {
            if (summary.average == null) continue;
            if (summary.average < out.supportThreshold) {
                out.needsSupport.add(summary);
            } else if (summary.average < out.watchThreshold) {
                out.watchlist.add(summary);
            }
        }

        Context ctx = new Context();
        ctx.input = input;
        ctx.scope = scope;
        ctx.bands = bands;
        ctx.gradeNames = gradeNames;
        ctx.streamNames = streamNames;
        ctx.subjectNames = subjectNames;
        ctx.learnerById = learnerById;
        ctx.activeSubjects = activeSubjects;
        ctx.subjectCount = subjectCount;
        ctx.examCount = examCount;
        ctx.scoped = scoped;
        ctx.intervention = intervention;
        ctx.interventionIds = interventionIds;
        ctx.interventionMarks = interventionMarks;
        ctx.periodMarks = periodMarks;
        ctx.activePeriodMarks = activePeriodMarks;
        ctx.summaries = summaries;
        ctx.attendance = attendance;
        ctx.orphanPeriodMarks = orphanPeriodMarks;
        ctx.missingScoreRows = missingScoreRows;

        out.interventionTiles = interventionTiles(out, ctx);
        out.unavailableTiles = unavailableTiles();
        out.insights = insights(out, ctx);
        out.dataQualityTiles = dataQualityTiles(out, ctx);
        out.roleCoverageLines = roleCoverageLines(ctx);
        return out;
    }

    private static final int GROUP_SUBJECT = 0;
    private static final int GROUP_GRADE = 1;
    private static final int GROUP_STREAM = 2;
    private static final int GROUP_EXAM = 3;

    private static final class Context {
        Input input;
        Scope scope;
        List<MarksCalculator.Band> bands;
        Map<String, String> gradeNames;
        Map<String, String> streamNames;
        Map<String, String> subjectNames;
        Map<String, LearnerRow> learnerById;
        List<NamedRow> activeSubjects;
        int subjectCount;
        int examCount;
        List<LearnerRow> scoped;
        List<LearnerRow> intervention;
        Set<String> interventionIds;
        List<MarkRow> interventionMarks;
        List<MarkRow> periodMarks;
        List<MarkRow> activePeriodMarks;
        List<LearnerSummary> summaries;
        Map<String, AttendanceAgg> attendance;
        int orphanPeriodMarks;
        int missingScoreRows;
    }

    private static final class AttendanceAgg {
        int present;
        int absent;
        int recorded;
    }

    // ------------------------------------------------------------------
    // Interventions: 21 tiles from local data, then honest unavailable
    // ------------------------------------------------------------------

    private static List<Tile> interventionTiles(Result out, Context ctx) {
        List<Tile> tiles = new ArrayList<Tile>();
        int learners = ctx.intervention.size();
        int recorded = distinctRecorded(ctx.interventionMarks);
        int expected = learners * ctx.subjectCount * ctx.examCount;
        Integer completion = ParityAnalytics.completionPercent(
                recorded, expected);
        Double scopeMean = meanOf(ctx.interventionMarks);
        List<ParityAnalytics.GroupMean> subjectMeans = withAllSubjects(
                groupMeans(ctx.interventionMarks, ctx.learnerById,
                        ctx.subjectNames, GROUP_SUBJECT), ctx.activeSubjects);
        ParityAnalytics.GroupMean strongest = firstWithMean(subjectMeans);
        ParityAnalytics.GroupMean weakest = lastWithMean(subjectMeans);
        List<ParityAnalytics.GroupMean> streamMeans = groupMeans(
                ctx.interventionMarks, ctx.learnerById, ctx.streamNames,
                GROUP_STREAM, ctx.gradeNames);
        ParityAnalytics.GroupMean lowestStream = lastWithMean(streamMeans);
        List<ParityAnalytics.GroupMean> gradeMeans = groupMeans(
                ctx.activePeriodMarks, ctx.learnerById, ctx.gradeNames,
                GROUP_GRADE);
        ParityAnalytics.GroupMean lowestGrade = lastWithMean(gradeMeans);

        int noMarks = 0;
        int incomplete = 0;
        int excellence = 0;
        int multipleRisk = 0;
        int absentConcern = 0;
        int noAttendance = 0;
        int presentDays = 0;
        int recordedDays = 0;
        for (LearnerSummary summary : ctx.summaries) {
            if (summary.recordedMarks == 0) noMarks++;
            if (ctx.subjectCount > 0
                    && summary.recordedSubjects < ctx.subjectCount) {
                incomplete++;
            }
            if (summary.band != null && summary.band.startsWith("EE")) {
                excellence++;
            }
            if (summary.subjectsBelowSupport >= 3) multipleRisk++;
            if (summary.absentDays >= 3) absentConcern++;
            if (summary.recordedDays == 0) noAttendance++;
            presentDays += summary.presentDays;
            recordedDays += summary.recordedDays;
        }

        tiles.add(tile("1. Learner risk watchlist",
                Integer.toString(out.needsSupport.size()),
                "Learners averaging below " + fmt(out.supportThreshold)
                        + " (under the ME2 band) in " + out.interventionScopeLabel
                        + " this period. Missing marks are excluded, never zero."));
        tiles.add(tile("2. Watchlist",
                Integer.toString(out.watchlist.size()),
                "Learners averaging " + fmt(out.supportThreshold) + " to below "
                        + fmt(out.watchThreshold) + " (ME2 band), close to "
                        + "needing support."));
        tiles.add(tile("3. No marks this period",
                Integer.toString(noMarks),
                "Of " + learners + " learners in scope, none of their "
                        + "subjects has a recorded mark for the selected "
                        + "year and term."));
        tiles.add(tile("4. Incomplete marks",
                Integer.toString(incomplete),
                "Learners with recorded marks in fewer than all "
                        + ctx.subjectCount + " subjects."));
        tiles.add(tile("5. Mark-entry gaps",
                Integer.toString(Math.max(0, expected - recorded)),
                recorded + " of " + expected + " expected scores recorded"
                        + (completion == null ? "" : " (" + completion + "%)")
                        + ". Expected = learners x " + ctx.subjectCount
                        + " subjects x " + ctx.examCount + " exam(s)."));
        tiles.add(weakest == null
                ? unavailable("6. Weakest subject",
                        "No recorded marks in this scope yet.")
                : tile("6. Weakest subject", weakest.label,
                        "Mean " + fmt(weakest.mean) + " over "
                                + weakest.recorded + " recorded marks."));
        tiles.add(strongest == null
                ? unavailable("7. Strongest subject",
                        "No recorded marks in this scope yet.")
                : tile("7. Strongest subject", strongest.label,
                        "Mean " + fmt(strongest.mean) + " over "
                                + strongest.recorded + " recorded marks."));
        tiles.add(subjectsBelowMeanTile(subjectMeans, scopeMean));
        tiles.add(lowestStream == null
                ? unavailable("9. Lowest stream",
                        "No recorded marks in this scope yet.")
                : tile("9. Lowest stream", lowestStream.label,
                        "Mean " + fmt(lowestStream.mean) + " over "
                                + lowestStream.recorded + " recorded marks."));
        tiles.add(lowestGrade == null
                ? unavailable("10. Lowest class",
                        "No recorded marks this period yet.")
                : tile("10. Lowest class", lowestGrade.label,
                        "Mean " + fmt(lowestGrade.mean)
                                + " across the school this period, over "
                                + lowestGrade.recorded + " recorded marks."));
        tiles.add(recordedDays == 0
                ? unavailable("11. Attendance concern",
                        "No attendance is recorded on this device for "
                                + "learners in this scope.")
                : tile("11. Attendance concern",
                        Integer.toString(absentConcern),
                        "Learners absent on 3 or more recorded days. Scope "
                                + "attendance: " + presentDays + "/"
                                + recordedDays + " learner-days present."));
        tiles.add(tile("12. No attendance recorded",
                Integer.toString(noAttendance),
                "Learners in scope with no attendance day on this device."));
        tiles.add(tile("13. Excellence (EE bands)",
                Integer.toString(excellence),
                "Learners whose period average reaches the EE bands."));
        tiles.add(genderGapTile(ctx));
        tiles.add(tile("15. Multiple-subject risk",
                Integer.toString(multipleRisk),
                "Learners below " + fmt(out.supportThreshold)
                        + " in 3 or more subjects."));
        tiles.add(homeworkTile(ctx));
        tiles.add(textbooksTile(ctx));
        tiles.add(parentFollowUpTile(ctx));
        tiles.add(guardianTile(ctx));
        tiles.add(dataQualitySummaryTile(ctx));
        tiles.add(staffCoverageTile(ctx));
        return tiles;
    }

    private static Tile subjectsBelowMeanTile(
            List<ParityAnalytics.GroupMean> subjectMeans, Double scopeMean) {
        if (scopeMean == null) {
            return unavailable("8. Subjects below the scope mean",
                    "No recorded marks in this scope yet.");
        }
        List<String> below = new ArrayList<String>();
        for (ParityAnalytics.GroupMean mean : subjectMeans) {
            if (mean.mean != null && mean.mean < scopeMean) {
                below.add(mean.label + " " + fmt(mean.mean));
            }
        }
        return tile("8. Subjects below the scope mean",
                Integer.toString(below.size()),
                below.isEmpty()
                        ? "Every subject with marks is at or above the scope "
                                + "mean of " + fmt(scopeMean) + "."
                        : joinComma(below) + " (scope mean "
                                + fmt(scopeMean) + ").");
    }

    private static Tile genderGapTile(Context ctx) {
        Map<String, double[]> totals = new LinkedHashMap<String, double[]>();
        for (MarkRow mark : ctx.interventionMarks) {
            if (mark.score == null) continue;
            LearnerRow learner = ctx.learnerById.get(mark.learnerId);
            String label = ParityAnalytics.genderLabel(
                    learner == null ? null : learner.gender);
            double[] agg = totals.get(label);
            if (agg == null) {
                agg = new double[2];
                totals.put(label, agg);
            }
            agg[0] += mark.score;
            agg[1]++;
        }
        Double female = meanOfAgg(totals.get("Female"));
        Double male = meanOfAgg(totals.get("Male"));
        if (female == null || male == null) {
            return unavailable("14. Gender mean gap",
                    "Recorded marks for both female and male learners are "
                            + "needed; one group has none in this scope.");
        }
        double gap = Math.abs(female - male);
        return tile("14. Gender mean gap", fmt(gap),
                "Female mean " + fmt(female) + ", male mean " + fmt(male)
                        + " over recorded marks in this scope.");
    }

    private static Tile homeworkTile(Context ctx) {
        int tasks = 0;
        int progressRows = 0;
        int done = 0;
        for (HomeworkRow task : ctx.input.homework) {
            if (!matches(task.yearId, ctx.scope.yearId)
                    || !matches(task.termId, ctx.scope.termId)
                    || !matches(task.gradeId, ctx.scope.interventionGradeId)) {
                continue;
            }
            tasks++;
            for (Map.Entry<String, Integer> entry
                    : task.progressByStatus.entrySet()) {
                progressRows += entry.getValue();
                if (isDoneStatus(entry.getKey())) done += entry.getValue();
            }
        }
        if (tasks == 0) {
            return tile("16. Homework follow-up", "0",
                    "No homework tasks for this scope are on this device.");
        }
        return tile("16. Homework follow-up",
                Integer.toString(progressRows - done),
                tasks + " task(s) in scope; " + done + " of " + progressRows
                        + " synced progress records are marked done/"
                        + "submitted/completed.");
    }

    private static Tile textbooksTile(Context ctx) {
        int assigned = 0;
        int overdue = 0;
        Set<String> learners = new HashSet<String>();
        for (TextbookRow row : ctx.input.textbooks) {
            if (!ctx.interventionIds.contains(row.learnerId)) continue;
            assigned++;
            learners.add(row.learnerId);
            if (ctx.input.today != null && row.dueDate != null
                    && row.dueDate.compareTo(ctx.input.today) < 0) {
                overdue++;
            }
        }
        if (assigned == 0) {
            return tile("17. Textbooks overdue", "0",
                    "No textbook assignments for learners in this scope "
                            + "are on this device.");
        }
        return tile("17. Textbooks overdue", Integer.toString(overdue),
                assigned + " assignment(s) to " + learners.size()
                        + " learner(s) in scope; overdue counts return "
                        + "dates before today (" + ctx.input.today + ").");
    }

    private static Tile parentFollowUpTile(Context ctx) {
        int meetings = openCount(ctx.input.meetingStatusCounts);
        int feedback = openCount(ctx.input.feedbackStatusCounts);
        int totalMeetings = totalCount(ctx.input.meetingStatusCounts);
        int totalFeedback = totalCount(ctx.input.feedbackStatusCounts);
        if (totalMeetings == 0 && totalFeedback == 0) {
            return tile("18. Parent follow-up", "0",
                    "No parent meeting requests or feedback records are "
                            + "on this device. Unread notifications: "
                            + ctx.input.unreadNotifications
                            + ", newsletters: "
                            + ctx.input.unreadNewsletters + ".");
        }
        return tile("18. Parent follow-up",
                Integer.toString(meetings + feedback),
                meetings + " of " + totalMeetings + " meeting request(s) "
                        + "and " + feedback + " of " + totalFeedback
                        + " feedback record(s) are not marked closed/"
                        + "resolved. Unread notifications: "
                        + ctx.input.unreadNotifications + ".");
    }

    private static Tile guardianTile(Context ctx) {
        int without = 0;
        for (LearnerRow learner : ctx.intervention) {
            if (!learner.hasParentLink) without++;
        }
        return tile("19. Guardian coverage", Integer.toString(without),
                "Learners in scope with no parent link on this device, of "
                        + ctx.intervention.size() + " in scope. Guardians "
                        + "on device: " + ctx.input.guardianCount + ".");
    }

    private static Tile dataQualitySummaryTile(Context ctx) {
        int missingAdmission = 0;
        int missingGender = 0;
        int missingDob = 0;
        Map<String, Integer> nameCounts = new HashMap<String, Integer>();
        for (LearnerRow learner : ctx.intervention) {
            if (blank(learner.admissionNumber)) missingAdmission++;
            if (blank(learner.gender)) missingGender++;
            if (blank(learner.dateOfBirth)) missingDob++;
            String key = learner.name == null ? ""
                    : learner.name.trim().toLowerCase(Locale.US);
            if (!key.isEmpty()) {
                Integer count = nameCounts.get(key);
                nameCounts.put(key, count == null ? 1 : count + 1);
            }
        }
        int duplicateNames = 0;
        for (Integer count : nameCounts.values()) {
            if (count > 1) duplicateNames += count;
        }
        int issues = missingAdmission + missingGender + missingDob
                + duplicateNames;
        return tile("20. Data-quality issues", Integer.toString(issues),
                "Missing admission number " + missingAdmission
                        + ", gender " + missingGender + ", date of birth "
                        + missingDob + "; learners sharing a name "
                        + duplicateNames + ". See Data quality section.");
    }

    private static Tile staffCoverageTile(Context ctx) {
        int activeStaff = 0;
        for (StaffRow staff : ctx.input.staff) if (staff.active) activeStaff++;
        int streamsTotal = 0;
        int streamsWithTeacher = 0;
        for (NamedRow stream : ctx.input.streams) {
            if (!matches(stream.gradeId, ctx.scope.interventionGradeId)) {
                continue;
            }
            streamsTotal++;
            if (!blank(stream.classTeacherLabel)) streamsWithTeacher++;
        }
        Set<String> assignedSubjects = new HashSet<String>();
        for (AssignmentRow assignment : ctx.input.assignments) {
            if (assignment.subjectId != null) {
                assignedSubjects.add(assignment.subjectId);
            }
        }
        int subjectsAssigned = 0;
        for (NamedRow subject : ctx.activeSubjects) {
            if (assignedSubjects.contains(subject.id)) subjectsAssigned++;
        }
        if (ctx.input.staff.isEmpty()) {
            return unavailable("21. Staff coverage",
                    "No staff directory is on this device.");
        }
        return tile("21. Staff coverage",
                activeStaff + " active",
                "Class teacher named for " + streamsWithTeacher + " of "
                        + streamsTotal + " stream(s) in scope; "
                        + subjectsAssigned + " of " + ctx.subjectCount
                        + " subjects have a synced assignment. See role "
                        + "coverage below.");
    }

    private static List<Tile> unavailableTiles() {
        List<Tile> tiles = new ArrayList<Tile>();
        tiles.add(unavailable("Fees interventions",
                "Unavailable: the portal has no fees module yet, so there "
                        + "is nothing to sync or compute offline."));
        tiles.add(unavailable("Mail follow-up",
                "Unavailable offline: the mail log is not synced to this "
                        + "device."));
        tiles.add(unavailable("Support and counselling cases",
                "Unavailable offline: support/emergency case records are "
                        + "not synced to this device."));
        return tiles;
    }

    // ------------------------------------------------------------------
    // Advanced insights (10)
    // ------------------------------------------------------------------

    private static List<Tile> insights(Result out, Context ctx) {
        List<Tile> tiles = new ArrayList<Tile>();
        Period previous = previousPeriod(ctx);
        Map<String, Double> previousAverages = previous == null
                ? null : learnerAverages(ctx, previous);
        Map<String, Double> currentAverages = new HashMap<String, Double>();
        for (LearnerSummary summary : ctx.summaries) {
            if (summary.average != null) {
                currentAverages.put(summary.learnerId, summary.average);
            }
        }
        String previousLabel = previous == null ? null : previous.label;

        tiles.add(dropTile("1. Biggest drop", ctx, previousAverages,
                currentAverages, previousLabel, true));
        tiles.add(dropTile("2. Most improved", ctx, previousAverages,
                currentAverages, previousLabel, false));
        tiles.add(subjectTrendTile(ctx, previous, previousLabel));
        tiles.add(streamGapTile(ctx));
        tiles.add(weakestCompletionTile(ctx));
        tiles.add(attendancePerformanceTile(out, ctx));
        int single = 0;
        int consistent = 0;
        LearnerSummary widest = null;
        double widestRange = -1;
        Map<String, double[]> subjectRanges = subjectRanges(ctx);
        for (LearnerSummary summary : ctx.summaries) {
            if (summary.subjectsBelowSupport == 1) single++;
            double[] range = subjectRanges.get(summary.learnerId);
            if (range != null && range[2] >= 2
                    && range[1] - range[0] > widestRange) {
                widestRange = range[1] - range[0];
                widest = summary;
            }
            if (range != null && ctx.subjectCount > 0
                    && summary.recordedSubjects * 2 >= ctx.subjectCount
                    && range[0] >= out.watchThreshold) {
                consistent++;
            }
        }
        tiles.add(tile("7. Single-subject weakness",
                Integer.toString(single),
                "Learners below " + fmt(out.supportThreshold)
                        + " in exactly one subject; targeted subject help "
                        + "may be enough."));
        tiles.add(tile("8. Consistent performers",
                Integer.toString(consistent),
                "Learners with at least half their subjects recorded and "
                        + "every recorded subject at or above "
                        + fmt(out.watchThreshold) + " (ME1 band)."));
        tiles.add(widest == null
                ? unavailable("9. Widest subject range",
                        "No learner in scope has marks in two or more "
                                + "subjects yet.")
                : tile("9. Widest subject range", fmt(widestRange),
                        widest.name + " (" + widest.classLabel + ") ranges "
                                + "widest between their weakest and "
                                + "strongest subject means."));
        tiles.add(smallestDropTile(ctx, previousAverages, currentAverages,
                previousLabel));
        return tiles;
    }

    private static final class Period {
        String yearId;
        String termId;
        String label;
    }

    /** Previous term in structure order, or null when not determinable. */
    private static Period previousPeriod(Context ctx) {
        if (ctx.scope.yearId == null || ctx.scope.termId == null) return null;
        List<NamedRow> years = new ArrayList<NamedRow>(ctx.input.years);
        Collections.sort(years, new Comparator<NamedRow>() {
            @Override public int compare(NamedRow a, NamedRow b) {
                return String.valueOf(a.name).compareTo(String.valueOf(b.name));
            }
        });
        List<NamedRow> terms = new ArrayList<NamedRow>(ctx.input.terms);
        Collections.sort(terms, new Comparator<NamedRow>() {
            @Override public int compare(NamedRow a, NamedRow b) {
                int bySort = a.sortOrder - b.sortOrder;
                return bySort != 0 ? bySort
                        : String.valueOf(a.name).compareTo(String.valueOf(b.name));
            }
        });
        int yearIndex = indexOf(years, ctx.scope.yearId);
        int termIndex = indexOf(terms, ctx.scope.termId);
        if (yearIndex < 0 || termIndex < 0 || terms.isEmpty()) return null;
        Period previous = new Period();
        if (termIndex > 0) {
            previous.yearId = ctx.scope.yearId;
            previous.termId = terms.get(termIndex - 1).id;
        } else if (yearIndex > 0) {
            previous.yearId = years.get(yearIndex - 1).id;
            previous.termId = terms.get(terms.size() - 1).id;
        } else {
            return null;
        }
        previous.label = joinLabels(
                name(names(ctx.input.terms), previous.termId, "Previous term"),
                name(names(ctx.input.years), previous.yearId, ""));
        return previous;
    }

    private static Map<String, Double> learnerAverages(Context ctx,
                                                       Period period) {
        Map<String, double[]> totals = new HashMap<String, double[]>();
        for (MarkRow mark : ctx.input.marks) {
            if (mark.score == null
                    || !ctx.interventionIds.contains(mark.learnerId)
                    || !matches(mark.yearId, period.yearId)
                    || !matches(mark.termId, period.termId)) continue;
            double[] agg = totals.get(mark.learnerId);
            if (agg == null) {
                agg = new double[2];
                totals.put(mark.learnerId, agg);
            }
            agg[0] += mark.score;
            agg[1]++;
        }
        Map<String, Double> averages = new HashMap<String, Double>();
        for (Map.Entry<String, double[]> entry : totals.entrySet()) {
            if (entry.getValue()[1] > 0) {
                averages.put(entry.getKey(),
                        entry.getValue()[0] / entry.getValue()[1]);
            }
        }
        return averages;
    }

    private static Tile dropTile(String title, Context ctx,
            Map<String, Double> previous, Map<String, Double> current,
            String previousLabel, boolean biggestDrop) {
        if (previous == null || previous.isEmpty()) {
            return unavailable(title,
                    "No earlier-period marks for this scope are on this "
                            + "device to compare with.");
        }
        LearnerRow best = null;
        double bestDelta = biggestDrop ? Double.MAX_VALUE : -Double.MAX_VALUE;
        int compared = 0;
        for (LearnerRow learner : ctx.intervention) {
            Double before = previous.get(learner.id);
            Double now = current.get(learner.id);
            if (before == null || now == null) continue;
            compared++;
            double delta = now - before;
            if (biggestDrop ? delta < bestDelta : delta > bestDelta) {
                bestDelta = delta;
                best = learner;
            }
        }
        if (best == null) {
            return unavailable(title,
                    "No learner in scope has marks in both periods.");
        }
        return tile(title, signed(bestDelta),
                best.name + " moved from " + fmt(previous.get(best.id))
                        + " in " + previousLabel + " to "
                        + fmt(current.get(best.id)) + " now (" + compared
                        + " learners compared).");
    }

    private static Tile smallestDropTile(Context ctx,
            Map<String, Double> previous, Map<String, Double> current,
            String previousLabel) {
        String title = "10. Smallest drop";
        if (previous == null || previous.isEmpty()) {
            return unavailable(title,
                    "No earlier-period marks for this scope are on this "
                            + "device to compare with.");
        }
        LearnerRow best = null;
        double bestDelta = -Double.MAX_VALUE;
        int dropped = 0;
        for (LearnerRow learner : ctx.intervention) {
            Double before = previous.get(learner.id);
            Double now = current.get(learner.id);
            if (before == null || now == null) continue;
            double delta = now - before;
            if (delta < 0) {
                dropped++;
                if (delta > bestDelta) {
                    bestDelta = delta;
                    best = learner;
                }
            }
        }
        if (best == null) {
            return tile(title, "None",
                    "No learner with marks in both periods dropped versus "
                            + previousLabel + ".");
        }
        return tile(title, signed(bestDelta),
                best.name + " had the smallest fall versus " + previousLabel
                        + "; " + dropped + " learner(s) dropped at all.");
    }

    private static Tile subjectTrendTile(Context ctx, Period previous,
                                         String previousLabel) {
        String title = "3. Subject trend";
        if (previous == null) {
            return unavailable(title,
                    "No earlier period is available for comparison.");
        }
        Map<String, Double> before = subjectMeansFor(ctx, previous);
        Map<String, Double> now = new HashMap<String, Double>();
        for (ParityAnalytics.GroupMean mean : groupMeans(
                ctx.interventionMarks, ctx.learnerById, ctx.subjectNames,
                GROUP_SUBJECT)) {
            if (mean.mean != null) now.put(mean.key, mean.mean);
        }
        String bestSubject = null;
        double bestDelta = 0;
        for (Map.Entry<String, Double> entry : now.entrySet()) {
            Double old = before.get(entry.getKey());
            if (old == null) continue;
            double delta = entry.getValue() - old;
            if (bestSubject == null
                    || Math.abs(delta) > Math.abs(bestDelta)) {
                bestSubject = entry.getKey();
                bestDelta = delta;
            }
        }
        if (bestSubject == null) {
            return unavailable(title,
                    "No subject has recorded marks in both periods.");
        }
        return tile(title, signed(bestDelta),
                name(ctx.subjectNames, bestSubject, "Subject")
                        + " moved most versus " + previousLabel + ", from "
                        + fmt(before.get(bestSubject)) + " to "
                        + fmt(now.get(bestSubject)) + ".");
    }

    private static Map<String, Double> subjectMeansFor(Context ctx,
                                                       Period period) {
        Map<String, double[]> totals = new HashMap<String, double[]>();
        for (MarkRow mark : ctx.input.marks) {
            if (mark.score == null
                    || !ctx.interventionIds.contains(mark.learnerId)
                    || !matches(mark.yearId, period.yearId)
                    || !matches(mark.termId, period.termId)) continue;
            double[] agg = totals.get(mark.subjectId);
            if (agg == null) {
                agg = new double[2];
                totals.put(mark.subjectId, agg);
            }
            agg[0] += mark.score;
            agg[1]++;
        }
        Map<String, Double> means = new HashMap<String, Double>();
        for (Map.Entry<String, double[]> entry : totals.entrySet()) {
            if (entry.getValue()[1] > 0) {
                means.put(entry.getKey(),
                        entry.getValue()[0] / entry.getValue()[1]);
            }
        }
        return means;
    }

    private static Tile streamGapTile(Context ctx) {
        List<ParityAnalytics.GroupMean> streams = groupMeans(
                ctx.interventionMarks, ctx.learnerById, ctx.streamNames,
                GROUP_STREAM, ctx.gradeNames);
        ParityAnalytics.GroupMean top = firstWithMean(streams);
        ParityAnalytics.GroupMean bottom = lastWithMean(streams);
        if (top == null || bottom == null || top == bottom) {
            return unavailable("4. Stream gap",
                    "Marks in at least two streams are needed.");
        }
        return tile("4. Stream gap", fmt(top.mean - bottom.mean),
                top.label + " " + fmt(top.mean) + " versus " + bottom.label
                        + " " + fmt(bottom.mean) + " in this scope.");
    }

    private static Tile weakestCompletionTile(Context ctx) {
        String title = "5. Mark-entry completion by subject";
        int expectedPerSubject = ctx.intervention.size() * ctx.examCount;
        if (expectedPerSubject <= 0 || ctx.activeSubjects.isEmpty()) {
            return unavailable(title, "No learners or subjects in scope.");
        }
        Map<String, Set<String>> recorded = new HashMap<String, Set<String>>();
        for (MarkRow mark : ctx.interventionMarks) {
            if (mark.score == null) continue;
            Set<String> keys = recorded.get(mark.subjectId);
            if (keys == null) {
                keys = new HashSet<String>();
                recorded.put(mark.subjectId, keys);
            }
            keys.add(mark.learnerId + "|" + mark.examId);
        }
        NamedRow weakest = null;
        int weakestRecorded = Integer.MAX_VALUE;
        for (NamedRow subject : ctx.activeSubjects) {
            Set<String> keys = recorded.get(subject.id);
            int count = keys == null ? 0 : keys.size();
            if (count < weakestRecorded) {
                weakestRecorded = count;
                weakest = subject;
            }
        }
        Integer percent = ParityAnalytics.completionPercent(
                weakestRecorded, expectedPerSubject);
        return tile(title, weakest.name,
                weakestRecorded + " of " + expectedPerSubject
                        + " expected scores recorded"
                        + (percent == null ? "" : " (" + percent + "%)")
                        + ", the lowest subject completion in scope.");
    }

    private static Tile attendancePerformanceTile(Result out, Context ctx) {
        String title = "6. Attendance and performance";
        double absentTotal = 0;
        int absentCount = 0;
        double otherTotal = 0;
        int otherCount = 0;
        for (LearnerSummary summary : ctx.summaries) {
            if (summary.average == null || summary.recordedDays == 0) continue;
            if (summary.absentDays >= 3) {
                absentTotal += summary.average;
                absentCount++;
            } else {
                otherTotal += summary.average;
                otherCount++;
            }
        }
        if (absentCount == 0 || otherCount == 0) {
            return unavailable(title,
                    "Needs learners with both marks and attendance in the "
                            + "frequently-absent and other groups; one "
                            + "group is empty on this device.");
        }
        return tile(title,
                fmt(absentTotal / absentCount) + " vs "
                        + fmt(otherTotal / otherCount),
                "Mean average of " + absentCount + " learner(s) absent on "
                        + "3+ recorded days versus " + otherCount
                        + " other learner(s) with marks and attendance. "
                        + "Association only, not a cause.");
    }

    /** learnerId -> [min subject mean, max subject mean, subject count] */
    private static Map<String, double[]> subjectRanges(Context ctx) {
        Map<String, Map<String, double[]>> perLearner =
                new HashMap<String, Map<String, double[]>>();
        for (MarkRow mark : ctx.interventionMarks) {
            if (mark.score == null) continue;
            Map<String, double[]> subjects = perLearner.get(mark.learnerId);
            if (subjects == null) {
                subjects = new HashMap<String, double[]>();
                perLearner.put(mark.learnerId, subjects);
            }
            double[] agg = subjects.get(mark.subjectId);
            if (agg == null) {
                agg = new double[2];
                subjects.put(mark.subjectId, agg);
            }
            agg[0] += mark.score;
            agg[1]++;
        }
        Map<String, double[]> ranges = new HashMap<String, double[]>();
        for (Map.Entry<String, Map<String, double[]>> entry
                : perLearner.entrySet()) {
            double min = Double.MAX_VALUE;
            double max = -Double.MAX_VALUE;
            for (double[] agg : entry.getValue().values()) {
                double mean = agg[0] / agg[1];
                min = Math.min(min, mean);
                max = Math.max(max, mean);
            }
            ranges.put(entry.getKey(),
                    new double[]{min, max, entry.getValue().size()});
        }
        return ranges;
    }

    // ------------------------------------------------------------------
    // Data quality + role coverage
    // ------------------------------------------------------------------

    private static List<Tile> dataQualityTiles(Result out, Context ctx) {
        List<Tile> tiles = new ArrayList<Tile>();
        int missingAdmission = 0;
        int missingGender = 0;
        int missingDob = 0;
        int withoutParent = 0;
        Map<String, Integer> nameCounts = new HashMap<String, Integer>();
        for (LearnerRow learner : ctx.scoped) {
            if (blank(learner.admissionNumber)) missingAdmission++;
            if (blank(learner.gender)) missingGender++;
            if (blank(learner.dateOfBirth)) missingDob++;
            if (!learner.hasParentLink) withoutParent++;
            String key = learner.name == null ? ""
                    : learner.name.trim().toLowerCase(Locale.US);
            if (!key.isEmpty()) {
                Integer count = nameCounts.get(key);
                nameCounts.put(key, count == null ? 1 : count + 1);
            }
        }
        int duplicateNames = 0;
        for (Integer count : nameCounts.values()) {
            if (count > 1) duplicateNames += count;
        }
        int subjectsNoMarks = 0;
        for (ParityAnalytics.GroupMean mean : out.subjectMeans) {
            if (mean.mean == null) subjectsNoMarks++;
        }
        Set<String> streamsWithLearners = new HashSet<String>();
        for (LearnerRow learner : ctx.input.learners) {
            if (learner.isActive()) streamsWithLearners.add(learner.streamId);
        }
        int emptyStreams = 0;
        int streamsInGrade = 0;
        for (NamedRow stream : ctx.input.streams) {
            if (!matches(stream.gradeId, ctx.scope.gradeId)) continue;
            streamsInGrade++;
            if (!streamsWithLearners.contains(stream.id)) emptyStreams++;
        }
        tiles.add(tile("Learners in scope", Integer.toString(out.learnerCount),
                "Active learners in " + out.scopeLabel + "; "
                        + out.archivedInScope + " archived in the same "
                        + "class scope are excluded."));
        tiles.add(tile("Missing admission number",
                Integer.toString(missingAdmission),
                "Active learners in scope without an admission number."));
        tiles.add(tile("Missing gender", Integer.toString(missingGender),
                "Active learners in scope without a recorded gender."));
        tiles.add(tile("Missing date of birth", Integer.toString(missingDob),
                "Active learners in scope without a date of birth."));
        tiles.add(tile("Duplicate names", Integer.toString(duplicateNames),
                "Learners in scope sharing a full name with another "
                        + "learner in scope."));
        tiles.add(tile("No parent link", Integer.toString(withoutParent),
                "Active learners in scope with no parent link on this "
                        + "device."));
        tiles.add(tile("Subjects with no marks",
                Integer.toString(subjectsNoMarks),
                "Of " + ctx.subjectCount + " subjects, none recorded in "
                        + "scope this period."));
        tiles.add(tile("Empty streams", Integer.toString(emptyStreams),
                "Of " + streamsInGrade + " stream(s) in the selected "
                        + "grade, none has an active learner on device."));
        tiles.add(tile("Orphan marks", Integer.toString(ctx.orphanPeriodMarks),
                "Marks this period whose learner is not on this device; "
                        + "excluded from every figure."));
        tiles.add(tile("Blank mark rows", Integer.toString(ctx.missingScoreRows),
                "Mark rows this period with no score; treated as missing, "
                        + "never zero."));
        tiles.add(tile("Sync waiting",
                Integer.toString(ctx.input.outboxPending
                        + ctx.input.outboxFailed),
                ctx.input.outboxPending + " waiting, "
                        + ctx.input.outboxFailed + " failed, "
                        + ctx.input.openConflicts + " open conflict(s), "
                        + ctx.input.pendingUploads
                        + " document upload(s) pending."));
        tiles.add(tile("Documents and timetable on device",
                ctx.input.documentsCount + " / " + ctx.input.timetableEntries,
                "Documents synced / timetable blocks synced. Timetable "
                        + "editing stays in the portal."));
        return tiles;
    }

    private static List<String> roleCoverageLines(Context ctx) {
        List<String> lines = new ArrayList<String>();
        if (ctx.input.staff.isEmpty()) {
            lines.add("No staff directory is on this device, so role "
                    + "coverage cannot be computed offline.");
            return lines;
        }
        Map<String, int[]> byRole = new LinkedHashMap<String, int[]>();
        Set<String> assignedStaff = new HashSet<String>();
        for (AssignmentRow assignment : ctx.input.assignments) {
            if (assignment.staffId != null) assignedStaff.add(assignment.staffId);
        }
        int deputies = 0;
        int activeWithoutAssignment = 0;
        for (StaffRow staff : ctx.input.staff) {
            String role = ParityAnalytics.roleLabel(staff.role);
            int[] counts = byRole.get(role);
            if (counts == null) {
                counts = new int[2];
                byRole.put(role, counts);
            }
            counts[1]++;
            if (staff.active) {
                counts[0]++;
                if (!assignedStaff.contains(staff.id)) {
                    activeWithoutAssignment++;
                }
            }
            if (staff.deputy) deputies++;
        }
        for (Map.Entry<String, int[]> entry : byRole.entrySet()) {
            lines.add(entry.getKey() + ": " + entry.getValue()[0]
                    + " active of " + entry.getValue()[1] + " on device");
        }
        lines.add("Deputies named: " + deputies);
        lines.add("Active staff with no synced assignment: "
                + activeWithoutAssignment + " of "
                + ctx.input.assignments.size() + " assignment record(s)");
        int streamsTotal = 0;
        int streamsWithTeacher = 0;
        for (NamedRow stream : ctx.input.streams) {
            streamsTotal++;
            if (!blank(stream.classTeacherLabel)) streamsWithTeacher++;
        }
        lines.add("Streams with a named class teacher: "
                + streamsWithTeacher + " of " + streamsTotal);
        return lines;
    }

    // ------------------------------------------------------------------
    // CSV export (same formula-injection guard as the marks sheet)
    // ------------------------------------------------------------------

    public static String toCsv(Result result) {
        StringBuilder csv = new StringBuilder();
        csv.append("Mukuyu Junior School - Overview and interventions\n");
        row(csv, "Scope", result.scopeLabel);
        row(csv, "Interventions scope", result.interventionScopeLabel);
        csv.append("\nSection,Measure,Value,Detail\n");
        row(csv, "KPI", "Learners in scope",
                Integer.toString(result.learnerCount), result.scopeLabel);
        row(csv, "KPI", "School mean", fmt(result.schoolMean),
                result.recordedMarks + " recorded marks, missing excluded");
        row(csv, "KPI", "Top class",
                result.topClassLabel == null ? "" : result.topClassLabel,
                fmt(result.topClassMean));
        row(csv, "KPI", "Top stream",
                result.topStreamLabel == null ? "" : result.topStreamLabel,
                fmt(result.topStreamMean));
        for (Tile tile : result.interventionTiles) {
            row(csv, "Interventions", tile.title,
                    tile.available ? tile.value : "Unavailable", tile.detail);
        }
        for (Tile tile : result.insights) {
            row(csv, "Advanced insights", tile.title,
                    tile.available ? tile.value : "Unavailable", tile.detail);
        }
        for (Tile tile : result.dataQualityTiles) {
            row(csv, "Data quality", tile.title, tile.value, tile.detail);
        }
        for (String line : result.roleCoverageLines) {
            row(csv, "Role coverage", line, "", "");
        }
        for (Tile tile : result.unavailableTiles) {
            row(csv, "Unavailable offline", tile.title, "Unavailable",
                    tile.detail);
        }
        csv.append("\nLearner,Class,Average,Band,Recorded subjects,"
                + "Expected subjects,Present days,Recorded days,"
                + "Weakest subject,Weakest subject mean,"
                + "Subjects below support\n");
        for (LearnerSummary summary : result.interventionLearners) {
            if (summary.average != null
                    && summary.average >= result.watchThreshold) continue;
            csv.append(csvCell(summary.name)).append(',')
                    .append(csvCell(summary.classLabel)).append(',')
                    .append(summary.average == null ? ""
                            : fmt(summary.average)).append(',')
                    .append(csvCell(summary.band)).append(',')
                    .append(summary.recordedSubjects).append(',')
                    .append(summary.expectedSubjects).append(',')
                    .append(summary.presentDays).append(',')
                    .append(summary.recordedDays).append(',')
                    .append(csvCell(summary.weakestSubject)).append(',')
                    .append(summary.weakestSubjectMean == null ? ""
                            : fmt(summary.weakestSubjectMean)).append(',')
                    .append(summary.subjectsBelowSupport).append('\n');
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

    // ------------------------------------------------------------------
    // Shared helpers
    // ------------------------------------------------------------------

    private static Tile tile(String title, String value, String detail) {
        return new Tile(title, value, detail, true);
    }

    private static Tile unavailable(String title, String detail) {
        return new Tile(title, "Unavailable", detail, false);
    }

    private static boolean matches(String value, String filter) {
        return filter == null || filter.equals(value);
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static Map<String, String> names(List<NamedRow> rows) {
        Map<String, String> map = new LinkedHashMap<String, String>();
        if (rows != null) {
            for (NamedRow row : rows) {
                if (row.id != null) map.put(row.id, row.name);
            }
        }
        return map;
    }

    private static String name(Map<String, String> map, String id,
                               String fallback) {
        if (id == null) return fallback;
        String value = map.get(id);
        return blank(value) ? fallback : value;
    }

    private static List<NamedRow> activeOrAll(List<NamedRow> rows) {
        List<NamedRow> active = new ArrayList<NamedRow>();
        if (rows != null) {
            for (NamedRow row : rows) if (row.active) active.add(row);
        }
        if (!active.isEmpty()) return active;
        return rows == null ? new ArrayList<NamedRow>()
                : new ArrayList<NamedRow>(rows);
    }

    private static double bandMin(List<MarksCalculator.Band> bands,
                                  String code, double fallback) {
        for (MarksCalculator.Band band : bands) {
            if (code.equals(band.code)) return band.minScore;
        }
        return fallback;
    }

    private static List<MarkRow> filterMarks(List<MarkRow> marks,
                                             Set<String> learnerIds) {
        List<MarkRow> out = new ArrayList<MarkRow>();
        for (MarkRow mark : marks) {
            if (learnerIds.contains(mark.learnerId)) out.add(mark);
        }
        return out;
    }

    private static Double meanOf(List<MarkRow> marks) {
        double total = 0;
        int count = 0;
        for (MarkRow mark : marks) {
            if (mark.score == null) continue;
            total += mark.score;
            count++;
        }
        return count == 0 ? null : total / count;
    }

    private static Double meanOfAgg(double[] agg) {
        return agg == null || agg[1] == 0 ? null : agg[0] / agg[1];
    }

    private static int distinctRecorded(List<MarkRow> marks) {
        Set<String> keys = new HashSet<String>();
        for (MarkRow mark : marks) {
            if (mark.score == null) continue;
            keys.add(mark.learnerId + "|" + mark.subjectId + "|"
                    + mark.examId);
        }
        return keys.size();
    }

    private static List<ParityAnalytics.GroupMean> groupMeans(
            List<MarkRow> marks, Map<String, LearnerRow> learnerById,
            Map<String, String> labels, int group) {
        return groupMeans(marks, learnerById, labels, group, null);
    }

    private static List<ParityAnalytics.GroupMean> groupMeans(
            List<MarkRow> marks, Map<String, LearnerRow> learnerById,
            Map<String, String> labels, int group,
            Map<String, String> gradeNames) {
        Map<String, ParityAnalytics.GroupMean> groups =
                new LinkedHashMap<String, ParityAnalytics.GroupMean>();
        Map<String, Double> totals = new LinkedHashMap<String, Double>();
        for (MarkRow mark : marks) {
            String key;
            String label;
            if (group == GROUP_SUBJECT) {
                key = mark.subjectId;
                label = name(labels, key, "Subject");
            } else if (group == GROUP_EXAM) {
                key = mark.examId;
                label = name(labels, key, "Exam");
            } else {
                LearnerRow learner = learnerById.get(mark.learnerId);
                if (learner == null) continue;
                key = group == GROUP_GRADE ? learner.gradeId
                        : learner.streamId;
                label = name(labels, key,
                        group == GROUP_GRADE ? "Grade" : "Stream");
                if (group == GROUP_STREAM && gradeNames != null) {
                    // Stream names repeat across grades (NORTH/SOUTH);
                    // prefix the grade so Top stream is unambiguous.
                    String grade = name(gradeNames, learner.gradeId, null);
                    if (grade != null && !label.startsWith(grade)) {
                        label = grade + " " + label;
                    }
                }
            }
            if (key == null) key = "";
            ParityAnalytics.GroupMean mean = groups.get(key);
            if (mean == null) {
                mean = new ParityAnalytics.GroupMean(key, label);
                groups.put(key, mean);
                totals.put(key, 0.0);
            }
            if (mark.score != null) {
                mean.recorded++;
                totals.put(key, totals.get(key) + mark.score);
            }
        }
        List<ParityAnalytics.GroupMean> out =
                new ArrayList<ParityAnalytics.GroupMean>(groups.values());
        for (ParityAnalytics.GroupMean mean : out) {
            mean.mean = mean.recorded == 0 ? null
                    : totals.get(mean.key) / mean.recorded;
        }
        Collections.sort(out, new Comparator<ParityAnalytics.GroupMean>() {
            @Override public int compare(ParityAnalytics.GroupMean a,
                                         ParityAnalytics.GroupMean b) {
                if (a.mean == null && b.mean == null) {
                    return labelOf(a).compareTo(labelOf(b));
                }
                if (a.mean == null) return 1;
                if (b.mean == null) return -1;
                int byMean = Double.compare(b.mean, a.mean);
                return byMean != 0 ? byMean
                        : labelOf(a).compareTo(labelOf(b));
            }
        });
        return out;
    }

    private static String labelOf(ParityAnalytics.GroupMean mean) {
        return mean.label == null ? "" : mean.label;
    }

    private static List<ParityAnalytics.GroupMean> withAllSubjects(
            List<ParityAnalytics.GroupMean> means, List<NamedRow> subjects) {
        Set<String> present = new HashSet<String>();
        for (ParityAnalytics.GroupMean mean : means) present.add(mean.key);
        List<ParityAnalytics.GroupMean> out =
                new ArrayList<ParityAnalytics.GroupMean>(means);
        for (NamedRow subject : subjects) {
            if (!present.contains(subject.id)) {
                out.add(new ParityAnalytics.GroupMean(
                        subject.id, subject.name));
            }
        }
        return out;
    }

    private static List<ParityAnalytics.GroupMean> meanByYear(
            Input input, Set<String> learnerIds,
            Map<String, String> yearNames) {
        Map<String, double[]> totals = new LinkedHashMap<String, double[]>();
        for (MarkRow mark : input.marks) {
            if (mark.score == null
                    || !learnerIds.contains(mark.learnerId)) continue;
            double[] agg = totals.get(mark.yearId);
            if (agg == null) {
                agg = new double[2];
                totals.put(mark.yearId, agg);
            }
            agg[0] += mark.score;
            agg[1]++;
        }
        List<ParityAnalytics.GroupMean> out =
                new ArrayList<ParityAnalytics.GroupMean>();
        for (Map.Entry<String, double[]> entry : totals.entrySet()) {
            ParityAnalytics.GroupMean mean = new ParityAnalytics.GroupMean(
                    entry.getKey(),
                    name(yearNames, entry.getKey(), "Year"));
            mean.recorded = (int) entry.getValue()[1];
            mean.mean = entry.getValue()[1] == 0 ? null
                    : entry.getValue()[0] / entry.getValue()[1];
            out.add(mean);
        }
        Collections.sort(out, new Comparator<ParityAnalytics.GroupMean>() {
            @Override public int compare(ParityAnalytics.GroupMean a,
                                         ParityAnalytics.GroupMean b) {
                return labelOf(a).compareTo(labelOf(b));
            }
        });
        return out;
    }

    private static Map<String, AttendanceAgg> attendanceByLearner(
            Input input) {
        Map<String, AttendanceAgg> map = new HashMap<String, AttendanceAgg>();
        for (AttendanceRow row : input.attendance) {
            AttendanceAgg agg = map.get(row.learnerId);
            if (agg == null) {
                agg = new AttendanceAgg();
                map.put(row.learnerId, agg);
            }
            agg.recorded++;
            String status = row.status == null ? ""
                    : row.status.trim().toLowerCase(Locale.US);
            if ("present".equals(status) || "late".equals(status)) {
                agg.present++;
            } else if ("absent".equals(status)) {
                agg.absent++;
            }
        }
        return map;
    }

    private static List<LearnerSummary> summaries(List<LearnerRow> learners,
            List<MarkRow> marks, Map<String, String> subjectNames,
            Map<String, String> gradeNames, Map<String, String> streamNames,
            List<MarksCalculator.Band> bands, int subjectCount,
            double supportThreshold,
            Map<String, AttendanceAgg> attendance) {
        Map<String, List<MarkRow>> byLearner =
                new HashMap<String, List<MarkRow>>();
        for (MarkRow mark : marks) {
            List<MarkRow> list = byLearner.get(mark.learnerId);
            if (list == null) {
                list = new ArrayList<MarkRow>();
                byLearner.put(mark.learnerId, list);
            }
            list.add(mark);
        }
        List<LearnerSummary> out = new ArrayList<LearnerSummary>();
        for (LearnerRow learner : learners) {
            LearnerSummary summary = new LearnerSummary();
            summary.learnerId = learner.id;
            summary.name = learner.name;
            summary.classLabel = joinLabels(
                    name(gradeNames, learner.gradeId, null),
                    name(streamNames, learner.streamId, null));
            summary.expectedSubjects = subjectCount;
            List<MarkRow> own = byLearner.get(learner.id);
            Map<String, double[]> subjectTotals =
                    new LinkedHashMap<String, double[]>();
            double total = 0;
            int count = 0;
            if (own != null) {
                for (MarkRow mark : own) {
                    if (mark.score == null) continue;
                    total += mark.score;
                    count++;
                    double[] agg = subjectTotals.get(mark.subjectId);
                    if (agg == null) {
                        agg = new double[2];
                        subjectTotals.put(mark.subjectId, agg);
                    }
                    agg[0] += mark.score;
                    agg[1]++;
                }
            }
            summary.recordedMarks = count;
            summary.recordedSubjects = subjectTotals.size();
            summary.average = count == 0 ? null : total / count;
            summary.band = MarksCalculator.gradeFor(summary.average, bands);
            for (Map.Entry<String, double[]> entry
                    : subjectTotals.entrySet()) {
                double mean = entry.getValue()[0] / entry.getValue()[1];
                if (mean < supportThreshold) summary.subjectsBelowSupport++;
                if (summary.weakestSubjectMean == null
                        || mean < summary.weakestSubjectMean) {
                    summary.weakestSubjectMean = mean;
                    summary.weakestSubject = name(subjectNames,
                            entry.getKey(), "Subject");
                }
            }
            AttendanceAgg agg = attendance.get(learner.id);
            if (agg != null) {
                summary.presentDays = agg.present;
                summary.absentDays = agg.absent;
                summary.recordedDays = agg.recorded;
            }
            out.add(summary);
        }
        return out;
    }

    private static Map<String, Integer> bandDistribution(
            List<LearnerSummary> summaries,
            List<MarksCalculator.Band> bands) {
        Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        for (MarksCalculator.Band band : bands) counts.put(band.code, 0);
        for (LearnerSummary summary : summaries) {
            if (summary.band == null) continue;
            Integer current = counts.get(summary.band);
            counts.put(summary.band, current == null ? 1 : current + 1);
        }
        return counts;
    }

    private static void sortByAverageDesc(List<LearnerSummary> summaries) {
        Collections.sort(summaries, new Comparator<LearnerSummary>() {
            @Override public int compare(LearnerSummary a,
                                         LearnerSummary b) {
                if (a.average == null && b.average == null) {
                    return nameOf(a).compareTo(nameOf(b));
                }
                if (a.average == null) return 1;
                if (b.average == null) return -1;
                int byAverage = Double.compare(b.average, a.average);
                return byAverage != 0 ? byAverage
                        : nameOf(a).compareTo(nameOf(b));
            }
        });
    }

    private static void sortByAverageAsc(List<LearnerSummary> summaries) {
        Collections.sort(summaries, new Comparator<LearnerSummary>() {
            @Override public int compare(LearnerSummary a,
                                         LearnerSummary b) {
                if (a.average == null && b.average == null) {
                    return nameOf(a).compareTo(nameOf(b));
                }
                if (a.average == null) return 1;
                if (b.average == null) return -1;
                int byAverage = Double.compare(a.average, b.average);
                return byAverage != 0 ? byAverage
                        : nameOf(a).compareTo(nameOf(b));
            }
        });
    }

    private static String nameOf(LearnerSummary summary) {
        return summary.name == null ? "" : summary.name;
    }

    private static List<LearnerSummary> firstWithAverage(
            List<LearnerSummary> summaries, int limit) {
        List<LearnerSummary> out = new ArrayList<LearnerSummary>();
        for (LearnerSummary summary : summaries) {
            if (summary.average != null && out.size() < limit) {
                out.add(summary);
            }
        }
        return out;
    }

    private static ParityAnalytics.GroupMean firstWithMean(
            List<ParityAnalytics.GroupMean> means) {
        if (means != null) {
            for (ParityAnalytics.GroupMean mean : means) {
                if (mean.mean != null) return mean;
            }
        }
        return null;
    }

    private static ParityAnalytics.GroupMean lastWithMean(
            List<ParityAnalytics.GroupMean> means) {
        ParityAnalytics.GroupMean last = null;
        if (means != null) {
            for (ParityAnalytics.GroupMean mean : means) {
                if (mean.mean != null) last = mean;
            }
        }
        return last;
    }

    private static int indexOf(List<NamedRow> rows, String id) {
        for (int i = 0; i < rows.size(); i++) {
            if (id != null && id.equals(rows.get(i).id)) return i;
        }
        return -1;
    }

    private static boolean isDoneStatus(String status) {
        if (status == null) return false;
        String value = status.trim().toLowerCase(Locale.US);
        return value.contains("done") || value.contains("submit")
                || value.contains("complete");
    }

    private static boolean isClosedStatus(String status) {
        if (status == null) return false;
        String value = status.trim().toLowerCase(Locale.US);
        return value.contains("closed") || value.contains("resolved")
                || value.contains("complete") || value.contains("cancel")
                || value.contains("replied") || value.contains("answered");
    }

    private static int openCount(Map<String, Integer> counts) {
        int open = 0;
        if (counts != null) {
            for (Map.Entry<String, Integer> entry : counts.entrySet()) {
                if (!isClosedStatus(entry.getKey())) open += entry.getValue();
            }
        }
        return open;
    }

    private static int totalCount(Map<String, Integer> counts) {
        int total = 0;
        if (counts != null) {
            for (Integer count : counts.values()) total += count;
        }
        return total;
    }

    private static String joinLabels(String... parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (blank(part)) continue;
            if (out.length() > 0) out.append(" \u00b7 ");
            out.append(part.trim());
        }
        return out.toString();
    }

    private static String joinComma(List<String> parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (out.length() > 0) out.append(", ");
            out.append(part);
        }
        return out.toString();
    }

    static String fmt(Double value) {
        return ParityAnalytics.formatMean(value);
    }

    private static String fmt(double value) {
        return ParityAnalytics.formatMean(value);
    }

    private static String signed(double value) {
        return (value > 0 ? "+" : "") + fmt(value);
    }
}
