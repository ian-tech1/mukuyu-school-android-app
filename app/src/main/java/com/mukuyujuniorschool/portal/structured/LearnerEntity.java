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
@Entity(tableName = "learners", primaryKeys = {"id"}, indices = {@Index(value = {"grade_id", "stream_id", "full_name"}), @Index(value = {"admission_number"}), @Index(value = {"full_name"}), @Index(value = {"account_id", "is_tombstone"})}, foreignKeys = {@ForeignKey(entity = GradeEntity.class, parentColumns = "id", childColumns = "grade_id", onDelete = ForeignKey.RESTRICT), @ForeignKey(entity = StreamEntity.class, parentColumns = "id", childColumns = "stream_id", onDelete = ForeignKey.RESTRICT)})
public final class LearnerEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "full_name") public String fullName = "";
    @Nullable @ColumnInfo(name = "admission_number") public String admissionNumber;
    @Nullable @ColumnInfo(name = "gender") public String gender;
    @Nullable @ColumnInfo(name = "date_of_birth") public String dateOfBirth;
    @NonNull @ColumnInfo(name = "grade_id") public String gradeId = "";
    @NonNull @ColumnInfo(name = "stream_id") public String streamId = "";
    @NonNull @ColumnInfo(name = "status") public String status = "";
    // Schema v3 additions (registry v2 / report parity).
    @Nullable @ColumnInfo(name = "roll") public String roll;
    @Nullable @ColumnInfo(name = "cohort_year") public String cohortYear;
}
