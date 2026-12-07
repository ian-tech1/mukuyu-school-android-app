package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.os.StatFs;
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
import java.util.List;
import java.util.TimeZone;
import java.util.Map;
import java.util.UUID;
import java.util.TimeZone;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Room-backed encrypted snapshot, pairing token and durable offline mark queue. */
public final class OfflineCacheStore {
    private static final Object AUTHORIZED_WORKSPACE_LOCK = new Object();
    private static long authorizedWorkspaceGeneration;
    private static final String DB_NAME = "mukuyu_offline_cache.db";
    private static final String KEY_ALIAS = "mukuyu.offline.cache.v1";
    private static final int IV_BYTES = 12;
    private static final int MAX_MODULE_BYTES = 4 * 1024 * 1024;
    private static final java.util.Set<String> AUTHORIZED_MODULE_KEYS = new java.util.HashSet<>(Arrays.asList(
        "newsletters_inbox", "newsletters_sent", "communications_inbox", "communications_sent",
        "school_services_latest", "parent_feedback"));
    public static final String OP_PENDING = "pending";
    public static final String OP_CONFLICT = "conflict";
    private static volatile OfflineRoomDatabase databaseInstance;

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
        String operationId = UUID.randomUUID().toString();
        String timestamp = currentTimestamp();
        LocalFirstOperationEntity row = new LocalFirstOperationEntity(
                operationId, schoolId, actorId, entityType, entityId, kind,
                encrypt(payload.toString()), baseRevision, baseHash, OP_PENDING, 0,
                null, timestamp, timestamp, null);
        dao.insertLocalFirstOperation(row);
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
                // Existing cache callers use this compatibility facade; network and bulk work run off-thread.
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
        dao.saveTokenCipher(encrypt(token));
    }

    public synchronized String getToken() throws GeneralSecurityException {
        OfflineStateEntity state = dao.getState();
        return state == null || state.tokenCipher == null ? null : decrypt(state.tokenCipher);
    }

    /** Remove only the server pairing token; preserve cached data and queued edits. */
    public synchronized void clearToken() {
        dao.updateToken(null);
    }

    public synchronized void saveSnapshot(String json, String savedAt) throws GeneralSecurityException {
        dao.saveSnapshotCipher(encrypt(json), savedAt);
    }

    public synchronized String getSnapshot() throws GeneralSecurityException {
        OfflineStateEntity state = dao.getState();
        return state == null || state.snapshotCipher == null ? null : decrypt(state.snapshotCipher);
    }

    public synchronized String getSavedAt() {
        OfflineStateEntity state = dao.getState();
        return state == null ? null : state.savedAt;
    }

    /** Save an authenticated session Workspace separately from the paired snapshot and operation queue. */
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
            AuthorizedWorkspaceEntity current = dao.getAuthorizedWorkspace();
            if (current != null && !actorHash.equals(current.actorHash) && dao.countOperations() > 0) {
                throw new GeneralSecurityException("The signed-in account changed while paired edits are pending. The existing workspace and queued edits were preserved.");
            }
            String timestamp = currentTimestamp();
            byte[] encrypted = encrypt(workspace.toString());
            dao.saveAuthorizedWorkspace(new AuthorizedWorkspaceEntity(1, actorHash, encrypted, timestamp));
            return timestamp;
        }
    }

    /** Cache an already-authorized independent GET result inside the same encrypted, account-bound Room row. */
    public synchronized void saveAuthorizedModule(String actorId, String moduleKey, String rawData,
                                                   long expectedGeneration) throws Exception {
        synchronized (AUTHORIZED_WORKSPACE_LOCK) {
            if (expectedGeneration != authorizedWorkspaceGeneration) throw new GeneralSecurityException("The local cache was cleared before this module handoff could be saved.");
            if (!AUTHORIZED_MODULE_KEYS.contains(moduleKey)) throw new JSONException("This portal module is not approved for offline caching.");
            if (rawData == null || rawData.getBytes(StandardCharsets.UTF_8).length > MAX_MODULE_BYTES) throw new JSONException("The module data exceeds the 4 MB local safety limit.");
            AuthorizedWorkspaceEntity saved = dao.getAuthorizedWorkspace();
            String actorHash = hashActorId(actorId);
            if (saved == null || !actorHash.equals(saved.actorHash)) throw new GeneralSecurityException("The signed-in account does not match the local module cache.");
            JSONObject envelope = new JSONObject(decrypt(saved.payloadCipher));
            AuthorizedWorkspaceValidator.validate(actorId, envelope.toString());
            JSONObject modules = envelope.optJSONObject("moduleCaches");
            if (modules == null) modules = new JSONObject();
            JSONObject entry = new JSONObject().put("savedAt", currentTimestamp()).put("data", new JSONObjectOrArray(rawData).value);
            modules.put(moduleKey, entry);
            envelope.put("moduleCaches", modules);
            JSONObject validated = AuthorizedWorkspaceValidator.validate(actorId, envelope.toString());
            dao.saveAuthorizedWorkspace(new AuthorizedWorkspaceEntity(1, actorHash, encrypt(validated.toString()), saved.savedAt));
        }
    }

    /** Return a fresh module cache only for the currently bound actor; stale/corrupt data is not deleted. */
    public synchronized String getAuthorizedModule(String actorId, String moduleKey, long maxAgeMs) throws Exception {
        if (!AUTHORIZED_MODULE_KEYS.contains(moduleKey) || maxAgeMs < 0) return null;
        AuthorizedWorkspaceEntity saved = dao.getAuthorizedWorkspace();
        if (saved == null || !hashActorId(actorId).equals(saved.actorHash)) return null;
        JSONObject envelope = new JSONObject(decrypt(saved.payloadCipher));
        AuthorizedWorkspaceValidator.validate(actorId, envelope.toString());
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
        return raw;
    }

    public synchronized String getAuthorizedWorkspaceSavedAt() {
        AuthorizedWorkspaceEntity saved = dao.getAuthorizedWorkspace();
        return saved == null ? null : saved.savedAt;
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
        if (token == null || token.isEmpty()) throw new GeneralSecurityException("Pair this phone with an authorized Super Admin code before editing offline marks.");
        OfflineMarkChange.validateRow(mark);
        String raw = getSnapshot();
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
        dao.saveOfflineMark(encrypt(snapshot.toString()), timestamp, queued);
    }

    /** Return pending changes; conflicts require explicit resolution and are not automatically resent. */
    public synchronized JSONArray getSyncChanges() throws Exception {
        JSONArray changes = new JSONArray();
        for (OfflinePendingOperationEntity entity : dao.getOperations()) {
            if (OP_PENDING.equals(entity.status)) changes.put(new JSONObject(decrypt(entity.payloadCipher)));
        }
        return changes;
    }

    public synchronized List<PendingOperation> getPendingOperations() throws Exception {
        List<PendingOperation> result = new ArrayList<>();
        for (OfflinePendingOperationEntity entity : dao.getOperations()) {
            result.add(new PendingOperation(entity.id, entity.status, new JSONObject(decrypt(entity.payloadCipher))));
        }
        return result;
    }

    /** Apply server results atomically; only explicitly applied records leave the queue. Local edits overlay the downloaded copy. */
    public synchronized void applySyncResult(JSONObject remoteSnapshot, JSONArray applied,
                                             JSONArray conflicts, String savedAt) throws Exception {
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
            if (item == null || !"marks".equals(item.optString("entity"))) continue;
            JSONObject local = item.optJSONObject("local");
            JSONObject remote = item.optJSONObject("remote");
            if (local != null) OfflineMarkChange.validateRow(local);
            if (remote != null) OfflineMarkChange.validateRow(remote);
            conflictByKey.put(combinedKey(item.optString("entity"), item.optString("key")), item);
        }

        JSONObject merged = new JSONObject(remoteSnapshot.toString());
        List<Long> removeIds = new ArrayList<>();
        List<OfflinePendingOperationEntity> updateEntities = new ArrayList<>();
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
        dao.saveSyncResult(encrypt(merged.toString()), savedAt, removeIds, updateEntities);
    }

    /** Resolve a conflict only after an explicit choice: keep the phone value against the latest base, or adopt website data. */
    public synchronized void resolveMarkConflict(long operationId, boolean keepPhoneValue) throws Exception {
        String raw = getSnapshot();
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
            dao.resolveConflict(encrypt(snapshot.toString()), timestamp, operationId, found, false);
        } else {
            Object remoteValue = payload.opt("remote");
            OfflineMarkChange.removeSnapshotMark(snapshot, key);
            if (remoteValue instanceof JSONObject) OfflineMarkChange.upsertSnapshot(snapshot, (JSONObject) remoteValue);
            String timestamp = currentTimestamp();
            dao.resolveConflict(encrypt(snapshot.toString()), timestamp, operationId, null, true);
        }
    }

    public synchronized int pendingOperationCount() {
        return dao.getOperations().size();
    }

    public synchronized boolean hasPendingOperations() {
        return pendingOperationCount() > 0;
    }

    public synchronized void forgetAll() throws GeneralSecurityException {
        synchronized (AUTHORIZED_WORKSPACE_LOCK) {
            authorizedWorkspaceGeneration++;
            dao.clearOperations();
            dao.clearState();
            dao.clearAuthorizedWorkspace();
            try {
                KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
                keyStore.load(null);
                if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS);
            } catch (Exception exception) {
                throw new GeneralSecurityException("Secure offline storage could not be cleared.", exception);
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

    private static byte[] encrypt(String value) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        byte[] iv = cipher.getIV();
        byte[] ciphertext = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        byte[] combined = new byte[1 + iv.length + ciphertext.length];
        combined[0] = (byte) iv.length;
        System.arraycopy(iv, 0, combined, 1, iv.length);
        System.arraycopy(ciphertext, 0, combined, 1 + iv.length, ciphertext.length);
        return combined;
    }

    private static String decrypt(byte[] combined) throws GeneralSecurityException {
        if (combined.length < 1 + IV_BYTES + 16) throw new GeneralSecurityException("The encrypted offline cache is incomplete.");
        int ivLength = combined[0] & 0xff;
        if (ivLength != IV_BYTES || combined.length <= 1 + ivLength) throw new GeneralSecurityException("The encrypted offline cache is invalid.");
        byte[] iv = Arrays.copyOfRange(combined, 1, 1 + ivLength);
        byte[] ciphertext = Arrays.copyOfRange(combined, 1 + ivLength, combined.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
    }

    private static SecretKey getOrCreateKey() throws GeneralSecurityException {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        try {
            keyStore.load(null);
            if (keyStore.containsAlias(KEY_ALIAS)) {
                java.security.Key key = keyStore.getKey(KEY_ALIAS, null);
                if (key instanceof SecretKey) return (SecretKey) key;
            }
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setKeySize(256)
                .build());
            return generator.generateKey();
        } catch (GeneralSecurityException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new GeneralSecurityException("Secure offline storage is unavailable on this device.", exception);
        }
    }
}
