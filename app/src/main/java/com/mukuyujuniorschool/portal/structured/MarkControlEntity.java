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
    // Schema v3: detailed permission flags the registry already
    // sent but v2 dropped.
    @androidx.annotation.Nullable @ColumnInfo(name = "reason") public String reason;
    @androidx.annotation.Nullable @ColumnInfo(name = "admins_can_enter") public Boolean adminsCanEnter;
    @androidx.annotation.Nullable @ColumnInfo(name = "subject_teachers_can_enter") public Boolean subjectTeachersCanEnter;
    @androidx.annotation.Nullable @ColumnInfo(name = "class_teachers_can_enter") public Boolean classTeachersCanEnter;
    @androidx.annotation.Nullable @ColumnInfo(name = "class_teachers_all_subjects") public Boolean classTeachersAllSubjects;
    @androidx.annotation.Nullable @ColumnInfo(name = "admins_can_view_marks") public Boolean adminsCanViewMarks;
    @androidx.annotation.Nullable @ColumnInfo(name = "subject_teachers_can_view_marks") public Boolean subjectTeachersCanViewMarks;
    @androidx.annotation.Nullable @ColumnInfo(name = "class_teachers_can_view_marks") public Boolean classTeachersCanViewMarks;
    @androidx.annotation.Nullable @ColumnInfo(name = "admins_can_edit_locked") public Boolean adminsCanEditLocked;
    @androidx.annotation.Nullable @ColumnInfo(name = "subject_teachers_can_edit_locked") public Boolean subjectTeachersCanEditLocked;
    @androidx.annotation.Nullable @ColumnInfo(name = "class_teachers_can_edit_locked") public Boolean classTeachersCanEditLocked;
}
