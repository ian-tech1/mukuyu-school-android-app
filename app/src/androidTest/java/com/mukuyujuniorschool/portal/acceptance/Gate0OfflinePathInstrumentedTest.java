package com.mukuyujuniorschool.portal.acceptance;

import android.content.Context;
import android.os.Build;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import com.mukuyujuniorschool.portal.conflicts.ConflictResolver;
import com.mukuyujuniorschool.portal.marks.MarksRepository;
import com.mukuyujuniorschool.portal.offlineauth.AndroidAuthClock;
import com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager;
import com.mukuyujuniorschool.portal.offlineauth.OuterWrap;
import com.mukuyujuniorschool.portal.offlineauth.RoleCategory;
import com.mukuyujuniorschool.portal.offlineauth.SharedPreferencesOfflineAuthStorage;
import com.mukuyujuniorschool.portal.provisioning.FirstSyncCoordinator;
import com.mukuyujuniorschool.portal.provisioning.ProvisioningFlags;
import com.mukuyujuniorschool.portal.reports.ReportFileActions;
import com.mukuyujuniorschool.portal.reports.ReportFlags;
import com.mukuyujuniorschool.portal.reports.ReportPdfWriter;
import com.mukuyujuniorschool.portal.reports.ReportPeriod;
import com.mukuyujuniorschool.portal.reports.ReportRepository;
import com.mukuyujuniorschool.portal.structured.ConflictEntity;
import com.mukuyujuniorschool.portal.structured.MarkEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.OutboxOperationEntity;
import com.mukuyujuniorschool.portal.sync.CanonicalJson;
import com.mukuyujuniorschool.portal.sync.NativeSyncClient;
import com.mukuyujuniorschool.portal.sync.NativeSyncFlags;
import com.mukuyujuniorschool.portal.sync.OutboxProcessor;
import com.mukuyujuniorschool.portal.sync.OutboxWriter;
import com.mukuyujuniorschool.portal.sync.RowApplier;
import com.mukuyujuniorschool.portal.sync.SyncEngine;
import com.mukuyujuniorschool.portal.sync.SyncEntityRegistry;
import com.mukuyujuniorschool.portal.sync.SyncManifestStore;
import com.mukuyujuniorschool.portal.sync.SyncStatus;
import com.mukuyujuniorschool.portal.sync.SyncTransport;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Gate 0 reproduction as ONE chain with fake data only, mirroring
 * Ian's path on his Redmi 14C (super_admin): enrol + bootstrap a fake
 * manifest carrying EVERY registry entity (staff-only rows included)
 * to OFFLINE MODE READY, cold offline PIN unlock from persisted
 * storage with a fresh manager instance, enter a mark offline,
 * close/reopen the file-backed database (restart proxy) and find the
 * mark still queued, generate the report PDF offline including that
 * unsynced mark, reconnect and sync exactly once, then surface a
 * conflict without overwriting the local value.
 *
 * <p>The pieces existed fragmented (acceptance seed, scale bootstrap,
 * report seed, conflict seed); the chain did not, which is how a
 * complete download could still fail on the phone. The fake-coverage
 * assertion below is the guard that matters most: if a registry
 * entity is added without a fake row here, this test fails by name
 * instead of silently proving READY on a partial manifest (the
 * guardian_contacts / admission_number_settings PARTIAL_SCOPE bug).
 *
 * <p>Fake credentials only. Passing here (API 23 emulator in CI, or
 * Robolectric locally) is necessary, never sufficient: purely-offline
 * is proven only by the airplane-mode script on the physical phone.
 * The PDF file assertions run on device/emulator only: Robolectric's
 * PdfDocument shadow throws "document is closed" (the pre-existing
 * ReportPdfInstrumentedTest fails the same way under Robolectric),
 * so under Robolectric only the report bundle computation is asserted
 * and the file write is left to the emulator/device run.
 */
@RunWith(AndroidJUnit4.class)
public final class Gate0OfflinePathInstrumentedTest {
    private static final String ACCOUNT = "usr_test_super_admin";
    private static final String FILE_DB = "gate0-test.db";
    private static final char[] PIN = {'1', '2', '3', '4', '5', '6'};

    private Context context;
    private MukuyuNativeDatabase db;
    private FakeServer server;
    private byte[] enrolledDek;

