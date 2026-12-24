package com.mukuyujuniorschool.portal.sync;

import com.mukuyujuniorschool.portal.structured.OutboxOperationEntity;
import java.util.HashMap;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * SYNC/AUTH tranche 2026-12-24: pull causality strictness, honest
 * error-code classification, ack identity, sweep key mapping.
 * Fake values only.
 */
public final class SyncAuthTrancheTest {

    private static SyncTransport.Response json(String body) {
        return new SyncTransport.Response(200, body, new HashMap<String, String>());
    }

    private static NativeSyncClient clientReturning(String body) {
        final SyncTransport.Response response = json(body);
        return new NativeSyncClient(new SyncTransport() {
            @Override public Response execute(String method, String path,
                                              String token, String requestBody) {
                return response;
            }
        });
    }

    private static String pullBody(String changes) {
        return "{\"epoch\":1,\"changes\":[" + changes + "],\"nextSeq\":12,"
                + "\"highWaterSeq\":12,\"hasMore\":false,\"directives\":[],"
                + "\"pageHash\":\"p\"}";
    }

    @Test
    public void pullRejectsDuplicateSeqUnknownOpAndMissingKey() throws Exception {
        String change = "{\"seq\":11,\"entity\":\"grades\",\"key\":\"grd_1\","
                + "\"op\":\"upsert\",\"version\":1,\"hash\":null,\"data\":{}}";
        String[] bodies = {
            pullBody(change + "," + change),
            pullBody(change.replace("\"upsert\"", "\"merge\"")),
            pullBody(change.replace("\"key\":\"grd_1\",", "")),
            pullBody(change.replace("\"version\":1", "\"version\":1.5")),
            pullBody(change.replace("\"seq\":11", "\"seq\":11.5")),
            // Epoch missing entirely: causality cannot be checked.
            pullBody(change).replace("\"epoch\":1,", ""),
        };
        for (String body : bodies) {
            try {
                clientReturning(body).pull("tok", 10, 1L, null, 10);
                fail("expected invalid page rejection: " + body);
            } catch (NativeSyncClient.ApiException expected) {
                assertEquals("SYNC_PAGE_INVALID".equals(expected.code)
                        || "SYNC_CURSOR_INVALID".equals(expected.code), true);
            }
        }
    }

    @Test
    public void bootstrapRejectsFractionalCountsAndMissingEpoch()
            throws Exception {
        String[] bodies = {
            "{\"epoch\":1,\"snapshotSeq\":10,\"rows\":[],\"complete\":true,"
                    + "\"counts\":{\"grades\":1.5}}",
            "{\"snapshotSeq\":10,\"rows\":[],\"complete\":true,"
                    + "\"counts\":{\"grades\":1}}",
            "{\"epoch\":1,\"snapshotSeq\":10,\"complete\":true,"
                    + "\"counts\":{\"grades\":1},\"rows\":[{\"entity\":\"grades\"}]}",
        };
        for (String body : bodies) {
            try {
                clientReturning(body).bootstrap("tok", null, 10, null);
                fail("expected invalid bootstrap rejection: " + body);
            } catch (NativeSyncClient.ApiException expected) {
                // Nothing returned, so nothing can be applied.
            }
        }
    }

    @Test
    public void bareHttpStatusClassifiesHonestly() {
        assertEquals("DEVICE_TOKEN_INVALID", new NativeSyncClient.ApiException(
                "INTERNAL", "x", 401, false, 0, null, null, null).effectiveCode());
        assertEquals("REBOOTSTRAP_REQUIRED", new NativeSyncClient.ApiException(
                "INTERNAL", "x", 409, false, 0, null, null, null).effectiveCode());
        assertEquals("UPGRADE_REQUIRED", new NativeSyncClient.ApiException(
                null, "x", 426, false, 0, null, null, null).effectiveCode());
        // A specific server code is never overwritten.
        assertEquals("EPOCH_CHANGED", new NativeSyncClient.ApiException(
                "EPOCH_CHANGED", "x", 409, false, 0, null, null, null)
                .effectiveCode());
        assertEquals("RATE_LIMITED", new NativeSyncClient.ApiException(
                "RATE_LIMITED", "x", 429, true, 0, null, null, null)
                .effectiveCode());
    }

    @Test
    public void ackMustMatchOperationEntityAndKey() {
        OutboxOperationEntity row = new OutboxOperationEntity();
        row.entity = "marks";
        row.entityKey = "lrn_1|sub_1";
        NativeSyncClient.PushResult result = new NativeSyncClient.PushResult();
        result.entity = "marks";
        result.key = "lrn_1|sub_1";
        assertTrue(OutboxProcessor.isResultForRow(row, result));
        result.key = "lrn_2|sub_1";
        assertFalse(OutboxProcessor.isResultForRow(row, result));
        result.key = "lrn_1|sub_1";
        result.entity = "learners";
        assertFalse(OutboxProcessor.isResultForRow(row, result));
        // Older servers may omit entity/key; operationId still binds.
        result.entity = null;
        result.key = null;
        assertTrue(OutboxProcessor.isResultForRow(row, result));
    }

    @Test
    public void sweepLocalKeyMappingReversesStorageShapes() {
        assertEquals("90", RowApplier.localKeyForEntity(
                "grading_bands", new String[]{"band-90"}));
        assertEquals("gc_1", RowApplier.localKeyForEntity(
                "guardian_contacts", new String[]{"gc_1-email"}));
        assertEquals("gc_1", RowApplier.localKeyForEntity(
                "guardian_contacts", new String[]{"gc_1"}));
        assertEquals("7", RowApplier.localKeyForEntity(
                "role_access_policy", new String[]{"role_access_policy:7"}));
        assertEquals("lrn_1|sub_1", RowApplier.localKeyForEntity(
                "marks", new String[]{"lrn_1", "sub_1"}));
        // Escaping round-trips through entityKey.
        assertEquals("a%7Cb", RowApplier.localKeyForEntity(
                "grades", new String[]{"a|b"}));
    }
}
