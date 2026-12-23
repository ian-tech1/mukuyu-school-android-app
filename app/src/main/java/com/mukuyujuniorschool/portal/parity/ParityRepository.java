package com.mukuyujuniorschool.portal.parity;

import com.mukuyujuniorschool.portal.attendance.AttendanceCalculator;
import com.mukuyujuniorschool.portal.attendance.AttendanceRepository;
import com.mukuyujuniorschool.portal.marks.MarksCalculator;
import com.mukuyujuniorschool.portal.marks.MarksRepository;
import com.mukuyujuniorschool.portal.structured.AccountProfileEntity;
import com.mukuyujuniorschool.portal.structured.AssignmentEntity;
import com.mukuyujuniorschool.portal.structured.DailyAttendanceEntity;
import com.mukuyujuniorschool.portal.structured.ExamEntity;
import com.mukuyujuniorschool.portal.structured.GradeEntity;
import com.mukuyujuniorschool.portal.structured.LearnerEntity;
import com.mukuyujuniorschool.portal.structured.MarkEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.NotificationEntity;
import com.mukuyujuniorschool.portal.structured.ParentLinkEntity;
import com.mukuyujuniorschool.portal.structured.SchoolProfileEntity;
import com.mukuyujuniorschool.portal.structured.StaffDirectoryEntity;
import com.mukuyujuniorschool.portal.structured.StreamEntity;
import com.mukuyujuniorschool.portal.structured.SubjectEntity;
import com.mukuyujuniorschool.portal.structured.TermEntity;
import com.mukuyujuniorschool.portal.structured.AcademicYearEntity;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Room reads for the native parity screens. Everything here comes from
 * the account-scoped structured replica already on the device; there
 * is no timetable, newsletter, homework or events table in offline
 * sync yet, so those screens state that honestly instead of inventing
 * rows. Callers must run these off the main thread.
 */
public final class ParityRepository {
    private static final int PAGE = 20000;

    private final MukuyuNativeDatabase db;
    private final String accountId;
    private final String schoolId;

    public ParityRepository(MukuyuNativeDatabase db, String accountId,
                            String schoolId) {
        this.db = db;
        this.accountId = accountId;
        this.schoolId = schoolId == null ? "" : schoolId;
    }

    // ------------------------------------------------------------------
    // DTOs
    // ------------------------------------------------------------------

    public static final class Analysis {
        public String scopeLabel;
        public int learnerCount;
        public int subjectCount;
        public int recordedMarks;
        public int expectedMarks;
        public Double mean;
        public List<ParityAnalytics.GroupMean> subjectMeans;
        public List<ParityAnalytics.GroupMean> gradeMeans;
        public List<ParityAnalytics.GroupMean> streamMeans;
        public List<ParityAnalytics.GroupMean> genderMeans;
        public List<MarksCalculator.LearnerResult> topLearners;
        public Map<String, Integer> bandDistribution;
        public int incompleteLearners;
    }

    public static final class MarkList {
        public int learnerCount;
        public int subjectCount;
        public int recordedMarks;
        public int expectedMarks;
        public Double classMean;
        public List<MarksCalculator.LearnerResult> merit;
        public List<ParityAnalytics.GroupMean> subjectMeans;
    }

    public static final class Progress {
        public String learnerName;
        public String classLabel;
        public int recordedMarks;
        public Double overallMean;
        public List<ParityAnalytics.GroupMean> periodMeans;
        public List<ParityAnalytics.GroupMean> subjectMeans;
        public int attendancePresent;
        public int attendanceRecorded;
    }

    public static final class ResultRow {
        public String subjectName;
        public String periodLabel;
        public Double score;
        public String level;
    }

    public static final class Results {
        public String learnerName;
        public String classLabel;
        public Double mean;
        public List<ResultRow> rows = new ArrayList<ResultRow>();
        /** True when no learner is linked to this account on device. */
        public boolean noLinkedLearner;
    }

    public static final class StaffRow {
        public String fullName;
        public String roleLabel;
        public String title;
        public boolean active;
    }

    public static final class AssignmentRow {
        public String kind;
        public String label;
    }

    public static final class Services {
        public int learners;
        public int presentToday;
        public int markedToday;
        public int guardians;
        public int unreadNotifications;
    }

    public static final class SettingsInfo {
        public AccountProfileEntity profile;
        public SchoolProfileEntity school;
        public int learners;
        public int staff;
    }

    // ------------------------------------------------------------------
    // Screens
    // ------------------------------------------------------------------

