package com.mukuyujuniorschool.portal.acceptance;

import android.content.Context;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import com.mukuyujuniorschool.portal.attendance.AttendanceRepository;
import com.mukuyujuniorschool.portal.marks.MarksRepository;
import com.mukuyujuniorschool.portal.offlineauth.AndroidAuthClock;
import com.mukuyujuniorschool.portal.offlineauth.InMemoryOfflineAuthStorage;
import com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager;
import com.mukuyujuniorschool.portal.offlineauth.OuterWrap;
import com.mukuyujuniorschool.portal.offlineauth.RoleCategory;
import com.mukuyujuniorschool.portal.provisioning.FirstSyncCoordinator;
import com.mukuyujuniorschool.portal.provisioning.ProvisioningFlags;
import com.mukuyujuniorschool.portal.provisioning.ReadinessVerifier;
import com.mukuyujuniorschool.portal.structured.AcademicYearEntity;
import com.mukuyujuniorschool.portal.structured.AccountProfileEntity;
import com.mukuyujuniorschool.portal.structured.AssignmentEntity;
import com.mukuyujuniorschool.portal.structured.DeviceEnrolmentEntity;
import com.mukuyujuniorschool.portal.structured.ExamEntity;
import com.mukuyujuniorschool.portal.structured.GradeEntity;
import com.mukuyujuniorschool.portal.structured.LearnerEntity;
import com.mukuyujuniorschool.portal.structured.MarkControlEntity;
import com.mukuyujuniorschool.portal.structured.MarkEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.OfflineAuthEntity;
import com.mukuyujuniorschool.portal.structured.StreamEntity;
import com.mukuyujuniorschool.portal.structured.SubjectEntity;
import com.mukuyujuniorschool.portal.structured.SyncMeta;
import com.mukuyujuniorschool.portal.structured.SyncStateEntity;
import com.mukuyujuniorschool.portal.structured.TermEntity;
import com.mukuyujuniorschool.portal.sync.CanonicalJson;
import com.mukuyujuniorschool.portal.sync.NativeSyncClient;
import com.mukuyujuniorschool.portal.sync.NativeSyncFlags;
import com.mukuyujuniorschool.portal.sync.SyncEngine;
import com.mukuyujuniorschool.portal.sync.SyncEntityRegistry;
import com.mukuyujuniorschool.portal.sync.SyncManifestStore;
import com.mukuyujuniorschool.portal.sync.SyncStatus;
import com.mukuyujuniorschool.portal.sync.SyncTransport;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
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
import static org.junit.Assert.assertTrue;

/**
 * API 23 acceptance preparation (docs/airplane-mode-acceptance.md):
 * enrol + bootstrap against a fake transport, offline PIN unlock,
 * offline marks + attendance writes, database close/reopen as the
 * restart proxy, then reconnect sync against the fake transport
 * (applied exactly once; conflict surfaces without overwriting).
 *
 * <p>Fake data and fake credentials only. This test passing in CI is
 * necessary but NOT sufficient for a purely-offline claim: the Redmi
 * 14C airplane-mode script with designated test accounts must also
 * pass with recorded evidence.
 */
@RunWith(AndroidJUnit4.class)
public final class OfflineAcceptanceInstrumentedTest {
    private static final String ACCOUNT = "usr_test_teacher";
    private static final String FILE_DB = "acceptance-test.db";
    private Context context;
    private MukuyuNativeDatabase db;
    private FakeServer server;

    /** Contract-fixture fake server; records pushed operation ids. */
    static final class FakeServer implements SyncTransport {
        boolean conflictOnPush;
        boolean enrolmentTestAccountsOnly;
        /** When set, /auth/login fails with this error code. */
        String loginErrorCode;
        int pushCalls;
        final List<String> pushedOperationIds = new ArrayList<String>();

