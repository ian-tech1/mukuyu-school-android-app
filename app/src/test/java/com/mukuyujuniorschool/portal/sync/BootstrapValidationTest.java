package com.mukuyujuniorschool.portal.sync;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Pure bootstrap-validation helpers: manifest shortfalls, transient
 * classification and dependency-rank page sorting. */
public final class BootstrapValidationTest {

    @Test
    public void shortfallsNameAppliedAndExpectedPerEntity() {
        SyncManifestStore.Manifest manifest = new SyncManifestStore.Manifest();
        manifest.counts.put("learners", 600);
        manifest.counts.put("marks", 6982);
        manifest.appliedCounts.put("learners", 600);
        manifest.appliedCounts.put("marks", 1864);
        assertFalse(manifest.countsSatisfied());
        assertEquals("[marks 1864/6982]", manifest.shortfalls().toString());
        assertEquals(7582, manifest.totalExpected());
        assertEquals(2464, manifest.totalApplied());
        manifest.appliedCounts.put("marks", 6982);
        assertTrue(manifest.countsSatisfied());
        assertTrue(manifest.shortfalls().isEmpty());
    }

    @Test
    public void transientClassificationCoversNetwork5xxAnd429Only() {
        assertTrue(SyncEngine.isTransient(api("INTERNAL", 503, true)));
        assertTrue(SyncEngine.isTransient(api("INTERNAL", 500, false)));
        assertTrue(SyncEngine.isTransient(api("RATE_LIMITED", 429, false)));
        assertFalse(SyncEngine.isTransient(api("DEVICE_TOKEN_INVALID", 401, false)));
        assertFalse(SyncEngine.isTransient(api("INTEGRITY_FAILED", 422, false)));
        assertFalse(SyncEngine.isTransient(api("SYNC_DISABLED", 403, false)));
    }

    private SyncManifestStore.Manifest validManifest() {
        SyncManifestStore.Manifest manifest = new SyncManifestStore.Manifest();
        manifest.epoch = 1;
        manifest.snapshotSeq = 10;
        manifest.manifestHash =
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        manifest.registryVersion = SyncEntityRegistry.REGISTRY_VERSION;
        for (String entity : new String[] {"grades", "academic_years",
                "terms", "subjects", "learners"}) {
            manifest.counts.put(entity, 2);
            manifest.appliedCounts.put(entity, 2);
        }
        manifest.pagesComplete = true;
        manifest.completedAt = "2026-12-22T00:00:00.000Z";
        return manifest;
    }

    @Test
    public void manifestValidationRejectsCorruptCompletionClaims() {
        assertTrue(validManifest().isValid());
        SyncManifestStore.Manifest m = validManifest();
        m.completedAt = "2026-12-22T00:00:00.000Z";
        m.pagesComplete = false;
        assertFalse(m.isValid());
        m = validManifest();
        m.appliedCounts.put("learners", 1);
        assertFalse("pagesComplete with short counts", m.isValid());
        m = validManifest();
        m.counts.remove("terms");
        m.appliedCounts.remove("terms");
        assertFalse("reference entity missing", m.isValid());
        m = validManifest();
        m.counts.put("learners", -1);
        assertFalse(m.isValid());
        m = validManifest();
        m.appliedCounts.put("learners", 3);
        assertFalse("applied exceeds expected", m.isValid());
        m = validManifest();
        m.manifestHash = "not-a-hash";
        assertFalse(m.isValid());
        m = validManifest();
        m.registryVersion = 0;
        assertFalse("complete without registry", m.isValid());
        m = validManifest();
        m.counts.clear();
        m.appliedCounts.clear();
        assertFalse(m.isValid());
        // Intermediate (not complete) manifest may be short.
        m = validManifest();
        m.pagesComplete = false;
        m.completedAt = null;
        m.appliedCounts.put("learners", 1);
        assertTrue(m.isValid());
    }

    @Test
    public void apiStatusClassificationPreservesQueuedWorkKinds() {
        assertTrue(api("INTERNAL", 401, false).isAuthFailure());
        assertTrue(api("INTERNAL", 403, false).isPushUnavailable());
        assertTrue(api("INTERNAL", 409, false).needsRebootstrap());
        assertTrue(api("INTERNAL", 426, false).isUpgradeRequired());
        assertTrue(api("DEVICE_TOKEN_INVALID", 400, false).isAuthFailure());
        assertTrue(api("REBOOTSTRAP_REQUIRED", 400, false)
                .needsRebootstrap());
        assertFalse(api("INTERNAL", 503, true).isAuthFailure());
    }

    private NativeSyncClient.ApiException api(String code, int status, boolean retryable) {
        return new NativeSyncClient.ApiException(
                code, "message", status, retryable, 0, null, null, null);
    }

    @Test
    public void bootstrapRowsSortParentsBeforeChildrenStably() {
        List<NativeSyncClient.BootstrapRow> rows =
                new ArrayList<NativeSyncClient.BootstrapRow>();
        rows.add(row("marks", "m1"));
        rows.add(row("learners", "l1"));
        rows.add(row("future_entity", "x1"));
        rows.add(row("grades", "g1"));
        rows.add(row("streams", "s1"));
        rows.add(row("learners", "l2"));
        List<NativeSyncClient.BootstrapRow> sorted =
                SyncEngine.sortedBootstrapRows(rows);
        assertEquals("grades", sorted.get(0).entity);
        assertEquals("streams", sorted.get(1).entity);
        assertEquals("l1", sorted.get(2).key);
        assertEquals("l2", sorted.get(3).key);
        assertEquals("marks", sorted.get(4).entity);
        assertEquals("future_entity", sorted.get(5).entity);
    }

    private NativeSyncClient.BootstrapRow row(String entity, String key) {
        NativeSyncClient.BootstrapRow row = new NativeSyncClient.BootstrapRow();
        row.entity = entity;
        row.key = key;
        return row;
    }

    @Test
    public void everyServerRegistryEntityIsMappedLocally() {
        // Server registry v4 has 34 entities; every
        // one must be mapped locally or bootstrap completeness fails.
        assertEquals(34, SyncEntityRegistry.all().size());
        for (SyncEntityRegistry.EntityDef def
                : SyncEntityRegistry.all().values()) {
            assertTrue(def.entity + " must be mapped", def.isMapped());
        }
        assertTrue(SyncEntityRegistry.get("guardian_contacts") != null);
        assertTrue(SyncEntityRegistry.get("admission_number_settings")
                .isMapped());
    }
}
