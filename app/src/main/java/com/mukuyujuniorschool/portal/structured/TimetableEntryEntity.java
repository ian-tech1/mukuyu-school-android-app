package com.mukuyujuniorschool.portal.structured;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;

/** Registry v2 entity (schema v3). No FK: scoped rows may reference records outside this account's scope. */
@Entity(tableName = "timetable_entries", primaryKeys = {"id"}, indices = {@Index(value = {"year_id", "term_id", "day_of_week"}), @Index(value = {"grade_id", "stream_id"}), @Index(value = {"account_id", "is_tombstone"})})
public final class TimetableEntryEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "year_id") public String yearId = "";
    @NonNull @ColumnInfo(name = "term_id") public String termId = "";
    @NonNull @ColumnInfo(name = "day_of_week") public int dayOfWeek;
    @NonNull @ColumnInfo(name = "period_id") public String periodId = "";
    @NonNull @ColumnInfo(name = "grade_id") public String gradeId = "";
    @Nullable @ColumnInfo(name = "stream_id") public String streamId;
    @NonNull @ColumnInfo(name = "subject_id") public String subjectId = "";
    @NonNull @ColumnInfo(name = "teacher_user_id") public String teacherUserId = "";
    @Nullable @ColumnInfo(name = "room") public String room;
    @Nullable @ColumnInfo(name = "notes") public String notes;
    @NonNull @ColumnInfo(name = "block_length") public int blockLength;
    @NonNull @ColumnInfo(name = "locked") public boolean locked;
}
