package com.mukuyujuniorschool.portal.structured.importer;

import android.content.Context;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import com.mukuyujuniorschool.portal.LocalFirstOperationEntity;
import com.mukuyujuniorschool.portal.OfflinePendingOperationEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.OutboxOperationEntity;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * A3 fixtures: Gen 1 pending mark, Gen 2 pending/blocked, actor-mismatch
 * quarantine, re-run exactly-once, interrupted resume. Payloads are
 * plaintext JSON bytes with an identity decryptor (legacy encryption is
 * OfflineCacheStore's, injected in production wiring).
 */
@RunWith(AndroidJUnit4.class)
public final class LegacyImporterTest {
    private static final String ACCOUNT = "usr_teacher1";
    private static final String NOW = "2026-12-18T00:00:00.000Z";
    private MukuyuNativeDatabase db;
    private FakeSource source;

    private static final class FakeSource implements LegacyImportSource {
        String actorHash;
        String snapshot;
        final List<OfflinePendingOperationEntity> gen1 = new ArrayList<>();
        final List<LocalFirstOperationEntity> gen2 = new ArrayList<>();
        boolean failDecryptOnce;
        public String legacyActorHash() { return actorHash; }
        public String snapshotJson() { return snapshot; }
        public List<OfflinePendingOperationEntity> gen1Operations() { return gen1; }
        public List<LocalFirstOperationEntity> gen2Operations() { return gen2; }
        public LegacyPayloadDecryptor decryptor() {
            return cipher -> {
                if (failDecryptOnce) {
                    failDecryptOnce = false;
                    throw new Exception("simulated interruption");
                }
                return new String(cipher, StandardCharsets.UTF_8);
            };
        }
    }

    private static byte[] json(String text) { return text.getBytes(StandardCharsets.UTF_8); }

    private static String snapshotJson() {
        return "{\"grades\":[{\"id\":\"grd_1\",\"name\":\"Grade 1\"}],"
            + "\"streams\":[{\"id\":\"str_1\",\"gradeId\":\"grd_1\",\"name\":\"East\"}],"
            + "\"subjects\":[{\"id\":\"sub_1\",\"name\":\"Mathematics\"}],"
            + "\"exams\":[{\"id\":\"exm_1\",\"name\":\"Midterm\"}],"
            + "\"academicYears\":[{\"id\":\"yr_1\",\"name\":\"2026\"}],"
            + "\"terms\":[{\"id\":\"trm_1\",\"name\":\"Term 1\"}],"
            + "\"learners\":[{\"id\":\"lrn_1\",\"fullName\":\"Amina A\",\"gradeId\":\"grd_1\","
            + "\"streamId\":\"str_1\",\"status\":\"active\",\"admissionNumber\":\"ADM-1\","
            + "\"publicCode\":\"SECRETCODE\"}],"
            + "\"marks\":[{\"learnerId\":\"lrn_1\",\"subjectId\":\"sub_1\",\"examId\":\"exm_1\","
            + "\"score\":60,\"yearId\":\"yr_1\",\"termId\":\"trm_1\",\"gradeId\":\"grd_1\","
            + "\"streamId\":\"str_1\",\"status\":\"recorded\"}]}";
    }

    private static String gen1MarkPayload(int score) {
        return "{\"entity\":\"marks\",\"key\":\"[\\\"lrn_1\\\",\\\"sub_1\\\",\\\"exm_1\\\",\\\"yr_1\\\",\\\"trm_1\\\"]\","
            + "\"baseHash\":null,\"data\":{\"learnerId\":\"lrn_1\",\"subjectId\":\"sub_1\","
            + "\"examId\":\"exm_1\",\"score\":" + score + ",\"yearId\":\"yr_1\",\"termId\":\"trm_1\","
            + "\"gradeId\":\"grd_1\",\"streamId\":\"str_1\",\"status\":\"recorded\"}}";
    }

    @Before
    public void setUp() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        db = Room.inMemoryDatabaseBuilder(context, MukuyuNativeDatabase.class)
            .allowMainThreadQueries().build();
        source = new FakeSource();
        source.actorHash = LegacyImporter.actorHash(ACCOUNT);
        source.snapshot = snapshotJson();
    }

    @After
    public void tearDown() { if (db != null) db.close(); }

    private LegacyImporter importer(boolean enabled) {
        return new LegacyImporter(db, source, enabled);
    }

    @Test
    public void disabledFlagImportsNothing() {
        LegacyImportResult result = importer(false).run(ACCOUNT, "sch_1", NOW);
        assertEquals("disabled", result.state);
        assertEquals(0, db.learnerDao().learnerCount(ACCOUNT));
    }

    @Test
    public void gen1PendingMarkAndGen2PendingBlockedImport() {
        source.gen1.add(new OfflinePendingOperationEntity(
            7, json(gen1MarkPayload(74)), "pending", NOW));
        source.gen2.add(new LocalFirstOperationEntity(
            "legacy-op-1", "sch_1", ACCOUNT, "dailyAttendance", "lrn_1|2026-12-18", "upsert",
            json("{\"data\":{\"learnerId\":\"lrn_1\",\"attendanceDate\":\"2026-12-18\","
                + "\"gradeId\":\"grd_1\",\"streamId\":\"str_1\",\"status\":\"present\"}}"),
            null, null, "pending", 0, null, null, NOW, NOW, null));
        source.gen2.add(new LocalFirstOperationEntity(
            "legacy-op-2", "sch_1", ACCOUNT, "marks", "lrn_1|sub_1|exm_1|yr_1|trm_1", "upsert",
            json(gen1MarkPayload(55)), null, null, "blocked", 3, null, null, NOW, NOW,
            "Mark entry is locked for this exam."));

        LegacyImportResult result = importer(true).run(ACCOUNT, "sch_1", NOW);
        assertEquals("completed", result.state);
        assertTrue(result.reconciles());
        assertEquals(1, result.gen1Imported);
        assertEquals(2, result.gen2Imported);
        assertEquals(1, db.learnerDao().learnerCount(ACCOUNT));
        // Pending Gen 1 mark overlays the snapshot mark as pending.
        assertEquals(Double.valueOf(74.0),
            db.marksDao().mark(ACCOUNT, "lrn_1", "sub_1", "exm_1", "yr_1", "trm_1").score);
        assertEquals(2, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "blocked"));
        String blockedId = DeterministicIds.legacyOperationId("gen2:legacy-op-2");
        OutboxOperationEntity blocked = db.syncDao().outboxOperation(ACCOUNT, blockedId);
        assertNotNull(blocked);
        assertEquals("Mark entry is locked for this exam.", blocked.lastErrorMessage);
        assertEquals(3, blocked.attempts);
        assertEquals("completed", db.syncDao().legacyImportState(ACCOUNT).state);
    }

    @Test
    public void actorMismatchQuarantinesEverything() throws Exception {
        source.actorHash = LegacyImporter.actorHash("usr_someone_else");
        source.gen1.add(new OfflinePendingOperationEntity(
            7, json(gen1MarkPayload(74)), "pending", NOW));
        LegacyImportResult result = importer(true).run(ACCOUNT, "sch_1", NOW);
        assertEquals("quarantined", result.state);
        assertEquals(0, db.learnerDao().learnerCount(ACCOUNT));
        assertEquals(0, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        assertEquals("quarantined", db.syncDao().legacyImportState(ACCOUNT).state);
    }

    @Test
    public void gen2RowForOtherActorIsQuarantinedIndividually() {
        source.gen2.add(new LocalFirstOperationEntity(
            "legacy-op-x", "sch_1", "usr_other", "marks", "k", "upsert",
            json(gen1MarkPayload(10)), null, null, "pending", 0, null, null, NOW, NOW, null));
        LegacyImportResult result = importer(true).run(ACCOUNT, "sch_1", NOW);
        assertEquals("completed", result.state);
        assertEquals(1, result.gen2Quarantined);
        assertEquals(0, result.gen2Imported);
        assertTrue(result.reconciles());
    }

    @Test
    public void rerunCreatesNoDuplicates() {
        source.gen1.add(new OfflinePendingOperationEntity(
            7, json(gen1MarkPayload(74)), "pending", NOW));
        assertEquals(1, importer(true).run(ACCOUNT, "sch_1", NOW).gen1Imported);
        LegacyImportResult second = importer(true).run(ACCOUNT, "sch_1", NOW);
        assertEquals("completed", second.state);
        assertEquals(0, second.gen1Imported);
        assertEquals(1, second.gen1AlreadyPresent);
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        assertEquals(1, db.learnerDao().learnerCount(ACCOUNT));
    }

    @Test
    public void interruptedRunResumesWithoutDuplicates() {
        source.gen1.add(new OfflinePendingOperationEntity(
            7, json(gen1MarkPayload(74)), "pending", NOW));
        source.failDecryptOnce = true;
        LegacyImportResult first = importer(true).run(ACCOUNT, "sch_1", NOW);
        assertEquals("partial", first.state);
        LegacyImportResult second = importer(true).run(ACCOUNT, "sch_1", NOW);
        assertEquals("completed", second.state);
        assertEquals(1, second.gen1Imported);
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
    }

    @Test
    public void conflictStateAndReasonPreserved() {
        source.gen1.add(new OfflinePendingOperationEntity(
            9, json(gen1MarkPayload(74)), "conflict", NOW));
        LegacyImportResult result = importer(true).run(ACCOUNT, "sch_1", NOW);
        assertEquals(1, result.gen1Imported);
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "conflicted"));
        assertEquals("conflicted",
            db.marksDao().mark(ACCOUNT, "lrn_1", "sub_1", "exm_1", "yr_1", "trm_1").syncState);
    }
}
