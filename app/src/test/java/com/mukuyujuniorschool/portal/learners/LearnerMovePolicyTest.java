package com.mukuyujuniorschool.portal.learners;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class LearnerMovePolicyTest {
    private static List<LearnerMovePolicy.GradeOption> grades() {
        return Arrays.asList(
                new LearnerMovePolicy.GradeOption("g8", "Grade 8", 8, 2),
                new LearnerMovePolicy.GradeOption("g7", "Grade 7", 7, 1),
                new LearnerMovePolicy.GradeOption("g9", "Grade 9", 9, 3));
    }

    private static List<LearnerMovePolicy.StreamOption> streams() {
        return Arrays.asList(
                new LearnerMovePolicy.StreamOption("s7n", "g7", "NORTH"),
                new LearnerMovePolicy.StreamOption("s7s", "g7", "SOUTH"),
                new LearnerMovePolicy.StreamOption("s8n", "g8", "NORTH"),
                new LearnerMovePolicy.StreamOption("s8s", "g8", "SOUTH"),
                new LearnerMovePolicy.StreamOption("s9n", "g9", "NORTH"));
    }

    @Test
    public void moveUpKeepsSameNamedStream() {
        LearnerMovePolicy.Decision decision = LearnerMovePolicy.target(
                grades(), streams(), "g7", "south", LearnerMovePolicy.UP);
        assertTrue(decision.reason, decision.allowed());
        assertEquals("g8", decision.target.gradeId);
        assertEquals("s8s", decision.target.streamId);
    }

    @Test
    public void moveBackUsesPreviousGrade() {
        LearnerMovePolicy.Decision decision = LearnerMovePolicy.target(
                grades(), streams(), "g8", "NORTH", LearnerMovePolicy.BACK);
        assertTrue(decision.reason, decision.allowed());
        assertEquals("g7", decision.target.gradeId);
        assertEquals("s7n", decision.target.streamId);
    }

    @Test
    public void endsOfLadderFailClosed() {
        assertFalse(LearnerMovePolicy.target(grades(), streams(), "g9",
                "NORTH", LearnerMovePolicy.UP).allowed());
        assertFalse(LearnerMovePolicy.target(grades(), streams(), "g7",
                "NORTH", LearnerMovePolicy.BACK).allowed());
    }

    @Test
    public void singleStreamTargetIsUsed() {
        LearnerMovePolicy.Decision decision = LearnerMovePolicy.target(
                grades(), streams(), "g8", "SOUTH", LearnerMovePolicy.UP);
        assertTrue(decision.reason, decision.allowed());
        assertEquals("s9n", decision.target.streamId);
    }

    @Test
    public void ambiguousStreamFailsClosed() {
        LearnerMovePolicy.Decision decision = LearnerMovePolicy.target(
                grades(), streams(), "g9", "EAST", LearnerMovePolicy.BACK);
        assertFalse(decision.allowed());
        assertTrue(decision.reason.contains("edit form"));
    }

    @Test
    public void unknownCurrentGradeFailsClosed() {
        assertFalse(LearnerMovePolicy.target(grades(), streams(), "gx",
                "NORTH", LearnerMovePolicy.UP).allowed());
    }
}
