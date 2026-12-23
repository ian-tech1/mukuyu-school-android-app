package com.mukuyujuniorschool.portal;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Read-only view model for the approved offline snapshot.  This class contains
 * no Android UI or database code so the parity rules can be tested on the JVM.
 */
public final class NativeWorkspaceAnalytics {
    public static final class Period {
        public final String yearId;
        public final String termId;
        public final String yearName;
        public final String termName;
        Period(String yearId, String termId, String yearName, String termName) {
            this.yearId = yearId; this.termId = termId; this.yearName = yearName; this.termName = termName;
        }
        @Override public String toString() { return yearName + " · " + termName; }
    }

    public static final class LearnerSummary {
        public final String id;
        public final String name;
        public final int roll;
        public final String gradeId;
        public final String streamId;
        public final double mean;
        public final int scoredSubjects;
        public final int totalSubjects;
        public final String level;
        public final int position;
        public final int outOf;
        LearnerSummary(String id, String name, int roll, String gradeId, String streamId,
                       double mean, int scoredSubjects, int totalSubjects, String level,
                       int position, int outOf) {
            this.id=id; this.name=name; this.roll=roll; this.gradeId=gradeId; this.streamId=streamId;
            this.mean=mean; this.scoredSubjects=scoredSubjects; this.totalSubjects=totalSubjects;
            this.level=level; this.position=position; this.outOf=outOf;
        }
    }

    public static final class Analysis {
        public final int learners;
        public final int marks;
        public final int possibleMarks;
        public final double coverage;
        public final Double classMean;
        public final int passCount;
        public final int riskCount;
        public final Map<String, Integer> bands;
        Analysis(int learners, int marks, int possibleMarks, double coverage, Double classMean,
                 int passCount, int riskCount, Map<String, Integer> bands) {
            this.learners=learners; this.marks=marks; this.possibleMarks=possibleMarks;
            this.coverage=coverage; this.classMean=classMean; this.passCount=passCount;
            this.riskCount=riskCount; this.bands=bands;
        }
    }

    private final JSONObject snapshot;
    private final JSONObject workspace;
    private final JSONObject me;
    private final String role;
    private final String actorLearnerId;
    private final Set<String> allowedLearners = new HashSet<>();

    public NativeWorkspaceAnalytics(JSONObject snapshot, JSONObject workspace) {
        this.snapshot = snapshot == null ? new JSONObject() : snapshot;
        this.workspace = workspace == null ? new JSONObject() : workspace;
        this.me = this.workspace.optJSONObject("me") == null ? new JSONObject() : this.workspace.optJSONObject("me");
        this.role = me.optString("role", "");
        this.actorLearnerId = me.optString("learnerId", "");
        if ("student".equals(role) && !actorLearnerId.isEmpty()) allowedLearners.add(actorLearnerId);
        if ("parent".equals(role)) {
            JSONArray children = this.workspace.optJSONArray("childIds");
            if (children != null) for (int i=0; i<children.length(); i++) allowedLearners.add(children.optString(i));
        }
    }

    public String role() { return role; }
    public boolean isFamilyScoped() { return "student".equals(role) || "parent".equals(role); }

    public List<Period> periods() {
        List<JSONObject> years = rows("academicYears");
        List<JSONObject> terms = rows("terms");
        sortByNumber(years, "sort"); sortByNumber(terms, "sort");
        List<Period> result = new ArrayList<>();
        for (JSONObject year : years) for (JSONObject term : terms)
            result.add(new Period(year.optString("id"), term.optString("id"), year.optString("name"), term.optString("name")));
        return result;
    }

    public String activeYearId() {
        JSONObject profile = workspace.optJSONObject("profile");
        String value = profile == null ? "" : profile.optString("activeYearId", "");
        if (!value.isEmpty()) return value;
        List<JSONObject> years = rows("academicYears");
        return years.isEmpty() ? "" : years.get(0).optString("id");
    }

