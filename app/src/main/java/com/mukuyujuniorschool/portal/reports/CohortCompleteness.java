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
 *       class teacher of the stream, for stream positions only.</li>
 * </ul>
 * Parent/student devices never assert completeness: their scope is
 * their own children, so a class position cannot be proved.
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
}
