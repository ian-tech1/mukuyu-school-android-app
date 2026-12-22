package com.mukuyujuniorschool.portal.reports;

import android.database.Cursor;
import com.mukuyujuniorschool.portal.structured.AcademicYearEntity;
import com.mukuyujuniorschool.portal.structured.AccountProfileEntity;
import com.mukuyujuniorschool.portal.structured.ExamEntity;
import com.mukuyujuniorschool.portal.structured.GradeEntity;
import com.mukuyujuniorschool.portal.structured.GradingBandEntity;
import com.mukuyujuniorschool.portal.structured.LearnerEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.ParentLinkEntity;
import com.mukuyujuniorschool.portal.structured.SchoolProfileEntity;
import com.mukuyujuniorschool.portal.structured.StreamEntity;
import com.mukuyujuniorschool.portal.structured.SubjectEntity;
import com.mukuyujuniorschool.portal.structured.MarkEntity;
import com.mukuyujuniorschool.portal.structured.AssignmentEntity;
import com.mukuyujuniorschool.portal.structured.StaffDirectoryEntity;
import com.mukuyujuniorschool.portal.structured.TermEntity;
import com.mukuyujuniorschool.portal.structured.LearnerTermNoteEntity;
import com.mukuyujuniorschool.portal.sync.OutboxWriter;
import com.mukuyujuniorschool.portal.sync.SyncEntityRegistry;
import com.mukuyujuniorschool.portal.sync.SyncTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds report-card data from the structured Room database for an
 * explicitly selected period. Every missing prerequisite (year, term,
 * exam, subjects, learner, roster) is a ReportUnavailableException
 * with a human message; this class never substitutes another period
 * and never returns a partial report disguised as complete.
 *
 * Role scoping mirrors the parity matrix: staff may report on the
 * learners on this device; a parent only their linked children; a
 * student only themselves; whole-class reports are staff-only.
 * Positions/period averages additionally require the caller to assert
 * cohort completeness (from the bootstrap manifest): a parent device
 * cannot prove a class position, so it is omitted, not estimated.
 * Flag-gated/inert by default (ReportFlags).
 */
public final class ReportRepository {
    public static final class Options {
        /** Caller asserts every learner in the stream is on this device. */
        public boolean streamCohortComplete;
        /** Caller asserts every learner in the grade is on this device. */
        public boolean gradeCohortComplete;
        /** When set, the stream roster must match exactly or no report. */
        public Integer expectedStreamRosterCount;
        /** Human label printed in the footer, supplied by the caller. */
        public String generatedAtLabel;
    }

    public static final class Branding {
        public String schoolName = "Mukuyu Junior School";
        public String motto;
        public String address;
        public String phone;
        public String email;
        // Online letterhead fields. The sync registry carries poBox,
        // vision and mission, but RowApplier currently stores only
        // poBox (as address); vision/mission stay empty until the
        // structured schema grows those columns.
        public String poBox;
        public String vision;
        public String mission;
        public boolean showRemarks = true;
        public boolean showPositions = true;
        public boolean showChart = true;
        public boolean showSubjectRank = true;
        public boolean showSubjectTeacherInitials = true;
        /** Legacy report cards showed available teacher initials by default. */
        public boolean showTeacherInitials = true;
        public boolean showMarkLevels = true;
        public boolean showMarkPoints;
        public int reportExamCount;
        public String reportMarksColor;
        public String reportTotalMarksColor;
        public String reportPointsColor;
        public String reportLevelsColor;
        public String reportPositionColor;
        public String reportCatPositionColor;
        public String headTeacher;
        public String dos;
        public String location;
        public String catNote;
        public String reportTitle;
        public String closingDate;
        public String openingDate;
        public String classTeacherLabel;
        /** Synced staff initials for the class teacher, when the
         *  assignment + staff directory identify them. */
        public String classTeacherInitials;
        /** learnerId -> KJSEA pathway estimate (absent when no data). */
        public final java.util.Map<String, PathwayCalculator.Estimate>
                pathwayByLearner =
                new java.util.LinkedHashMap<String, PathwayCalculator.Estimate>();
    }

