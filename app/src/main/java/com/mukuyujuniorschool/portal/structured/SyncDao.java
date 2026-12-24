package com.mukuyujuniorschool.portal.structured;

/**
 * Tranche 2 (A2) structured offline database. INERT: nothing in production
 * code opens this database yet; it is not wired to enrolment, sync or UI,
 * and its existence does not make the app work offline. Legacy cache/queue
 * behaviour is unchanged. See MukuyuNativeDatabase.
 */


import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Upsert;
import java.util.List;

/**
 * Local-only sync machinery: sync state, durable outbox, conflicts,
 * offline-auth verifier material, device enrolment, legacy-import state.
 * Outbox inserts use IGNORE so deterministic operation IDs make replays
 * and re-imports exactly-once at the storage layer.
 */
@Dao
public interface SyncDao {
    @Upsert void upsertSyncState(SyncStateEntity row);
    @Query("SELECT * FROM sync_state WHERE account_id = :accountId LIMIT 1")
    SyncStateEntity syncState(String accountId);

    /** Returns row id, or -1 when the operation already exists (duplicate). */
    @Insert(onConflict = OnConflictStrategy.IGNORE) long insertOutbox(OutboxOperationEntity row);
    @Query("SELECT * FROM outbox_operations WHERE account_id = :accountId AND operation_id = :operationId LIMIT 1")
    OutboxOperationEntity outboxOperation(String accountId, String operationId);
    // Dependency-blocked rows are excluded in SQL, not just skipped
    // in the processor: 500 dependents of one blocked operation at
    // the head of the queue used to fill the whole fetch window and
    // starve every later independent operation on every run.
    @Query("SELECT * FROM outbox_operations WHERE account_id = :accountId "
        + "AND state IN ('pending', 'failed') "
        + "AND (next_attempt_at IS NULL OR next_attempt_at <= :now) "
        + "AND (depends_on IS NULL OR depends_on = '' OR NOT EXISTS ("
        + "SELECT 1 FROM outbox_operations dep "
        + "WHERE dep.account_id = outbox_operations.account_id "
        + "AND dep.operation_id = outbox_operations.depends_on)) "
        + "ORDER BY seq LIMIT :limit")
    List<OutboxOperationEntity> dueOutbox(String accountId, String now, int limit);
    @Query("SELECT COUNT(*) FROM outbox_operations WHERE account_id = :accountId AND state = :state")
    int outboxCountByState(String accountId, String state);
    @Query("SELECT COALESCE(MAX(seq), 0) FROM outbox_operations WHERE account_id = :accountId")
    long maxOutboxSeq(String accountId);
    @Query("UPDATE outbox_operations SET state = :state, attempts = :attempts, "
        + "next_attempt_at = :nextAttemptAt, claimed_at = :claimedAt, "
        + "last_error_code = :errorCode, last_error_message = :errorMessage, updated_at = :updatedAt "
        + "WHERE account_id = :accountId AND operation_id = :operationId")
    int updateOutboxState(String accountId, String operationId, String state, int attempts,
                          String nextAttemptAt, String claimedAt, String errorCode,
                          String errorMessage, String updatedAt);
    @Query("DELETE FROM outbox_operations WHERE account_id = :accountId AND operation_id = :operationId")
    int deleteOutbox(String accountId, String operationId);

    @Upsert void upsertConflict(ConflictEntity row);

    @Query("SELECT * FROM conflicts WHERE id = :id LIMIT 1")
    ConflictEntity conflictById(String id);
    @Query("SELECT * FROM conflicts WHERE account_id = :accountId AND state = 'open' ORDER BY created_at LIMIT :limit OFFSET :offset")
    List<ConflictEntity> openConflictsPage(String accountId, int limit, int offset);

    @Upsert void upsertOfflineAuth(OfflineAuthEntity row);
    @Query("SELECT * FROM offline_auth WHERE account_id = :accountId LIMIT 1")
    OfflineAuthEntity offlineAuth(String accountId);

    @Upsert void upsertDeviceEnrolment(DeviceEnrolmentEntity row);
    @Query("SELECT * FROM device_enrolment WHERE account_id = :accountId LIMIT 1")
    DeviceEnrolmentEntity deviceEnrolment(String accountId);

    @Upsert void upsertLegacyImportState(LegacyImportStateEntity row);
    @Query("SELECT * FROM legacy_import_state WHERE account_id = :accountId LIMIT 1")
    LegacyImportStateEntity legacyImportState(String accountId);
}
