package com.mukuyujuniorschool.portal;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PortalOriginPolicyTest {
    @Test
    public void allowsOnlyHttpsPortalOriginOnDefaultPort() {
        assertTrue(PortalOriginPolicy.isTrustedPortalUrl("https://mukuyujs.vercel.app/"));
        assertTrue(PortalOriginPolicy.isTrustedPortalUrl("HTTPS://MUKUYUJS.VERCEL.APP:443/login?next=%2F"));
    }

    @Test
    public void rejectsLookalikeAndExternalHosts() {
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("https://mukuyujs.vercel.app.attacker.example/"));
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("https://evil.example/"));
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("https://mukuyujs-vercel.app/"));
    }

    @Test
    public void rejectsInsecurePortAndEmbeddedUserInfo() {
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("https://mukuyujs.vercel.app:8443/"));
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("https://attacker.example@mukuyujs.vercel.app/"));
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("https://mukuyujs.vercel.app@attacker.example/"));
    }

    @Test
    public void rejectsInsecureMalformedAndMissingUrls() {
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("http://mukuyujs.vercel.app/"));
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("javascript:alert(1)"));
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("not a URL"));
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl(null));
    }

    @Test
    public void allowsOnlyExplicitHttpsIdentityHostsForPopupAuthentication() {
        assertTrue(PortalOriginPolicy.isTrustedPopupAuthUrl("https://auth.grok.me/api/auth/oauth2/authorize"));
        assertTrue(PortalOriginPolicy.isTrustedPopupAuthUrl("https://accounts.google.com/o/oauth2/v2/auth"));
        assertTrue(PortalOriginPolicy.isTrustedPopupAuthUrl("https://x.com/i/oauth2/authorize"));
        assertFalse(PortalOriginPolicy.isTrustedPopupAuthUrl("https://evil.example/login"));
        assertFalse(PortalOriginPolicy.isTrustedPopupAuthUrl("https://accounts.google.com.evil.example/"));
        assertFalse(PortalOriginPolicy.isTrustedPopupAuthUrl("https://auth.grok.me:8443/"));
        assertFalse(PortalOriginPolicy.isTrustedPopupAuthUrl("https://user@auth.grok.me/"));
        assertFalse(PortalOriginPolicy.isTrustedPopupAuthUrl("http://auth.grok.me/"));
    }

    @Test
    public void allowsSecondPortalDomainExactly() {
        assertTrue(PortalOriginPolicy.isTrustedPortalUrl("https://mukuyujs.schoolportal.eu.cc/"));
        assertTrue(PortalOriginPolicy.isTrustedPortalUrl("HTTPS://MUKUYUJS.SCHOOLPORTAL.EU.CC:443/login"));
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("https://mukuyujs.schoolportal.eu.cc.attacker.example/"));
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("https://schoolportal.eu.cc/"));
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("https://www.mukuyujs.schoolportal.eu.cc/"));
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("http://mukuyujs.schoolportal.eu.cc/"));
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("https://mukuyujs.schoolportal.eu.cc:8443/"));
        assertFalse(PortalOriginPolicy.isTrustedPortalUrl("https://user@mukuyujs.schoolportal.eu.cc/"));
    }

    @Test
    public void homeAndRefererStayOnCurrentPortalHost() {
        assertEquals("https://mukuyujs.schoolportal.eu.cc/",
            PortalOriginPolicy.portalHomeUrlFor("https://mukuyujs.schoolportal.eu.cc/portal?x=1"));
        assertEquals("https://mukuyujs.vercel.app/",
            PortalOriginPolicy.portalHomeUrlFor("https://mukuyujs.vercel.app/portal"));
        assertEquals(PortalOriginPolicy.PRIMARY_PORTAL_URL,
            PortalOriginPolicy.portalHomeUrlFor("https://evil.example/"));
        assertEquals("https://mukuyujs.schoolportal.eu.cc/",
            PortalOriginPolicy.refererOriginFor("https://mukuyujs.schoolportal.eu.cc/a?b=c"));
        assertNull(PortalOriginPolicy.refererOriginFor("https://evil.example/"));
    }

    @Test
    public void upgradesOnlyPortalHttpLinks() {
        assertEquals("https://mukuyujs.schoolportal.eu.cc/login?next=%2F#top",
            PortalOriginPolicy.upgradePortalHttpUrl("http://mukuyujs.schoolportal.eu.cc/login?next=%2F#top"));
        assertEquals("https://mukuyujs.vercel.app/",
            PortalOriginPolicy.upgradePortalHttpUrl("http://mukuyujs.vercel.app"));
        assertNull(PortalOriginPolicy.upgradePortalHttpUrl("http://evil.example/"));
        assertNull(PortalOriginPolicy.upgradePortalHttpUrl("http://mukuyujs.vercel.app:8080/"));
        assertNull(PortalOriginPolicy.upgradePortalHttpUrl("https://mukuyujs.vercel.app/"));
        assertNull(PortalOriginPolicy.upgradePortalHttpUrl(null));
    }
}
