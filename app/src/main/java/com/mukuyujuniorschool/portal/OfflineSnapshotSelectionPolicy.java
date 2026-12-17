package com.mukuyujuniorschool.portal;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Chooses a refreshed paired snapshot only when its account binding is verified and it is newer. */
final class OfflineSnapshotSelectionPolicy {
    private OfflineSnapshotSelectionPolicy() { }

    static boolean shouldUsePairedSnapshot(boolean actorMatches, String pairedSavedAt, String workspaceSavedAt) {
        if (!actorMatches || pairedSavedAt == null || pairedSavedAt.trim().isEmpty()) return false;
        Long pairedTime = parse(pairedSavedAt);
        if (pairedTime == null) return false;
        if (workspaceSavedAt == null || workspaceSavedAt.trim().isEmpty()) return true;
        Long workspaceTime = parse(workspaceSavedAt);
        return workspaceTime != null && pairedTime > workspaceTime;
    }

    private static Long parse(String value) {
        try {
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            format.setLenient(false);
            Date parsed = format.parse(value);
            return parsed == null ? null : parsed.getTime();
        } catch (Exception invalidTimestamp) {
            return null;
        }
    }
}
