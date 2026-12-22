package com.mukuyujuniorschool.portal.sync;

import android.content.Context;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import com.mukuyujuniorschool.portal.marks.MarksRepository;
import com.mukuyujuniorschool.portal.offlineauth.AndroidAuthClock;
import com.mukuyujuniorschool.portal.offlineauth.InMemoryOfflineAuthStorage;
import com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager;
import com.mukuyujuniorschool.portal.offlineauth.OuterWrap;
import com.mukuyujuniorschool.portal.offlineauth.RoleCategory;
import com.mukuyujuniorschool.portal.provisioning.FirstSyncCoordinator;
import com.mukuyujuniorschool.portal.provisioning.ProvisioningFlags;
import com.mukuyujuniorschool.portal.provisioning.ReadinessVerifier;
import com.mukuyujuniorschool.portal.structured.MarkEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.SyncStateEntity;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
 * Bootstrap-resume regression tests for the 2500/7618 stuck download:
 * completion is validated against manifest counts (never trusted from
 * the server's complete flag or cursor nullness), partial downloads
 * resume from the persisted cursor, manifest/state disagreement
 * self-heals, pull cursors never regress, and transient page failures
 * retry inside the run. Fake transport only; no real credentials.
 */
@RunWith(AndroidJUnit4.class)
public final class BootstrapResumeInstrumentedTest {
    private static final String ACCOUNT = "usr_teacher1";
    private static final String FILE_DB = "bootstrap-resume-test.db";
    private static final int SCALE_TOTAL = 7618;

    private Context context;
    private MukuyuNativeDatabase db;
    private OfflineAuthManager authManager;

    /** Real PIN verifier (fake PIN): marker-only readiness must fail. */
    private OfflineAuthManager authManager() {
        if (authManager == null) {
            authManager = new OfflineAuthManager(
                    new InMemoryOfflineAuthStorage(),
                    new OuterWrap() {
                        @Override public byte[] wrap(byte[] plaintext) {
                            return plaintext.clone();
                        }
                        @Override public byte[] unwrap(byte[] wrapped) {
                            return wrapped.clone();
                        }
                    },
                    new AndroidAuthClock());
            try {
                authManager.enrol(new char[]{'1', '2', '3', '4', '5', '6'},
                        ACCOUNT, RoleCategory.STAFF,
                        System.currentTimeMillis(), 100_000);
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
        }
        return authManager;
    }
    private FakeServer server;
    private SyncManifestStore manifestStore;
    private final List<Long> sleeps = new ArrayList<Long>();

    static final class FakeServer implements SyncTransport {
        static final int MODE_NORMAL = 0;
        /** complete=true on every page, cursor still offered. */
        static final int MODE_PREMATURE_COMPLETE = 1;
        /** Final page complete=true but still offers a cursor. */
        static final int MODE_COMPLETE_WITH_CURSOR = 2;
        /** Serve only serveLimit rows, then complete with no cursor. */
        static final int MODE_SHORT_NO_CURSOR = 3;

        int mode = MODE_NORMAL;
        int serveLimit = -1;
        /** Bootstrap requests at/after this offset drop (kill proxy). */
        int failFromOffset = -1;
        int ioFailures;
        int http503Failures;
        int http429Failures;
        long pullNextSeqOverride = -1;
        int bootstrapCalls;
        int pushCalls;
        final List<String> bootstrapCursors = new ArrayList<String>();
        final List<String> pushedOperationIds = new ArrayList<String>();
        List<JSONObject> rows = new ArrayList<JSONObject>();
        final Map<String, Integer> counts = new LinkedHashMap<String, Integer>();

        void buildScale() throws Exception {
            rows = new ArrayList<JSONObject>();
            counts.clear();
            for (int i = 0; i < 6; i++) {
                add("grades", "grd_" + i, new JSONObject()
                        .put("id", "grd_" + i).put("name", "Grade " + i)
                        .put("level", i).put("reportTitle", "Grade " + i));
            }
            for (int i = 0; i < 12; i++) {
                add("streams", "str_" + i, new JSONObject()
                        .put("id", "str_" + i).put("gradeId", "grd_" + (i % 6))
                        .put("name", "Stream " + i).put("classTeacherLabel", "")
                        .put("sort", i));
            }
            for (int i = 0; i < 10; i++) {
                add("subjects", "sub_" + i, new JSONObject()
                        .put("id", "sub_" + i).put("name", "Subject " + i)
                        .put("shortName", "S" + i).put("sort", i));
            }
            for (int i = 0; i < 3; i++) {
                add("exams", "exm_" + i, new JSONObject()
                        .put("id", "exm_" + i).put("name", "Exam " + i)
                        .put("code", "E" + i).put("sort", i));
            }
            for (int i = 0; i < 2; i++) {
                add("academic_years", "yr_" + i, new JSONObject()
                        .put("id", "yr_" + i).put("name", "202" + i).put("sort", i));
            }
            for (int i = 0; i < 3; i++) {
                add("terms", "trm_" + i, new JSONObject()
                        .put("id", "trm_" + i).put("name", "Term " + i).put("sort", i));
            }
            add("mark_controls", "yr_0|trm_0|exm_0", new JSONObject()
                    .put("yearId", "yr_0").put("termId", "trm_0")
                    .put("examId", "exm_0").put("entryAllowed", true)
                    .put("editAllowed", true));
            add("assignments", "asg_0", new JSONObject()
                    .put("id", "asg_0").put("userId", ACCOUNT)
                    .put("kind", "subject_teacher").put("gradeId", "grd_0")
                    .put("streamId", "str_0").put("subjectId", "sub_0"));
            for (int i = 0; i < 600; i++) {
                add("learners", "lrn_" + i, new JSONObject()
                        .put("id", "lrn_" + i).put("roll", i)
                        .put("fullName", "Learner " + i).put("gender", "F")
                        .put("gradeId", "grd_" + (i % 6))
                        .put("streamId", "str_" + (i % 12))
                        .put("status", "active")
                        .put("admissionNumber", "ADM" + i)
                        .put("cohortYear", "2026"));
            }
            // Every remaining server registry entity, including the
            // staff-scope rows a super-admin manifest always carries.
            // The old scale fake omitted these, which is how a
            // complete download could still fail PARTIAL_SCOPE.
            add("term_dates", "yr_0|trm_0", new JSONObject()
                    .put("yearId", "yr_0").put("termId", "trm_0")
                    .put("closingDate", "2026-04-01")
                    .put("openingDate", "2026-01-05"));
            add("grading_bands", "90", new JSONObject()
                    .put("minScore", 90).put("code", "EE1").put("points", 8));
            add("grading_bands", "75", new JSONObject()
                    .put("minScore", 75).put("code", "EE2").put("points", 7));
            add("school_profile", "1", new JSONObject()
                    .put("id", 1).put("name", "Test School"));
            add("role_access_policy", "1", new JSONObject()
                    .put("id", 1).put("policy", new JSONObject()));
            add("admission_number_settings", "1", new JSONObject()
                    .put("id", 1).put("prefix", "MKS")
                    .put("includeYear", true).put("numberDigits", 4));
            for (int i = 0; i < 3; i++) {
                add("staff_directory", "stf_" + i, new JSONObject()
                        .put("id", "stf_" + i).put("fullName", "Staff " + i)
                        .put("role", "teacher").put("active", true)
                        .put("isDeputy", false));
            }
            for (int i = 0; i < 12; i++) {
                add("guardian_contacts", "gct_" + i, new JSONObject()
                        .put("id", "gct_" + i).put("learnerId", "lrn_" + i)
                        .put("name", "Guardian " + i)
                        .put("relationship", "Mother")
                        .put("phone", "07000000" + i)
                        .put("email", "guardian" + i + "@example.invalid")
                        .put("preferredChannel", "phone").put("notes", ""));
                add("daily_attendance", "lrn_" + i + "|2026-01-05",
                        new JSONObject()
                                .put("learnerId", "lrn_" + i)
                                .put("attendanceDate", "2026-01-05")
                                .put("yearId", "yr_0").put("termId", "trm_0")
                                .put("gradeId", "grd_0").put("streamId", "str_0")
                                .put("status", "present"));
            }
            add("term_notes", "lrn_0|yr_0|trm_0", new JSONObject()
                    .put("learnerId", "lrn_0").put("yearId", "yr_0")
                    .put("termId", "trm_0").put("daysPresent", 18)
                    .put("daysExpected", 20).put("comment", "Good"));
            add("subject_remarks", "lrn_0|sub_0|yr_0|trm_0", new JSONObject()
                    .put("learnerId", "lrn_0").put("subjectId", "sub_0")
                    .put("yearId", "yr_0").put("termId", "trm_0")
                    .put("remark", "Keep it up"));
            // Registry v2 entities (one row each): a v2 manifest must
            // baseline these too, or READY is PARTIAL_SCOPE on the
            // first real download. Marks filler below absorbs the
            // extra rows so SCALE_TOTAL is unchanged.
            add("timetable_periods", "prd_0", new JSONObject()
                    .put("id", "prd_0").put("yearId", "yr_0")
                    .put("termId", "trm_0").put("label", "Period 1")
                    .put("startTime", "08:00").put("endTime", "08:40")
                    .put("sort", 1).put("isBreak", false));
            add("timetable_entries", "tte_0", new JSONObject()
                    .put("id", "tte_0").put("yearId", "yr_0")
                    .put("termId", "trm_0").put("dayOfWeek", 1)
                    .put("periodId", "prd_0").put("gradeId", "grd_0")
                    .put("streamId", "str_0").put("subjectId", "sub_0")
                    .put("teacherUserId", ACCOUNT).put("blockLength", 1)
                    .put("locked", false));
            add("school_events", "evt_0", new JSONObject()
                    .put("id", "evt_0").put("title", "Assembly")
                    .put("eventDate", "2026-01-12").put("audience", "school"));
            add("homework_tasks", "hwk_0", new JSONObject()
                    .put("id", "hwk_0").put("title", "Read chapter 1")
                    .put("subjectId", "sub_0").put("gradeId", "grd_0")
                    .put("streamId", "str_0").put("yearId", "yr_0")
                    .put("termId", "trm_0").put("dueDate", "2026-01-09")
                    .put("assignedBy", ACCOUNT));
            add("homework_progress", "hwk_0|lrn_0", new JSONObject()
                    .put("taskId", "hwk_0").put("learnerId", "lrn_0")
                    .put("status", "pending"));
            add("textbook_assignments", "txt_0", new JSONObject()
                    .put("id", "txt_0").put("learnerId", "lrn_0")
                    .put("title", "Mathematics textbook")
                    .put("subjectId", "sub_0"));
            add("notifications", "ntf_0", new JSONObject()
                    .put("id", "ntf_0").put("title", "Welcome")
                    .put("body", "Term has started").put("kind", "notice")
                    .put("createdAt", "2026-01-05T00:00:00.000Z"));
            add("notification_recipients", "ntf_0|" + ACCOUNT, new JSONObject()
                    .put("notificationId", "ntf_0").put("userId", ACCOUNT));
            add("parent_meeting_requests", "mtg_0", new JSONObject()
                    .put("id", "mtg_0").put("learnerId", "lrn_0")
                    .put("parentUserId", "usr_parent1")
                    .put("topic", "Progress").put("status", "pending")
                    .put("createdAt", "2026-01-05T00:00:00.000Z"));
            add("qr_parent_feedback", "fbk_0", new JSONObject()
                    .put("id", "fbk_0").put("learnerId", "lrn_0")
                    .put("message", "Thank you").put("status", "new")
                    .put("createdAt", "2026-01-05T00:00:00.000Z"));
            add("documents", "doc_0", new JSONObject()
                    .put("id", "doc_0").put("title", "Newsletter")
                    .put("filename", "newsletter.pdf").put("kind", "newsletter")
                    .put("mimeType", "application/pdf").put("sizeBytes", 1024)
                    .put("visibility", "school")
                    .put("createdAt", "2026-01-05T00:00:00.000Z"));
            // Registry v3/v4 entities (one row each), same as the
            // registry v2 rows above: a v4 manifest must baseline
            // these too. Marks filler below absorbs the extra rows
            // so SCALE_TOTAL is unchanged.
            add("pathway_scores", "lrn_0|yr_0|trm_0", new JSONObject()
                    .put("learnerId", "lrn_0").put("yearId", "yr_0")
                    .put("termId", "trm_0")
                    .put("artsSports", 70).put("socialSciences", 65)
                    .put("stem", 80));
            add("term_assessments", "yr_0|trm_0|exm_0", new JSONObject()
                    .put("yearId", "yr_0").put("termId", "trm_0")
                    .put("examId", "exm_0").put("active", true));
            add("learner_year_placements", "lrn_0|yr_0", new JSONObject()
                    .put("learnerId", "lrn_0").put("yearId", "yr_0")
                    .put("gradeId", "grd_0").put("streamId", "str_0"));
            int marks = SCALE_TOTAL - rows.size();
            for (int i = 0; i < marks; i++) {
                String learner = "lrn_" + (i % 600);
                String subject = "sub_" + ((i / 600) % 10);
                String exam = "exm_" + ((i / 6000) % 3);
                add("marks", learner + "|" + subject + "|" + exam + "|yr_0|trm_0",
                        new JSONObject()
                                .put("learnerId", learner).put("subjectId", subject)
                                .put("examId", exam).put("score", 40 + (i % 60))
                                .put("yearId", "yr_0").put("termId", "trm_0")
                                .put("gradeId", "grd_0").put("streamId", "str_0")
                                .put("status", "entered"));
            }
            assertEquals(SCALE_TOTAL, rows.size());
        }

        void buildSmall(List<JSONObject> smallRows) {
            rows = smallRows;
            counts.clear();
            for (JSONObject row : rows) {
                String entity = row.optString("entity");
                Integer soFar = counts.get(entity);
                counts.put(entity, (soFar == null ? 0 : soFar) + 1);
            }
        }

        private void add(String entity, String key, JSONObject data) throws Exception {
            rows.add(row(entity, key, data));
            Integer soFar = counts.get(entity);
            counts.put(entity, (soFar == null ? 0 : soFar) + 1);
        }

        static JSONObject row(String entity, String key, JSONObject data) throws Exception {
            JSONObject row = new JSONObject();
            row.put("entity", entity);
            row.put("key", key);
            row.put("version", 1);
            SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(entity);
            row.put("hash", def == null ? "unknownhash"
                    : CanonicalJson.rowHash(def.fields, data));
            row.put("data", data);
            return row;
        }

        @Override
        public Response execute(String method, String path, String token, String body)
                throws IOException {
            try {
                if (path.endsWith("/capabilities")) {
                    return json("{\"protocol\":{\"current\":1,\"minSupported\":1},"
                            + "\"registryVersion\":" + SyncEntityRegistry.REGISTRY_VERSION + ",\"minAppVersionCode\":0,"
                            + "\"enrolment\":{\"teacher\":true},"
                            + "\"features\":{\"nativeAuth\":true,\"bootstrap\":true,"
                            + "\"pull\":true,\"push\":true},"
                            + "\"requestId\":\"req_c\","
                            + "\"serverTime\":\"2026-12-19T00:00:00.000Z\"}");
                }
                if (path.endsWith("/auth/login")) {
                    return json("{\"deviceId\":\"dev_1\",\"deviceToken\":\"faketoken123\","
                            + "\"tokenExpiresAt\":\"2027-01-18T00:00:00.000Z\","
                            + "\"actor\":{\"id\":\"" + ACCOUNT + "\","
                            + "\"email\":\"teacher@example.invalid\","
                            + "\"fullName\":\"Test Teacher\",\"role\":\"teacher\","
                            + "\"learnerId\":null,\"isDeputy\":false},"
                            + "\"capabilities\":{},\"dataScopeVersion\":\"scope1\","
                            + "\"capabilityVersion\":\"cap1\","
                            + "\"offlineGrant\":{\"grantId\":\"grt_1\","
                            + "\"validUntil\":\"2099-01-01T00:00:00.000Z\"},"
                            + "\"sync\":{\"epoch\":1,\"highWaterSeq\":10},"
                            + "\"requestId\":\"req_l\","
                            + "\"serverTime\":\"2026-12-19T00:00:00.000Z\"}");
                }
                if (path.endsWith("/sync/bootstrap")) {
                    bootstrapCalls++;
                    JSONObject request = new JSONObject(body);
                    String cursor = request.has("cursor")
                            ? request.getString("cursor") : null;
                    bootstrapCursors.add(cursor);
                    int offset = cursor == null ? 0
                            : Integer.parseInt(cursor.substring("off:".length()));
                    if (http429Failures > 0) {
                        http429Failures--;
                        Map<String, String> headers = new HashMap<String, String>();
                        headers.put("Retry-After", "2");
                        return new Response(429,
                                "{\"error\":{\"code\":\"RATE_LIMITED\","
                                        + "\"message\":\"Slow down.\",\"retryable\":true},"
                                        + "\"requestId\":\"req_429\","
                                        + "\"serverTime\":\"2026-12-19T00:00:00.000Z\"}",
                                headers);
                    }
                    if (http503Failures > 0) {
                        http503Failures--;
                        return new Response(503,
                                "{\"error\":{\"code\":\"INTERNAL\","
                                        + "\"message\":\"Unavailable.\",\"retryable\":true},"
                                        + "\"requestId\":\"req_503\","
                                        + "\"serverTime\":\"2026-12-19T00:00:00.000Z\"}",
                                new HashMap<String, String>());
                    }
                    if (ioFailures > 0) {
                        ioFailures--;
                        throw new IOException("simulated blip");
                    }
                    if (failFromOffset >= 0 && offset >= failFromOffset) {
                        throw new IOException("simulated drop");
                    }
                    return json(bootstrapPage(offset));
                }
                if (path.endsWith("/sync/pull")) {
                    JSONObject request = new JSONObject(body);
                    long since = request.optLong("sinceSeq", 0);
                    long nextSeq = pullNextSeqOverride >= 0
                            ? pullNextSeqOverride : Math.max(since, 12);
                    JSONObject page = new JSONObject();
                    page.put("epoch", 1);
                    page.put("changes", new JSONArray());
                    page.put("nextSeq", nextSeq);
                    page.put("highWaterSeq", Math.max(nextSeq, 12));
                    page.put("hasMore", false);
                    page.put("directives", new JSONArray());
                    page.put("dataScopeVersion", "scope1");
                    page.put("capabilityVersion", "cap1");
                    page.put("pageHash", CanonicalJson.sha256Hex(
                            CanonicalJson.canonicalize(new JSONArray())));
                    page.put("requestId", "req_pull");
                    page.put("serverTime", "2026-12-19T00:00:00.000Z");
                    return json(page.toString());
                }
                if (path.endsWith("/sync/checkpoint")) {
                    return json("{\"epoch\":1,\"ackedSeq\":12,\"highWaterSeq\":12,"
                            + "\"requestId\":\"req_k\","
                            + "\"serverTime\":\"2026-12-19T00:00:00.000Z\"}");
                }
                if (path.endsWith("/sync/push")) {
                    pushCalls++;
                    JSONObject request = new JSONObject(body);
                    JSONArray ops = request.getJSONArray("operations");
                    JSONArray results = new JSONArray();
                    for (int i = 0; i < ops.length(); i++) {
                        JSONObject op = ops.getJSONObject(i);
                        pushedOperationIds.add(op.getString("operationId"));
                        JSONObject result = new JSONObject();
                        result.put("operationId", op.getString("operationId"));
                        result.put("entity", op.getString("entity"));
                        result.put("key", op.getString("key"));
                        result.put("status", "applied");
                        result.put("version", 5);
                        result.put("hash", "appliedhash");
                        result.put("seq", 13);
                        results.put(result);
                    }
                    JSONObject out = new JSONObject();
                    out.put("results", results);
                    out.put("requestId", "req_p");
                    out.put("serverTime", "2026-12-19T00:00:00.000Z");
                    return json(out.toString());
                }
                return new Response(404, "{}", new HashMap<String, String>());
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException(e);
            }
        }

        private Response json(String body) {
            return new Response(200, body, new HashMap<String, String>());
        }

        private String bootstrapPage(int offset) throws Exception {
            int limit = mode == MODE_SHORT_NO_CURSOR && serveLimit >= 0
                    ? Math.min(serveLimit, rows.size()) : rows.size();
            int end = Math.min(offset + 500, limit);
            JSONArray pageRows = new JSONArray();
            JSONArray hashRows = new JSONArray();
            for (int i = offset; i < end; i++) {
                JSONObject row = rows.get(i);
                pageRows.put(row);
                JSONObject entry = new JSONObject();
                entry.put("entity", row.getString("entity"));
                entry.put("key", row.getString("key"));
                entry.put("version", row.getLong("version"));
                entry.put("hash", row.getString("hash"));
                hashRows.put(entry);
            }
            boolean lastServed = end >= limit;
            boolean complete;
            String nextCursor;
            switch (mode) {
                case MODE_PREMATURE_COMPLETE:
                    complete = true;
                    nextCursor = lastServed ? null : "off:" + end;
                    break;
                case MODE_COMPLETE_WITH_CURSOR:
                    complete = lastServed;
                    nextCursor = "off:" + end;
                    break;
                case MODE_SHORT_NO_CURSOR:
                    complete = lastServed;
                    nextCursor = lastServed ? null : "off:" + end;
                    break;
                default:
                    complete = lastServed;
                    nextCursor = lastServed ? null : "off:" + end;
                    break;
            }
            JSONObject countsJson = new JSONObject();
            for (Map.Entry<String, Integer> entry : counts.entrySet()) {
                countsJson.put(entry.getKey(), entry.getValue().intValue());
            }
            JSONObject manifest = new JSONObject();
            manifest.put("epoch", 1);
            manifest.put("snapshotSeq", 10);
            manifest.put("dataScopeVersion", "scope1");
            manifest.put("counts", countsJson);
            JSONObject page = new JSONObject();
            page.put("epoch", 1);
            page.put("snapshotSeq", 10);
            page.put("dataScopeVersion", "scope1");
            page.put("registryVersion", SyncEntityRegistry.REGISTRY_VERSION);
            page.put("rows", pageRows);
            page.put("nextCursor", nextCursor == null ? JSONObject.NULL : nextCursor);
            page.put("complete", complete);
            page.put("counts", countsJson);
            page.put("manifestHash",
                    CanonicalJson.sha256Hex(CanonicalJson.canonicalize(manifest)));
            page.put("pageHash",
                    CanonicalJson.sha256Hex(CanonicalJson.canonicalize(hashRows)));
            page.put("requestId", "req_b");
            page.put("serverTime", "2026-12-19T00:00:00.000Z");
            return page.toString();
        }
    }

    @Before
    public void setUp() throws Exception {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(FILE_DB);
        db = Room.inMemoryDatabaseBuilder(context, MukuyuNativeDatabase.class)
                .allowMainThreadQueries()
                .build();
        server = new FakeServer();
        server.buildScale();
        manifestStore = new SyncManifestStore(context);
        manifestStore.clear(ACCOUNT);
        context.getSharedPreferences("mukuyu_provisioning_state", Context.MODE_PRIVATE)
                .edit().clear().commit();
        sleeps.clear();
    }

    @After
    public void tearDown() {
        if (db != null) db.close();
        if (manifestStore != null) manifestStore.clear(ACCOUNT);
        context.deleteDatabase(FILE_DB);
    }

    private SyncEngine engine(boolean pushEnabled) {
        SyncEngine engine = new SyncEngine(db, ACCOUNT, "",
                new NativeSyncFlags(true, pushEnabled,
                        NativeSyncFlags.DEFAULT_BASE_URL),
                new NativeSyncClient(server), manifestStore);
        engine.setSleeper(new SyncEngine.Sleeper() {
            @Override public void sleep(long millis) {
                sleeps.add(millis);
            }
        });
        return engine;
    }

    @Test
    public void scaleBootstrap7618Across16PagesCompletes() {
        SyncEngine.SyncOutcome outcome = engine(false).syncNow("token");
        assertNull(outcome.errorMessage, outcome.errorCode);
        assertEquals(16, server.bootstrapCalls);
        SyncStateEntity state = db.syncDao().syncState(ACCOUNT);
        assertTrue(state.bootstrapComplete);
        assertNull(state.bootstrapCursor);
        SyncManifestStore.Manifest manifest = manifestStore.load(ACCOUNT);
        assertNotNull(manifest);
        assertTrue(manifest.pagesComplete);
        assertNotNull(manifest.completedAt);
        assertEquals(SCALE_TOTAL, manifest.totalExpected());
        assertEquals(SCALE_TOTAL, manifest.totalApplied());
        assertEquals(600, db.learnerDao().learnerCount(ACCOUNT));
    }

    @Test
    public void prematureCompleteAt2500KeepsPaging() {
        server.mode = FakeServer.MODE_PREMATURE_COMPLETE;
        SyncEngine.SyncOutcome outcome = engine(false).syncNow("token");
        assertNull(outcome.errorMessage, outcome.errorCode);
        // complete=true from page 1 (500/7618, 2500/7618, ...) must not
        // stop the download while counts are short and a cursor exists.
        assertEquals(16, server.bootstrapCalls);
        assertTrue(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
        assertEquals(SCALE_TOTAL, manifestStore.load(ACCOUNT).totalApplied());
    }

    @Test
    public void completeWithNonNullCursorFullCountClearsCursor() {
        server.mode = FakeServer.MODE_COMPLETE_WITH_CURSOR;
        SyncEngine.SyncOutcome outcome = engine(false).syncNow("token");
        assertNull(outcome.errorMessage, outcome.errorCode);
        assertEquals(16, server.bootstrapCalls);
        SyncStateEntity state = db.syncDao().syncState(ACCOUNT);
        assertTrue(state.bootstrapComplete);
        assertNull("cursor must be durably cleared on genuine completion",
                state.bootstrapCursor);
    }

    @Test
    public void shortWithNoCursorIsIntegrityErrorNamingCountsThenRecovers() {
        server.mode = FakeServer.MODE_SHORT_NO_CURSOR;
        server.serveLimit = 2500;
        SyncEngine.SyncOutcome failed = engine(false).syncNow("token");
        assertEquals("INTEGRITY_FAILED", failed.errorCode);
        assertTrue(failed.errorMessage, failed.errorMessage.contains("2500"));
        assertTrue(failed.errorMessage, failed.errorMessage.contains("7618"));
        assertFalse(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
        // Stored rows are kept; the next attempt re-downloads cleanly.
        assertTrue(db.learnerDao().learnerCount(ACCOUNT) > 0);
        server.mode = FakeServer.MODE_NORMAL;
        server.serveLimit = -1;
        SyncEngine.SyncOutcome recovered = engine(false).syncNow("token");
        assertNull(recovered.errorMessage, recovered.errorCode);
        assertTrue(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
        assertEquals(600, db.learnerDao().learnerCount(ACCOUNT));
    }

    @Test
    public void resumeAfterKillContinuesFromPersistedCursor() {
        db.close();
        db = Room.databaseBuilder(context, MukuyuNativeDatabase.class, FILE_DB)
                .allowMainThreadQueries()
                .build();
        server.failFromOffset = 2500;
        SyncEngine.SyncOutcome first = engine(false).syncNow("token");
        assertEquals("NETWORK", first.errorCode);
        SyncStateEntity state = db.syncDao().syncState(ACCOUNT);
        assertFalse(state.bootstrapComplete);
        assertEquals("off:2500", state.bootstrapCursor);
        assertEquals(2500, manifestStore.load(ACCOUNT).totalApplied());

        // Kill proxy: close and reopen the same database file, new
        // engine instance. Resume must not restart from zero.
        db.close();
        db = Room.databaseBuilder(context, MukuyuNativeDatabase.class, FILE_DB)
                .allowMainThreadQueries()
                .build();
        server.failFromOffset = -1;
        server.bootstrapCursors.clear();
        SyncEngine.SyncOutcome second = engine(false).syncNow("token");
        assertNull(second.errorMessage, second.errorCode);
        assertEquals("off:2500", server.bootstrapCursors.get(0));
        assertTrue(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
        assertEquals(SCALE_TOTAL, manifestStore.load(ACCOUNT).totalApplied());
    }

    @Test
    public void manifestSelfHealRebuildsWhenLocalCountsAgree() throws Exception {
        server.buildSmall(smallRows());
        assertNull(engine(false).syncNow("token").errorCode);
        // Simulate the lost async manifest write: state says complete,
        // manifest stamp/flag gone.
        SyncManifestStore.Manifest manifest = manifestStore.load(ACCOUNT);
        manifest.completedAt = null;
        manifest.pagesComplete = false;
        manifest.appliedCounts.clear();
        manifestStore.save(ACCOUNT, manifest);
        int callsBefore = server.bootstrapCalls;
        SyncEngine.SyncOutcome outcome = engine(false).syncNow("token");
        assertNull(outcome.errorMessage, outcome.errorCode);
        assertEquals("heal must not re-download", callsBefore, server.bootstrapCalls);
        manifest = manifestStore.load(ACCOUNT);
        assertTrue(manifest.pagesComplete);
        assertNotNull(manifest.completedAt);
        assertTrue(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
    }

    @Test
    public void manifestSelfHealRebootstrapsWhenLocalCountsDisagree() throws Exception {
        server.buildSmall(smallRows());
        assertNull(engine(false).syncNow("token").errorCode);
        SyncManifestStore.Manifest manifest = manifestStore.load(ACCOUNT);
        manifest.completedAt = null;
        manifest.pagesComplete = false;
        manifestStore.save(ACCOUNT, manifest);
        // Local data no longer matches the manifest promise. The row
        // must be genuinely missing: a tombstoned row still counts as
        // downloaded, so tombstoning alone is not a disagreement.
        db.getOpenHelper().getWritableDatabase().execSQL(
                "DELETE FROM marks WHERE account_id = ?",
                new Object[]{ACCOUNT});
        db.getOpenHelper().getWritableDatabase().execSQL(
                "DELETE FROM learners WHERE account_id = ?",
                new Object[]{ACCOUNT});
        int callsBefore = server.bootstrapCalls;
        SyncEngine.SyncOutcome outcome = engine(false).syncNow("token");
        assertNull(outcome.errorMessage, outcome.errorCode);
        assertTrue("disagreement must re-bootstrap",
                server.bootstrapCalls > callsBefore);
        assertTrue(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
        assertEquals(1, db.learnerDao().learnerCount(ACCOUNT));
    }

    @Test
    public void pullNextSeqRegressionNeverRewindsCursor() throws Exception {
        server.buildSmall(smallRows());
        assertNull(engine(false).syncNow("token").errorCode);
        long cursorBefore = db.syncDao().syncState(ACCOUNT).cursorSeq;
        assertEquals(12, cursorBefore);
        server.pullNextSeqOverride = 3;
        SyncEngine.SyncOutcome outcome = engine(false).syncNow("token");
        // Strict cursor validation rejects a regressed nextSeq
        // before applying rows or moving the persisted cursor.
        assertEquals("SYNC_CURSOR_INVALID", outcome.errorCode);
        assertEquals(cursorBefore, db.syncDao().syncState(ACCOUNT).cursorSeq);
    }

    @Test
    public void transientPageFailuresRetryWithBackoffAndRetryAfter() throws Exception {
        server.buildSmall(smallRows());
        server.ioFailures = 2;
        server.http503Failures = 1;
        server.http429Failures = 1;
        SyncEngine.SyncOutcome outcome = engine(false).syncNow("token");
        assertNull(outcome.errorMessage, outcome.errorCode);
        assertTrue(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
        assertEquals(4, sleeps.size());
        boolean retryAfterRespected = false;
        for (Long sleep : sleeps) {
            if (sleep >= 2000) retryAfterRespected = true;
        }
        assertTrue("Retry-After: 2 must be respected", retryAfterRespected);
    }

    @Test
    public void unknownAndUnmappedRowsCountTowardProgress() throws Exception {
        List<JSONObject> rows = new ArrayList<JSONObject>();
        rows.add(FakeServer.row("grades", "grd_1", new JSONObject()
                .put("id", "grd_1").put("name", "Grade 1").put("level", 1)
                .put("reportTitle", "Grade 1")));
        rows.add(FakeServer.row("admission_number_settings", "1", new JSONObject()
                .put("id", 1).put("prefix", "ADM").put("includeYear", true)
                .put("numberDigits", 4)));
        // Real server manifests count every scoped entity, including
        // the reference entities strict validation requires.
        rows.add(FakeServer.row("academic_years", "yr_1", new JSONObject()
                .put("id", "yr_1").put("name", "2026").put("sort", 1)));
        rows.add(FakeServer.row("terms", "trm_1", new JSONObject()
                .put("id", "trm_1").put("name", "Term 1").put("sort", 1)));
        rows.add(FakeServer.row("subjects", "sub_1", new JSONObject()
                .put("id", "sub_1").put("name", "Mathematics")
                .put("shortName", "MATH").put("sort", 1)));
        rows.add(FakeServer.row("future_entity", "x1", new JSONObject()
                .put("id", "x1")));
        server.buildSmall(rows);
        final int[] lastProgress = new int[2];
        SyncEngine engine = engine(false);
        engine.setProgressListener(new SyncEngine.ProgressListener() {
            @Override public void onProgress(String stage, int applied, int expected) {
                if ("bootstrap".equals(stage)) {
                    lastProgress[0] = applied;
                    lastProgress[1] = expected;
                }
            }
        });
        SyncEngine.SyncOutcome outcome = engine.syncNow("token");
        assertNull(outcome.errorMessage, outcome.errorCode);
        assertEquals(6, lastProgress[0]);
        assertEquals(6, lastProgress[1]);
        assertTrue(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
    }

    @Test
    public void pageRowsSortedByDependencyRankForForeignKeys() throws Exception {
        // Child rows first in the page: applying in server order would
        // fail foreign keys; rank sorting must store parents first.
        List<JSONObject> rows = smallRows();
        Collections.reverse(rows);
        server.buildSmall(rows);
        SyncEngine.SyncOutcome outcome = engine(false).syncNow("token");
        assertNull(outcome.errorMessage, outcome.errorCode);
        assertEquals(1, db.learnerDao().learnerCount(ACCOUNT));
    }

    @Test
    public void constraintFailureIsIntegrityErrorNamingEntityAndKey() throws Exception {
        List<JSONObject> rows = new ArrayList<JSONObject>();
        rows.add(FakeServer.row("learners", "lrn_orphan", new JSONObject()
                .put("id", "lrn_orphan").put("roll", 1)
                .put("fullName", "Orphan").put("gender", "F")
                .put("gradeId", "grd_missing").put("streamId", "str_missing")
                .put("status", "active").put("admissionNumber", "ADM9")
                .put("cohortYear", "2026")));
        server.buildSmall(rows);
        SyncEngine.SyncOutcome outcome = engine(false).syncNow("token");
        assertEquals("INTEGRITY_FAILED", outcome.errorCode);
        assertTrue(outcome.errorMessage, outcome.errorMessage.contains("learners"));
        assertTrue(outcome.errorMessage, outcome.errorMessage.contains("lrn_orphan"));
        assertFalse(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
    }

    @Test
    public void scaleProvisionReadyOfflineWriteRestartSyncExactlyOnce() throws Exception {
        db.close();
        db = Room.databaseBuilder(context, MukuyuNativeDatabase.class, FILE_DB)
                .allowMainThreadQueries()
                .build();
        final boolean[] pinEnrolled = new boolean[1];
        FirstSyncCoordinator coordinator = new FirstSyncCoordinator(
                context, db,
                new NativeSyncFlags(true, true, NativeSyncFlags.DEFAULT_BASE_URL),
                new ProvisioningFlags(true),
                new NativeSyncClient(server),
                new FirstSyncCoordinator.TokenWrapper() {
                    @Override public String wrap(String token) { return "wrapped:" + token; }
                    @Override public String unwrap(String cipher) {
                        return cipher.replace("wrapped:", "");
                    }
                },
                new FirstSyncCoordinator.PinEnroller() {
                    @Override public boolean isEnrolled(String accountId) {
                        return pinEnrolled[0];
                    }
                    @Override public void enrol(String accountId, String role,
                                                String grantValidUntil) {
                        pinEnrolled[0] = true;
                        authManager();
                    }
                }, authManager());
        FirstSyncCoordinator.Result result = coordinator.provision(
                "teacher@example.invalid", "fake-password",
                "install-bootstrap-resume", "Test");
        assertTrue("expected READY, got " + result.failureCode + ": "
                + result.failureMessage, result.ready);
        assertEquals("OFFLINE MODE READY", result.report.banner());
        assertEquals(SCALE_TOTAL, result.report.expectedRows);
        ReadinessVerifier.ReadyReport report = new ReadinessVerifier(
                db, manifestStore, authManager()).verify(ACCOUNT, -1, System.currentTimeMillis());
        assertTrue(report.detail(), report.isReady());

        // Offline PIN unlock (fake test PIN only).
        OfflineAuthManager auth = new OfflineAuthManager(
                new InMemoryOfflineAuthStorage(),
                new OuterWrap() {
                    @Override public byte[] wrap(byte[] plaintext) {
                        return plaintext.clone();
                    }
                    @Override public byte[] unwrap(byte[] wrapped) {
                        return wrapped.clone();
                    }
                },
                new AndroidAuthClock());
        char[] pin = {'1', '2', '3', '4', '5', '6'};
        auth.enrol(pin, ACCOUNT, RoleCategory.STAFF,
                System.currentTimeMillis(), 100_000);
        assertEquals(OfflineAuthManager.UnlockStatus.WRONG_PIN,
                auth.unlock(new char[]{'9', '9', '9', '9', '9', '9'}).status);
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS, auth.unlock(pin).status);

        // Offline write, then restart proxy (close/reopen same file).
        MarksRepository.Selection selection = new MarksRepository.Selection();
        selection.gradeId = "grd_0";
        selection.streamId = "str_0";
        selection.subjectId = "sub_0";
        selection.examId = "exm_0";
        selection.yearId = "yr_0";
        selection.termId = "trm_0";
        new MarksRepository(db, ACCOUNT, "").saveSheet(selection,
                Collections.singletonList(
                        new MarksRepository.Entry("lrn_0", "91")),
                System.currentTimeMillis());
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        db.close();
        db = Room.databaseBuilder(context, MukuyuNativeDatabase.class, FILE_DB)
                .allowMainThreadQueries()
                .build();
        MarkEntity mark = db.marksDao().mark(
                ACCOUNT, "lrn_0", "sub_0", "exm_0", "yr_0", "trm_0");
        assertNotNull(mark);
        assertEquals(91.0, mark.score, 0.001);
        assertEquals("pending", mark.syncState);
        assertEquals(600, db.learnerDao().learnerCount(ACCOUNT));

        // Reconnect: pushed exactly once, second sync sends nothing.
        SyncEngine.SyncOutcome outcome = engine(true).syncNow("faketoken123");
        assertNull(outcome.errorMessage, outcome.errorCode);
        assertNotNull(outcome.push);
        assertEquals(1, outcome.push.applied);
        assertEquals(1, server.pushedOperationIds.size());
        int pushCalls = server.pushCalls;
        engine(true).syncNow("faketoken123");
        assertEquals(pushCalls, server.pushCalls);
        assertEquals(1, server.pushedOperationIds.size());
    }

    /**
     * Ian's 2026-12-20 state: bootstrap completed and the manifest was
     * stamped, but guardian contacts and admission settings were never
     * stored, so readiness said PARTIAL_SCOPE and Check again looped.
     * Resume must repair by safe re-bootstrap, preserving pending work.
     */
    @Test
    public void partialScopeFromDroppedStaffEntitiesRepairsOnResume()
            throws Exception {
        FirstSyncCoordinator.Result first = coordinator(false).provision(
                "teacher@example.invalid", "fake-password",
                "install-partial-scope", "Test");
        assertTrue("expected READY, got " + first.failureCode + ": "
                + first.failureMessage, first.ready);
        // Simulate the older build dropping those rows after a
        // complete, stamped download.
        db.getOpenHelper().getWritableDatabase().execSQL(
                "DELETE FROM admission_number_settings");
        db.getOpenHelper().getWritableDatabase().execSQL(
                "DELETE FROM guardian_contacts");
        db.getOpenHelper().getWritableDatabase().execSQL(
                "DELETE FROM guardians");
        ReadinessVerifier.ReadyReport broken = new ReadinessVerifier(
                db, manifestStore, authManager()).verify(ACCOUNT, -1,
                System.currentTimeMillis());
        assertEquals(ReadinessVerifier.ReadyState.PARTIAL_SCOPE, broken.state);
        assertTrue(broken.detail(),
                broken.detail().contains("guardian contacts 0 of 12"));
        assertTrue(broken.detail(),
                broken.detail().contains("admission number settings 0 of 1"));
        assertFalse(broken.detail(), broken.detail().contains("[["));
        // Pending offline work must survive the repair.
        MarksRepository.Selection selection = new MarksRepository.Selection();
        selection.gradeId = "grd_0";
        selection.streamId = "str_0";
        selection.subjectId = "sub_0";
        selection.examId = "exm_0";
        selection.yearId = "yr_0";
        selection.termId = "trm_0";
        new MarksRepository(db, ACCOUNT, "").saveSheet(selection,
                Collections.singletonList(
                        new MarksRepository.Entry("lrn_0", "88")),
                System.currentTimeMillis());
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));

        int callsBefore = server.bootstrapCalls;
        FirstSyncCoordinator.Result repaired =
                coordinator(false).resume("faketoken123");
        assertTrue("expected READY after repair, got "
                + repaired.failureCode + ": " + repaired.failureMessage,
                repaired.ready);
        assertTrue("repair must re-download",
                server.bootstrapCalls > callsBefore);
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        assertNotNull(db.structureDao().admissionNumberSettings(ACCOUNT));
        assertEquals(2, db.learnerDao()
                .contactsForLearner(ACCOUNT, "lrn_0").size());
        ReadinessVerifier.ReadyReport report = new ReadinessVerifier(
                db, manifestStore, authManager()).verify(ACCOUNT, -1,
                System.currentTimeMillis());
        assertTrue(report.detail(), report.isReady());
    }

    private FirstSyncCoordinator coordinator(boolean push) {
        return new FirstSyncCoordinator(
                context, db,
                new NativeSyncFlags(true, push,
                        NativeSyncFlags.DEFAULT_BASE_URL),
                new ProvisioningFlags(true),
                new NativeSyncClient(server),
                new FirstSyncCoordinator.TokenWrapper() {
                    @Override public String wrap(String token) {
                        return "wrapped:" + token;
                    }
                    @Override public String unwrap(String cipher) {
                        return cipher.replace("wrapped:", "");
                    }
                },
                new FirstSyncCoordinator.PinEnroller() {
                    @Override public boolean isEnrolled(String accountId) {
                        return true;
                    }
                    @Override public void enrol(String accountId, String role,
                                                String grantValidUntil) {
                        authManager();
                    }
                }, authManager());
    }

    private List<JSONObject> smallRows() throws Exception {
        List<JSONObject> rows = new ArrayList<JSONObject>();
        rows.add(FakeServer.row("grades", "grd_1", new JSONObject()
                .put("id", "grd_1").put("name", "Grade 1").put("level", 1)
                .put("reportTitle", "Grade 1")));
        rows.add(FakeServer.row("streams", "str_1", new JSONObject()
                .put("id", "str_1").put("gradeId", "grd_1").put("name", "East")
                .put("classTeacherLabel", "").put("sort", 1)));
        rows.add(FakeServer.row("subjects", "sub_1", new JSONObject()
                .put("id", "sub_1").put("name", "Mathematics")
                .put("shortName", "MATH").put("sort", 1)));
        rows.add(FakeServer.row("exams", "exm_1", new JSONObject()
                .put("id", "exm_1").put("name", "Midterm").put("code", "MID")
                .put("sort", 1)));
        rows.add(FakeServer.row("academic_years", "yr_1", new JSONObject()
                .put("id", "yr_1").put("name", "2026").put("sort", 1)));
        rows.add(FakeServer.row("terms", "trm_1", new JSONObject()
                .put("id", "trm_1").put("name", "Term 1").put("sort", 1)));
        rows.add(FakeServer.row("learners", "lrn_1", new JSONObject()
                .put("id", "lrn_1").put("roll", 1).put("fullName", "Test Learner")
                .put("gender", "F").put("gradeId", "grd_1").put("streamId", "str_1")
                .put("status", "active").put("admissionNumber", "ADM1")
                .put("cohortYear", "2026")));
        rows.add(FakeServer.row("marks", "lrn_1|sub_1|exm_1|yr_1|trm_1",
                new JSONObject()
                        .put("learnerId", "lrn_1").put("subjectId", "sub_1")
                        .put("examId", "exm_1").put("score", 80)
                        .put("yearId", "yr_1").put("termId", "trm_1")
                        .put("gradeId", "grd_1").put("streamId", "str_1")
                        .put("status", "entered")));
        return rows;
    }
}
