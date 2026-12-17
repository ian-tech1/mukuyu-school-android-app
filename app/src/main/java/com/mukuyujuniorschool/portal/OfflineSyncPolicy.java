package com.mukuyujuniorschool.portal;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Decides whether a background run should fetch a snapshot even with no queued edits. */
final class OfflineSyncPolicy {
    private static final long CLOCK_SKEW_TOLERANCE_MS = 5L * 60L * 1000L;
    private static final String TIMESTAMP_PATTERN = "yyyy-MM-dd'T'HH:mm:ss'Z'";

    private OfflineSyncPolicy() { }

    static boolean shouldSync(boolean hasToken, int pendingChanges, String snapshotSavedAt,
                              long nowMs, long refreshIntervalMs) {
        if (!hasToken) return false;
        if (pendingChanges > 0) return true;
        if (refreshIntervalMs < 0 || snapshotSavedAt == null || snapshotSavedAt.trim().isEmpty()) return true;

        try {
            SimpleDateFormat format = new SimpleDateFormat(TIMESTAMP_PATTERN, Locale.US);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            format.setLenient(false);
            ParsePosition position = new ParsePosition(0);
            Date parsed = format.parse(snapshotSavedAt, position);
            if (parsed == null || position.getIndex() != snapshotSavedAt.length()) return true;
            long ageMs = nowMs - parsed.getTime();
            return ageMs < -CLOCK_SKEW_TOLERANCE_MS || ageMs >= refreshIntervalMs;
        } catch (RuntimeException exception) {
            return true;
        }
    }
}
