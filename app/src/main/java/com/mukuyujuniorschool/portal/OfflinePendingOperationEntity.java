package com.mukuyujuniorschool.portal;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Payload bytes contain an AES-GCM encrypted, allowlisted pending mark change. */
@Entity(tableName = "offline_pending_operations", indices = {@Index(value = {"status"})})
public final class OfflinePendingOperationEntity {
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    public long id;

    @NonNull
    @ColumnInfo(name = "payload_cipher")
    public byte[] payloadCipher;

    @NonNull
    @ColumnInfo(name = "status")
    public String status;

    @NonNull
    @ColumnInfo(name = "updated_at")
    public String updatedAt;

    public OfflinePendingOperationEntity(long id, @NonNull byte[] payloadCipher,
                                         @NonNull String status, @NonNull String updatedAt) {
        this.id = id;
        this.payloadCipher = payloadCipher;
        this.status = status;
        this.updatedAt = updatedAt;
    }
}
