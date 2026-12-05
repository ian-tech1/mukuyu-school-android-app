package com.mukuyujuniorschool.portal;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Encrypted app-private cache for the paired sync token and last downloaded school snapshot. */
public final class OfflineCacheStore extends SQLiteOpenHelper {
    private static final String DB_NAME = "mukuyu_offline_cache.db";
    private static final int DB_VERSION = 1;
    private static final String KEY_ALIAS = "mukuyu.offline.cache.v1";
    private static final String TABLE = "offline_state";
    private static final int IV_BYTES = 12;

    public OfflineCacheStore(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
        setWriteAheadLoggingEnabled(false);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE offline_state (id INTEGER PRIMARY KEY CHECK (id = 1), token_cipher BLOB, snapshot_cipher BLOB, saved_at TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Keep existing encrypted user data across upgrades. Add future columns with ALTER TABLE migrations.
    }

    public synchronized void saveToken(String token) throws GeneralSecurityException {
        ContentValues values = new ContentValues();
        values.put("token_cipher", encrypt(token));
        writeState(values);
    }

    public synchronized String getToken() throws GeneralSecurityException {
        byte[] encrypted = readBlob("token_cipher");
        return encrypted == null ? null : decrypt(encrypted);
    }

    /** Remove only the server pairing token; preserve the last downloaded snapshot and timestamp. */
    public synchronized void clearToken() {
        ContentValues values = new ContentValues();
        values.putNull("token_cipher");
        writeState(values);
    }

    public synchronized void saveSnapshot(String json, String savedAt) throws GeneralSecurityException {
        ContentValues values = new ContentValues();
        values.put("snapshot_cipher", encrypt(json));
        values.put("saved_at", savedAt);
        writeState(values);
    }

    public synchronized String getSnapshot() throws GeneralSecurityException {
        byte[] encrypted = readBlob("snapshot_cipher");
        return encrypted == null ? null : decrypt(encrypted);
    }

    public synchronized String getSavedAt() {
        Cursor cursor = null;
        try {
            cursor = getReadableDatabase().query(TABLE, new String[]{"saved_at"}, "id = 1", null, null, null, null);
            return cursor.moveToFirst() && !cursor.isNull(0) ? cursor.getString(0) : null;
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    public synchronized void forgetAll() throws GeneralSecurityException {
        getWritableDatabase().delete(TABLE, null, null);
        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS);
        } catch (Exception exception) {
            throw new GeneralSecurityException("Secure offline storage could not be cleared.", exception);
        }
    }

    private void writeState(ContentValues values) {
        SQLiteDatabase db = getWritableDatabase();
        if (db.update(TABLE, values, "id = 1", null) == 0) {
            values.put("id", 1);
            db.insertOrThrow(TABLE, null, values);
        }
    }

    private byte[] readBlob(String column) {
        Cursor cursor = null;
        try {
            cursor = getReadableDatabase().query(TABLE, new String[]{column}, "id = 1", null, null, null, null);
            if (!cursor.moveToFirst() || cursor.isNull(0)) return null;
            return cursor.getBlob(0);
        } finally {
            if (cursor != null) cursor.close();
        }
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
