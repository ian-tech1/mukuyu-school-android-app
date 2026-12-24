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

        /**
         * Shared structural validation (store save/load, SyncEngine,
         * readiness): returns a short reason or null when valid.
         * Basic invariants always; a manifest claiming completion
         * (pagesComplete/completedAt) must additionally be non-empty
         * with total &gt; 0, carry the reference entities, a real
         * registry version, satisfied counts, and completedAt only
         * together with pagesComplete. Flags alone are never proof.
         */
        public String validationError() {
            if (epoch < 0 || snapshotSeq < 0) return "negative sequence";
            if (registryVersion < 0
                    || registryVersion > SyncEntityRegistry.REGISTRY_VERSION) {
                return "registry version out of range";
            }
            if (manifestHash == null || manifestHash.length() != 64) {
                return "manifest hash missing";
            }
            for (int i = 0; i < manifestHash.length(); i++) {
                char c = manifestHash.charAt(i);
                if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                        || (c >= 'A' && c <= 'F'))) {
                    return "manifest hash malformed";
                }
            }
            if (counts.isEmpty()) return "counts empty";
            for (Map.Entry<String, Integer> entry : counts.entrySet()) {
                if (entry.getKey() == null || entry.getKey().isEmpty()
                        || entry.getValue() == null
                        || entry.getValue() < 0) {
                    return "count negative";
                }
            }
            for (Map.Entry<String, Integer> entry
                    : appliedCounts.entrySet()) {
                Integer expected = counts.get(entry.getKey());
                if (expected == null || entry.getValue() == null
                        || entry.getValue() < 0
                        || entry.getValue() > expected) {
                    return "applied count out of range";
                }
            }
            boolean claimsComplete = pagesComplete || completedAt != null;
            if (claimsComplete) {
                if (totalExpected() <= 0) return "total not positive";
                for (String reference : new String[] {"grades",
                        "academic_years", "terms", "subjects"}) {
                    if (!counts.containsKey(reference)) {
                        return "reference entity missing: " + reference;
                    }
                }
                if (registryVersion < 1) return "registry version missing";
                if (!pagesComplete) {
                    return "completedAt without pagesComplete";
                }
                if (!countsSatisfied()) {
                    return "pagesComplete with short counts";
                }
            }
            return null;
        }

        public boolean isValid() { return validationError() == null; }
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
        if (manifest == null || !manifest.isValid()) return false;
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

    /**
     * Strict load: wrong types, missing required fields, fractional
     * or negative counts, or a semantically invalid manifest all
     * load as null (missing), so callers re-bootstrap/heal instead
     * of trusting corrupt flags. Nothing is deleted here.
     */
    public Manifest load(String accountId) {
        String raw = prefs.getString(key(accountId), null);
        if (raw == null) return null;
        try {
            JSONObject json = new JSONObject(raw);
            Manifest manifest = new Manifest();
            manifest.epoch = strictLong(json, "epoch");
            manifest.snapshotSeq = strictLong(json, "snapshotSeq");
            manifest.dataScopeVersion = strictString(json, "dataScopeVersion");
            manifest.manifestHash = strictString(json, "manifestHash");
            manifest.registryVersion = (int) strictLong(json, "registryVersion");
            if (!readCountsStrict(json, "counts", manifest.counts)
                    || !readCountsStrict(json, "appliedCounts",
                            manifest.appliedCounts)) {
                return null;
            }
            manifest.capturedAt = strictString(json, "capturedAt");
            Object pages = json.opt("pagesComplete");
            if (!(pages instanceof Boolean)) return null;
            manifest.pagesComplete = (Boolean) pages;
            manifest.completedAt = strictString(json, "completedAt");
            return manifest.isValid() ? manifest : null;
        } catch (JSONException e) {
            return null;
        }
    }

    private static long strictLong(JSONObject json, String key)
            throws JSONException {
        Object value = json.opt(key);
        if (!(value instanceof Number)) {
            throw new JSONException("manifest field not a number: " + key);
        }
        double number = ((Number) value).doubleValue();
        if (number != Math.floor(number) || number < 0
                || number > Long.MAX_VALUE) {
            throw new JSONException("manifest field out of range: " + key);
        }
        return ((Number) value).longValue();
    }

    private static String strictString(JSONObject json, String key)
            throws JSONException {
        if (!json.has(key) || json.isNull(key)) return null;
        Object value = json.opt(key);
        if (!(value instanceof String)) {
            throw new JSONException("manifest field not a string: " + key);
        }
        return (String) value;
    }

    private static boolean readCountsStrict(JSONObject json, String key,
                                            Map<String, Integer> into) {
        JSONObject counts = json.optJSONObject(key);
        if (counts == null) return false;
        Iterator<String> keys = counts.keys();
        while (keys.hasNext()) {
            String entity = keys.next();
            Object value = counts.opt(entity);
            if (!(value instanceof Number)) return false;
            double number = ((Number) value).doubleValue();
            if (number != Math.floor(number) || number < 0
                    || number > Integer.MAX_VALUE) return false;
            into.put(entity, ((Number) value).intValue());
        }
        return true;
    }

    public boolean clear(String accountId) {
        return prefs.edit().remove(key(accountId)).commit();
    }

    /**
     * A pull directive the server sent but this device has not
     * honoured yet (process death / refresh failure after the pull
     * cursor advanced past the directive page). Persisted per
     * account, separately from the manifest, so a re-bootstrap
     * manifest clear cannot drop a pending token rotation and the
     * next sync retries it even if the server does not re-send it.
     */
    public boolean pendingTokenRotation(String accountId) {
        return prefs.getBoolean("pendingRotate:" + accountId, false);
    }

    public boolean setPendingTokenRotation(String accountId,
                                           boolean pending) {
        return prefs.edit()
                .putBoolean("pendingRotate:" + accountId, pending)
                .commit();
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
}
