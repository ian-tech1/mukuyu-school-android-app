package com.mukuyujuniorschool.portal.structured;

/**
 * Tranche 2 (A2) structured offline database. INERT: nothing in production
 * code opens this database yet; it is not wired to enrolment, sync or UI,
 * and its existence does not make the app work offline. Legacy cache/queue
 * behaviour is unchanged. See MukuyuNativeDatabase.
 */

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
@Entity(tableName = "daily_attendance", primaryKeys = {"learner_id", "attendance_date"}, indices = {@Index(value = {"attendance_date", "stream_id"}), @Index(value = {"account_id", "is_tombstone"})}, foreignKeys = {@ForeignKey(entity = LearnerEntity.class, parentColumns = "id", childColumns = "learner_id", onDelete = ForeignKey.RESTRICT)})
public final class DailyAttendanceEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "learner_id") public String learnerId = "";
    @NonNull @ColumnInfo(name = "attendance_date") public String attendanceDate = "";
    @NonNull @ColumnInfo(name = "status") public String status = "";
    @Nullable @ColumnInfo(name = "note") public String note;
    @Nullable @ColumnInfo(name = "grade_id") public String gradeId;
    @Nullable @ColumnInfo(name = "stream_id") public String streamId;
    // Schema v5: period the register belongs to (server requires it).
    @Nullable @ColumnInfo(name = "year_id") public String yearId;
    @Nullable @ColumnInfo(name = "term_id") public String termId;
}
