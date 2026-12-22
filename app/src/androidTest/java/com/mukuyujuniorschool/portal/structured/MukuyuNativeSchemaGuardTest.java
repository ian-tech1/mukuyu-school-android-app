package com.mukuyujuniorschool.portal.structured;

import android.content.Context;
import android.database.Cursor;
import androidx.room.Room;
import androidx.room.testing.MigrationTestHelper;
import org.junit.Rule;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Schema guard for the structured database v5 export.
 *
 * The committed app/schemas/...MukuyuNativeDatabase/3.json is the previous
 * export. Version 4 adds nullable report-card presentation columns, so this
 * guard verifies the current Room identity hash is populated and checks the
 * additive columns directly. If entities change, regenerate and commit the
 * schema export together with this guard.
 * The 1 -> 2 and 2 -> 3 migrations are validated against their exports
 * too, so a device on either older schema upgrades in place.
 */
@RunWith(AndroidJUnit4.class)
public final class MukuyuNativeSchemaGuardTest {
    private static final String MIGRATION_DB = "mukuyu_native_migration_test.db";

    @Rule
    public final MigrationTestHelper helper = new MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(),
            MukuyuNativeDatabase.class);

    @Test
    public void freshV5DatabaseIdentityHashAndReportSettingsMatchSchema() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        MukuyuNativeDatabase db = Room.inMemoryDatabaseBuilder(
                context, MukuyuNativeDatabase.class)
            .allowMainThreadQueries()
            .build();
        try {
            SupportSQLiteDatabase sqlite = db.getOpenHelper().getWritableDatabase();
            assertEquals(5, sqlite.getVersion());
            try (Cursor cursor = sqlite.query(
                    "SELECT identity_hash FROM room_master_table WHERE id = 42")) {
                assertTrue("room_master_table identity row must exist", cursor.moveToFirst());
                assertTrue("Room identity hash must be populated",
                        cursor.getString(0) != null
                                && !cursor.getString(0).isEmpty());
            }
            // All 44 structured tables from the committed export must exist.
            try (Cursor cursor = sqlite.query(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' "
                        + "AND name NOT LIKE 'sqlite_%' AND name != 'room_master_table' "
                        + "AND name != 'android_metadata'")) {
                assertTrue(cursor.moveToFirst());
                assertEquals(44, cursor.getInt(0));
            }
            try (Cursor cursor = sqlite.query(
                    "PRAGMA table_info(`school_profile`)")) {
                java.util.Set<String> columns = new java.util.HashSet<String>();
                int name = cursor.getColumnIndex("name");
                while (cursor.moveToNext()) columns.add(cursor.getString(name));
                assertTrue(columns.contains("show_chart"));
                assertTrue(columns.contains("show_subject_rank"));
                assertTrue(columns.contains("show_mark_levels"));
                assertTrue(columns.contains("report_marks_color"));
                assertTrue(columns.contains("report_exam_count"));
                assertTrue(columns.contains("logo_data"));
                assertTrue(columns.contains("report_level_colors"));
                assertTrue(columns.contains("show_custom_remarks"));
            }
        } finally {
            db.close();
        }
    }

    @Test
    public void migrate1To2PreservesRowsAndAddsStaffEntityStorage() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation()
                .getTargetContext();
        context.deleteDatabase(MIGRATION_DB);
        SupportSQLiteDatabase v1 = helper.createDatabase(MIGRATION_DB, 1);
        v1.execSQL("INSERT INTO guardians (id, full_name, relationship,"
                + " school_id, account_id, server_version, sync_state,"
                + " is_tombstone) VALUES ('grd-1', 'Test Guardian', 'Mother',"
                + " '', 'acct-1', 1, 'clean', 0)");
        v1.execSQL("INSERT INTO guardian_contacts (id, guardian_id,"
                + " learner_id, kind, value, is_primary, school_id,"
                + " account_id, server_version, sync_state, is_tombstone)"
                + " VALUES ('gct-1', 'grd-1', 'lrn-1', 'phone', '0700000000',"
                + " 1, '', 'acct-1', 1, 'pending', 0)");
        v1.close();
        SupportSQLiteDatabase v2 = helper.runMigrationsAndValidate(
                MIGRATION_DB, 2, true, MukuyuNativeDatabase.MIGRATION_1_2);
        try {
            assertEquals(2, v2.getVersion());
            try (Cursor row = v2.query(
                    "SELECT value, sync_state, preferred_channel, notes"
                            + " FROM guardian_contacts WHERE id = 'gct-1'")) {
                assertTrue(row.moveToFirst());
                assertEquals("0700000000", row.getString(0));
                assertEquals("pending", row.getString(1));
                assertTrue(row.isNull(2));
                assertTrue(row.isNull(3));
            }
            try (Cursor table = v2.query(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table'"
                            + " AND name = 'admission_number_settings'")) {
                assertTrue(table.moveToFirst());
                assertEquals(1, table.getInt(0));
            }
        } finally {
            v2.close();
            context.deleteDatabase(MIGRATION_DB);
        }
    }

    @Test
    public void migrate2To3PreservesRowsAndAddsRegistryV2Storage() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation()
                .getTargetContext();
        context.deleteDatabase(MIGRATION_DB);
        SupportSQLiteDatabase v2 = helper.createDatabase(MIGRATION_DB, 2);
        v2.execSQL("INSERT INTO learners (id, full_name, grade_id, stream_id,"
                + " status, school_id, account_id, server_version, sync_state,"
                + " is_tombstone) VALUES ('lrn-1', 'Test Learner', 'grd-1',"
                + " 'str-1', 'active', '', 'acct-1', 1, 'pending', 0)");
        v2.execSQL("INSERT INTO notifications (id, title, is_read, school_id,"
                + " account_id, server_version, sync_state, is_tombstone)"
                + " VALUES ('ntf-1', 'Welcome', 0, '', 'acct-1', 1, 'clean', 0)");
        v2.close();
        SupportSQLiteDatabase v3 = helper.runMigrationsAndValidate(
                MIGRATION_DB, 3, true, MukuyuNativeDatabase.MIGRATION_2_3);
        try {
            assertEquals(3, v3.getVersion());
            try (Cursor row = v3.query(
                    "SELECT full_name, sync_state, roll, cohort_year"
                            + " FROM learners WHERE id = 'lrn-1'")) {
                assertTrue(row.moveToFirst());
                assertEquals("Test Learner", row.getString(0));
                assertEquals("pending", row.getString(1));
                assertTrue(row.isNull(2));
                assertTrue(row.isNull(3));
            }
            try (Cursor row = v3.query(
                    "SELECT title, kind, created_at FROM notifications"
                            + " WHERE id = 'ntf-1'")) {
                assertTrue(row.moveToFirst());
                assertEquals("Welcome", row.getString(0));
                assertTrue(row.isNull(1));
                assertTrue(row.isNull(2));
            }
            // Registry v2 tables (9 new) plus document_uploads.
            try (Cursor tables = v3.query(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table'"
                            + " AND name IN ('timetable_periods',"
                            + " 'timetable_entries', 'homework_tasks',"
                            + " 'homework_progress', 'school_events',"
                            + " 'textbook_assignments',"
                            + " 'notification_recipients',"
                            + " 'parent_meeting_requests',"
                            + " 'qr_parent_feedback', 'document_uploads')")) {
                assertTrue(tables.moveToFirst());
                assertEquals(10, tables.getInt(0));
            }
        } finally {
            v3.close();
            context.deleteDatabase(MIGRATION_DB);
        }
    }

    @Test
    public void migrate4To5PreservesOutboxAndPin() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation()
                .getTargetContext();
        context.deleteDatabase(MIGRATION_DB);
        SupportSQLiteDatabase v4 = helper.createDatabase(MIGRATION_DB, 4);
        v4.execSQL("INSERT INTO outbox_operations (operation_id,"
                + " account_id, school_id, seq, entity, kind, entity_key,"
                + " payload_json, state, attempts, origin,"
                + " client_created_at, updated_at) VALUES ('op-1',"
                + " 'acct-1', '', 1, 'daily_attendance', 'upsert',"
                + " 'lrn-1|2026-12-20', '{}', 'pending', 0, 'device',"
                + " '2026-12-20T00:00:00Z', '2026-12-20T00:00:00Z')");
        v4.execSQL("INSERT INTO offline_auth (id, account_id,"
                + " verifier_salt, failed_attempts) VALUES ('auth-1',"
                + " 'acct-1', 'synthetic-salt', 0)");
        v4.close();
        SupportSQLiteDatabase v5 = helper.runMigrationsAndValidate(
                MIGRATION_DB, 5, true, MukuyuNativeDatabase.MIGRATION_4_5);
        try {
            assertEquals(5, v5.getVersion());
            try (Cursor row = v5.query(
                    "SELECT state, entity FROM outbox_operations"
                            + " WHERE operation_id = 'op-1'")) {
                assertTrue(row.moveToFirst());
                assertEquals("pending", row.getString(0));
                assertEquals("daily_attendance", row.getString(1));
            }
            try (Cursor row = v5.query(
                    "SELECT verifier_salt FROM offline_auth"
                            + " WHERE id = 'auth-1'")) {
                assertTrue(row.moveToFirst());
                assertEquals("synthetic-salt", row.getString(0));
            }
            try (Cursor tables = v5.query(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table'"
                            + " AND name IN ('pathway_scores',"
                            + " 'term_assessments',"
                            + " 'learner_year_placements')")) {
                assertTrue(tables.moveToFirst());
                assertEquals(3, tables.getInt(0));
            }
            try (Cursor cols = v5.query(
                    "PRAGMA table_info(`daily_attendance`)")) {
                java.util.Set<String> columns =
                        new java.util.HashSet<String>();
                int name = cols.getColumnIndex("name");
                while (cols.moveToNext()) columns.add(cols.getString(name));
                assertTrue(columns.contains("year_id"));
                assertTrue(columns.contains("term_id"));
            }
        } finally {
            v5.close();
            context.deleteDatabase(MIGRATION_DB);
        }
    }
}
