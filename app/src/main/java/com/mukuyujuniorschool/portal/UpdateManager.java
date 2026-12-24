package com.mukuyujuniorschool.portal;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import androidx.core.content.FileProvider;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.CertificateEncodingException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class UpdateManager {
    public static final String API_URL = "https://api.github.com/repos/" + BuildConfig.UPDATE_REPOSITORY + "/releases?per_page=100";
    public static final String LATEST_API_URL = "https://api.github.com/repos/" + BuildConfig.UPDATE_REPOSITORY + "/releases/latest";
    private static final String PREFS = "android_updater";
    // v2: the v1 channel was created at IMPORTANCE_DEFAULT by an
    // early UpdateManager constructor, and Android never raises a
    // channel's importance afterwards -- so the tap-to-confirm
    // install notification (created later at HIGH on the same id)
    // stayed silent in the shade and auto-update looked dead.
    // A new id is the only way to get the intended importance on
    // already-installed devices.
    static final String CHANNEL_ID = "app_updates_v2";
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 30_000;
    // Automatic checks reuse a successful result for this long; manual checks force
    // a network request. Unauthenticated GitHub API quota is per-IP (60/hour) and is
    // easily exhausted on shared carrier NAT when every launch checks unconditionally.
    static final long CHECK_REUSE_WINDOW_MS = 15L * 60L * 1000L;
    private static final int MAX_RELEASE_PAGES = 20;
    // Bounds for the unattended auto-update path: a malformed or
    // compromised release asset must not OOM the app (metadata /
    // checksum bodies are read fully into memory) or fill device
    // storage (the APK streams to the cache directory). Both caps are
    // far above the real release sizes (a 100-release page is ~1 MB;
    // the universal APK is tens of MB).
    private static final int MAX_METADATA_BYTES = 16 * 1024 * 1024;
    private static final long MAX_APK_BYTES = 256L * 1024L * 1024L;
    // Serialises download+verify+install across every UpdateManager
    // instance (auto-update in MainActivity, manual install in
    // UpdatesActivity): they share one cache file, so concurrent runs
    // could interleave writes and install bytes other than the ones
    // that were checksum/signature-verified.
    private static final Object INSTALL_LOCK = new Object();
    private final Context context;
    private final SharedPreferences prefs;
    // Shared, not per-instance: every activity that touched the
    // updater (MainActivity, NativeShellActivity, UpdatesActivity)
    // used to leak one never-shut-down single-thread executor for
    // the life of the process, so rotations accumulated idle
    // threads. A cached pool reuses threads and lets them die when
    // idle; check coalescing and INSTALL_LOCK still bound the work
    // that can actually run at once.
    private static final ExecutorService executor =
            Executors.newCachedThreadPool();
    // Static so MainActivity, NativePortalActivity and UpdatesActivity share one
    // in-flight check instead of each spending GitHub API quota.
    private static final List<Callback> pendingCheckCallbacks = new ArrayList<>();
    // A forceRefresh caller must not join an in-flight automatic
    // check: that check may reuse cached metadata / send ETags and
    // would silently defeat the user's explicit refresh. Forced
    // callers queue for one unconditional rerun instead.
    private static final List<Callback> pendingForceCallbacks = new ArrayList<>();
    private static boolean pendingForceAllowCache;
    private static boolean checkInFlight;

    public interface Callback {
        void onResult(Result result);
        default void onProgress(long downloaded, long total) { }
    }

    public static final class Metadata {
        public final String tag;
        public final String name;
        public final String publishedAt;
        public final String notes;
        public final String apkUrl;
        public final String checksumUrl;
        public final String checksum;
        public final long checkedAt;
        Metadata(String tag, String name, String publishedAt, String notes, String apkUrl, String checksumUrl, String checksum, long checkedAt) {
            this.tag = tag; this.name = name; this.publishedAt = publishedAt; this.notes = notes;
            this.apkUrl = apkUrl; this.checksumUrl = checksumUrl; this.checksum = checksum; this.checkedAt = checkedAt;
        }
        public JSONObject toJson() throws Exception {
            JSONObject json = new JSONObject();
            json.put("tag", tag).put("name", name).put("publishedAt", publishedAt).put("notes", notes)
                .put("apkUrl", apkUrl).put("checksumUrl", checksumUrl).put("checksum", checksum).put("checkedAt", checkedAt);
            return json;
        }
        static Metadata fromJson(String value) throws Exception {
            JSONObject json = new JSONObject(value);
            return new Metadata(json.getString("tag"), json.optString("name"), json.optString("publishedAt"), json.optString("notes"),
                json.getString("apkUrl"), json.getString("checksumUrl"), json.getString("checksum"), json.optLong("checkedAt"));
        }
    }

    public static final class Result {
        public final Metadata metadata;
        public final boolean fromCache;
        public final String error;
        Result(Metadata metadata, boolean fromCache, String error) { this.metadata = metadata; this.fromCache = fromCache; this.error = error; }
        public boolean isSuccess() { return metadata != null; }
    }

    public UpdateManager(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        createNotificationChannel();
    }

    public void checkForUpdates(boolean allowCacheFallback, Callback callback) {
        checkForUpdates(allowCacheFallback, false, callback);
    }

    /**
     * Checks for a newer release. Automatic checks (forceRefresh=false) reuse a
     * recent successful check and share one in-flight request, so foregrounding the
     * app cannot burn the unauthenticated GitHub API quota. A failed check that
     * falls back to cached metadata still carries the error in the result, so the
     * UI can say the information may be stale instead of implying "up to date".
     */
    public void checkForUpdates(boolean allowCacheFallback, boolean forceRefresh, Callback callback) {
        List<Callback> callbacks = new ArrayList<>();
        callbacks.add(callback);
        startCheck(callbacks, allowCacheFallback, forceRefresh);
    }

    private void startCheck(List<Callback> initial, boolean allowCacheFallback,
                            boolean forceRefresh) {
        synchronized (pendingCheckCallbacks) {
            if (checkInFlight) {
                if (forceRefresh) {
                    pendingForceCallbacks.addAll(initial);
                    pendingForceAllowCache |= allowCacheFallback;
                } else {
                    pendingCheckCallbacks.addAll(initial);
                }
                return;
            }
            checkInFlight = true;
            pendingCheckCallbacks.addAll(initial);
        }
        executor.execute(() -> {
            Result result;
            try {
                Metadata cached = readCachedMetadata();
                if (cached != null && UpdaterUtils.shouldReuseCachedCheck(
                        getLastCheck(), System.currentTimeMillis(), CHECK_REUSE_WINDOW_MS, forceRefresh)) {
                    result = new Result(cached, true, null);
                } else {
                    Map<String, String> etags = new HashMap<>();
                    Metadata metadata = fetchMetadata(cached, forceRefresh, etags);
                    // Commit ETags only together with the metadata
                    // they describe. Storing an ETag first meant a
                    // crash/parse failure left a new ETag paired
                    // with old cached metadata: every later check
                    // got 304 and returned the stale release forever.
                    SharedPreferences.Editor editor = prefs.edit()
                            .putString("metadata", metadata.toJson().toString())
                            .putLong("last_check", metadata.checkedAt);
                    for (Map.Entry<String, String> e : etags.entrySet()) {
                        editor.putString(e.getKey(), e.getValue());
                    }
                    editor.apply();
                    // A notification failure (permission revoked
                    // mid-check, OEM NotificationManager error)
                    // must not fail the whole check: it previously
                    // landed in the catch below, turning a
                    // successful fresh check into an error result
                    // that also blocked auto-install for that round.
                    try { notifyIfNewer(metadata); }
                    catch (Throwable ignored) { }
                    result = new Result(metadata, false, null);
                }
            } catch (Throwable exception) {
                Metadata cached = allowCacheFallback ? readCachedMetadata() : null;
                result = new Result(cached, cached != null, exception.getMessage() == null ? "Could not check for updates." : exception.getMessage());
            }
            List<Callback> callbacks;
            List<Callback> forced;
            boolean forcedAllowCache;
            synchronized (pendingCheckCallbacks) {
                callbacks = new ArrayList<>(pendingCheckCallbacks);
                pendingCheckCallbacks.clear();
                forced = new ArrayList<>(pendingForceCallbacks);
                pendingForceCallbacks.clear();
                forcedAllowCache = pendingForceAllowCache;
                pendingForceAllowCache = false;
                checkInFlight = false;
            }
            for (Callback pending : callbacks) callbackOnMain(pending, result);
            if (!forced.isEmpty()) startCheck(forced, forcedAllowCache, true);
        });
    }

    public Metadata getCachedMetadata() { return readCachedMetadata(); }
    public long getLastCheck() { return prefs.getLong("last_check", 0L); }
    public String getInstalledVersionName() {
        try { return installedPackageInfo().versionName == null ? "Unknown" : installedPackageInfo().versionName; }
        catch (Exception ignored) { return "Unknown"; }
    }
    public long getInstalledVersionCode() {
        try { return versionCode(installedPackageInfo()); } catch (Exception ignored) { return 0L; }
    }

    private static boolean autoInstallInFlight;
    // One download+verify+install at a time across the automatic
    // path and the manual Updates screen. INSTALL_LOCK alone only
    // serialised them: a manual tap during an automatic download
    // (or after re-entering the screen) queued a second full
    // download and a second installer prompt for the same release.
    // The second caller gets an immediate "already in progress"
    // result instead.
    private static boolean downloadInFlight;
    static final String DOWNLOAD_IN_PROGRESS_ERROR =
            "An update download is already in progress. Wait for "
                    + "it to finish, then check here again if "
                    + "Android still needs your confirmation.";

    public static boolean isDownloadInFlight() {
        synchronized (UpdateManager.class) { return downloadInFlight; }
    }

    private static boolean claimDownload() {
        synchronized (UpdateManager.class) {
            if (downloadInFlight) return false;
            downloadInFlight = true;
            return true;
        }
    }

    private static void releaseDownload() {
        synchronized (UpdateManager.class) { downloadInFlight = false; }
    }

    /** One-time "install unknown apps" permission (API 26+). */
    public boolean canInstallPackages() {
        try {
            return Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                    || context.getPackageManager()
                            .canRequestPackageInstalls();
        } catch (Exception ignored) {
            return false;
        }
    }

    private Intent installPermissionSettingsIntent() {
        Intent intent = new Intent(
                android.provider.Settings
                        .ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.getPackageName()));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

    /** Opens the per-app install-permission Settings screen.
     *  Returns false only when starting it throws. A background
     *  activity launch blocked by Android 10+ restrictions does
     *  NOT throw: it is silently dropped, so callers on an
     *  automatic (possibly backgrounded) path must also post
     *  {@link #notifyInstallPermissionNeeded} and never treat a
     *  true return as proof the user saw the screen. */
    public boolean openInstallPermissionSettings() {
        try {
            context.startActivity(
                    installPermissionSettingsIntent());
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Tap-to-open install-permission notification. The automatic
     *  permission ask runs in an async check callback: by the
     *  time it fires the user may have backgrounded the app, and
     *  the direct Settings launch is then silently BAL-blocked
     *  while the once-per-tag asked stamp persisted, so automatic
     *  update never asked again for that release. A notification
     *  tap is a user action and is never BAL-blocked (same reason
     *  InstallResultReceiver posts its confirm notification). */
    private void notifyInstallPermissionNeeded(String tag) {
        notifyTapToOpen(
                InstallResultReceiver.PERMISSION_NOTIFICATION_ID,
                installPermissionSettingsIntent(),
                "Allow Mukuyu to install its update",
                "Update " + (tag == null ? "" : tag)
                        + " is available. Tap, allow \"Install "
                        + "unknown apps\" once, and updates then "
                        + "install over the existing app; your "
                        + "data is kept.");
    }

    /** Shared HIGH-channel tap-to-open notification for the two
     *  installer handoffs Android may silently BAL-block (install
     *  permission Settings, system-installer fallback). */
    private void notifyTapToOpen(int notificationId, Intent open,
            String title, String text) {
        try {
            NotificationManager manager = (NotificationManager)
                    context.getSystemService(
                            Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                        new NotificationChannel(
                                InstallResultReceiver.CHANNEL_ID,
                                "App updates",
                                NotificationManager
                                        .IMPORTANCE_HIGH));
            }
            int flags = android.app.PendingIntent
                    .FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= android.app.PendingIntent.FLAG_IMMUTABLE;
            }
            android.app.PendingIntent tap = android.app
                    .PendingIntent.getActivity(context,
                            notificationId, open, flags);
            Notification.Builder builder =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            ? new Notification.Builder(context,
                                    InstallResultReceiver
                                            .CHANNEL_ID)
                            : new Notification.Builder(context);
            manager.notify(notificationId, builder
                    .setSmallIcon(android.R.drawable
                            .stat_sys_download_done)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle()
                            .bigText(text))
                    .setContentIntent(tap)
                    .setAutoCancel(true)
                    .setPriority(Notification.PRIORITY_HIGH)
                    .build());
        } catch (Exception ignored) {
            // Direct startActivity attempt still runs.
        }
    }

    private void cancelUpdateNotification(int notificationId) {
        try {
            NotificationManager manager = (NotificationManager)
                    context.getSystemService(
                            Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.cancel(notificationId);
        } catch (Exception ignored) { }
    }

    /**
     * Fully automatic self-update: check, and if a newer signed
     * release exists download, verify (SHA-256 + package + signing
     * certificate + newer versionCode) and install it via
     * PackageInstaller, preserving all app data (same package and
     * certificate, install-over). Android limits: the one-time
     * "install unknown apps" permission must be granted once, and
     * if this app is not yet installer of record Android may show
     * one confirmation dialog (handled by InstallResultReceiver).
     * Same tag is handed to the installer at most once per day;
     * a failed download/verify retries after a short cooldown.
     */
    public void autoUpdateIfAvailable() {
        checkForUpdates(true, result -> {
            Metadata metadata = result == null ? null : result.metadata;
            boolean canInstall = canInstallPackages();
            // One pure decision for the whole fallback matrix:
            // stale-cache check, cooldowns, permission denied
            // (ask once per tag, no attempt stamp, manual screen
            // remains recovery), or install. See UpdaterUtils.
            UpdaterUtils.AutoUpdateAction action =
                    UpdaterUtils.autoUpdateAction(
                            metadata != null,
                            result != null && result.error != null,
                            metadata != null
                                    && UpdaterUtils.isUpdateAvailable(
                                            metadata.tag,
                                            getInstalledVersionName(),
                                            getInstalledVersionCode()),
                            canInstall,
                            metadata == null ? null : metadata.tag,
                            prefs.getString("auto_attempted_tag", ""),
                            prefs.getLong("auto_attempted_at", 0L),
                            prefs.getString("auto_failed_tag", ""),
                            prefs.getLong("auto_failed_at", 0L),
                            prefs.getString("auto_pending_tag", ""),
                            prefs.getLong("auto_pending_at", 0L),
                            prefs.getString(
                                    "install_permission_asked_tag", ""),
                            System.currentTimeMillis());
            if (action == UpdaterUtils.AutoUpdateAction.NO_UPDATE
                    || action == UpdaterUtils.AutoUpdateAction.WAIT) {
                return;
            }
            if (action == UpdaterUtils.AutoUpdateAction
                    .ASK_INSTALL_PERMISSION) {
                prefs.edit().putString(
                        "install_permission_asked_tag",
                        metadata.tag).apply();
                // Notification first: the direct launch below is
                // silently BAL-blocked if the user backgrounded
                // the app during the check, and the asked stamp
                // above would otherwise suppress every later ask
                // for this tag with nothing ever shown.
                notifyInstallPermissionNeeded(metadata.tag);
                if (!openInstallPermissionSettings()) {
                    // Settings never opened, so this tag was not
                    // really "asked": clear the stamp or automatic
                    // update stays blocked for this release.
                    prefs.edit().remove(
                            "install_permission_asked_tag").apply();
                }
                return;
            }
            // Permission is granted now: the tap-to-allow
            // notification (if still showing) is stale.
            cancelUpdateNotification(InstallResultReceiver
                    .PERMISSION_NOTIFICATION_ID);
            synchronized (UpdateManager.class) {
                if (autoInstallInFlight) return;
                autoInstallInFlight = true;
            }
            // Record the attempt only once the verified APK has
            // actually been handed to PackageInstaller. Recording
            // it before the download meant one transient network
            // failure (or process death mid-download) blocked this
            // release for 24h; a download/verify failure instead
            // gets a short cooldown (see UpdaterUtils). A declined
            // confirmation is throttled by InstallResultReceiver
            // writing the same attempted stamp.
            downloadAndInstall(metadata, new Callback() {
                @Override public void onResult(Result r) {
                    synchronized (UpdateManager.class) {
                        autoInstallInFlight = false;
                    }
                    if (r != null && r.error == null) {
                        // Do NOT stamp the 24h attempt throttle on
                        // commit: commit only means the session was
                        // handed to Android. When user confirmation
                        // is still required and that dialog/notification
                        // is never seen (background-launch block,
                        // screen off), stamping here blocked every
                        // retry for a day and presented as "cannot
                        // update the existing app". InstallResultReceiver
                        // stamps the throttle only on a real installer
                        // failure/decline; success replaces the app.
                        // The short pending-confirmation cooldown
                        // is stamped in downloadAndInstall at the
                        // commit/fallback handoff itself.
                        prefs.edit().remove("last_install_error")
                                .remove("last_install_error_at")
                                .apply();
                    } else if (r != null
                            && DOWNLOAD_IN_PROGRESS_ERROR.equals(r.error)) {
                        // A manual download is already doing this
                        // work: not a failure, no cooldown stamp.
                    } else {
                        android.util.Log.w("MukuyuUpdate",
                                "Auto-update download failed: "
                                        + (r == null ? "no result"
                                                : r.error));
                        prefs.edit().putString("auto_failed_tag",
                                        metadata.tag)
                                .putLong("auto_failed_at",
                                        System.currentTimeMillis())
                                .apply();
                    }
                }
            });
        });
    }
