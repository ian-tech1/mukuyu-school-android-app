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
@Entity(tableName = "academic_years", primaryKeys = {"id"}, indices = {@Index(value = {"account_id", "is_tombstone"})})
public final class AcademicYearEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "name") public String name = "";
    @Nullable @ColumnInfo(name = "starts_on") public String startsOn;
    @Nullable @ColumnInfo(name = "ends_on") public String endsOn;
    @ColumnInfo(name = "is_current") public boolean isCurrent;
    @ColumnInfo(name = "sort_order", defaultValue = "0") public int sortOrder;
}
