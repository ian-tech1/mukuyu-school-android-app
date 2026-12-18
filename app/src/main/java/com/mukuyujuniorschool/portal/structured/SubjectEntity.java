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
@Entity(tableName = "subjects", primaryKeys = {"id"}, indices = {@Index(value = {"account_id", "is_tombstone"})})
public final class SubjectEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "name") public String name = "";
    @Nullable @ColumnInfo(name = "code") public String code;
    @ColumnInfo(name = "sort_order") public int sortOrder;
    @ColumnInfo(name = "is_active") public boolean isActive;
}
