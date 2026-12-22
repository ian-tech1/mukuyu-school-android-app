package com.mukuyujuniorschool.portal.shell;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Portal colour palettes (Colour pill / Quick display): the
 * default navy-and-brass appearance plus the portal's Forest,
 * Royal and Burgundy palettes (docs/parity-audit-matrix.md §1).
 * Selecting one rethemes the whole native shell — header, drawer,
 * cards, buttons, inputs, dialogs, bottom bar and the animated
 * background — and persists on this device across restarts.
 *
 * <p>Mechanism mirrors the portal: the web app overrides its
 * {@code @theme} CSS variables, so here {@link #apply()} rewrites
 * the themed {@link BrandTokens} fields (the native equivalent of
 * those variables) and every view built afterwards reads the new
 * values. The shell rebuilds its chrome in place on a change, so
 * the new palette is visible immediately behind the dialog.
 * Semantic status colours (good/warn/bad, amber panels, download
 * fills) deliberately stay constant across palettes, as online.
 *
 * <p>The DEFAULT token set is byte-identical to the shipped
 * navy/brass tokens: choosing (or resetting to) Original restores
 * exactly today's appearance. Forest/Royal/Burgundy hexes are
 * derived from the palette names in the audit matrix — the live
 * portal tour recorded the Colour pill and the animated
 * grey-blue/lilac/pink/purple gradient but not the per-palette
 * hex values, so these still need a side-by-side check against
 * the online Colour menu (honest gap, see slice report).
 */
public final class PortalPalette {
    /** SharedPreferences key (same file as the other display prefs). */
    public static final String KEY_PALETTE = "native_shell_colour_palette";

    public final String key;
    public final String label;
    // Themed token set, in BrandTokens order.
    public final int primary;
    public final int primaryLight;
    public final int heading;
    public final int accent;
    public final int accentSoft;
    public final int paper;
    public final int card;
    public final int ink;
    public final int muted;
    public final int mutedInCard;
    public final int placeholder;
    public final int line;
    public final int info;
    public final int cosmic;
    public final int heroMid;
    public final int heroEnd;
    public final int drawerActiveBorder;
    public final int drawerActiveBar;

    private PortalPalette(String key, String label, int[] tokens) {
        this.key = key;
        this.label = label;
        this.primary = tokens[0];
        this.primaryLight = tokens[1];
        this.heading = tokens[2];
        this.accent = tokens[3];
        this.accentSoft = tokens[4];
        this.paper = tokens[5];
        this.card = tokens[6];
        this.ink = tokens[7];
        this.muted = tokens[8];
        this.mutedInCard = tokens[9];
        this.placeholder = tokens[10];
        this.line = tokens[11];
        this.info = tokens[12];
        this.cosmic = tokens[13];
        this.heroMid = tokens[14];
        this.heroEnd = tokens[15];
        this.drawerActiveBorder = tokens[16];
        this.drawerActiveBar = tokens[17];
    }

    /** Original navy & brass — identical to the shipped tokens. */
    public static final PortalPalette DEFAULT = new PortalPalette(
            "default", "Original · Navy & Brass", new int[]{
            0xFF0E2A4A, 0xFF16385F, 0xFF102B49, 0xFF9A7430, 0xFFF3E6C4,
            0xFFF4F0E6, 0xFFFFFCF7, 0xFF1C1915, 0xFF6B6258, 0xFF625B53,
            0xFF777066, 0xFFE3DAC8, 0xFF1D4E89, 0xFF071225, 0xFF1B4774,
            0xFF2E7182, 0x78FFE296, 0xFFF4C96B});

    /** Deep green primary, gold accent, sage paper. */
    public static final PortalPalette FOREST = new PortalPalette(
            "forest", "Forest", new int[]{
            0xFF14432E, 0xFF1C5A3E, 0xFF123B28, 0xFF7A5E14, 0xFFE9EFD6,
            0xFFF2F4E9, 0xFFFEFEF8, 0xFF1A2018, 0xFF5C685A, 0xFF4F5D4C,
            0xFF68745F, 0xFFDCE3CF, 0xFF145C46, 0xFF04150D, 0xFF1E6B4A,
            0xFF2E7D6B, 0x78C8E6A0, 0xFFA7D97C});

    /** Deep purple primary, gold accent, lilac paper. */
    public static final PortalPalette ROYAL = new PortalPalette(
            "royal", "Royal", new int[]{
            0xFF2A1A5E, 0xFF3B2680, 0xFF251653, 0xFF7A5E14, 0xFFEFE6FA,
            0xFFF3F0FA, 0xFFFDFCFF, 0xFF1E1A2E, 0xFF655E7A, 0xFF574F6E,
            0xFF776F8C, 0xFFE0D8F0, 0xFF4B2E9E, 0xFF0D0621, 0xFF43298C,
            0xFF6D4AC8, 0x78D8C4FF, 0xFFC4A8FF});

    /** Wine primary, brass accent, rose paper. */
    public static final PortalPalette BURGUNDY = new PortalPalette(
            "burgundy", "Burgundy", new int[]{
            0xFF571C2B, 0xFF6E2438, 0xFF4A1724, 0xFF855C1B, 0xFFF7E3D3,
            0xFFF8F1EA, 0xFFFFFBF7, 0xFF241719, 0xFF71605C, 0xFF63514E,
            0xFF7D6B66, 0xFFEBD9CF, 0xFF7A2440, 0xFF1C050B, 0xFF7A2A3E,
            0xFF9C4A4A, 0x78FFC896, 0xFFF0B27A});

    /** All palettes in Colour-menu order (Original first). */
    public static final PortalPalette[] ALL = {
            DEFAULT, FOREST, ROYAL, BURGUNDY};

    private static PortalPalette current = DEFAULT;

    /** Palette currently written into {@link BrandTokens}. */
    public static PortalPalette current() { return current; }

    public boolean isDefault() { return this == DEFAULT; }

    /** Unknown/null keys fall back to Original, never crash. */
    public static PortalPalette fromKey(String key) {
        if (key != null) {
            for (PortalPalette palette : ALL) {
                if (palette.key.equals(key)) return palette;
            }
        }
        return DEFAULT;
    }

    /** Write this palette into the themed BrandTokens fields. */
    public void apply() {
        BrandTokens.NAVY = primary;
        BrandTokens.NAVY_LIGHT = primaryLight;
        BrandTokens.NAVY_HEADING = heading;
        BrandTokens.BRASS = accent;
        BrandTokens.BRASS_SOFT = accentSoft;
        BrandTokens.PAPER = paper;
        BrandTokens.CARD = card;
        BrandTokens.INK = ink;
        BrandTokens.MUTED = muted;
        BrandTokens.MUTED_IN_CARD = mutedInCard;
        BrandTokens.PLACEHOLDER = placeholder;
        BrandTokens.LINE = line;
        BrandTokens.INFO = info;
        BrandTokens.ON_NAVY = paper;
        BrandTokens.COSMIC = cosmic;
        BrandTokens.HERO_MID = heroMid;
        BrandTokens.HERO_END = heroEnd;
        BrandTokens.DRAWER_ACTIVE_BORDER = drawerActiveBorder;
        BrandTokens.DRAWER_ACTIVE_BAR = drawerActiveBar;
        current = this;
    }

    /** Persist the choice on this device and apply it now. */
    public void saveAndApply(Context context) {
        prefs(context).edit().putString(KEY_PALETTE, key).apply();
        apply();
    }

    /** The palette saved on this device (Original if none). */
    public static PortalPalette fromContext(Context context) {
        return fromKey(prefs(context).getString(KEY_PALETTE, null));
    }

    /**
     * Apply the saved palette if it is not already live. Called by
     * the shell on create and by PortalUi builders, so screens
     * reached without the shell (fresh process) still retheme.
     * Cheap: one in-memory SharedPreferences lookup.
     */
    public static PortalPalette ensureApplied(Context context) {
        if (context == null) return current;
        PortalPalette saved = fromContext(context);
        if (saved != current) saved.apply();
        return current;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(ShellFlags.PREFS,
                        Context.MODE_PRIVATE);
    }
}
