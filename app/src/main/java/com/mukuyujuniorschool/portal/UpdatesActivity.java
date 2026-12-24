package com.mukuyujuniorschool.portal;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;
import java.text.DateFormat;
import java.util.Date;

public class UpdatesActivity extends Activity {
    private static final int REQUEST_NOTIFICATIONS = 7001;
    private UpdateManager manager;
    private TextView status, installed, latest, releaseDate, notes, lastCheck;
    private TextView installPermissionStatus;
    private ProgressBar progress;
    private Button check, updateNow, notesToggle, allowInstallPermission;
    private boolean checkInProgress, downloadInProgress;
    private boolean installPermissionWasMissing;
    private long shownInstallErrorAt = -1L;
    private String fullNotes = "";
    private boolean notesExpanded;
    private UpdateManager.Metadata metadata;
    private ConnectivityManager.NetworkCallback networkCallback;
    private final android.os.Handler handler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable downloadStatePoll = new Runnable() {
        @Override public void run() {
            if (!downloadInProgress
                    && !UpdateManager.isDownloadInFlight()
                    && progress.getVisibility() == View.VISIBLE) {
                // Automatic download finished while this screen
                // was open: recover the buttons/status instead
                // of leaving "Downloading…" forever.
                progress.setVisibility(View.GONE);
                check.setEnabled(!checkInProgress);
                updateNow.setEnabled(updateAvailable());
                String error = manager.getLastInstallError();
                long errorAt = manager.getLastInstallErrorAt();
                if (error != null && !error.isEmpty()
                        && errorAt != shownInstallErrorAt) {
                    shownInstallErrorAt = errorAt;
                    status.setText("Last update attempt: " + error);
                } else if (metadata != null) {
                    status.setText(compareStatus()
                            + lastInstallErrorSuffix());
                }
            }
            handler.postDelayed(this, 1000L);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); setContentView(R.layout.activity_updates);
        // Edge-to-edge (targetSdk 35): keep the title below the clock.
        PortalUi.applySystemBarInsets(findViewById(R.id.updates_root));
        PortalUi.restyleText((TextView) findViewById(R.id.updates_eyebrow), 12, 700, BrandTokens.BRASS, false);
        PortalUi.restyleText((TextView) findViewById(R.id.updates_title), 30, 600, BrandTokens.NAVY_HEADING, true);
        PortalUi.restyleText((TextView) findViewById(R.id.release_notes_title), 20, 600, BrandTokens.NAVY_HEADING, true);
        manager = new UpdateManager(this);
        status = findViewById(R.id.update_status); installed = findViewById(R.id.installed_version); latest = findViewById(R.id.latest_version);
        releaseDate = findViewById(R.id.release_date); notes = findViewById(R.id.release_notes); lastCheck = findViewById(R.id.last_check); progress = findViewById(R.id.update_progress);
        check = findViewById(R.id.check_updates); updateNow = findViewById(R.id.update_now);
        installPermissionStatus = findViewById(R.id.install_permission_status);
        allowInstallPermission = findViewById(R.id.allow_install_permission);
        notesToggle = findViewById(R.id.release_notes_toggle);
        notesToggle.setOnClickListener(v -> { notesExpanded = !notesExpanded; renderNotes(); });
        for (TextView view : new TextView[]{status, installed, latest, releaseDate, notes}) PortalUi.restyleText(view, 14, 400, BrandTokens.MUTED_IN_CARD, false);
        PortalUi.restyleText(status, 14, 600, BrandTokens.INK, false);
        PortalUi.restyleText(lastCheck, 12, 400, BrandTokens.MUTED_IN_CARD, false);
        PortalUi.restyleButton(updateNow, true);
        PortalUi.restyleButton(check, false);
        PortalUi.restyleButton((Button) findViewById(R.id.update_later), false);
        PortalUi.restyleButton(notesToggle, false);
        PortalUi.restyleText(installPermissionStatus, 14, 400, BrandTokens.MUTED_IN_CARD, false);
        PortalUi.restyleButton(allowInstallPermission, false);
        allowInstallPermission.setOnClickListener(v -> {
            if (!manager.openInstallPermissionSettings()) {
                status.setText(UpdaterUtils
                        .installPermissionSettingsFailedMessage());
            }
        });
        findViewById(R.id.update_later).setOnClickListener(v -> finish());
        check.setOnClickListener(v -> checkForUpdates(true)); updateNow.setOnClickListener(v -> download());
        shownInstallErrorAt = manager.getLastInstallErrorAt();
        refreshInstallPermission();
        showCached(); checkForUpdates(false);
        // A previous installer failure is appended when the check
        // finishes (see checkForUpdates) instead of overwriting
        // the checking/offline status here.
        requestNotificationPermissionSafely();
    }

