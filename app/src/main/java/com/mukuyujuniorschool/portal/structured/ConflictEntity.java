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
@Entity(tableName = "conflicts", primaryKeys = {"id"}, indices = {@Index(value = {"state"})})
public final class ConflictEntity {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "account_id") public String accountId = "";
    @NonNull @ColumnInfo(name = "operation_id") public String operationId = "";
    @NonNull @ColumnInfo(name = "entity") public String entity = "";
    @NonNull @ColumnInfo(name = "entity_key") public String entityKey = "";
    @Nullable @ColumnInfo(name = "base_json") public String baseJson;
    @Nullable @ColumnInfo(name = "local_json") public String localJson;
    @Nullable @ColumnInfo(name = "server_json") public String serverJson;
    @Nullable @ColumnInfo(name = "server_version") public Long serverVersion;
    @Nullable @ColumnInfo(name = "server_hash") public String serverHash;
    @Nullable @ColumnInfo(name = "server_changed_by") public String serverChangedBy;
    @NonNull @ColumnInfo(name = "state") public String state = "";
    @NonNull @ColumnInfo(name = "created_at") public String createdAt = "";
    @Nullable @ColumnInfo(name = "resolved_at") public String resolvedAt;
}
