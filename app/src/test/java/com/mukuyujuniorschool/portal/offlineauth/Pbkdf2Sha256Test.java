package com.mukuyujuniorschool.portal.offlineauth;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;

/** Known-answer vectors for PBKDF2-HMAC-SHA256 (RFC 7914 test vectors). */
public final class Pbkdf2Sha256Test {

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder();
        for (byte b : bytes) out.append(String.format("%02x", b & 0xff));
        return out.toString();
    }

    @Test
    public void knownAnswerOneIteration() throws Exception {
        byte[] derived = Pbkdf2Sha256.derive("password".toCharArray(),
                "salt".getBytes(StandardCharsets.UTF_8), 1, 32);
        assertEquals("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b",
                hex(derived));
    }

    @Test
    public void knownAnswerTwoIterations() throws Exception {
        byte[] derived = Pbkdf2Sha256.derive("password".toCharArray(),
                "salt".getBytes(StandardCharsets.UTF_8), 2, 32);
        assertEquals("ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43",
                hex(derived));
    }

    @Test
    public void knownAnswer4096Iterations() throws Exception {
        byte[] derived = Pbkdf2Sha256.derive("password".toCharArray(),
                "salt".getBytes(StandardCharsets.UTF_8), 4096, 32);
        assertEquals("c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a",
                hex(derived));
    }

    @Test
    public void multiBlockDerivationExtendsFirstBlock() throws Exception {
        byte[] salt = "salt".getBytes(StandardCharsets.UTF_8);
        byte[] dk32 = Pbkdf2Sha256.derive("password".toCharArray(), salt, 2, 32);
        byte[] dk64 = Pbkdf2Sha256.derive("password".toCharArray(), salt, 2, 64);
        assertEquals(hex(dk32), hex(dk64).substring(0, 64));
        assertEquals(128, hex(dk64).length());
    }

    @Test
    public void clampIterationsBounds() {
        assertEquals(Pbkdf2Sha256.MIN_ITERATIONS, Pbkdf2Sha256.clampIterations(1));
        assertEquals(Pbkdf2Sha256.MIN_ITERATIONS, Pbkdf2Sha256.clampIterations(99_999));
        assertEquals(250_000, Pbkdf2Sha256.clampIterations(250_000));
        assertEquals(Pbkdf2Sha256.MAX_ITERATIONS, Pbkdf2Sha256.clampIterations(10_000_000));
    }

    @Test
    public void calibrationTargetsAndClamps() {
        // Probe: 5,000 iterations in 25 ms -> 5 us/iter -> 700 ms needs 140k.
        assertEquals(140_000,
                Pbkdf2Sha256.calibrateIterations(25_000_000L, 5_000, 700L));
        // Very fast device clamps at the ceiling.
        assertEquals(Pbkdf2Sha256.MAX_ITERATIONS,
                Pbkdf2Sha256.calibrateIterations(1_000_000L, 5_000, 700L));
        // Very slow device clamps at the floor.
        assertEquals(Pbkdf2Sha256.MIN_ITERATIONS,
                Pbkdf2Sha256.calibrateIterations(2_000_000_000L, 5_000, 700L));
        // Degenerate probe falls back to the floor.
        assertEquals(Pbkdf2Sha256.MIN_ITERATIONS,
                Pbkdf2Sha256.calibrateIterations(0L, 5_000, 700L));
    }
}