        @Override
        public Response execute(String method, String path, String token, String body)
                throws IOException {
            try {
                if (path.endsWith("/capabilities")) {
                    return json("{\"protocol\":{\"current\":1,\"minSupported\":1},"
                            + "\"registryVersion\":" + SyncEntityRegistry.REGISTRY_VERSION + ",\"minAppVersionCode\":0,"
                            + "\"enrolment\":{\"teacher\":true,\"parent\":true},"
                            + "\"enrolmentTestAccountsOnly\":"
                            + enrolmentTestAccountsOnly + ","
                            + "\"features\":{\"nativeAuth\":true,\"bootstrap\":true,"
                            + "\"pull\":true,\"push\":true},\"requestId\":\"req_c\","
                            + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}");
                }
                if (path.endsWith("/auth/login")) {
                    if (loginErrorCode != null) {
                        return new Response(
                                "RATE_LIMITED".equals(loginErrorCode) ? 429 : 403,
                                "{\"error\":{\"code\":\"" + loginErrorCode
                                        + "\",\"message\":\"Refused.\","
                                        + "\"retryable\":false},"
                                        + "\"requestId\":\"req_e\","
                                        + "\"serverTime\":"
                                        + "\"2026-12-19T00:00:00.000Z\"}",
                                new HashMap<String, String>());
                    }
                    return json("{\"deviceId\":\"dev_test\","
                            + "\"deviceToken\":\"fake-device-token\","
                            + "\"tokenExpiresAt\":\"2027-01-18T00:00:00.000Z\","
                            + "\"actor\":{\"id\":\"" + ACCOUNT + "\","
                            + "\"email\":\"teacher@example.invalid\","
                            + "\"fullName\":\"Test Teacher\",\"role\":\"teacher\","
                            + "\"learnerId\":null,\"mustChangePassword\":false,"
                            + "\"isDeputy\":false},"
                            + "\"capabilities\":{\"roleAccess\":null,\"privileges\":{},"
                            + "\"isDeputy\":false,\"delegatedResponsibilities\":[],"
                            + "\"assignments\":[],\"linkedLearnerIds\":[]},"
                            + "\"dataScopeVersion\":\"scope1\","
                            + "\"capabilityVersion\":\"cap1\","
                            + "\"offlineGrant\":{\"grantId\":\"grt_test\","
                            + "\"validUntil\":\"2099-01-01T00:00:00.000Z\","
                            + "\"windowDays\":30,\"signature\":\"fakesig\"},"
                            + "\"sync\":{\"epoch\":1,\"highWaterSeq\":10,"
                            + "\"protocolVersion\":1,\"registryVersion\":" + SyncEntityRegistry.REGISTRY_VERSION + "},"
                            + "\"requestId\":\"req_l\","
                            + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}");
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
                    page.put("serverTime", "2026-12-18T00:00:00.000Z");
                    return json(page.toString());
                }
                if (path.endsWith("/sync/push")) {
                    pushCalls++;
                    JSONObject request = new JSONObject(body);
                    JSONArray operations = request.getJSONArray("operations");
                    JSONArray results = new JSONArray();
                    for (int i = 0; i < operations.length(); i++) {
                        JSONObject operation = operations.getJSONObject(i);
                        String operationId = operation.getString("operationId");
                        pushedOperationIds.add(operationId);
                        JSONObject result = new JSONObject();
                        result.put("operationId", operationId);
                        result.put("entity", operation.getString("entity"));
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
                        } else {
                            result.put("status", "applied");
                            result.put("version", 2);
                            result.put("hash", "hash-" + operationId);
                            result.put("seq", 20 + i);
                        }
                        results.put(result);
                    }
                    JSONObject response = new JSONObject();
                    response.put("results", results);
                    response.put("requestId", "req_push");
                    response.put("serverTime", "2026-12-18T00:00:00.000Z");
                    return json(response.toString());
                }
                if (path.endsWith("/sync/checkpoint")) {
                    return json("{\"epoch\":1,\"ackedSeq\":12,\"highWaterSeq\":12,"
                            + "\"requestId\":\"req_k\","
                            + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}");
                }
                return new Response(404, "{}", new HashMap<String, String>());
            } catch (Exception e) {
                throw new IOException(e);
            }
        }

        private Response json(String body) {
            return new Response(200, body, new HashMap<String, String>());
        }

