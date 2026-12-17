package com.mukuyujuniorschool.portal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Generic local-first outbox row. The encrypted payload is interpreted by the
 * shared portal contract; this table deliberately does not implement module logic.
 */
@Entity(
    tableName = "local_first_operations",
    indices = {
        @Index(value = {"status", "next_attempt_at"}),
        @Index(value = {"actor_id", "school_id"})
    }
)
public final class LocalFirstOperationEntity {
    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "operation_id")
    public String operationId;

    @NonNull @ColumnInfo(name = "school_id") public String schoolId;
    @NonNull @ColumnInfo(name = "actor_id") public String actorId;
    @NonNull @ColumnInfo(name = "entity_type") public String entityType;
    @NonNull @ColumnInfo(name = "entity_id") public String entityId;
    @NonNull @ColumnInfo(name = "kind") public String kind;
    @NonNull @ColumnInfo(name = "payload_cipher") public byte[] payloadCipher;
    @Nullable @ColumnInfo(name = "base_revision") public Long baseRevision;
    @Nullable @ColumnInfo(name = "base_hash") public String baseHash;
    @NonNull @ColumnInfo(name = "status") public String status;
    @ColumnInfo(name = "attempts") public int attempts;
    @Nullable @ColumnInfo(name = "next_attempt_at") public String nextAttemptAt;
    @Nullable @ColumnInfo(name = "claimed_at") public String claimedAt;
    @NonNull @ColumnInfo(name = "created_at") public String createdAt;
    @NonNull @ColumnInfo(name = "updated_at") public String updatedAt;
    @Nullable @ColumnInfo(name = "last_error") public String lastError;

    public LocalFirstOperationEntity(@NonNull String operationId, @NonNull String schoolId,
                                     @NonNull String actorId, @NonNull String entityType,
                                     @NonNull String entityId, @NonNull String kind,
                                     @NonNull byte[] payloadCipher, @Nullable Long baseRevision,
                                     @Nullable String baseHash, @NonNull String status,
                                     int attempts, @Nullable String nextAttemptAt, @Nullable String claimedAt,
                                     @NonNull String createdAt, @NonNull String updatedAt,
                                     @Nullable String lastError) {
        this.operationId = operationId;
        this.schoolId = schoolId;
        this.actorId = actorId;
        this.entityType = entityType;
        this.entityId = entityId;
        this.kind = kind;
        this.payloadCipher = payloadCipher;
        this.baseRevision = baseRevision;
        this.baseHash = baseHash;
        this.status = status;
        this.attempts = attempts;
        this.nextAttemptAt = nextAttemptAt;
        this.claimedAt = claimedAt;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.lastError = lastError;
    }
}
