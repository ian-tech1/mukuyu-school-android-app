package com.mukuyujuniorschool.portal.reports;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** Page order for class report sets; ordering never alters figures. */
public class ReportOrderTest {
    private static ReportCalculator.LearnerReport learner(
            String id, String name, String admission, Double avgMean) {
        ReportCalculator.LearnerReport report =
                new ReportCalculator.LearnerReport();
        ReportCalculator.Learner learner = new ReportCalculator.Learner();
        learner.id = id;
        learner.fullName = name;
        learner.admissionNumber = admission;
        report.learner = learner;
        report.avgMean = avgMean;
        return report;
    }

    private static List<String> ids(
            List<ReportCalculator.LearnerReport> reports) {
        List<String> out = new ArrayList<String>();
        for (ReportCalculator.LearnerReport report : reports) {
            out.add(report.learner.id);
        }
        return out;
    }

    private List<ReportCalculator.LearnerReport> sample() {
        return new ArrayList<ReportCalculator.LearnerReport>(Arrays.asList(
                learner("c", "Chao", "10", 55.0),
                learner("a", "Achieng", "9", 82.5),
                learner("b", "Baraka", "A10", null),
                learner("d", "Dalia", "", 82.5),
                learner("e", "Eshe", "A9", 41.0)));
    }

    @Test public void bestToLowestPutsUnscoredLastNotZero() {
        // Tie at 82.5 breaks by name; no-marks learner is last.
        assertEquals(Arrays.asList("a", "d", "c", "e", "b"),
                ids(ReportOrder.BEST_TO_LOWEST.sorted(sample())));
    }

    @Test public void admissionOrderIsNumericAwareBlankLast() {
        assertEquals(Arrays.asList("a", "c", "e", "b", "d"),
                ids(ReportOrder.ADMISSION_NUMBER.sorted(sample())));
    }

    @Test public void nameOrder() {
        assertEquals(Arrays.asList("a", "b", "c", "d", "e"),
                ids(ReportOrder.NAME.sorted(sample())));
    }

    @Test public void sortedDoesNotMutateInputOrFigures() {
        List<ReportCalculator.LearnerReport> input = sample();
        List<ReportCalculator.LearnerReport> out =
                ReportOrder.BEST_TO_LOWEST.sorted(input);
        assertEquals("c", input.get(0).learner.id);
        assertEquals(input.size(), out.size());
        for (ReportCalculator.LearnerReport report : out) {
            assertTrue(input.contains(report));
        }
    }

    @Test public void emptyAndNullAreSafe() {
        assertTrue(ReportOrder.NAME.sorted(null).isEmpty());
        assertTrue(ReportOrder.BEST_TO_LOWEST.sorted(
                new ArrayList<ReportCalculator.LearnerReport>()).isEmpty());
    }
}
