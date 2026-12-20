package com.mukuyujuniorschool.portal.structured;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;

/** Registry v2 entity (schema v3). No FK: scoped rows may reference records outside this account's scope. */
@Entity(tableName = "timetable_periods", primaryKeys = {"id"}, indices = {@Index(value = {"year_id", "term_id", "sort_order"}), @Index(value = {"account_id", "is_tombstone"})})
public final class TimetablePeriodEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "year_id") public String yearId = "";
    @NonNull @ColumnInfo(name = "term_id") public String termId = "";
    @NonNull @ColumnInfo(name = "label") public String label = "";
    @NonNull @ColumnInfo(name = "start_time") public String startTime = "";
    @NonNull @ColumnInfo(name = "end_time") public String endTime = "";
    @NonNull @ColumnInfo(name = "sort_order") public int sortOrder;
    @NonNull @ColumnInfo(name = "is_break") public boolean isBreak;
}
