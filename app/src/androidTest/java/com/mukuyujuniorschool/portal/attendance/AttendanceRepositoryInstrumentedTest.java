package com.mukuyujuniorschool.portal.attendance;

import android.content.Context;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import com.mukuyujuniorschool.portal.structured.GradeEntity;
import com.mukuyujuniorschool.portal.structured.LearnerEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.StreamEntity;
import com.mukuyujuniorschool.portal.structured.SyncMeta;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Phase 2 attendance on API 23: atomic save, validation, fractions. */
@RunWith(AndroidJUnit4.class)
public final class AttendanceRepositoryInstrumentedTest {
    private static final String ACCOUNT = "usr_teacher1";
    private MukuyuNativeDatabase db;
    private AttendanceRepository repository;

    @Before
    public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        db = Room.inMemoryDatabaseBuilder(context, MukuyuNativeDatabase.class)
                .allowMainThreadQueries().build();
        repository = new AttendanceRepository(db, ACCOUNT, "school1");
        GradeEntity grade = new GradeEntity();
        grade.id = "g1"; grade.name = "Grade 7"; meta(grade);
        db.structureDao().upsertGrades(Collections.singletonList(grade));
        StreamEntity stream = new StreamEntity();
        stream.id = "st1"; stream.gradeId = "g1"; stream.name = "East"; meta(stream);
        db.structureDao().upsertStreams(Collections.singletonList(stream));
        for (String[] learner : new String[][]{
                {"l1", "Amina Test"}, {"l2", "Baraka Test"}, {"l3", "Chebet Test"}}) {
            LearnerEntity row = new LearnerEntity();
            row.id = learner[0]; row.fullName = learner[1];
            row.gradeId = "g1"; row.streamId = "st1"; row.status = "active";
            meta(row);
            db.learnerDao().upsertLearner(row);
        }
    }

    @After
    public void tearDown() { db.close(); }

    private void meta(SyncMeta row) {
        row.schoolId = "school1"; row.accountId = ACCOUNT; row.syncState = "clean";
    }

    private Map<String, String> entries(String... pairs) {
        Map<String, String> map = new LinkedHashMap<String, String>();
        for (int i = 0; i < pairs.length; i += 2) map.put(pairs[i], pairs[i + 1]);
        return map;
    }

    @Test
    public void saveWritesRowsAndOutboxUnmarkedStaysUnmarked() {
        AttendanceRepository.SaveResult result = repository.saveRegister(
                "g1", "st1", "2026-12-17",
                entries("l1", "present", "l2", "late", "l3", null),
                "2026-12-18", "y1", "t1");
        assertEquals(2, result.saved);
        assertEquals(1, result.unmarked);
        assertEquals(2, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        AttendanceCalculator.Summary summary =
                repository.dailySummary("g1", "st1", "2026-12-17");
        assertEquals("2/2 attended", summary.fractionLine());
        assertFalse(summary.fractionLine().contains("%"));
        // Payload carries the period the server requires.
        android.database.Cursor cursor = db.getOpenHelper()
                .getWritableDatabase().query(
                        "SELECT payload_json FROM outbox_operations"
                                + " WHERE account_id = ? LIMIT 1",
                        new Object[]{ACCOUNT});
        try {
            assertTrue(cursor.moveToFirst());
            String payload = cursor.getString(0);
            assertTrue(payload.contains("\"yearId\":\"y1\""));
            assertTrue(payload.contains("\"termId\":\"t1\""));
        } finally {
            cursor.close();
        }
    }

    @Test
    public void futureDateAndBadStatusQueueNothing() {
        try {
            repository.saveRegister("g1", "st1", "2026-12-19",
                    entries("l1", "present"), "2026-12-18", "y1", "t1");
            fail("future register must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            repository.saveRegister("g1", "st1", "2026-12-17",
                    entries("l1", "sick"), "2026-12-18", "y1", "t1");
            fail("unsupported status must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        assertEquals(0, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
    }

    @Test
    public void historicalSummaryIsFraction() {
        repository.saveRegister("g1", "st1", "2026-12-15",
                entries("l1", "present"), "2026-12-18", "y1", "t1");
        repository.saveRegister("g1", "st1", "2026-12-16",
                entries("l1", "absent"), "2026-12-18", "y1", "t1");
        repository.saveRegister("g1", "st1", "2026-12-17",
                entries("l1", "late"), "2026-12-18", "y1", "t1");
        AttendanceCalculator.Summary summary =
                repository.learnerSummary("l1", "2026-12-15", "2026-12-17");
        assertEquals("2/3 attended", summary.fractionLine());
        assertEquals(3, repository.learnerHistory("l1", "2026-12-15", "2026-12-17").size());
    }
}
