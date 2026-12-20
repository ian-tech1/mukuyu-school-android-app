package com.mukuyujuniorschool.portal.structured;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;

/**
 * Admission-number format settings synced from the school system
 * (registry entity {@code admission_number_settings}, staff scope).
 * Added in schema v2: v1 had no table for this entity, so bootstrap
 * delivered the row, nothing stored it, and READY verification failed
 * forever with PARTIAL_SCOPE for every staff account.
 */
@Entity(tableName = "admission_number_settings", primaryKeys = {"id"},
        indices = {@Index(value = {"account_id", "is_tombstone"})})
public final class AdmissionNumberSettingsEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "prefix") public String prefix = "";
    @ColumnInfo(name = "include_year") public boolean includeYear;
    @ColumnInfo(name = "number_digits") public int numberDigits;
}
