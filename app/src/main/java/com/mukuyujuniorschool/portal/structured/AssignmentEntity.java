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
import androidx.room.Index;
@Entity(tableName = "assignments", primaryKeys = {"id"}, indices = {@Index(value = {"staff_id"}), @Index(value = {"grade_id", "stream_id", "subject_id"}), @Index(value = {"account_id", "is_tombstone"})})
public final class AssignmentEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "staff_id") public String staffId = "";
    @Nullable @ColumnInfo(name = "grade_id") public String gradeId;
    @Nullable @ColumnInfo(name = "stream_id") public String streamId;
    @Nullable @ColumnInfo(name = "subject_id") public String subjectId;
    @NonNull @ColumnInfo(name = "kind") public String kind = "";
}
