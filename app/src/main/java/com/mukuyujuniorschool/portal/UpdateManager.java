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
    private static final String CHANNEL_ID = "app_updates";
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
            if (result == null || result.metadata == null) return;
            // Never auto-install from the stale-cache fallback: if the
            // fresh check failed (offline API, rate limit, yanked
            // release) result.metadata is however old the cache is,
            // and silently installing a superseded/yanked build is
            // worse than waiting for the next successful check. The
            // manual Updates screen may still offer cached metadata.
            if (result.error != null) return;
            Metadata metadata = result.metadata;
            if (!UpdaterUtils.isUpdateAvailable(metadata.tag,
                    getInstalledVersionName(),
                    getInstalledVersionCode())) return;
            synchronized (UpdateManager.class) {
                if (autoInstallInFlight) return;
                if (!UpdaterUtils.shouldAutoInstall(metadata.tag,
                        prefs.getString("auto_attempted_tag", ""),
                        prefs.getLong("auto_attempted_at", 0L),
                        prefs.getString("auto_failed_tag", ""),
                        prefs.getLong("auto_failed_at", 0L),
                        System.currentTimeMillis())) return;
                autoInstallInFlight = true;
            }
            // Permission gate BEFORE recording an attempt: if the
            // user grants it and returns, this same tag must install
            // immediately, not be blocked for 24h by an attempt that
            // never downloaded anything. Ask once per release tag,
            // not once ever (a declined first release must not
            // permanently disable automatic updates).
            boolean canInstall;
            try {
                canInstall = Build.VERSION.SDK_INT
                        < Build.VERSION_CODES.O
                        || context.getPackageManager()
                                .canRequestPackageInstalls();
            } catch (Exception exception) {
                // Never leave autoInstallInFlight latched: that
                // would silently disable auto-update until the
                // process dies.
                synchronized (UpdateManager.class) {
                    autoInstallInFlight = false;
                }
                return;
            }
            if (!canInstall) {
                synchronized (UpdateManager.class) {
                    autoInstallInFlight = false;
                }
                if (!metadata.tag.equals(prefs.getString(
                        "install_permission_asked_tag", ""))) {
                    prefs.edit().putString(
                            "install_permission_asked_tag",
                            metadata.tag).apply();
                    Intent intent = new Intent(
                            android.provider.Settings
                                    .ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:"
                                    + context.getPackageName()));
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try { context.startActivity(intent); }
                    catch (Exception ignored) {
                        // The settings screen never opened, so this
                        // tag was not really "asked": clear the stamp
                        // or auto-update stays blocked for this
                        // release with no way to grant permission.
                        prefs.edit().remove(
                                "install_permission_asked_tag").apply();
                    }
                }
                return;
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
                        prefs.edit().remove("last_install_error")
                                .apply();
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

    public void downloadAndInstall(Metadata metadata, Callback callback) {
        if (metadata == null || !UpdaterUtils.validMetadata(API_URL, metadata.tag, metadata.apkUrl, metadata.checksumUrl)) {
            callbackOnMain(callback, new Result(null, false, "Release metadata is incomplete or not HTTPS.")); return;
        }
        // Gate on the install permission before spending the
        // user's data on a full APK download: without it the
        // PackageInstaller session can only fail, and that failure
        // also stamped the auto-update throttle for a day. The
        // automatic path asks for the permission itself; the
        // manual Updates screen surfaces this message instead.
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    && !context.getPackageManager()
                            .canRequestPackageInstalls()) {
                // Take the user straight to the one-time toggle
                // instead of only naming it: a manual tap means the
                // app is foreground, so this launch is allowed.
                Intent intent = new Intent(
                        android.provider.Settings
                                .ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:"
                                + context.getPackageName()));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { context.startActivity(intent); }
                catch (Exception ignored) { }
                callbackOnMain(callback, new Result(null, false,
                        "Allow \"Install unknown apps\" for Mukuyu "
                                + "Junior School on the Settings screen "
                                + "that just opened, then return and tap "
                                + "Update again. This is asked once; "
                                + "updates then install over the existing "
                                + "app and keep your data."));
                return;
            }
        } catch (Exception ignored) {
            // If the permission cannot be read, let the installer
            // be the judge rather than blocking the update here.
        }
        executor.execute(() -> {
            // Whole download-verify-install sequence under one lock:
            // the bytes streamed into the PackageInstaller session
            // must be exactly the bytes verifyApk checked, with no
            // concurrent (manual vs auto) run rewriting latest.apk
            // in between.
            synchronized (INSTALL_LOCK) {
                File apk = new File(context.getCacheDir(), "updates/latest.apk");
                try {
                    File parent = apk.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException("Unable to create update cache.");
                    String publishedChecksum = downloadChecksum(
                            metadata.checksumUrl, metadata.apkUrl);
                    downloadFile(metadata.apkUrl, apk, callback);
                    verifyApk(apk, publishedChecksum);
                    try {
                        launchInstaller(apk, metadata.tag);
                    } catch (Exception installerFailure) {
                        // PackageInstaller session itself failed
                        // (OEM installer quirk, stale session): fall
                        // back to the system installer UI over the
                        // same verified bytes via FileProvider
                        // (cache/updates/ is declared in
                        // file_paths.xml). Install-over still
                        // preserves data; Android shows its normal
                        // confirmation. Only if this also fails is
                        // the update reported as failed.
                        android.util.Log.w("MukuyuUpdate",
                                "PackageInstaller failed, falling back "
                                        + "to system installer: "
                                        + installerFailure.getMessage());
                        launchSystemInstaller(apk);
                    }
                    callbackOnMain(callback, new Result(metadata, false, null));
                } catch (Throwable exception) {
                    // Throwable, not Exception: an Error here (e.g.
                    // OOM verifying a large APK) previously killed
                    // the executor thread without ever calling back,
                    // latching autoInstallInFlight for the process
                    // and leaving the manual screen stuck disabled.
                    // Do not leave a partial/oversized/unverified APK
                    // occupying the cache.
                    try { if (apk.exists()) apk.delete(); } catch (Exception ignored) { }
                    callbackOnMain(callback, new Result(null, false, exception.getMessage() == null ? "Update verification failed." : exception.getMessage()));
                }
            }
        });
    }

    /**
     * Fetches release metadata from the Android repository only. Two sources are
     * combined and the highest valid android-v* tag wins, regardless of the website
     * commit named in the release notes:
     *  1. /releases/latest (the workflow publishes with --latest) — small payload.
     *  2. The paginated releases list — covers a stale "latest" marker and more
     *     than 100 published releases, which a single per_page=100 page cannot.
     * Both requests are conditional (ETag): a 304 response does not count against
     * GitHub's unauthenticated rate limit and reuses the cached metadata. If one
     * source fails but the other succeeds, the successful one is used.
     */
    private Metadata fetchMetadata(Metadata cached, boolean forceRefresh, Map<String, String> etags) throws Exception {
        JSONArray candidates = new JSONArray();
        Exception failure = null;
        boolean notModified = false;
        try {
            // A user-requested check must not trust a cached ETag: the GitHub
            // release list can be briefly served through a cache/CDN after a
            // new APK is published, which otherwise makes the app display the
            // previous release as current. Automatic checks retain ETag reuse
            // to avoid exhausting the unauthenticated API quota.
            HttpResponse latest = readUrlConditional(LATEST_API_URL, "etag_latest",
                cached != null && !forceRefresh);
            if (latest.notModified) notModified = true;
            else { candidates.put(new JSONObject(latest.body));
                if (latest.etag != null) etags.put("etag_latest", latest.etag); }
        } catch (Exception exception) { failure = exception; }
        try {
            HttpResponse firstPage = readUrlConditional(API_URL, "etag_releases",
                cached != null && !forceRefresh);
            if (firstPage.notModified) notModified = true;
            else {
                if (firstPage.etag != null) etags.put("etag_releases", firstPage.etag);
                JSONArray page = new JSONArray(firstPage.body);
                for (int i = 0; i < page.length(); i++) {
                    JSONObject item = page.optJSONObject(i);
                    if (item != null) candidates.put(item);
                }
                for (int pageNumber = 2; page.length() == 100 && pageNumber <= MAX_RELEASE_PAGES; pageNumber++) {
                    page = new JSONArray(readUrl(API_URL + "&page=" + pageNumber));
                    for (int i = 0; i < page.length(); i++) {
                        JSONObject item = page.optJSONObject(i);
                        if (item != null) candidates.put(item);
                    }
                }
            }
        } catch (Exception exception) { if (failure == null) failure = exception; }
        JSONObject release = selectLatestValidAndroidRelease(candidates);
        if (failure != null) etags.clear();
        if (release != null) return metadataFromRelease(release);
        if (forceRefresh && notModified) {
            // Defensive retry for proxies that incorrectly return 304 for a
            // release collection after publication. Do not fall back to the
            // stale cached release until this unconditional retry is tried.
            etags.clear();
            return fetchMetadataUnconditionally(etags);
        }
        if (notModified && cached != null) {
            // GitHub confirms nothing changed since the cached metadata was fetched.
            return new Metadata(cached.tag, cached.name, cached.publishedAt, cached.notes,
                cached.apkUrl, cached.checksumUrl, cached.checksum, System.currentTimeMillis());
        }
        if (failure != null) throw failure;
        throw new IOException("No published Android release with valid APK and SHA-256 assets was found.");
    }

    private Metadata fetchMetadataUnconditionally(Map<String, String> etags) throws Exception {
        JSONArray candidates = new JSONArray();
        Exception failure = null;
        try {
            HttpResponse latest = readUrlConditional(LATEST_API_URL, "etag_latest", false);
            candidates.put(new JSONObject(latest.body));
            if (latest.etag != null) etags.put("etag_latest", latest.etag);
        } catch (Exception exception) {
            failure = exception;
        }
        try {
            HttpResponse first = readUrlConditional(API_URL, "etag_releases", false);
            JSONArray page = new JSONArray(first.body);
            if (first.etag != null) etags.put("etag_releases", first.etag);
            for (int i = 0; i < page.length(); i++) {
                JSONObject item = page.optJSONObject(i);
                if (item != null) candidates.put(item);
            }
            for (int pageNumber = 2; page.length() == 100 && pageNumber <= MAX_RELEASE_PAGES; pageNumber++) {
                page = new JSONArray(readUrl(API_URL + "&page=" + pageNumber));
                for (int i = 0; i < page.length(); i++) {
                    JSONObject item = page.optJSONObject(i);
                    if (item != null) candidates.put(item);
                }
            }
        } catch (Exception exception) {
            if (failure == null) failure = exception;
        }
        JSONObject release = selectLatestValidAndroidRelease(candidates);
        if (failure != null) etags.clear();
        if (release != null) return metadataFromRelease(release);
        if (failure != null) throw failure;
        throw new IOException("No published Android release with valid APK and SHA-256 assets was found.");
    }

    private Metadata metadataFromRelease(JSONObject release) {
        String tag = release.optString("tag_name");
        String[] assetUrls = releaseAssetUrls(release);
        return new Metadata(tag, release.optString("name", tag), release.optString("published_at"),
            release.optString("body"), assetUrls[0], assetUrls[1], "", System.currentTimeMillis());
    }

    // Package-private for unit tests.
    static String[] releaseAssetUrls(JSONObject release) {
        String apkUrl = null, checksumUrl = null;
        JSONArray assets = release == null ? null : release.optJSONArray("assets");
        if (assets != null) for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i); if (asset == null) continue;
            String name = asset.optString("name"); String url = asset.optString("browser_download_url");
            if (name.equals("Mukuyu-Junior-School.apk")) {
                // The published universal APK always wins. Taking
                // the last .apk in the array meant any extra APK
                // asset (debug/split build) uploaded after it was
                // downloaded instead, then rejected by the
                // signature check on every auto-update attempt.
                apkUrl = url;
            } else if (apkUrl == null
                    && name.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                apkUrl = url;
            }
            if (name.equalsIgnoreCase("SHA256SUMS.txt")) checksumUrl = url;
        }
        return new String[]{apkUrl, checksumUrl};
    }

    /** GitHub's releases endpoint is not guaranteed to return semantic-version order. */
    static JSONObject selectLatestAndroidRelease(JSONArray releases) {
        JSONObject release = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject candidate = releases.optJSONObject(i);
            if (candidate == null || candidate.optBoolean("draft") || candidate.optBoolean("prerelease")) continue;
            String candidateTag = candidate.optString("tag_name");
            if (!candidateTag.startsWith("android-v")) continue;
            if (release == null || UpdaterUtils.compareVersions(candidateTag, release.optString("tag_name")) > 0) release = candidate;
        }
        return release;
    }

    /**
     * Highest published android-v* release that actually carries a valid APK and
     * SHA256SUMS.txt asset. A newer release with missing/invalid assets no longer
     * fails the whole check and hides every older valid release behind the cache.
     */
    static JSONObject selectLatestValidAndroidRelease(JSONArray releases) {
        JSONObject release = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject candidate = releases.optJSONObject(i);
            if (candidate == null || candidate.optBoolean("draft") || candidate.optBoolean("prerelease")) continue;
            String candidateTag = candidate.optString("tag_name");
            if (!candidateTag.startsWith("android-v")) continue;
            String[] assetUrls = releaseAssetUrls(candidate);
            if (!UpdaterUtils.validMetadata(API_URL, candidateTag, assetUrls[0], assetUrls[1])) continue;
            if (release == null || UpdaterUtils.compareVersions(candidateTag, release.optString("tag_name")) > 0) release = candidate;
        }
        return release;
    }

    private String downloadChecksum(String checksumUrl, String apkUrl)
            throws Exception {
        String text = readUrl(checksumUrl);
        String apkName = apkUrl.substring(apkUrl.lastIndexOf('/') + 1);
        String checksum = UpdaterUtils.parseChecksum(text, apkName);
        if (checksum == null) {
            throw new IOException(
                    "Published SHA-256 checksum was not found.");
        }
        return checksum;
    }

    private void verifyApk(File apk, String expectedChecksum) throws Exception {
        try (InputStream input = new BufferedInputStream(new FileInputStream(apk))) {
            if (!UpdaterUtils.checksumMatches(input, expectedChecksum)) throw new SecurityException("APK SHA-256 verification failed.");
        }
        PackageManager pm = context.getPackageManager();
        PackageInfo candidate = pm.getPackageArchiveInfo(apk.getAbsolutePath(), PackageManager.GET_SIGNING_CERTIFICATES | PackageManager.GET_SIGNATURES);
        if (candidate == null || !context.getPackageName().equals(candidate.packageName)) throw new SecurityException("Downloaded APK package name is not this app (expected " + context.getPackageName() + ", got " + (candidate == null ? "unreadable APK" : candidate.packageName) + ").");
        PackageInfo installed = installedPackageInfo();
        if (versionCode(candidate) <= versionCode(installed)) throw new SecurityException("Downloaded APK is not a newer version (installed code " + versionCode(installed) + ", downloaded code " + versionCode(candidate) + "). Android cannot install an older/equal build over the existing app.");
        if (!sameSigningCertificate(installed, candidate)) throw new SecurityException("Downloaded APK signing certificate does not match this app. Android cannot install over a differently-signed build; that installed build would have to be uninstalled first (which erases its local data).");
    }

    private boolean sameSigningCertificate(PackageInfo first, PackageInfo second) throws CertificateEncodingException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (first.signingInfo == null || second.signingInfo == null) return false;
            return MessageDigest.isEqual(cert(first.signingInfo.getApkContentsSigners()), cert(second.signingInfo.getApkContentsSigners()));
        }
        return MessageDigest.isEqual(cert(first.signatures), cert(second.signatures));
    }

    private byte[] cert(android.content.pm.Signature[] signatures) throws CertificateEncodingException {
        if (signatures == null || signatures.length == 0) throw new CertificateEncodingException("Missing signing certificate");
        return signatures[0].toByteArray();
    }

    private void launchInstaller(File apk, String tag)
            throws IOException {
        // Streaming the APK into the session + fsync is tens of MB
        // of IO: it must never run on the main thread (ANR). The
        // only caller is downloadAndInstall's executor; fail loudly
        // rather than freeze the UI if that ever changes.
        if (android.os.Looper.myLooper()
                == android.os.Looper.getMainLooper()) {
            throw new IOException(
                    "Installer must run off the main thread.");
        }
        // PackageInstaller session (install-over, data preserved).
        // USER_ACTION_NOT_REQUIRED is honoured when Android allows
        // it (app is installer of record); otherwise the system
        // sends STATUS_PENDING_USER_ACTION to InstallResultReceiver
        // for a single confirmation.
        PackageInstaller installer =
                context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(
                        PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams
                    .USER_ACTION_NOT_REQUIRED);
        }
        int sessionId = installer.createSession(params);
        boolean committed = false;
        PackageInstaller.Session session = null;
        try {
            session = installer.openSession(sessionId);
            try (InputStream in = new BufferedInputStream(
                    new FileInputStream(apk));
                 java.io.OutputStream out = session.openWrite(
                         "mukuyu-update", 0, apk.length())) {
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                }
                session.fsync(out);
            }
            Intent resultIntent = new Intent(context,
                    InstallResultReceiver.class)
                    .setAction(InstallResultReceiver.ACTION)
                    .putExtra(InstallResultReceiver.EXTRA_TAG, tag);
            int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) {
                flags |= android.app.PendingIntent.FLAG_MUTABLE;
            }
            android.app.PendingIntent pending =
                    android.app.PendingIntent.getBroadcast(
                            context, sessionId, resultIntent, flags);
            session.commit(pending.getIntentSender());
            committed = true;
        } finally {
            if (session != null) session.close();
            if (!committed) {
                // Abandon, don't just close: a closed-but-uncommitted
                // session keeps its staged APK copy on disk, so
                // repeated failed auto-installs would accumulate
                // staged sessions and fill storage.
                try { installer.abandonSession(sessionId); }
                catch (Exception ignored) { }
            }
        }
    }

    private void launchSystemInstaller(File apk) {
        Uri uri = FileProvider.getUriForFile(context,
                context.getPackageName() + ".fileprovider", apk);
        Intent intent = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri,
                        "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        context.startActivity(intent);
    }

    /** Last PackageInstaller failure, for the Updates screen. */
    public String getLastInstallError() {
        return prefs.getString("last_install_error", null);
    }

    private static final class HttpResponse {
        final String body;
        final boolean notModified;
        final String etag;
        HttpResponse(String body, boolean notModified) { this(body, notModified, null); }
        HttpResponse(String body, boolean notModified, String etag) {
            this.body = body; this.notModified = notModified; this.etag = etag;
        }
    }

    private String readUrl(String address) throws Exception {
        String body = readUrlConditional(address, null, false).body;
        if (body == null) throw new IOException("Empty response from GitHub.");
        return body;
    }

    /**
     * GET with an optional stored ETag. A 304 (not modified) response does not count
     * against GitHub's unauthenticated primary rate limit, unlike the unconditional
     * requests the updater previously made on every launch. Rate-limit responses are
     * reported with their reset time instead of a bare HTTP status.
     */
    private HttpResponse readUrlConditional(String address, String etagPreferenceKey, boolean useStoredEtag) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS); connection.setReadTimeout(READ_TIMEOUT_MS); connection.setRequestProperty("Accept", "application/vnd.github+json"); connection.setRequestProperty("User-Agent", "MukuyuSchoolAndroidUpdater");
        if (useStoredEtag && etagPreferenceKey != null) {
            String etag = prefs.getString(etagPreferenceKey, null);
            if (etag != null && !etag.isEmpty()) connection.setRequestProperty("If-None-Match", etag);
        }
        try {
            int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_NOT_MODIFIED) return new HttpResponse(null, true);
            if (status == 403 || status == 429) {
                String remaining = connection.getHeaderField("X-RateLimit-Remaining");
                if (status == 429 || "0".equals(remaining)) {
                    long reset = 0L;
                    try { reset = Long.parseLong(connection.getHeaderField("X-RateLimit-Reset")); }
                    catch (Exception ignored) { }
                    throw new IOException(UpdaterUtils.rateLimitMessage(reset, System.currentTimeMillis()));
                }
            }
            if (status < 200 || status >= 300) throw new IOException("GitHub returned HTTP " + status);
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[32 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (output.size() + count > MAX_METADATA_BYTES) {
                        throw new IOException("Update metadata is unexpectedly large.");
                    }
                    output.write(buffer, 0, count);
                }
                // Returned, not persisted here: caller commits it
                // only with successfully parsed+persisted metadata.
                String etag = etagPreferenceKey == null ? null
                        : connection.getHeaderField("ETag");
                return new HttpResponse(output.toString(StandardCharsets.UTF_8.name()),
                        false, etag == null || etag.isEmpty() ? null : etag);
            }
        } finally { connection.disconnect(); }
    }

    private void downloadFile(String address, File target, Callback callback) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection(); connection.setConnectTimeout(CONNECT_TIMEOUT_MS); connection.setReadTimeout(READ_TIMEOUT_MS); connection.setRequestProperty("User-Agent", "MukuyuSchoolAndroidUpdater");
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) throw new IOException("APK download returned HTTP " + connection.getResponseCode());
            long total = connection.getContentLengthLong(), downloaded = 0;
            if (total > MAX_APK_BYTES) throw new IOException("Update APK is unexpectedly large.");
            try (InputStream input = new BufferedInputStream(connection.getInputStream()); FileOutputStream output = new FileOutputStream(target)) {
                byte[] buffer = new byte[64 * 1024]; int count;
                while ((count = input.read(buffer)) != -1) {
                    downloaded += count;
                    // Content-Length can lie or be absent; enforce
                    // the cap on bytes actually received.
                    if (downloaded > MAX_APK_BYTES) throw new IOException("Update APK is unexpectedly large.");
                    output.write(buffer, 0, count); callback.onProgress(downloaded, total);
                }
            }
        } finally { connection.disconnect(); }
    }

    private PackageInfo installedPackageInfo() throws PackageManager.NameNotFoundException { return context.getPackageManager().getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES | PackageManager.GET_SIGNATURES); }
    private long versionCode(PackageInfo info) { return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode; }
    private Metadata readCachedMetadata() { try { String value = prefs.getString("metadata", null); return value == null ? null : Metadata.fromJson(value); } catch (Exception ignored) { return null; } }
    private void callbackOnMain(Callback callback, Result result) { android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper()); handler.post(() -> callback.onResult(result)); }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_DEFAULT);
            NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE); if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private void notifyIfNewer(Metadata metadata) {
        if (!UpdaterUtils.isUpdateAvailable(metadata.tag, getInstalledVersionName(), getInstalledVersionCode())) return;
        if (metadata.tag.equals(prefs.getString("notified_tag", ""))) return;
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        Intent contentIntent = new Intent(context, UpdatesActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        android.app.PendingIntent pendingIntent = android.app.PendingIntent.getActivity(
            context, 4107, contentIntent,
            Build.VERSION.SDK_INT >= 23
                ? android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE
                : android.app.PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(context, CHANNEL_ID) : new Notification.Builder(context);
        Notification notification = builder.setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Mukuyu app update available")
            .setContentText("Version " + metadata.tag + " is ready to review.")
            .setContentIntent(pendingIntent).setAutoCancel(true).build();
        manager.notify(4107, notification);
        prefs.edit().putString("notified_tag", metadata.tag).apply();
    }
}
