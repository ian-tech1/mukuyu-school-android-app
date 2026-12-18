package com.mukuyujuniorschool.portal;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The Room v8 schema export must stay committed. Version 8 shipped without
 * 8.json; this test fails if the recovered export is deleted or its identity
 * hash drifts from the shipped v8 database definition. The instrumented
 * OfflineRoomV8SchemaTest validates the same file against a real migration.
 */
public class OfflineRoomSchemaExportTest {
    private static final String EXPECTED_V8_IDENTITY_HASH = "3a959f90b13f0a6834799ceb8593fb4f";
    private static final String SCHEMA_PATH =
        "schemas/com.mukuyujuniorschool.portal.OfflineRoomDatabase/8.json";

    @Test
    public void version8SchemaExportIsCommittedAndConsistent() throws Exception {
        File schema = locateSchema();
        JSONObject database = new JSONObject(
            new String(Files.readAllBytes(schema.toPath()), StandardCharsets.UTF_8))
            .getJSONObject("database");
        assertEquals(8, database.getInt("version"));
        assertEquals(EXPECTED_V8_IDENTITY_HASH, database.getString("identityHash"));
        JSONArray setupQueries = database.getJSONArray("setupQueries");
        boolean hashInSetup = false;
        for (int i = 0; i < setupQueries.length(); i++) {
            if (setupQueries.getString(i).contains(EXPECTED_V8_IDENTITY_HASH)) hashInSetup = true;
        }
        assertTrue("setupQueries must insert the v8 identity hash", hashInSetup);

        JSONObject localFirst = null;
        JSONArray entities = database.getJSONArray("entities");
        assertEquals(5, entities.length());
        for (int i = 0; i < entities.length(); i++) {
            JSONObject entity = entities.getJSONObject(i);
            if ("local_first_operations".equals(entity.getString("tableName"))) localFirst = entity;
        }
        if (localFirst == null) fail("local_first_operations entity missing from 8.json");
        JSONArray fields = localFirst.getJSONArray("fields");
        int nextAttemptIndex = -1;
        int claimedIndex = -1;
        for (int i = 0; i < fields.length(); i++) {
            String column = fields.getJSONObject(i).getString("columnName");
            if ("next_attempt_at".equals(column)) nextAttemptIndex = i;
            if ("claimed_at".equals(column)) {
                claimedIndex = i;
                assertEquals("claimedAt", fields.getJSONObject(i).getString("fieldPath"));
                assertEquals("TEXT", fields.getJSONObject(i).getString("affinity"));
                assertTrue("claimed_at must stay nullable",
                    !fields.getJSONObject(i).optBoolean("notNull", false));
            }
        }
        assertTrue("claimed_at must follow next_attempt_at, matching the entity field order",
            nextAttemptIndex >= 0 && claimedIndex == nextAttemptIndex + 1);
        assertTrue(localFirst.getString("createSql").contains("`claimed_at` TEXT"));
    }

    private static File locateSchema() {
        String[] candidates = {SCHEMA_PATH, "app/" + SCHEMA_PATH};
        for (String candidate : candidates) {
            File file = new File(candidate);
            if (file.isFile()) return file;
        }
        fail("Room v8 schema export is missing; expected committed file at app/" + SCHEMA_PATH);
        return null;
    }
}