    private void showCached() { metadata = manager.getCachedMetadata(); render(metadata, metadata == null ? "No cached release information." : "Showing cached release information while checking; it may not be the latest."); }
    private void checkForUpdates(boolean forceRefresh) {
        if (downloadInProgress || UpdateManager.isDownloadInFlight()) return;
        if (checkInProgress && !forceRefresh) return;
        if (!isNetworkAvailable()) {
            status.setText("Offline. Cached release information is shown when available and may not be the latest."
                    + lastInstallErrorSuffix());
            return;
        }
        checkInProgress = true;
        check.setEnabled(false); status.setText("Checking GitHub Releases securely…");
        manager.checkForUpdates(true, forceRefresh, result -> {
            checkInProgress = false;
            if (isFinishing() || isDestroyed()) return;
            if (downloadInProgress) {
                if (result.isSuccess()) metadata = result.metadata;
                return;
            }
            check.setEnabled(true);
            if (result.isSuccess()) {
                metadata = result.metadata;
                // Cached information after a failed check must never read as
                // "up to date": the latest release may simply not have been seen.
                if (result.fromCache && result.error != null) {
                    render(metadata, "Could not check for updates. " + result.error
                        + " Showing cached release information, which may not be the latest.");
                } else if (result.fromCache) {
                    render(metadata, updateAvailable() ? "A newer release is available."
                        : "This app was up to date at the last successful check. Tap Check for updates to check again now.");
                } else {
                    render(metadata, compareStatus());
                }
            } else { status.setText("Could not check for updates. " + result.error + lastInstallErrorSuffix()); }
            refreshInstallPermission();
        });
    }
    private boolean updateAvailable() { return metadata != null && UpdaterUtils.isUpdateAvailable(metadata.tag, manager.getInstalledVersionName(), manager.getInstalledVersionCode()); }
    private String compareStatus() { return updateAvailable() ? "A newer release is available." : "This app is up to date."; }
    private void render(UpdateManager.Metadata value, String message) {
        installed.setText("Installed version: " + manager.getInstalledVersionName() + " (code " + manager.getInstalledVersionCode() + ")");
        if (value == null) { latest.setText("Latest version: Unknown"); releaseDate.setText("Release date: Unknown"); fullNotes = ""; notesExpanded = false; renderNotes(); updateNow.setEnabled(false); }
        else { latest.setText("Latest version: " + value.tag); releaseDate.setText("Release date: " + friendlyDate(value.publishedAt)); fullNotes = TextUtils.isEmpty(value.notes) ? "" : value.notes.trim(); notesExpanded = false; renderNotes(); updateNow.setEnabled(!downloadInProgress && !UpdateManager.isDownloadInFlight() && UpdaterUtils.manualUpdateOffered(true, UpdaterUtils.isUpdateAvailable(value.tag, manager.getInstalledVersionName(), manager.getInstalledVersionCode()))); }
        status.setText(message + lastInstallErrorSuffix()); long checked = manager.getLastCheck(); lastCheck.setText(checked == 0 ? "Last check: Never" : "Last check: " + DateFormat.getDateTimeInstance().format(new Date(checked)));
    }
    /** Short summary first; the full notes wall is behind the toggle. */
    private void renderNotes() {
        if (fullNotes.isEmpty()) { notes.setText("No release notes provided."); notesToggle.setVisibility(View.GONE); return; }
        String summary = summarise(fullNotes);
        boolean truncated = summary.length() < fullNotes.length();
        notes.setText(notesExpanded ? fullNotes : summary);
        notesToggle.setVisibility(truncated ? View.VISIBLE : View.GONE);
        notesToggle.setText(notesExpanded ? "Show less" : "Show full release notes");
    }
    static String summarise(String text) {
        StringBuilder out = new StringBuilder();
        int lines = 0;
        for (String raw : text.split("\\n")) {
            String line = raw.trim().replaceFirst("^#+\\s*", "").replaceFirst("^[-*]\\s*", "");
            if (line.isEmpty()) continue;
            if (lines > 0) out.append("\n");
            out.append("• ").append(line);
            if (++lines >= 4 || out.length() > 320) break;
        }
        String summary = out.toString();
        return summary.length() > 360 ? summary.substring(0, 357).trim() + "…" : summary;
    }
    private static String friendlyDate(String iso) {
        if (TextUtils.isEmpty(iso)) return "Unknown";
        try {
            java.text.SimpleDateFormat in = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US);
            in.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            return DateFormat.getDateInstance(DateFormat.MEDIUM).format(in.parse(iso.trim()));
        } catch (Exception ignored) { return iso; }
    }
    private void download() {
        if (metadata == null || downloadInProgress) return;
        if (!isNetworkAvailable()) {
            status.setText("Offline. Connect to the internet, then tap Download & install update again. Nothing was changed.");
            return;
        }
        downloadInProgress = true;
        updateNow.setEnabled(false); check.setEnabled(false);
        progress.setVisibility(View.VISIBLE);
        progress.setIndeterminate(true); progress.setProgress(0);
        status.setText("Downloading and verifying update…");
        manager.downloadAndInstall(metadata, new UpdateManager.Callback() {
            @Override public void onProgress(long done, long total) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (total > 0) {
                        progress.setIndeterminate(false);
                        progress.setProgress((int) Math.min(100, done * 100 / total));
                    }
                });
            }
            @Override public void onResult(UpdateManager.Result result) {
                downloadInProgress = false;
                if (isFinishing() || isDestroyed()) return;
                check.setEnabled(true);
                progress.setVisibility(View.GONE);
                refreshInstallPermission();
                if (result.error != null) {
                    status.setText(result.error);
                    // Manual retry is never throttled: re-offer
                    // immediately while a newer release exists.
                    updateNow.setEnabled(updateAvailable());
                } else {
                    // Stay disabled until the user returns from
                    // the Android confirmation; onResume then
                    // re-offers it if it was cancelled/failed.
                    status.setText("Verified. Android installer opened for your confirmation. If you cancelled it, return here and tap Download & install update again.");
                }
            }
        });
    }

    /** Visible one-time permission state, refreshed on return
     *  from Settings instead of only failing after a tap. */
    private void refreshInstallPermission() {
        boolean needed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !manager.canInstallPackages();
        installPermissionStatus.setVisibility(needed ? View.VISIBLE : View.GONE);
        allowInstallPermission.setVisibility(needed ? View.VISIBLE : View.GONE);
        if (needed) {
            installPermissionWasMissing = true;
            installPermissionStatus.setText("Install permission: not allowed yet. Android needs this once before the app can install its own update over the existing app (your data is kept).");
        } else if (installPermissionWasMissing) {
            installPermissionWasMissing = false;
            if (!downloadInProgress && updateAvailable()) {
                status.setText("Install permission allowed. Tap Download & install update.");
                updateNow.setEnabled(true);
            }
        }
    }

    private String lastInstallErrorSuffix() {
        String error = manager.getLastInstallError();
        if (error == null || error.isEmpty()) return "";
        shownInstallErrorAt = manager.getLastInstallErrorAt();
        return "\nLast update attempt: " + error;
    }

    @Override protected void onResume() {
        super.onResume();
        if (manager == null) return;
        handler.removeCallbacks(downloadStatePoll);
        handler.postDelayed(downloadStatePoll, 1000L);
        refreshInstallPermission();
        // Returning from the Android installer confirmation:
        // surface a cancel/failure that happened while this
        // screen was underneath, and re-offer the manual retry
        // (previously Download stayed disabled until re-entry).
        String error = manager.getLastInstallError();
        long errorAt = manager.getLastInstallErrorAt();
        if (error != null && !error.isEmpty()
                && errorAt != shownInstallErrorAt) {
            shownInstallErrorAt = errorAt;
            status.setText("Last update attempt: " + error);
        }
        if (!downloadInProgress && !UpdateManager.isDownloadInFlight()) {
            progress.setVisibility(View.GONE);
            check.setEnabled(!checkInProgress);
            updateNow.setEnabled(updateAvailable());
            if (metadata != null && !updateAvailable()) {
                installed.setText("Installed version: " + manager.getInstalledVersionName() + " (code " + manager.getInstalledVersionCode() + ")");
            }
        } else {
            // An automatic download is running: say so instead
            // of offering a second manual one.
            progress.setVisibility(View.VISIBLE);
            progress.setIndeterminate(true);
            updateNow.setEnabled(false);
            check.setEnabled(false);
            status.setText("Downloading and verifying update…");
        }
    }
    @Override protected void onPause() {
        handler.removeCallbacks(downloadStatePoll);
        super.onPause();
    }
    private void requestNotificationPermissionSafely() { if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS); }
    private boolean isNetworkAvailable() { ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE); if (cm == null) return false; Network n = cm.getActiveNetwork(); android.net.NetworkCapabilities c = n == null ? null : cm.getNetworkCapabilities(n); return c != null && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET); }
    @Override protected void onStart() { super.onStart(); ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE); if (cm != null && Build.VERSION.SDK_INT >= 24) { networkCallback = new ConnectivityManager.NetworkCallback() { @Override public void onAvailable(Network network) { runOnUiThread(() -> { // registerDefaultNetworkCallback fires immediately on every onStart; only re-check when the last check is stale, else returning to this screen flickers status/button for a cached result.
 if (System.currentTimeMillis() - manager.getLastCheck() > 60_000L) checkForUpdates(false); }); } }; try { cm.registerDefaultNetworkCallback(networkCallback); } catch (Exception ignored) { } } }
    @Override protected void onStop() { ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE); if (cm != null && networkCallback != null) try { cm.unregisterNetworkCallback(networkCallback); } catch (Exception ignored) { } networkCallback = null; super.onStop(); }
}
