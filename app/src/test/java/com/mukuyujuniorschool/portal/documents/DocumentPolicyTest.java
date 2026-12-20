package com.mukuyujuniorschool.portal.documents;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class DocumentPolicyTest {
    @Test
    public void uploadFormatsMatchServerAllowList() {
        for (String name : new String[]{"a.pdf", "a.doc", "a.docx",
                "a.xls", "a.xlsx", "a.ppt", "a.pptx", "a.png", "a.jpg",
                "a.jpeg", "a.gif", "a.webp", "a.txt", "a.csv"}) {
            assertTrue(name, DocumentPolicy.isUploadAllowed(name));
        }
        for (String name : new String[]{"a.exe", "a.apk", "a.zip",
                "a.html", "noext", ""}) {
            assertFalse(name, DocumentPolicy.isUploadAllowed(name));
        }
        assertEquals(10L * 1024 * 1024, DocumentPolicy.MAX_UPLOAD_BYTES);
    }

    @Test
    public void mimeMappingCoversOfficeAndImages() {
        assertEquals("application/pdf",
                DocumentPolicy.mimeFor("x.pdf", null));
        assertEquals("application/msword",
                DocumentPolicy.mimeFor("x.doc", null));
        assertTrue(DocumentPolicy.mimeFor("x.xlsx", null)
                .contains("spreadsheetml"));
        assertTrue(DocumentPolicy.mimeFor("x.pptx", null)
                .contains("presentationml"));
        assertEquals("image/png", DocumentPolicy.mimeFor("x.png", null));
        assertEquals("image/jpeg", DocumentPolicy.mimeFor("x.jpg", null));
        assertTrue(DocumentPolicy.isPdf("x.pdf", null));
        assertFalse(DocumentPolicy.isPdf("x.docx", null));
    }

    @Test
    public void sanitizeAndHash() {
        assertEquals("My File.pdf",
                DocumentPolicy.sanitizeFilename("My File.pdf", "Doc"));
        assertTrue(DocumentPolicy.sanitizeFilename("../../etc/passwd",
                "Doc").indexOf('/') < 0);
        assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                DocumentPolicy.sha256Hex("abc".getBytes(
                        java.nio.charset.StandardCharsets.UTF_8)));
    }
}
