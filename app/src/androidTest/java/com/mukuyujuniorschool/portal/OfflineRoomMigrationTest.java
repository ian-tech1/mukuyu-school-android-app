package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import java.io.File;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class OfflineRoomMigrationTest {
    private static final String LEGACY_CREATE = "CREATE TABLE offline_state (id INTEGER PRIMARY KEY CHECK (id = 1), token_cipher BLOB, snapshot_cipher BLOB, saved_at TEXT)";

    @Test
    public void newInstallCreatesRoomTablesAndQueueSurvivesDatabaseRestart() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "room_first_launch_test.db";
        context.deleteDatabase(name);
        OfflineRoomDatabase database = Room.databaseBuilder(context, OfflineRoomDatabase.class, name)
            .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
            .addCallback(OfflineRoomDatabase.INITIALIZATION_CALLBACK)
            .allowMainThreadQueries()
            .build();
        try {
            database.getOpenHelper().getWritableDatabase();
            assertNull(database.cacheDao().getState());
            assertNotNull(database.cacheDao().getInitializedAt());
            assertEquals(8, database.getOpenHelper().getReadableDatabase().getVersion());
            assertTrue(OfflineRoomDatabase.integrityCheckOk(database.getOpenHelper().getReadableDatabase()));
            assertEquals(0, database.cacheDao().getOperations().size());
            byte[] encryptedOperation = new byte[]{12, 77, 4, 19, 58, 11};
            long operationId = database.cacheDao().saveOperation(new OfflinePendingOperationEntity(
                0, encryptedOperation, OfflineCacheStore.OP_PENDING, "2026-11-04T10:15:00Z"));
            long genericInsert = database.cacheDao().insertLocalFirstOperation(new LocalFirstOperationEntity(
                "generic-room-reopen", "school-1", "actor-1", "dailyAttendance", "attendance-1", "update",
                new byte[]{9, 8, 7}, null, null, "pending", 0, null, null,
                "2026-11-04T10:15:00Z", "2026-11-04T10:15:00Z", null));
            assertEquals(1, genericInsert);
            database.close();
            database = Room.databaseBuilder(context, OfflineRoomDatabase.class, name)
                .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
                .allowMainThreadQueries().build();
            assertEquals(1, database.cacheDao().getOperations().size());
            assertEquals(operationId, database.cacheDao().getOperations().get(0).id);
            assertArrayEquals(encryptedOperation, database.cacheDao().getOperations().get(0).payloadCipher);
            LocalFirstOperationEntity generic = database.cacheDao().getLocalFirstOperation("generic-room-reopen");
            assertNotNull(generic);
            assertEquals("pending", generic.status);
            assertNull(generic.claimedAt);
            assertArrayEquals(new byte[]{9, 8, 7}, generic.payloadCipher);
        } finally {
            database.close();
            context.deleteDatabase(name);
        }
    }

    @Test
    public void migrationFromVersionOnePreservesEncryptedStateAndTimestamp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "room_legacy_migration_test.db";
        context.deleteDatabase(name);
        File path = context.getDatabasePath(name);
        File parent = path.getParentFile();
        if (parent != null) parent.mkdirs();

        byte[] tokenCipher = new byte[]{12, 3, 7, 21, 44, 91};
        byte[] snapshotCipher = new byte[]{12, 81, 16, 29, 88, 2, 54};
        String savedAt = "2026-11-04T10:15:00Z";
        SQLiteDatabase legacy = SQLiteDatabase.openOrCreateDatabase(path, null);
        legacy.execSQL(LEGACY_CREATE);
        legacy.execSQL("INSERT INTO offline_state (id, token_cipher, snapshot_cipher, saved_at) VALUES (1, ?, ?, ?)",
            new Object[]{tokenCipher, snapshotCipher, savedAt});
        legacy.setVersion(1);
        legacy.close();

        OfflineRoomDatabase database = Room.databaseBuilder(context, OfflineRoomDatabase.class, name)
            .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
            .addCallback(OfflineRoomDatabase.INITIALIZATION_CALLBACK)
            .allowMainThreadQueries()
            .build();
        try {
            OfflineStateEntity state = database.cacheDao().getState();
            assertNotNull(state);
            assertArrayEquals(tokenCipher, state.tokenCipher);
            assertArrayEquals(snapshotCipher, state.snapshotCipher);
            assertEquals(savedAt, state.savedAt);
            assertNotNull(database.cacheDao().getInitializedAt());
            assertEquals(8, database.getOpenHelper().getReadableDatabase().getVersion());
            assertEquals(0, database.cacheDao().getOperations().size());
        } finally {
            database.close();
            context.deleteDatabase(name);
        }
    }

    @Test
    public void versionTwoUpgradeAddsQueueWithoutChangingCachedCiphertext() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "room_v2_to_v3_test.db";
        context.deleteDatabase(name);
        File path = context.getDatabasePath(name);
        File parent = path.getParentFile();
        if (parent != null) parent.mkdirs();
        byte[] tokenCipher = new byte[]{12, 3, 7, 21, 44, 91};
        byte[] snapshotCipher = new byte[]{12, 81, 16, 29, 88, 2, 54};
        String savedAt = "2026-11-04T10:15:00Z";
        SQLiteDatabase v2 = SQLiteDatabase.openOrCreateDatabase(path, null);
        v2.execSQL("CREATE TABLE offline_state (id INTEGER NOT NULL PRIMARY KEY, token_cipher BLOB, snapshot_cipher BLOB, saved_at TEXT)");
        v2.execSQL("CREATE TABLE offline_database_info (id INTEGER NOT NULL PRIMARY KEY, initialized_at TEXT NOT NULL)");
        v2.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)");
        v2.execSQL("INSERT INTO room_master_table (id, identity_hash) VALUES (42, '3fdab90d6410d342d6a92c24d481ba1a')");
        v2.execSQL("INSERT INTO offline_state (id, token_cipher, snapshot_cipher, saved_at) VALUES (1, ?, ?, ?)",
            new Object[]{tokenCipher, snapshotCipher, savedAt});
        v2.execSQL("INSERT INTO offline_database_info (id, initialized_at) VALUES (1, '2026-11-04T10:00:00Z')");
        v2.setVersion(2);
        v2.close();

        OfflineRoomDatabase database = Room.databaseBuilder(context, OfflineRoomDatabase.class, name)
            .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries().build();
        try {
            OfflineStateEntity state = database.cacheDao().getState();
            assertNotNull(state);
            assertArrayEquals(tokenCipher, state.tokenCipher);
            assertArrayEquals(snapshotCipher, state.snapshotCipher);
            assertEquals(savedAt, state.savedAt);
            assertEquals(8, database.getOpenHelper().getReadableDatabase().getVersion());
            assertNotNull(database.cacheDao().getInitializedAt());
            assertEquals(0, database.cacheDao().getOperations().size());
        } finally {
            database.close();
            context.deleteDatabase(name);
        }
    }

    @Test
    public void versionThreeUpgradePreservesRowsAndTracksOnlyFullySuccessfulSyncs() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "room_v3_to_v4_sync_metadata_test.db";
        context.deleteDatabase(name);
        File path = context.getDatabasePath(name);
        File parent = path.getParentFile();
        if (parent != null) parent.mkdirs();
        byte[] tokenCipher = new byte[]{31, 7, 5, 81};
        byte[] snapshotCipher = new byte[]{92, 11, 14, 2, 55};
        byte[] queueCipher = new byte[]{17, 66, 5, 33};
        String downloadedAt = "2026-11-04T10:15:00Z";
        SQLiteDatabase v3 = SQLiteDatabase.openOrCreateDatabase(path, null);
        v3.execSQL("CREATE TABLE offline_state (id INTEGER NOT NULL PRIMARY KEY, token_cipher BLOB, snapshot_cipher BLOB, saved_at TEXT)");
        v3.execSQL("CREATE TABLE offline_database_info (id INTEGER NOT NULL PRIMARY KEY, initialized_at TEXT NOT NULL)");
        v3.execSQL("CREATE TABLE offline_pending_operations (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, payload_cipher BLOB NOT NULL, status TEXT NOT NULL, updated_at TEXT NOT NULL)");
        v3.execSQL("CREATE INDEX index_offline_pending_operations_status ON offline_pending_operations (status)");
        v3.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)");
        v3.execSQL("INSERT INTO room_master_table (id, identity_hash) VALUES (42, '98861ddae0ef2a29222790dbbe0d27b4')");
        v3.execSQL("INSERT INTO offline_state (id, token_cipher, snapshot_cipher, saved_at) VALUES (1, ?, ?, ?)",
            new Object[]{tokenCipher, snapshotCipher, downloadedAt});
        v3.execSQL("INSERT INTO offline_database_info (id, initialized_at) VALUES (1, '2026-11-04T10:00:00Z')");
        v3.execSQL("INSERT INTO offline_pending_operations (id, payload_cipher, status, updated_at) VALUES (9, ?, 'pending', ?)",
            new Object[]{queueCipher, downloadedAt});
        v3.setVersion(3);
        v3.close();

        OfflineRoomDatabase database = Room.databaseBuilder(context, OfflineRoomDatabase.class, name)
            .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries().build();
        try {
            OfflineCacheDao dao = database.cacheDao();
            OfflineStateEntity state = dao.getState();
            assertNotNull(state);
            assertArrayEquals(tokenCipher, state.tokenCipher);
            assertArrayEquals(snapshotCipher, state.snapshotCipher);
            assertEquals(downloadedAt, state.savedAt);
            assertEquals(9, dao.getOperations().get(0).id);
            assertArrayEquals(queueCipher, dao.getOperations().get(0).payloadCipher);
            assertEquals(8, database.getOpenHelper().getReadableDatabase().getVersion());
            assertNull(dao.getLastSyncAttemptAt());
            assertNull(dao.getLastSuccessfulSyncAt());
            assertNull(dao.getLastSyncStatus());

            String startedAt = "2026-11-04T10:20:00Z";
            dao.recordSyncStarted(startedAt);
            assertEquals(startedAt, dao.getLastSyncAttemptAt());
            assertEquals("in_progress", dao.getLastSyncStatus());
            dao.recordSyncFailed("2026-11-04T10:21:00Z");
            assertEquals("failed", dao.getLastSyncStatus());
            assertNull(dao.getLastSuccessfulSyncAt());
            dao.saveSyncResult(new byte[]{6, 8, 10}, "2026-11-04T10:22:00Z", null,
                Collections.emptyList(), Collections.emptyList(), null);
            assertEquals("completed_with_pending", dao.getLastSyncStatus());
            assertNull(dao.getLastSuccessfulSyncAt());
            dao.deleteOperation(9);
            dao.saveSyncResult(new byte[]{7, 9, 11}, "2026-11-04T10:23:00Z", null,
                Collections.emptyList(), Collections.emptyList(), null);
            assertEquals("completed", dao.getLastSyncStatus());
            assertEquals("2026-11-04T10:23:00Z", dao.getLastSuccessfulSyncAt());
            dao.recordSyncStarted("2026-11-04T10:24:00Z");
            dao.recordSyncFailed("2026-11-04T10:25:00Z");
            assertEquals("failed", dao.getLastSyncStatus());
            assertEquals("2026-11-04T10:23:00Z", dao.getLastSuccessfulSyncAt());
            database.close();
            database = Room.databaseBuilder(context, OfflineRoomDatabase.class, name)
                .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
                .allowMainThreadQueries().build();
            dao = database.cacheDao();
            assertEquals("failed", dao.getLastSyncStatus());
            assertEquals("2026-11-04T10:23:00Z", dao.getLastSuccessfulSyncAt());
        } finally {
            database.close();
            context.deleteDatabase(name);
        }
    }
}
