package com.mukuyujuniorschool.portal.sync;

import android.content.Context;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import com.mukuyujuniorschool.portal.structured.MarkEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.SyncStateEntity;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A5 engine tests on the API 23 emulator: resumable bootstrap with
 * manifest/page verification, delta reconciliation, push
 * acknowledgement handling and failure preservation. The fake transport
 * serves contract fixtures computed with the same canonical hashing the
 * server uses; production code never fakes server success.
 */
@RunWith(AndroidJUnit4.class)
public final class SyncEngineInstrumentedTest {
    private static final String ACCOUNT = "usr_teacher1";
    private MukuyuNativeDatabase db;
    private Context context;
    private FakeServer server;
    private SyncManifestStore manifestStore;

    /** Minimal contract-faithful fake: capabilities/bootstrap/pull/push/checkpoint. */
    static final class FakeServer implements SyncTransport {
        boolean pushFeature;
        /** Fail page 2 this many times before serving it. */
        int failBootstrapPage2Times;
        /** Page 1, second row: row hash wrong (page hash still valid). */
        boolean corruptBootstrapSecondRow;
        /** Pull page: one good change, then a bad-hash change. */
        boolean corruptPullPage;
        boolean authFails;
        String pushMode = "applied";
        /** Whole-batch push HTTP status (e.g. 429), 0 = normal results. */
        int pushHttpStatus;
        final List<JSONObject> pushedOps = new ArrayList<JSONObject>();
        int bootstrapCalls;
        int pullCalls;
        int capabilitiesCalls;
        int refreshCalls;
        /** Whole-pull HTTP status (e.g. 403), 0 = normal page. */
        int pullHttpStatus;
        /** Epoch served on pull pages; bump to simulate restore. */
        long pullEpoch = 1;
        /** Directives for the next pull page only, then cleared. */
        String nextPullDirectives;
        /** Push feature advertised from the 2nd capabilities call. */
        Boolean pushFeatureOnRecheck;
        String lastPushToken;
        String lastCheckpointToken;
        final List<String> paths = new ArrayList<String>();