    public List<LearnerSummary> learnerSummaries(String yearId, String termId, String gradeId, String streamId) {
        List<JSONObject> learners = effectiveLearners(yearId);
        List<JSONObject> subjects = rows("subjects");
        List<JSONObject> exams = rows("exams");
        List<JSONObject> bands = rows("gradingBands");
        List<LearnerSummary> result = new ArrayList<>();
        for (JSONObject learner : learners) {
            String id=learner.optString("id");
            String grade=learner.optString("gradeId"); String stream=learner.optString("streamId");
            if (!gradeId.isEmpty() && !gradeId.equals(grade)) continue;
            if (!streamId.isEmpty() && !streamId.equals(stream)) continue;
            List<Double> scores = new ArrayList<>();
            for (JSONObject subject : subjects) {
                List<Double> subjectScores = new ArrayList<>();
                for (JSONObject exam : exams) {
                    JSONObject mark = findMark(id, subject.optString("id"), exam.optString("id"), yearId, termId);
                    if (mark != null && isRecorded(mark)) subjectScores.add(mark.optDouble("score"));
                }
                if (!subjectScores.isEmpty()) scores.add(mean(subjectScores));
            }
            double learnerMean = scores.isEmpty() ? Double.NaN : mean(scores);
            result.add(new LearnerSummary(id, learner.optString("fullName"), learner.optInt("roll"), grade, stream,
                    learnerMean, scores.size(), subjects.size(), bandCode(learnerMean, bands), 0, 0));
        }
        Collections.sort(result, new Comparator<LearnerSummary>() {
            @Override public int compare(LearnerSummary a, LearnerSummary b) {
                // Double.compare ranks NaN above every score, which would
                // put unscored learners first; they must rank last.
                boolean aUnscored = Double.isNaN(a.mean);
                boolean bUnscored = Double.isNaN(b.mean);
                if (aUnscored != bUnscored) return aUnscored ? 1 : -1;
                if (!aUnscored && Double.compare(b.mean, a.mean) != 0) {
                    return Double.compare(b.mean, a.mean);
                }
                return Integer.compare(a.roll, b.roll);
            }
        });
        List<LearnerSummary> ranked = new ArrayList<>();
        double last=Double.NaN; int position=0;
        for (int i=0; i<result.size(); i++) {
            LearnerSummary row=result.get(i);
            if (Double.isNaN(row.mean)) position=0;
            else if (Double.compare(row.mean,last)!=0) { position=i+1; last=row.mean; }
            ranked.add(new LearnerSummary(row.id,row.name,row.roll,row.gradeId,row.streamId,row.mean,
                    row.scoredSubjects,row.totalSubjects,row.level, position, result.size()));
        }
        return ranked;
    }

    public Analysis analysis(String yearId, String termId, String gradeId, String streamId) {
        List<LearnerSummary> rows=learnerSummaries(yearId,termId,gradeId,streamId);
        int marks=0, possible=0, pass=0, risk=0; double total=0; int means=0;
        Map<String,Integer> bands=new HashMap<>();
        for (LearnerSummary row: rows) {
            possible += row.totalSubjects;
            marks += row.scoredSubjects;
            if (!Double.isNaN(row.mean)) { total+=row.mean; means++; if (row.mean>=50) pass++; if (row.mean<50) risk++; }
            String level=row.level==null ? "Unclassified" : row.level;
            bands.put(level, bands.containsKey(level) ? bands.get(level)+1 : 1);
        }
        return new Analysis(rows.size(), marks, possible, possible==0 ? 0 : marks*100.0/possible,
                means==0 ? null : total/means, pass, risk, bands);
    }

    public String reportReadiness(String learnerId, String yearId, String termId) {
        if (learnerId == null || learnerId.isEmpty()) return "Select a learner before generating a report.";
        if (findLearner(learnerId, yearId) == null) return "Learner details are not available for the selected academic year.";
        if (rows("subjects").isEmpty()) return "Subjects are missing from the offline cache.";
        if (rows("exams").isEmpty()) return "Examinations are missing from the offline cache.";
        if (rows("gradingBands").isEmpty()) return "Grading bands are missing from the offline cache.";
        int scored=0;
        for (JSONObject subject: rows("subjects")) for (JSONObject exam: rows("exams"))
            if (findMark(learnerId,subject.optString("id"),exam.optString("id"),yearId,termId)!=null) scored++;
        if (scored==0) return "No marks are cached for this learner, year, and term; the report was not generated.";
        if (rows("dailyAttendance").isEmpty()) return "Attendance is not cached for this account; report generation is blocked to avoid an incomplete report.";
        return "READY";
    }

