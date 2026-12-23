package com.mukuyujuniorschool.portal.marks;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public final class MarksImportParserTest {
    private static List<MarksImportParser.RosterEntry> roster() {
        return Arrays.asList(
                new MarksImportParser.RosterEntry("l1", "AMINA TEST", "ADM001"),
                new MarksImportParser.RosterEntry("l2", "BRIAN TEST", "ADM002"),
                new MarksImportParser.RosterEntry("l3", "ALEX TEST", "ADM003"),
                new MarksImportParser.RosterEntry("l4", "ALEX TEST", "ADM004"));
    }

    @Test
    public void matchesAdmissionAndNameWithHeader() {
        MarksImportParser.Result result = MarksImportParser.parse(
                "Admission no.,Score\nadm001,43\nBrian Test,30/70", roster());
        assertTrue(result.errors.toString(), result.ok());
        assertEquals(2, result.entries.size());
        assertEquals("l1", result.entries.get(0).learnerId);
        assertEquals("30/70", result.entries.get(1).scoreText);
    }

    @Test
    public void blankScoreIsMissingSkippedNeverZero() {
        MarksImportParser.Result result = MarksImportParser.parse(
                "ADM001,\nADM002,55", roster());
        assertTrue(result.errors.toString(), result.ok());
        assertEquals(1, result.entries.size());
        assertEquals(1, result.skippedMissing);
        assertEquals("l2", result.entries.get(0).learnerId);
    }

    @Test
    public void recordedZeroImportsAsZero() {
        MarksImportParser.Result result = MarksImportParser.parse(
                "ADM001,0", roster());
        assertTrue(result.ok());
        assertEquals("0", result.entries.get(0).scoreText);
    }

    @Test
    public void unknownAndAmbiguousFailClosed() {
        MarksImportParser.Result unknown = MarksImportParser.parse(
                "ADM999,50", roster());
        assertFalse(unknown.ok());
        assertTrue(unknown.errors.get(0).contains("Line 1"));

        MarksImportParser.Result ambiguous = MarksImportParser.parse(
                "Alex Test,50", roster());
        assertFalse(ambiguous.ok());
        // Admission still disambiguates the same learners.
        assertTrue(MarksImportParser.parse("ADM003,50", roster()).ok());
    }

    @Test
    public void duplicateAdmissionFailsClosed() {
        List<MarksImportParser.RosterEntry> dupRoster = Arrays.asList(
                new MarksImportParser.RosterEntry("l1", "AMINA TEST", "ADM001"),
                new MarksImportParser.RosterEntry("l2", "BRIAN TEST", "adm001"));
        assertFalse(MarksImportParser.parse("ADM001,50", dupRoster).ok());
    }

    @Test
    public void outOfRangeAndFormulaAndDuplicateFailClosed() {
        assertFalse(MarksImportParser.parse("ADM001,101", roster()).ok());
        assertFalse(MarksImportParser.parse("ADM001,80/70", roster()).ok());
        assertFalse(MarksImportParser.parse("ADM001,=SUM(A1:A2)",
                roster()).ok());
        assertFalse(MarksImportParser.parse("=ADM001,50", roster()).ok());
        MarksImportParser.Result dup = MarksImportParser.parse(
                "ADM001,50\nAmina Test,60", roster());
        assertFalse(dup.ok());
        assertTrue(dup.errors.get(0).contains("twice"));
    }

    @Test
    public void fractionScoresConvertToPercentage() {
        assertEquals(42.857, MarksCalculator.parseScore("30/70"), 0.001);
        assertEquals(56.25, MarksCalculator.parseScore("45/80"), 0.001);
        assertEquals(100.0, MarksCalculator.parseScore("70/70"), 0.001);
        assertEquals(0.0, MarksCalculator.parseScore("0/70"), 0.001);
    }

    @Test
    public void invalidFractionsRejected() {
        String[] bad = {"80/70", "30/0", "30/-70", "-5/70", "a/70",
                "30/b", "30/70/2", "NaN", "Infinity", "-1"};
        for (String text : bad) {
            try {
                MarksCalculator.parseScore(text);
                fail("expected rejection for " + text);
            } catch (IllegalArgumentException expected) {
                // expected
            }
        }
    }

    @Test
    public void duplicateAdmissionFailsClosed() {
        java.util.List<MarksImportParser.RosterEntry> dup =
                java.util.Arrays.asList(
                        new MarksImportParser.RosterEntry(
                                "l1", "AMINA TEST", "ADM001"),
                        new MarksImportParser.RosterEntry(
                                "l2", "BRIAN TEST", "adm001"));
        assertFalse(MarksImportParser.parse("ADM001,50", dup).ok());
    }
}
