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
        // Defaults are the website null-consumption defaults
        // (audit section 4.1): Boolean(x) flags default false,
        // !== false flags default true, exam count defaults 2.
        public boolean showRemarks;
        public boolean showPositions;
        public boolean showChart;
        public boolean showSubjectRank;
        public boolean showSubjectTeacherInitials;
        public boolean showTeacherInitials;
        public boolean showMarkLevels = true;
        public boolean showMarkPoints;
        public boolean showSubjectSpotlight;
        public boolean showPreviousTerm;
        public boolean showAttendance;
        public boolean showCustomRemarks;
        public boolean underlineCatPositions = true;
        public String catPositionLineStyle = "solid";
        /** Stored only, never rendered (QR/link decision deferred). */
        public boolean showQr;
        public boolean showReportLinksOnCard = true;
        public boolean showReportPrimaryLink = true;
        public boolean showReportBackupLink = true;
        public String publicBaseUrl;
        public String reportPrimaryDomain;
        public String reportBackupDomain;
        public String logoData;
        public String requirements;
        public String greeting;
        public String homeNote;
        public String term1Color;
        public String term2Color;
        public String term3Color;
        /** Raw reportLevelColors JSON object text, or null. */
        public String reportLevelColors;
        /** Selected term id, for term-colour choice. */
        public String termId;
        /** Term sort (1/2/3) when known, for term-colour choice. */
        public int termSort;
        public int reportExamCount = 2;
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
        /** learnerId -> previous-term mean (absent when no data). */
        public final java.util.Map<String, Double> previousMeanByLearner =
                new java.util.LinkedHashMap<String, Double>();
        /** learnerId -> KJSEA pathway (official overrides estimate). */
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
        /** True when any record on the sheet is still waiting to sync. */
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
        if (learner == null) {
            throw new ReportUnavailableException(
                    "That learner is not saved on this device, so a report "
                            + "card cannot be generated. Sync first, then try again.");
        }
        requireCanReportOn(learner.id);
        if (period == null) {
            throw new IllegalArgumentException(
                    "Choose a year, term and at least one exam for the report.");
        }
        // Historical placement resolution: the learner's grade/
        // stream for the selected year, from the synced placement
        // (or the current class only in the proved active year).
        // Never silently substitute the current class for a
        // historical year: that prints the wrong class/cohort on
        // an official-looking card.
        String[] placement = placementFor(learner.id, period.yearId);
        String[] resolved = CohortCompleteness.resolvePlacement(
                placement == null ? null : placement[0],
                placement == null ? null : placement[1],
                learner.gradeId, learner.streamId,
                isActiveYear(period.yearId));
        if (!isActive(learner)
                && (isActiveYear(period.yearId) || placement == null)) {
            // Currently-inactive learners keep historical reports
            // only via a synced placement for that past year.
            throw new ReportUnavailableException(
                    "That learner is not active in the selected year, "
                            + "so a report card cannot be generated.");
        }
        if (resolved == null) {
            throw new ReportUnavailableException(
                    "The class " + learner.fullName + " was in for the "
                            + "selected year is not saved on this device, "
                            + "so a report card for that year cannot be "
                            + "generated. Sync first, then try again; the "
                            + "current class is not used for a past year.");
        }
        Bundle bundle = build(period, resolved[0], resolved[1],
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
                period, pendingScope(bundle, single(learner.id)));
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
        // Whole-class zero-marks guard (mirrors individual): if
        // nobody in the class has a recorded mark for the chosen
        // period, it is almost certainly the wrong year/term/exams
        // — refuse instead of printing a full set of empty cards
        // that look official. A class where some learners are
        // unmarked still renders those pages truthfully.
        boolean anyMarks = false;
        for (ReportCalculator.LearnerReport report : bundle.toRender) {
            if (report.recordedMarkCount > 0) { anyMarks = true; break; }
        }
        if (!anyMarks) {
            throw new ReportUnavailableException(
                    "No marks are recorded for this class in "
                            + bundle.periodLabel + ". Check the year, "
                            + "term and exams selected, or sync to "
                            + "refresh marks.");
        }
        // Learners with no marks still get a truthful page in a class
        // set (unranked, "no marks recorded"); dropping them would
        // silently shrink the class.
        List<ReportCalculator.LearnerReport> ordered =
                (order == null ? ReportOrder.BEST_TO_LOWEST : order)
                        .sorted(bundle.toRender);
        bundle.toRender.clear();
        bundle.toRender.addAll(ordered);
        bundle.hasPendingChanges = hasPendingChanges(
                period, pendingScope(bundle, rosterIds));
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

        // term_assessments (registry v4): when the period has a
        // configured CAT set, only active exams are report exams
        // (website activeExamsForPeriod); none configured = all.
        try {
            java.util.List<com.mukuyujuniorschool.portal.structured
                    .TermAssessmentEntity> configured = db.v4Dao()
                    .termAssessments(accountId, period.yearId, period.termId);
            if (!configured.isEmpty()) {
                java.util.Set<String> activeIds = new HashSet<String>();
                for (com.mukuyujuniorschool.portal.structured
                        .TermAssessmentEntity row : configured) {
                    if (row.active) activeIds.add(row.examId);
                }
                List<ReportCalculator.Exam> filtered =
                        new ArrayList<ReportCalculator.Exam>();
                for (ReportCalculator.Exam exam : exams) {
                    if (activeIds.contains(exam.id)) filtered.add(exam);
                }
                if (filtered.isEmpty()) {
                    throw new ReportUnavailableException(
                            "No active CAT/exam is configured for "
                                    + "this term. Check the term "
                                    + "assessments online, then sync.");
                }
                exams = filtered;
            }
        } catch (ReportUnavailableException e) {
            throw e;
        } catch (Exception ignored) {
            // Pre-v4 replica without the table: keep selected exams.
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
        // Historical cohort: learner_year_placements (registry v4)
        // place learners in the grade/stream they were in for the
        // selected year; learners without a placement fall back to
        // their live class only for the active year (website
        // learnersForYear), never leaking into other years.
        java.util.Map<String, String[]> placements =
                new java.util.HashMap<String, String[]>();
        try {
            for (com.mukuyujuniorschool.portal.structured
                    .LearnerYearPlacementEntity row
                    : db.v4Dao().placementsForYear(accountId, period.yearId)) {
                placements.put(row.learnerId,
                        new String[]{row.gradeId, row.streamId});
            }
        } catch (Exception ignored) { }
        // Active year must be proved (profile activeYearId, else
        // the year row's isCurrent). Unknown is not active: a
        // missing profile must not leak current classes into a
        // historical cohort.
        boolean activeYear = isActiveYear(period.yearId);
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT id, full_name, admission_number, gender, grade_id, stream_id, status, roll"
                        + " FROM learners WHERE account_id = ? AND is_tombstone = 0"
                        + " ORDER BY full_name",
                new Object[]{accountId});
        try {
            while (cursor.moveToNext()) {
                String status = cursor.getString(6);
                String learnerId = cursor.getString(0);
                String[] placement = placements.get(learnerId);
                // Historical cohort includes learners inactive today
                // when a placement proves they were in this year;
                // active-year cohort stays active-only.
                if (!isActiveStatus(status)
                        && (activeYear || placement == null)) continue;
                // Same resolution as the individual target: a
                // complete placement wins, the current class only
                // in the proved active year, and a partial or
                // missing historical placement excludes the learner
                // instead of silently using the current class.
                String[] resolved = CohortCompleteness.resolvePlacement(
                        placement == null ? null : placement[0],
                        placement == null ? null : placement[1],
                        cursor.getString(4), cursor.getString(5),
                        activeYear);
                if (resolved == null) continue;
                String learnerGradeId = resolved[0];
                String learnerStreamId = resolved[1];
                if (!gradeId.equals(learnerGradeId)) continue;
                ReportCalculator.Learner learner = new ReportCalculator.Learner();
                learner.id = learnerId;
                learner.fullName = cursor.getString(1);
                learner.admissionNumber = cursor.getString(2);
                learner.gender = cursor.getString(3);
                learner.gradeId = learnerGradeId;
                learner.gradeName = gradeNames.get(learner.gradeId);
                learner.streamId = learnerStreamId;
                learner.roll = cursor.getString(7);
                learner.streamName = streamNames.get(learner.streamId);
                if (learner.streamName == null) {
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
                    "No learners for this grade and year are saved on this device yet.");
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
        bundle.branding.termId = period.termId;
        boolean termRowFound = false;
        for (TermEntity term : db.structureDao().terms(accountId)) {
            if (period.termId.equals(term.id)) {
                bundle.branding.termSort = term.sortOrder;
            }
        }
        for (com.mukuyujuniorschool.portal.structured.TermDateEntity dates
                : db.structureDao().termDates(accountId, period.yearId)) {
            if (period.termId.equals(dates.termId)) {
                termRowFound = true;
                bundle.closingDate = dates.endsOn == null ? "" : dates.endsOn;
                bundle.openingDate = dates.startsOn == null
                        ? "" : dates.startsOn;
                if (dates.reportTitle != null
                        && !dates.reportTitle.isEmpty()) {
                    bundle.reportTitle = dates.reportTitle;
                }
                // Term values win; no profile fallback for CAT note
                // (website profileForPeriod: calendar ?? "").
                bundle.branding.catNote = dates.catNote;
                bundle.branding.requirements = dates.requirements;
                bundle.branding.greeting = dates.greeting;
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
            // catNote/requirements/greeting come from term_dates
            // above; profile copies are only a pre-v5 fallback when
            // no term row exists at all.
            if (bundle.branding.catNote == null && !termRowFound) {
                bundle.branding.catNote = profile.catNote;
            }
            bundle.branding.homeNote = profile.homeNote;
            bundle.branding.logoData = profile.logoData;
            bundle.branding.publicBaseUrl = profile.publicBaseUrl;
            bundle.branding.reportPrimaryDomain = profile.reportPrimaryDomain;
            bundle.branding.reportBackupDomain = profile.reportBackupDomain;
            bundle.branding.term1Color = profile.term1Color;
            bundle.branding.term2Color = profile.term2Color;
            bundle.branding.term3Color = profile.term3Color;
            bundle.branding.reportLevelColors = profile.reportLevelColors;
            bundle.branding.catPositionLineStyle =
                    profile.catPositionLineStyle == null
                            || profile.catPositionLineStyle.isEmpty()
                            ? "solid" : profile.catPositionLineStyle;
            bundle.branding.reportTitle = profile.reportTitle;
            bundle.branding.closingDate = profile.closingDate;
            bundle.branding.openingDate = profile.resumptionDate;
            bundle.branding.showRemarks = !Boolean.FALSE.equals(profile.showRemarks);
            bundle.branding.showPositions = !Boolean.FALSE.equals(profile.showPositions);
            bundle.branding.showChart = Boolean.TRUE.equals(profile.showChart);
            bundle.branding.showSubjectRank = Boolean.TRUE.equals(profile.showSubjectRank);
            bundle.branding.showSubjectTeacherInitials = Boolean.TRUE.equals(profile.showSubjectTeacherInitials);
            bundle.branding.showTeacherInitials = Boolean.TRUE.equals(profile.showTeacherInitials);
            bundle.branding.showSubjectSpotlight = Boolean.TRUE.equals(profile.showSubjectSpotlight);
            bundle.branding.showPreviousTerm = Boolean.TRUE.equals(profile.showPreviousTerm);
            bundle.branding.showAttendance = !Boolean.FALSE.equals(profile.showAttendance);
            bundle.branding.showCustomRemarks = Boolean.TRUE.equals(profile.showCustomRemarks);
            bundle.branding.showQr = Boolean.TRUE.equals(profile.showQr);
            bundle.branding.underlineCatPositions = !Boolean.FALSE.equals(profile.underlineCatPositions);
            bundle.branding.showReportLinksOnCard = !Boolean.FALSE.equals(profile.showReportLinksOnCard);
            bundle.branding.showReportPrimaryLink = !Boolean.FALSE.equals(profile.showReportPrimaryLink);
            bundle.branding.showReportBackupLink = !Boolean.FALSE.equals(profile.showReportBackupLink);
            bundle.branding.showMarkLevels = profile.showMarkLevels == null
                    || profile.showMarkLevels;
            bundle.branding.showMarkPoints = Boolean.TRUE.equals(
                    profile.showMarkPoints);
            bundle.branding.reportExamCount = profile.reportExamCount == null
                    || profile.reportExamCount.intValue() == 0
                    ? 2 : Math.max(1, profile.reportExamCount.intValue());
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
            // No profile closing/resumption fallback: website
            // prints term-calendar dates only, blank stays blank.
        }
        enrichBundle(bundle, gradeId, streamId, period);
        return bundle;
    }

    /** KJSEA estimates from synced marks, class-teacher label and
     *  subject-teacher initials when the data is on device. */
    private void enrichBundle(Bundle bundle, String gradeId, String streamId,
                              ReportPeriod period) {
        for (StreamEntity stream
                : db.structureDao().streamsForGrade(accountId, gradeId)) {
            if (streamId != null && streamId.equals(stream.id)) {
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
            // Official pathway_scores override the estimate.
            try {
                for (com.mukuyujuniorschool.portal.structured
                        .PathwayScoreEntity row : db.v4Dao().pathwayScores(
                                accountId, period.yearId, period.termId)) {
                    if (!learnerIds.contains(row.learnerId)) continue;
                    if (row.artsSports == null && row.socialSciences == null
                            && row.stem == null) continue;
                    PathwayCalculator.Estimate official =
                            new PathwayCalculator.Estimate();
                    official.estimate = false;
                    official.artsSports = row.artsSports;
                    official.socialSciences = row.socialSciences;
                    official.stem = row.stem;
                    java.util.List<String[]> ranked =
                            new java.util.ArrayList<String[]>();
                    if (row.artsSports != null) ranked.add(new String[]{
                            "artsSports", String.valueOf(row.artsSports)});
                    if (row.socialSciences != null) ranked.add(new String[]{
                            "socialSciences",
                            String.valueOf(row.socialSciences)});
                    if (row.stem != null) ranked.add(new String[]{
                            "stem", String.valueOf(row.stem)});
                    java.util.Collections.sort(ranked,
                            new java.util.Comparator<String[]>() {
                                @Override public int compare(String[] a,
                                                             String[] b) {
                                    return Double.compare(
                                            Double.parseDouble(b[1]),
                                            Double.parseDouble(a[1]));
                                }
                            });
                    for (String[] entry : ranked) {
                        official.ranking.add(entry[0]);
                    }
                    bundle.branding.pathwayByLearner.put(
                            row.learnerId, official);
                }
            } catch (Exception ignored) { }
            // Previous-term mean per learner (website extras).
            try {
                String[] prev = previousPeriod(period);
                if (prev != null) {
                    java.util.Map<String, java.util.Map<String,
                            java.util.List<Double>>> byLearner =
                            new java.util.HashMap<String, java.util.Map<
                                    String, java.util.List<Double>>>();
                    for (MarkEntity mark : db.marksDao().marks(accountId)) {
                        if (!learnerIds.contains(mark.learnerId)
                                || mark.score == null
                                || !prev[0].equals(mark.yearId)
                                || !prev[1].equals(mark.termId)) continue;
                        java.util.Map<String, java.util.List<Double>> bySubject =
                                byLearner.get(mark.learnerId);
                        if (bySubject == null) {
                            bySubject = new java.util.HashMap<String,
                                    java.util.List<Double>>();
                            byLearner.put(mark.learnerId, bySubject);
                        }
                        java.util.List<Double> scores =
                                bySubject.get(mark.subjectId);
                        if (scores == null) {
                            scores = new java.util.ArrayList<Double>();
                            bySubject.put(mark.subjectId, scores);
                        }
                        scores.add(mark.score);
                    }
                    for (java.util.Map.Entry<String, java.util.Map<String,
                            java.util.List<Double>>> entry
                            : byLearner.entrySet()) {
                        double sum = 0;
                        int count = 0;
                        for (java.util.List<Double> scores
                                : entry.getValue().values()) {
                            double subjectSum = 0;
                            for (Double score : scores) subjectSum += score;
                            sum += subjectSum / scores.size();
                            count++;
                        }
                        if (count > 0) {
                            bundle.branding.previousMeanByLearner.put(
                                    entry.getKey(), sum / count);
                        }
                    }
                }
            } catch (Exception ignored) { }
        } catch (Exception ignored) {
            // Pathway box is omitted when data is unavailable.
        }
    }

    /** Website previousPeriod: earlier term, else last term of the
     *  previous year (by synced sort; years sort now stored). */
    private String[] previousPeriod(ReportPeriod period) {
        java.util.List<TermEntity> terms = db.structureDao().terms(accountId);
        TermEntity currentTerm = null;
        for (TermEntity term : terms) {
            if (period.termId.equals(term.id)) currentTerm = term;
        }
        if (currentTerm == null) return null;
        TermEntity earlier = null;
        TermEntity last = null;
        for (TermEntity term : terms) {
            if (term.sortOrder < currentTerm.sortOrder
                    && (earlier == null
                            || term.sortOrder > earlier.sortOrder)) {
                earlier = term;
            }
            if (last == null || term.sortOrder > last.sortOrder) last = term;
        }
        if (earlier != null) return new String[]{period.yearId, earlier.id};
        AcademicYearEntity currentYear = null;
        java.util.List<AcademicYearEntity> years =
                db.structureDao().years(accountId);
        for (AcademicYearEntity year : years) {
            if (period.yearId.equals(year.id)) currentYear = year;
        }
        if (currentYear == null || last == null) return null;
        AcademicYearEntity prevYear = null;
        for (AcademicYearEntity year : years) {
            if (year.sortOrder < currentYear.sortOrder
                    && (prevYear == null
                            || year.sortOrder > prevYear.sortOrder)) {
                prevYear = year;
            }
        }
        return prevYear == null ? null
                : new String[]{prevYear.id, last.id};
    }

    /** Synced placement [gradeId, streamId] for a learner/year. */
    private String[] placementFor(String learnerId, String yearId) {
        try {
            for (com.mukuyujuniorschool.portal.structured
                    .LearnerYearPlacementEntity row
                    : db.v4Dao().placementsForYear(accountId, yearId)) {
                if (row.learnerId != null && row.learnerId.equals(learnerId)) {
                    return new String[]{row.gradeId, row.streamId};
                }
            }
        } catch (Exception ignored) {
            // Pre-v4 replica without placements: treated as no
            // placement, so only the proved active year resolves.
        }
        return null;
    }

    /** Selected year proved active (see CohortCompleteness). */
    private boolean isActiveYear(String yearId) {
        SchoolProfileEntity profile =
                db.structureDao().schoolProfile(accountId);
        boolean markedCurrent = false;
        for (AcademicYearEntity year : db.structureDao().years(accountId)) {
            if (yearId != null && yearId.equals(year.id)) {
                markedCurrent = year.isCurrent;
                break;
            }
        }
        return CohortCompleteness.isActiveYear(yearId,
                profile == null ? null : profile.activeYearId,
                markedCurrent);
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
                        + " FROM marks m"
                        + " WHERE m.account_id = ? AND m.is_tombstone = 0"
                        + " AND m.year_id = ? AND m.term_id = ?"
                        + " AND (m.grade_id = ? OR m.grade_id IS NULL)"
                        + " AND m.exam_id IN ("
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

    /**
     * Pending disclosure: any not-yet-clean record that can change
     * this sheet — marks for the chosen exams, subject remarks and
     * attendance/conduct notes for the period (previously only
     * pending marks were disclosed, so an unsynced remark/attendance
     * edit printed without warning). sync_state <> 'clean' covers
     * pending/in-flight/blocked/failed/conflicted rows alike.
     */
    /**
     * Learners whose pending records can change the rendered
     * sheet: the rendered learners always, plus the whole grade
     * cohort when positions/averages are shown (a classmate's
     * unsynced mark moves this learner's position even though it
     * is not printed on their card).
     */
    private static Set<String> pendingScope(Bundle bundle,
                                            Set<String> renderedIds) {
        if (!bundle.report.streamPositionsAvailable
                && !bundle.report.gradePositionsAvailable) {
            return renderedIds;
        }
        Set<String> scope = new HashSet<String>(renderedIds);
        for (ReportCalculator.LearnerReport report
                : bundle.report.learners) {
            scope.add(report.learner.id);
        }
        return scope;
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
        if (anyPendingLearner(
                "SELECT learner_id FROM marks WHERE account_id = ?"
                        + " AND sync_state <> 'clean'"
                        + " AND year_id = ? AND term_id = ? AND exam_id IN ("
                        + placeholders + ")",
                args, learnerIds)) {
            return true;
        }
        List<Object> periodArgs = new ArrayList<Object>();
        periodArgs.add(accountId);
        periodArgs.add(period.yearId);
        periodArgs.add(period.termId);
        return anyPendingLearner(
                "SELECT learner_id FROM learner_term_notes"
                        + " WHERE account_id = ? AND sync_state <> 'clean'"
                        + " AND year_id = ? AND term_id = ?",
                periodArgs, learnerIds)
                || anyPendingLearner(
                "SELECT learner_id FROM subject_remarks"
                        + " WHERE account_id = ? AND sync_state <> 'clean'"
                        + " AND year_id = ? AND term_id = ?",
                periodArgs, learnerIds);
    }

    private boolean anyPendingLearner(String sql, List<Object> args,
                                      Set<String> learnerIds) {
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                sql, args.toArray());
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
    public static final class AttendanceNote {
        public final Integer daysPresent;
        public final Integer daysExpected;
        public final String conduct;
        public final String comment;
        AttendanceNote(Integer p, Integer e, String c, String m) {
            daysPresent = p; daysExpected = e; conduct = c; comment = m;
        }
    }

    /** Saved attendance note, or null when none (blank editor). */
    public AttendanceNote attendanceNote(String learnerId, String yearId,
                                         String termId)
            throws ReportUnavailableException {
        requireEnabled();
        requireStaff("Attendance and conduct are for staff accounts.");
        if (attendanceKeyBlank(learnerId) || attendanceKeyBlank(yearId)
                || attendanceKeyBlank(termId)) return null;
        LearnerTermNoteEntity row = db.marksDao().note(accountId,
                learnerId.trim(), yearId.trim(), termId.trim());
        if (row == null || row.isTombstone) return null;
        return new AttendanceNote(row.daysPresent, row.daysExpected,
                row.conduct, row.classTeacherNote);
    }

    private static boolean attendanceKeyBlank(String v) {
        return v == null || v.trim().isEmpty();
    }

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
                    // Server declares conduct/comment non-nullable
                    // strings: send "" for blank, never null.
                    data.put("conduct", cleanConduct == null
                            ? "" : cleanConduct);
                    data.put("comment", cleanComment == null
                            ? "" : cleanComment);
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
            // Floor: the server-synced account profile itself may
            // carry the linked child (the family screen already
            // treats profile.learnerId as linked); honour it even
            // when parent_links has not replicated yet.
            if (learnerId.equals(profile.learnerId)) return;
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
