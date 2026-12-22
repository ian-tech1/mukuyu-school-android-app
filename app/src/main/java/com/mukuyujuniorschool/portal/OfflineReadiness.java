package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;

/**
 * Single place to decide whether the phone can work from local Room data.
 * Does not delete or rewrite school records.
 */
public final class OfflineReadiness {
    private OfflineReadiness() {}

    // ANR round 2: statusLine validated the whole envelope + snapshot
    // on every onStart/refresh. Cache by the store's meta-only key;
    // any workspace/snapshot/queue/sync change changes the key.
    private static volatile String cachedStatusKey;
    private static volatile String cachedStatusLine;

    public static boolean isNetworkAvailable(Context context) {
        ConnectivityManager manager =
            (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Network network = manager.getActiveNetwork();
            if (network == null) return false;
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            return caps != null
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        }
        android.net.NetworkInfo info = manager.getActiveNetworkInfo();
        return info != null && info.isConnected();
    }

    public static boolean hasUsableSnapshot(OfflineCacheStore store) {
        if (store == null) return false;
        try {
            String workspace = store.getAuthorizedWorkspace();
            if (!isUsableAuthorizedWorkspace(workspace,
                    store.getAuthorizedWorkspaceSavedAt())) return false;
            org.json.JSONObject envelope = new org.json.JSONObject(workspace);
            String actorId = envelope.optString("actorId", "");
            String snapshot = store.getSnapshotForActor(actorId);
            if (snapshot != null && !snapshot.trim().isEmpty()) {
                try {
                    OfflineSnapshotValidator.validate(new org.json.JSONObject(snapshot));
                    return true;
                } catch (Exception ignored) {
                    // Fall back to the validated snapshot embedded in the workspace.
                }
            }
            org.json.JSONObject embedded = envelope.optJSONObject("offlineSnapshot");
            if (embedded == null) return false;
            OfflineSnapshotValidator.validate(embedded);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Validate the same complete envelope that is accepted by the encrypted cache bridge. */
    static boolean isUsableAuthorizedWorkspace(String rawWorkspace) {
        return isUsableAuthorizedWorkspace(rawWorkspace, null);
    }

    static boolean isUsableAuthorizedWorkspace(String rawWorkspace,
                                               String savedAtIso) {
        if (rawWorkspace == null || rawWorkspace.trim().isEmpty()) return false;
        try {
            org.json.JSONObject envelope = new org.json.JSONObject(rawWorkspace);
            String actorId = envelope.optString("actorId", "");
            // Legacy open window: role + savedAt age (30/14 days).
            AuthorizedWorkspaceValidator.validateForOfflineOpen(
                    actorId, rawWorkspace, savedAtIso,
                    System.currentTimeMillis());
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static boolean isEnrolled(OfflineCacheStore store) {
        if (store == null) return false;
        try {
            String actorId = store.getAuthorizedActorId();
            if (actorId == null) return false;
            String token = store.getTokenForActor(actorId);
            return token != null && !token.trim().isEmpty();
        } catch (Exception ignored) {
            return false;
        }
    }

    public static String statusLine(OfflineCacheStore store, boolean online) {
        if (store != null) {
            try {
                String key = store.readinessCacheKey(online);
                if (key.equals(cachedStatusKey) && cachedStatusLine != null) {
                    return cachedStatusLine;
                }
                String line = computeStatusLine(store, online);
                cachedStatusKey = key;
                cachedStatusLine = line;
                return line;
            } catch (Exception ignored) {
                // Fall through to the uncached computation.
            }
        }
        return computeStatusLine(store, online);
    }

    private static String computeStatusLine(OfflineCacheStore store, boolean online) {
        if (store == null) {
            return online ? "Online · local database unavailable" : "Offline · local database unavailable";
        }
        boolean snapshot = hasUsableSnapshot(store);
        boolean enrolled = isEnrolled(store);
        String savedAt = null;
        String lastOk = null;
        int pending = 0;
        try {
            String actorId = store.getAuthorizedActorId();
            if (actorId != null) {
                savedAt = store.getSavedAtForActor(actorId);
                if (savedAt == null) savedAt = store.getAuthorizedWorkspaceSavedAt();
            }
            lastOk = store.getLastSuccessfulSyncAt();
            pending = store.pendingOperationCount();
        } catch (Exception ignored) { }

        if (!online && snapshot) {
            String when = lastOk != null ? lastOk : (savedAt != null ? savedAt : "unknown time");
            if (pending > 0) {
                return "Offline Ready · saved portal data · " + pending + " pending change(s) · last sync " + when;
            }
            return "Offline Ready · saved portal data · last sync " + when;
        }
        if (!online) {
            return "Offline · no saved portal data yet · connect once to prepare it";
        }
        if (snapshot && enrolled) {
            if (pending > 0) {
                return "Online · enrolled · saved portal data ready · " + pending + " pending upload(s)";
            }
            return "Online · enrolled · Offline Ready";
        }
        if (snapshot) return "Online · saved portal data present · complete Sync if required";
        return "Online · complete Sync to prepare saved portal data";
    }
}
