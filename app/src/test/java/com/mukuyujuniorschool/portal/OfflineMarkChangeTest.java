package com.mukuyujuniorschool.portal;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class OfflineMarkChangeTest {
    private JSONObject snapshot(String learnerStatus) throws JSONException {
        JSONObject snapshot = new JSONObject();
        snapshot.put("learners", new JSONArray().put(new JSONObject()
            .put("id", "learner_1").put("fullName", "Amina Learner").put("status", learnerStatus)
            .put("gradeId", "grade_1").put("streamId", "stream_1")));
        snapshot.put("subjects", new JSONArray().put(new JSONObject().put("id", "math").put("name", "Mathematics")));
        snapshot.put("exams", new JSONArray().put(new JSONObject().put("id", "exam_1").put("name", "Term test")));
        snapshot.put("academicYears", new JSONArray().put(new JSONObject().put("id", "2026").put("name", "2026")));
        snapshot.put("terms", new JSONArray().put(new JSONObject().put("id", "term_1").put("name", "Term 1")));
        snapshot.put("marks", new JSONArray());
        return snapshot;
    }

    @Test
    public void recordedMarkUsesSnapshotClassAndValidatesRange() throws Exception {
        JSONObject mark = OfflineMarkChange.buildRecordedMark(snapshot("active"), "learner_1", "math", "exam_1", "2026", "term_1", 0);
        assertEquals("grade_1", mark.getString("gradeId"));
        assertEquals("stream_1", mark.getString("streamId"));
        assertEquals(0, mark.getInt("score"));
        assertEquals("recorded", mark.getString("status"));
        assertThrows(JSONException.class, () -> OfflineMarkChange.buildRecordedMark(snapshot("active"), "learner_1", "math", "exam_1", "2026", "term_1", 101));
        assertThrows(JSONException.class, () -> OfflineMarkChange.buildRecordedMark(snapshot("archived"), "learner_1", "math", "exam_1", "2026", "term_1", 50));
    }

    @Test
    public void markKeysAndCanonicalHashesMatchBackendContract() throws Exception {
        JSONObject first = new JSONObject()
            .put("yearId", "2026").put("termId", "term_1").put("subjectId", "math")
            .put("score", 87).put("learnerId", "learner_1").put("examId", "exam_1")
            .put("status", "recorded").put("streamId", "stream_1").put("gradeId", "grade_1");
        JSONObject reordered = new JSONObject()
            .put("gradeId", "grade_1").put("examId", "exam_1").put("learnerId", "learner_1")
            .put("score", 87).put("status", "recorded").put("streamId", "stream_1")
            .put("subjectId", "math").put("termId", "term_1").put("yearId", "2026");
        assertEquals("[\"learner_1\",\"math\",\"exam_1\",\"2026\",\"term_1\"]", OfflineMarkChange.recordKey(first));
        assertEquals("be5cb0063b744447e70566c3a168948590cd233c062065cd090a8a83eb02b876", OfflineMarkChange.rowHash(first));
        assertEquals(OfflineMarkChange.rowHash(first), OfflineMarkChange.rowHash(reordered));
        assertNotEquals(OfflineMarkChange.rowHash(first), OfflineMarkChange.rowHash(new JSONObject(first.toString()).put("score", 88)));
    }

    @Test
    public void snapshotUpsertReplacesTheMatchingMarkOnly() throws Exception {
        JSONObject snapshot = snapshot("active");
        JSONObject existing = OfflineMarkChange.buildRecordedMark(snapshot, "learner_1", "math", "exam_1", "2026", "term_1", 25);
        snapshot.getJSONArray("marks").put(existing);
        JSONObject replacement = OfflineMarkChange.buildRecordedMark(snapshot, "learner_1", "math", "exam_1", "2026", "term_1", 75);
        OfflineMarkChange.upsertSnapshot(snapshot, replacement);
        JSONArray marks = snapshot.getJSONArray("marks");
        assertEquals(1, marks.length());
        assertEquals(75, marks.getJSONObject(0).getInt("score"));
        assertTrue(OfflineMarkChange.recordKey(marks.getJSONObject(0)).equals(OfflineMarkChange.recordKey(replacement)));
    }
}
