package com.mukuyujuniorschool.portal.reports;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure report-card calculations over an explicitly selected period,
 * mirroring the verified formulae (Phase 0 parity matrix section 4): missing marks are excluded, never counted as zero;
 * a subject average is the mean of that subject's recorded exam scores
 * in the period; avgTotal is the sum of subject averages; avgMean is
 * avgTotal divided by the number of subjects that have an average;
 * positions use competition ranking (1, 2, 2, 4) and overall/stream
 * "out of" counts include unscored learners, while subject-rank
 * "out of" counts only learners with a subject average (the verified
 * web inconsistency, replicated deliberately).
 *
 * CBC level is the grading-band code (seeded EE1 90, EE2 75, ME1 58,
 * ME2 41, AE1 31, AE2 21, BE1 11, BE2 1 when the device has no band
 * rows). Band lookup mirrors the web bandFor exactly, including its
 * fallback: a score below the lowest band still gets the lowest
 * band (level, points and remarks), so the offline card matches the
 * online card figure for figure. Points and head/class remarks come
 * from the band row when the replica carries them; seeded bands
 * carry the seeded online values.
 *
 * Positions and period averages are only computed when the caller
 * asserts the relevant cohort on this device is complete (stream
 * and/or whole grade). A parent device holds only linked children, so
 * a "position" computed there would be false; it is omitted with an
 * explanatory note instead. No Android dependencies: JVM unit-tested.
 */
public final class ReportCalculator {
    /** Float-noise tie tolerance for competition positions. */
    static final double TIE_EPSILON = 1e-9;

    private ReportCalculator() { }

    public static final class Band {
        public final String code;
        public final double minScore;
        /** Subject remark/descriptor, or null. */
        public final String remark;
        /** Band points, or null when the replica does not carry them. */
        public final Integer points;
        public final String headRemark;
        public final String classRemark;
        public Band(String code, double minScore, String remark) {
            this(code, minScore, remark, null, null, null);
        }
        public Band(String code, double minScore, String remark,
                    Integer points, String headRemark, String classRemark) {
            this.code = code;
            this.minScore = minScore;
            this.remark = remark;
            this.points = points;
            this.headRemark = headRemark;
            this.classRemark = classRemark;
        }
    }

    public static final class Subject {
        public final String id;
        public final String name;
        public String shortName;
        public String initials;
        public Subject(String id, String name) { this.id = id; this.name = name; }
    }

    public static final class Exam {
        public final String id;
        public final String name;
        public Exam(String id, String name) { this.id = id; this.name = name; }
    }

    public static final class Learner {
        public String id;
        public String fullName;
        public String admissionNumber;
        public String gender;
        public String gradeId;
        public String gradeName;
        public String streamId;
        public String streamName;
        /** Roll number as synced (may be null); ordering only. */
        public String roll;
    }

    public static final class Mark {
        public final String learnerId;
        public final String subjectId;
        public final String examId;
        /** Null when missing/absent/excused; never a stored zero for missing. */
        public final Double score;
        public final String status;
        public Mark(String learnerId, String subjectId, String examId,
                    Double score, String status) {
            this.learnerId = learnerId;
            this.subjectId = subjectId;
            this.examId = examId;
            this.score = score;
            this.status = status;
        }
    }

    public static final class SubjectResult {
        public Subject subject;
        /** Aligned with the period's exam list; null = no recorded mark. */
        public final List<Double> scores = new ArrayList<Double>();
        public final List<String> statuses = new ArrayList<String>();
        public Double average;
        public String level;
        /** Band points for the subject average, or null. */
        public Integer points;
        public String remark;
        /** Band subject remark (online cell.remark) and teacher custom
         *  remark, kept separate: the card shows the custom one only
         *  when the profile switch is on (remarkBody online). */
        public String autoRemark;
        public String customRemark;
        /** Competition position within the stream; null if unavailable/unscored. */
        public Integer subjectPosition;
        /** Learners in the stream with a subject average (parity rule). */
        public int subjectOutOf;
    }

