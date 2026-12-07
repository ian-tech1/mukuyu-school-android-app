package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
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
 * limited to the approved paired offline-sync contract; generic local-first
 * operations remain durable until their module transport is registered.
 */
public final class OfflineSyncWorker extends Worker {
    private static final String PORTAL_URL = "https://mukuyujs.vercel.app/";
    private static final String UNIQUE_WORK_NAME = "mukuyu-offline-sync";
    private static final int MAX_RESPONSE_BYTES = 8 * 1024 * 1024;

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
            .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, request);
    }

    @NonNull
    @Override
    public Result doWork() {
        if (!hasValidatedNetwork()) return Result.retry();
        OfflineCacheStore store = null;
        String attemptAt = null;
        boolean committed = false;
        try {
            store = new OfflineCacheStore(getApplicationContext());
            String token = store.getToken();
            if (token == null || token.isEmpty()) return Result.success();
            JSONArray changes = store.getSyncChanges();
            if (changes.length() == 0) return Result.success();

            attemptAt = store.recordSyncStarted();
            JSONObject request = new JSONObject().put("changes", changes);
            JSONObject response;
            try {
                response = post(request, token);
            } catch (HttpException exception) {
                if (exception.statusCode == 401) {
                    store.clearToken();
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
            store.applySyncResult(snapshot, applied, conflicts, format.format(new Date()));
            committed = true;
            return Result.success();
        } catch (Exception exception) {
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