    public static final class Bundle {
        public ReportCalculator.ClassReport report;
        /** Learners to render (one for individual, roster for class). */
        public final List<ReportCalculator.LearnerReport> toRender =
                new ArrayList<ReportCalculator.LearnerReport>();
        public Branding branding = new Branding();
        public String periodLabel = "";
        /** Card title (term_dates reportTitle online; not stored in
         *  the replica yet, so the grade/profile title is used). */
        public String reportTitle = "";
        public String gradeLevel = "";
        public String closingDate = "";
        public String openingDate = "";
        public List<ReportCalculator.Band> bands =
                new ArrayList<ReportCalculator.Band>();
        public String generatedAtLabel;
        /** True when any rendered learner/mark is still waiting to sync. */
        public boolean hasPendingChanges;
        public boolean wholeClass;
    }

    private final MukuyuNativeDatabase db;
    private final String accountId;
    private final ReportFlags flags;

    public ReportRepository(MukuyuNativeDatabase db, String accountId,
                            ReportFlags flags) {
        this.db = db;
        this.accountId = accountId;
        this.flags = flags == null ? ReportFlags.disabled() : flags;
    }

    public Bundle individual(ReportPeriod period, String learnerId, Options options)
            throws ReportUnavailableException {
        requireEnabled();
        if (learnerId == null || learnerId.trim().isEmpty()) {
            throw new IllegalArgumentException("Choose a learner for the report.");
        }
        LearnerEntity learner = db.learnerDao().learner(accountId, learnerId.trim());
        if (learner == null || !isActive(learner)) {
            throw new ReportUnavailableException(
                    "That learner is not saved on this device, so a report "
                            + "card cannot be generated. Sync first, then try again.");
        }
        requireCanReportOn(learner.id);
        Bundle bundle = build(period, learner.gradeId, learner.streamId,
                options, false);
        ReportCalculator.LearnerReport own = bundle.report.forLearner(learner.id);
        if (own == null) {
            throw new ReportUnavailableException(
                    "That learner is not in the class saved on this device.");
        }
        if (own.recordedMarkCount == 0) {
            // Almost always the wrong period was chosen; say so instead
            // of printing an empty card that looks official.
            throw new ReportUnavailableException(
                    "No marks are recorded for " + learner.fullName + " in "
                            + bundle.periodLabel + ". Check the year, term and "
                            + "exams selected, or sync to refresh marks.");
        }
        bundle.toRender.add(own);
        bundle.hasPendingChanges = hasPendingChanges(
                period, single(learner.id));
        return bundle;
    }

    public Bundle wholeClass(ReportPeriod period, String gradeId, String streamId,
                             Options options) throws ReportUnavailableException {
        return wholeClass(period, gradeId, streamId, options,
                ReportOrder.BEST_TO_LOWEST);
    }

    /**
     * Whole-class set in the chosen page order. Order reorders pages
     * only; averages/positions are computed over the full cohort
     * first and are identical in every order.
     */
    public Bundle wholeClass(ReportPeriod period, String gradeId, String streamId,
                             Options options, ReportOrder order)
            throws ReportUnavailableException {
        requireEnabled();
        if (gradeId == null || gradeId.trim().isEmpty()
                || streamId == null || streamId.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Choose a grade and stream for the class report.");
        }
        requireStaff("Whole-class report cards are for staff accounts.");
        Bundle bundle = build(period, gradeId.trim(), streamId.trim(), options, true);
        Set<String> rosterIds = new HashSet<String>();
        for (ReportCalculator.LearnerReport report : bundle.report.learners) {
            if (streamId.trim().equals(report.learner.streamId)) {
                bundle.toRender.add(report);
                rosterIds.add(report.learner.id);
            }
        }
        if (bundle.toRender.isEmpty()) {
            throw new ReportUnavailableException(
                    "No active learners for this class are saved on this device yet.");
        }
        // Learners with no marks still get a truthful page in a class
        // set (unranked, "no marks recorded"); dropping them would
        // silently shrink the class.
        List<ReportCalculator.LearnerReport> ordered =
                (order == null ? ReportOrder.BEST_TO_LOWEST : order)
                        .sorted(bundle.toRender);
        bundle.toRender.clear();
        bundle.toRender.addAll(ordered);
        bundle.hasPendingChanges = hasPendingChanges(period, rosterIds);
        return bundle;
    }

