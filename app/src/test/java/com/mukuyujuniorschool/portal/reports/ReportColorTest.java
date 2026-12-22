package com.mukuyujuniorschool.portal.reports;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

/**
 * Report colour validation (master parity slice F): portal
 * normalizeReportCardColor accepts only exact "#RRGGBB"; anything
 * else falls back. Preview and PDF share cardFor + drawOps, so the
 * fallback is identical on screen and on paper. Colours are
 * 0xRRGGBB with no alpha byte (layout -1 = none sentinel; drawOps
 * ORs in opaque alpha when painting).
 */
public final class ReportColorTest {

    private static final int FALLBACK = 0x1D4ED8;

    @Test
    public void validHexColoursParseWithoutAlpha() {
        assertEquals(0xA1B2C3,
                ReportPdfWriter.color("#A1B2C3", FALLBACK));
        assertEquals(0xA1B2C3,
                ReportPdfWriter.color("#a1b2c3", FALLBACK));
        assertEquals(0x010203,
                ReportPdfWriter.color("#010203", FALLBACK));
        // Black is a real colour, not the fallback and not "none".
        assertEquals(0, ReportPdfWriter.color("#000000", FALLBACK));
        assertEquals(0xFFFFFF,
                ReportPdfWriter.color("#FFFFFF", FALLBACK));
    }

    @Test
    public void invalidColoursFallBackExactlyLikePortal() {
        String[] invalid = {
                null, "", "red", "not-a-color",
                "A1B2C3",          // missing '#'
                " #112233",        // leading space (portal rejects)
                "#112233 ",        // trailing space
                "#12ab",           // short
                "#1234567",        // long
                "#12345g",         // non-hex
                "#+12345",         // signed (old parseInt bug)
                "#-12345",         // signed negative (old bug)
                "#11223", "#", "##11223",
        };
        for (String raw : invalid) {
            assertEquals("raw=" + raw, FALLBACK,
                    ReportPdfWriter.color(raw, FALLBACK));
        }
    }

    @Test
    public void cardForAppliesFallbacksForPreviewAndPdf() {
        ReportRepository.Bundle bundle = new ReportRepository.Bundle();
        bundle.report = new ReportCalculator.ClassReport();
        bundle.branding.reportMarksColor = "#AABBCC";
        bundle.branding.reportTotalMarksColor = " #112233";
        bundle.branding.reportPointsColor = null;
        bundle.branding.reportLevelsColor = "#12ab";
        bundle.branding.reportPositionColor = "#0E2A4A";
        bundle.branding.reportCatPositionColor = "bogus";
        ReportCalculator.LearnerReport learner =
                new ReportCalculator.LearnerReport();
        learner.learner = new ReportCalculator.Learner();
        learner.learner.id = "l1";
        ReportCardLayout.Card card =
                ReportPdfWriter.cardFor(bundle, learner, false);
        assertEquals(0xAABBCC, card.colorMarks);
        assertEquals(ReportCardSpec.COLOR_TOTAL_MARKS,
                card.colorTotalMarks);
        assertEquals(ReportCardSpec.COLOR_POINTS, card.colorPoints);
        assertEquals(ReportCardSpec.COLOR_LEVELS, card.colorLevels);
        assertEquals(0x0E2A4A, card.colorPositions);
        // CAT positions fall back to the (validated) positions colour.
        assertEquals(card.colorPositions, card.colorCatPositions);
    }
}
