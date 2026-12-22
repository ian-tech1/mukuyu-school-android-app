package com.mukuyujuniorschool.portal.sync;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Contract-fixture tests against the S3/S5 shapes (mukuyujs PRs
 * #102/#103) and the frozen S7 push shape. Fake transport only; no
 * production path fakes server success.
 */
public final class NativeSyncClientContractTest {
    static final class FakeTransport implements SyncTransport {
        final List<String> requests = new ArrayList<String>();
        final List<String> bodies = new ArrayList<String>();
        Response next;
        IOException failure;

        @Override
        public Response execute(String method, String path, String token, String body)
                throws IOException {
            requests.add(method + " " + path + " token=" + (token != null));
            bodies.add(body);
            if (failure != null) throw failure;
            return next;
        }
    }

    private static SyncTransport.Response json(int status, String body) {
        return new SyncTransport.Response(status, body, new HashMap<String, String>());
    }

    @Test
    public void capabilitiesParseEnrolmentAndFeatures() throws Exception {
        FakeTransport transport = new FakeTransport();
        transport.next = json(200, "{\"protocol\":{\"current\":1,\"minSupported\":1},"
                + "\"registryVersion\":1,\"minAppVersionCode\":0,"
                + "\"enrolment\":{\"teacher\":false,\"admin\":true},"
                + "\"features\":{\"nativeAuth\":true,\"bootstrap\":false,"
                + "\"pull\":false,\"push\":false},"
                + "\"requestId\":\"req_1\",\"serverTime\":\"2026-12-18T00:00:00.000Z\"}");
        NativeSyncClient.Capabilities capabilities =
                new NativeSyncClient(transport).capabilities();
        assertEquals(1, capabilities.protocolCurrent);
        assertTrue(capabilities.enrolmentOpenFor("admin"));
        assertFalse(capabilities.enrolmentOpenFor("teacher"));
        assertFalse(capabilities.featurePush);
        assertEquals("GET /api/native/v1/capabilities token=false", transport.requests.get(0));
    }

    @Test
    public void capabilitiesParseEnrolmentTestAccountsOnly() throws Exception {
        FakeTransport transport = new FakeTransport();
        transport.next = json(200, "{\"protocol\":{\"current\":1,\"minSupported\":1},"
                + "\"registryVersion\":1,\"minAppVersionCode\":0,"
                + "\"enrolment\":{\"teacher\":true,\"admin\":true},"
                + "\"enrolmentTestAccountsOnly\":true,"
                + "\"features\":{\"nativeAuth\":true,\"bootstrap\":true,"
                + "\"pull\":true,\"push\":true},"
                + "\"requestId\":\"req_t\",\"serverTime\":\"2026-12-19T00:00:00.000Z\"}");
        NativeSyncClient.Capabilities capabilities =
                new NativeSyncClient(transport).capabilities();
        assertTrue(capabilities.enrolmentTestAccountsOnly);
        assertTrue(capabilities.enrolmentOpenFor("teacher"));
    }

    @Test
    public void capabilitiesTestAccountsOnlyDefaultsFalseAndToleratesNesting()
            throws Exception {
        FakeTransport transport = new FakeTransport();
        // Older server: field absent.
        transport.next = json(200, "{\"enrolment\":{\"teacher\":true},"
                + "\"features\":{\"nativeAuth\":true}}");
        assertFalse(new NativeSyncClient(transport).capabilities()
                .enrolmentTestAccountsOnly);
        // Nested inside the enrolment map: parsed as the flag, never
        // as a role.
        transport.next = json(200, "{\"enrolment\":{\"teacher\":true,"
                + "\"enrolmentTestAccountsOnly\":true},"
                + "\"features\":{\"nativeAuth\":true}}");
        NativeSyncClient.Capabilities nested =
                new NativeSyncClient(transport).capabilities();
        assertTrue(nested.enrolmentTestAccountsOnly);
        assertFalse(nested.enrolment.containsKey("enrolmentTestAccountsOnly"));
    }

    @Test
    public void bootstrapAndPullParseContractShapes() throws Exception {
        FakeTransport transport = new FakeTransport();
        NativeSyncClient client = new NativeSyncClient(transport);
        transport.next = json(200, "{\"epoch\":1,\"snapshotSeq\":10,"
                + "\"dataScopeVersion\":\"scope1\",\"registryVersion\":1,"
                + "\"rows\":[{\"entity\":\"grades\",\"key\":\"grd_1\",\"version\":2,"
                + "\"hash\":\"abc\",\"data\":{\"id\":\"grd_1\",\"name\":\"Grade 1\","
                + "\"level\":1,\"reportTitle\":\"Grade 1\"}}],"
                + "\"nextCursor\":null,\"complete\":true,\"counts\":{\"grades\":1},"
                + "\"manifestHash\":\"m\",\"pageHash\":\"p\","
                + "\"requestId\":\"req_2\",\"serverTime\":\"2026-12-18T00:00:00.000Z\"}");
        NativeSyncClient.BootstrapPage page = client.bootstrap("tok", null, 500, null);
        assertTrue(page.complete);
        assertEquals(10, page.snapshotSeq);
        assertEquals(1, page.rows.size());
        assertEquals(Integer.valueOf(1), page.counts.get("grades"));

        transport.next = json(200, "{\"epoch\":1,\"changes\":[{\"seq\":11,"
                + "\"entity\":\"grades\",\"key\":\"grd_1\",\"op\":\"delete\","
                + "\"version\":3,\"hash\":null,\"data\":null,\"actorId\":\"usr_1\","
                + "\"changedAt\":\"2026-12-18T00:00:00.000Z\"}],\"nextSeq\":11,"
                + "\"highWaterSeq\":11,\"hasMore\":false,\"directives\":[\"rotate_token\"],"
                + "\"dataScopeVersion\":\"scope1\",\"capabilityVersion\":\"cap1\","
                + "\"pageHash\":\"p\",\"requestId\":\"req_3\","
                + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}");
        NativeSyncClient.PullPage pull = client.pull("tok", 10, 1L, "scope1", 500);
        assertEquals(11, pull.nextSeq);
        assertEquals("delete", pull.changes.get(0).op);
        assertEquals("rotate_token", pull.directives.get(0));
    }

    @Test
    public void pullRejectsMissingHashAndInvalidCursor() throws Exception {
        String[] bodies = {
            "{\"epoch\":1,\"changes\":[],\"nextSeq\":10,\"highWaterSeq\":10,\"hasMore\":false}",
            "{\"epoch\":1,\"changes\":[],\"highWaterSeq\":10,\"hasMore\":false,\"pageHash\":\"p\"}",
            "{\"epoch\":1,\"changes\":[],\"nextSeq\":-1,\"highWaterSeq\":10,\"hasMore\":false,\"pageHash\":\"p\"}",
            "{\"epoch\":1,\"changes\":[],\"nextSeq\":10.5,\"highWaterSeq\":11,\"hasMore\":false,\"pageHash\":\"p\"}",
            "{\"epoch\":1,\"changes\":[],\"nextSeq\":12,\"highWaterSeq\":11,\"hasMore\":false,\"pageHash\":\"p\"}",
            "{\"epoch\":1,\"changes\":[],\"nextSeq\":10,\"highWaterSeq\":11,\"hasMore\":true,\"pageHash\":\"p\"}"};
        for (String body : bodies) {
            FakeTransport transport = new FakeTransport();
            transport.next = json(200, body);
            try {
                new NativeSyncClient(transport).pull("tok", 10, 1L, null, 10);
                fail("expected invalid page rejection: " + body);
            } catch (NativeSyncClient.ApiException expected) {
                // No page returned, so nothing can be applied/cursor-advanced.
            }
        }
    }

    @Test
    public void errorEnvelopeMapsToTypedException() throws Exception {
        FakeTransport transport = new FakeTransport();
        transport.next = new SyncTransport.Response(429,
                "{\"error\":{\"code\":\"RATE_LIMITED\",\"message\":\"Slow down.\","
                        + "\"retryable\":true},\"requestId\":\"req_9\","
                        + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}",
                Collections.singletonMap("Retry-After", "45"));
        try {
            new NativeSyncClient(transport).pull("tok", 0, null, null, 10);
            fail("expected ApiException");
        } catch (NativeSyncClient.ApiException e) {
            assertEquals("RATE_LIMITED", e.code);
            assertTrue(e.retryable);
            assertEquals(45, e.retryAfterSeconds);
            assertEquals("req_9", e.requestId);
        }
    }

    @Test
    public void pushPayloadAndResultsFollowFrozenContract() throws Exception {
        NativeSyncClient.PushOperation op = new NativeSyncClient.PushOperation();
        op.operationId = "op-1";
        op.entity = "marks";
        op.kind = "upsert";
        op.key = "lrn_1|sub_1|exm_1|yr_1|trm_1";
        op.baseVersion = 2L;
        op.baseHash = "basehash";
        op.data = new JSONObject("{\"learnerId\":\"lrn_1\",\"score\":90}");
        op.clientCreatedAt = "2026-12-18T00:00:00.000Z";
        JSONObject payload = NativeSyncClient.buildPushPayload(
                1, "scope1", Collections.singletonList(op));
        JSONObject sent = payload.getJSONArray("operations").getJSONObject(0);
        assertEquals("op-1", sent.getString("operationId"));
        assertEquals(2, sent.getLong("baseVersion"));
        assertEquals(90, sent.getJSONObject("data").getInt("score"));

        FakeTransport transport = new FakeTransport();
        transport.next = json(200, "{\"results\":[{\"operationId\":\"op-1\","
                + "\"status\":\"conflict\",\"entity\":\"marks\","
                + "\"key\":\"lrn_1|sub_1|exm_1|yr_1|trm_1\","
                + "\"code\":\"VERSION_CONFLICT\",\"serverVersion\":3,"
                + "\"serverHash\":\"srv\",\"serverData\":{\"score\":85},"
                + "\"serverChangedBy\":\"usr_2\"}],\"requestId\":\"req_4\","
                + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}");
        List<NativeSyncClient.PushResult> results = new NativeSyncClient(transport)
                .push("tok", 1, "scope1", Collections.singletonList(op));
        assertEquals("conflict", results.get(0).status);
        assertEquals(Long.valueOf(3), results.get(0).serverVersion);
        assertEquals(85, results.get(0).serverData.getInt("score"));
    }

    @Test
    public void legacyWrappedPayloadUnwrapsForPush() throws Exception {
        JSONObject wrapped = new JSONObject("{\"operationId\":\"op-9\",\"entity\":\"marks\","
                + "\"kind\":\"upsert\",\"key\":\"k\",\"data\":{\"score\":70},"
                + "\"legacy\":{\"generation\":1}}");
        assertEquals(70, OutboxProcessor.extractData(wrapped.toString()).getInt("score"));
        JSONObject plain = new JSONObject("{\"score\":71}");
        assertEquals(71, OutboxProcessor.extractData(plain.toString()).getInt("score"));
    }
}
