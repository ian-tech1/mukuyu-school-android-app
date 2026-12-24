package com.mukuyujuniorschool.portal.reports;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
    @Test public void workingNameIsOpaqueAndUniquePerToken() {
        String a = ReportFileActions.opaqueWorkingName(".pdf", "abc-123");
        String b = ReportFileActions.opaqueWorkingName(".pdf", "def-456");
        assertEquals("report-abc-123.pdf", a);
        assertFalse(a.equals(b));
        // Extension follows the requested type; junk tokens sanitise.
        assertEquals("report-abc.csv",
                ReportFileActions.opaqueWorkingName("csv", "a/b c"));
        assertTrue(ReportFileActions.opaqueWorkingName(null, null)
                .endsWith(".pdf"));
    }
    @Test public void sweepDeletesOnlyExpiredFiles() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory(
                "report-sweep").toFile();
        try {
            File old = new File(dir, "report-old.pdf");
            File fresh = new File(dir, "report-fresh.pdf");
            File sub = new File(dir, "keep");
            assertTrue(old.createNewFile());
            assertTrue(fresh.createNewFile());
            assertTrue(sub.mkdir());
            long now = System.currentTimeMillis();
            assertTrue(old.setLastModified(now - 48L * 60 * 60 * 1000));
            assertTrue(fresh.setLastModified(now));
            int deleted = ReportFileActions.sweepDirectory(
                    dir, now - ReportFileActions.REPORT_CACHE_TTL_MS);
            assertEquals(1, deleted);
            assertFalse(old.exists());
            assertTrue(fresh.exists());
            assertTrue(sub.exists());
            // Purge cutoff removes the rest, still sparing dirs.
            assertEquals(1, ReportFileActions.sweepDirectory(
                    dir, Long.MAX_VALUE));
            assertFalse(fresh.exists());
            assertTrue(sub.exists());
        } finally {
            new File(dir, "keep").delete();
            dir.delete();
        }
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

    @Test public void pendingDisclosureTravelsWithSheetFootnote() {
        assertEquals("Attendance 18/20",
                ReportPdfWriter.footnoteWithPending("Attendance 18/20", false));
        assertEquals(ReportPdfWriter.PENDING_DISCLOSURE,
                ReportPdfWriter.footnoteWithPending("", true));
        assertEquals(ReportPdfWriter.PENDING_DISCLOSURE,
                ReportPdfWriter.footnoteWithPending(null, true));
        String combined = ReportPdfWriter.footnoteWithPending(
                "Attendance 18/20", true);
        assertTrue(combined.startsWith("Attendance 18/20"));
        assertTrue(combined.contains("waiting to sync"));
        assertEquals("", ReportPdfWriter.footnoteWithPending(null, false));
    }
}
