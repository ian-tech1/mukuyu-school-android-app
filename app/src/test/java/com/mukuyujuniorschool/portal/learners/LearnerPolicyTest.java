package com.mukuyujuniorschool.portal.learners;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Role scoping mirrors web saveLearner/deleteLearner/guardian rules. */
public final class LearnerPolicyTest {
    private static LearnerPolicy.Actor actor(String role) {
        LearnerPolicy.Actor actor = new LearnerPolicy.Actor();
        actor.role = role;
        return actor;
    }

    private static LearnerPolicy.Actor classTeacher(String streamId) {
        LearnerPolicy.Actor actor = actor("teacher");
        actor.assignments.add(new LearnerPolicy.Assignment("class_teacher", streamId));
        return actor;
    }

    @Test
    public void adminAndSuperAdminCanDoEverything() {
        for (String role : new String[]{"super_admin", "admin"}) {
            LearnerPolicy.Actor actor = actor(role);
            assertTrue(LearnerPolicy.canView(actor, "l1"));
            assertTrue(LearnerPolicy.canCreate(actor, "st9"));
            assertTrue(LearnerPolicy.canEdit(actor, "st1", "st2"));
            assertTrue(LearnerPolicy.canArchive(actor, "st1"));
            assertTrue(LearnerPolicy.canAccessGuardian(actor, "st1"));
        }
    }

    @Test
    public void classTeacherOwnStreamOnly() {
        LearnerPolicy.Actor teacher = classTeacher("st1");
        assertTrue(LearnerPolicy.canView(teacher, "l1"));
        assertTrue(LearnerPolicy.canCreate(teacher, "st1"));
        assertFalse(LearnerPolicy.canCreate(teacher, "st2"));
        assertTrue(LearnerPolicy.canEdit(teacher, "st1", "st1"));
        // Moving a learner to another stream needs both streams.
        assertFalse(LearnerPolicy.canEdit(teacher, "st1", "st2"));
        assertFalse(LearnerPolicy.canEdit(teacher, "st2", "st1"));
        assertTrue(LearnerPolicy.canArchive(teacher, "st1"));
        assertFalse(LearnerPolicy.canArchive(teacher, "st2"));
        assertTrue(LearnerPolicy.canAccessGuardian(teacher, "st1"));
        assertFalse(LearnerPolicy.canAccessGuardian(teacher, "st2"));
    }

    @Test
    public void subjectTeacherCannotEditLearnersOrGuardians() {
        LearnerPolicy.Actor teacher = actor("teacher");
        teacher.assignments.add(
                new LearnerPolicy.Assignment("subject_teacher", "st1"));
        assertTrue(LearnerPolicy.canView(teacher, "l1"));
        assertFalse(LearnerPolicy.canCreate(teacher, "st1"));
        assertFalse(LearnerPolicy.canEdit(teacher, "st1", "st1"));
        assertFalse(LearnerPolicy.canArchive(teacher, "st1"));
        assertFalse(LearnerPolicy.canAccessGuardian(teacher, "st1"));
    }

    @Test
    public void dosCanAccessGuardiansButNotEditLearners() {
        LearnerPolicy.Actor dos = actor("teacher");
        dos.assignments.add(new LearnerPolicy.Assignment("dos", null));
        assertTrue(LearnerPolicy.canAccessGuardian(dos, "st9"));
        assertFalse(LearnerPolicy.canCreate(dos, "st9"));
        assertFalse(LearnerPolicy.canArchive(dos, "st9"));
    }

    @Test
    public void parentOwnChildrenReadOnly() {
        LearnerPolicy.Actor parent = actor("parent");
        parent.linkedLearnerIds.add("l1");
        assertTrue(LearnerPolicy.canView(parent, "l1"));
        assertFalse(LearnerPolicy.canView(parent, "l2"));
        assertFalse(LearnerPolicy.canCreate(parent, "st1"));
        assertFalse(LearnerPolicy.canEdit(parent, "st1", "st1"));
        assertFalse(LearnerPolicy.canArchive(parent, "st1"));
        assertFalse(LearnerPolicy.canAccessGuardian(parent, "st1"));
    }

    @Test
    public void studentSelfReadOnlyAndUnknownNothing() {
        LearnerPolicy.Actor student = actor("student");
        student.learnerId = "l1";
        assertTrue(LearnerPolicy.canView(student, "l1"));
        assertFalse(LearnerPolicy.canView(student, "l2"));
        assertFalse(LearnerPolicy.canEdit(student, "st1", "st1"));
        assertFalse(LearnerPolicy.canAccessGuardian(student, "st1"));

        LearnerPolicy.Actor unknown = actor("qr_guest");
        assertFalse(LearnerPolicy.canView(unknown, "l1"));
        assertFalse(LearnerPolicy.canCreate(unknown, "st1"));
        assertFalse(LearnerPolicy.canView(null, "l1"));
    }
}