    public List<String> overviewLines(String yearId, String termId) {
        Analysis a=analysis(yearId,termId,"","");
        List<String> lines=new ArrayList<>();
        lines.add("Encrypted offline workspace · " + a.learners + " learners");
        lines.add("" + a.marks + " of " + a.possibleMarks + " possible subject results recorded (" + format(a.coverage) + "%)");
        lines.add("Class mean: " + (a.classMean==null ? "—" : format(a.classMean)) + " · pass count: " + a.passCount);
        lines.add("Cached periods: " + periods().size() + " · attendance rows: " + rows("dailyAttendance").size());
        return lines;
    }

    public List<String> markListLines(String yearId, String termId, String gradeId, String streamId) {
        List<String> out=new ArrayList<>();
        for (LearnerSummary row: learnerSummaries(yearId,termId,gradeId,streamId))
            out.add(row.roll + ". " + row.name + " · " + (Double.isNaN(row.mean) ? "No marks" : format(row.mean) + "%") + " · " + row.scoredSubjects + "/" + row.totalSubjects + " subjects");
        if (out.isEmpty()) out.add("No learners match the selected year, grade, or stream.");
        return out;
    }

    /**
     * Learner record lines for the Learners tab, from the cached snapshot learners
     * (id, roll, fullName, gender, gradeId, streamId, status, admissionNumber,
     * cohortYear). This is deliberately not a mark list: no scores are shown.
     * The snapshot contract carries no guardian fields and the learner publicCode
     * is a report-access credential, so neither is rendered here. Family scope
     * (parent/student) is applied by effectiveLearners, exactly as for summaries,
     * so this read path never widens who can see which learners.
     */
    public List<String> learnerRecordLines(String yearId, String gradeId, String streamId, String query) {
        List<JSONObject> learners = effectiveLearners(yearId == null ? "" : yearId);
        Map<String, String> gradeNames = nameMap("grades");
        Map<String, String> streamNames = nameMap("streams");
        String needle = query == null ? "" : query.trim().toLowerCase(java.util.Locale.US);
        List<JSONObject> matched = new ArrayList<>();
        for (JSONObject learner : learners) {
            String grade = learner.optString("gradeId");
            String stream = learner.optString("streamId");
            if (gradeId != null && !gradeId.isEmpty() && !gradeId.equals(grade)) continue;
            if (streamId != null && !streamId.isEmpty() && !streamId.equals(stream)) continue;
            if (!needle.isEmpty() && !learnerSearchText(learner, gradeNames, streamNames).contains(needle)) continue;
            matched.add(learner);
        }
        Collections.sort(matched, new Comparator<JSONObject>() {
            @Override public int compare(JSONObject a, JSONObject b) {
                int byRoll = Integer.compare(a.optInt("roll"), b.optInt("roll"));
                if (byRoll != 0) return byRoll;
                return a.optString("fullName").compareToIgnoreCase(b.optString("fullName"));
            }
        });
        List<String> out = new ArrayList<>();
        for (JSONObject learner : matched) out.add(learnerRecordLine(learner, gradeNames, streamNames));
        if (out.isEmpty()) {
            if (learners.isEmpty()) out.add("No learner records are present in the cached offline snapshot. Reconnect and refresh the workspace to download them.");
            else out.add("No cached learner records match the selected grade, stream, or search.");
        }
        return out;
    }

    private String learnerRecordLine(JSONObject learner, Map<String, String> gradeNames, Map<String, String> streamNames) {
        StringBuilder line = new StringBuilder();
        int roll = learner.optInt("roll");
        if (roll > 0) line.append(roll).append(". ");
        String name = learner.optString("fullName").trim();
        line.append(name.isEmpty() ? "Unnamed learner" : name);
        String admission = learner.isNull("admissionNumber") ? "" : learner.optString("admissionNumber").trim();
        line.append(" · Admission: ").append(admission.isEmpty() || "null".equals(admission) ? "not in cached record" : admission);
        String gradeName = gradeNames.get(learner.optString("gradeId"));
        String streamName = streamNames.get(learner.optString("streamId"));
        if (gradeName != null && !gradeName.isEmpty()) line.append(" · ").append(gradeName);
        if (streamName != null && !streamName.isEmpty()) line.append(" / ").append(streamName);
        String gender = learner.optString("gender").trim();
        if (!gender.isEmpty()) line.append(" · ").append(gender);
        String status = learner.optString("status").trim();
        if (!status.isEmpty()) line.append(" · ").append(status);
        String cohort = learner.optString("cohortYear").trim();
        if (!cohort.isEmpty()) line.append(" · Cohort ").append(cohort);
        return line.toString();
    }

