package com.mukuyujuniorschool.portal;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;
import androidx.annotation.NonNull;

/** One latest account-scoped portal workspace, encrypted independently of the paired sync snapshot. */
@Entity(tableName = "authorized_workspace_cache")
public final class AuthorizedWorkspaceEntity {
    @PrimaryKey
    @ColumnInfo(name = "id")
    public int id;

    @NonNull
    @ColumnInfo(name = "actor_hash")
    public String actorHash;

    @NonNull
    @ColumnInfo(name = "payload_cipher")
    public byte[] payloadCipher;

    @NonNull
    @ColumnInfo(name = "saved_at")
    public String savedAt;

    public AuthorizedWorkspaceEntity(int id, String actorHash, byte[] payloadCipher, String savedAt) {
        this.id = id;
        this.actorHash = actorHash;
        this.payloadCipher = payloadCipher;
        this.savedAt = savedAt;
    }
}
