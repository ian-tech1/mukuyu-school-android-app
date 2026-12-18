package com.mukuyujuniorschool.portal.learners;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Offline learner permissions, mirroring the verified web rules
 * (Phase 0 parity matrix section 2; mukuyujs saveLearner /
 * deleteLearner / requireLearnerContactAccess and the native-sync
 * push re-checks, which remain authoritative on sync):
 *
 * - View: super_admin/admin/teacher see the learners on the device
 *   (web list is unscoped; the replica itself is scope-limited);
 *   parent only linked children; student only themselves.
 * - Register: admin/super_admin, or the class teacher of the target
 *   stream. Edit: admin/super_admin, or class teacher of BOTH the
 *   current and target streams. Archive: admin/super_admin, or class
 *   teacher of the current stream.
 * - Guardian contacts: admin/super_admin, or a teacher who is class
 *   teacher of the learner's stream or DOS (unscoped or that stream).
 *   Parents/students never see guardian contacts offline.
 * Pure logic, JVM unit-tested. The server re-checks every queued
 * operation; this policy only decides what the device offers.
 */
public final class LearnerPolicy {
    private LearnerPolicy() { }

    public static final class Assignment {
        public final String kind;
        public final String streamId;
        public Assignment(String kind, String streamId) {
            this.kind = kind;
            this.streamId = streamId;
        }
    }

    public static final class Actor {
        public String role;
        public String learnerId;
        public final List<Assignment> assignments = new ArrayList<Assignment>();
        public final Set<String> linkedLearnerIds = new HashSet<String>();

        public boolean isAdmin() {
            return "super_admin".equals(role) || "admin".equals(role);
        }

        public boolean isStaff() {
            return isAdmin() || "teacher".equals(role);
        }

        boolean isClassTeacherOf(String streamId) {
            if (!"teacher".equals(role) || streamId == null) return false;
            for (Assignment assignment : assignments) {
                if ("class_teacher".equals(assignment.kind)
                        && streamId.equals(assignment.streamId)) {
                    return true;
                }
            }
            return false;
        }

        boolean isDosFor(String streamId) {
            if (!"teacher".equals(role)) return false;
            for (Assignment assignment : assignments) {
                if ("dos".equals(assignment.kind)
                        && (assignment.streamId == null
                                || assignment.streamId.equals(streamId))) {
                    return true;
                }
            }
            return false;
        }
    }

    public static boolean canView(Actor actor, String learnerId) {
        if (actor == null || learnerId == null) return false;
        if (actor.isStaff()) return true;
        if ("parent".equals(actor.role)) {
            return actor.linkedLearnerIds.contains(learnerId);
        }
        if ("student".equals(actor.role)) {
            return learnerId.equals(actor.learnerId);
        }
        return false;
    }

    public static boolean canCreate(Actor actor, String targetStreamId) {
        if (actor == null) return false;
        return actor.isAdmin() || actor.isClassTeacherOf(targetStreamId);
    }

    public static boolean canEdit(Actor actor, String currentStreamId,
                                  String targetStreamId) {
        if (actor == null) return false;
        if (actor.isAdmin()) return true;
        return actor.isClassTeacherOf(currentStreamId)
                && actor.isClassTeacherOf(targetStreamId);
    }

    /** Archive (the web "delete") permission for the current stream. */
    public static boolean canArchive(Actor actor, String currentStreamId) {
        if (actor == null) return false;
        return actor.isAdmin() || actor.isClassTeacherOf(currentStreamId);
    }

    public static boolean canAccessGuardian(Actor actor, String learnerStreamId) {
        if (actor == null) return false;
        if (actor.isAdmin()) return true;
        return actor.isClassTeacherOf(learnerStreamId)
                || actor.isDosFor(learnerStreamId);
    }
}
