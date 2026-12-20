package com.mukuyujuniorschool.portal.sync;

import java.io.IOException;
import java.util.Map;

/**
 * HTTP seam for the native sync API. Production uses
 * {@link HttpSyncTransport}; tests inject a fake transport with contract
 * fixtures. A fake transport exists only in tests: production code never
 * fabricates server success (the S7 push endpoint is not built yet, and
 * queued work stays queued until a real server acknowledges it).
 */
public interface SyncTransport {
    final class Response {
        public final int status;
        public final String body;
        public final Map<String, String> headers;

        public Response(int status, String body, Map<String, String> headers) {
            this.status = status;
            this.body = body == null ? "" : body;
            this.headers = headers;
        }

        public String header(String name) {
            if (headers == null) return null;
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
                    return entry.getValue();
                }
            }
            return null;
        }
    }

    /**
     * @param method GET or POST
     * @param path   absolute path under the base URL, e.g. /api/native/v1/sync/pull
     * @param bearerToken device token or null for unauthenticated calls;
     *                    implementations must never log it
     * @param jsonBody request body or null
     */
    Response execute(String method, String path, String bearerToken, String jsonBody)
            throws IOException;

    /** Cookie-session enrolment: the WebView portal session cookie is
     * sent instead of a second password entry. Implementations must
     * never log the cookie. */
    interface CookieCapable {
        Response executeWithCookie(String method, String path, String cookieHeader,
                                   String jsonBody) throws IOException;
    }

    /** Binary response (document content). */
    interface BinaryCapable {
        final class BinaryResponse {
            public final int status;
            public final byte[] body;
            public final java.util.Map<String, String> headers;
            public BinaryResponse(int status, byte[] body,
                                  java.util.Map<String, String> headers) {
                this.status = status;
                this.body = body == null ? new byte[0] : body;
                this.headers = headers;
            }
            public String header(String name) {
                if (headers == null) return null;
                for (java.util.Map.Entry<String, String> entry : headers.entrySet()) {
                    if (entry.getKey() != null
                            && entry.getKey().equalsIgnoreCase(name)) {
                        return entry.getValue();
                    }
                }
                return null;
            }
        }
        BinaryResponse executeBinary(String method, String path, String bearerToken,
                                     int maxBytes) throws IOException;
    }
}
