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
            String snapshot = store.getSnapshot();
            return snapshot != null && snapshot.trim().length() > 20;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static boolean isPaired(OfflineCacheStore store) {
        if (store == null) return false;
        try {
            String token = store.getToken();
            return token != null && !token.trim().isEmpty();
        } catch (Exception ignored) {
            return false;
        }
    }

    public static String statusLine(OfflineCacheStore store, boolean online) {
        if (store == null) {
            return online ? "Online · local database unavailable" : "Offline · local database unavailable";
        }
        boolean snapshot = hasUsableSnapshot(store);
        boolean paired = isPaired(store);
        String savedAt = null;
        String lastOk = null;
        int pending = 0;
        try {
            savedAt = store.getSavedAt();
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
        if (snapshot && paired) {
            if (pending > 0) {
                return "Online · paired · saved portal data ready · " + pending + " pending upload(s)";
            }
            return "Online · paired · Offline Ready";
        }
        if (snapshot) return "Online · saved portal data present · complete Sync if required";
        return "Online · complete Sync to prepare saved portal data";
    }
}
