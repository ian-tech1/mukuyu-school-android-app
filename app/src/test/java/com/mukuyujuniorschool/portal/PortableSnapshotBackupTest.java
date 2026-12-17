package com.mukuyujuniorschool.portal;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.security.GeneralSecurityException;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;

public class PortableSnapshotBackupTest {
    private static final String SAVED_AT = "2026-11-04T10:15:00Z";
    private static final String ACTOR_HASH = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final char[] PASSPHRASE = "Mukuyu backup phrase 2026".toCharArray();

    private static JSONObject emptySnapshot() throws JSONException {
        return new JSONObject()
            .put("grades", new JSONArray())
            .put("streams", new JSONArray())
            .put("subjects", new JSONArray())
            .put("exams", new JSONArray())
            .put("academicYears", new JSONArray())
            .put("terms", new JSONArray())
            .put("termDates", new JSONArray())
            .put("gradingBands", new JSONArray())
            .put("learners", new JSONArray())
            .put("marks", new JSONArray())
            .put("dailyAttendance", new JSONArray())
            .put("learnerTermNotes", new JSONArray());
    }

    @Test
    public void encryptedBackupRoundTripsSnapshotTimestampAndAccountFingerprint() throws Exception {
        JSONObject snapshot = emptySnapshot();
        byte[] backup = PortableSnapshotBackup.create(snapshot.toString(), SAVED_AT, ACTOR_HASH, PASSPHRASE);
        assertNotNull(backup);
        assertEquals("MKSABK01", new String(backup, 0, 8, java.nio.charset.StandardCharsets.US_ASCII));

        PortableSnapshotBackup.RestoredSnapshot restored = PortableSnapshotBackup.restore(backup, PASSPHRASE);
        assertEquals(snapshot.toString(), new JSONObject(restored.snapshotJson).toString());
        assertEquals(SAVED_AT, restored.savedAt);
        assertEquals(ACTOR_HASH, restored.actorHash);
    }

    @Test
    public void oldBackupFilesAreRecognizedAsUnboundAndCannotClaimAnAccount() throws Exception {
        byte[] backup = PortableSnapshotBackup.create(emptySnapshot().toString(), SAVED_AT, PASSPHRASE);
        PortableSnapshotBackup.RestoredSnapshot restored = PortableSnapshotBackup.restore(backup, PASSPHRASE);
        assertEquals(null, restored.actorHash);
    }

    @Test
    public void wrongPassphraseDoesNotRevealOrReturnSnapshot() throws Exception {
        byte[] backup = PortableSnapshotBackup.create(emptySnapshot().toString(), SAVED_AT, ACTOR_HASH, PASSPHRASE);
        try {
            PortableSnapshotBackup.restore(backup, "Wrong password phrase".toCharArray());
            fail("A wrong password must not restore any data.");
        } catch (GeneralSecurityException expected) {
            // Authenticated encryption must reject before any caller can replace the cache.
        }
    }

    @Test
    public void modifiedBackupIsRejected() throws Exception {
        byte[] backup = PortableSnapshotBackup.create(emptySnapshot().toString(), SAVED_AT, ACTOR_HASH, PASSPHRASE);
        backup[backup.length - 1] ^= 0x01;
        try {
            PortableSnapshotBackup.restore(backup, PASSPHRASE);
            fail("Modified ciphertext must fail authentication.");
        } catch (GeneralSecurityException expected) {
            // Expected: AES-GCM authentication failed.
        }
    }

    @Test
    public void rejectsShortPasswordAndInvalidSnapshotBeforeCreatingBackup() throws Exception {
        try {
            PortableSnapshotBackup.create(emptySnapshot().toString(), SAVED_AT, ACTOR_HASH, "short".toCharArray());
            fail("Short passphrases must be rejected.");
        } catch (GeneralSecurityException expected) {
            // Expected.
        }

        JSONObject invalid = emptySnapshot();
        invalid.remove("terms");
        try {
            PortableSnapshotBackup.create(invalid.toString(), SAVED_AT, ACTOR_HASH, PASSPHRASE);
            fail("Invalid snapshots must never be included in a backup.");
        } catch (JSONException expected) {
            // Expected.
        }
    }

    @Test
    public void backupCreationUsesFreshSaltAndIv() throws Exception {
        byte[] first = PortableSnapshotBackup.create(emptySnapshot().toString(), SAVED_AT, ACTOR_HASH, PASSPHRASE);
        byte[] second = PortableSnapshotBackup.create(emptySnapshot().toString(), SAVED_AT, ACTOR_HASH, PASSPHRASE);
        assertEquals(first.length, second.length);
        if (Arrays.equals(first, second)) fail("Identical backup bytes would indicate reused randomness.");
        assertArrayEquals("MKSABK01".getBytes(java.nio.charset.StandardCharsets.US_ASCII), Arrays.copyOf(first, 8));
    }

    @Test
    public void pbkdf2MatchesIndependentSha256KnownAnswer() throws Exception {
        java.lang.reflect.Method derive = PortableSnapshotBackup.class.getDeclaredMethod("deriveKey", char[].class, byte[].class);
        derive.setAccessible(true);
        byte[] salt = new byte[16];
        for (int index = 0; index < salt.length; index++) salt[index] = (byte) index;
        byte[] actual = (byte[]) derive.invoke(null, "correct horse battery staple".toCharArray(), salt);
        StringBuilder hex = new StringBuilder();
        for (byte value : actual) hex.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
        assertEquals("18465cade096c185b5f60765891fca3f74477e23fd9b6fc88faf7831a91753ac", hex.toString());
        Arrays.fill(actual, (byte) 0);
    }
}
