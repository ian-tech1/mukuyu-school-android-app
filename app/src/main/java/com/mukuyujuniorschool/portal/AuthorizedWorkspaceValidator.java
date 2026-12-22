package com.mukuyujuniorschool.portal;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.regex.Pattern;

/** Validates the authenticated website Workspace envelope before it enters the encrypted Room cache. */
public final class AuthorizedWorkspaceValidator {
    public static final int MAX_BYTES = 20 * 1024 * 1024;
    private static final int MAX_TOTAL_ROWS = 250_000;
    private static final Pattern ACTOR_ID = Pattern.compile("[A-Za-z0-9_.:-]{1,120}");
    private static final Set<String> REQUIRED_ARRAYS = new HashSet<>(Arrays.asList(
        "grades", "streams", "subjects", "exams", "bands", "years", "terms", "termAssessments",
        "markControls", "calendars", "learners", "placements", "marks", "assignments",
        "subjectTeacherSlots", "termNotes", "subjectRemarks", "timetablePeriods", "timetableEntries",
        "timetableRooms", "timetableAvailability", "timetableRequirements", "subjectConstraints",
        "teacherContracts", "classConstraints", "lessonRelations", "timetableVersions", "timetableStates",
        "staff", "childIds"
    ));
    private static final Set<String> FORBIDDEN_KEYS = new HashSet<>(Arrays.asList(
        "password", "passwordhash", "password_hash", "sessiontoken", "authorization", "secret"
    ));

    private AuthorizedWorkspaceValidator() { }

    public static JSONObject validate(String actorId, String rawWorkspace) throws JSONException {
        if (actorId == null || !ACTOR_ID.matcher(actorId).matches()) {
            throw new JSONException("The authenticated account identifier is invalid.");
        }
        if (rawWorkspace == null || rawWorkspace.isEmpty()) throw new JSONException("The portal returned an empty workspace.");
        if (rawWorkspace.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new JSONException("The portal workspace exceeds the 20 MB local safety limit.");
        }
        JSONObject payload = new JSONObject(rawWorkspace);
        if (!actorId.equals(payload.optString("actorId", ""))) {
            throw new JSONException("The handoff account does not match the portal workspace.");
        }
        JSONObject workspace = payload.optJSONObject("workspace");
        JSONObject offlineSnapshot = payload.optJSONObject("offlineSnapshot");
        if (workspace == null || offlineSnapshot == null) {
            throw new JSONException("The portal workspace handoff is incomplete.");
        }
        JSONObject me = workspace.optJSONObject("me");
        if (me == null || !actorId.equals(me.optString("id")) || !me.optBoolean("active", false)) {
            throw new JSONException("The workspace is not an active session for this account.");
        }
        if (me.optBoolean("mustChangePassword", false)) {
            throw new JSONException("The account must complete its password change before offline data can be saved.");
        }
        if (me.optString("role", "").trim().isEmpty()) throw new JSONException("The authenticated account role is missing.");
        if (workspace.optJSONObject("roleAccess") == null || workspace.optJSONObject("profile") == null) {
            throw new JSONException("The portal workspace authorization envelope is incomplete.");
        }
        int total = 0;
        for (String key : REQUIRED_ARRAYS) {
            JSONArray rows = workspace.optJSONArray(key);
            if (rows == null) throw new JSONException("The portal workspace is missing its " + key + " collection.");
            total += rows.length();
            if (total > MAX_TOTAL_ROWS) throw new JSONException("The portal workspace exceeds the 250,000-row safety limit.");
        }
        if (!workspace.has("timetableAdminsCanEdit") || !workspace.has("timetableStaffAssignmentsEnabled")) {
            throw new JSONException("The portal workspace capability flags are missing.");
        }
        OfflineSnapshotValidator.validate(offlineSnapshot);
        rejectCredentialFields(payload, 0);
        return payload;
    }

    /** Credential-field check for one module-cache payload (ANR round 2:
     * saving a module must not re-validate the whole multi-MB envelope,
     * which was already validated when the workspace was saved). */
    public static void rejectCredentialFieldsIn(Object value) throws JSONException {
        rejectCredentialFields(value, 0);
    }

    private static void rejectCredentialFields(Object value, int depth) throws JSONException {
        if (depth > 32) throw new JSONException("The portal workspace nesting depth is unsafe.");
        if (value instanceof JSONObject) {
            JSONObject object = (JSONObject) value;
            Iterator<String> keys = object.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if (FORBIDDEN_KEYS.contains(key.toLowerCase(java.util.Locale.ROOT))) {
                    throw new JSONException("The portal workspace contains a credential-like field and was not cached.");
                }
                rejectCredentialFields(object.get(key), depth + 1);
            }
        } else if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int index = 0; index < array.length(); index++) rejectCredentialFields(array.get(index), depth + 1);
        }
    }
}
