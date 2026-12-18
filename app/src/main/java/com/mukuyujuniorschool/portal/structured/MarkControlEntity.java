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
@Entity(tableName = "mark_controls", primaryKeys = {"year_id", "term_id", "exam_id"}, indices = {@Index(value = {"account_id", "is_tombstone"})}, foreignKeys = {@ForeignKey(entity = AcademicYearEntity.class, parentColumns = "id", childColumns = "year_id", onDelete = ForeignKey.RESTRICT), @ForeignKey(entity = TermEntity.class, parentColumns = "id", childColumns = "term_id", onDelete = ForeignKey.RESTRICT), @ForeignKey(entity = ExamEntity.class, parentColumns = "id", childColumns = "exam_id", onDelete = ForeignKey.RESTRICT)})
public final class MarkControlEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "year_id") public String yearId = "";
    @NonNull @ColumnInfo(name = "term_id") public String termId = "";
    @NonNull @ColumnInfo(name = "exam_id") public String examId = "";
    @ColumnInfo(name = "entry_open") public boolean entryOpen;
    @ColumnInfo(name = "edit_open") public boolean editOpen;
    @Nullable @ColumnInfo(name = "deadline_at") public String deadlineAt;
    @ColumnInfo(name = "approved") public boolean approved;
}
