package com.mukuyujuniorschool.portal.offlineauth;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * SharedPreferences-backed {@link OfflineAuthStorage} for use until the A2
 * structured database provides an auth table. Uses a dedicated preferences
 * file so logout/wipe flows can reason about it independently, and
 * synchronous {@code commit()} so lockout counters survive process death
 * immediately after a failed attempt.
 */
public final class SharedPreferencesOfflineAuthStorage implements OfflineAuthStorage {
    private static final String PREFS_NAME = "mukuyu_offline_auth_v1";

    private final SharedPreferences preferences;

    public SharedPreferencesOfflineAuthStorage(Context context) {
        this.preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    @Override
    public String get(String key) {
        return preferences.getString(key, null);
    }

    @Override
    public void put(String key, String value) {
        if (!preferences.edit().putString(key, value).commit()) {
            throw new IllegalStateException("Offline auth state could not be persisted");
        }
    }

    @Override
    public void remove(String key) {
        if (!preferences.edit().remove(key).commit()) {
            throw new IllegalStateException("Offline auth state could not be cleared");
        }
    }
}
