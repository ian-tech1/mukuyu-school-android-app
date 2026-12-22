package com.mukuyujuniorschool.portal.shell;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

/**
 * Colour palette theming (parity8 slice A): Original is
 * byte-identical to the shipped navy/brass tokens, every
 * palette keeps WCAG AA contrast for its text pairs, applying
 * a palette rewrites the themed BrandTokens (and only those),
 * the animated-background scenes crossfade without jumps, and
 * the portal dialog width fits 360/390/412dp phones.
 */
public final class PortalPaletteTest {

    @After public void restoreOriginal() {
        // Themed tokens are process-wide; never leak a palette
        // into another test class.
        PortalPalette.DEFAULT.apply();
    }

    @Test public void originalPaletteIsShippedTokensExactly() {
        PortalPalette p = PortalPalette.DEFAULT;
        assertEquals(0xFF0E2A4A, p.primary);
        assertEquals(0xFF16385F, p.primaryLight);
        assertEquals(0xFF102B49, p.heading);
        assertEquals(0xFF9A7430, p.accent);
        assertEquals(0xFFF3E6C4, p.accentSoft);
        assertEquals(0xFFF4F0E6, p.paper);
        assertEquals(0xFFFFFCF7, p.card);
        assertEquals(0xFF1C1915, p.ink);
        assertEquals(0xFF6B6258, p.muted);
        assertEquals(0xFF625B53, p.mutedInCard);
        assertEquals(0xFF777066, p.placeholder);
        assertEquals(0xFFE3DAC8, p.line);
        assertEquals(0xFF1D4E89, p.info);
        assertEquals(0xFF071225, p.cosmic);
        assertEquals(0xFF1B4774, p.heroMid);
        assertEquals(0xFF2E7182, p.heroEnd);
        assertEquals(0x78FFE296, p.drawerActiveBorder);
        assertEquals(0xFFF4C96B, p.drawerActiveBar);
        p.apply();
        assertEquals(p.primary, BrandTokens.NAVY);
        assertEquals(p.paper, BrandTokens.PAPER);
        assertEquals(p.paper, BrandTokens.ON_NAVY);
        assertSame(p, PortalPalette.current());
    }

    @Test public void paletteMenuOrderAndKeyFallback() {
        assertEquals(4, PortalPalette.ALL.length);
        assertSame(PortalPalette.DEFAULT, PortalPalette.ALL[0]);
        assertSame(PortalPalette.FOREST, PortalPalette.fromKey("forest"));
        assertSame(PortalPalette.ROYAL, PortalPalette.fromKey("royal"));
        assertSame(PortalPalette.BURGUNDY,
                PortalPalette.fromKey("burgundy"));
        assertSame(PortalPalette.DEFAULT, PortalPalette.fromKey(null));
        assertSame(PortalPalette.DEFAULT, PortalPalette.fromKey(""));
        assertSame(PortalPalette.DEFAULT,
                PortalPalette.fromKey("not-a-palette"));
        assertEquals("native_shell_colour_palette",
                PortalPalette.KEY_PALETTE);
    }

    @Test public void everyPaletteKeepsAaTextContrast() {
        for (PortalPalette p : PortalPalette.ALL) {
            String name = p.key;
            assertTrue(name + " paper on primary",
                    BrandTokens.contrastRatio(p.paper, p.primary) >= 4.5);
            assertTrue(name + " paper on primaryLight",
                    BrandTokens.contrastRatio(p.paper, p.primaryLight)
                            >= 4.5);
            assertTrue(name + " ink on card",
                    BrandTokens.contrastRatio(p.ink, p.card) >= 4.5);
            assertTrue(name + " ink on paper",
                    BrandTokens.contrastRatio(p.ink, p.paper) >= 4.5);
            assertTrue(name + " heading on card",
                    BrandTokens.contrastRatio(p.heading, p.card) >= 4.5);
            assertTrue(name + " primary on card",
                    BrandTokens.contrastRatio(p.primary, p.card) >= 4.5);
            assertTrue(name + " primary on accentSoft (badge)",
                    BrandTokens.contrastRatio(p.primary, p.accentSoft)
                            >= 4.5);
            assertTrue(name + " muted on card",
                    BrandTokens.contrastRatio(p.muted, p.card) >= 4.5);
            assertTrue(name + " mutedInCard on card",
                    BrandTokens.contrastRatio(p.mutedInCard, p.card)
                            >= 4.5);
            assertTrue(name + " info on card (links/dialog buttons)",
                    BrandTokens.contrastRatio(p.info, p.card) >= 4.5);
            // Eyebrow accent: Original brass is the portal's exact
            // hex (4.17 on card, bold 12sp); the derived palettes
            // use a darker gold that clears AA outright.
            double eyebrow = BrandTokens.contrastRatio(p.accent, p.card);
            assertTrue(name + " accent eyebrow on card: " + eyebrow,
                    p.isDefault() ? eyebrow >= 4.0 : eyebrow >= 4.5);
        }
    }

