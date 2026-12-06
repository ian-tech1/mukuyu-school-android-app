package com.mukuyujuniorschool.portal;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import java.util.List;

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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long saveOperation(OfflinePendingOperationEntity operation);

    @Query("SELECT * FROM offline_pending_operations ORDER BY id")
    List<OfflinePendingOperationEntity> getOperations();

    @Query("DELETE FROM offline_pending_operations WHERE id = :id")
    void deleteOperation(long id);

    @Query("DELETE FROM offline_pending_operations")
    void clearOperations();

    @Transaction
    default void saveOfflineMark(byte[] snapshotCipher, String savedAt, OfflinePendingOperationEntity operation) {
        saveSnapshotCipher(snapshotCipher, savedAt);
        saveOperation(operation);
    }

    @Transaction
    default void saveSyncResult(byte[] snapshotCipher, String savedAt, List<Long> deleteIds,
                                List<OfflinePendingOperationEntity> updatedOperations) {
        saveSnapshotCipher(snapshotCipher, savedAt);
        for (Long id : deleteIds) deleteOperation(id);
        for (OfflinePendingOperationEntity operation : updatedOperations) saveOperation(operation);
    }

    @Transaction
    default void resolveConflict(byte[] snapshotCipher, String savedAt, long operationId,
                                 OfflinePendingOperationEntity updatedOperation, boolean deleteOperation) {
        saveSnapshotCipher(snapshotCipher, savedAt);
        if (deleteOperation) deleteOperation(operationId);
        else saveOperation(updatedOperation);
    }

    @Query("DELETE FROM offline_state")
    void clearState();

    @Query("SELECT initialized_at FROM offline_database_info WHERE id = 1 LIMIT 1")
    String getInitializedAt();
}
