package com.mukuyujuniorschool.portal.structured;

import android.content.Context;
import android.util.Log;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import com.mukuyujuniorschool.portal.offlineauth.KeystoreOuterWrap;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.After;
import org.junit.Rule;
import org.junit.rules.TestWatcher;
import org.junit.runner.Description;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Whole-database SQLCipher encryption evidence (API 23 CI emulator):
 * encrypted create/reopen, non-plaintext header, wrong-key fail-closed
 * with correct-key recovery, plaintext conversion preserving pending
 * outbox work, missing-key refusal, Keystore wrap round-trip, restart
 * persistence and a generous bulk insert/query performance bound.
 * All data here is fake test data; the Redmi 14C acceptance run is a
 * separate device step and is not claimed by these tests.
 */
@RunWith(AndroidJUnit4.class)
public final class EncryptedDatabaseInstrumentedTest {
    private static final String TAG = "EncryptedDbTest";
    private static final String ACCOUNT = "usr_enc_test";
    private static final String MARKER = "pending-mark-payload-marker-7f3a";

    private Context context;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    /** Surfaces failure details in CI annotations (job logs are admin-only). */
    @Rule
    public final TestWatcher failureReporter = new TestWatcher() {
        @Override
        protected void failed(Throwable e, Description description) {
            String detail = String.valueOf(e).replace('\n', ' ');
            System.out.println("::error::EncryptedDbTest "
                    + description.getMethodName() + " FAILED: " + detail);
            Log.e(TAG, "FAILED " + description.getMethodName(), e);
        }
    };

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        cleanState();
    }

    @After
    public void tearDown() {
        if (context != null) cleanState();
    }

    private void cleanState() {
        context.getSharedPreferences(DatabaseKeyManager.PREFS_NAME, Context.MODE_PRIVATE)
                .edit().clear().commit();
        File dbFile = context.getDatabasePath(MukuyuNativeDatabase.DATABASE_NAME);
        for (String suffix : new String[] {"", "-wal", "-shm", "-journal",
                ".encrypted.tmp", ".encrypted.tmp-wal", ".encrypted.tmp-shm",
                ".plaintext.bak", ".plaintext.bak-wal", ".plaintext.bak-shm"}) {
            File file = new File(dbFile.getParentFile(), dbFile.getName() + suffix);
            if (file.exists()) file.delete();
        }
    }

    private <T> T onBackground(Callable<T> work) throws Exception {
        return executor.submit(work).get();
    }

    private static OutboxOperationEntity outboxRow(String operationId, long seq) {
        OutboxOperationEntity row = new OutboxOperationEntity();
        row.operationId = operationId;
        row.accountId = ACCOUNT;
        row.schoolId = "sch_1";
        row.seq = seq;
        row.entity = "marks";
        row.kind = "upsert";
        row.entityKey = "mark:" + operationId;
        row.payloadJson = "{\"marker\":\"" + MARKER + "\"}";
        row.state = "pending";
        row.origin = "test";
        row.clientCreatedAt = "2026-12-19T00:00:00Z";
        row.updatedAt = "2026-12-19T00:00:00Z";
        return row;
    }

    private void insertOutbox(final MukuyuNativeDatabase db, final String id, final long seq)
            throws Exception {
        onBackground(new Callable<Object>() {
            @Override public Object call() {
                db.syncDao().insertOutbox(outboxRow(id, seq));
                return null;
            }
        });
    }

    private int pendingCount(final MukuyuNativeDatabase db) throws Exception {
        return onBackground(new Callable<Integer>() {
            @Override public Integer call() {
                return db.syncDao().outboxCountByState(ACCOUNT, "pending");
            }
        });
    }

    private static byte[] readFile(File file) throws Exception {
        byte[] bytes = new byte[(int) file.length()];
        FileInputStream in = new FileInputStream(file);
        try {
            int read = 0;
            while (read < bytes.length) {
                int chunk = in.read(bytes, read, bytes.length - read);
                if (chunk < 0) break;
                read += chunk;
            }
        } finally {
            in.close();
        }
        return bytes;
    }

    @Test
    public void encryptedCreateReopenHeaderNotPlaintextAndRestartPersistence()
            throws Exception {
        byte[] dek = DatabaseKeyManager.ensureKeyForEnrolment(context);
        assertEquals(32, dek.length);
        assertTrue(DatabaseKeyManager.hasKeyRecord(context));
        DatabaseKeyManager.OpenedDatabase opened =
                DatabaseKeyManager.openEncryptedDatabase(context, dek);
        Arrays.fill(dek, (byte) 0);
        insertOutbox(opened.db, "op-1", 1L);
        assertEquals(1, pendingCount(opened.db));
        opened.close();

        File dbFile = context.getDatabasePath(MukuyuNativeDatabase.DATABASE_NAME);
        assertTrue(dbFile.isFile() && dbFile.length() > 0);
        assertFalse("encrypted file must not carry the plaintext header",
                DatabaseKeyManager.isPlaintextDatabaseFile(dbFile));
        String raw = new String(readFile(dbFile), StandardCharsets.ISO_8859_1);
        assertFalse("payload marker must not be readable in the file",
                raw.contains(MARKER));

        // Reopen with no PIN: the Keystore-wrapped DEK path background
        // sync uses. Rows survive the close/reopen (restart persistence).
        DatabaseKeyManager.OpenedDatabase reopened =
                DatabaseKeyManager.openEncryptedDatabase(context);
        try {
            assertEquals(1, pendingCount(reopened.db));
            OutboxOperationEntity row = onBackground(new Callable<OutboxOperationEntity>() {
                @Override public OutboxOperationEntity call() {
                    return reopened.db.syncDao().outboxOperation(ACCOUNT, "op-1");
                }
            });
            assertNotNull(row);
            assertTrue(row.payloadJson.contains(MARKER));
        } finally {
            reopened.close();
        }
    }

    @Test
    public void reEnrolmentReusesExistingDek() throws Exception {
        byte[] first = DatabaseKeyManager.ensureKeyForEnrolment(context);
        byte[] second = DatabaseKeyManager.ensureKeyForEnrolment(context);
        try {
            assertArrayEquals("re-enrolment must reuse the database DEK",
                    first, second);
        } finally {
            Arrays.fill(first, (byte) 0);
            Arrays.fill(second, (byte) 0);
        }
    }

    @Test
    public void wrongKeyFailsClosedAndCorrectKeyRecoversRows() throws Exception {
        byte[] dek = DatabaseKeyManager.ensureKeyForEnrolment(context);
        DatabaseKeyManager.OpenedDatabase opened =
                DatabaseKeyManager.openEncryptedDatabase(context, dek);
        insertOutbox(opened.db, "op-keep", 1L);
        opened.close();
        File dbFile = context.getDatabasePath(MukuyuNativeDatabase.DATABASE_NAME);
        long lengthBefore = dbFile.length();

        byte[] wrongDek = new byte[32];
        Arrays.fill(wrongDek, (byte) 0x5a);
        try {
            DatabaseKeyManager.openEncryptedDatabase(context, wrongDek);
            fail("wrong key must fail closed");
        } catch (DatabaseKeyManager.KeyUnavailableException expected) {
            // expected: file preserved, never deleted or re-keyed
        }
        assertTrue(dbFile.isFile());
        assertEquals(lengthBefore, dbFile.length());

        DatabaseKeyManager.OpenedDatabase recovered =
                DatabaseKeyManager.openEncryptedDatabase(context, dek);
        Arrays.fill(dek, (byte) 0);
        try {
            assertEquals(1, pendingCount(recovered.db));
        } finally {
            recovered.close();
        }
    }

    @Test
    public void plaintextConversionPreservesPendingOutboxWork() throws Exception {
        // Pre-encryption pilot state: plaintext Room database with
        // pending outbox rows.
        final MukuyuNativeDatabase plain = Room.databaseBuilder(
                        context, MukuyuNativeDatabase.class,
                        MukuyuNativeDatabase.DATABASE_NAME)
                .allowMainThreadQueries()
                .build();
        insertOutbox(plain, "op-a", 1L);
        insertOutbox(plain, "op-b", 2L);
        plain.close();
        File dbFile = context.getDatabasePath(MukuyuNativeDatabase.DATABASE_NAME);
        assertTrue(DatabaseKeyManager.isPlaintextDatabaseFile(dbFile));

        byte[] dek = DatabaseKeyManager.ensureKeyForEnrolment(context);
        assertFalse("converted file must be ciphertext",
                DatabaseKeyManager.isPlaintextDatabaseFile(dbFile));
        assertFalse("plaintext backup must be deleted after verification",
                new File(dbFile.getParentFile(),
                        dbFile.getName() + ".plaintext.bak").exists());

        DatabaseKeyManager.OpenedDatabase opened =
                DatabaseKeyManager.openEncryptedDatabase(context, dek);
        Arrays.fill(dek, (byte) 0);
        try {
            assertEquals(2, pendingCount(opened.db));
            OutboxOperationEntity row = onBackground(new Callable<OutboxOperationEntity>() {
                @Override public OutboxOperationEntity call() {
                    return opened.db.syncDao().outboxOperation(ACCOUNT, "op-b");
                }
            });
            assertNotNull(row);
            assertTrue(row.payloadJson.contains(MARKER));
        } finally {
            opened.close();
        }
    }


    private File createPlaintextWithOutbox() throws Exception {
        final MukuyuNativeDatabase plain = Room.databaseBuilder(
                        context, MukuyuNativeDatabase.class,
                        MukuyuNativeDatabase.DATABASE_NAME)
                .allowMainThreadQueries()
                .build();
        insertOutbox(plain, "op-crash", 1L);
        plain.close();
        File dbFile = context.getDatabasePath(MukuyuNativeDatabase.DATABASE_NAME);
        assertTrue(DatabaseKeyManager.isPlaintextDatabaseFile(dbFile));
        return dbFile;
    }

    private static void writeBytes(File file, byte[] bytes) throws Exception {
        FileOutputStream out = new FileOutputStream(file);
        try {
            out.write(bytes);
        } finally {
            out.close();
        }
    }

    private static File sibling(File dbFile, String suffix) {
        return new File(dbFile.getParentFile(), dbFile.getName() + suffix);
    }

    @Test
    public void interruptedSwapPromotesVerifiedTmpAndDeletesPlaintext()
            throws Exception {
        // Crash between the two conversion renames: no db, plaintext
        // .bak, verified encrypted .tmp. Recovery must promote the
        // tmp (never create an empty database) and delete the
        // plaintext copy.
        File dbFile = createPlaintextWithOutbox();
        byte[] plaintextBytes = readFile(dbFile);
        byte[] dek = DatabaseKeyManager.ensureKeyForEnrolment(context);
        Arrays.fill(dek, (byte) 0);
        byte[] encryptedBytes = readFile(dbFile);
        assertTrue(dbFile.delete());
        writeBytes(sibling(dbFile, ".plaintext.bak"), plaintextBytes);
        writeBytes(sibling(dbFile, ".encrypted.tmp"), encryptedBytes);

        DatabaseKeyManager.OpenedDatabase opened =
                DatabaseKeyManager.openEncryptedDatabase(context);
        try {
            assertEquals(1, pendingCount(opened.db));
        } finally {
            opened.close();
        }
        assertFalse(DatabaseKeyManager.isPlaintextDatabaseFile(dbFile));
        assertFalse(sibling(dbFile, ".plaintext.bak").exists());
        assertFalse(sibling(dbFile, ".encrypted.tmp").exists());
    }

    @Test
    public void interruptedSwapWithCorruptTmpRestoresPlaintextAndConverts()
            throws Exception {
        // No db, plaintext .bak, unusable .tmp (partial export or
        // another key): the backup is restored and converted, rows
        // and pending outbox preserved.
        File dbFile = createPlaintextWithOutbox();
        byte[] plaintextBytes = readFile(dbFile);
        assertTrue(dbFile.delete());
        writeBytes(sibling(dbFile, ".plaintext.bak"), plaintextBytes);
        writeBytes(sibling(dbFile, ".encrypted.tmp"),
                "partial-export-garbage-not-a-database".getBytes(StandardCharsets.US_ASCII));

        byte[] dek = DatabaseKeyManager.ensureKeyForEnrolment(context);
        DatabaseKeyManager.OpenedDatabase opened =
                DatabaseKeyManager.openEncryptedDatabase(context, dek);
        Arrays.fill(dek, (byte) 0);
        try {
            assertEquals(1, pendingCount(opened.db));
        } finally {
            opened.close();
        }
        assertFalse(DatabaseKeyManager.isPlaintextDatabaseFile(dbFile));
        assertFalse(sibling(dbFile, ".plaintext.bak").exists());
        assertFalse(sibling(dbFile, ".encrypted.tmp").exists());
    }

    @Test
    public void encryptedDbWithLeftoverPlaintextBackupCleansUpOnOpen()
            throws Exception {
        // Crash after the swap, before the plaintext delete: the next
        // open verifies the encrypted file and removes the plaintext
        // copy instead of leaving it indefinitely.
        File dbFile = createPlaintextWithOutbox();
        byte[] plaintextBytes = readFile(dbFile);
        byte[] dek = DatabaseKeyManager.ensureKeyForEnrolment(context);
        Arrays.fill(dek, (byte) 0);
        writeBytes(sibling(dbFile, ".plaintext.bak"), plaintextBytes);

        DatabaseKeyManager.OpenedDatabase opened =
                DatabaseKeyManager.openEncryptedDatabase(context);
        try {
            assertEquals(1, pendingCount(opened.db));
        } finally {
            opened.close();
        }
        assertFalse(sibling(dbFile, ".plaintext.bak").exists());
    }

    @Test
    public void tmpOnlyFailsClosedAndPreservesTmp() throws Exception {
        // Only a partial tmp survives: completeness cannot be proven,
        // so open fails closed and creates no empty database over it.
        byte[] dek = DatabaseKeyManager.ensureKeyForEnrolment(context);
        Arrays.fill(dek, (byte) 0);
        File dbFile = context.getDatabasePath(MukuyuNativeDatabase.DATABASE_NAME);
        File tmpFile = sibling(dbFile, ".encrypted.tmp");
        writeBytes(tmpFile,
                "partial-export-garbage-not-a-database".getBytes(StandardCharsets.US_ASCII));
        try {
            DatabaseKeyManager.openEncryptedDatabase(context);
            fail("tmp-only state must fail closed");
        } catch (DatabaseKeyManager.KeyUnavailableException expected) {
            // expected
        }
        assertFalse(dbFile.exists());
        assertTrue(tmpFile.exists());
    }

    @Test
    public void missingKeyRecordOverCiphertextRefusesFreshKey() throws Exception {
        byte[] dek = DatabaseKeyManager.ensureKeyForEnrolment(context);
        DatabaseKeyManager.OpenedDatabase opened =
                DatabaseKeyManager.openEncryptedDatabase(context, dek);
        Arrays.fill(dek, (byte) 0);
        insertOutbox(opened.db, "op-orphan-guard", 1L);
        opened.close();

        // Simulate lost key record over an existing encrypted database.
        context.getSharedPreferences(DatabaseKeyManager.PREFS_NAME, Context.MODE_PRIVATE)
                .edit().clear().commit();
        File dbFile = context.getDatabasePath(MukuyuNativeDatabase.DATABASE_NAME);
        long lengthBefore = dbFile.length();
        try {
            DatabaseKeyManager.ensureKeyForEnrolment(context);
            fail("must refuse a fresh key over existing ciphertext");
        } catch (DatabaseKeyManager.KeyUnavailableException expected) {
            // expected
        }
        assertFalse(DatabaseKeyManager.hasKeyRecord(context));
        assertTrue(dbFile.isFile());
        assertEquals(lengthBefore, dbFile.length());
    }

    @Test
    public void noKeyRecordOpenThrowsAndCreatesNothing() throws Exception {
        try {
            DatabaseKeyManager.openEncryptedDatabase(context);
            fail("not-enrolled open must fail honestly");
        } catch (DatabaseKeyManager.KeyUnavailableException expected) {
            // expected
        }
        File dbFile = context.getDatabasePath(MukuyuNativeDatabase.DATABASE_NAME);
        assertFalse("no database file may be created before enrolment",
                dbFile.exists());
    }

    @Test
    public void keystoreOuterWrapRoundTripOnThisApiLevel() throws Exception {
        KeystoreOuterWrap wrap = new KeystoreOuterWrap("mukuyu.native.db.key.v1");
        byte[] dek = new byte[32];
        for (int i = 0; i < dek.length; i++) dek[i] = (byte) (i + 1);
        byte[] wrapped = wrap.wrap(dek);
        assertFalse(Arrays.equals(dek, wrapped));
        assertArrayEquals(dek, wrap.unwrap(wrapped));
        try {
            new KeystoreOuterWrap("mukuyu.test.absent.alias").unwrap(wrapped);
            fail("missing Keystore key must fail closed");
        } catch (Exception expected) {
            // expected
        }
    }

    @Test
    public void bulkInsertAndQueryPerformanceBound() throws Exception {
        byte[] dek = DatabaseKeyManager.ensureKeyForEnrolment(context);
        final DatabaseKeyManager.OpenedDatabase opened =
                DatabaseKeyManager.openEncryptedDatabase(context, dek);
        Arrays.fill(dek, (byte) 0);
        try {
            final int rows = 2000;
            long started = System.nanoTime();
            onBackground(new Callable<Object>() {
                @Override public Object call() {
                    opened.db.runInTransaction(new Runnable() {
                        @Override public void run() {
                            for (int i = 0; i < rows; i++) {
                                opened.db.syncDao().insertOutbox(
                                        outboxRow("op-bulk-" + i, i + 1L));
                            }
                        }
                    });
                    return null;
                }
            });
            long insertMillis = (System.nanoTime() - started) / 1_000_000L;
            started = System.nanoTime();
            assertEquals(rows, pendingCount(opened.db));
            long queryMillis = (System.nanoTime() - started) / 1_000_000L;
            Log.i(TAG, "SQLCipher bulk insert " + rows + " rows: " + insertMillis
                    + " ms; pending count query: " + queryMillis + " ms");
            // Generous bound: this records evidence, it is not a tight
            // performance gate for a shared CI emulator.
            assertTrue("bulk insert took " + insertMillis + " ms",
                    insertMillis < 60_000L);
            assertTrue("count query took " + queryMillis + " ms",
                    queryMillis < 30_000L);
        } finally {
            opened.close();
        }
    }

    @Test
    public void missingDatabaseAfterEnrolmentFailsWithoutCreating()
            throws Exception {
        byte[] dek = DatabaseKeyManager.ensureKeyForEnrolment(context);
        DatabaseKeyManager.OpenedDatabase opened =
                DatabaseKeyManager.openEncryptedDatabase(context, dek);
        Arrays.fill(dek, (byte) 0);
        insertOutbox(opened.db, "op-gone", 1L);
        opened.close();
        File dbFile = context.getDatabasePath(
                MukuyuNativeDatabase.DATABASE_NAME);
        assertTrue(dbFile.delete());
        try {
            DatabaseKeyManager.openEncryptedDatabase(context);
            fail("missing post-enrolment database must fail closed");
        } catch (DatabaseKeyManager.KeyUnavailableException expected) {
            assertFalse(expected.retryable);
        }
        assertFalse("no empty replacement may be created",
                dbFile.exists() && dbFile.length() > 0);
    }
}
