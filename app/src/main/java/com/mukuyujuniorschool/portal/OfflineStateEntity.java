package com.mukuyujuniorschool.portal;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/** Encrypted credentials and account-bound snapshot stored in the app-private SQLite file. */
@Entity(tableName = "offline_state")
public final class OfflineStateEntity {
    @PrimaryKey
    @ColumnInfo(name = "id")
    public int id;

    @ColumnInfo(name = "token_cipher")
    public byte[] tokenCipher;

    @ColumnInfo(name = "token_actor_hash")
    public String tokenActorHash;

    @ColumnInfo(name = "snapshot_cipher")
    public byte[] snapshotCipher;

    @ColumnInfo(name = "snapshot_actor_hash")
    public String snapshotActorHash;

    @ColumnInfo(name = "saved_at")
    public String savedAt;

    public OfflineStateEntity(int id, byte[] tokenCipher, String tokenActorHash,
                              byte[] snapshotCipher, String snapshotActorHash, String savedAt) {
        this.id = id;
        this.tokenCipher = tokenCipher;
        this.tokenActorHash = tokenActorHash;
        this.snapshotCipher = snapshotCipher;
        this.snapshotActorHash = snapshotActorHash;
        this.savedAt = savedAt;
    }
}
