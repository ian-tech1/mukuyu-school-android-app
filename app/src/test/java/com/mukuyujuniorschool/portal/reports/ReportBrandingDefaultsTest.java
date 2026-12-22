package com.mukuyujuniorschool.portal.reports;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Website flag defaults + footnote gating (audit section 4.1). */
public final class ReportBrandingDefaultsTest {
    @Test
    public void brandingDefaultsMatchWebsiteNullSemantics() {
        ReportRepository.Branding branding = new ReportRepository.Branding();
        assertFalse(branding.showRemarks);
        assertFalse(branding.showPositions);
        assertFalse(branding.showChart);
        assertFalse(branding.showSubjectRank);
        assertFalse(branding.showTeacherInitials);
        assertFalse(branding.showSubjectTeacherInitials);
        assertTrue(branding.showMarkLevels);
        assertFalse(branding.showMarkPoints);
        assertFalse(branding.showSubjectSpotlight);
        assertFalse(branding.showPreviousTerm);
        assertFalse(branding.showAttendance);
        assertFalse(branding.showCustomRemarks);
        assertTrue(branding.underlineCatPositions);
        assertEquals(2, branding.reportExamCount);
    }

    @Test
    public void footnotePartsGateOnFlags() {
        ReportRepository.Bundle bundle = new ReportRepository.Bundle();
        ReportCalculator.LearnerReport learner =
                new ReportCalculator.LearnerReport();
        learner.learner = new ReportCalculator.Learner();
        learner.learner.id = "l1";
        learner.avgMean = 60.0;
        learner.daysPresent = 18;
        learner.daysExpected = 20;
        learner.conduct = "Good";
        learner.classTeacherNote = "Keep it up";
        ReportCalculator.SubjectResult maths =
                new ReportCalculator.SubjectResult();
        maths.subject = new ReportCalculator.Subject("s1", "Maths");
        maths.average = 80.0;
        ReportCalculator.SubjectResult english =
                new ReportCalculator.SubjectResult();
        english.subject = new ReportCalculator.Subject("s2", "English");
        english.average = 40.0;
        learner.subjects.add(maths);
        learner.subjects.add(english);
        bundle.report = new ReportCalculator.ClassReport();
        bundle.branding.previousMeanByLearner.put("l1", 55.0);

        // All flags off: no footnote, custom remarks off.
        ReportCardLayout.Card card =
                ReportPdfWriter.cardFor(bundle, learner, false);
        assertEquals("", card.footnote);
        assertFalse(card.showCustomRemarks);
        assertFalse(card.showQr);

        bundle.branding.showSubjectSpotlight = true;
        bundle.branding.showPreviousTerm = true;
        bundle.branding.showAttendance = true;
        bundle.branding.showCustomRemarks = true;
        card = ReportPdfWriter.cardFor(bundle, learner, false);
        assertTrue(card.footnote.contains("Best subject: Maths (80)"));
        assertTrue(card.footnote.contains("Needs attention: English (40)"));
        assertTrue(card.footnote.contains("Previous term mean 55.00 (+5.00)"));
        assertTrue(card.footnote.contains(
                "Attendance 18/20, Conduct Good, Keep it up"));
        assertTrue(card.showCustomRemarks);
    }

    @Test
    public void termAndLevelColours() {
        ReportRepository.Branding branding = new ReportRepository.Branding();
        branding.term1Color = "#111111";
        branding.term2Color = "#222222";
        branding.term3Color = "#333333";
        branding.termSort = 2;
        assertEquals("#222222", ReportPdfWriter.termColorHex(branding));
        branding.termSort = 0;
        branding.termId = "t1";
        assertEquals("#111111", ReportPdfWriter.termColorHex(branding));
        branding.termId = "other";
        assertEquals("#333333", ReportPdfWriter.termColorHex(branding));

        java.util.Map<String, Integer> colours =
                ReportPdfWriter.parseLevelColors(
                        "{\"EE1\":\"#be123c\",\"bad\":\"red\","
                                + "\"ME1\":\"#047857\"}");
        assertEquals(Integer.valueOf(0xbe123c), colours.get("EE1"));
        assertEquals(Integer.valueOf(0x047857), colours.get("ME1"));
        assertFalse(colours.containsKey("BAD"));
        assertTrue(ReportPdfWriter.parseLevelColors("not json").isEmpty());
        assertTrue(ReportPdfWriter.parseLevelColors(null).isEmpty());
    }

    @Test
    public void attendanceFootnoteFractionOnly() {
        assertEquals("Attendance 18/20, Conduct Good",
                ReportCardLayout.attendanceFootnote(18, 20, "Good"));
        assertEquals("", ReportCardLayout.attendanceFootnote(
                null, null, null, null));
        assertEquals("Attendance —/20",
                ReportCardLayout.attendanceFootnote(null, 20, null, null));
    }
}
