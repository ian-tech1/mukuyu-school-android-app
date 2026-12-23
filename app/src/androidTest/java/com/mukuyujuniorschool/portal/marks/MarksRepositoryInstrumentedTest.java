package com.mukuyujuniorschool.portal.marks;

import android.content.Context;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import com.mukuyujuniorschool.portal.structured.AcademicYearEntity;
import com.mukuyujuniorschool.portal.structured.AccountProfileEntity;
import com.mukuyujuniorschool.portal.structured.AssignmentEntity;
import com.mukuyujuniorschool.portal.structured.ExamEntity;
import com.mukuyujuniorschool.portal.structured.GradeEntity;
import com.mukuyujuniorschool.portal.structured.LearnerEntity;
import com.mukuyujuniorschool.portal.structured.MarkControlEntity;
import com.mukuyujuniorschool.portal.structured.MarkEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.StreamEntity;
import com.mukuyujuniorschool.portal.structured.SubjectEntity;
import com.mukuyujuniorschool.portal.structured.SyncMeta;
import com.mukuyujuniorschool.portal.structured.TermEntity;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

/** Phase 2 marks on API 23: atomic save+outbox, locks, blank=missing. */
@RunWith(AndroidJUnit4.class)
public final class MarksRepositoryInstrumentedTest {
    private static final String ACCOUNT = "usr_teacher1";
    private MukuyuNativeDatabase db;
    private MarksRepository repository;
    private MarksRepository.Selection selection;

