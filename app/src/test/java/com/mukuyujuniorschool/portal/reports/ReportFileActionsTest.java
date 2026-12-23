package com.mukuyujuniorschool.portal.reports;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import java.io.File;

/** Generated-file naming: extension must match the real type. */
public final class ReportFileActionsTest {
    @Test public void csvAndXlsxNeverBecomePdf() {
        assertEquals("merit.csv", ReportFileActions.sanitiseFileName(
                "merit.csv", "text/csv"));
        assertEquals("merit.xlsx", ReportFileActions.sanitiseFileName(
                "merit.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        assertEquals("merit.csv", ReportFileActions.sanitiseFileName(
                "merit.pdf", "text/csv"));
        assertEquals("card.pdf", ReportFileActions.sanitiseFileName("card"));
        assertTrue(ReportFileActions.sanitiseFileName(
                "a/b c", "text/csv").endsWith(".csv"));
    }
    @Test public void legacyExcelStaysXls() {
        assertEquals("merit.xls", ReportFileActions.sanitiseFileName(
                "merit.xls", "application/vnd.ms-excel"));
        assertEquals("merit.xls", ReportFileActions.sanitiseFileName(
                "merit.xlsx", "application/vnd.ms-excel"));
        // No MIME hint: a .xls name must not become .pdf either.
        assertEquals("merit.xls",
                ReportFileActions.sanitiseFileName("merit.xls"));
        assertEquals("application/vnd.ms-excel",
                ReportFileActions.mimeForFile(new File("merit.xls")));
    }
    @Test public void shareMimeFollowsFileType() {
        assertEquals("text/csv", ReportFileActions.mimeForFile(new File("merit.csv")));
        assertTrue(ReportFileActions.mimeForFile(new File("merit.xlsx")).contains("spreadsheetml"));
        assertEquals("application/pdf", ReportFileActions.mimeForFile(new File("card.pdf")));
        assertEquals("application/octet-stream",
                ReportFileActions.mimeForFile(new File("notes.txt")));
    }
    @Test public void printPageRangesExpandClampAndDedupe() {
        assertEquals(java.util.Arrays.asList(0, 2, 3),
                ReportFileActions.selectedPages(
                        new int[][]{{0, 0}, {2, 3}, {3, 3}}, 10));
        // Out-of-range ends clamp; reversed/invalid ranges drop.
        assertEquals(java.util.Arrays.asList(8, 9),
                ReportFileActions.selectedPages(
                        new int[][]{{8, 99}, {5, 2}, null}, 10));
        assertTrue(ReportFileActions.selectedPages(null, 10).isEmpty());
        assertTrue(ReportFileActions.selectedPages(
                new int[][]{{0, 1}}, 0).isEmpty());
    }
}
