package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Tranche 1 A1 regression tests: encrypt-path fail-closed on key loss,
 * transactional clear of both queues, Gen-2-aware actor guard, and the
 * legacy plaintext workspace purge. The ciphertext format, envelope and
 * key alias are unchanged by the code under test.
 */
@RunWith(AndroidJUnit4.class)
public final class OfflineCryptoHardeningTest {
    private static final String KEY_ALIAS = "mukuyu.offline.cache.v1";

    private JSONObject emptySnapshot() throws JSONException {
        JSONObject snapshot = new JSONObject();
        String[] groups = {"grades", "streams", "subjects", "exams", "academicYears", "terms", "termDates", "gradingBands", "learners", "marks", "dailyAttendance", "learnerTermNotes"};
        for (String group : groups) snapshot.put(group, new JSONArray());
        return snapshot;
    }

    private JSONObject payload(String actorId) throws JSONException {
        JSONObject me = new JSONObject().put("id", actorId).put("active", true).put("role", "teacher").put("mustChangePassword", false);
        JSONObject workspace = new JSONObject().put("me", me).put("roleAccess", new JSONObject()).put("profile", new JSONObject());
        String[] arrays = {"grades", "streams", "subjects", "exams", "bands", "years", "terms", "termAssessments", "markControls", "calendars", "learners", "placements", "marks", "assignments", "subjectTeacherSlots", "termNotes", "subjectRemarks", "timetablePeriods", "timetableEntries", "timetableRooms", "timetableAvailability", "timetableRequirements", "subjectConstraints", "teacherContracts", "classConstraints", "lessonRelations", "timetableVersions", "timetableStates", "staff", "childIds"};
        for (String field : arrays) workspace.put(field, new JSONArray());
        workspace.put("familyReports", JSONObject.NULL);
        workspace.put("timetableAdminsCanEdit", false).put("timetableStaffAssignmentsEnabled", false);
        return new JSONObject().put("actorId", actorId).put("workspace", workspace).put("offlineSnapshot", emptySnapshot());
    }

