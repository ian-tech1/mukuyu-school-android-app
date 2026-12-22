package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.os.StatFs;
import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Log;
import androidx.room.Room;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.io.File;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.TimeZone;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Room-backed encrypted snapshot, offline authorization token and durable offline mark queue. */
public final class OfflineCacheStore {
    private static final Object AUTHORIZED_WORKSPACE_LOCK = new Object();
    private static long authorizedWorkspaceGeneration;
    private static final String DB_NAME = "mukuyu_offline_cache.db";
    private static final String KEY_ALIAS = "mukuyu.offline.cache.v1";
    private static final Object KEY_LOCK = new Object();
    private static final int CRYPTO_FORMAT_VERSION = 1;
    private static final int IV_BYTES = 12;
    private static final int KEYSTORE_READY_ATTEMPTS = 8;
    private static final long KEYSTORE_READY_RETRY_MS = 120L;
    private static final int ENCRYPT_RETRY_ATTEMPTS = 4;
    private static final long ENCRYPT_RETRY_MS = 100L;
    private static final int ROOM_WRITE_RETRY_ATTEMPTS = 4;
    private static final long ROOM_WRITE_RETRY_MS = 120L;
    private static final int MAX_MODULE_BYTES = 4 * 1024 * 1024;
    private static final int MIN_ENROLLMENT_TOKEN_LENGTH = 40;
    private static final int MAX_ENROLLMENT_TOKEN_LENGTH = 100;
    private static final java.util.Set<String> AUTHORIZED_MODULE_KEYS = new java.util.HashSet<>(Arrays.asList(
        "newsletters_inbox", "newsletters_sent", "communications_inbox", "communications_sent",
        "communications_options", "communications_drafts", "school_services_latest",
        "school_services_sensitive", "school_services_private", "school_services_drafts",
        "parent_feedback", "parent_feedback_status_queue", "parent_feedback_reply_drafts"));
    public static final String OP_PENDING = "pending";
    public static final String OP_CONFLICT = "conflict";

    /**
     * The Keystore key is missing while encrypted rows remain. Encryption
     * fails closed with this error instead of silently creating a
     * replacement key that would orphan the existing ciphertext and queues.
     * The ciphertext format, envelope and key alias are unchanged.
     */
    public static final class KeyUnavailableException extends GeneralSecurityException {
        public KeyUnavailableException(String message) {
            super(message);
        }
    }
    private static volatile OfflineRoomDatabase databaseInstance;
    // Process-wide decrypted-workspace cache (ANR fix): status/routing
    // callers used to re-read chunked hex + Keystore-decrypt + validate
    // the multi-MB envelope many times per cold start. Keyed by row
    // meta (actorHash+savedAt+cipher length); any save changes the key
    // or bumps the write counter below. Plaintext lives only in process
    // memory, same trust boundary as every existing caller receiving it.
    private static volatile String cachedWorkspaceRaw;
    private static volatile String cachedWorkspaceKey;
    // ANR round 2: verified actor binding cache. currentAuthorizedActorHash
    // used to chunk-read + decrypt + fully validate the multi-MB envelope
    // on EVERY call (token checks, snapshot reads, mark saves...).
    private static volatile String cachedActorHash;
    private static volatile String cachedActorId;
    private static volatile String cachedActorKey;
    private static volatile long workspaceWriteCounter;
    static String workspaceCacheKey(String actorHash, String savedAt, Integer payloadLength, long writes) {
        return actorHash + "|" + savedAt + "|" + payloadLength + "|" + writes;
    }
    static void invalidateWorkspaceCache() {
        workspaceWriteCounter++;
        cachedWorkspaceRaw = null;
        cachedWorkspaceKey = null;
        cachedActorHash = null;
        cachedActorId = null;
        cachedActorKey = null;
    }

    public static final class PendingOperation {
        public final long id;
        public final String status;
        public final JSONObject payload;
        PendingOperation(long id, String status, JSONObject payload) {
            this.id = id;
            this.status = status;
            this.payload = payload;
        }
    }

    private final OfflineCacheDao dao;
    private final Context appContext;

    public OfflineCacheStore(Context context) {
        appContext = context.getApplicationContext();
        dao = getDatabase(appContext).cacheDao();
    }

    /**
     * Enqueue a generic local-first operation. The UUID is the client idempotency
     * key and is persisted before any network attempt; duplicate replay therefore
     * resolves to the same row instead of creating a second school mutation.
     */
    public synchronized String enqueueLocalFirstOperation(String schoolId, String actorId,
                                                           String entityType, String entityId,
                                                           String kind, JSONObject payload,
                                                           Long baseRevision, String baseHash)
            throws GeneralSecurityException, JSONException {
        if (schoolId == null || schoolId.trim().isEmpty()) throw new JSONException("schoolId is required");
        if (actorId == null || actorId.trim().isEmpty()) throw new JSONException("actorId is required");
        if (entityType == null || entityType.trim().isEmpty()) throw new JSONException("entityType is required");
        if (entityId == null || entityId.trim().isEmpty()) throw new JSONException("entityId is required");
        if (kind == null || kind.trim().isEmpty()) throw new JSONException("kind is required");
        if (payload == null) throw new JSONException("payload is required");
        // Queued work is bound to the currently authorized actor: a row must
        // never be created for an account that is not the bound workspace
        // actor, so it cannot later be synced or seen under another account.
        String boundActorHash = currentAuthorizedActorHash();
        if (boundActorHash == null || !boundActorHash.equals(hashActorId(actorId))) {
            throw new GeneralSecurityException(
                "Offline changes can only be queued for the currently signed-in account.");
        }
        String operationId = UUID.randomUUID().toString();
        String timestamp = currentTimestamp();
        LocalFirstOperationEntity row = new LocalFirstOperationEntity(
                operationId, schoolId, actorId, entityType, entityId, kind,
                encrypt(payload.toString()), baseRevision, baseHash, OP_PENDING, 0,
                null, null, timestamp, timestamp, null);
        dao.insertLocalFirstOperation(row);
        // Network constraints keep this harmless while offline; the same unique
        // work is also requested by connectivity callbacks and app startup.
        OfflineSyncWorker.schedule(appContext);
        return operationId;
    }

    public synchronized int countLocalFirstOperations(String status) {
        return dao.countLocalFirstOperations(status);
    }

    private static OfflineRoomDatabase getDatabase(Context context) {
        OfflineRoomDatabase database = databaseInstance;
        if (database != null && database.isOpen()) return database;
        synchronized (OfflineCacheStore.class) {
            database = databaseInstance;
            if (database != null && database.isOpen()) return database;
            OfflineRoomDatabase candidate = Room.databaseBuilder(
                    context,
                    OfflineRoomDatabase.class,
                    DB_NAME)
                .addMigrations(OfflineRoomDatabase.ALL_MIGRATIONS)
                .addCallback(OfflineRoomDatabase.INITIALIZATION_CALLBACK)
                // Existing UI callers use this compatibility facade; network and bulk work run off-thread.
                // A future fully asynchronous facade should replace this without changing the Room schema.
                .allowMainThreadQueries()
                .build();
            try {
                candidate.getOpenHelper().getWritableDatabase();
                databaseInstance = candidate;
                return candidate;
            } catch (RuntimeException exception) {
                candidate.close();
                throw exception;
            }
        }
    }

    public synchronized void saveToken(String token) throws GeneralSecurityException {
        dao.saveTokenCipher(encrypt(token), currentAuthorizedActorHash());
    }

