package com.mukuyujuniorschool.portal.structured;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import com.mukuyujuniorschool.portal.offlineauth.KeystoreOuterWrap;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import net.zetetic.database.sqlcipher.SQLiteDatabase;
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory;

/**
 * Whole-database encryption key management for {@link MukuyuNativeDatabase}
 * (SQLCipher, see docs/structured-db-encryption-decision.md).
 *
 * <p>Key model (Ian's decision, 2026-12-19): the 256-bit data-encryption
 * key (DEK) generated at PIN enrolment is the SQLCipher raw key. The same
 * DEK is additionally wrapped by a dedicated AndroidKeyStore key
 * ({@code mukuyu.native.db.key.v1}) and the wrapped value is stored in
 * SharedPreferences <em>outside</em> the database, so background sync
 * (NativeSyncWorker) can open the database without the PIN. Honest
 * consequence: the PIN is not the sole factor protecting the database
 * file — an extracted database file alone is unreadable (the Keystore
 * key is non-exportable and never leaves the device), but code running
 * as this app on the unlocked device can unwrap the DEK. The PIN gates
 * the offline UI unlock and the offline authorisation window
 * (OfflineAuthManager), and the PIN-wrapped copy of the same DEK is
 * what unlock verifies.
 *
 * <p>Fail-closed rules, no exceptions:
 * <ul>
 *   <li>Never generate a fresh key over an existing encrypted database
 *       whose key record is missing — that would orphan the data.</li>
 *   <li>Wrong key / missing or corrupt wrap / unreadable header: throw
 *       {@link KeyUnavailableException}, preserve the file and every
 *       pending outbox row, never delete, re-key or fall back to
 *       plaintext.</li>
 *   <li>A plaintext database (pre-encryption pilot) is converted with
 *       {@code sqlcipher_export} and the plaintext copy is deleted only
 *       after the encrypted copy verifies (row counts per table,
 *       integrity check, user_version).</li>
 *   <li>No key record yet (not enrolled): callers must no-op; this
 *       class never creates a plaintext database.</li>
 * </ul>
 *
 * <p>Passphrase handling: the DEK is passed to SQLCipher in raw-key form
 * ({@code x'<64 hex>'}) so no PBKDF2 runs on open. Every Room instance
 * gets a fresh passphrase array (SupportOpenHelperFactory retains the
 * reference); {@link OpenedDatabase#close()} zeroes it after the
 * database is closed and the instance discarded.
 */
public final class DatabaseKeyManager {

    /** SharedPreferences file holding the Keystore-wrapped DEK (outside the DB). */
    public static final String PREFS_NAME = "mukuyu_native_db_key";
    private static final String WRAPPED_DEK_KEY = "wrapped_dek_v1";
    /** Dedicated Keystore alias; never shared with offline-auth or token wraps. */
    static final String KEYSTORE_ALIAS = "mukuyu.native.db.key.v1";
    static final int DEK_BYTES = 32;

    /** In-app licence notice (SQLCipher is BSD-licensed). */
    public static final String LICENCE_NOTICE =
            "Offline records are encrypted with SQLCipher "
            + "(Copyright (c) 2008-2026 Zetetic LLC; BSD licence, "
            + "https://www.zetetic.net/sqlcipher/license/).";

    private static final byte[] PLAINTEXT_HEADER =
            "SQLite format 3\0".getBytes(StandardCharsets.US_ASCII);
    private static final Object LOCK = new Object();
    private static volatile boolean libraryLoaded;

    private DatabaseKeyManager() { }

    /** The database key is missing, corrupt, or does not open the file. Fail closed. */
    public static final class KeyUnavailableException extends Exception {
        public KeyUnavailableException(String message) { super(message); }
        public KeyUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * A Room database opened with the encrypted factory plus the
     * passphrase array that factory retains. Close (which zeroes the
     * passphrase) only once the instance will never be reopened.
     */
    public static final class OpenedDatabase {
        public final MukuyuNativeDatabase db;
        private final byte[] passphrase;

        private OpenedDatabase(MukuyuNativeDatabase db, byte[] passphrase) {
            this.db = db;
            this.passphrase = passphrase;
        }

        public void close() {
            try {
                db.close();
            } finally {
                Arrays.fill(passphrase, (byte) 0);
            }
        }
    }

