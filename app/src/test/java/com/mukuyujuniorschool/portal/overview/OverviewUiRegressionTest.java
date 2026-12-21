package com.mukuyujuniorschool.portal.overview;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * Guards for the Overview phone-width tab bar and blank-card fixes.
 * There is no Robolectric in the unit-test setup, so these pin the
 * wiring in source: wrap-content tabs inside a horizontal scroller
 * (never equal-weighted/clipped), loading placeholders rendered
 * synchronously before the async load, and an inline error + Retry
 * for both the load-failure and no-gateway paths.
 */
public final class OverviewUiRegressionTest {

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

    private static String shell() throws Exception {
        return source("app/src/main/java/com/mukuyujuniorschool/portal"
                + "/shell/NativeShellActivity.java");
    }

    @Test public void overviewTabsScrollWithFullLabels() throws Exception {
        String shell = shell();
        assertTrue(shell.contains("\"Overview\", \"Performance\""));
        assertTrue(shell.contains("\"Data quality\", \"Interventions\""));
        assertTrue("tab bar must scroll horizontally",
                shell.contains("HorizontalScrollView tabsScroll"));
        assertTrue(shell.contains("tabsScroll.addView(tabs"));
        assertTrue("tabs must wrap their full labels",
                shell.contains("LinearLayout.LayoutParams tabParams =\n"
                        + "                    new LinearLayout.LayoutParams(\n"
                        + "                            LinearLayout.LayoutParams"
                        + ".WRAP_CONTENT,"));
        assertTrue("labels must never ellipsise",
                shell.contains("tab.setEllipsize(null)"));
        int tabsStart = shell.indexOf("String[] tabLabels");
        int tabsEnd = shell.indexOf("column.addView(tabsScroll)");
        assertTrue(tabsStart >= 0 && tabsEnd > tabsStart);
        assertFalse("tabs must not be equal-weighted again",
                shell.substring(tabsStart, tabsEnd)
                        .contains("PortalUi.weighted()"));
    }

    @Test public void overviewNeverBlankWhileLoadingOrWithoutGateway()
            throws Exception {
        String shell = shell();
        int loading = shell.indexOf("OverviewView.renderLoading(this, "
                + "awards, markEntry,");
        int noGateway = shell.indexOf("if (gateway == null) {",
                shell.indexOf("private View dashboardContent()"));
        assertTrue("loading placeholders render before the async load",
                loading >= 0 && noGateway > loading);
        assertTrue("no-gateway path shows inline error + retry",
                shell.substring(noGateway)
                        .contains("OverviewView.renderError(this, awards"));
        assertTrue("load failure offers retry",
                shell.contains("overviewReload.run();\n"
                        + "                                            }"));
        assertTrue("cached KPIs are scope-checked",
                shell.contains("cachedKpiScope.equals(kpiScopeKey())"));
    }

    @Test public void overviewViewFillsEverySection() throws Exception {
        String view = source("app/src/main/java/com/mukuyujuniorschool"
                + "/portal/overview/OverviewView.java");
        assertTrue(view.contains("public static void renderLoading("));
        for (String section : new String[]{"awards", "markEntry",
                "performance", "dataQuality", "interventions"}) {
            assertTrue("placeholder for " + section,
                    view.contains("placeholder(context, " + section)
                            || view.contains(
                                    "sectionPlaceholder(context, "
                                            + section));
        }
        assertTrue("error card has a Retry button",
                view.contains("smallPrimaryButton(context,\n"
                        + "                    \"Retry\")"));
    }

    @Test public void overviewLoadTimesOutToInlineError()
            throws Exception {
        String controller = source(
                "app/src/main/java/com/mukuyujuniorschool/portal"
                        + "/overview/OverviewController.java");
        assertTrue(controller.contains("LOAD_TIMEOUT_MS"));
        assertTrue(controller.contains("timed out. Tap Retry"));
    }
}