    private String learnerSearchText(JSONObject learner, Map<String, String> gradeNames, Map<String, String> streamNames) {
        String admission = learner.isNull("admissionNumber") ? "" : learner.optString("admissionNumber");
        return (learner.optString("fullName") + " " + admission + " " + learner.optInt("roll") + " "
            + gradeNames.get(learner.optString("gradeId")) + " " + streamNames.get(learner.optString("streamId")) + " "
            + learner.optString("gender") + " " + learner.optString("status") + " " + learner.optString("cohortYear"))
            .toLowerCase(java.util.Locale.US);
    }

    private Map<String, String> nameMap(String key) {
        Map<String, String> names = new HashMap<>();
        for (JSONObject row : rows(key)) names.put(row.optString("id"), row.optString("name"));
        return names;
    }

    private List<JSONObject> effectiveLearners(String yearId) {
        List<JSONObject> base=rows("learners");
        List<JSONObject> out=new ArrayList<>();
        JSONArray placements=workspace.optJSONArray("placements");
        for (JSONObject learner: base) {
            String id=learner.optString("id");
            if (isFamilyScoped() && !allowedLearners.contains(id)) continue;
            JSONObject chosen=learner;
            if (placements!=null) for (int i=0;i<placements.length();i++) {
                JSONObject p=placements.optJSONObject(i);
                if (p!=null && id.equals(p.optString("learnerId")) && yearId.equals(p.optString("yearId"))) {
                    chosen=copyWithClass(learner,p.optString("gradeId"),p.optString("streamId")); break;
                }
            }
            out.add(chosen);
        }
        return out;
    }

    private JSONObject copyWithClass(JSONObject row,String grade,String stream) {
        try { return new JSONObject(row.toString()).put("gradeId",grade).put("streamId",stream); } catch(Exception e) { return row; }
    }
    private JSONObject findLearner(String id,String yearId) { for(JSONObject row:effectiveLearners(yearId)) if(id.equals(row.optString("id"))) return row; return null; }
    private JSONObject findMark(String learner,String subject,String exam,String year,String term) {
        for(JSONObject mark: rows("marks")) if(learner.equals(mark.optString("learnerId")) && subject.equals(mark.optString("subjectId")) && exam.equals(mark.optString("examId")) && year.equals(mark.optString("yearId")) && term.equals(mark.optString("termId"))) return mark;
        return null;
    }
    private static boolean isRecorded(JSONObject mark) { String status=mark.optString("status","recorded"); if ("missing".equals(status)||"absent".equals(status)||"excused".equals(status)||"withheld".equals(status)) return false; Object score=mark.opt("score"); return score instanceof Number && !Double.isNaN(((Number)score).doubleValue()) && !Double.isInfinite(((Number)score).doubleValue()); }
    private static double mean(List<Double> values) { double n=0; for(Double value:values) n+=value; return values.isEmpty()?Double.NaN:n/values.size(); }
    private static String format(double value) { return String.format(java.util.Locale.US,"%.2f",value); }
    private static String bandCode(double score,List<JSONObject> bands) { if(Double.isNaN(score)||bands.isEmpty()) return null; JSONObject best=null,lowest=null; for(JSONObject band:bands){ if(lowest==null||band.optDouble("minScore")<lowest.optDouble("minScore")) lowest=band; if(score+1e-9>=band.optDouble("minScore") && (best==null||band.optDouble("minScore")>best.optDouble("minScore"))) best=band; } JSONObject chosen=best==null?lowest:best; return chosen==null?null:chosen.optString("code"); }
    private List<JSONObject> rows(String key) { List<JSONObject> result=new ArrayList<>(); JSONArray array=snapshot.optJSONArray(key); if(array==null)return result; for(int i=0;i<array.length();i++){JSONObject row=array.optJSONObject(i);if(row!=null)result.add(row);} return result; }
    private static void sortByNumber(List<JSONObject> rows,final String key){Collections.sort(rows,new Comparator<JSONObject>(){public int compare(JSONObject a,JSONObject b){return Integer.compare(a.optInt(key),b.optInt(key));}});}
}
