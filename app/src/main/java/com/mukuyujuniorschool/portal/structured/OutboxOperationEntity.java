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
@Entity(tableName = "outbox_operations", primaryKeys = {"operation_id"}, indices = {@Index(value = {"state", "seq"}), @Index(value = {"entity", "entity_key"})})
public final class OutboxOperationEntity {
    @NonNull @ColumnInfo(name = "operation_id") public String operationId = "";
    @NonNull @ColumnInfo(name = "account_id") public String accountId = "";
    @NonNull @ColumnInfo(name = "school_id") public String schoolId = "";
    @ColumnInfo(name = "seq") public long seq;
    @NonNull @ColumnInfo(name = "entity") public String entity = "";
    @NonNull @ColumnInfo(name = "kind") public String kind = "";
    @NonNull @ColumnInfo(name = "entity_key") public String entityKey = "";
    @Nullable @ColumnInfo(name = "base_version") public Long baseVersion;
    @Nullable @ColumnInfo(name = "base_hash") public String baseHash;
    @NonNull @ColumnInfo(name = "payload_json") public String payloadJson = "";
    @Nullable @ColumnInfo(name = "depends_on") public String dependsOn;
    @NonNull @ColumnInfo(name = "state") public String state = "";
    @ColumnInfo(name = "attempts") public int attempts;
    @Nullable @ColumnInfo(name = "next_attempt_at") public String nextAttemptAt;
    @Nullable @ColumnInfo(name = "claimed_at") public String claimedAt;
    @Nullable @ColumnInfo(name = "last_error_code") public String lastErrorCode;
    @Nullable @ColumnInfo(name = "last_error_message") public String lastErrorMessage;
    @NonNull @ColumnInfo(name = "origin") public String origin = "";
    @NonNull @ColumnInfo(name = "client_created_at") public String clientCreatedAt = "";
    @NonNull @ColumnInfo(name = "updated_at") public String updatedAt = "";
}
