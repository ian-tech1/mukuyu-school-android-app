package com.mukuyujuniorschool.portal.structured;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;

/** Registry v2 entity (schema v3). No FK: scoped rows may reference records outside this account's scope. */
@Entity(tableName = "homework_progress", primaryKeys = {"task_id", "learner_id"}, indices = {@Index(value = {"learner_id"}), @Index(value = {"account_id", "is_tombstone"})})
public final class HomeworkProgressEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "task_id") public String taskId = "";
    @NonNull @ColumnInfo(name = "learner_id") public String learnerId = "";
    @NonNull @ColumnInfo(name = "status") public String status = "";
}
