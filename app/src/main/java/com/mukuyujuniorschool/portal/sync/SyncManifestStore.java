package com.mukuyujuniorschool.portal.sync;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Persists the bootstrap manifest (per-entity scoped counts,
 * manifestHash, epoch, snapshotSeq, data scope version) so first-sync
 * progress and READY verification (A7) can compare local counts against
 * what the server promised, including after process death mid-bootstrap.
 * Stored in private preferences because the A2 sync_state table has no
 * manifest columns; a schema-v2 column is the follow-up. Counts only,
 * never record contents.
 */
public final class SyncManifestStore {
    private static final String PREFS = "mukuyu_native_sync_manifest";

    public static final class Manifest {
        public long epoch;
        public long snapshotSeq;
        public String dataScopeVersion;
        public String manifestHash;
        public final Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        public final Map<String, Integer> appliedCounts = new LinkedHashMap<String, Integer>();
        public String capturedAt;
        public String completedAt;

        public int totalExpected() {
            int total = 0;
            for (Integer count : counts.values()) total += count;
            return total;
        }

        public int totalApplied() {
            int total = 0;
            for (Integer count : appliedCounts.values()) total += count;
            return total;
        }
    }

    private final SharedPreferences prefs;

    public SyncManifestStore(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** In-memory variant for tests. */
    SyncManifestStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    public void save(String accountId, Manifest manifest) {
        try {
            JSONObject json = new JSONObject();
            json.put("epoch", manifest.epoch);
            json.put("snapshotSeq", manifest.snapshotSeq);
            json.put("dataScopeVersion", manifest.dataScopeVersion);
            json.put("manifestHash", manifest.manifestHash);
            json.put("counts", countsJson(manifest.counts));
            json.put("appliedCounts", countsJson(manifest.appliedCounts));
            json.put("capturedAt", manifest.capturedAt);
            json.put("completedAt", manifest.completedAt);
            prefs.edit().putString(key(accountId), json.toString()).apply();
        } catch (JSONException ignored) {
            // Manifest persistence failure must not crash sync; READY
            // verification will then fail honestly as incomplete.
        }
    }

    public Manifest load(String accountId) {
        String raw = prefs.getString(key(accountId), null);
        if (raw == null) return null;
        try {
            JSONObject json = new JSONObject(raw);
            Manifest manifest = new Manifest();
            manifest.epoch = json.optLong("epoch", 0);
            manifest.snapshotSeq = json.optLong("snapshotSeq", 0);
            manifest.dataScopeVersion = NativeSyncClient.optString(json, "dataScopeVersion");
            manifest.manifestHash = NativeSyncClient.optString(json, "manifestHash");
            readCounts(json.optJSONObject("counts"), manifest.counts);
            readCounts(json.optJSONObject("appliedCounts"), manifest.appliedCounts);
            manifest.capturedAt = NativeSyncClient.optString(json, "capturedAt");
            manifest.completedAt = NativeSyncClient.optString(json, "completedAt");
            return manifest;
        } catch (JSONException e) {
            return null;
        }
    }

    public void clear(String accountId) {
        prefs.edit().remove(key(accountId)).apply();
    }

    private static String key(String accountId) {
        return "manifest:" + accountId;
    }

    private static JSONObject countsJson(Map<String, Integer> counts) throws JSONException {
        JSONObject json = new JSONObject();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            json.put(entry.getKey(), entry.getValue().intValue());
        }
        return json;
    }

    private static void readCounts(JSONObject json, Map<String, Integer> into) {
        if (json == null) return;
        Iterator<String> keys = json.keys();
        while (keys.hasNext()) {
            String entity = keys.next();
            into.put(entity, json.optInt(entity, 0));
        }
    }
}
