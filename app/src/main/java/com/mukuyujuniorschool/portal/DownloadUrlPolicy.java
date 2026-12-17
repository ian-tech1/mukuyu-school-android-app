package com.mukuyujuniorschool.portal;

import java.net.URI;
import java.util.Locale;

/** Recognizes the only download URL schemes the app can safely handle. */
final class DownloadUrlPolicy {
    enum Kind { HTTPS, BLOB, DATA, UNSUPPORTED }

    private DownloadUrlPolicy() { }

    static Kind classify(String value) {
        if (value == null || value.isEmpty() || !value.equals(value.trim())) return Kind.UNSUPPORTED;
        int separator = value.indexOf(':');
        if (separator <= 0) return Kind.UNSUPPORTED;
        String scheme = value.substring(0, separator).toLowerCase(Locale.ROOT);
        if ("https".equals(scheme)) {
            try {
                URI uri = new URI(value);
                return uri.getHost() != null && uri.getUserInfo() == null ? Kind.HTTPS : Kind.UNSUPPORTED;
            } catch (Exception ignored) {
                return Kind.UNSUPPORTED;
            }
        }
        if ("blob".equals(scheme)) {
            String source = value.substring(separator + 1).toLowerCase(Locale.ROOT);
            return source.startsWith("https://") ? Kind.BLOB : Kind.UNSUPPORTED;
        }
        if ("data".equals(scheme)) return Kind.DATA;
        return Kind.UNSUPPORTED;
    }
}
