package com.mukuyujuniorschool.portal.shell;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Human sync-status text (design section 6): persistent honest
 * indicator with counts and last successful sync in East Africa Time.
 * Status is never conveyed by colour alone; every state has a distinct
 * symbol and words for TalkBack and low-vision users. Pure and
 * unit-tested; the shell feeds it counts from the sync engine (A5)
 * when available, and "not set up" text until then.
 */
public final class SyncStatusFormatter {
    public enum State {
        NOT_SET_UP, SYNCED, PENDING, CONFLICTS, BLOCKED, OFFLINE,
        AUTH_REQUIRED, NEEDS_REBOOTSTRAP, ERROR
    }

    private SyncStatusFormatter() { }

    public static String headline(State state, int pending, int conflicts, int blocked) {
        switch (state) {
            case SYNCED:
                return "✓ Synced";
            case PENDING:
                return "◐ " + pending + (pending == 1 ? " change" : " changes")
                        + " waiting to sync";
            case CONFLICTS:
                return "⚠ " + conflicts + (conflicts == 1 ? " conflict" : " conflicts")
                        + " need review";
            case BLOCKED:
                return "⚠ " + blocked + (blocked == 1 ? " change" : " changes")
                        + " blocked";
            case OFFLINE:
                return "○ Offline — work is saved on this device";
            case AUTH_REQUIRED:
                return "⚠ Sign in online to continue syncing";
            case NEEDS_REBOOTSTRAP:
                return "⚠ Offline data needs a fresh download";
            case ERROR:
                return "⚠ Sync problem — will retry";
            case NOT_SET_UP:
            default:
                return "○ Offline mode not set up";
        }
    }

    /** "Last synced 18 Dec 2026, 07:36 EAT" or an honest never. */
    public static String lastSyncLine(Long lastSyncEpochMs) {
        if (lastSyncEpochMs == null || lastSyncEpochMs <= 0) {
            return "Last synced: never on this device";
        }
        SimpleDateFormat format =
                new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.UK);
        format.setTimeZone(TimeZone.getTimeZone("Africa/Nairobi"));
        return "Last synced " + format.format(new Date(lastSyncEpochMs)) + " EAT";
    }

    public static int statusColor(State state) {
        switch (state) {
            case SYNCED: return BrandTokens.GOOD;
            case PENDING: return BrandTokens.INFO;
            case CONFLICTS:
            case BLOCKED:
            case AUTH_REQUIRED:
            case NEEDS_REBOOTSTRAP:
            case ERROR: return BrandTokens.BAD;
            case OFFLINE:
            case NOT_SET_UP:
            default: return BrandTokens.MUTED;
        }
    }
}
