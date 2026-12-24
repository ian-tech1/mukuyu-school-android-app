package com.mukuyujuniorschool.portal.overview;

import com.mukuyujuniorschool.portal.attendance.AttendanceRepository;
import com.mukuyujuniorschool.portal.marks.MarksRepository;
import com.mukuyujuniorschool.portal.structured.AcademicYearEntity;
import com.mukuyujuniorschool.portal.structured.AssignmentEntity;
import com.mukuyujuniorschool.portal.structured.DailyAttendanceEntity;
import com.mukuyujuniorschool.portal.structured.ExamEntity;
import com.mukuyujuniorschool.portal.structured.GradingBandEntity;
import com.mukuyujuniorschool.portal.structured.TermDateEntity;
import com.mukuyujuniorschool.portal.structured.GradeEntity;
import com.mukuyujuniorschool.portal.structured.HomeworkProgressEntity;
import com.mukuyujuniorschool.portal.structured.HomeworkTaskEntity;
import com.mukuyujuniorschool.portal.structured.LearnerEntity;
import com.mukuyujuniorschool.portal.structured.MarkEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.NotificationEntity;
import com.mukuyujuniorschool.portal.structured.SchoolProfileEntity;
import com.mukuyujuniorschool.portal.structured.ParentLinkEntity;
import com.mukuyujuniorschool.portal.structured.ParentMeetingRequestEntity;
import com.mukuyujuniorschool.portal.structured.QrParentFeedbackEntity;
import com.mukuyujuniorschool.portal.structured.StaffDirectoryEntity;
import com.mukuyujuniorschool.portal.structured.StreamEntity;
import com.mukuyujuniorschool.portal.structured.SubjectEntity;
import com.mukuyujuniorschool.portal.structured.TermEntity;
import com.mukuyujuniorschool.portal.structured.TextbookAssignmentEntity;
import com.mukuyujuniorschool.portal.sync.OutboxWriter;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Room reads for the scoped Overview and Interventions. Everything
 * comes from the account-scoped structured replica already on the
 * device; no schema change and no new DAO query. Marks are read with
 * {@code marksDao().marks(accountId)} and filtered in
 * {@link OverviewAnalytics}: the period/exam DAO query compares
 * {@code year_id = :yearId AND term_id = :termId AND exam_id = :examId},
 * so passing null for "all" silently matched no rows at all (the old
 * dashboard KPIs were computed from an empty set). Callers must run
 * this off the main thread.
 *
 * <p>Attendance has no whole-table DAO query, so rows are read per
 * learner for the union of the Overview scope and the Interventions
 * grade scope only.
 */
public final class OverviewRepository {
    private static final int PAGE = 20000;

    private final MukuyuNativeDatabase db;
    private final String accountId;
    private final String schoolId;

    public OverviewRepository(MukuyuNativeDatabase db, String accountId,
                              String schoolId) {
        this.db = db;
        this.accountId = accountId;
        this.schoolId = schoolId == null ? "" : schoolId;
    }

    public OverviewAnalytics.Result load(OverviewAnalytics.Scope scope) {
        return OverviewAnalytics.compute(loadInput(scope), scope);
    }

    /** Analysis tab reuses the same Room input (see AnalysisAnalytics). */
    public AnalysisAnalytics.Result loadAnalysis(
            AnalysisAnalytics.Scope scope) {
        OverviewAnalytics.Scope overviewScope =
                new OverviewAnalytics.Scope();
        overviewScope.yearId = scope.yearId;
        overviewScope.termId = scope.termId;
        overviewScope.gradeId = scope.gradeId;
        overviewScope.streamId = scope.streamId;
        overviewScope.interventionGradeId = scope.gradeId;
        return AnalysisAnalytics.compute(loadInput(overviewScope), scope);
    }

