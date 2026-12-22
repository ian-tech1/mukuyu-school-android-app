package com.mukuyujuniorschool.portal.parity;

import java.util.Arrays;
import java.util.LinkedHashSet;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ServicesDepthTest {
    @Test
    public void coverageCountsOnlyRosterLearners() {
        int[] coverage = ServicesDepth.coverage(
                new LinkedHashSet<String>(
                        Arrays.asList("l1", "l2", "l3")),
                new LinkedHashSet<String>(
                        Arrays.asList("l1", "l3", "outside-scope")));
        assertEquals(2, coverage[0]);
        assertEquals(1, coverage[1]);
        assertEquals(0, ServicesDepth.coverage(null, null)[0]);
    }

    @Test
    public void openStatusesForFamilyQueues() {
        assertTrue(ServicesDepth.isOpenStatus("pending"));
        assertTrue(ServicesDepth.isOpenStatus("new"));
        assertTrue(ServicesDepth.isOpenStatus(null));
        assertTrue(ServicesDepth.isOpenStatus(""));
        assertFalse(ServicesDepth.isOpenStatus("approved"));
        assertFalse(ServicesDepth.isOpenStatus("replied"));
        assertFalse(ServicesDepth.isOpenStatus("resolved"));
        assertFalse(ServicesDepth.isOpenStatus("declined"));
    }
}
