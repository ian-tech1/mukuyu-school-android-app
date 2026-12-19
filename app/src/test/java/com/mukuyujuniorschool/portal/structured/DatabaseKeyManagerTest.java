package com.mukuyujuniorschool.portal.structured;

import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Pure-logic tests for the database key manager: raw-key passphrase
 * form, plaintext-header detection and hex codec. Device behaviour
 * (Keystore wrap, conversion, wrong-key fail-closed) is proven by
 * EncryptedDatabaseInstrumentedTest on the API 23 emulator.
 */
public final class DatabaseKeyManagerTest {

    @Test
    public void rawKeyPassphraseUsesSqlCipherRawKeyForm() {
        byte[] dek = new byte[32];
        for (int i = 0; i < dek.length; i++) dek[i] = (byte) i;
        String passphrase = new String(
                DatabaseKeyManager.rawKeyPassphrase(dek), StandardCharsets.US_ASCII);
        // x'<64 hex>' tells SQLCipher to use the key directly, no PBKDF2.
        assertEquals(67, passphrase.length());
        assertTrue(passphrase.startsWith("x'00010203"));
        assertTrue(passphrase.endsWith("1e1f'"));
    }

    @Test
    public void rawKeyPassphraseRejectsWrongLength() {
        try {
            DatabaseKeyManager.rawKeyPassphrase(new byte[16]);
            fail("16-byte DEK must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            DatabaseKeyManager.rawKeyPassphrase(null);
            fail("null DEK must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void plaintextHeaderDetection() {
        byte[] plaintext = "SQLite format 3\0rest".getBytes(StandardCharsets.US_ASCII);
        assertTrue(DatabaseKeyManager.isPlaintextHeader(plaintext));
        byte[] ciphertext = new byte[16];
        for (int i = 0; i < ciphertext.length; i++) ciphertext[i] = (byte) (i * 37 + 11);
        assertFalse(DatabaseKeyManager.isPlaintextHeader(ciphertext));
        assertFalse(DatabaseKeyManager.isPlaintextHeader(new byte[4]));
        assertFalse(DatabaseKeyManager.isPlaintextHeader(null));
    }

    @Test
    public void hexCodecRoundTrips() {
        byte[] bytes = new byte[] {0, 1, 15, 16, (byte) 0xab, (byte) 0xff};
        assertEquals("00010f10abff", DatabaseKeyManager.hexEncode(bytes));
        assertArrayEquals(bytes, DatabaseKeyManager.hexDecode("00010f10abff"));
        try {
            DatabaseKeyManager.hexDecode("xyz");
            fail("invalid hex must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void licenceNoticeNamesSqlCipherAndBsd() {
        assertTrue(DatabaseKeyManager.LICENCE_NOTICE.contains("SQLCipher"));
        assertTrue(DatabaseKeyManager.LICENCE_NOTICE.contains("BSD"));
    }
}
