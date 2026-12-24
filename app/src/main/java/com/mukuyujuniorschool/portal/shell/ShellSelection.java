package com.mukuyujuniorschool.portal.shell;

import android.os.Bundle;
import java.util.ArrayList;
import java.util.List;

/**
 * The class/subject/exam/date/learner selection shared by the native
 * marks, attendance, learners and reports surfaces. Ids are the
 * structured-database ids; labels are display copies so headings stay
 * readable after process death before options reload. Pure validation:
 * a surface must state what is missing instead of querying with nulls.
 */
public final class ShellSelection {
    public String gradeId;
    public String gradeLabel;
    public String streamId;
    public String streamLabel;
    public String subjectId;
    public String subjectLabel;
    public String examId;
    public String examLabel;
    public String yearId;
    public String yearLabel;
    public String termId;
    public String termLabel;
    /** yyyy-MM-dd, school timezone (Africa/Nairobi). */
    public String date;
    public String learnerId;
    public String learnerLabel;
    /**
     * True only when the user picked that field; an auto default in
     * the other field still heals to the active period. Split so
     * picking a year cannot lock a stale term (or vice versa).
     */
    public boolean yearExplicit;
    public boolean termExplicit;

    public ShellSelection copy() {
        ShellSelection out = new ShellSelection();
        out.gradeId = gradeId; out.gradeLabel = gradeLabel;
        out.streamId = streamId; out.streamLabel = streamLabel;
        out.subjectId = subjectId; out.subjectLabel = subjectLabel;
        out.examId = examId; out.examLabel = examLabel;
        out.yearId = yearId; out.yearLabel = yearLabel;
        out.termId = termId; out.termLabel = termLabel;
        out.date = date;
        out.learnerId = learnerId; out.learnerLabel = learnerLabel;
        out.yearExplicit = yearExplicit;
        out.termExplicit = termExplicit;
        return out;
    }

    /** Changing grade invalidates stream and learner (class-scoped). */
    public void setGrade(String id, String label) {
        if (!equals(id, gradeId)) {
            streamId = null; streamLabel = null;
            learnerId = null; learnerLabel = null;
        }
        gradeId = id; gradeLabel = label;
    }

    /** Changing stream invalidates the learner pick. */
    public void setStream(String id, String label) {
        if (!equals(id, streamId)) {
            learnerId = null; learnerLabel = null;
        }
        streamId = id; streamLabel = label;
    }

    public List<String> missingForMarks() {
        List<String> missing = new ArrayList<String>();
        if (empty(gradeId)) missing.add("class");
        if (empty(streamId)) missing.add("stream");
        if (empty(subjectId)) missing.add("subject");
        if (empty(examId)) missing.add("exam");
        if (empty(yearId)) missing.add("year");
        if (empty(termId)) missing.add("term");
        return missing;
    }

    public List<String> missingForAttendance() {
        List<String> missing = new ArrayList<String>();
        if (empty(gradeId)) missing.add("class");
        if (empty(streamId)) missing.add("stream");
        if (empty(date)) missing.add("date");
        return missing;
    }

    public List<String> missingForReport() {
        List<String> missing = new ArrayList<String>();
        if (empty(learnerId)) missing.add("learner");
        if (empty(yearId)) missing.add("year");
        if (empty(termId)) missing.add("term");
        if (empty(examId)) missing.add("exam");
        return missing;
    }

    public boolean completeForMarks() { return missingForMarks().isEmpty(); }
    public boolean completeForAttendance() { return missingForAttendance().isEmpty(); }
    public boolean completeForReport() { return missingForReport().isEmpty(); }

    /** e.g. "Grade 7 East · Mathematics · Midterm · Term 1 2026" */
    public String marksTitle() {
        StringBuilder out = new StringBuilder();
        append(out, classLabel());
        append(out, subjectLabel);
        append(out, examLabel);
        String period = join(termLabel, yearLabel);
        append(out, period);
        return out.length() == 0 ? "Enter marks" : out.toString();
    }

    public String attendanceTitle() {
        StringBuilder out = new StringBuilder();
        append(out, classLabel());
        append(out, date);
        return out.length() == 0 ? "Attendance" : "Attendance · " + out;
    }