    @Before
    public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        db = Room.inMemoryDatabaseBuilder(context, MukuyuNativeDatabase.class)
                .allowMainThreadQueries().build();
        repository = new MarksRepository(db, ACCOUNT, "school1");
        selection = new MarksRepository.Selection();
        selection.gradeId = "g1"; selection.streamId = "st1";
        selection.subjectId = "s1"; selection.examId = "e1";
        selection.yearId = "y1"; selection.termId = "t1";
        seed(true);
    }

    @After
    public void tearDown() { db.close(); }

    private void meta(SyncMeta row) {
        row.schoolId = "school1"; row.accountId = ACCOUNT; row.syncState = "clean";
    }

    private void seed(boolean entryOpen) {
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
        for (String[] learner : new String[][]{{"l1", "Amina Test"}, {"l2", "Baraka Test"}}) {
            LearnerEntity row = new LearnerEntity();
            row.id = learner[0]; row.fullName = learner[1];
            row.gradeId = "g1"; row.streamId = "st1"; row.status = "active";
            meta(row);
            db.learnerDao().upsertLearner(row);
        }
        AccountProfileEntity profile = new AccountProfileEntity();
        profile.id = ACCOUNT; profile.fullName = "Teacher One"; profile.role = "teacher";
        meta(profile);
        db.accountDao().upsertAccountProfile(profile);
        AssignmentEntity assignment = new AssignmentEntity();
        assignment.id = "a1"; assignment.staffId = ACCOUNT;
        assignment.gradeId = "g1"; assignment.streamId = "st1";
        assignment.subjectId = "s1"; assignment.kind = "subject_teacher";
        meta(assignment);
        db.accountDao().upsertAssignments(Collections.singletonList(assignment));
        MarkControlEntity control = new MarkControlEntity();
        control.yearId = "y1"; control.termId = "t1"; control.examId = "e1";
        control.entryOpen = entryOpen; control.editOpen = entryOpen;
        // Detailed permission flags as a registry v2 row carries them,
        // consistent with entryOpen/editOpen above.
        control.adminsCanEnter = entryOpen;
        control.subjectTeachersCanEnter = entryOpen;
        control.classTeachersCanEnter = entryOpen;
        control.classTeachersAllSubjects = false;
        control.adminsCanViewMarks = true;
        control.subjectTeachersCanViewMarks = true;
        control.classTeachersCanViewMarks = true;
        control.adminsCanEditLocked = false;
        control.subjectTeachersCanEditLocked = false;
        control.classTeachersCanEditLocked = false;
        meta(control);
        db.structureDao().upsertMarkControls(Collections.singletonList(control));
    }

    @Test
    public void saveWritesMarkAndOutboxTogetherBlankIsMissing() {
        MarksRepository.SaveResult result = repository.saveSheet(selection, Arrays.asList(
                new MarksRepository.Entry("l1", "74"),
                new MarksRepository.Entry("l2", "")),
                System.currentTimeMillis());
        assertEquals(1, result.saved);
        MarkEntity mark = db.marksDao().mark(ACCOUNT, "l1", "s1", "e1", "y1", "t1");
        assertEquals(74.0, mark.score, 0.001);
        assertEquals("pending", mark.syncState);
        assertNull(db.marksDao().mark(ACCOUNT, "l2", "s1", "e1", "y1", "t1"));
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
    }

    @Test
    public void missingMarkControlRowUsesOnlineDefaultAndSavesOnce() {
        // Device fixture 2026-12-20: READY device, exam with no
        // mark-entry settings row (online default is open). Save
        // must succeed offline and queue exactly one operation;
        // re-saving the same sheet queues no duplicate.
        db.getOpenHelper().getWritableDatabase().execSQL(
                "DELETE FROM mark_controls WHERE account_id = ?",
                new Object[]{ACCOUNT});
        MarksRepository.SaveResult result = repository.saveSheet(selection,
                Arrays.asList(new MarksRepository.Entry("l1", "74")),
                System.currentTimeMillis());
        assertEquals(1, result.saved);
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        MarksRepository.SaveResult again = repository.saveSheet(selection,
                Arrays.asList(new MarksRepository.Entry("l1", "74")),
                System.currentTimeMillis());
        assertEquals(0, again.saved);
        assertEquals(1, again.unchanged);
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
    }

    @Test
    public void savedMarkAndOutboxSurviveDatabaseReopen() {
        // Process-death/restart persistence: file-backed database,
        // save offline, close, reopen — mark and its pending outbox
        // operation must both still be there (exactly-once sync
        // depends on neither being lost without the other).
        Context context = InstrumentationRegistry.getInstrumentation()
                .getTargetContext();
        String name = "marks-persistence-test.db";
        context.deleteDatabase(name);
        MukuyuNativeDatabase fileDb = Room.databaseBuilder(
                        context, MukuyuNativeDatabase.class, name)
                .allowMainThreadQueries().build();
        try {
            // Reuse the in-memory seed shape via a fresh repository
            // over the file DB after copying the seeded rows is
            // overkill; instead seed fileDb the same way setUp did.
            MukuyuNativeDatabase previous = db;
            db = fileDb;
            repository = new MarksRepository(db, ACCOUNT, "school1");
            seed(true);
            repository.saveSheet(selection, Arrays.asList(
                    new MarksRepository.Entry("l1", "74"),
                    new MarksRepository.Entry("l2", "")),
                    System.currentTimeMillis());
            db = previous;
            repository = new MarksRepository(db, ACCOUNT, "school1");
        } finally {
            fileDb.close();
        }
        MukuyuNativeDatabase reopened = Room.databaseBuilder(
                        context, MukuyuNativeDatabase.class, name)
                .allowMainThreadQueries().build();
        try {
            MarkEntity mark = reopened.marksDao().mark(
                    ACCOUNT, "l1", "s1", "e1", "y1", "t1");
            assertEquals(74.0, mark.score, 0.001);
            assertEquals("pending", mark.syncState);
            assertNull(reopened.marksDao().mark(
                    ACCOUNT, "l2", "s1", "e1", "y1", "t1"));
            assertEquals(1, reopened.syncDao()
                    .outboxCountByState(ACCOUNT, "pending"));
        } finally {
            reopened.close();
            context.deleteDatabase(name);
        }
    }

    @Test
    public void invalidCellSavesNothing() {
        try {
            repository.saveSheet(selection, Arrays.asList(
                    new MarksRepository.Entry("l1", "74"),
                    new MarksRepository.Entry("l2", "101")),
                    System.currentTimeMillis());
            fail("101 must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        assertNull(db.marksDao().mark(ACCOUNT, "l1", "s1", "e1", "y1", "t1"));
        assertEquals(0, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
    }

    @Test
    public void lockedEntryQueuesNothing() {
        seed(false);
        try {
            repository.saveSheet(selection, Collections.singletonList(
                    new MarksRepository.Entry("l1", "74")),
                    System.currentTimeMillis());
            fail("locked entry must be rejected");
        } catch (IllegalStateException expected) {
            // expected
        }
        assertEquals(0, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
    }

    @Test
    public void clearingQueuesDeleteAndMeritExcludesMissing() {
        repository.saveSheet(selection, Arrays.asList(
                new MarksRepository.Entry("l1", "80"),
                new MarksRepository.Entry("l2", "60")),
                System.currentTimeMillis());
        List<MarksCalculator.LearnerResult> merit = repository.meritList(selection);
        assertEquals("Amina Test", merit.get(0).fullName);
        assertEquals(1, merit.get(0).position);
        assertEquals("EE2", merit.get(0).grade);

        MarksRepository.SaveResult cleared = repository.saveSheet(selection, Arrays.asList(
                new MarksRepository.Entry("l1", ""),
                new MarksRepository.Entry("l2", "60")),
                System.currentTimeMillis());
        assertEquals(1, cleared.cleared);
        assertNull(db.marksDao().mark(ACCOUNT, "l1", "s1", "e1", "y1", "t1"));
        List<MarksCalculator.LearnerResult> after = repository.meritList(selection);
        assertEquals("Baraka Test", after.get(0).fullName);
        assertEquals(0, after.get(1).position);
    }

    @Test
    public void duplicateLearnerRowSavesNothing() {
        try {
            repository.saveSheet(selection, Arrays.asList(
                    new MarksRepository.Entry("l1", "74"),
                    new MarksRepository.Entry("l1", "75")),
                    System.currentTimeMillis());
            fail("duplicate learner row must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        assertNull(db.marksDao().mark(ACCOUNT, "l1", "s1", "e1", "y1", "t1"));
        assertEquals(0, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
    }

    @Test
    public void clearThenReenterSameScoreCancelsPendingDelete() {
        // Server-known mark, cleared offline (pending delete), then
        // the same score re-entered: exactly one pending operation
        // must remain and it must be the upsert, never the delete.
        MarkEntity server = new MarkEntity();
        server.learnerId = "l1"; server.subjectId = "s1";
        server.examId = "e1"; server.yearId = "y1"; server.termId = "t1";
        server.score = 80.0; server.status = "recorded";
        server.gradeId = "g1"; server.streamId = "st1";
        server.serverVersion = 3;
        server.baseHash = "base-hash-3";
        meta(server);
        db.marksDao().upsertMark(server);

        MarksRepository.SaveResult cleared = repository.saveSheet(selection,
                Collections.singletonList(new MarksRepository.Entry("l1", "")),
                System.currentTimeMillis());
        assertEquals(1, cleared.cleared);
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));

        MarksRepository.SaveResult reentered = repository.saveSheet(selection,
                Collections.singletonList(new MarksRepository.Entry("l1", "80")),
                System.currentTimeMillis());
        assertEquals(1, reentered.saved);
        assertEquals(0, reentered.unchanged);
        MarkEntity mark = db.marksDao().mark(ACCOUNT, "l1", "s1", "e1", "y1", "t1");
        assertEquals(80.0, mark.score, 0.001);
        // Server identity survived the clear/re-enter cycle.
        assertEquals(3, mark.serverVersion);
        assertEquals("base-hash-3", mark.baseHash);
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        android.database.Cursor cursor = db.getOpenHelper()
                .getWritableDatabase().query(
                        "SELECT kind FROM outbox_operations WHERE account_id = ?",
                        new Object[]{ACCOUNT});
        try {
            assertEquals(true, cursor.moveToFirst());
            assertEquals("upsert", cursor.getString(0));
            assertEquals(false, cursor.moveToNext());
        } finally {
            cursor.close();
        }
    }

    private void setEntryEditOpen(boolean entryOpen, boolean editOpen) {
        db.getOpenHelper().getWritableDatabase().execSQL(
                "UPDATE mark_controls SET entry_open = ?, edit_open = ?"
                        + " WHERE account_id = ?",
                new Object[]{entryOpen ? 1 : 0, editOpen ? 1 : 0, ACCOUNT});
    }

    @Test
    public void reenterAfterOfflineClearIsEntryNotLockedEdit() {
        // Created and cleared entirely offline: the server never
        // knew this mark. With entry open but editing closed,
        // re-entering it is a fresh entry and must save, not be
        // refused as editing a locked mark.
        repository.saveSheet(selection, Collections.singletonList(
                new MarksRepository.Entry("l1", "74")),
                System.currentTimeMillis());
        repository.saveSheet(selection, Collections.singletonList(
                new MarksRepository.Entry("l1", "")),
                System.currentTimeMillis());
        setEntryEditOpen(true, false);
        MarksRepository.SaveResult reentered = repository.saveSheet(selection,
                Collections.singletonList(new MarksRepository.Entry("l1", "75")),
                System.currentTimeMillis());
        assertEquals(1, reentered.saved);
        assertEquals(75.0, db.marksDao()
                .mark(ACCOUNT, "l1", "s1", "e1", "y1", "t1").score, 0.001);
    }

    @Test
    public void unchangedMarkOfLearnerWhoLeftClassDoesNotBlockSheet() {
        // Same rule remarks already had: an unchanged submitted
        // mark writes nothing, so a learner who has since moved
        // stream must not fail the whole sheet save.
        repository.saveSheet(selection, Arrays.asList(
                new MarksRepository.Entry("l1", "80"),
                new MarksRepository.Entry("l2", "60")),
                System.currentTimeMillis());
        StreamEntity movedTo = new StreamEntity();
        movedTo.id = "st2"; movedTo.gradeId = "g1"; movedTo.name = "West";
        meta(movedTo);
        db.structureDao().upsertStreams(
                Collections.singletonList(movedTo));
        db.getOpenHelper().getWritableDatabase().execSQL(
                "UPDATE learners SET stream_id = 'st2'"
                        + " WHERE account_id = ? AND id = 'l2'",
                new Object[]{ACCOUNT});
        MarksRepository.SaveResult result = repository.saveSheet(selection,
                Arrays.asList(new MarksRepository.Entry("l1", "81"),
                        new MarksRepository.Entry("l2", "60")),
                System.currentTimeMillis());
        assertEquals(1, result.saved);
        assertEquals(1, result.unchanged);
        assertEquals(81.0, db.marksDao()
                .mark(ACCOUNT, "l1", "s1", "e1", "y1", "t1").score, 0.001);
    }
}
