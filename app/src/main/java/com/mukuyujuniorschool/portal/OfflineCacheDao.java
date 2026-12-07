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

    @Query("SELECT * FROM authorized_workspace_cache WHERE id = 1 LIMIT 1")
    AuthorizedWorkspaceEntity getAuthorizedWorkspace();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void saveAuthorizedWorkspace(AuthorizedWorkspaceEntity workspace);

    @Query("DELETE FROM authorized_workspace_cache")
    void clearAuthorizedWorkspace();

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

    @Query("SELECT COUNT(*) FROM offline_pending_operations")
    int countOperations();

    @Query("DELETE FROM offline_pending_operations WHERE id = :id")
    void deleteOperation(long id);

    @Query("DELETE FROM offline_pending_operations")
    void clearOperations();

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertLocalFirstOperation(LocalFirstOperationEntity operation);

    @Query("SELECT * FROM local_first_operations WHERE (status = 'pending' OR status = 'failed') "
        + "AND (next_attempt_at IS NULL OR next_attempt_at <= :now) ORDER BY created_at LIMIT :limit")
    List<LocalFirstOperationEntity> getDueLocalFirstOperations(String now, int limit);

    @Query("SELECT * FROM local_first_operations WHERE operation_id = :operationId LIMIT 1")
    LocalFirstOperationEntity getLocalFirstOperation(String operationId);

    @Query("UPDATE local_first_operations SET status = :status, attempts = :attempts, "
        + "next_attempt_at = :nextAttemptAt, updated_at = :updatedAt, last_error = :lastError "
        + "WHERE operation_id = :operationId")
    int updateLocalFirstOperation(String operationId, String status, int attempts,
                                  String nextAttemptAt, String updatedAt, String lastError);

    @Query("DELETE FROM local_first_operations WHERE status = 'acknowledged'")
    int pruneAcknowledgedLocalFirstOperations();

    @Query("SELECT COUNT(*) FROM local_first_operations WHERE status = :status")
    int countLocalFirstOperations(String status);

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
        boolean fullySuccessful = countOperations() == 0;
        String status = fullySuccessful ? "completed" : "completed_with_pending";
        saveSyncCompleted(savedAt, status, fullySuccessful);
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

    @Query("SELECT last_sync_attempt_at FROM offline_database_info WHERE id = 1 LIMIT 1")
    String getLastSyncAttemptAt();

    @Query("SELECT last_successful_sync_at FROM offline_database_info WHERE id = 1 LIMIT 1")
    String getLastSuccessfulSyncAt();

    @Query("SELECT last_sync_status FROM offline_database_info WHERE id = 1 LIMIT 1")
    String getLastSyncStatus();

    @Query("UPDATE offline_database_info SET last_sync_attempt_at = :timestamp, last_sync_status = 'in_progress' WHERE id = 1")
    int updateSyncStarted(String timestamp);

    @Query("INSERT OR IGNORE INTO offline_database_info (id, initialized_at, last_sync_attempt_at, last_successful_sync_at, last_sync_status) "
        + "VALUES (1, strftime('%Y-%m-%dT%H:%M:%fZ', 'now'), :timestamp, NULL, 'in_progress')")
    void insertSyncStarted(String timestamp);

    @Transaction
    default void recordSyncStarted(String timestamp) {
        if (updateSyncStarted(timestamp) == 0) insertSyncStarted(timestamp);
    }

    @Query("UPDATE offline_database_info SET last_sync_attempt_at = :timestamp, last_sync_status = 'failed' WHERE id = 1")
    int updateSyncFailed(String timestamp);

    @Query("INSERT OR IGNORE INTO offline_database_info (id, initialized_at, last_sync_attempt_at, last_successful_sync_at, last_sync_status) "
        + "VALUES (1, strftime('%Y-%m-%dT%H:%M:%fZ', 'now'), :timestamp, NULL, 'failed')")
    void insertSyncFailed(String timestamp);

    @Transaction
    default void recordSyncFailed(String timestamp) {
        if (updateSyncFailed(timestamp) == 0) insertSyncFailed(timestamp);
    }

    @Query("UPDATE offline_database_info SET last_sync_attempt_at = :timestamp, "
        + "last_successful_sync_at = CASE WHEN :fullySuccessful THEN :timestamp ELSE last_successful_sync_at END, "
        + "last_sync_status = :status WHERE id = 1")
    int updateSyncCompleted(String timestamp, String status, boolean fullySuccessful);

    @Query("INSERT OR IGNORE INTO offline_database_info (id, initialized_at, last_sync_attempt_at, last_successful_sync_at, last_sync_status) "
        + "VALUES (1, strftime('%Y-%m-%dT%H:%M:%fZ', 'now'), :timestamp, "
        + "CASE WHEN :fullySuccessful THEN :timestamp ELSE NULL END, :status)")
    void insertSyncCompleted(String timestamp, String status, boolean fullySuccessful);

    @Transaction
    default void saveSyncCompleted(String timestamp, String status, boolean fullySuccessful) {
        if (updateSyncCompleted(timestamp, status, fullySuccessful) == 0) {
            insertSyncCompleted(timestamp, status, fullySuccessful);
        }
    }
}
