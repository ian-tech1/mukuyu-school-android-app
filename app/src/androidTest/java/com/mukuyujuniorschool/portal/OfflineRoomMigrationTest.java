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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

@RunWith(AndroidJUnit4.class)
public final class OfflineRoomMigrationTest {
    private static final String LEGACY_CREATE = "CREATE TABLE offline_state (id INTEGER PRIMARY KEY CHECK (id = 1), token_cipher BLOB, snapshot_cipher BLOB, saved_at TEXT)";

    @Test
    public void newInstallCreatesRoomTablesAndInitializationStatus() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "room_first_launch_test.db";
        context.deleteDatabase(name);
        OfflineRoomDatabase database = Room.databaseBuilder(context, OfflineRoomDatabase.class, name)
            .addMigrations(OfflineRoomDatabase.MIGRATION_1_2)
            .addCallback(OfflineRoomDatabase.INITIALIZATION_CALLBACK)
            .allowMainThreadQueries()
            .build();
        try {
            database.getOpenHelper().getWritableDatabase();
            assertNull(database.cacheDao().getState());
            assertNotNull(database.cacheDao().getInitializedAt());
            assertEquals(2, database.getOpenHelper().getReadableDatabase().getVersion());
        } finally {
            database.close();
            context.deleteDatabase(name);
        }
    }

    @Test
    public void migrationCopiesEncryptedStateWithoutChangingBytesOrTimestamp() {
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
            .addMigrations(OfflineRoomDatabase.MIGRATION_1_2)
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
            assertEquals(2, database.getOpenHelper().getReadableDatabase().getVersion());
        } finally {
            database.close();
            context.deleteDatabase(name);
        }
    }
}
