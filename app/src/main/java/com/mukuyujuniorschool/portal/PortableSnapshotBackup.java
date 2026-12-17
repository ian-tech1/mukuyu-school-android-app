package com.mukuyujuniorschool.portal;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Iterator;
import java.util.Locale;
import java.util.TimeZone;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Portable, password-encrypted snapshot-only backup for the Android offline cache.
 * The enrollment token, pending edit queue, and device Keystore key are deliberately never included.
 */
public final class PortableSnapshotBackup {
    public static final int MIN_PASSPHRASE_CHARS = 12;
    public static final int MAX_BACKUP_BYTES = 12 * 1024 * 1024;
    private static final int MAX_SNAPSHOT_BYTES = 8 * 1024 * 1024;
    private static final int KDF_ITERATIONS = 210_000;
    private static final int SALT_BYTES = 16;
    private static final int IV_BYTES = 12;
    private static final int KEY_BYTES = 32;
    private static final byte[] MAGIC = "MKSABK01".getBytes(StandardCharsets.US_ASCII);
    private static final String FORMAT = "com.mukuyujuniorschool.offline-backup";
    private static final SecureRandom RANDOM = new SecureRandom();

    private PortableSnapshotBackup() { }

    public static final class RestoredSnapshot {
        public final String snapshotJson;
        public final String savedAt;
        /** Null for older backup files that did not authenticate an account binding. */
        public final String actorHash;

        private RestoredSnapshot(String snapshotJson, String savedAt, String actorHash) {
            this.snapshotJson = snapshotJson;
            this.savedAt = savedAt;
            this.actorHash = actorHash;
        }
    }

    /** Legacy v1 writer retained for compatibility tests and explicit migration tooling. */
    public static byte[] create(String snapshotJson, String savedAt, char[] passphrase)
            throws GeneralSecurityException, JSONException {
        return createInternal(snapshotJson, savedAt, null, passphrase, 1);
    }

    /** Serialize and encrypt one valid snapshot bound to its school account. */
    public static byte[] create(String snapshotJson, String savedAt, String actorHash, char[] passphrase)
            throws GeneralSecurityException, JSONException {
        if (actorHash == null || !actorHash.matches("[a-f0-9]{64}")) {
            throw new GeneralSecurityException("A verified account binding is required for this backup.");
        }
        return createInternal(snapshotJson, savedAt, actorHash, passphrase, 2);
    }

