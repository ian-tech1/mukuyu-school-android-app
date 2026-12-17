package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import java.io.File;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class OfflineRoomV5MigrationTest {
    @Test
    public void v4MigrationAddsIsolatedWorkspaceTableAndPreservesPairedStateAndPendingQueue() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "room_v4_to_v5_workspace_cache_test.db";
        context.deleteDatabase(name);
        File path = context.getDatabasePath(name);
        File parent = path.getParentFile();
        if (parent != null) parent.mkdirs();
        byte[] tokenCipher = new byte[]{41, 9, 7, 3};
        byte[] pairedSnapshot = new byte[]{82, 6, 2, 1};
        byte[] pendingCipher = new byte[]{13, 27, 31};
        String downloadedAt = "2026-12-01T10:15:00Z";
        SQLiteDatabase v4 = SQLiteDatabase.openOrCreateDatabase(path, null);
        v4.execSQL("CREATE TABLE offline_state (id INTEGER NOT NULL PRIMARY KEY, token_cipher BLOB, snapshot_cipher BLOB, saved_at TEXT)");
        v4.execSQL("CREATE TABLE offline_database_info (id INTEGER NOT NULL PRIMARY KEY, initialized_at TEXT NOT NULL, last_sync_attempt_at TEXT, last_successful_sync_at TEXT, last_sync_status TEXT)");
        v4.execSQL("CREATE TABLE offline_pending_operations (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, payload_cipher BLOB NOT NULL, status TEXT NOT NULL, updated_at TEXT NOT NULL)");
        v4.execSQL("CREATE INDEX index_offline_pending_operations_status ON offline_pending_operations (status)");
        v4.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)");
        v4.execSQL("INSERT INTO room_master_table (id, identity_hash) VALUES (42, '9a6d65d4fe4f66a9391b8ad0aee7c72b')");
        v4.execSQL("INSERT INTO offline_state (id, token_cipher, snapshot_cipher, saved_at) VALUES (1, ?, ?, ?)",
            new Object[]{tokenCipher, pairedSnapshot, downloadedAt});
        v4.execSQL("INSERT INTO offline_database_info (id, initialized_at, last_sync_attempt_at, last_successful_sync_at, last_sync_status) VALUES (1, '2026-11-30T09:00:00Z', ?, ?, 'completed_with_pending')",
            new Object[]{downloadedAt, "2026-11-30T09:00:00Z"});
        v4.execSQL("INSERT INTO offline_pending_operations (id, payload_cipher, status, updated_at) VALUES (12, ?, 'pending', ?)",
            new Object[]{pendingCipher, downloadedAt});
        v4.setVersion(4);
        v4.close();

        OfflineRoomDatabase database = Room.databaseBuilder(context, OfflineRoomDatabase.class, name)
            .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries().build();
        try {
            OfflineCacheDao dao = database.cacheDao();
            OfflineStateEntity state = dao.getState();
            assertEquals(8, database.getOpenHelper().getReadableDatabase().getVersion());
            assertArrayEquals(tokenCipher, state.tokenCipher);
            assertNull(state.tokenActorHash);
            assertArrayEquals(pairedSnapshot, state.snapshotCipher);
            assertNull(state.snapshotActorHash);
            assertEquals(downloadedAt, state.savedAt);
            assertEquals(12, dao.getOperations().get(0).id);
            assertArrayEquals(pendingCipher, dao.getOperations().get(0).payloadCipher);
            // Migration preserves legacy ciphertext but cannot prove which account owns it.
            // It must stay unbound until an authenticated source establishes provenance.
            assertNull(state.tokenActorHash);
            assertNull(state.snapshotActorHash);
            assertArrayEquals(tokenCipher, state.tokenCipher);
            assertArrayEquals(pairedSnapshot, state.snapshotCipher);
            assertNull(dao.getAuthorizedWorkspace());
            assertEquals("completed_with_pending", dao.getLastSyncStatus());
            assertTrue(OfflineRoomDatabase.integrityCheckOk(database.getOpenHelper().getReadableDatabase()));
        } finally {
            database.close();
            context.deleteDatabase(name);
        }
    }
}
