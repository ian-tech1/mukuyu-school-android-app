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

/** Learners, guardians/contacts (separate tables), parent links. */
@Dao
public interface LearnerDao {
    @Upsert void upsertLearners(List<LearnerEntity> rows);
    @Upsert void upsertLearner(LearnerEntity row);
    @Upsert void upsertGuardians(List<GuardianEntity> rows);
    @Upsert void upsertGuardianContacts(List<GuardianContactEntity> rows);
    @Upsert void upsertParentLinks(List<ParentLinkEntity> rows);

    @Query("SELECT * FROM learners WHERE account_id = :accountId AND is_tombstone = 0 AND id = :id LIMIT 1")
    LearnerEntity learner(String accountId, String id);
    @Query("SELECT * FROM learners WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND grade_id = :gradeId AND stream_id = :streamId ORDER BY full_name LIMIT :limit OFFSET :offset")
    List<LearnerEntity> classRosterPage(String accountId, String gradeId, String streamId, int limit, int offset);
    @Query("SELECT * FROM learners WHERE account_id = :accountId AND is_tombstone = 0 "
        + "ORDER BY grade_id, stream_id, full_name LIMIT :limit OFFSET :offset")
    List<LearnerEntity> learnersPage(String accountId, int limit, int offset);
    @Query("SELECT * FROM learners WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND grade_id = :gradeId ORDER BY stream_id, full_name LIMIT :limit OFFSET :offset")
    List<LearnerEntity> learnersForGrade(String accountId, String gradeId,
                                         int limit, int offset);
    @Query("SELECT COUNT(*) FROM learners WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND grade_id = :gradeId AND stream_id = :streamId")
    int classRosterCount(String accountId, String gradeId, String streamId);
    /** Active-only roster for mark lists (blank status = legacy active,
     *  matching MarksDao.classSheet); inactive/archived/transferred
     *  learners must not appear on a downloaded mark list. */
    @Query("SELECT * FROM learners WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND grade_id = :gradeId AND stream_id = :streamId "
        + "AND (status = 'active' OR status = '' OR status IS NULL) "
        + "ORDER BY full_name LIMIT :limit OFFSET :offset")
    List<LearnerEntity> activeClassRosterPage(String accountId, String gradeId, String streamId, int limit, int offset);
    @Query("SELECT COUNT(*) FROM learners WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND grade_id = :gradeId AND stream_id = :streamId "
        + "AND (status = 'active' OR status = '' OR status IS NULL)")
    int activeClassRosterCount(String accountId, String gradeId, String streamId);
    /** Caller supplies a LIKE pattern with % wildcards, already escaped. */
    @Query("SELECT * FROM learners WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND (full_name LIKE :pattern ESCAPE '\\' OR admission_number LIKE :pattern ESCAPE '\\') "
        + "ORDER BY full_name LIMIT :limit OFFSET :offset")
    List<LearnerEntity> search(String accountId, String pattern, int limit, int offset);
    @Query("SELECT * FROM guardians WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY full_name LIMIT :limit OFFSET :offset")
    List<GuardianEntity> guardiansPage(String accountId, int limit, int offset);
    @Query("SELECT * FROM guardian_contacts WHERE account_id = :accountId AND is_tombstone = 0 AND learner_id = :learnerId")
    List<GuardianContactEntity> contactsForLearner(String accountId, String learnerId);
    @Query("SELECT * FROM parent_links WHERE account_id = :accountId AND is_tombstone = 0")
    List<ParentLinkEntity> parentLinks(String accountId);
    @Query("SELECT COUNT(*) FROM learners WHERE account_id = :accountId AND is_tombstone = 0")
    int learnerCount(String accountId);
    @Query("SELECT * FROM learners WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY full_name")
    List<LearnerEntity> learners(String accountId);
}
