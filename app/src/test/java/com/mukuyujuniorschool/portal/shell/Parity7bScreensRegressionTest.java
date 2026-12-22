package com.mukuyujuniorschool.portal.shell;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * Guards for parity tranche B (Textbooks, Timetable, School
 * Services, Documents, Parents Feedback). No Robolectric in the
 * unit-test setup, so these pin the wiring in source; rendered
 * 360/390/412dp screenshots are the visual evidence.
 */
public final class Parity7bScreensRegressionTest {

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

    private static String screens() throws Exception {
        return source("app/src/main/java/com/mukuyujuniorschool/portal"
                + "/shell/ParityScreens.java");
    }

    private static String section(String text, String startMarker,
                                  String endMarker) {
        int start = text.indexOf(startMarker);
        int end = text.indexOf(endMarker, start + 1);
        assertTrue("section start " + startMarker, start >= 0);
        assertTrue("section end " + endMarker, end > start);
        return text.substring(start, end);
    }

    @Test public void textbooksPickerDoesNotReloadLoop()
            throws Exception {
        String textbooks = section(screens(), "View textbooks()",
                "private java.util.List");
        // Parity8 multi-select replaces the single-learner picker:
        // checkbox roster, select-filtered/clear, quick groups.
        assertTrue(textbooks.contains("Select filtered"));
        assertTrue(textbooks.contains("QUICK-SELECT GROUPS"));
        // Portal order in Assigned: CSV before search before pills.
        int csv = textbooks.indexOf("Download allocation CSV");
        int search = textbooks.indexOf("Find an assignment");
        int pills = textbooks.indexOf("\"individual\", \"Individual\"");
        assertTrue(csv >= 0 && search > csv && pills > search);
        assertTrue(textbooks.contains("liveSearch(find"));
        assertTrue(textbooks.contains("\"TITLES\""));
        assertTrue(textbooks.contains("refreshButton(ShellRoutes.TEXTBOOKS)"));
    }

    @Test public void timetableGridSpansConflictsAndWeekend()
            throws Exception {
        String timetable = section(screens(), "View timetable()",
                "View analysis()");
        // Parity8: grid/conflict logic lives in TimetableGrid,
        // shared by screen and PDF export.
        assertTrue(timetable.contains("TimetableGrid.build"));
        assertTrue(timetable.contains("TimetableGrid.conflicts"));
        assertTrue(timetable.contains("Next school day"));
        assertTrue(timetable.contains("Publish timetable"));
        assertTrue(timetable.contains("Download timetable PDF"));
        assertTrue(timetable.contains("No lessons are scheduled yet"));
    }

    @Test public void servicesHubRendersBeforeLoadCompletes()
            throws Exception {
        String services = section(screens(), "View servicesHub",
                "private TextView heroTile");
        int section01 = services.indexOf("01 \\u00b7 DAILY ROLL");
        int load = services.indexOf(
                "load(status, repository -> repository.services()");
        assertTrue("sections render synchronously, not in load callback",
                section01 >= 0 && load > section01);
        assertTrue(services.contains("heroTile(heroTiles2, \"Meetings\")"));
        assertFalse("counts must not clobber the status line",
                services.contains(
                        "loadV2(status, repository -> repository.counts()"));
        String unavailable = section(screens(),
                "private LinearLayout unavailableSection",
                "private View listRow");
        assertTrue(unavailable.contains("\"Online only\""));
        assertTrue(unavailable.contains(
                "Open School Services in school portal"));
    }

    @Test public void documentsLiveFilterAndTitleUpload()
            throws Exception {
        String documents = section(screens(), "View documents()",
                "private void loadUploadQueue");
        assertTrue(documents.contains("SCHOOL DOCUMENTS"));
        assertTrue(documents.contains("renderDocumentList"));
        assertTrue(documents.contains("liveSearch(search"));
        assertFalse("search must not reload the whole screen",
                documents.contains("loadDocuments(status, body,"));
        assertTrue(documents.contains("Title (optional)"));
        assertTrue(documents.contains("textOf(docTitle)"));
        assertTrue(documents.contains("fmtDateHuman(doc.createdAt)"));
    }

    @Test public void feedbackLiveSearchPillsAndActions()
            throws Exception {
        String feedback = section(screens(), "View parentFeedback()",
                "View documents()");
        assertTrue(feedback.contains("liveSearch(search"));
        assertFalse(feedback.contains(
                "host.actionButton(\"Search\""));
        assertTrue(feedback.contains("pillFill"));
        assertTrue(feedback.contains("fmtDateHuman(row.createdAt)"));
        assertTrue(feedback.contains("actionRow(reply"));
        assertTrue(feedback.contains(
                "refreshButton(\"parent-feedback\")"));
    }

    @Test public void filterChipsUsePortalButtonBase()
            throws Exception {
        String chip = section(screens(), "private Button filterChip",
                "private void setChipSelected");
        assertTrue(chip.contains("PortalUi.smallGhostButton(host, label)"));
        assertTrue(chip.contains("button.setMinWidth(0)"));
        assertTrue(chip.contains("button.setSingleLine(false)"));
        assertFalse(chip.contains("new Button(host)"));
    }
}