    /**
     * Analysis for one year/term/exam. Scope is the selected grade
     * (all its streams) when a grade is chosen, otherwise the whole
     * school replica; grade ranking always covers every grade.
     */
    public Analysis analysis(String gradeId, String yearId, String termId,
                             String examId) {
        Reference ref = reference();
        List<LearnerEntity> learners = db.learnerDao()
                .learnersPage(accountId, PAGE, 0);
        Map<String, LearnerEntity> byId = learnerMap(learners);
        List<ParityAnalytics.Score> all = scores(
                db.marksDao().marksForPeriodExam(accountId, yearId, termId,
                        examId, PAGE, 0), ref, byId);
        List<ParityAnalytics.Score> scoped = new ArrayList<ParityAnalytics.Score>();
        Map<String, String> scopedNames = new LinkedHashMap<String, String>();
        for (LearnerEntity learner : learners) {
            if (gradeId == null || gradeId.equals(learner.gradeId)) {
                scopedNames.put(learner.id, learner.fullName);
            }
        }
        for (ParityAnalytics.Score score : all) {
            if (scopedNames.containsKey(score.learnerId)) scoped.add(score);
        }
        List<MarksCalculator.Band> bands = bands();
        List<MarksCalculator.LearnerResult> merit =
                ParityAnalytics.merit(scopedNames, scoped, bands);

        Analysis out = new Analysis();
        out.scopeLabel = gradeId == null ? "All grades"
                : name(ref.grades, gradeId, "Selected grade");
        out.learnerCount = scopedNames.size();
        out.subjectCount = ref.subjects.size();
        out.recordedMarks = ParityAnalytics.recordedCount(scoped);
        out.expectedMarks = out.learnerCount * out.subjectCount;
        List<Double> values = new ArrayList<Double>();
        for (ParityAnalytics.Score score : scoped) values.add(score.value);
        out.mean = ParityAnalytics.mean(values);
        out.subjectMeans = withAllSubjects(
                ParityAnalytics.subjectMeans(scoped), ref);
        out.gradeMeans = ParityAnalytics.gradeMeans(all);
        out.streamMeans = ParityAnalytics.streamMeans(all);
        out.genderMeans = ParityAnalytics.genderMeans(scoped);
        out.topLearners = new ArrayList<MarksCalculator.LearnerResult>();
        for (MarksCalculator.LearnerResult result : merit) {
            if (result.average != null && out.topLearners.size() < 5) {
                out.topLearners.add(result);
            }
        }
        out.bandDistribution = ParityAnalytics.bandDistribution(merit, bands);
        out.incompleteLearners = ParityAnalytics.incompleteLearners(
                merit, out.subjectCount);
        return out;
    }

    /** Class mark list (merit) for one stream and period/exam. */
    public MarkList markList(String gradeId, String streamId, String yearId,
                             String termId, String examId) {
        Reference ref = reference();
        List<LearnerEntity> roster = db.learnerDao().activeClassRosterPage(
                accountId, gradeId, streamId, PAGE, 0);
        Map<String, String> names = new LinkedHashMap<String, String>();
        for (LearnerEntity learner : roster) names.put(learner.id, learner.fullName);
        List<ParityAnalytics.Score> scoped = new ArrayList<ParityAnalytics.Score>();
        for (ParityAnalytics.Score score : scores(
                db.marksDao().marksForPeriodExam(accountId, yearId, termId,
                        examId, PAGE, 0), ref, learnerMap(roster))) {
            if (names.containsKey(score.learnerId)) scoped.add(score);
        }
        MarkList out = new MarkList();
        out.learnerCount = roster.size();
        out.subjectCount = ref.subjects.size();
        out.recordedMarks = ParityAnalytics.recordedCount(scoped);
        out.expectedMarks = out.learnerCount * out.subjectCount;
        out.merit = ParityAnalytics.merit(names, scoped, bands());
        out.classMean = MarksCalculator.classAverage(out.merit);
        out.subjectMeans = withAllSubjects(
                ParityAnalytics.subjectMeans(scoped), ref);
        return out;
    }

    /** One learner's progress across every synced term/exam. */
    public Progress progress(String learnerId) {
        Reference ref = reference();
        LearnerEntity learner = learnerId == null ? null
                : db.learnerDao().learner(accountId, learnerId);
        Progress out = new Progress();
        if (learner == null) return out;
        out.learnerName = learner.fullName;
        out.classLabel = classLabel(ref, learner);
        Map<String, LearnerEntity> byId = new LinkedHashMap<String, LearnerEntity>();
        byId.put(learner.id, learner);
        List<ParityAnalytics.Score> scores = scores(
                db.marksDao().marksForLearner(accountId, learnerId, PAGE, 0),
                ref, byId);
        out.recordedMarks = ParityAnalytics.recordedCount(scores);
        List<Double> values = new ArrayList<Double>();
        for (ParityAnalytics.Score score : scores) values.add(score.value);
        out.overallMean = ParityAnalytics.mean(values);
        out.periodMeans = ParityAnalytics.periodMeans(scores);
        out.subjectMeans = ParityAnalytics.subjectMeans(scores);
        for (DailyAttendanceEntity row : db.attendanceDao().forLearnerRange(
                accountId, learnerId, "0000-01-01", "9999-12-31")) {
            out.attendanceRecorded++;
            if (AttendanceCalculator.PRESENT.equals(row.status)
                    || AttendanceCalculator.LATE.equals(row.status)) {
                out.attendancePresent++;
            }
        }
        return out;
    }

