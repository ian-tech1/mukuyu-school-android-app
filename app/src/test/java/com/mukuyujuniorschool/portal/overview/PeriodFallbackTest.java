package com.mukuyujuniorschool.portal.overview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

/**
 * Shared gateway/Analysis period fallback: no future year and no
 * Term 1 merely from sort order when the profile period is missing
 * or stale; recorded marks lead, deterministically.
 */
public final class PeriodFallbackTest {
    private static PeriodFallback.Row year(String id, String name,
            boolean current) {
        return new PeriodFallback.Row(id, name, 0, current);
    }

    private static List<PeriodFallback.Row> years() {
        // DAO order: name DESC (future year first).
        return Arrays.asList(
                year("y2027", "2027", false),
                year("y2026", "2026", false),
                year("y2025", "2025", false));
    }

    private static List<PeriodFallback.Row> terms() {
        return Arrays.asList(
                new PeriodFallback.Row("t1", "Term 1", 1, false),
                new PeriodFallback.Row("t2", "Term 2", 2, false),
                new PeriodFallback.Row("t3", "Term 3", 3, false));
    }

    private static Set<String> marks(String... periods) {
        Set<String> out = new HashSet<String>();
        for (String period : periods) {
            String[] parts = period.split("/");
            out.add(PeriodFallback.periodKey(parts[0], parts[1]));
        }
        return out;
    }

    @Test public void profilePeriodWinsWhenItHasMarks() {
        String[] period = PeriodFallback.resolve(years(), terms(),
                "y2025", "t1", marks("y2025/t1", "y2026/t3"),
                "2026-12-23");
        assertEquals("y2025", period[0]);
        assertEquals("t1", period[1]);
    }

    @Test public void emptySeeded1990HealsTo2026Term3() {
        // Video: profile period 1990/Term 1, 0 of 1269, while
        // recorded marks sit in 2026 Term 3.
        java.util.List<PeriodFallback.Row> years =
                new java.util.ArrayList<PeriodFallback.Row>(years());
        years.add(year("y1990", "1990", false));
        String[] period = PeriodFallback.resolve(years, terms(),
                "y1990", "t1", marks("y2026/t3"), "2026-12-23");
        assertEquals("y2026", period[0]);
        assertEquals("t3", period[1]);
    }

    @Test public void newTermEmptyActivePeriodWins() {
        String[] period = PeriodFallback.resolve(years(), terms(),
                "y2026", "t1", marks("y2025/t3"), "2026-01-10");
        assertEquals("y2026", period[0]);
        assertEquals("t1", period[1]);
    }

    @Test public void staleProfileFallsBackToLatestYearWithMarks() {
        String[] period = PeriodFallback.resolve(years(), terms(),
                "deleted-year", "deleted-term",
                marks("y2025/t3", "y2026/t2"), "2026-12-23");
        assertEquals("y2026", period[0]);
        // Latest term with marks in that year, not Term 1/latest.
        assertEquals("t2", period[1]);
    }

    @Test public void noMarksPicksLatestNonFutureYearAndLatestTerm() {
        String[] period = PeriodFallback.resolve(years(), terms(),
                null, null, marks(), "2026-12-23");
        assertEquals("y2026", period[0]);
        assertEquals("t3", period[1]);
    }

    @Test public void marksOnlyInOlderYearBeatEmptyCurrentYear() {
        String[] period = PeriodFallback.resolve(years(), terms(),
                null, null, marks("y2025/t1"), "2026-12-23");
        assertEquals("y2025", period[0]);
        assertEquals("t1", period[1]);
    }

    @Test public void futureMarksDoNotPullDefaultIntoFutureYear() {
        String[] period = PeriodFallback.resolve(years(), terms(),
                null, null, marks("y2027/t1", "y2025/t2"),
                "2026-12-23");
        assertEquals("y2025", period[0]);
        assertEquals("t2", period[1]);
    }

    @Test public void onlyFutureYearsInventNoYear() {
        String[] period = PeriodFallback.resolve(
                Arrays.asList(year("y2027", "2027", false)),
                terms(), null, null, marks("y2027/t1"),
                "2026-12-23");
        assertNull(period[0]);
        assertEquals("t1", period[1]);
    }

    @Test public void currentFlagWinsOverFallback() {
        String[] period = PeriodFallback.resolve(
                Arrays.asList(year("y2027", "2027", false),
                        year("y2026", "2026", true)),
                terms(), null, null, marks("y2027/t1"),
                "2026-12-23");
        assertEquals("y2026", period[0]);
    }
}
