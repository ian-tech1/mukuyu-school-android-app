package com.mukuyujuniorschool.portal;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Validates the version-1 approved sync snapshot contract before replacing the encrypted cache. */
public final class OfflineSnapshotValidator {
    private static final int MAX_ROWS_PER_GROUP = 50_000;
    private static final int MAX_TOTAL_ROWS = 100_000;
    private static final int MAX_TEXT = 1_200;
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z0-9_.:-]{1,120}");
    private static final Pattern PUBLIC_CODE = Pattern.compile("[A-Za-z0-9_-]{6,32}");
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Map<String, Set<String>> FIELDS = new LinkedHashMap<>();
    private static final Set<String> NUMERIC_FIELDS = new HashSet<>(Arrays.asList(
        "level", "sort", "roll", "score", "minScore", "points", "daysPresent", "daysExpected"
    ));

    static {
        FIELDS.put("grades", set("id", "name", "level", "reportTitle"));
        FIELDS.put("streams", set("id", "gradeId", "name", "classTeacherLabel", "sort"));
        FIELDS.put("subjects", set("id", "name", "shortName", "sort"));
        FIELDS.put("exams", set("id", "name", "code", "sort"));
        FIELDS.put("academicYears", set("id", "name", "sort"));
        FIELDS.put("terms", set("id", "name", "sort"));
        FIELDS.put("termDates", set("yearId", "termId", "closingDate", "openingDate", "reportTitle", "requirements"));
        FIELDS.put("gradingBands", set("minScore", "code", "points", "subjectRemark", "headRemark", "classRemark"));
        FIELDS.put("learners", set("id", "roll", "fullName", "gender", "gradeId", "streamId", "status", "publicCode", "admissionNumber", "cohortYear"));
        FIELDS.put("marks", set("learnerId", "subjectId", "examId", "score", "yearId", "termId", "gradeId", "streamId", "status"));
        FIELDS.put("dailyAttendance", set("learnerId", "attendanceDate", "yearId", "termId", "gradeId", "streamId", "status"));
        FIELDS.put("learnerTermNotes", set("learnerId", "yearId", "termId", "daysPresent", "daysExpected", "conduct", "comment"));
    }

    private OfflineSnapshotValidator() { }

    private static Set<String> set(String... fields) {
        return new HashSet<>(Arrays.asList(fields));
    }

    /** Throws on missing/unapproved groups, malformed rows, or excessive payload counts. */
    public static void validate(JSONObject snapshot) throws JSONException {
        if (snapshot == null) throw new JSONException("Snapshot is missing.");
        Set<String> actualGroups = new HashSet<>();
        Iterator<String> groupKeys = snapshot.keys();
        while (groupKeys.hasNext()) actualGroups.add(groupKeys.next());
        if (!actualGroups.equals(FIELDS.keySet())) throw new JSONException("Snapshot groups do not match the approved offline contract.");

        int total = 0;
        for (Map.Entry<String, Set<String>> group : FIELDS.entrySet()) {
            JSONArray rows = snapshot.optJSONArray(group.getKey());
            if (rows == null || rows.length() > MAX_ROWS_PER_GROUP) {
                throw new JSONException("Invalid or excessive rows in " + group.getKey() + ".");
            }
            total += rows.length();
            if (total > MAX_TOTAL_ROWS) throw new JSONException("The offline snapshot exceeds the total row safety limit.");
            for (int i = 0; i < rows.length(); i++) validateRow(group.getKey(), group.getValue(), rows.optJSONObject(i));
        }
    }

    public static void validateRowForEntity(String group, JSONObject row) throws JSONException {
        Set<String> expected = FIELDS.get(group);
        if (expected == null) throw new JSONException("Unsupported offline entity: " + group);
        validateRow(group, expected, row);
    }

    private static void validateRow(String group, Set<String> expected, JSONObject row) throws JSONException {
        if (row == null) throw new JSONException("A " + group + " row is not an object.");
        Set<String> keys = new HashSet<>();
        Iterator<String> iterator = row.keys();
        while (iterator.hasNext()) keys.add(iterator.next());
        if (!keys.equals(expected)) throw new JSONException("A " + group + " row has missing or unapproved fields.");

        for (String field : expected) {
            Object value = row.get(field);
            boolean nullable = (group.equals("learners") && field.equals("admissionNumber"))
                || (group.equals("learnerTermNotes") && (field.equals("daysPresent") || field.equals("daysExpected")));
            if (value == JSONObject.NULL) {
                if (!nullable) throw new JSONException("Invalid null value for " + group + "." + field + ".");
                continue;
            }
            if (NUMERIC_FIELDS.contains(field)) {
                if (!(value instanceof Number)) throw new JSONException("Invalid numeric value for " + group + "." + field + ".");
                double numeric = ((Number) value).doubleValue();
                if (!Double.isFinite(numeric) || numeric != Math.rint(numeric) || Math.abs(numeric) > 2_000_000_000d) {
                    throw new JSONException("Invalid integer value for " + group + "." + field + ".");
                }
                validateNumericRange(group, field, numeric);
            } else {
                if (!(value instanceof String)) throw new JSONException("Invalid text value for " + group + "." + field + ".");
                String text = (String) value;
                int max = textLimit(group, field);
                if (text.length() > max || text.indexOf('\0') >= 0) throw new JSONException("Text value is too long or invalid in " + group + "." + field + ".");
                validateTextValue(group, field, text);
            }
        }
    }

    private static int textLimit(String group, String field) {
        if (field.endsWith("Id") || field.equals("id") || field.equals("code") || field.equals("cohortYear")) return 120;
        if (group.equals("grades") && (field.equals("name") || field.equals("reportTitle"))) return field.equals("name") ? 100 : 200;
        if (group.equals("streams")) return field.equals("name") ? 100 : field.equals("classTeacherLabel") ? 160 : MAX_TEXT;
        if (group.equals("subjects")) return field.equals("name") ? 120 : field.equals("shortName") ? 40 : MAX_TEXT;
        if (group.equals("exams")) return field.equals("name") ? 100 : MAX_TEXT;
        if (group.equals("academicYears")) return field.equals("name") ? 40 : MAX_TEXT;
        if (group.equals("terms")) return field.equals("name") ? 60 : MAX_TEXT;
        if (group.equals("termDates")) return field.equals("reportTitle") ? 200 : field.equals("requirements") ? 800 : 100;
        if (group.equals("gradingBands")) return field.equals("code") ? 20 : 300;
        if (group.equals("learners")) {
            if (field.equals("fullName")) return 160;
            if (field.equals("gender")) return 24;
            if (field.equals("publicCode")) return 32;
            if (field.equals("admissionNumber")) return 80;
        }
        if (group.equals("learnerTermNotes")) return field.equals("comment") ? 600 : 300;
        return MAX_TEXT;
    }

    private static void validateNumericRange(String group, String field, double value) throws JSONException {
        if (field.equals("level") && (value < 1 || value > 20)) throw new JSONException("Invalid grade level.");
        if (field.equals("roll") && (value < 1 || value > 1_000_000)) throw new JSONException("Invalid learner roll.");
        if (field.equals("score") && (value < 0 || value > 100)) throw new JSONException("Invalid mark score.");
        if (field.equals("minScore") && (value < 0 || value > 100)) throw new JSONException("Invalid grading-band score.");
        if (field.equals("points") && (value < 0 || value > 20)) throw new JSONException("Invalid grading-band points.");
        if ((field.equals("daysPresent") || field.equals("daysExpected")) && (value < 0 || value > 500)) throw new JSONException("Invalid term-note day count.");
    }

    private static void validateTextValue(String group, String field, String value) throws JSONException {
        if ((field.equals("id") || field.endsWith("Id") || field.equals("code") || field.equals("cohortYear"))
            && !IDENTIFIER.matcher(value).matches()) throw new JSONException("Invalid identifier in " + group + "." + field + ".");
        if (group.equals("learners") && field.equals("publicCode") && !PUBLIC_CODE.matcher(value).matches()) throw new JSONException("Invalid learner public code.");
        if (group.equals("dailyAttendance") && field.equals("attendanceDate") && !DATE.matcher(value).matches()) throw new JSONException("Invalid attendance date.");
        if (group.equals("learners") && field.equals("status") && !value.equals("active") && !value.equals("archived")) throw new JSONException("Invalid learner status.");
        if (group.equals("marks") && field.equals("status") && !set("recorded", "missing", "absent", "excused", "withheld", "approved").contains(value)) throw new JSONException("Invalid mark status.");
        if (group.equals("dailyAttendance") && field.equals("status") && !set("present", "absent", "late", "excused").contains(value)) throw new JSONException("Invalid attendance status.");
    }
}
