package com.mukuyujuniorschool.portal.reports;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Page order for a whole-class report set. Ordering only reorders
 * the pages rendered; it never changes a mark, average or position
 * (those are computed over the full cohort before ordering).
 * Learners with no recorded marks are never dropped: best-to-lowest
 * puts them last (unranked, not zero), the other orders place them
 * by admission/name like everyone else.
 */
public enum ReportOrder {
    BEST_TO_LOWEST("Best to lowest"),
    ROLL_NUMBER("Roll number"),
    ADMISSION_NUMBER("Admission number"),
    NAME("Name A-Z");

    public final String label;

    ReportOrder(String label) { this.label = label; }

    public static ReportOrder fromLabel(String label) {
        for (ReportOrder order : values()) {
            if (order.label.equals(label)) return order;
        }
        return BEST_TO_LOWEST;
    }

    /** Sorted copy; the input list is not modified. */
    public List<ReportCalculator.LearnerReport> sorted(
            List<ReportCalculator.LearnerReport> reports) {
        List<ReportCalculator.LearnerReport> out =
                new ArrayList<ReportCalculator.LearnerReport>();
        if (reports != null) out.addAll(reports);
        Collections.sort(out, comparator());
        return out;
    }

    private Comparator<ReportCalculator.LearnerReport> comparator() {
        return new Comparator<ReportCalculator.LearnerReport>() {
            @Override public int compare(
                    ReportCalculator.LearnerReport a,
                    ReportCalculator.LearnerReport b) {
                int result;
                switch (ReportOrder.this) {
                    case ROLL_NUMBER:
                        result = compareRoll(a, b);
                        if (result != 0) return result;
                        return compareName(a, b);
                    case ADMISSION_NUMBER:
                        result = compareAdmission(a, b);
                        if (result != 0) return result;
                        return compareName(a, b);
                    case NAME:
                        result = compareName(a, b);
                        if (result != 0) return result;
                        return compareAdmission(a, b);
                    case BEST_TO_LOWEST:
                    default:
                        // Missing average (no recorded marks) is
                        // unranked and goes last, never as zero.
                        if (a.avgMean == null && b.avgMean == null) {
                            result = 0;
                        } else if (a.avgMean == null) {
                            return 1;
                        } else if (b.avgMean == null) {
                            return -1;
                        } else {
                            result = Double.compare(b.avgMean, a.avgMean);
                        }
                        if (result != 0) return result;
                        result = compareName(a, b);
                        if (result != 0) return result;
                        return compareAdmission(a, b);
                }
            }
        };
    }

    private static int compareName(ReportCalculator.LearnerReport a,
                                   ReportCalculator.LearnerReport b) {
        int byName = text(a.learner == null ? null : a.learner.fullName)
                .compareToIgnoreCase(
                        text(b.learner == null ? null : b.learner.fullName));
        if (byName != 0) return byName;
        return text(a.learner == null ? null : a.learner.id)
                .compareTo(text(b.learner == null ? null : b.learner.id));
    }

    private static int compareAdmission(ReportCalculator.LearnerReport a,
                                        ReportCalculator.LearnerReport b) {
        String left = admission(a);
        String right = admission(b);
        // No admission number yet (provisional) sorts after numbered
        // learners instead of jumping to the front as "".
        if (left.isEmpty() && right.isEmpty()) return 0;
        if (left.isEmpty()) return 1;
        if (right.isEmpty()) return -1;
        return compareNatural(left, right);
    }

    /** Portal roll order; unknown roll sorts after numbered learners. */
    private static int compareRoll(ReportCalculator.LearnerReport a,
                                   ReportCalculator.LearnerReport b) {
        Integer left = roll(a);
        Integer right = roll(b);
        if (left == null && right == null) return 0;
        if (left == null) return 1;
        if (right == null) return -1;
        return left.compareTo(right);
    }

    private static Integer roll(ReportCalculator.LearnerReport report) {
        if (report.learner == null || report.learner.roll == null) {
            return null;
        }
        try {
            double value = Double.parseDouble(report.learner.roll.trim());
            return value == Math.floor(value) && value >= 1
                    ? Integer.valueOf((int) value) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String admission(ReportCalculator.LearnerReport report) {
        return report.learner == null ? ""
                : text(report.learner.admissionNumber).trim();
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    /** Numeric-aware compare so 9 sorts before 10 and A9 before A10. */
    static int compareNatural(String left, String right) {
        String a = left.toUpperCase(Locale.UK);
        String b = right.toUpperCase(Locale.UK);
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            char ca = a.charAt(i);
            char cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int startI = i;
                int startJ = j;
                while (i < a.length() && Character.isDigit(a.charAt(i))) i++;
                while (j < b.length() && Character.isDigit(b.charAt(j))) j++;
                String numA = stripLeadingZeros(a.substring(startI, i));
                String numB = stripLeadingZeros(b.substring(startJ, j));
                if (numA.length() != numB.length()) {
                    return numA.length() < numB.length() ? -1 : 1;
                }
                int byNumber = numA.compareTo(numB);
                if (byNumber != 0) return byNumber;
            } else {
                if (ca != cb) return ca < cb ? -1 : 1;
                i++;
                j++;
            }
        }
        if (i < a.length()) return 1;
        if (j < b.length()) return -1;
        return left.compareToIgnoreCase(right);
    }

    private static String stripLeadingZeros(String digits) {
        int i = 0;
        while (i < digits.length() - 1 && digits.charAt(i) == '0') i++;
        return digits.substring(i);
    }
}
