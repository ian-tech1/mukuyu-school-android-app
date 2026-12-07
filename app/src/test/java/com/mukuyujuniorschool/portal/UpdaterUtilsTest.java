package com.mukuyujuniorschool.portal;

import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public class UpdaterUtilsTest {
    @Test public void comparesReleaseVersions() { assertTrue(UpdaterUtils.compareVersions("android-v2.0.72.1", "2.0.71.9") > 0); assertTrue(UpdaterUtils.compareVersions("v2.1.0", "2.0.9") > 0); assertEquals(0, UpdaterUtils.compareVersions("1.2", "v1.2.0")); }
    @Test public void verifiesSha256() throws Exception { byte[] data = "mukuyu".getBytes(StandardCharsets.UTF_8); String checksum = UpdaterUtils.checksumOf(data); assertTrue(UpdaterUtils.checksumMatches(new ByteArrayInputStream(data), checksum)); assertFalse(UpdaterUtils.checksumMatches(new ByteArrayInputStream(data), "0")); }
    @Test public void rejectsInvalidMetadata() {
        String apk = "https://github.com/ian-tech1/mukuyu-school-android-app/releases/download/android-v2.0.1/Mukuyu-Junior-School.apk";
        String sums = "https://github.com/ian-tech1/mukuyu-school-android-app/releases/download/android-v2.0.1/SHA256SUMS.txt";
        assertTrue(UpdaterUtils.validMetadata(UpdateManager.API_URL, "v2.0.1", apk, sums));
        assertFalse(UpdaterUtils.validMetadata("http://evil", "v2", apk, sums));
        assertFalse(UpdaterUtils.validMetadata(UpdateManager.API_URL, "v2", "https://evil.example/app.apk", sums));
    }
}
