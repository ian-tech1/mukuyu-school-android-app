package com.mukuyujuniorschool.portal.shell;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * P1 guards (2026-12-23): progress exam scoping/dedupe, mark-list
 * active-only roster, whole-class zero-marks guard and the parent
 * profile.learnerId floor. Behavioural coverage lives in
 * AnalysisRankingGradingTest / ReportFileActionsTest; these pin
 * the wiring that needs Room/Android to exercise directly.
 */
public final class ReportsAnalysisP1Test {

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

    private static String main(String relative) throws Exception {
        return source("app/src/main/java/com/mukuyujuniorschool/portal/"
                + relative);
    }

    @Test public void progressScopesExamsToTermAndDedupes()
            throws Exception {
        String parity = main("shell/ParityScreens.java");
        int start = parity.indexOf("private void loadProgress");
        int end = parity.indexOf("private void downloadProgress", start);
        assertTrue(start >= 0 && end > start);
        String block = parity.substring(start, end);
        assertTrue(block.contains(".termAssessments(host.accountId,"));
        assertTrue(block.contains("configuredActive"));
        assertTrue(block.contains("seenExamIds.add(exam.id)"));
        assertTrue(block.contains("seenMarks.add(mark.learnerId"));
    }

    @Test public void markListRosterIsActiveOnly() throws Exception {
        String dao = main("structured/LearnerDao.java");
        assertTrue(dao.contains("activeClassRosterPage"));
        assertTrue(dao.contains("activeClassRosterCount"));
        int predicates = dao.split(
                "status = 'active' OR status = ''", -1).length - 1;
        assertTrue("both roster queries carry the status predicate",
                predicates >= 2);
        String parity = main("shell/ParityScreens.java");
        assertTrue(parity.contains("activeClassRosterCount(host.accountId"));
        assertTrue(parity.contains("activeClassRosterPage(host.accountId,"));
        String repository = main("parity/ParityRepository.java");
        assertTrue(repository.contains("activeClassRosterPage("));
        assertFalse(repository.contains("learnerDao().classRosterPage("));
    }

    @Test public void wholeClassZeroMarksGuardAndParentFloor()
            throws Exception {
        String repository = main("reports/ReportRepository.java");
        int start = repository.indexOf("public Bundle wholeClass(",
                repository.indexOf("Whole-class set"));
        int end = repository.indexOf("private Bundle build(", start);
        assertTrue(start >= 0 && end > start);
        String block = repository.substring(start, end);
        assertTrue(block.contains("anyMarks"));
        assertTrue(block.contains("recordedMarkCount > 0"));
        assertTrue(block.contains(
                "No marks are recorded for this class in "));
        assertTrue(repository.contains(
                "learnerId.equals(profile.learnerId)) return;"));
    }

    @Test public void printHonoursPageRange() throws Exception {
        String actions = main("reports/ReportFileActions.java");
        assertTrue(actions.contains("selectedPages(ranges, pageCount)"));
        assertTrue(actions.contains("writeSelectedPages(file, selected"));
        assertTrue(actions.contains("callback.onWriteFinished(pages)"));
    }
}
