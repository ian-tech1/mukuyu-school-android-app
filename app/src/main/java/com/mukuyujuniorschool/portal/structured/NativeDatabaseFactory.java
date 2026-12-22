package com.mukuyujuniorschool.portal.structured;

/**
 * Structured offline database factory. Production code opens this
 * database only through DatabaseKeyManager's encrypted (SQLCipher)
 * factory; see MukuyuNativeDatabase.
 */

import android.content.Context;
import androidx.annotation.Nullable;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.SupportSQLiteOpenHelper;

/**
 * Builds {@link MukuyuNativeDatabase}.
 *
 * <p>Rules baked in here: no main-thread queries (callers must use a
 * background executor), and no destructive-migration fallback ever — a
 * schema problem must fail loudly, never wipe pending offline work.
 *
 * <p>Encryption: production callers must go through
 * {@link DatabaseKeyManager}, which supplies the SQLCipher
 * SupportOpenHelperFactory. Passing a null factory here uses the
 * platform SQLite factory (plaintext) and is for tests only — no
 * production path may do it.
 */
public final class NativeDatabaseFactory {
    private NativeDatabaseFactory() { }

    public static MukuyuNativeDatabase create(Context context,
                                              @Nullable SupportSQLiteOpenHelper.Factory openHelperFactory) {
        RoomDatabase.Builder<MukuyuNativeDatabase> builder = Room.databaseBuilder(
                context.getApplicationContext(), MukuyuNativeDatabase.class,
                MukuyuNativeDatabase.DATABASE_NAME)
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addMigrations(MukuyuNativeDatabase.MIGRATION_1_2,
                    MukuyuNativeDatabase.MIGRATION_2_3,
                    MukuyuNativeDatabase.MIGRATION_3_4,
                    MukuyuNativeDatabase.MIGRATION_4_5)
            .addCallback(new RoomDatabase.Callback() {
                @Override public void onOpen(SupportSQLiteDatabase db) {
                    super.onOpen(db);
                    db.execSQL("PRAGMA foreign_keys=ON");
                }
            });
        if (openHelperFactory != null) builder.openHelperFactory(openHelperFactory);
        // No allowMainThreadQueries(), no fallbackToDestructiveMigration().
        return builder.build();
    }
}
