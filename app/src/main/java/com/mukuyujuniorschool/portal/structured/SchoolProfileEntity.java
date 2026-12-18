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
@Entity(tableName = "school_profile", primaryKeys = {"id"}, indices = {@Index(value = {"account_id", "is_tombstone"})})
public final class SchoolProfileEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "name") public String name = "";
    @Nullable @ColumnInfo(name = "motto") public String motto;
    @Nullable @ColumnInfo(name = "address") public String address;
    @Nullable @ColumnInfo(name = "phone") public String phone;
    @Nullable @ColumnInfo(name = "email") public String email;
    @Nullable @ColumnInfo(name = "logo_ref") public String logoRef;
}
