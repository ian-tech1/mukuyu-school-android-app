package com.mukuyujuniorschool.portal.marks;


import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Phase 2 marks calculations, verified formulae (tranche 1 tests):
 * missing marks are excluded, never counted as zero; seeded grading
 * bands EE1 90, EE2 75, ME1 58, ME2 41, AE1 31, AE2 21, BE1 11, BE2 1
 * (band = highest minimum the score reaches; below 1 has no band).
 * Totals/averages are over recorded marks only. Positions use
 * competition ranking (1, 2, 2, 4) on average; learners with no recorded
 * marks are unranked, never last-with-zero. Pure logic, unit-tested
 * with worked examples.
 */
public final class MarksCalculator {
    public static final class Band {
        public final String code;
        public final double minScore;
        public Band(String code, double minScore) {
            this.code = code;
            this.minScore = minScore;
        }
    }

    public static final List<Band> SEEDED_BANDS = seeded();

    private static List<Band> seeded() {
        List<Band> bands = new ArrayList<Band>();
        bands.add(new Band("EE1", 90));
        bands.add(new Band("EE2", 75));
        bands.add(new Band("ME1", 58));
        bands.add(new Band("ME2", 41));
        bands.add(new Band("AE1", 31));
        bands.add(new Band("AE2", 21));
        bands.add(new Band("BE1", 11));
        bands.add(new Band("BE2", 1));
        return Collections.unmodifiableList(bands);
    }

    /** Band code for a recorded score; below lowest band still gets lowest. */
    public static String gradeFor(Double score, List<Band> bands) {
        if (score == null || score.isNaN() || score < 0) return null;
        Band best = null;
        Band lowest = null;
        for (Band band : bands) {
            if (lowest == null || band.minScore < lowest.minScore) lowest = band;
            if (score >= band.minScore
                    && (best == null || band.minScore > best.minScore)) best = band;
        }
        Band chosen = best == null ? lowest : best;
        return chosen == null ? null : chosen.code;
    }

    public static final class LearnerResult {
        public String learnerId;
        public String fullName;
        public int recordedCount;
        public double total;
        /** Average over recorded marks only; null when none recorded. */
        public Double average;
        public String grade;
        /** Competition position on total marks; 0 when unranked (no marks). */
        public int position;
    }

    /** scores may contain nulls (missing); nulls are excluded, never zero. */
    public static LearnerResult result(String learnerId, String fullName,
                                       List<Double> scores, List<Band> bands) {
        LearnerResult result = new LearnerResult();
        result.learnerId = learnerId;
        result.fullName = fullName;
        double total = 0;
        int count = 0;
        for (Double score : scores) {
            if (score == null) continue;
            total += score;
            count++;
        }
        result.recordedCount = count;
        result.total = total;
        result.average = count == 0 ? null : total / count;
        result.grade = gradeFor(result.average, bands);
        return result;
    }

    /**
     * Assign competition positions by total marks (descending) and return a
     * merit list: ranked learners first (position, then name), unranked
     * learners last by name with position 0.
     */
    public static List<LearnerResult> rank(List<LearnerResult> results) {
        List<LearnerResult> ranked = new ArrayList<LearnerResult>();
        List<LearnerResult> unranked = new ArrayList<LearnerResult>();
        for (LearnerResult result : results) {
            if (result.average == null) {
                result.position = 0;
                unranked.add(result);
            } else {
                ranked.add(result);
            }
        }
        Collections.sort(ranked, new Comparator<LearnerResult>() {
            @Override public int compare(LearnerResult a, LearnerResult b) {
                int byTotal = Double.compare(b.total, a.total);
                if (byTotal != 0) return byTotal;
                return String.valueOf(a.fullName).compareTo(String.valueOf(b.fullName));
            }
        });
        int position = 0;
        Double previousTotal = null;
        for (int i = 0; i < ranked.size(); i++) {
            LearnerResult current = ranked.get(i);
            if (previousTotal == null
                    || Double.compare(current.total, previousTotal) != 0) {
                position = i + 1;
                previousTotal = current.total;
            }
            current.position = position;
        }
        Collections.sort(unranked, new Comparator<LearnerResult>() {
            @Override public int compare(LearnerResult a, LearnerResult b) {
                return String.valueOf(a.fullName).compareTo(String.valueOf(b.fullName));
            }
        });
        List<LearnerResult> merit = new ArrayList<LearnerResult>(ranked);
        merit.addAll(unranked);
        return merit;
    }

    /** Class average over learners who have at least one recorded mark. */
    public static Double classAverage(List<LearnerResult> results) {
        double total = 0;
        int count = 0;
        for (LearnerResult result : results) {
            if (result.average == null) continue;
            total += result.average;
            count++;
        }
        return count == 0 ? null : total / count;
    }

    /**
     * Parse one sheet cell: blank = missing (null), else a 0-100
     * percentage or the portal obtained/maximum form (30/70, 45/80),
     * converted to a percentage. Obtained above the maximum, a zero
     * or negative maximum, and non-finite values are rejected; a
     * recorded 0 stays 0 and is never confused with missing.
     */
    public static Double parseScore(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        String trimmed = text.trim();
        int slash = trimmed.indexOf('/');
        if (slash >= 0) {
            String obtainedText = trimmed.substring(0, slash).trim();
            String maximumText = trimmed.substring(slash + 1).trim();
            double obtained;
            double maximum;
            try {
                obtained = Double.parseDouble(obtainedText);
                maximum = Double.parseDouble(maximumText);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "\"" + trimmed + "\" is not a valid mark. Enter a "
                                + "percentage from 0 to 100, or obtained/"
                                + "maximum such as 30/70, or leave it blank.");
            }
            if (!isFinite(obtained) || !isFinite(maximum)
                    || maximum <= 0 || obtained < 0 || obtained > maximum) {
                throw new IllegalArgumentException(
                        "Mark " + trimmed + " is outside its maximum. "
                                + "Obtained cannot be below 0 or above "
                                + "the maximum.");
            }
            return obtained * 100.0 / maximum;
        }
        double value;
        try {
            value = Double.parseDouble(trimmed);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "\"" + trimmed + "\" is not a number. Enter a mark from 0 to 100, or leave it blank.");
        }
        if (!isFinite(value) || value < 0 || value > 100) {
            throw new IllegalArgumentException(
                    "Mark " + trimmed + " is outside 0 to 100.");
        }
        return value;
    }

    private static boolean isFinite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }
}