    /**
     * My results for a family account: the learner linked to the
     * account profile, or the first parent-linked learner on device.
     */
    public Results results() {
        Reference ref = reference();
        Results out = new Results();
        String learnerId = null;
        AccountProfileEntity profile = db.accountDao().accountProfile(accountId);
        if (profile != null && profile.learnerId != null
                && !profile.learnerId.isEmpty()) {
            learnerId = profile.learnerId;
        } else {
            for (ParentLinkEntity link : db.learnerDao().parentLinks(accountId)) {
                if (link.learnerId != null && !link.learnerId.isEmpty()) {
                    learnerId = link.learnerId;
                    break;
                }
            }
        }
        LearnerEntity learner = learnerId == null ? null
                : db.learnerDao().learner(accountId, learnerId);
        if (learner == null) {
            out.noLinkedLearner = true;
            return out;
        }
        out.learnerName = learner.fullName;
        out.classLabel = classLabel(ref, learner);
        List<MarksCalculator.Band> bands = bands();
        List<Double> values = new ArrayList<Double>();
        for (MarkEntity mark : db.marksDao().marksForLearner(
                accountId, learnerId, PAGE, 0)) {
            ResultRow row = new ResultRow();
            row.subjectName = name(ref.subjects, mark.subjectId, "Subject");
            row.periodLabel = periodLabel(ref, mark);
            row.score = mark.score;
            row.level = MarksCalculator.gradeFor(mark.score, bands);
            out.rows.add(row);
            values.add(mark.score);
        }
        out.mean = ParityAnalytics.mean(values);
        return out;
    }

    public List<StaffRow> staff(String query) {
        String trimmed = query == null ? "" : query.trim();
        String pattern = "%" + trimmed.replace("\\", "\\\\")
                .replace("%", "\\%").replace("_", "\\_") + "%";
        List<StaffRow> out = new ArrayList<StaffRow>();
        for (StaffDirectoryEntity row : db.accountDao()
                .searchStaff(accountId, pattern, 500, 0)) {
            StaffRow staff = new StaffRow();
            staff.fullName = row.fullName;
            staff.roleLabel = ParityAnalytics.roleLabel(row.role);
            staff.title = row.title;
            staff.active = row.isActive;
            out.add(staff);
        }
        return out;
    }

    public List<NotificationEntity> notifications() {
        return db.accountDao().notificationsPage(accountId, 200, 0);
    }

    /** Teaching/class assignments synced for this account, labelled. */
    public List<AssignmentRow> assignments() {
        Reference ref = reference();
        List<AssignmentRow> out = new ArrayList<AssignmentRow>();
        for (AssignmentEntity row : db.accountDao()
                .assignmentsPage(accountId, 500, 0)) {
            AssignmentRow assignment = new AssignmentRow();
            assignment.kind = row.kind == null ? "" : row.kind;
            StringBuilder label = new StringBuilder();
            append(label, name(ref.grades, row.gradeId, null));
            append(label, name(ref.streams, row.streamId, null));
            append(label, name(ref.subjects, row.subjectId, null));
            assignment.label = label.length() == 0
                    ? "Whole school" : label.toString();
            out.add(assignment);
        }
        return out;
    }

    public Services services() {
        Services out = new Services();
        out.learners = db.learnerDao().learnerCount(accountId);
        String today = AttendanceRepository.todayNairobi();
        out.presentToday = db.attendanceDao()
                .countByDateStatus(accountId, today, AttendanceCalculator.PRESENT)
                + db.attendanceDao()
                .countByDateStatus(accountId, today, AttendanceCalculator.LATE);
        out.markedToday = db.attendanceDao().countByDate(accountId, today);
        out.guardians = db.learnerDao().guardiansPage(accountId, PAGE, 0).size();
        for (NotificationEntity row : notifications()) {
            if (!row.isRead) out.unreadNotifications++;
        }
        return out;
    }

    public SettingsInfo settings() {
        SettingsInfo out = new SettingsInfo();
        out.profile = db.accountDao().accountProfile(accountId);
        out.school = db.structureDao().schoolProfile(accountId);
        out.learners = db.learnerDao().learnerCount(accountId);
        out.staff = db.accountDao().searchStaff(accountId, "%", PAGE, 0).size();
        return out;
    }

    // ------------------------------------------------------------------
    // Reference data + conversion
    // ------------------------------------------------------------------

