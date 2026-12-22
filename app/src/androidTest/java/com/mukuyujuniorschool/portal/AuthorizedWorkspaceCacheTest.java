package com.mukuyujuniorschool.portal;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
        String enrollmentToken = "enrollment-token-test";
        try {
            store.saveAuthorizedWorkspace("staff-129", firstJson);
            store.saveSnapshot(pairedSnapshot, "2026-12-01T00:00:00Z", store.getCurrentAuthorizedActorHash());
            store.saveToken(enrollmentToken);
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
            assertEquals(enrollmentToken, reopened.getToken());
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
    public void unboundLegacyTokenIsNeverAdoptedAndAccountlessSnapshotRestoreIsRejected() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        OfflineCacheStore store = new OfflineCacheStore(context);
        store.forgetAll();
        try {
            String legacyToken = "legacy-enrollment-token";
            try {
                store.saveSnapshot("{\"legacy\":true}", "2026-12-01T00:00:00Z", null);
                fail("A snapshot must not be restored without a verified account workspace.");
            } catch (java.security.GeneralSecurityException expected) {
                // Unassigned backups cannot be installed as this phone's active account snapshot.
            }
            store.saveToken(legacyToken);

            store.saveAuthorizedWorkspace("staff-130", payload("staff-130").toString());

            assertNull(store.getSnapshot());
            assertNull(store.getSnapshotForActor("staff-130"));
            assertNull(store.getSavedAtForActor("staff-130"));
            assertNull(store.getToken());
            assertNull(store.getTokenForActor("staff-130"));
        } finally {
            store.forgetAll();
        }
    }

    @Test
    public void restoredSnapshotMustMatchTheCurrentlyVerifiedSchoolAccount() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        OfflineCacheStore store = new OfflineCacheStore(context);
        store.forgetAll();
        try {
            store.saveAuthorizedWorkspace("staff-129", payload("staff-129").toString());
            String actorHash = store.getCurrentAuthorizedActorHash();
            assertNotNull(actorHash);
            store.saveSnapshot("{\"current\":true}", "2026-12-01T00:00:00Z", actorHash);
            String otherActorHash = "0000000000000000000000000000000000000000000000000000000000000000";
            if (otherActorHash.equals(actorHash)) otherActorHash = "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff";

            try {
                store.saveRestoredSnapshot("{\"foreign\":true}", "2026-12-02T00:00:00Z", otherActorHash);
                fail("A backup for another account must not replace this account's snapshot.");
            } catch (java.security.GeneralSecurityException expected) {
                // The comparison and write gate preserve the current paired snapshot.
            }
            assertEquals("{\"current\":true}", store.getSnapshotForActor("staff-129"));

            store.saveRestoredSnapshot("{\"restored\":true}", "2026-12-03T00:00:00Z", actorHash);
            assertEquals("{\"restored\":true}", store.getSnapshotForActor("staff-129"));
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
            String feedbackSavedAt = new JSONObject(store.getAuthorizedModule(
                "staff-129", "parent_feedback", 7L * 24L * 60L * 60L * 1000L)).getString("savedAt");
            String workspaceSavedAtBeforeResave = store.getAuthorizedWorkspaceSavedAt();
            assertNotNull(workspaceSavedAtBeforeResave);

            // A newer same-actor login/workspace handoff must not erase the
            // separate service GET caches, and must keep each module entry's
            // original savedAt so age limits still apply from first caching.
            // The workspace row timestamp itself advances to the re-save.
            store.saveAuthorizedWorkspace("staff-129", payload("staff-129").toString());
            String workspaceSavedAtAfterResave = store.getAuthorizedWorkspaceSavedAt();
            assertNotNull(workspaceSavedAtAfterResave);
            assertTrue(workspaceSavedAtAfterResave.compareTo(workspaceSavedAtBeforeResave) >= 0);

            OfflineCacheStore reopened = new OfflineCacheStore(context);
            JSONObject cached = new JSONObject(reopened.getAuthorizedModule("staff-129", "parent_feedback", 7L * 24L * 60L * 60L * 1000L));
            assertEquals("Test Learner", cached.getJSONArray("data").getJSONObject(0).getString("learnerName"));
            assertEquals(feedbackSavedAt, cached.getString("savedAt"));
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

            // A different actor must not inherit the previous actor's module
            // caches when their workspace replaces it.
            reopened.saveAuthorizedWorkspace("staff-130", payload("staff-130").toString());
            for (String key : moduleKeys) {
                assertEquals("Different actor must not inherit module cache " + key, null,
                    reopened.getAuthorizedModule("staff-130", key, 7L * 24L * 60L * 60L * 1000L));
                assertEquals(null,
                    reopened.getAuthorizedModule("staff-129", key, 7L * 24L * 60L * 60L * 1000L));
            }
        } finally {
            store.forgetAll();
        }
    }

    @Test
    public void concurrentAuthorizationWritesDoNotRaceKeystoreInitialization() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        OfflineCacheStore seed = new OfflineCacheStore(context);
        seed.forgetAll();
        String workspace = payload("staff-concurrent").toString();
        seed.saveAuthorizedWorkspace("staff-concurrent", workspace);
        ExecutorService executor = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            for (int index = 0; index < 4; index++) {
                executor.submit(() -> {
                    try {
                        start.await(10, TimeUnit.SECONDS);
                        OfflineCacheStore store = new OfflineCacheStore(context);
                        store.saveAuthorizedWorkspace("staff-concurrent", workspace);
                        store.saveTokenForActor("token-concurrent-abcdefghijklmnopqrstuvwxyz-123456", "staff-concurrent");
                    } catch (Throwable error) {
                        failure.compareAndSet(null, error);
                    }
                });
            }
            start.countDown();
            executor.shutdown();
            assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS));
            if (failure.get() != null) throw new AssertionError("Concurrent encrypted authorization write failed", failure.get());
            OfflineCacheStore reopened = new OfflineCacheStore(context);
            assertNotNull(reopened.getAuthorizedWorkspace());
            assertEquals("token-concurrent-abcdefghijklmnopqrstuvwxyz-123456", reopened.getTokenForActor("staff-concurrent"));
        } finally {
            executor.shutdownNow();
            seed.forgetAll();
        }
    }


    @Test
    public void oversizedEnvelopeBeyondCursorWindowStaysReadableAndResavable() throws Exception {
        // Regression: super_admin envelope + module caches exceeded the
        // ~2 MB Android CursorWindow; plain SELECT * threw
        // SQLiteBlobTooBigException on every read, including the read
        // before re-saving, so authorization save failed forever with
        // "could not save the authorization" and pending edits stranded.
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        OfflineCacheStore store = new OfflineCacheStore(context);
        store.forgetAll();
        try {
            store.saveAuthorizedWorkspace("staff-big", payload("staff-big").toString());
            StringBuilder big = new StringBuilder("{\"blob\":\"");
            for (int i = 0; i < 3 * 1024 * 1024; i++) big.append('x');
            big.append("\"}");
            store.saveAuthorizedModule("staff-big", "parent_feedback", big.toString(),
                OfflineCacheStore.currentAuthorizedWorkspaceGeneration());
            OfflineCacheStore reopened = new OfflineCacheStore(context);
            // Stage-labelled so a failure localizes to one read/write path
            // (workspace vs module vs token vs re-save) in the CI log.
            try {
                assertNotNull("stage: oversized workspace read", reopened.getAuthorizedWorkspace());
            } catch (Throwable failure) {
                throw new AssertionError("stage: oversized workspace read/decrypt", failure);
            }
            try {
                assertNotNull("stage: oversized module read", reopened.getAuthorizedModule(
                    "staff-big", "parent_feedback", 7L * 24L * 60L * 60L * 1000L));
            } catch (Throwable failure) {
                throw new AssertionError("stage: oversized module read/decrypt", failure);
            }
            // The exact failing operations from the device toast:
            try {
                reopened.saveAuthorizedWorkspace("staff-big", payload("staff-big").toString());
            } catch (Throwable failure) {
                throw new AssertionError("stage: workspace re-save over oversized row", failure);
            }
            try {
                reopened.saveTokenForActor("token-oversized-envelope-abcdefghijklmnopqrstuvwxyz-12", "staff-big");
                assertEquals("stage: token read", "token-oversized-envelope-abcdefghijklmnopqrstuvwxyz-12",
                    reopened.getTokenForActor("staff-big"));
            } catch (Throwable failure) {
                throw new AssertionError("stage: token save/read", failure);
            }
            try {
                assertNotNull("stage: final workspace read",
                    new OfflineCacheStore(context).getAuthorizedWorkspace());
            } catch (Throwable failure) {
                throw new AssertionError("stage: final workspace read/decrypt", failure);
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