    @Test public void applyRethemesThemedTokensOnly() {
        int good = BrandTokens.GOOD;
        int warn = BrandTokens.WARN;
        int bad = BrandTokens.BAD;
        PortalPalette.FOREST.apply();
        assertEquals(PortalPalette.FOREST.primary, BrandTokens.NAVY);
        assertEquals(PortalPalette.FOREST.accent, BrandTokens.BRASS);
        assertEquals(PortalPalette.FOREST.paper, BrandTokens.PAPER);
        assertEquals(PortalPalette.FOREST.card, BrandTokens.CARD);
        assertEquals(PortalPalette.FOREST.line, BrandTokens.LINE);
        assertEquals(PortalPalette.FOREST.info, BrandTokens.INFO);
        assertEquals(PortalPalette.FOREST.paper, BrandTokens.ON_NAVY);
        assertEquals(PortalPalette.FOREST.cosmic, BrandTokens.COSMIC);
        assertEquals(PortalPalette.FOREST.heroMid, BrandTokens.HERO_MID);
        assertEquals(PortalPalette.FOREST.drawerActiveBar,
                BrandTokens.DRAWER_ACTIVE_BAR);
        assertSame(PortalPalette.FOREST, PortalPalette.current());
        // Semantic status colours never move with the palette.
        assertEquals(good, BrandTokens.GOOD);
        assertEquals(warn, BrandTokens.WARN);
        assertEquals(bad, BrandTokens.BAD);
        // Each non-default palette is visibly distinct.
        assertNotEquals(PortalPalette.FOREST.primary,
                PortalPalette.ROYAL.primary);
        assertNotEquals(PortalPalette.ROYAL.primary,
                PortalPalette.BURGUNDY.primary);
        assertNotEquals(PortalPalette.DEFAULT.paper,
                PortalPalette.ROYAL.paper);
    }

    @Test public void backgroundScenesCrossfadeAndWrap() {
        assertEquals(18, PortalBackground.SCENE_COUNT);
        assertEquals(30000L, PortalBackground.SCENE_MS);
        int[] atZero = PortalBackground.sceneStopsAt(0f);
        assertEquals(0xFF2B3A55, atZero[0]);
        assertEquals(0xFF5B5F97, atZero[1]);
        assertEquals(0xFF9A7BB8, atZero[2]);
        int[] wrapped = PortalBackground.sceneStopsAt(1f);
        assertEquals(atZero[0], wrapped[0]);
        assertEquals(atZero[1], wrapped[1]);
        assertEquals(atZero[2], wrapped[2]);
        // Mid-scene stops sit between neighbouring scenes (no jump):
        // every channel of the crossfade is bracketed by its ends.
        float slot = 1f / PortalBackground.SCENE_COUNT;
        int[] mid = PortalBackground.sceneStopsAt(slot / 2f);
        int[] next = PortalBackground.sceneStopsAt(slot);
        for (int stop = 0; stop < 3; stop++) {
            for (int shift = 16; shift >= 0; shift -= 8) {
                int lo = Math.min((atZero[stop] >> shift) & 0xFF,
                        (next[stop] >> shift) & 0xFF);
                int hi = Math.max((atZero[stop] >> shift) & 0xFF,
                        (next[stop] >> shift) & 0xFF);
                int value = (mid[stop] >> shift) & 0xFF;
                assertTrue(value >= lo && value <= hi);
            }
        }
        // Paper overlay stays inside the portal 82-90% range.
        double alpha = PortalBackground.PAPER_OVERLAY_ALPHA / 255.0;
        assertTrue(alpha >= 0.82 && alpha <= 0.90);
    }

    @Test public void backgroundRethemesWithPalette() {
        int[] original = PortalBackground.sceneStopsFor(
                "home", 0f, PortalPalette.DEFAULT);
        int[] forest = PortalBackground.sceneStopsFor(
                "home", 0f, PortalPalette.FOREST);
        assertNotEquals(original[0], forest[0]);
        assertNotEquals(original[2], forest[2]);
        // Beams: exact under Original, pulled under Forest.
        int beam = PortalBackground.paletteFor("home")[0];
        assertEquals(beam, PortalBackground.beamColourFor(
                beam, 0, PortalPalette.DEFAULT));
        assertNotEquals(beam, PortalBackground.beamColourFor(
                beam, 0, PortalPalette.FOREST));
        // Shadow-card tint: exact spec cycle under Original.
        assertEquals(PortalBackground.cardTintAt(0f),
                PortalBackground.cardTintAt(0f, PortalPalette.DEFAULT));
        assertNotEquals(PortalBackground.cardTintAt(0f),
                PortalBackground.cardTintAt(0f, PortalPalette.ROYAL));
    }

    @Test public void dialogWidthFitsPhoneWidths() {
        assertEquals(328, PortalUi.dialogWidthDp(360));
        assertEquals(358, PortalUi.dialogWidthDp(390));
        assertEquals(380, PortalUi.dialogWidthDp(412));
        assertEquals(560, PortalUi.dialogWidthDp(1280));
        assertEquals(0, PortalUi.dialogWidthDp(20));
        // Palette row inside the 360dp dialog: content 328-32=296dp
        // holds 3 swatches (3*26) + gaps + name + check at 48dp row.
        int content = PortalUi.dialogWidthDp(360) - 32;
        assertTrue(content >= 3 * 26 + 120 + 24);
    }
}
