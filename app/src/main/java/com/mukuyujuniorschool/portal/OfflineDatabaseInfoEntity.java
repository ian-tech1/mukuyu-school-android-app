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

    public OfflineDatabaseInfoEntity(int id, @NonNull String initializedAt) {
        this.id = id;
        this.initializedAt = initializedAt;
    }
}
