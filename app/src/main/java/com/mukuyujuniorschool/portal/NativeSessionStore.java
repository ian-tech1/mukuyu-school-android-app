package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.content.Intent;

import org.json.JSONException;

/** Stores only the server-authorized workspace handoff; credentials never enter this store. */
public final class NativeSessionStore {
    public static final String EXTRA_WORKSPACE_JSON = "native_workspace_json";
    private static final String PREFS = "native_session";
    private static final String KEY_WORKSPACE = "workspace_json";

    private NativeSessionStore() { }

    public static void acceptHandoff(Context context, Intent intent) throws JSONException {
        if (intent == null) throw new JSONException("Native session handoff is missing");
        String json = intent.getStringExtra(EXTRA_WORKSPACE_JSON);
        NativeWorkspaceDto.parse(json);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_WORKSPACE, json).apply();
    }

    public static NativeWorkspaceDto read(Context context) throws JSONException {
        String json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_WORKSPACE, null);
        return NativeWorkspaceDto.parse(json);
    }

    public static void clear(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply();
    }
}
