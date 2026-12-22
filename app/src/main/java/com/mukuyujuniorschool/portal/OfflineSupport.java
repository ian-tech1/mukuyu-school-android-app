package com.mukuyujuniorschool.portal;

import android.content.Context;

/** Central Android policy for local-first portal routing and network-only actions. */
public final class OfflineSupport {
    private OfflineSupport() { }

    public static boolean isOnline(Context context) {
        return OfflineReadiness.isNetworkAvailable(context);
    }

    public static boolean hasUsableOfflineData(OfflineCacheStore store) {
        return OfflineReadiness.hasUsableSnapshot(store);
    }

    public static boolean isEnrolled(OfflineCacheStore store) {
        return OfflineReadiness.isEnrolled(store);
    }

    /** Prefer the validated local workspace whenever it is available. */
    public static boolean shouldUseOfflineMode(Context context, OfflineCacheStore store) {
        if (hasUsableOfflineData(store)) return true;
        return !isOnline(context);
    }

    public enum Feature {
        VIEW_LEARNERS,
        VIEW_MARKS,
        EDIT_MARKS,
        VIEW_REPORTS,
        VIEW_MAIL,
        SEND_MAIL,
        VIEW_NEWSLETTERS,
        SEND_NEWSLETTER,
        SYNC,
        ADMIN_ACTIONS
    }

    public static boolean canRunOffline(Feature feature) {
        switch (feature) {
            case VIEW_LEARNERS:
            case VIEW_MARKS:
            case EDIT_MARKS:
            case VIEW_REPORTS:
            case VIEW_MAIL:
            case VIEW_NEWSLETTERS:
                return true;
            case SEND_MAIL:
            case SEND_NEWSLETTER:
            case SYNC:
            case ADMIN_ACTIONS:
            default:
                return false;
        }
    }

    public static String offlineMessage(Feature feature) {
        switch (feature) {
            case SEND_MAIL:
            case SEND_NEWSLETTER:
                return "Sending requires an internet connection.\nCached messages are available to read.";
            case SYNC:
                return "Sync requires an internet connection.\nYour local changes are safely saved and will be sent later.";
            case ADMIN_ACTIONS:
                return "This action requires an internet connection.";
            default:
                return "You are offline. Showing saved school data.";
        }
    }

    /** Return true only when the requested feature is allowed to make a network call now. */
    public static boolean allowNetworkCall(Context context, OfflineCacheStore store, Feature feature) {
        // Features that cannot run offline (e.g. SYNC) never need the
        // expensive usable-snapshot decrypt/validate check.
        if (!canRunOffline(feature)) return isOnline(context);
        if (hasUsableOfflineData(store)) return false;
        return isOnline(context);
    }

    /** Return the live URL, or null when MainActivity must open the native offline surface. */
    public static String decidePortalUrl(Context context, OfflineCacheStore store, String liveUrl) {
        // Online fast path (ANR fix, 2026-12-22): routing must never
        // decrypt/validate the multi-MB authorized workspace on the
        // caller's thread. Previously shouldUseOfflineMode() checked
        // hasUsableOfflineData() first even when online, so every cold
        // start after the authorization-save fix decrypted the envelope
        // repeatedly on the main thread and Android showed
        // "app isn't responding" on Ian's Redmi 14C. Online always
        // opens the live portal; offline returns null and the caller
        // checks cached data on a background executor.
        return decidePortalUrlForOnline(isOnline(context), liveUrl);
    }

    static String decidePortalUrlForOnline(boolean online, String liveUrl) {
        if (online) return liveUrl != null ? liveUrl : PortalOriginPolicy.PRIMARY_PORTAL_URL;
        return null;
    }

    public static String buildStatusText(Context context, OfflineCacheStore store) {
        boolean online = isOnline(context);
        boolean hasData = hasUsableOfflineData(store);
        int pending = 0;
        try {
            if (store != null) pending = store.pendingOperationCount();
        } catch (Exception ignored) { }

        if (online && hasData && pending > 0) return "Online · Offline Ready · " + pending + " pending change(s)";
        if (online && hasData) return "Online · Offline Ready";
        if (!online && hasData && pending > 0) return "Offline · " + pending + " change(s) waiting to sync";
        if (!online && hasData) return "Offline · Using saved school data";
        if (online && !hasData) return "Online · Syncing school data…";
        return "Offline · No saved data yet. Connect once to enroll.";
    }
}
