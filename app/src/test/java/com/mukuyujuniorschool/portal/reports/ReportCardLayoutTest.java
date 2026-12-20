package com.mukuyujuniorschool.portal.reports;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Pins the offline card to the online spec
 * (mukuyujs report-card-pdf-layout.ts REPORT_CARD_SPEC / pdf.ts
 * drawReport): geometry, column widths, colours and the exact
 * summary/position strings.
 */
public final class ReportCardLayoutTest {

    private static ReportCardLayout.Card fixtureCard() throws Exception {
        ReportCalculator.Learner learner = new ReportCalculator.Learner();
        learner.id = "l1";
        learner.fullName = "AMINA TEST";
        learner.admissionNumber = "ADM-001";
        learner.gender = "FEMALE";
        learner.gradeId = "g7";
        learner.gradeName = "Grade 7";
        learner.streamId = "st1";
        learner.streamName = "NORTH";
        List<ReportCalculator.Subject> subjects = Arrays.asList(
                new ReportCalculator.Subject("maths", "MATHEMATICS"),
                new ReportCalculator.Subject("eng", "ENGLISH"));
        List<ReportCalculator.Exam> exams = Arrays.asList(
                new ReportCalculator.Exam("cat1", "CAT 1"),
                new ReportCalculator.Exam("cat2", "CAT 2"));
        ReportCalculator.ClassReport report = ReportCalculator.build(
                subjects, exams, ReportCalculator.seededBands(),
                Collections.singletonList(learner),
                Arrays.asList(
                        new ReportCalculator.Mark("l1", "maths", "cat1", 80.0, "recorded"),
                        new ReportCalculator.Mark("l1", "maths", "cat2", 60.0, "recorded"),
                        new ReportCalculator.Mark("l1", "eng", "cat1", 90.0, "recorded")),
                null, null, true, true);
        ReportCardLayout.Card card = new ReportCardLayout.Card();
        card.schoolName = "MUKUYU JUNIOR SCHOOL";
        card.poBox = "32 - 50108 LUGARI";
        card.vision = "VISION TEXT";
        card.mission = "MISSION TEXT";
        card.motto = "MOTTO TEXT";
        card.title = "END OF TERM REPORT";
        card.periodLabel = "2026 · TERM 1";
        card.closingDate = "2026-04-01";
        card.openingDate = "2026-04-20";
        card.gradeLevel = "7";
        card.streamName = "NORTH";
        card.hasLogo = true;
        card.bands = ReportCalculator.seededBands();
        for (ReportCalculator.Band band : card.bands) {
            card.bandCodes.add(band.code);
        }
        card.subjectShortNames = Arrays.asList("MATH", "ENG");
        card.classReport = report;
        card.report = report.forLearner("l1");
        return card;
    }

    private static List<String> texts(List<ReportCardLayout.Op> ops) {
        List<String> out = new ArrayList<String>();
        for (ReportCardLayout.Op op : ops) {
            if (op instanceof ReportCardLayout.Text) {
                out.add(((ReportCardLayout.Text) op).text);
            }
        }
        return out;
    }

    private static ReportCardLayout.Text findText(
            List<ReportCardLayout.Op> ops, String exact) {
        for (ReportCardLayout.Op op : ops) {
            if (op instanceof ReportCardLayout.Text
                    && exact.equals(((ReportCardLayout.Text) op).text)) {
                return (ReportCardLayout.Text) op;
            }
        }
        return null;
    }

