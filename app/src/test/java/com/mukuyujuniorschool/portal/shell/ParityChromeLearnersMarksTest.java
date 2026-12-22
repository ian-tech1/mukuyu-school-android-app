package com.mukuyujuniorschool.portal.shell;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * Guards for the 2026-12-21 live-portal parity fixes in chrome,
 * Overview, Learners and Enter marks. No Robolectric in the unit
 * setup, so these pin the wiring/arrangement in source: the header
 * must collapse to icon-only pills below the portal sm breakpoint
 * instead of forcing a 1024dp scroller that hid controls off-screen,
 * filter selects pair two per row, the marks Score input fits a
 * 360dp phone without sideways scrolling, and no screen starts with
 * a blank roster/sheet area.
 */
public final class ParityChromeLearnersMarksTest {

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

    @Test public void headerCollapsesBelowSmInsteadOfScrolling()
            throws Exception {
        String shell = shell();
        int start = shell.indexOf("private View brandHeader()");
        int end = shell.indexOf("private void showQuickDisplay()");
        assertTrue(start >= 0 && end > start);
        String header = shell.substring(start, end);
        assertTrue(header.contains("boolean wide = widthDp >= 640f;"));
        assertTrue(header.contains("boolean compactNetwork = widthDp < 412f;"));
        assertFalse("no forced desktop-width header",
                header.contains("setMinimumWidth(dp(Math.max(1024"));
        assertFalse("header must not hide pills in a scroller",
                header.contains("HorizontalScrollView headerScroll"));
        assertTrue("portal Offline copy pill on wide screens",
                header.contains("\"Offline copy\""));
        assertTrue("icon-only pills below sm",
                header.contains("wide ? \"Notifications\" : null"));
    }

    @Test public void overviewCommsCardsSideBySide() throws Exception {
        String shell = shell();
        assertTrue(shell.contains("LinearLayout commsRow = PortalUi.row(this);"));
        assertTrue(shell.contains("commsRow.addView(notifCard, PortalUi.weighted());"));
        assertTrue(shell.contains("commsRow.addView(newsCard, newsParams);"));
    }

    @Test public void filterSelectsPairTwoPerRow() throws Exception {
        String picker = source("app/src/main/java/com/mukuyujuniorschool"
                + "/portal/shell/ShellSelectionView.java");
        assertTrue(picker.contains("LinearLayout pairRow = null;"));
        assertTrue(picker.contains("pairRow.getChildCount() >= 2"));
        // Enter marks filter order matches the live portal row.
        String shell = shell();
        int year = shell.indexOf("ShellSelectionView.Field.YEAR, "
                + "ShellSelectionView.Field.TERM,\n"
                + "                ShellSelectionView.Field.EXAM,");
        assertTrue("marks filters year/term/exam/grade/stream/subject",
                year >= 0);
    }

    @Test public void marksScoreFitsPhoneAndSheetNeverBlank()
            throws Exception {
        String marks = source("app/src/main/java/com/mukuyujuniorschool"
                + "/portal/marks/MarksEntryView.java");
        assertTrue(marks.contains("DesktopTableGeometry.MARKS_LEARNER_DP"));
        assertTrue(marks.contains("DesktopTableGeometry.MARKS_SCORE_COLUMN_DP"));
        assertTrue(marks.contains("DesktopTableGeometry.marksTableWidthDp()"));
        assertFalse("old 412dp container misaligned Level",
                marks.contains("LayoutParams(dp(412),"));
        assertFalse("old 512dp table pushed Score off-screen",
                marks.contains("LayoutParams(dp(512),"));
        assertTrue(marks.contains("No marks sheet loaded yet."));
        assertTrue("save disabled until a sheet with rows loads",
                marks.contains("saveButton.setEnabled(false);")
                        && marks.contains(
                                "saveButton.setEnabled(!rows.isEmpty());"));
    }

    @Test public void learnersPortalOrderAndNeverBlank()
            throws Exception {
        String learners = source("app/src/main/java/com/mukuyujuniorschool"
                + "/portal/learners/LearnersView.java");
        int form = learners.indexOf("column.addView(formColumn);");
        int importCard = learners.indexOf("column.addView(importColumn);");
        int roster = learners.indexOf("column.addView(resultsColumn);");
        assertTrue("add form, then import, then roster",
                form >= 0 && importCard > form && roster > importCard);
        assertTrue(learners.contains(
                "Loading learner records saved on this device"));
        assertTrue("grade/stream filters share one row",
                learners.contains("LinearLayout filterRow = PortalUi.row(context);"));
        assertTrue("edit scrolls the form into view",
                learners.contains("smoothScrollTo(0, Math.max(0, formColumn.getTop()"));
    }
}
