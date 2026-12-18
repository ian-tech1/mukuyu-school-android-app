package com.mukuyujuniorschool.portal.provisioning;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Tranche 3 (A7) first-sync/READY. FLAG-GATED AND INERT BY DEFAULT:
 * first-sync defaults off, nothing starts provisioning, and existing
 * login/WebView behaviour is unchanged. Stacked on A5 (sync engine).
 * No offline-ready claim until a verified complete bootstrap passes
 * ReadinessVerifier on a real device.
 */
public final class ProvisioningFlags {
    public static final String PREFS = "mukuyu_provisioning_flags";
    public static final String KEY_FIRST_SYNC_ENABLED = "first_sync_enabled";

    private final boolean firstSyncEnabled;

    public ProvisioningFlags(boolean firstSyncEnabled) {
        this.firstSyncEnabled = firstSyncEnabled;
    }

    public static ProvisioningFlags disabled() { return new ProvisioningFlags(false); }

    public static ProvisioningFlags fromContext(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new ProvisioningFlags(prefs.getBoolean(KEY_FIRST_SYNC_ENABLED, false));
    }

    public boolean firstSyncEnabled() { return firstSyncEnabled; }
}
