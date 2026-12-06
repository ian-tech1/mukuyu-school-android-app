package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import androidx.room.Room;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Room-backed, app-private cache for the encrypted pairing token and school snapshot. */
public final class OfflineCacheStore {
    private static final String DB_NAME = "mukuyu_offline_cache.db";
    private static final String KEY_ALIAS = "mukuyu.offline.cache.v1";
    private static final int IV_BYTES = 12;
    private static volatile OfflineRoomDatabase databaseInstance;

    private final OfflineCacheDao dao;

    public OfflineCacheStore(Context context) {
        dao = getDatabase(context.getApplicationContext()).cacheDao();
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
                .addMigrations(OfflineRoomDatabase.MIGRATION_1_2)
                .addCallback(OfflineRoomDatabase.INITIALIZATION_CALLBACK)
                // Retains the existing synchronous cache facade; legacy callers already
                // read this small encrypted state from the UI thread. Large work stays on executors.
                .allowMainThreadQueries()
                .build();
            try {
                // Opening here creates the database/tables on first app launch and runs migrations
                // before any offline record feature is offered.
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
        byte[] encrypted = encrypt(token);
        dao.saveTokenCipher(encrypted);
    }

    public synchronized String getToken() throws GeneralSecurityException {
        OfflineStateEntity state = dao.getState();
        return state == null || state.tokenCipher == null ? null : decrypt(state.tokenCipher);
    }

    /** Remove only the server pairing token; preserve the last downloaded snapshot and timestamp. */
    public synchronized void clearToken() {
        dao.updateToken(null);
    }

    public synchronized void saveSnapshot(String json, String savedAt) throws GeneralSecurityException {
        byte[] encrypted = encrypt(json);
        dao.saveSnapshotCipher(encrypted, savedAt);
    }

    public synchronized String getSnapshot() throws GeneralSecurityException {
        OfflineStateEntity state = dao.getState();
        return state == null || state.snapshotCipher == null ? null : decrypt(state.snapshotCipher);
    }

    public synchronized String getSavedAt() {
        OfflineStateEntity state = dao.getState();
        return state == null ? null : state.savedAt;
    }

    public synchronized String getDatabaseStatus() {
        String initializedAt = dao.getInitializedAt();
        return initializedAt == null
            ? "Local database opened; initialization details are unavailable."
            : "Local Room/SQLite database ready · initialized " + initializedAt;
    }

    public synchronized void forgetAll() throws GeneralSecurityException {
        dao.clearState();
        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS);
        } catch (Exception exception) {
            throw new GeneralSecurityException("Secure offline storage could not be cleared.", exception);
        }
    }

    /** The Room database is app-process scoped and remains open while activities use the cache. */
    public void close() {
        // Room owns the shared database for the life of the app process.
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
