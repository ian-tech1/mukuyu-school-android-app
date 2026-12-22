package com.mukuyujuniorschool.portal.conflicts;

import android.content.Context;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import com.mukuyujuniorschool.portal.structured.AcademicYearEntity;
import com.mukuyujuniorschool.portal.structured.ConflictEntity;
import com.mukuyujuniorschool.portal.structured.ExamEntity;
import com.mukuyujuniorschool.portal.structured.GradeEntity;
import com.mukuyujuniorschool.portal.structured.LearnerEntity;
import com.mukuyujuniorschool.portal.structured.MarkEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.StreamEntity;
import com.mukuyujuniorschool.portal.structured.SubjectEntity;
import com.mukuyujuniorschool.portal.structured.SyncMeta;
import com.mukuyujuniorschool.portal.structured.TermEntity;
import com.mukuyujuniorschool.portal.sync.NativeSyncClient;
import com.mukuyujuniorschool.portal.sync.OutboxProcessor;
import com.mukuyujuniorschool.portal.sync.OutboxWriter;
import com.mukuyujuniorschool.portal.sync.SyncEntityRegistry;
import com.mukuyujuniorschool.portal.sync.SyncTransport;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A8 on API 23: S7 push conflict (fake transport, contract fixture)
 * surfaces, keep-mine rebases and re-push applies once, use-server
 * discards the local change, retry-failed requeues.
 */
@RunWith(AndroidJUnit4.class)
public final class ConflictResolverInstrumentedTest {
    private static final String ACCOUNT = "usr_teacher1";
    // Server row hashes are SHA-256 hex; non-hex fixtures are
    // (correctly) nulled before the wire by baseHashForWire.
    private static final String BASE_HASH =
            "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    private static final String SERVER_HASH =
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String APPLIED_HASH =
            "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc";
    private MukuyuNativeDatabase db;
    private ConflictResolver resolver;
    private String mode = "conflict";
    private JSONObject lastPushBody;

    private final SyncTransport fake = new SyncTransport() {
        @Override
        public Response execute(String method, String path, String token, String body)
                throws IOException {
            try {
                lastPushBody = new JSONObject(body);
                JSONArray ops = lastPushBody.getJSONArray("operations");
                JSONArray results = new JSONArray();
                for (int i = 0; i < ops.length(); i++) {
                    JSONObject op = ops.getJSONObject(i);
                    JSONObject result = new JSONObject();
                    result.put("operationId", op.getString("operationId"));
                    result.put("entity", op.getString("entity"));
                    result.put("key", op.getString("key"));
                    if ("conflict".equals(mode)) {
                        result.put("status", "conflict");
                        result.put("code", "VERSION_CONFLICT");
                        result.put("serverVersion", 6);
                        result.put("serverHash", SERVER_HASH);
                        result.put("serverData", new JSONObject(
                                "{\"learnerId\":\"l1\",\"subjectId\":\"s1\",\"examId\":\"e1\","
                                        + "\"yearId\":\"y1\",\"termId\":\"t1\",\"score\":85,"
                                        + "\"status\":\"recorded\",\"gradeId\":\"g1\","
                                        + "\"streamId\":\"st1\"}"));
                    } else {
                        result.put("status", "applied");
                        result.put("version", 7);
                        result.put("hash", APPLIED_HASH);
                        result.put("seq", 20);
                    }
                    results.put(result);
                }
                JSONObject out = new JSONObject();
                out.put("results", results);
                out.put("requestId", "req_push");
                out.put("serverTime", "2026-12-18T00:00:00.000Z");
                return new Response(200, out.toString(), new HashMap<String, String>());
            } catch (Exception e) {
                throw new IOException(e);
            }
        }
    };