    private static boolean keyAliasExists() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        return keyStore.containsAlias(KEY_ALIAS);
    }

    private static void deleteKeyAlias() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS);
    }

    @Test
    public void missingKeyOverExistingCiphertextFailsClosedWithoutRekeying() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        OfflineCacheStore store = new OfflineCacheStore(context);
        store.forgetAll();
        try {
            store.saveAuthorizedWorkspace("staff-keyloss", payload("staff-keyloss").toString());
            assertTrue(keyAliasExists());
            String savedAt = store.getAuthorizedWorkspaceSavedAt();
            assertNotNull(savedAt);

            // Simulate Keystore key loss while the encrypted workspace remains.
            deleteKeyAlias();
            assertFalse(keyAliasExists());

            try {
                store.saveAuthorizedWorkspace("staff-keyloss", payload("staff-keyloss").toString());
                fail("Encrypt must fail closed instead of silently creating a replacement key.");
            } catch (OfflineCacheStore.KeyUnavailableException expected) {
                // Existing ciphertext is preserved; no new key was created.
            }
            assertFalse("A replacement key must not be created over existing ciphertext.",
                keyAliasExists());
            assertEquals(savedAt, store.getAuthorizedWorkspaceSavedAt());

            // Only the explicit clear removes the rows, after which a fresh
            // first key may legitimately be created again.
            store.forgetAll();
            store.saveAuthorizedWorkspace("staff-keyloss", payload("staff-keyloss").toString());
            assertTrue(keyAliasExists());
            assertNotNull(store.getAuthorizedWorkspace());
        } finally {
            store.forgetAll();
        }
    }

    @Test
    public void forgetAllClearsGen2QueueAndDaoClearClearsBothQueues() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        OfflineCacheStore store = new OfflineCacheStore(context);
        store.forgetAll();
        try {
            store.saveAuthorizedWorkspace("staff-wipe", payload("staff-wipe").toString());
            store.enqueueLocalFirstOperation("school-1", "staff-wipe", "marks", "mark-1",
                "upsert", new JSONObject().put("score", 50), null, null);
            assertEquals(1, store.countLocalFirstOperations(OfflineCacheStore.OP_PENDING));
            store.forgetAll();
            assertEquals(0, store.countLocalFirstOperations(OfflineCacheStore.OP_PENDING));
            assertNull(store.getAuthorizedWorkspace());
        } finally {
            store.forgetAll();
        }

        // DAO-level proof that the wipe primitive clears Gen-1 and Gen-2,
        // state and workspace together.
        String name = "offline_both_queue_clear_test.db";
        context.deleteDatabase(name);
        OfflineRoomDatabase database = Room.databaseBuilder(context, OfflineRoomDatabase.class, name)
            .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build();
        try {
            OfflineCacheDao dao = database.cacheDao();
            dao.saveAuthorizedWorkspace(new AuthorizedWorkspaceEntity(1, "actor-A",
                new byte[]{1, 2, 3}, "2026-12-01T00:00:00Z"));
            dao.saveTokenCipher(new byte[]{4, 5}, "actor-A");
            dao.saveOperation(new OfflinePendingOperationEntity(0, new byte[]{6, 7},
                "pending", "2026-12-01T00:00:00Z"));
            dao.insertLocalFirstOperation(localFirstRow("op-1", "actor-A", "pending"));
            assertTrue(dao.hasEncryptedData());
            assertTrue(dao.hasQueuedOperations());

            dao.clearSensitiveOfflineData();

            assertEquals(0, dao.countOperations());
            assertEquals(0, dao.countNonAcknowledgedLocalFirstOperations());
            assertEquals(0, dao.countLocalFirstOperations("pending"));
            assertNull(dao.getState());
            assertNull(dao.getAuthorizedWorkspace());
            assertFalse(dao.hasEncryptedData());
            assertFalse(dao.hasQueuedOperations());
        } finally {
            database.close();
            context.deleteDatabase(name);
        }
    }

    @Test
    public void gen2QueuedWorkBlocksAccountSwitchAndWrongActorCannotQueue() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        OfflineCacheStore store = new OfflineCacheStore(context);
        store.forgetAll();
        try {
            store.saveAuthorizedWorkspace("staff-owner", payload("staff-owner").toString());
            store.enqueueLocalFirstOperation("school-1", "staff-owner", "marks", "mark-2",
                "upsert", new JSONObject().put("score", 60), null, null);

            try {
                store.saveAuthorizedWorkspace("staff-other", payload("staff-other").toString());
                fail("Gen-2 queued work must block switching to another account.");
            } catch (GeneralSecurityException expected) {
                // Owner workspace and queued row are preserved.
            }
            assertEquals("staff-owner",
                new JSONObject(store.getAuthorizedWorkspace()).optString("actorId"));
            assertEquals(1, store.countLocalFirstOperations(OfflineCacheStore.OP_PENDING));

            try {
                store.enqueueLocalFirstOperation("school-1", "staff-other", "marks", "mark-3",
                    "upsert", new JSONObject().put("score", 70), null, null);
                fail("Queued work must be bound to the currently authorized actor.");
            } catch (GeneralSecurityException expected) {
                // No row was created for the wrong actor.
            }
            assertEquals(1, store.countLocalFirstOperations(OfflineCacheStore.OP_PENDING));
        } finally {
            store.forgetAll();
        }

        // DAO-level: acknowledged Gen-2 rows alone do not block a switch,
        // non-acknowledged rows block both workspace and token switches.
        String name = "offline_gen2_actor_guard_test.db";
        context.deleteDatabase(name);
        OfflineRoomDatabase database = Room.databaseBuilder(context, OfflineRoomDatabase.class, name)
            .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build();
        try {
            OfflineCacheDao dao = database.cacheDao();
            assertTrue(dao.saveWorkspaceWithoutSwitchingPendingEdits(
                new AuthorizedWorkspaceEntity(1, "actor-A", new byte[]{1}, "2026-12-01T00:00:00Z")));
            dao.insertLocalFirstOperation(localFirstRow("op-ack", "actor-A", "acknowledged"));
            assertFalse(dao.hasQueuedOperations());
            assertTrue(dao.saveWorkspaceWithoutSwitchingPendingEdits(
                new AuthorizedWorkspaceEntity(1, "actor-B", new byte[]{2}, "2026-12-01T00:00:00Z")));

            dao.insertLocalFirstOperation(localFirstRow("op-pending", "actor-B", "pending"));
            assertTrue(dao.hasQueuedOperations());
            assertFalse(dao.saveWorkspaceWithoutSwitchingPendingEdits(
                new AuthorizedWorkspaceEntity(1, "actor-C", new byte[]{3}, "2026-12-01T00:00:00Z")));
            assertFalse(dao.saveTokenCipherForActor(new byte[]{9}, "actor-C"));
            assertEquals("actor-B", dao.getAuthorizedWorkspace().actorHash);
        } finally {
            database.close();
            context.deleteDatabase(name);
        }
    }

    @Test
    public void legacyPlaintextWorkspacePreferenceIsPurgedIdempotently() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences preferences =
            context.getSharedPreferences("native_session", Context.MODE_PRIVATE);
        preferences.edit()
            .putString("workspace_json", "{\"legacy\":\"plaintext\"}")
            .putString("unrelated_key", "keep-me")
            .commit();
        try {
            NativeSessionStore.removeLegacyPlaintextWorkspace(context);
            assertNull(preferences.getString("workspace_json", null));
            assertEquals("keep-me", preferences.getString("unrelated_key", null));
            // Idempotent: a second purge on a clean install is a no-op.
            NativeSessionStore.removeLegacyPlaintextWorkspace(context);
            assertNull(preferences.getString("workspace_json", null));
            assertEquals("keep-me", preferences.getString("unrelated_key", null));
        } finally {
            preferences.edit().remove("workspace_json").remove("unrelated_key").commit();
        }
    }

    private static LocalFirstOperationEntity localFirstRow(String operationId, String actorId,
                                                           String status) {
        return new LocalFirstOperationEntity(operationId, "school-1", actorId, "marks",
            "mark-" + operationId, "upsert", new byte[]{8, 9}, null, null, status, 0,
            null, null, "2026-12-01T00:00:00Z", "2026-12-01T00:00:00Z", null);
    }
}
