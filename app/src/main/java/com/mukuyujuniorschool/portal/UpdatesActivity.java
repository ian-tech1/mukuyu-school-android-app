package com.mukuyujuniorschool.portal;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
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
import android.widget.Toast;
import java.text.DateFormat;
import java.util.Date;

public class UpdatesActivity extends Activity {
    private static final int REQUEST_NOTIFICATIONS = 7001;
    private UpdateManager manager;
    private TextView status, installed, latest, releaseDate, notes, lastCheck;
    private ProgressBar progress;
    private Button check, updateNow;
    private UpdateManager.Metadata metadata;
    private ConnectivityManager.NetworkCallback networkCallback;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); setContentView(R.layout.activity_updates);
        manager = new UpdateManager(this);
        status = findViewById(R.id.update_status); installed = findViewById(R.id.installed_version); latest = findViewById(R.id.latest_version);
        releaseDate = findViewById(R.id.release_date); notes = findViewById(R.id.release_notes); lastCheck = findViewById(R.id.last_check); progress = findViewById(R.id.update_progress);
        check = findViewById(R.id.check_updates); updateNow = findViewById(R.id.update_now);
        findViewById(R.id.update_later).setOnClickListener(v -> finish());
        check.setOnClickListener(v -> checkForUpdates(true)); updateNow.setOnClickListener(v -> download());
        showCached(); checkForUpdates(false);
        requestNotificationPermissionSafely();
    }

    private void showCached() { metadata = manager.getCachedMetadata(); render(metadata, metadata == null ? "No cached release information." : "Showing cached release information while checking; it may not be the latest."); }
    private void checkForUpdates(boolean forceRefresh) {
        if (!isNetworkAvailable()) { status.setText("Offline. Cached release information is shown when available and may not be the latest."); return; }
        check.setEnabled(false); status.setText("Checking GitHub Releases securely…");
        manager.checkForUpdates(true, forceRefresh, result -> {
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
            } else { status.setText("Could not check for updates. " + result.error); }
        });
    }
    private boolean updateAvailable() { return metadata != null && UpdaterUtils.isUpdateAvailable(metadata.tag, manager.getInstalledVersionName(), manager.getInstalledVersionCode()); }
    private String compareStatus() { return updateAvailable() ? "A newer release is available." : "This app is up to date."; }
    private void render(UpdateManager.Metadata value, String message) {
        installed.setText("Installed version: " + manager.getInstalledVersionName() + " (code " + manager.getInstalledVersionCode() + ")");
        if (value == null) { latest.setText("Latest version: Unknown"); releaseDate.setText("Release date: Unknown"); notes.setText(""); updateNow.setEnabled(false); }
        else { latest.setText("Latest version: " + value.tag); releaseDate.setText("Release date: " + (TextUtils.isEmpty(value.publishedAt) ? "Unknown" : value.publishedAt)); notes.setText(TextUtils.isEmpty(value.notes) ? "No release notes provided." : "Release notes:\n" + value.notes); updateNow.setEnabled(UpdaterUtils.isUpdateAvailable(value.tag, manager.getInstalledVersionName(), manager.getInstalledVersionCode())); }
        status.setText(message); long checked = manager.getLastCheck(); lastCheck.setText(checked == 0 ? "Last check: Never" : "Last check: " + DateFormat.getDateTimeInstance().format(new Date(checked)));
    }
    private void download() {
        if (metadata == null) return; updateNow.setEnabled(false); check.setEnabled(false); progress.setVisibility(View.VISIBLE); progress.setProgress(0); status.setText("Downloading and verifying update…");
        manager.downloadAndInstall(metadata, new UpdateManager.Callback() { @Override public void onProgress(long done, long total) { runOnUiThread(() -> { if (total > 0) progress.setProgress((int) Math.min(100, done * 100 / total)); }); } @Override public void onResult(UpdateManager.Result result) { check.setEnabled(true); progress.setVisibility(View.GONE); if (result.error != null) { status.setText(result.error); updateNow.setEnabled(true); } else status.setText("Verified. Android installer opened for your confirmation."); } });
    }
    private void requestNotificationPermissionSafely() { if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS); }
    private boolean isNetworkAvailable() { ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE); if (cm == null) return false; Network n = cm.getActiveNetwork(); android.net.NetworkCapabilities c = n == null ? null : cm.getNetworkCapabilities(n); return c != null && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET); }
    @Override protected void onStart() { super.onStart(); ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE); if (cm != null && Build.VERSION.SDK_INT >= 24) { networkCallback = new ConnectivityManager.NetworkCallback() { @Override public void onAvailable(Network network) { runOnUiThread(() -> checkForUpdates(false)); } }; try { cm.registerDefaultNetworkCallback(networkCallback); } catch (Exception ignored) { } } }
    @Override protected void onStop() { ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE); if (cm != null && networkCallback != null) try { cm.unregisterNetworkCallback(networkCallback); } catch (Exception ignored) { } networkCallback = null; super.onStop(); }
}
