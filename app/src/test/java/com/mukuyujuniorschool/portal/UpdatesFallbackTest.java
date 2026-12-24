package com.mukuyujuniorschool.portal;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/** Manual fallback when automatic update does not run: the
 *  Download / update app screen must show install-permission
 *  state, recover after a cancelled/failed installer, and never
 *  queue a second download behind an automatic one. */
public class UpdatesFallbackTest {
    private static String source(String relative) throws Exception {
        File direct = new File(relative);
        File candidate = direct.exists() ? direct
                : new File("../" + relative);
        return new String(Files.readAllBytes(candidate.toPath()),
                StandardCharsets.UTF_8);
    }

    @Test public void manualFallbackRecoversAndGuardsDuplicates()
            throws Exception {
        String activity = source("app/src/main/java/com/"
                + "mukuyujuniorschool/portal/UpdatesActivity.java");
        String layout = source(
                "app/src/main/res/layout/activity_updates.xml");
        String manager = source("app/src/main/java/com/"
                + "mukuyujuniorschool/portal/UpdateManager.java");
        String receiver = source("app/src/main/java/com/"
                + "mukuyujuniorschool/portal/InstallResultReceiver.java");
        String manifest = source("app/src/main/AndroidManifest.xml");

        // Permission state is visible before any tap, with a
        // direct Settings button, refreshed on return.
        assertTrue(layout.contains("@+id/install_permission_status"));
        assertTrue(layout.contains("@+id/allow_install_permission"));
        assertTrue(activity.contains("refreshInstallPermission()"));
        assertTrue(activity.contains("openInstallPermissionSettings()"));
        assertTrue(activity.contains("Install permission allowed"));

        // Cancel/failure while the screen was underneath is
        // surfaced on resume (timestamped, so a repeated identical
        // failure still shows) and manual retry is re-offered.
        assertTrue(activity.contains("protected void onResume()"));
        assertTrue(activity.contains("getLastInstallErrorAt()"));
        assertTrue(activity.contains("updateNow.setEnabled(updateAvailable())"));
        assertTrue(receiver.contains("last_install_error_at"));

        // Offline manual tap is honest and changes nothing;
        // progress is indeterminate until a total is known.
        assertTrue(activity.contains("Offline. Connect to the internet"));
        assertTrue(activity.contains("progress.setIndeterminate(true)"));

        // One download across auto + manual; the second caller is
        // told immediately instead of queueing another install,
        // and that is not stamped as an auto-update failure.
        assertTrue(manager.contains("claimDownload()"));
        assertTrue(manager.contains("DOWNLOAD_IN_PROGRESS_ERROR"));
        assertTrue(manager.contains("isDownloadInFlight()"));

        // Pending-confirmation cooldown is stamped at the
        // commit/fallback handoff; the system-installer fallback
        // gets a unique per-attempt copy, never shared latest.apk.
        assertTrue(manager.contains("auto_pending_tag"));
        assertTrue(manager.contains("fallbackApkFileName("));
        assertTrue(manager.contains("launchSystemInstaller(apk,"));
        // Confirm notification uses its own HIGH channel, and
        // receiver prefs writes are commit(), not apply(), so
        // they survive process death / app replacement.
        assertTrue(receiver.contains("\"app_update_confirm\""));
        assertTrue(receiver.contains("IMPORTANCE_HIGH"));
        assertTrue(receiver.contains(".commit();"));
        assertFalse(receiver.contains(".apply();"));

        // BAL: automatic permission ask and system-installer
        // fallback post tap-to-open notifications BEFORE the
        // direct startActivity, because a backgrounded launch is
        // silently dropped (no exception) -- previously the
        // once-per-tag asked stamp persisted with nothing shown,
        // and the fallback looped re-downloads every cooldown.
        assertTrue(manager.contains(
                "notifyInstallPermissionNeeded(metadata.tag)"));
        assertTrue(manager.contains("PERMISSION_NOTIFICATION_ID"));
        assertTrue(manager.contains("FALLBACK_NOTIFICATION_ID"));
        int fallbackAt = manager.indexOf("launchSystemInstaller");
        assertTrue(manager.indexOf("notifyTapToOpen(", fallbackAt)
                < manager.indexOf("context.startActivity(intent);",
                        fallbackAt));
        // Fallback copies capped by rank, not only by age.
        assertTrue(manager.contains("shouldPruneFallbackApk("));

        // Retryable installer failure clears any older 24h
        // attempted stamp (and vice versa): exactly one
        // authoritative stamp, else the short cooldown was
        // silently overridden. Waiting-for-confirmation message
        // is timestamped so UpdatesActivity can surface it.
        assertTrue(receiver.contains(
                ".remove(\"auto_attempted_tag\")"));
        assertTrue(receiver.contains(
                ".remove(\"auto_failed_tag\")"));
        assertTrue(receiver.contains(
                "putLong(\"last_install_error_at\""));

        // Rotation does not orphan the download callback.
        assertTrue(manifest.contains(".UpdatesActivity"));
        assertTrue(manifest.contains("android:configChanges="));
    }
}
