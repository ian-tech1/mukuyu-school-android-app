package com.mukuyujuniorschool.portal;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Converts supported generic outbox rows to the existing /api/offline-sync changes contract. */
public final class LocalFirstSyncChange {
    private static final Set<String> SUPPORTED = new HashSet<>(Arrays.asList(
        "marks", "dailyAttendance", "learnerTermNotes"));
    private static final Pattern HASH = Pattern.compile("[a-f0-9]{64}");

    private LocalFirstSyncChange() { }

    public static boolean isSupported(String entity) {
        return SUPPORTED.contains(entity);
    }

    /**
     * The server currently accepts only entity/key/baseHash/data changes. The
     * local operation id remains in Room and is never sent as an unapproved field.
     */
    public static JSONObject toServerChange(LocalFirstOperationEntity operation, String rawPayload)
            throws JSONException {
        if (operation == null || !isSupported(operation.entityType)) {
            throw new JSONException("This local-first entity has no Android sync transport.");
        }
        if (!("update".equals(operation.kind) || "upsert".equals(operation.kind))) {
            throw new JSONException("This local-first operation kind has no Android sync transport.");
        }
        if (operation.baseHash != null && !HASH.matcher(operation.baseHash).matches()) {
            throw new JSONException("The local-first base hash is invalid.");
        }
        JSONObject envelope = new JSONObject(rawPayload);
        JSONObject data = envelope.optJSONObject("data");
        if (data == null) data = envelope;
        OfflineSnapshotValidator.validateRowForEntity(operation.entityType, data);
        String key = recordKey(operation.entityType, data);
        JSONObject change = new JSONObject()
            .put("entity", operation.entityType)
            .put("key", key)
            .put("baseHash", operation.baseHash == null ? JSONObject.NULL : operation.baseHash)
            .put("data", new JSONObject(data.toString()));
        if (envelope.optBoolean("deleted", false)) {
            throw new JSONException("Offline deletion is not enabled for this local-first entity.");
        }
        return change;
    }

    public static String recordKey(String entity, JSONObject row) throws JSONException {
        JSONArray key = new JSONArray();
        if ("marks".equals(entity)) {
            putString(key, row, "learnerId"); putString(key, row, "subjectId");
            putString(key, row, "examId"); putString(key, row, "yearId"); putString(key, row, "termId");
        } else if ("dailyAttendance".equals(entity)) {
            putString(key, row, "learnerId"); putString(key, row, "attendanceDate");
        } else if ("learnerTermNotes".equals(entity)) {
            putString(key, row, "learnerId"); putString(key, row, "yearId"); putString(key, row, "termId");
        } else {
            throw new JSONException("Unsupported local-first entity.");
        }
        return key.toString();
    }

    private static void putString(JSONArray key, JSONObject row, String field) throws JSONException {
        String value = row.optString(field, "");
        if (value.isEmpty()) throw new JSONException("The local-first row is missing " + field + ".");
        key.put(value);
    }
}
