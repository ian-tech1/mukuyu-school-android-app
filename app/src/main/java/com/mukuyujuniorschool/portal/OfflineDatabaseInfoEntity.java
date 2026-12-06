package com.mukuyujuniorschool.portal;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/** Initialization marker; it contains no school or user records. */
@Entity(tableName = "offline_database_info")
public final class OfflineDatabaseInfoEntity {
    @PrimaryKey
    @ColumnInfo(name = "id")
    public int id;

    @NonNull
    @ColumnInfo(name = "initialized_at")
    public String initializedAt;

    @ColumnInfo(name = "last_sync_attempt_at")
    public String lastSyncAttemptAt;

    @ColumnInfo(name = "last_successful_sync_at")
    public String lastSuccessfulSyncAt;

    @ColumnInfo(name = "last_sync_status")
    public String lastSyncStatus;

    public OfflineDatabaseInfoEntity(int id, @NonNull String initializedAt, String lastSyncAttemptAt,
                                     String lastSuccessfulSyncAt, String lastSyncStatus) {
        this.id = id;
        this.initializedAt = initializedAt;
        this.lastSyncAttemptAt = lastSyncAttemptAt;
        this.lastSuccessfulSyncAt = lastSuccessfulSyncAt;
        this.lastSyncStatus = lastSyncStatus;
    }
}