    private Bundle build(ReportPeriod period, String gradeId, String streamId,
                         Options options, boolean wholeClass)
            throws ReportUnavailableException {
        if (period == null) {
            throw new IllegalArgumentException(
                    "Choose a year, term and at least one exam for the report.");
        }
        Options opts = options == null ? new Options() : options;

        String yearName = null;
        for (AcademicYearEntity year : db.structureDao().years(accountId)) {
            if (period.yearId.equals(year.id)) yearName = year.name;
        }
        if (yearName == null) {
            throw new ReportUnavailableException(
                    "The selected academic year is not saved on this device. "
                            + "Sync first, then choose the period again.");
        }
        String termName = null;
        for (TermEntity term : db.structureDao().terms(accountId)) {
            if (period.termId.equals(term.id)) termName = term.name;
        }
        if (termName == null) {
            throw new ReportUnavailableException(
                    "The selected term is not saved on this device. "
                            + "Sync first, then choose the period again.");
        }
        Map<String, ExamEntity> examsById = new HashMap<String, ExamEntity>();
        for (ExamEntity exam : db.structureDao().exams(accountId)) {
            examsById.put(exam.id, exam);
        }
        List<ReportCalculator.Exam> exams = new ArrayList<ReportCalculator.Exam>();
        StringBuilder examNames = new StringBuilder();
        for (String examId : period.examIds) {
            ExamEntity exam = examsById.get(examId);
            if (exam == null) {
                throw new ReportUnavailableException(
                        "One of the selected exams is not saved on this device. "
                                + "Sync first, then choose the period again.");
            }
            exams.add(new ReportCalculator.Exam(exam.id, exam.name));
            if (examNames.length() > 0) examNames.append(", ");
            examNames.append(exam.name);
        }

        List<SubjectEntity> subjectRows =
                db.structureDao().subjectsPage(accountId, 500, 0);
        List<ReportCalculator.Subject> subjects =
                new ArrayList<ReportCalculator.Subject>();
        boolean anyActive = false;
        for (SubjectEntity row : subjectRows) if (row.isActive) anyActive = true;
        for (SubjectEntity row : subjectRows) {
            // Inbound sync marks every subject active; legacy rows may
            // not. Only filter when the flag is meaningful on this device.
            if (anyActive && !row.isActive) continue;
            ReportCalculator.Subject subject =
                    new ReportCalculator.Subject(row.id, row.name);
            subject.shortName = row.code;
            subjects.add(subject);
        }

        List<ReportCalculator.Band> bands = new ArrayList<ReportCalculator.Band>();
        for (GradingBandEntity row : db.structureDao().gradingBands(accountId)) {
            if (row.minScore != null && row.code != null && !row.code.isEmpty()) {
                bands.add(new ReportCalculator.Band(row.code, row.minScore, row.descriptor,
                        row.points, row.headRemark, row.classRemark));
            }
        }
        if (bands.isEmpty()) bands = ReportCalculator.seededBands();

        Map<String, String> gradeNames = new HashMap<String, String>();
        String gradeLevel = "";
        String gradeReportTitle = "";
        for (GradeEntity grade : db.structureDao().grades(accountId)) {
            gradeNames.put(grade.id, grade.name);
            if (gradeId.equals(grade.id)) {
                gradeLevel = grade.level == null
                        ? grade.name : String.valueOf(grade.level);
                gradeReportTitle = grade.reportTitle == null
                        ? "" : grade.reportTitle;
            }
        }
        if (!gradeNames.containsKey(gradeId)) {
            throw new ReportUnavailableException(
                    "The selected grade is not saved on this device. "
                            + "Sync first, then try again.");
        }
        Map<String, String> streamNames = new HashMap<String, String>();
        for (StreamEntity stream : db.structureDao().streamsForGrade(accountId, gradeId)) {
            streamNames.put(stream.id, stream.name);
        }
        if (!streamNames.containsKey(streamId)) {
            throw new ReportUnavailableException(
                    "The selected stream is not saved on this device for this "
                            + "grade. Sync first, then try again.");
        }

        // Cohort = whole grade on this device (positions/averages are
        // grade-wide); rendering is filtered by the caller.
        List<ReportCalculator.Learner> cohort = new ArrayList<ReportCalculator.Learner>();
        int streamRoster = 0;
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT id, full_name, admission_number, gender, grade_id, stream_id, status, roll"
                        + " FROM learners WHERE account_id = ? AND is_tombstone = 0"
                        + " AND grade_id = ? ORDER BY full_name",
                new Object[]{accountId, gradeId});
        try {
            while (cursor.moveToNext()) {
                String status = cursor.getString(6);
                if (!isActiveStatus(status)) continue;
                ReportCalculator.Learner learner = new ReportCalculator.Learner();
                learner.id = cursor.getString(0);
                learner.fullName = cursor.getString(1);
                learner.admissionNumber = cursor.getString(2);
                learner.gender = cursor.getString(3);
                learner.gradeId = cursor.getString(4);
                learner.gradeName = gradeNames.get(learner.gradeId);
                learner.streamId = cursor.getString(5);
                learner.roll = cursor.getString(7);
                learner.streamName = streamNames.get(learner.streamId);
                if (learner.streamName == null) {
                    // Learner in another stream of the grade whose stream
                    // row is absent: keep them in the cohort with the id
                    // disclosed rather than dropping them from positions.
                    learner.streamName = learner.streamId;
                }
                cohort.add(learner);
                if (streamId.equals(learner.streamId)) streamRoster++;
            }
        } finally {
            cursor.close();
        }
        if (cohort.isEmpty()) {
            throw new ReportUnavailableException(
                    "No active learners for this grade are saved on this device yet.");
        }
        if (opts.expectedStreamRosterCount != null
                && opts.expectedStreamRosterCount.intValue() != streamRoster) {
            throw new ReportUnavailableException(
                    "This device has " + streamRoster + " learners for this class "
                            + "but " + opts.expectedStreamRosterCount + " were expected. "
                            + "Sync to complete the class before generating reports.");
        }

