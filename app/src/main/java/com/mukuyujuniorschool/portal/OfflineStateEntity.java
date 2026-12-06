package com.mukuyujuniorschool.portal;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/** Encrypted credentials and snapshot stored in the existing app-private SQLite file. */
@Entity(tableName = "offline_state")
public final class OfflineStateEntity {
    @PrimaryKey
    @ColumnInfo(name = "id")
    public int id;

    @ColumnInfo(name = "token_cipher")
    public byte[] tokenCipher;

    @ColumnInfo(name = "snapshot_cipher")
    public byte[] snapshotCipher;

    @ColumnInfo(name = "saved_at")
    public String savedAt;

    public OfflineStateEntity(int id, byte[] tokenCipher, byte[] snapshotCipher, String savedAt) {
        this.id = id;
        this.tokenCipher = tokenCipher;
        this.snapshotCipher = snapshotCipher;
        this.savedAt = savedAt;
    }
}
