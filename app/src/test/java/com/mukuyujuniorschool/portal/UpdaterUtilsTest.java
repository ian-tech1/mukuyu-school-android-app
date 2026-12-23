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
        assertTrue(UpdaterUtils.validMetadata(UpdateManager.API_URL, "v2.0.1", apk, sums));
        assertFalse(UpdaterUtils.validMetadata("http://evil", "v2", apk, sums));
        assertFalse(UpdaterUtils.validMetadata(UpdateManager.API_URL, "v2", "https://evil.example/app.apk", sums));
        assertFalse(UpdaterUtils.validMetadata(UpdateManager.API_URL, "v2", "https://github.com/ian-tech1/wrong-repo/releases/download/tag/app.apk", sums));
    }
    @Test public void autoInstallAttemptGate() {
        long now = 1_700_000_000_000L;
        assertTrue(UpdaterUtils.shouldAutoInstall("android-v2.0.330.1", "", 0L, now));
        assertFalse(UpdaterUtils.shouldAutoInstall("android-v2.0.330.1", "android-v2.0.330.1", now - 1000L, now));
        assertTrue(UpdaterUtils.shouldAutoInstall("android-v2.0.330.1", "android-v2.0.330.1", now - 25L*60*60*1000, now));
        assertFalse(UpdaterUtils.shouldAutoInstall(null, "", 0L, now));
    }
}
