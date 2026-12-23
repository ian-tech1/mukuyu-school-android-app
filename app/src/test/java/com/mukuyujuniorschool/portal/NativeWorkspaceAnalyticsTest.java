package com.mukuyujuniorschool.portal;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NativeWorkspaceAnalyticsTest {
    private JSONObject snapshot() throws Exception {
        return new JSONObject()
            .put("academicYears", new JSONArray().put(new JSONObject().put("id","y1").put("name","2026").put("sort",1)))
            .put("terms", new JSONArray().put(new JSONObject().put("id","t1").put("name","Term 1").put("sort",1)))
            .put("subjects", new JSONArray().put(new JSONObject().put("id","s1").put("name","Maths").put("shortName","MTH").put("sort",1)))
            .put("exams", new JSONArray().put(new JSONObject().put("id","e1").put("name","CAT 1").put("code","CAT1").put("sort",1)))
            .put("gradingBands", new JSONArray().put(new JSONObject().put("minScore",0).put("code","BE").put("points",1).put("subjectRemark","Needs support").put("headRemark","Needs support").put("classRemark","Needs support"))
                .put(new JSONObject().put("minScore",50).put("code","ME").put("points",2).put("subjectRemark","Meeting").put("headRemark","Meeting").put("classRemark","Meeting")))
            .put("grades", new JSONArray().put(new JSONObject().put("id","g1").put("name","Grade 7").put("level",7).put("reportTitle","Grade 7")))
            .put("streams", new JSONArray().put(new JSONObject().put("id","st1").put("gradeId","g1").put("name","Stream A").put("classTeacherLabel","").put("sort",1))).put("termDates", new JSONArray())
            .put("learners", new JSONArray()
                .put(new JSONObject().put("id","l1").put("roll",1).put("fullName","Alice").put("gender","FEMALE").put("gradeId","g1").put("streamId","st1").put("status","active").put("publicCode","ALICE01").put("admissionNumber","MKS-2026-00042").put("cohortYear","2026"))
                .put(new JSONObject().put("id","l2").put("roll",2).put("fullName","Bob").put("gender","MALE").put("gradeId","g1").put("streamId","st1").put("status","active").put("publicCode","BOB001").put("admissionNumber",JSONObject.NULL).put("cohortYear","2026")))
            .put("dailyAttendance", new JSONArray().put(new JSONObject().put("learnerId","l1").put("attendanceDate","2026-01-01").put("yearId","y1").put("termId","t1").put("gradeId","g1").put("streamId","st1").put("status","present")))
            .put("learnerTermNotes", new JSONArray()).put("marks", new JSONArray()
                .put(new JSONObject().put("learnerId","l1").put("subjectId","s1").put("examId","e1").put("score",60).put("yearId","y1").put("termId","t1").put("gradeId","g1").put("streamId","st1").put("status","recorded"))
                .put(new JSONObject().put("learnerId","l2").put("subjectId","s1").put("examId","e1").put("score",60).put("yearId","y1").put("termId","t1").put("gradeId","g1").put("streamId","st1").put("status","recorded")));
    }

    private JSONObject workspace(String role) throws Exception {
        return new JSONObject().put("me", new JSONObject().put("id","actor").put("role",role).put("learnerId", "student".equals(role) ? "l1" : JSONObject.NULL))
            .put("profile", new JSONObject().put("activeYearId","y1"));
    }

    @Test public void calculatesMeansBandsAndCompetitionRanks() throws Exception {
        NativeWorkspaceAnalytics analytics = new NativeWorkspaceAnalytics(snapshot(), workspace("teacher"));
        List<NativeWorkspaceAnalytics.LearnerSummary> rows=analytics.learnerSummaries("y1","t1","","");
        assertEquals(2, rows.size());
        assertEquals(60.0, rows.get(0).mean, 0.001);
        assertEquals("ME", rows.get(0).level);
        assertEquals(1, rows.get(0).position);
        assertEquals(1, rows.get(1).position); // website uses competition ranking for ties
    }

    @Test public void excludesMissingMarksFromCoverageAndMean() throws Exception {
        JSONObject data=snapshot();
        data.getJSONArray("marks").put(new JSONObject().put("learnerId","l1").put("subjectId","s1").put("examId","e1").put("score",0).put("yearId","other").put("termId","t1").put("gradeId","g1").put("streamId","st1").put("status","missing"));
        NativeWorkspaceAnalytics.Analysis analysis=new NativeWorkspaceAnalytics(data,workspace("teacher")).analysis("y1","t1","","");
        assertEquals(2, analysis.marks);
        assertEquals(100.0, analysis.coverage, 0.001);
    }

    @Test public void unscoredLearnerRanksLastUnranked() throws Exception {
        JSONObject data=snapshot();
        data.getJSONArray("marks").getJSONObject(1).remove("score");
        List<NativeWorkspaceAnalytics.LearnerSummary> rows=new NativeWorkspaceAnalytics(data,workspace("teacher")).learnerSummaries("y1","t1","","");
        assertEquals("l1", rows.get(0).id);
        assertEquals(1, rows.get(0).position);
        assertEquals("l2", rows.get(1).id);
        assertEquals(0, rows.get(1).position);
    }

    @Test public void familyScopeOnlyExposesAuthorizedLearner() throws Exception {
        NativeWorkspaceAnalytics analytics=new NativeWorkspaceAnalytics(snapshot(),workspace("student"));
        List<NativeWorkspaceAnalytics.LearnerSummary> rows=analytics.learnerSummaries("y1","t1","","");
        assertEquals(1, rows.size());
        assertEquals("l1", rows.get(0).id);
    }

    @Test public void reportReadinessExplainsMissingAttendance() throws Exception {
        JSONObject data=snapshot(); data.put("dailyAttendance", new JSONArray());
        String readiness=new NativeWorkspaceAnalytics(data,workspace("teacher")).reportReadiness("l1","y1","t1");
        assertTrue(readiness.contains("Attendance is not cached"));
    }

    @Test public void learnerRecordLinesShowRecordsNotMarkLists() throws Exception {
        NativeWorkspaceAnalytics analytics = new NativeWorkspaceAnalytics(snapshot(), workspace("teacher"));
        List<String> lines = analytics.learnerRecordLines("y1", "", "", "");
        assertEquals(2, lines.size());
        assertTrue(lines.get(0).contains("Alice"));
        assertTrue(lines.get(0).contains("Admission: MKS-2026-00042"));
        assertTrue(lines.get(0).contains("Grade 7 / Stream A"));
        assertTrue(lines.get(0).contains("FEMALE"));
        assertTrue(lines.get(0).contains("active"));
        // Record lines must not be mark-list lines and must not leak the report-access public code.
        assertFalse(lines.get(0).contains("%"));
        assertFalse(lines.get(0).contains("subjects"));
        assertFalse(lines.get(0).contains("ALICE01"));
        assertTrue(lines.get(1).contains("Bob"));
        assertTrue(lines.get(1).contains("Admission: not in cached record"));
    }

    @Test public void learnerRecordLinesSearchAndGradeFilter() throws Exception {
        NativeWorkspaceAnalytics analytics = new NativeWorkspaceAnalytics(snapshot(), workspace("teacher"));
        assertEquals(1, analytics.learnerRecordLines("y1", "", "", "mks-2026").size());
        assertEquals(1, analytics.learnerRecordLines("y1", "", "", "bob").size());
        assertEquals(2, analytics.learnerRecordLines("y1", "g1", "st1", "").size());
        List<String> none = analytics.learnerRecordLines("y1", "other-grade", "", "");
        assertEquals(1, none.size());
        assertTrue(none.get(0).contains("No cached learner records match"));
    }

    @Test public void learnerRecordLinesKeepFamilyScope() throws Exception {
        NativeWorkspaceAnalytics student = new NativeWorkspaceAnalytics(snapshot(), workspace("student"));
        List<String> lines = student.learnerRecordLines("y1", "", "", "");
        assertEquals(1, lines.size());
        assertTrue(lines.get(0).contains("Alice"));
        assertFalse(lines.get(0).contains("Bob"));
    }

    @Test public void learnerRecordLinesEmptyCacheIsHonest() throws Exception {
        JSONObject data = snapshot();
        data.put("learners", new JSONArray());
        List<String> lines = new NativeWorkspaceAnalytics(data, workspace("teacher"))
            .learnerRecordLines("y1", "", "", "");
        assertEquals(1, lines.size());
        assertTrue(lines.get(0).contains("No learner records are present in the cached offline snapshot"));
    }
}
