package com.mukuyujuniorschool.portal.parity;

import com.mukuyujuniorschool.portal.reports.MarkListFileWriter;
import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class ExportSheetsTest {
    @Test
    public void everyPortalFormatMapsToARealFile() {
        assertEquals("pdf", ExportSheets.extensionFor("points-pdf"));
        assertEquals("pdf", ExportSheets.extensionFor("points-only-pdf"));
        assertEquals("pdf", ExportSheets.extensionFor("merit-pdf"));
        assertEquals("pdf",
                ExportSheets.extensionFor("subject-levels-pdf"));
        assertEquals("xlsx", ExportSheets.extensionFor("merit-excel"));
        assertEquals("csv", ExportSheets.extensionFor("merit-csv"));
        assertNull(ExportSheets.extensionFor("unknown"));
        assertTrue(ExportSheets.downloadsOnDevice("merit-excel"));
        assertTrue(ExportSheets.downloadsOnDevice("points-pdf"));
        assertFalse(ExportSheets.downloadsOnDevice("merit-csv"));
        assertEquals(ExportSheets.MIME_XLSX,
                ExportSheets.mimeFor("merit-excel"));
    }

    @Test
    public void analyticsLinesKeepMissingMeansHonest() {
        ParityAnalytics.GroupMean maths =
                new ParityAnalytics.GroupMean("m", "Mathematics");
        maths.mean = 72.34;
        maths.recorded = 10;
        ParityAnalytics.GroupMean music =
                new ParityAnalytics.GroupMean("mu", "Music");
        List<String> lines = ExportSheets.analyticsLines(
                Collections.singletonList("School mean \u00b7 65.0"),
                Arrays.asList(maths, music), null);
        assertEquals("Advanced analytics", lines.get(0));
        String joined = String.join("\n", lines);
        assertTrue(joined.contains("Mathematics 72.3"));
        assertTrue(joined.contains("Music no marks"));
        assertFalse(joined.contains("Music 0"));
    }

    @Test
    public void xlsxIsRealWorkbookWithSheetNameAndFooter()
            throws Exception {
        MarkListFileWriter.Sheet sheet = ExportSheets.sheet(null,
                "Merit list", "Grade 7", "Merit list", true,
                Arrays.asList("Pos", "Learner"),
                Collections.singletonList(new String[]{"1", "Amina"}),
                Arrays.asList("Advanced analytics", "School mean 65.0"));
        byte[] bytes = MarkListFileWriter.xlsxBytes(sheet);
        assertEquals('P', bytes[0]);
        assertEquals('K', bytes[1]);
        String workbook = "";
        String sheetXml = "";
        ZipInputStream zip = new ZipInputStream(
                new ByteArrayInputStream(bytes));
        ZipEntry entry;
        while ((entry = zip.getNextEntry()) != null) {
            byte[] buffer = new byte[8192];
            StringBuilder content = new StringBuilder();
            int read;
            while ((read = zip.read(buffer)) > 0) {
                content.append(new String(buffer, 0, read, "UTF-8"));
            }
            if ("xl/workbook.xml".equals(entry.getName())) {
                workbook = content.toString();
            }
            if ("xl/worksheets/sheet1.xml".equals(entry.getName())) {
                sheetXml = content.toString();
            }
        }
        assertTrue(workbook.contains("name=\"Merit list\""));
        assertTrue(sheetXml.contains("Amina"));
        assertTrue(sheetXml.contains("Advanced analytics"));
    }

    @Test
    public void csvAppendsFooterWithFormulaGuard() {
        MarkListFileWriter.Sheet sheet = ExportSheets.sheet(null,
                "T", "", "S", true,
                Collections.singletonList("Learner"),
                Collections.singletonList(new String[]{"=cmd"}),
                Collections.singletonList("Footer"));
        String csv = MarkListFileWriter.csv(sheet);
        assertTrue(csv.contains("'=cmd"));
        assertTrue(csv.contains("Footer"));
    }
}
