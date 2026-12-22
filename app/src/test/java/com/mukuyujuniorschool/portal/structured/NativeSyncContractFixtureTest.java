package com.mukuyujuniorschool.portal.structured;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Guards the shared native-sync contract fixture. The duplicate fixture in
 * the server repository (ian-tech1/mukuyujs) must stay byte-identical in
 * content; change both together and bump protocol/registry versions as
 * the contract requires.
 */
public final class NativeSyncContractFixtureTest {
    @Test
    public void contractFixtureShape() throws Exception {
        InputStream in = getClass().getResourceAsStream("/native-sync-contract.json");
        assertNotNull("native-sync-contract.json on test classpath", in);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
        in.close();
        JSONObject contract = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        assertEquals(1, contract.getInt("protocolVersion"));
        assertEquals(4, contract.getInt("registryVersion"));
        assertEquals(34, contract.getJSONArray("entities").length());
        // Pin entity + field lists against the live registry so
        // fixture and code cannot drift apart again.
        org.json.JSONArray entities = contract.getJSONArray("entities");
        org.json.JSONObject fields = contract.getJSONObject("fields");
        assertEquals(entities.length(),
                com.mukuyujuniorschool.portal.sync.SyncEntityRegistry
                        .all().size());
        for (int i = 0; i < entities.length(); i++) {
            String entity = entities.getString(i);
            com.mukuyujuniorschool.portal.sync.SyncEntityRegistry
                    .EntityDef def = com.mukuyujuniorschool.portal.sync
                    .SyncEntityRegistry.get(entity);
            assertNotNull(entity, def);
            org.json.JSONArray expected = fields.getJSONArray(entity);
            assertEquals(entity + " field count",
                    def.fields.length, expected.length());
            for (int j = 0; j < expected.length(); j++) {
                assertEquals(entity + " field " + j,
                        def.fields[j], expected.getString(j));
            }
        }
        assertEquals(55, fields.getJSONArray("school_profile").length());
        JSONObject op = contract.getJSONObject("operationExample");
        assertEquals("marks", op.getString("entity"));
        assertEquals("upsert", op.getString("kind"));
        assertEquals(74, op.getJSONObject("data").getInt("score"));
        assertTrue(op.isNull("baseHash"));
        assertEquals(5, contract.getJSONArray("statuses").length());
    }
}
