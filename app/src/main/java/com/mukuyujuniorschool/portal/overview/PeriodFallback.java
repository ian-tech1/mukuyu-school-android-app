package com.mukuyujuniorschool.portal.overview;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Shared offline period default for the shell gateway and Analysis.
 *
 * <p>An explicit synced profile/current period wins when it still
 * exists. Otherwise the fallback is deterministic and data-led:
 * the latest non-future academic year containing recorded marks,
 * then the latest non-future year; the latest term containing
 * marks in that year, then the latest term. It never silently
 * defaults to a future year or to Term 1 merely because those rows
 * happen to sort first. If every parseable year is in the future
 * and there is no explicit/current year, no year is invented.
 */
public final class PeriodFallback {
    private PeriodFallback() { }

    public static final class Row {
        public final String id;
        public final String name;
        public final int sortOrder;
        public final boolean current;

        public Row(String id, String name, int sortOrder,
                boolean current) {
            this.id = id;
            this.name = name;
            this.sortOrder = sortOrder;
            this.current = current;
        }
    }

    /** Returns {yearId, termId}; either may be null. */
    public static String[] resolve(List<Row> years, List<Row> terms,
            String preferredYearId, String preferredTermId,
            Set<String> markPeriods, String today) {
        List<Row> safeYears = years == null
                ? new ArrayList<Row>() : years;
        List<Row> safeTerms = terms == null
                ? new ArrayList<Row>() : terms;
        String yearId = existing(safeYears, preferredYearId);
        if (yearId == null) yearId = currentYear(safeYears);
        String fallbackYearId = fallbackYear(safeYears, markPeriods,
                calendarYear(today));
        // Heal a stale profile/current period (e.g. seeded 1990)
        // that contains no marks while another year does: showing
        // 0 of N offline reads as lost data.
        if (yearId == null || (fallbackYearId != null
                && !fallbackYearId.equals(yearId)
                && implausibleYear(safeYears, yearId, calendarYear(today))
                && !hasMarksInYear(yearId, markPeriods)
                && hasMarksInYear(fallbackYearId, markPeriods))) {
            yearId = fallbackYearId != null ? fallbackYearId : yearId;
        }
        boolean yearHealed = preferredYearId != null
                && !preferredYearId.equals(yearId);
        String termId = existing(safeTerms, preferredTermId);
        String fallbackTermId = fallbackTerm(safeTerms, yearId,
                markPeriods);
        if (termId == null || (yearHealed && fallbackTermId != null
                && !fallbackTermId.equals(termId)
                && !(markPeriods != null && markPeriods.contains(
                        periodKey(yearId, termId)))
                && markPeriods != null && markPeriods.contains(
                        periodKey(yearId, fallbackTermId)))) {
            termId = fallbackTermId != null ? fallbackTermId : termId;
        }
        return new String[] {yearId, termId};
    }

    public static String periodKey(String yearId, String termId) {
        return String.valueOf(yearId) + "\u0000"
                + String.valueOf(termId);
    }

    /** Seeded/stale years (1990) heal; a plausible active year
     *  with no marks yet (new term) must win. */
    private static boolean implausibleYear(List<Row> years,
            String yearId, int todayYear) {
        if (todayYear <= 0) return true;
        for (Row row : years) {
            if (yearId != null && yearId.equals(row.id)) {
                int y = parseYear(row.name);
                return y > 0 && (y < todayYear - 2 || y > todayYear + 1);
            }
        }
        return false;
    }

    private static String existing(List<Row> rows, String id) {
        if (id == null) return null;
        for (Row row : rows) if (id.equals(row.id)) return id;
        return null;
    }

    private static String currentYear(List<Row> years) {
        Row best = null;
        for (Row row : years) {
            if (row.current && (best == null
                    || compareYear(row, best) > 0)) {
                best = row;
            }
        }
        return best == null ? null : best.id;
    }

    private static String fallbackYear(List<Row> years,
            Set<String> markPeriods, int todayYear) {
        Row bestWithMarks = null;
        Row best = null;
        Row bestUnparsedWithMarks = null;
        Row bestUnparsed = null;
        for (Row row : years) {
            if (row.id == null) continue;
            int year = parseYear(row.name);
            boolean withMarks = hasMarksInYear(row.id, markPeriods);
            if (year < 0) {
                if (bestUnparsed == null
                        || compareYear(row, bestUnparsed) > 0) {
                    bestUnparsed = row;
                }
                if (withMarks && (bestUnparsedWithMarks == null
                        || compareYear(row,
                                bestUnparsedWithMarks) > 0)) {
                    bestUnparsedWithMarks = row;
                }
                continue;
            }
            if (todayYear > 0 && year > todayYear) continue;
            if (best == null || compareYear(row, best) > 0) {
                best = row;
            }
            if (withMarks && (bestWithMarks == null
                    || compareYear(row, bestWithMarks) > 0)) {
                bestWithMarks = row;
            }
        }
        Row chosen = bestWithMarks != null ? bestWithMarks
                : best != null ? best
                : bestUnparsedWithMarks != null
                        ? bestUnparsedWithMarks : bestUnparsed;
        return chosen == null ? null : chosen.id;
    }

    private static String fallbackTerm(List<Row> terms,
            String yearId, Set<String> markPeriods) {
        Row bestWithMarks = null;
        Row best = null;
        for (Row row : terms) {
            if (row.id == null) continue;
            if (best == null || compareTerm(row, best) > 0) {
                best = row;
            }
            boolean withMarks = markPeriods != null
                    && (yearId == null
                            ? hasMarksInTerm(row.id, markPeriods)
                            : markPeriods.contains(
                                    periodKey(yearId, row.id)));
            if (withMarks && (bestWithMarks == null
                    || compareTerm(row, bestWithMarks) > 0)) {
                bestWithMarks = row;
            }
        }
        Row chosen = bestWithMarks != null ? bestWithMarks : best;
        return chosen == null ? null : chosen.id;
    }

    private static boolean hasMarksInYear(String yearId,
            Set<String> markPeriods) {
        if (markPeriods == null) return false;
        String prefix = String.valueOf(yearId) + "\u0000";
        for (String period : markPeriods) {
            if (period != null && period.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasMarksInTerm(String termId,
            Set<String> markPeriods) {
        String suffix = "\u0000" + String.valueOf(termId);
        for (String period : markPeriods) {
            if (period != null && period.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }

    private static int compareYear(Row a, Row b) {
        int byYear = Integer.compare(parseYear(a.name),
                parseYear(b.name));
        if (byYear != 0) return byYear;
        return compareTerm(a, b);
    }

    private static int compareTerm(Row a, Row b) {
        int bySort = Integer.compare(a.sortOrder, b.sortOrder);
        if (bySort != 0) return bySort;
        int byName = String.valueOf(a.name)
                .compareTo(String.valueOf(b.name));
        if (byName != 0) return byName;
        return String.valueOf(a.id).compareTo(String.valueOf(b.id));
    }

    static int parseYear(String name) {
        if (name == null) return -1;
        for (int i = 0; i + 4 <= name.length(); i++) {
            String part = name.substring(i, i + 4);
            boolean digits = true;
            for (int j = 0; j < 4; j++) {
                if (!Character.isDigit(part.charAt(j))) {
                    digits = false;
                    break;
                }
            }
            if (!digits) continue;
            int year = Integer.parseInt(part);
            if (year >= 1900 && year <= 2999) return year;
        }
        return -1;
    }

    private static int calendarYear(String today) {
        int year = parseYear(today);
        return year < 0 ? 0 : year;
    }
}
