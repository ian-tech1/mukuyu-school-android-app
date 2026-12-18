package com.mukuyujuniorschool.portal.sync;

/**
 * Retry backoff for transient sync failures (design section 7):
 * exponential from 30 seconds, doubling, capped at about one hour.
 * Auth/protocol/blocked failures never timer-retry; the engine records a
 * human-actionable state instead. Pure and unit-tested.
 */
public final class SyncBackoff {
    public static final long BASE_DELAY_MS = 30_000L;
    public static final long MAX_DELAY_MS = 3_600_000L;

    private SyncBackoff() { }

    /** Delay before attempt {@code attempts + 1}; attempts is failures so far (>=1). */
    public static long delayMs(int attempts) {
        if (attempts <= 1) return BASE_DELAY_MS;
        long delay = BASE_DELAY_MS;
        for (int i = 1; i < attempts && delay < MAX_DELAY_MS; i++) {
            delay = Math.min(MAX_DELAY_MS, delay * 2L);
        }
        return delay;
    }

    /**
     * Deterministic jitter in [0, 10%] of the delay derived from a stable
     * seed (operation id hash), so devices do not retry in lockstep and
     * tests are reproducible. No wall-clock randomness.
     */
    public static long jitteredDelayMs(int attempts, String seed) {
        long delay = delayMs(attempts);
        int hash = seed == null ? 0 : seed.hashCode();
        long jitter = Math.abs((long) (hash % 1000)) * delay / 10_000L;
        return delay + jitter;
    }
}
