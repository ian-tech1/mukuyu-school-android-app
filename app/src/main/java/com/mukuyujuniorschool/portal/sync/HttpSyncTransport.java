package com.mukuyujuniorschool.portal.sync;

import android.os.Build;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Production transport: HttpURLConnection (no new dependency), protocol
 * negotiation headers on every request (design section 2.2), bounded
 * response reads, gzip, short timeouts. Tokens and bodies are never
 * logged. HTTPS only: a non-https base URL is refused except that flag
 * overrides for preview testing still must be https.
 */
public final class HttpSyncTransport implements SyncTransport,
        SyncTransport.CookieCapable, SyncTransport.BinaryCapable {
    static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 30_000;

    private final String baseUrl;
    private final int appVersionCode;

    public HttpSyncTransport(String baseUrl, int appVersionCode) {
        String trimmed = baseUrl == null ? "" : baseUrl.trim();
        while (trimmed.endsWith("/")) trimmed = trimmed.substring(0, trimmed.length() - 1);
        if (!trimmed.startsWith("https://")) {
            throw new IllegalArgumentException("Native sync base URL must be https.");
        }
        this.baseUrl = trimmed;
        this.appVersionCode = appVersionCode;
    }

    @Override
    public Response execute(String method, String path, String bearerToken, String jsonBody)
            throws IOException {
        return executeInternal(method, path, bearerToken, null, jsonBody);
    }

    @Override
    public Response executeWithCookie(String method, String path,
                                      String cookieHeader, String jsonBody)
            throws IOException {
        return executeInternal(method, path, null, cookieHeader, jsonBody);
    }

    @Override
    public BinaryResponse executeBinary(String method, String path,
                                        String bearerToken, int maxBytes)
            throws IOException {
        HttpURLConnection connection =
                (HttpURLConnection) new URL(baseUrl + path).openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("Accept", "*/*");
            connection.setRequestProperty("Accept-Encoding", "gzip");
            connection.setRequestProperty("X-Mukuyu-Protocol",
                    Integer.toString(SyncEntityRegistry.PROTOCOL_VERSION));
            connection.setRequestProperty("X-Mukuyu-App-Version-Code",
                    Integer.toString(appVersionCode));
            connection.setRequestProperty("X-Mukuyu-Platform", "android");
            connection.setRequestProperty("X-Mukuyu-Os-Api-Level",
                    Integer.toString(Build.VERSION.SDK_INT));
            if (bearerToken != null && !bearerToken.isEmpty()) {
                connection.setRequestProperty("Authorization", "Bearer " + bearerToken);
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 400
                    ? connection.getErrorStream() : connection.getInputStream();
            byte[] body = readBoundedBytes(stream,
                    connection.getContentEncoding(), maxBytes);
            Map<String, String> headers = new HashMap<String, String>();
            for (Map.Entry<String, List<String>> entry
                    : connection.getHeaderFields().entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null
                        && !entry.getValue().isEmpty()) {
                    headers.put(entry.getKey(), entry.getValue().get(0));
                }
            }
            return new BinaryResponse(status, body, headers);
        } finally {
            connection.disconnect();
        }
    }

    private Response executeInternal(String method, String path, String bearerToken,
                                     String cookieHeader, String jsonBody)
            throws IOException {
        HttpURLConnection connection =
                (HttpURLConnection) new URL(baseUrl + path).openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Accept-Encoding", "gzip");
            connection.setRequestProperty("X-Mukuyu-Protocol",
                    Integer.toString(SyncEntityRegistry.PROTOCOL_VERSION));
            connection.setRequestProperty("X-Mukuyu-App-Version-Code",
                    Integer.toString(appVersionCode));
            connection.setRequestProperty("X-Mukuyu-Platform", "android");
            connection.setRequestProperty("X-Mukuyu-Os-Api-Level",
                    Integer.toString(Build.VERSION.SDK_INT));
            if (bearerToken != null && !bearerToken.isEmpty()) {
                connection.setRequestProperty("Authorization", "Bearer " + bearerToken);
            }
            if (cookieHeader != null && !cookieHeader.isEmpty()) {
                connection.setRequestProperty("Cookie", cookieHeader);
            }
            if (jsonBody != null) {
                byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(bytes.length);
                OutputStream out = connection.getOutputStream();
                try {
                    out.write(bytes);
                } finally {
                    out.close();
                }
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 400
                    ? connection.getErrorStream() : connection.getInputStream();
            String body = readBounded(stream, connection.getContentEncoding());
            Map<String, String> headers = new HashMap<String, String>();
            for (Map.Entry<String, List<String>> entry
                    : connection.getHeaderFields().entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null
                        && !entry.getValue().isEmpty()) {
                    headers.put(entry.getKey(), entry.getValue().get(0));
                }
            }
            return new Response(status, body, headers);
        } finally {
            connection.disconnect();
        }
    }

    private static byte[] readBoundedBytes(InputStream stream, String encoding,
                                           int maxBytes) throws IOException {
        if (stream == null) return new byte[0];
        InputStream in = stream;
        if (encoding != null && encoding.toLowerCase(java.util.Locale.US).contains("gzip")) {
            in = new GZIPInputStream(stream);
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("Document is too large to download on this phone.");
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String readBounded(InputStream stream, String encoding) throws IOException {
        if (stream == null) return "";
        InputStream in = stream;
        if (encoding != null && encoding.toLowerCase(java.util.Locale.US).contains("gzip")) {
            in = new GZIPInputStream(stream);
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > MAX_RESPONSE_BYTES) {
                    throw new IOException("Native sync response too large.");
                }
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }
}
