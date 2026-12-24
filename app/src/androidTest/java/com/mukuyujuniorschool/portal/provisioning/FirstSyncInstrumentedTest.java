package com.mukuyujuniorschool.portal.provisioning;

import android.content.Context;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import com.mukuyujuniorschool.portal.offlineauth.AndroidAuthClock;
import com.mukuyujuniorschool.portal.offlineauth.InMemoryOfflineAuthStorage;
import com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager;
import com.mukuyujuniorschool.portal.offlineauth.OuterWrap;
import com.mukuyujuniorschool.portal.offlineauth.RoleCategory;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.OfflineAuthEntity;
import com.mukuyujuniorschool.portal.sync.CanonicalJson;
import com.mukuyujuniorschool.portal.sync.NativeSyncClient;
import com.mukuyujuniorschool.portal.sync.NativeSyncFlags;
import com.mukuyujuniorschool.portal.sync.SyncEntityRegistry;
import com.mukuyujuniorschool.portal.sync.SyncManifestStore;
import com.mukuyujuniorschool.portal.sync.SyncTransport;
import java.io.IOException;
import java.util.HashMap;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A7 tests on the API 23 emulator: READY only after a verified
 * complete bootstrap, distinct failure states, and resume after
 * interruption. Fake transport serves contract fixtures; no real
 * credentials (fake login values only).
 */