    /**
     * Fake sync server: one bootstrap page with a row for every
     * registry entity, empty pull, push with server-side operation-id
     * deduplication (a replayed operationId answers "duplicate" and
     * is applied only once), optional lost push response and
     * optional conflict.
     */
    static final class FakeServer implements SyncTransport {
        boolean conflictOnPush;
        boolean loseNextPushResponse;
        int pushCalls;
        final List<String> pushedOperationIds = new ArrayList<String>();
        final Set<String> appliedOperationIds = new HashSet<String>();
        final List<JSONObject> rows = new ArrayList<JSONObject>();
        final Map<String, Integer> counts =
                new LinkedHashMap<String, Integer>();

        FakeServer() throws Exception {
            buildRows();
        }

        Set<String> entitiesServed() {
            return new HashSet<String>(counts.keySet());
        }

        int totalRows() {
            return rows.size();
        }

        private void add(String entity, String key, JSONObject data)
                throws Exception {
            JSONObject row = new JSONObject();
            row.put("entity", entity);
            row.put("key", key);
            row.put("version", 1);
            row.put("hash", CanonicalJson.rowHash(
                    SyncEntityRegistry.get(entity).fields, data));
            row.put("data", data);
            rows.add(row);
            Integer soFar = counts.get(entity);
            counts.put(entity, (soFar == null ? 0 : soFar) + 1);
        }

