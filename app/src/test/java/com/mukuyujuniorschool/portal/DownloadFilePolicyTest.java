package com.mukuyujuniorschool.portal;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class DownloadFilePolicyTest {
    @Test
    public void stripsMimeParametersAndCase() {
        assertEquals("text/csv", DownloadFilePolicy.normalizeMimeType("Text/CSV; charset=utf-8"));
        assertEquals("application/pdf",
            DownloadFilePolicy.normalizeMimeType("application/pdf; name=report.pdf"));
        assertEquals("application/octet-stream", DownloadFilePolicy.normalizeMimeType("not a mime"));
        assertEquals("application/octet-stream", DownloadFilePolicy.normalizeMimeType(null));
    }

    @Test
    public void octetStreamFallsBackToFilenameExtension() {
        assertEquals("text/csv",
            DownloadFilePolicy.normalizeMimeType("application/octet-stream", "marks.csv"));
        assertEquals("image/png", DownloadFilePolicy.normalizeMimeType(null, "photo.PNG"));
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            DownloadFilePolicy.normalizeMimeType("", "merit-list.xlsx"));
        assertEquals("application/octet-stream",
            DownloadFilePolicy.normalizeMimeType(null, "archive.unknownext"));
    }

    @Test
    public void generatedNamesGetExtensionMatchingMime() {
        assertEquals("report.pdf",
            DownloadFilePolicy.ensureExtension("report", "application/pdf"));
        assertEquals("downloadfile.pdf",
            DownloadFilePolicy.ensureExtension("downloadfile.bin", "application/pdf"));
        assertEquals("marks.txt",
            DownloadFilePolicy.ensureExtension("marks.txt", "text/csv; charset=utf-8"));
        assertEquals("photo.jpeg",
            DownloadFilePolicy.ensureExtension("photo.jpeg", "image/jpeg"));
        assertEquals("keep.unknownext",
            DownloadFilePolicy.ensureExtension("keep.unknownext", "application/octet-stream"));
    }

    @Test
    public void sanitizeKeepsNamesAndExtension() {
        assertEquals("Mukuyu-download", DownloadFilePolicy.sanitizeFilename(null));
        assertEquals("Mukuyu-download", DownloadFilePolicy.sanitizeFilename("..."));
        assertEquals("report.pdf", DownloadFilePolicy.sanitizeFilename("../../report.pdf"));
        assertEquals("Achieng Report (1).pdf",
            DownloadFilePolicy.sanitizeFilename("Achieng Report (1).pdf")); assertEquals("Fees & Charges, Term 1.pdf", DownloadFilePolicy.sanitizeFilename("Fees & Charges, Term 1.pdf"));
        String longName = DownloadFilePolicy.sanitizeFilename("a".repeat(200) + ".csv");
        assertTrue(longName.length() <= 150);
        assertTrue(longName.endsWith(".csv"));
    }

    @Test
    public void uniqueFilenameStampsBeforeExtension() {
        assertEquals("marks-20261220-093000.csv",
            DownloadFilePolicy.uniqueFilename("marks.csv", "20261220-093000"));
        assertEquals("marks-20261220-093000",
            DownloadFilePolicy.uniqueFilename("marks", "20261220-093000"));
        assertEquals("pdf-20261220-093000",
            DownloadFilePolicy.uniqueFilename(".pdf", "20261220-093000"));
    }

    @Test
    public void pdfDetectionUsesMimeOrExtension() {
        assertTrue(DownloadFilePolicy.isPdf("report.bin", "application/pdf"));
        assertTrue(DownloadFilePolicy.isPdf("report.PDF", "application/octet-stream"));
        assertFalse(DownloadFilePolicy.isPdf("marks.csv", "text/csv"));
    }

    @Test
    public void acceptExtensionsBecomeMimeTypes() {
        assertEquals(Arrays.asList("text/csv", "application/pdf"),
            DownloadFilePolicy.acceptTypesToMimeTypes(new String[]{".csv", ".pdf"}));
        assertEquals(Arrays.asList("image/*", "application/pdf"),
            DownloadFilePolicy.acceptTypesToMimeTypes(new String[]{"image/*,application/pdf"}));
        assertEquals(Collections.emptyList(),
            DownloadFilePolicy.acceptTypesToMimeTypes(new String[]{"*/*"}));
        assertEquals(Collections.emptyList(),
            DownloadFilePolicy.acceptTypesToMimeTypes(null));
        assertTrue(DownloadFilePolicy.acceptAllowsImages(new String[]{".png"}));
        assertTrue(DownloadFilePolicy.acceptAllowsImages(null));
        assertFalse(DownloadFilePolicy.acceptAllowsImages(new String[]{".csv"}));
    }
}
