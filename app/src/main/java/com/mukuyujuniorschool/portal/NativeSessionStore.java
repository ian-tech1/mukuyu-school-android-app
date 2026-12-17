package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.content.Intent;

import org.json.JSONException;


/** Validates transient native handoffs; sensitive authorization remains in encrypted Room storage. */
public final class NativeSessionStore {
    public static final String EXTRA_WORKSPACE_JSON = "native_workspace_json";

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

    /** Actor binding is already authenticated and encrypted in OfflineCacheStore. */
    public static void acceptActor(Context context, String actorId) throws JSONException {
        if (actorId == null || actorId.trim().isEmpty()) throw new JSONException("Offline actor binding is missing");
    }
}
