package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.database.Cursor;
import androidx.room.Room;
import androidx.room.testing.MigrationTestHelper;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Guards the recovered Room v8 schema export (app/schemas/.../8.json).
 * MigrationTestHelper creates a v7 database from the committed 7.json asset,
 * runs MIGRATION_7_8, and validates the result against the committed 8.json
 * asset, so a wrong identity hash or createSql in 8.json fails this test.
 */
@RunWith(AndroidJUnit4.class)
public final class OfflineRoomV8SchemaTest {
    static final String EXPECTED_V8_IDENTITY_HASH = "3a959f90b13f0a6834799ceb8593fb4f";
    private static final String MIGRATION_DB = "room_v7_to_v8_schema_test.db";
    private static final String FRESH_DB = "room_v8_fresh_schema_test.db";

    @Rule
    public final MigrationTestHelper helper = new MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(), OfflineRoomDatabase.class);

    @Test
    public void migrate7To8PreservesLocalFirstOperationAndValidatesSchema() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(MIGRATION_DB);
        SupportSQLiteDatabase v7 = helper.createDatabase(MIGRATION_DB, 7);
        v7.execSQL("INSERT INTO `local_first_operations` (`operation_id`, `school_id`, `actor_id`, "
            + "`entity_type`, `entity_id`, `kind`, `payload_cipher`, `base_revision`, `base_hash`, "
            + "`status`, `attempts`, `next_attempt_at`, `created_at`, `updated_at`, `last_error`) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            new Object[]{"op-v7", "school-1", "actor-1", "marks", "mark-1", "update",
                new byte[]{9, 8, 7}, null, null, "pending", 0, null,
                "2026-12-18T00:00:00Z", "2026-12-18T00:00:00Z", null});
        v7.close();

        SupportSQLiteDatabase v8 = helper.runMigrationsAndValidate(
            MIGRATION_DB, 8, true, OfflineRoomDatabase.MIGRATION_7_8);
        try {
            assertEquals(8, v8.getVersion());
            Cursor row = v8.query("SELECT `status`, `claimed_at` FROM `local_first_operations` "
                + "WHERE `operation_id` = 'op-v7'");
            try {
                assertTrue(row.moveToFirst());
                assertEquals("pending", row.getString(0));
                assertTrue(row.isNull(1));
            } finally {
                row.close();
            }
            assertEquals(EXPECTED_V8_IDENTITY_HASH, identityHash(v8));
        } finally {
            v8.close();
            context.deleteDatabase(MIGRATION_DB);
        }
    }

    @Test
    public void freshV8DatabaseIdentityHashMatchesRecoveredSchema() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(FRESH_DB);
        OfflineRoomDatabase database = Room.databaseBuilder(context, OfflineRoomDatabase.class, FRESH_DB)
            .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build();
        try {
            SupportSQLiteDatabase sqlite = database.getOpenHelper().getWritableDatabase();
            assertEquals(8, sqlite.getVersion());
            assertEquals(EXPECTED_V8_IDENTITY_HASH, identityHash(sqlite));
            assertTrue(hasColumn(sqlite, "local_first_operations", "claimed_at"));
        } finally {
            database.close();
            context.deleteDatabase(FRESH_DB);
        }
    }

    private static String identityHash(SupportSQLiteDatabase database) {
        Cursor cursor = database.query(
            "SELECT `identity_hash` FROM `room_master_table` WHERE `id` = 42");
        try {
            assertTrue(cursor.moveToFirst());
            return cursor.getString(0);
        } finally {
            cursor.close();
        }
    }

    private static boolean hasColumn(SupportSQLiteDatabase database, String table, String column) {
        Cursor cursor = database.query("PRAGMA table_info(`" + table + "`)");
        try {
            int nameIndex = cursor.getColumnIndex("name");
            while (cursor.moveToNext()) {
                if (column.equals(cursor.getString(nameIndex))) return true;
            }
            return false;
        } finally {
            cursor.close();
        }
    }
}
