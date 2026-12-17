package com.mukuyujuniorschool.portal;

import junit.framework.TestCase;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs on the minimum Android API level in CI to validate the crypto provider and codec. */
public final class PortableSnapshotBackupApi23Test extends TestCase {
    public void testEncryptedBackupRoundTripsOnAndroid6() throws Exception {
        JSONObject snapshot = new JSONObject()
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
        char[] passphrase = "Android 6 backup test phrase".toCharArray();
        String savedAt = "2026-11-04T10:15:00Z";
        String actorHash = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        try {
            byte[] bytes = PortableSnapshotBackup.create(snapshot.toString(), savedAt, actorHash, passphrase);
            PortableSnapshotBackup.RestoredSnapshot restored = PortableSnapshotBackup.restore(bytes, passphrase);
            assertEquals(savedAt, restored.savedAt);
            assertEquals(actorHash, restored.actorHash);
            assertEquals(snapshot.toString(), new JSONObject(restored.snapshotJson).toString());
        } finally {
            java.util.Arrays.fill(passphrase, '\0');
        }
    }
}
