package com.mukuyujuniorschool.portal;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

@Dao
public interface OfflineCacheDao {
    @Query("SELECT * FROM offline_state WHERE id = 1 LIMIT 1")
    OfflineStateEntity getState();

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertState(OfflineStateEntity state);

    @Query("UPDATE offline_state SET token_cipher = :cipher WHERE id = 1")
    int updateToken(byte[] cipher);

    @Query("UPDATE offline_state SET snapshot_cipher = :cipher, saved_at = :savedAt WHERE id = 1")
    int updateSnapshot(byte[] cipher, String savedAt);

    @Transaction
    default void saveTokenCipher(byte[] cipher) {
        if (updateToken(cipher) == 0) insertState(new OfflineStateEntity(1, cipher, null, null));
    }

    @Transaction
    default void saveSnapshotCipher(byte[] cipher, String savedAt) {
        if (updateSnapshot(cipher, savedAt) == 0) insertState(new OfflineStateEntity(1, null, cipher, savedAt));
    }

    @Query("DELETE FROM offline_state")
    void clearState();

    @Query("SELECT initialized_at FROM offline_database_info WHERE id = 1 LIMIT 1")
    String getInitializedAt();
}