    public static void ensureLibraryLoaded() {
        if (!libraryLoaded) {
            synchronized (LOCK) {
                if (!libraryLoaded) {
                    System.loadLibrary("sqlcipher");
                    libraryLoaded = true;
                }
            }
        }
    }

    public static boolean hasKeyRecord(Context context) {
        return prefs(context).contains(WRAPPED_DEK_KEY);
    }

    /**
     * Enrolment entry point, called before the database is first created
     * or written: loads the existing DEK if a key record exists (so
     * re-enrolment reuses the database key and can never orphan an
     * existing encrypted database), otherwise generates a DEK, stores it
     * Keystore-wrapped, and converts any pre-existing plaintext database.
     * Returns the DEK; the caller wipes it. The PIN enrolment that
     * follows must wrap this same DEK
     * (OfflineAuthManager.enrolWithExistingDek).
     */
    public static byte[] ensureKeyForEnrolment(Context context)
            throws KeyUnavailableException {
        synchronized (LOCK) {
            byte[] dek = loadDekOrNull(context);
            if (dek == null) {
                File dbFile = databaseFile(context);
                if (dbFile.isFile() && dbFile.length() > 0 && !isPlaintextDatabaseFile(dbFile)) {
                    // Ciphertext without a key record: a fresh key would
                    // orphan every record in it. Refuse, preserve the file.
                    throw new KeyUnavailableException(
                            "Encrypted offline database exists but its key record "
                            + "is missing; refusing to generate a replacement key.");
                }
                dek = new byte[DEK_BYTES];
                new SecureRandom().nextBytes(dek);
                try {
                    storeWrappedDek(context, dek);
                } catch (KeyUnavailableException failure) {
                    Arrays.fill(dek, (byte) 0);
                    throw failure;
                }
            }
            try {
                convertPlaintextIfPresent(context, dek);
            } catch (KeyUnavailableException failure) {
                Arrays.fill(dek, (byte) 0);
                throw failure;
            }
            return dek;
        }
    }

    /**
     * Opens the structured database encrypted, converting a plaintext
     * pilot database first if one is present. Throws
     * {@link KeyUnavailableException} when there is no key record (not
     * enrolled — callers no-op honestly) or the key does not open the
     * file (fail closed, file preserved). Never creates plaintext.
     */
    public static OpenedDatabase openEncryptedDatabase(Context context)
            throws KeyUnavailableException {
        synchronized (LOCK) {
            byte[] dek = loadDekOrNull(context);
            if (dek == null) {
                throw new KeyUnavailableException(
                        "Offline database key not set up on this device yet.");
            }
            try {
                return openEncryptedDatabaseLocked(context, dek);
            } finally {
                Arrays.fill(dek, (byte) 0);
            }
        }
    }

    /** As above, with a caller-supplied DEK (enrolment; caller keeps ownership). */
    public static OpenedDatabase openEncryptedDatabase(Context context, byte[] dek)
            throws KeyUnavailableException {
        synchronized (LOCK) {
            return openEncryptedDatabaseLocked(context, dek);
        }
    }

    private static OpenedDatabase openEncryptedDatabaseLocked(Context context, byte[] dek)
            throws KeyUnavailableException {
        if (dek == null || dek.length != DEK_BYTES) {
            throw new KeyUnavailableException("Offline database key is invalid.");
        }
        ensureLibraryLoaded();
        convertPlaintextIfPresent(context, dek);
        File dbFile = databaseFile(context);
        byte[] passphrase = rawKeyPassphrase(dek);
        if (dbFile.isFile() && dbFile.length() > 0) {
            // Preflight probe: Room opens lazily, and a wrong key only
            // surfaces at first query (SQLiteNotADatabaseException, code
            // 26) with no onCorruption callback. Probe first so failure
            // is a clean fail-closed here, before any Room callback or
            // migration could run against an unreadable file.
            probeEncryptedFile(dbFile, passphrase);
        }
        MukuyuNativeDatabase db = NativeDatabaseFactory.create(
                context, new SupportOpenHelperFactory(passphrase));
        return new OpenedDatabase(db, passphrase);
    }

