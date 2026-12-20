package com.mukuyujuniorschool.portal.reports;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * KJSEA pathway estimate, op-for-op port of the online
 * pathway-estimates.ts: subject buckets by name, per subject/term
 * averages, grade-recency weighting, score scaled to /75, minimum
 * subjects (arts 1, others 2). Recorded pathway results
 * (learner_pathway_scores) do not sync yet, so offline cards show
 * the estimate exactly as online does when no recorded result exists.
 */
public final class PathwayCalculator {
    private PathwayCalculator() { }

    public static final class Mark {
        public String learnerId;
        public String subjectId;
        public String yearId;
        public String termId;
        public String gradeId;
        public Double score;
        public Mark(String learnerId, String subjectId, String yearId,
                    String termId, String gradeId, Double score) {
            this.learnerId = learnerId;
            this.subjectId = subjectId;
            this.yearId = yearId;
            this.termId = termId;
            this.gradeId = gradeId;
            this.score = score;
        }
    }

    public static final class Subject {
        public String id;
        public String name;
        public String shortName;
        public Subject(String id, String name, String shortName) {
            this.id = id;
            this.name = name;
            this.shortName = shortName;
        }
    }

    public static final class Estimate {
        public boolean estimate = true;
        public Double artsSports;
        public Double socialSciences;
        public Double stem;
        public String coverage = "";
        public final List<String> ranking = new ArrayList<String>();
        public String calculatedAt = "";
    }

    private static final Pattern ARTS =
            Pattern.compile("creative|art|sport|music|drama|performing");
    private static final Pattern STEM = Pattern.compile(
            "mathemat|integrated science|science|pre technical|pretechnical"
                    + "|agriculture|nutrition|computer|ict|technology");
    private static final Pattern SOCIAL = Pattern.compile(
            "english|kiswahili|social studies|religious|christian|islamic"
                    + "|business|humanities");

    private static String normalized(String value) {
        return (value == null ? "" : value).toLowerCase(Locale.ROOT)
                .replace("&", " and ").replaceAll("[^a-z0-9]+", " ").trim();
    }

    private static double recencyWeight(Integer gradeLevel) {
        if (gradeLevel == null) return 1;
        return Math.max(1, Math.min(2, 1 + (gradeLevel - 7) * 0.5));
    }

