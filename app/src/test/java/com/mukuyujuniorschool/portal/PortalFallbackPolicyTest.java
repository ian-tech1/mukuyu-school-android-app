package com.mukuyujuniorschool.portal;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Portal main-frame failure routing: retry once while the network is
 * validated, then native offline when enrolled, else the honest
 * panel. Fake states only.
 */
public final class PortalFallbackPolicyTest {
    @Test
    public void validatedNetworkRetriesOnceFirst() {
        assertEquals(PortalFallbackPolicy.Action.RETRY_ONCE,
                PortalFallbackPolicy.decide(false, true, false, false, true));
        assertEquals(PortalFallbackPolicy.Action.RETRY_ONCE,
                PortalFallbackPolicy.decide(false, true, true, false, true));
    }

    @Test
    public void secondFailureOpensNativeOfflineWhenEnrolledReady() {
        assertEquals(PortalFallbackPolicy.Action.OPEN_NATIVE_OFFLINE,
                PortalFallbackPolicy.decide(true, true, true, false, true));
        // Also when simply offline (no retry budget spent).
        assertEquals(PortalFallbackPolicy.Action.OPEN_NATIVE_OFFLINE,
                PortalFallbackPolicy.decide(false, false, true, false, true));
    }

    @Test
    public void legacyWorkspaceStillOpensNativeOffline() {
        assertEquals(PortalFallbackPolicy.Action.OPEN_NATIVE_OFFLINE,
                PortalFallbackPolicy.decide(true, true, false, true, true));
    }

    @Test
    public void notEnrolledShowsHonestPanelAfterRetry() {
        assertEquals(PortalFallbackPolicy.Action.SHOW_PANEL,
                PortalFallbackPolicy.decide(true, true, false, false, true));
        assertEquals(PortalFallbackPolicy.Action.SHOW_PANEL,
                PortalFallbackPolicy.decide(false, false, false, false, true));
    }

    @Test
    public void sslFailureNeverAutoRetries() {
        assertEquals(PortalFallbackPolicy.Action.SHOW_PANEL,
                PortalFallbackPolicy.decide(false, true, false, false, false));
        assertEquals(PortalFallbackPolicy.Action.OPEN_NATIVE_OFFLINE,
                PortalFallbackPolicy.decide(false, true, true, false, false));
    }

    @Test
    public void validatedButUnreachableMessageNamesVpn() {
        String message = PortalFallbackPolicy.unreachableMessage(true, false);
        assertTrue(message.contains("reports an internet connection"));
        assertTrue(message.contains("VPN"));
        assertTrue(message.contains("not set up"));
        String enrolled = PortalFallbackPolicy.unreachableMessage(true, true);
        assertTrue(enrolled.contains("VPN"));
        assertTrue(enrolled.contains("Open offline app"));
    }

    @Test
    public void offlineMessageDoesNotBlameVpn() {
        String message = PortalFallbackPolicy.unreachableMessage(false, false);
        assertTrue(message.contains("You are offline"));
        assertFalse(message.contains("VPN"));
        assertTrue(PortalFallbackPolicy.unreachableMessage(false, true)
                .contains("Open offline app"));
    }

    @Test
    public void httpAndSslMessagesAreHonest() {
        assertTrue(PortalFallbackPolicy.httpErrorMessage(503, true, false)
                .contains("temporarily unavailable"));
        assertTrue(PortalFallbackPolicy.httpErrorMessage(404, true, false)
                .contains("HTTP 404"));
        assertTrue(PortalFallbackPolicy.sslErrorMessage(false)
                .contains("could not be verified"));
        assertTrue(PortalFallbackPolicy.sslErrorMessage(true)
                .contains("Open offline app"));
    }
}