        List<ReportCalculator.Mark> marks = marksFor(period, gradeId);
        Map<String, String> remarks = new HashMap<String, String>();
        Map<String, String[]> notes = new HashMap<String, String[]>();
        Cursor remarkCursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT learner_id, subject_id, remark FROM subject_remarks"
                        + " WHERE account_id = ? AND is_tombstone = 0"
                        + " AND year_id = ? AND term_id = ?",
                new Object[]{accountId, period.yearId, period.termId});
        try {
            while (remarkCursor.moveToNext()) {
                if (!remarkCursor.isNull(2)) {
                    remarks.put(remarkCursor.getString(0) + "|"
                            + remarkCursor.getString(1), remarkCursor.getString(2));
                }
            }
        } finally {
            remarkCursor.close();
        }
        Cursor noteCursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT learner_id, class_teacher_note, head_teacher_note,"
                        + " days_present, days_expected, conduct"
                        + " FROM learner_term_notes WHERE account_id = ?"
                        + " AND is_tombstone = 0 AND year_id = ? AND term_id = ?",
                new Object[]{accountId, period.yearId, period.termId});
        try {
            while (noteCursor.moveToNext()) {
                notes.put(noteCursor.getString(0), new String[]{
                        noteCursor.getString(1), noteCursor.getString(2),
                        noteCursor.isNull(3) ? null
                                : String.valueOf(noteCursor.getInt(3)),
                        noteCursor.isNull(4) ? null
                                : String.valueOf(noteCursor.getInt(4)),
                        noteCursor.getString(5)});
            }
        } finally {
            noteCursor.close();
        }

        Bundle bundle = new Bundle();
        bundle.report = ReportCalculator.build(subjects, exams, bands, cohort, marks,
                remarks, notes, opts.streamCohortComplete, opts.gradeCohortComplete);
        bundle.bands = bands;
        bundle.gradeLevel = gradeLevel;
        bundle.reportTitle = gradeReportTitle;
        for (com.mukuyujuniorschool.portal.structured.TermDateEntity dates
                : db.structureDao().termDates(accountId, period.yearId)) {
            if (period.termId.equals(dates.termId)) {
                bundle.closingDate = dates.endsOn == null ? "" : dates.endsOn;
                bundle.openingDate = dates.startsOn == null
                        ? "" : dates.startsOn;
                if (dates.reportTitle != null
                        && !dates.reportTitle.isEmpty()) {
                    bundle.reportTitle = dates.reportTitle;
                }
            }
        }
        // Online period label is "{year} · {term}"; exam names are in
        // the table headers, not the label.
        bundle.periodLabel = yearName + " · " + termName;
        bundle.generatedAtLabel = opts.generatedAtLabel;
        bundle.wholeClass = wholeClass;
        SchoolProfileEntity profile = db.structureDao().schoolProfile(accountId);
        if (profile != null) {
            if (profile.name != null && !profile.name.trim().isEmpty()) {
                bundle.branding.schoolName = profile.name.trim();
            }
            bundle.branding.motto = profile.motto;
            bundle.branding.address = profile.address;
            bundle.branding.poBox = profile.poBox != null
                    ? profile.poBox : profile.address;
            bundle.branding.phone = profile.phone;
            bundle.branding.email = profile.email;
            bundle.branding.vision = profile.vision;
            bundle.branding.mission = profile.mission;
            bundle.branding.headTeacher = profile.headTeacher;
            bundle.branding.dos = profile.dos;
            bundle.branding.location = profile.location;
            bundle.branding.catNote = profile.catNote;
            bundle.branding.reportTitle = profile.reportTitle;
            bundle.branding.closingDate = profile.closingDate;
            bundle.branding.openingDate = profile.resumptionDate;
            bundle.branding.showRemarks = profile.showRemarks == null
                    || profile.showRemarks;
            bundle.branding.showPositions = profile.showPositions == null
                    || profile.showPositions;
            bundle.branding.showChart = profile.showChart == null
                    || profile.showChart;
            bundle.branding.showSubjectRank = profile.showSubjectRank == null
                    || profile.showSubjectRank;
            bundle.branding.showSubjectTeacherInitials = profile.showSubjectTeacherInitials == null
                    || profile.showSubjectTeacherInitials;
            bundle.branding.showTeacherInitials = profile.showTeacherInitials == null
                    || profile.showTeacherInitials;
            bundle.branding.showMarkLevels = profile.showMarkLevels == null
                    || profile.showMarkLevels;
            bundle.branding.showMarkPoints = Boolean.TRUE.equals(
                    profile.showMarkPoints);
            bundle.branding.reportExamCount = profile.reportExamCount == null
                    ? 0 : profile.reportExamCount;
            bundle.branding.reportMarksColor = profile.reportMarksColor;
            bundle.branding.reportTotalMarksColor = profile.reportTotalMarksColor;
            bundle.branding.reportPointsColor = profile.reportPointsColor;
            bundle.branding.reportLevelsColor = profile.reportLevelsColor;
            bundle.branding.reportPositionColor = profile.reportPositionColor;
            bundle.branding.reportCatPositionColor = profile.reportCatPositionColor;
            if ((bundle.reportTitle == null || bundle.reportTitle.isEmpty())
                    && profile.reportTitle != null) {
                bundle.reportTitle = profile.reportTitle;
            }
            if (bundle.closingDate.isEmpty() && profile.closingDate != null) {
                bundle.closingDate = profile.closingDate;
            }
            if (bundle.openingDate.isEmpty()
                    && profile.resumptionDate != null) {
                bundle.openingDate = profile.resumptionDate;
            }
        }
        enrichBundle(bundle, gradeId, streamId);
        return bundle;
    }

    /** KJSEA estimates from synced marks, class-teacher label and
     *  subject-teacher initials when the data is on device. */
    private void enrichBundle(Bundle bundle, String gradeId, String streamId) {
        for (StreamEntity stream
                : db.structureDao().streamsForGrade(accountId, gradeId)) {
            if (stream.id.equals(streamId)) {
                bundle.branding.classTeacherLabel = stream.classTeacherLabel;
            }
        }
        // Subject + class teacher initials for this grade/stream.
        // StaffDirectoryEntity.title carries the synced initials
        // (RowApplier maps the registry "initials" field onto it).
        try {
            java.util.Map<String, String> staffInitials =
                    new java.util.LinkedHashMap<String, String>();
            java.util.Map<String, StaffDirectoryEntity> staffById =
                    new java.util.LinkedHashMap<String,
                            StaffDirectoryEntity>();
            for (StaffDirectoryEntity staff
                    : db.accountDao().staffDirectory(accountId)) {
                staffById.put(staff.id, staff);
                if (staff.title != null && !staff.title.isEmpty()) {
                    staffInitials.put(staff.id, staff.title);
                }
            }
            for (AssignmentEntity assignment
                    : db.accountDao().assignments(accountId)) {
                boolean classTeacher = "class_teacher".equals(
                        assignment.kind) || "class".equals(assignment.kind);
                if (!classTeacher) continue;
                if (assignment.streamId != null
                        && !assignment.streamId.equals(streamId)) continue;
                if (assignment.gradeId != null
                        && !assignment.gradeId.equals(gradeId)) continue;
                StaffDirectoryEntity staff =
                        staffById.get(assignment.staffId);
                if (staff == null) continue;
                if (bundle.branding.classTeacherInitials == null
                        || bundle.branding.classTeacherInitials.isEmpty()) {
                    bundle.branding.classTeacherInitials =
                            staff.title != null && !staff.title.isEmpty()
                                    ? staff.title
                                    : ReportCardLayout.initialsFromName(
                                            staff.fullName);
                }
                if ((bundle.branding.classTeacherLabel == null
                        || bundle.branding.classTeacherLabel.isEmpty())
                        && staff.fullName != null
                        && !staff.fullName.isEmpty()) {
                    bundle.branding.classTeacherLabel = staff.fullName;
                }
            }
            java.util.Map<String, ReportCalculator.Subject> byId =
                    new java.util.LinkedHashMap<String, ReportCalculator.Subject>();
            for (ReportCalculator.Subject subject : bundle.report.subjects) {
                byId.put(subject.id, subject);
            }
            for (AssignmentEntity assignment
                    : db.accountDao().assignments(accountId)) {
                if (assignment.subjectId == null) continue;
                if (assignment.gradeId != null
                        && !assignment.gradeId.equals(gradeId)) continue;
                if (assignment.streamId != null && streamId != null
                        && !assignment.streamId.equals(streamId)) continue;
                ReportCalculator.Subject subject = byId.get(assignment.subjectId);
                String initials = staffInitials.get(assignment.staffId);
                if (subject != null && initials != null
                        && (subject.initials == null || subject.initials.isEmpty())) {
                    subject.initials = initials;
                }
            }
        } catch (Exception ignored) {
            // Initials are cosmetic; never fail a report for them.
        }
        // KJSEA pathway estimates from every synced mark for the
        // cohort learners (all years/terms on device).
        try {
            java.util.List<PathwayCalculator.Subject> subjects =
                    new java.util.ArrayList<PathwayCalculator.Subject>();
            for (SubjectEntity subject : db.structureDao().subjects(accountId)) {
                subjects.add(new PathwayCalculator.Subject(
                        subject.id, subject.name, subject.code));
            }
            java.util.Map<String, Integer> gradeLevels =
                    new java.util.LinkedHashMap<String, Integer>();
            for (GradeEntity row : db.structureDao().grades(accountId)) {
                gradeLevels.put(row.id, row.level);
            }
            java.util.Set<String> learnerIds =
                    new java.util.LinkedHashSet<String>();
            for (ReportCalculator.LearnerReport learner
                    : bundle.report.learners) {
                learnerIds.add(learner.learner.id);
            }
            java.util.List<PathwayCalculator.Mark> marks =
                    new java.util.ArrayList<PathwayCalculator.Mark>();
            java.util.Map<String, String> learnerGrade =
                    new java.util.LinkedHashMap<String, String>();
            for (LearnerEntity learner : db.learnerDao().learners(accountId)) {
                learnerGrade.put(learner.id, learner.gradeId);
            }
            for (MarkEntity mark : db.marksDao().marks(accountId)) {
                if (!learnerIds.contains(mark.learnerId)) continue;
                marks.add(new PathwayCalculator.Mark(mark.learnerId,
                        mark.subjectId, mark.yearId, mark.termId,
                        learnerGrade.get(mark.learnerId), mark.score));
            }
            // SyncTime, not java.time.Instant (API 26+): minSdk is 23
            // and a NoClassDefFoundError would escape the catch below.
            String now = SyncTime.nowIso();
            for (String learnerId : learnerIds) {
                PathwayCalculator.Estimate estimate =
                        PathwayCalculator.estimate(learnerId, marks,
                                subjects, gradeLevels, now);
                if (estimate != null) {
                    bundle.branding.pathwayByLearner.put(learnerId, estimate);
                }
            }
        } catch (Exception ignored) {
            // Pathway box is omitted when data is unavailable.
        }
    }

    private List<ReportCalculator.Mark> marksFor(ReportPeriod period, String gradeId) {
        StringBuilder placeholders = new StringBuilder();
        List<Object> args = new ArrayList<Object>();
        args.add(accountId);
        args.add(period.yearId);
        args.add(period.termId);
        args.add(gradeId);
        for (String examId : period.examIds) {
            if (placeholders.length() > 0) placeholders.append(',');
            placeholders.append('?');
            args.add(examId);
        }
        List<ReportCalculator.Mark> marks = new ArrayList<ReportCalculator.Mark>();
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT m.learner_id, m.subject_id, m.exam_id, m.score, m.status"
                        + " FROM marks m JOIN learners l ON l.id = m.learner_id"
                        + " AND l.account_id = m.account_id"
                        + " WHERE m.account_id = ? AND m.is_tombstone = 0"
                        + " AND m.year_id = ? AND m.term_id = ? AND l.grade_id = ?"
                        + " AND l.is_tombstone = 0 AND m.exam_id IN ("
                        + placeholders + ")",
                args.toArray());
        try {
            while (cursor.moveToNext()) {
                marks.add(new ReportCalculator.Mark(
                        cursor.getString(0), cursor.getString(1), cursor.getString(2),
                        cursor.isNull(3) ? null : cursor.getDouble(3),
                        cursor.getString(4)));
            }
        } finally {
            cursor.close();
        }
        return marks;
    }

    private boolean hasPendingChanges(ReportPeriod period, Set<String> learnerIds) {
        if (learnerIds.isEmpty()) return false;
        StringBuilder placeholders = new StringBuilder();
        List<Object> args = new ArrayList<Object>();
        args.add(accountId);
        args.add(period.yearId);
        args.add(period.termId);
        for (String examId : period.examIds) {
            if (placeholders.length() > 0) placeholders.append(',');
            placeholders.append('?');
            args.add(examId);
        }
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT learner_id FROM marks WHERE account_id = ?"
                        + " AND is_tombstone = 0 AND sync_state = 'pending'"
                        + " AND year_id = ? AND term_id = ? AND exam_id IN ("
                        + placeholders + ")",
                args.toArray());
        try {
            while (cursor.moveToNext()) {
                if (learnerIds.contains(cursor.getString(0))) return true;
            }
            return false;
        } finally {
            cursor.close();
        }
    }

    private void requireEnabled() {
        if (!flags.reportPdfEnabled()) {
            throw new IllegalStateException(
                    "Native report cards are not enabled on this device yet.");
        }
    }

    private AccountProfileEntity profile() throws ReportUnavailableException {
        AccountProfileEntity profile = db.accountDao().accountProfile(accountId);
        if (profile == null || profile.role == null) {
            throw new ReportUnavailableException(
                    "This device is not enrolled for offline reports yet. "
                            + "Sign in and sync first.");
        }
        return profile;
    }

    /**
     * Portal "Attendance and conduct" editor, offline: days
     * present/expected, conduct and class-teacher comment for one
     * learner/year/term, saved to Room and queued as a term_notes
     * upsert in the same transaction. Blank values clear the field
     * (portal: leave blank and save to remove). Staff only; the
     * server re-checks on sync. Head-teacher note is preserved.
     */
    public void saveAttendance(final String learnerId, final String yearId,
                               final String termId, final Integer daysPresent,
                               final Integer daysExpected, final String conduct,
                               final String comment)
            throws ReportUnavailableException {
        requireEnabled();
        requireStaff("Attendance and conduct are for staff accounts.");
        if (learnerId == null || learnerId.trim().isEmpty()
                || yearId == null || yearId.trim().isEmpty()
                || termId == null || termId.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Choose a learner, academic year and term first.");
        }
        if (daysPresent != null && daysPresent.intValue() < 0
                || daysExpected != null && daysExpected.intValue() < 0) {
            throw new IllegalArgumentException(
                    "Days present and days expected cannot be negative.");
        }
        if (daysPresent != null && daysExpected != null
                && daysPresent.intValue() > daysExpected.intValue()) {
            throw new IllegalArgumentException(
                    "Days present cannot be more than days expected.");
        }
        final String cleanConduct = conduct == null
                || conduct.trim().isEmpty() ? null : conduct.trim();
        final String cleanComment = comment == null
                || comment.trim().isEmpty() ? null : comment.trim();
        if (cleanComment != null && cleanComment.length() > 180) {
            throw new IllegalArgumentException(
                    "Class teacher comment must be 180 characters or fewer.");
        }
        final AccountProfileEntity profile = profile();
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                LearnerEntity learner = db.learnerDao().learner(
                        accountId, learnerId.trim());
                if (learner == null || !isActive(learner)) {
                    throw new IllegalArgumentException(
                            "That learner is not saved on this device.");
                }
                LearnerTermNoteEntity existing = db.marksDao().note(
                        accountId, learnerId.trim(), yearId.trim(),
                        termId.trim());
                final LearnerTermNoteEntity row = existing == null
                        ? new LearnerTermNoteEntity() : existing;
                row.learnerId = learnerId.trim();
                row.yearId = yearId.trim();
                row.termId = termId.trim();
                row.daysPresent = daysPresent;
                row.daysExpected = daysExpected;
                row.conduct = cleanConduct;
                row.classTeacherNote = cleanComment;
                row.accountId = accountId;
                row.schoolId = profile.schoolId == null
                        ? "" : profile.schoolId;
                row.isTombstone = false;
                row.syncState = "pending";
                row.localUpdatedAt = SyncTime.nowIso();
                Long baseVersion = row.serverVersion == 0
                        ? null : Long.valueOf(row.serverVersion);
                org.json.JSONObject data = new org.json.JSONObject();
                try {
                    data.put("learnerId", row.learnerId);
                    data.put("yearId", row.yearId);
                    data.put("termId", row.termId);
                    data.put("daysPresent", daysPresent == null
                            ? org.json.JSONObject.NULL : daysPresent);
                    data.put("daysExpected", daysExpected == null
                            ? org.json.JSONObject.NULL : daysExpected);
                    data.put("conduct", cleanConduct == null
                            ? org.json.JSONObject.NULL : cleanConduct);
                    data.put("comment", cleanComment == null
                            ? org.json.JSONObject.NULL : cleanComment);
                } catch (Exception e) {
                    throw new IllegalStateException(
                            "Could not queue attendance and conduct.", e);
                }
                OutboxWriter writer = new OutboxWriter(db, accountId,
                        row.schoolId);
                writer.enqueue("term_notes", OutboxWriter.KIND_UPSERT,
                        SyncEntityRegistry.entityKey(new String[]{
                                row.learnerId, row.yearId, row.termId}),
                        data, baseVersion, row.baseHash, null,
                        new Runnable() {
                            @Override public void run() {
                                java.util.List<LearnerTermNoteEntity> rows =
                                        new ArrayList<LearnerTermNoteEntity>();
                                rows.add(row);
                                db.marksDao().upsertNotes(rows);
                            }
                        });
            }
        });
    }

    private void requireStaff(String message) throws ReportUnavailableException {
        String role = profile().role;
        if (!isStaff(role)) throw new SecurityException(message);
    }

    private void requireCanReportOn(String learnerId)
            throws ReportUnavailableException {
        AccountProfileEntity profile = profile();
        if (isStaff(profile.role)) return;
        if ("parent".equals(profile.role)) {
            for (ParentLinkEntity link : db.learnerDao().parentLinks(accountId)) {
                if (learnerId.equals(link.learnerId)) return;
            }
            throw new SecurityException(
                    "Report cards are only available for your linked children.");
        }
        if ("student".equals(profile.role)) {
            if (learnerId.equals(profile.learnerId)) return;
            throw new SecurityException(
                    "You can only generate your own report card.");
        }
        throw new SecurityException(
                "Report cards are not available for this account.");
    }

    static boolean isStaff(String role) {
        return "super_admin".equals(role) || "admin".equals(role)
                || "teacher".equals(role);
    }

    static boolean isActive(LearnerEntity learner) {
        return isActiveStatus(learner.status);
    }

    static boolean isActiveStatus(String status) {
        // Inbound rows always carry a status; legacy rows may be blank.
        return status == null || status.isEmpty() || "active".equals(status);
    }

    private static Set<String> single(String value) {
        Set<String> set = new HashSet<String>();
        set.add(value);
        return set;
    }
}
