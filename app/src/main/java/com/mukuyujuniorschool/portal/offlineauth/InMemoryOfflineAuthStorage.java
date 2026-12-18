package com.mukuyujuniorschool.portal.offlineauth;

import java.util.HashMap;
import java.util.Map;

/**
 * In-memory {@link OfflineAuthStorage} for unit tests and previews.
 * Never use for real enrolment: state dies with the process, which would
 * also reset lockout counters.
 */
public final class InMemoryOfflineAuthStorage implements OfflineAuthStorage {
    private final Map<String, String> values = new HashMap<>();

    @Override
    public synchronized String get(String key) {
        return values.get(key);
    }

    @Override
    public synchronized void put(String key, String value) {
        values.put(key, value);
    }

    @Override
    public synchronized void remove(String key) {
        values.remove(key);
    }
}
