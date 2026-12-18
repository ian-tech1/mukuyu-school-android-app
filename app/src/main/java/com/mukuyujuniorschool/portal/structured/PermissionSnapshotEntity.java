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
@Entity(tableName = "permission_snapshot", primaryKeys = {"id"}, indices = {@Index(value = {"account_id", "is_tombstone"})})
public final class PermissionSnapshotEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "capabilities_json") public String capabilitiesJson = "";
    @NonNull @ColumnInfo(name = "data_scope_version") public String dataScopeVersion = "";
    @NonNull @ColumnInfo(name = "capability_version") public String capabilityVersion = "";
    @Nullable @ColumnInfo(name = "captured_at") public String capturedAt;
    @Nullable @ColumnInfo(name = "expires_at") public String expiresAt;
}
