package com.mukuyujuniorschool.portal.shell;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.mukuyujuniorschool.portal.attendance.AttendanceRegisterView;
import com.mukuyujuniorschool.portal.marks.MarksEntryView;
import org.junit.Test;

/**
 * Portal visual-parity tokens and motion maths (spec sections 1-2):
 * exact hex values, shadow-card tint cycle, per-section beam
 * palettes, level/status tones, motion default.
 */
public final class PortalParityVisualTest {
    @Test public void tokensMatchPortalSpec() {
        assertEquals(0xFF0E2A4A, BrandTokens.NAVY);
        assertEquals(0xFF16385F, BrandTokens.NAVY_LIGHT);
        assertEquals(0xFF9A7430, BrandTokens.BRASS);
        assertEquals(0xFFF3E6C4, BrandTokens.BRASS_SOFT);
        assertEquals(0xFFF4F0E6, BrandTokens.PAPER);
        assertEquals(0xFFFFFCF7, BrandTokens.CARD);
        assertEquals(0xFF1C1915, BrandTokens.INK);
        assertEquals(0xFF6B6258, BrandTokens.MUTED);
        assertEquals(0xFFE3DAC8, BrandTokens.LINE);
        assertEquals(0xFF1F7A4D, BrandTokens.GOOD);
        assertEquals(0xFF9A5410, BrandTokens.WARN);
        assertEquals(0xFF9F2D2D, BrandTokens.BAD);
        assertEquals(0xFF1D4E89, BrandTokens.INFO);
        assertEquals(BrandTokens.PAPER, BrandTokens.ON_NAVY);
        assertTrue(BrandTokens.contrastRatio(
                BrandTokens.ON_NAVY, BrandTokens.NAVY) >= 4.5);
        assertTrue(BrandTokens.contrastRatio(
                BrandTokens.INK, BrandTokens.CARD) >= 4.5);
    }

    @Test public void radiusAndControlHeightMatchPortal() {
        assertEquals(14.4f, PortalUi.RADIUS_MD, 0.001f);
        assertEquals(16f, PortalUi.RADIUS_2XL, 0.001f);
        assertEquals(24f, PortalUi.RADIUS_3XL, 0.001f);
        assertEquals(44, PortalUi.CONTROL_HEIGHT_DP);
    }

    @Test public void cardTintCycleHitsSpecStops() {
        assertEquals(0xFFFFFEFA, PortalBackground.cardTintAt(0f));
        assertEquals(0xFFF1F9FF, PortalBackground.cardTintAt(1f / 3f));
        assertEquals(0xFFFFF7E9, PortalBackground.cardTintAt(2f / 3f));
        assertEquals(PortalBackground.cardTintAt(0f),
                PortalBackground.cardTintAt(1f));
        assertEquals(PortalBackground.cardTintAt(0.25f),
                PortalBackground.cardTintAt(1.25f));
    }

    @Test public void homeBeamPaletteMatchesSpec() {
        int[] home = PortalBackground.paletteFor("home");
        assertEquals(0xFF19C4E7, home[0]);
        assertEquals(0xFFD852CF, home[1]);
        assertEquals(0xFF416CE5, home[2]);
        assertEquals(3, PortalBackground.paletteFor("marks").length);
        assertEquals(3, PortalBackground.paletteFor(null).length);
    }

    @Test public void blendEndpointsAndMidpoint() {
        assertEquals(0xFF000000,
                PortalBackground.blend(0xFF000000, 0xFFFFFFFF, 0f));
        assertEquals(0xFFFFFFFF,
                PortalBackground.blend(0xFF000000, 0xFFFFFFFF, 1f));
        assertEquals(0xFF808080,
                PortalBackground.blend(0xFF000000, 0xFFFFFFFF, 0.5f));
    }

    @Test public void levelAndStatusTonesMatchPortal() {
        assertEquals(BrandTokens.GOOD, MarksEntryView.levelColour("EE1"));
        assertEquals(BrandTokens.INFO, MarksEntryView.levelColour("ME2"));
        assertEquals(BrandTokens.WARN_IN_CARD,
                MarksEntryView.levelColour("AE1"));
        assertEquals(BrandTokens.BAD, MarksEntryView.levelColour("BE2"));
        assertEquals(BrandTokens.GOOD,
                AttendanceRegisterView.statusTint("present"));
        assertEquals(BrandTokens.BAD,
                AttendanceRegisterView.statusTint("absent"));
        assertEquals(BrandTokens.NAVY,
                AttendanceRegisterView.statusTint(null));
    }

    @Test public void animatedBackgroundDefaultsOn() {
        assertTrue(new ShellFlags(true, false).animatedBackground());
        assertTrue(!new ShellFlags(true, false, 1f, false)
                .animatedBackground());
    }
}
