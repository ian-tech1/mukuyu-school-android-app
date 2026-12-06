package com.mukuyujuniorschool.portal;

import java.net.URI;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Central trust boundary for portal and explicitly approved sign-in origins embedded in WebViews. */
public final class PortalOriginPolicy {
    private static final String TRUSTED_HOST = "mukuyujs.vercel.app";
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
        return hasHttpsOrigin(value, TRUSTED_HOST);
    }

    public static boolean isTrustedPopupAuthUrl(String value) {
        if (!hasHttpsUri(value)) return false;
        try {
            String host = new URI(value).getHost();
            return host != null && TRUSTED_POPUP_AUTH_HOSTS.contains(host.toLowerCase(Locale.ROOT));
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean hasHttpsOrigin(String value, String trustedHost) {
        if (!hasHttpsUri(value)) return false;
        try {
            URI uri = new URI(value);
            String host = uri.getHost();
            return trustedHost.equals(host == null ? "" : host.toLowerCase(Locale.ROOT));
        } catch (Exception ignored) {
            return false;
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
