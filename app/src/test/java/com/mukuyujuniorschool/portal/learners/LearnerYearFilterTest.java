package com.mukuyujuniorschool.portal.learners;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

/**
 * Offline Year select = entry-cohort filter (see LearnerYearFilter):
 * options come only from cohort years actually saved on device,
 * newest first, blanks grouped under "No cohort year".
 */
public final class LearnerYearFilterTest {

    private static LearnerRepository.Summary learner(String cohortYear) {
        LearnerRepository.Summary summary = new LearnerRepository.Summary();
        summary.cohortYear = cohortYear;
        return summary;
    }

    @Test public void optionsAreDistinctNewestFirstWithAllYears() {
        List<String> options = LearnerYearFilter.options(Arrays.asList(
                learner("2025"), learner("2027"), learner("2026"),
                learner("2027"), learner(" 2025 ")));
        assertEquals(Arrays.asList("All years", "2027", "2026", "2025"),
                options);
    }

    @Test public void blanksGroupUnderNoCohortYear() {
        List<String> options = LearnerYearFilter.options(Arrays.asList(
                learner(null), learner(""), learner("  "),
                learner("2026")));
        assertEquals(Arrays.asList("All years", "2026", "No cohort year"),
                options);
    }

    @Test public void emptyRosterOffersOnlyAllYears() {
        assertEquals(Collections.singletonList("All years"),
                LearnerYearFilter.options(null));
        assertEquals(Collections.singletonList("All years"),
                LearnerYearFilter.options(
                        Collections.<LearnerRepository.Summary>emptyList()));
    }

    @Test public void allYearsAndNullSelectionMatchEveryone() {
        assertTrue(LearnerYearFilter.matches(learner("2026"), "All years"));
        assertTrue(LearnerYearFilter.matches(learner(null), "All years"));
        assertTrue(LearnerYearFilter.matches(learner("2026"), null));
    }

    @Test public void specificYearMatchesOnlyThatCohort() {
        assertTrue(LearnerYearFilter.matches(learner("2026"), "2026"));
        assertTrue(LearnerYearFilter.matches(learner(" 2026 "), "2026"));
        assertFalse(LearnerYearFilter.matches(learner("2025"), "2026"));
        assertFalse(LearnerYearFilter.matches(learner(null), "2026"));
    }

    @Test public void noCohortYearMatchesOnlyBlanks() {
        assertTrue(LearnerYearFilter.matches(learner(null),
                "No cohort year"));
        assertTrue(LearnerYearFilter.matches(learner(" "),
                "No cohort year"));
        assertFalse(LearnerYearFilter.matches(learner("2026"),
                "No cohort year"));
    }
}
