package com.mukuyujuniorschool.portal;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PortalRoutePolicyTest {
    private static final String PRIMARY = "https://mukuyujs.vercel.app";
    private static final String ALTERNATE =
            "https://mukuyujs.schoolportal.eu.cc";

    @Test
    public void everyWebViewUsesPortalViewContract() {
        String[] views = {"home", "results", "textbooks", "learners",
                "marks", "timetable", "services", "parent-feedback",
                "notifications", "newsletters", "documents", "analysis",
                "reports", "marklists", "students-progress", "staff",
                "mail", "settings"};
        for (String view : views) {
            assertEquals(PRIMARY + "/portal?view=" + view,
                    PortalRoutePolicy.portalUrlForRoute(view));
        }
    }

    @Test
    public void nativeOnlySectionsMapToTheirWebHome() {
        assertEquals(PRIMARY + "/portal?view=services",
                PortalRoutePolicy.portalUrlForRoute("attendance"));
        assertEquals(PRIMARY + "/portal?view=services",
                PortalRoutePolicy.portalUrlForRoute("homework"));
        assertEquals(PRIMARY + "/portal?view=services",
                PortalRoutePolicy.portalUrlForRoute("events"));
        assertEquals(PRIMARY + "/portal?view=services",
                PortalRoutePolicy.portalUrlForRoute("meetings"));
        assertEquals(PRIMARY + "/portal?view=home",
                PortalRoutePolicy.portalUrlForRoute("sync-centre"));
        assertEquals(PRIMARY + "/portal?view=home",
                PortalRoutePolicy.portalUrlForRoute("first-sync"));
        assertEquals(PRIMARY + "/portal?view=home",
                PortalRoutePolicy.portalUrlForRoute("more"));
    }

    @Test
    public void unknownOrInjectedRoutesAreNeverNavigatedTo() {
        assertNull(PortalRoutePolicy.portalUrlForRoute(null));
        assertNull(PortalRoutePolicy.portalUrlForRoute(""));
        assertNull(PortalRoutePolicy.portalUrlForRoute("admin"));
        assertNull(PortalRoutePolicy.portalUrlForRoute(
                "mail&offline=1"));
        assertNull(PortalRoutePolicy.portalUrlForRoute(
                "../../settings"));
        assertNull(PortalRoutePolicy.portalUrlForRoute(
                "https://evil.example/portal?view=mail"));
        assertNull(PortalRoutePolicy.webViewForRoute("view=mail"));
    }

    @Test
    public void routePreservesCurrentThenLastTrustedHost() {
        assertEquals(ALTERNATE + "/portal?view=mail",
                PortalRoutePolicy.portalUrlForRoute("mail",
                        ALTERNATE + "/portal?view=home",
                        PRIMARY + "/portal?view=home"));
        assertEquals(ALTERNATE + "/portal?view=settings",
                PortalRoutePolicy.portalUrlForRoute("settings",
                        "about:blank", ALTERNATE + "/"));
        // Untrusted / insecure hints never choose the host.
        assertEquals(PRIMARY + "/portal?view=mail",
                PortalRoutePolicy.portalUrlForRoute("mail",
                        "https://evil.example/",
                        "http://mukuyujs.schoolportal.eu.cc/"));
        assertEquals(ALTERNATE + "/portal?view=mail",
                PortalRoutePolicy.portalUrlForRouteOnHost("mail",
                        "mukuyujs.schoolportal.eu.cc"));
        assertEquals(PRIMARY + "/portal?view=mail",
                PortalRoutePolicy.portalUrlForRouteOnHost("mail",
                        "mukuyujs.schoolportal.eu.cc.evil.example"));
    }

    @Test
    public void retryReloadsExactCurrentTrustedPage() {
        assertEquals(ALTERNATE + "/portal?view=reports",
                PortalRoutePolicy.retryUrl(
                        ALTERNATE + "/portal?view=reports",
                        PRIMARY + "/portal?view=home", "mail", null));
    }

    @Test
    public void retryFallsBackToRequestedRouteOnLastTrustedHost() {
        assertEquals(ALTERNATE + "/portal?view=mail",
                PortalRoutePolicy.retryUrl("about:blank",
                        ALTERNATE + "/portal?view=home", "mail", null));
        assertEquals(ALTERNATE + "/portal?view=settings",
                PortalRoutePolicy.retryUrl(null, null, "settings",
                        "mukuyujs.schoolportal.eu.cc"));
    }

    @Test
    public void retryWithoutRouteRestoresLastTrustedPageThenPrimary() {
        assertEquals(ALTERNATE + "/portal?view=learners",
                PortalRoutePolicy.retryUrl(null,
                        ALTERNATE + "/portal?view=learners", null, null));
        assertEquals(ALTERNATE + "/",
                PortalRoutePolicy.retryUrl("https://evil.example/", null,
                        "not-a-route", "mukuyujs.schoolportal.eu.cc"));
        assertEquals(PRIMARY + "/",
                PortalRoutePolicy.retryUrl(null, null, null, null));
        assertEquals(PRIMARY + "/",
                PortalRoutePolicy.retryUrl(
                        "http://mukuyujs.schoolportal.eu.cc/", null,
                        null, "evil.example"));
    }

    @Test
    public void builtUrlsAreAlwaysTrustedHttpsPortalUrls() {
        String[] routes = {"home", "mail", "attendance", "sync-centre"};
        for (String route : routes) {
            String url = PortalRoutePolicy.portalUrlForRoute(route,
                    ALTERNATE + "/portal?view=home");
            assertTrue(PortalOriginPolicy.isTrustedPortalUrl(url));
            assertTrue(url.startsWith("https://"));
        }
        assertEquals("mukuyujs.schoolportal.eu.cc",
                PortalRoutePolicy.hostOfTrustedUrl(
                        ALTERNATE + "/portal?view=mail"));
        assertNull(PortalRoutePolicy.hostOfTrustedUrl(
                "https://mukuyujs.schoolportal.eu.cc:8443/"));
    }
}
