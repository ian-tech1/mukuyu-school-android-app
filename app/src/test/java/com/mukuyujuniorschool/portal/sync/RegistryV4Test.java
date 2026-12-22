package com.mukuyujuniorschool.portal.sync;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Registry v4: pathway/term_assessments/placements, 55-field
 * profile, unknown-field strip + received-payload hash. */
public final class RegistryV4Test {
    @Test
    public void v4EntitiesAndProfileFields() {
        assertEquals(4, SyncEntityRegistry.REGISTRY_VERSION);
        assertEquals(34, SyncEntityRegistry.all().size());
        for (String entity : new String[]{"pathway_scores",
                "term_assessments", "learner_year_placements"}) {
            assertNotNull(entity, SyncEntityRegistry.get(entity));
            assertTrue(entity, SyncEntityRegistry.get(entity).isMapped());
        }
        assertEquals(55, SyncEntityRegistry.get("school_profile")
                .fields.length);
        assertTrue(SyncEntityRegistry.get("school_profile")
                .allowsField("logoData"));
        assertTrue(SyncEntityRegistry.get("term_dates")
                .allowsField("catNote"));
        assertTrue(SyncEntityRegistry.get("term_dates")
                .allowsField("greeting"));
        // QR flags stored, publicCode never allowed.
        assertTrue(SyncEntityRegistry.get("school_profile")
                .allowsField("showQr"));
        assertFalse(SyncEntityRegistry.get("learners")
                .allowsField("publicCode"));
        assertTrue(SyncEntityRegistry.isSensitiveFieldName("apiKey"));
        assertTrue(SyncEntityRegistry.isSensitiveFieldName("sessionToken"));
        assertFalse(SyncEntityRegistry.isSensitiveFieldName("futureField"));
    }

    @Test
    public void unknownFieldsStrippedHashOverReceived() throws Exception {
        SyncEntityRegistry.EntityDef def =
                SyncEntityRegistry.get("term_dates");
        JSONObject received = new JSONObject(
                "{\"yearId\":\"y1\",\"termId\":\"t1\","
                        + "\"closingDate\":\"2026-12-01\","
                        + "\"futureAdditiveField\":\"x\"}");
        JSONObject stripped = RowApplier.stripUnknownFields(def, received);
        assertFalse(stripped.has("futureAdditiveField"));
        assertEquals("y1", stripped.getString("yearId"));
        // Hash covers the received payload incl. the unknown field,
        // so it differs from the local-subset hash and matches a
        // server hash over its full (newer) allow-list.
        String receivedHash = CanonicalJson.receivedRowHash(
                def.fields, received);
        String subsetHash = CanonicalJson.rowHash(def.fields, received);
        assertFalse(receivedHash.equals(subsetHash));
        JSONObject serverRow = new JSONObject(received.toString());
        for (String field : def.fields) {
            if (!serverRow.has(field)) {
                serverRow.put(field, JSONObject.NULL);
            }
        }
        assertEquals(receivedHash, CanonicalJson.sha256Hex(
                CanonicalJson.canonicalize(serverRow)));
    }
}