@RunWith(AndroidJUnit4.class)
public final class FirstSyncInstrumentedTest {
    private static final String ACCOUNT = "usr_teacher1";
    private Context context;
    private MukuyuNativeDatabase db;
    private FakeServer server;
    private final OfflineAuthManager authManager = new OfflineAuthManager(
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

    static final class FakeServer implements SyncTransport {
        /** Drop bootstrap this many times before serving it. */
        int dropBootstrapTimes;
        String loginAccount = ACCOUNT;
        int logoutCalls;

        @Override
        public Response execute(String method, String path, String token, String body)
                throws IOException {
            try {
                if (path.endsWith("/capabilities")) {
                    return json("{\"protocol\":{\"current\":1,\"minSupported\":1},"
                            + "\"registryVersion\":" + SyncEntityRegistry.REGISTRY_VERSION + ",\"minAppVersionCode\":0,"
                            + "\"enrolment\":{\"teacher\":true},"
                            + "\"features\":{\"nativeAuth\":true,\"bootstrap\":true,"
                            + "\"pull\":true,\"push\":false},\"requestId\":\"req_c\","
                            + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}");
                }
                if (path.endsWith("/auth/login")) {
                    return json("{\"deviceId\":\"dev_1\",\"deviceToken\":\"faketoken123\","
                            + "\"tokenExpiresAt\":\"2027-01-18T00:00:00.000Z\","
                            + "\"actor\":{\"id\":\"" + loginAccount + "\","
                            + "\"email\":\"teacher@example.invalid\","
                            + "\"fullName\":\"Test Teacher\",\"role\":\"teacher\","
                            + "\"learnerId\":null,\"mustChangePassword\":false,"
                            + "\"isDeputy\":false},"
                            + "\"capabilities\":{\"roleAccess\":null,\"privileges\":{},"
                            + "\"isDeputy\":false,\"delegatedResponsibilities\":[],"
                            + "\"assignments\":[],\"linkedLearnerIds\":[]},"
                            + "\"dataScopeVersion\":\"scope1\","
                            + "\"capabilityVersion\":\"cap1\","
                            + "\"offlineGrant\":{\"grantId\":\"grt_1\","
                            + "\"validUntil\":\"2099-01-01T00:00:00.000Z\","
                            + "\"windowDays\":30,\"signature\":\"fakesig\"},"
                            + "\"sync\":{\"epoch\":1,\"highWaterSeq\":10,"
                            + "\"protocolVersion\":1,\"registryVersion\":" + SyncEntityRegistry.REGISTRY_VERSION + "},"
                            + "\"requestId\":\"req_l\","
                            + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}");
                }
                if (path.endsWith("/auth/logout")) {
                    logoutCalls++;
                    return json("{\"requestId\":\"req_o\","
                            + "\"serverTime\":\"2026-12-18T00:00:00.000Z\"}");
                }
                if (path.endsWith("/sync/bootstrap")) {
                    if (dropBootstrapTimes > 0) {
                        dropBootstrapTimes--;
                        throw new IOException("simulated drop");
                    }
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

        private String bootstrapPage() throws Exception {
            JSONArray rows = new JSONArray();
            rows.put(row("grades", "grd_1", new JSONObject(
                    "{\"id\":\"grd_1\",\"name\":\"Grade 1\",\"level\":1,"
                            + "\"reportTitle\":\"Grade 1\"}")));
            rows.put(row("academic_years", "yr_1", new JSONObject(
                    "{\"id\":\"yr_1\",\"name\":\"2026\",\"sort\":1}")));
            rows.put(row("terms", "trm_1", new JSONObject(
                    "{\"id\":\"trm_1\",\"name\":\"Term 1\",\"sort\":1}")));
            rows.put(row("subjects", "sub_1", new JSONObject(
                    "{\"id\":\"sub_1\",\"name\":\"Mathematics\",\"shortName\":\"MATH\","
                            + "\"sort\":1}")));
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
        db = Room.inMemoryDatabaseBuilder(context, MukuyuNativeDatabase.class)
                .allowMainThreadQueries()
                .build();
        server = new FakeServer();
        new SyncManifestStore(context).clear(ACCOUNT);
        context.getSharedPreferences("mukuyu_provisioning_state", Context.MODE_PRIVATE)
                .edit().clear().commit();
    }

    @After
    public void tearDown() {
        if (db != null) db.close();
        new SyncManifestStore(context).clear(ACCOUNT);
    }

    private FirstSyncCoordinator coordinator() {
        FirstSyncCoordinator.TokenWrapper wrapper =
                new FirstSyncCoordinator.TokenWrapper() {
                    @Override public String wrap(String token) { return "wrapped:" + token; }
                    @Override public String unwrap(String cipher) {
                        return cipher.replace("wrapped:", "");
                    }
                };
        FirstSyncCoordinator.PinEnroller pinEnroller =
                new FirstSyncCoordinator.PinEnroller() {
                    @Override public boolean isEnrolled(String accountId) {
                        OfflineAuthEntity auth = db.syncDao().offlineAuth(accountId);
                        return auth != null && auth.wrappedKey != null;
                    }

                    @Override
                    public void enrol(String accountId, String role, String grantValidUntil) {
                        OfflineAuthEntity auth = new OfflineAuthEntity();
                        auth.id = "auth:" + accountId;
                        auth.accountId = accountId;
                        auth.wrappedKey = "test-wrapped-key";
                        auth.grantValidUntil = grantValidUntil;
                        auth.enrolledAt = "2026-12-18T00:00:00.000Z";
                        db.syncDao().upsertOfflineAuth(auth);
                        // Real production-format PIN verifier: readiness
                        // no longer accepts the Room marker alone.
                        try {
                            authManager.enrol(
                                    new char[]{'1', '2', '3', '4', '5', '6'},
                                    accountId, RoleCategory.STAFF,
                                    System.currentTimeMillis(), 100_000);
                        } catch (Exception failure) {
                            throw new IllegalStateException(failure);
                        }
                    }
                };
        return new FirstSyncCoordinator(context, db,
                new NativeSyncFlags(true, false, NativeSyncFlags.DEFAULT_BASE_URL),
                new ProvisioningFlags(true),
                new NativeSyncClient(server), wrapper, pinEnroller,
                authManager);
    }

    @Test
    public void readyOnlyAfterVerifiedCompleteBootstrap() {
        ReadinessVerifier verifier =
                new ReadinessVerifier(db, new SyncManifestStore(context));
        assertEquals(ReadinessVerifier.ReadyState.NOT_ENROLLED,
                verifier.verify(ACCOUNT, -1, System.currentTimeMillis()).state);

        FirstSyncCoordinator.Result result = coordinator().provision(
                "teacher@example.invalid", "fake-password", "install-12345678", "Test");
        assertTrue(result.ready);
        assertEquals("OFFLINE MODE READY", result.report.banner());
        assertEquals(ProvisioningState.Stage.READY, coordinator().state().stage);
    }

    @Test
    public void interruptedBootstrapResumesAndIsNotReadyMeanwhile() {
        // Exactly one run's worth of attempts (initial try + the
        // engine's 4 in-run page retries), so provisioning fails
        // but the resumed run succeeds. More would exhaust both.
        server.dropBootstrapTimes = 5;
        FirstSyncCoordinator.Result first = coordinator().provision(
                "teacher@example.invalid", "fake-password", "install-12345678", "Test");
        assertFalse(first.ready);
        ReadinessVerifier verifier =
                new ReadinessVerifier(db, new SyncManifestStore(context));
        assertFalse(verifier.verify(ACCOUNT, -1, System.currentTimeMillis()).isReady());

        FirstSyncCoordinator.Result resumed = coordinator().resume("faketoken123");
        assertTrue(resumed.ready);
    }

    @Test
    public void disabledFlagsDoNotProvision() {
        FirstSyncCoordinator disabled = new FirstSyncCoordinator(context, db,
                NativeSyncFlags.disabled(), ProvisioningFlags.disabled(),
                new NativeSyncClient(server), null, null);
        FirstSyncCoordinator.Result result = disabled.provision(
                "teacher@example.invalid", "fake-password", "install-12345678", "Test");
        assertFalse(result.ready);
        assertEquals("DISABLED", result.failureCode);
    }

    @Test
    public void secondAccountPasswordSetupBlockedByPendingWork() {
        FirstSyncCoordinator.Result first = coordinator().provision(
                "teacher@example.invalid", "fake-password",
                "install-12345678", "Test");
        assertTrue(first.ready);
        // Unsynced offline work belonging to the enrolled account.
        db.getOpenHelper().getWritableDatabase().execSQL(
                "INSERT INTO outbox_operations (operation_id, account_id,"
                        + " school_id, seq, entity, kind, entity_key,"
                        + " payload_json, state, attempts, origin,"
                        + " client_created_at, updated_at) VALUES"
                        + " ('op-pending-1', ?, '', 1, 'marks', 'upsert',"
                        + " 'k1', '{\"score\":1}', 'pending', 0, 'test',"
                        + " '2026-12-22T00:00:00.000Z',"
                        + " '2026-12-22T00:00:00.000Z')",
                new Object[]{ACCOUNT});
        // Password setup for a second account must not revoke the
        // first enrolment, replace its PIN, or strand its work.
        server.loginAccount = "usr_other";
        FirstSyncCoordinator.Result blocked = coordinator().provision(
                "other@example.invalid", "fake-password",
                "install-12345678", "Test");
        assertFalse(blocked.ready);
        assertEquals("ACCOUNT_SWITCH_BLOCKED",
                blocked.failureCode);
        assertEquals(1, server.logoutCalls);
        assertEquals(ProvisioningState.Stage.READY,
                coordinator().state().stage);
        assertEquals(ACCOUNT, coordinator().state().accountId);
        assertEquals(ACCOUNT, authManager.enrolledAccountIdOrNull());
        assertEquals(null,
                db.syncDao().deviceEnrolment(ACCOUNT).revokedAt);
        assertEquals(null, db.syncDao().deviceEnrolment("usr_other"));
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));

        // Once nothing is outstanding the switch is allowed and the
        // previous enrolment is revoked (single active account).
        db.getOpenHelper().getWritableDatabase().execSQL(
                "DELETE FROM outbox_operations WHERE account_id = ?",
                new Object[]{ACCOUNT});
        FirstSyncCoordinator.Result switched = coordinator().provision(
                "other@example.invalid", "fake-password",
                "install-12345678", "Test");
        assertTrue(switched.ready);
        assertEquals("usr_other", coordinator().state().accountId);
        assertEquals("usr_other", authManager.enrolledAccountIdOrNull());
        assertTrue(db.syncDao().deviceEnrolment(ACCOUNT).revokedAt != null);
        assertEquals(null,
                db.syncDao().deviceEnrolment("usr_other").revokedAt);
        new SyncManifestStore(context).clear("usr_other");
    }

    @Test
    public void accountSwitchBlockedWhileEnrolledAccountHasWork() {
        // Another account is enrolled with a queued offline change:
        // signing in as ACCOUNT must not revoke it and strand the
        // change unsyncable.
        db.getOpenHelper().getWritableDatabase().execSQL(
                "INSERT INTO device_enrolment (id, account_id, school_id,"
                        + " enrolled_at) VALUES ('enrolment:usr_other',"
                        + " 'usr_other', '', '2026-12-18T00:00:00.000Z')");
        db.getOpenHelper().getWritableDatabase().execSQL(
                "INSERT INTO outbox_operations (operation_id, account_id,"
                        + " school_id, seq, entity, kind, entity_key,"
                        + " payload_json, state, attempts, origin,"
                        + " client_created_at, updated_at) VALUES"
                        + " ('op-other', 'usr_other', '', 1, 'marks',"
                        + " 'upsert', 'lrn_1|sub_1', '{\"score\":1}',"
                        + " 'pending', 0, 'test',"
                        + " '2026-12-18T00:00:00.000Z',"
                        + " '2026-12-18T00:00:00.000Z')");
        FirstSyncCoordinator.Result result = coordinator().provision(
                "teacher@example.invalid", "fake-password",
                "install-12345678", "Test");
        assertFalse(result.ready);
        assertEquals("ACCOUNT_SWITCH_BLOCKED", result.failureCode);
        assertEquals(null, db.syncDao().deviceEnrolment(ACCOUNT));
        assertEquals(null,
                db.syncDao().deviceEnrolment("usr_other").revokedAt);
        assertEquals(1, db.syncDao().outboxCountByState(
                "usr_other", "pending"));
    }
}