    public static final class LearnerReport {
        public Learner learner;
        public final List<SubjectResult> subjects = new ArrayList<SubjectResult>();
        /** Per-exam total/mean over recorded marks, aligned with exams. */
        public final List<Double> examTotals = new ArrayList<Double>();
        public final List<Double> examMeans = new ArrayList<Double>();
        public double avgTotal;
        public Double avgMean;
        public String overallLevel;
        public String overallRemark;
        public int recordedSubjectCount;
        public int recordedMarkCount;
        public Integer streamPosition;
        public int streamOutOf;
        public Integer gradePosition;
        public int gradeOutOf;
        /** Sum of subject points; null when no subject has points. */
        public Integer totalPoints;
        /** Band remarks for the overall level (online head/class remark). */
        public String headRemark;
        public String classRemark;
        /** Per-exam positions aligned with exams (online byExam /
         *  streamByExam / genderByExam); null entry = unranked or the
         *  cohort completeness for that scope was not asserted. */
        public final List<Integer> examPositions = new ArrayList<Integer>();
        public int examOutOf;
        public final List<Integer> streamExamPositions = new ArrayList<Integer>();
        public int streamExamOutOf;
        public final List<Integer> genderExamPositions = new ArrayList<Integer>();
        public int genderExamOutOf;
        public String classTeacherNote;
        public String headTeacherNote;
        /** Days present / expected (attendance prints as a fraction,
         *  never a percentage) and conduct, from term notes. */
        public Integer daysPresent;
        public Integer daysExpected;
        public String conduct;
    }

