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
    @Test public void shareMimeFollowsFileType() {
        assertEquals("text/csv", ReportFileActions.mimeForFile(new File("merit.csv")));
        assertTrue(ReportFileActions.mimeForFile(new File("merit.xlsx")).contains("spreadsheetml"));
        assertEquals("application/pdf", ReportFileActions.mimeForFile(new File("card.pdf")));
    }
}
