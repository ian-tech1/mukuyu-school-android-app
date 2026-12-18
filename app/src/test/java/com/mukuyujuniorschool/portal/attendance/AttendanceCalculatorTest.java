package com.mukuyujuniorschool.portal.attendance;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class AttendanceCalculatorTest {
    @Test
    public void fractionOnlyNeverPercentage() {
        AttendanceCalculator.Summary summary = AttendanceCalculator.summarise(
                Arrays.asList("present", "present", "late", "absent", "excused"));
        assertEquals(5, summary.marked());
        assertEquals(3, summary.attended());
        assertEquals("3/5 attended", summary.fractionLine());
        assertFalse(summary.fractionLine().contains("%"));
        assertFalse(summary.breakdownLine().contains("%"));
    }

    @Test
    public void supportedStatusesAndCycle() {
        assertTrue(AttendanceCalculator.isSupported("present"));
        assertTrue(AttendanceCalculator.isSupported("excused"));
        assertFalse(AttendanceCalculator.isSupported("sick"));
        assertFalse(AttendanceCalculator.isSupported(null));
        assertEquals("present", AttendanceCalculator.nextStatus(null));
        assertEquals("absent", AttendanceCalculator.nextStatus("present"));
        assertEquals("present", AttendanceCalculator.nextStatus("excused"));
    }

    @Test
    public void unknownStatusesNotCounted() {
        AttendanceCalculator.Summary summary = AttendanceCalculator.summarise(
                Arrays.asList("present", "unknown", null));
        assertEquals(1, summary.marked());
    }
}