    /** Persist an enrollment token only for the account represented by the local workspace. */
    public synchronized void saveTokenForActor(String token, String actorId) throws Exception {
        if (actorId == null || actorId.trim().isEmpty()) throw new GeneralSecurityException("The signed-in account is missing.");
        if (!isValidOfflineSyncToken(token)) throw new GeneralSecurityException("The enrolled-device authorization format is invalid.");
        byte[] encrypted = encrypt(token);
        String actorHash = hashActorId(actorId);
        RuntimeException lastStorageFailure = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                if (!dao.saveTokenCipherForActor(encrypted, actorHash)) {
                    throw new GeneralSecurityException("The signed-in account changed while offline edits are pending. Synchronize or clear those edits before changing accounts.");
                }
                return;
            } catch (GeneralSecurityException failure) {
                throw failure;
            } catch (RuntimeException failure) {
                lastStorageFailure = failure;
                if (!isTransientDatabaseFailure(failure) || attempt == 2) throw failure;
                SystemClock.sleep(75L * (attempt + 1));
            }
        }
        if (lastStorageFailure != null) throw lastStorageFailure;
    }

    static boolean isValidOfflineSyncToken(String token) {
        return token != null
            && token.length() >= MIN_ENROLLMENT_TOKEN_LENGTH
            && token.length() <= MAX_ENROLLMENT_TOKEN_LENGTH
            && token.matches("[A-Za-z0-9_-]+");
    }

    private static boolean isTransientDatabaseFailure(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            String type = current.getClass().getSimpleName().toLowerCase(Locale.ROOT);
            String message = current.getMessage() == null ? "" : current.getMessage().toLowerCase(Locale.ROOT);
            if (type.contains("busy") || type.contains("locked") || type.contains("constraint")
                || type.contains("readonly") || type.contains("ioexception")
                || message.contains("database is locked") || message.contains("database busy")
                || message.contains("unique constraint") || message.contains("readonly database")
                || message.contains("disk i/o")) return true;
            current = current.getCause();
        }
        return false;
    }

    public synchronized String getToken() throws GeneralSecurityException {
        // Meta + token chunk only: getState() also chunk-read the whole
        // paired snapshot blob just to return the small token.
        OfflineCacheDao.StateMeta state = dao.getStateMeta();
        if (state == null || state.tokenLength == null) return null;
        String currentActorHash = currentAuthorizedActorHash();
        if (currentActorHash == null) return null;
        if (!actorHashEquals(state.tokenActorHash, currentActorHash)) return null;
        byte[] cipher = OfflineCacheDao.readChunkedHex(state.tokenLength,
            offset -> dao.getTokenChunk(offset, OfflineCacheDao.BLOB_CHUNK_BYTES));
        return cipher == null ? null : decrypt(cipher);
    }

    public synchronized String getTokenForActor(String actorId) throws Exception {
        if (actorId == null || actorId.trim().isEmpty()) return null;
        String expectedHash = hashActorId(actorId);
        if (!expectedHash.equals(currentAuthorizedActorHash())) return null;
        OfflineCacheDao.StateMeta state = dao.getStateMeta();
        if (state == null || state.tokenLength == null) return null;
        if (!expectedHash.equals(state.tokenActorHash)) return null;
        byte[] cipher = OfflineCacheDao.readChunkedHex(state.tokenLength,
            offset -> dao.getTokenChunk(offset, OfflineCacheDao.BLOB_CHUNK_BYTES));
        return cipher == null ? null : decrypt(cipher);
    }

    /** Remove only the server offline authorization token; preserve cached data and queued edits. */
    public synchronized void clearToken() {
        dao.updateToken(null, null);
    }

    public synchronized void saveSnapshot(String json, String savedAt, String expectedActorHash)
            throws GeneralSecurityException {
        String currentActorHash = currentAuthorizedActorHash();
        if (expectedActorHash == null || currentActorHash == null || !expectedActorHash.equals(currentActorHash)) {
            throw new GeneralSecurityException("A verified matching signed-in account is required before saving a standalone offline snapshot.");
        }
        if (!dao.saveSnapshotForActor(encrypt(json), savedAt, expectedActorHash)) {
            throw new GeneralSecurityException("The signed-in account changed before the offline snapshot could be saved.");
        }
    }

    synchronized String getCurrentAuthorizedActorHash() throws GeneralSecurityException {
        return currentAuthorizedActorHash();
    }

    public synchronized void saveRestoredSnapshot(String json, String savedAt, String backupActorHash)
            throws GeneralSecurityException {
        if (backupActorHash == null) {
            throw new GeneralSecurityException("The backup has no verified school-account binding. The current offline snapshot was not changed.");
        }
        saveSnapshot(json, savedAt, backupActorHash);
    }

    public synchronized String getSnapshot() throws GeneralSecurityException {
        OfflineCacheDao.StateMeta state = dao.getStateMeta();
        if (state == null || state.snapshotLength == null) return null;
        String currentActorHash = currentAuthorizedActorHash();
        if (currentActorHash == null) return null;
        if (!currentActorHash.equals(state.snapshotActorHash)) return null;
        byte[] cipher = OfflineCacheDao.readChunkedHex(state.snapshotLength,
            offset -> dao.getSnapshotChunk(offset, OfflineCacheDao.BLOB_CHUNK_BYTES));
        return cipher == null ? null : decrypt(cipher);
    }

    /** Read only a paired snapshot whose persisted actor binding matches this authorized account. */
    public synchronized String getSnapshotForActor(String actorId) throws Exception {
        if (actorId == null || actorId.trim().isEmpty()) return null;
        String expectedHash = hashActorId(actorId);
        if (!expectedHash.equals(currentAuthorizedActorHash())) return null;
        OfflineCacheDao.StateMeta state = dao.getStateMeta();
        if (state == null || state.snapshotLength == null) return null;
        if (!expectedHash.equals(state.snapshotActorHash)) return null;
        byte[] cipher = OfflineCacheDao.readChunkedHex(state.snapshotLength,
            offset -> dao.getSnapshotChunk(offset, OfflineCacheDao.BLOB_CHUNK_BYTES));
        return cipher == null ? null : decrypt(cipher);
    }

    public synchronized String getSavedAt() {
        OfflineCacheDao.StateMeta state = dao.getStateMeta();
        try {
            String actorHash = currentAuthorizedActorHash();
            if (state != null && !actorHashEquals(state.snapshotActorHash, actorHash)) return null;
        } catch (GeneralSecurityException ignored) {
            return null;
        }
        return state == null ? null : state.savedAt;
    }

    public synchronized String getSavedAtForActor(String actorId) throws Exception {
        if (actorId == null || actorId.trim().isEmpty()) return null;
        String expectedHash = hashActorId(actorId);
        if (!expectedHash.equals(currentAuthorizedActorHash())) return null;
        OfflineCacheDao.StateMeta state = dao.getStateMeta();
        if (state == null) return null;
        if (!expectedHash.equals(state.snapshotActorHash)) return null;
        return state.savedAt;
    }

    private boolean actorHashEquals(String left, String right) {
        return left != null && left.equals(right);
    }

    private String currentAuthorizedActorHash() throws GeneralSecurityException {
        OfflineCacheDao.WorkspaceMeta meta = dao.getAuthorizedWorkspaceMeta();
        if (meta == null || meta.payloadLength == null) return null;
        String key = workspaceCacheKey(meta.actorHash, meta.savedAt,
            meta.payloadLength, workspaceWriteCounter);
        if (key.equals(cachedActorKey) && cachedActorHash != null) {
            return cachedActorHash;
        }
        AuthorizedWorkspaceEntity saved = dao.getAuthorizedWorkspace();
        if (saved == null || saved.payloadCipher == null) return null;
        try {
            JSONObject payload = new JSONObject(decrypt(saved.payloadCipher));
            String actorId = payload.optString("actorId", "");
            if (actorId.isEmpty() || !hashActorId(actorId).equals(saved.actorHash)) {
                throw new GeneralSecurityException("The saved account binding could not be verified.");
            }
            AuthorizedWorkspaceValidator.validate(actorId, payload.toString());
            cachedActorHash = saved.actorHash;
            cachedActorId = actorId;
            cachedActorKey = key;
            return saved.actorHash;
        } catch (GeneralSecurityException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new GeneralSecurityException("The saved account binding could not be verified.", exception);
        }
    }

    /** Verified bound actor id without parsing the whole envelope per call. */
    public synchronized String getAuthorizedActorId() throws GeneralSecurityException {
        if (currentAuthorizedActorHash() == null) return null;
        return cachedActorId;
    }

    /**
     * Cheap meta-only key for caching readiness/status lines: changes
     * whenever workspace, snapshot, pending count or sync stamps change,
     * without decrypting anything.
     */
    public synchronized String readinessCacheKey(boolean online) {
        OfflineCacheDao.WorkspaceMeta workspace = dao.getAuthorizedWorkspaceMeta();
        OfflineCacheDao.StateMeta state = dao.getStateMeta();
        return (online ? "on" : "off") + "|" + workspaceWriteCounter
            + "|" + (workspace == null ? "-" : workspace.actorHash + "," + workspace.savedAt + "," + workspace.payloadLength)
            + "|" + (state == null ? "-" : state.snapshotActorHash + "," + state.savedAt + "," + state.snapshotLength + "," + state.tokenLength)
            + "|" + dao.countOperations()
            + "|" + dao.getLastSuccessfulSyncAt();
    }

    private AuthorizedWorkspaceEntity workspaceWithSnapshot(String actorId, JSONObject snapshot) throws Exception {
        String expectedHash = hashActorId(actorId);
        AuthorizedWorkspaceEntity saved = dao.getAuthorizedWorkspace();
        if (saved == null || !expectedHash.equals(saved.actorHash)) {
            throw new GeneralSecurityException("The active offline workspace account changed during synchronization.");
        }
        JSONObject payload = new JSONObject(decrypt(saved.payloadCipher));
        if (!actorId.equals(payload.optString("actorId", ""))) {
            throw new GeneralSecurityException("The active offline workspace account changed during synchronization.");
        }
        payload.put("offlineSnapshot", new JSONObject(snapshot.toString()));
        JSONObject validated = AuthorizedWorkspaceValidator.validate(actorId, payload.toString());
        return new AuthorizedWorkspaceEntity(1, saved.actorHash, encrypt(validated.toString()), saved.savedAt);
    }

    /** Save an authenticated session Workspace separately from the enrolled snapshot and operation queue. */
    public synchronized String saveAuthorizedWorkspace(String actorId, String rawWorkspace) throws Exception {
        return saveAuthorizedWorkspace(actorId, rawWorkspace, currentAuthorizedWorkspaceGeneration());
    }

    /**
     * Save only if no explicit local-data clear has occurred since the trusted page handed off this payload.
     * Serializing this check and write against forgetAll prevents an already queued bridge callback from
     * resurrecting data after the user confirms deletion.
     */
    public synchronized String saveAuthorizedWorkspace(String actorId, String rawWorkspace, long expectedGeneration) throws Exception {
        synchronized (AUTHORIZED_WORKSPACE_LOCK) {
            if (expectedGeneration != authorizedWorkspaceGeneration) {
                throw new GeneralSecurityException("The local cache was cleared before this Workspace handoff could be saved.");
            }
            JSONObject workspace = AuthorizedWorkspaceValidator.validate(actorId, rawWorkspace);
            String actorHash = hashActorId(actorId);
            OfflineCacheDao.WorkspaceMeta currentMeta = dao.getAuthorizedWorkspaceMeta();
            boolean hasCurrent = currentMeta != null && currentMeta.payloadLength != null;
            if (hasCurrent && !actorHash.equals(currentMeta.actorHash) && dao.hasQueuedOperations()) {
                throw new GeneralSecurityException("The signed-in account changed while offline edits are pending. The existing workspace and queued edits were preserved.");
            }
            if (hasCurrent && actorHash.equals(currentMeta.actorHash)) {
                // Same-actor re-save (e.g. a newer login/workspace handoff)
                // must not erase the separately cached module GET snapshots
                // stored inside the previous envelope. Preserve allow-listed
                // entries with their original savedAt timestamps, let any
                // module caches in the incoming handoff win per key, then
                // re-validate the merged envelope before encrypting. A
                // different actor never inherits the previous caches: this
                // branch is same-actor only, and module reads stay
                // actor-bound. If the previous envelope is unreadable, the
                // authenticated incoming workspace still saves (module
                // caches are re-fetchable GET snapshots, not pending work);
                // only the exception type is logged.
                try {
                    String previousRaw = getAuthorizedWorkspace();
                    JSONObject previousEnvelope = previousRaw == null
                        ? new JSONObject() : new JSONObject(previousRaw);
                    JSONObject previousModules = previousEnvelope.optJSONObject("moduleCaches");
                    if (previousModules != null) {
                        JSONObject mergedModules = new JSONObject();
                        java.util.Iterator<String> keys = previousModules.keys();
                        while (keys.hasNext()) {
                            String key = keys.next();
                            JSONObject entry = previousModules.optJSONObject(key);
                            if (AUTHORIZED_MODULE_KEYS.contains(key) && entry != null
                                && entry.has("data") && !entry.optString("savedAt", "").isEmpty()) {
                                mergedModules.put(key, entry);
                            }
                        }
                        JSONObject incomingModules = workspace.optJSONObject("moduleCaches");
                        if (incomingModules != null) {
                            java.util.Iterator<String> incomingKeys = incomingModules.keys();
                            while (incomingKeys.hasNext()) {
                                String key = incomingKeys.next();
                                mergedModules.put(key, incomingModules.get(key));
                            }
                        }
                        if (mergedModules.length() > 0) {
                            workspace.put("moduleCaches", mergedModules);
                            workspace = AuthorizedWorkspaceValidator.validate(actorId, workspace.toString());
                        }
                    }
                } catch (Exception preservationFailure) {
                    Log.w("OfflineCacheStore", "Previous module caches could not be preserved ("
                        + preservationFailure.getClass().getSimpleName()
                        + "); the authenticated workspace was still saved.");
                }
            }
            // Android CursorWindow (~2 MB) cannot read back an oversized
            // single-row blob: preserved module caches must never make the
            // authorization envelope unreadable. Module caches are
            // re-fetchable GET snapshots; drop them before the core save.
            if (workspace.toString().getBytes(StandardCharsets.UTF_8).length > 1_500_000
                    && workspace.has("moduleCaches")) {
                workspace.remove("moduleCaches");
                workspace = AuthorizedWorkspaceValidator.validate(actorId, workspace.toString());
                Log.w("OfflineCacheStore", "Dropped preserved module caches to keep the workspace envelope readable.");
            }
            String timestamp = currentTimestamp();
            // Invalidate only now: earlier invalidation forced a full
            // re-decrypt of the previous envelope above (ANR round 2).
            invalidateWorkspaceCache();
            byte[] encrypted = encrypt(workspace.toString());
            AuthorizedWorkspaceEntity row = new AuthorizedWorkspaceEntity(1, actorHash, encrypted, timestamp);
            RuntimeException lastStorageFailure = null;
            for (int attempt = 0; attempt < ROOM_WRITE_RETRY_ATTEMPTS; attempt++) {
                try {
                    if (!dao.saveWorkspaceWithoutSwitchingPendingEdits(row)) {
                        throw new GeneralSecurityException("The signed-in account changed while paired edits were pending. The existing workspace and queued edits were preserved.");
                    }
                    // Do not let the caller report an offline-ready state until the encrypted
                    // row can be decrypted and validated again from Room.
                    String persisted = getAuthorizedWorkspace();
                    if (persisted == null || !actorId.equals(new JSONObject(persisted).optString("actorId", ""))) {
                        throw new GeneralSecurityException("The encrypted account workspace was not readable after saving.");
                    }
                    return timestamp;
                } catch (GeneralSecurityException failure) {
                    throw failure;
                } catch (JSONException failure) {
                    throw failure;
                } catch (RuntimeException failure) {
                    lastStorageFailure = failure;
                    if (!isTransientDatabaseFailure(failure) || attempt + 1 >= ROOM_WRITE_RETRY_ATTEMPTS) throw failure;
                    SystemClock.sleep(ROOM_WRITE_RETRY_MS * (attempt + 1));
                }
            }
            throw lastStorageFailure == null
                ? new GeneralSecurityException("The encrypted account workspace could not be committed to local storage.")
                : lastStorageFailure;
        }
    }

    /** Cache an already-authorized independent GET result inside the same encrypted, account-bound Room row. */
    public synchronized void saveAuthorizedModule(String actorId, String moduleKey, String rawData,
                                                   long expectedGeneration) throws Exception {
        synchronized (AUTHORIZED_WORKSPACE_LOCK) {
            if (expectedGeneration != authorizedWorkspaceGeneration) throw new GeneralSecurityException("The local cache was cleared before this module handoff could be saved.");
            if (!AUTHORIZED_MODULE_KEYS.contains(moduleKey)) throw new JSONException("This portal module is not approved for offline caching.");
            if (rawData == null || rawData.getBytes(StandardCharsets.UTF_8).length > MAX_MODULE_BYTES) throw new JSONException("The module data exceeds the 4 MB local safety limit.");
            OfflineCacheDao.WorkspaceMeta meta = dao.getAuthorizedWorkspaceMeta();
            String actorHash = hashActorId(actorId);
            if (meta == null || !actorHash.equals(meta.actorHash)) throw new GeneralSecurityException("The signed-in account does not match the local module cache.");
            // Cached decrypted envelope (validated when saved); only the
            // new module payload needs the credential-field check.
            String cachedRaw = getAuthorizedWorkspace();
            if (cachedRaw == null) throw new GeneralSecurityException("The signed-in account does not match the local module cache.");
            JSONObject envelope = new JSONObject(cachedRaw);
            JSONObject modules = envelope.optJSONObject("moduleCaches");
            if (modules == null) modules = new JSONObject();
            Object moduleData = new JSONObjectOrArray(rawData).value;
            AuthorizedWorkspaceValidator.rejectCredentialFieldsIn(moduleData);
            JSONObject entry = new JSONObject().put("savedAt", currentTimestamp()).put("data", moduleData);
            modules.put(moduleKey, entry);
            envelope.put("moduleCaches", modules);
            // Bound total envelope growth: module caches are re-fetchable
            // GET snapshots, so evict other modules before this save can
            // make the authorization envelope huge (chunked DAO reads keep
            // it readable, but unbounded growth wastes phone storage).
            if (envelope.toString().getBytes(StandardCharsets.UTF_8).length > 4 * 1024 * 1024) {
                JSONObject onlyThis = new JSONObject().put(moduleKey, entry);
                envelope.put("moduleCaches", onlyThis);
            }
            invalidateWorkspaceCache();
            if (!dao.saveWorkspaceForActor(actorHash,
                    new AuthorizedWorkspaceEntity(1, actorHash, encrypt(envelope.toString()), meta.savedAt))) {
                throw new GeneralSecurityException("The active offline account changed while this module was being cached.");
            }
        }
    }

    /** Return a fresh module cache only for the currently bound actor; stale/corrupt data is not deleted. */
    public synchronized String getAuthorizedModule(String actorId, String moduleKey, long maxAgeMs) throws Exception {
        if (!AUTHORIZED_MODULE_KEYS.contains(moduleKey) || maxAgeMs < 0) return null;
        OfflineCacheDao.WorkspaceMeta meta = dao.getAuthorizedWorkspaceMeta();
        if (meta == null || !hashActorId(actorId).equals(meta.actorHash)) return null;
        String cachedRaw = getAuthorizedWorkspace();
        if (cachedRaw == null) return null;
        JSONObject envelope = new JSONObject(cachedRaw);
        JSONObject modules = envelope.optJSONObject("moduleCaches");
        JSONObject entry = modules == null ? null : modules.optJSONObject(moduleKey);
        if (entry == null) return null;
        String timestamp = entry.optString("savedAt", "");
        long savedTime;
        try {
            SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            parser.setTimeZone(TimeZone.getTimeZone("UTC"));
            parser.setLenient(false);
            Date parsed = parser.parse(timestamp);
            if (parsed == null) return null;
            savedTime = parsed.getTime();
        }
        catch (Exception invalidTimestamp) { return null; }
        long age = System.currentTimeMillis() - savedTime;
        if (age < -5 * 60_000L || age > maxAgeMs) return null;
        return new JSONObject().put("savedAt", timestamp).put("data", entry.get("data")).toString();
    }

    private static final class JSONObjectOrArray {
        final Object value;
        JSONObjectOrArray(String raw) throws JSONException {
            Object parsed = new org.json.JSONTokener(raw).nextValue();
            if (!(parsed instanceof JSONObject) && !(parsed instanceof JSONArray)) throw new JSONException("Portal module data must be a JSON object or array.");
            value = parsed;
        }
    }

    public static long currentAuthorizedWorkspaceGeneration() {
        synchronized (AUTHORIZED_WORKSPACE_LOCK) {
            return authorizedWorkspaceGeneration;
        }
    }

    /** Return a validated account-bound workspace; corrupt or mismatched data is reported, never silently replaced. */
    public synchronized String getAuthorizedWorkspace() throws Exception {
        OfflineCacheDao.WorkspaceMeta meta = dao.getAuthorizedWorkspaceMeta();
        if (meta == null || meta.payloadLength == null) return null;
        String key = workspaceCacheKey(meta.actorHash, meta.savedAt, meta.payloadLength, workspaceWriteCounter);
        String cached = cachedWorkspaceRaw;
        if (cached != null && key.equals(cachedWorkspaceKey)) return cached;
        AuthorizedWorkspaceEntity saved = dao.getAuthorizedWorkspace();
        if (saved == null || saved.payloadCipher == null) return null;
        String raw = decrypt(saved.payloadCipher);
        JSONObject payload = new JSONObject(raw);
        JSONObject workspace = payload.optJSONObject("workspace");
        JSONObject me = workspace == null ? null : workspace.optJSONObject("me");
        String actorId = payload.optString("actorId", "");
        if (me == null || !actorId.equals(me.optString("id", "")) || !hashActorId(actorId).equals(saved.actorHash)) {
            throw new GeneralSecurityException("The saved portal workspace account binding could not be verified.");
        }
        AuthorizedWorkspaceValidator.validate(actorId, raw);
        cachedWorkspaceRaw = raw;
        cachedWorkspaceKey = key;
        return raw;
    }

    public synchronized String getAuthorizedWorkspaceSavedAt() {
        // Meta-only: never load the multi-MB payload for a timestamp.
        OfflineCacheDao.WorkspaceMeta meta = dao.getAuthorizedWorkspaceMeta();
        return meta == null ? null : meta.savedAt;
    }

    public synchronized String getLastSyncAttemptAt() {
        return dao.getLastSyncAttemptAt();
    }

    public synchronized String getLastSuccessfulSyncAt() {
        return dao.getLastSuccessfulSyncAt();
    }

    public synchronized String getLastSyncStatus() {
        return dao.getLastSyncStatus();
    }

    /** Mark the durable beginning of a sync attempt so an interrupted process is visible after restart. */
    public synchronized String recordSyncStarted() {
        String timestamp = currentTimestamp();
        dao.recordSyncStarted(timestamp);
        return timestamp;
    }

    /** Record a failed request without advancing the last fully successful sync timestamp. */
    public synchronized void recordSyncFailure(String timestamp) {
        try {
            dao.recordSyncFailed(timestamp);
        } catch (Exception exception) {
            Log.w("OfflineCacheStore", "Could not persist sync failure status (" + exception.getClass().getSimpleName() + ").");
        }
    }

    public synchronized String getDatabaseStatus() {
        String initializedAt = dao.getInitializedAt();
        return initializedAt == null
            ? "Local Room/SQLite database opened; initialization details are unavailable."
            : "Local Room/SQLite database ready · initialized " + initializedAt;
    }

    /** Run a read-only quick check and report coarse storage usage; never modifies local records. */
    public synchronized String checkDatabaseHealth() {
        OfflineRoomDatabase database = databaseInstance;
        if (database == null || !database.isOpen()) {
            return "Local database is not open. No recovery or deletion was attempted.";
        }
        try {
            boolean healthy = OfflineRoomDatabase.integrityCheckOk(database.getOpenHelper().getReadableDatabase());
            if (!healthy) {
                return "Integrity check did not pass. No data was changed; keep the app installed and contact the school administrator before attempting recovery.";
            }
            File databaseFile = appContext.getDatabasePath(DB_NAME);
            File writeAheadLog = new File(databaseFile.getPath() + "-wal");
            String storage = "Stored data: " + formatBytes(databaseFile.length() + writeAheadLog.length());
            File parent = databaseFile.getParentFile();
            if (parent != null && parent.exists()) {
                StatFs stats = new StatFs(parent.getAbsolutePath());
                storage += " · device storage available: " + formatBytes(stats.getAvailableBytes());
            }
            return "Integrity check passed. " + storage + ". Read-only check; no records were changed.";
        } catch (Exception exception) {
            Log.w("OfflineCacheStore", "Offline database health check failed (" + exception.getClass().getSimpleName() + ").");
            return "Integrity or storage check could not complete. No recovery or deletion was attempted; preserve this app installation and seek administrator help.";
        }
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double value = bytes;
        String[] units = {"KB", "MB", "GB", "TB"};
        int unit = -1;
        do {
            value /= 1024.0;
            unit++;
        } while (value >= 1024.0 && unit < units.length - 1);
        return String.format(Locale.US, "%.1f %s", value, units[unit]);
    }

    /** Validate, optimistically apply, and encrypt a mark plus its original server base in one Room transaction. */
    public synchronized void saveOfflineMark(JSONObject mark) throws Exception {
        String token = getToken();
        if (token == null || token.isEmpty()) throw new GeneralSecurityException("Complete automatic offline enrollment after an authorized online sign-in before editing offline marks.");
        String workspaceRaw = getAuthorizedWorkspace();
        if (workspaceRaw == null) throw new GeneralSecurityException("A verified account workspace is required before editing offline marks.");
        String actorId = new JSONObject(workspaceRaw).optString("actorId", "");
        if (actorId.isEmpty()) throw new GeneralSecurityException("The authorized account identifier is missing.");
        OfflineMarkChange.validateRow(mark);
        String raw = getSnapshotForActor(actorId);
        if (raw == null || raw.trim().isEmpty()) throw new JSONException("Sync an approved school snapshot before entering offline marks.");
        JSONObject snapshot = new JSONObject(raw);
        OfflineSnapshotValidator.validate(snapshot);
        String key = OfflineMarkChange.recordKey(mark);
        String baseHash = null;
        long operationId = 0;
        for (OfflinePendingOperationEntity entity : dao.getOperations()) {
            JSONObject payload = new JSONObject(decrypt(entity.payloadCipher));
            if (!"marks".equals(payload.optString("entity")) || !key.equals(payload.optString("key"))) continue;
            if (OP_CONFLICT.equals(entity.status)) throw new JSONException("Resolve this mark conflict before editing the same mark again.");
            operationId = entity.id;
            Object base = payload.opt("baseHash");
            baseHash = base == null || base == JSONObject.NULL ? null : String.valueOf(base);
            break;
        }
        if (operationId == 0) {
            JSONObject baseRow = OfflineMarkChange.findByKey(snapshot.optJSONArray("marks"), key);
            if (baseRow != null) baseHash = OfflineMarkChange.rowHash(baseRow);
        }
        JSONObject operation = new JSONObject();
        operation.put("entity", "marks");
        operation.put("key", key);
        operation.put("baseHash", baseHash == null ? JSONObject.NULL : baseHash);
        operation.put("data", mark);
        OfflineMarkChange.upsertSnapshot(snapshot, mark);
        OfflineSnapshotValidator.validate(snapshot);
        String timestamp = currentTimestamp();
        OfflinePendingOperationEntity queued = new OfflinePendingOperationEntity(
            operationId, encrypt(operation.toString()), OP_PENDING, timestamp);
        AuthorizedWorkspaceEntity updatedWorkspace = workspaceWithSnapshot(actorId, snapshot);
        String actorHash = hashActorId(actorId);
        if (!dao.saveOfflineMarkForActor(encrypt(snapshot.toString()), timestamp, actorHash, queued, updatedWorkspace)) {
            throw new GeneralSecurityException("The active offline account changed before the mark could be saved.");
        }
        // Verify both sides of the atomic write before returning success to the UI.
        JSONObject persistedSnapshot = new JSONObject(getSnapshotForActor(actorId));
        OfflineSnapshotValidator.validate(persistedSnapshot);
        JSONObject persistedMark = OfflineMarkChange.findByKey(persistedSnapshot.optJSONArray("marks"), key);
        if (persistedMark == null || !OfflineMarkChange.rowHash(mark).equals(OfflineMarkChange.rowHash(persistedMark))) {
            throw new GeneralSecurityException("The encrypted mark was not readable after saving.");
        }
        boolean queuedReadBack = false;
        for (OfflinePendingOperationEntity entity : dao.getOperations()) {
            JSONObject payload = new JSONObject(decrypt(entity.payloadCipher));
            if (OP_PENDING.equals(entity.status) && key.equals(payload.optString("key"))) {
                queuedReadBack = true;
                break;
            }
        }
        if (!queuedReadBack) throw new GeneralSecurityException("The encrypted mark queue entry was not readable after saving.");
    }

    /** Return pending changes; conflicts require explicit resolution and are not automatically resent. */
    public synchronized JSONArray getSyncChanges() throws Exception {
        JSONArray changes = new JSONArray();
        for (OfflinePendingOperationEntity entity : dao.getOperations()) {
            if (OP_PENDING.equals(entity.status)) changes.put(new JSONObject(decrypt(entity.payloadCipher)));
        }
        return changes;
    }

    /**
     * Claim a bounded batch of generic operations and translate only the three
     * entities accepted by the current server changes contract. Unsupported or
     * malformed rows stay encrypted in Room and become visible as blocked.
     */
    public synchronized JSONArray prepareLocalFirstSyncChanges(String actorId, int limit) throws Exception {
        String workspace = getAuthorizedWorkspace();
        if (workspace == null || !actorId.equals(new JSONObject(workspace).optString("actorId", ""))) {
            throw new GeneralSecurityException("The generic outbox account does not match the authorized workspace.");
        }
        String now = currentTimestamp();
        String leaseExpiry = timestampMinutesAgo(10);
        JSONArray changes = new JSONArray();
        Set<String> claimedKeys = new HashSet<>();
        // The DAO query is actor-filtered, so another account's queued rows
        // are never claimed, seen or synced here. The mismatch check below is
        // defence in depth only: it leaves the row untouched for its owner
        // instead of poisoning it as blocked.
        for (LocalFirstOperationEntity operation : dao.getDueLocalFirstOperations(actorId, now, leaseExpiry, limit)) {
            if (!actorId.equals(operation.actorId)) {
                continue;
            }
            try {
                JSONObject change = LocalFirstSyncChange.toServerChange(operation, decrypt(operation.payloadCipher));
                String changeKey = combinedKey(change.optString("entity"), change.optString("key"));
                // The existing server contract has no operation UUID and accepts one
                // change per entity/key in a request. Keep later edits durable until
                // the earlier row is acknowledged or explicitly conflicted.
                if (claimedKeys.contains(changeKey)) continue;
                dao.updateLocalFirstOperation(operation.operationId, "in_flight", operation.attempts + 1,
                    null, now, now, null);
                changes.put(change);
                claimedKeys.add(changeKey);
            } catch (Exception invalid) {
                dao.updateLocalFirstOperation(operation.operationId, "blocked", operation.attempts,
                    null, null, now, "unsupported_or_invalid_contract");
            }
        }
        return changes;
    }

    private static String timestampMinutesAgo(int minutes) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(System.currentTimeMillis() - minutes * 60_000L));
    }

    /** Return claimed generic rows to the durable queue after a request did not commit. */
    public synchronized void releaseLocalFirstClaims(String errorCode) {
        String now = currentTimestamp();
        for (LocalFirstOperationEntity operation : dao.getInFlightLocalFirstOperations()) {
            dao.updateLocalFirstOperation(operation.operationId, "pending", operation.attempts,
                now, null, now, errorCode == null ? "retryable_sync_failure" : errorCode);
        }
    }

    /** Keep claimed rows visible without retrying a permanent server rejection forever. */
    public synchronized void blockLocalFirstClaims(String errorCode) {
        String now = currentTimestamp();
        for (LocalFirstOperationEntity operation : dao.getInFlightLocalFirstOperations()) {
            dao.updateLocalFirstOperation(operation.operationId, "blocked", operation.attempts,
                null, null, now, errorCode == null ? "server_rejected" : errorCode);
        }
    }

    /** Requeue one blocked or conflicted operation only after an explicit user action. */
    public synchronized void retryLocalFirstOperation(String operationId) throws JSONException {
        LocalFirstOperationEntity operation = dao.getLocalFirstOperation(operationId);
        if (operation == null) throw new JSONException("The local-first operation was not found.");
        String now = currentTimestamp();
        dao.updateLocalFirstOperation(operationId, "pending", operation.attempts,
            now, null, now, null);
        OfflineSyncWorker.schedule(appContext);
    }

    /** Delete one operation only after the caller has obtained explicit confirmation. */
    public synchronized void discardLocalFirstOperation(String operationId) throws JSONException {
        if (operationId == null || operationId.trim().isEmpty()) throw new JSONException("The operation id is required.");
        if (dao.deleteLocalFirstOperation(operationId) == 0) throw new JSONException("The local-first operation was not found.");
    }

    public synchronized List<PendingOperation> getPendingOperations() throws Exception {
        List<PendingOperation> result = new ArrayList<>();
        for (OfflinePendingOperationEntity entity : dao.getOperations()) {
            result.add(new PendingOperation(entity.id, entity.status, new JSONObject(decrypt(entity.payloadCipher))));
        }
        return result;
    }

    /** Apply server results atomically; only explicitly applied records leave the queue. Local edits overlay the downloaded copy. */
    public synchronized void applySyncResult(String actorId, String requestToken, JSONObject remoteSnapshot,
                                             JSONArray applied, JSONArray conflicts, String savedAt) throws Exception {
        if (actorId == null || actorId.trim().isEmpty() || requestToken == null || requestToken.isEmpty()) {
            throw new GeneralSecurityException("The sync account authorization is missing.");
        }
        if (!requestToken.equals(getTokenForActor(actorId))) {
            throw new GeneralSecurityException("The account or offline authorization changed during synchronization; the response was not saved.");
        }
        OfflineSnapshotValidator.validate(remoteSnapshot);
        if (applied == null || conflicts == null) throw new JSONException("The server sync result is incomplete.");
        Map<String, String> appliedHashes = new HashMap<>();
        for (int index = 0; index < applied.length(); index++) {
            JSONObject item = applied.optJSONObject(index);
            if (item != null && !item.optString("hash").isEmpty()) {
                appliedHashes.put(combinedKey(item.optString("entity"), item.optString("key")), item.optString("hash"));
            }
        }
        Map<String, JSONObject> conflictByKey = new HashMap<>();
        for (int index = 0; index < conflicts.length(); index++) {
            JSONObject item = conflicts.optJSONObject(index);
            if (item == null || !LocalFirstSyncChange.isSupported(item.optString("entity"))) continue;
            JSONObject local = item.optJSONObject("local");
            JSONObject remote = item.optJSONObject("remote");
            if (local != null) OfflineSnapshotValidator.validateRowForEntity(item.optString("entity"), local);
            if (remote != null) OfflineSnapshotValidator.validateRowForEntity(item.optString("entity"), remote);
            conflictByKey.put(combinedKey(item.optString("entity"), item.optString("key")), item);
        }

        JSONObject merged = new JSONObject(remoteSnapshot.toString());
        List<Long> removeIds = new ArrayList<>();
        List<OfflinePendingOperationEntity> updateEntities = new ArrayList<>();
        List<LocalFirstOperationEntity> localFirstUpdates = new ArrayList<>();
        for (LocalFirstOperationEntity operation : dao.getInFlightLocalFirstOperations()) {
            JSONObject change = LocalFirstSyncChange.toServerChange(operation, decrypt(operation.payloadCipher));
            String entityName = change.optString("entity");
            String key = change.optString("key");
            String combined = combinedKey(entityName, key);
            JSONObject data = change.getJSONObject("data");
            JSONObject conflict = conflictByKey.get(combined);
            String acknowledgedHash = appliedHashes.get(combined);
            if (conflict == null && acknowledgedHash == null) {
                throw new JSONException("The server sync response omitted a generic operation result.");
            }
            operation.claimedAt = null;
            operation.updatedAt = savedAt;
            if (conflict != null) {
                operation.status = "conflict";
                String remoteHash = conflict.optString("remoteHash", "");
                operation.lastError = remoteHash.isEmpty() ? "conflict" : "conflict:" + remoteHash;
                OfflineSnapshotValidator.validateRowForEntity(entityName, data);
                upsertSnapshotRow(merged, entityName, data);
            } else if (acknowledgedHash.equals(OfflineMarkChange.rowHash(data))) {
                operation.status = "acknowledged";
                operation.lastError = null;
            } else {
                throw new JSONException("The server acknowledged a generic operation with an unexpected hash.");
            }
            localFirstUpdates.add(operation);
        }
        for (OfflinePendingOperationEntity entity : dao.getOperations()) {
            JSONObject payload = new JSONObject(decrypt(entity.payloadCipher));
            String entityName = payload.optString("entity");
            String key = payload.optString("key");
            String combined = combinedKey(entityName, key);
            JSONObject conflict = conflictByKey.get(combined);
            String acknowledgedHash = appliedHashes.get(combined);
            String currentQueuedHash = OfflineMarkChange.rowHash(payload.getJSONObject("data"));
            if (OP_PENDING.equals(entity.status) && acknowledgedHash != null && acknowledgedHash.equals(currentQueuedHash)) {
                removeIds.add(entity.id);
                continue;
            }
            if (conflict != null) {
                payload.put("remote", conflict.isNull("remote") ? JSONObject.NULL : conflict.optJSONObject("remote"));
                Object remoteHash = conflict.opt("remoteHash");
                payload.put("remoteHash", remoteHash == null || remoteHash == JSONObject.NULL ? JSONObject.NULL : remoteHash);
                entity.status = OP_CONFLICT;
                entity.updatedAt = savedAt;
                entity.payloadCipher = encrypt(payload.toString());
                updateEntities.add(entity);
            }
            if (!"marks".equals(entityName)) throw new JSONException("The local operation queue contains an unsupported record type.");
            OfflineMarkChange.validateRow(payload.getJSONObject("data"));
            OfflineMarkChange.upsertSnapshot(merged, payload.getJSONObject("data"));
        }
        OfflineSnapshotValidator.validate(merged);
        AuthorizedWorkspaceEntity updatedWorkspace = workspaceWithSnapshot(actorId, merged);
        String actorHash = hashActorId(actorId);
        if (!dao.saveSyncResultForActor(encrypt(merged.toString()), savedAt, actorHash,
            removeIds, updateEntities, localFirstUpdates, updatedWorkspace)) {
            throw new GeneralSecurityException("The active offline account changed before the sync response could be saved.");
        }
    }

    private static void upsertSnapshotRow(JSONObject snapshot, String entity, JSONObject row) throws JSONException {
        JSONArray rows = snapshot.optJSONArray(entity);
        if (rows == null) throw new JSONException("The saved " + entity + " table is unavailable.");
        String key = LocalFirstSyncChange.recordKey(entity, row);
        JSONArray replacement = new JSONArray();
        boolean inserted = false;
        for (int index = 0; index < rows.length(); index++) {
            JSONObject current = rows.optJSONObject(index);
            if (current == null) continue;
            if (LocalFirstSyncChange.recordKey(entity, current).equals(key)) {
                if (!inserted) replacement.put(new JSONObject(row.toString()));
                inserted = true;
            } else replacement.put(current);
        }
        if (!inserted) replacement.put(new JSONObject(row.toString()));
        snapshot.put(entity, replacement);
    }

    /** Resolve a conflict only after an explicit choice: keep the phone value against the latest base, or adopt website data. */
    public synchronized void resolveMarkConflict(long operationId, boolean keepPhoneValue) throws Exception {
        String workspaceRaw = getAuthorizedWorkspace();
        if (workspaceRaw == null) throw new GeneralSecurityException("A verified account workspace is required before resolving mark conflicts.");
        String actorId = new JSONObject(workspaceRaw).optString("actorId", "");
        String raw = getSnapshotForActor(actorId);
        if (raw == null) throw new JSONException("The local snapshot is unavailable; the conflict was not changed.");
        JSONObject snapshot = new JSONObject(raw);
        OfflineSnapshotValidator.validate(snapshot);
        OfflinePendingOperationEntity found = null;
        JSONObject payload = null;
        for (OfflinePendingOperationEntity entity : dao.getOperations()) {
            if (entity.id == operationId) {
                found = entity;
                payload = new JSONObject(decrypt(entity.payloadCipher));
                break;
            }
        }
        if (found == null || !OP_CONFLICT.equals(found.status) || payload == null) throw new JSONException("This mark no longer has an unresolved conflict.");
        String key = payload.optString("key");
        if (keepPhoneValue) {
            Object remoteHash = payload.opt("remoteHash");
            payload.put("baseHash", remoteHash == null || remoteHash == JSONObject.NULL ? JSONObject.NULL : remoteHash);
            payload.remove("remote");
            payload.remove("remoteHash");
            found.status = OP_PENDING;
            found.updatedAt = currentTimestamp();
            found.payloadCipher = encrypt(payload.toString());
            String timestamp = currentTimestamp();
            AuthorizedWorkspaceEntity updatedWorkspace = workspaceWithSnapshot(actorId, snapshot);
            if (!dao.resolveConflictForActor(encrypt(snapshot.toString()), timestamp, hashActorId(actorId),
                operationId, found, false, updatedWorkspace)) {
                throw new GeneralSecurityException("The active offline account changed before the conflict could be saved.");
            }
        } else {
            Object remoteValue = payload.opt("remote");
            OfflineMarkChange.removeSnapshotMark(snapshot, key);
            if (remoteValue instanceof JSONObject) OfflineMarkChange.upsertSnapshot(snapshot, (JSONObject) remoteValue);
            String timestamp = currentTimestamp();
            AuthorizedWorkspaceEntity updatedWorkspace = workspaceWithSnapshot(actorId, snapshot);
            if (!dao.resolveConflictForActor(encrypt(snapshot.toString()), timestamp, hashActorId(actorId),
                operationId, null, true, updatedWorkspace)) {
                throw new GeneralSecurityException("The active offline account changed before the conflict could be saved.");
            }
        }
    }

    public synchronized int pendingOperationCount() {
        // COUNT(*) only; getOperations() loaded every queued payload.
        return dao.countOperations();
    }

    public synchronized boolean hasPendingOperations() {
        return pendingOperationCount() > 0;
    }

    public synchronized void forgetAll() throws GeneralSecurityException {
        synchronized (AUTHORIZED_WORKSPACE_LOCK) {
            authorizedWorkspaceGeneration++;
            invalidateWorkspaceCache();
            // One transaction clears Gen-1 and Gen-2 queues, token/snapshot
            // state and the authorized workspace; the Keystore key below is
            // deleted only after that commit, so no undecryptable Gen-2
            // orphans survive a wipe. The legacy plaintext workspace
            // preference is purged as part of the same explicit clear.
            dao.clearSensitiveOfflineData();
            NativeSessionStore.removeLegacyPlaintextWorkspace(appContext);
            synchronized (KEY_LOCK) {
                try {
                    KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
                    keyStore.load(null);
                    if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS);
                } catch (Exception exception) {
                    throw new GeneralSecurityException("Secure offline storage could not be cleared.", exception);
                }
            }
        }
    }

    /** The Room database is app-process scoped and remains open while activities use the cache. */
    public void close() { }

    private static String combinedKey(String entity, String key) { return entity + "\u0000" + key; }

    private static String hashActorId(String actorId) throws GeneralSecurityException {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(actorId.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte value : digest) hex.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            return hex.toString();
        } catch (Exception exception) {
            throw new GeneralSecurityException("The portal account binding could not be prepared.", exception);
        }
    }

    private static String currentTimestamp() {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date());
    }

    private byte[] encrypt(String value) throws GeneralSecurityException {
        // Xiaomi/Redmi and some other OEM Keystore providers can reject the first
        // few encrypt attempts while the provider is still warming up after process
        // start or screen unlock. Retry only transient provider failures; never
        // invent a replacement key or drop existing ciphertext.
        GeneralSecurityException lastFailure = null;
        for (int attempt = 0; attempt < ENCRYPT_RETRY_ATTEMPTS; attempt++) {
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
                cipher.updateAAD(new byte[]{(byte) CRYPTO_FORMAT_VERSION});
                byte[] iv = cipher.getIV();
                byte[] ciphertext = cipherInChunks(cipher, value.getBytes(StandardCharsets.UTF_8));
                byte[] combined = new byte[2 + iv.length + ciphertext.length];
                combined[0] = (byte) CRYPTO_FORMAT_VERSION;
                combined[1] = (byte) iv.length;
                System.arraycopy(iv, 0, combined, 2, iv.length);
                System.arraycopy(ciphertext, 0, combined, 2 + iv.length, ciphertext.length);
                return combined;
            } catch (KeyUnavailableException failure) {
                // Fail closed immediately: never retry into a replacement key
                // while encrypted rows remain.
                throw failure;
            } catch (GeneralSecurityException failure) {
                lastFailure = failure;
                if (!isTransientKeystoreFailure(failure) || attempt + 1 >= ENCRYPT_RETRY_ATTEMPTS) {
                    throw failure;
                }
                SystemClock.sleep(ENCRYPT_RETRY_MS * (attempt + 1));
            }
        }
        throw lastFailure == null
            ? new GeneralSecurityException("Android secure-storage encryption failed; existing encrypted data was preserved.")
            : lastFailure;
    }

    /** True for short-lived Keystore/provider failures that often succeed on retry. */
    private static boolean isTransientKeystoreFailure(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            String type = current.getClass().getSimpleName().toLowerCase(Locale.ROOT);
            String message = current.getMessage() == null ? "" : current.getMessage().toLowerCase(Locale.ROOT);
            if (type.contains("keystore") || type.contains("provider")
                || message.contains("keystore") || message.contains("key store")
                || message.contains("not ready") || message.contains("try again")
                || message.contains("temporarily") || message.contains("unavailable")
                || message.contains("key generation failed")
                || message.contains("could not be opened")
                || message.contains("secure-storage")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static String decrypt(byte[] combined) throws GeneralSecurityException {
        if (combined.length < 1 + IV_BYTES + 16) throw new GeneralSecurityException("The encrypted offline cache is incomplete.");
        boolean versioned = (combined[0] & 0xff) == CRYPTO_FORMAT_VERSION;
        int headerLength = versioned ? 2 : 1;
        int ivLength = combined[versioned ? 1 : 0] & 0xff;
        if (ivLength != IV_BYTES || combined.length < headerLength + ivLength + 16) {
            throw new GeneralSecurityException("The encrypted offline cache is invalid.");
        }
        byte[] iv = Arrays.copyOfRange(combined, headerLength, headerLength + ivLength);
        byte[] ciphertext = Arrays.copyOfRange(combined, headerLength + ivLength, combined.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, getExistingKey(), new GCMParameterSpec(128, iv));
        if (versioned) cipher.updateAAD(new byte[]{(byte) CRYPTO_FORMAT_VERSION});
        return new String(cipherInChunks(cipher, ciphertext), StandardCharsets.UTF_8);
    }

    /**
     * Feed the Keystore cipher in 64 KB update() chunks instead of one
     * multi-megabyte doFinal(). AndroidKeyStore operations cross a Binder
     * boundary to the keystore daemon, whose transaction buffer is about
     * 1 MB: a single-shot doFinal() over a super_admin workspace envelope
     * (core records + module caches, several MB) can fail or corrupt on
     * Android 6 / OEM keystores, surfacing later as AEADBadTagException
     * on decrypt even though the stored bytes round-tripped exactly.
     * GCM is a stream construction, so chunked update()+doFinal() produces
     * byte-identical ciphertext to single-shot doFinal() for the same
     * key/IV/AAD: existing rows stay decryptable, format unchanged.
     */
    private static byte[] cipherInChunks(Cipher cipher, byte[] input) throws GeneralSecurityException {
        final int chunkBytes = 64 * 1024;
        if (input.length <= chunkBytes) return cipher.doFinal(input);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(input.length + 16);
        int done = 0;
        while (done < input.length) {
            int length = Math.min(chunkBytes, input.length - done);
            byte[] part = cipher.update(input, done, length);
            if (part != null && part.length > 0) out.write(part, 0, part.length);
            done += length;
        }
        byte[] tail = cipher.doFinal();
        if (tail != null && tail.length > 0) out.write(tail, 0, tail.length);
        return out.toByteArray();
    }

    private SecretKey getOrCreateKey() throws GeneralSecurityException {
        synchronized (KEY_LOCK) {
            SecretKey existing = getExistingKeyWithRetry();
            if (existing != null) return existing;
            // Fail closed on the encrypt path, mirroring decrypt: if the key
            // is missing but encrypted rows remain (workspace, token,
            // snapshot or either queue), creating a fresh key would silently
            // orphan all of that ciphertext. Preserve the data and surface
            // the error; only an explicit clear (forgetAll, which removes
            // the rows before deleting the key) or a genuinely fresh install
            // with no encrypted rows may create the first key.
            if (dao.hasEncryptedData()) {
                throw new KeyUnavailableException(
                    "The offline encryption key is missing while encrypted local data remains; "
                        + "no replacement key was created and the existing data was preserved. "
                        + "Signing in again cannot recover those local records; clear local data "
                        + "explicitly or seek administrator help before re-enrolling.");
            }
            GeneralSecurityException lastFailure = null;
            for (int attempt = 0; attempt < ENCRYPT_RETRY_ATTEMPTS; attempt++) {
                try {
                    KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
                    generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setRandomizedEncryptionRequired(true)
                        .setKeySize(256)
                        .build());
                    SecretKey created = generator.generateKey();
                    if (created == null) throw new GeneralSecurityException("Android secure-storage key generation returned no key.");
                    return created;
                } catch (GeneralSecurityException exception) {
                    // A second app callback or process may have completed the same
                    // alias between the existence check and generation. Re-open it
                    // before reporting a write failure; never replace ciphertext.
                    SecretKey concurrent = getExistingKeyAfterGenerationFailure();
                    if (concurrent != null) return concurrent;
                    lastFailure = new GeneralSecurityException(
                        "Android secure-storage key generation failed; existing encrypted data was preserved.", exception);
                    if (!isTransientKeystoreFailure(exception) || attempt + 1 >= ENCRYPT_RETRY_ATTEMPTS) {
                        throw lastFailure;
                    }
                    SystemClock.sleep(ENCRYPT_RETRY_MS * (attempt + 1));
                } catch (Exception exception) {
                    SecretKey concurrent = getExistingKeyAfterGenerationFailure();
                    if (concurrent != null) return concurrent;
                    lastFailure = new GeneralSecurityException(
                        "Android secure-storage key generation failed; existing encrypted data was preserved.", exception);
                    if (attempt + 1 >= ENCRYPT_RETRY_ATTEMPTS) throw lastFailure;
                    SystemClock.sleep(ENCRYPT_RETRY_MS * (attempt + 1));
                }
            }
            throw lastFailure == null
                ? new GeneralSecurityException("Android secure-storage key generation failed; existing encrypted data was preserved.")
                : lastFailure;
        }
    }

    /**
     * A failed generation attempt must retain its original diagnostic. A second
     * Keystore read is only a best-effort check for a concurrent creator and
     * must not mask the generation/provider exception if that read also fails.
     */
    private static SecretKey getExistingKeyAfterGenerationFailure() {
        try {
            return getExistingKeyWithRetry();
        } catch (GeneralSecurityException ignored) {
            return null;
        }
    }

    /** Never creates a replacement key while reading. Missing/corrupt keys preserve the database for recovery. */
    private static SecretKey getExistingKey() throws GeneralSecurityException {
        SecretKey key = getExistingKeyWithRetry();
        if (key == null) throw new GeneralSecurityException("The Android secure-storage key is unavailable; local encrypted data was preserved.");
        return key;
    }

    /**
     * Android Keystore can briefly reject a provider load while the process is
     * starting or the device is resuming. Retry only that read operation; a
     * missing alias still returns null and an invalid existing alias still
     * fails closed after the bounded retry window.
     */
    private static SecretKey getExistingKeyWithRetry() throws GeneralSecurityException {
        GeneralSecurityException lastFailure = null;
        for (int attempt = 0; attempt < KEYSTORE_READY_ATTEMPTS; attempt++) {
            try {
                return getExistingKeyOrNull();
            } catch (GeneralSecurityException failure) {
                lastFailure = failure;
                if (attempt + 1 < KEYSTORE_READY_ATTEMPTS) {
                    SystemClock.sleep(KEYSTORE_READY_RETRY_MS * (attempt + 1));
                }
            }
        }
        throw lastFailure == null
            ? new GeneralSecurityException("The Android secure-storage key could not be opened; local encrypted data was preserved.")
            : lastFailure;
    }

    private static SecretKey getExistingKeyOrNull() throws GeneralSecurityException {
        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            if (!keyStore.containsAlias(KEY_ALIAS)) return null;
            java.security.Key key = keyStore.getKey(KEY_ALIAS, null);
            if (!(key instanceof SecretKey)) throw new GeneralSecurityException("The Android secure-storage key is invalid; local encrypted data was preserved.");
            return (SecretKey) key;
        } catch (GeneralSecurityException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new GeneralSecurityException("The Android secure-storage key could not be opened; local encrypted data was preserved.", exception);
        }
    }
}
