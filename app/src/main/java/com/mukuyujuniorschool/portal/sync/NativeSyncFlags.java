package com.mukuyujuniorschool.portal.sync;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Tranche 3 (A5) native sync engine. FLAG-GATED AND INERT BY DEFAULT:
 * every flag defaults to false, nothing in production enables them, and
 * existing legacy cache/queue/WebView behaviour is unchanged while they
 * are off. The flags exist so enrolment (A7) and staged rollout can turn
 * the engine on deliberately, per device, after server enrolment opens.
 * This does not make the app work offline and is not an offline-ready
 * claim. See docs/native-sync-engine.md.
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
     * Push gate. The server push endpoint (S7) is not built yet, so this
     * defaults false and the engine additionally requires the server
     * capabilities handshake to advertise push before any operation is
     * sent. Queued operations are preserved, never faked as applied.
     */
    public boolean pushEnabled() { return pushEnabled; }

    public String baseUrl() { return baseUrl; }
}
