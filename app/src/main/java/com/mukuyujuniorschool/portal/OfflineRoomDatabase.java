package com.mukuyujuniorschool.portal;

import androidx.room.Database;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

@Database(
    entities = {OfflineStateEntity.class, OfflineDatabaseInfoEntity.class},
    version = 2,
    exportSchema = true
)
public abstract class OfflineRoomDatabase extends RoomDatabase {
    public abstract OfflineCacheDao cacheDao();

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

    public static final RoomDatabase.Callback INITIALIZATION_CALLBACK = new RoomDatabase.Callback() {
        @Override
        public void onCreate(SupportSQLiteDatabase database) {
            super.onCreate(database);
            database.execSQL("INSERT OR IGNORE INTO `offline_database_info` (`id`, `initialized_at`) "
                + "VALUES (1, strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))");
        }
    };
}
