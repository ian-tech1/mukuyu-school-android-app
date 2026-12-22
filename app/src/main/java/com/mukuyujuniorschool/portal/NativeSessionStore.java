package com.mukuyujuniorschool.portal;

import android.content.Context;

import org.json.JSONException;


/**
 * Legacy-workspace housekeeping. The workspace itself is cache-only:
 * it lives solely in the encrypted Room cache and no intent extra
 * (the removed native_workspace_json) can supply or replace it.
 */
public final class NativeSessionStore {
    private static final String LEGACY_PREFS = "native_session";
    private static final String LEGACY_KEY_WORKSPACE = "workspace_json";

    private NativeSessionStore() { }

    /**
     * Remove the obsolete plaintext workspace cache that older builds could
     * leave in SharedPreferences. Only the legacy {@code workspace_json}
     * entry is removed, synchronously; no other preference and no encrypted
     * Room data or queued work is touched. Idempotent and safe on every
     * startup, including installs that never wrote the legacy entry.
     */
    public static void removeLegacyPlaintextWorkspace(Context context) {
        if (context == null) return;
        context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
            .edit().remove(LEGACY_KEY_WORKSPACE).commit();
    }

    /** Actor binding is already authenticated and encrypted in OfflineCacheStore. */
    public static void acceptActor(Context context, String actorId) throws JSONException {
        if (actorId == null || actorId.trim().isEmpty()) throw new JSONException("Offline actor binding is missing");
    }
}
