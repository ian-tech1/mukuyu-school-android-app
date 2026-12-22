package com.mukuyujuniorschool.portal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/** Legacy workspace open window: role + savedAt age (30/14 days). */
public final class AuthorizedWorkspaceAgeTest {
    private static final long DAY = 24L * 60L * 60L * 1000L;
    private static final long NOW = 1_796_990_400_000L;

    private String payload(String role) throws Exception {
        JSONObject me = new JSONObject().put("id", "actor-1")
                .put("active", true).put("role", role)
                .put("mustChangePassword", false);
        JSONObject workspace = new JSONObject().put("me", me)
                .put("roleAccess", new JSONObject())
                .put("profile", new JSONObject());
        String[] arrays = {"grades", "streams", "subjects", "exams",
                "bands", "years", "terms", "termAssessments",
                "markControls", "calendars", "learners", "placements",
                "marks", "assignments", "subjectTeacherSlots",
                "termNotes", "subjectRemarks", "timetablePeriods",
                "timetableEntries", "timetableRooms",
                "timetableAvailability", "timetableRequirements",
                "subjectConstraints", "teacherContracts",
                "classConstraints", "lessonRelations",
                "timetableVersions", "timetableStates", "staff",
                "childIds"};
        for (String field : arrays) workspace.put(field, new JSONArray());
        workspace.put("timetableAdminsCanEdit", false)
                .put("timetableStaffAssignmentsEnabled", false);
        JSONObject snapshot = new JSONObject();
        for (String group : new String[] {"grades", "streams",
                "subjects", "exams", "academicYears", "terms",
                "termDates", "gradingBands", "learners", "marks",
                "dailyAttendance", "learnerTermNotes"}) {
            snapshot.put(group, new JSONArray());
        }
        return new JSONObject().put("actorId", "actor-1")
                .put("workspace", workspace)
                .put("offlineSnapshot", snapshot).toString();
    }

    private String iso(long millis) {
        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat(
                "yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US);
        format.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return format.format(new java.util.Date(millis));
    }

    @Test
    public void staffWindowIs30DaysParentStudent14() throws Exception {
        assertEquals(30L * DAY,
                AuthorizedWorkspaceValidator.maxAgeMillisForRole("teacher"));
        assertEquals(14L * DAY,
                AuthorizedWorkspaceValidator.maxAgeMillisForRole("parent"));
        AuthorizedWorkspaceValidator.validateForOfflineOpen("actor-1",
                payload("teacher"), iso(NOW - 29L * DAY), NOW);
        AuthorizedWorkspaceValidator.validateForOfflineOpen("actor-1",
                payload("parent"), iso(NOW - 13L * DAY), NOW);
        assertRejected(payload("teacher"), iso(NOW - 31L * DAY));
        assertRejected(payload("student"), iso(NOW - 15L * DAY));
        // A clock set ahead when the snapshot was saved must not extend
        // its effective authorization window after the clock is restored.
        assertRejected(payload("teacher"), iso(NOW + DAY));
        assertRejected(payload("teacher"), null);
        assertRejected(payload("teacher"), "not-a-date");
    }

    @Test
    public void unsupportedRoleRejected() throws Exception {
        try {
            AuthorizedWorkspaceValidator.validate("actor-1",
                    payload("superuser"));
            fail("unsupported role must be rejected");
        } catch (org.json.JSONException expected) {
            // Expected.
        }
    }

    private void assertRejected(String raw, String savedAt) {
        try {
            AuthorizedWorkspaceValidator.validateForOfflineOpen(
                    "actor-1", raw, savedAt, NOW);
            fail("stale legacy workspace must be rejected");
        } catch (org.json.JSONException expected) {
            // Expected.
        }
    }
}
