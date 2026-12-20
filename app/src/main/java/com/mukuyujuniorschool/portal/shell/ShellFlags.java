package com.mukuyujuniorschool.portal.shell;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Tranche 3 (A6) native shell. FLAG-GATED: the shell flag defaults off
 * and the existing WebView/native-portal behaviour is unchanged while
 * it is off. Offline-setup wiring tranche: the flag is enabled only
 * after a verified READY first sync (saveShellEnabled), and the shell
 * is then launched from OfflineSetupActivity. No offline-ready claim
 * is made by the flag itself; readiness is ReadinessVerifier's call.
 *
 * <p>Shell-wiring tranche: adds table-zoom persistence alongside the
 * existing density flag. Both are display preferences only; neither
 * enables enrolment, sync or any native tab by itself.
 */
public final class ShellFlags {
    public static final String PREFS = "mukuyu_native_shell_flags";
    public static final String KEY_SHELL_ENABLED = "native_shell_enabled";
    public static final String KEY_DENSITY_COMPACT = "native_shell_density_compact";
    public static final String KEY_TAB_ROUTES_JSON = "native_shell_tab_routes_json";
    public static final String KEY_TAB_ROUTES_CAPTURED_AT = "native_shell_tab_routes_at";
    public static final String KEY_TABLE_ZOOM = "native_shell_table_zoom";
    public static final String KEY_SELECTION_PREFIX = "native_shell_selection_";
    public static final String KEY_ANIMATED_BACKGROUND =
            "native_shell_animated_background";

    private final boolean shellEnabled;
    private final boolean compactDensity;
    private final float tableZoom;
    private final boolean animatedBackground;

    public ShellFlags(boolean shellEnabled, boolean compactDensity) {
        this(shellEnabled, compactDensity, 1.0f);
    }

    public ShellFlags(boolean shellEnabled, boolean compactDensity, float tableZoom) {
        this(shellEnabled, compactDensity, tableZoom, true);
    }

    public ShellFlags(boolean shellEnabled, boolean compactDensity,
            float tableZoom, boolean animatedBackground) {
        this.shellEnabled = shellEnabled;
        this.compactDensity = compactDensity;
        this.tableZoom = clampZoom(tableZoom);
        this.animatedBackground = animatedBackground;
    }

    public static ShellFlags disabled() { return new ShellFlags(false, false); }

    public static ShellFlags fromContext(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new ShellFlags(prefs.getBoolean(KEY_SHELL_ENABLED, false),
                prefs.getBoolean(KEY_DENSITY_COMPACT, false),
                prefs.getFloat(KEY_TABLE_ZOOM, 1.0f),
                // Portal default display mode is animated.
                prefs.getBoolean(KEY_ANIMATED_BACKGROUND, true));
    }

    public boolean shellEnabled() { return shellEnabled; }

    /** Desktop-density tables: compact vs comfortable (48dp targets). */
    public boolean compactDensity() { return compactDensity; }

    /** Dense-table zoom, clamped to the design range 0.8x-1.6x. */
    public float tableZoom() { return tableZoom; }

    /** Portal animated backdrop + card tint cycle (default on). */
    public boolean animatedBackground() { return animatedBackground; }

    public static float clampZoom(float zoom) {
        if (Float.isNaN(zoom)) return 1.0f;
        return Math.max(DenseTableView.MIN_ZOOM,
                Math.min(DenseTableView.MAX_ZOOM, zoom));
    }

    /**
     * Persist the shell gate. Production enables it only after a verified
     * READY first sync, so the native shell is never reachable before
     * enrolment has actually completed.
     */
    public static void saveShellEnabled(Context context, boolean enabled) {
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_SHELL_ENABLED, enabled).apply();
    }

    public static void saveCompactDensity(Context context, boolean compact) {
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_DENSITY_COMPACT, compact).apply();
    }

    public static void saveAnimatedBackground(Context context, boolean on) {
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ANIMATED_BACKGROUND, on).apply();
    }

    public static void saveTableZoom(Context context, float zoom) {
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putFloat(KEY_TABLE_ZOOM, clampZoom(zoom)).apply();
    }
}
