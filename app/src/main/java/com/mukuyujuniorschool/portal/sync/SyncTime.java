package com.mukuyujuniorschool.portal.sync;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** ISO-8601 UTC timestamps without java.time (minSdk 23). */
public final class SyncTime {
    private SyncTime() { }

    public static String nowIso() {
        return format(System.currentTimeMillis());
    }

    public static String format(long epochMs) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(epochMs));
    }

    public static String isoAfterMinutes(long minutes) {
        return format(System.currentTimeMillis() + minutes * 60000L);
    }

    /** Parse ISO-8601 UTC (with or without millis); returns -1 on failure. */
    public static long parseIso(String text) {
        if (text == null) return -1L;
        String[] patterns = {
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
        };
        for (String pattern : patterns) {
            try {
                SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.US);
                format.setTimeZone(TimeZone.getTimeZone("UTC"));
                format.setLenient(false);
                Date parsed = format.parse(text);
                if (parsed != null) return parsed.getTime();
            } catch (ParseException | RuntimeException ignored) {
                // try next pattern
            }
        }
        return -1L;
    }
}
