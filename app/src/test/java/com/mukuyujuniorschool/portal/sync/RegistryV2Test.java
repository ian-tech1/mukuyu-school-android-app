package com.mukuyujuniorschool.portal.sync;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public final class RegistryV2Test {
    private static final String[] V2 = {
            "timetable_periods", "timetable_entries", "homework_tasks",
            "homework_progress", "school_events", "textbook_assignments",
            "notifications", "notification_recipients",
            "parent_meeting_requests", "qr_parent_feedback", "documents"};

    @Test
    public void registryDeclaresV2WithAllElevenEntitiesMapped() {
        assertEquals(2, SyncEntityRegistry.REGISTRY_VERSION);
        assertEquals(31, SyncEntityRegistry.all().size());
        for (String entity : V2) {
            SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(entity);
            assertNotNull(entity, def);
            assertTrue(entity + " mapped", def.isMapped());
        }
        // Composite keys match the server registry.
        assertEquals(2, SyncEntityRegistry.get("homework_progress")
                .keyFields.length);
        assertEquals(2, SyncEntityRegistry.get("notification_recipients")
                .keyFields.length);
        // contentHash is a document integrity digest, not a secret;
        // real credential-shaped fields stay rejected.
        assertFalse(SyncEntityRegistry.isSensitiveFieldName("contentHash"));
        assertTrue(SyncEntityRegistry.isSensitiveFieldName("passwordHash"));
        assertTrue(SyncEntityRegistry.isSensitiveFieldName("publicCode"));
        assertTrue(SyncEntityRegistry.get("documents")
                .allowsField("contentHash"));
        assertFalse(SyncEntityRegistry.get("qr_parent_feedback")
                .allowsField("parentEmail"));
    }

    /**
     * Shape guard for every registry entity, present and future: a
     * new entity (the next registry version) must declare key fields
     * inside its field allow-list, one local PK column per key field,
     * and no credential-shaped field, or bootstrap/readiness breaks
     * on device instead of here.
     */
    @Test
    public void everyRegistryEntityIsWellFormed() {
        for (SyncEntityRegistry.EntityDef def
                : SyncEntityRegistry.all().values()) {
            assertTrue(def.entity + " mapped", def.isMapped());
            assertEquals(def.entity + " pk columns align with key fields",
                    def.keyFields.length, def.pkColumns.length);
            for (String keyField : def.keyFields) {
                assertTrue(def.entity + " key field " + keyField
                        + " must be in the field allow-list",
                        def.allowsField(keyField));
            }
            for (String field : def.fields) {
                assertFalse(def.entity + " must not allow sensitive field "
                        + field,
                        SyncEntityRegistry.isSensitiveFieldName(field));
            }
        }
        // Staff-only scope rows a super-admin manifest always carries.
        for (String staffOnly : new String[]{"guardian_contacts",
                "staff_directory", "admission_number_settings",
                "role_access_policy"}) {
            assertNotNull(staffOnly, SyncEntityRegistry.get(staffOnly));
            assertTrue(staffOnly + " mapped",
                    SyncEntityRegistry.get(staffOnly).isMapped());
        }
    }

    static final class CookieTransport implements SyncTransport,
            SyncTransport.CookieCapable {
        final List<String> bodies = new ArrayList<String>();
        String lastCookie;
        String lastPath;
        Response next;

        @Override public Response execute(String method, String path,
                                          String token, String body)
                throws IOException {
            bodies.add(body);
            lastPath = path;
            return next;
        }

        @Override public Response executeWithCookie(String method,
                                                    String path,
                                                    String cookieHeader,
                                                    String body)
                throws IOException {
            bodies.add(body);
            lastPath = path;
            lastCookie = cookieHeader;
            return next;
        }
    }

    private static SyncTransport.Response json(int status, String body) {
        return new SyncTransport.Response(status, body,
                new HashMap<String, String>());
    }

    @Test
    public void enrollSessionUsesCookieAndNoPassword() throws Exception {
        CookieTransport transport = new CookieTransport();
        transport.next = json(200, "{\"deviceToken\":\"tok_1\","
                + "\"actor\":{\"id\":\"usr_1\",\"role\":\"super_admin\","
                + "\"schoolId\":\"school1\"},"
                + "\"requestId\":\"r\",\"serverTime\":\"2026-12-20T00:00:00Z\"}");
        NativeSyncClient.LoginResult result = new NativeSyncClient(transport)
                .enrollSession("session=abc", "install-1", "Redmi 14C",
                        205, 34);
        assertEquals("usr_1", result.actor.getString("id"));
        assertEquals("session=abc", transport.lastCookie);
        assertTrue(transport.lastPath.endsWith("/auth/enroll-session"));
        JSONObject body = new JSONObject(transport.bodies.get(0));
        assertFalse(body.has("password"));
        assertFalse(body.has("email"));
        assertEquals(2, body.getInt("registryVersion"));
    }

    @Test
    public void enrollSessionUnavailableIsDetectedForFallback()
            throws Exception {
        CookieTransport transport = new CookieTransport();
        transport.next = json(404, "{\"error\":{\"code\":\"NOT_FOUND\","
                + "\"message\":\"no\"}}");
        try {
            new NativeSyncClient(transport).enrollSession("session=abc",
                    "install-1", "device", 205, 34);
            fail("expected SyncException");
        } catch (NativeSyncClient.ApiException e) {
            assertTrue(NativeSyncClient.isEnrollSessionUnavailable(e));
        }
        // Missing cookie never reaches the network.
        try {
            new NativeSyncClient(transport).enrollSession(null,
                    "install-1", "device", 205, 34);
            fail("expected SyncException");
        } catch (NativeSyncClient.ApiException e) {
            assertEquals("SESSION_REQUIRED", e.code);
        }
    }

    @Test
    public void bootstrapAndPullDeclareRegistryVersion2() throws Exception {
        CookieTransport transport = new CookieTransport();
        NativeSyncClient client = new NativeSyncClient(transport);
        transport.next = json(200, "{\"epoch\":1,\"snapshotSeq\":1,"
                + "\"dataScopeVersion\":\"s\",\"registryVersion\":2,"
                + "\"rows\":[],\"nextCursor\":null,\"complete\":true,"
                + "\"counts\":{},\"manifestHash\":\"m\",\"pageHash\":\"p\"}");
        client.bootstrap("tok", null, 500, null);
        assertEquals(2, new JSONObject(transport.bodies.get(0))
                .getInt("registryVersion"));
        transport.next = json(200, "{\"epoch\":1,\"changes\":[],"
                + "\"nextSeq\":1,\"highWaterSeq\":1,\"hasMore\":false,"
                + "\"directives\":[],\"dataScopeVersion\":\"s\","
                + "\"capabilityVersion\":\"c\",\"pageHash\":\"p\"}");
        client.pull("tok", 0, null, null, 500);
        assertEquals(2, new JSONObject(transport.bodies.get(1))
                .getInt("registryVersion"));
    }
}