    @Before
    public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        db = Room.inMemoryDatabaseBuilder(context, MukuyuNativeDatabase.class)
                .allowMainThreadQueries().build();
        resolver = new ConflictResolver(db, ACCOUNT, "school1");
        seed();
    }

    @After
    public void tearDown() { db.close(); }

    private void meta(SyncMeta row) {
        row.schoolId = "school1";
        row.accountId = ACCOUNT;
        row.syncState = "clean";
    }

    private void seed() {
        GradeEntity grade = new GradeEntity();
        grade.id = "g1"; grade.name = "Grade 7"; meta(grade);
        db.structureDao().upsertGrades(Collections.singletonList(grade));
        StreamEntity stream = new StreamEntity();
        stream.id = "st1"; stream.gradeId = "g1"; stream.name = "East"; meta(stream);
        db.structureDao().upsertStreams(Collections.singletonList(stream));
        SubjectEntity subject = new SubjectEntity();
        subject.id = "s1"; subject.name = "Mathematics"; meta(subject);
        db.structureDao().upsertSubjects(Collections.singletonList(subject));
        ExamEntity exam = new ExamEntity();
        exam.id = "e1"; exam.name = "Midterm"; meta(exam);
        db.structureDao().upsertExams(Collections.singletonList(exam));
        AcademicYearEntity year = new AcademicYearEntity();
        year.id = "y1"; year.name = "2026"; meta(year);
        db.structureDao().upsertYears(Collections.singletonList(year));
        TermEntity term = new TermEntity();
        term.id = "t1"; term.name = "Term 1"; meta(term);
        db.structureDao().upsertTerms(Collections.singletonList(term));
        LearnerEntity learner = new LearnerEntity();
        learner.id = "l1"; learner.fullName = "Amina Test";
        learner.gradeId = "g1"; learner.streamId = "st1"; learner.status = "active";
        meta(learner);
        db.learnerDao().upsertLearner(learner);
    }

    private String queueMark(double score) throws Exception {
        MarkEntity mark = new MarkEntity();
        mark.learnerId = "l1"; mark.subjectId = "s1"; mark.examId = "e1";
        mark.yearId = "y1"; mark.termId = "t1"; mark.score = score;
        mark.status = "recorded"; mark.gradeId = "g1"; mark.streamId = "st1";
        meta(mark);
        mark.syncState = "pending";
        mark.serverVersion = 5;
        JSONObject data = new JSONObject();
        data.put("learnerId", "l1"); data.put("subjectId", "s1");
        data.put("examId", "e1"); data.put("yearId", "y1"); data.put("termId", "t1");
        data.put("score", score); data.put("status", "recorded");
        data.put("gradeId", "g1"); data.put("streamId", "st1");
        String key = SyncEntityRegistry.entityKey(
                new String[]{"l1", "s1", "e1", "y1", "t1"});
        OutboxWriter.EnqueueResult result = new OutboxWriter(db, ACCOUNT, "school1")
                .enqueue("marks", OutboxWriter.KIND_UPSERT, key, data, 5L, BASE_HASH, null,
                        new Runnable() {
                            @Override public void run() { db.marksDao().upsertMark(mark); }
                        });
        return result.operationId;
    }

    private OutboxProcessor processor() {
        return new OutboxProcessor(db, ACCOUNT, new NativeSyncClient(fake));
    }

    @Test
    public void keepMineRebasesAndRepushAppliesOnce() throws Exception {
        String opId = queueMark(74);
        mode = "conflict";
        OutboxProcessor.PushOutcome first =
                processor().pushDue("token", 1, "scope1", System.currentTimeMillis());
        assertEquals(1, first.conflicts);
        assertEquals(1, resolver.counts().conflicts);
        ConflictEntity conflict = resolver.openConflicts(10, 0).get(0);
        assertEquals(opId, conflict.operationId);

        resolver.keepMine(conflict);
        assertEquals(0, resolver.counts().conflicts);
        assertEquals(1, resolver.counts().pending);

        mode = "applied";
        OutboxProcessor.PushOutcome second =
                processor().pushDue("token", 1, "scope1", System.currentTimeMillis());
        assertEquals(1, second.applied);
        // Rebased on the server version/hash from the conflict,
        // under a FRESH operation ID: the conflicted attempt is in
        // the server idempotency ledger and rebasing changes the
        // payload, so reusing its ID would strand the edit.
        JSONObject sent = lastPushBody.getJSONArray("operations").getJSONObject(0);
        assertFalse(opId.equals(sent.getString("operationId")));
        assertEquals(6, sent.getLong("baseVersion"));
        assertEquals(SERVER_HASH, sent.getString("baseHash"));
        assertEquals(0, resolver.counts().pending);
        MarkEntity mark = db.marksDao().mark(ACCOUNT, "l1", "s1", "e1", "y1", "t1");
        assertEquals(74.0, mark.score, 0.001);
        assertEquals("clean", mark.syncState);
    }

    @Test
    public void useServerDiscardsLocalChange() throws Exception {
        queueMark(74);
        mode = "conflict";
        processor().pushDue("token", 1, "scope1", System.currentTimeMillis());
        ConflictEntity conflict = resolver.openConflicts(10, 0).get(0);
        resolver.useServer(conflict);
        assertEquals(0, resolver.counts().conflicts);
        assertEquals(0, resolver.counts().pending);
        MarkEntity mark = db.marksDao().mark(ACCOUNT, "l1", "s1", "e1", "y1", "t1");
        assertEquals(85.0, mark.score, 0.001);
        assertEquals("clean", mark.syncState);
        assertEquals(6L, mark.serverVersion);
        assertEquals(SERVER_HASH, mark.serverHash);
        assertEquals(SERVER_HASH, mark.baseHash);
    }

    @Test
    public void retryFailedRequeues() throws Exception {
        String opId = queueMark(74);
        db.syncDao().updateOutboxState(ACCOUNT, opId, OutboxWriter.STATE_FAILED,
                2, "2999-01-01T00:00:00.000Z", null, "NETWORK", "offline",
                "2026-12-18T00:00:00.000Z");
        assertEquals(1, resolver.counts().failed);
        assertEquals(1, resolver.retryFailed());
        assertEquals(0, resolver.counts().failed);
        assertEquals(1, resolver.counts().pending);
        assertNull(db.syncDao().outboxOperation(ACCOUNT, opId).nextAttemptAt);
        // Requeued means actually due now, not merely relabelled.
        assertEquals(1, db.syncDao().dueOutbox(ACCOUNT,
                "2026-12-21T00:00:00.000Z", 10).size());
        assertEquals(opId, db.syncDao().dueOutbox(ACCOUNT,
                "2026-12-21T00:00:00.000Z", 10).get(0).operationId);
    }

    @Test
    public void prepareSendNowSendsWaitingChange() throws Exception {
        // Ian 2026-12-21: 1 change WAITING (pending, backoff in the
        // future), retry toasted "No failed changes to retry".
        String opId = queueMark(74);
        db.syncDao().updateOutboxState(ACCOUNT, opId, OutboxWriter.STATE_PENDING,
                1, "2999-01-01T00:00:00.000Z", null, "NETWORK", "offline",
                "2026-12-20T00:00:00.000Z");
        assertEquals(1, resolver.counts().pending);
        assertEquals(0, resolver.counts().failed);
        assertEquals(1, resolver.prepareSendNow());
        assertNull(db.syncDao().outboxOperation(ACCOUNT, opId).nextAttemptAt);
        assertEquals(1, db.syncDao().dueOutbox(ACCOUNT,
                "2026-12-21T00:00:00.000Z", 10).size());
    }

    private ConflictEntity pullConflict() {
        ConflictEntity conflict = new ConflictEntity();
        conflict.id = "conflict-pull-1";
        conflict.accountId = ACCOUNT;
        conflict.entity = "marks";
        conflict.entityKey = SyncEntityRegistry.entityKey(
                new String[]{"l1", "s1", "e1", "y1", "t1"});
        conflict.operationId = "";
        conflict.serverVersion = 6L;
        conflict.serverHash = SERVER_HASH;
        conflict.serverJson = "{\"learnerId\":\"l1\",\"subjectId\":\"s1\","
                + "\"examId\":\"e1\",\"yearId\":\"y1\",\"termId\":\"t1\","
                + "\"score\":85,\"status\":\"recorded\",\"gradeId\":\"g1\","
                + "\"streamId\":\"st1\"}";
        conflict.state = "open";
        conflict.createdAt = "2026-12-22T00:00:00.000Z";
        db.syncDao().upsertConflict(conflict);
        return conflict;
    }

    @Test
    public void pullKeepMineRebasesEarliestQueuedDelete()
            throws Exception {
        String opId = queueMark(74);
        // Turn the queued op into a delete (kind must survive).
        db.getOpenHelper().getWritableDatabase().execSQL(
                "UPDATE outbox_operations SET kind = 'delete'"
                        + " WHERE operation_id = ?",
                new Object[]{opId});
        ConflictEntity conflict = pullConflict();
        resolver.keepMine(conflict);
        assertEquals(0, resolver.counts().conflicts);
        assertEquals(1, resolver.counts().pending);
        java.util.List<com.mukuyujuniorschool.portal.structured
                .OutboxOperationEntity> due = db.syncDao().dueOutbox(
                        ACCOUNT, "2999-01-01T00:00:00.000Z", 10);
        assertEquals(1, due.size());
        assertFalse(opId.equals(due.get(0).operationId));
        assertEquals("delete", due.get(0).kind);
        assertEquals(Long.valueOf(6L), due.get(0).baseVersion);
        assertEquals(SERVER_HASH, due.get(0).baseHash);
    }

    @Test
    public void pullUseServerDeletesQueuedOps() throws Exception {
        queueMark(74);
        ConflictEntity conflict = pullConflict();
        resolver.useServer(conflict);
        assertEquals(0, resolver.counts().conflicts);
        assertEquals(0, resolver.counts().pending);
        MarkEntity mark = db.marksDao().mark(ACCOUNT, "l1", "s1", "e1",
                "y1", "t1");
        assertEquals(85.0, mark.score, 0.001);
    }

    @Test
    public void inFlightQueuedOpRefusesBothResolutions()
            throws Exception {
        String opId = queueMark(74);
        db.syncDao().updateOutboxState(ACCOUNT, opId,
                OutboxWriter.STATE_IN_FLIGHT, 1, null,
                "2026-12-22T00:00:00.000Z", null, null,
                "2026-12-22T00:00:00.000Z");
        ConflictEntity conflict = pullConflict();
        try {
            resolver.keepMine(conflict);
            org.junit.Assert.fail("in-flight keepMine must throw");
        } catch (IllegalStateException expected) {
            // Expected.
        }
        try {
            resolver.useServer(conflict);
            org.junit.Assert.fail("in-flight useServer must throw");
        } catch (IllegalStateException expected) {
            // Expected.
        }
        assertEquals(1, resolver.counts().conflicts);
    }
}
