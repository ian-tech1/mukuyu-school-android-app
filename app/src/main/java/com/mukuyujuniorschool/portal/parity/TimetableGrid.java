package com.mukuyujuniorschool.portal.parity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure weekly-timetable matrix (portal timetable-sheet.tsx): days
 * down, bell periods across, breaks as their own columns, linked
 * double/triple blocks marked "(continues)" in the periods they
 * span. Shared by the on-screen grid and the offline PDF export so
 * both show exactly the same week. Also the span-aware conflict
 * count (same teacher, class or room overlapping).
 */
public final class TimetableGrid {
    private TimetableGrid() { }

    public static final class Period {
        public String id;
        public String label;
        public String startTime;
        public String endTime;
        public boolean isBreak;
    }

    public static final class Entry {
        public String id;
        public int dayOfWeek;
        public String periodId;
        public String subject;
        public String classLabel;
        public String teacherName;
        public String teacherId;
        public String gradeId;
        public String streamId;
        public String room;
        public int blockLength = 1;
        public boolean locked;
    }

    public static final class Grid {
        public String[] headers = new String[0];
        public final List<String[]> rows = new ArrayList<String[]>();
    }

    private static final String[] SHORT_DAYS =
            {"Mo", "Tu", "We", "Th", "Fr"};
    private static final String[] FULL_DAYS =
            {"Monday", "Tuesday", "Wednesday", "Thursday", "Friday"};

    public static Grid build(List<Period> periods, List<Entry> entries,
                             int dayFilter, boolean fullDayNames) {
        Grid grid = new Grid();
        List<Period> safePeriods = periods == null
                ? new ArrayList<Period>() : periods;
        List<Entry> safeEntries = entries == null
                ? new ArrayList<Entry>() : entries;
        grid.headers = new String[safePeriods.size() + 1];
        grid.headers[0] = "Day";
        Map<String, Integer> periodIndex =
                new LinkedHashMap<String, Integer>();
        for (int i = 0; i < safePeriods.size(); i++) {
            Period period = safePeriods.get(i);
            periodIndex.put(period.id, i);
            String label = period.label == null
                    || period.label.trim().isEmpty()
                    ? "Period " + (i + 1) : period.label.trim();
            String times = joinTimes(period.startTime, period.endTime);
            grid.headers[i + 1] = times.isEmpty()
                    ? label : label + "\n" + times;
        }
        for (int day = 1; day <= 5; day++) {
            if (dayFilter != 0 && day != dayFilter) continue;
            String[] row = new String[grid.headers.length];
            row[0] = fullDayNames ? FULL_DAYS[day - 1]
                    : SHORT_DAYS[day - 1];
            for (int i = 0; i < safePeriods.size(); i++) {
                Period period = safePeriods.get(i);
                if (period.isBreak) {
                    row[i + 1] = period.label == null
                            || period.label.trim().isEmpty()
                            ? "Break" : period.label.trim();
                    continue;
                }
                StringBuilder cell = new StringBuilder();
                for (Entry entry : safeEntries) {
                    if (entry.dayOfWeek != day) continue;
                    Integer startBox = periodIndex.get(entry.periodId);
                    if (startBox == null) continue;
                    int start = startBox;
                    int span = Math.max(1, entry.blockLength);
                    boolean startsHere = start == i;
                    boolean continuesHere = i > start && i < start + span;
                    if (!startsHere && !continuesHere) continue;
                    if (cell.length() > 0) cell.append("\n\u2014\n");
                    cell.append(entry.subject == null
                            || entry.subject.trim().isEmpty()
                            ? "Lesson" : entry.subject.trim());
                    if (continuesHere) {
                        cell.append("\n(continues)");
                        continue;
                    }
                    String who = joinMeta(entry.classLabel,
                            initials(entry.teacherName),
                            entry.room == null
                                    || entry.room.trim().isEmpty()
                                    ? null : entry.room.trim());
                    if (!who.isEmpty()) cell.append("\n").append(who);
                    if (entry.blockLength > 1) {
                        cell.append("\n").append(entry.blockLength == 2
                                ? "Double" : "Triple")
                                .append(" \u00b7 ")
                                .append(entry.blockLength)
                                .append(" periods");
                    }
                    if (entry.locked) cell.append("\nPinned");
                }
                row[i + 1] = cell.toString();
            }
            grid.rows.add(row);
        }
        return grid;
    }

    /**
     * Overlapping blocks sharing a teacher, class (grade + stream)
     * or room. Span-aware via blockLength; entries whose period is
     * not in the list are skipped, not guessed.
     */
    public static int conflicts(List<Period> periods,
                                List<Entry> entries) {
        Map<String, Integer> periodIndex =
                new LinkedHashMap<String, Integer>();
        if (periods != null) {
            for (int i = 0; i < periods.size(); i++) {
                periodIndex.put(periods.get(i).id, i);
            }
        }
        if (entries == null) return 0;
        int conflicts = 0;
        for (int a = 0; a < entries.size(); a++) {
            Entry first = entries.get(a);
            Integer firstStart = periodIndex.get(first.periodId);
            if (firstStart == null) continue;
            int firstEnd = firstStart + Math.max(1, first.blockLength);
            for (int b = a + 1; b < entries.size(); b++) {
                Entry second = entries.get(b);
                if (second.dayOfWeek != first.dayOfWeek) continue;
                Integer secondStart = periodIndex.get(second.periodId);
                if (secondStart == null) continue;
                int secondEnd = secondStart
                        + Math.max(1, second.blockLength);
                if (firstStart >= secondEnd
                        || secondStart >= firstEnd) continue;
                boolean sameTeacher = first.teacherId != null
                        && first.teacherId.equals(second.teacherId);
                boolean sameClass = first.gradeId != null
                        && first.gradeId.equals(second.gradeId)
                        && Objects.equals(first.streamId, second.streamId);
                boolean sameRoom = first.room != null
                        && !first.room.trim().isEmpty()
                        && second.room != null
                        && first.room.trim().equalsIgnoreCase(
                                second.room.trim());
                if (sameTeacher || sameClass || sameRoom) conflicts++;
            }
        }
        return conflicts;
    }

    /**
     * Year/term scoping for synced rows: a null/empty selection
     * keeps everything; a chosen year or term keeps only matching
     * rows (never silently falls back to another term's week).
     */
    public static boolean inScope(String selectedYearId,
                                  String selectedTermId,
                                  String rowYearId, String rowTermId) {
        if (selectedYearId != null && !selectedYearId.isEmpty()
                && !selectedYearId.equals(rowYearId)) return false;
        if (selectedTermId != null && !selectedTermId.isEmpty()
                && !selectedTermId.equals(rowTermId)) return false;
        return true;
    }

    private static String joinTimes(String start, String end) {
        StringBuilder out = new StringBuilder();
        if (start != null && !start.trim().isEmpty()) {
            out.append(start.trim());
        }
        if (end != null && !end.trim().isEmpty()) {
            if (out.length() > 0) out.append("\u2013");
            out.append(end.trim());
        }
        return out.toString();
    }

    private static String joinMeta(String... parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part == null || part.trim().isEmpty()) continue;
            if (out.length() > 0) out.append(" \u00b7 ");
            out.append(part.trim());
        }
        return out.toString();
    }

    private static String initials(String name) {
        if (name == null || name.trim().isEmpty()) return null;
        StringBuilder out = new StringBuilder();
        for (String part : name.trim().split("\\s+")) {
            if (!part.isEmpty() && out.length() < 4) {
                out.append(Character.toUpperCase(part.charAt(0)));
            }
        }
        return out.length() == 0 ? null : out.toString();
    }
}