    public OverviewAnalytics.Input loadInput(
            OverviewAnalytics.Scope scope) {
        OverviewAnalytics.Input input = new OverviewAnalytics.Input();
        input.today = AttendanceRepository.todayNairobi();
        input.bands = new MarksRepository(db, accountId, schoolId).bands();

        for (GradeEntity row : db.structureDao().grades(accountId)) {
            OverviewAnalytics.NamedRow named =
                    new OverviewAnalytics.NamedRow(row.id, row.name);
            named.sortOrder = row.sortOrder;
            named.level = row.level;
            input.grades.add(named);
        }
        for (StreamEntity row : db.structureDao().streams(accountId)) {
            OverviewAnalytics.NamedRow named =
                    new OverviewAnalytics.NamedRow(row.id, row.name);
            named.sortOrder = row.sortOrder;
            named.gradeId = row.gradeId;
            named.classTeacherLabel = row.classTeacherLabel;
            input.streams.add(named);
        }
        for (SubjectEntity row : db.structureDao()
                .subjectsPage(accountId, 500, 0)) {
            OverviewAnalytics.NamedRow named =
                    new OverviewAnalytics.NamedRow(row.id, row.name);
            named.sortOrder = row.sortOrder;
            named.active = row.isActive;
            named.shortName = row.code;
            input.subjects.add(named);
        }
        for (ExamEntity row : db.structureDao().exams(accountId)) {
            OverviewAnalytics.NamedRow named =
                    new OverviewAnalytics.NamedRow(row.id, row.name);
            named.sortOrder = row.sortOrder;
            named.active = row.isActive;
            input.exams.add(named);
        }
        for (AcademicYearEntity row : db.structureDao().years(accountId)) {
            OverviewAnalytics.NamedRow named =
                    new OverviewAnalytics.NamedRow(row.id, row.name);
            named.isCurrent = row.isCurrent;
            named.sortOrder = row.sortOrder;
            if (row.isCurrent) input.currentYearId = row.id;
            input.years.add(named);
        }
        for (GradingBandEntity row
                : db.structureDao().gradingBands(accountId)) {
            if (row.points != null) {
                input.bandPoints.put(row.code, row.points);
            }
        }
        SchoolProfileEntity profile =
                db.structureDao().schoolProfile(accountId);
        if (profile != null) {
            // Only trust profile period ids that exist on device;
            // a stale profile year/term emptied Analysis (1990).
            if (profile.activeYearId != null) {
                for (OverviewAnalytics.NamedRow year : input.years) {
                    if (profile.activeYearId.equals(year.id)) {
                        input.currentYearId = profile.activeYearId;
                    }
                }
            }
            if (profile.activeTermId != null) {
                for (TermEntity term : db.structureDao().terms(accountId)) {
                    if (profile.activeTermId.equals(term.id)) {
                        input.currentTermId = profile.activeTermId;
                    }
                }
            }
        }
        String dateYearId = scope.yearId != null ? scope.yearId
                : input.currentYearId;
        boolean dateYearKnown = false;
        for (OverviewAnalytics.NamedRow year : input.years) {
            if (year.id != null && year.id.equals(dateYearId)) {
                dateYearKnown = true;
            }
        }
        if (!dateYearKnown) dateYearId = input.currentYearId;
        String dateTermId = scope.termId != null ? scope.termId
                : input.currentTermId;
        if (dateYearId != null) {
            for (TermDateEntity row : db.structureDao()
                    .termDates(accountId, dateYearId)) {
                if (dateTermId != null
                        && dateTermId.equals(row.termId)) {
                    // LegacyImporter maps openingDate -> starts_on,
                    // closingDate -> ends_on.
                    input.closingDate = row.endsOn;
                    input.openingDate = row.startsOn != null
                            ? row.startsOn : row.reportingOn;
                }
            }
        }
        try {
            for (com.mukuyujuniorschool.portal.structured
                    .TermAssessmentEntity row
                    : db.v4Dao().allTermAssessments(accountId)) {
                OverviewAnalytics.TermAssessmentRow assessment =
                        new OverviewAnalytics.TermAssessmentRow();
                assessment.yearId = row.yearId;
                assessment.termId = row.termId;
                assessment.examId = row.examId;
                assessment.active = row.active;
                input.termAssessments.add(assessment);
            }
            for (com.mukuyujuniorschool.portal.structured
                    .LearnerYearPlacementEntity row
                    : db.v4Dao().allPlacements(accountId)) {
                OverviewAnalytics.PlacementRow placement =
                        new OverviewAnalytics.PlacementRow();
                placement.learnerId = row.learnerId;
                placement.yearId = row.yearId;
                placement.gradeId = row.gradeId;
                placement.streamId = row.streamId;
                input.placements.add(placement);
            }
        } catch (Exception ignored) { }
        for (TermEntity row : db.structureDao().terms(accountId)) {
            OverviewAnalytics.NamedRow named =
                    new OverviewAnalytics.NamedRow(row.id, row.name);
            named.sortOrder = row.sortOrder;
            input.terms.add(named);
        }

        Set<String> parentLinked = new HashSet<String>();
        for (ParentLinkEntity link : db.learnerDao().parentLinks(accountId)) {
            if (link.learnerId != null) parentLinked.add(link.learnerId);
        }
        List<LearnerEntity> learners =
                db.learnerDao().learnersPage(accountId, PAGE, 0);
        for (LearnerEntity row : learners) {
            OverviewAnalytics.LearnerRow learner =
                    new OverviewAnalytics.LearnerRow();
            learner.id = row.id;
            learner.name = row.fullName;
            learner.admissionNumber = row.admissionNumber;
            learner.gender = row.gender;
            learner.dateOfBirth = row.dateOfBirth;
            learner.gradeId = row.gradeId;
            learner.streamId = row.streamId;
            learner.status = row.status;
            learner.cohortYear = row.cohortYear;
            learner.roll = row.roll;
            learner.hasParentLink = parentLinked.contains(row.id);
            input.learners.add(learner);
        }
        input.guardianCount =
                db.learnerDao().guardiansPage(accountId, PAGE, 0).size();

        for (MarkEntity row : db.marksDao().marks(accountId)) {
            OverviewAnalytics.MarkRow mark = new OverviewAnalytics.MarkRow();
            mark.learnerId = row.learnerId;
            mark.subjectId = row.subjectId;
            mark.examId = row.examId;
            mark.yearId = row.yearId;
            mark.termId = row.termId;
            mark.gradeId = row.gradeId;
            mark.streamId = row.streamId;
            mark.score = row.score;
            input.marks.add(mark);
        }

        // Attendance for the union of both scopes (no whole-table DAO).
        for (LearnerEntity learner : learners) {
            boolean inOverview = matches(learner.gradeId, scope.gradeId)
                    && matches(learner.streamId, scope.streamId);
            boolean inInterventions =
                    matches(learner.gradeId, scope.interventionGradeId);
            if (!inOverview && !inInterventions) continue;
            for (DailyAttendanceEntity row : db.attendanceDao()
                    .forLearnerRange(accountId, learner.id,
                            "0000-01-01", "9999-12-31")) {
                OverviewAnalytics.AttendanceRow attendance =
                        new OverviewAnalytics.AttendanceRow();
                attendance.learnerId = row.learnerId;
                attendance.status = row.status;
                attendance.date = row.attendanceDate;
                input.attendance.add(attendance);
            }
        }

        for (StaffDirectoryEntity row : db.accountDao()
                .staffDirectory(accountId)) {
            OverviewAnalytics.StaffRow staff =
                    new OverviewAnalytics.StaffRow();
            staff.id = row.id;
            staff.name = row.fullName;
            staff.role = row.role;
            staff.active = row.isActive;
            staff.deputy = row.isDeputy != null && row.isDeputy;
            input.staff.add(staff);
        }
        for (AssignmentEntity row : db.accountDao().assignments(accountId)) {
            OverviewAnalytics.AssignmentRow assignment =
                    new OverviewAnalytics.AssignmentRow();
            assignment.staffId = row.staffId;
            assignment.gradeId = row.gradeId;
            assignment.streamId = row.streamId;
            assignment.subjectId = row.subjectId;
            assignment.kind = row.kind;
            input.assignments.add(assignment);
        }
        for (NotificationEntity row : db.accountDao()
                .notificationsPage(accountId, 500, 0)) {
            if (row.isRead) continue;
            if ("newsletter".equals(row.kind)) input.unreadNewsletters++;
            else input.unreadNotifications++;
        }

        for (HomeworkTaskEntity row : db.v2Dao()
                .homeworkTasks(accountId, PAGE)) {
            OverviewAnalytics.HomeworkRow task =
                    new OverviewAnalytics.HomeworkRow();
            task.id = row.id;
            task.title = row.title;
            task.subjectId = row.subjectId;
            task.gradeId = row.gradeId;
            task.streamId = row.streamId;
            task.yearId = row.yearId;
            task.termId = row.termId;
            task.dueDate = row.dueDate;
            if (matches(row.yearId, scope.yearId)
                    && matches(row.termId, scope.termId)
                    && matches(row.gradeId, scope.interventionGradeId)) {
                for (HomeworkProgressEntity progress : db.v2Dao()
                        .homeworkProgressForTask(accountId, row.id, PAGE)) {
                    increment(task.progressByStatus, progress.status);
                }
            }
            input.homework.add(task);
        }
        for (TextbookAssignmentEntity row : db.v2Dao()
                .textbookAssignments(accountId, PAGE)) {
            OverviewAnalytics.TextbookRow textbook =
                    new OverviewAnalytics.TextbookRow();
            textbook.learnerId = row.learnerId;
            textbook.title = row.title;
            textbook.dueDate = row.dueDate;
            input.textbooks.add(textbook);
        }
        for (ParentMeetingRequestEntity row : db.v2Dao()
                .parentMeetingRequests(accountId, PAGE)) {
            increment(input.meetingStatusCounts, row.status);
        }
        for (QrParentFeedbackEntity row : db.v2Dao()
                .qrParentFeedback(accountId, PAGE)) {
            increment(input.feedbackStatusCounts, row.status);
        }
        input.documentsCount = db.v2Dao().documents(accountId, PAGE).size();
        input.timetableEntries =
                db.v2Dao().timetableEntries(accountId, PAGE).size();
        input.pendingUploads = db.v2Dao().pendingDocumentUploadCount(accountId);
        input.outboxPending = db.syncDao().outboxCountByState(
                accountId, OutboxWriter.STATE_PENDING)
                + db.syncDao().outboxCountByState(
                        accountId, OutboxWriter.STATE_IN_FLIGHT);
        input.outboxFailed = db.syncDao().outboxCountByState(
                accountId, OutboxWriter.STATE_FAILED)
                + db.syncDao().outboxCountByState(
                        accountId, OutboxWriter.STATE_BLOCKED);
        input.openConflicts =
                db.syncDao().openConflictsPage(accountId, PAGE, 0).size();

        return input;
    }

    private static boolean matches(String value, String filter) {
        return filter == null || filter.equals(value);
    }

    private static void increment(Map<String, Integer> counts, String key) {
        String safe = key == null ? "" : key;
        Integer current = counts.get(safe);
        counts.put(safe, current == null ? 1 : current + 1);
    }
}
