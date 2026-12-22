package com.mukuyujuniorschool.portal.parity;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class TimetableGridTest {
    private static TimetableGrid.Period period(String id, String label,
                                               boolean isBreak) {
        TimetableGrid.Period period = new TimetableGrid.Period();
        period.id = id;
        period.label = label;
        period.startTime = "08:00";
        period.endTime = "08:40";
        period.isBreak = isBreak;
        return period;
    }

    private static TimetableGrid.Entry entry(String id, int day,
                                             String periodId, int span) {
        TimetableGrid.Entry entry = new TimetableGrid.Entry();
        entry.id = id;
        entry.dayOfWeek = day;
        entry.periodId = periodId;
        entry.subject = "Mathematics";
        entry.classLabel = "Grade 7 \u00b7 NORTH";
        entry.teacherName = "Jane Doe";
        entry.teacherId = "t1";
        entry.gradeId = "g7";
        entry.streamId = "s7n";
        entry.room = "R1";
        entry.blockLength = span;
        return entry;
    }

    @Test
    public void gridMarksBreaksAndContinuations() {
        List<TimetableGrid.Period> periods = Arrays.asList(
                period("p1", "Period 1", false),
                period("p2", "Period 2", false),
                period("pb", "Break", true));
        TimetableGrid.Grid grid = TimetableGrid.build(periods,
                Collections.singletonList(entry("e1", 1, "p1", 2)),
                0, false);
        assertEquals(5, grid.rows.size());
        assertEquals("Day", grid.headers[0]);
        assertTrue(grid.headers[1].contains("Period 1"));
        String[] monday = grid.rows.get(0);
        assertEquals("Mo", monday[0]);
        assertTrue(monday[1].contains("Mathematics"));
        assertTrue(monday[1].contains("Double"));
        assertTrue(monday[2].contains("(continues)"));
        assertEquals("Break", monday[3]);
        assertEquals("", grid.rows.get(1)[1]);
    }

    @Test
    public void dayFilterAndFullNamesForPdf() {
        TimetableGrid.Grid grid = TimetableGrid.build(
                Collections.singletonList(period("p1", "P1", false)),
                Collections.<TimetableGrid.Entry>emptyList(), 3, true);
        assertEquals(1, grid.rows.size());
        assertEquals("Wednesday", grid.rows.get(0)[0]);
    }

    @Test
    public void conflictsAreSpanAware() {
        List<TimetableGrid.Period> periods = Arrays.asList(
                period("p1", "P1", false), period("p2", "P2", false),
                period("p3", "P3", false));
        TimetableGrid.Entry first = entry("e1", 1, "p1", 2);
        TimetableGrid.Entry overlapping = entry("e2", 1, "p2", 1);
        overlapping.gradeId = "g8";
        overlapping.room = "R9";
        // Same teacher overlapping the double block: one conflict.
        assertEquals(1, TimetableGrid.conflicts(periods,
                Arrays.asList(first, overlapping)));
        TimetableGrid.Entry after = entry("e3", 1, "p3", 1);
        assertEquals(0, TimetableGrid.conflicts(periods,
                Arrays.asList(first, after)));
        TimetableGrid.Entry otherDay = entry("e4", 2, "p1", 1);
        assertEquals(0, TimetableGrid.conflicts(periods,
                Arrays.asList(first, otherDay)));
    }

    @Test
    public void yearTermScopeNeverFallsBack() {
        assertTrue(TimetableGrid.inScope(null, null, "y1", "t1"));
        assertTrue(TimetableGrid.inScope("y1", "t1", "y1", "t1"));
        assertFalse(TimetableGrid.inScope("y1", "t2", "y1", "t1"));
        assertFalse(TimetableGrid.inScope("y2", null, "y1", "t1"));
        assertTrue(TimetableGrid.inScope("", "", "y1", "t1"));
    }
}
