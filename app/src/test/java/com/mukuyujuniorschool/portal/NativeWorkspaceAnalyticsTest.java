package com.mukuyujuniorschool.portal;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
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
            .put("grades", new JSONArray()).put("streams", new JSONArray()).put("termDates", new JSONArray())
            .put("learners", new JSONArray()
                .put(new JSONObject().put("id","l1").put("roll",1).put("fullName","Alice").put("gender","FEMALE").put("gradeId","g1").put("streamId","st1").put("status","active").put("publicCode","ALICE01").put("admissionNumber",JSONObject.NULL).put("cohortYear","2026"))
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
}
