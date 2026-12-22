package com.mukuyujuniorschool.portal.shell;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * Guards for parity worker C screens (Notifications, Newsletters,
 * Analysis, Mark lists, Students progress, Staff, Mail log,
 * Settings, Downloads): phone-width clipping and blank-page
 * regressions pinned in source, like OverviewUiRegressionTest.
 */
public final class ParityScreensCRegressionTest {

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

    private static String parity() throws Exception {
        return source("app/src/main/java/com/mukuyujuniorschool/portal"
                + "/shell/ParityScreens.java");
    }

    @Test public void analysisDownloadTabsScrollWithFullLabels()
            throws Exception {
        String parity = parity();
        int start = parity.indexOf("LinearLayout tabs = PortalUi.row");
        int end = parity.indexOf("card.addView(tabsScroll)");
        assertTrue(start >= 0 && end > start);
        String block = parity.substring(start, end);
        assertTrue(block.contains("HorizontalScrollView tabsScroll"));
        assertTrue(block.contains("tabParams(false)"));
        assertFalse("tabs must not be equal-weighted again",
                block.contains("PortalUi.weighted()"));
        assertTrue(parity.contains("button.setMaxLines(1)"));
    }

    @Test public void progressPillHugsItsText() throws Exception {
        String parity = parity();
        int start = parity.indexOf("\"0 students\"");
        assertTrue(start >= 0);
        String block = parity.substring(start, start + 700);
        assertTrue(block.contains("WRAP_CONTENT"));
        assertTrue(block.contains("Gravity.START"));
    }

    @Test public void communicationsStatusAboveInbox() throws Exception {
        String parity = parity();
        int start = parity.indexOf("private View communications");
        int end = parity.indexOf("repository.notifications()", start);
        assertTrue(start >= 0 && end > start);
        String block = parity.substring(start, end);
        assertTrue(block.indexOf("column.addView(status)")
                < block.indexOf("column.addView(body)"));
    }

    @Test public void settingsSuperSectionsGroupedInOneCard()
            throws Exception {
        String parity = parity();
        assertTrue(parity.contains("\"School portal settings\""));
        assertFalse(parity.contains(
                "body.addView(onlineOnlyCard(null, heading"));
    }

    @Test public void staffShowsPeopleCount() throws Exception {
        assertTrue(parity().contains("? \" person\" : \" people\""));
    }

    @Test public void downloadsShowSizeAndDate() throws Exception {
        String downloads = source(
                "app/src/main/java/com/mukuyujuniorschool/portal"
                        + "/DownloadsActivity.java");
        assertTrue(downloads.contains(
                "COLUMN_LAST_MODIFIED_TIMESTAMP"));
        assertTrue(downloads.contains("detailSuffix(total, modified)"));
    }
}