        @Override
        public Response execute(String method, String path, String token, String body)
                throws IOException {
            paths.add(path);
            try {
                if (path.endsWith("/capabilities")) {
                    capabilitiesCalls++;
                    boolean advertisedPush = capabilitiesCalls > 1
                            && pushFeatureOnRecheck != null
                            ? pushFeatureOnRecheck : pushFeature;
                    return json("{\"protocol\":{\"current\":1,\"minSupported\":1},"
                            + "\"registryVersion\":" + SyncEntityRegistry.REGISTRY_VERSION + ",\"minAppVersionCode\":0,"
                            + "\"enrolment\":{\"teacher\":true},"
                            + "\"features\":{\"nativeAuth\":true,\"bootstrap\":true,"
                            + "\"pull\":true,\"push\":" + advertisedPush + "},"
                            + "\"requestId\":\"req_c\",\"serverTime\":\"2026-12-18T00:00:00.000Z\"}");
                }
                if (authFails) {
                    return new Response(401,
                            "{\"error\":{\"code\":\"DEVICE_TOKEN_INVALID\","
                                    + "\"message\":\"Sign in online again.\",\"retryable\":false},"
                                    + "\"requestId\":\"req_a\","
                                    + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}",
                            new HashMap<String, String>());
                }
                if (path.endsWith("/sync/bootstrap")) {
                    bootstrapCalls++;
                    JSONObject request = new JSONObject(body);
                    boolean secondPage = request.has("cursor");
                    if (secondPage && failBootstrapPage2Times > 0) {
                        failBootstrapPage2Times--;
                        throw new IOException("simulated drop");
                    }
                    return json(bootstrapPage(secondPage));
                }
                if (path.endsWith("/auth/refresh")) {
                    refreshCalls++;
                    return json("{\"deviceId\":\"dev_1\","
                            + "\"deviceToken\":\"rotated-token\","
                            + "\"tokenExpiresAt\":\"2027-02-01T00:00:00.000Z\","
                            + "\"actor\":{\"id\":\"" + ACCOUNT
                            + "\",\"role\":\"teacher\"},"
                            + "\"requestId\":\"req_r\","
                            + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}");
                }
                if (path.endsWith("/sync/pull")) {
                    pullCalls++;
                    if (pullHttpStatus > 0) {
                        return new Response(pullHttpStatus,
                                "{\"error\":{\"code\":\"FORBIDDEN\","
                                        + "\"message\":\"Pull refused.\","
                                        + "\"retryable\":false},"
                                        + "\"requestId\":\"req_pf\","
                                        + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}",
                                new HashMap<String, String>());
                    }
                    return json(pullPage());
                }
                if (path.endsWith("/sync/checkpoint")) {
                    lastCheckpointToken = token;
                    return json("{\"epoch\":1,\"ackedSeq\":12,\"highWaterSeq\":12,"
                            + "\"requestId\":\"req_k\","
                            + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}");
                }
                if (path.endsWith("/sync/push")) {
                    lastPushToken = token;
                    if (pushHttpStatus > 0) {
                        Map<String, String> headers = new HashMap<String, String>();
                        headers.put("Retry-After", "1");
                        String code = pushHttpStatus == 401
                                ? "DEVICE_TOKEN_INVALID"
                                : pushHttpStatus == 403 ? "FORBIDDEN"
                                : pushHttpStatus == 409
                                        ? "REBOOTSTRAP_REQUIRED"
                                : pushHttpStatus == 426
                                        ? "UPGRADE_REQUIRED"
                                        : "RATE_LIMITED";
                        return new Response(pushHttpStatus,
                                "{\"error\":{\"code\":\"" + code + "\","
                                        + "\"message\":\"Refused.\",\"retryable\":false},"
                                        + "\"requestId\":\"req_429\","
                                        + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}",
                                headers);
                    }
                    JSONObject request = new JSONObject(body);
                    JSONArray ops = request.getJSONArray("operations");
                    JSONArray results = new JSONArray();
                    for (int i = 0; i < ops.length(); i++) {
                        JSONObject op = ops.getJSONObject(i);
                        pushedOps.add(op);
                        JSONObject result = new JSONObject();
                        result.put("operationId", op.getString("operationId"));
                        result.put("entity", op.getString("entity"));
                        result.put("key", op.getString("key"));
                        if ("applied".equals(pushMode)) {
                            result.put("status", "applied");
                            result.put("version", 5);
                            result.put("hash", "appliedhash");
                            result.put("seq", 13);
                        } else if ("conflict".equals(pushMode)) {
                            result.put("status", "conflict");
                            result.put("code", "VERSION_CONFLICT");
                            result.put("serverVersion", 6);
                            result.put("serverHash", "serverhash");
                            result.put("serverData", new JSONObject("{\"score\":85}"));
                        } else if ("duplicateConflict".equals(pushMode)) {
                            // Lost first response: replay of a stored
                            // conflict result under status duplicate.
                            result.put("status", "duplicate");
                            result.put("code", "VERSION_CONFLICT");
                            result.put("serverVersion", 6);
                            result.put("serverHash", "serverhash");
                            result.put("serverData", new JSONObject("{\"score\":85}"));
                        } else if ("blocked".equals(pushMode)) {
                            result.put("status", "rejected");
                            result.put("code", "PERMISSION_DENIED");
                            result.put("message", "Marks are locked for this exam.");
                        } else {
                            result.put("status", "deferred");
                            result.put("code", "DEPENDENCY_FAILED");
                        }
                        results.put(result);
                    }
                    JSONObject out = new JSONObject();
                    out.put("results", results);
                    out.put("requestId", "req_p");
                    out.put("serverTime", "2026-12-18T00:00:00.000Z");
                    return json(out.toString());
                }
                return new Response(404, "{\"error\":{\"code\":\"NOT_FOUND\","
                        + "\"message\":\"Not here.\",\"retryable\":false},"
                        + "\"requestId\":\"req_404\","
                        + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}",
                        new HashMap<String, String>());
            } catch (Exception e) {
                throw new IOException(e);
            }
        }

        private Response json(String body) {
            return new Response(200, body, new HashMap<String, String>());
        }

        private JSONObject row(String entity, String key, JSONObject data) throws Exception {
            JSONObject row = new JSONObject();
            row.put("entity", entity);
            row.put("key", key);
            row.put("version", 1);
            row.put("hash", CanonicalJson.rowHash(
                    SyncEntityRegistry.get(entity).fields, data));
            row.put("data", data);
            return row;
        }

        private String bootstrapPage(boolean secondPage) throws Exception {
            JSONArray rows = new JSONArray();
            if (!secondPage) {
                rows.put(row("grades", "grd_1", new JSONObject(
                        "{\"id\":\"grd_1\",\"name\":\"Grade 1\",\"level\":1,"
                                + "\"reportTitle\":\"Grade 1\"}")));
                rows.put(row("streams", "str_1", new JSONObject(
                        "{\"id\":\"str_1\",\"gradeId\":\"grd_1\",\"name\":\"East\","
                                + "\"classTeacherLabel\":\"\",\"sort\":1}")));
                rows.put(row("subjects", "sub_1", new JSONObject(
                        "{\"id\":\"sub_1\",\"name\":\"Mathematics\",\"shortName\":\"MATH\","
                                + "\"sort\":1}")));
                rows.put(row("exams", "exm_1", new JSONObject(
                        "{\"id\":\"exm_1\",\"name\":\"Midterm\",\"code\":\"MID\",\"sort\":1}")));
                rows.put(row("academic_years", "yr_1", new JSONObject(
                        "{\"id\":\"yr_1\",\"name\":\"2026\",\"sort\":1}")));
                rows.put(row("terms", "trm_1", new JSONObject(
                        "{\"id\":\"trm_1\",\"name\":\"Term 1\",\"sort\":1}")));
            } else {
                rows.put(row("learners", "lrn_1", new JSONObject(
                        "{\"id\":\"lrn_1\",\"roll\":1,\"fullName\":\"Test Learner\","
                                + "\"gender\":\"F\",\"gradeId\":\"grd_1\",\"streamId\":\"str_1\","
                                + "\"status\":\"active\",\"admissionNumber\":\"ADM1\","
                                + "\"cohortYear\":\"2026\"}")));
                rows.put(row("marks", "lrn_1|sub_1|exm_1|yr_1|trm_1", new JSONObject(
                        "{\"learnerId\":\"lrn_1\",\"subjectId\":\"sub_1\",\"examId\":\"exm_1\","
                                + "\"score\":80,\"yearId\":\"yr_1\",\"termId\":\"trm_1\","
                                + "\"gradeId\":\"grd_1\",\"streamId\":\"str_1\","
                                + "\"status\":\"entered\"}")));
            }
            if (corruptBootstrapSecondRow && !secondPage) {
                // Corrupt after the good first row so a partial commit
                // would leave the grade stored; pageHash below is
                // computed over this hash, so only the row-level
                // integrity check in RowApplier can catch it.
                rows.getJSONObject(1).put("hash",
                        "0000000000000000000000000000000000000000000000000000000000000000");
            }
            JSONObject counts = new JSONObject();
            counts.put("grades", 1); counts.put("streams", 1); counts.put("subjects", 1);
            counts.put("exams", 1); counts.put("academic_years", 1); counts.put("terms", 1);
            counts.put("learners", 1); counts.put("marks", 1);
            JSONObject manifest = new JSONObject();
            manifest.put("epoch", 1);
            manifest.put("snapshotSeq", 10);
            manifest.put("dataScopeVersion", "scope1");
            manifest.put("counts", counts);
            JSONArray pageRows = new JSONArray();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject r = rows.getJSONObject(i);
                JSONObject entry = new JSONObject();
                entry.put("entity", r.getString("entity"));
                entry.put("key", r.getString("key"));
                entry.put("version", r.getLong("version"));
                entry.put("hash", r.getString("hash"));
                pageRows.put(entry);
            }
            JSONObject page = new JSONObject();
            page.put("epoch", 1);
            page.put("snapshotSeq", 10);
            page.put("dataScopeVersion", "scope1");
            page.put("registryVersion", SyncEntityRegistry.REGISTRY_VERSION);
            page.put("rows", rows);
            page.put("nextCursor", secondPage ? JSONObject.NULL : "cursor-page-2");
            page.put("complete", secondPage);
            page.put("counts", counts);
            page.put("manifestHash",
                    CanonicalJson.sha256Hex(CanonicalJson.canonicalize(manifest)));
            page.put("pageHash",
                    CanonicalJson.sha256Hex(CanonicalJson.canonicalize(pageRows)));
            page.put("requestId", "req_b");
            page.put("serverTime", "2026-12-18T00:00:00.000Z");
            return page.toString();
        }

        private String pullPage() throws Exception {
            JSONObject page = new JSONObject();
            page.put("epoch", pullEpoch);
            JSONArray changes = new JSONArray();
            JSONArray hashEntries = new JSONArray();
            long nextSeq = 12;
            if (corruptPullPage) {
                // Good change first, bad-hash change second, nextSeq far
                // ahead: a partial commit would store grd_2 and jump
                // the cursor to 99, losing the failed change forever.
                JSONObject goodData = new JSONObject(
                        "{\"id\":\"grd_2\",\"name\":\"Grade 2\",\"level\":2,"
                                + "\"reportTitle\":\"Grade 2\"}");
                JSONObject good = new JSONObject();
                good.put("seq", 13);
                good.put("entity", "grades");
                good.put("key", "grd_2");
                good.put("op", "upsert");
                good.put("version", 1);
                good.put("hash", CanonicalJson.rowHash(
                        SyncEntityRegistry.get("grades").fields, goodData));
                good.put("data", goodData);
                changes.put(good);
                JSONObject badData = new JSONObject(
                        "{\"id\":\"str_9\",\"gradeId\":\"grd_2\","
                                + "\"name\":\"West\",\"classTeacherLabel\":\"\","
                                + "\"sort\":1}");
                JSONObject bad = new JSONObject();
                bad.put("seq", 14);
                bad.put("entity", "streams");
                bad.put("key", "str_9");
                bad.put("op", "upsert");
                bad.put("version", 1);
                bad.put("hash",
                        "0000000000000000000000000000000000000000000000000000000000000000");
                bad.put("data", badData);
                changes.put(bad);
                for (int i = 0; i < changes.length(); i++) {
                    JSONObject change = changes.getJSONObject(i);
                    JSONObject entry = new JSONObject();
                    entry.put("seq", change.getLong("seq"));
                    entry.put("entity", change.getString("entity"));
                    entry.put("key", change.getString("key"));
                    entry.put("op", change.getString("op"));
                    entry.put("version", change.getLong("version"));
                    entry.put("hash", change.getString("hash"));
                    hashEntries.put(entry);
                }
                nextSeq = 99;
            }
            page.put("changes", changes);
            page.put("nextSeq", nextSeq);
            page.put("highWaterSeq", nextSeq);
            page.put("hasMore", false);
            page.put("directives", nextPullDirectives == null
                    ? new JSONArray() : new JSONArray(nextPullDirectives));
            nextPullDirectives = null;
            page.put("dataScopeVersion", "scope1");
            page.put("capabilityVersion", "cap1");
            page.put("pageHash", CanonicalJson.sha256Hex(
                    CanonicalJson.canonicalize(hashEntries)));
            page.put("requestId", "req_pull");
            page.put("serverTime", "2026-12-18T00:00:00.000Z");
            return page.toString();
        }
    }

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        db = Room.inMemoryDatabaseBuilder(context, MukuyuNativeDatabase.class)
                .allowMainThreadQueries()
                .build();
        server = new FakeServer();
        manifestStore = new SyncManifestStore(context);
        manifestStore.clear(ACCOUNT);
        // The pending-rotation flag deliberately survives a manifest
        // clear in production (a re-bootstrap must not drop it), so
        // test isolation must reset it explicitly: otherwise
        // rotateTokenWithoutRotatorNeverStampsSuccess leaks it into
        // whichever tests run next, and their syncs fail NETWORK
        // ("token rotation is pending") before checkpoint, leaving
        // bootstrap incomplete.
        manifestStore.setPendingTokenRotation(ACCOUNT, false);
    }

    @After
    public void tearDown() {
        if (db != null) db.close();
        if (manifestStore != null) {
            manifestStore.clear(ACCOUNT);
            manifestStore.setPendingTokenRotation(ACCOUNT, false);
        }
    }

    private SyncEngine engine(boolean pushEnabled) {
        NativeSyncFlags flags = new NativeSyncFlags(true, pushEnabled,
                NativeSyncFlags.DEFAULT_BASE_URL);
        SyncEngine engine = new SyncEngine(db, ACCOUNT, "", flags,
                new NativeSyncClient(server), manifestStore);
        engine.setSleeper(new SyncEngine.Sleeper() {
            @Override public void sleep(long millis) { }
        });
        return engine;
    }

    @Test
    public void disabledFlagIsNoOp() {
        NativeSyncFlags flags = NativeSyncFlags.disabled();
        SyncEngine engine = new SyncEngine(db, ACCOUNT, "", flags,
                new NativeSyncClient(server), manifestStore);
        SyncEngine.SyncOutcome outcome = engine.syncNow("token");
        assertFalse(outcome.ran);
        assertTrue(server.paths.isEmpty());
    }

    @Test
    public void bootstrapResumesAfterInterruptionAndCompletesOnlyAfterDelta() {
        // Exactly one run's worth of attempts (initial try +
        // MAX_PAGE_RETRIES in-run retries), so the first run fails
        // and the next run must resume from the persisted cursor.
        // More than this would also exhaust the resumed run.
        server.failBootstrapPage2Times = 1 + SyncEngine.MAX_PAGE_RETRIES;
        SyncEngine.SyncOutcome first = engine(false).syncNow("token");
        assertEquals("NETWORK", first.errorCode);
        SyncStateEntity state = db.syncDao().syncState(ACCOUNT);
        assertNotNull(state);
        assertFalse(state.bootstrapComplete);
        assertEquals("cursor-page-2", state.bootstrapCursor);

        SyncEngine.SyncOutcome second = engine(false).syncNow("token");
        assertNull(second.errorCode);
        state = db.syncDao().syncState(ACCOUNT);
        assertTrue(state.bootstrapComplete);
        assertEquals(12, state.cursorSeq);
        assertNotNull(state.lastSuccessfulSyncAt);
        assertEquals(1, db.learnerDao().learnerCount(ACCOUNT));
        SyncManifestStore.Manifest manifest = manifestStore.load(ACCOUNT);
        assertNotNull(manifest);
        assertNotNull(manifest.completedAt);
        assertEquals(8, manifest.totalExpected());
        assertTrue(engine(false).status(true).isFullySynced());
    }

    @Test
    public void pushAppliedConflictBlockedDeferredAndAuthPreservation() throws Exception {
        engine(false).syncNow("token");
        server.pushFeature = true;
        OutboxWriter writer = new OutboxWriter(db, ACCOUNT, "");
        JSONObject data = new JSONObject("{\"learnerId\":\"lrn_1\",\"subjectId\":\"sub_1\","
                + "\"examId\":\"exm_1\",\"score\":90,\"yearId\":\"yr_1\",\"termId\":\"trm_1\","
                + "\"gradeId\":\"grd_1\",\"streamId\":\"str_1\",\"status\":\"entered\"}");
        String key = "lrn_1|sub_1|exm_1|yr_1|trm_1";
        OutboxWriter.EnqueueResult enqueued = writer.enqueue("marks", "upsert", key, data,
                1L, "basehash", null, new Runnable() {
                    @Override public void run() {
                        MarkEntity mark = db.marksDao().mark(ACCOUNT, "lrn_1", "sub_1",
                                "exm_1", "yr_1", "trm_1");
                        mark.score = 90.0;
                        mark.syncState = "pending";
                        db.marksDao().upsertMark(mark);
                    }
                });
        assertNotNull(enqueued.operationId);
        // Coalescing keeps the same operation id.
        OutboxWriter.EnqueueResult again = writer.enqueue("marks", "upsert", key, data,
                1L, "basehash", null, null);
        assertTrue(again.coalesced);
        assertEquals(enqueued.operationId, again.operationId);

        server.pushMode = "conflict";
        SyncEngine.SyncOutcome conflicted = engine(true).syncNow("token");
        assertEquals(1, conflicted.push.conflicts);
        assertEquals(1, SyncStatus.openConflictCount(db, ACCOUNT));
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "conflicted"));
        // Local value kept, never overwritten by the server value.
        assertEquals(Double.valueOf(90.0),
                db.marksDao().mark(ACCOUNT, "lrn_1", "sub_1", "exm_1", "yr_1", "trm_1").score);

        // Auth failure preserves queued work exactly.
        db.getOpenHelper().getWritableDatabase().execSQL(
                "UPDATE outbox_operations SET state = 'pending' WHERE account_id = ?",
                new Object[]{ACCOUNT});
        server.authFails = true;
        SyncEngine.SyncOutcome auth = engine(true).syncNow("token");
        assertTrue(auth.authRequired);
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
    }

    @Test
    public void pushUnavailableLeavesOperationsQueued() throws Exception {
        engine(false).syncNow("token");
        // Server does not advertise push (S7 not built): engine must not send.
        server.pushFeature = false;
        OutboxWriter writer = new OutboxWriter(db, ACCOUNT, "");
        writer.enqueue("marks", "upsert", "lrn_1|sub_1|exm_1|yr_1|trm_1",
                new JSONObject("{\"score\":90}"), 1L, "basehash", null, null);
        SyncEngine.SyncOutcome outcome = engine(true).syncNow("token");
        assertNull(outcome.push);
        assertFalse(server.paths.contains("/api/native/v1/sync/push"));
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        assertFalse(engine(true).status(true).isFullySynced());
    }

    @Test
    public void bootstrapIntegrityFailureRollsBackPageAndKeepsCursor() {
        server.corruptBootstrapSecondRow = true;
        SyncEngine.SyncOutcome failed = engine(false).syncNow("token");
        assertEquals("INTEGRITY_FAILED", failed.errorCode);
        assertFalse(failed.transientFailure);
        // The good first row of the page must not survive: the whole
        // page transaction rolled back.
        assertTrue(db.structureDao().grades(ACCOUNT).isEmpty());
        SyncStateEntity state = db.syncDao().syncState(ACCOUNT);
        assertNotNull(state);
        assertFalse(state.bootstrapComplete);
        assertNull(state.bootstrapCursor);
        assertEquals(0, state.cursorSeq);
        SyncManifestStore.Manifest manifest = manifestStore.load(ACCOUNT);
        assertTrue(manifest == null || manifest.totalApplied() == 0);

        // The same page is retried whole on the next run and completes.
        server.corruptBootstrapSecondRow = false;
        SyncEngine.SyncOutcome retried = engine(false).syncNow("token");
        assertNull(retried.errorCode);
        state = db.syncDao().syncState(ACCOUNT);
        assertTrue(state.bootstrapComplete);
        assertEquals(12, state.cursorSeq);
        assertEquals(1, db.structureDao().grades(ACCOUNT).size());
    }

    @Test
    public void pullIntegrityFailureRollsBackPageAndKeepsCursor() {
        SyncEngine.SyncOutcome first = engine(false).syncNow("token");
        assertNull(first.errorCode);
        assertEquals(12, db.syncDao().syncState(ACCOUNT).cursorSeq);
        assertEquals(1, db.structureDao().grades(ACCOUNT).size());

        server.corruptPullPage = true;
        SyncEngine.SyncOutcome failed = engine(false).syncNow("token");
        assertEquals("INTEGRITY_FAILED", failed.errorCode);
        assertFalse(failed.transientFailure);
        // Good change before the corrupt one rolled back with the page,
        // and the cursor did not jump to the page's nextSeq (99).
        assertEquals(1, db.structureDao().grades(ACCOUNT).size());
        assertEquals(12, db.syncDao().syncState(ACCOUNT).cursorSeq);

        server.corruptPullPage = false;
        SyncEngine.SyncOutcome retried = engine(false).syncNow("token");
        assertNull(retried.errorCode);
        assertEquals(12, db.syncDao().syncState(ACCOUNT).cursorSeq);
    }

    private static final String MARK_KEY = "lrn_1|sub_1|exm_1|yr_1|trm_1";

    private OutboxWriter.EnqueueResult enqueueMark(OutboxWriter writer, final int score)
            throws Exception {
        JSONObject data = new JSONObject("{\"learnerId\":\"lrn_1\",\"subjectId\":\"sub_1\","
                + "\"examId\":\"exm_1\",\"score\":" + score + ",\"yearId\":\"yr_1\","
                + "\"termId\":\"trm_1\",\"gradeId\":\"grd_1\",\"streamId\":\"str_1\","
                + "\"status\":\"entered\"}");
        return writer.enqueue("marks", "upsert", MARK_KEY, data, 1L, "basehash", null,
                new Runnable() {
                    @Override public void run() {
                        MarkEntity mark = db.marksDao().mark(ACCOUNT, "lrn_1", "sub_1",
                                "exm_1", "yr_1", "trm_1");
                        mark.score = (double) score;
                        mark.syncState = "pending";
                        db.marksDao().upsertMark(mark);
                    }
                });
    }

    private void execSql(String sql, Object... args) {
        db.getOpenHelper().getWritableDatabase().execSQL(sql, args);
    }

    @Test
    public void editAfterFailedSendChainsWithFreshIdAndRebasesOnAck() throws Exception {
        engine(false).syncNow("token");
        server.pushFeature = true;
        OutboxWriter writer = new OutboxWriter(db, ACCOUNT, "");
        OutboxWriter.EnqueueResult first = enqueueMark(writer, 90);

        // First send is deferred by the server: the operation may
        // have reached it, so it must never be mutated under its id.
        server.pushMode = "deferred";
        SyncEngine.SyncOutcome deferred = engine(true).syncNow("token");
        assertEquals(1, deferred.push.serverDeferred);
        assertTrue(deferred.transientFailure);
        assertEquals("failed",
                db.syncDao().outboxOperation(ACCOUNT, first.operationId).state);

        OutboxWriter.EnqueueResult second = enqueueMark(writer, 95);
        assertFalse(second.coalesced);
        assertFalse(first.operationId.equals(second.operationId));
        assertEquals(first.operationId,
                db.syncDao().outboxOperation(ACCOUNT, second.operationId).dependsOn);
        assertTrue(db.syncDao().outboxOperation(ACCOUNT, first.operationId)
                .payloadJson.contains("\"score\":90"));

        // Retry: the older operation replays byte-identical, acks,
        // the chained edit is rebased onto the acked version and
        // pushes in the same run (batch draining).
        execSql("UPDATE outbox_operations SET next_attempt_at = NULL"
                + " WHERE operation_id = ?", first.operationId);
        server.pushMode = "applied";
        server.pushedOps.clear();
        SyncEngine.SyncOutcome applied = engine(true).syncNow("token");
        assertEquals(2, applied.push.applied);
        assertEquals(0, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        assertEquals(0, db.syncDao().outboxCountByState(ACCOUNT, "failed"));
        MarkEntity mark = db.marksDao().mark(ACCOUNT, "lrn_1", "sub_1", "exm_1", "yr_1", "trm_1");
        assertEquals(Double.valueOf(95.0), mark.score);
        assertEquals("clean", mark.syncState);
        assertEquals(5L, mark.serverVersion);
        JSONObject chainedPush = server.pushedOps.get(server.pushedOps.size() - 1);
        assertEquals(second.operationId, chainedPush.getString("operationId"));
        assertEquals(5L, chainedPush.getLong("baseVersion"));
    }

    @Test
    public void ackOfOlderSendDoesNotCleanNewerEdit() throws Exception {
        engine(false).syncNow("token");
        server.pushFeature = true;
        OutboxWriter writer = new OutboxWriter(db, ACCOUNT, "");
        OutboxWriter.EnqueueResult first = enqueueMark(writer, 90);
        execSql("UPDATE outbox_operations SET state = 'in_flight',"
                + " claimed_at = '2999-01-01T00:00:00.000Z' WHERE operation_id = ?",
                first.operationId);
        OutboxWriter.EnqueueResult second = enqueueMark(writer, 95);
        assertEquals(first.operationId,
                db.syncDao().outboxOperation(ACCOUNT, second.operationId).dependsOn);
        // Older send acks while the newer edit is not yet due.
        execSql("UPDATE outbox_operations SET state = 'pending', claimed_at = NULL"
                + " WHERE operation_id = ?", first.operationId);
        execSql("UPDATE outbox_operations SET next_attempt_at = '2999-01-01T00:00:00.000Z'"
                + " WHERE operation_id = ?", second.operationId);
        server.pushMode = "applied";
        SyncEngine.SyncOutcome outcome = engine(true).syncNow("token");
        assertEquals(1, outcome.push.applied);
        MarkEntity mark = db.marksDao().mark(ACCOUNT, "lrn_1", "sub_1", "exm_1", "yr_1", "trm_1");
        assertEquals(Double.valueOf(95.0), mark.score);
        assertEquals("pending", mark.syncState);
        assertEquals(5L, mark.serverVersion);
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        assertFalse(engine(true).status(true).isFullySynced());

        execSql("UPDATE outbox_operations SET next_attempt_at = NULL"
                + " WHERE operation_id = ?", second.operationId);
        engine(true).syncNow("token");
        mark = db.marksDao().mark(ACCOUNT, "lrn_1", "sub_1", "exm_1", "yr_1", "trm_1");
        assertEquals("clean", mark.syncState);
    }

    @Test
    public void duplicateOfConflictIsConflictNotClean() throws Exception {
        engine(false).syncNow("token");
        server.pushFeature = true;
        OutboxWriter writer = new OutboxWriter(db, ACCOUNT, "");
        enqueueMark(writer, 90);
        server.pushMode = "duplicateConflict";
        SyncEngine.SyncOutcome outcome = engine(true).syncNow("token");
        assertEquals(1, outcome.push.conflicts);
        assertEquals(0, outcome.push.duplicates);
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "conflicted"));
        MarkEntity mark = db.marksDao().mark(ACCOUNT, "lrn_1", "sub_1", "exm_1", "yr_1", "trm_1");
        assertEquals("conflicted", mark.syncState);
        assertEquals(Double.valueOf(90.0), mark.score);
        SyncStatus status = engine(true).status(true);
        // One conflict, not two: the conflict record and the
        // conflicted operation describe the same operation.
        assertEquals(1, status.conflicts);
        assertEquals(SyncStatus.Phase.CONFLICTS, status.phase);
        assertFalse(status.isFullySynced());
    }

    @Test
    public void rateLimitedPushIsTransientAndNeverSynced() throws Exception {
        engine(false).syncNow("token");
        server.pushFeature = true;
        OutboxWriter writer = new OutboxWriter(db, ACCOUNT, "");
        OutboxWriter.EnqueueResult enqueued = enqueueMark(writer, 90);
        server.pushHttpStatus = 429;
        SyncEngine.SyncOutcome outcome = engine(true).syncNow("token");
        assertTrue(outcome.transientFailure);
        assertEquals("RATE_LIMITED", outcome.errorCode);
        assertEquals("failed",
                db.syncDao().outboxOperation(ACCOUNT, enqueued.operationId).state);
        assertEquals(1,
                db.syncDao().outboxOperation(ACCOUNT, enqueued.operationId).attempts);
        assertNotNull(
                db.syncDao().outboxOperation(ACCOUNT, enqueued.operationId).nextAttemptAt);
        // The error is recorded, not cleared by pull/checkpoint success.
        assertEquals("RATE_LIMITED", db.syncDao().syncState(ACCOUNT).lastErrorCode);
        SyncStatus status = engine(true).status(true);
        assertEquals(SyncStatus.Phase.PENDING, status.phase);
        assertFalse(status.isFullySynced());
    }

    @Test
    public void createThenDeleteAfterFailedCreateChainsDelete() throws Exception {
        engine(false).syncNow("token");
        server.pushFeature = true;
        OutboxWriter writer = new OutboxWriter(db, ACCOUNT, "");
        OutboxWriter.EnqueueResult create = writer.enqueue("learners", "upsert", "lrn_new",
                new JSONObject("{\"id\":\"lrn_new\"}"), null, null, null, null);
        server.pushMode = "deferred";
        engine(true).syncNow("token");
        assertEquals("failed",
                db.syncDao().outboxOperation(ACCOUNT, create.operationId).state);
        // The create may have reached the server: deleting must queue
        // behind it, never cancel it locally.
        OutboxWriter.EnqueueResult delete = writer.enqueue("learners", "delete", "lrn_new",
                null, null, null, null, null);
        assertFalse(delete.cancelled);
        assertNotNull(delete.operationId);
        assertEquals(create.operationId,
                db.syncDao().outboxOperation(ACCOUNT, delete.operationId).dependsOn);
        assertNotNull(db.syncDao().outboxOperation(ACCOUNT, create.operationId));
    }

    @Test
    public void unknownOutboxStateCountsPendingNotSynced() throws Exception {
        engine(false).syncNow("token");
        OutboxWriter writer = new OutboxWriter(db, ACCOUNT, "");
        OutboxWriter.EnqueueResult enqueued = enqueueMark(writer, 90);
        execSql("UPDATE outbox_operations SET state = 'mystery_state'"
                + " WHERE operation_id = ?", enqueued.operationId);
        SyncStatus status = engine(true).status(true);
        assertTrue(status.pending >= 1);
        assertEquals(SyncStatus.Phase.PENDING, status.phase);
        assertFalse(status.isFullySynced());
    }

    @Test
    public void batchAuthForbiddenRebootstrapUpgradePreserveQueue()
            throws Exception {
        engine(false).syncNow("token");
        server.pushFeature = true;
        OutboxWriter writer = new OutboxWriter(db, ACCOUNT, "");
        OutboxWriter.EnqueueResult enqueued = enqueueMark(writer, 90);
        String stampBefore =
                db.syncDao().syncState(ACCOUNT).lastSuccessfulSyncAt;

        server.pushHttpStatus = 401;
        SyncEngine.SyncOutcome auth = engine(true).syncNow("token");
        assertTrue(auth.authRequired);
        assertEquals("pending", db.syncDao()
                .outboxOperation(ACCOUNT, enqueued.operationId).state);

        server.pushHttpStatus = 403;
        SyncEngine.SyncOutcome forbidden = engine(true).syncNow("token");
        assertTrue(forbidden.push.pushUnavailable);
        assertEquals("pending", db.syncDao()
                .outboxOperation(ACCOUNT, enqueued.operationId).state);

        // 403 push-unavailable backoff (+5m) would make the op not
        // due; simulate it elapsing before the next refusal.
        execSql("UPDATE outbox_operations SET next_attempt_at = NULL"
                + " WHERE account_id = ?", ACCOUNT);
        server.pushHttpStatus = 426;
        SyncEngine.SyncOutcome upgrade = engine(true).syncNow("token");
        assertTrue(upgrade.upgradeRequired);
        assertEquals("pending", db.syncDao()
                .outboxOperation(ACCOUNT, enqueued.operationId).state);
        assertEquals(stampBefore,
                db.syncDao().syncState(ACCOUNT).lastSuccessfulSyncAt);
        assertNotNull(db.syncDao().syncState(ACCOUNT).lastErrorCode);

        execSql("UPDATE outbox_operations SET next_attempt_at = NULL"
                + " WHERE account_id = ?", ACCOUNT);
        server.pushHttpStatus = 409;
        SyncEngine.SyncOutcome rebootstrap = engine(true).syncNow("token");
        assertTrue(rebootstrap.needsRebootstrap);
        assertEquals("pending", db.syncDao()
                .outboxOperation(ACCOUNT, enqueued.operationId).state);
        assertFalse(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
        assertEquals(stampBefore,
                db.syncDao().syncState(ACCOUNT).lastSuccessfulSyncAt);
    }

    @Test
    public void outstandingUnknownWorkBlocksSuccessStamp()
            throws Exception {
        engine(false).syncNow("token");
        String stampBefore =
                db.syncDao().syncState(ACCOUNT).lastSuccessfulSyncAt;
        OutboxWriter writer = new OutboxWriter(db, ACCOUNT, "");
        OutboxWriter.EnqueueResult enqueued = enqueueMark(writer, 90);
        execSql("UPDATE outbox_operations SET state = 'mystery_state'"
                + " WHERE operation_id = ?", enqueued.operationId);
        SyncEngine.SyncOutcome outcome = engine(true).syncNow("token");
        assertEquals("WORK_OUTSTANDING", outcome.errorCode);
        assertEquals(stampBefore,
                db.syncDao().syncState(ACCOUNT).lastSuccessfulSyncAt);
        assertEquals("WORK_OUTSTANDING",
                db.syncDao().syncState(ACCOUNT).lastErrorCode);
    }

    @Test
    public void queuedDocumentUploadCountsOutstandingNotSynced()
            throws Exception {
        engine(false).syncNow("token");
        String stampBefore =
                db.syncDao().syncState(ACCOUNT).lastSuccessfulSyncAt;
        // Offline document upload: separate queue, never sync push.
        // It is still owed work, so status/success stamp must not
        // read Synced over it.
        execSql("INSERT INTO document_uploads (id, account_id, title,"
                + " filename, visibility, local_path, size_bytes, state,"
                + " attempts) VALUES ('doc-up-1', ?, 'Report',"
                + " 'report.pdf', 'staff', '/tmp/report.pdf', 123,"
                + " 'queued', 0)", ACCOUNT);
        SyncStatus status = engine(true).status(true);
        assertEquals(1, status.pending);
        assertEquals(SyncStatus.Phase.PENDING, status.phase);
        assertFalse(status.isFullySynced());
        SyncEngine.SyncOutcome outcome = engine(true).syncNow("token");
        assertEquals("WORK_OUTSTANDING", outcome.errorCode);
        assertTrue(outcome.transientFailure);
        assertEquals(stampBefore,
                db.syncDao().syncState(ACCOUNT).lastSuccessfulSyncAt);
    }

    @Test
    public void drainBoundReportsMoreDueWorkTransient() throws Exception {
        engine(false).syncNow("token");
        server.pushFeature = true;
        String stampBefore =
                db.syncDao().syncState(ACCOUNT).lastSuccessfulSyncAt;
        // 1001 due operations: 20 batches x 50 drain 1000, one remains.
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                for (int i = 0; i < 1001; i++) {
                    execSql("INSERT INTO outbox_operations"
                            + " (operation_id, account_id, school_id, seq,"
                            + " entity, kind, entity_key, payload_json,"
                            + " state, attempts, origin, client_created_at,"
                            + " updated_at) VALUES (?, ?, '', ?, 'marks',"
                            + " 'upsert', ?, '{\"score\":1}', 'pending', 0,"
                            + " 'test', '2026-12-22T00:00:00.000Z',"
                            + " '2026-12-22T00:00:00.000Z')",
                            "op-drain-" + i, ACCOUNT, i + 1,
                            "lrn_" + i + "|sub_1|exm_1|yr_1|trm_1");
                }
            }
        });
        SyncEngine.SyncOutcome outcome = engine(true).syncNow("token");
        assertTrue(outcome.push.moreDueWork);
        assertTrue(outcome.transientFailure);
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        assertEquals(stampBefore,
                db.syncDao().syncState(ACCOUNT).lastSuccessfulSyncAt);
    }

    @Test
    public void rebootstrapStillPullsDeltaFromSnapshot() {
        engine(false).syncNow("token");
        assertEquals(12, db.syncDao().syncState(ACCOUNT).cursorSeq);
        String stampBefore =
                db.syncDao().syncState(ACCOUNT).lastSuccessfulSyncAt;
        assertNotNull(stampBefore);
        // Simulate a re-bootstrap reset: manifest cleared, flag off,
        // historical success stamp kept. Bootstrap re-download leaves
        // cursorSeq == snapshotSeq (10); the delta pull to 12 must
        // still run before any success stamp.
        manifestStore.clear(ACCOUNT);
        execSql("UPDATE sync_state SET bootstrap_complete = 0,"
                + " bootstrap_cursor = NULL, cursor_seq = 0"
                + " WHERE account_id = ?", ACCOUNT);
        int pullsBefore = server.pullCalls;
        SyncEngine.SyncOutcome outcome = engine(false).syncNow("token");
        assertNull(outcome.errorCode);
        assertTrue("delta pull ran after re-bootstrap",
                server.pullCalls > pullsBefore);
        SyncStateEntity state = db.syncDao().syncState(ACCOUNT);
        assertTrue(state.bootstrapComplete);
        assertEquals(12, state.cursorSeq);
    }

    @Test
    public void pullFailureDoesNotMaskPushAuth() throws Exception {
        engine(false).syncNow("token");
        server.pushFeature = true;
        OutboxWriter writer = new OutboxWriter(db, ACCOUNT, "");
        OutboxWriter.EnqueueResult enqueued = enqueueMark(writer, 90);
        // Pull refused (403, non-auth) while push proves the token
        // dead (401): auth-required must win, not FORBIDDEN.
        server.pullHttpStatus = 403;
        server.pushHttpStatus = 401;
        SyncEngine.SyncOutcome outcome = engine(true).syncNow("token");
        assertTrue(outcome.authRequired);
        assertEquals("DEVICE_TOKEN_INVALID", outcome.errorCode);
        assertEquals("DEVICE_TOKEN_INVALID",
                db.syncDao().syncState(ACCOUNT).lastErrorCode);
        assertEquals("pending", db.syncDao()
                .outboxOperation(ACCOUNT, enqueued.operationId).state);
    }

    @Test
    public void pullFailureDoesNotMaskPushRebootstrap() throws Exception {
        engine(false).syncNow("token");
        server.pushFeature = true;
        OutboxWriter writer = new OutboxWriter(db, ACCOUNT, "");
        enqueueMark(writer, 90);
        server.pullHttpStatus = 403;
        server.pushHttpStatus = 409;
        SyncEngine.SyncOutcome outcome = engine(true).syncNow("token");
        assertTrue(outcome.needsRebootstrap);
        // The 409 reset must happen despite the pull failure.
        assertFalse(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
    }

    @Test
    public void rotateTokenDirectiveRefreshesPersistsAndUsesNewToken()
            throws Exception {
        engine(false).syncNow("token");
        server.pushFeature = true;
        OutboxWriter writer = new OutboxWriter(db, ACCOUNT, "");
        enqueueMark(writer, 90);
        server.nextPullDirectives = "[\"rotate_token\"]";
        final String[] persisted = new String[1];
        SyncEngine engine = engine(true);
        engine.setTokenRotator(new SyncEngine.TokenRotator() {
            @Override public void onTokenRotated(String newToken,
                    String expiresAt, String deviceId) {
                persisted[0] = newToken;
            }
        });
        SyncEngine.SyncOutcome outcome = engine.syncNow("token");
        assertNull(outcome.errorCode);
        assertTrue(outcome.tokenRotated);
        assertEquals(1, server.refreshCalls);
        assertEquals("rotated-token", persisted[0]);
        // Push and checkpoint used the replacement, not the old token.
        assertEquals("rotated-token", server.lastPushToken);
        assertEquals("rotated-token", server.lastCheckpointToken);
        assertFalse(manifestStore.pendingTokenRotation(ACCOUNT));
    }

    @Test
    public void rotateTokenWithoutRotatorNeverStampsSuccess() {
        engine(false).syncNow("token");
        String stampBefore =
                db.syncDao().syncState(ACCOUNT).lastSuccessfulSyncAt;
        server.nextPullDirectives = "[\"rotate_token\"]";
        SyncEngine.SyncOutcome outcome = engine(false).syncNow("token");
        assertNotNull(outcome.errorCode);
        assertFalse(outcome.tokenRotated);
        assertEquals(stampBefore,
                db.syncDao().syncState(ACCOUNT).lastSuccessfulSyncAt);
        // Pending rotation survives for a correctly wired next run.
        assertTrue(manifestStore.pendingTokenRotation(ACCOUNT));
    }

    @Test
    public void capabilitiesChangedDirectiveRechecksBeforePush()
            throws Exception {
        engine(false).syncNow("token");
        server.pushFeature = true;
        // Server withdraws push; the directive must make the engine
        // re-read capabilities and not push under the stale copy.
        server.pushFeatureOnRecheck = Boolean.FALSE;
        OutboxWriter writer = new OutboxWriter(db, ACCOUNT, "");
        enqueueMark(writer, 90);
        server.nextPullDirectives = "[\"capabilities_changed\"]";
        int capsBefore = server.capabilitiesCalls;
        SyncEngine.SyncOutcome outcome = engine(true).syncNow("token");
        assertTrue(server.capabilitiesCalls >= capsBefore + 2);
        assertNull(outcome.push);
        assertTrue(server.pushedOps.isEmpty());
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        assertEquals("WORK_OUTSTANDING", outcome.errorCode);
    }

    @Test
    public void rebootstrapSweepsStaleCleanRowsButKeepsDirty() {
        // Rows from a previous scope/epoch: one clean row the new
        // snapshot no longer contains, one dirty row that must
        // survive for explicit conflict/resolution.
        execSql("INSERT INTO grades (id, name, level, report_title,"
                + " sort_order, school_id, account_id, server_version,"
                + " sync_state, is_tombstone) VALUES"
                + " ('grd_stale', 'Stale', 9, 'Stale', 0, '', ?, 3,"
                + " 'clean', 0)", ACCOUNT);
        execSql("INSERT INTO grades (id, name, level, report_title,"
                + " sort_order, school_id, account_id, server_version,"
                + " sync_state, is_tombstone) VALUES"
                + " ('grd_dirty', 'Dirty', 8, 'Dirty', 0, '', ?, 3,"
                + " 'pending', 0)", ACCOUNT);
        SyncEngine.SyncOutcome outcome = engine(false).syncNow("token");
        assertNull(outcome.errorCode);
        assertTrue(outcome.sweptStaleRows >= 1);
        assertEquals(1, countSql("SELECT is_tombstone FROM grades"
                + " WHERE account_id = ? AND id = 'grd_stale'", ACCOUNT));
        assertEquals(0, countSql("SELECT is_tombstone FROM grades"
                + " WHERE account_id = ? AND id = 'grd_dirty'", ACCOUNT));
        assertEquals(0, countSql("SELECT is_tombstone FROM grades"
                + " WHERE account_id = ? AND id = 'grd_1'", ACCOUNT));
        assertTrue(outcome.serverContactConfirmed);
    }

    @Test
    public void dependencyBlockedQueueDoesNotStarveIndependentWork() {
        // Blocked head + dependent + independent: due fetch must
        // surface the independent operation, not the dependent.
        insertOp("op-blocked", 1, "blocked", null);
        insertOp("op-dependent", 2, "pending", "op-blocked");
        insertOp("op-independent", 3, "pending", null);
        java.util.List<com.mukuyujuniorschool.portal.structured
                .OutboxOperationEntity> due = db.syncDao().dueOutbox(
                        ACCOUNT, "2999-01-01T00:00:00.000Z", 500);
        assertEquals(1, due.size());
        assertEquals("op-independent", due.get(0).operationId);
    }

    @Test
    public void pullEpochMismatchRebootstrapsInsteadOfApplying() {
        engine(false).syncNow("token");
        assertTrue(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
        server.pullEpoch = 2;
        SyncEngine.SyncOutcome outcome = engine(false).syncNow("token");
        assertTrue(outcome.needsRebootstrap);
        assertEquals("EPOCH_CHANGED", outcome.errorCode);
        assertFalse(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
    }

    private void insertOp(String id, long seq, String state, String dependsOn) {
        execSql("INSERT INTO outbox_operations (operation_id, account_id,"
                + " school_id, seq, entity, kind, entity_key, payload_json,"
                + " depends_on, state, attempts, origin, client_created_at,"
                + " updated_at) VALUES (?, ?, '', ?, 'marks', 'upsert',"
                + " 'lrn_1|sub_1', '{\"score\":1}', ?, ?, 0, 'test',"
                + " '2026-12-24T00:00:00.000Z', '2026-12-24T00:00:00.000Z')",
                id, ACCOUNT, seq, dependsOn, state);
    }

    private int countSql(String sql, Object... args) {
        android.database.Cursor cursor = db.getOpenHelper()
                .getWritableDatabase().query(sql, args);
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : -1;
        } finally {
            cursor.close();
        }
    }
}
