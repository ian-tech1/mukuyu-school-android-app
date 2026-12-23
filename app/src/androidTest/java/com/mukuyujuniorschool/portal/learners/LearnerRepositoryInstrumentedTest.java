package com.mukuyujuniorschool.portal.learners;

import android.content.Context;
import androidx.room.Room;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import com.mukuyujuniorschool.portal.structured.AccountProfileEntity;
import com.mukuyujuniorschool.portal.structured.AssignmentEntity;
import com.mukuyujuniorschool.portal.structured.GradeEntity;
import com.mukuyujuniorschool.portal.structured.LearnerEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.ParentLinkEntity;
import com.mukuyujuniorschool.portal.structured.StreamEntity;
import com.mukuyujuniorschool.portal.structured.SyncMeta;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Offline learners CRUD on device/emulator: Room row + outbox commit
 * together, provisional ids, admission assigned-on-sync, role scoping,
 * duplicate/admission guards and archive tombstones.
 */
@RunWith(AndroidJUnit4.class)
public final class LearnerRepositoryInstrumentedTest {
    private static final String ACCOUNT = "usr_teacher1";
    private MukuyuNativeDatabase db;
    private LearnerRepository repository;

    @Before
    public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        db = Room.inMemoryDatabaseBuilder(context, MukuyuNativeDatabase.class)
                .allowMainThreadQueries().build();
        repository = new LearnerRepository(db, ACCOUNT, "school1",
                new LearnerFlags(true));
        seed("teacher");
    }

    @After
    public void tearDown() { if (db != null) db.close(); }

    private void meta(SyncMeta row) {
        row.schoolId = "school1";
        row.accountId = ACCOUNT;
        row.syncState = "clean";
    }

    private void seed(String role) {
        GradeEntity grade = new GradeEntity();
        grade.id = "g1"; grade.name = "Grade 7"; meta(grade);
        db.structureDao().upsertGrades(Collections.singletonList(grade));
        for (String[] stream : new String[][]{{"st1", "East"}, {"st2", "West"}}) {
            StreamEntity row = new StreamEntity();
            row.id = stream[0]; row.gradeId = "g1"; row.name = stream[1]; meta(row);
            db.structureDao().upsertStreams(Collections.singletonList(row));
        }
        LearnerEntity existing = new LearnerEntity();
        existing.id = "l1"; existing.fullName = "AMINA TEST";
        existing.admissionNumber = "MKS-2026-00001"; existing.gender = "FEMALE";
        existing.gradeId = "g1"; existing.streamId = "st1";
        existing.status = "active"; existing.serverVersion = 3;
        meta(existing);
        db.learnerDao().upsertLearner(existing);
        AccountProfileEntity account = new AccountProfileEntity();
        account.id = ACCOUNT; account.fullName = "Teacher One";
        account.role = role; meta(account);
        db.accountDao().upsertAccountProfile(account);
        AssignmentEntity assignment = new AssignmentEntity();
        assignment.id = "a1"; assignment.staffId = ACCOUNT;
        assignment.gradeId = "g1"; assignment.streamId = "st1";
        assignment.kind = "class_teacher"; meta(assignment);
        db.accountDao().upsertAssignments(Collections.singletonList(assignment));
    }

    private LearnerInput newLearner() {
        return new LearnerInput("Baraka Test", 2, "MALE", "g1", "st1", null);
    }

    @Test
    public void registerWritesLearnerGuardianAndOutboxTogether() throws Exception {
        GuardianInput guardian = new GuardianInput(
                "Mary Test", "Mother", "0700000000", "", "phone", "");
        LearnerRepository.SaveResult result =
                repository.register(newLearner(), guardian, false);
        assertTrue(LearnerValidation.isClientId("lrn", result.learnerId));
        assertTrue(result.admissionAssignedOnSync);
        assertNotNull(result.operationId);
        LearnerEntity row = db.learnerDao().learner(ACCOUNT, result.learnerId);
        assertNotNull(row);
        assertEquals("BARAKA TEST", row.fullName);
        assertNull(row.admissionNumber);
        assertEquals("pending", row.syncState);
        // Learner op + guardian op, guardian depending on the learner op.
        assertEquals(2, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        LearnerRepository.Detail detail = repository.detail(result.learnerId);
        assertTrue(detail.guardianVisible);
        assertEquals(1, detail.guardians.size());
        assertEquals("Mary Test", detail.guardians.get(0).name);
        assertEquals("0700000000", detail.guardians.get(0).phone);
    }

    @Test
    public void classTeacherCannotRegisterIntoAnotherStream() throws Exception {
        LearnerInput input = newLearner();
        input.streamId = "st2";
        try {
            repository.register(input, null, false);
            fail("class teacher of st1 must not register into st2");
        } catch (SecurityException expected) {
            // expected
        }
        assertEquals(0, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
    }

    @Test
    public void duplicateAndAdmissionClashQueueNothing() throws Exception {
        LearnerInput duplicate = new LearnerInput(
                "amina test", 9, "FEMALE", "g1", "st1", null);
        try {
            repository.register(duplicate, null, false);
            fail("possible duplicate must be confirmed");
        } catch (LearnerRepository.DuplicateLearnerException expected) {
            assertEquals("l1", expected.existingLearnerId);
        }
        assertEquals(0, db.syncDao().outboxCountByState(ACCOUNT, "pending"));

        LearnerInput clash = newLearner();
        clash.admissionNumber = "mks-2026-00001";
        try {
            repository.register(clash, null, false);
            fail("admission clash must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        assertEquals(0, db.syncDao().outboxCountByState(ACCOUNT, "pending"));

        // Confirmed namesake registers with a provisional id.
        LearnerRepository.SaveResult confirmed =
                repository.register(duplicate, null, true);
        assertNotNull(db.learnerDao().learner(ACCOUNT, confirmed.learnerId));
    }

    @Test
    public void editQueuesUpsertAndKeepsAdmissionWhenBlank() throws Exception {
        LearnerInput edit = new LearnerInput(
                "Amina Test Updated", 1, "FEMALE", "g1", "st1", null);
        repository.edit("l1", edit, null);
        LearnerEntity row = db.learnerDao().learner(ACCOUNT, "l1");
        assertEquals("AMINA TEST UPDATED", row.fullName);
        assertEquals("MKS-2026-00001", row.admissionNumber);
        assertEquals("pending", row.syncState);
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
    }

    @Test
    public void archiveTombstonesAndQueuesDelete() throws Exception {
        repository.archive("l1");
        assertNull(db.learnerDao().learner(ACCOUNT, "l1"));
        assertEquals(1, db.syncDao().outboxCountByState(ACCOUNT, "pending"));
        assertTrue(repository.search("amina", 10, 0).isEmpty());
    }

    @Test
    public void parentSearchAndDetailAreScopedReadOnly() throws Exception {
        // Change only the account role instead of re-seeding (and
        // re-upserting) the grade/stream/learner graph.
        AccountProfileEntity account = new AccountProfileEntity();
        account.id = ACCOUNT; account.fullName = "Teacher One";
        account.role = "parent"; meta(account);
        db.accountDao().upsertAccountProfile(account);
        ParentLinkEntity link = new ParentLinkEntity();
        link.learnerId = "l1"; link.relationship = "mother"; meta(link);
        db.learnerDao().upsertParentLinks(Collections.singletonList(link));
        List<LearnerRepository.Summary> results = repository.search("", 10, 0);
        assertEquals(1, results.size());
        LearnerRepository.Detail detail = repository.detail("l1");
        assertFalse(detail.canEdit);
        assertFalse(detail.canArchive);
        assertFalse(detail.guardianVisible);
        try {
            repository.register(newLearner(), null, false);
            fail("parent must not register learners");
        } catch (SecurityException expected) {
            // expected
        }
        try {
            repository.archive("l1");
            fail("parent must not archive learners");
        } catch (SecurityException expected) {
            // expected
        }
    }

    @Test
    public void paginationCoversWholeRosterAndArchived() {
        // 60 more active in West + 55 archived: beyond one 50 page.
        for (int i = 0; i < 60; i++) {
            LearnerEntity row = new LearnerEntity();
            row.id = "w" + i;
            row.fullName = String.format("WEST LEARNER %02d", i);
            row.admissionNumber = "MKS-W-" + i; row.gender = "MALE";
            row.gradeId = "g1"; row.streamId = "st2";
            row.status = "active"; meta(row);
            db.learnerDao().upsertLearner(row);
        }
        for (int i = 0; i < 55; i++) {
            LearnerEntity row = new LearnerEntity();
            row.id = "arch" + i;
            row.fullName = String.format("ARCHIVED LEARNER %02d", i);
            row.admissionNumber = "MKS-A-" + i; row.gender = "FEMALE";
            row.gradeId = "g1"; row.streamId = "st1";
            row.status = "archived"; meta(row);
            db.learnerDao().upsertLearner(row);
        }
        // Another account's rows never leak into search/counts.
        LearnerEntity other = new LearnerEntity();
        other.id = "other1"; other.fullName = "WEST LEARNER OTHER";
        other.admissionNumber = "MKS-X-1"; other.gender = "MALE";
        other.gradeId = "g1"; other.streamId = "st2";
        other.status = "active"; meta(other);
        other.accountId = "usr_other";
        db.learnerDao().upsertLearner(other);

        assertEquals(60, repository.countSearch("", null, "g1", "st2"));
        assertEquals(50, repository.search("", null, "g1", "st2",
                50, 0).size());
        assertEquals(10, repository.search("", null, "g1", "st2",
                50, 50).size());
        assertEquals(61, repository.countSearch("", null, null, null));

        AccountProfileEntity account = new AccountProfileEntity();
        account.id = ACCOUNT; account.fullName = "Teacher One";
        account.role = "super_admin"; meta(account);
        db.accountDao().upsertAccountProfile(account);
        assertEquals(55, repository.countArchived(""));
        assertEquals(50, repository.archivedLearners("", 50, 0).size());
        assertEquals(5, repository.archivedLearners("", 50, 50).size());
    }

    @Test
    public void disabledFlagRefusesWrites() throws Exception {
        LearnerRepository disabled = new LearnerRepository(
                db, ACCOUNT, "school1", LearnerFlags.disabled());
        try {
            disabled.register(newLearner(), null, false);
            fail("flag off must refuse");
        } catch (IllegalStateException expected) {
            // expected
        }
    }
}
