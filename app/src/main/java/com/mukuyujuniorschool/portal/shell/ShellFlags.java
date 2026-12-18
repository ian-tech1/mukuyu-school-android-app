package com.mukuyujuniorschool.portal.shell;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Tranche 3 (A6) native shell. FLAG-GATED AND INERT BY DEFAULT: the
 * shell flag defaults off, nothing launches the shell while it is off,
 * and the existing WebView/native-portal behaviour is unchanged. The
 * only always-visible change in this package is the splash background
 * arrangement fix. No offline-ready claim.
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

    private final boolean shellEnabled;
    private final boolean compactDensity;
    private final float tableZoom;

    public ShellFlags(boolean shellEnabled, boolean compactDensity) {
        this(shellEnabled, compactDensity, 1.0f);
    }

    public ShellFlags(boolean shellEnabled, boolean compactDensity, float tableZoom) {
        this.shellEnabled = shellEnabled;
        this.compactDensity = compactDensity;
        this.tableZoom = clampZoom(tableZoom);
    }

    public static ShellFlags disabled() { return new ShellFlags(false, false); }

    public static ShellFlags fromContext(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new ShellFlags(prefs.getBoolean(KEY_SHELL_ENABLED, false),
                prefs.getBoolean(KEY_DENSITY_COMPACT, false),
                prefs.getFloat(KEY_TABLE_ZOOM, 1.0f));
    }

    public boolean shellEnabled() { return shellEnabled; }

    /** Desktop-density tables: compact vs comfortable (48dp targets). */
    public boolean compactDensity() { return compactDensity; }

    /** Dense-table zoom, clamped to the design range 0.8x-1.6x. */
    public float tableZoom() { return tableZoom; }

    public static float clampZoom(float zoom) {
        if (Float.isNaN(zoom)) return 1.0f;
        return Math.max(DenseTableView.MIN_ZOOM,
                Math.min(DenseTableView.MAX_ZOOM, zoom));
    }

    public static void saveCompactDensity(Context context, boolean compact) {
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_DENSITY_COMPACT, compact).apply();
    }

    public static void saveTableZoom(Context context, float zoom) {
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putFloat(KEY_TABLE_ZOOM, clampZoom(zoom)).apply();
    }
}
