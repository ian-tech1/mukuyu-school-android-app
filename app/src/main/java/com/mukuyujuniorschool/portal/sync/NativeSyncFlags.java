package com.mukuyujuniorschool.portal.sync;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Tranche 3 (A5) native sync engine. FLAG-GATED: every flag defaults to
 * false and existing legacy cache/queue/WebView behaviour is unchanged
 * while they are off. Offline-setup wiring tranche: the only production
 * path that enables these flags is
 * {@link #enableAfterSuccessfulEnrolment(Context)}, called after a
 * verified READY first sync — never before enrolment and never on a
 * failed or partial setup. Push additionally requires the server
 * capabilities handshake to advertise push on every run (SyncEngine),
 * so enabling the push flag cannot send operations the server has not
 * opened. See docs/native-sync-engine.md and docs/offline-setup-wiring.md.
 */
public final class NativeSyncFlags {
    public static final String PREFS = "mukuyu_native_sync_flags";
    public static final String KEY_ENGINE_ENABLED = "native_sync_engine_enabled";
    public static final String KEY_PUSH_ENABLED = "native_sync_push_enabled";
    public static final String KEY_BASE_URL = "native_sync_base_url";
    /** Live portal origin (Vercel). Overridable for preview testing only. */
    public static final String DEFAULT_BASE_URL = "https://mukuyujs.vercel.app";

    private final boolean engineEnabled;
    private final boolean pushEnabled;
    private final String baseUrl;

    public NativeSyncFlags(boolean engineEnabled, boolean pushEnabled, String baseUrl) {
        this.engineEnabled = engineEnabled;
        this.pushEnabled = pushEnabled;
        this.baseUrl = (baseUrl == null || baseUrl.trim().isEmpty())
                ? DEFAULT_BASE_URL : baseUrl.trim();
    }

    public static NativeSyncFlags disabled() {
        return new NativeSyncFlags(false, false, DEFAULT_BASE_URL);
    }

    public static NativeSyncFlags fromContext(Context context) {
        SharedPreferences prefs =
                context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new NativeSyncFlags(
                prefs.getBoolean(KEY_ENGINE_ENABLED, false),
                prefs.getBoolean(KEY_PUSH_ENABLED, false),
                prefs.getString(KEY_BASE_URL, DEFAULT_BASE_URL));
    }

    /** Master gate: when false the engine, worker and scheduler are no-ops. */
    public boolean engineEnabled() { return engineEnabled; }

    /**
     * Push gate. Defaults false; enabled only after successful enrolment,
     * and the engine additionally requires the server capabilities
     * handshake to advertise push before any operation is sent. Queued
     * operations are preserved, never faked as applied.
     */
    public boolean pushEnabled() { return pushEnabled; }

    public String baseUrl() { return baseUrl; }

    /**
     * Persist engine + push as enabled. Call ONLY after first sync has
     * verified READY (OfflineSetupPolicy.enableFlagsAfterEnrolment);
     * this is the single production enabler for these flags.
     */
    public static void enableAfterSuccessfulEnrolment(Context context) {
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENGINE_ENABLED, true)
                .putBoolean(KEY_PUSH_ENABLED, true)
                .apply();
    }
}
