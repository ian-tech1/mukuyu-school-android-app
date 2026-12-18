package com.mukuyujuniorschool.portal.attendance;

import java.util.List;

/**
 * Phase 2 attendance reporting. Verified rule: attendance is reported
 * as a fraction only - there is NO attendance percentage anywhere in
 * the school system, and this code must never invent one. Statuses are
 * the supported set present/absent/late/excused. "Attended" counts
 * present + late. Pure logic, unit-tested.
 */
public final class AttendanceCalculator {
    public static final String PRESENT = "present";
    public static final String ABSENT = "absent";
    public static final String LATE = "late";
    public static final String EXCUSED = "excused";
    public static final String[] STATUSES = {PRESENT, ABSENT, LATE, EXCUSED};

    private AttendanceCalculator() { }

    public static boolean isSupported(String status) {
        for (String supported : STATUSES) {
            if (supported.equals(status)) return true;
        }
        return false;
    }

    public static final class Summary {
        public int present;
        public int absent;
        public int late;
        public int excused;
        public int marked() { return present + absent + late + excused; }
        public int attended() { return present + late; }
        /** Fraction only, e.g. "18/20 attended". Never a percentage. */
        public String fractionLine() {
            return attended() + "/" + marked() + " attended";
        }
        public String breakdownLine() {
            return present + " present \u00b7 " + late + " late \u00b7 "
                    + absent + " absent \u00b7 " + excused + " excused";
        }
    }

    public static Summary summarise(List<String> statuses) {
        Summary summary = new Summary();
        for (String status : statuses) {
            if (PRESENT.equals(status)) summary.present++;
            else if (ABSENT.equals(status)) summary.absent++;
            else if (LATE.equals(status)) summary.late++;
            else if (EXCUSED.equals(status)) summary.excused++;
            // Unknown/unmarked rows are not counted as anything.
        }
        return summary;
    }

    /** Next status when tapping a register row; starts at present. */
    public static String nextStatus(String current) {
        for (int i = 0; i < STATUSES.length; i++) {
            if (STATUSES[i].equals(current)) {
                return STATUSES[(i + 1) % STATUSES.length];
            }
        }
        return PRESENT;
    }
}
