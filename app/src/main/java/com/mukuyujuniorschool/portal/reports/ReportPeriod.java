package com.mukuyujuniorschool.portal.reports;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * An explicitly selected report period: academic year, term and the
 * exact exams to include. There is deliberately no "latest" factory:
 * picking the newest period silently produced empty future-period
 * reports, so the caller (and the UI, with no pre-selected defaults)
 * must name the period. Averages are computed over every exam named
 * here, never over only the exams that fit on one printed page.
 */
public final class ReportPeriod {
    public final String yearId;
    public final String termId;
    public final List<String> examIds;

    public ReportPeriod(String yearId, String termId, List<String> examIds) {
        this.yearId = require(yearId, "Choose an academic year for the report.");
        this.termId = require(termId, "Choose a term for the report.");
        if (examIds == null || examIds.isEmpty()) {
            throw new IllegalArgumentException(
                    "Choose at least one exam for the report.");
        }
        LinkedHashSet<String> unique = new LinkedHashSet<String>();
        for (String examId : examIds) {
            unique.add(require(examId, "Choose at least one exam for the report."));
        }
        this.examIds = Collections.unmodifiableList(new ArrayList<String>(unique));
    }

    private static String require(String value, String message) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }
}
