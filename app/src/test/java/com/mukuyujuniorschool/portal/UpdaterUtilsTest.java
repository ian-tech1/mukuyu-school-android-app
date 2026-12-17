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
}
