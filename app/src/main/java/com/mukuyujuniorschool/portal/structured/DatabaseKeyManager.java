package com.mukuyujuniorschool.portal.structured;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import com.mukuyujuniorschool.portal.offlineauth.KeystoreOuterWrap;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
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
    /** Set once the encrypted database has been created/opened. */
    private static final String DB_CREATED_KEY = "db_created_v1";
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

    /**
     * The database key is missing, corrupt, or does not open the
     * file. Fail closed. {@code retryable} marks transient I/O
     * failures (inspect/store/flush/rename/delete/checkpoint) that a
     * capped WorkManager retry may clear; key/corruption/missing-file
     * failures are permanent until re-enrolment/admin help.
     */
    public static final class KeyUnavailableException extends Exception {
        public final boolean retryable;

        public KeyUnavailableException(String message) {
            this(message, null, false);
        }
        public KeyUnavailableException(String message, Throwable cause) {
            this(message, cause, false);
        }
        public KeyUnavailableException(String message, boolean retryable) {
            this(message, null, retryable);
        }
        public KeyUnavailableException(String message, Throwable cause,
                                       boolean retryable) {
            super(message, cause);
            this.retryable = retryable;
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
                File backupFile = backupFile(dbFile);
                File tempFile = tempFile(dbFile);
                boolean recoverablePlaintext = isPlaintextDatabaseFile(dbFile)
                        || isPlaintextDatabaseFile(backupFile);
                boolean ciphertextPresent =
                        (dbFile.isFile() && dbFile.length() > 0)
                        || (backupFile.isFile() && backupFile.length() > 0)
                        || (tempFile.isFile() && tempFile.length() > 0);
                if (!recoverablePlaintext && ciphertextPresent) {
                    // Ciphertext (including an interrupted conversion's
                    // tmp/backup) without a key record: a fresh key would
                    // orphan every record in it. Refuse, preserve the
                    // files. A plaintext db/backup is the exception: it
                    // converts safely under the fresh key.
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
        boolean createdBefore = prefs(context)
                .getBoolean(DB_CREATED_KEY, false);
        if (createdBefore && (!dbFile.isFile() || dbFile.length() == 0)) {
            // Post-enrolment the database must exist: a missing or
            // zero-length file means records were lost externally.
            // Fail closed; never silently create an empty replacement
            // over the enrolment/outbox state.
            throw new KeyUnavailableException(
                    "Offline database file is missing; records were "
                    + "not replaced with an empty database.");
        }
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
        if (!createdBefore) {
            // Force creation now (Room is lazy) so the created
            // marker only ever means a real file exists.
            try {
                db.getOpenHelper().getWritableDatabase();
            } catch (RuntimeException failure) {
                db.close();
                throw new KeyUnavailableException(
                        "Offline database could not be created; "
                        + "nothing was erased.", failure, true);
            }
            prefs(context).edit().putBoolean(DB_CREATED_KEY, true)
                    .commit();
        }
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
                        "Offline database key could not be stored.", true);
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
                    failure, true);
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
     *
     * <p>Crash determinism: the swap is two renames
     * (db -&gt; .plaintext.bak, .encrypted.tmp -&gt; db), so a crash can
     * leave (a) plaintext db + partial tmp, (b) no db + plaintext bak
     * + verified tmp, (c) encrypted db + plaintext bak, or (d) no db +
     * plaintext bak only. {@link #recoverInterruptedConversion} resolves
     * every one of those states from the files themselves before
     * anything is created, so recovery never produces an empty
     * database, never leaves a plaintext copy behind once the
     * encrypted file verifies, and never deletes the only copy of the
     * records. Callers hold {@link #LOCK}.
     */
    static void convertPlaintextIfPresent(Context context, byte[] dek)
            throws KeyUnavailableException {
        File dbFile = databaseFile(context);
        File backupFile = backupFile(dbFile);
        File tempFile = tempFile(dbFile);
        byte[] passphrase = rawKeyPassphrase(dek);
        try {
            if (recoverInterruptedConversion(dbFile, backupFile, tempFile, passphrase)) {
                return;
            }
            // Recovery returned false only with a plaintext db in place
            // (possibly just restored from the backup): convert it now.
            ensureLibraryLoaded();
            PlainSnapshot snapshot = readPlainSnapshot(dbFile);
            File walFile = new File(dbFile.getParentFile(), dbFile.getName() + "-wal");
            if (walFile.isFile() && walFile.length() > 0) {
                // Checkpoint reported success but WAL bytes remain: the
                // export below attaches only the main file, and a stale
                // plaintext -wal beside the swapped-in encrypted file
                // could be replayed against it. Refuse, preserve all.
                throw new KeyUnavailableException(
                        "Plaintext offline database still has uncheckpointed "
                        + "records; records preserved.");
            }

            deleteOrThrow(tempFile,
                    "Stale encrypted conversion file could not be removed; "
                    + "original records preserved.");
            SQLiteDatabase target = null;
            try {
                // Open the new encrypted database as main, attach the
                // plaintext original with an empty key (the documented
                // sqlcipher_export migration form), and export into main.
                // Opening a plaintext file through the encrypted API with
                // an empty passphrase is not reliable, so it is avoided.
                target = SQLiteDatabase.openOrCreateDatabase(tempFile, passphrase,
                        null, null);
                target.execSQL("ATTACH DATABASE '" + escapeSqlLiteral(dbFile.getAbsolutePath())
                        + "' AS plaintext KEY ''");
                try {
                    Cursor cursor = target.rawQuery(
                            "SELECT sqlcipher_export('main', 'plaintext')", new String[0]);
                    try {
                        cursor.moveToFirst();
                    } finally {
                        cursor.close();
                    }
                    target.execSQL("PRAGMA user_version = " + snapshot.userVersion);
                } finally {
                    target.execSQL("DETACH DATABASE plaintext");
                }
            } catch (RuntimeException failure) {
                deleteWithSidecars(tempFile);
                throw new KeyUnavailableException(
                        "Offline database encryption conversion failed; "
                        + "original records preserved.", failure);
            } finally {
                if (target != null) target.close();
            }

            // Verify the encrypted copy before touching the original.
            try {
                verifyEncryptedCopy(tempFile, passphrase, snapshot.counts,
                        snapshot.userVersion);
            } catch (KeyUnavailableException failure) {
                deleteWithSidecars(tempFile);
                throw failure;
            }
            deleteSidecarsOnly(tempFile);
            syncFile(tempFile);

            // A backup here can only be stale (the plaintext db is the
            // authoritative copy being converted); if it cannot be
            // removed, stop before the swap rather than overwrite it.
            deleteOrThrow(backupFile,
                    "Stale plaintext backup could not be removed; "
                    + "original records preserved.");
            if (!dbFile.renameTo(backupFile)) {
                deleteWithSidecars(tempFile);
                throw new KeyUnavailableException(
                        "Offline database encryption conversion could not finish; "
                        + "original records preserved.");
            }
            syncDirectory(dbFile.getParentFile());
            if (!tempFile.renameTo(dbFile)) {
                // Restore the plaintext original; if even that fails the
                // next open recovers from the backup (state (d) above).
                backupFile.renameTo(dbFile);
                deleteWithSidecars(tempFile);
                throw new KeyUnavailableException(
                        "Offline database encryption conversion could not finish; "
                        + "original records preserved.");
            }
            syncDirectory(dbFile.getParentFile());
            try {
                // Full verification in place (integrity, tables/row
                // counts, user_version vs the plaintext snapshot)
                // before the plaintext backup may be deleted.
                verifyEncryptedCopy(dbFile, passphrase, snapshot.counts,
                        snapshot.userVersion);
            } catch (KeyUnavailableException failure) {
                // Encrypted copy does not verify in place: restore.
                deleteWithSidecars(dbFile);
                backupFile.renameTo(dbFile);
                throw failure;
            }
            // Verified in place: only now delete the plaintext copy. If
            // the delete fails, fail closed: the encrypted database is
            // good, but a plaintext copy must not be left silently; the
            // next open retries the cleanup (state (c) above).
            deleteOrThrow(backupFile,
                    "Encrypted database verified but its plaintext copy "
                    + "could not be deleted; it will be removed on next open.");
            deleteSidecarsOnly(tempFile);
            syncDirectory(dbFile.getParentFile());
        } finally {
            Arrays.fill(passphrase, (byte) 0);
        }
    }

    private static File backupFile(File dbFile) {
        return new File(dbFile.getParentFile(), dbFile.getName() + ".plaintext.bak");
    }

    private static File tempFile(File dbFile) {
        return new File(dbFile.getParentFile(), dbFile.getName() + ".encrypted.tmp");
    }

    /**
     * Resolves every state an interrupted conversion can leave behind.
     * Returns true when no conversion remains to do (fresh device,
     * already encrypted, or an interrupted swap completed here);
     * returns false only when a plaintext database is in place at the
     * canonical path and the caller must convert it. Throws, preserving
     * every file, when the only copies cannot be proven complete.
     */
    private static boolean recoverInterruptedConversion(File dbFile, File backupFile,
                                                        File tempFile, byte[] passphrase)
            throws KeyUnavailableException {
        if (isPlaintextDatabaseFile(dbFile)) {
            // Conversion had not swapped yet (or was rolled back): the
            // plaintext db is authoritative; a partial tmp is discarded
            // and the export redone by the caller.
            return false;
        }
        boolean dbPresent = dbFile.isFile() && dbFile.length() > 0;
        if (dbPresent) {
            // Already encrypted (or corrupt). Leftover bak/tmp mean a
            // crash after the swap: delete the plaintext copy only
            // after the encrypted file proves it opens with this key;
            // if it does not, preserve everything for recovery instead
            // of deleting the only readable copy.
            if (!backupFile.exists() && !tempFile.exists()) return true;
            ensureLibraryLoaded();
            if (isPlaintextDatabaseFile(backupFile)) {
                // Delete the plaintext backup only after the
                // encrypted database verifies against it: integrity,
                // every table's row count and user_version.
                PlainSnapshot snapshot = readPlainSnapshot(backupFile);
                verifyEncryptedCopy(dbFile, passphrase, snapshot.counts,
                        snapshot.userVersion);
            } else if (backupFile.isFile() && backupFile.length() > 0) {
                throw new KeyUnavailableException(
                        "Offline database backup exists but cannot be "
                        + "read; records preserved, nothing was erased.");
            } else {
                probeEncryptedFile(dbFile, passphrase);
            }
            deleteOrThrow(backupFile,
                    "Plaintext copy of the offline database could not be deleted.");
            deleteOrThrow(tempFile,
                    "Stale encrypted conversion file could not be deleted.");
            syncDirectory(dbFile.getParentFile());
            return true;
        }
        // No database at the canonical path (missing or zero-length).
        if (isPlaintextDatabaseFile(backupFile)) {
            ensureLibraryLoaded();
            if (tempFile.isFile() && tempFile.length() > 0
                    && !isPlaintextDatabaseFile(tempFile)) {
                // Crash between the two renames: promote the tmp only
                // if it verifies against the plaintext backup (row
                // counts, integrity, user_version).
                PlainSnapshot snapshot = readPlainSnapshot(backupFile);
                boolean verified = true;
                try {
                    verifyEncryptedCopy(tempFile, passphrase, snapshot.counts,
                            snapshot.userVersion);
                } catch (KeyUnavailableException unverified) {
                    // Partial export, or encrypted under another key: the
                    // plaintext backup is authoritative; restore and
                    // convert it below instead of trusting the tmp.
                    verified = false;
                }
                if (verified) {
                    deleteSidecarsOnly(tempFile);
                    syncFile(tempFile);
                    if (dbFile.exists()) {
                        deleteOrThrow(dbFile,
                                "Empty database placeholder could not be removed; "
                                + "records preserved in the backup.");
                    }
                    if (!tempFile.renameTo(dbFile)) {
                        throw new KeyUnavailableException(
                                "Encrypted offline database could not be put in "
                                + "place; records preserved in the backup.");
                    }
                    syncDirectory(dbFile.getParentFile());
                    probeEncryptedFile(dbFile, passphrase);
                    deleteOrThrow(backupFile,
                            "Encrypted database verified but its plaintext copy "
                            + "could not be deleted; it will be removed on next open.");
                    syncDirectory(dbFile.getParentFile());
                    return true;
                }
            }
            // No trustworthy tmp: restore the plaintext backup to the
            // canonical path and let the caller convert it. Sidecars
            // at the canonical path are left alone: a -wal there
            // belongs to this same file content and SQLite replays it
            // on the snapshot read.
            deleteWithSidecars(tempFile);
            if (dbFile.exists()) {
                deleteOrThrow(dbFile,
                        "Empty database placeholder could not be removed; "
                        + "records preserved in the backup.");
            }
            if (!backupFile.renameTo(dbFile)) {
                throw new KeyUnavailableException(
                        "Plaintext offline database backup could not be "
                        + "restored; records preserved in the backup.");
            }
            syncDirectory(dbFile.getParentFile());
            return false;
        }
        if (backupFile.isFile() && backupFile.length() > 0) {
            throw new KeyUnavailableException(
                    "Offline database backup exists but cannot be read; "
                    + "records preserved, nothing was erased.");
        }
        if (tempFile.isFile() && tempFile.length() > 0) {
            // The tmp is the only copy and its completeness cannot be
            // proven without the plaintext original: fail closed
            // rather than create an empty database over it.
            throw new KeyUnavailableException(
                    "An interrupted encryption conversion left only a "
                    + "partial copy; records preserved, nothing was erased.");
        }
        // Fresh device (or zero-length leftovers only): nothing to do,
        // and nothing is created here.
        deleteOrThrow(backupFile,
                "Stale offline database backup could not be removed.");
        deleteOrThrow(tempFile,
                "Stale encrypted conversion file could not be removed.");
        return true;
    }

    /** Row counts + user_version read from a plaintext database file. */
    private static final class PlainSnapshot {
        final Map<String, Long> counts;
        final int userVersion;

        PlainSnapshot(Map<String, Long> counts, int userVersion) {
            this.counts = counts;
            this.userVersion = userVersion;
        }
    }

    private static PlainSnapshot readPlainSnapshot(File file)
            throws KeyUnavailableException {
        android.database.sqlite.SQLiteDatabase plain = null;
        try {
            plain = android.database.sqlite.SQLiteDatabase.openDatabase(
                    file.getAbsolutePath(), null,
                    android.database.sqlite.SQLiteDatabase.OPEN_READWRITE);
            // Fold any WAL content into the main file before export so
            // no pending row lives only in a sidecar, and prove it: a
            // busy checkpoint or a journal that stays in WAL mode means
            // another connection holds the database, and exporting the
            // main file alone could silently drop committed rows.
            Cursor checkpoint = plain.rawQuery(
                    "PRAGMA wal_checkpoint(TRUNCATE)", null);
            try {
                if (!checkpoint.moveToFirst() || checkpoint.getInt(0) != 0) {
                    throw new KeyUnavailableException(
                            "Plaintext offline database is in use and could "
                            + "not be checkpointed; records preserved.");
                }
            } finally {
                checkpoint.close();
            }
            String journalMode = queryPlainString(plain, "PRAGMA journal_mode=DELETE");
            if (!"delete".equalsIgnoreCase(journalMode)) {
                throw new KeyUnavailableException(
                        "Plaintext offline database could not leave WAL mode; "
                        + "records preserved.");
            }
            int userVersion = queryPlainInt(plain, "PRAGMA user_version");
            return new PlainSnapshot(tableCountsPlain(plain), userVersion);
        } catch (KeyUnavailableException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new KeyUnavailableException(
                    "Plaintext offline database could not be read for encryption; "
                    + "records preserved.", failure);
        } finally {
            if (plain != null) plain.close();
        }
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

    /**
     * Delete that must not fail silently: a leftover plaintext backup
     * is a plaintext copy of every record, and a leftover tmp would be
     * reused by openOrCreateDatabase as if it were a fresh export.
     */
    private static void deleteOrThrow(File file, String message)
            throws KeyUnavailableException {
        deleteSidecarsOrThrow(file, message);
        if (file.exists() && !file.delete()) {
            throw new KeyUnavailableException(message, true);
        }
        if (file.exists()) throw new KeyUnavailableException(message, true);
    }

    /** Sidecar (-wal/-shm/-journal) deletion that must not fail silently. */
    private static void deleteSidecarsOrThrow(File file, String message)
            throws KeyUnavailableException {
        for (String suffix : new String[] {"-wal", "-shm", "-journal"}) {
            File sidecar = new File(file.getParentFile(),
                    file.getName() + suffix);
            if (sidecar.exists() && !sidecar.delete()) {
                throw new KeyUnavailableException(message, true);
            }
        }
    }

    /** Flush file contents to storage before a rename publishes them. */
    private static void syncFile(File file) throws KeyUnavailableException {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(file, "rw");
            raf.getFD().sync();
        } catch (IOException failure) {
            throw new KeyUnavailableException(
                    "Encrypted offline database could not be flushed to "
                    + "storage; original records preserved.", failure);
        } finally {
            if (raf != null) {
                try { raf.close(); } catch (IOException ignored) { }
            }
        }
    }

    /** Best-effort directory flush so renames survive power loss. */
    private static void syncDirectory(File directory) {
        if (directory == null) return;
        FileInputStream in = null;
        try {
            in = new FileInputStream(directory);
            in.getFD().sync();
        } catch (IOException | RuntimeException ignored) {
            // Some filesystems refuse directory sync; the file-level
            // state machine still recovers deterministically.
        } finally {
            if (in != null) {
                try { in.close(); } catch (IOException ignored) { }
            }
        }
    }

    private static void deleteSidecarsOnly(File file) {
        for (String suffix : new String[] {"-wal", "-shm", "-journal"}) {
            File sidecar = new File(file.getParentFile(), file.getName() + suffix);
            if (sidecar.exists()) sidecar.delete();
        }
    }

    private static String queryPlainString(
            android.database.sqlite.SQLiteDatabase db, String sql) {
        Cursor cursor = db.rawQuery(sql, null);
        try {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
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
