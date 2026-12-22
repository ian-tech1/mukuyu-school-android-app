package com.mukuyujuniorschool.portal.shell;

/**
 * Portal design tokens, verbatim from the online portal spec
 * (mukuyujs {@code @theme} / DEFAULT_APPEARANCE, read 2026-12-20):
 * navy/brass/paper/card/ink/muted/line plus good/warn/bad/info.
 * Mirrored in res/values/brand_tokens.xml. Includes WCAG contrast
 * helpers so status colours are never the only indicator.
 *
 * <p>Themed tokens (navy/brass/paper/card/ink/muted/line/info and
 * the hero/drawer/backdrop derivatives) are intentionally NOT
 * final: they are the native equivalent of the portal's
 * {@code @theme} CSS variables, rewritten by
 * {@link PortalPalette#apply()} when the user picks a Colour
 * palette (Original/Forest/Royal/Burgundy). Their initial values
 * are the Original palette, byte-identical to the shipped portal
 * tokens, so the default appearance is unchanged. Semantic status
 * colours (good/warn/bad, amber, download fills) stay final and
 * constant across palettes. Read themed tokens at view-build
 * time, never cache them in a static final.
 */
public final class BrandTokens {
    public static int NAVY = 0xFF0E2A4A;
    public static int NAVY_LIGHT = 0xFF16385F;
    /** Headings forced inside portal cards. */
    public static int NAVY_HEADING = 0xFF102B49;
    public static int BRASS = 0xFF9A7430;
    public static int BRASS_SOFT = 0xFFF3E6C4;
    public static int PAPER = 0xFFF4F0E6;
    public static int CARD = 0xFFFFFCF7;
    public static int INK = 0xFF1C1915;
    public static int MUTED = 0xFF6B6258;
    /** Muted text forced inside portal cards. */
    public static int MUTED_IN_CARD = 0xFF625B53;
    public static int PLACEHOLDER = 0xFF777066;
    public static int LINE = 0xFFE3DAC8;
    public static final int GOOD = 0xFF1F7A4D;
    public static final int WARN = 0xFF9A5410;
    /** Warning text forced inside portal cards. */
    public static final int WARN_IN_CARD = 0xFF8B4A0D;
    public static final int BAD = 0xFF9F2D2D;
    public static int INFO = 0xFF1D4E89;
    /** Text on navy is paper in the portal, not pure white. */
    public static int ON_NAVY = PAPER;
    public static final int WHITE = 0xFFFFFFFF;
    /** Animated-backdrop cosmic base behind the paper overlay. */
    public static int COSMIC = 0xFF071225;
    /** Services hero gradient stops (135deg). */
    public static int HERO_MID = 0xFF1B4774;
    public static int HERO_END = 0xFF2E7182;
    /** Download-button fills (white text). */
    public static final int DOWNLOAD_GREEN = 0xFF047857;
    public static final int DOWNLOAD_BLUE = 0xFF1D4ED8;
    public static final int DOWNLOAD_ROSE = 0xFFBE123C;
    /** Amber warning panel. */
    public static final int AMBER_BG = 0xFFFFFBEB;
    public static final int AMBER_BORDER = 0xFFFCD34D;
    public static final int AMBER_TEXT = 0xFF451A03;
    /** Drawer active-row accents. */
    public static int DRAWER_ACTIVE_BORDER = 0x78FFE296;
    public static int DRAWER_ACTIVE_BAR = 0xFFF4C96B;

    private BrandTokens() { }

    /** Colour at the given alpha (0-255), RGB unchanged. */
    public static int withAlpha(int argb, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (argb & 0x00FFFFFF);
    }

    /** WCAG 2.x contrast ratio between two ARGB colours (1.0-21.0). */
    public static double contrastRatio(int foreground, int background) {
        double lighter = Math.max(relativeLuminance(foreground),
                relativeLuminance(background));
        double darker = Math.min(relativeLuminance(foreground),
                relativeLuminance(background));
        return (lighter + 0.05) / (darker + 0.05);
    }

    static double relativeLuminance(int argb) {
        double r = channel((argb >> 16) & 0xff);
        double g = channel((argb >> 8) & 0xff);
        double b = channel(argb & 0xff);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double channel(int value) {
        double srgb = value / 255.0;
        return srgb <= 0.03928 ? srgb / 12.92
                : Math.pow((srgb + 0.055) / 1.055, 2.4);
    }
}
