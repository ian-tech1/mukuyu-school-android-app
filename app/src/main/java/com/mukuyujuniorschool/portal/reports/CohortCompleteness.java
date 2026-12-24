package com.mukuyujuniorschool.portal.reports;

/**
 * When may offline report positions be shown? Only when the device
 * can prove it holds the whole cohort:
 * <ul>
 *   <li>the bootstrap manifest is complete (every page applied,
 *       counts satisfied) and the local learner count is at least
 *       the manifest's scoped learner count; and</li>
 *   <li>the account scope covers the whole school (admin /
 *       super_admin), for grade+stream positions; or the teacher is
 *       class teacher of the exact target grade/stream in the
 *       active year, for stream positions only.</li>
 * </ul>
 * Parent/student devices never assert completeness: their scope is
 * their own children, so a class position cannot be proved.
 *
 * <p>Assignments carry no year in the sync contract, so a current
 * class-teacher assignment can only prove the active year. It must
 * never be stretched to a historical year, another grade, or
 * another stream.
 */
public final class CohortCompleteness {
    private CohortCompleteness() { }

    public static final class Result {
        public boolean streamComplete;
        public boolean gradeComplete;
    }

    public static Result evaluate(String role, boolean manifestPagesComplete,
                                  boolean manifestCountsSatisfied,
                                  Integer manifestLearnerCount,
                                  int localLearnerCount,
                                  boolean classTeacherOfStream) {
        Result result = new Result();
        boolean manifestProvesScope = manifestPagesComplete
                && manifestCountsSatisfied
                && manifestLearnerCount != null
                && localLearnerCount >= manifestLearnerCount;
        if (!manifestProvesScope) return result;
        if ("admin".equals(role) || "super_admin".equals(role)) {
            result.streamComplete = true;
            result.gradeComplete = true;
        } else if ("teacher".equals(role) && classTeacherOfStream) {
            result.streamComplete = true;
        }
        return result;
    }

    /**
     * True only when the selected year is proved to be the active
     * year: the school profile's activeYearId when present (it wins
     * over a stale isCurrent flag), otherwise the year row's own
     * isCurrent marker. Unknown is not active.
     */
    public static boolean isActiveYear(String periodYearId,
                                       String profileActiveYearId,
                                       boolean yearMarkedCurrent) {
        if (periodYearId == null || periodYearId.trim().isEmpty()) {
            return false;
        }
        if (profileActiveYearId != null
                && !profileActiveYearId.trim().isEmpty()) {
            return periodYearId.equals(profileActiveYearId);
        }
        return yearMarkedCurrent;
    }

    /**
     * Exact class-teacher gate for one report target. Every part
     * must match: kind, grade, stream, and the target year must be
     * the proved active year (assignments have no year of their
     * own). A null grade/stream on the assignment proves nothing.
     */
    public static boolean isExactClassTeacherAssignment(
            String kind, String assignmentGradeId,
            String assignmentStreamId, String targetGradeId,
            String targetStreamId, boolean targetYearIsActiveYear) {
        if (!targetYearIsActiveYear) return false;
        if (!"class_teacher".equals(kind) && !"class".equals(kind)) {
            return false;
        }
        return targetGradeId != null && !targetGradeId.trim().isEmpty()
                && targetGradeId.equals(assignmentGradeId)
                && targetStreamId != null && !targetStreamId.trim().isEmpty()
                && targetStreamId.equals(assignmentStreamId);
    }

    /**
     * Resolve a learner's grade/stream for the selected year.
     * Returns {@code [gradeId, streamId]}, or null when it cannot
     * be proved: a synced placement for that year wins; the
     * learner's current class is used only for the proved active
     * year. A historical year with no placement never silently
     * falls back to the current class.
     */
    public static String[] resolvePlacement(
            String placementGradeId, String placementStreamId,
            String currentGradeId, String currentStreamId,
            boolean selectedYearIsActiveYear) {
        if (placementGradeId != null && !placementGradeId.trim().isEmpty()
                && placementStreamId != null
                && !placementStreamId.trim().isEmpty()) {
            return new String[]{placementGradeId, placementStreamId};
        }
        if (!selectedYearIsActiveYear) return null;
        if (currentGradeId == null || currentGradeId.trim().isEmpty()
                || currentStreamId == null
                || currentStreamId.trim().isEmpty()) {
            return null;
        }
        return new String[]{currentGradeId, currentStreamId};
    }
}