    public String classLabel() {
        return join(gradeLabel, streamLabel);
    }

    /**
     * Snap each auto/stale field to the school active default,
     * independently; keep an explicit user pick in either field.
     */
    public boolean healPeriod(String defYearId, String defYearLabel,
                              String defTermId, String defTermLabel) {
        boolean changed = false;
        if (!yearExplicit && defYearId != null
                && !defYearId.equals(yearId)) {
            yearId = defYearId; yearLabel = defYearLabel; changed = true;
        }
        if (!termExplicit && defTermId != null
                && !defTermId.equals(termId)) {
            termId = defTermId; termLabel = defTermLabel; changed = true;
        }
        return changed;
    }

    /**
     * An explicit pick whose id is no longer among the synced
     * options (deleted/replaced year or term) must not survive:
     * clear it and its explicit flag so the caller applies the
     * active default instead of binding an adapter to a missing
     * id. Empty options mean "not synced yet" and clear nothing.
     */
    public boolean clearStaleExplicitYear(
            java.util.Collection<String> validYearIds) {
        if (!yearExplicit || yearId == null || validYearIds == null
                || validYearIds.isEmpty()
                || validYearIds.contains(yearId)) {
            return false;
        }
        yearId = null; yearLabel = null; yearExplicit = false;
        return true;
    }

    public boolean clearStaleExplicitTerm(
            java.util.Collection<String> validTermIds) {
        if (!termExplicit || termId == null || validTermIds == null
                || validTermIds.isEmpty()
                || validTermIds.contains(termId)) {
            return false;
        }
        termId = null; termLabel = null; termExplicit = false;
        return true;
    }

    /**
     * Heal an explicit-but-stale period (an old build's spinner
     * auto-pick persisted as "explicit", e.g. 1990/Term 1, or the
     * current year with Term 1 while marks sit in Term 3): when
     * the selected period has no recorded marks, the resolved
     * default period does, and the selected period is not after
     * the default, drop the explicit flag of each field that
     * differs from the default so the caller applies the default.
     * A deliberately picked later period (entering new marks) and
     * a period that has marks are kept. Labels order the periods
     * ("2026", "Term 3"); ids alone carry no order.
     */
    public boolean healExplicitPeriodToDefault(
            java.util.Set<String> markPeriodKeys,
            String defYearId, String defYearLabel,
            String defTermId, String defTermLabel) {
        if (markPeriodKeys == null || yearId == null || termId == null
                || defYearId == null || defTermId == null) {
            return false;
        }
        if (yearId.equals(defYearId) && termId.equals(defTermId)) {
            return false;
        }
        if (markPeriodKeys.contains(periodKey(yearId, termId))
                || !markPeriodKeys.contains(
                        periodKey(defYearId, defTermId))) {
            return false;
        }
        int byYear = String.valueOf(yearLabel)
                .compareTo(String.valueOf(defYearLabel));
        if (byYear > 0) return false;
        if (byYear == 0 && String.valueOf(termLabel)
                .compareTo(String.valueOf(defTermLabel)) > 0) {
            return false;
        }
        boolean changed = false;
        if (!yearId.equals(defYearId) && yearExplicit) {
            yearExplicit = false; changed = true;
        }
        if (!termId.equals(defTermId) && termExplicit) {
            termExplicit = false; changed = true;
        }
        return changed;
    }

    private static String periodKey(String yearId, String termId) {
        return String.valueOf(yearId) + "\u0000"
                + String.valueOf(termId);
    }

    /**
     * Clear a persisted pick whose id is no longer among the
     * synced options (deleted/replaced grade, subject, exam or
     * stream). Without this the spinner visually shows the first
     * option while queries keep binding to the stale id and every
     * sheet/roster opens empty. Empty options mean "not synced
     * yet" and clear nothing. Returns true when cleared.
     */
    public boolean clearStaleGrade(
            java.util.Collection<String> validGradeIds) {
        if (gradeId == null || validGradeIds == null
                || validGradeIds.isEmpty()
                || validGradeIds.contains(gradeId)) {
            return false;
        }
        setGrade(null, null);
        return true;
    }

    public boolean clearStaleStream(
            java.util.Collection<String> validStreamIds) {
        if (streamId == null || validStreamIds == null
                || validStreamIds.isEmpty()
                || validStreamIds.contains(streamId)) {
            return false;
        }
        setStream(null, null);
        return true;
    }

