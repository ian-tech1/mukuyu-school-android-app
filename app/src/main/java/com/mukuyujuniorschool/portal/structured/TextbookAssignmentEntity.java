package com.mukuyujuniorschool.portal.structured;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;

/** Registry v2 entity (schema v3). No FK: scoped rows may reference records outside this account's scope. */
@Entity(tableName = "textbook_assignments", primaryKeys = {"id"}, indices = {@Index(value = {"learner_id"}), @Index(value = {"due_date"}), @Index(value = {"account_id", "is_tombstone"})})
public final class TextbookAssignmentEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "learner_id") public String learnerId = "";
    @NonNull @ColumnInfo(name = "title") public String title = "";
    @Nullable @ColumnInfo(name = "author") public String author;
    @Nullable @ColumnInfo(name = "subject_id") public String subjectId;
    @Nullable @ColumnInfo(name = "due_date") public String dueDate;
    @Nullable @ColumnInfo(name = "notes") public String notes;
    @Nullable @ColumnInfo(name = "assigned_by") public String assignedBy;
    @Nullable @ColumnInfo(name = "assignment_group_id") public String assignmentGroupId;
}
