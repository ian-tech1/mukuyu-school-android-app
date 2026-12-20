package com.mukuyujuniorschool.portal.structured;

/**
 * Tranche 2 (A2) structured offline database. INERT: nothing in production
 * code opens this database yet; it is not wired to enrolment, sync or UI,
 * and its existence does not make the app work offline. Legacy cache/queue
 * behaviour is unchanged. See MukuyuNativeDatabase.
 */


import androidx.room.Dao;
import androidx.room.Upsert;
import androidx.room.Query;
import java.util.List;

/** Reference/structure tables. All reads account-scoped, tombstone-filtered. */
@Dao
public interface StructureDao {
    @Upsert void upsertGrades(List<GradeEntity> rows);
    @Upsert void upsertStreams(List<StreamEntity> rows);
    @Upsert void upsertSubjects(List<SubjectEntity> rows);
    @Upsert void upsertExams(List<ExamEntity> rows);
    @Upsert void upsertYears(List<AcademicYearEntity> rows);
    @Upsert void upsertTerms(List<TermEntity> rows);
    @Upsert void upsertTermDates(List<TermDateEntity> rows);
    @Upsert void upsertGradingBands(List<GradingBandEntity> rows);
    @Upsert void upsertSchoolProfile(SchoolProfileEntity row);
    @Upsert void upsertMarkControls(List<MarkControlEntity> rows);
    @Upsert void upsertAdmissionNumberSettings(AdmissionNumberSettingsEntity row);

    @Query("SELECT * FROM grades WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY sort_order, name")
    List<GradeEntity> grades(String accountId);
    @Query("SELECT * FROM streams WHERE account_id = :accountId AND is_tombstone = 0 AND grade_id = :gradeId ORDER BY sort_order, name")
    List<StreamEntity> streamsForGrade(String accountId, String gradeId);
    @Query("SELECT * FROM subjects WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY sort_order, name LIMIT :limit OFFSET :offset")
    List<SubjectEntity> subjectsPage(String accountId, int limit, int offset);
    @Query("SELECT * FROM subjects WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY sort_order, name")
    List<SubjectEntity> subjects(String accountId);
    @Query("SELECT * FROM exams WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY sort_order, name")
    List<ExamEntity> exams(String accountId);
    @Query("SELECT * FROM academic_years WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY name DESC")
    List<AcademicYearEntity> years(String accountId);
    @Query("SELECT * FROM terms WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY sort_order")
    List<TermEntity> terms(String accountId);
    @Query("SELECT * FROM term_dates WHERE account_id = :accountId AND is_tombstone = 0 AND year_id = :yearId")
    List<TermDateEntity> termDates(String accountId, String yearId);
    @Query("SELECT * FROM grading_bands WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY min_score DESC")
    List<GradingBandEntity> gradingBands(String accountId);
    @Query("SELECT * FROM school_profile WHERE account_id = :accountId AND is_tombstone = 0 LIMIT 1")
    SchoolProfileEntity schoolProfile(String accountId);
    @Query("SELECT * FROM mark_controls WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND year_id = :yearId AND term_id = :termId AND exam_id = :examId LIMIT 1")
    MarkControlEntity markControl(String accountId, String yearId, String termId, String examId);
    @Query("SELECT * FROM admission_number_settings WHERE account_id = :accountId AND is_tombstone = 0 LIMIT 1")
    AdmissionNumberSettingsEntity admissionNumberSettings(String accountId);
    @Query("SELECT * FROM streams WHERE account_id = :accountId AND is_tombstone = 0 "
        + "ORDER BY grade_id, sort_order, name")
    List<StreamEntity> streams(String accountId);
    @Query("SELECT COUNT(*) FROM grades WHERE account_id = :accountId AND is_tombstone = 0")
    int gradeCount(String accountId);
}
