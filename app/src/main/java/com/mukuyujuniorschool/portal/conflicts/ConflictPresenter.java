package com.mukuyujuniorschool.portal.conflicts;


import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.json.JSONObject;

/**
 * A8: human-readable conflict presentation. Pure logic (no Android, no
 * database) so wording is unit-tested. A conflict is never described as
 * resolved or synced; both values are shown and the user chooses.
 */
public final class ConflictPresenter {
    private ConflictPresenter() { }

    public static String entityLabel(String entity) {
        if ("marks".equals(entity)) return "Mark";
        if ("daily_attendance".equals(entity)) return "Attendance";
        if ("learners".equals(entity)) return "Learner";
        if ("term_notes".equals(entity)) return "Term note";
        if ("subject_remarks".equals(entity)) return "Subject remark";
        return entity == null ? "Record" : entity;
    }

    /** Field-by-field differences: "score: yours 74, school system 85". */
    public static List<String> differences(String localJson, String serverJson) {
        List<String> lines = new ArrayList<String>();
        JSONObject local = parse(localJson);
        JSONObject server = parse(serverJson);
        if (server == null && local != null) {
            lines.add("This record was deleted in the school system. "
                    + "Your offline copy is still on this device.");
            return lines;
        }
        if (local == null && server != null) {
            lines.add("The school system has a newer version of this record. "
                    + "Your offline change is still on this device.");
        }
        if (local == null || server == null) return lines;
        Iterator<String> keys = local.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (isKeyField(key)) continue;
            String mine = text(local, key);
            String theirs = text(server, key);
            if (theirs != null && !theirs.equals(mine)) {
                lines.add(key + ": yours " + display(mine)
                        + ", school system " + display(theirs));
            }
        }
        if (lines.isEmpty()) {
            lines.add("The values look the same, but the school system "
                    + "record changed since you edited it.");
        }
        return lines;
    }

    public static String countsLine(int pending, int failed, int conflicts, int blocked) {
        StringBuilder out = new StringBuilder();
        out.append(pending).append(" waiting to send");
        if (failed > 0) out.append(" \u00b7 ").append(failed).append(" failed (will retry)");
        if (conflicts > 0) out.append(" \u00b7 ").append(conflicts).append(" need your decision");
        if (blocked > 0) out.append(" \u00b7 ").append(blocked).append(" blocked");
        if (pending == 0 && failed == 0 && conflicts == 0 && blocked == 0) {
            return "Nothing waiting to send.";
        }
        return out.toString();
    }

    private static boolean isKeyField(String key) {
        return key.endsWith("Id") || "id".equals(key) || "attendanceDate".equals(key);
    }

    private static JSONObject parse(String json) {
        if (json == null || json.trim().isEmpty()) return null;
        try {
            JSONObject parsed = new JSONObject(json);
            JSONObject data = parsed.optJSONObject("data");
            return data != null && parsed.has("operationId") ? data : parsed;
        } catch (Exception e) {
            return null;
        }
    }

    private static String text(JSONObject obj, String key) {
        if (!obj.has(key) || obj.isNull(key)) return null;
        return String.valueOf(obj.opt(key));
    }

    private static String display(String value) {
        return value == null ? "(blank)" : value;
    }
}
