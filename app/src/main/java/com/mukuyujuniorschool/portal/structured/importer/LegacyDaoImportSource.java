package com.mukuyujuniorschool.portal.structured.importer;

/**
 * Tranche 2 (A3) legacy import into the structured database. INERT and
 * flag-gated: nothing in production calls this yet. Legacy cache/queue
 * rows are read only and never deleted or rewritten by the importer;
 * "marked migrated" is recorded in structured legacy_import_state and in
 * each outbox row's origin/legacy payload, because legacy tables have no
 * marker column and adding one would change the legacy schema.
 */

import android.database.Cursor;
import androidx.annotation.Nullable;
import com.mukuyujuniorschool.portal.AuthorizedWorkspaceEntity;
import com.mukuyujuniorschool.portal.LocalFirstOperationEntity;
import com.mukuyujuniorschool.portal.OfflineCacheDao;
import com.mukuyujuniorschool.portal.OfflinePendingOperationEntity;
import com.mukuyujuniorschool.portal.OfflineRoomDatabase;
import com.mukuyujuniorschool.portal.OfflineStateEntity;
import java.util.ArrayList;
import java.util.List;

/**
 * Production-shaped read-only adapter over the legacy Room database.
 * Uses existing legacy entities/DAO reads; OfflineCacheStore is not
 * modified or called (tranche-1 #23/#24 own it), so the payload
 * decryptor is injected by future enrolment wiring.
 *
 * <p>Gen 2 rows are read with a raw SELECT because OfflineCacheDao has
 * no list-all query (only due/in-flight/count) and adding one would
 * modify a tranche-1-owned file. The query is read-only.
 *
 * <p>Not called from any production path in this tranche.
 */
public final class LegacyDaoImportSource implements LegacyImportSource {
    private final OfflineRoomDatabase legacyDb;
    private final LegacyPayloadDecryptor decryptor;

    public LegacyDaoImportSource(OfflineRoomDatabase legacyDb, LegacyPayloadDecryptor decryptor) {
        this.legacyDb = legacyDb;
        this.decryptor = decryptor;
    }

    private OfflineCacheDao dao() { return legacyDb.cacheDao(); }

    @Nullable
    @Override
    public String legacyActorHash() {
        AuthorizedWorkspaceEntity workspace = dao().getAuthorizedWorkspace();
        if (workspace != null && workspace.actorHash != null) return workspace.actorHash;
        OfflineStateEntity state = dao().getState();
        if (state != null && state.snapshotActorHash != null) return state.snapshotActorHash;
        return state == null ? null : state.tokenActorHash;
    }

    @Nullable
    @Override
    public String snapshotJson() throws Exception {
        OfflineStateEntity state = dao().getState();
        if (state == null || state.snapshotCipher == null) return null;
        return decryptor.decrypt(state.snapshotCipher);
    }

    @Override
    public List<OfflinePendingOperationEntity> gen1Operations() {
        return dao().getOperations();
    }

    @Override
    public List<LocalFirstOperationEntity> gen2Operations() {
        List<LocalFirstOperationEntity> rows = new ArrayList<>();
        Cursor cursor = legacyDb.getOpenHelper().getReadableDatabase().query(
            "SELECT operation_id, school_id, actor_id, entity_type, entity_id, kind, "
                + "payload_cipher, base_revision, base_hash, status, attempts, "
                + "next_attempt_at, claimed_at, created_at, updated_at, last_error "
                + "FROM local_first_operations ORDER BY created_at, operation_id");
        try {
            while (cursor.moveToNext()) {
                rows.add(new LocalFirstOperationEntity(
                    cursor.getString(0), cursor.getString(1), cursor.getString(2),
                    cursor.getString(3), cursor.getString(4), cursor.getString(5),
                    cursor.getBlob(6),
                    cursor.isNull(7) ? null : cursor.getLong(7),
                    cursor.getString(8), cursor.getString(9), cursor.getInt(10),
                    cursor.getString(11), cursor.getString(12), cursor.getString(13),
                    cursor.getString(14), cursor.getString(15)));
            }
        } finally {
            cursor.close();
        }
        return rows;
    }

    @Override
    public LegacyPayloadDecryptor decryptor() { return decryptor; }
}
