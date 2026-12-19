package com.mukuyujuniorschool.portal.provisioning;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Tranche 3 (A7) first-sync/READY. FLAG-GATED: first-sync defaults off
 * and existing login/WebView behaviour is unchanged while it is off.
 * Offline-setup wiring tranche: OfflineSetupActivity runs the enrolment
 * attempt with in-memory enabled flags and persists this flag only
 * after a verified READY first sync, via
 * {@link #enableAfterSuccessfulEnrolment(Context)}. No offline-ready
 * claim until a verified complete bootstrap passes ReadinessVerifier
 * on a real device.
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

    /**
     * Persist first-sync as enabled. Call ONLY after first sync has
     * verified READY; never before or during an enrolment attempt.
     */
    public static void enableAfterSuccessfulEnrolment(Context context) {
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_FIRST_SYNC_ENABLED, true).apply();
    }
}
