package com.mukuyujuniorschool.portal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.mukuyujuniorschool.portal.shell.DesktopTableGeometry;
import org.junit.Test;

/**
 * Desktop canvas preservation: UA, viewport pinning and table
 * geometry at 360/390/412dp phone widths. Pure arithmetic/source
 * checks only -- no screenshot or device evidence is claimed here;
 * that remains pending on the physical phone.
 */
public final class PortalDesktopPolicyTest {
    @Test
    public void desktopUserAgentAndViewportArePinned() {
        assertTrue(PortalDesktopPolicy.DESKTOP_USER_AGENT
                .contains("X11; Linux x86_64"));
        assertTrue(PortalDesktopPolicy.DESKTOP_USER_AGENT
                .contains("Chrome/"));
        assertEquals("width=1280, minimum-scale=0.1, maximum-scale=5, "
                + "user-scalable=yes",
                PortalDesktopPolicy.VIEWPORT_CONTENT);
        String script = PortalDesktopPolicy.viewportScript();
        assertTrue(script.contains("width=1280"));
        // Head-only observer: a replaced meta is seen without
        // watching every portal DOM mutation (ANR regression).
        assertTrue(script.contains("document.head,{childList:true}"));
        assertTrue(!script.contains("subtree:true"));
        assertTrue(script.contains("__mukuyuViewportGuard"));
    }

    @Test
    public void desktopCanvasFitsPhoneWidthsByScalingOnly() {
        assertEquals(360d / 1280d,
                PortalDesktopPolicy.fitScaleForWidthDp(360), 0.0001d);
        assertEquals(390d / 1280d,
                PortalDesktopPolicy.fitScaleForWidthDp(390), 0.0001d);
        assertEquals(412d / 1280d,
                PortalDesktopPolicy.fitScaleForWidthDp(412), 0.0001d);
        assertEquals(1d, PortalDesktopPolicy.fitScaleForWidthDp(1280),
                0.0001d);
    }

    @Test
    public void viewportIncludesFitInitialScaleAtPhoneWidths() {
        assertTrue(PortalDesktopPolicy.viewportContentForWidthDp(360)
                .contains("width=1280, initial-scale=0.2813"));
        assertTrue(PortalDesktopPolicy.viewportContentForWidthDp(412)
                .contains("initial-scale=0.3219"));
        assertEquals(28, PortalDesktopPolicy
                .initialScalePercentForWidthDp(360));
        assertEquals(32, PortalDesktopPolicy
                .initialScalePercentForWidthDp(412));
        assertTrue(PortalDesktopPolicy.viewportScript(360)
                .contains("initial-scale=0.2813"));
    }

    @Test
    public void servedHtmlViewportRewrittenBeforeParse() {
        String html = "<html><head><meta name=\"viewport\" "
                + "content=\"width=device-width, initial-scale=1\">"
                + "<title>x</title></head><body/></html>";
        String out = PortalDesktopPolicy.rewriteHtmlViewport(html, 360);
        assertTrue(out.contains("width=1280, initial-scale=0.2813"));
        assertTrue(!out.contains("width=device-width"));
        // No meta: inserted in head. No head: prepended.
        assertTrue(PortalDesktopPolicy.rewriteHtmlViewport(
                "<head><title>x</title></head>", 390)
                .contains("initial-scale=0.3047"));
        assertTrue(PortalDesktopPolicy.rewriteHtmlViewport(
                "<body>x</body>", 390).startsWith("<meta"));
        // Single-quoted / reversed attributes still rewritten.
        assertTrue(PortalDesktopPolicy.rewriteHtmlViewport(
                "<meta content='width=device-width' name='viewport'>", 360)
                .contains("width=1280"));
    }

    @Test
    public void viewportGuardDoesNotObserveWholeDocument() {
        String script = PortalDesktopPolicy.viewportScript(360);
        // ANR regression: subtree+attributes observer fired apply()
        // on every portal DOM mutation.
        assertTrue(script.contains("document.head,{childList:true}"));
        assertTrue(!script.contains("subtree:true"));
        assertTrue(!script.contains("attributes:true"));
        assertTrue(!script.contains("dispatchEvent"));
        assertTrue(script.contains("setTimeout(apply,250)"));
    }

    @Test
    public void marksTableHeaderAndBodyGeometryAlignAt424() {
        assertEquals(424, DesktopTableGeometry.marksTableWidthDp());
        int header = 2 * DesktopTableGeometry.MARKS_ROW_PADDING_DP
                + DesktopTableGeometry.MARKS_NO_DP
                + DesktopTableGeometry.MARKS_LEARNER_DP
                + DesktopTableGeometry.MARKS_SCORE_COLUMN_DP
                + DesktopTableGeometry.MARKS_LEVEL_COLUMN_DP;
        assertEquals(header, DesktopTableGeometry.marksTableWidthDp());
        // Score fully visible at 360dp with 16dp page padding.
        assertTrue(16 + DesktopTableGeometry.marksScoreRightEdgeDp()
                <= 360);
        assertTrue(DesktopTableGeometry.needsHorizontalScroll(424, 360));
        assertTrue(DesktopTableGeometry.needsHorizontalScroll(424, 390));
        assertTrue(DesktopTableGeometry.needsHorizontalScroll(424, 412));
    }

    @Test
    public void learnersTableGeometryIsSharedAndExact() {
        assertEquals(696, DesktopTableGeometry.learnersTableWidthDp());
        int sum = 2 * DesktopTableGeometry.LEARNERS_ROW_PADDING_DP;
        for (int width : DesktopTableGeometry.LEARNERS_COLUMN_DP) {
            sum += width;
        }
        assertEquals(sum, DesktopTableGeometry.learnersTableWidthDp());
        for (int screen : new int[] {360, 390, 412}) {
            assertTrue(DesktopTableGeometry.needsHorizontalScroll(
                    DesktopTableGeometry.learnersTableWidthDp(), screen));
        }
    }
}
