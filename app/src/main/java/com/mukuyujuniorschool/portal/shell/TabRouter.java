package com.mukuyujuniorschool.portal.shell;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Per-tab WebView fallback routing (design section 6): each tab is
 * native, webview, native_readonly_offline or hidden, supplied by the
 * server and cached. Expired flags use the last known values; a
 * WebView-only tab offline states honestly that internet is required,
 * never silently pretending to work offline. Cutover is per tab, only
 * after that tab's acceptance tests pass.
 */
public final class TabRouter {
    public enum Mode { NATIVE, WEBVIEW, NATIVE_READONLY_OFFLINE, HIDDEN }

    public enum Resolution {
        NATIVE,
        NATIVE_READONLY,
        WEBVIEW_ONLINE,
        INTERNET_REQUIRED,
        HIDDEN
    }

    private final Map<String, Mode> modes;

    public TabRouter(Map<String, Mode> modes) {
        this.modes = modes == null
                ? new HashMap<String, Mode>() : new HashMap<String, Mode>(modes);
    }

    /**
     * Tabs with a real native surface in this build. They must route
     * native by default: nothing ever wrote the server tab-route
     * flags, so the old all-WebView default made Enter marks and
     * Report cards demand internet inside the offline shell even
     * after a verified READY enrolment (Ian, 2026-12-20). Server
     * flags, when they arrive, still override per tab.
     */
    private static final java.util.Set<String> NATIVE_BY_DEFAULT =
            new java.util.HashSet<String>(java.util.Arrays.asList(
                    "home", "learners", "marks", "reports", "services",
                    "settings", "timetable", "analysis", "results",
                    "marklists", "students-progress", "staff",
                    "notifications", "newsletters", "parent-feedback",
                    "textbooks", "documents", "mail", "updates"));

    /** Default before any server flags arrive. */
    public static TabRouter defaults() {
        return new TabRouter(null);
    }

    public Mode modeFor(String routeKey) {
        Mode mode = modes.get(routeKey);
        if (mode != null) return mode;
        return NATIVE_BY_DEFAULT.contains(routeKey)
                ? Mode.NATIVE : Mode.WEBVIEW;
    }

    public Resolution resolve(String routeKey, boolean online) {
        switch (modeFor(routeKey)) {
            case HIDDEN:
                return Resolution.HIDDEN;
            case NATIVE:
                return Resolution.NATIVE;
            case NATIVE_READONLY_OFFLINE:
                return online ? Resolution.NATIVE : Resolution.NATIVE_READONLY;
            case WEBVIEW:
            default:
                return online ? Resolution.WEBVIEW_ONLINE : Resolution.INTERNET_REQUIRED;
        }
    }

    /** Parse server/cached flags JSON: {"learners":"native", ...}. */
    public static TabRouter fromJson(String json) {
        Map<String, Mode> parsed = new HashMap<String, Mode>();
        if (json != null && !json.isEmpty()) {
            try {
                JSONObject object = new JSONObject(json);
                Iterator<String> keys = object.keys();
                while (keys.hasNext()) {
                    String routeKey = keys.next();
                    Mode mode = parseMode(object.optString(routeKey, null));
                    if (mode != null && ShellTabs.byRouteKey(routeKey) != null) {
                        parsed.put(routeKey, mode);
                    }
                }
            } catch (JSONException ignored) {
                // Corrupt cache falls back to defaults, never to native.
                return defaults();
            }
        }
        return new TabRouter(parsed);
    }

    public String toJson() {
        JSONObject object = new JSONObject();
        try {
            for (Map.Entry<String, Mode> entry : modes.entrySet()) {
                object.put(entry.getKey(), entry.getValue().name().toLowerCase(
                        java.util.Locale.US));
            }
        } catch (JSONException ignored) {
            return "{}";
        }
        return object.toString();
    }

    static Mode parseMode(String value) {
        if (value == null) return null;
        String normalized = value.trim().toLowerCase(java.util.Locale.US);
        if ("native".equals(normalized)) return Mode.NATIVE;
        if ("webview".equals(normalized)) return Mode.WEBVIEW;
        if ("native_readonly_offline".equals(normalized)) {
            return Mode.NATIVE_READONLY_OFFLINE;
        }
        if ("hidden".equals(normalized)) return Mode.HIDDEN;
        return null;
    }
}
