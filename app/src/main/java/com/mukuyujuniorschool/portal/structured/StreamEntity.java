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
@Entity(tableName = "streams", primaryKeys = {"id"}, indices = {@Index(value = {"grade_id", "name"}), @Index(value = {"account_id", "is_tombstone"})}, foreignKeys = {@ForeignKey(entity = GradeEntity.class, parentColumns = "id", childColumns = "grade_id", onDelete = ForeignKey.RESTRICT)})
public final class StreamEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "grade_id") public String gradeId = "";
    @NonNull @ColumnInfo(name = "name") public String name = "";
    @ColumnInfo(name = "sort_order") public int sortOrder;
    // Schema v3 additions (registry v2 / report parity).
    @Nullable @ColumnInfo(name = "class_teacher_label") public String classTeacherLabel;
}