    private static final class Reference {
        final Map<String, String> grades = new LinkedHashMap<String, String>();
        final Map<String, String> streams = new LinkedHashMap<String, String>();
        final Map<String, String> subjects = new LinkedHashMap<String, String>();
        final Map<String, String> exams = new LinkedHashMap<String, String>();
        final Map<String, String> years = new LinkedHashMap<String, String>();
        final Map<String, String> terms = new LinkedHashMap<String, String>();
    }

    private Reference reference() {
        Reference ref = new Reference();
        for (GradeEntity row : db.structureDao().grades(accountId)) {
            ref.grades.put(row.id, row.name);
        }
        for (StreamEntity row : db.structureDao().streams(accountId)) {
            ref.streams.put(row.id, row.name);
        }
        for (SubjectEntity row : db.structureDao().subjectsPage(accountId, 500, 0)) {
            ref.subjects.put(row.id, row.name);
        }
        for (ExamEntity row : db.structureDao().exams(accountId)) {
            ref.exams.put(row.id, row.name);
        }
        for (AcademicYearEntity row : db.structureDao().years(accountId)) {
            ref.years.put(row.id, row.name);
        }
        for (TermEntity row : db.structureDao().terms(accountId)) {
            ref.terms.put(row.id, row.name);
        }
        return ref;
    }

    private List<MarksCalculator.Band> bands() {
        return new MarksRepository(db, accountId, schoolId).bands();
    }

    private List<ParityAnalytics.Score> scores(List<MarkEntity> marks,
            Reference ref, Map<String, LearnerEntity> learners) {
        List<ParityAnalytics.Score> out = new ArrayList<ParityAnalytics.Score>();
        for (MarkEntity mark : marks) {
            ParityAnalytics.Score score = new ParityAnalytics.Score(
                    mark.learnerId, mark.subjectId, mark.score);
            score.subjectName = name(ref.subjects, mark.subjectId, "Subject");
            score.periodLabel = periodLabel(ref, mark);
            LearnerEntity learner = learners.get(mark.learnerId);
            if (learner != null) {
                score.learnerName = learner.fullName;
                score.gradeId = learner.gradeId;
                score.gradeName = name(ref.grades, learner.gradeId, "Grade");
                score.streamId = learner.streamId;
                score.streamName = name(ref.streams, learner.streamId, null);
                score.gender = learner.gender;
            } else if (mark.gradeId != null) {
                score.gradeId = mark.gradeId;
                score.gradeName = name(ref.grades, mark.gradeId, "Grade");
                score.streamId = mark.streamId;
                score.streamName = name(ref.streams, mark.streamId, null);
            }
            out.add(score);
        }
        return out;
    }

    /** Subjects with no marks yet still appear, with a null mean. */
    private List<ParityAnalytics.GroupMean> withAllSubjects(
            List<ParityAnalytics.GroupMean> means, Reference ref) {
        Map<String, Boolean> present = new LinkedHashMap<String, Boolean>();
        for (ParityAnalytics.GroupMean mean : means) present.put(mean.key, true);
        List<ParityAnalytics.GroupMean> out =
                new ArrayList<ParityAnalytics.GroupMean>(means);
        for (Map.Entry<String, String> subject : ref.subjects.entrySet()) {
            if (!present.containsKey(subject.getKey())) {
                out.add(new ParityAnalytics.GroupMean(
                        subject.getKey(), subject.getValue()));
            }
        }
        return out;
    }

    private static Map<String, LearnerEntity> learnerMap(
            List<LearnerEntity> learners) {
        Map<String, LearnerEntity> map = new LinkedHashMap<String, LearnerEntity>();
        for (LearnerEntity learner : learners) map.put(learner.id, learner);
        return map;
    }

    private static String periodLabel(Reference ref, MarkEntity mark) {
        StringBuilder label = new StringBuilder();
        append(label, name(ref.terms, mark.termId, null));
        append(label, name(ref.years, mark.yearId, null));
        append(label, name(ref.exams, mark.examId, null));
        return label.length() == 0 ? "Recorded mark" : label.toString();
    }

    private static String classLabel(Reference ref, LearnerEntity learner) {
        StringBuilder label = new StringBuilder();
        append(label, name(ref.grades, learner.gradeId, null));
        append(label, name(ref.streams, learner.streamId, null));
        return label.toString();
    }

    private static String name(Map<String, String> map, String id,
                               String fallback) {
        if (id == null) return fallback;
        String value = map.get(id);
        return value == null || value.trim().isEmpty() ? fallback : value;
    }

    private static void append(StringBuilder out, String part) {
        if (part == null || part.trim().isEmpty()) return;
        if (out.length() > 0) out.append(" \u00b7 ");
        out.append(part.trim());
    }
}