        private JSONObject row(String entity, String key, JSONObject data)
                throws Exception {
            JSONObject row = new JSONObject();
            row.put("entity", entity);
            row.put("key", key);
            row.put("version", 1);
            row.put("hash", CanonicalJson.rowHash(
                    SyncEntityRegistry.get(entity).fields, data));
            row.put("data", data);
            return row;
        }

        private String bootstrapPage() throws Exception {
            JSONArray rows = new JSONArray();
            rows.put(row("grades", "g1", new JSONObject(
                    "{\"id\":\"g1\",\"name\":\"Grade 7\",\"level\":7,"
                            + "\"reportTitle\":\"Grade 7\"}")));
            rows.put(row("academic_years", "y1", new JSONObject(
                    "{\"id\":\"y1\",\"name\":\"2026\",\"sort\":1}")));
            rows.put(row("terms", "t1", new JSONObject(
                    "{\"id\":\"t1\",\"name\":\"Term 1\",\"sort\":1}")));
            rows.put(row("subjects", "s1", new JSONObject(
                    "{\"id\":\"s1\",\"name\":\"Mathematics\","
                            + "\"shortName\":\"MATH\",\"sort\":1}")));
            JSONObject counts = new JSONObject();
            counts.put("grades", 1);
            counts.put("academic_years", 1);
            counts.put("terms", 1);
            counts.put("subjects", 1);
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
                entry.put("version", 1);
                entry.put("hash", r.getString("hash"));
                pageRows.put(entry);
            }
            JSONObject page = new JSONObject();
            page.put("epoch", 1);
            page.put("snapshotSeq", 10);
            page.put("dataScopeVersion", "scope1");
            page.put("registryVersion", SyncEntityRegistry.REGISTRY_VERSION);
            page.put("rows", rows);
            page.put("nextCursor", JSONObject.NULL);
            page.put("complete", true);
            page.put("counts", counts);
            page.put("manifestHash",
                    CanonicalJson.sha256Hex(CanonicalJson.canonicalize(manifest)));
            page.put("pageHash",
                    CanonicalJson.sha256Hex(CanonicalJson.canonicalize(pageRows)));
            page.put("requestId", "req_b");
            page.put("serverTime", "2026-12-18T00:00:00.000Z");
            return page.toString();
        }
    }

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        server = new FakeServer();
        context.deleteDatabase(FILE_DB);
        new SyncManifestStore(context).clear(ACCOUNT);
        context.getSharedPreferences("mukuyu_provisioning_state",
                Context.MODE_PRIVATE).edit().clear().commit();
    }

    @After
    public void tearDown() {
        if (db != null) db.close();
        db = null;
        if (context != null) {
            context.deleteDatabase(FILE_DB);
            new SyncManifestStore(context).clear(ACCOUNT);
            // Do not leak READY provisioning state into the next test
            // class; setUp clears it too, but tearDown is the guarantee
            // that holds even if the next class does not.
            context.getSharedPreferences("mukuyu_provisioning_state",
                    Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    private MukuyuNativeDatabase inMemoryDb() {
        return Room.inMemoryDatabaseBuilder(context, MukuyuNativeDatabase.class)
                .allowMainThreadQueries().build();
    }

    private MukuyuNativeDatabase fileDb() {
        return Room.databaseBuilder(context, MukuyuNativeDatabase.class, FILE_DB)
                .allowMainThreadQueries().build();
    }

    private OfflineAuthManager acceptanceAuthManager() {
        return new OfflineAuthManager(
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
    }

    @Test
    public void enrolBootstrapReadyAgainstFakeTransport() {
        db = inMemoryDb();
        final OfflineAuthManager authManager = acceptanceAuthManager();
        FirstSyncCoordinator coordinator = new FirstSyncCoordinator(context, db,
                new NativeSyncFlags(true, true, NativeSyncFlags.DEFAULT_BASE_URL),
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
                        return authManager.isEnrolled()
                                && accountId.equals(
                                        authManager.enrolledAccountIdOrNull());
                    }
                    @Override public void enrol(String accountId, String role,
                                                String grantValidUntil)
                            throws Exception {
                        // Real production-format verifier: a Room
                        // marker alone must never satisfy READY.
                        authManager.enrol(
                                new char[]{'1', '2', '3', '4', '5', '6'},
                                accountId, RoleCategory.fromRoleName(role),
                                System.currentTimeMillis(), 100_000);
                    }
                }, authManager);
        FirstSyncCoordinator.Result result = coordinator.provision(
                "teacher@example.invalid", "fake-password",
                "install-acceptance", "Acceptance test");
        assertTrue("expected READY, got " + result.failureCode + ": "
                + result.failureMessage
                + (result.report == null ? ""
                        : " state=" + result.report.state
                                + " failedChecks=" + result.report.failedChecks),
                result.ready);
        assertNotNull("READY result must carry a readiness report",
                result.report);
        assertEquals("OFFLINE MODE READY", result.report.banner());
        DeviceEnrolmentEntity enrolment = db.syncDao().deviceEnrolment(ACCOUNT);
        assertNotNull(enrolment);
        assertFalse("fake-device-token".equals(enrolment.tokenCipher));
        assertTrue(db.syncDao().syncState(ACCOUNT).bootstrapComplete);
    }

    /**
     * Test-accounts-only gate (live 2026-12-19): a real account is
     * refused with ENROLMENT_TEST_ACCOUNTS_ONLY, the message names the
     * admin action, and nothing is enrolled or marked READY.
     */
    @Test
    public void testAccountsOnlyRefusalIsHonestAndNotReady() throws Exception {
        db = inMemoryDb();
        server.enrolmentTestAccountsOnly = true;
        server.loginErrorCode = "ENROLMENT_TEST_ACCOUNTS_ONLY";
        NativeSyncClient.Capabilities capabilities =
                new NativeSyncClient(server).capabilities();
        assertTrue(capabilities.enrolmentTestAccountsOnly);
        FirstSyncCoordinator.Result result = coordinator().provision(
                "teacher@example.invalid", "fake-password",
                "install-acceptance", "Acceptance test");
        assertFalse(result.ready);
        assertEquals("ENROLMENT_TEST_ACCOUNTS_ONLY", result.failureCode);
        assertTrue(result.failureMessage.contains("test accounts only"));
        assertTrue(result.failureMessage.contains("untick 'Test accounts only'"));
        assertTrue(result.failureMessage.contains("not a wrong password"));
        assertEquals(null, db.syncDao().deviceEnrolment(ACCOUNT));
    }

    @Test
    public void invalidCredentialsRefusalHintsPortalPassword() {
        db = inMemoryDb();
        server.loginErrorCode = "INVALID_CREDENTIALS";
        FirstSyncCoordinator.Result result = coordinator().provision(
                "teacher@example.invalid", "fake-password",
                "install-acceptance", "Acceptance test");
        assertFalse(result.ready);
        assertEquals("INVALID_CREDENTIALS", result.failureCode);
        assertTrue(result.failureMessage
                .contains("same email and password as the portal"));
        assertEquals(null, db.syncDao().deviceEnrolment(ACCOUNT));
    }

    private FirstSyncCoordinator coordinator() {
        return new FirstSyncCoordinator(context, db,
                new NativeSyncFlags(true, true, NativeSyncFlags.DEFAULT_BASE_URL),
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
                                                String grantValidUntil) { }
                });
    }

    @Test
    public void offlineUnlockWriteRestartAndSyncExactlyOnce() throws Exception {
        db = fileDb();
        seed(db);

        // Offline unlock: wrong PIN fails, correct PIN succeeds. Fake
        // test PIN only; a real PIN is chosen by the user on device.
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
        OfflineAuthManager.UnlockResult unlocked = auth.unlock(pin);
        assertEquals(OfflineAuthManager.UnlockStatus.SUCCESS, unlocked.status);
        assertNotNull(unlocked.dek());

        // Offline writes: one mark + one register, queued atomically.
        MarksRepository marks = new MarksRepository(db, ACCOUNT, "school1");
        marks.saveSheet(selection(), Arrays.asList(
                new MarksRepository.Entry("l1", "74"),
                new MarksRepository.Entry("l2", "")),
                System.currentTimeMillis());
        String today = AttendanceRepository.todayNairobi();
        Map<String, String> register = new LinkedHashMap<String, String>();
        register.put("l1", "present");
        register.put("l2", "absent");
        new AttendanceRepository(db, ACCOUNT, "school1")
                .saveRegister("g1", "st1", today, register, today, "y1", "t1");
        assertEquals(3, db.syncDao().outboxCountByState(ACCOUNT, "pending"));

        // Restart proxy: close and reopen the same database file.
        db.close();
        db = fileDb();
        MarkEntity mark = db.marksDao().mark(ACCOUNT, "l1", "s1", "e1", "y1", "t1");
        assertNotNull(mark);
        assertEquals(74.0, mark.score, 0.001);
        assertEquals("pending", mark.syncState);
        List<AttendanceRepository.RegisterRow> rows =
                new AttendanceRepository(db, ACCOUNT, "school1")
                        .register("g1", "st1", today);
        assertEquals("present", rows.get(0).status);
        SyncStatus pending = SyncStatus.read(db, ACCOUNT, true, true);
        assertEquals(SyncStatus.Phase.PENDING, pending.phase);
        assertEquals(3, pending.outstanding());

        // Reconnect: fake server applies each operation once.
        SyncEngine engine = new SyncEngine(db, ACCOUNT, "school1",
                new NativeSyncFlags(true, true, NativeSyncFlags.DEFAULT_BASE_URL),
                new NativeSyncClient(server), new SyncManifestStore(context));
        SyncEngine.SyncOutcome outcome = engine.syncNow("fake-device-token");
        assertEquals(null, outcome.errorCode);
        assertNotNull(outcome.push);
        assertEquals(3, outcome.push.applied);
        assertEquals(0, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        assertEquals("clean",
                db.marksDao().mark(ACCOUNT, "l1", "s1", "e1", "y1", "t1").syncState);
        assertTrue(SyncStatus.read(db, ACCOUNT, true, true).isFullySynced());

        // Second sync sends nothing again (no duplicate replay).
        int pushCalls = server.pushCalls;
        engine.syncNow("fake-device-token");
        assertEquals(pushCalls, server.pushCalls);
        assertEquals(3, server.pushedOperationIds.size());
    }

    @Test
    public void conflictSurfacesAndLocalValueIsRetained() {
        db = inMemoryDb();
        seed(db);
        new MarksRepository(db, ACCOUNT, "school1").saveSheet(selection(),
                Collections.singletonList(new MarksRepository.Entry("l1", "74")),
                System.currentTimeMillis());
        server.conflictOnPush = true;
        SyncEngine engine = new SyncEngine(db, ACCOUNT, "school1",
                new NativeSyncFlags(true, true, NativeSyncFlags.DEFAULT_BASE_URL),
                new NativeSyncClient(server), new SyncManifestStore(context));
        SyncEngine.SyncOutcome outcome = engine.syncNow("fake-device-token");
        assertNotNull(outcome.push);
        assertEquals(1, outcome.push.conflicts);
        MarkEntity mark = db.marksDao().mark(ACCOUNT, "l1", "s1", "e1", "y1", "t1");
        assertEquals(74.0, mark.score, 0.001);
        assertEquals("conflicted", mark.syncState);
        assertEquals(1, db.syncDao().openConflictsPage(ACCOUNT, 10, 0).size());
        assertEquals(SyncStatus.Phase.CONFLICTS,
                SyncStatus.read(db, ACCOUNT, true, true).phase);
    }

    private MarksRepository.Selection selection() {
        MarksRepository.Selection selection = new MarksRepository.Selection();
        selection.gradeId = "g1";
        selection.streamId = "st1";
        selection.subjectId = "s1";
        selection.examId = "e1";
        selection.yearId = "y1";
        selection.termId = "t1";
        return selection;
    }

    private void meta(SyncMeta row) {
        row.schoolId = "school1";
        row.accountId = ACCOUNT;
        row.syncState = "clean";
    }

    /** Scoped replica as bootstrap would have delivered it. */
    private void seed(MukuyuNativeDatabase database) {
        GradeEntity grade = new GradeEntity();
        grade.id = "g1"; grade.name = "Grade 7"; meta(grade);
        database.structureDao().upsertGrades(Collections.singletonList(grade));
        StreamEntity stream = new StreamEntity();
        stream.id = "st1"; stream.gradeId = "g1"; stream.name = "East";
        meta(stream);
        database.structureDao().upsertStreams(Collections.singletonList(stream));
        SubjectEntity subject = new SubjectEntity();
        subject.id = "s1"; subject.name = "Mathematics"; meta(subject);
        database.structureDao().upsertSubjects(Collections.singletonList(subject));
        ExamEntity exam = new ExamEntity();
        exam.id = "e1"; exam.name = "Midterm"; meta(exam);
        database.structureDao().upsertExams(Collections.singletonList(exam));
        AcademicYearEntity year = new AcademicYearEntity();
        year.id = "y1"; year.name = "2026"; year.isCurrent = true; meta(year);
        database.structureDao().upsertYears(Collections.singletonList(year));
        TermEntity term = new TermEntity();
        term.id = "t1"; term.name = "Term 1"; meta(term);
        database.structureDao().upsertTerms(Collections.singletonList(term));
        for (String[] learner : new String[][]{
                {"l1", "Amina Test"}, {"l2", "Baraka Test"}}) {
            LearnerEntity row = new LearnerEntity();
            row.id = learner[0];
            row.fullName = learner[1];
            row.gradeId = "g1";
            row.streamId = "st1";
            row.status = "active";
            meta(row);
            database.learnerDao().upsertLearner(row);
        }
        AccountProfileEntity profile = new AccountProfileEntity();
        profile.id = ACCOUNT;
        profile.fullName = "Test Teacher";
        profile.role = "teacher";
        meta(profile);
        database.accountDao().upsertAccountProfile(profile);
        AssignmentEntity assignment = new AssignmentEntity();
        assignment.id = "a1";
        assignment.staffId = ACCOUNT;
        assignment.gradeId = "g1";
        assignment.streamId = "st1";
        assignment.subjectId = "s1";
        assignment.kind = "subject_teacher";
        meta(assignment);
        database.accountDao().upsertAssignments(
                Collections.singletonList(assignment));
        MarkControlEntity control = new MarkControlEntity();
        control.yearId = "y1";
        control.termId = "t1";
        control.examId = "e1";
        control.entryOpen = true;
        control.editOpen = true;
        control.adminsCanEnter = true;
        control.subjectTeachersCanEnter = true;
        control.classTeachersCanEnter = true;
        control.classTeachersAllSubjects = false;
        control.adminsCanViewMarks = true;
        control.subjectTeachersCanViewMarks = true;
        control.classTeachersCanViewMarks = true;
        control.adminsCanEditLocked = false;
        control.subjectTeachersCanEditLocked = false;
        control.classTeachersCanEditLocked = false;
        meta(control);
        database.structureDao().upsertMarkControls(
                Collections.singletonList(control));
        SyncStateEntity state = new SyncStateEntity();
        state.id = "sync:" + ACCOUNT;
        state.accountId = ACCOUNT;
        state.schoolId = "school1";
        state.epoch = "1";
        state.cursorSeq = 12;
        state.bootstrapComplete = true;
        state.dataScopeVersion = "scope1";
        state.lastSuccessfulSyncAt = "2026-12-18T00:00:00.000Z";
        database.syncDao().upsertSyncState(state);
        DeviceEnrolmentEntity enrolment = new DeviceEnrolmentEntity();
        enrolment.id = "enrolment:" + ACCOUNT;
        enrolment.accountId = ACCOUNT;
        enrolment.schoolId = "school1";
        enrolment.deviceId = "dev_test";
        enrolment.tokenCipher = "wrapped:fake-device-token";
        enrolment.grantValidUntil = "2099-01-01T00:00:00.000Z";
        database.syncDao().upsertDeviceEnrolment(enrolment);
    }
}
