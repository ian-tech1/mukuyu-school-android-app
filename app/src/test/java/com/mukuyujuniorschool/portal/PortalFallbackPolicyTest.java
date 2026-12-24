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
    public void legacyWorkspaceNeverAutoOpens() {
        // Explicit panel tap + device credential only, any network.
        assertEquals(PortalFallbackPolicy.Action.SHOW_PANEL,
                PortalFallbackPolicy.decide(true, true, false, true, true));
        assertEquals(PortalFallbackPolicy.Action.SHOW_PANEL,
                PortalFallbackPolicy.decide(false, false, false, true, true));
        assertEquals(PortalFallbackPolicy.Action.SHOW_PANEL,
                PortalFallbackPolicy.decide(
                        PortalFallbackPolicy.FailureKind.NETWORK,
                        true, false, false, true));
    }

    @Test
    public void authAndSslNeverAutoOpenOrRetry() {
        for (PortalFallbackPolicy.FailureKind kind
                : new PortalFallbackPolicy.FailureKind[] {
                        PortalFallbackPolicy.FailureKind.HTTP_AUTH,
                        PortalFallbackPolicy.FailureKind.SSL}) {
            assertEquals(PortalFallbackPolicy.Action.SHOW_PANEL,
                    PortalFallbackPolicy.decide(kind, false, true, true, true));
            assertEquals(PortalFallbackPolicy.Action.SHOW_PANEL,
                    PortalFallbackPolicy.decide(kind, false, false, false, true));
        }
        assertEquals(PortalFallbackPolicy.FailureKind.HTTP_AUTH,
                PortalFallbackPolicy.kindForHttpStatus(401));
        assertEquals(PortalFallbackPolicy.FailureKind.HTTP_AUTH,
                PortalFallbackPolicy.kindForHttpStatus(403));
        assertEquals(PortalFallbackPolicy.FailureKind.HTTP_OTHER,
                PortalFallbackPolicy.kindForHttpStatus(503));
        // Client errors: no retry of the same address, no
        // auto-open offline over a wrong/removed page.
        assertEquals(PortalFallbackPolicy.FailureKind.HTTP_CLIENT,
                PortalFallbackPolicy.kindForHttpStatus(404));
        assertEquals(PortalFallbackPolicy.FailureKind.HTTP_CLIENT,
                PortalFallbackPolicy.kindForHttpStatus(410));
        assertEquals(PortalFallbackPolicy.Action.SHOW_PANEL,
                PortalFallbackPolicy.decide(
                        PortalFallbackPolicy.FailureKind.HTTP_CLIENT,
                        false, true, true, true));
        // Timeout / rate-limit stay retryable.
        assertEquals(PortalFallbackPolicy.FailureKind.HTTP_OTHER,
                PortalFallbackPolicy.kindForHttpStatus(408));
        assertEquals(PortalFallbackPolicy.FailureKind.HTTP_OTHER,
                PortalFallbackPolicy.kindForHttpStatus(429));
    }

    @Test
    public void sslActionPopupSubresourceMainDedupe() {
        assertEquals(PortalFallbackPolicy.SslAction.CLOSE_POPUP_WITH_MESSAGE,
                PortalFallbackPolicy.sslAction(true, false, "h|2", null));
        assertEquals(PortalFallbackPolicy.SslAction.STAY_ON_PAGE,
                PortalFallbackPolicy.sslAction(false, false, "h|2", null));
        assertEquals(PortalFallbackPolicy.SslAction.SHOW_MAIN_PANEL,
                PortalFallbackPolicy.sslAction(false, true, "h|2", null));
        assertEquals(PortalFallbackPolicy.SslAction.SUPPRESS_DUPLICATE,
                PortalFallbackPolicy.sslAction(false, true, "h|2", "h|2"));
        assertEquals("mukuyujs.vercel.app|2",
                PortalFallbackPolicy.sslFailureKey(
                        "https://mukuyujs.vercel.app/portal?view=home", 2));
    }

    @Test
    public void notEnrolledShowsHonestPanelAfterRetry() {
        assertEquals(PortalFallbackPolicy.Action.SHOW_PANEL,
                PortalFallbackPolicy.decide(true, true, false, false, true));
        assertEquals(PortalFallbackPolicy.Action.SHOW_PANEL,
                PortalFallbackPolicy.decide(false, false, false, false, true));
    }

    @Test
    public void sslFailureNeverAutoRetriesOrOpens() {
        assertEquals(PortalFallbackPolicy.Action.SHOW_PANEL,
                PortalFallbackPolicy.decide(false, true, false, false, false));
        assertEquals(PortalFallbackPolicy.Action.SHOW_PANEL,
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
