package com.mukuyujuniorschool.portal.parity;

import com.mukuyujuniorschool.portal.marks.MarksCalculator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure calculations for the native parity screens (Analysis, Mark
 * lists, Students progress, My results). Same verified rules as the
 * portal and {@link MarksCalculator}: missing marks are excluded,
 * never counted as zero; means are over recorded marks only; a group
 * with no recorded marks has a null mean, never 0. No Android or Room
 * types here so every rule is unit-tested on the JVM.
 */
public final class ParityAnalytics {
    private ParityAnalytics() { }

    /** One recorded (or missing) score with its grouping keys. */
    public static final class Score {
        public String learnerId;
        public String learnerName;
        public String subjectId;
        public String subjectName;
        public String gradeId;
        public String gradeName;
        public String streamId;
        public String streamName;
        public String gender;
        public String periodLabel;
        /** Null = missing, excluded from every mean. */
        public Double value;

        public Score(String learnerId, String subjectId, Double value) {
            this.learnerId = learnerId;
            this.subjectId = subjectId;
            this.value = value;
        }
    }

    /** A named group mean; mean is null when nothing was recorded. */
    public static final class GroupMean {
        public String key;
        public String label;
        public int recorded;
        public Double mean;

        public GroupMean(String key, String label) {
            this.key = key;
            this.label = label;
        }
    }

    /** Mean over recorded scores only; null when none recorded. */
    public static Double mean(List<Double> values) {
        double total = 0;
        int count = 0;
        if (values != null) {
            for (Double value : values) {
                if (value == null) continue;
                total += value;
                count++;
            }
        }
        return count == 0 ? null : total / count;
    }

    public static int recordedCount(List<Score> scores) {
        int count = 0;
        if (scores != null) {
            for (Score score : scores) if (score.value != null) count++;
        }
        return count;
    }

    /** Group means keyed by subject, best mean first, unrecorded last. */
    public static List<GroupMean> subjectMeans(List<Score> scores) {
        Map<String, GroupMean> groups = new LinkedHashMap<String, GroupMean>();
        Map<String, Double> totals = new LinkedHashMap<String, Double>();
        if (scores != null) {
            for (Score score : scores) {
                String key = score.subjectId == null ? "" : score.subjectId;
                GroupMean group = groups.get(key);
                if (group == null) {
                    group = new GroupMean(key, score.subjectName);
                    groups.put(key, group);
                    totals.put(key, 0.0);
                }
                if (score.value != null) {
                    group.recorded++;
                    totals.put(key, totals.get(key) + score.value);
                }
            }
        }
        return finish(groups, totals, true);
    }

    /** Group means keyed by grade, best mean first. */
    public static List<GroupMean> gradeMeans(List<Score> scores) {
        Map<String, GroupMean> groups = new LinkedHashMap<String, GroupMean>();
        Map<String, Double> totals = new LinkedHashMap<String, Double>();
        if (scores != null) {
            for (Score score : scores) {
                String key = score.gradeId == null ? "" : score.gradeId;
                GroupMean group = groups.get(key);
                if (group == null) {
                    group = new GroupMean(key, score.gradeName);
                    groups.put(key, group);
                    totals.put(key, 0.0);
                }
                if (score.value != null) {
                    group.recorded++;
                    totals.put(key, totals.get(key) + score.value);
                }
            }
        }
        return finish(groups, totals, true);
    }

    /** Group means keyed by stream (grade + stream), best mean first. */
    public static List<GroupMean> streamMeans(List<Score> scores) {
        Map<String, GroupMean> groups = new LinkedHashMap<String, GroupMean>();
        Map<String, Double> totals = new LinkedHashMap<String, Double>();
        if (scores != null) {
            for (Score score : scores) {
                String key = (score.gradeId == null ? "" : score.gradeId)
                        + "|" + (score.streamId == null ? "" : score.streamId);
                GroupMean group = groups.get(key);
                if (group == null) {
                    String label = score.gradeName == null ? "" : score.gradeName;
                    if (score.streamName != null && !score.streamName.isEmpty()) {
                        label = label.isEmpty() ? score.streamName
                                : label + " " + score.streamName;
                    }
                    group = new GroupMean(key, label.isEmpty() ? "Stream" : label);
                    groups.put(key, group);
                    totals.put(key, 0.0);
                }
                if (score.value != null) {
                    group.recorded++;
                    totals.put(key, totals.get(key) + score.value);
                }
            }
        }
        return finish(groups, totals, true);
    }

    /** Group means keyed by gender label as stored (FEMALE/MALE/other). */
    public static List<GroupMean> genderMeans(List<Score> scores) {
        Map<String, GroupMean> groups = new LinkedHashMap<String, GroupMean>();
        Map<String, Double> totals = new LinkedHashMap<String, Double>();
        if (scores != null) {
            for (Score score : scores) {
                String key = genderLabel(score.gender);
                GroupMean group = groups.get(key);
                if (group == null) {
                    group = new GroupMean(key, key);
                    groups.put(key, group);
                    totals.put(key, 0.0);
                }
                if (score.value != null) {
                    group.recorded++;
                    totals.put(key, totals.get(key) + score.value);
                }
            }
        }
        return finish(groups, totals, false);
    }

