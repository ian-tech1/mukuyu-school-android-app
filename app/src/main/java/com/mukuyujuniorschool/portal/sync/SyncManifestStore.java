package com.mukuyujuniorschool.portal.sync;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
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
 *
 * <p>Writes are synchronous {@code commit()} and the result is
 * surfaced to the caller: the previous async {@code apply()} could lose
 * the manifest (or its completion stamp) when the process died, which
 * left {@code bootstrapComplete} state and the manifest disagreeing
 * forever. {@link Manifest#pagesComplete} is the explicit "every
 * bootstrap page was received and validated against the manifest
 * counts" flag; completion is never inferred from a null cursor again.
 */
public final class SyncManifestStore {
    private static final String PREFS = "mukuyu_native_sync_manifest";

    public static final class Manifest {
        public long epoch;
        public long snapshotSeq;
        public String dataScopeVersion;
        public String manifestHash;
        /** Registry version the counts were captured under (0 = pre-v2 manifest). */
        public int registryVersion;
        public final Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        public final Map<String, Integer> appliedCounts = new LinkedHashMap<String, Integer>();
        public String capturedAt;
        /**
         * True only after the final bootstrap page was applied AND the
         * per-entity received counts satisfied {@link #counts}. Set
         * durably before the sync state records the cleared cursor.
         */
        public boolean pagesComplete;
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

        public int appliedFor(String entity) {
            Integer applied = appliedCounts.get(entity);
            return applied == null ? 0 : applied;
        }

        /**
         * Entities whose received count is still below the manifest
         * count, as {@code "entity applied/expected"} strings. Empty
         * means every promised row has been received (unknown and
         * conflicted rows count as received; they were delivered).
         */
        public List<String> shortfalls() {
            List<String> shortfalls = new ArrayList<String>();
            for (Map.Entry<String, Integer> entry : counts.entrySet()) {
                int applied = appliedFor(entry.getKey());
                if (applied < entry.getValue()) {
                    shortfalls.add(entry.getKey() + " " + applied + "/"
                            + entry.getValue());
                }
            }
            return shortfalls;
        }

        public boolean countsSatisfied() {
            return shortfalls().isEmpty();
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

    /**
     * Persist synchronously. Returns false when the write did not
     * reach disk so the caller can fail the sync honestly instead of
     * advancing state past a manifest that was never stored.
     */
    public boolean save(String accountId, Manifest manifest) {
        try {
            JSONObject json = new JSONObject();
            json.put("epoch", manifest.epoch);
            json.put("snapshotSeq", manifest.snapshotSeq);
            json.put("dataScopeVersion", manifest.dataScopeVersion);
            json.put("manifestHash", manifest.manifestHash);
            json.put("registryVersion", manifest.registryVersion);
            json.put("counts", countsJson(manifest.counts));
            json.put("appliedCounts", countsJson(manifest.appliedCounts));
            json.put("capturedAt", manifest.capturedAt);
            json.put("pagesComplete", manifest.pagesComplete);
            json.put("completedAt", manifest.completedAt);
            return prefs.edit().putString(key(accountId), json.toString()).commit();
        } catch (JSONException e) {
            return false;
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
            manifest.registryVersion = json.optInt("registryVersion", 0);
            readCounts(json.optJSONObject("counts"), manifest.counts);
            readCounts(json.optJSONObject("appliedCounts"), manifest.appliedCounts);
            manifest.capturedAt = NativeSyncClient.optString(json, "capturedAt");
            manifest.pagesComplete = json.optBoolean("pagesComplete", false);
            manifest.completedAt = NativeSyncClient.optString(json, "completedAt");
            return manifest;
        } catch (JSONException e) {
            return null;
        }
    }

    public boolean clear(String accountId) {
        return prefs.edit().remove(key(accountId)).commit();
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
