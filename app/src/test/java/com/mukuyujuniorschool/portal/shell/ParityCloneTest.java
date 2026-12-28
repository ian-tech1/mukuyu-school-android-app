package com.mukuyujuniorschool.portal.shell;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

/**
 * Guards for the 2026-12-22 parity clone tranche: unified 16dp
 * shadow cards, a distinct backdrop palette for every one of
 * the 17 staff sections, the centred max-width page column,
 * one-row phone header, and portal dialogs (no raw
 * AlertDialog.Builder) in ParityScreens/LearnersModule. No
 * Robolectric in the unit setup, so view wiring is pinned in
 * source like the other parity guards; the pure width/palette
 * maths is asserted directly.
 */
public final class ParityCloneTest {

    private static String source(String relative) throws Exception {
        File dir = new File(System.getProperty("user.dir"));
        for (int i = 0; i < 6 && dir != null; i++) {
            File candidate = new File(dir, relative);
            if (candidate.isFile()) {
                return new String(Files.readAllBytes(candidate.toPath()),
                        StandardCharsets.UTF_8);
            }
            dir = dir.getParentFile();
        }
        fail("source not found: " + relative);
        return "";
    }

    private static String shellFile(String name) throws Exception {
        return source("app/src/main/java/com/mukuyujuniorschool/portal"
                + "/shell/" + name);
    }

    @Test public void cardsUnified16dpShadow() throws Exception {
        assertEquals(16f, PortalUi.CARD_RADIUS_DP, 0.001f);
        assertEquals(PortalUi.RADIUS_2XL, PortalUi.CARD_RADIUS_DP,
                0.001f);
        assertEquals(3, PortalUi.CARD_ELEVATION_DP);
        String ui = shellFile("PortalUi.java");
        int start = ui.indexOf("public static LinearLayout card("
                + "Context context, float radiusDp,");
        assertTrue(start >= 0);
        String builder = ui.substring(start,
                ui.indexOf("private static void startTintCycle", start));
        assertTrue("every card renders at the unified radius",
                builder.contains("BrandTokens.LINE, CARD_RADIUS_DP"));
        assertTrue("every card carries the shadow elevation",
                builder.contains(
                        "card.setElevation(dp(context, CARD_ELEVATION_DP));"));
        assertFalse("legacy caller radius must not vary the card",
                builder.contains("radiusDp, context"));
    }

    @Test public void everySectionHasItsOwnBeamPalette() {
        // 18 staff drawer sections (incl. Download / update app),
        // My results (family) is distinct too.
        assertEquals(18, ShellTabs.visibleFor("super_admin").size());
        Set<String> seen = new HashSet<String>();
        for (ShellTabs.Tab tab : ShellTabs.ALL) {
            int[] palette = PortalBackground.paletteFor(tab.routeKey);
            assertEquals(tab.routeKey, 3, palette.length);
            assertTrue(tab.routeKey + " palette must be distinct",
                    seen.add(Arrays.toString(palette)));
            if (!"home".equals(tab.routeKey)) {
                assertFalse(tab.routeKey
                                + " must not fall back to home beams",
                        Arrays.equals(palette,
                                PortalBackground.paletteFor("home")));
            }
        }
        assertEquals(ShellTabs.ALL.size(), seen.size());
        // Unknown/null routes still keep the home palette.
        assertTrue(Arrays.equals(PortalBackground.paletteFor(null),
                PortalBackground.paletteFor("home")));
        assertTrue(Arrays.equals(
                PortalBackground.paletteFor("no-such-route"),
                PortalBackground.paletteFor("home")));
    }

    @Test public void pageColumnCentredMaxWidth() throws Exception {
        assertEquals(360, NativeShellActivity.pageColumnWidthDp(360));
        assertEquals(412, NativeShellActivity.pageColumnWidthDp(412));
        assertEquals(1280,
                NativeShellActivity.pageColumnWidthDp(1280));
        assertEquals(1280,
                NativeShellActivity.pageColumnWidthDp(1920));
        assertEquals(0, NativeShellActivity.pageColumnWidthDp(0));
        String shell = shellFile("NativeShellActivity.java");
        int start = shell.indexOf("LinearLayout pageColumn()");
        assertTrue(start >= 0);
        String column = shell.substring(start,
                shell.indexOf("TextView heading(", start));
        assertTrue("cap enforced in onMeasure",
                column.contains("dp(PAGE_MAX_WIDTH_DP)"));
        assertTrue("column centred in its scroll viewport",
                column.contains("Gravity.CENTER_HORIZONTAL"));
    }

    @Test public void phoneHeaderIsOneRow()
            throws Exception {
        String shell = shellFile("NativeShellActivity.java");
        int start = shell.indexOf("private View brandHeader()");
        int end = shell.indexOf("private void showQuickDisplay()");
        assertTrue(start >= 0 && end > start);
        String header = shell.substring(start, end);
        // New offline system (2026-12-23): one header row at
        // every width, like the website. Colour and Display are
        // both in that row — labelled wide, icon-only on phone —
        // and the old second phone row is gone.
        assertEquals(1, count(header,
                "headerPill(header, \"palette\","
                        + " wide ? \"Colour\" : null"));
        assertEquals(1, count(header,
                "headerPill(header, \"sliders\","
                        + " wide ? \"Display\" : null"));
        assertFalse("no second phone header row",
                header.contains("phoneRow"));
        assertEquals("header row added to wrap exactly once",
                1, count(header, "wrap.addView(header,"));
        // Wide-only centre cluster stays wide-only in the row.
        assertEquals(1, count(header,
                "headerPill(header, \"hard-drive\", \"Offline copy\""));
        assertTrue(header.contains(
                "header.addView(headerModule, moduleParams);"));
        assertFalse("header must not hide pills in a scroller",
                header.contains("HorizontalScrollView"));
        // Phone module label is weighted (bounded) so its
        // ellipsize engages instead of clipping off-screen.
        assertTrue(header.contains(
                "moduleRow.addView(headerModule, PortalUi.weighted());"));
    }