    private static Integer parseIntOrNull(String value) {
        if (value == null || value.isEmpty()) return null;
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public static final class ClassReport {
        /** Roster order: full name, then learner id (stable). */
        public final List<LearnerReport> learners = new ArrayList<LearnerReport>();
        public final List<Exam> exams = new ArrayList<Exam>();
        public final List<Subject> subjects = new ArrayList<Subject>();
        /** Mean avgMean over the whole stream cohort; null if not complete. */
        public Double streamPeriodAverage;
        /** Mean avgMean over the whole grade cohort; null if not complete. */
        public Double gradePeriodAverage;
        public boolean streamPositionsAvailable;
        public boolean gradePositionsAvailable;
        public int cohortSize;

        public LearnerReport forLearner(String learnerId) {
            for (LearnerReport report : learners) {
                if (report.learner.id.equals(learnerId)) return report;
            }
            return null;
        }
    }

    /**
     * Seeded bands (mukuyujs migration 0002), used only when the
     * device has no grading-band rows. Points and remarks are the
     * seeded online values so a card from seeded bands still matches
     * a card from the seeded online database.
     */
    public static List<Band> seededBands() {
        List<Band> bands = new ArrayList<Band>();
        bands.add(new Band("EE1", 90, "Exceptional; Exceeds expectations", 8,
                "Excellent-you are on track", "Excellent"));
        bands.add(new Band("EE2", 75, "Very strong performance", 7,
                "Very good-keep up the momentum",
                "Good performance-keep improving"));
        bands.add(new Band("ME1", 58, "Solid understanding", 6,
                "Good performance-keep improving", "Keep aiming higher"));
        bands.add(new Band("ME2", 41, "Partial achievement", 5,
                "Fair performance-good effort",
                "You are capable of doing better"));
        bands.add(new Band("AE1", 31, "Limited achievement", 4,
                "Below your limits- put in more efforts", "Work harder"));
        bands.add(new Band("AE2", 21, "Very limited", 3,
                "Below average-focus on understanding concepts", "Aim higher"));
        bands.add(new Band("BE1", 11, "Poor performance", 2,
                "Minimal achievements-work on basics", "Aim higher"));
        bands.add(new Band("BE2", 1, "Extremely weak", 1,
                "Below average-focus on understanding concepts",
                "Focus on the basics"));
        return bands;
    }

    /** Web bandFor: highest band at or below the score, else the
     *  lowest band (never null for a recorded score). */
    public static Band bandFor(Double score, List<Band> bands) {
        if (score == null || bands == null || bands.isEmpty()
                || score.isNaN()) {
            return null;
        }
        Band best = null;
        Band lowest = null;
        for (Band band : bands) {
            if (lowest == null || band.minScore < lowest.minScore) {
                lowest = band;
            }
            if (score + 1e-9 >= band.minScore
                    && (best == null || band.minScore > best.minScore)) {
                best = band;
            }
        }
        return best != null ? best : lowest;
    }

    /**
     * Build reports for a whole cohort. {@code cohort} is every learner
     * the positions/averages are computed over (for a class report, the
     * grade cohort; rendering may be a subset). Subject remarks are
     * keyed {@code learnerId|subjectId}; notes by learnerId as
     * {@code [classTeacherNote, headTeacherNote]}.
     */
    public static ClassReport build(List<Subject> subjects, List<Exam> exams,
                                    List<Band> bands, List<Learner> cohort,
                                    List<Mark> marks,
                                    Map<String, String> subjectRemarks,
                                    Map<String, String[]> termNotes,
                                    boolean streamCohortComplete,
                                    boolean gradeCohortComplete)
            throws ReportUnavailableException {
        if (subjects == null || subjects.isEmpty()) {
            throw new ReportUnavailableException(
                    "No subjects are saved on this device yet, so a report "
                            + "card cannot be generated. Sync first, then try again.");
        }
        if (exams == null || exams.isEmpty()) {
            throw new ReportUnavailableException(
                    "Choose at least one exam for the report.");
        }
        if (bands == null || bands.isEmpty()) {
            throw new ReportUnavailableException(
                    "Grading bands are not saved on this device yet, so "
                            + "CBC levels cannot be shown. Sync first, then try again.");
        }
        if (cohort == null || cohort.isEmpty()) {
            throw new ReportUnavailableException(
                    "No learners for this class are saved on this device yet.");
        }

        Set<String> subjectIds = new HashSet<String>();
        for (Subject subject : subjects) subjectIds.add(subject.id);
        Map<String, Integer> examIndex = new HashMap<String, Integer>();
        for (int i = 0; i < exams.size(); i++) examIndex.put(exams.get(i).id, i);
        Set<String> learnerIds = new HashSet<String>();
        for (Learner learner : cohort) learnerIds.add(learner.id);

        // learnerId|subjectId -> per-exam mark; duplicates are corrupt data.
        Map<String, Mark[]> cells = new HashMap<String, Mark[]>();
        if (marks != null) {
            for (Mark mark : marks) {
                if (!learnerIds.contains(mark.learnerId)
                        || !subjectIds.contains(mark.subjectId)
                        || !examIndex.containsKey(mark.examId)) {
                    continue;
                }
                if (mark.score != null && (mark.score.isNaN()
                        || mark.score < 0 || mark.score > 100)) {
                    throw new ReportUnavailableException(
                            "A saved mark is outside 0 to 100, so this report "
                                    + "cannot be generated until the record is corrected.");
                }
                String key = mark.learnerId + "|" + mark.subjectId;
                Mark[] row = cells.get(key);
                if (row == null) {
                    row = new Mark[exams.size()];
                    cells.put(key, row);
                }
                int index = examIndex.get(mark.examId);
                if (row[index] != null) {
                    throw new ReportUnavailableException(
                            "Duplicate marks are saved for one subject and exam, "
                                    + "so this report cannot be generated until "
                                    + "the records are corrected.");
                }
                row[index] = mark;
            }
        }

        List<Learner> roster = new ArrayList<Learner>(cohort);
        Collections.sort(roster, new Comparator<Learner>() {
            @Override public int compare(Learner a, Learner b) {
                int byName = String.valueOf(a.fullName)
                        .compareToIgnoreCase(String.valueOf(b.fullName));
                return byName != 0 ? byName : a.id.compareTo(b.id);
            }
        });

        ClassReport report = new ClassReport();
        report.exams.addAll(exams);
        report.subjects.addAll(subjects);
        report.cohortSize = roster.size();
        report.streamPositionsAvailable = streamCohortComplete;
        report.gradePositionsAvailable = gradeCohortComplete;

        for (Learner learner : roster) {
            LearnerReport learnerReport = new LearnerReport();
            learnerReport.learner = learner;
            double[] examTotals = new double[exams.size()];
            int[] examCounts = new int[exams.size()];
            for (Subject subject : subjects) {
                SubjectResult result = new SubjectResult();
                result.subject = subject;
                Mark[] row = cells.get(learner.id + "|" + subject.id);
                double sum = 0;
                int count = 0;
                for (int i = 0; i < exams.size(); i++) {
                    Mark mark = row == null ? null : row[i];
                    Double score = mark == null ? null : mark.score;
                    result.scores.add(score);
                    result.statuses.add(mark == null ? null : mark.status);
                    if (score != null) {
                        sum += score;
                        count++;
                        examTotals[i] += score;
                        examCounts[i]++;
                    }
                }
                result.average = count == 0 ? null : sum / count;
                Band band = bandFor(result.average, bands);
                result.level = band == null ? null : band.code;
                result.points = band == null ? null : band.points;
                String custom = subjectRemarks == null ? null
                        : subjectRemarks.get(learner.id + "|" + subject.id);
                result.autoRemark = band == null ? null : band.remark;
                result.customRemark = custom;
                result.remark = custom != null && !custom.trim().isEmpty()
                        ? custom : result.autoRemark;
                learnerReport.subjects.add(result);
                if (result.average != null) {
                    learnerReport.avgTotal += result.average;
                    learnerReport.recordedSubjectCount++;
                }
                learnerReport.recordedMarkCount += count;
            }
            for (int i = 0; i < exams.size(); i++) {
                learnerReport.examTotals.add(
                        examCounts[i] == 0 ? null : examTotals[i]);
                learnerReport.examMeans.add(
                        examCounts[i] == 0 ? null : examTotals[i] / examCounts[i]);
            }
            learnerReport.avgMean = learnerReport.recordedSubjectCount == 0
                    ? null
                    : learnerReport.avgTotal / learnerReport.recordedSubjectCount;
            Band overall = bandFor(learnerReport.avgMean, bands);
            learnerReport.overallLevel = overall == null ? null : overall.code;
            learnerReport.overallRemark = overall == null ? null : overall.remark;
            learnerReport.headRemark = overall == null ? null : overall.headRemark;
            learnerReport.classRemark = overall == null ? null : overall.classRemark;
            Integer totalPoints = null;
            for (SubjectResult subject : learnerReport.subjects) {
                if (subject.points != null) {
                    totalPoints = (totalPoints == null ? 0 : totalPoints)
                            + subject.points;
                }
            }
            learnerReport.totalPoints = totalPoints;
            String[] notes = termNotes == null ? null : termNotes.get(learner.id);
            if (notes != null) {
                learnerReport.classTeacherNote = notes.length > 0 ? notes[0] : null;
                learnerReport.headTeacherNote = notes.length > 1 ? notes[1] : null;
                learnerReport.daysPresent = notes.length > 2
                        ? parseIntOrNull(notes[2]) : null;
                learnerReport.daysExpected = notes.length > 3
                        ? parseIntOrNull(notes[3]) : null;
                learnerReport.conduct = notes.length > 4 ? notes[4] : null;
            }
            report.learners.add(learnerReport);
        }

        // Period averages over the FULL cohort and FULL period, never a page.
        if (gradeCohortComplete) {
            report.gradePeriodAverage = meanAvgMean(report.learners);
        }
        // Stream average is per-stream; a single-stream render uses its own.
        // With several streams present there is no single stream average.
        Set<String> streamIds = new HashSet<String>();
        for (LearnerReport learnerReport : report.learners) {
            streamIds.add(learnerReport.learner.streamId);
        }
        if (streamCohortComplete && streamIds.size() == 1) {
            report.streamPeriodAverage = meanAvgMean(report.learners);
        }

        if (gradeCohortComplete) {
            Map<String, Integer> positions = competitionPositions(report.learners, null);
            for (LearnerReport learnerReport : report.learners) {
                learnerReport.gradePosition = positions.get(learnerReport.learner.id);
                learnerReport.gradeOutOf = report.learners.size();
            }
        }
        if (streamCohortComplete) {
            for (String streamId : streamIds) {
                List<LearnerReport> inStream = new ArrayList<LearnerReport>();
                for (LearnerReport learnerReport : report.learners) {
                    if (streamId == null
                            ? learnerReport.learner.streamId == null
                            : streamId.equals(learnerReport.learner.streamId)) {
                        inStream.add(learnerReport);
                    }
                }
                Map<String, Integer> positions =
                        competitionPositions(inStream, null);
                for (LearnerReport learnerReport : inStream) {
                    learnerReport.streamPosition =
                            positions.get(learnerReport.learner.id);
                    learnerReport.streamOutOf = inStream.size();
                }
                // Subject positions within the stream; outOf = scored only.
                for (int s = 0; s < subjects.size(); s++) {
                    List<LearnerReport> scored = new ArrayList<LearnerReport>();
                    for (LearnerReport learnerReport : inStream) {
                        if (learnerReport.subjects.get(s).average != null) {
                            scored.add(learnerReport);
                        }
                    }
                    Map<String, Integer> subjectPositions =
                            competitionPositions(scored, Integer.valueOf(s));
                    for (LearnerReport learnerReport : inStream) {
                        SubjectResult result = learnerReport.subjects.get(s);
                        result.subjectPosition =
                                subjectPositions.get(learnerReport.learner.id);
                        result.subjectOutOf = scored.size();
                    }
                }
            }
        }
        // Per-exam positions (online decorate): grade by exam mean,
        // stream by exam mean, gender (within the grade cohort) by
        // exam mean. Competition ranking; outOf counts the whole
        // group including unscored learners.
        for (LearnerReport learnerReport : report.learners) {
            for (int i = 0; i < exams.size(); i++) {
                learnerReport.examPositions.add(null);
                learnerReport.streamExamPositions.add(null);
                learnerReport.genderExamPositions.add(null);
            }
        }
        if (gradeCohortComplete) {
            for (int i = 0; i < exams.size(); i++) {
                Map<String, Integer> positions =
                        competitionPositions(report.learners, null, i);
                for (LearnerReport learnerReport : report.learners) {
                    learnerReport.examPositions.set(i,
                            positions.get(learnerReport.learner.id));
                    learnerReport.examOutOf = report.learners.size();
                }
            }
            Set<String> genders = new HashSet<String>();
            for (LearnerReport learnerReport : report.learners) {
                genders.add(learnerReport.learner.gender);
            }
            for (String gender : genders) {
                List<LearnerReport> group = new ArrayList<LearnerReport>();
                for (LearnerReport learnerReport : report.learners) {
                    if (gender == null
                            ? learnerReport.learner.gender == null
                            : gender.equals(learnerReport.learner.gender)) {
                        group.add(learnerReport);
                    }
                }
                for (int i = 0; i < exams.size(); i++) {
                    Map<String, Integer> positions =
                            competitionPositions(group, null, i);
                    for (LearnerReport learnerReport : group) {
                        learnerReport.genderExamPositions.set(i,
                                positions.get(learnerReport.learner.id));
                        learnerReport.genderExamOutOf = group.size();
                    }
                }
            }
        }
        if (streamCohortComplete) {
            for (String streamId : streamIds) {
                List<LearnerReport> inStream = new ArrayList<LearnerReport>();
                for (LearnerReport learnerReport : report.learners) {
                    if (streamId == null
                            ? learnerReport.learner.streamId == null
                            : streamId.equals(learnerReport.learner.streamId)) {
                        inStream.add(learnerReport);
                    }
                }
                for (int i = 0; i < exams.size(); i++) {
                    Map<String, Integer> positions =
                            competitionPositions(inStream, null, i);
                    for (LearnerReport learnerReport : inStream) {
                        learnerReport.streamExamPositions.set(i,
                                positions.get(learnerReport.learner.id));
                        learnerReport.streamExamOutOf = inStream.size();
                    }
                }
            }
        }
        return report;
    }

    private static Double meanAvgMean(List<LearnerReport> learners) {
        double sum = 0;
        int count = 0;
        for (LearnerReport learner : learners) {
            if (learner.avgMean != null) {
                sum += learner.avgMean;
                count++;
            }
        }
        return count == 0 ? null : sum / count;
    }

    /**
     * Competition ranking (1, 2, 2, 4) descending. When subjectIndex is
     * null ranks by avgMean, otherwise by that subject's average.
     * Unscored learners get no position (absent from the map).
     */
    private static Map<String, Integer> competitionPositions(
            List<LearnerReport> learners, final Integer subjectIndex) {
        return competitionPositions(learners, subjectIndex, -1);
    }

    private static Map<String, Integer> competitionPositions(
            List<LearnerReport> learners, final Integer subjectIndex,
            final int examIndex) {
        List<LearnerReport> ranked = new ArrayList<LearnerReport>();
        for (LearnerReport learner : learners) {
            if (valueOf(learner, subjectIndex, examIndex) != null) ranked.add(learner);
        }
        Collections.sort(ranked, new Comparator<LearnerReport>() {
            @Override public int compare(LearnerReport a, LearnerReport b) {
                double diff = valueOf(b, subjectIndex, examIndex)
                        - valueOf(a, subjectIndex, examIndex);
                int byValue = Math.abs(diff) <= TIE_EPSILON ? 0
                        : (diff > 0 ? 1 : -1);
                // Tie display order: learner id lexicographic (parity).
                return byValue != 0 ? byValue
                        : a.learner.id.compareTo(b.learner.id);
            }
        });
        Map<String, Integer> positions = new HashMap<String, Integer>();
        int position = 0;
        Double previous = null;
        for (int i = 0; i < ranked.size(); i++) {
            Double value = valueOf(ranked.get(i), subjectIndex, examIndex);
            if (previous == null || Math.abs(value - previous) > TIE_EPSILON) {
                position = i + 1;
                previous = value;
            }
            positions.put(ranked.get(i).learner.id, position);
        }
        return positions;
    }

    private static Double valueOf(LearnerReport learner, Integer subjectIndex,
                                  int examIndex) {
        if (examIndex >= 0) return learner.examMeans.get(examIndex);
        return subjectIndex == null
                ? learner.avgMean
                : learner.subjects.get(subjectIndex).average;
    }
}
