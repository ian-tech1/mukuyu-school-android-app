package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import java.io.File;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class OfflineMarkPersistenceTest {
    private static final String ACTOR_ID = "teacher-129";
    private static final String SYNC_TOKEN = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";

    private JSONObject snapshot(Integer score) throws JSONException {
        JSONObject snapshot = new JSONObject();
        snapshot.put("grades", new JSONArray().put(new JSONObject().put("id", "grade_1").put("name", "Grade 1").put("level", 1).put("reportTitle", "Term report")));
        snapshot.put("streams", new JSONArray().put(new JSONObject().put("id", "stream_1").put("gradeId", "grade_1").put("name", "Blue").put("classTeacherLabel", "Teacher").put("sort", 1)));
        snapshot.put("subjects", new JSONArray().put(new JSONObject().put("id", "math").put("name", "Mathematics").put("shortName", "MATH").put("sort", 1)));
        snapshot.put("exams", new JSONArray().put(new JSONObject().put("id", "exam_1").put("name", "Term test").put("code", "TT1").put("sort", 1)));
        snapshot.put("academicYears", new JSONArray().put(new JSONObject().put("id", "2026").put("name", "2026").put("sort", 1)));
        snapshot.put("terms", new JSONArray().put(new JSONObject().put("id", "term_1").put("name", "Term 1").put("sort", 1)));
        snapshot.put("termDates", new JSONArray());
        snapshot.put("gradingBands", new JSONArray());
        snapshot.put("learners", new JSONArray().put(new JSONObject().put("id", "learner_1").put("roll", 1)
            .put("fullName", "Amina Learner").put("gender", "FEMALE").put("gradeId", "grade_1").put("streamId", "stream_1")
            .put("status", "active").put("publicCode", "a1b2c3d4").put("admissionNumber", JSONObject.NULL).put("cohortYear", "2026")));
        JSONArray marks = new JSONArray();
        if (score != null) marks.put(new JSONObject().put("learnerId", "learner_1").put("subjectId", "math").put("examId", "exam_1")
            .put("score", score).put("yearId", "2026").put("termId", "term_1").put("gradeId", "grade_1").put("streamId", "stream_1").put("status", "recorded"));
        snapshot.put("marks", marks);
        snapshot.put("dailyAttendance", new JSONArray());
        snapshot.put("learnerTermNotes", new JSONArray());
        return snapshot;
    }

    private JSONObject authorizedWorkspace(JSONObject offlineSnapshot) throws JSONException {
        JSONObject me = new JSONObject().put("id", ACTOR_ID).put("active", true).put("role", "teacher");
        JSONObject workspace = new JSONObject().put("me", me).put("roleAccess", new JSONObject()).put("profile", new JSONObject());
        String[] arrays = {"grades", "streams", "subjects", "exams", "bands", "years", "terms", "termAssessments",
            "markControls", "calendars", "learners", "placements", "marks", "assignments", "subjectTeacherSlots",
            "termNotes", "subjectRemarks", "timetablePeriods", "timetableEntries", "timetableRooms", "timetableAvailability",
            "timetableRequirements", "subjectConstraints", "teacherContracts", "classConstraints", "lessonRelations",
            "timetableVersions", "timetableStates", "staff", "childIds"};
        for (String key : arrays) workspace.put(key, new JSONArray());
        workspace.put("timetableAdminsCanEdit", false).put("timetableStaffAssignmentsEnabled", false);
        return new JSONObject().put("actorId", ACTOR_ID).put("workspace", workspace).put("offlineSnapshot", offlineSnapshot);
    }

    private JSONObject mark(OfflineCacheStore store) throws Exception {
        JSONObject cached = new JSONObject(store.getSnapshot());
        return OfflineMarkChange.buildRecordedMark(cached, "learner_1", "math", "exam_1", "2026", "term_1", 80);
    }

    private JSONObject applied(String key, String hash) throws JSONException {
        return new JSONObject().put("entity", "marks").put("key", key).put("hash", hash);
    }

    @Test
    public void encryptedMarkEditPersistsQueuesAndRetainsConflictsUntilChosen() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        OfflineCacheStore store = new OfflineCacheStore(context);
        try {
            store.forgetAll();
            JSONObject originalSnapshot = snapshot(50);
            OfflineSnapshotValidator.validate(originalSnapshot);
            store.saveAuthorizedWorkspace(ACTOR_ID, authorizedWorkspace(originalSnapshot).toString());
            store.saveTokenForActor(SYNC_TOKEN, ACTOR_ID);
            assertEquals(SYNC_TOKEN, store.getTokenForActor(ACTOR_ID));
            store.saveSnapshot(originalSnapshot.toString(), "2026-11-04T10:00:00Z", store.getCurrentAuthorizedActorHash());

            JSONObject localMark = mark(store);
            localMark.put("score", 75);
            store.saveOfflineMark(localMark);
            localMark.put("score", 80);
            store.saveOfflineMark(localMark);
            assertEquals(1, store.pendingOperationCount());
            JSONArray queued = store.getSyncChanges();
            assertEquals(1, queued.length());
            assertEquals(OfflineMarkChange.rowHash(originalSnapshot.getJSONArray("marks").getJSONObject(0)), queued.getJSONObject(0).getString("baseHash"));
            assertEquals(80, new JSONObject(store.getSnapshot()).getJSONArray("marks").getJSONObject(0).getInt("score"));

            File databaseFile = context.getDatabasePath("mukuyu_offline_cache.db");
            assertTrue(databaseFile.isFile());
            SQLiteDatabase rawDatabase = SQLiteDatabase.openDatabase(databaseFile.getPath(), null, SQLiteDatabase.OPEN_READONLY);
            try (Cursor cursor = rawDatabase.rawQuery("SELECT payload_cipher FROM offline_pending_operations LIMIT 1", null)) {
                assertTrue(cursor.moveToFirst());
                byte[] cipher = cursor.getBlob(0);
                assertNotNull(cipher);
                assertFalse(new String(cipher, StandardCharsets.UTF_8).contains("learner_1"));
            } finally {
                rawDatabase.close();
            }

            JSONObject remoteMark = new JSONObject(localMark.toString()).put("score", 82);
            String key = OfflineMarkChange.recordKey(localMark);
            String remoteHash = OfflineMarkChange.rowHash(remoteMark);
            JSONArray conflicts = new JSONArray().put(new JSONObject().put("entity", "marks").put("key", key)
                .put("local", localMark).put("remote", remoteMark).put("remoteHash", remoteHash));
            store.applySyncResult(ACTOR_ID, SYNC_TOKEN, snapshot(82), new JSONArray(), conflicts, "2026-11-04T10:20:00Z");
            assertEquals(1, store.pendingOperationCount());
            assertEquals(0, store.getSyncChanges().length());
            OfflineCacheStore.PendingOperation conflict = store.getPendingOperations().get(0);
            assertEquals(OfflineCacheStore.OP_CONFLICT, conflict.status);
            assertEquals(80, new JSONObject(store.getSnapshot()).getJSONArray("marks").getJSONObject(0).getInt("score"));

            store.resolveMarkConflict(conflict.id, true);
            JSONObject retry = store.getSyncChanges().getJSONObject(0);
            assertEquals(remoteHash, retry.getString("baseHash"));
            store.applySyncResult(ACTOR_ID, SYNC_TOKEN, snapshot(80), new JSONArray().put(applied(key, OfflineMarkChange.rowHash(localMark))), new JSONArray(), "2026-11-04T10:25:00Z");
            assertEquals(0, store.pendingOperationCount());
            assertEquals(80, new JSONObject(store.getSnapshot()).getJSONArray("marks").getJSONObject(0).getInt("score"));

            JSONObject laterMark = mark(store);
            laterMark.put("score", 84);
            store.saveOfflineMark(laterMark);
            JSONObject newerRemoteMark = new JSONObject(laterMark.toString()).put("score", 86);
            String newerRemoteHash = OfflineMarkChange.rowHash(newerRemoteMark);
            JSONArray secondConflict = new JSONArray().put(new JSONObject().put("entity", "marks").put("key", key)
                .put("local", laterMark).put("remote", newerRemoteMark).put("remoteHash", newerRemoteHash));
            store.applySyncResult(ACTOR_ID, SYNC_TOKEN, snapshot(86), new JSONArray(), secondConflict, "2026-11-04T10:30:00Z");
            OfflineCacheStore.PendingOperation second = store.getPendingOperations().get(0);
            store.resolveMarkConflict(second.id, false);
            assertEquals(0, store.pendingOperationCount());
            assertEquals(86, new JSONObject(store.getSnapshot()).getJSONArray("marks").getJSONObject(0).getInt("score"));
        } finally {
            store.forgetAll();
        }
    }
}
