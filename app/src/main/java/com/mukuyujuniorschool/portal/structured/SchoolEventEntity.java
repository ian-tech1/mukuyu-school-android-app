package com.mukuyujuniorschool.portal.structured;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;

/** Registry v2 entity (schema v3). No FK: scoped rows may reference records outside this account's scope. */
@Entity(tableName = "school_events", primaryKeys = {"id"}, indices = {@Index(value = {"event_date"}), @Index(value = {"account_id", "is_tombstone"})})
public final class SchoolEventEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "title") public String title = "";
    @Nullable @ColumnInfo(name = "event_date") public String eventDate;
    @Nullable @ColumnInfo(name = "audience") public String audience;
    @Nullable @ColumnInfo(name = "venue") public String venue;
    @Nullable @ColumnInfo(name = "details") public String details;
}
