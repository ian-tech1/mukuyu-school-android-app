package com.mukuyujuniorschool.portal.provisioning;

import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Offline cold-start regression (2026-12-23, after 2.0.403.1):
 * a failed online re-setup/resume must never destroy verified
 * READY offline access, and downloaded records + PIN must stay
 * reachable offline even if an older build already knocked the
 * stage to FAILED. An unfinished first download never qualifies.
 */
public final class ProvisioningStateTest {

    private static ProvisioningState readyState(FakePrefs prefs) {
        ProvisioningState state = new ProvisioningState(prefs);
        state.transition(ProvisioningState.Stage.BOOTSTRAP, "usr_1",
                "super_admin");
        state.transition(ProvisioningState.Stage.READY, "usr_1",
                "super_admin");
        return state;
    }

    @Test
    public void failedRefreshNeverDowngradesReady() {
        FakePrefs prefs = new FakePrefs();
        ProvisioningState state = readyState(prefs);
        // Re-setup attempt walks the early stages, then fails.
        state.transition(ProvisioningState.Stage.CAPABILITIES, null, null);
        assertEquals(ProvisioningState.Stage.READY, state.stage);
        state.transition(ProvisioningState.Stage.LOGIN, null, null);
        state.transition(ProvisioningState.Stage.BOOTSTRAP, "usr_1",
                "super_admin");
        assertEquals(ProvisioningState.Stage.READY, state.stage);
        state.fail("NETWORK", "No connection");
        assertEquals(ProvisioningState.Stage.READY, state.stage);
        assertEquals("NETWORK", state.failureCode);
        // Persisted, so a cold airplane start still routes offline.
        ProvisioningState reloaded = new ProvisioningState(prefs);
        assertEquals(ProvisioningState.Stage.READY, reloaded.stage);
        assertTrue(reloaded.canOpenDownloadedRecordsOffline(false,
                "usr_1"));
    }

    @Test
    public void differentAccountTransitionStillApplies() {
        ProvisioningState state = readyState(new FakePrefs());
        state.transition(ProvisioningState.Stage.BOOTSTRAP, "usr_2",
                "teacher");
        assertEquals(ProvisioningState.Stage.BOOTSTRAP, state.stage);
        assertEquals("usr_2", state.accountId);
    }

    @Test
    public void downloadedRecordsReachableAfterStageKnockedToFailed() {
        FakePrefs prefs = new FakePrefs();
        prefs.values.put("stage", "FAILED");
        prefs.values.put("accountId", "usr_1");
        ProvisioningState state = new ProvisioningState(prefs);
        // Shell was enabled by the earlier READY and PIN is this
        // account's: offline PIN/session gate may open records.
        assertTrue(state.canOpenDownloadedRecordsOffline(true, "usr_1"));
        // Shell never enabled = first download never verified.
        assertFalse(state.canOpenDownloadedRecordsOffline(false,
                "usr_1"));
        // Another account's PIN never opens these records.
        assertFalse(state.canOpenDownloadedRecordsOffline(true,
                "usr_2"));
        assertFalse(state.canOpenDownloadedRecordsOffline(true, null));
    }

    @Test
    public void interruptedResetupStagesStillOpenDownloaded() {
        // Video: offline panel said "Offline setup" although the
        // shell was Ready -- stage sat at CAPABILITIES/LOGIN from
        // an interrupted online re-setup.
        for (String stage : new String[] {"CAPABILITIES", "LOGIN",
                "BOOTSTRAP", "DELTA", "VERIFY"}) {
            FakePrefs prefs = new FakePrefs();
            prefs.values.put("stage", stage);
            prefs.values.put("accountId", "usr_1");
            ProvisioningState state = new ProvisioningState(prefs);
            assertTrue(stage, state
                    .canOpenDownloadedRecordsOffline(true, "usr_1"));
            assertFalse(stage, state
                    .canOpenDownloadedRecordsOffline(false, "usr_1"));
        }
    }

    @Test
    public void unfinishedFirstDownloadNeverQualifies() {
        FakePrefs prefs = new FakePrefs();
        ProvisioningState state = new ProvisioningState(prefs);
        state.transition(ProvisioningState.Stage.BOOTSTRAP, "usr_1",
                "teacher");
        assertFalse(state.canOpenDownloadedRecordsOffline(false,
                "usr_1"));
        state.fail("NETWORK", "No connection");
        assertEquals(ProvisioningState.Stage.FAILED, state.stage);
        assertFalse(state.canOpenDownloadedRecordsOffline(false,
                "usr_1"));
    }

    /** Minimal in-memory SharedPreferences for the state machine. */
    static final class FakePrefs implements SharedPreferences {
        final Map<String, Object> values = new HashMap<>();

        @Override public Map<String, ?> getAll() { return values; }
        @Override public String getString(String k, String d) {
            Object v = values.get(k);
            return v instanceof String ? (String) v : d;
        }
        @Override public Set<String> getStringSet(String k, Set<String> d) {
            return d;
        }
        @Override public int getInt(String k, int d) { return d; }
        @Override public long getLong(String k, long d) { return d; }
        @Override public float getFloat(String k, float d) { return d; }
        @Override public boolean getBoolean(String k, boolean d) {
            return d;
        }
        @Override public boolean contains(String k) {
            return values.containsKey(k);
        }
        @Override public Editor edit() { return new FakeEditor(); }
        @Override public void registerOnSharedPreferenceChangeListener(
                OnSharedPreferenceChangeListener l) { }
        @Override public void unregisterOnSharedPreferenceChangeListener(
                OnSharedPreferenceChangeListener l) { }

        private final class FakeEditor implements Editor {
            private final Map<String, Object> pending = new HashMap<>();
            @Override public Editor putString(String k, String v) {
                pending.put(k, v); return this;
            }
            @Override public Editor putStringSet(String k, Set<String> v) {
                return this;
            }
            @Override public Editor putInt(String k, int v) { return this; }
            @Override public Editor putLong(String k, long v) { return this; }
            @Override public Editor putFloat(String k, float v) {
                return this;
            }
            @Override public Editor putBoolean(String k, boolean v) {
                return this;
            }
            @Override public Editor remove(String k) {
                pending.put(k, null); return this;
            }
            @Override public Editor clear() {
                pending.clear(); return this;
            }
            @Override public boolean commit() {
                for (Map.Entry<String, Object> e : pending.entrySet()) {
                    if (e.getValue() == null) values.remove(e.getKey());
                    else values.put(e.getKey(), e.getValue());
                }
                return true;
            }
            @Override public void apply() { commit(); }
        }
    }
}
