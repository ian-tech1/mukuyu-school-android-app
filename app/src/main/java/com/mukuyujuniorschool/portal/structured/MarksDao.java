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

/** Marks (natural PK), term notes, subject remarks. */
@Dao
public interface MarksDao {
    @Upsert void upsertMarks(List<MarkEntity> rows);
    @Upsert void upsertMark(MarkEntity row);
    @Upsert void upsertNotes(List<LearnerTermNoteEntity> rows);
    @Upsert void upsertRemarks(List<SubjectRemarkEntity> rows);

    /**
     * Whole class sheet in ONE query: roster LEFT JOIN marks on the natural
     * key, so learners without a mark appear with null score. No N+1.
     */
    @Query("SELECT l.id AS learner_id, l.full_name AS full_name, "
        + "l.admission_number AS admission_number, m.score AS score, "
        + "m.status AS mark_status, m.sync_state AS mark_sync_state "
        + "FROM learners l LEFT JOIN marks m "
        + "ON m.learner_id = l.id AND m.subject_id = :subjectId AND m.exam_id = :examId "
        + "AND m.year_id = :yearId AND m.term_id = :termId "
        + "AND m.account_id = :accountId AND m.is_tombstone = 0 "
        + "WHERE l.account_id = :accountId AND l.is_tombstone = 0 "
        + "AND l.grade_id = :gradeId AND l.stream_id = :streamId "
        + "AND (l.status = 'active' OR l.status = '' OR l.status IS NULL) "
        + "ORDER BY l.full_name LIMIT :limit OFFSET :offset")
    List<ClassSheetRow> classSheet(String accountId, String gradeId, String streamId,
                                   String subjectId, String examId, String yearId, String termId,
                                   int limit, int offset);

    @Query("SELECT * FROM marks WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND learner_id = :learnerId AND year_id = :yearId AND term_id = :termId "
        + "ORDER BY subject_id, exam_id LIMIT :limit OFFSET :offset")
    List<MarkEntity> marksForLearnerTerm(String accountId, String learnerId, String yearId,
                                         String termId, int limit, int offset);
    @Query("SELECT * FROM marks WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND learner_id = :learnerId AND subject_id = :subjectId AND exam_id = :examId "
        + "AND year_id = :yearId AND term_id = :termId LIMIT 1")
    MarkEntity mark(String accountId, String learnerId, String subjectId, String examId,
                    String yearId, String termId);
    /**
     * Write-path lookup including tombstones: a cleared mark is a
     * pending delete, and re-entering it must see that row (with its
     * server version/base hash) so the pending delete flips to one
     * upsert instead of queueing a second operation. User-visible
     * reads keep using {@link #mark}, which hides tombstones.
     */
    @Query("SELECT * FROM marks WHERE account_id = :accountId "
        + "AND learner_id = :learnerId AND subject_id = :subjectId AND exam_id = :examId "
        + "AND year_id = :yearId AND term_id = :termId LIMIT 1")
    MarkEntity markIncludingTombstone(String accountId, String learnerId,
                                      String subjectId, String examId,
                                      String yearId, String termId);
    /** Every mark for one period/exam, for Analysis and Mark lists. */
    @Query("SELECT * FROM marks WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND year_id = :yearId AND term_id = :termId AND exam_id = :examId "
        + "ORDER BY learner_id, subject_id LIMIT :limit OFFSET :offset")
    List<MarkEntity> marksForPeriodExam(String accountId, String yearId, String termId,
                                        String examId, int limit, int offset);
    /** Every mark for one learner across terms, for Students progress. */
    @Query("SELECT * FROM marks WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND learner_id = :learnerId ORDER BY year_id, term_id, exam_id, subject_id "
        + "LIMIT :limit OFFSET :offset")
    List<MarkEntity> marksForLearner(String accountId, String learnerId,
                                     int limit, int offset);
    @Query("SELECT COUNT(*) FROM marks WHERE account_id = :accountId AND is_tombstone = 0 AND sync_state = :state")
    int markCountBySyncState(String accountId, String state);
    @Query("SELECT * FROM learner_term_notes WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND learner_id = :learnerId AND year_id = :yearId AND term_id = :termId LIMIT 1")
    LearnerTermNoteEntity note(String accountId, String learnerId, String yearId, String termId);
    @Query("SELECT * FROM subject_remarks WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND learner_id = :learnerId AND year_id = :yearId AND term_id = :termId ORDER BY subject_id")
    List<SubjectRemarkEntity> remarks(String accountId, String learnerId, String yearId, String termId);
    /** Write-path remark lookup including tombstones; see markIncludingTombstone. */
    @Query("SELECT * FROM subject_remarks WHERE account_id = :accountId "
        + "AND learner_id = :learnerId AND year_id = :yearId AND term_id = :termId ORDER BY subject_id")
    List<SubjectRemarkEntity> remarksIncludingTombstone(String accountId,
            String learnerId, String yearId, String termId);
    @Query("SELECT * FROM marks WHERE account_id = :accountId AND is_tombstone = 0")
    List<MarkEntity> marks(String accountId);
    /** Periods with recorded scores, for the shared period fallback. */
    @Query("SELECT DISTINCT year_id, term_id FROM marks "
        + "WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND score IS NOT NULL")
    List<MarkPeriodRow> markPeriods(String accountId);
}
