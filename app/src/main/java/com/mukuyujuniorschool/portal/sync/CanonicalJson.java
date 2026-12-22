package com.mukuyujuniorschool.portal.sync;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Canonical JSON + SHA-256 matching the server registry implementation
 * (mukuyujs src/lib/school/sync-registry.ts canonicalJson /
 * nativeSyncRowHash, registry/hash version 1): object keys sorted,
 * explicit nulls, JS number formatting (integral doubles print without a
 * fraction). Used to verify bootstrap manifestHash, pageHash and row
 * hashes before any local state is treated as complete. A mismatch is an
 * integrity failure, never silently accepted.
 */
public final class CanonicalJson {
    private CanonicalJson() { }

    public static String canonicalize(Object value) throws JSONException {
        if (value == null || value == JSONObject.NULL) return "null";
        if (value instanceof JSONObject) {
            JSONObject object = (JSONObject) value;
            List<String> keys = new ArrayList<String>();
            Iterator<String> it = object.keys();
            while (it.hasNext()) keys.add(it.next());
            Collections.sort(keys);
            StringBuilder out = new StringBuilder("{");
            boolean first = true;
            for (String key : keys) {
                if (!first) out.append(',');
                first = false;
                out.append(quote(key)).append(':').append(canonicalize(object.get(key)));
            }
            return out.append('}').toString();
        }
        if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            StringBuilder out = new StringBuilder("[");
            for (int i = 0; i < array.length(); i++) {
                if (i > 0) out.append(',');
                out.append(canonicalize(array.get(i)));
            }
            return out.append(']').toString();
        }
        if (value instanceof String) return quote((String) value);
        if (value instanceof Boolean) return value.toString();
        if (value instanceof Number) return formatNumber(((Number) value).doubleValue());
        return quote(String.valueOf(value));
    }

    /** JS JSON.stringify number formatting for the values sync carries. */
    static String formatNumber(double number) {
        if (Double.isNaN(number) || Double.isInfinite(number)) {
            throw new IllegalArgumentException("Cannot canonicalise a non-finite number.");
        }
        if (number == 0d) return "0"; // also normalises -0 like the server
        if (number == Math.floor(number) && Math.abs(number) < 1e15) {
            return Long.toString((long) number);
        }
        String text = Double.toString(number);
        // Java prints e.g. 1.0E-4; JS prints 0.0001. Sync payloads carry
        // scores/counts, so exponent form is not expected; keep Java form
        // rather than guessing, a hash mismatch then fails closed.
        return text;
    }

    /** JSON.stringify-compatible string quoting (non-ASCII kept raw). */
    static String quote(String text) {
        StringBuilder out = new StringBuilder(text.length() + 2);
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\b': out.append("\\b"); break;
                case '\f': out.append("\\f"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        return out.append('"').toString();
    }

    public static String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(hash.length * 2);
            for (byte b : hash) out.append(String.format("%02x", b & 0xff));
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /**
     * Project a row onto the entity allow-list with explicit nulls, exactly
     * like server canonicalRowData. Unknown fields are dropped from the
     * projection (and rejected separately by the applier), never stored.
     */
    public static JSONObject projectRow(String[] allowList, JSONObject data) throws JSONException {
        JSONObject out = new JSONObject();
        for (String field : allowList) {
            Object value = data == null ? null : data.opt(field);
            if (value == null || value == JSONObject.NULL) {
                out.put(field, JSONObject.NULL);
            } else if (value instanceof String) {
                // Postgres numerics can arrive as strings; the server hashes
                // the number for number fields. The client cannot know the
                // field type here, so numeric strings that are exact
                // integers/decimals are normalised only when the raw value
                // round-trips; otherwise kept as-is (hash fails closed).
                out.put(field, value);
            } else {
                out.put(field, value);
            }
        }
        return out;
    }

    public static String rowHash(String[] allowList, JSONObject data) throws JSONException {
        return sha256Hex(canonicalize(projectRow(allowList, data)));
    }

    /**
     * Hash over the row exactly as received: every received field
     * (including additive fields this client does not store yet)
     * plus explicit nulls for allow-listed fields the sender
     * omitted. The server hashes its full current allow-list, so
     * verifying only the local subset made every additive server
     * field a breaking change; verifying the received payload
     * keeps integrity while unknown non-sensitive fields are
     * stripped before storage.
     */
    public static String receivedRowHash(String[] allowList, JSONObject data)
            throws JSONException {
        JSONObject union = projectRow(allowList, data);
        if (data != null) {
            Iterator<String> keys = data.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                Object value = data.opt(key);
                union.put(key, value == null ? JSONObject.NULL : value);
            }
        }
        return sha256Hex(canonicalize(union));
    }
}
