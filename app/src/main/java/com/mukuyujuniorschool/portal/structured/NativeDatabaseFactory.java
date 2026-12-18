package com.mukuyujuniorschool.portal.structured;

/**
 * Tranche 2 (A2) structured offline database. INERT: nothing in production
 * code opens this database yet; it is not wired to enrolment, sync or UI,
 * and its existence does not make the app work offline. Legacy cache/queue
 * behaviour is unchanged. See MukuyuNativeDatabase.
 */

import android.content.Context;
import androidx.annotation.Nullable;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.SupportSQLiteOpenHelper;

/**
 * Builds {@link MukuyuNativeDatabase}. Deliberately NOT called from any
 * production path in this tranche (inert until enrolment lands).
 *
 * <p>Rules baked in here: no main-thread queries (callers must use a
 * background executor), and no destructive-migration fallback ever — a
 * schema problem must fail loudly, never wipe pending offline work.
 *
 * <p>Encryption seam: pass a non-null {@code openHelperFactory} (for
 * example a SQLCipher SupportFactory built from a Keystore-wrapped
 * passphrase) once the design 4.3 spike decision is made. Passing null
 * uses the platform SQLite factory, i.e. plaintext at rest in app-private
 * storage. No SQLCipher dependency is added in this tranche.
 */
public final class NativeDatabaseFactory {
    private NativeDatabaseFactory() { }

    public static MukuyuNativeDatabase create(Context context,
                                              @Nullable SupportSQLiteOpenHelper.Factory openHelperFactory) {
        RoomDatabase.Builder<MukuyuNativeDatabase> builder = Room.databaseBuilder(
                context.getApplicationContext(), MukuyuNativeDatabase.class,
                MukuyuNativeDatabase.DATABASE_NAME)
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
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
