package com.mukuyujuniorschool.portal.reports;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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


    private static ReportCardLayout.Card sizedCard(int subjectCount,
            int examCount, boolean withMarks) throws Exception {
        ReportCalculator.Learner learner = new ReportCalculator.Learner();
        learner.id = "l1";
        learner.fullName = "AMINA TEST";
        learner.admissionNumber = "ADM-001";
        learner.gender = "FEMALE";
        learner.streamName = "NORTH";
        List<ReportCalculator.Subject> subjects =
                new ArrayList<ReportCalculator.Subject>();
        for (int i = 0; i < subjectCount; i++) {
            subjects.add(new ReportCalculator.Subject(
                    "s" + i, "SUBJECT " + (i + 1)));
        }
        List<ReportCalculator.Exam> exams =
                new ArrayList<ReportCalculator.Exam>();
        for (int i = 0; i < examCount; i++) {
            exams.add(new ReportCalculator.Exam("e" + i, "CAT " + (i + 1)));
        }
        List<ReportCalculator.Mark> marks =
                new ArrayList<ReportCalculator.Mark>();
        if (withMarks) {
            for (int i = 0; i < subjectCount; i++) {
                for (int e = 0; e < examCount; e++) {
                    marks.add(new ReportCalculator.Mark(
                            "l1", "s" + i, "e" + e, 70.0, "recorded"));
                }
            }
        }
        ReportCalculator.ClassReport report = ReportCalculator.build(
                subjects, exams, ReportCalculator.seededBands(),
                Collections.singletonList(learner), marks,
                null, null, true, true);
        ReportCardLayout.Card card = new ReportCardLayout.Card();
        card.schoolName = "MUKUYU JUNIOR SCHOOL";
        card.title = "END OF TERM REPORT";
        card.periodLabel = "2026 · TERM 1";
        card.gradeLevel = "7";
        card.streamName = "NORTH";
        card.hasLogo = true;
        card.bands = ReportCalculator.seededBands();
        for (ReportCalculator.Band band : card.bands) {
            card.bandCodes.add(band.code);
        }
        card.classReport = report;
        card.report = report.forLearner("l1");
        return card;
    }

    private static void assertFitsOnePage(List<ReportCardLayout.Op> ops) {
        for (ReportCardLayout.Op op : ops) {
            if (op instanceof ReportCardLayout.Text) {
                ReportCardLayout.Text text = (ReportCardLayout.Text) op;
                assertTrue("text off page: " + text.text + " y=" + text.y,
                        text.y <= 200.01);
            } else if (op instanceof ReportCardLayout.Rect) {
                ReportCardLayout.Rect rect = (ReportCardLayout.Rect) op;
                // Page background is the full 210mm sheet.
                if (rect.w >= 297 && rect.h >= 210) continue;
                assertTrue("rect off page y+h=" + (rect.y + rect.h),
                        rect.y + rect.h <= 206.01);
            }
        }
        String joined = String.join("\n", texts(ops));
        assertTrue(joined.contains("OFFICIAL SCHOOL STAMP"));
        assertTrue(joined.contains("PARENT'S SIGN"));
        assertTrue(joined.contains("TOTAL POINTS"));
    }

    @Test
    public void twelveSubjectsFitOnePage() throws Exception {
        ReportCardSpec.TableFit fit = ReportCardSpec.tableFit(12, 2, true);
        assertTrue(fit.rowHeight < ReportCardSpec.TABLE_ROW_HEIGHT);
        assertTrue(fit.rowFontSize < 6.5);
        // Ordinary cards keep exact online geometry.
        ReportCardSpec.TableFit ordinary =
                ReportCardSpec.tableFit(9, 2, false);
        assertEquals(6.3, ordinary.rowHeight, 0.001);
        assertEquals(1.0, ordinary.footerScale, 0.001);

        ReportCardLayout.Card card = sizedCard(12, 2, true);
        card.footnote = "Attendance 18/20, Conduct Good";
        card.showTeacherInitials = true;
        card.classTeacherInitials = "JMD";
        List<ReportCardLayout.Op> ops = ReportCardLayout.build(card);
        assertFitsOnePage(ops);
        assertTrue(texts(ops).contains("TEACHER INITIALS"));
        assertTrue(texts(ops).contains("JMD"));
    }

    @Test
    public void sixExamsFitOnePageAndColumnsCapped() throws Exception {
        for (int exams : new int[]{1, 2, 6, 10, 20, 40}) {
            List<String> names = new ArrayList<String>();
            for (int i = 0; i < exams; i++) names.add("CAT " + (i + 1));
            for (boolean rank : new boolean[]{false, true}) {
                for (boolean initials : new boolean[]{false, true}) {
                    ReportCardSpec.Columns cols = ReportCardSpec.columns(
                            names, rank, initials);
                    double sum = 0;
                    for (double width : cols.widths) sum += width;
                    assertTrue("exams=" + exams + " sum=" + sum,
                            sum <= 281.001);
                }
            }
        }
        ReportCardLayout.Card card = sizedCard(12, 6, true);
        card.footnote = "Attendance 18/20, Conduct Good";
        card.showTeacherInitials = true;
        card.classTeacherInitials = "JMD";
        assertTrue(ReportCardSpec.tableFit(12, 6, true).footerScale < 1.0);
        assertFitsOnePage(ReportCardLayout.build(card));
    }

    @Test
    public void longNamesShrinkInsteadOfOverflowing() throws Exception {
        ReportCardLayout.Card card = sizedCard(2, 2, true);
        card.schoolName = "MUKUYU JUNIOR SCHOOL AND COMMUNITY "
                + "LEARNING CENTRE OF EXCELLENCE";
        card.report.learner.fullName = "AMINA ACHIENG WANJIKU "
                + "NJERI MUTHONI KAMAU WAIRIMU TESTLEARNER";
        List<ReportCardLayout.Op> ops = ReportCardLayout.build(card);
        ReportCardLayout.Text name = findText(ops, card.schoolName);
        assertTrue(name.sizePt < 16);
        double effective = ReportCardLayout.textWidth(name.text,
                name.font, name.style, name.sizePt)
                + name.charSpaceMm * (name.text.length() - 1);
        assertTrue("school name width " + effective, effective <= 198.01);
        boolean learnerFitted = false;
        for (String text : texts(ops)) {
            if (text.contains("ADMISSION NO:")) {
                learnerFitted = true;
                assertTrue(text.startsWith("AMINA ACHIENG"));
            }
        }
        assertTrue(learnerFitted);
    }

    @Test
    public void missingMarksAreBlankNeverZero() throws Exception {
        ReportCardLayout.Card card = sizedCard(3, 2, false);
        List<ReportCardLayout.Op> ops = ReportCardLayout.build(card);
        String joined = String.join("\n", texts(ops));
        assertFalse(joined.contains("0.00"));
        assertTrue(joined.contains("AVERAGE TOTAL: —"));
        assertFitsOnePage(ops);
    }

    @Test
    public void emptyLetterheadLinesSuppressed() throws Exception {
        ReportCardLayout.Card card = sizedCard(2, 2, true);
        card.poBox = "";
        card.vision = "  ";
        card.mission = null;
        card.motto = "";
        String joined = String.join("\n",
                texts(ReportCardLayout.build(card)));
        assertFalse(joined.contains("P.O. BOX"));
        assertFalse(joined.contains("VISION:"));
        assertFalse(joined.contains("MISSION:"));
        assertFalse(joined.contains("MOTTO:"));
    }

    @Test
    public void attendanceFootnoteAndInitialsHelpers() {
        assertEquals("Attendance 18/20, Conduct Good",
                ReportCardLayout.attendanceFootnote(18, 20, "Good"));
        assertEquals("Attendance 18/20",
                ReportCardLayout.attendanceFootnote(18, 20, ""));
        assertEquals("Conduct Fair",
                ReportCardLayout.attendanceFootnote(null, null, "Fair"));
        assertEquals("",
                ReportCardLayout.attendanceFootnote(null, 20, null));
        assertEquals("JMD",
                ReportCardLayout.initialsFromName("Mrs Jane Mary Doe"));
        assertEquals("J.D.", ReportCardLayout.initialsFromName("J.D."));
        assertEquals("", ReportCardLayout.initialsFromName("  "));
        assertEquals("", ReportCardLayout.initialsFromName(null));
    }

    @Test
    public void cardForPopulatesCustomRemarksAttendanceInitials()
            throws Exception {
        ReportCalculator.Learner learner = new ReportCalculator.Learner();
        learner.id = "l1";
        learner.fullName = "AMINA TEST";
        learner.admissionNumber = "ADM-001";
        learner.gender = "FEMALE";
        learner.streamName = "NORTH";
        java.util.Map<String, String> remarks =
                new java.util.HashMap<String, String>();
        remarks.put("l1|maths", "Custom maths praise");
        java.util.Map<String, String[]> notes =
                new java.util.HashMap<String, String[]>();
        notes.put("l1", new String[]{"Class custom note",
                "Head custom note", "18", "20", "Good"});
        ReportCalculator.ClassReport report = ReportCalculator.build(
                Arrays.asList(
                        new ReportCalculator.Subject("maths", "MATHEMATICS"),
                        new ReportCalculator.Subject("eng", "ENGLISH")),
                Arrays.asList(new ReportCalculator.Exam("cat1", "CAT 1")),
                ReportCalculator.seededBands(),
                Collections.singletonList(learner),
                Arrays.asList(
                        new ReportCalculator.Mark(
                                "l1", "maths", "cat1", 80.0, "recorded"),
                        new ReportCalculator.Mark(
                                "l1", "eng", "cat1", 90.0, "recorded")),
                remarks, notes, true, true);
        ReportRepository.Bundle bundle = new ReportRepository.Bundle();
        bundle.report = report;
        bundle.bands = ReportCalculator.seededBands();
        bundle.periodLabel = "2026 · TERM 1";
        bundle.gradeLevel = "7";
        bundle.generatedAtLabel = "21 Dec 2026, 19:26";
        bundle.branding.schoolName = "MUKUYU JUNIOR SCHOOL";
        bundle.branding.classTeacherLabel = "Mrs Jane Mary Doe";
        bundle.branding.showCustomRemarks = true;
        bundle.branding.showAttendance = true;
        bundle.branding.showTeacherInitials = true;
        ReportCalculator.LearnerReport learnerReport =
                report.forLearner("l1");
        bundle.toRender.add(learnerReport);

        ReportCardLayout.Card card = ReportPdfWriter.cardFor(
                bundle, learnerReport, true);
        assertTrue(card.showCustomRemarks);
        assertEquals("JMD", card.classTeacherInitials);
        assertTrue(card.showTeacherInitials);
        assertEquals("Attendance 18/20, Conduct Good, Class custom note",
                card.footnote);
        String joined = String.join("\n",
                texts(ReportCardLayout.build(card)));
        assertTrue(joined.contains("Custom maths praise"));
        assertTrue(joined.contains("Class custom note"));
        assertTrue(joined.contains("Head custom note"));
        assertTrue(joined.contains(
                "Attendance 18/20, Conduct Good, Class custom note"
                        + " · Generated "
                        + "21 Dec 2026, 19:26"));
        assertTrue(joined.contains("TEACHER INITIALS"));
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