    /**
     * @param gradeLevels gradeId -> level (may be null values)
     * @param nowIso calculation timestamp label
     */
    public static Estimate estimate(String learnerId, List<Mark> marks,
                                    List<Subject> subjects,
                                    Map<String, Integer> gradeLevels,
                                    String nowIso) {
        List<Mark> relevant = new ArrayList<Mark>();
        if (marks != null) {
            for (Mark mark : marks) {
                if (learnerId.equals(mark.learnerId) && mark.score != null
                        && !mark.score.isNaN() && !mark.score.isInfinite()) {
                    relevant.add(mark);
                }
            }
        }
        if (relevant.isEmpty()) return null;
        Map<String, List<Subject>> buckets =
                new LinkedHashMap<String, List<Subject>>();
        buckets.put("stem", new ArrayList<Subject>());
        buckets.put("socialSciences", new ArrayList<Subject>());
        buckets.put("artsSports", new ArrayList<Subject>());
        Map<String, String> subjectNames = new LinkedHashMap<String, String>();
        if (subjects != null) {
            for (Subject subject : subjects) {
                subjectNames.put(subject.id, subject.name);
                String name = normalized(subject.name + " "
                        + (subject.shortName == null ? "" : subject.shortName));
                if (ARTS.matcher(name).find()) buckets.get("artsSports").add(subject);
                else if (STEM.matcher(name).find()) buckets.get("stem").add(subject);
                else if (SOCIAL.matcher(name).find()) {
                    buckets.get("socialSciences").add(subject);
                }
            }
        }
        Estimate out = new Estimate();
        out.calculatedAt = nowIso == null ? "" : nowIso;
        Set<String> allPeriods = new LinkedHashSet<String>();
        int allAssessments = 0;
        Map<String, Double> values = new LinkedHashMap<String, Double>();
        for (Map.Entry<String, List<Subject>> bucket : buckets.entrySet()) {
            Set<String> subjectIds = new LinkedHashSet<String>();
            for (Subject subject : bucket.getValue()) subjectIds.add(subject.id);
            Map<String, List<Double>> groups =
                    new LinkedHashMap<String, List<Double>>();
            Map<String, Integer> groupGrade = new LinkedHashMap<String, Integer>();
            for (Mark mark : relevant) {
                if (!subjectIds.contains(mark.subjectId)) continue;
                String groupKey = mark.subjectId + "|" + mark.yearId
                        + "|" + mark.termId;
                List<Double> scores = groups.get(groupKey);
                if (scores == null) {
                    scores = new ArrayList<Double>();
                    groups.put(groupKey, scores);
                    groupGrade.put(groupKey, gradeLevels == null ? null
                            : gradeLevels.get(mark.gradeId));
                }
                scores.add(mark.score);
            }
            double weightedSum = 0;
            double totalWeight = 0;
            Set<String> subjectsUsed = new LinkedHashSet<String>();
            Set<String> periods = new LinkedHashSet<String>();
            int assessments = 0;
            for (Map.Entry<String, List<Double>> group : groups.entrySet()) {
                String[] parts = group.getKey().split("\\|", -1);
                double sum = 0;
                for (Double score : group.getValue()) sum += score;
                double average = sum / group.getValue().size();
                double clamped = Math.max(0, Math.min(100, average));
                double weight = recencyWeight(groupGrade.get(group.getKey()));
                weightedSum += clamped * weight;
                totalWeight += weight;
                subjectsUsed.add(parts[0]);
                periods.add(parts[1] + "|" + parts[2]);
                assessments += group.getValue().size();
            }
            allPeriods.addAll(periods);
            allAssessments += assessments;
            int minimum = "artsSports".equals(bucket.getKey()) ? 1 : 2;
            Double value = null;
            if (subjectsUsed.size() >= minimum && totalWeight > 0) {
                double score = weightedSum / totalWeight;
                value = Math.round((score / 100.0 * 75.0) * 10000.0) / 10000.0;
            }
            values.put(bucket.getKey(), value);
        }
        out.stem = values.get("stem");
        out.socialSciences = values.get("socialSciences");
        out.artsSports = values.get("artsSports");
        List<String> ranked = new ArrayList<String>();
        for (Map.Entry<String, Double> entry : values.entrySet()) {
            if (entry.getValue() != null) ranked.add(entry.getKey());
        }
        java.util.Collections.sort(ranked, new java.util.Comparator<String>() {
            @Override public int compare(String a, String b) {
                return Double.compare(values.get(b), values.get(a));
            }
        });
        if (ranked.isEmpty()) return null;
        out.ranking.addAll(ranked);
        Integer minGrade = null;
        Integer maxGrade = null;
        for (Mark mark : relevant) {
            Integer level = gradeLevels == null ? null
                    : gradeLevels.get(mark.gradeId);
            if (level == null) continue;
            if (minGrade == null || level < minGrade) minGrade = level;
            if (maxGrade == null || level > maxGrade) maxGrade = level;
        }
        if (minGrade == null) {
            out.coverage = allPeriods.size() + " assessment period"
                    + (allPeriods.size() == 1 ? "" : "s")
                    + "; grade coverage unavailable";
        } else {
            out.coverage = "Grades " + minGrade + "–" + maxGrade + "; "
                    + allPeriods.size() + " assessment period"
                    + (allPeriods.size() == 1 ? "" : "s") + "; "
                    + allAssessments + " recorded assessments";
        }
        return out;
    }
}
