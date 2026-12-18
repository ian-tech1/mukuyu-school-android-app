package com.mukuyujuniorschool.portal.offlineauth;

/**
 * Minimal key/value persistence for offline-auth state.
 *
 * <p>A2 integration point: when the structured Room database (tranche 2
 * package A2) lands, implement this interface over an auth table in that
 * database and delete the SharedPreferences implementation's use. Nothing in
 * this package depends on A2 being merged; the record format is a single
 * opaque string value so it can move stores unchanged.
 *
 * <p>Values stored through this interface must never contain a plaintext
 * PIN, password, or server credential hash. {@link OfflineAuthManager}
 * stores only salted KDF parameters and wrapped key material.
 */
public interface OfflineAuthStorage {
    /** Returns the stored value, or {@code null} if absent. */
    String get(String key);

    void put(String key, String value);

    void remove(String key);
}
