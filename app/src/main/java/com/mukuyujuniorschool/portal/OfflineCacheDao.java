package com.mukuyujuniorschool.portal;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import java.util.List;

@Dao
public interface OfflineCacheDao {
    // Android CursorWindow is ~2 MB: a super_admin workspace envelope (core
    // records + preserved module caches) or paired snapshot can exceed it,
    // and a plain SELECT * then throws SQLiteBlobTooBigException on EVERY
    // read -- including the read before overwriting the row, so the
    // authorization could never be re-saved ("could not save the
    // authorization" toast) and pending edits were stranded behind it.
    // Read ciphertext in substr() chunks instead; schema unchanged,
    // existing oversized rows become readable and replaceable again.
    // Chunks MUST be hex-encoded: on Android/SQLCipher a substr() result
    // over a BLOB reaches Room's Cursor as TEXT, so getBlob() re-encodes
    // it as UTF-8 and corrupts NUL/high bytes -- the reassembled
    // ciphertext then fails AEAD tag verification on decrypt.
    // hex(substr(...)) is plain ASCII text and round-trips byte-exactly.
    // 128 KB of ciphertext -> 256 KB of hex, well under CursorWindow.
    int BLOB_CHUNK_BYTES = 128 * 1024;

    class WorkspaceMeta {
        public int id;
        public String actorHash;
        public String savedAt;
        public Integer payloadLength;
    }

    class StateMeta {
        public int id;
        public String tokenActorHash;
        public String snapshotActorHash;
        public String savedAt;
        public Integer tokenLength;
        public Integer snapshotLength;
    }

    @Query("SELECT id, actor_hash AS actorHash, saved_at AS savedAt, "
        + "length(payload_cipher) AS payloadLength FROM authorized_workspace_cache WHERE id = 1 LIMIT 1")
    WorkspaceMeta getAuthorizedWorkspaceMeta();

    // ANR round 2: transactional guards only compare the actor hash.
    // Reading the whole multi-MB ciphertext (chunked hex) for that
    // comparison saturated low-end CPUs at startup/sync time.
    @Query("SELECT actor_hash FROM authorized_workspace_cache WHERE id = 1 LIMIT 1")
    String getAuthorizedWorkspaceActorHash();

    @Query("SELECT hex(substr(payload_cipher, :offset, :length)) FROM authorized_workspace_cache WHERE id = 1 LIMIT 1")
    String getAuthorizedWorkspaceChunk(int offset, int length);

    @Query("SELECT id, token_actor_hash AS tokenActorHash, snapshot_actor_hash AS snapshotActorHash, "
        + "saved_at AS savedAt, length(token_cipher) AS tokenLength, "
        + "length(snapshot_cipher) AS snapshotLength FROM offline_state WHERE id = 1 LIMIT 1")
    StateMeta getStateMeta();

    @Query("SELECT hex(substr(token_cipher, :offset, :length)) FROM offline_state WHERE id = 1 LIMIT 1")
    String getTokenChunk(int offset, int length);

    @Query("SELECT hex(substr(snapshot_cipher, :offset, :length)) FROM offline_state WHERE id = 1 LIMIT 1")
    String getSnapshotChunk(int offset, int length);

    interface ChunkReader { String chunkAt(int offset); }