    private static void probeEncryptedFile(File dbFile, byte[] passphrase)
            throws KeyUnavailableException {
        SQLiteDatabase probe = null;
        try {
            probe = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), passphrase,
                    null, SQLiteDatabase.OPEN_READWRITE, null);
            Cursor cursor = probe.rawQuery(
                    "SELECT count(*) FROM sqlite_master", new String[0]);
            try {
                if (!cursor.moveToFirst()) {
                    throw new KeyUnavailableException(
                            "Offline database could not be read; records preserved.");
                }
            } finally {
                cursor.close();
            }
        } catch (KeyUnavailableException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            // Wrong key, corrupt header/page, missing Keystore material
            // upstream: fail closed. The file and outbox are untouched.
            throw new KeyUnavailableException(
                    "Offline database could not be opened with its key; "
                    + "records preserved, nothing was erased.", failure);
        } finally {
            if (probe != null) probe.close();
        }
    }

    // ------------------------------------------------------------------
    // Key record storage
    // ------------------------------------------------------------------

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static void storeWrappedDek(Context context, byte[] dek)
            throws KeyUnavailableException {
        try {
            byte[] wrapped = new KeystoreOuterWrap(KEYSTORE_ALIAS).wrap(dek);
            boolean stored = prefs(context).edit()
                    .putString(WRAPPED_DEK_KEY, hexEncode(wrapped))
                    .commit();
            if (!stored) {
                throw new KeyUnavailableException(
                        "Offline database key could not be stored.");
            }
        } catch (GeneralSecurityException failure) {
            throw new KeyUnavailableException(
                    "Offline database key could not be wrapped for storage.", failure);
        }
    }

    /** Loaded DEK (caller wipes), or null when no key record exists. */
    static byte[] loadDekOrNull(Context context) throws KeyUnavailableException {
        String encoded = prefs(context).getString(WRAPPED_DEK_KEY, null);
        if (encoded == null) return null;
        try {
            byte[] dek = new KeystoreOuterWrap(KEYSTORE_ALIAS)
                    .unwrap(hexDecode(encoded));
            if (dek.length != DEK_BYTES) {
                Arrays.fill(dek, (byte) 0);
                throw new KeyUnavailableException(
                        "Stored offline database key is invalid; records preserved.");
            }
            return dek;
        } catch (GeneralSecurityException | IllegalArgumentException failure) {
            throw new KeyUnavailableException(
                    "Stored offline database key could not be unwrapped; "
                    + "records preserved, nothing was erased.", failure);
        }
    }

    // ------------------------------------------------------------------
    // Plaintext -> encrypted conversion
    // ------------------------------------------------------------------

    static File databaseFile(Context context) {
        return context.getApplicationContext()
                .getDatabasePath(MukuyuNativeDatabase.DATABASE_NAME);
    }

    /** True when the file starts with the plaintext SQLite header. */
    public static boolean isPlaintextDatabaseFile(File file) throws KeyUnavailableException {
        if (!file.isFile() || file.length() == 0) return false;
        byte[] header = new byte[PLAINTEXT_HEADER.length];
        try (FileInputStream in = new FileInputStream(file)) {
            int read = 0;
            while (read < header.length) {
                int chunk = in.read(header, read, header.length - read);
                if (chunk < 0) break;
                read += chunk;
            }
            if (read < header.length) return false;
        } catch (IOException failure) {
            throw new KeyUnavailableException(
                    "Offline database file could not be inspected; records preserved.",
                    failure);
        }
        return isPlaintextHeader(header);
    }

    static boolean isPlaintextHeader(byte[] header) {
        return header != null && header.length >= PLAINTEXT_HEADER.length
                && Arrays.equals(Arrays.copyOf(header, PLAINTEXT_HEADER.length),
                        PLAINTEXT_HEADER);
    }

    /**
     * Converts a plaintext database in place via sqlcipher_export,
     * preserving every row (including pending outbox work) and
     * user_version. No-op when the file is absent or already encrypted.
     * The plaintext copy is deleted only after the encrypted copy
     * verifies; on any failure the plaintext original is restored and
     * left exactly as found.
     */
    static void convertPlaintextIfPresent(Context context, byte[] dek)
            throws KeyUnavailableException {
        File dbFile = databaseFile(context);
        if (!isPlaintextDatabaseFile(dbFile)) return;
        ensureLibraryLoaded();

        Map<String, Long> expectedCounts;
        int userVersion;
        android.database.sqlite.SQLiteDatabase plain = null;
        try {
            plain = android.database.sqlite.SQLiteDatabase.openDatabase(
                    dbFile.getAbsolutePath(), null,
                    android.database.sqlite.SQLiteDatabase.OPEN_READWRITE);
            // Fold any WAL content into the main file before export so
            // no pending row lives only in a sidecar.
            execPlain(plain, "PRAGMA wal_checkpoint(TRUNCATE)");
            execPlain(plain, "PRAGMA journal_mode=DELETE");
            userVersion = queryPlainInt(plain, "PRAGMA user_version");
            expectedCounts = tableCountsPlain(plain);
        } catch (RuntimeException failure) {
            throw new KeyUnavailableException(
                    "Plaintext offline database could not be read for encryption; "
                    + "records preserved.", failure);
        } finally {
            if (plain != null) plain.close();
        }

        File tempFile = new File(dbFile.getParentFile(),
                dbFile.getName() + ".encrypted.tmp");
        deleteWithSidecars(tempFile);
        byte[] passphrase = rawKeyPassphrase(dek);
        SQLiteDatabase source = null;
        try {
            // Open the plaintext database with an empty passphrase and
            // export into an attached encrypted database.
            source = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), new byte[0],
                    null, SQLiteDatabase.OPEN_READWRITE, null);
            // Single-quoted string literal with doubled inner quotes:
            // KEY 'x''<64 hex>''' is the raw-key form. (Double-quoted
            // literals are disabled in SQLCipher builds, so the
            // documented KEY "x'...'" form must not be used.)
            source.execSQL("ATTACH DATABASE '" + escapeSqlLiteral(tempFile.getAbsolutePath())
                    + "' AS encrypted KEY 'x''"
                    + hexEncode(dek) + "'''");
            try {
                Cursor cursor = source.rawQuery(
                        "SELECT sqlcipher_export('encrypted')", new String[0]);
                try {
                    cursor.moveToFirst();
                } finally {
                    cursor.close();
                }
                source.execSQL("PRAGMA encrypted.user_version = " + userVersion);
            } finally {
                source.execSQL("DETACH DATABASE encrypted");
            }
        } catch (RuntimeException failure) {
            deleteWithSidecars(tempFile);
            throw new KeyUnavailableException(
                    "Offline database encryption conversion failed; "
                    + "original records preserved.", failure);
        } finally {
            if (source != null) source.close();
        }

        // Verify the encrypted copy before touching the original.
        try {
            verifyEncryptedCopy(tempFile, passphrase, expectedCounts, userVersion);
        } catch (KeyUnavailableException failure) {
            deleteWithSidecars(tempFile);
            throw failure;
        }

        File backupFile = new File(dbFile.getParentFile(),
                dbFile.getName() + ".plaintext.bak");
        deleteWithSidecars(backupFile);
        if (!dbFile.renameTo(backupFile)) {
            deleteWithSidecars(tempFile);
            throw new KeyUnavailableException(
                    "Offline database encryption conversion could not finish; "
                    + "original records preserved.");
        }
        if (!tempFile.renameTo(dbFile)) {
            // Restore the plaintext original; nothing is lost.
            backupFile.renameTo(dbFile);
            deleteWithSidecars(tempFile);
            throw new KeyUnavailableException(
                    "Offline database encryption conversion could not finish; "
                    + "original records preserved.");
        }
        try {
            probeEncryptedFile(dbFile, passphrase);
        } catch (KeyUnavailableException failure) {
            // Encrypted copy does not open in place: restore plaintext.
            deleteWithSidecars(dbFile);
            backupFile.renameTo(dbFile);
            throw failure;
        }
        // Verified in place: only now delete the plaintext copy.
        deleteWithSidecars(backupFile);
        deleteSidecarsOnly(tempFile);
    }

    private static void verifyEncryptedCopy(File file, byte[] passphrase,
                                            Map<String, Long> expectedCounts,
                                            int expectedUserVersion)
            throws KeyUnavailableException {
        SQLiteDatabase encrypted = null;
        try {
            encrypted = SQLiteDatabase.openDatabase(file.getAbsolutePath(), passphrase,
                    null, SQLiteDatabase.OPEN_READWRITE, null);
            String integrity = queryString(encrypted, "PRAGMA integrity_check");
            if (!"ok".equals(integrity)) {
                throw new KeyUnavailableException(
                        "Encrypted offline database failed its integrity check; "
                        + "original records preserved.");
            }
            int version = queryInt(encrypted, "PRAGMA user_version");
            if (version != expectedUserVersion) {
                throw new KeyUnavailableException(
                        "Encrypted offline database version mismatch; "
                        + "original records preserved.");
            }
            Map<String, Long> actualCounts = tableCounts(encrypted);
            if (!actualCounts.equals(expectedCounts)) {
                throw new KeyUnavailableException(
                        "Encrypted offline database row counts differ; "
                        + "original records preserved.");
            }
        } catch (KeyUnavailableException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new KeyUnavailableException(
                    "Encrypted offline database could not be verified; "
                    + "original records preserved.", failure);
        } finally {
            if (encrypted != null) encrypted.close();
        }
    }

    // ------------------------------------------------------------------
    // Small helpers (pure ones are unit-tested)
    // ------------------------------------------------------------------

    /** Raw-key passphrase form {@code x'<64 hex>'}: SQLCipher skips its KDF. */
    static byte[] rawKeyPassphrase(byte[] dek) {
        if (dek == null || dek.length != DEK_BYTES) {
            throw new IllegalArgumentException("DEK must be " + DEK_BYTES + " bytes");
        }
        return ("x'" + hexEncode(dek) + "'").getBytes(StandardCharsets.US_ASCII);
    }

    static String hexEncode(byte[] bytes) {
        char[] digits = "0123456789abcdef".toCharArray();
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            out.append(digits[(b >> 4) & 0x0f]);
            out.append(digits[b & 0x0f]);
        }
        return out.toString();
    }

    static byte[] hexDecode(String hex) {
        if (hex == null || (hex.length() % 2) != 0) {
            throw new IllegalArgumentException("Invalid hex value");
        }
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int high = Character.digit(hex.charAt(i * 2), 16);
            int low = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) throw new IllegalArgumentException("Invalid hex value");
            out[i] = (byte) ((high << 4) | low);
        }
        return out;
    }

    private static String escapeSqlLiteral(String value) {
        return value.replace("'", "''");
    }

    private static void deleteWithSidecars(File file) {
        deleteSidecarsOnly(file);
        if (file.exists()) file.delete();
    }

    private static void deleteSidecarsOnly(File file) {
        for (String suffix : new String[] {"-wal", "-shm", "-journal"}) {
            File sidecar = new File(file.getParentFile(), file.getName() + suffix);
            if (sidecar.exists()) sidecar.delete();
        }
    }

    private static void execPlain(android.database.sqlite.SQLiteDatabase db, String sql) {
        Cursor cursor = db.rawQuery(sql, null);
        try {
            cursor.moveToFirst();
        } finally {
            cursor.close();
        }
    }

    private static int queryPlainInt(android.database.sqlite.SQLiteDatabase db, String sql) {
        Cursor cursor = db.rawQuery(sql, null);
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    private static Map<String, Long> tableCountsPlain(
            android.database.sqlite.SQLiteDatabase db) {
        Map<String, Long> counts = new LinkedHashMap<String, Long>();
        Cursor tables = db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type = 'table' "
                + "AND name NOT LIKE 'sqlite_%' ORDER BY name", null);
        try {
            while (tables.moveToNext()) {
                String table = tables.getString(0);
                Cursor count = db.rawQuery(
                        "SELECT count(*) FROM \"" + table.replace("\"", "\"\"") + "\"", null);
                try {
                    counts.put(table, count.moveToFirst() ? count.getLong(0) : 0L);
                } finally {
                    count.close();
                }
            }
        } finally {
            tables.close();
        }
        return counts;
    }

    private static Map<String, Long> tableCounts(SQLiteDatabase db) {
        Map<String, Long> counts = new LinkedHashMap<String, Long>();
        Cursor tables = db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type = 'table' "
                + "AND name NOT LIKE 'sqlite_%' ORDER BY name", new String[0]);
        try {
            while (tables.moveToNext()) {
                String table = tables.getString(0);
                Cursor count = db.rawQuery(
                        "SELECT count(*) FROM \"" + table.replace("\"", "\"\"") + "\"",
                        new String[0]);
                try {
                    counts.put(table, count.moveToFirst() ? count.getLong(0) : 0L);
                } finally {
                    count.close();
                }
            }
        } finally {
            tables.close();
        }
        return counts;
    }

    private static String queryString(SQLiteDatabase db, String sql) {
        Cursor cursor = db.rawQuery(sql, new String[0]);
        try {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        } finally {
            cursor.close();
        }
    }

    private static int queryInt(SQLiteDatabase db, String sql) {
        Cursor cursor = db.rawQuery(sql, new String[0]);
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }
}
