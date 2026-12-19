package com.mukuyujuniorschool.portal.offlineauth;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * AndroidKeyStore AES-256-GCM outer wrap for the offline-auth verifier.
 *
 * <p>Deliberately uses its own alias ({@code mukuyu.offline.auth.wrap.v1})
 * and does not touch the legacy offline-cache alias
 * ({@code mukuyu.offline.cache.v1}) or its cipher envelope, so existing
 * cached data is unaffected. The envelope mirrors the existing pattern:
 * {@code [version=1][ivLength][iv][ciphertext+tag]} with the version byte
 * as GCM AAD. Fail-closed: any Keystore failure throws; no plaintext
 * fallback and no silent key replacement (replacing the key would orphan
 * the wrapped verifier and look like data loss).
 */
public final class KeystoreOuterWrap implements OuterWrap {
    private static final String KEY_ALIAS = "mukuyu.offline.auth.wrap.v1";
    private final String keyAlias;

    /** Offline-auth verifier wrap (existing alias; unchanged behaviour). */
    public KeystoreOuterWrap() {
        this(KEY_ALIAS);
    }

    /**
     * Wrap under a caller-chosen alias, so other secrets (for example the
     * enrolled device token) never share the offline-auth key. Fail-closed
     * exactly like the default alias: no plaintext fallback, no silent
     * key replacement on unwrap.
     */
    public KeystoreOuterWrap(String keyAlias) {
        if (keyAlias == null || keyAlias.isEmpty()) {
            throw new IllegalArgumentException("keyAlias is required");
        }
        this.keyAlias = keyAlias;
    }
    private static final int FORMAT_VERSION = 1;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private static final Object KEY_LOCK = new Object();

    @Override
    public byte[] wrap(byte[] plaintext) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        cipher.updateAAD(new byte[]{(byte) FORMAT_VERSION});
        byte[] iv = cipher.getIV();
        if (iv == null || iv.length != IV_BYTES) {
            throw new GeneralSecurityException("Unexpected IV from Keystore cipher");
        }
        byte[] ciphertext = cipher.doFinal(plaintext);
        byte[] combined = new byte[2 + iv.length + ciphertext.length];
        combined[0] = (byte) FORMAT_VERSION;
        combined[1] = (byte) iv.length;
        System.arraycopy(iv, 0, combined, 2, iv.length);
        System.arraycopy(ciphertext, 0, combined, 2 + iv.length, ciphertext.length);
        return combined;
    }

    @Override
    public byte[] unwrap(byte[] combined) throws GeneralSecurityException {
        if (combined == null || combined.length < 2 + IV_BYTES + TAG_BITS / 8) {
            throw new GeneralSecurityException("Wrapped offline-auth value is incomplete");
        }
        if ((combined[0] & 0xff) != FORMAT_VERSION) {
            throw new GeneralSecurityException("Unsupported offline-auth wrap version");
        }
        int ivLength = combined[1] & 0xff;
        if (ivLength != IV_BYTES) {
            throw new GeneralSecurityException("Invalid offline-auth wrap IV");
        }
        byte[] iv = new byte[ivLength];
        System.arraycopy(combined, 2, iv, 0, ivLength);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        SecretKey key = getExistingKey();
        if (key == null) {
            throw new GeneralSecurityException("Offline-auth Keystore key is missing");
        }
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(new byte[]{(byte) FORMAT_VERSION});
        return cipher.doFinal(combined, 2 + ivLength, combined.length - 2 - ivLength);
    }

    private SecretKey getExistingKey() throws GeneralSecurityException {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        try {
            keyStore.load(null);
        } catch (Exception failure) {
            throw new GeneralSecurityException("AndroidKeyStore could not be opened", failure);
        }
        if (!keyStore.containsAlias(keyAlias)) return null;
        java.security.Key key = keyStore.getKey(keyAlias, null);
        if (!(key instanceof SecretKey)) return null;
        return (SecretKey) key;
    }

    private SecretKey getOrCreateKey() throws GeneralSecurityException {
        synchronized (KEY_LOCK) {
            SecretKey existing = getExistingKey();
            if (existing != null) return existing;
            KeyGenerator generator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(keyAlias,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .setKeySize(256)
                    .build());
            SecretKey created = generator.generateKey();
            if (created == null) {
                throw new GeneralSecurityException("Offline-auth key generation returned no key");
            }
            return created;
        }
    }
}
