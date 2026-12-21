package com.mukuyujuniorschool.portal.learners;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class LearnerImportParserTest {
    @Test
    public void parsesSpreadsheetPasteWithHeader() {
        LearnerImportParser.Result result = LearnerImportParser.parse(
                "Full name\tGender\tAdmission no.\tRoll\n"
                        + "Amina Test\tFEMALE\tadm001\t3\n"
                        + "Brian Test\tM\t\t4.0\n");
        assertTrue(result.errors.toString(), result.ok());
        assertEquals(2, result.rows.size());
        assertEquals("AMINA TEST", result.rows.get(0).fullName);
        assertEquals("ADM001", result.rows.get(0).admissionNumber);
        assertEquals(Integer.valueOf(3), result.rows.get(0).roll);
        assertEquals("MALE", result.rows.get(1).gender);
        assertNull(result.rows.get(1).admissionNumber);
        assertEquals(Integer.valueOf(4), result.rows.get(1).roll);
    }

    @Test
    public void parsesCsvQuotedAndReorderedHeader() {
        LearnerImportParser.Result result = LearnerImportParser.parse(
                "Roll,Name,Sex\n"
                        + "1,\"Test, Amina\",Girl\n");
        assertTrue(result.errors.toString(), result.ok());
        assertEquals("TEST, AMINA", result.rows.get(0).fullName);
        assertEquals("FEMALE", result.rows.get(0).gender);
        assertEquals(Integer.valueOf(1), result.rows.get(0).roll);
    }

    @Test
    public void positionalRowsWithoutHeader() {
        LearnerImportParser.Result result = LearnerImportParser.parse(
                "Amina Test,FEMALE\nBrian Test,MALE,ADM002,2");
        assertTrue(result.errors.toString(), result.ok());
        assertEquals(2, result.rows.size());
        assertNull(result.rows.get(0).roll);
    }

    @Test
    public void badGenderNamesLineAndImportsNothing() {
        LearnerImportParser.Result result = LearnerImportParser.parse(
                "Amina Test,FEMALE\nBrian Test,UNKNOWN");
        assertFalse(result.ok());
        assertEquals(1, result.errors.size());
        assertTrue(result.errors.get(0).contains("Line 2"));
        assertTrue(result.errors.get(0).contains("MALE or FEMALE"));
    }

    @Test
    public void duplicatesInsidePasteAreErrors() {
        LearnerImportParser.Result dupName = LearnerImportParser.parse(
                "Amina Test,FEMALE\n  amina   test ,FEMALE");
        assertFalse(dupName.ok());
        assertTrue(dupName.errors.get(0).contains("twice"));

        LearnerImportParser.Result dupAdmission = LearnerImportParser.parse(
                "Amina Test,FEMALE,ADM001\nBrian Test,MALE,adm001");
        assertFalse(dupAdmission.ok());

        LearnerImportParser.Result dupRoll = LearnerImportParser.parse(
                "Amina Test,FEMALE,,1\nBrian Test,MALE,,1");
        assertFalse(dupRoll.ok());
    }

    @Test
    public void sameNameDifferentGenderIsNotDuplicate() {
        LearnerImportParser.Result result = LearnerImportParser.parse(
                "Alex Test,FEMALE\nAlex Test,MALE");
        assertTrue(result.errors.toString(), result.ok());
    }

    @Test
    public void formulaCellsRejected() {
        LearnerImportParser.Result result = LearnerImportParser.parse(
                "=HYPERLINK(\"x\"),FEMALE\nBrian Test,MALE,+254700000000");
        assertFalse(result.ok());
        assertEquals(2, result.errors.size());
    }

    @Test
    public void emptyAndOversizedPastesFailClosed() {
        assertFalse(LearnerImportParser.parse("  \n ").ok());
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < LearnerImportParser.MAX_ROWS + 5; i++) {
            big.append("Learner ").append(i).append(",MALE,,")
                    .append(i + 1).append("\n");
        }
        LearnerImportParser.Result result =
                LearnerImportParser.parse(big.toString());
        assertFalse(result.ok());
        assertTrue(result.errors.get(0).contains("limited"));
    }

    @Test
    public void admissionWithSpacesRejected() {
        LearnerImportParser.Result result = LearnerImportParser.parse(
                "Amina Test,FEMALE,ADM 001");
        assertFalse(result.ok());
    }
}