    @Test public void offlineSetupDeferralLifecycle()
            throws Exception {
        String main = source("app/src/main/java/com/"
                + "mukuyujuniorschool/portal/MainActivity.java");
        // onStop removes the deferred callback; onResume resets
        // idle and reschedules a kept pending deferral.
        int stop = main.indexOf("protected void onStop()");
        assertTrue(stop >= 0);
        assertTrue(main.substring(stop,
                main.indexOf("private void schedulePeriodicSyncIfEnrolled",
                        stop)).contains(
                "updateHandler.removeCallbacks(deferredAutoInitSetup);"));
        int resume = main.indexOf("protected void onResume()");
        assertTrue(resume >= 0);
        String resumed = main.substring(resume,
                main.indexOf("protected void onPause()", resume));
        assertTrue(resumed.contains("noteUserInteraction();"));
        assertTrue(resumed.contains(
                "if (pendingAutoInitAccountId != null) {"));
        assertTrue(resumed.contains(
                "scheduleDeferredAutoInitSetup();"));
        // Manual open cancels the pending automatic open.
        int open = main.indexOf("private void openOfflineSetup()");
        assertTrue(open >= 0);
        assertTrue(main.substring(open,
                main.indexOf("private void cancelDeferredAutoInitSetup",
                        open)).contains(
                "cancelDeferredAutoInitSetup();"));
        // Touch, keyboard and generic interaction reset idle.
        assertTrue(main.contains(
                "public void onUserInteraction()"));
        int key = main.indexOf(
                "public boolean dispatchKeyEvent(KeyEvent event)");
        assertTrue(key >= 0);
        assertTrue(main.substring(key, key + 400)
                .contains("noteUserInteraction();"));
        // Stale account: a different detected account cancels the
        // pending deferral, and the runnable re-checks at fire.
        assertTrue(main.contains("latestDetectedAccountId"));
        assertTrue(main.contains(
                "!accountId.equals(latestDetectedAccountId)"));
        // Setup is singleTop in the manifest.
        String manifest = source("app/src/main/AndroidManifest.xml");
        int setup = manifest.indexOf(
                ".MainActivity"); assertFalse(manifest.contains(".provisioning.OfflineSetupActivity"));
        assertTrue(setup >= 0);
        assertTrue(manifest.substring(setup, setup + 500)
                .contains("android:launchMode=\"singleTop\""));
    }

    @Test public void noRawDialogsInParityScreensOrLearners()
            throws Exception {
        String parity = shellFile("ParityScreens.java");
        assertFalse(parity.contains("AlertDialog.Builder"));
        assertTrue("all 8 former raw dialogs use portalDialog",
                count(parity, "PortalUi.showPortalDialog("
                        + "PortalUi.portalDialog(") >= 8);
        String learners = source("app/src/main/java/com/"
                + "mukuyujuniorschool/portal/learners/"
                + "LearnersModule.java");
        assertFalse(learners.contains("AlertDialog"));
        assertTrue("all 5 learner confirmations use portalDialog",
                count(learners, "PortalUi.showPortalDialog("
                        + "PortalUi.portalDialog(") >= 5);
    }

    @Test public void replacementWebViewGetsViewportPinAndNoDeadFullscreenToggle()
            throws Exception {
        String main = source("app/src/main/java/com/mukuyujuniorschool"
                + "/portal/MainActivity.java");
        int start = main.indexOf(
                "private void forceDesktopLayoutWidth(WebView view)");
        assertTrue(start >= 0);
        String force = main.substring(start,
                main.indexOf("private void applyForcedDesktopGeometry",
                        start));
        // a0f1c65 unified first install, escalation and replacement
        // after renderer death into this one path: exactly one
        // viewport pin here, reached from every entry point.
        assertEquals(1, count(force, "applyResponsiveViewport(view)"));
        assertTrue(main.contains(
                "forceDesktopLayoutWidth(portalWebView)"));
        assertTrue(main.contains(
                "forceDesktopLayoutWidth(replacement)"));
        assertTrue(main.contains(
                "forceDesktopLayoutWidth(view, true)"));
        // Dead fullscreen/display toggle (bottom bar removed, menu
        // toggle instead): no unwired button or toggle method.
        // HTML5 custom-view fullscreen via setFullscreen stays.
        assertFalse(main.contains("toggleDisplayMode"));
        assertFalse(main.contains("fullscreen_button"));
        String layout = source(
                "app/src/main/res/layout/activity_main.xml");
        assertFalse(layout.contains("fullscreen_button"));
        assertTrue(main.contains("setFullscreen(true)"));
    }

    private static int count(String text, String needle) {
        int total = 0;
        int index = 0;
        while ((index = text.indexOf(needle, index)) >= 0) {
            total++;
            index += needle.length();
        }
        return total;
    }
}
