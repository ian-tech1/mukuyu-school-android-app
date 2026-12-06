package com.mukuyujuniorschool.portal;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(AndroidJUnit4.class)
public final class AuthorizedWorkspaceCacheTest {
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

    @Test
    public void validatorAcceptsAnActiveAccountAndRejectsAccountMismatchAndCredentials() throws Exception {
        String valid = payload("staff-129").toString();
        assertNotNull(AuthorizedWorkspaceValidator.validate("staff-129", valid));
        assertInvalid("staff-999", valid);

        JSONObject withCredential = payload("staff-129");
        withCredential.getJSONObject("workspace").getJSONObject("me").put("password", "should-never-be-cached");
        assertInvalid("staff-129", withCredential.toString());

        JSONObject inactive = payload("staff-129");
        inactive.getJSONObject("workspace").getJSONObject("me").put("active", false);
        assertInvalid("staff-129", inactive.toString());
    }

    @Test
    public void rejectedHandoffKeepsPreviousEncryptedWorkspaceAndPairedDataUntouched() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        OfflineCacheStore store = new OfflineCacheStore(context);
        store.forgetAll();
        JSONObject first = payload("staff-129");
        String firstJson = first.toString();
        String pairedSnapshot = "{\"paired\":true}";
        String pairingToken = "pairing-token-test";
        try {
            store.saveAuthorizedWorkspace("staff-129", firstJson);
            store.saveSnapshot(pairedSnapshot, "2026-12-01T00:00:00Z");
            store.saveToken(pairingToken);
            String saved = store.getAuthorizedWorkspace();
            assertNotNull(saved);

            JSONObject invalid = payload("staff-129");
            invalid.getJSONObject("workspace").getJSONObject("me").put("password_hash", "not-allowed");
            try {
                store.saveAuthorizedWorkspace("staff-129", invalid.toString());
                fail("Credential-bearing handoff should be rejected.");
            } catch (JSONException expected) {
                // Validation fails before Room replacement.
            }

            OfflineCacheStore reopened = new OfflineCacheStore(context);
            assertEquals(saved, reopened.getAuthorizedWorkspace());
            assertEquals(pairedSnapshot, reopened.getSnapshot());
            assertEquals(pairingToken, reopened.getToken());
            assertTrue(reopened.getAuthorizedWorkspaceSavedAt() != null);
        } finally {
            store.forgetAll();
        }
    }

    @Test
    public void handoffCapturedBeforeClearCannotResurrectAuthorizedWorkspace() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        OfflineCacheStore store = new OfflineCacheStore(context);
        store.forgetAll();
        long handoffGeneration = OfflineCacheStore.currentAuthorizedWorkspaceGeneration();
        try {
            store.forgetAll();
            try {
                store.saveAuthorizedWorkspace("staff-129", payload("staff-129").toString(), handoffGeneration);
                fail("A pre-clear handoff must not restore deleted data.");
            } catch (java.security.GeneralSecurityException expected) {
                // The epoch check rejects queued callbacks from a page loaded before the clear.
            }
            assertEquals(null, store.getAuthorizedWorkspace());
        } finally {
            store.forgetAll();
        }
    }

    @Test
    public void independentlyLoadedModuleSnapshotsPersistEncryptedAndRemainActorBound() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        OfflineCacheStore store = new OfflineCacheStore(context);
        store.forgetAll();
        try {
            store.saveAuthorizedWorkspace("staff-129", payload("staff-129").toString());
            String workspaceSavedAt = store.getAuthorizedWorkspaceSavedAt();
            String[] moduleKeys = {"newsletters_inbox", "newsletters_sent", "communications_inbox",
                "communications_sent", "communications_options", "communications_drafts",
                "school_services_latest", "school_services_sensitive", "school_services_private",
                "school_services_drafts", "parent_feedback", "parent_feedback_status_queue",
                "parent_feedback_reply_drafts"};
            for (String key : moduleKeys) {
                String moduleData = "parent_feedback".equals(key)
                    ? "[{\"id\":\"fb-1\",\"learnerName\":\"Test Learner\",\"message\":\"Test only\"}]"
                    : "{\"testFixture\":true,\"module\":\"" + key + "\"}";
                store.saveAuthorizedModule("staff-129", key, moduleData,
                    OfflineCacheStore.currentAuthorizedWorkspaceGeneration());
            }
            // A newer login/workspace handoff must not erase separate service GET caches.
            store.saveAuthorizedWorkspace("staff-129", payload("staff-129").toString());

            OfflineCacheStore reopened = new OfflineCacheStore(context);
            JSONObject cached = new JSONObject(reopened.getAuthorizedModule("staff-129", "parent_feedback", 7L * 24L * 60L * 60L * 1000L));
            assertEquals("Test Learner", cached.getJSONArray("data").getJSONObject(0).getString("learnerName"));
            assertEquals(workspaceSavedAt, reopened.getAuthorizedWorkspaceSavedAt());
            assertEquals(null, reopened.getAuthorizedModule("staff-130", "parent_feedback", 7L * 24L * 60L * 60L * 1000L));
            assertEquals(null, reopened.getAuthorizedModule("staff-129", "unknown_module", 7L * 24L * 60L * 60L * 1000L));
            for (String key : moduleKeys) {
                assertNotNull("Expected durable module snapshot for " + key,
                    reopened.getAuthorizedModule("staff-129", key, 7L * 24L * 60L * 60L * 1000L));
            }

            try {
                reopened.saveAuthorizedModule("staff-129", "unknown_module", "{}",
                    OfflineCacheStore.currentAuthorizedWorkspaceGeneration());
                fail("Unapproved module keys must not enter the local cache.");
            } catch (JSONException expected) {
                // The allowlist rejects unknown module names before writing.
            }
        } finally {
            store.forgetAll();
        }
    }

    private static void assertInvalid(String actorId, String raw) throws Exception {
        try {
            AuthorizedWorkspaceValidator.validate(actorId, raw);
            fail("Unsafe authorized workspace payload should be rejected.");
        } catch (JSONException expected) {
            // Expected fail-closed validation.
        }
    }
}
