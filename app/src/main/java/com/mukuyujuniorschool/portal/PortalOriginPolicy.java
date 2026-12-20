package com.mukuyujuniorschool.portal;

import java.net.URI;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Central trust boundary for portal and explicitly approved sign-in origins
 * embedded in WebViews.
 *
 * The same deployed portal answers on two public hosts:
 * {@code mukuyujs.vercel.app} (canonical start/sync origin) and
 * {@code mukuyujs.schoolportal.eu.cc}. Both are first-party portal origins:
 * links, redirects, deep links, blob/data downloads and the JavaScript
 * bridge must work on either, otherwise a schoolportal link is kicked out
 * to the external browser (losing the in-app session) or silently blocked.
 * Cookies/local storage are still per-host, so the app never switches host
 * by itself; it stays on whichever portal host the user opened.
 */
public final class PortalOriginPolicy {
    public static final String PRIMARY_HOST = "mukuyujs.vercel.app";
    public static final String ALTERNATE_HOST = "mukuyujs.schoolportal.eu.cc";
    public static final String PRIMARY_PORTAL_URL = "https://" + PRIMARY_HOST + "/";
    public static final String ALTERNATE_PORTAL_URL = "https://" + ALTERNATE_HOST + "/";

    private static final Set<String> TRUSTED_PORTAL_HOSTS = new HashSet<>(Arrays.asList(
        PRIMARY_HOST,
        ALTERNATE_HOST
    ));
    // The deployed portal federates through this broker to Google and X. These hosts are allowed
    // only in the separate, user-gesture-created sign-in popup; the main app window stays portal-only.
    private static final Set<String> TRUSTED_POPUP_AUTH_HOSTS = new HashSet<>(Arrays.asList(
        "auth.grok.me",
        "accounts.google.com",
        "google.com",
        "x.com",
        "twitter.com"
    ));

    private PortalOriginPolicy() { }

    public static boolean isTrustedPortalUrl(String value) {
        if (!hasHttpsUri(value)) return false;
        String host = hostOf(value);
        return host != null && TRUSTED_PORTAL_HOSTS.contains(host);
    }

    public static boolean isPortalHost(String host) {
        return host != null && TRUSTED_PORTAL_HOSTS.contains(host.toLowerCase(Locale.ROOT));
    }

    public static boolean isTrustedPopupAuthUrl(String value) {
        if (!hasHttpsUri(value)) return false;
        String host = hostOf(value);
        return host != null && TRUSTED_POPUP_AUTH_HOSTS.contains(host);
    }

    /**
     * Root URL of the portal host a page is currently on, so Home/Refresh
     * stay on the host whose session cookie the user actually holds.
     * Falls back to the canonical primary origin for anything else.
     */
    public static String portalHomeUrlFor(String currentUrl) {
        if (isTrustedPortalUrl(currentUrl)) {
            return "https://" + hostOf(currentUrl) + "/";
        }
        return PRIMARY_PORTAL_URL;
    }

    /** Origin-only Referer value for a trusted portal page, else null. */
    public static String refererOriginFor(String currentUrl) {
        return isTrustedPortalUrl(currentUrl)
            ? "https://" + hostOf(currentUrl) + "/"
            : null;
    }

    /**
     * Upgrade an http:// link to a portal host to https:// (the server
     * 308-redirects anyway, but the WebView must not block it first).
     * Returns null for non-portal or malformed URLs.
     */
    public static String upgradePortalHttpUrl(String value) {
        if (value == null) return null;
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost() == null ? null : uri.getHost().toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) || !isPortalHost(host)
                || uri.getUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 80)) return null;
            StringBuilder upgraded = new StringBuilder("https://").append(host);
            upgraded.append(uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath());
            if (uri.getRawQuery() != null) upgraded.append('?').append(uri.getRawQuery());
            if (uri.getRawFragment() != null) upgraded.append('#').append(uri.getRawFragment());
            return upgraded.toString();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String hostOf(String value) {
        try {
            String host = new URI(value).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean hasHttpsUri(String value) {
        if (value == null || value.trim().isEmpty()) return false;
        try {
            URI uri = new URI(value);
            int port = uri.getPort();
            return "https".equals(uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT))
                && (port == -1 || port == 443)
                && uri.getUserInfo() == null;
        } catch (Exception ignored) {
            return false;
        }
    }
}
