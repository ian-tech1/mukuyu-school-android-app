package com.mukuyujuniorschool.portal.learners;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Portal Learners header "Year" select, offline edition.
 *
 * <p>Online, Year chooses an academic-year placement: a learner is
 * placed in a grade/stream <em>for a year</em>, and historical
 * placements stay separate. That placement link is not synced to this
 * device: the structured Room schema has {@code academic_years} but
 * no learner-to-year placement entity, and {@code LearnerEntity}
 * carries only the learner's current grade/stream plus
 * {@code cohort_year} (the "Entry cohort" roster column, e.g. the
 * Grade 7-9 entry year). Inventing placements from the current
 * grade/stream would silently misstate history, so the offline Year
 * select filters by the one year value actually saved on the device:
 * the entry cohort year. The view labels it as such (content
 * description and roster count line) instead of pretending it is the
 * portal placement filter. True year placements remain online-only,
 * like destination-year promotion/bulk placement.
 *
 * <p>Pure logic, no Android types, so it is unit-tested directly.
 */
public final class LearnerYearFilter {
    /** Default select entry: no year filtering. */
    public static final String ALL_YEARS = "All years";
    /** Entry for learners whose cohort year is not saved on device. */
    public static final String NO_COHORT_YEAR = "No cohort year";

    private LearnerYearFilter() { }

    /**
     * Select entries for the roster currently on device: "All years",
     * then each distinct entry cohort year, newest first, then
     * "No cohort year" if any learner has none saved. Derived from
     * the loaded summaries so the select never offers a year that
     * matches nobody, and a year disappears when its last learner
     * leaves the roster.
     */
    public static List<String> options(
            List<LearnerRepository.Summary> summaries) {
        Set<String> years = new LinkedHashSet<String>();
        boolean anyBlank = false;
        if (summaries != null) {
            for (LearnerRepository.Summary summary : summaries) {
                String year = cohortYear(summary);
                if (year == null) anyBlank = true;
                else years.add(year);
            }
        }
        List<String> sorted = new ArrayList<String>(years);
        Collections.sort(sorted, new Comparator<String>() {
            @Override public int compare(String a, String b) {
                // Newest first; non-numeric values (should not occur,
                // cohort years are calendar years) sort after numbers.
                Integer ai = parseYear(a);
                Integer bi = parseYear(b);
                if (ai != null && bi != null) return bi.compareTo(ai);
                if (ai != null) return -1;
                if (bi != null) return 1;
                return b.compareToIgnoreCase(a);
            }
        });
        List<String> out = new ArrayList<String>();
        out.add(ALL_YEARS);
        out.addAll(sorted);
        if (anyBlank) out.add(NO_COHORT_YEAR);
        return out;
    }

    /** True when the summary passes the selected Year entry. */
    public static boolean matches(LearnerRepository.Summary summary,
                                  String selected) {
        return matchesCohort(summary == null ? null : summary.cohortYear,
                selected);
    }

    /** True when a raw cohort_year value passes the Year entry. */
    public static boolean matchesCohort(String cohortYear,
                                        String selected) {
        if (selected == null || ALL_YEARS.equals(selected)) return true;
        String year = cohortYear == null ? null : cohortYear.trim();
        if (year != null && year.isEmpty()) year = null;
        if (NO_COHORT_YEAR.equals(selected)) return year == null;
        return selected.equals(year);
    }

    /** Trimmed cohort year, or null when none is saved on device. */
    public static String cohortYear(LearnerRepository.Summary summary) {
        if (summary == null || summary.cohortYear == null) return null;
        String year = summary.cohortYear.trim();
        return year.isEmpty() ? null : year;
    }

    private static Integer parseYear(String value) {
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
