package com.mukuyujuniorschool.portal;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class DownloadUrlPolicyTest {
    @Test
    public void acceptsSecureServerDownloadsCaseInsensitively() {
        assertEquals(DownloadUrlPolicy.Kind.HTTPS, DownloadUrlPolicy.classify("https://mukuyujs.vercel.app/report.pdf"));
        assertEquals(DownloadUrlPolicy.Kind.HTTPS, DownloadUrlPolicy.classify("HTTPS://files.example.org/export.xlsx"));
    }

    @Test
    public void acceptsSecureOriginBlobAndDataDownloads() {
        assertEquals(DownloadUrlPolicy.Kind.BLOB, DownloadUrlPolicy.classify("blob:https://mukuyujs.vercel.app/4c1e"));
        assertEquals(DownloadUrlPolicy.Kind.DATA, DownloadUrlPolicy.classify("data:application/pdf;base64,JVBERi0x"));
    }

    @Test
    public void rejectsInsecureOrExecutableSchemes() {
        assertEquals(DownloadUrlPolicy.Kind.UNSUPPORTED, DownloadUrlPolicy.classify("http://mukuyujs.vercel.app/report.pdf"));
        assertEquals(DownloadUrlPolicy.Kind.UNSUPPORTED, DownloadUrlPolicy.classify("blob:http://mukuyujs.vercel.app/4c1e"));
        assertEquals(DownloadUrlPolicy.Kind.UNSUPPORTED, DownloadUrlPolicy.classify("file:///sdcard/private.pdf"));
        assertEquals(DownloadUrlPolicy.Kind.UNSUPPORTED, DownloadUrlPolicy.classify("javascript:alert(1)"));
        assertEquals(DownloadUrlPolicy.Kind.UNSUPPORTED, DownloadUrlPolicy.classify("https:///missing-host"));
        assertEquals(DownloadUrlPolicy.Kind.UNSUPPORTED, DownloadUrlPolicy.classify(null));
    }

    @Test
    public void rejectsCredentialsInHttpsDownloadUrls() {
        assertEquals(DownloadUrlPolicy.Kind.UNSUPPORTED, DownloadUrlPolicy.classify("https://user:password@files.example.org/report.pdf"));
    }

    @Test
    public void acceptsSecondDomainBlobAndDataDownloads() {
        assertEquals(DownloadUrlPolicy.Kind.BLOB,
            DownloadUrlPolicy.classify("blob:https://mukuyujs.schoolportal.eu.cc/4c1e"));
        assertEquals(DownloadUrlPolicy.Kind.DATA,
            DownloadUrlPolicy.classify("data:text/csv;charset=utf-8,Name%2CMark"));
        assertEquals(DownloadUrlPolicy.Kind.HTTPS,
            DownloadUrlPolicy.classify("https://mukuyujs.schoolportal.eu.cc/export.csv"));
    }
}
