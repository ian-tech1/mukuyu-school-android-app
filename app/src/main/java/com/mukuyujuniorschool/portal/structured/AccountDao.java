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

/** Account profile, permission snapshot, assignments, staff, notifications, documents. */
@Dao
public interface AccountDao {
    @Upsert void upsertAccountProfile(AccountProfileEntity row);
    @Upsert void upsertPermissionSnapshot(PermissionSnapshotEntity row);
    @Upsert void upsertAssignments(List<AssignmentEntity> rows);
    @Upsert void upsertStaff(List<StaffDirectoryEntity> rows);
    @Upsert void upsertNotifications(List<NotificationEntity> rows);
    @Upsert void upsertDocuments(List<DocumentEntity> rows);

    @Query("SELECT * FROM account_profile WHERE account_id = :accountId AND is_tombstone = 0 LIMIT 1")
    AccountProfileEntity accountProfile(String accountId);
    @Query("SELECT * FROM permission_snapshot WHERE account_id = :accountId AND is_tombstone = 0 LIMIT 1")
    PermissionSnapshotEntity permissionSnapshot(String accountId);
    @Query("SELECT * FROM assignments WHERE account_id = :accountId AND is_tombstone = 0 AND staff_id = :staffId")
    List<AssignmentEntity> assignmentsForStaff(String accountId, String staffId);
    @Query("SELECT * FROM staff_directory WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND full_name LIKE :pattern ESCAPE '\\' ORDER BY full_name LIMIT :limit OFFSET :offset")
    List<StaffDirectoryEntity> searchStaff(String accountId, String pattern, int limit, int offset);
    @Query("SELECT * FROM notifications WHERE account_id = :accountId AND is_tombstone = 0 "
        + "ORDER BY published_at DESC LIMIT :limit OFFSET :offset")
    List<NotificationEntity> notificationsPage(String accountId, int limit, int offset);
    @Query("SELECT * FROM assignments WHERE account_id = :accountId AND is_tombstone = 0 "
        + "ORDER BY kind, grade_id, subject_id LIMIT :limit OFFSET :offset")
    List<AssignmentEntity> assignmentsPage(String accountId, int limit, int offset);
    @Query("SELECT * FROM documents WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND learner_id = :learnerId ORDER BY generated_at DESC LIMIT :limit OFFSET :offset")
    List<DocumentEntity> documentsForLearner(String accountId, String learnerId, int limit, int offset);
    @Query("SELECT * FROM assignments WHERE account_id = :accountId AND is_tombstone = 0")
    List<AssignmentEntity> assignments(String accountId);
    @Query("SELECT * FROM staff_directory WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY full_name")
    List<StaffDirectoryEntity> staffDirectory(String accountId);
}
