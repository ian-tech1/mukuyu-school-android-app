package com.mukuyujuniorschool.portal;

import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class UpdaterUtilsTest {
    @Test public void comparesReleaseVersions() { assertTrue(UpdaterUtils.compareVersions("android-v2.0.72.1", "2.0.71.9") > 0); assertTrue(UpdaterUtils.compareVersions("v2.1.0", "2.0.9") > 0); assertEquals(0, UpdaterUtils.compareVersions("1.2", "v1.2.0")); }
    @Test public void selectsHighestAndroidReleaseRegardlessOfGithubOrdering() throws Exception {
        JSONObject selected = UpdateManager.selectLatestAndroidRelease(new JSONArray()
            .put(new JSONObject().put("tag_name", "android-v2.0.8.1"))
            .put(new JSONObject().put("tag_name", "android-v2.0.10.2"))
            .put(new JSONObject().put("tag_name", "android-v9.0.0.0").put("draft", true))
            .put(new JSONObject().put("tag_name", "android-v8.0.0.0").put("prerelease", true)));
        assertEquals("android-v2.0.10.2", selected.optString("tag_name"));
    }
    // Regression: a device on 2.0.128.1 (code 22801) must be offered 2.0.154.1
    // (code 25401) even though both releases name the same website commit. The
    // update decision is based on the Android tag/version code only.
    @Test public void offers154ToInstalled128() {
        assertTrue(UpdaterUtils.compareVersions("android-v2.0.154.1", "2.0.128.1") > 0);
        assertTrue(UpdaterUtils.isUpdateAvailable("android-v2.0.154.1", "2.0.128.1", 22801L));
        assertTrue(UpdaterUtils.isUpdateAvailable("android-v2.0.150.1", "2.0.128.1", 22801L));
        assertFalse(UpdaterUtils.isUpdateAvailable("android-v2.0.128.1", "2.0.128.1", 22801L));
        assertFalse(UpdaterUtils.isUpdateAvailable("android-v2.0.127.1", "2.0.128.1", 22801L));
        assertFalse(UpdaterUtils.isUpdateAvailable(null, "2.0.128.1", 22801L));
        assertEquals(22801L, UpdaterUtils.derivedVersionCode("android-v2.0.128.1"));
        assertEquals(25401L, UpdaterUtils.derivedVersionCode("android-v2.0.154.1"));
        assertEquals(0L, UpdaterUtils.derivedVersionCode("android-v3.1.0"));
        // Higher implied version code alone is enough to offer the update.
        assertTrue(UpdaterUtils.isUpdateAvailable("android-v2.0.128.1", "2.0.128.1", 22800L));
    }
    private JSONObject release(String tag, boolean withAssets) throws Exception {
        JSONObject release = new JSONObject().put("tag_name", tag)
            .put("body", "Website commit: 655e726000000000000000000000000000000000");
        if (withAssets) {
            String base = "https://github.com/" + BuildConfig.UPDATE_REPOSITORY + "/releases/download/" + tag + "/";
            release.put("assets", new JSONArray()
                .put(new JSONObject().put("name", "Mukuyu-Junior-School.apk").put("browser_download_url", base + "Mukuyu-Junior-School.apk"))
                .put(new JSONObject().put("name", "SHA256SUMS.txt").put("browser_download_url", base + "SHA256SUMS.txt")));
        }
        return release;
    }
    @Test public void selectsHighestValidReleaseAcrossPagesAndSkipsBrokenNewerOnes() throws Exception {
        // Simulates candidates merged from /releases/latest plus every list page:
        // 128 on an early page, 154 on a later page, a broken 155 and a draft 156.
        JSONArray candidates = new JSONArray()
            .put(release("android-v2.0.128.1", true))
            .put(release("android-v2.0.154.1", true))
            .put(release("android-v2.0.155.1", false))
            .put(release("android-v2.0.156.1", true).put("draft", true))
            .put(release("android-v2.0.157.1", true).put("prerelease", true));
        JSONObject selected = UpdateManager.selectLatestValidAndroidRelease(candidates);
        assertNotNull(selected);
        assertEquals("android-v2.0.154.1", selected.optString("tag_name"));
        assertTrue(UpdaterUtils.isUpdateAvailable(selected.optString("tag_name"), "2.0.128.1", 22801L));
    }
    @Test public void updaterQueriesAndroidRepositoryOnly() {
        // Derive the expected owner/repo from BuildConfig instead of
        // hard-coding it: app/build.gradle allows -PupdateRepository to
        // override the default, and a hard-coded owner would fail this
        // test in any build that uses the override. The invariant that
        // matters is: the Android app repository, never the website repo.
        assertTrue(BuildConfig.UPDATE_REPOSITORY.endsWith("/mukuyu-school-android-app"));
        assertFalse(BuildConfig.UPDATE_REPOSITORY.endsWith("/mukuyujs"));
        assertEquals("https://api.github.com/repos/" + BuildConfig.UPDATE_REPOSITORY
            + "/releases?per_page=100", UpdateManager.API_URL);
        assertEquals("https://api.github.com/repos/" + BuildConfig.UPDATE_REPOSITORY
            + "/releases/latest", UpdateManager.LATEST_API_URL);
    }
    @Test public void automaticChecksReuseRecentSuccessButManualChecksForce() {
        long now = 1_000_000L;
        assertTrue(UpdaterUtils.shouldReuseCachedCheck(now - 60_000L, now, 15L * 60L * 1000L, false));
        assertFalse(UpdaterUtils.shouldReuseCachedCheck(now - 60_000L, now, 15L * 60L * 1000L, true));
        assertFalse(UpdaterUtils.shouldReuseCachedCheck(now - 16L * 60L * 1000L, now, 15L * 60L * 1000L, false));
        assertFalse(UpdaterUtils.shouldReuseCachedCheck(0L, now, 15L * 60L * 1000L, false));
    }
    @Test public void rateLimitMessageIncludesResetWait() {
        long nowMillis = 1_700_000_000_000L;
        String message = UpdaterUtils.rateLimitMessage(nowMillis / 1000L + 1800L, nowMillis);
        assertTrue(message.contains("rate limit"));
        assertTrue(message.contains("30 minutes"));
        assertTrue(UpdaterUtils.rateLimitMessage(0L, nowMillis).contains("try again later"));
    }
    @Test public void verifiesSha256() throws Exception { byte[] data = "mukuyu".getBytes(StandardCharsets.UTF_8); String checksum = UpdaterUtils.checksumOf(data); assertTrue(UpdaterUtils.checksumMatches(new ByteArrayInputStream(data), checksum)); assertFalse(UpdaterUtils.checksumMatches(new ByteArrayInputStream(data), "0")); }
    @Test public void rejectsInvalidMetadata() {
        String releaseBase = "https://github.com/" + BuildConfig.UPDATE_REPOSITORY + "/releases/download/android-v2.0.1/";
        String apk = releaseBase + "Mukuyu-Junior-School.apk";
        String sums = releaseBase + "SHA256SUMS.txt";
        assertTrue(UpdaterUtils.validMetadata(UpdateManager.API_URL, "android-v2.0.1", apk, sums));
        assertFalse(UpdaterUtils.validMetadata("http://evil", "android-v2.0.1", apk, sums));
        assertFalse(UpdaterUtils.validMetadata(UpdateManager.API_URL, "android-v2.0.1", "https://evil.example/app.apk", sums));
        assertFalse(UpdaterUtils.validMetadata(UpdateManager.API_URL, "android-v2.0.1", "https://github.com/ian-tech1/wrong-repo/releases/download/android-v2.0.1/app.apk", sums));
        // Assets must belong to the named release: a newer tag
        // paired with an older release's APK/checksum is rejected,
        // as are extra path segments and query strings.
        assertFalse(UpdaterUtils.validMetadata(UpdateManager.API_URL, "android-v2.0.2", apk, sums));
        assertFalse(UpdaterUtils.validMetadata(UpdateManager.API_URL, "android-v2.0.1", apk,
            "https://github.com/" + BuildConfig.UPDATE_REPOSITORY + "/releases/download/android-v2.0.2/SHA256SUMS.txt"));
        assertFalse(UpdaterUtils.validMetadata(UpdateManager.API_URL, "android-v2.0.1", releaseBase + "sub/Mukuyu-Junior-School.apk", sums));
        assertFalse(UpdaterUtils.validMetadata(UpdateManager.API_URL, "android-v2.0.1", apk + "?download=1", sums));
        assertFalse(UpdaterUtils.validMetadata(UpdateManager.API_URL, "android-v2.0.1", releaseBase + "Mukuyu-Junior-School.zip", sums));
        assertFalse(UpdaterUtils.validMetadata(UpdateManager.API_URL, "android-v2.0.1", apk, releaseBase + "checksums.txt"));
    }
    @Test public void parseChecksumPicksTheApkEntry() {
        String apkHash = UpdaterUtils.checksumOf("apk".getBytes(StandardCharsets.UTF_8));
        String otherHash = UpdaterUtils.checksumOf("other".getBytes(StandardCharsets.UTF_8));
        // Multi-asset sums file: the APK entry wins wherever it
        // sits; the old parser returned the first line always.
        assertEquals(apkHash, UpdaterUtils.parseChecksum(
            otherHash + "  mapping.txt\n" + apkHash + "  Mukuyu-Junior-School.apk\n",
            "Mukuyu-Junior-School.apk"));
        assertEquals(apkHash, UpdaterUtils.parseChecksum(
            apkHash + " *Mukuyu-Junior-School.apk\n" + otherHash + "  mapping.txt\n",
            "Mukuyu-Junior-School.apk"));
        // Directory prefixes from older sums files still match.
        assertEquals(apkHash, UpdaterUtils.parseChecksum(
            apkHash + "  release-assets/Mukuyu-Junior-School.apk\n",
            "Mukuyu-Junior-School.apk"));
        // Single-entry legacy file is accepted; a multi-entry file
        // with no APK entry is not guessed at.
        assertEquals(otherHash, UpdaterUtils.parseChecksum(
            otherHash + "  something-else.apk\n", "Mukuyu-Junior-School.apk"));
        assertNull(UpdaterUtils.parseChecksum(
            otherHash + "  mapping.txt\n" + apkHash + "  other.apk\n",
            "Mukuyu-Junior-School.apk"));
        assertNull(UpdaterUtils.parseChecksum("not a checksum\n", "Mukuyu-Junior-School.apk"));
        assertNull(UpdaterUtils.parseChecksum(null, "Mukuyu-Junior-School.apk"));
    }
    @Test public void releaseAssetsPreferThePublishedApk() throws Exception {
        String base = "https://github.com/" + BuildConfig.UPDATE_REPOSITORY
            + "/releases/download/android-v2.0.330.1/";
        JSONObject release = new JSONObject().put("assets", new JSONArray()
            .put(new JSONObject().put("name", "app-debug.apk")
                .put("browser_download_url", base + "app-debug.apk"))
            .put(new JSONObject().put("name", "Mukuyu-Junior-School.apk")
                .put("browser_download_url", base + "Mukuyu-Junior-School.apk"))
            .put(new JSONObject().put("name", "app-release.apk")
                .put("browser_download_url", base + "app-release.apk"))
            .put(new JSONObject().put("name", "SHA256SUMS.txt")
                .put("browser_download_url", base + "SHA256SUMS.txt")));
        String[] urls = UpdateManager.releaseAssetUrls(release);
        assertEquals(base + "Mukuyu-Junior-School.apk", urls[0]);
        assertEquals(base + "SHA256SUMS.txt", urls[1]);
    }
    @Test public void installStatusMessagesAreActionable() {
        assertTrue(UpdaterUtils.installStatusMessage(5,
                "INSTALL_FAILED_UPDATE_INCOMPATIBLE")
                .contains("different signing key"));
        assertTrue(UpdaterUtils.installStatusMessage(5,
                "INSTALL_FAILED_UPDATE_INCOMPATIBLE")
                .contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE"));
        assertTrue(UpdaterUtils.installStatusMessage(3, null)
                .contains("offered again"));
        assertTrue(UpdaterUtils.installStatusMessage(6, "")
                .contains("storage"));
        assertTrue(UpdaterUtils.installStatusMessage(1, null)
                .contains("installer failed"));
    }
    @Test public void autoInstallAttemptGate() {
        long now = 1_700_000_000_000L;
        assertTrue(UpdaterUtils.shouldAutoInstall("android-v2.0.330.1", "", 0L, now));
        assertFalse(UpdaterUtils.shouldAutoInstall("android-v2.0.330.1", "android-v2.0.330.1", now - 1000L, now));
        assertTrue(UpdaterUtils.shouldAutoInstall("android-v2.0.330.1", "android-v2.0.330.1", now - 25L*60*60*1000, now));
        assertFalse(UpdaterUtils.shouldAutoInstall(null, "", 0L, now));
        // Download failure: short cooldown only, not 24h.
        assertFalse(UpdaterUtils.shouldAutoInstall("android-v2.0.330.1",
                "", 0L, "android-v2.0.330.1", now - 10L*60*1000, now));
        assertTrue(UpdaterUtils.shouldAutoInstall("android-v2.0.330.1",
                "", 0L, "android-v2.0.330.1", now - 61L*60*1000, now));
        // Installer handoff/declined: still throttled a day.
        assertFalse(UpdaterUtils.shouldAutoInstall("android-v2.0.330.1",
                "android-v2.0.330.1", now - 60L*60*1000,
                "", 0L, now));
        // Stamps for another tag never block.
        assertTrue(UpdaterUtils.shouldAutoInstall("android-v2.0.331.1",
                "android-v2.0.330.1", now,
                "android-v2.0.330.1", now, now));
        // Clock moved backwards after the stamp was written: a
        // future stamp must not block until the clock catches up
        // plus the whole cooldown.
        assertTrue(UpdaterUtils.shouldAutoInstall("android-v2.0.330.1",
                "android-v2.0.330.1", now + 7L*24*60*60*1000,
                "android-v2.0.330.1", now + 7L*24*60*60*1000, now));
    }

    // ---- Auto-update fallback QA matrix ----

    private UpdaterUtils.AutoUpdateAction action(boolean canInstall,
            String attemptedTag, long attemptedAt,
            String failedTag, long failedAt, String askedTag, long now) {
        return UpdaterUtils.autoUpdateAction(true, false, true,
                canInstall, "android-v2.0.330.1",
                attemptedTag, attemptedAt, failedTag, failedAt,
                askedTag, now);
    }

    @Test public void permissionDeniedAsksOncePerTagWithoutCooldown() {
        long now = 1_700_000_000_000L;
        // First sight of this release without permission: ask.
        assertEquals(UpdaterUtils.AutoUpdateAction.ASK_INSTALL_PERMISSION,
                action(false, "", 0L, "", 0L, "", now));
        // Already asked for this tag and declined: no Settings
        // loop; manual Updates screen is the recovery path.
        assertEquals(UpdaterUtils.AutoUpdateAction.WAIT,
                action(false, "", 0L, "", 0L,
                        "android-v2.0.330.1", now));
        // A newer tag asks again (not once-ever).
        assertEquals(UpdaterUtils.AutoUpdateAction.ASK_INSTALL_PERMISSION,
                UpdaterUtils.autoUpdateAction(true, false, true, false,
                        "android-v2.0.331.1", "", 0L, "", 0L,
                        "android-v2.0.330.1", now));
        // Permission denied recorded no attempt/failure stamp, so
        // granting it installs on the very next check.
        assertEquals(UpdaterUtils.AutoUpdateAction.INSTALL,
                action(true, "", 0L, "", 0L,
                        "android-v2.0.330.1", now));
        assertEquals(0L, UpdaterUtils.autoRetryDelayMs(
                UpdaterUtils.AutoRetry.NONE));
        // Manual message names the toggle, the retry tap, and
        // data preservation.
        String message = UpdaterUtils.installPermissionMessage();
        assertTrue(message.contains("Install unknown apps"));
        assertTrue(message.contains(
                "tap Download & install update again"));
        String failed = UpdaterUtils
                .installPermissionSettingsFailedMessage();
        assertTrue(failed.contains("Settings > Apps"));
        assertTrue(failed.contains("Install unknown apps"));
        assertTrue(failed.contains(
                "tap Download & install update again"));
        assertTrue(message.contains("keep your data"));
    }

    @Test public void staleCheckNeverAutoInstallsButManualStillOffers() {
        long now = 1_700_000_000_000L;
        assertEquals(UpdaterUtils.AutoUpdateAction.NO_UPDATE,
                UpdaterUtils.autoUpdateAction(true, true, true, true,
                        "android-v2.0.330.1", "", 0L, "", 0L, "", now));
        assertEquals(UpdaterUtils.AutoUpdateAction.NO_UPDATE,
                UpdaterUtils.autoUpdateAction(false, false, true, true,
                        null, "", 0L, "", 0L, "", now));
        assertEquals(UpdaterUtils.AutoUpdateAction.NO_UPDATE,
                UpdaterUtils.autoUpdateAction(true, false, false, true,
                        "android-v2.0.330.1", "", 0L, "", 0L, "", now));
        // Manual fallback ignores automatic stamps/check failure:
        // cached metadata with a newer tag is still offered, and a
        // manual tap retries immediately after any auto failure.
        assertTrue(UpdaterUtils.manualUpdateOffered(true, true));
        assertFalse(UpdaterUtils.manualUpdateOffered(false, true));
        assertFalse(UpdaterUtils.manualUpdateOffered(true, false));
    }

    @Test public void downloadAndChecksumFailureRetryAfterOneHour() {
        long now = 1_700_000_000_000L;
        long hour = UpdaterUtils.autoRetryDelayMs(
                UpdaterUtils.AutoRetry.DOWNLOAD);
        assertEquals(60L * 60L * 1000L, hour);
        // Inside cooldown: wait. Exactly at expiry: retry.
        assertEquals(UpdaterUtils.AutoUpdateAction.WAIT,
                action(true, "", 0L, "android-v2.0.330.1",
                        now - hour + 1L, "", now));
        assertEquals(UpdaterUtils.AutoUpdateAction.INSTALL,
                action(true, "", 0L, "android-v2.0.330.1",
                        now - hour, "", now));
        // Installer decline/failure: a day, exact boundary too.
        long day = UpdaterUtils.autoRetryDelayMs(
                UpdaterUtils.AutoRetry.INSTALLER);
        assertEquals(24L * hour, day);
        assertEquals(UpdaterUtils.AutoUpdateAction.WAIT,
                action(true, "android-v2.0.330.1", now - day + 1L,
                        "", 0L, "", now));
        assertEquals(UpdaterUtils.AutoUpdateAction.INSTALL,
                action(true, "android-v2.0.330.1", now - day,
                        "", 0L, "", now));
    }

    @Test public void installerPendingActionIsNotFailureOrThrottle() {
        // STATUS_PENDING_USER_ACTION (-1) with a confirm intent:
        // confirm, no retry delay, re-offered if unseen.
        assertEquals(UpdaterUtils.InstallResultAction.CONFIRM,
                UpdaterUtils.installResultAction(-1, true));
        // Pending with no intent can never be confirmed: failure
        // (throttled + surfaced), not a silent re-download loop.
        assertEquals(UpdaterUtils.InstallResultAction.FAILURE,
                UpdaterUtils.installResultAction(-1, false));
        assertTrue(UpdaterUtils.installStatusMessage(-1, null)
                .contains("tap Update"));
        assertEquals(UpdaterUtils.InstallResultAction.SUCCESS,
                UpdaterUtils.installResultAction(0, false));
        for (int status : new int[]{1, 2, 3, 4, 5, 6, 7}) {
            assertEquals(UpdaterUtils.InstallResultAction.FAILURE,
                    UpdaterUtils.installResultAction(status, true));
        }
        assertTrue(UpdaterUtils.installStatusMessage(0, null)
                .contains("installed"));
        assertTrue(UpdaterUtils.installStatusMessage(2, null)
                .contains("Install anyway"));
        assertTrue(UpdaterUtils.installStatusMessage(4, null)
                .contains("downloaded again"));
        assertTrue(UpdaterUtils.installStatusMessage(7, null)
                .contains("incompatible"));
    }

    @Test public void systemInstallerFallbackOnlyForVerifiedBytes() {
        assertTrue(UpdaterUtils.shouldFallbackToSystemInstaller(
                true, true));
        // Download/checksum/signature failure: never any installer.
        assertFalse(UpdaterUtils.shouldFallbackToSystemInstaller(
                false, true));
        assertFalse(UpdaterUtils.shouldFallbackToSystemInstaller(
                true, false));
        assertFalse(UpdaterUtils.shouldFallbackToSystemInstaller(
                false, false));
    }

    @Test public void checksumMismatchAndConflictingSumsAreRejected()
            throws Exception {
        byte[] data = "mukuyu-apk".getBytes(StandardCharsets.UTF_8);
        String good = UpdaterUtils.checksumOf(data);
        String wrong = UpdaterUtils.checksumOf(
                "tampered".getBytes(StandardCharsets.UTF_8));
        assertTrue(UpdaterUtils.checksumMatches(
                new ByteArrayInputStream(data), good.toUpperCase(
                        java.util.Locale.ROOT)));
        assertFalse(UpdaterUtils.checksumMatches(
                new ByteArrayInputStream(data), wrong));
        assertFalse(UpdaterUtils.checksumMatches(
                new ByteArrayInputStream(new byte[0]), good));
        assertFalse(UpdaterUtils.checksumMatches(
                new ByteArrayInputStream(data), null));
        assertFalse(UpdaterUtils.isSha256(good.substring(1)));
        // Duplicate APK entries that disagree: trust neither.
        assertNull(UpdaterUtils.parseChecksum(
                good + "  Mukuyu-Junior-School.apk\n"
                        + wrong + "  Mukuyu-Junior-School.apk\n",
                "Mukuyu-Junior-School.apk"));
        // Duplicate entries that agree (incl. CRLF) still verify.
        assertEquals(good, UpdaterUtils.parseChecksum(
                good + "  Mukuyu-Junior-School.apk\r\n"
                        + good + " *Mukuyu-Junior-School.apk\r\n",
                "Mukuyu-Junior-School.apk"));
    }
    @Test public void pendingConfirmationGate() {
        long now = 1_700_000_000_000L;
        long cooldown = UpdaterUtils.autoRetryDelayMs(
                UpdaterUtils.AutoRetry.PENDING);
        assertEquals(45L * 60L * 1000L, cooldown);
        // Unseen confirmation: no re-download on every foreground
        // inside the cooldown; re-offered at/after expiry.
        assertFalse(UpdaterUtils.shouldAutoInstall("android-v2.0.330.1",
                "", 0L, "", 0L, "android-v2.0.330.1",
                now - cooldown + 1L, now));
        assertTrue(UpdaterUtils.shouldAutoInstall("android-v2.0.330.1",
                "", 0L, "", 0L, "android-v2.0.330.1",
                now - cooldown, now));
        // Pending stamp for another tag, or from the future
        // (clock moved backwards), never blocks.
        assertTrue(UpdaterUtils.shouldAutoInstall("android-v2.0.331.1",
                "", 0L, "", 0L, "android-v2.0.330.1", now, now));
        assertTrue(UpdaterUtils.shouldAutoInstall("android-v2.0.330.1",
                "", 0L, "", 0L, "android-v2.0.330.1",
                now + cooldown, now));
        assertEquals(UpdaterUtils.AutoUpdateAction.WAIT,
                UpdaterUtils.autoUpdateAction(true, false, true, true,
                        "android-v2.0.330.1", "", 0L, "", 0L,
                        "android-v2.0.330.1", now - 1000L, "", now));
        // Manual tap bypasses the pending cooldown entirely.
        assertTrue(UpdaterUtils.manualUpdateOffered(true, true));
    }
    @Test public void fallbackCopyIsUniquePerAttempt() {
        String first = UpdaterUtils.fallbackApkFileName(
                "android-v2.0.330.1", "111-aaa");
        String second = UpdaterUtils.fallbackApkFileName(
                "android-v2.0.330.1", "222-bbb");
        assertEquals("fallback-android-v2.0.330.1-111-aaa.apk", first);
        assertFalse(first.equals(second));
        assertFalse(first.equals("latest.apk"));
        // Hostile/odd tag or token cannot escape the directory.
        assertEquals("fallback-..-..-evil-x.apk",
                UpdaterUtils.fallbackApkFileName("../../evil", "x"));
        assertEquals("fallback-update-attempt.apk",
                UpdaterUtils.fallbackApkFileName(null, null));
        long now = 1_700_000_000_000L;
        long day = 24L * 60L * 60L * 1000L;
        assertTrue(UpdaterUtils.isStaleFallbackApk(first,
                now - day - 1L, now));
        assertFalse(UpdaterUtils.isStaleFallbackApk(first,
                now - day, now));
        assertFalse(UpdaterUtils.isStaleFallbackApk("latest.apk",
                now - 30L * day, now));
        assertFalse(UpdaterUtils.isStaleFallbackApk(first,
                now + day, now));
    }
    @Test public void confirmChannelIsSeparateHighImportanceId() {
        // Must not reuse UpdateManager's IMPORTANCE_DEFAULT
        // "app_updates" channel: Android ignores importance
        // changes on an existing channel.
        assertEquals("app_update_confirm",
                InstallResultReceiver.CHANNEL_ID);
    }
    @Test public void fallbackCopiesAreCappedNotJustAged() {
        long now = 1_700_000_000_000L;
        String copy = "fallback-android-v2.0.330.1-111-aaa.apk";
        // Newest existing copy kept (installer may be reading
        // it); every older copy pruned even when minutes old, so
        // a fallback re-offered each pending cooldown cannot
        // accumulate a copy per attempt for a day.
        assertFalse(UpdaterUtils.shouldPruneFallbackApk(
                copy, now - 60_000L, now, 0));
        assertTrue(UpdaterUtils.shouldPruneFallbackApk(
                copy, now - 60_000L, now, 1));
        assertTrue(UpdaterUtils.shouldPruneFallbackApk(
                copy, now - 60_000L, now, 5));
        // Stale newest copy still pruned; non-fallback files
        // (shared latest.apk) never touched at any rank/age.
        assertTrue(UpdaterUtils.shouldPruneFallbackApk(
                copy, now - 25L * 60 * 60 * 1000, now, 0));
        assertFalse(UpdaterUtils.shouldPruneFallbackApk(
                "latest.apk", now - 30L * 24 * 60 * 60 * 1000,
                now, 3));
        assertTrue(UpdaterUtils.isFallbackApk(copy));
        assertFalse(UpdaterUtils.isFallbackApk("latest.apk"));
        assertFalse(UpdaterUtils.isFallbackApk(null));
    }
    @Test public void updateNotificationIdsAreDistinct() {
        // Permission ask / fallback tap targets must not replace
        // the pending-confirmation notification (or each other).
        assertEquals(4108, InstallResultReceiver.NOTIFICATION_ID);
        assertEquals(4109,
                InstallResultReceiver.PERMISSION_NOTIFICATION_ID);
        assertEquals(4110,
                InstallResultReceiver.FALLBACK_NOTIFICATION_ID);
    }
    @Test public void retryableInstallFailures() {
        assertTrue(UpdaterUtils.installFailureIsRetryable(4));
        assertTrue(UpdaterUtils.installFailureIsRetryable(6));
        assertFalse(UpdaterUtils.installFailureIsRetryable(3));
        assertFalse(UpdaterUtils.installFailureIsRetryable(5));
        assertFalse(UpdaterUtils.installFailureIsRetryable(1));
    }
    @Test public void offlineAutoUpdateCheckRetriesSoon() {
        assertEquals(5L * 60L * 1000L,
                UpdaterUtils.autoUpdateCheckDelayMs(false));
        assertEquals(6L * 60L * 60L * 1000L,
                UpdaterUtils.autoUpdateCheckDelayMs(true));
    }
}
