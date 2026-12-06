package com.mukuyujuniorschool.portal;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.fail;

public class OfflineSnapshotValidatorTest {
    private static JSONObject emptySnapshot() throws JSONException {
        return new JSONObject()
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
    }

    private static void expectInvalid(JSONObject snapshot) throws Exception {
        try {
            OfflineSnapshotValidator.validate(snapshot);
            fail("Expected the invalid snapshot to be rejected.");
        } catch (JSONException expected) {
            // Expected: invalid data must be rejected before saveSnapshot is called.
        }
    }

    @Test
    public void acceptsCompleteEmptySnapshot() throws Exception {
        OfflineSnapshotValidator.validate(emptySnapshot());
    }

    @Test
    public void rejectsMissingOrUnapprovedGroups() throws Exception {
        JSONObject missing = emptySnapshot();
        missing.remove("terms");
        expectInvalid(missing);

        JSONObject extra = emptySnapshot().put("users", new JSONArray());
        expectInvalid(extra);
    }

    @Test
    public void rejectsExtraFieldsAndInvalidValues() throws Exception {
        JSONObject extraFieldRow = new JSONObject()
            .put("id", "grade-1").put("name", "Grade 1").put("level", 1)
            .put("reportTitle", "Term report").put("privateField", "not allowed");
        expectInvalid(emptySnapshot().put("grades", new JSONArray().put(extraFieldRow)));

        JSONObject fractionalLevel = new JSONObject()
            .put("id", "grade-1").put("name", "Grade 1").put("level", 1.5)
            .put("reportTitle", "Term report");
        expectInvalid(emptySnapshot().put("grades", new JSONArray().put(fractionalLevel)));
    }

    @Test
    public void rejectsExcessiveGroupAndInvalidAttendanceDate() throws Exception {
        JSONArray excessive = new JSONArray();
        for (int index = 0; index <= 50_000; index++) excessive.put(JSONObject.NULL);
        expectInvalid(emptySnapshot().put("grades", excessive));

        JSONObject attendance = new JSONObject()
            .put("learnerId", "learner-1").put("attendanceDate", "2026-2-3")
            .put("yearId", "year-1").put("termId", "term-1").put("gradeId", "grade-1")
            .put("streamId", "stream-1").put("status", "present");
        expectInvalid(emptySnapshot().put("dailyAttendance", new JSONArray().put(attendance)));
    }
}
