package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.content.Intent;

import org.json.JSONException;


/** Validates transient native handoffs; sensitive authorization remains in encrypted Room storage. */
public final class NativeSessionStore {
    public static final String EXTRA_WORKSPACE_JSON = "native_workspace_json";
    private static final String LEGACY_PREFS = "native_session";
    private static final String LEGACY_KEY_WORKSPACE = "workspace_json";

    private NativeSessionStore() { }

    /**
     * Compatibility validation only. Sensitive workspace data belongs in the encrypted Room cache;
     * this helper deliberately does not copy it into SharedPreferences.
     */
    public static void acceptHandoff(Context context, Intent intent) throws JSONException {
        if (intent == null) throw new JSONException("Native session handoff is missing");
        String json = intent.getStringExtra(EXTRA_WORKSPACE_JSON);
        NativeWorkspaceDto.parse(json);
    }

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