    @Test
    public void columnWidthsMatchOnlineSpec() {
        ReportCardSpec.Columns cols = ReportCardSpec.columns(
                Arrays.asList("CAT 1", "CAT 2"), false, false);
        assertEquals("[SUBJECT, CAT 1, CAT 2, AVG, POINTS, LEVEL, REMARKS]",
                Arrays.toString(cols.headers));
        double[] expected = {58, 30, 30, 14, 14, 15, 120};
        assertEquals(expected.length, cols.widths.length);
        double sum = 0;
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], cols.widths[i], 0.001);
            sum += cols.widths[i];
        }
        assertEquals(281, sum, 0.001);
    }

    @Test
    public void levelColoursMatchOnlinePalette() {
        List<String> codes = Arrays.asList(
                "EE1", "EE2", "ME1", "ME2", "AE1", "AE2", "BE1", "BE2");
        // Sorted codes: AE1, AE2, BE1, BE2, EE1, EE2, ME1, ME2 ->
        // palette[0]=#be123c for AE1, palette[5]=#0369a1 for EE2.
        assertEquals(0xBE123C, ReportCardSpec.levelColor("AE1", codes));
        assertEquals(0x0369A1, ReportCardSpec.levelColor("EE2", codes));
    }

    @Test
    public void cardGeometryAndStringsMatchOnline() throws Exception {
        List<ReportCardLayout.Op> ops =
                ReportCardLayout.build(fixtureCard());
        // Page background + border are the first ops, exact mm.
        ReportCardLayout.Rect bg = (ReportCardLayout.Rect) ops.get(0);
        assertEquals(297, bg.w, 0.001);
        assertEquals(210, bg.h, 0.001);
        assertEquals(ReportCardSpec.PAPER, bg.fill);
        ReportCardLayout.Rect border = (ReportCardLayout.Rect) ops.get(1);
        assertEquals(4, border.x, 0.001);
        assertEquals(289, border.w, 0.001);
        assertEquals(202, border.h, 0.001);

        List<String> all = texts(ops);
        String joined = String.join("\n", all);
        assertTrue(joined.contains("MUKUYU JUNIOR SCHOOL"));
        assertTrue(joined.contains("P.O. BOX 32 - 50108 LUGARI"));
        assertTrue(joined.contains("VISION: VISION TEXT"));
        assertTrue(joined.contains("MOTTO: MOTTO TEXT"));
        assertTrue(joined.contains("END OF TERM REPORT"));
        assertTrue(joined.contains("2026 · TERM 1"));
        assertTrue(joined.contains("AMINA TEST  |  ADMISSION NO: ADM-001"));
        assertTrue(joined.contains("GENDER:  FEMALE"));
        assertTrue(joined.contains("GRADE:  7"));
        assertTrue(joined.contains("STREAM:  NORTH"));
        assertTrue(joined.contains("CLOSING DATE:   2026-04-01"));
        assertTrue(joined.contains("OPENING DATE:   2026-04-20"));
        assertTrue(joined.contains("OFFICIAL SCHOOL STAMP"));
        assertTrue(joined.contains("PARENT'S SIGN  ______________________________"));
        assertTrue(joined.contains("HEADTEACHER /"));
        assertTrue(joined.contains("CLASS TEACHER'S NAME"));
        // Table values: maths avg 70.00 ME1 6pts, english 90.00 EE1 8pts.
        assertTrue(joined.contains("70.00"));
        assertTrue(joined.contains("90.00"));
        assertTrue(joined.contains("ME1"));
        assertTrue(joined.contains("EE1"));
        // Exam mark segment for 80 -> EE2 level segment present.
        assertTrue(joined.contains("EE2"));
        // Summary lines (numbers are separate emphasized segments, so
        // check the label fragments and totals).
        assertTrue(joined.contains(" TOTAL: "));
        assertTrue(joined.contains("170"));
        assertTrue(joined.contains("AVERAGE TOTAL: "));
        assertTrue(joined.contains("160.00"));
        assertTrue(joined.contains("80.00"));
        assertTrue(joined.contains("OVERALL POSITION: "));
        assertTrue(joined.contains("TOTAL POINTS"));
        assertTrue(joined.contains("14"));
        // Stream/gender position lines.
        assertTrue(joined.contains(" NORTH CAT "));
        assertTrue(joined.contains(" GIRLS CAT "));

        // School name: times bold 16pt centred at 148.5, y=12.
        ReportCardLayout.Text name = findText(ops, "MUKUYU JUNIOR SCHOOL");
        assertEquals("times", name.font);
        assertEquals("bold", name.style);
        assertEquals(16, name.sizePt, 0.001);
        assertEquals(148.5, name.x, 0.001);
        assertEquals(12, name.y, 0.001);
        assertEquals("center", name.align);
        // Table header baseline y = 88 + 4.1.
        ReportCardLayout.Text subject = findText(ops, "SUBJECT");
        assertEquals(92.1, subject.y, 0.001);
        assertEquals(9.2, subject.x, 0.001);
    }

    @Test
    public void textWidthMatchesJsPdfMetrics() {
        // jsPDF helvetica bold 6.5pt "TEACHER INITIALS" fits 26-2.2mm
        // (pinned online in report-card-pdf-layout.test.ts).
        double w = ReportCardLayout.textWidth(
                "TEACHER INITIALS", "helvetica", "bold", 6.5);
        assertTrue(w <= 23.8);
        assertTrue(w > 20);
    }
}
