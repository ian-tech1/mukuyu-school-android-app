package com.mukuyujuniorschool.portal.offlineauth;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * PBKDF2-HMAC-SHA256 implemented manually over the platform {@link Mac}.
 *
 * <p>The {@code PBKDF2WithHmacSHA256} {@code SecretKeyFactory} is only
 * available from API 26, while this app supports minSdk 23, so the KDF is
 * implemented directly from RFC 8018 using HMAC-SHA256, which is available
 * on every supported API level.
 *
 * <p>This class is pure Java (no Android APIs) so it is covered by JVM unit
 * tests, including published known-answer vectors.
 */
public final class Pbkdf2Sha256 {

    /** Iteration floor: enrolment never stores a weaker verifier than this. */
    public static final int MIN_ITERATIONS = 100_000;
    /** Iteration ceiling: bounds unlock latency on slow devices. */
    public static final int MAX_ITERATIONS = 600_000;
    /** Calibration target for one PIN derivation on the enrolment device. */
    public static final long TARGET_MILLIS = 700L;

    private static final int HASH_BYTES = 32;
    private static final int PROBE_ITERATIONS = 5_000;

    private Pbkdf2Sha256() {
    }

    /** Clamps a requested iteration count into the supported range. */
    public static int clampIterations(int iterations) {
        if (iterations < MIN_ITERATIONS) return MIN_ITERATIONS;
        if (iterations > MAX_ITERATIONS) return MAX_ITERATIONS;
        return iterations;
    }

    /**
     * Derives {@code derivedKeyBytes} bytes from {@code password} and
     * {@code salt}. The caller owns wiping {@code password}; internal copies
     * made here are wiped before returning.
     */
    public static byte[] derive(char[] password, byte[] salt, int iterations, int derivedKeyBytes)
            throws GeneralSecurityException {
        if (password == null || salt == null || salt.length == 0) {
            throw new IllegalArgumentException("password and non-empty salt are required");
        }
        if (iterations < 1 || derivedKeyBytes < 1) {
            throw new IllegalArgumentException("iterations and derivedKeyBytes must be positive");
        }
        byte[] passwordBytes = new String(password).getBytes(StandardCharsets.UTF_8);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(passwordBytes, "HmacSHA256"));
            int blocks = (derivedKeyBytes + HASH_BYTES - 1) / HASH_BYTES;
            byte[] derived = new byte[derivedKeyBytes];
            byte[] blockIndex = new byte[4];
            for (int block = 1; block <= blocks; block++) {
                blockIndex[0] = (byte) (block >>> 24);
                blockIndex[1] = (byte) (block >>> 16);
                blockIndex[2] = (byte) (block >>> 8);
                blockIndex[3] = (byte) block;
                mac.update(salt);
                byte[] u = mac.doFinal(blockIndex);
                byte[] t = u.clone();
                for (int i = 1; i < iterations; i++) {
                    u = mac.doFinal(u);
                    for (int j = 0; j < HASH_BYTES; j++) {
                        t[j] ^= u[j];
                    }
                }
                int offset = (block - 1) * HASH_BYTES;
                int length = Math.min(HASH_BYTES, derivedKeyBytes - offset);
                System.arraycopy(t, 0, derived, offset, length);
                Arrays.fill(t, (byte) 0);
                Arrays.fill(u, (byte) 0);
            }
            return derived;
        } finally {
            Arrays.fill(passwordBytes, (byte) 0);
        }
    }

    /**
     * Pure calibration arithmetic: given how long {@code probeIterations}
     * took, returns the clamped iteration count expected to take about
     * {@code targetMillis}. Split out so it is unit-testable without timing.
     */
    public static int calibrateIterations(long probeElapsedNanos, int probeIterations, long targetMillis) {
        if (probeElapsedNanos <= 0 || probeIterations < 1 || targetMillis < 1) {
            return MIN_ITERATIONS;
        }
        double nanosPerIteration = (double) probeElapsedNanos / (double) probeIterations;
        double wanted = (targetMillis * 1_000_000.0) / nanosPerIteration;
        if (wanted >= MAX_ITERATIONS) return MAX_ITERATIONS;
        if (wanted <= MIN_ITERATIONS) return MIN_ITERATIONS;
        return (int) Math.round(wanted);
    }

    /**
     * Measures this device with a short probe derivation (using a throwaway
     * value, never the user's PIN) and returns the calibrated, clamped
     * iteration count targeting {@link #TARGET_MILLIS}.
     */
    public static int calibrateForDevice() {
        char[] probe = "calibration-probe".toCharArray();
        byte[] probeSalt = new byte[16];
        try {
            // Warm up the Mac provider so the probe measures steady state.
            derive(probe, probeSalt, 100, HASH_BYTES);
            long start = System.nanoTime();
            derive(probe, probeSalt, PROBE_ITERATIONS, HASH_BYTES);
            long elapsed = System.nanoTime() - start;
            return calibrateIterations(elapsed, PROBE_ITERATIONS, TARGET_MILLIS);
        } catch (GeneralSecurityException failure) {
            // Fail safe to the floor rather than blocking enrolment; the
            // stored parameters still record exactly what was used.
            return MIN_ITERATIONS;
        } finally {
            Arrays.fill(probe, '\0');
        }
    }
}
