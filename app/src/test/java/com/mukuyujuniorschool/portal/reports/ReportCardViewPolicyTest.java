package com.mukuyujuniorschool.portal.reports;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Pure selection-policy rules behind the report screen: learner
 * search merges into the roster instead of shrinking it, and the
 * stream picker offers only the selected grade's streams. Every
 * page order (best-to-lowest, roll, admission, name) is exposed.
 */
public final class ReportCardViewPolicyTest {

    private static ReportCardView.Option option(String id, String label) {
        return new ReportCardView.Option(id, label);
    }

    @Test
    public void searchMergeNeverShrinksRoster() {
        List<ReportCardView.Option> roster = Arrays.asList(
                option("1", "Amina"), option("2", "Brian"),
                option("3", "Ciku"));
        List<ReportCardView.Option> searchResult = Arrays.asList(
                option("2", "Brian (ADM-2)"));
        List<ReportCardView.Option> merged =
                ReportCardView.mergeOptions(roster, searchResult);
        assertEquals(3, merged.size());
        assertEquals("Amina", merged.get(0).label);
        assertEquals("Brian (ADM-2)", merged.get(1).label);
        assertEquals("Ciku", merged.get(2).label);
        // A learner found only via search is appended, not swapped in.
        List<ReportCardView.Option> grown = ReportCardView.mergeOptions(
                merged, Arrays.asList(option("9", "Zawadi")));
        assertEquals(4, grown.size());
        assertEquals("Zawadi", grown.get(3).label);
    }

    @Test
    public void streamsFilteredBySelectedGrade() {
        List<ReportCardView.Option> streams = Arrays.asList(
                new ReportCardView.Option("s1", "NORTH", "g7"),
                new ReportCardView.Option("s2", "SOUTH", "g7"),
                new ReportCardView.Option("s3", "NORTH", "g8"));
        assertEquals(2,
                ReportCardView.streamsForGrade(streams, "g7").size());
        assertEquals("s3",
                ReportCardView.streamsForGrade(streams, "g8").get(0).id);
        // No grade chosen yet: no stream offered.
        assertEquals(0,
                ReportCardView.streamsForGrade(streams, null).size());
        // Legacy options without grade ids are always shown.
        List<ReportCardView.Option> legacy = Arrays.asList(
                option("s1", "NORTH"), option("s2", "SOUTH"));
        assertEquals(2,
                ReportCardView.streamsForGrade(legacy, null).size());
    }

    @Test
    public void currentPeriodPreselectIndex() {
        List<ReportCardView.Option> years = Arrays.asList(
                option("y2025", "2025"), option("y2026", "2026"));
        // Placeholder is index 0; preselected option follows it.
        assertEquals(2, ReportCardView.preselectIndex(years, "y2026"));
        assertEquals(1, ReportCardView.preselectIndex(years, "y2025"));
        assertEquals(0, ReportCardView.preselectIndex(years, "gone"));
        assertEquals(0, ReportCardView.preselectIndex(years, null));
        assertEquals(0, ReportCardView.preselectIndex(null, "y2026"));
    }

    @Test
    public void attendanceKeyRequiresFullSelection() {
        assertEquals("l1|y2026|t3",
                ReportCardView.attendanceKey(" l1 ", "y2026", "t3"));
        assertNull(ReportCardView.attendanceKey(null, "y2026", "t3"));
        assertNull(ReportCardView.attendanceKey("l1", " ", "t3"));
        assertNull(ReportCardView.attendanceKey("l1", "y2026", null));
    }

    @Test
    public void allPageOrdersExposed() {
        assertEquals(4, ReportOrder.values().length);
        assertEquals(ReportOrder.ADMISSION_NUMBER,
                ReportOrder.valueOf("ADMISSION_NUMBER"));
        assertEquals(ReportOrder.NAME, ReportOrder.valueOf("NAME"));
    }
}
