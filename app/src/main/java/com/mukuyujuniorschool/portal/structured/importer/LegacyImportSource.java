package com.mukuyujuniorschool.portal.structured.importer;

/**
 * Tranche 2 (A3) legacy import into the structured database. INERT and
 * flag-gated: nothing in production calls this yet. Legacy cache/queue
 * rows are read only and never deleted or rewritten by the importer;
 * "marked migrated" is recorded in structured legacy_import_state and in
 * each outbox row's origin/legacy payload, because legacy tables have no
 * marker column and adding one would change the legacy schema.
 */


import androidx.annotation.Nullable;
import com.mukuyujuniorschool.portal.LocalFirstOperationEntity;
import com.mukuyujuniorschool.portal.OfflinePendingOperationEntity;
import java.util.List;

/** Read-only view of legacy state for the importer. */
public interface LegacyImportSource {
    /** SHA-256 hex actor hash bound to the legacy snapshot/workspace, or null if none. */
    @Nullable String legacyActorHash() throws Exception;
    /** Decrypted legacy snapshot JSON, or null if no snapshot is stored. */
    @Nullable String snapshotJson() throws Exception;
    /** Gen 1 queue rows (offline_pending_operations), oldest first. */
    List<OfflinePendingOperationEntity> gen1Operations() throws Exception;
    /** Gen 2 queue rows (local_first_operations), oldest first. */
    List<LocalFirstOperationEntity> gen2Operations() throws Exception;
    LegacyPayloadDecryptor decryptor();
}
