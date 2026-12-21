package com.mukuyujuniorschool.portal;

import androidx.room.Database;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;
import android.database.Cursor;

@Database(
    entities = {OfflineStateEntity.class, OfflineDatabaseInfoEntity.class, OfflinePendingOperationEntity.class, AuthorizedWorkspaceEntity.class, LocalFirstOperationEntity.class},
    version = 8,
    exportSchema = true
)
public abstract class OfflineRoomDatabase extends RoomDatabase {
    public abstract OfflineCacheDao cacheDao();

    /** Read-only integrity probe. A failed check is reported; this method never repairs or deletes data. */
    public static boolean integrityCheckOk(SupportSQLiteDatabase database) {
        Cursor cursor = database.query("PRAGMA quick_check(1)");
        try {
            return cursor.moveToFirst() && "ok".equalsIgnoreCase(cursor.getString(0));
        } finally {
            cursor.close();
        }
    }

    /**
     * Version 1 was created by SQLiteOpenHelper with the same private database name.
     * Rebuild the one cache table to Room's NOT NULL primary-key schema while copying
     * all encrypted bytes and timestamps verbatim inside Room's migration transaction.
     */
    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `offline_state_room_new` ("
                + "`id` INTEGER NOT NULL, `token_cipher` BLOB, `snapshot_cipher` BLOB, `saved_at` TEXT, "
                + "PRIMARY KEY(`id`))");
            database.execSQL("INSERT INTO `offline_state_room_new` (`id`, `token_cipher`, `snapshot_cipher`, `saved_at`) "
                + "SELECT `id`, `token_cipher`, `snapshot_cipher`, `saved_at` FROM `offline_state`");
            database.execSQL("DROP TABLE `offline_state`");
            database.execSQL("ALTER TABLE `offline_state_room_new` RENAME TO `offline_state`");
            database.execSQL("CREATE TABLE IF NOT EXISTS `offline_database_info` ("
                + "`id` INTEGER NOT NULL, `initialized_at` TEXT NOT NULL, PRIMARY KEY(`id`))");
            database.execSQL("INSERT OR IGNORE INTO `offline_database_info` (`id`, `initialized_at`) "
                + "VALUES (1, strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))");
        }
    };

    /** Add the encrypted local operation queue without modifying existing cache rows. */
    public static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `offline_pending_operations` ("
                + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `payload_cipher` BLOB NOT NULL, "
                + "`status` TEXT NOT NULL, `updated_at` TEXT NOT NULL)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_offline_pending_operations_status` "
                + "ON `offline_pending_operations` (`status`)");
        }
    };

    /** Add nullable sync metadata without rewriting or discarding any existing rows. */
    public static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE `offline_database_info` ADD COLUMN `last_sync_attempt_at` TEXT");
            database.execSQL("ALTER TABLE `offline_database_info` ADD COLUMN `last_successful_sync_at` TEXT");
            database.execSQL("ALTER TABLE `offline_database_info` ADD COLUMN `last_sync_status` TEXT");
        }
    };

    /** Add the normal signed-in portal cache as a separate table; do not rewrite paired data or queued edits. */
    public static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `authorized_workspace_cache` ("
                + "`id` INTEGER NOT NULL, `actor_hash` TEXT NOT NULL, `payload_cipher` BLOB NOT NULL, `saved_at` TEXT NOT NULL, "
                + "PRIMARY KEY(`id`))");
        }
    };

    /** Add the shared versioned local-first outbox; existing paired operations remain intact. */
    public static final Migration MIGRATION_5_6 = new Migration(5, 6) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `local_first_operations` ("
                + "`operation_id` TEXT NOT NULL, `school_id` TEXT NOT NULL, `actor_id` TEXT NOT NULL, "
                + "`entity_type` TEXT NOT NULL, `entity_id` TEXT NOT NULL, `kind` TEXT NOT NULL, "
                + "`payload_cipher` BLOB NOT NULL, `base_revision` INTEGER, `base_hash` TEXT, "
                + "`status` TEXT NOT NULL, `attempts` INTEGER NOT NULL, `next_attempt_at` TEXT, "
                + "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, `last_error` TEXT, "
                + "PRIMARY KEY(`operation_id`))");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_local_first_operations_status_next_attempt_at` "
                + "ON `local_first_operations` (`status`, `next_attempt_at`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_local_first_operations_actor_id_school_id` "
                + "ON `local_first_operations` (`actor_id`, `school_id`)");
        }
    };

    /** Add nullable actor bindings without rewriting encrypted state or queued edits. */
    public static final Migration MIGRATION_6_7 = new Migration(6, 7) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE `offline_state` ADD COLUMN `token_actor_hash` TEXT");
            database.execSQL("ALTER TABLE `offline_state` ADD COLUMN `snapshot_actor_hash` TEXT");
            // Versions before 7 stored one account-bound workspace but did not
            // duplicate its actor hash on the encrypted token/snapshot rows.
            // Backfill only from that single validated workspace row; never
            // infer an actor from ciphertext or an unverified token.
            database.execSQL("UPDATE `offline_state` SET `token_actor_hash` = "
                + "(SELECT `actor_hash` FROM `authorized_workspace_cache` WHERE `id` = 1) "
                + "WHERE `token_cipher` IS NOT NULL AND `token_actor_hash` IS NULL");
            database.execSQL("UPDATE `offline_state` SET `snapshot_actor_hash` = "
                + "(SELECT `actor_hash` FROM `authorized_workspace_cache` WHERE `id` = 1) "
                + "WHERE `snapshot_cipher` IS NOT NULL AND `snapshot_actor_hash` IS NULL");
        }
    };

    /** Add a lease timestamp so a process interrupted during generic sync can retry its rows. */
    public static final Migration MIGRATION_7_8 = new Migration(7, 8) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE `local_first_operations` ADD COLUMN `claimed_at` TEXT");
        }
    };

    public static final Migration[] ALL_MIGRATIONS = {
        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8
    };

    public static final RoomDatabase.Callback INITIALIZATION_CALLBACK = new RoomDatabase.Callback() {
        @Override
        public void onCreate(SupportSQLiteDatabase database) {
            super.onCreate(database);
            database.execSQL("INSERT OR IGNORE INTO `offline_database_info` (`id`, `initialized_at`) "
                + "VALUES (1, strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))");
        }

        @Override
        public void onOpen(SupportSQLiteDatabase database) {
            super.onOpen(database);
            // Bridge threads, sync worker and native screens share this DB
            // through separate store instances; wait for writers instead of
            // failing authorization saves with table-locked errors.
            // PRAGMA assignment returns a row; execSQL rejects
            // row-returning statements on Android, so use query().
            Cursor cursor = database.query("PRAGMA busy_timeout = 5000");
            cursor.close();
        }
    };
}
