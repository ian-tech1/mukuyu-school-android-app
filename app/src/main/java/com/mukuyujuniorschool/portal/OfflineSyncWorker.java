package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/**
 * Process-safe sync for the existing encrypted Room queue. It is deliberately
 * limited to the approved enrolled offline-sync contract. Generic outbox rows
 * for marks, daily attendance, and learner term notes are translated into that
 * contract; other module rows remain durable and blocked until a transport is registered.
 */
public final class OfflineSyncWorker extends Worker {
    private static final String PORTAL_URL = "https://mukuyujs.vercel.app/";
    /**
     * One-time work and periodic refresh intentionally have different WorkManager
     * names so both schedules can exist. They must still share one process lock:
     * otherwise both workers can claim the same local-first row before either
     * request reaches the server-backed Neon transaction.
     */
    private static final Object SYNC_EXECUTION_LOCK = new Object();
    private static final String UNIQUE_WORK_NAME = "mukuyu-offline-sync";
    private static final String UNIQUE_PERIODIC_WORK_NAME = "mukuyu-offline-periodic-sync";
    private static final int MAX_RESPONSE_BYTES = 8 * 1024 * 1024;
    private static final long SNAPSHOT_REFRESH_INTERVAL_MS = 30L * 60L * 1000L;
    private static final long PERIODIC_REFRESH_INTERVAL_MINUTES = 30L;

    public OfflineSyncWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    public static void schedule(Context context) {
        Constraints constraints = new Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(OfflineSyncWorker.class)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build();
        WorkManager.getInstance(context.getApplicationContext())
            // KEEP prevents connectivity callbacks, activity starts, and local edits from
            // building a chain of duplicate requests. A retrying worker remains authoritative.
            .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, request);
    }

    /**
     * Refresh an enrolled phone's cache periodically while the app is not open.
     * Android/WorkManager can defer this under Doze or OEM battery policies;
     * queued edits continue to use the separate retryable one-time work above.
     */
    public static void schedulePeriodic(Context context) {
        Constraints constraints = new Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build();
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                OfflineSyncWorker.class, PERIODIC_REFRESH_INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build();
        WorkManager.getInstance(context.getApplicationContext())
            .enqueueUniquePeriodicWork(UNIQUE_PERIODIC_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request);
    }

    @NonNull
    @Override
    public Result doWork() {
        synchronized (SYNC_EXECUTION_LOCK) {
            return doWorkSerially();
        }
    }

    @NonNull
    private Result doWorkSerially() {
        if (!hasValidatedNetwork()) return Result.retry();
        OfflineCacheStore store = null;
        String attemptAt = null;
        boolean committed = false;
        try {
            store = new OfflineCacheStore(getApplicationContext());
            String authorizedWorkspace = store.getAuthorizedWorkspace();
            if (authorizedWorkspace == null) return Result.success();
            String actorId = new JSONObject(authorizedWorkspace).optString("actorId", "");
            if (actorId.isEmpty()) return Result.success();
            String token = store.getTokenForActor(actorId);
            if (token == null || token.isEmpty()) return Result.success();
            JSONArray changes = store.getSyncChanges();
            JSONArray genericChanges = store.prepareLocalFirstSyncChanges(actorId, 50);
            for (int index = 0; index < genericChanges.length(); index++) changes.put(genericChanges.getJSONObject(index));
            if (!OfflineSyncPolicy.shouldSync(true, changes.length(), store.getSavedAtForActor(actorId),
                    System.currentTimeMillis(), SNAPSHOT_REFRESH_INTERVAL_MS)) return Result.success();

            attemptAt = store.recordSyncStarted();
            JSONObject request = new JSONObject().put("changes", changes);
            JSONObject response;
            try {
                response = post(request, token);
            } catch (HttpException exception) {
                if (exception.statusCode == 401) {
                    store.releaseLocalFirstClaims("authorization_required");
                    store.clearToken();
                    store.recordSyncFailure(attemptAt);
                    return Result.success();
                }
                if (exception.statusCode == 400 || exception.statusCode == 403 || exception.statusCode == 413) {
                    store.blockLocalFirstClaims("server_rejected_" + exception.statusCode);
                    store.recordSyncFailure(attemptAt);
                    return Result.success();
                }
                throw exception;
            }
            JSONObject snapshot = response.optJSONObject("snapshot");
            JSONArray applied = response.optJSONArray("applied");
            JSONArray conflicts = response.optJSONArray("conflicts");
            if (snapshot == null || applied == null || conflicts == null) throw new java.io.IOException("Incomplete offline sync response");
            OfflineSnapshotValidator.validate(snapshot);
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            store.applySyncResult(actorId, token, snapshot, applied, conflicts, format.format(new Date()));
            committed = true;
            return Result.success();
        } catch (Exception exception) {
            if (store != null) store.releaseLocalFirstClaims("retryable_sync_failure");
            if (store != null && attemptAt != null && !committed) store.recordSyncFailure(attemptAt);
            return Result.retry();
        } finally {
            if (store != null) store.close();
        }
    }

    private boolean hasValidatedNetwork() {
        ConnectivityManager manager = (ConnectivityManager) getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            android.net.Network network = manager.getActiveNetwork();
            NetworkCapabilities capabilities = network == null ? null : manager.getNetworkCapabilities(network);
            return capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        }
        android.net.NetworkInfo info = manager.getActiveNetworkInfo();
        return info != null && info.isConnected();
    }

    private JSONObject post(JSONObject payload, String token) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(PORTAL_URL + "api/offline-sync").openConnection();
            connection.setRequestMethod("POST");
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(75_000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Cache-Control", "no-store");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(body.length);
            try (OutputStream output = connection.getOutputStream()) { output.write(body); }
            int status = connection.getResponseCode();
            InputStream input = status >= 200 && status < 300 ? connection.getInputStream() : connection.getErrorStream();
            String response = readBounded(input);
            if (status < 200 || status >= 300) {
                throw new HttpException(status, response);
            }
            return new JSONObject(response);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private String readBounded(InputStream input) throws Exception {
        if (input == null) throw new java.io.IOException("Empty sync response");
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = stream.read(buffer)) != -1) {
                total += read;
                if (total > MAX_RESPONSE_BYTES) throw new java.io.IOException("Sync response too large");
                output.write(buffer, 0, read);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static final class HttpException extends java.io.IOException {
        final int statusCode;
        HttpException(int statusCode, String message) { super(message); this.statusCode = statusCode; }
    }
}
