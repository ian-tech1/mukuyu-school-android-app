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

/** Daily attendance, PK (learner_id, attendance_date). */
@Dao
public interface AttendanceDao {
    @Upsert void upsertAttendance(List<DailyAttendanceEntity> rows);
    @Upsert void upsertAttendanceRow(DailyAttendanceEntity row);

    @Query("SELECT * FROM daily_attendance WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND attendance_date = :date AND stream_id = :streamId ORDER BY learner_id LIMIT :limit OFFSET :offset")
    List<DailyAttendanceEntity> registerPage(String accountId, String date, String streamId, int limit, int offset);
    @Query("SELECT * FROM daily_attendance WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND learner_id = :learnerId AND attendance_date BETWEEN :fromDate AND :toDate ORDER BY attendance_date")
    List<DailyAttendanceEntity> forLearnerRange(String accountId, String learnerId, String fromDate, String toDate);
    @Query("SELECT COUNT(*) FROM daily_attendance WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND attendance_date = :date AND status = :status")
    int countByDateStatus(String accountId, String date, String status);
    @Query("SELECT COUNT(*) FROM daily_attendance WHERE account_id = :accountId AND is_tombstone = 0 "
        + "AND attendance_date = :date")
    int countByDate(String accountId, String date);
}
