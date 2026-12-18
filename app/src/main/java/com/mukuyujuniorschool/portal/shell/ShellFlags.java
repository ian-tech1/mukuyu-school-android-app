package com.mukuyujuniorschool.portal.shell;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Tranche 3 (A6) native shell. FLAG-GATED AND INERT BY DEFAULT: the
 * shell flag defaults off, nothing launches the shell while it is off,
 * and the existing WebView/native-portal behaviour is unchanged. The
 * only always-visible change in this package is the splash background
 * arrangement fix. No offline-ready claim.
 */
public final class ShellFlags {
    public static final String PREFS = "mukuyu_native_shell_flags";
    public static final String KEY_SHELL_ENABLED = "native_shell_enabled";
    public static final String KEY_DENSITY_COMPACT = "native_shell_density_compact";
    public static final String KEY_TAB_ROUTES_JSON = "native_shell_tab_routes_json";
    public static final String KEY_TAB_ROUTES_CAPTURED_AT = "native_shell_tab_routes_at";

    private final boolean shellEnabled;
    private final boolean compactDensity;

    public ShellFlags(boolean shellEnabled, boolean compactDensity) {
        this.shellEnabled = shellEnabled;
        this.compactDensity = compactDensity;
    }

    public static ShellFlags disabled() { return new ShellFlags(false, false); }

    public static ShellFlags fromContext(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new ShellFlags(prefs.getBoolean(KEY_SHELL_ENABLED, false),
                prefs.getBoolean(KEY_DENSITY_COMPACT, false));
    }

    public boolean shellEnabled() { return shellEnabled; }

    /** Desktop-density tables: compact vs comfortable (48dp targets). */
    public boolean compactDensity() { return compactDensity; }
}
