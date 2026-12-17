package com.mukuyujuniorschool.portal;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public final class LocalFirstSyncChangeTest {
    @Test
    public void attendanceOperationUsesExistingServerChangeShape() throws Exception {
        JSONObject row = new JSONObject()
            .put("learnerId", "learner-1")
            .put("attendanceDate", "2026-12-12")
            .put("yearId", "year-1")
            .put("termId", "term-1")
            .put("gradeId", "grade-1")
            .put("streamId", "stream-1")
            .put("status", "present");
        LocalFirstOperationEntity operation = new LocalFirstOperationEntity(
            "operation-1", "school-1", "actor-1", "dailyAttendance", "learner-1", "update",
            new byte[]{1}, null, null, "pending", 0, null, null,
            "2026-12-12T06:00:00Z", "2026-12-12T06:00:00Z", null);
        JSONObject change = LocalFirstSyncChange.toServerChange(operation,
            new JSONObject().put("data", row).toString());
        assertEquals("dailyAttendance", change.getString("entity"));
        assertEquals("[\"learner-1\",\"2026-12-12\"]", change.getString("key"));
        assertEquals("present", change.getJSONObject("data").getString("status"));
        if (change.has("operationId")) fail("The current server contract must not receive an unapproved operationId field.");
    }

    @Test
    public void unsupportedEntityFailsClosed() throws Exception {
        JSONObject row = new JSONObject().put("id", "x");
        LocalFirstOperationEntity operation = new LocalFirstOperationEntity(
            "operation-2", "school-1", "actor-1", "timetable", "x", "update",
            new byte[]{1}, null, null, "pending", 0, null, null,
            "2026-12-12T06:00:00Z", "2026-12-12T06:00:00Z", null);
        try {
            LocalFirstSyncChange.toServerChange(operation, row.toString());
            fail("Unsupported entities must not be sent to the existing sync endpoint.");
        } catch (Exception expected) {
            // The operation remains durable and is blocked by the store boundary.
        }
    }
}
