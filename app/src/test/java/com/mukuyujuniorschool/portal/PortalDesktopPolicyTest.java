package com.mukuyujuniorschool.portal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
        assertEquals("width=1080, minimum-scale=0.1, maximum-scale=5, "
                + "user-scalable=yes",
                PortalDesktopPolicy.VIEWPORT_CONTENT);
        String script = PortalDesktopPolicy.viewportScript();
        assertTrue(script.contains("width=1080"));
        // Head-only observer: a replaced meta is seen without
        // watching every portal DOM mutation (ANR regression).
        assertTrue(script.contains("observe(document.head,"));
        // Document-start head wait: childList only on <html>,
        // disconnects when head appears (not whole-document watch).
        assertTrue(script.contains("__mukuyuViewportHeadWait.observe("
                + "document.documentElement,{childList:true})"));
        assertTrue(script.contains("__mukuyuViewportHeadWait.disconnect()"));
        assertTrue(script.contains(
                "addEventListener('DOMContentLoaded',install)"));
        assertTrue(script.contains("__mukuyuViewportObserver"));
    }

    @Test
    public void desktopVerifiedByInnerWidthWithOneReloadGuard() {
        assertTrue(PortalDesktopPolicy.isDesktopInnerWidth(1080));
        assertFalse(PortalDesktopPolicy.isDesktopInnerWidth(390));
        assertTrue(PortalDesktopPolicy.shouldReloadForDesktop(390,false,false));
        assertFalse(PortalDesktopPolicy.shouldReloadForDesktop(390,true,false));
        assertFalse(PortalDesktopPolicy.shouldReloadForDesktop(390,false,true));
        assertFalse(PortalDesktopPolicy.shouldReloadForDesktop(0,false,false));
        assertTrue(PortalDesktopPolicy.loginFormVisibilityScript()
                .contains("input[type=password]"));
    }

    @Test
    public void serviceWorkerNavigationFetchIsDesktopDocument() {
        // Screenshot regression (2026-12-22): app single-column /
        // icon-only header vs Chrome desktop two-column. The SW
        // navigation fetch is not reliably main-frame, so the old
        // main-frame-only intercept returned null and served
        // width=device-width HTML laid out at phone width.
        assertTrue(PortalDesktopPolicy.isDesktopDocumentRequest(
                "/portal", "text/html,application/xhtml+xml",
                "navigate", "document", false, true));
        assertTrue(PortalDesktopPolicy.isDesktopDocumentRequest(
                "/", "*/*", null, null, false, true));
        assertTrue(PortalDesktopPolicy.isDesktopDocumentRequest(
                "/offline.html", "*/*", "same-origin", null,
                false, true));
        // Non-document SW requests are never rewritten.
        assertFalse(PortalDesktopPolicy.isDesktopDocumentRequest(
                "/assets/index-abc.js", "*/*", "cors", "script",
                false, true));
        assertFalse(PortalDesktopPolicy.isDesktopDocumentRequest(
                "/api/offline-sync", "application/json", "cors",
                "empty", false, true));
        assertFalse(PortalDesktopPolicy.isDesktopDocumentRequest(
                "/logo.png", "image/*", "no-cors", "image",
                false, true));
        // WebViewClient path still requires main frame + html.
        assertTrue(PortalDesktopPolicy.isDesktopDocumentRequest(
                "/portal", "text/html", null, null, true, false));
        assertFalse(PortalDesktopPolicy.isDesktopDocumentRequest(
                "/portal", "text/html", "navigate", "document",
                false, false));
        assertFalse(PortalDesktopPolicy.isDesktopDocumentRequest(
                "/assets/app.css", "text/css", null, null, true, false));
    }

    @Test
    public void desktopRecoveryPurgesServiceWorkerCaches() {
        // clearCache() alone cannot evict SW Cache Storage.
        String script = PortalDesktopPolicy.desktopRecoveryScript();
        assertTrue(script.contains("caches.delete"));
        assertTrue(script.contains("getRegistrations"));
        assertTrue(script.contains("unregister()"));
        assertTrue(script.contains("location.reload()"));
        assertTrue(script.contains("__mukuyuDesktopRecovery"));
    }

    @Test
    public void loginCardWidthFollowsWindowAcrossRotation() {
        // Portrait phones: window minus 16dp padding each side.
        assertEquals(328, PortalDesktopPolicy.loginCardWidthDp(360));
        assertEquals(380, PortalDesktopPolicy.loginCardWidthDp(412));
        // Landscape/tablet: capped at website max-w-lg 512dp, and
        // rotating back to portrait shrinks it again (a width frozen
        // at construction clipped the card: 512dp on a 360dp screen).
        assertEquals(512, PortalDesktopPolicy.loginCardWidthDp(800));
        assertEquals(512, PortalDesktopPolicy.loginCardWidthDp(1080));
        assertTrue(PortalDesktopPolicy.loginCardWidthDp(360) <= 360 - 32);
        assertEquals(0, PortalDesktopPolicy.loginCardWidthDp(0));
    }

    @Test
    public void loginEmailCheckNeverRejectsServerValidShapes() {
        assertTrue(PortalDesktopPolicy
                .isPlausibleLoginEmail("teacher@school.example"));
        // Dotless domain: old contains(".") check rejected this
        // before the server could answer.
        assertTrue(PortalDesktopPolicy
                .isPlausibleLoginEmail("teacher@school"));
        assertFalse(PortalDesktopPolicy.isPlausibleLoginEmail(""));
        assertFalse(PortalDesktopPolicy.isPlausibleLoginEmail(null));
        assertFalse(PortalDesktopPolicy.isPlausibleLoginEmail("@school"));
        assertFalse(PortalDesktopPolicy.isPlausibleLoginEmail("teacher@"));
        assertFalse(PortalDesktopPolicy
                .isPlausibleLoginEmail("a b@school.example"));
        assertFalse(PortalDesktopPolicy
                .isPlausibleLoginEmail("a@b@school.example"));
    }

    @Test
    public void desktopClientHintsMetadataMatchesUserAgent() {
        // UA string alone is not enough: Chromium Client Hints keep
        // handset defaults (mobile=true, Android, phone model) unless
        // WebSettingsCompat metadata overrides them. Pin every field
        // MainActivity feeds to UserAgentMetadata.Builder so the two
        // identities cannot drift apart again.
        assertFalse(PortalDesktopPolicy.DESKTOP_UA_MOBILE);
        assertEquals("Linux", PortalDesktopPolicy.DESKTOP_UA_PLATFORM);
        assertEquals("", PortalDesktopPolicy.DESKTOP_UA_PLATFORM_VERSION);
        assertEquals("x86", PortalDesktopPolicy.DESKTOP_UA_ARCHITECTURE);
        assertEquals(64, PortalDesktopPolicy.DESKTOP_UA_BITNESS);
        assertEquals("", PortalDesktopPolicy.DESKTOP_UA_MODEL);
        assertEquals("Google Chrome",
                PortalDesktopPolicy.DESKTOP_UA_BRAND);
        assertEquals("131",
                PortalDesktopPolicy.DESKTOP_UA_MAJOR_VERSION);
        assertEquals("131.0.0.0",
                PortalDesktopPolicy.DESKTOP_UA_FULL_VERSION);
        // Metadata version must match the Chrome version in the UA.
        assertTrue(PortalDesktopPolicy.DESKTOP_USER_AGENT.contains(
                "Chrome/" + PortalDesktopPolicy.DESKTOP_UA_FULL_VERSION));
        assertTrue(PortalDesktopPolicy.DESKTOP_USER_AGENT
                .contains("X11; Linux x86_64"));
        assertFalse(PortalDesktopPolicy.DESKTOP_USER_AGENT
                .contains("Mobile"));
        // (MukuyuAndroidNative/1 app token aside, no Android OS token.)
        assertFalse(PortalDesktopPolicy.DESKTOP_USER_AGENT
                .contains("; Android"));
    }

    @Test
    public void desktopCanvasFitsPhoneWidthsByScalingOnly() {
        assertEquals(360d / 1080d,
                PortalDesktopPolicy.fitScaleForWidthDp(360), 0.0001d);
        assertEquals(390d / 1080d,
                PortalDesktopPolicy.fitScaleForWidthDp(390), 0.0001d);
        assertEquals(412d / 1080d,
                PortalDesktopPolicy.fitScaleForWidthDp(412), 0.0001d);
        assertEquals(1d, PortalDesktopPolicy.fitScaleForWidthDp(1080),
                0.0001d);
    }

    @Test
    public void viewportIncludesFitInitialScaleAtPhoneWidths() {
        assertTrue(PortalDesktopPolicy.viewportContentForWidthDp(360)
                .contains("width=1080, initial-scale=0.3333"));
        assertTrue(PortalDesktopPolicy.viewportContentForWidthDp(412)
                .contains("initial-scale=0.3815"));
        assertEquals(33, PortalDesktopPolicy
                .initialScalePercentForWidthDp(360));
        assertEquals(38, PortalDesktopPolicy
                .initialScalePercentForWidthDp(412));
        assertTrue(PortalDesktopPolicy.viewportScript(360)
                .contains("initial-scale=0.3333"));
    }

    @Test
    public void servedHtmlViewportRewrittenBeforeParse() {
        String html = "<html><head><meta name=\"viewport\" "
                + "content=\"width=device-width, initial-scale=1\">"
                + "<title>x</title></head><body/></html>";
        String out = PortalDesktopPolicy.rewriteHtmlViewport(html, 360);
        assertTrue(out.contains("width=1080, initial-scale=0.3333"));
        assertTrue(!out.contains("width=device-width"));
        // No meta: inserted in head. No head: prepended.
        assertTrue(PortalDesktopPolicy.rewriteHtmlViewport(
                "<head><title>x</title></head>", 390)
                .contains("initial-scale=0.3611"));
        assertTrue(PortalDesktopPolicy.rewriteHtmlViewport(
                "<body>x</body>", 390).startsWith("<meta"));
        // Single-quoted / reversed attributes still rewritten.
        assertTrue(PortalDesktopPolicy.rewriteHtmlViewport(
                "<meta content='width=device-width' name='viewport'>", 360)
                .contains("width=1080"));
    }

    @Test
    public void viewportGuardObservesHeadMetaContentOnly() {
        String script = PortalDesktopPolicy.viewportScript(360);
        // ANR regression was observing the whole document subtree:
        // apply() fired on every portal DOM mutation. Head's subtree
        // is tiny, and subtree:true is required there because the
        // meta is a child of head -- with subtree:false an in-place
        // meta.content mutation by the SPA would be invisible.
        // Attribute observation is filtered to content/name.
        assertTrue(script.contains("observe(document.head,"
                + "{childList:true,subtree:true,attributes:true,"
                + "attributeFilter:['content','name']})"));
        // Document-start head wait: childList only on <html>,
        // disconnects when head appears (not whole-document watch).
        assertTrue(script.contains("__mukuyuViewportHeadWait.observe("
                + "document.documentElement,{childList:true})"));
        assertTrue(script.contains("__mukuyuViewportHeadWait.disconnect()"));
        assertTrue(script.contains(
                "addEventListener('DOMContentLoaded',install)"));
        assertTrue(!script.contains("observe(document.body"));
        assertTrue(!script.contains("dispatchEvent"));
        assertTrue(script.contains("},250)"));
        // Replaced <head>: re-observe instead of watching a detached
        // node forever.
        assertTrue(script.contains("__mukuyuViewportHead!==document.head"));
        assertTrue(script.contains("__mukuyuViewportObserver.disconnect()"));
    }

    @Test
    public void viewportScriptUpdatesWidthWithoutStaleClosure() {
        String portrait = PortalDesktopPolicy.viewportScript(360);
        String landscape = PortalDesktopPolicy.viewportScript(800);
        // Each run stores its width's content on window; apply()
        // (including the observer's captured one) reads it fresh,
        // so rotation cannot be reverted by the old closure.
        assertTrue(portrait.contains(
                "window.__mukuyuViewportContent=c;"));
        assertTrue(portrait.contains(
                "function apply(){var c=window.__mukuyuViewportContent;"));
        assertTrue(portrait.contains("initial-scale=0.3333"));
        assertTrue(landscape.contains("initial-scale=0.7407"));
        assertTrue(!landscape.contains("initial-scale=0.3333"));
        // Duplicate viewport metas are removed, first one kept.
        assertTrue(portrait.contains("getElementsByTagName('meta')"));
        assertTrue(portrait.contains("dups.push(ms[i])"));
        assertTrue(portrait.contains("removeChild(dups[i])"));
    }

    @Test
    public void rewriteSkipsDoctypeCommentsAndRawText() {
        // Commented-out meta/head and a meta string inside a script
        // must not be rewritten or used as insertion points; the
        // real meta is.
        String html = "<!DOCTYPE html><!-- <head>"
                + "<meta name=\"viewport\" content=\"width=1\"> -->"
                + "<html><head><script>var s='<meta name=\"viewport\" "
                + "content=\"width=2\">';</script>"
                + "<meta name=\"viewport\" content=\"width=device-width\">"
                + "</head><body/></html>";
        String out = PortalDesktopPolicy.rewriteHtmlViewport(html, 360);
        assertTrue(out.startsWith("<!DOCTYPE html><!-- <head>"));
        assertTrue(out.contains("content=\"width=1\""));
        assertTrue(out.contains("content=\"width=2\""));
        assertTrue(out.contains("width=1080, initial-scale=0.3333"));
        assertTrue(!out.contains("width=device-width"));
        // No meta and no head: inserted after the doctype (never
        // before it, which would trigger quirks mode), and not
        // inside a leading comment.
        String noHead = PortalDesktopPolicy.rewriteHtmlViewport(
                "<!-- c --><!DOCTYPE html><body>x</body>", 360);
        assertTrue(noHead.startsWith("<!-- c --><!DOCTYPE html><meta"));
        // No meta, head inside a comment only: real head wins.
        String fakeHead = PortalDesktopPolicy.rewriteHtmlViewport(
                "<!-- <head> --><html><head><title>t</title></head></html>",
                360);
        assertTrue(fakeHead.contains(
                "<head><meta name=\"viewport\""));
    }

    @Test
    public void rewriteHandlesUnquotedApostropheAndDuplicates() {
        // Unquoted attribute values.
        String unquoted = PortalDesktopPolicy.rewriteHtmlViewport(
                "<meta name=viewport content=width=device-width>", 412);
        assertTrue(unquoted.contains(
                "content=\"width=1080, initial-scale=0.3815"));
        assertTrue(!unquoted.contains("device-width"));
        // Apostrophe and '>' inside double-quoted values must not
        // end the value or the tag early.
        String apostrophe = PortalDesktopPolicy.rewriteHtmlViewport(
                "<meta data-note=\"it's > here\" name=\"viewport\" "
                        + "content=\"width=device-width, x=don't\">", 360);
        assertTrue(apostrophe.contains("data-note=\"it's > here\""));
        assertTrue(apostrophe.contains("width=1080"));
        assertTrue(!apostrophe.contains("device-width"));
        // Missing content attribute: added before the tag close,
        // self-closing form preserved.
        assertTrue(PortalDesktopPolicy.rewriteHtmlViewport(
                "<meta name=\"viewport\" />", 360)
                .contains("content=\"width=1080"));
        assertTrue(PortalDesktopPolicy.rewriteHtmlViewport(
                "<meta name=\"viewport\" />", 360).endsWith("/>"));
        // Duplicate viewport metas: first rewritten, rest removed.
        String dup = PortalDesktopPolicy.rewriteHtmlViewport(
                "<head><meta name=\"viewport\" content=\"width=1\">"
                        + "<meta name='viewport' content='width=2'>"
                        + "<meta name=viewport content=width=3></head>", 360);
        assertEquals(dup.indexOf("viewport"),
                dup.lastIndexOf("viewport"));
        assertTrue(dup.contains("width=1080"));
        assertTrue(!dup.contains("width=2"));
        assertTrue(!dup.contains("width=3"));
    }

    @Test
    public void interceptBailsOnBrotliAndNonUtf8Charset() {
        // Encodings we cannot decode: bail to a normal WebView load.
        assertTrue(PortalDesktopPolicy.shouldBailDesktopIntercept(
                "br", "text/html; charset=utf-8"));
        assertTrue(PortalDesktopPolicy.shouldBailDesktopIntercept(
                "deflate", "text/html"));
        assertTrue(PortalDesktopPolicy.shouldBailDesktopIntercept(
                "gzip, br", "text/html"));
        assertTrue(!PortalDesktopPolicy.shouldBailDesktopIntercept(
                "gzip", "text/html; charset=utf-8"));
        assertTrue(!PortalDesktopPolicy.shouldBailDesktopIntercept(
                null, "text/html"));
        assertTrue(!PortalDesktopPolicy.shouldBailDesktopIntercept(
                "identity", "text/html; charset=UTF8"));
        // Declared non-UTF-8 charset (quoted or not): bail.
        assertTrue(PortalDesktopPolicy.shouldBailDesktopIntercept(
                "gzip", "text/html; charset=iso-8859-1"));
        assertTrue(PortalDesktopPolicy.shouldBailDesktopIntercept(
                null, "text/html;charset=\"windows-1252\""));
        // Meta-declared charset / BOM in the bytes themselves.
        byte[] meta = ("<html><head><meta charset=\"iso-8859-1\">")
                .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        assertTrue(PortalDesktopPolicy
                .htmlBytesDeclareUnsupportedCharset(meta, meta.length));
        byte[] httpEquiv = ("<meta http-equiv=\"Content-Type\" "
                + "content=\"text/html; charset=windows-1252\">")
                .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        assertTrue(PortalDesktopPolicy
                .htmlBytesDeclareUnsupportedCharset(
                        httpEquiv, httpEquiv.length));
        byte[] utf8 = "<meta charset=\"utf-8\">"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(!PortalDesktopPolicy
                .htmlBytesDeclareUnsupportedCharset(utf8, utf8.length));
        assertTrue(PortalDesktopPolicy
                .htmlBytesDeclareUnsupportedCharset(
                        new byte[] {(byte) 0xFF, (byte) 0xFE, 0x3C}, 3));
    }

    @Test
    public void desktopGeometryAcrossWidthsAndRotation() {
        // {widthDp, fitScale, initialScalePercent} portrait phones,
        // landscape, tablet/desktop canvas and beyond (capped at 1).
        Object[][] cases = {
                {320, 0.296296d, 30},
                {360, 0.333333d, 33},
                {390, 0.361111d, 36},
                {412, 0.381481d, 38},
                {480, 0.444444d, 44},
                {600, 0.555556d, 56},
                {800, 0.740741d, 74},
                {915, 0.847222d, 85},
                {1080, 1.0d, 100},
                {1600, 1.0d, 100},
        };
        for (Object[] c : cases) {
            int width = (Integer) c[0];
            assertEquals((Double) c[1],
                    PortalDesktopPolicy.fitScaleForWidthDp(width), 0.0001d);
            assertEquals((int) (Integer) c[2],
                    PortalDesktopPolicy.initialScalePercentForWidthDp(width));
            assertTrue(PortalDesktopPolicy.viewportContentForWidthDp(width)
                    .startsWith("width=1080, initial-scale="));
        }
        assertTrue(PortalDesktopPolicy.viewportContentForWidthDp(800)
                .contains("initial-scale=0.7407"));
        assertTrue(PortalDesktopPolicy.viewportContentForWidthDp(1080)
                .contains("initial-scale=1.0000"));
        // Unknown width: no initial-scale pin, plain desktop canvas.
        assertEquals(PortalDesktopPolicy.VIEWPORT_CONTENT,
                PortalDesktopPolicy.viewportContentForWidthDp(0));
        assertEquals(0d, PortalDesktopPolicy.fitScaleForWidthDp(0), 0d);
        // Rotation portrait -> landscape widens the fit, never the
        // 1080 canvas itself.
        assertTrue(PortalDesktopPolicy.fitScaleForWidthDp(800)
                > PortalDesktopPolicy.fitScaleForWidthDp(360));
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

    @Test
    public void forcedDesktopLayoutWidthGeometry() {
        // Redmi-class: 720 physical px wide. Canvas is 1080
        // PHYSICAL px (never 1080*density=2160: that raster
        // starved the renderer into grey tiles).
        assertEquals(1080, PortalDesktopPolicy.desktopLayoutWidthPx());
        // Canvas widens to a wider container instead of stretching
        // a fixed 1080 canvas to fill it; never below 1080.
        assertEquals(1080,
                PortalDesktopPolicy.desktopLayoutWidthPx(720));
        assertEquals(1080,
                PortalDesktopPolicy.desktopLayoutWidthPx(1080));
        assertEquals(1600,
                PortalDesktopPolicy.desktopLayoutWidthPx(1600));
        assertEquals(1080,
                PortalDesktopPolicy.desktopLayoutWidthPx(0));
        assertEquals(0.66667f,
                PortalDesktopPolicy.desktopViewScale(720), 0.0001f);
        assertEquals(0.66667f,
                PortalDesktopPolicy.desktopUniformScale(720), 0.0001f);
        // Wide container: scale 1 on the widened canvas, not
        // 1600/1080 on X with ~1 on Y.
        assertEquals(1f,
                PortalDesktopPolicy.desktopUniformScale(1600), 0.0001f);
        // Scaled height fills the container exactly.
        int h = PortalDesktopPolicy.desktopLayoutHeightPx(1400, 0.66667f);
        assertEquals(1400f, h * 0.66667f, 1f);
        // Desktop-width container: no downscale.
        assertEquals(1f, PortalDesktopPolicy.desktopViewScale(1080),
                0.0001f);
        assertEquals(1f, PortalDesktopPolicy.desktopViewScale(0),
                0.0001f);
        // Height ceils so scaled canvas always fills container.
        assertTrue(PortalDesktopPolicy
                .desktopLayoutHeightPx(1401, 0.66667f) * 0.66667f
                >= 1401f);
        // Offline setup deferral: full idle window required.
        assertEquals(45_000L, PortalDesktopPolicy
                .offlineSetupDeferDelayMs(0L));
        assertEquals(15_000L, PortalDesktopPolicy
                .offlineSetupDeferDelayMs(30_000L));
        assertEquals(0L, PortalDesktopPolicy
                .offlineSetupDeferDelayMs(45_000L));
        assertEquals(0L, PortalDesktopPolicy
                .offlineSetupDeferDelayMs(600_000L));
        // Forced layout persists only after a meaningful paint.
        assertFalse(PortalDesktopPolicy
                .shouldPersistForcedDesktopLayout(true, false));
        assertFalse(PortalDesktopPolicy
                .shouldPersistForcedDesktopLayout(false, true));
        assertTrue(PortalDesktopPolicy
                .shouldPersistForcedDesktopLayout(true, true));
    }

    @Test
    public void forcedViewportMetaIsTheOneScaleAuthority() {
        // Screenshot regression 2026-12-23 19:11 (720x1640):
        // mobile single column + bottom ~30% cream. Old forced
        // mode stacked View transform + overview + meta
        // width=1080/initial-scale=1 inside a 1080 PHYSICAL px
        // (540dp) view, leaving a ~540x740 CSS visual viewport
        // in a 1080x1110 canvas: mobile breakpoints and a
        // 100dvh shell ending 370 CSS px short. Now the meta
        // fit alone rules, forced or not.
        assertEquals(360,
                PortalDesktopPolicy.viewportWidthDpFor(true, 360));
        assertEquals(360,
                PortalDesktopPolicy.viewportWidthDpFor(false, 360));
        assertTrue(PortalDesktopPolicy.viewportContentForWidthDp(
                PortalDesktopPolicy.viewportWidthDpFor(true, 360))
                .contains("width=1080, initial-scale=0.3333"));
        assertFalse(PortalDesktopPolicy.desktopLoadWithOverviewMode());
        assertEquals(0,
                PortalDesktopPolicy.desktopInitialScalePercent());
        // Redmi container 720x1480 physical px at density 2
        // (1640 screen minus status/nav insets): CSS viewport
        // 1080x2220 paints to exactly the container height.
        assertEquals(2220, PortalDesktopPolicy
                .desktopCssViewportHeightPx(360, 740));
        assertEquals(1480, PortalDesktopPolicy
                .desktopVisualHeightPx(360, 740, 2f));
        // Full-height proof across containers/densities: the
        // CSS viewport height always paints to container height
        // (within 1px), never the old ~2/3 cream blank.
        float[][] cases = {
                {360, 740, 2f}, {390, 760, 2.625f},
                {412, 800, 2.625f}, {360, 400, 2f},
                {800, 360, 2f}, {1080, 700, 1f},
        };
        for (float[] c : cases) {
            int containerHpx = Math.round(c[1] * c[2]);
            int visualH = PortalDesktopPolicy
                    .desktopVisualHeightPx((int) c[0], (int) c[1], c[2]);
            assertTrue(visualH >= containerHpx - 1
                    && visualH <= containerHpx + 1);
            assertTrue(PortalDesktopPolicy
                    .desktopCssViewportHeightPx((int) c[0], (int) c[1])
                    >= 0);
        }
        assertEquals(0, PortalDesktopPolicy
                .desktopCssViewportHeightPx(0, 740));
        assertTrue(PortalDesktopPolicy.desktopDiagnosticsScript()
                .contains("innerHeight"));
    }

    @Test
    public void desktopRecoveryEscalatesToForcedWidth() {
        assertEquals(1, PortalDesktopPolicy
                .nextDesktopRecoveryStage(360, 0, false));
        assertEquals(2, PortalDesktopPolicy
                .nextDesktopRecoveryStage(360, 1, false));
        assertEquals(2, PortalDesktopPolicy
                .nextDesktopRecoveryStage(360, 2, false));
        // Desktop proven / loading / unknown: never escalate.
        assertEquals(0, PortalDesktopPolicy
                .nextDesktopRecoveryStage(1080, 0, false));
        assertEquals(1, PortalDesktopPolicy
                .nextDesktopRecoveryStage(360, 1, true));
        assertEquals(0, PortalDesktopPolicy
                .nextDesktopRecoveryStage(0, 0, false));
    }

    @Test
    public void renderProcessGoneRecoveryIsBounded() {
        // First death ever / after a quiet window: new streak.
        assertEquals(1, PortalDesktopPolicy
                .renderProcessGoneStreak(0, Long.MAX_VALUE));
        assertEquals(1, PortalDesktopPolicy
                .renderProcessGoneStreak(3, 121_000L));
        // Deaths inside the window accumulate.
        assertEquals(2, PortalDesktopPolicy
                .renderProcessGoneStreak(1, 5_000L));
        assertEquals(4, PortalDesktopPolicy
                .renderProcessGoneStreak(3, 5_000L));
        // Recreate for the first few, then stop the flashing loop.
        assertTrue(PortalDesktopPolicy
                .shouldRecreateAfterRenderProcessGone(1));
        assertTrue(PortalDesktopPolicy
                .shouldRecreateAfterRenderProcessGone(3));
        assertFalse(PortalDesktopPolicy
                .shouldRecreateAfterRenderProcessGone(4));
        assertFalse(PortalDesktopPolicy
                .shouldRecreateAfterRenderProcessGone(0));
    }

    @Test
    public void loadingOverlayHidesOnlyOnMeaningfulVisualState() {
        // Grey background commit: no visual/content proof, keep splash.
        assertFalse(PortalDesktopPolicy
                .shouldHideLoadingOverlay(false, 500, 200));
        assertFalse(PortalDesktopPolicy
                .shouldHideLoadingOverlay(true, 0, 3));
        assertFalse(PortalDesktopPolicy
                .shouldHideLoadingOverlay(true, 20, 0));
        assertFalse(PortalDesktopPolicy
                .shouldHideLoadingOverlay(true, 0, 20));
        assertTrue(PortalDesktopPolicy
                .shouldHideLoadingOverlay(true, 20, 20));
        assertFalse(PortalDesktopPolicy.blankPageWatchdogExpired(39));
        assertTrue(PortalDesktopPolicy.blankPageWatchdogExpired(40));
        // Watchdog probe must not force full-page innerText layout.
        assertFalse(PortalDesktopPolicy.meaningfulContentScript()
                .contains("innerText"));
        assertTrue(PortalDesktopPolicy.meaningfulContentScript()
                .contains("textContent"));
        // Grey Overview frame: full DOM exists, only tabs/Music
        // painted -- total element count must not pass watchdog.
        assertTrue(PortalDesktopPolicy.meaningfulContentScript()
                .contains("getBoundingClientRect"));
        assertFalse(PortalDesktopPolicy.meaningfulContentScript()
                .contains("elements:b?b.querySelectorAll"));
    }

    @Test
    public void loadingOverlayOnlyWithoutCommittedPage() {
        // First load / renderer replacement: splash is the screen.
        assertTrue(PortalDesktopPolicy
                .shouldShowLoadingOverlay(false, false));
        // Returning from the offline panel: cover the stale page.
        assertTrue(PortalDesktopPolicy
                .shouldShowLoadingOverlay(true, true));
        assertTrue(PortalDesktopPolicy
                .shouldShowLoadingOverlay(false, true));
        // Later navigation/redirect over a committed page: keep
        // the page visible (progress bar only), never flash the
        // full-screen navy overlay on and off.
        assertFalse(PortalDesktopPolicy
                .shouldShowLoadingOverlay(true, false));
    }

    @Test
    public void desktopDiagnosticsAndIdentityScripts() {
        String diag = PortalDesktopPolicy.desktopDiagnosticsScript();
        assertTrue(diag.contains("innerWidth"));
        assertTrue(diag.contains("visualViewport"));
        assertTrue(diag.contains("swController"));
        assertTrue(diag.contains("meta"));
        String identity = PortalDesktopPolicy.desktopIdentityScript();
        assertTrue(identity.contains("'width',1080"));
        assertTrue(identity.contains("'mobile',false"));
        // Identity runs at document-start as part of viewport pin.
        assertTrue(PortalDesktopPolicy.viewportScript(360)
                .startsWith(identity));
    }

    @Test
    public void greyScreenRegressionBoundaries() {
        // Raster area: physical 1080 canvas, never density-scaled.
        // 720x1400 phone -> 1080x2100, ~1/4 of old 2160x4200.
        assertEquals(1080L * 2100L,
                PortalDesktopPolicy.desktopRasterAreaPx(720, 1400));
        assertTrue(PortalDesktopPolicy.desktopRasterAreaPx(720, 1400) * 3
                < 2160L * 4200L);
        // Landscape/desktop container: canvas widens to the
        // container at scale 1 (real wider desktop layout, no
        // anisotropic stretch of a 1080 canvas).
        assertEquals(1600L * 720L,
                PortalDesktopPolicy.desktopRasterAreaPx(1600, 720));
        assertEquals(0L, PortalDesktopPolicy.desktopRasterAreaPx(0, 1400));
        assertEquals(0L, PortalDesktopPolicy.desktopRasterAreaPx(720, 0));
        // Watchdog counts only visible, capped-scan elements.
        String script = PortalDesktopPolicy.meaningfulContentScript();
        assertTrue(script.contains("i<400"));
        assertTrue(script.contains("r.width>2&&r.height>2"));
        assertTrue(script.contains("r.bottom>0&&r.right>0"));
        assertTrue(script.contains("r.top<vh&&r.left<vw"));
        assertTrue(script.contains("textContent"));
        assertTrue(script.contains("{\"text\":0,\"elements\":0}"));
        // Overlay boundary: 19 is grey/unproven, 20+20 may hide.
        assertFalse(PortalDesktopPolicy
                .shouldHideLoadingOverlay(true, 19, 20));
        assertFalse(PortalDesktopPolicy
                .shouldHideLoadingOverlay(true, 20, 19));
        assertFalse(PortalDesktopPolicy
                .shouldHideLoadingOverlay(true, -1, -1));
        // Renderer-gone exact window boundary accumulates; past resets.
        assertEquals(2, PortalDesktopPolicy.renderProcessGoneStreak(
                1, PortalDesktopPolicy.RENDER_PROCESS_GONE_WINDOW_MS));
        assertEquals(1, PortalDesktopPolicy.renderProcessGoneStreak(
                1, PortalDesktopPolicy.RENDER_PROCESS_GONE_WINDOW_MS + 1));
        assertEquals(1, PortalDesktopPolicy
                .renderProcessGoneStreak(-2, 0L));
        assertFalse(PortalDesktopPolicy
                .shouldRecreateAfterRenderProcessGone(-1));
        assertTrue(PortalDesktopPolicy.shouldRecreateAfterRenderProcessGone(
                PortalDesktopPolicy.RENDER_PROCESS_GONE_MAX_RECREATE));
        assertFalse(PortalDesktopPolicy.shouldRecreateAfterRenderProcessGone(
                PortalDesktopPolicy.RENDER_PROCESS_GONE_MAX_RECREATE + 1));
        // Forced persist/rollback are opposites on paint proof.
        assertFalse(PortalDesktopPolicy
                .shouldRollbackForcedDesktopLayout(false, false));
        assertFalse(PortalDesktopPolicy
                .shouldRollbackForcedDesktopLayout(true, true));
        assertTrue(PortalDesktopPolicy
                .shouldRollbackForcedDesktopLayout(true, false));
        assertFalse(PortalDesktopPolicy
                .shouldPersistForcedDesktopLayout(true, false));
    }

    @Test
    public void containerResizeRefitsAndScaledHeightCovers() {
        assertTrue(PortalDesktopPolicy
                .shouldRefitForContainerChange(720, 1200, 720, 1600));
        assertFalse(PortalDesktopPolicy
                .shouldRefitForContainerChange(720, 1600, 720, 1600));
        for (int h : new int[]{800, 1200, 1450, 1600}) {
            float scale = PortalDesktopPolicy.desktopViewScale(720);
            assertTrue(PortalDesktopPolicy
                    .scaledVisualHeightPx(h, scale) >= h);
        }
        assertEquals(316, PortalDesktopPolicy.offlineDrawerWidthDp(360));
        assertEquals(320, PortalDesktopPolicy.offlineDrawerWidthDp(1080));
    }

    @Test
    public void uniformScaleCoversContainerWithoutStretch() {
        // One scale for both axes, from current container + target
        // canvas only -- never from measured size, which is stale
        // across keyboard/rotation resizes and stretched each
        // axis independently (cream blank/crop, wide-container
        // distortion). Target * scale covers the container:
        // width exact, height ceiled to within one scaled px.
        int[][] containers = {
                {720, 1400}, {720, 800}, {1080, 1920},
                {1600, 720}, {2400, 1080}, {412, 915},
        };
        for (int[] c : containers) {
            int containerW = c[0];
            int containerH = c[1];
            int targetW = PortalDesktopPolicy
                    .desktopLayoutWidthPx(containerW);
            float scale = PortalDesktopPolicy
                    .desktopUniformScale(containerW);
            // scaleX == scaleY == containerW/targetW by
            // construction; desktopViewScale is the same value.
            assertEquals(containerW / (float) targetW, scale, 0.0001f);
            assertEquals(scale, PortalDesktopPolicy
                    .desktopViewScale(containerW), 0.0001f);
            assertTrue(targetW >= 1080 && scale <= 1f);
            assertEquals(containerW, PortalDesktopPolicy
                    .visualSizePx(targetW, scale));
            int targetH = PortalDesktopPolicy
                    .desktopLayoutHeightPx(containerH, scale);
            int visualH = PortalDesktopPolicy
                    .visualSizePx(targetH, scale);
            assertTrue(visualH >= containerH
                    && visualH <= containerH + 1);
            // Aspect preserved: canvas aspect == container aspect
            // up to the height ceil (no anisotropic stretch).
            assertEquals(containerW / (double) containerH,
                    targetW / (double) targetH, 0.01d);
        }
        // Keyboard (height-only): same width, same scale, shorter
        // target height still covers the shorter container.
        float portrait = PortalDesktopPolicy.desktopUniformScale(720);
        assertEquals(portrait, PortalDesktopPolicy
                .desktopUniformScale(720), 0f);
        assertTrue(PortalDesktopPolicy
                .scaledVisualHeightPx(800, portrait) >= 800);
        // Rotation to a wider-than-1080 container: canvas widens,
        // scale goes to 1 -- never 1600/1080 on X alone.
        assertEquals(1600,
                PortalDesktopPolicy.desktopLayoutWidthPx(1600));
        assertEquals(1f, PortalDesktopPolicy
                .desktopUniformScale(1600), 0f);
        // Pre-layout fallback.
        assertEquals(1f, PortalDesktopPolicy
                .desktopUniformScale(0), 0f);
        // Bottom edge covered at odd sizes too, and a stale
        // scale within the old 0.001 tolerance would gap.
        for (int[] c : new int[][]{{719, 1399}, {721, 1451},
                {720, 1640}, {1081, 701}}) {
            float sc = PortalDesktopPolicy
                    .desktopUniformScale(c[0]);
            int th = PortalDesktopPolicy
                    .desktopLayoutHeightPx(c[1], sc);
            assertTrue(PortalDesktopPolicy.bottomGapPx(
                    c[1], 0, th, sc) <= 0f);
            assertTrue(PortalDesktopPolicy.bottomGapPx(
                    c[1], 0, th, sc - 0.0005f) > 0f);
        }
    }

    @Test
    public void forcedViewportMetaDescribesCanvasWidth() {
        // Meta width == canvas width at scale 1, including the
        // widened canvas; a 1080 meta inside a 1600 canvas would
        // lay the page out narrower than the view.
        assertTrue(PortalDesktopPolicy
                .viewportContentForForcedCanvasPx(1080)
                .contains("width=1080, initial-scale=1.0000"));
        assertTrue(PortalDesktopPolicy
                .viewportContentForForcedCanvasPx(720)
                .contains("width=1080, initial-scale=1.0000"));
        assertTrue(PortalDesktopPolicy
                .viewportContentForForcedCanvasPx(1600)
                .contains("width=1600, initial-scale=1.0000"));
        assertTrue(PortalDesktopPolicy
                .viewportScriptForForcedCanvasPx(1600)
                .contains("width=1600, initial-scale=1.0000"));
        String html = "<html><head><meta name=\"viewport\" "
                + "content=\"width=device-width\"></head></html>";
        assertTrue(PortalDesktopPolicy
                .rewriteHtmlViewportForForcedCanvasPx(html, 1600)
                .contains("width=1600, initial-scale=1.0000"));
        assertTrue(PortalDesktopPolicy
                .rewriteHtmlViewportForForcedCanvasPx(html, 1080)
                .contains("width=1080, initial-scale=1.0000"));
    }

    @Test
    public void videoInlineScriptForcesPlaysinlineAndMetadata() {
        String script = PortalDesktopPolicy.videoInlineScript();
        assertTrue(script.contains("playsinline"));
        assertTrue(script.contains("preload"));
        assertTrue(script.contains("metadata"));
        assertTrue(script.contains("MutationObserver"));
    }

    @Test
    public void updatesDrawerTabScriptClonesSettingsRow() {
        String script = PortalDesktopPolicy
                .updatesDrawerTabScript("\"cap-123\"");
        assertTrue(script.contains("mukuyu-download-update-tab"));
        assertTrue(script.contains("Download / update app"));
        assertTrue(script.contains("Settings"));
        assertTrue(script.contains("openUpdates(capability)"));
        assertTrue(script.contains("cap-123"));
        assertTrue(script.contains("insertBefore"));
        assertTrue(script.contains("MutationObserver"));
    }

    @Test
    public void watchdogForceHidesOnlyMeaningfulAfterExpiry() {
        // Meaningful DOM + lost visual callback: bounded, not forever.
        assertFalse(PortalDesktopPolicy
                .shouldForceHideLoadingOverlay(39, 500, 200));
        assertTrue(PortalDesktopPolicy
                .shouldForceHideLoadingOverlay(40, 500, 200));
        // Still blank at expiry: honest panel path, never force-hide.
        assertFalse(PortalDesktopPolicy
                .shouldForceHideLoadingOverlay(40, 0, 3));
        assertFalse(PortalDesktopPolicy
                .shouldForceHideLoadingOverlay(100, 19, 20));
    }

    @Test
    public void bottomInsetCoversKeyboardAndNavBar() {
        assertEquals(48, PortalDesktopPolicy.bottomInsetPx(48, 0));
        assertEquals(720, PortalDesktopPolicy.bottomInsetPx(48, 720));
        assertEquals(48, PortalDesktopPolicy.bottomInsetPx(48, 20));
        assertEquals(0, PortalDesktopPolicy.bottomInsetPx(-1, -5));
    }

    @Test
    public void onlineScriptsGateObserversOnAddedNodes() {
        // Video: added-node inspection, no whole-document rescan
        // per mutation batch; guarded attribute writes.
        String video = PortalDesktopPolicy.videoInlineScript();
        assertTrue(video.contains("addedNodes"));
        assertTrue(video.contains("hasAttribute('playsinline')"));
        // Drawer tab: only Settings-bearing mutations schedule the
        // scan (drawer closed must not scan every 800ms forever).
        String drawer = PortalDesktopPolicy
                .updatesDrawerTabScript("\"cap-123\"");
        assertTrue(drawer.contains("addedNodes"));
        assertTrue(drawer.contains("indexOf('Settings')"));
        // Login: per-form centering, re-runnable after SPA logout,
        // no permanent one-shot flag.
        String login = PortalDesktopPolicy
                .loginFormVisibilityScript();
        assertTrue(login.contains("mukuyuCentered"));
        assertTrue(login.contains("addedNodes"));
        assertFalse(login.contains("__mukuyuLoginCentered"));
    }
}
