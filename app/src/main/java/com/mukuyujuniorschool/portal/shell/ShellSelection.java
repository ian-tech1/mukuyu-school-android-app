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
    /** True only when user picked year/term; auto defaults heal to active period. */
    public boolean periodExplicit;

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
        out.periodExplicit = periodExplicit;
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

    /** Snap auto/stale period to school active defaults; keep explicit user pick. */
    public boolean healPeriod(String defYearId,String defYearLabel,String defTermId,String defTermLabel){
        if(periodExplicit) return false; boolean changed=false;
        if(defYearId!=null && !defYearId.equals(yearId)){yearId=defYearId;yearLabel=defYearLabel;changed=true;}
        if(defTermId!=null && !defTermId.equals(termId)){termId=defTermId;termLabel=defTermLabel;changed=true;}
        return changed;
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
        bundle.putBoolean(prefix + "periodExplicit", periodExplicit);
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
        out.periodExplicit = bundle.getBoolean(prefix + "periodExplicit", false);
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