    /** Strict hex decode; null on odd length or any non-hex character. */
    static byte[] decodeHex(String hex) {
        if (hex == null || (hex.length() & 1) != 0) return null;
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    static byte[] readChunkedHex(Integer totalLength, ChunkReader chunkAt) {
        if (totalLength == null) return null;
        if (totalLength < 0) return null;
        if (totalLength == 0) return new byte[0];
        byte[] assembled = new byte[totalLength];
        int done = 0;
        while (done < totalLength) {
            // substr() is 1-indexed; each chunk must be exactly the
            // expected size so a truncated/corrupt chunk fails closed
            // here instead of surfacing later as an AEAD tag failure.
            int expected = Math.min(BLOB_CHUNK_BYTES, totalLength - done);
            byte[] chunk = decodeHex(chunkAt.chunkAt(done + 1));
            if (chunk == null || chunk.length != expected) return null;
            System.arraycopy(chunk, 0, assembled, done, expected);
            done += expected;
        }
        return assembled;
    }

    default OfflineStateEntity getState() {
        StateMeta meta = getStateMeta();
        if (meta == null) return null;
        byte[] token = readChunkedHex(meta.tokenLength,
            offset -> getTokenChunk(offset, BLOB_CHUNK_BYTES));
        byte[] snapshot = readChunkedHex(meta.snapshotLength,
            offset -> getSnapshotChunk(offset, BLOB_CHUNK_BYTES));
        return new OfflineStateEntity(meta.id, token, meta.tokenActorHash,
            snapshot, meta.snapshotActorHash, meta.savedAt);
    }

    default AuthorizedWorkspaceEntity getAuthorizedWorkspace() {
        WorkspaceMeta meta = getAuthorizedWorkspaceMeta();
        if (meta == null) return null;
        byte[] payload = readChunkedHex(meta.payloadLength,
            offset -> getAuthorizedWorkspaceChunk(offset, BLOB_CHUNK_BYTES));
        if (payload == null) return null;
        return new AuthorizedWorkspaceEntity(meta.id, meta.actorHash, payload, meta.savedAt);
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void saveAuthorizedWorkspace(AuthorizedWorkspaceEntity workspace);

    @Transaction
    default boolean saveWorkspaceWithoutSwitchingPendingEdits(AuthorizedWorkspaceEntity workspace) {
        String currentHash = getAuthorizedWorkspaceActorHash();
        boolean sameActor = currentHash != null
            && currentHash.equals(workspace.actorHash);
        if (hasQueuedOperations() && !sameActor) return false;
        saveAuthorizedWorkspace(workspace);
        return true;
    }

    @Transaction
    default boolean saveWorkspaceForActor(String expectedActorHash, AuthorizedWorkspaceEntity workspace) {
        String currentHash = getAuthorizedWorkspaceActorHash();
        if (expectedActorHash == null || currentHash == null || workspace == null
            || !expectedActorHash.equals(currentHash)
            || !expectedActorHash.equals(workspace.actorHash)) return false;
        saveAuthorizedWorkspace(workspace);
        return true;
    }

    @Query("DELETE FROM authorized_workspace_cache")
    void clearAuthorizedWorkspace();

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertState(OfflineStateEntity state);

    @Query("UPDATE offline_state SET token_cipher = :cipher, token_actor_hash = :actorHash WHERE id = 1")
    int updateToken(byte[] cipher, String actorHash);

    @Query("UPDATE offline_state SET snapshot_cipher = :cipher, snapshot_actor_hash = :actorHash, saved_at = :savedAt WHERE id = 1")
    int updateSnapshot(byte[] cipher, String savedAt, String actorHash);

    @Transaction
    default void saveTokenCipher(byte[] cipher, String actorHash) {
        if (updateToken(cipher, actorHash) == 0) {
            // IGNORE + re-update: a concurrent first save (bridge + worker
            // store instances) must not abort with a UNIQUE constraint and
            // must never REPLACE/wipe snapshot fields on the existing row.
            insertState(new OfflineStateEntity(1, cipher, actorHash, null, null, null));
            updateToken(cipher, actorHash);
        }
    }

    /** Save a token only after checking the actor and pending-edit guard in this transaction. */
    @Transaction
    default boolean saveTokenCipherForActor(byte[] cipher, String actorHash) {
        String currentHash = getAuthorizedWorkspaceActorHash();
        boolean sameActor = currentHash != null
            && currentHash.equals(actorHash);
        if (hasQueuedOperations() && !sameActor) return false;
        saveTokenCipher(cipher, actorHash);
        return true;
    }

    @Transaction
    default void saveSnapshotCipher(byte[] cipher, String savedAt, String actorHash) {
        if (updateSnapshot(cipher, savedAt, actorHash) == 0) {
            insertState(new OfflineStateEntity(1, null, null, cipher, actorHash, savedAt));
            updateSnapshot(cipher, savedAt, actorHash);
        }
    }

    @Transaction
    default boolean saveSnapshotForActor(byte[] cipher, String savedAt, String expectedActorHash) {
        String currentHash = getAuthorizedWorkspaceActorHash();
        if (expectedActorHash == null || currentHash == null
            || !expectedActorHash.equals(currentHash)) return false;
        saveSnapshotCipher(cipher, savedAt, expectedActorHash);
        return true;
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

    @Query("SELECT * FROM local_first_operations WHERE actor_id = :actorId AND ("
        + "((status = 'pending' OR status = 'failed') AND (next_attempt_at IS NULL OR next_attempt_at <= :now)) "
        + "OR (status = 'in_flight' AND claimed_at IS NOT NULL AND claimed_at <= :leaseExpiry)) "
        + "ORDER BY created_at LIMIT :limit")
    List<LocalFirstOperationEntity> getDueLocalFirstOperations(String actorId, String now, String leaseExpiry, int limit);

    @Query("SELECT * FROM local_first_operations WHERE operation_id = :operationId LIMIT 1")
    LocalFirstOperationEntity getLocalFirstOperation(String operationId);

    @Query("SELECT * FROM local_first_operations WHERE status = 'in_flight'")
    List<LocalFirstOperationEntity> getInFlightLocalFirstOperations();

    @Query("UPDATE local_first_operations SET status = :status, attempts = :attempts, "
        + "next_attempt_at = :nextAttemptAt, claimed_at = :claimedAt, updated_at = :updatedAt, last_error = :lastError "
        + "WHERE operation_id = :operationId")
    int updateLocalFirstOperation(String operationId, String status, int attempts,
                                  String nextAttemptAt, String claimedAt, String updatedAt, String lastError);

    @Query("DELETE FROM local_first_operations WHERE status = 'acknowledged'")
    int pruneAcknowledgedLocalFirstOperations();

    @Query("DELETE FROM local_first_operations WHERE operation_id = :operationId")
    int deleteLocalFirstOperation(String operationId);

    @Query("SELECT COUNT(*) FROM local_first_operations WHERE status = :status")
    int countLocalFirstOperations(String status);

    /** Gen-2 work that has not been acknowledged must block an account switch. */
    @Query("SELECT COUNT(*) FROM local_first_operations WHERE status != 'acknowledged'")
    int countNonAcknowledgedLocalFirstOperations();

    /**
     * True while either queue generation holds work that an account switch
     * could orphan or expose to the wrong actor: every Gen-1 row, plus every
     * Gen-2 row that is not yet acknowledged.
     */
    default boolean hasQueuedOperations() {
        return countOperations() > 0 || countNonAcknowledgedLocalFirstOperations() > 0;
    }

    @Query("DELETE FROM local_first_operations")
    void clearLocalFirstOperations();

    /**
     * Count rows holding ciphertext under the offline cache key, across the
     * token/snapshot state, the authorized workspace, and both queues.
     * Used to fail closed instead of silently re-keying over existing data.
     */
    @Query("SELECT (SELECT COUNT(*) FROM offline_state "
        + "WHERE token_cipher IS NOT NULL OR snapshot_cipher IS NOT NULL) "
        + "+ (SELECT COUNT(*) FROM authorized_workspace_cache "
        + "WHERE payload_cipher IS NOT NULL AND length(payload_cipher) > 0) "
        + "+ (SELECT COUNT(*) FROM offline_pending_operations) "
        + "+ (SELECT COUNT(*) FROM local_first_operations)")
    int countEncryptedRows();

    default boolean hasEncryptedData() {
        return countEncryptedRows() > 0;
    }

    /**
     * Wipe primitive: clear both queue generations, token/snapshot state and
     * the authorized workspace in one Room transaction, so a failure cannot
     * leave Gen-2 rows behind as undecryptable orphans after the key is
     * deleted. The caller deletes the Keystore key only after this commits.
     */
    @Transaction
    default void clearSensitiveOfflineData() {
        clearOperations();
        clearLocalFirstOperations();
        clearState();
        clearAuthorizedWorkspace();
    }

    @Transaction
    default void saveOfflineMark(byte[] snapshotCipher, String savedAt, String actorHash,
                                 OfflinePendingOperationEntity operation, AuthorizedWorkspaceEntity workspace) {
        saveSnapshotCipher(snapshotCipher, savedAt, actorHash);
        saveOperation(operation);
        if (workspace != null) saveAuthorizedWorkspace(workspace);
    }

    @Transaction
    default boolean saveOfflineMarkForActor(byte[] snapshotCipher, String savedAt, String actorHash,
                                            OfflinePendingOperationEntity operation,
                                            AuthorizedWorkspaceEntity workspace) {
        String currentHash = getAuthorizedWorkspaceActorHash();
        if (actorHash == null || currentHash == null || workspace == null
            || !actorHash.equals(currentHash) || !actorHash.equals(workspace.actorHash)) return false;
        saveSnapshotCipher(snapshotCipher, savedAt, actorHash);
        saveOperation(operation);
        saveAuthorizedWorkspace(workspace);
        return true;
    }

    @Transaction
    default void saveSyncResult(byte[] snapshotCipher, String savedAt, String actorHash,
                                List<Long> deleteIds, List<OfflinePendingOperationEntity> updatedOperations,
                                AuthorizedWorkspaceEntity workspace) {
        saveSnapshotCipher(snapshotCipher, savedAt, actorHash);
        if (workspace != null) saveAuthorizedWorkspace(workspace);
        for (Long id : deleteIds) deleteOperation(id);
        for (OfflinePendingOperationEntity operation : updatedOperations) saveOperation(operation);
        boolean fullySuccessful = countOperations() == 0
            && countLocalFirstOperations("pending") == 0
            && countLocalFirstOperations("in_flight") == 0
            && countLocalFirstOperations("conflict") == 0
            && countLocalFirstOperations("blocked") == 0;
        String status = fullySuccessful ? "completed" : "completed_with_pending";
        saveSyncCompleted(savedAt, status, fullySuccessful);
    }

    @Transaction
    default boolean saveSyncResultForActor(byte[] snapshotCipher, String savedAt, String actorHash,
                                           List<Long> deleteIds,
                                           List<OfflinePendingOperationEntity> updatedOperations,
                                           AuthorizedWorkspaceEntity workspace) {
        return saveSyncResultForActor(snapshotCipher, savedAt, actorHash, deleteIds,
            updatedOperations, java.util.Collections.emptyList(), workspace);
    }

    @Transaction
    default boolean saveSyncResultForActor(byte[] snapshotCipher, String savedAt, String actorHash,
                                           List<Long> deleteIds,
                                           List<OfflinePendingOperationEntity> updatedOperations,
                                           List<LocalFirstOperationEntity> localFirstUpdates,
                                           AuthorizedWorkspaceEntity workspace) {
        String currentHash = getAuthorizedWorkspaceActorHash();
        if (actorHash == null || currentHash == null || workspace == null
            || !actorHash.equals(currentHash) || !actorHash.equals(workspace.actorHash)) return false;
        saveSnapshotCipher(snapshotCipher, savedAt, actorHash);
        saveAuthorizedWorkspace(workspace);
        for (Long id : deleteIds) deleteOperation(id);
        for (OfflinePendingOperationEntity operation : updatedOperations) saveOperation(operation);
        for (LocalFirstOperationEntity operation : localFirstUpdates) {
            updateLocalFirstOperation(operation.operationId, operation.status, operation.attempts,
                operation.nextAttemptAt, operation.claimedAt, operation.updatedAt, operation.lastError);
        }
        boolean fullySuccessful = countOperations() == 0
            && countLocalFirstOperations("pending") == 0
            && countLocalFirstOperations("in_flight") == 0
            && countLocalFirstOperations("conflict") == 0
            && countLocalFirstOperations("blocked") == 0;
        String status = fullySuccessful ? "completed" : "completed_with_pending";
        saveSyncCompleted(savedAt, status, fullySuccessful);
        return true;
    }

    @Transaction
    default void resolveConflict(byte[] snapshotCipher, String savedAt, String actorHash, long operationId,
                                 OfflinePendingOperationEntity updatedOperation, boolean deleteOperation,
                                 AuthorizedWorkspaceEntity workspace) {
        saveSnapshotCipher(snapshotCipher, savedAt, actorHash);
        if (workspace != null) saveAuthorizedWorkspace(workspace);
        if (deleteOperation) deleteOperation(operationId);
        else saveOperation(updatedOperation);
    }

    @Transaction
    default boolean resolveConflictForActor(byte[] snapshotCipher, String savedAt, String actorHash,
                                            long operationId, OfflinePendingOperationEntity updatedOperation,
                                            boolean deleteOperation, AuthorizedWorkspaceEntity workspace) {
        String currentHash = getAuthorizedWorkspaceActorHash();
        if (actorHash == null || currentHash == null || workspace == null
            || !actorHash.equals(currentHash) || !actorHash.equals(workspace.actorHash)) return false;
        saveSnapshotCipher(snapshotCipher, savedAt, actorHash);
        saveAuthorizedWorkspace(workspace);
        if (deleteOperation) deleteOperation(operationId);
        else saveOperation(updatedOperation);
        return true;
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
