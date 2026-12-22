package com.mukuyujuniorschool.portal;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

/** Regression tests for the 2026-12-22 update ANR (main-thread decrypts). */
public final class AnrStartupTest {
    @Test
    public void onlineRoutingNeverNeedsWorkspaceCheck() {
        assertEquals("https://example.test/",
            OfflineSupport.decidePortalUrlForOnline(true, "https://example.test/"));
        assertNull(OfflineSupport.decidePortalUrlForOnline(false, "https://example.test/"));
    }

    @Test
    public void moduleCredentialCheckRejectsNestedSecret() throws Exception {
        AuthorizedWorkspaceValidator.rejectCredentialFieldsIn(
            new org.json.JSONObject("{\"items\":[{\"name\":\"TEST\"}]}"));
        try {
            AuthorizedWorkspaceValidator.rejectCredentialFieldsIn(
                new org.json.JSONObject("{\"items\":[{\"password\":\"x\"}]}"));
            fail("credential-like module field must be rejected");
        } catch (org.json.JSONException expected) {
            // expected
        }
    }

    @Test
    public void workspaceCacheKeyChangesOnWriteAndResize() {
        String base = OfflineCacheStore.workspaceCacheKey("hash", "t1", 3_000_000, 1L);
        assertEquals(base, OfflineCacheStore.workspaceCacheKey("hash", "t1", 3_000_000, 1L));
        assertNotEquals(base, OfflineCacheStore.workspaceCacheKey("hash", "t1", 3_000_000, 2L));
        assertNotEquals(base, OfflineCacheStore.workspaceCacheKey("hash", "t1", 3_000_001, 1L));
        assertNotEquals(base, OfflineCacheStore.workspaceCacheKey("other", "t1", 3_000_000, 1L));
    }
}
