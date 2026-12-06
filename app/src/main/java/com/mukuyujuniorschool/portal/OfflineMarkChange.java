package com.mukuyujuniorschool.portal;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/** Pure helpers for the exact, allowlisted mark record contract used by offline sync. */
public final class OfflineMarkChange {
    private static final String[] MARK_FIELDS = {
        "learnerId", "subjectId", "examId", "score", "yearId", "termId", "gradeId", "streamId", "status"
    };
    private static final String[] KEY_FIELDS = {"learnerId", "subjectId", "examId", "yearId", "termId"};

    private OfflineMarkChange() { }

    public static JSONObject buildRecordedMark(JSONObject snapshot, String learnerId, String subjectId,
                                               String examId, String yearId, String termId, int score)
        throws JSONException {
        if (score < 0 || score > 100) throw new JSONException("Enter a whole-number mark from 0 to 100.");
        JSONObject learner = findById(snapshot.optJSONArray("learners"), learnerId);
        if (learner == null || !"active".equals(learner.optString("status"))) {
            throw new JSONException("Choose an active learner from the saved school records.");
        }
        if (findById(snapshot.optJSONArray("subjects"), subjectId) == null
            || findById(snapshot.optJSONArray("exams"), examId) == null
            || findById(snapshot.optJSONArray("academicYears"), yearId) == null
            || findById(snapshot.optJSONArray("terms"), termId) == null) {
            throw new JSONException("Choose a subject, exam, year and term from the saved school records.");
        }
        String gradeId = learner.optString("gradeId", "");
        String streamId = learner.optString("streamId", "");
        if (gradeId.isEmpty() || streamId.isEmpty()) throw new JSONException("The selected learner has incomplete class details.");
        JSONObject row = new JSONObject();
        row.put("learnerId", learnerId);
        row.put("subjectId", subjectId);
        row.put("examId", examId);
        row.put("score", score);
        row.put("yearId", yearId);
        row.put("termId", termId);
        row.put("gradeId", gradeId);
        row.put("streamId", streamId);
        row.put("status", "recorded");
        return row;
    }

    public static void validateRow(JSONObject row) throws JSONException {
        if (row == null || row.length() != MARK_FIELDS.length) throw new JSONException("The mark record is incomplete.");
        for (String field : MARK_FIELDS) if (!row.has(field)) throw new JSONException("The mark record is missing " + field + ".");
        for (String field : new String[]{"learnerId", "subjectId", "examId", "yearId", "termId", "gradeId", "streamId"}) {
            String value = row.optString(field, "");
            if (!value.matches("[A-Za-z0-9_.:-]{1,120}")) throw new JSONException("The mark contains an invalid " + field + ".");
        }
        Object score = row.get("score");
        if (!(score instanceof Number) || ((Number) score).doubleValue() != Math.rint(((Number) score).doubleValue())
            || ((Number) score).intValue() < 0 || ((Number) score).intValue() > 100) {
            throw new JSONException("Enter a whole-number mark from 0 to 100.");
        }
        if (!"recorded".equals(row.optString("status"))) throw new JSONException("Only recorded marks can be edited offline.");
    }

    public static String recordKey(JSONObject row) throws JSONException {
        JSONArray key = new JSONArray();
        for (String field : KEY_FIELDS) {
            Object value = row.get(field);
            if (!(value instanceof String)) throw new JSONException("The mark key is invalid.");
            key.put(value);
        }
        return key.toString();
    }

    /** Matches the backend SHA-256 hash: compact JSON with recursively sorted object keys. */
    public static String rowHash(JSONObject row) throws JSONException {
        String canonical = canonicalJson(row);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte value : digest) hex.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
            return hex.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new JSONException("Secure mark hashing is unavailable.");
        }
    }

    public static JSONObject findByKey(JSONArray rows, String key) throws JSONException {
        for (int index = 0; rows != null && index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row != null && recordKey(row).equals(key)) return row;
        }
        return null;
    }

    public static void upsertSnapshot(JSONObject snapshot, JSONObject mark) throws JSONException {
        JSONArray rows = snapshot.optJSONArray("marks");
        if (rows == null) throw new JSONException("The saved marks table is unavailable.");
        String key = recordKey(mark);
        JSONArray replacement = new JSONArray();
        boolean inserted = false;
        for (int index = 0; index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) continue;
            if (recordKey(row).equals(key)) {
                if (!inserted) replacement.put(new JSONObject(mark.toString()));
                inserted = true;
            } else {
                replacement.put(row);
            }
        }
        if (!inserted) replacement.put(new JSONObject(mark.toString()));
        snapshot.put("marks", replacement);
    }

    public static void removeSnapshotMark(JSONObject snapshot, String key) throws JSONException {
        JSONArray rows = snapshot.optJSONArray("marks");
        if (rows == null) return;
        JSONArray replacement = new JSONArray();
        for (int index = 0; index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row != null && !recordKey(row).equals(key)) replacement.put(row);
        }
        snapshot.put("marks", replacement);
    }

    private static JSONObject findById(JSONArray rows, String id) {
        for (int index = 0; rows != null && index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row != null && id.equals(row.optString("id"))) return row;
        }
        return null;
    }

    private static String canonicalJson(Object value) throws JSONException {
        if (value == JSONObject.NULL) return "null";
        if (value instanceof JSONObject) {
            JSONObject object = (JSONObject) value;
            List<String> keys = new ArrayList<>();
            Iterator<String> iterator = object.keys();
            while (iterator.hasNext()) keys.add(iterator.next());
            Collections.sort(keys);
            StringBuilder result = new StringBuilder("{");
            for (int index = 0; index < keys.size(); index++) {
                if (index > 0) result.append(',');
                String key = keys.get(index);
                result.append(JSONObject.quote(key)).append(':').append(canonicalJson(object.get(key)));
            }
            return result.append('}').toString();
        }
        if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            StringBuilder result = new StringBuilder("[");
            for (int index = 0; index < array.length(); index++) {
                if (index > 0) result.append(',');
                result.append(canonicalJson(array.get(index)));
            }
            return result.append(']').toString();
        }
        if (value instanceof String) return JSONObject.quote((String) value);
        if (value instanceof Number) {
            double numeric = ((Number) value).doubleValue();
            if (!Double.isFinite(numeric)) throw new JSONException("The mark contains a non-finite number.");
            if (numeric == Math.rint(numeric)) return Long.toString(((Number) value).longValue());
            return JSONObject.numberToString((Number) value);
        }
        if (value instanceof Boolean) return value.toString();
        throw new JSONException("The mark contains an unsupported value.");
    }
}
