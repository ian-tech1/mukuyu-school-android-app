package com.mukuyujuniorschool.portal.sync;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Client for the native sync API (design section 2.2; server S3 auth in
 * mukuyujs PR #102, S5 bootstrap/pull in PR #103). Endpoints:
 * capabilities, auth/login|refresh|logout, me, sync/bootstrap|pull|
 * checkpoint, and sync/push against the frozen contract shape. Push is
 * NOT built server-side yet (S7): this client only sends push when the
 * engine's flag + server capabilities both allow it, and a 404/503 or
 * any non-acknowledgement leaves operations queued. It never invents a
 * server result.
 *
 * Success bodies carry serverTime + requestId; errors are
 * {error:{code,message,retryable,details},requestId,serverTime}.
 */
public final class NativeSyncClient {
    public static final String BASE = "/api/native/v1";

    private final SyncTransport transport;

    public NativeSyncClient(SyncTransport transport) {
        this.transport = transport;
    }

    /** Typed API failure; code is the stable server error code. */
    public static final class ApiException extends Exception {
        public final String code;
        public final int httpStatus;
        public final boolean retryable;
        public final long retryAfterSeconds;
        public final String requestId;
        public final String serverTime;
        public final JSONObject details;

        ApiException(String code, String message, int httpStatus, boolean retryable,
                     long retryAfterSeconds, String requestId, String serverTime,
                     JSONObject details) {
            super(message);
            this.code = code;
            this.httpStatus = httpStatus;
            this.retryable = retryable;
            this.retryAfterSeconds = retryAfterSeconds;
            this.requestId = requestId;
            this.serverTime = serverTime;
            this.details = details;
        }

        /**
         * Status-or-code classification: a bare HTTP status from a
         * proxy/older server (no typed code) must classify the same
         * as the typed error, or queued work gets blocked instead of
         * preserved.
         */
        public boolean isAuthFailure() {
            return httpStatus == 401
                    || "DEVICE_TOKEN_INVALID".equals(code)
                    || "INVALID_CREDENTIALS".equals(code);
        }

        public boolean needsRebootstrap() {
            return httpStatus == 409
                    || "REBOOTSTRAP_REQUIRED".equals(code)
                    || "EPOCH_CHANGED".equals(code)
                    || "RESCOPE_REQUIRED".equals(code);
        }

        public boolean isUpgradeRequired() {
            return httpStatus == 426 || "UPGRADE_REQUIRED".equals(code);
        }

        /** Push endpoint refused/unavailable: keep queued, back off. */
        /**
         * Code to persist/surface: a bare HTTP status from a proxy or
         * older server (generic INTERNAL body) must still classify as
         * auth/rebootstrap/upgrade in SyncStatus, or the UI shows a
         * transient error forever and never asks for re-login.
         */
        public String effectiveCode() {
            if (code != null && !"INTERNAL".equals(code)) return code;
            if (isAuthFailure()) return "DEVICE_TOKEN_INVALID";
            if (needsRebootstrap()) return "REBOOTSTRAP_REQUIRED";
            if (isUpgradeRequired()) return "UPGRADE_REQUIRED";
            return code;
        }

        public boolean isPushUnavailable() {
            return httpStatus == 403 || httpStatus == 404
                    || httpStatus == 501
                    || "NOT_FOUND".equals(code)
                    || "SYNC_DISABLED".equals(code)
                    || "PUSH_DISABLED".equals(code)
                    || "FORBIDDEN".equals(code);
        }
    }

    public static final class Capabilities {
        public int protocolCurrent;
        public int protocolMinSupported;
        public int registryVersion;
        public int minAppVersionCode;
        public final Map<String, Boolean> enrolment = new LinkedHashMap<String, Boolean>();
        /**
         * True when the server restricts enrolment to designated test
         * accounts (capabilities {@code enrolmentTestAccountsOnly}).
         * Real accounts are refused until the school admin unticks
         * "Test accounts only" in portal Settings -> Offline sync.
         * Absent from older servers: defaults to false.
         */
        public boolean enrolmentTestAccountsOnly;
        public final java.util.List<String> registryEntities =
                new java.util.ArrayList<String>();
        public boolean featureNativeAuth;
        public boolean featureBootstrap;
        public boolean featurePull;
        public boolean featurePush;
        public String serverTime;
        public String requestId;

        public boolean enrolmentOpenFor(String role) {
            Boolean open = enrolment.get(role);
            return open != null && open;
        }
    }

    public static final class LoginResult {
        public String deviceId;
        public String schoolId;
        /** Shown once by the server; caller must wrap it immediately. */
        public String deviceToken;
        public String tokenExpiresAt;
        public JSONObject actor;
        public JSONObject capabilities;
        public String dataScopeVersion;
        public String capabilityVersion;
        public JSONObject offlineGrant;
        public long epoch;
        public long highWaterSeq;
        public String serverTime;
        public String requestId;
    }

    public static final class BootstrapRow {
        public String entity;
        public String key;
        public long version;
        public String hash;
        public JSONObject data;
    }

    public static final class BootstrapPage {
        public long epoch;
        public long snapshotSeq;
        public String dataScopeVersion;
        public int registryVersion;
        public final List<BootstrapRow> rows = new ArrayList<BootstrapRow>();
        public String nextCursor;
        public boolean complete;
        public final Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        public String manifestHash;
        public String pageHash;
        public String serverTime;
        public String requestId;
    }

    public static final class PullChange {
        public long seq;
        public String entity;
        public String key;
        public String op; // upsert | delete
        public Long version;
        public String hash;
        public JSONObject data;
        public String actorId;
        public String changedAt;
    }

    public static final class PullPage {
        public long epoch;
        public final List<PullChange> changes = new ArrayList<PullChange>();
        public long nextSeq;
        public long highWaterSeq;
        public boolean hasMore;
        public final List<String> directives = new ArrayList<String>();
        public String dataScopeVersion;
        public String capabilityVersion;
        public String pageHash;
        public String serverTime;
        public String requestId;
    }

    public static final class PushOperation {
        public String operationId;
        public String entity;
        public String kind;
        public String key;
        public Long baseVersion;
        public String baseHash;
        public JSONObject data;
        public final List<String> dependsOn = new ArrayList<String>();
        public String clientCreatedAt;
    }

    public static final class PushResult {
        public String operationId;
        /** applied|duplicate|conflict|rejected|deferred */
        public String status;
        public String entity;
        public String key;
        public Long version;
        public String hash;
        public Long seq;
        public String code;
        public String message;
        public Long serverVersion;
        public String serverHash;
        public JSONObject serverData;
        public String serverChangedBy;
    }

    public Capabilities capabilities() throws IOException, ApiException {
        JSONObject body = request("GET", BASE + "/capabilities", null, null);
        Capabilities out = new Capabilities();
        JSONObject protocol = body.optJSONObject("protocol");
        if (protocol != null) {
            out.protocolCurrent = protocol.optInt("current", 0);
            out.protocolMinSupported = protocol.optInt("minSupported", 0);
        }
        out.registryVersion = body.optInt("registryVersion", 0);
        JSONArray registryEntities = body.optJSONArray("registryEntities");
        if (registryEntities != null) {
            for (int i = 0; i < registryEntities.length(); i++) {
                String name = registryEntities.optString(i, null);
                if (name != null) out.registryEntities.add(name);
            }
        }
        out.minAppVersionCode = body.optInt("minAppVersionCode", 0);
        out.enrolmentTestAccountsOnly =
                body.optBoolean("enrolmentTestAccountsOnly", false);
        JSONObject enrolment = body.optJSONObject("enrolment");
        if (enrolment != null) {
            java.util.Iterator<String> keys = enrolment.keys();
            while (keys.hasNext()) {
                String role = keys.next();
                if ("enrolmentTestAccountsOnly".equals(role)
                        || "testAccountsOnly".equals(role)) {
                    // Tolerate the flag nested in the enrolment map; it
                    // is not a role and must never read as one.
                    out.enrolmentTestAccountsOnly =
                            enrolment.optBoolean(role, false);
                    continue;
                }
                out.enrolment.put(role, enrolment.optBoolean(role, false));
            }
        }
        JSONObject features = body.optJSONObject("features");
        if (features != null) {
            out.featureNativeAuth = features.optBoolean("nativeAuth", false);
            out.featureBootstrap = features.optBoolean("bootstrap", false);
            out.featurePull = features.optBoolean("pull", false);
            out.featurePush = features.optBoolean("push", false);
        }
        out.serverTime = optString(body, "serverTime");
        out.requestId = optString(body, "requestId");
        return out;
    }

    public LoginResult login(String email, String password, String installationId,
                             String deviceName, int appVersionCode, int osApiLevel)
            throws IOException, ApiException {
        JSONObject payload = new JSONObject();
        try {
            payload.put("protocolVersion", SyncEntityRegistry.PROTOCOL_VERSION);
            payload.put("email", email);
            payload.put("password", password);
            payload.put("installationId", installationId);
            payload.put("deviceName", deviceName == null ? "" : deviceName);
            payload.put("appVersionCode", appVersionCode);
            payload.put("platform", "android");
            payload.put("osApiLevel", osApiLevel);
        } catch (JSONException e) {
            throw new IOException("Could not build login request.", e);
        }
        JSONObject body = request("POST", BASE + "/auth/login", null, payload);
        return parseLogin(body);
    }

    /**
     * First enrolment from the already-authenticated WebView portal
     * session: the session cookie is presented once to
     * {@code auth/enroll-session} and the server issues the same
     * device enrolment {@link #login} returns, so the user only
     * chooses an offline PIN — no second password entry. A 404/501
     * (older server without the endpoint) surfaces as ApiException
     * with {@link #isEnrollSessionUnavailable} true so callers can
     * fall back honestly to one password confirmation.
     */
    public LoginResult enrollSession(String cookieHeader, String installationId,
                                     String deviceName, int appVersionCode,
                                     int osApiLevel)
            throws IOException, ApiException {
        if (cookieHeader == null || cookieHeader.trim().isEmpty()) {
            throw new ApiException("SESSION_REQUIRED",
                    "Sign in online first, then offline mode sets up automatically.",
                    401, false, 0, null, null, null);
        }
        if (!(transport instanceof SyncTransport.CookieCapable)) {
            throw new ApiException("ENROLL_SESSION_UNAVAILABLE",
                    "Session enrolment is not available in this build.",
                    501, false, 0, null, null, null);
        }
        JSONObject payload = new JSONObject();
        try {
            payload.put("protocolVersion", SyncEntityRegistry.PROTOCOL_VERSION);
            payload.put("registryVersion", SyncEntityRegistry.REGISTRY_VERSION);
            payload.put("installationId", installationId);
            payload.put("deviceName", deviceName == null ? "" : deviceName);
            payload.put("appVersionCode", appVersionCode);
            payload.put("platform", "android");
            payload.put("osApiLevel", osApiLevel);
        } catch (JSONException e) {
            throw new IOException("Could not build enrolment request.", e);
        }
        SyncTransport.Response response = ((SyncTransport.CookieCapable) transport)
                .executeWithCookie("POST", BASE + "/auth/enroll-session",
                        cookieHeader, payload.toString());
        return parseLogin(parseBody(response));
    }

    /** True when the server has no enroll-session endpoint yet. */
    public static boolean isEnrollSessionUnavailable(ApiException failure) {
        return failure != null && (failure.httpStatus == 404
                || failure.httpStatus == 405 || failure.httpStatus == 501
                || "ENROLL_SESSION_UNAVAILABLE".equals(failure.code)
                || "NOT_FOUND".equals(failure.code));
    }

    /** Document content bytes (metadata syncs; bytes fetched on demand). */
    public static final class DocumentContent {
        public byte[] bytes;
        public String contentType;
        public String contentDisposition;
    }

    public DocumentContent downloadDocument(String deviceToken, String documentId,
                                            int maxBytes)
            throws IOException, ApiException {
        if (!(transport instanceof SyncTransport.BinaryCapable)) {
            throw new IOException("Document download is not available in this build.");
        }
        String path = BASE + "/documents/" + encodePathSegment(documentId)
                + "/content";
        SyncTransport.BinaryCapable.BinaryResponse response =
                ((SyncTransport.BinaryCapable) transport).executeBinary(
                        "GET", path, deviceToken, maxBytes);
        if (response.status < 200 || response.status >= 300) {
            throw apiExceptionFromBody(response.status,
                    new String(response.body, java.nio.charset.StandardCharsets.UTF_8),
                    response.header("Retry-After"));
        }
        DocumentContent out = new DocumentContent();
        out.bytes = response.body;
        out.contentType = response.header("Content-Type");
        out.contentDisposition = response.header("Content-Disposition");
        return out;
    }

    /** Queued offline upload; same id + same content is idempotent. */
    public JSONObject uploadDocument(String deviceToken, String id, String title,
                                     String filename, String visibility,
                                     String learnerId, String contentBase64)
            throws IOException, ApiException {
        JSONObject payload = new JSONObject();
        try {
            payload.put("id", id);
            payload.put("title", title);
            payload.put("filename", filename);
            payload.put("visibility", visibility);
            payload.put("learnerId", learnerId == null ? JSONObject.NULL : learnerId);
            payload.put("contentBase64", contentBase64);
        } catch (JSONException e) {
            throw new IOException("Could not build document upload.", e);
        }
        return request("POST", BASE + "/documents/", deviceToken, payload);
    }

    public JSONObject deleteDocument(String deviceToken, String documentId)
            throws IOException, ApiException {
        return request("DELETE",
                BASE + "/documents/" + encodePathSegment(documentId) + "/",
                deviceToken, null);
    }

    static String encodePathSegment(String value) {
        StringBuilder out = new StringBuilder();
        for (byte b : (value == null ? "" : value)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_'
                    || c == '.' || c == '~') {
                out.append((char) c);
            } else {
                out.append('%');
                out.append(Character.toUpperCase(Character.forDigit(c >> 4, 16)));
                out.append(Character.toUpperCase(Character.forDigit(c & 0xf, 16)));
            }
        }
        return out.toString();
    }

    public LoginResult refresh(String deviceToken) throws IOException, ApiException {
        JSONObject body = request("POST", BASE + "/auth/refresh", deviceToken, new JSONObject());
        return parseLogin(body);
    }

    public void logout(String deviceToken) throws IOException, ApiException {
        request("POST", BASE + "/auth/logout", deviceToken, new JSONObject());
    }

    public JSONObject me(String deviceToken) throws IOException, ApiException {
        return request("GET", BASE + "/me", deviceToken, null);
    }

    public BootstrapPage bootstrap(String deviceToken, String cursor, int pageSize,
                                   String dataScopeVersion)
            throws IOException, ApiException {
        JSONObject payload = new JSONObject();
        try {
            payload.put("registryVersion", SyncEntityRegistry.REGISTRY_VERSION);
            if (cursor != null) payload.put("cursor", cursor);
            if (pageSize > 0) payload.put("pageSize", pageSize);
            if (dataScopeVersion != null) payload.put("dataScopeVersion", dataScopeVersion);
        } catch (JSONException e) {
            throw new IOException("Could not build bootstrap request.", e);
        }
        JSONObject body = request("POST", BASE + "/sync/bootstrap", deviceToken, payload);
        BootstrapPage page = new BootstrapPage();
        page.epoch = requiredSeq(body, "epoch");
        page.snapshotSeq = requiredSeq(body, "snapshotSeq");
        page.dataScopeVersion = optString(body, "dataScopeVersion");
        page.registryVersion = body.optInt("registryVersion", 0);
        page.nextCursor = optString(body, "nextCursor");
        page.complete = body.optBoolean("complete", false);
        page.manifestHash = optString(body, "manifestHash");
        page.pageHash = optString(body, "pageHash");
        page.serverTime = optString(body, "serverTime");
        page.requestId = optString(body, "requestId");
        JSONObject counts = body.optJSONObject("counts");
        if (counts != null) {
            java.util.Iterator<String> keys = counts.keys();
            while (keys.hasNext()) {
                String entity = keys.next();
                long count = requiredSeq(counts, entity);
                if (count > Integer.MAX_VALUE) {
                    throw new ApiException("SYNC_PAGE_INVALID",
                            "The school system returned an invalid download"
                                    + " record; no records were applied.",
                            200, true, 0, page.requestId, page.serverTime, null);
                }
                page.counts.put(entity, (int) count);
            }
        }
        JSONArray rows = body.optJSONArray("rows");
        if (rows != null) {
            for (int i = 0; i < rows.length(); i++) {
                JSONObject raw = rows.optJSONObject(i);
                if (raw == null) {
                    throw invalidPage(page.requestId, page.serverTime);
                }
                BootstrapRow row = new BootstrapRow();
                row.entity = optString(raw, "entity");
                row.key = optString(raw, "key");
                if (row.entity == null || row.key == null) {
                    throw invalidPage(page.requestId, page.serverTime);
                }
                row.version = requiredSeq(raw, "version");
                row.hash = optString(raw, "hash");
                row.data = raw.optJSONObject("data");
                page.rows.add(row);
            }
        }
        return page;
    }

    public PullPage pull(String deviceToken, long sinceSeq, Long epoch,
                         String dataScopeVersion, int limit)
            throws IOException, ApiException {
        JSONObject payload = new JSONObject();
        try {
            payload.put("registryVersion", SyncEntityRegistry.REGISTRY_VERSION);
            payload.put("sinceSeq", sinceSeq);
            if (epoch != null) payload.put("epoch", epoch.longValue());
            if (dataScopeVersion != null) payload.put("dataScopeVersion", dataScopeVersion);
            if (limit > 0) payload.put("limit", limit);
        } catch (JSONException e) {
            throw new IOException("Could not build pull request.", e);
        }
        JSONObject body = request("POST", BASE + "/sync/pull", deviceToken, payload);
        PullPage page = new PullPage();
        page.epoch = requiredSeq(body, "epoch");
        page.nextSeq = requiredSeq(body, "nextSeq");
        page.highWaterSeq = requiredSeq(body, "highWaterSeq");
        if (page.nextSeq < sinceSeq || page.highWaterSeq < page.nextSeq) {
            throw new ApiException("SYNC_CURSOR_INVALID",
                    "The school system returned an invalid sync cursor; no records were applied.",
                    200, true, 0, optString(body, "requestId"),
                    optString(body, "serverTime"), null);
        }
        page.hasMore = body.optBoolean("hasMore", false);
        page.dataScopeVersion = optString(body, "dataScopeVersion");
        page.capabilityVersion = optString(body, "capabilityVersion");
        page.pageHash = optString(body, "pageHash");
        page.serverTime = optString(body, "serverTime");
        page.requestId = optString(body, "requestId");
        JSONArray directives = body.optJSONArray("directives");
        if (directives != null) {
            for (int i = 0; i < directives.length(); i++) {
                String directive = directives.optString(i, null);
                if (directive != null) page.directives.add(directive);
            }
        }
        JSONArray changes = body.optJSONArray("changes");
        if (changes != null) {
            java.util.Set<Long> seenSeqs = new java.util.HashSet<Long>();
            for (int i = 0; i < changes.length(); i++) {
                JSONObject raw = changes.optJSONObject(i);
                if (raw == null) throw invalidPage(page.requestId, page.serverTime);
                PullChange change = new PullChange();
                change.seq = requiredSeq(raw, "seq");
                change.entity = optString(raw, "entity");
                change.key = optString(raw, "key");
                change.op = optString(raw, "op");
                // Causality: one seq identifies one change, and only
                // upsert/delete exist. Anything else (duplicate seq,
                // unknown op, missing entity/key) must fail the page
                // whole instead of being skipped while the cursor
                // advances past a change that was never applied.
                if (!seenSeqs.add(change.seq) || change.entity == null
                        || change.key == null
                        || !("upsert".equals(change.op)
                                || "delete".equals(change.op))) {
                    throw invalidPage(page.requestId, page.serverTime);
                }
                change.version = raw.isNull("version") ? null
                        : Long.valueOf(requiredSeq(raw, "version"));
                change.hash = optString(raw, "hash");
                change.data = raw.optJSONObject("data");
                change.actorId = optString(raw, "actorId");
                change.changedAt = optString(raw, "changedAt");
                page.changes.add(change);
            }
        }
        // Cursor semantics (fixtures + checkpoint): sinceSeq is
        // exclusive, nextSeq is the last covered seq, highWaterSeq
        // is the server head. A page may not cover beyond nextSeq,
        // claim hasMore without progress/headroom, or omit proof.
        boolean invalid = page.pageHash == null
                || page.pageHash.trim().isEmpty()
                || (page.hasMore && (page.nextSeq <= sinceSeq
                        || page.nextSeq >= page.highWaterSeq));
        for (PullChange change : page.changes) {
            if (change.seq <= sinceSeq || change.seq > page.nextSeq) invalid = true;
        }
        if (invalid) {
            throw new ApiException("SYNC_PAGE_INVALID",
                    "The school system returned an invalid sync page; no records were applied.",
                    200, true, 0, page.requestId, page.serverTime, null);
        }
        return page;
    }

    public JSONObject checkpoint(String deviceToken, long epoch, long appliedSeq,
                                 boolean bootstrapComplete)
            throws IOException, ApiException {
        JSONObject payload = new JSONObject();
        try {
            payload.put("epoch", epoch);
            payload.put("appliedSeq", appliedSeq);
            payload.put("bootstrapComplete", bootstrapComplete);
        } catch (JSONException e) {
            throw new IOException("Could not build checkpoint request.", e);
        }
        return request("POST", BASE + "/sync/checkpoint", deviceToken, payload);
    }

    /**
     * Push a batch against the frozen S7 contract shape. Until S7 ships
     * the server will not acknowledge these; callers must treat any
     * failure as "still queued", never as applied.
     */
    public List<PushResult> push(String deviceToken, long epoch, String dataScopeVersion,
                                 List<PushOperation> operations)
            throws IOException, ApiException {
        JSONObject payload = buildPushPayload(epoch, dataScopeVersion, operations);
        JSONObject body = request("POST", BASE + "/sync/push", deviceToken, payload);
        return parsePushResults(body);
    }

    static JSONObject buildPushPayload(long epoch, String dataScopeVersion,
                                       List<PushOperation> operations) throws IOException {
        try {
            JSONObject payload = new JSONObject();
            payload.put("epoch", epoch);
            if (dataScopeVersion != null) payload.put("dataScopeVersion", dataScopeVersion);
            JSONArray ops = new JSONArray();
            for (PushOperation op : operations) {
                JSONObject raw = new JSONObject();
                raw.put("operationId", op.operationId);
                raw.put("entity", op.entity);
                raw.put("kind", op.kind);
                raw.put("key", op.key);
                raw.put("baseVersion",
                        op.baseVersion == null ? JSONObject.NULL : op.baseVersion);
                raw.put("baseHash", op.baseHash == null ? JSONObject.NULL : op.baseHash);
                raw.put("data", op.data == null ? JSONObject.NULL : op.data);
                JSONArray dependsOn = new JSONArray();
                for (String dependency : op.dependsOn) dependsOn.put(dependency);
                raw.put("dependsOn", dependsOn);
                raw.put("clientCreatedAt", op.clientCreatedAt);
                ops.put(raw);
            }
            payload.put("operations", ops);
            return payload;
        } catch (JSONException e) {
            throw new IOException("Could not build push request.", e);
        }
    }

    static List<PushResult> parsePushResults(JSONObject body) {
        List<PushResult> results = new ArrayList<PushResult>();
        JSONArray rawResults = body.optJSONArray("results");
        if (rawResults == null) return results;
        for (int i = 0; i < rawResults.length(); i++) {
            JSONObject raw = rawResults.optJSONObject(i);
            if (raw == null) continue;
            PushResult result = new PushResult();
            result.operationId = optString(raw, "operationId");
            result.status = optString(raw, "status");
            result.entity = optString(raw, "entity");
            result.key = optString(raw, "key");
            result.version = raw.isNull("version") ? null : raw.optLong("version", 0);
            result.hash = optString(raw, "hash");
            result.seq = raw.isNull("seq") ? null : raw.optLong("seq", 0);
            result.code = optString(raw, "code");
            result.message = optString(raw, "message");
            result.serverVersion =
                    raw.isNull("serverVersion") ? null : raw.optLong("serverVersion", 0);
            result.serverHash = optString(raw, "serverHash");
            result.serverData = raw.optJSONObject("serverData");
            result.serverChangedBy = optString(raw, "serverChangedBy");
            results.add(result);
        }
        return results;
    }

    private static ApiException invalidPage(String requestId, String serverTime) {
        return new ApiException("SYNC_PAGE_INVALID",
                "The school system returned an invalid sync page;"
                        + " no records were applied.",
                200, true, 0, requestId, serverTime, null);
    }

    private static long requiredSeq(JSONObject body, String key)
            throws ApiException {
        Object value = body.opt(key);
        if (!(value instanceof Number)) {
            throw new ApiException("SYNC_CURSOR_INVALID",
                    "The school system returned an invalid sync cursor; no records were applied.",
                    200, true, 0, optString(body, "requestId"),
                    optString(body, "serverTime"), null);
        }
        double number = ((Number) value).doubleValue();
        long seq = ((Number) value).longValue();
        if (seq < 0 || number != (double) seq) {
            throw new ApiException("SYNC_CURSOR_INVALID",
                    "The school system returned an invalid sync cursor; no records were applied.",
                    200, true, 0, optString(body, "requestId"),
                    optString(body, "serverTime"), null);
        }
        return seq;
    }

    private static String trimToNull(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }

    private LoginResult parseLogin(JSONObject body) {
        LoginResult out = new LoginResult();
        out.deviceId = trimToNull(optString(body, "deviceId"));
        out.schoolId = trimToNull(optString(body, "schoolId"));
        if (out.schoolId == null && body.optJSONObject("actor") != null) {
            out.schoolId = trimToNull(optString(body.optJSONObject("actor"), "schoolId"));
        }
        out.deviceToken = optString(body, "deviceToken");
        out.tokenExpiresAt = optString(body, "tokenExpiresAt");
        out.actor = body.optJSONObject("actor");
        out.capabilities = body.optJSONObject("capabilities");
        out.dataScopeVersion = optString(body, "dataScopeVersion");
        out.capabilityVersion = optString(body, "capabilityVersion");
        out.offlineGrant = body.optJSONObject("offlineGrant");
        JSONObject sync = body.optJSONObject("sync");
        if (sync != null) {
            out.epoch = sync.optLong("epoch", 0);
            out.highWaterSeq = sync.optLong("highWaterSeq", 0);
        }
        out.serverTime = optString(body, "serverTime");
        out.requestId = optString(body, "requestId");
        return out;
    }

    private JSONObject request(String method, String path, String token, JSONObject payload)
            throws IOException, ApiException {
        SyncTransport.Response response =
                transport.execute(method, path, token, payload == null ? null : payload.toString());
        return parseBody(response);
    }

    private JSONObject parseBody(SyncTransport.Response response)
            throws ApiException {
        if (response.status >= 200 && response.status < 300) {
            try {
                return response.body.isEmpty() ? new JSONObject()
                        : new JSONObject(response.body);
            } catch (JSONException e) {
                throw new ApiException("INTERNAL",
                        "The school system returned an unreadable response. Please try again.",
                        response.status, true, 0, null, null, null);
            }
        }
        throw apiExceptionFromBody(response.status, response.body,
                response.header("Retry-After"));
    }

    private static ApiException apiExceptionFromBody(int status, String rawBody,
                                                     String retryHeader) {
        JSONObject body;
        try {
            body = rawBody == null || rawBody.isEmpty()
                    ? new JSONObject() : new JSONObject(rawBody);
        } catch (JSONException e) {
            body = new JSONObject();
        }
        JSONObject error = body.optJSONObject("error");
        String code = error == null ? "INTERNAL" : optString(error, "code");
        if (code == null) code = status == 404 ? "NOT_FOUND" : "INTERNAL";
        String message = error == null ? null : optString(error, "message");
        if (message == null) {
            message = status == 404
                    ? "This sync feature is not available on the school system yet."
                    : "Something went wrong. Please try again.";
        }
        boolean retryable = error != null && error.optBoolean("retryable", false);
        if (status >= 500) retryable = true;
        long retryAfter = 0;
        if (retryHeader != null) {
            try {
                retryAfter = Long.parseLong(retryHeader.trim());
            } catch (NumberFormatException ignored) {
                retryAfter = 0;
            }
        }
        return new ApiException(code, message, status, retryable, retryAfter,
                optString(body, "requestId"), optString(body, "serverTime"),
                error == null ? null : error.optJSONObject("details"));
    }

    static String optString(JSONObject object, String key) {
        if (object == null || object.isNull(key)) return null;
        String value = object.optString(key, null);
        return value == null || value.isEmpty() ? null : value;
    }
}
