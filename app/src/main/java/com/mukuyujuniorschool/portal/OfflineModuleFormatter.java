package com.mukuyujuniorschool.portal;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Formats already-authorized module snapshots without exposing private partition fields. */
public final class OfflineModuleFormatter {
    private static final int MAX_ROWS = 50;
    private static final int MAX_TEXT = 280;

    private OfflineModuleFormatter() { }

    public static List<String> messages(String raw, String label) {
        List<String> lines = new ArrayList<>();
        JSONObject envelope = parseEnvelope(raw);
        if (envelope == null) {
            lines.add(label + " is not cached on this phone.");
            return lines;
        }
        lines.add(label + " · saved " + envelope.optString("savedAt", "unknown time") + " · read-only");
        JSONArray rows = envelope.optJSONArray("data");
        if (rows == null || rows.length() == 0) {
            lines.add("No cached records.");
            return lines;
        }
        for (int i = 0; i < rows.length() && i < MAX_ROWS; i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String heading = firstAny(row, "Newsletter", "title", "subject", "name");
            String scope = firstAny(row, "", "scopeLabel", "audience");
            String created = firstAny(row, "", "createdAt", "sentAt", "date");
            String status = first(row, "status", "");
            String suffix = join(" · ", scope, created, status);
            lines.add("• " + heading + (suffix.isEmpty() ? "" : " · " + suffix));
            String body = firstAny(row, "", "body", "message", "content");
            if (!body.isEmpty()) lines.add(shortText(body));
        }
        if (rows.length() > MAX_ROWS) lines.add("Showing the first " + MAX_ROWS + " cached records.");
        return lines;
    }

    public static List<String> schoolServices(String raw) {
        List<String> lines = new ArrayList<>();
        JSONObject envelope = parseEnvelope(raw);
        if (envelope == null) {
            lines.add("No general School Services cache is available.");
            lines.add("Open School Services online once to save records visible to this account.");
            return lines;
        }
        JSONObject data = envelope.optJSONObject("data");
        if (data == null) {
            lines.add("The saved School Services response is unavailable.");
            return lines;
        }
        lines.add("School Services · saved " + envelope.optString("savedAt", "unknown time") + " · read-only");
        lines.add("Date: " + first(data, "date", "unknown"));
        simpleRows(lines, data.optJSONArray("events"), "Events", "title", "eventDate", "details");
        simpleRows(lines, data.optJSONArray("homework"), "Homework", "title", "dueDate", "instructions");
        simpleRows(lines, data.optJSONArray("meetings"), "Meeting requests", "topic", "status", "staffResponse");
        lines.add("Attendance records cached: " + length(data.optJSONArray("attendance")));
        lines.add("Learner records cached: " + length(data.optJSONArray("learners")));
        lines.add("Confidential guardian, emergency, support, and audit partitions are not rendered in this general view.");
        return lines;
    }

    public static List<String> feedback(String raw) {
        List<String> lines = new ArrayList<>();
        JSONObject envelope = parseEnvelope(raw);
        if (envelope == null) {
            lines.add("No Parent Feedback cache is available.");
            lines.add("Open the inbox online once to save messages authorized for this staff account.");
            return lines;
        }
        JSONArray rows = envelope.optJSONArray("data");
        lines.add("Parent Feedback · saved " + envelope.optString("savedAt", "unknown time")
            + " · " + length(rows) + " authorized message(s) · read-only");
        for (int i = 0; rows != null && i < rows.length() && i < MAX_ROWS; i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            lines.add("• " + first(row, "learnerName", "Learner") + " · "
                + first(row, "parentName", "Parent") + " · " + first(row, "status", ""));
            lines.add(shortText(first(row, "message", "")));
            String reply = first(row, "staffReply", "");
            if (!reply.isEmpty()) lines.add("School reply: " + shortText(reply));
        }
        if (rows != null && rows.length() > MAX_ROWS) lines.add("Showing the first " + MAX_ROWS + " cached messages.");
        return lines;
    }

    public static int pendingFeedbackCount(String raw) {
        JSONObject envelope = parseEnvelope(raw);
        JSONArray rows = envelope == null ? null : envelope.optJSONArray("data");
        return length(rows);
    }

    private static void simpleRows(List<String> lines, JSONArray rows, String label, String title, String date, String body) {
        lines.add(label + " (" + length(rows) + ")");
        for (int i = 0; rows != null && i < rows.length() && i < MAX_ROWS; i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            lines.add("• " + first(row, title, "") + " · " + first(row, date, ""));
            String detail = first(row, body, "");
            if (!detail.isEmpty()) lines.add(shortText(detail));
        }
    }

    private static JSONObject parseEnvelope(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try { return new JSONObject(raw); } catch (Exception ignored) { return null; }
    }

    private static String first(JSONObject object, String key, String fallback) {
        String value = object.optString(key, "").trim();
        return value.isEmpty() ? fallback : value;
    }

    private static String firstAny(JSONObject object, String fallback, String... keys) {
        for (String key : keys) {
            String value = first(object, key, "");
            if (!value.isEmpty()) return value;
        }
        return fallback;
    }

    private static String join(String separator, String... values) {
        StringBuilder result = new StringBuilder();
        for (String value : values) {
            if (value == null || value.trim().isEmpty()) continue;
            if (result.length() > 0) result.append(separator);
            result.append(value.trim());
        }
        return result.toString();
    }

    private static String shortText(String value) {
        if (value == null) return "";
        String compact = value.trim().replaceAll("\\s+", " ");
        return compact.length() <= MAX_TEXT ? compact : compact.substring(0, MAX_TEXT - 1) + "…";
    }

    private static int length(JSONArray rows) { return rows == null ? 0 : rows.length(); }
}