    private static byte[] createInternal(String snapshotJson, String savedAt, String actorHash,
                                         char[] passphrase, int version)
            throws GeneralSecurityException, JSONException {
        validatePassphrase(passphrase);
        if (snapshotJson == null || snapshotJson.getBytes(StandardCharsets.UTF_8).length > MAX_SNAPSHOT_BYTES) {
            throw new GeneralSecurityException("The saved snapshot is larger than the backup safety limit.");
        }
        validateTimestamp(savedAt);
        JSONObject snapshot = new JSONObject(snapshotJson);
        OfflineSnapshotValidator.validate(snapshot);

        JSONObject payload = new JSONObject()
            .put("format", FORMAT)
            .put("version", version)
            .put("savedAt", savedAt)
            .put("snapshot", snapshot);
        if (version == 2) payload.put("actorHash", actorHash);
        byte[] clear = payload.toString().getBytes(StandardCharsets.UTF_8);
        if (clear.length > MAX_SNAPSHOT_BYTES + 1024) {
            throw new GeneralSecurityException("The backup contents exceed the safety limit.");
        }

        byte[] salt = new byte[SALT_BYTES];
        byte[] iv = new byte[IV_BYTES];
        RANDOM.nextBytes(salt);
        RANDOM.nextBytes(iv);
        byte[] key = deriveKey(passphrase, salt);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            cipher.updateAAD(MAGIC);
            byte[] ciphertext = cipher.doFinal(clear);
            ByteArrayOutputStream output = new ByteArrayOutputStream(MAGIC.length + salt.length + iv.length + ciphertext.length);
            output.write(MAGIC, 0, MAGIC.length);
            output.write(salt, 0, salt.length);
            output.write(iv, 0, iv.length);
            output.write(ciphertext, 0, ciphertext.length);
            byte[] backup = output.toByteArray();
            if (backup.length > MAX_BACKUP_BYTES) throw new GeneralSecurityException("The backup exceeds the file safety limit.");
            return backup;
        } finally {
            Arrays.fill(key, (byte) 0);
            Arrays.fill(clear, (byte) 0);
        }
    }

    /** Authenticate, decrypt, parse, and validate before returning data for an atomic local save. */
    public static RestoredSnapshot restore(byte[] backup, char[] passphrase)
            throws GeneralSecurityException, JSONException {
        validatePassphrase(passphrase);
        if (backup == null || backup.length < MAGIC.length + SALT_BYTES + IV_BYTES + 16
                || backup.length > MAX_BACKUP_BYTES) {
            throw new GeneralSecurityException("The selected backup file is incomplete or too large.");
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (backup[i] != MAGIC[i]) throw new GeneralSecurityException("This is not a supported Mukuyu offline backup.");
        }
        int saltOffset = MAGIC.length;
        int ivOffset = saltOffset + SALT_BYTES;
        int ciphertextOffset = ivOffset + IV_BYTES;
        byte[] salt = Arrays.copyOfRange(backup, saltOffset, ivOffset);
        byte[] iv = Arrays.copyOfRange(backup, ivOffset, ciphertextOffset);
        byte[] ciphertext = Arrays.copyOfRange(backup, ciphertextOffset, backup.length);
        byte[] key = deriveKey(passphrase, salt);
        byte[] clear = null;
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            cipher.updateAAD(MAGIC);
            try {
                clear = cipher.doFinal(ciphertext);
            } catch (GeneralSecurityException exception) {
                throw new GeneralSecurityException("The password is incorrect or the backup file was damaged.", exception);
            }
            if (clear.length > MAX_SNAPSHOT_BYTES + 1024) throw new GeneralSecurityException("The backup contents exceed the safety limit.");
            String payloadText = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(clear)).toString();
            JSONObject payload = new JSONObject(payloadText);
            int version = payload.optInt("version", -1);
            if (version == 1) requireExactKeys(payload, "format", "version", "savedAt", "snapshot");
            else if (version == 2) requireExactKeys(payload, "format", "version", "savedAt", "snapshot", "actorHash");
            else throw new GeneralSecurityException("The backup format version is not supported.");
            if (!FORMAT.equals(payload.getString("format"))) {
                throw new GeneralSecurityException("The backup format version is not supported.");
            }
            String actorHash = version == 2 ? payload.getString("actorHash") : null;
            if (version == 2 && !actorHash.matches("[a-f0-9]{64}")) {
                throw new GeneralSecurityException("The backup account binding is invalid.");
            }
            String savedAt = payload.getString("savedAt");
            validateTimestamp(savedAt);
            JSONObject snapshot = payload.getJSONObject("snapshot");
            OfflineSnapshotValidator.validate(snapshot);
            String snapshotJson = snapshot.toString();
            if (snapshotJson.getBytes(StandardCharsets.UTF_8).length > MAX_SNAPSHOT_BYTES) {
                throw new GeneralSecurityException("The restored snapshot exceeds the safety limit.");
            }
            return new RestoredSnapshot(snapshotJson, savedAt, actorHash);
        } catch (CharacterCodingException exception) {
            throw new GeneralSecurityException("The backup contents are not valid UTF-8.", exception);
        } finally {
            Arrays.fill(key, (byte) 0);
            if (clear != null) Arrays.fill(clear, (byte) 0);
            Arrays.fill(ciphertext, (byte) 0);
        }
    }

    private static void requireExactKeys(JSONObject object, String... expected) throws JSONException {
        java.util.HashSet<String> actual = new java.util.HashSet<>();
        Iterator<String> iterator = object.keys();
        while (iterator.hasNext()) actual.add(iterator.next());
        java.util.HashSet<String> required = new java.util.HashSet<>(Arrays.asList(expected));
        if (!actual.equals(required)) throw new JSONException("The backup metadata is incomplete or contains unsupported fields.");
    }

    private static void validatePassphrase(char[] passphrase) throws GeneralSecurityException {
        if (passphrase == null || passphrase.length < MIN_PASSPHRASE_CHARS || passphrase.length > 256) {
            throw new GeneralSecurityException("Use a backup passphrase between 12 and 256 characters.");
        }
    }

    private static void validateTimestamp(String value) throws GeneralSecurityException {
        if (value == null) throw new GeneralSecurityException("The backup timestamp is missing.");
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        format.setLenient(false);
        ParsePosition position = new ParsePosition(0);
        Date parsed = format.parse(value, position);
        if (parsed == null || position.getIndex() != value.length()) {
            throw new GeneralSecurityException("The backup timestamp is invalid.");
        }
    }

    /** PBKDF2-HMAC-SHA256, implemented using the HMAC primitive available on Android 6+. */
    private static byte[] deriveKey(char[] passphrase, byte[] salt) throws GeneralSecurityException {
        byte[] passwordBytes = null;
        byte[] block = new byte[salt.length + 4];
        byte[] u = null;
        byte[] result = new byte[KEY_BYTES];
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .encode(CharBuffer.wrap(passphrase));
            passwordBytes = new byte[encoded.remaining()];
            encoded.get(passwordBytes);
            if (encoded.hasArray()) Arrays.fill(encoded.array(), (byte) 0);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(passwordBytes, "HmacSHA256"));
            System.arraycopy(salt, 0, block, 0, salt.length);
            block[block.length - 4] = 0;
            block[block.length - 3] = 0;
            block[block.length - 2] = 0;
            block[block.length - 1] = 1;
            u = mac.doFinal(block);
            System.arraycopy(u, 0, result, 0, result.length);
            for (int iteration = 1; iteration < KDF_ITERATIONS; iteration++) {
                byte[] next = mac.doFinal(u);
                Arrays.fill(u, (byte) 0);
                u = next;
                for (int index = 0; index < result.length; index++) result[index] ^= u[index];
            }
            return result;
        } catch (CharacterCodingException exception) {
            Arrays.fill(result, (byte) 0);
            throw new GeneralSecurityException("The passphrase contains invalid text.", exception);
        } finally {
            if (passwordBytes != null) Arrays.fill(passwordBytes, (byte) 0);
            Arrays.fill(block, (byte) 0);
            if (u != null) Arrays.fill(u, (byte) 0);
        }
    }
}
