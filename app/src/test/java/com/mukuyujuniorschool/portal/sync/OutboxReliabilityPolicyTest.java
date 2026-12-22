package com.mukuyujuniorschool.portal.sync;

import com.mukuyujuniorschool.portal.structured.OutboxOperationEntity;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Reliability policies (2026-12-22 audit): an operation id that may
 * have reached the server is never reused for different content, a
 * duplicate replay of a conflict/rejection is not an acknowledgement,
 * 429/5xx are transient, and a corrupt payload is never pushed as an
 * empty substitute.
 */
public final class OutboxReliabilityPolicyTest {

    @Test
    public void onlyProvablyUnsentPendingMayCoalesce() {
        assertFalse(OutboxWriter.mayHaveReachedServer("pending", 0, null, null, null));
        // Sent and returned to pending / interrupted sends.
        assertTrue(OutboxWriter.mayHaveReachedServer("pending", 1, null, null, null));
        assertTrue(OutboxWriter.mayHaveReachedServer(
                "pending", 0, "2026-12-22T00:00:00.000Z", null, null));
        assertTrue(OutboxWriter.mayHaveReachedServer(
                "pending", 0, null, "CLAIM_RECLAIMED", null));
        assertTrue(OutboxWriter.mayHaveReachedServer(
                "pending", 0, null, null, "Imported while in flight"));
        // Every non-pending state was claimed or sent.
        assertTrue(OutboxWriter.mayHaveReachedServer("failed", 0, null, null, null));
        assertTrue(OutboxWriter.mayHaveReachedServer("in_flight", 0, null, null, null));
        assertTrue(OutboxWriter.mayHaveReachedServer("blocked", 0, null, null, null));
        assertTrue(OutboxWriter.mayHaveReachedServer("conflicted", 0, null, null, null));
    }

    @Test
    public void duplicateReplayOfConflictOrRejectionIsNotApplied() {
        NativeSyncClient.PushResult applied = new NativeSyncClient.PushResult();
        applied.status = "duplicate";
        applied.version = 5L;
        applied.hash = "hash";
        assertEquals("duplicate", OutboxProcessor.effectiveStatus(applied));

        NativeSyncClient.PushResult conflict = new NativeSyncClient.PushResult();
        conflict.status = "duplicate";
        conflict.code = "VERSION_CONFLICT";
        conflict.serverVersion = 6L;
        conflict.serverData = new JSONObject();
        assertEquals("conflict", OutboxProcessor.effectiveStatus(conflict));

        NativeSyncClient.PushResult rejected = new NativeSyncClient.PushResult();
        rejected.status = "duplicate";
        rejected.code = "PERMISSION_DENIED";
        assertEquals("rejected", OutboxProcessor.effectiveStatus(rejected));

        NativeSyncClient.PushResult plain = new NativeSyncClient.PushResult();
        plain.status = "applied";
        assertEquals("applied", OutboxProcessor.effectiveStatus(plain));
    }

    @Test
    public void rateLimitAndServerErrorsAreTransient() {
        assertTrue(SyncEngine.isTransient(apiError(429, false)));
        assertTrue(SyncEngine.isTransient(apiError(500, false)));
        assertTrue(SyncEngine.isTransient(apiError(503, false)));
        assertTrue(SyncEngine.isTransient(apiError(400, true)));
        assertFalse(SyncEngine.isTransient(apiError(400, false)));
        assertFalse(SyncEngine.isTransient(apiError(401, false)));
        assertFalse(SyncEngine.isTransient(apiError(404, false)));
    }

    private static NativeSyncClient.ApiException apiError(int status, boolean retryable) {
        return new NativeSyncClient.ApiException("CODE", "message", status, retryable,
                0, null, null, null);
    }

    @Test
    public void wireBaseVersionAndHashMatchServerContract() {
        assertEquals(Long.valueOf(0L), OutboxProcessor.baseVersionForWire(null));
        assertEquals(Long.valueOf(7L), OutboxProcessor.baseVersionForWire(7L));
        String hash = "0123456789abcdef0123456789abcdef"
                + "0123456789abcdef0123456789abcdef";
        assertEquals(hash, OutboxProcessor.baseHashForWire(hash));
        assertNull(OutboxProcessor.baseHashForWire(null));
        assertNull(OutboxProcessor.baseHashForWire("basehash"));
        assertNull(OutboxProcessor.baseHashForWire(hash.toUpperCase()));
    }

    @Test
    public void corruptPayloadIsNotParseable() {
        OutboxOperationEntity row = new OutboxOperationEntity();
        row.kind = "upsert";
        row.payloadJson = "{\"score\":90}";
        assertTrue(OutboxProcessor.isPayloadParseable(row));
        row.payloadJson = "{not json";
        assertFalse(OutboxProcessor.isPayloadParseable(row));
        row.payloadJson = "";
        assertFalse(OutboxProcessor.isPayloadParseable(row));
        row.kind = "delete";
        assertTrue(OutboxProcessor.isPayloadParseable(row));
        row.payloadJson = "{}";
        assertTrue(OutboxProcessor.isPayloadParseable(row));
    }
}