        /** One row per registry entity, staff-only rows included. */
        private void buildRows() throws Exception {
            add("grades", "grd_0", new JSONObject()
                    .put("id", "grd_0").put("name", "Grade 7")
                    .put("level", 7).put("reportTitle", "Grade 7"));
            add("streams", "str_0", new JSONObject()
                    .put("id", "str_0").put("gradeId", "grd_0")
                    .put("name", "East").put("classTeacherLabel", "")
                    .put("sort", 1));
            add("subjects", "sub_0", new JSONObject()
                    .put("id", "sub_0").put("name", "Mathematics")
                    .put("shortName", "MATH").put("sort", 1));
            add("subjects", "sub_1", new JSONObject()
                    .put("id", "sub_1").put("name", "English")
                    .put("shortName", "ENG").put("sort", 2));
            add("exams", "exm_0", new JSONObject()
                    .put("id", "exm_0").put("name", "CAT 1")
                    .put("code", "CAT1").put("sort", 1));
            add("academic_years", "yr_0", new JSONObject()
                    .put("id", "yr_0").put("name", "2026").put("sort", 1));
            add("terms", "trm_0", new JSONObject()
                    .put("id", "trm_0").put("name", "Term 1").put("sort", 1));
            add("term_dates", "yr_0|trm_0", new JSONObject()
                    .put("yearId", "yr_0").put("termId", "trm_0")
                    .put("closingDate", "2026-04-01")
                    .put("openingDate", "2026-01-05"));
            add("grading_bands", "90", new JSONObject()
                    .put("minScore", 90).put("code", "EE1").put("points", 8));
            add("grading_bands", "75", new JSONObject()
                    .put("minScore", 75).put("code", "EE2").put("points", 7));
            add("grading_bands", "58", new JSONObject()
                    .put("minScore", 58).put("code", "ME1").put("points", 6));
            add("grading_bands", "1", new JSONObject()
                    .put("minScore", 1).put("code", "BE2").put("points", 1));
            add("learners", "lrn_0", new JSONObject()
                    .put("id", "lrn_0").put("roll", 1)
                    .put("fullName", "AMINA TEST").put("gender", "F")
                    .put("gradeId", "grd_0").put("streamId", "str_0")
                    .put("status", "active")
                    .put("admissionNumber", "MKS-2026-00001")
                    .put("cohortYear", "2026"));
            add("learners", "lrn_1", new JSONObject()
                    .put("id", "lrn_1").put("roll", 2)
                    .put("fullName", "BARAKA TEST").put("gender", "M")
                    .put("gradeId", "grd_0").put("streamId", "str_0")
                    .put("status", "active")
                    .put("admissionNumber", "MKS-2026-00002")
                    .put("cohortYear", "2026"));
            // Bootstrapped English mark; the Mathematics mark is the
            // one entered offline later in the chain.
            add("marks", "lrn_0|sub_1|exm_0|yr_0|trm_0", new JSONObject()
                    .put("learnerId", "lrn_0").put("subjectId", "sub_1")
                    .put("examId", "exm_0").put("score", 90)
                    .put("yearId", "yr_0").put("termId", "trm_0")
                    .put("gradeId", "grd_0").put("streamId", "str_0")
                    .put("status", "entered"));
            add("marks", "lrn_1|sub_1|exm_0|yr_0|trm_0", new JSONObject()
                    .put("learnerId", "lrn_1").put("subjectId", "sub_1")
                    .put("examId", "exm_0").put("score", 50)
                    .put("yearId", "yr_0").put("termId", "trm_0")
                    .put("gradeId", "grd_0").put("streamId", "str_0")
                    .put("status", "entered"));
            add("daily_attendance", "lrn_0|2026-01-05", new JSONObject()
                    .put("learnerId", "lrn_0")
                    .put("attendanceDate", "2026-01-05")
                    .put("yearId", "yr_0").put("termId", "trm_0")
                    .put("gradeId", "grd_0").put("streamId", "str_0")
                    .put("status", "present"));
            add("term_notes", "lrn_0|yr_0|trm_0", new JSONObject()
                    .put("learnerId", "lrn_0").put("yearId", "yr_0")
                    .put("termId", "trm_0").put("daysPresent", 18)
                    .put("daysExpected", 20).put("comment", "Good"));
            add("subject_remarks", "lrn_0|sub_0|yr_0|trm_0", new JSONObject()
                    .put("learnerId", "lrn_0").put("subjectId", "sub_0")
                    .put("yearId", "yr_0").put("termId", "trm_0")
                    .put("remark", "Keep it up"));
            add("mark_controls", "yr_0|trm_0|exm_0", new JSONObject()
                    .put("yearId", "yr_0").put("termId", "trm_0")
                    .put("examId", "exm_0").put("entryAllowed", true)
                    .put("editAllowed", true)
                    .put("adminsCanEnter", true)
                    .put("subjectTeachersCanEnter", true)
                    .put("classTeachersCanEnter", true)
                    .put("adminsCanViewMarks", true)
                    .put("subjectTeachersCanViewMarks", true)
                    .put("classTeachersCanViewMarks", true));
            add("school_profile", "1", new JSONObject()
                    .put("id", 1).put("name", "Mukuyu Junior School")
                    .put("motto", "Test motto")
                    .put("activeYearId", "yr_0")
                    .put("activeTermId", "trm_0"));
            add("role_access_policy", "1", new JSONObject()
                    .put("id", 1).put("policy", new JSONObject()));
            add("admission_number_settings", "1", new JSONObject()
                    .put("id", 1).put("prefix", "MKS")
                    .put("includeYear", true).put("numberDigits", 4));
            add("staff_directory", "stf_0", new JSONObject()
                    .put("id", "stf_0").put("fullName", "Test Admin")
                    .put("role", "super_admin").put("active", true)
                    .put("isDeputy", false));
            add("assignments", "asg_0", new JSONObject()
                    .put("id", "asg_0").put("userId", ACCOUNT)
                    .put("kind", "subject_teacher").put("gradeId", "grd_0")
                    .put("streamId", "str_0").put("subjectId", "sub_0"));
            // Staff-only on the server: the rows whose absence made a
            // complete download fail PARTIAL_SCOPE on Ian's phone.
            add("guardian_contacts", "gct_0", new JSONObject()
                    .put("id", "gct_0").put("learnerId", "lrn_0")
                    .put("name", "Guardian Test")
                    .put("relationship", "Mother")
                    .put("phone", "0700000000")
                    .put("email", "guardian@example.invalid")
                    .put("preferredChannel", "phone").put("notes", ""));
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
                    .put("eventDate", "2026-01-12")
                    .put("audience", "school"));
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
            add("notification_recipients", "ntf_0|" + ACCOUNT,
                    new JSONObject()
                            .put("notificationId", "ntf_0")
                            .put("userId", ACCOUNT));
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
                    .put("filename", "newsletter.pdf")
                    .put("kind", "newsletter")
                    .put("mimeType", "application/pdf")
                    .put("sizeBytes", 1024).put("visibility", "school")
                    .put("createdAt", "2026-01-05T00:00:00.000Z"));
            // Registry v3/v4 entities: the coverage guard in
            // provisionReady() requires a row for every registry
            // entity, so a v4 manifest must baseline these too.
            // Values mirror the rows above (same learner/year/term/
            // exam/class) so report cohort and CAT selection are
            // unchanged; pathway scores are left unset so the
            // report keeps its estimate path.
            add("pathway_scores", "lrn_0|yr_0|trm_0", new JSONObject()
                    .put("learnerId", "lrn_0").put("yearId", "yr_0")
                    .put("termId", "trm_0"));
            add("term_assessments", "yr_0|trm_0|exm_0", new JSONObject()
                    .put("yearId", "yr_0").put("termId", "trm_0")
                    .put("examId", "exm_0").put("active", true));
            add("learner_year_placements", "lrn_0|yr_0", new JSONObject()
                    .put("learnerId", "lrn_0").put("yearId", "yr_0")
                    .put("gradeId", "grd_0").put("streamId", "str_0"));
            add("learner_year_placements", "lrn_1|yr_0", new JSONObject()
                    .put("learnerId", "lrn_1").put("yearId", "yr_0")
                    .put("gradeId", "grd_0").put("streamId", "str_0"));
        }

        @Override
        public Response execute(String method, String path, String token,
                                String body) throws IOException {
            try {
                if (path.endsWith("/capabilities")) {
                    return json("{\"protocol\":{\"current\":1,"
                            + "\"minSupported\":1},\"registryVersion\":"
                            + SyncEntityRegistry.REGISTRY_VERSION
                            + ",\"minAppVersionCode\":0,"
                            + "\"enrolment\":{\"super_admin\":true,"
                            + "\"teacher\":true,\"parent\":true},"
                            + "\"features\":{\"nativeAuth\":true,"
                            + "\"bootstrap\":true,\"pull\":true,"
                            + "\"push\":true},\"requestId\":\"req_c\","
                            + "\"serverTime\":\"2026-12-21T00:00:00.000Z\"}");
                }
                if (path.endsWith("/auth/login")) {
                    return json("{\"deviceId\":\"dev_gate0\","
                            + "\"deviceToken\":\"fake-device-token\","
                            + "\"tokenExpiresAt\":\"2027-01-21T00:00:00.000Z\","
                            + "\"actor\":{\"id\":\"" + ACCOUNT + "\","
                            + "\"email\":\"admin@example.invalid\","
                            + "\"fullName\":\"Test Admin\","
                            + "\"role\":\"super_admin\",\"learnerId\":null,"
                            + "\"mustChangePassword\":false,"
                            + "\"isDeputy\":false},"
                            + "\"capabilities\":{},"
                            + "\"dataScopeVersion\":\"scope1\","
                            + "\"capabilityVersion\":\"cap1\","
                            + "\"offlineGrant\":{\"grantId\":\"grt_gate0\","
                            + "\"validUntil\":\"2099-01-01T00:00:00.000Z\","
                            + "\"windowDays\":30,\"signature\":\"fakesig\"},"
                            + "\"sync\":{\"epoch\":1,\"highWaterSeq\":10,"
                            + "\"protocolVersion\":1,\"registryVersion\":"
                            + SyncEntityRegistry.REGISTRY_VERSION + "},"
                            + "\"requestId\":\"req_l\","
                            + "\"serverTime\":\"2026-12-21T00:00:00.000Z\"}");
                }
                if (path.endsWith("/sync/bootstrap")) {
                    return json(bootstrapPage());
                }
                if (path.endsWith("/sync/pull")) {
                    JSONObject page = new JSONObject();
                    page.put("epoch", 1);
                    page.put("changes", new JSONArray());
                    page.put("nextSeq", 12);
                    page.put("highWaterSeq", 12);
                    page.put("hasMore", false);
                    page.put("directives", new JSONArray());
                    page.put("dataScopeVersion", "scope1");
                    page.put("capabilityVersion", "cap1");
                    page.put("pageHash", CanonicalJson.sha256Hex(
                            CanonicalJson.canonicalize(new JSONArray())));
                    page.put("requestId", "req_pull");
                    page.put("serverTime", "2026-12-21T00:00:00.000Z");
                    return json(page.toString());
                }
                if (path.endsWith("/sync/push")) {
                    pushCalls++;
                    JSONObject request = new JSONObject(body);
                    JSONArray operations =
                            request.getJSONArray("operations");
                    JSONArray results = new JSONArray();
                    for (int i = 0; i < operations.length(); i++) {
                        JSONObject operation =
                                operations.getJSONObject(i);
                        String operationId =
                                operation.getString("operationId");
                        pushedOperationIds.add(operationId);
                        JSONObject result = new JSONObject();
                        result.put("operationId", operationId);
                        result.put("entity",
                                operation.getString("entity"));
                        result.put("key", operation.getString("key"));
                        if (conflictOnPush) {
                            result.put("status", "conflict");
                            result.put("code", "VERSION_CONFLICT");
                            result.put("message",
                                    "Changed in the school system.");
                            result.put("serverVersion", 3);
                            result.put("serverHash", "server-hash");
                            JSONObject serverData = new JSONObject(
                                    operation.optJSONObject("data") == null
                                            ? "{}"
                                            : operation.getJSONObject("data")
                                                    .toString());
                            if (serverData.has("score")) {
                                serverData.put("score", 55);
                            }
                            result.put("serverData", serverData);
                            result.put("serverChangedBy", "Test Admin");
                        } else if (appliedOperationIds
                                .contains(operationId)) {
                            // Server-side idempotency: a replayed
                            // operationId is a duplicate, never a
                            // second application.
                            result.put("status", "duplicate");
                            result.put("version", 2);
                            result.put("hash", "hash-" + operationId);
                            result.put("seq", 20 + i);
                        } else {
                            appliedOperationIds.add(operationId);
                            result.put("status", "applied");
                            result.put("version", 2);
                            result.put("hash", "hash-" + operationId);
                            result.put("seq", 20 + i);
                        }
                        results.put(result);
                    }
                    if (loseNextPushResponse) {
                        // Applied server-side, response never arrives:
                        // the client must retry the SAME operationId.
                        loseNextPushResponse = false;
                        throw new IOException("simulated lost response");
                    }
                    JSONObject response = new JSONObject();
                    response.put("results", results);
                    response.put("requestId", "req_push");
                    response.put("serverTime", "2026-12-21T00:00:00.000Z");
                    return json(response.toString());
                }
                if (path.endsWith("/sync/checkpoint")) {
                    return json("{\"epoch\":1,\"ackedSeq\":12,"
                            + "\"highWaterSeq\":12,\"requestId\":\"req_k\","
                            + "\"serverTime\":\"2026-12-21T00:00:00.000Z\"}");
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

        private String bootstrapPage() throws Exception {
            JSONArray pageRows = new JSONArray();
            JSONArray hashRows = new JSONArray();
            for (JSONObject row : rows) {
                pageRows.put(row);
                JSONObject entry = new JSONObject();
                entry.put("entity", row.getString("entity"));
                entry.put("key", row.getString("key"));
                entry.put("version", 1);
                entry.put("hash", row.getString("hash"));
                hashRows.put(entry);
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
            page.put("registryVersion",
                    SyncEntityRegistry.REGISTRY_VERSION);
            page.put("rows", pageRows);
            page.put("nextCursor", JSONObject.NULL);
            page.put("complete", true);
            page.put("counts", countsJson);
            page.put("manifestHash", CanonicalJson.sha256Hex(
                    CanonicalJson.canonicalize(manifest)));
            page.put("pageHash", CanonicalJson.sha256Hex(
                    CanonicalJson.canonicalize(hashRows)));
            page.put("requestId", "req_b");
            page.put("serverTime", "2026-12-21T00:00:00.000Z");
            return page.toString();
        }
    }

    @Before
    public void setUp() throws Exception {
        context = InstrumentationRegistry.getInstrumentation()
                .getTargetContext();
        server = new FakeServer();
        enrolledDek = null;
        clearState();
    }

    @After
    public void tearDown() {
        if (db != null) db.close();
        db = null;
        if (context != null) clearState();
    }

    private void clearState() {
        context.deleteDatabase(FILE_DB);
        new SyncManifestStore(context).clear(ACCOUNT);
        context.getSharedPreferences("mukuyu_provisioning_state",
                Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("mukuyu_offline_auth_v1",
                Context.MODE_PRIVATE).edit().clear().commit();
    }

    private MukuyuNativeDatabase fileDb() {
        return Room.databaseBuilder(context, MukuyuNativeDatabase.class,
                FILE_DB).allowMainThreadQueries().build();
    }

    private OfflineAuthManager authManager() {
        // Persisted storage (the production class), identity outer
        // wrap: Keystore wrapping is exercised by the crypto tests;
        // here the point is cold unlock from durable state.
        return new OfflineAuthManager(
                new SharedPreferencesOfflineAuthStorage(context),
                new OuterWrap() {
                    @Override public byte[] wrap(byte[] plaintext) {
                        return plaintext.clone();
                    }
                    @Override public byte[] unwrap(byte[] wrapped) {
                        return wrapped.clone();
                    }
                },
                new AndroidAuthClock());
    }

    private FirstSyncCoordinator coordinator() {
        return new FirstSyncCoordinator(context, db,
                new NativeSyncFlags(true, true,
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
                        OfflineAuthManager auth = authManager();
                        return auth.isEnrolled()
                                && accountId.equals(
                                        auth.enrolledAccountIdOrNull());
                    }
                    @Override public void enrol(String accountId,
                                                String role,
                                                String grantValidUntil)
                            throws Exception {
                        enrolledDek = authManager().enrolAndReturnDek(
                                PIN.clone(), accountId,
                                RoleCategory.fromRoleName(role),
                                System.currentTimeMillis(), 100_000);
                    }
                }, authManager());
    }

    private FirstSyncCoordinator.Result provisionReady() {
        // Coverage guard first: the fake must serve every registry
        // entity, staff-only included, or READY proves nothing.
        assertEquals("fake bootstrap must cover every registry entity; "
                        + "add a fake row for the missing type(s)",
                SyncEntityRegistry.all().keySet(),
                server.entitiesServed());
        for (String staffOnly : new String[]{"guardian_contacts",
                "staff_directory", "admission_number_settings",
                "role_access_policy"}) {
            assertTrue(staffOnly + " must be in the fake manifest",
                    server.entitiesServed().contains(staffOnly));
        }
        FirstSyncCoordinator.Result result = coordinator().provision(
                "admin@example.invalid", "fake-password",
                "install-gate0", "Gate 0 test");
        assertTrue("expected READY, got " + result.failureCode + ": "
                + result.failureMessage
                + (result.report == null ? ""
                        : " state=" + result.report.state
                                + " failedChecks="
                                + result.report.failedChecks
                                + " mismatches="
                                + result.report.scopeMismatches),
                result.ready);
        assertNotNull(result.report);
        assertEquals("OFFLINE MODE READY", result.report.banner());
        assertEquals(server.totalRows(), result.report.expectedRows);
        assertTrue(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
        // Every entity actually landed locally, not just counted.
        RowApplier applier = new RowApplier(db, ACCOUNT, "");
        for (Map.Entry<String, Integer> entry
                : server.counts.entrySet()) {
            assertTrue(entry.getKey() + " local "
                            + applier.localCount(entry.getKey())
                            + " of " + entry.getValue(),
                    applier.localCount(entry.getKey())
                            >= entry.getValue());
        }
        assertNotNull("PIN enrolment must hand back the DEK",
                enrolledDek);
        return result;
    }

    private MarksRepository.Selection mathsSelection() {
        MarksRepository.Selection selection =
                new MarksRepository.Selection();
        selection.gradeId = "grd_0";
        selection.streamId = "str_0";
        selection.subjectId = "sub_0";
        selection.examId = "exm_0";
        selection.yearId = "yr_0";
        selection.termId = "trm_0";
        return selection;
    }

    private void enterMathsMark(String learnerId, String score) {
        new MarksRepository(db, ACCOUNT, "").saveSheet(
                mathsSelection(),
                Collections.singletonList(
                        new MarksRepository.Entry(learnerId, score)),
                System.currentTimeMillis());
    }

    private SyncEngine engine() {
        return new SyncEngine(db, ACCOUNT, "",
                new NativeSyncFlags(true, true,
                        NativeSyncFlags.DEFAULT_BASE_URL),
                new NativeSyncClient(server),
                new SyncManifestStore(context));
    }

    private static boolean isRobolectric() {
        String fingerprint = Build.FINGERPRINT;
        return fingerprint != null
                && fingerprint.toLowerCase(java.util.Locale.US)
                        .contains("robolectric");
    }

    @Test
    public void gate0EnrolReadyColdPinOfflineMarkRestartReportSyncConflict()
            throws Exception {
        db = fileDb();
        provisionReady();

        // Cold start proxy: close the database, fresh auth manager
        // over the persisted PIN record. Wrong PIN fails, correct
        // PIN unlocks with the enrolment DEK, and no plaintext PIN
        // is in the persisted record.
        db.close();
        OfflineAuthManager cold = authManager();
        assertTrue(cold.isEnrolled());
        assertEquals(ACCOUNT, cold.enrolledAccountIdOrNull());
        assertEquals(OfflineAuthManager.UnlockStatus.WRONG_PIN,
                cold.unlock(new char[]{'9', '9', '9', '9', '9', '9'})
                        .status);
        OfflineAuthManager.UnlockResult unlocked =
                authManager().unlock(PIN.clone());
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS,
                unlocked.status);
        assertArrayEquals(enrolledDek, unlocked.dek());
        Map<String, ?> persisted = context.getSharedPreferences(
                "mukuyu_offline_auth_v1", Context.MODE_PRIVATE).getAll();
        for (Object value : persisted.values()) {
            assertFalse("plaintext PIN must never persist",
                    String.valueOf(value).contains("123456"));
        }

        // Offline mark entry against the bootstrapped replica.
        db = fileDb();
        enterMathsMark("lrn_0", "74");
        assertEquals(1, db.syncDao().outboxCountByState(
                ACCOUNT, OutboxWriter.STATE_PENDING));

        // Restart proxy: close/reopen the same file; the mark and
        // its queued operation survive, still unsynced.
        db.close();
        db = fileDb();
        MarkEntity mark = db.marksDao().mark(
                ACCOUNT, "lrn_0", "sub_0", "exm_0", "yr_0", "trm_0");
        assertNotNull(mark);
        assertEquals(74.0, mark.score, 0.001);
        assertEquals("pending", mark.syncState);
        assertEquals(1, db.syncDao().outboxCountByState(
                ACCOUNT, OutboxWriter.STATE_PENDING));
        SyncStatus pending = SyncStatus.read(db, ACCOUNT, true, true);
        assertEquals(SyncStatus.Phase.PENDING, pending.phase);
        assertEquals(1, pending.outstanding());

        // Report offline from the reopened database, including the
        // unsynced Mathematics mark: (74 + 90) / 2 = 82.
        ReportRepository reports = new ReportRepository(
                db, ACCOUNT, new ReportFlags(true));
        ReportRepository.Options options =
                new ReportRepository.Options();
        options.streamCohortComplete = true;
        options.gradeCohortComplete = true;
        options.expectedStreamRosterCount = 2;
        options.generatedAtLabel = "Generated 21 Dec 2026";
        ReportRepository.Bundle bundle = reports.individual(
                new ReportPeriod("yr_0", "trm_0",
                        Collections.singletonList("exm_0")),
                "lrn_0", options);
        assertEquals(82.0, bundle.toRender.get(0).avgMean, 0.001);
        assertEquals(Integer.valueOf(1),
                bundle.toRender.get(0).streamPosition);
        assertTrue("report must flag the unsynced mark",
                bundle.hasPendingChanges);
        if (!isRobolectric()) {
            File file = ReportFileActions.reportFile(
                    context, "gate0-amina-test-report.pdf");
            int pages = ReportPdfWriter.write(bundle, file, null);
            assertEquals(1, pages);
            assertTrue(file.exists());
            assertTrue("PDF must be non-trivial, was " + file.length(),
                    file.length() > 200);
            FileInputStream in = new FileInputStream(file);
            try {
                byte[] header = new byte[4];
                assertEquals(4, in.read(header));
                assertEquals("%PDF", new String(header, "UTF-8"));
            } finally {
                in.close();
            }
        }

        // Reconnect: applied exactly once; a second sync sends
        // nothing again.
        SyncEngine.SyncOutcome outcome =
                engine().syncNow("fake-device-token");
        assertNull(outcome.errorMessage, outcome.errorCode);
        assertNotNull(outcome.push);
        assertEquals(1, outcome.push.applied);
        assertEquals(0, outcome.push.duplicates);
        assertEquals(1, server.appliedOperationIds.size());
        assertEquals(0, db.syncDao().outboxCountByState(
                ACCOUNT, OutboxWriter.STATE_PENDING));
        assertEquals("clean", db.marksDao().mark(
                ACCOUNT, "lrn_0", "sub_0", "exm_0", "yr_0", "trm_0")
                .syncState);
        assertTrue(SyncStatus.read(db, ACCOUNT, true, true)
                .isFullySynced());
        int pushCalls = server.pushCalls;
        engine().syncNow("fake-device-token");
        assertEquals(pushCalls, server.pushCalls);
        assertEquals(1, server.pushedOperationIds.size());

        // Conflict surfaces and the local value is retained.
        enterMathsMark("lrn_1", "61");
        server.conflictOnPush = true;
        SyncEngine.SyncOutcome conflicted =
                engine().syncNow("fake-device-token");
        assertNotNull(conflicted.push);
        assertEquals(1, conflicted.push.conflicts);
        MarkEntity local = db.marksDao().mark(
                ACCOUNT, "lrn_1", "sub_0", "exm_0", "yr_0", "trm_0");
        assertEquals(61.0, local.score, 0.001);
        assertEquals("conflicted", local.syncState);
        List<ConflictEntity> open =
                db.syncDao().openConflictsPage(ACCOUNT, 10, 0);
        assertEquals(1, open.size());
        assertTrue(open.get(0).serverJson.contains("55"));
        assertEquals(SyncStatus.Phase.CONFLICTS,
                SyncStatus.read(db, ACCOUNT, true, true).phase);
    }

    /**
     * Lost push response: the server applied the operation but the
     * acknowledgement never arrived. The retry must replay the same
     * operationId, be answered "duplicate", and apply server-side
     * exactly once — never mint a second operation for the same edit.
     */
    @Test
    public void lostPushResponseRetriesSameOperationAndAppliesOnce() {
        db = fileDb();
        provisionReady();
        enterMathsMark("lrn_0", "74");
        List<OutboxOperationEntity> due = db.syncDao().dueOutbox(
                ACCOUNT, "2999-01-01T00:00:00.000Z", 10);
        assertEquals(1, due.size());
        String operationId = due.get(0).operationId;

        server.loseNextPushResponse = true;
        OutboxProcessor processor = new OutboxProcessor(
                db, ACCOUNT, new NativeSyncClient(server));
        OutboxProcessor.PushOutcome first = processor.pushDue(
                "fake-device-token", 1, "scope1",
                System.currentTimeMillis());
        assertEquals(1, first.transientFailures);
        assertEquals(0, first.applied);
        assertEquals("server applied it before the response was lost",
                1, server.appliedOperationIds.size());
        assertEquals(1, db.syncDao().outboxCountByState(
                ACCOUNT, OutboxWriter.STATE_FAILED));

        assertEquals(1, new ConflictResolver(db, ACCOUNT, "")
                .prepareSendNow());
        OutboxProcessor.PushOutcome second = processor.pushDue(
                "fake-device-token", 1, "scope1",
                System.currentTimeMillis());
        assertEquals(0, second.applied);
        assertEquals(1, second.duplicates);
        assertEquals(Arrays.asList(operationId, operationId),
                server.pushedOperationIds);
        assertEquals("applied server-side exactly once",
                1, server.appliedOperationIds.size());
        assertEquals(0, db.syncDao().outboxCountByState(
                ACCOUNT, OutboxWriter.STATE_PENDING));
        assertEquals(0, db.syncDao().outboxCountByState(
                ACCOUNT, OutboxWriter.STATE_FAILED));
        assertEquals("clean", db.marksDao().mark(
                ACCOUNT, "lrn_0", "sub_0", "exm_0", "yr_0", "trm_0")
                .syncState);
    }

    /**
     * Waiting + failed together (Ian, 2026-12-21): one change pending
     * behind a future backoff and one failed must BOTH send on
     * "Retry sending now", each exactly once. Existing tests covered
     * waiting alone and failed alone, never the pair in one send.
     */
    @Test
    public void waitingAndFailedChangesBothSendOnRetryNow() {
        db = fileDb();
        provisionReady();
        new MarksRepository(db, ACCOUNT, "").saveSheet(
                mathsSelection(),
                Arrays.asList(new MarksRepository.Entry("lrn_0", "74"),
                        new MarksRepository.Entry("lrn_1", "66")),
                System.currentTimeMillis());
        List<OutboxOperationEntity> due = db.syncDao().dueOutbox(
                ACCOUNT, "2999-01-01T00:00:00.000Z", 10);
        assertEquals(2, due.size());
        String waitingId = due.get(0).operationId;
        String failedId = due.get(1).operationId;
        db.syncDao().updateOutboxState(ACCOUNT, waitingId,
                OutboxWriter.STATE_PENDING, 1,
                "2999-01-01T00:00:00.000Z", null, "NETWORK", "offline",
                "2026-12-21T00:00:00.000Z");
        db.syncDao().updateOutboxState(ACCOUNT, failedId,
                OutboxWriter.STATE_FAILED, 2,
                "2999-01-01T00:00:00.000Z", null, "NETWORK", "offline",
                "2026-12-21T00:00:00.000Z");
        ConflictResolver resolver = new ConflictResolver(db, ACCOUNT, "");
        assertEquals(1, resolver.counts().pending);
        assertEquals(1, resolver.counts().failed);

        assertEquals(2, resolver.prepareSendNow());
        assertEquals(0, resolver.counts().failed);
        assertEquals(2, resolver.counts().pending);
        OutboxProcessor.PushOutcome outcome = new OutboxProcessor(
                db, ACCOUNT, new NativeSyncClient(server)).pushDue(
                "fake-device-token", 1, "scope1",
                System.currentTimeMillis());
        assertEquals(2, outcome.applied);
        assertEquals(0, outcome.duplicates);
        assertEquals(2, server.appliedOperationIds.size());
        assertTrue(server.appliedOperationIds.contains(waitingId));
        assertTrue(server.appliedOperationIds.contains(failedId));
        assertEquals(0, resolver.counts().pending);
        assertEquals("clean", db.marksDao().mark(
                ACCOUNT, "lrn_0", "sub_0", "exm_0", "yr_0", "trm_0")
                .syncState);
        assertEquals("clean", db.marksDao().mark(
                ACCOUNT, "lrn_1", "sub_0", "exm_0", "yr_0", "trm_0")
                .syncState);
    }
}
