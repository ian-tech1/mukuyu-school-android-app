package com.mukuyujuniorschool.portal.sync;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class SyncBackoffTest {
    @Test
    public void exponentialFromThirtySecondsCappedAtOneHour() {
        assertEquals(30_000L, SyncBackoff.delayMs(1));
        assertEquals(60_000L, SyncBackoff.delayMs(2));
        assertEquals(120_000L, SyncBackoff.delayMs(3));
        assertEquals(3_600_000L, SyncBackoff.delayMs(20));
        assertEquals(3_600_000L, SyncBackoff.delayMs(100));
    }

    @Test
    public void jitterIsBoundedAndDeterministic() {
        long first = SyncBackoff.jitteredDelayMs(3, "op-123");
        long second = SyncBackoff.jitteredDelayMs(3, "op-123");
        assertEquals(first, second);
        assertTrue(first >= 120_000L && first <= 132_000L);
    }
}