    public boolean clearStaleSubject(
            java.util.Collection<String> validSubjectIds) {
        if (subjectId == null || validSubjectIds == null
                || validSubjectIds.isEmpty()
                || validSubjectIds.contains(subjectId)) {
            return false;
        }
        subjectId = null; subjectLabel = null;
        return true;
    }

    public boolean clearStaleExam(
            java.util.Collection<String> validExamIds) {
        if (examId == null || validExamIds == null
                || validExamIds.isEmpty()
                || validExamIds.contains(examId)) {
            return false;
        }
        examId = null; examLabel = null;
        return true;
    }

    /**
     * True when both selections name the same marks sheet
     * (year/term/exam/grade/stream/subject). A sheet on screen
     * belongs to the selection it was loaded for; saving its
     * entries under a different live selection would write marks
     * into the wrong subject/exam.
     */
    public boolean sameMarksScope(ShellSelection other) {
        return other != null
                && equals(yearId, other.yearId)
                && equals(termId, other.termId)
                && equals(examId, other.examId)
                && equals(gradeId, other.gradeId)
                && equals(streamId, other.streamId)
                && equals(subjectId, other.subjectId);
    }

    public void writeTo(Bundle bundle, String prefix) {
        bundle.putString(prefix + "gradeId", gradeId);
        bundle.putString(prefix + "gradeLabel", gradeLabel);
        bundle.putString(prefix + "streamId", streamId);
        bundle.putString(prefix + "streamLabel", streamLabel);
        bundle.putString(prefix + "subjectId", subjectId);
        bundle.putString(prefix + "subjectLabel", subjectLabel);
        bundle.putString(prefix + "examId", examId);
        bundle.putString(prefix + "examLabel", examLabel);
        bundle.putString(prefix + "yearId", yearId);
        bundle.putString(prefix + "yearLabel", yearLabel);
        bundle.putString(prefix + "termId", termId);
        bundle.putString(prefix + "termLabel", termLabel);
        bundle.putString(prefix + "date", date);
        bundle.putString(prefix + "learnerId", learnerId);
        bundle.putString(prefix + "learnerLabel", learnerLabel);
        bundle.putBoolean(prefix + "yearExplicit", yearExplicit);
        bundle.putBoolean(prefix + "termExplicit", termExplicit);
    }

    public static ShellSelection readFrom(Bundle bundle, String prefix) {
        ShellSelection out = new ShellSelection();
        if (bundle == null) return out;
        out.gradeId = bundle.getString(prefix + "gradeId");
        out.gradeLabel = bundle.getString(prefix + "gradeLabel");
        out.streamId = bundle.getString(prefix + "streamId");
        out.streamLabel = bundle.getString(prefix + "streamLabel");
        out.subjectId = bundle.getString(prefix + "subjectId");
        out.subjectLabel = bundle.getString(prefix + "subjectLabel");
        out.examId = bundle.getString(prefix + "examId");
        out.examLabel = bundle.getString(prefix + "examLabel");
        out.yearId = bundle.getString(prefix + "yearId");
        out.yearLabel = bundle.getString(prefix + "yearLabel");
        out.termId = bundle.getString(prefix + "termId");
        out.termLabel = bundle.getString(prefix + "termLabel");
        out.date = bundle.getString(prefix + "date");
        out.learnerId = bundle.getString(prefix + "learnerId");
        out.learnerLabel = bundle.getString(prefix + "learnerLabel");
        // Legacy single "periodExplicit" is deliberately ignored:
        // it cannot say which field the user picked, so both heal
        // to the active period once and are then re-saved split.
        out.yearExplicit = bundle.getBoolean(prefix + "yearExplicit", false);
        out.termExplicit = bundle.getBoolean(prefix + "termExplicit", false);
        return out;
    }

    static boolean empty(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static boolean equals(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private static String join(String a, String b) {
        if (empty(a)) return empty(b) ? null : b;
        return empty(b) ? a : a + " " + b;
    }

    private static void append(StringBuilder out, String part) {
        if (empty(part)) return;
        if (out.length() > 0) out.append(" · ");
        out.append(part);
    }
}
