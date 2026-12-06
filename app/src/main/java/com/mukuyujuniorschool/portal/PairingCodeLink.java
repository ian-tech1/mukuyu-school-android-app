package com.mukuyujuniorschool.portal;

import java.net.URI;
import java.util.Locale;

/** Parses the short-lived QR link used to start (but never silently complete) device pairing. */
public final class PairingCodeLink {
    private PairingCodeLink() { }

    public static String extractCode(String link) {
        if (link == null || link.length() > 512) return null;
        try {
            URI uri = URI.create(link);
            if (!"mukuyu-school".equalsIgnoreCase(uri.getScheme())
                || !"pair".equalsIgnoreCase(uri.getHost())
                || uri.getRawUserInfo() != null
                || uri.getPort() != -1
                || (uri.getRawPath() != null && !uri.getRawPath().isEmpty())
                || uri.getRawFragment() != null
                || uri.getRawQuery() == null) return null;

            String[] parameters = uri.getRawQuery().split("&", -1);
            if (parameters.length != 1 || !parameters[0].startsWith("code=")) return null;
            String code = parameters[0].substring(5).toUpperCase(Locale.ROOT);
            return code.matches("[A-F0-9]{24}") ? code : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