    /** Period means in first-seen order (progress trend, oldest first
     *  when the caller supplies scores in period order). */
    public static List<GroupMean> periodMeans(List<Score> scores) {
        Map<String, GroupMean> groups = new LinkedHashMap<String, GroupMean>();
        Map<String, Double> totals = new LinkedHashMap<String, Double>();
        if (scores != null) {
            for (Score score : scores) {
                String key = score.periodLabel == null ? "" : score.periodLabel;
                GroupMean group = groups.get(key);
                if (group == null) {
                    group = new GroupMean(key, key);
                    groups.put(key, group);
                    totals.put(key, 0.0);
                }
                if (score.value != null) {
                    group.recorded++;
                    totals.put(key, totals.get(key) + score.value);
                }
            }
        }
        return finish(groups, totals, false);
    }

    private static List<GroupMean> finish(Map<String, GroupMean> groups,
            Map<String, Double> totals, boolean sortByMeanDesc) {
        List<GroupMean> out = new ArrayList<GroupMean>(groups.values());
        for (GroupMean group : out) {
            group.mean = group.recorded == 0 ? null
                    : totals.get(group.key) / group.recorded;
        }
        if (sortByMeanDesc) {
            Collections.sort(out, new Comparator<GroupMean>() {
                @Override public int compare(GroupMean a, GroupMean b) {
                    if (a.mean == null && b.mean == null) {
                        return label(a).compareTo(label(b));
                    }
                    if (a.mean == null) return 1;
                    if (b.mean == null) return -1;
                    int byMean = Double.compare(b.mean, a.mean);
                    return byMean != 0 ? byMean : label(a).compareTo(label(b));
                }
            });
        }
        return out;
    }

    private static String label(GroupMean group) {
        return group.label == null ? "" : group.label;
    }

    /**
     * Learner merit over the supplied scores: one result per learner in
     * {@code learnerNames} (learners with no recorded marks stay
     * unranked, never zero), competition positions on average.
     */
    public static List<MarksCalculator.LearnerResult> merit(
            Map<String, String> learnerNames, List<Score> scores,
            List<MarksCalculator.Band> bands) {
        Map<String, List<Double>> byLearner =
                new LinkedHashMap<String, List<Double>>();
        if (learnerNames != null) {
            for (String id : learnerNames.keySet()) {
                byLearner.put(id, new ArrayList<Double>());
            }
        }
        if (scores != null) {
            for (Score score : scores) {
                List<Double> list = byLearner.get(score.learnerId);
                if (list != null) list.add(score.value);
            }
        }
        List<MarksCalculator.LearnerResult> results =
                new ArrayList<MarksCalculator.LearnerResult>();
        for (Map.Entry<String, List<Double>> entry : byLearner.entrySet()) {
            results.add(MarksCalculator.result(entry.getKey(),
                    learnerNames.get(entry.getKey()), entry.getValue(), bands));
        }
        return MarksCalculator.rank(results);
    }

    /** Count of learner averages per grading band code, band order kept. */
    public static Map<String, Integer> bandDistribution(
            List<MarksCalculator.LearnerResult> results,
            List<MarksCalculator.Band> bands) {
        Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        if (bands != null) {
            for (MarksCalculator.Band band : bands) counts.put(band.code, 0);
        }
        if (results != null) {
            for (MarksCalculator.LearnerResult result : results) {
                if (result.grade == null) continue;
                Integer current = counts.get(result.grade);
                counts.put(result.grade, current == null ? 1 : current + 1);
            }
        }
        return counts;
    }

    /**
     * Learners whose recorded marks cover fewer than every subject:
     * {@code expectedPerLearner} is the subject count for the period.
     */
    public static int incompleteLearners(
            List<MarksCalculator.LearnerResult> results, int expectedPerLearner) {
        if (results == null || expectedPerLearner <= 0) return 0;
        int incomplete = 0;
        for (MarksCalculator.LearnerResult result : results) {
            if (result.recordedCount < expectedPerLearner) incomplete++;
        }
        return incomplete;
    }

    /** Completion percent 0-100; null when nothing was expected. */
    public static Integer completionPercent(int recorded, int expected) {
        if (expected <= 0) return null;
        int percent = (int) Math.round(100.0 * recorded / expected);
        return Math.max(0, Math.min(100, percent));
    }

    /** Attendance as a fraction label, never a percentage. */
    public static String attendanceFraction(int present, int recordedDays) {
        if (recordedDays <= 0) return "No attendance recorded";
        return present + "/" + recordedDays + " days present";
    }

    public static String genderLabel(String gender) {
        if (gender == null) return "Not recorded";
        String value = gender.trim().toUpperCase(Locale.US);
        if ("FEMALE".equals(value) || "F".equals(value)) return "Female";
        if ("MALE".equals(value) || "M".equals(value)) return "Male";
        return value.isEmpty() ? "Not recorded" : gender.trim();
    }

    /** Portal role label for a stored role key. */
    public static String roleLabel(String role) {
        if (role == null || role.trim().isEmpty()) return "Signed in";
        if ("super_admin".equals(role)) return "Super admin";
        String value = role.replace('_', ' ').trim();
        return value.substring(0, 1).toUpperCase(Locale.US) + value.substring(1);
    }

    /** One-decimal score label; em dash for missing, never 0. */
    public static String formatMean(Double value) {
        if (value == null) return "\u2014";
        return String.format(Locale.US, "%.1f", value);
    }

    public static String formatScore(Double value) {
        if (value == null) return "\u2014";
        if (value == Math.floor(value)) {
            return String.format(Locale.US, "%d", value.longValue());
        }
        return String.format(Locale.US, "%.1f", value);
    }
}
