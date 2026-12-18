package com.mukuyujuniorschool.portal.shell;

/**
 * Web brand tokens (design section 6) as code constants mirroring
 * res/values/brand_tokens.xml, retiring the Android cyan/gold drift.
 * Includes WCAG contrast helpers so status colours are never the only
 * indicator and text/background pairs stay readable.
 */
public final class BrandTokens {
    public static final int NAVY = 0xFF0E2A4A;
    public static final int NAVY_LIGHT = 0xFF16385F;
    public static final int BRASS = 0xFF9A7430;
    public static final int BRASS_SOFT = 0xFFF3E6C4;
    public static final int PAPER = 0xFFF4F0E6;
    public static final int CARD = 0xFFFFFCF7;
    public static final int INK = 0xFF1C1915;
    public static final int MUTED = 0xFF6B6258;
    public static final int LINE = 0xFFE3DAC8;
    public static final int GOOD = 0xFF1E7A46;
    public static final int WARN = 0xFF9A6A00;
    public static final int BAD = 0xFFB3261E;
    public static final int INFO = 0xFF175C8A;
    public static final int ON_NAVY = 0xFFFFFFFF;

    private BrandTokens() { }

    /** WCAG 2.x contrast ratio between two ARGB colours (1.0–21.0). */
    public static double contrastRatio(int foreground, int background) {
        double lighter = Math.max(relativeLuminance(foreground), relativeLuminance(background));
        double darker = Math.min(relativeLuminance(foreground), relativeLuminance(background));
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
        return srgb <= 0.03928 ? srgb / 12.92 : Math.pow((srgb + 0.055) / 1.055, 2.4);
    }
}
