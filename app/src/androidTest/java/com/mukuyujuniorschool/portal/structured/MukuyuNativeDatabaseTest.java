package com.mukuyujuniorschool.portal.structured;

import android.content.Context;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * A2 DAO tests for the inert structured database. In-memory except the
 * file-creation test. allowMainThreadQueries is used ONLY here so the
 * instrumentation thread can drive DAOs synchronously; production factory
 * (NativeDatabaseFactory) does not allow it.
 */
@RunWith(AndroidJUnit4.class)
public final class MukuyuNativeDatabaseTest {
    private static final String ACCOUNT = "usr_teacher1";
    private static final String OTHER = "usr_other";
    private MukuyuNativeDatabase db;

    private static <T extends SyncMeta> T scoped(T row, String accountId) {
        row.schoolId = "sch_1";
        row.accountId = accountId;
        row.syncState = "clean";
        return row;
    }

    @Before
    public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        db = Room.inMemoryDatabaseBuilder(context, MukuyuNativeDatabase.class)
            .allowMainThreadQueries()
            .build();
        seedStructure(ACCOUNT);
    }

    @After
    public void tearDown() { if (db != null) db.close(); }

    private void seedStructure(String accountId) {
        GradeEntity grade = new GradeEntity(); grade.id = "grd_1"; grade.name = "Grade 1";
        db.structureDao().upsertGrades(Collections.singletonList(scoped(grade, accountId)));
        StreamEntity stream = new StreamEntity();
        stream.id = "str_1"; stream.gradeId = "grd_1"; stream.name = "East";
        db.structureDao().upsertStreams(Collections.singletonList(scoped(stream, accountId)));
        SubjectEntity subject = new SubjectEntity(); subject.id = "sub_1"; subject.name = "Mathematics";
        db.structureDao().upsertSubjects(Collections.singletonList(scoped(subject, accountId)));
        ExamEntity exam = new ExamEntity(); exam.id = "exm_1"; exam.name = "Midterm";
        db.structureDao().upsertExams(Collections.singletonList(scoped(exam, accountId)));
        AcademicYearEntity year = new AcademicYearEntity(); year.id = "yr_1"; year.name = "2026";
        db.structureDao().upsertYears(Collections.singletonList(scoped(year, accountId)));
        TermEntity term = new TermEntity(); term.id = "trm_1"; term.name = "Term 1";
        db.structureDao().upsertTerms(Collections.singletonList(scoped(term, accountId)));
    }

    private LearnerEntity learner(String id, String name, String accountId) {
        LearnerEntity learner = new LearnerEntity();
        learner.id = id; learner.fullName = name; learner.admissionNumber = "ADM-" + id;
        learner.gradeId = "grd_1"; learner.streamId = "str_1"; learner.status = "active";
        return scoped(learner, accountId);
    }

    @Test
    public void classSheetIsOneRosterQueryWithNullScoreForUnmarked() {
        db.learnerDao().upsertLearners(Arrays.asList(
            learner("lrn_1", "Amina A", ACCOUNT), learner("lrn_2", "Brian B", ACCOUNT)));
        MarkEntity mark = new MarkEntity();
        mark.learnerId = "lrn_1"; mark.subjectId = "sub_1"; mark.examId = "exm_1";
        mark.yearId = "yr_1"; mark.termId = "trm_1"; mark.score = 74.0; mark.status = "recorded";
        mark.gradeId = "grd_1"; mark.streamId = "str_1";
        db.marksDao().upsertMark(scoped(mark, ACCOUNT));

        List<ClassSheetRow> sheet = db.marksDao().classSheet(
            ACCOUNT, "grd_1", "str_1", "sub_1", "exm_1", "yr_1", "trm_1", 50, 0);
        assertEquals(2, sheet.size());
        assertEquals(Double.valueOf(74.0), sheet.get(0).score);
        assertEquals("recorded", sheet.get(0).markStatus);
        assertNull(sheet.get(1).score);
        assertNull(sheet.get(1).markStatus);
    }

    @Test
    public void queriesAreAccountScopedAndTombstoneFiltered() {
        db.learnerDao().upsertLearner(learner("lrn_1", "Amina A", ACCOUNT));
        LearnerEntity tombstoned = learner("lrn_2", "Brian B", ACCOUNT);
        tombstoned.isTombstone = true;
        db.learnerDao().upsertLearner(tombstoned);
        assertEquals(1, db.learnerDao().learnerCount(ACCOUNT));
        assertEquals(0, db.learnerDao().learnerCount(OTHER));
        assertNull(db.learnerDao().learner(OTHER, "lrn_1"));
        assertNull(db.learnerDao().learner(ACCOUNT, "lrn_2"));
        assertEquals(0, db.structureDao().gradeCount(OTHER));
    }

    @Test
    public void paginationAndSearch() {
        for (int i = 0; i < 5; i++) {
            db.learnerDao().upsertLearner(learner("lrn_" + i, "Learner " + i, ACCOUNT));
        }
        assertEquals(2, db.learnerDao().classRosterPage(ACCOUNT, "grd_1", "str_1", 2, 0).size());
        assertEquals(1, db.learnerDao().classRosterPage(ACCOUNT, "grd_1", "str_1", 2, 4).size());
        assertEquals(5, db.learnerDao().classRosterCount(ACCOUNT, "grd_1", "str_1"));
        assertEquals(1, db.learnerDao().search(ACCOUNT, "%Learner 3%", 10, 0).size());
        assertEquals(1, db.learnerDao().search(ACCOUNT, "%ADM-lrn_4%", 10, 0).size());
    }

    @Test
    public void attendanceNaturalKeyUpserts() {
        db.learnerDao().upsertLearner(learner("lrn_1", "Amina A", ACCOUNT));
        DailyAttendanceEntity row = new DailyAttendanceEntity();
        row.learnerId = "lrn_1"; row.attendanceDate = "2026-12-18"; row.status = "present";
        row.streamId = "str_1";
        db.attendanceDao().upsertAttendanceRow(scoped(row, ACCOUNT));
        row.status = "late";
        db.attendanceDao().upsertAttendanceRow(row);
        assertEquals(1, db.attendanceDao().registerPage(ACCOUNT, "2026-12-18", "str_1", 50, 0).size());
        assertEquals(1, db.attendanceDao().countByDateStatus(ACCOUNT, "2026-12-18", "late"));
        assertEquals(0, db.attendanceDao().countByDateStatus(ACCOUNT, "2026-12-18", "present"));
    }

    @Test
    public void foreignKeyViolationFails() {
        MarkEntity orphan = new MarkEntity();
        orphan.learnerId = "lrn_missing"; orphan.subjectId = "sub_1"; orphan.examId = "exm_1";
        orphan.yearId = "yr_1"; orphan.termId = "trm_1"; orphan.score = 10.0; orphan.status = "recorded";
        try {
            db.marksDao().upsertMark(scoped(orphan, ACCOUNT));
            fail("mark for missing learner must violate FK");
        } catch (RuntimeException expected) {
            assertTrue(expected.getMessage() == null
                || expected.getMessage().toLowerCase().contains("foreign key")
                || expected.getCause() != null);
        }
    }

    @Test
    public void outboxInsertIsExactlyOnceByOperationId() {
        OutboxOperationEntity op = new OutboxOperationEntity();
        op.operationId = "00000000-0000-4000-8000-000000000001";
        op.accountId = ACCOUNT; op.schoolId = "sch_1"; op.seq = 1;
        op.entity = "marks"; op.kind = "upsert"; op.entityKey = "lrn_1|sub_1|exm_1|yr_1|trm_1";
        op.payloadJson = "{}"; op.state = "pending"; op.origin = "native";
        op.clientCreatedAt = "2026-12-18T00:00:00.000Z"; op.updatedAt = op.clientCreatedAt;
        assertTrue(db.syncDao().insertOutbox(op) != -1);
        assertEquals(-1, db.syncDao().insertOutbox(op));
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        assertEquals(1, db.syncDao().dueOutbox(ACCOUNT, "2026-12-19T00:00:00.000Z", 10).size());
    }

    @Test
    public void fileDatabaseCreatesAtCurrentVersionAndReopens() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "mukuyu_native_file_test.db";
        context.deleteDatabase(name);
        MukuyuNativeDatabase fileDb = Room.databaseBuilder(context, MukuyuNativeDatabase.class, name)
            .allowMainThreadQueries().build();
        try {
            assertEquals(5, fileDb.getOpenHelper().getWritableDatabase().getVersion());
            assertNotNull(fileDb.learnerDao());
            fileDb.close();
            fileDb = Room.databaseBuilder(context, MukuyuNativeDatabase.class, name)
                .allowMainThreadQueries().build();
            assertEquals(0, fileDb.learnerDao().learnerCount(ACCOUNT));
        } finally {
            fileDb.close();
            context.deleteDatabase(name);
        }
    }

    @Test
    public void dueOutboxSkipsDependentsOfBlockedHead() {
        // 600 dependents of one blocked op must not fill the fetch
        // window and starve a later independent operation.
        for (int i = 0; i < 602; i++) {
            OutboxOperationEntity op = new OutboxOperationEntity();
            op.operationId = "op_" + i; op.accountId = ACCOUNT;
            op.schoolId = "sch_1"; op.seq = i + 1;
            op.entity = "marks"; op.kind = "upsert";
            op.entityKey = "k" + i; op.payloadJson = "{}";
            op.state = i == 0 ? "blocked" : "pending";
            op.dependsOn = (i > 0 && i < 601) ? "op_0" : null;
            op.origin = "native";
            op.clientCreatedAt = "2026-12-18T00:00:00.000Z";
            op.updatedAt = op.clientCreatedAt;
            assertTrue(db.syncDao().insertOutbox(op) != -1);
        }
        java.util.List<OutboxOperationEntity> due = db.syncDao()
            .dueOutbox(ACCOUNT, "2026-12-19T00:00:00.000Z", 500);
        assertEquals(1, due.size());
        assertEquals("op_601", due.get(0).operationId);
    }
}
