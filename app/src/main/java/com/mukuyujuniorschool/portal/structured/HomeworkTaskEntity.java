package com.mukuyujuniorschool.portal.structured;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;

/** Registry v2 entity (schema v3). No FK: scoped rows may reference records outside this account's scope. */
@Entity(tableName = "homework_tasks", primaryKeys = {"id"}, indices = {@Index(value = {"due_date"}), @Index(value = {"grade_id", "stream_id"}), @Index(value = {"account_id", "is_tombstone"})})
public final class HomeworkTaskEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "title") public String title = "";
    @Nullable @ColumnInfo(name = "instructions") public String instructions;
    @NonNull @ColumnInfo(name = "subject_id") public String subjectId = "";
    @NonNull @ColumnInfo(name = "grade_id") public String gradeId = "";
    @Nullable @ColumnInfo(name = "stream_id") public String streamId;
    @NonNull @ColumnInfo(name = "year_id") public String yearId = "";
    @NonNull @ColumnInfo(name = "term_id") public String termId = "";
    @Nullable @ColumnInfo(name = "due_date") public String dueDate;
    @Nullable @ColumnInfo(name = "assigned_by") public String assignedBy;
}
