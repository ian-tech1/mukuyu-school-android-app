package com.mukuyujuniorschool.portal.shell;

import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import com.mukuyujuniorschool.portal.marks.MarksCalculator;
import com.mukuyujuniorschool.portal.overview.AnalysisAnalytics;
import com.mukuyujuniorschool.portal.overview.OverviewAnalytics;
import com.mukuyujuniorschool.portal.overview.OverviewRepository;
import com.mukuyujuniorschool.portal.parity.ParityAnalytics;
import com.mukuyujuniorschool.portal.parity.ParityRepository;
import com.mukuyujuniorschool.portal.parity.V2Repository;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.NotificationEntity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Native portal-parity screens for the next slice: Timetable,
 * Analysis, My results, Mark lists, Students progress, Staff, School
 * Services hub, Notifications and Newsletters, plus the account and
 * school cards on Settings. Layout, labels and card order follow the
 * online portal (portal-spec.md); every value comes from the Room
 * replica through {@link ParityRepository}. Entities that offline
 * sync does not download yet (timetable entries, newsletters,
 * homework, events, meetings) get an honest unavailable card and,
 * when online, a portal button — never invented rows or dead buttons.
 */
final class ParityScreens {
    private final NativeShellActivity host;

    ParityScreens(NativeShellActivity host) {
        this.host = host;
    }

    private interface Work<T> {
        T run(ParityRepository repository) throws Exception;
    }

    private interface Render<T> {
        void show(T data);
    }

    /** Load from Room off the main thread; errors land in the status. */
    private <T> void load(final TextView status, final Work<T> work,
                          final Render<T> render) {
        if (host.gateway == null) {
            status.setText("Offline mode is not set up on this device yet, "
                    + "so there are no native records to show.");
            return;
        }
        final int token = host.loadToken;
        status.setText("Loading records from this device\u2026");
        host.gateway.loadDatabase(
                new ShellDataGateway.Callback<MukuyuNativeDatabase>() {
                    @Override public void onResult(
                            final MukuyuNativeDatabase database) {
                        if (database == null) {
                            status.setText("Offline records are not "
                                    + "available on this device yet.");
                            return;
                        }
                        final Object[] holder = new Object[1];
                        host.gateway.runBackground(new Runnable() {
                            @Override public void run() {
                                try {
                                    holder[0] = work.run(new ParityRepository(
                                            database, host.accountId,
                                            host.schoolId));
                                } catch (Exception failure) {
                                    holder[0] = failure;
                                }
                            }
                        }, new ShellDataGateway.Callback<Boolean>() {
                            @Override public void onResult(Boolean done) {
                                if (token != host.loadToken) return;
                                if (holder[0] instanceof Exception) {
                                    String message = ((Exception) holder[0])
                                            .getMessage();
                                    status.setText(message == null
                                            || message.trim().isEmpty()
                                            ? "Records could not be loaded. "
                                                    + "Nothing was changed."
                                            : message);
                                    return;
                                }
                                status.setText("");
                                @SuppressWarnings("unchecked")
                                T data = (T) holder[0];
                                render.show(data);
                            }
                            @Override public void onError(String message) {
                                if (token == host.loadToken) {
                                    status.setText(message);
                                }
                            }
                        });
                    }
                    @Override public void onError(String message) {
                        if (token == host.loadToken) status.setText(message);
                    }
                });
    }

    // ------------------------------------------------------------------
    // Timetable (timetable-view.tsx + timetable-sheet.tsx)
    // ------------------------------------------------------------------

    /** Synced timetable snapshot for the weekly grid. */
    private static final class TimetableData {
        java.util.List<com.mukuyujuniorschool.portal.structured
                .TimetablePeriodEntity> periods =
                new ArrayList<com.mukuyujuniorschool.portal.structured
                        .TimetablePeriodEntity>();
        java.util.List<com.mukuyujuniorschool.portal.structured
                .TimetableEntryEntity> entries =
                new ArrayList<com.mukuyujuniorschool.portal.structured
                        .TimetableEntryEntity>();
        final java.util.Map<String, String> subjects =
                new java.util.LinkedHashMap<String, String>();
        final java.util.Map<String, String> classes =
                new java.util.LinkedHashMap<String, String>();
        final java.util.Map<String, String> teachers =
                new java.util.LinkedHashMap<String, String>();
        final java.util.List<String[]> years = new ArrayList<String[]>();
        final java.util.List<String[]> terms = new ArrayList<String[]>();
        String schoolName;
    }

    View timetable() {
        LinearLayout column = host.pageColumn();
        // Portal eyebrow is brass, sentence case in source, rendered
        // uppercase by tracking/uppercase class.
        column.addView(host.eyebrow("ACADEMIC OPERATIONS"));
        column.addView(host.heading("Timetable"));
        // Offline timetable is the last synced copy, read-only:
        // editing/publish state does not sync, so do not claim the
        // offline copy is published or editable (website parity copy
        // applies online; here honesty about the cached state wins).
        column.addView(host.bodyText("teacher".equals(host.role)
                ? "Your personal timetable from the last sync opens first. "
                        + "Switch to Class timetable to view schedules for "
                        + "classes assigned to you, then download either view. "
                        + "Editing and publishing need the online portal."
                : "Weekly master timetable by year, term, class, subject, "
                        + "teacher, room, and period, from the last sync. "
                        + "Building, editing and publishing need the online portal."));
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        column.addView(body);
        final TextView status = host.bodyText("");
        column.addView(status);
        loadDb(status, database -> {
            TimetableData data = new TimetableData();
            data.periods = database.v2Dao().timetablePeriods(
                    host.accountId, 500);
            java.util.Collections.sort(data.periods,
                    new java.util.Comparator<com.mukuyujuniorschool.portal
                            .structured.TimetablePeriodEntity>() {
                        @Override public int compare(
                                com.mukuyujuniorschool.portal.structured
                                        .TimetablePeriodEntity a,
                                com.mukuyujuniorschool.portal.structured
                                        .TimetablePeriodEntity b) {
                            return a.sortOrder - b.sortOrder;
                        }
                    });
            data.entries = database.v2Dao().timetableEntries(
                    host.accountId, 2000);
            // Year/term selects filter in renderTimetable; every
            // synced week stays loaded so switching term is instant
            // and offline. Default scope is the shell selection.
            for (com.mukuyujuniorschool.portal.structured
                    .AcademicYearEntity y
                    : database.structureDao().years(host.accountId)) {
                data.years.add(new String[]{y.id, y.name});
            }
            for (com.mukuyujuniorschool.portal.structured.TermEntity t
                    : database.structureDao().terms(host.accountId)) {
                data.terms.add(new String[]{t.id, t.name});
            }
            com.mukuyujuniorschool.portal.structured.SchoolProfileEntity
                    profile = database.structureDao().schoolProfile(
                            host.accountId);
            if (profile != null) data.schoolName = profile.name;
            for (com.mukuyujuniorschool.portal.structured.SubjectEntity s
                    : database.structureDao().subjects(host.accountId)) {
                data.subjects.put(s.id, s.name);
            }
            java.util.Map<String, String> grades =
                    new java.util.LinkedHashMap<String, String>();
            for (com.mukuyujuniorschool.portal.structured.GradeEntity g
                    : database.structureDao().grades(host.accountId)) {
                grades.put(g.id, g.name);
            }
            java.util.Map<String, String> streams =
                    new java.util.LinkedHashMap<String, String>();
            for (com.mukuyujuniorschool.portal.structured.StreamEntity s
                    : database.structureDao().streams(host.accountId)) {
                streams.put(s.id, s.name);
            }
            for (com.mukuyujuniorschool.portal.structured
                    .TimetableEntryEntity e : data.entries) {
                data.classes.put(e.id, joinMeta(grades.get(e.gradeId),
                        e.streamId == null ? null : streams.get(e.streamId)));
            }
            for (com.mukuyujuniorschool.portal.structured
                    .StaffDirectoryEntity s
                    : database.accountDao().staffDirectory(host.accountId)) {
                data.teachers.put(s.id, s.fullName);
            }
            return data;
        }, data -> renderTimetable(body, status, data));
        return host.scroll(column);
    }

    private void renderTimetable(final LinearLayout body,
                                 final TextView status,
                                 final TimetableData data) {
        body.removeAllViews();
        final String[] query = new String[]{""};
        final int[] dayFilter = new int[]{0};
        // Year/term scope: shell selection when it is a synced
        // option, otherwise every synced week (All years/terms).
        final String[] yearId = new String[]{optionId(data.years,
                host.selection.yearId)};
        final String[] termId = new String[]{optionId(data.terms,
                host.selection.termId)};
        final Runnable[] rerenderGrid = new Runnable[1];
        final LinearLayout dynamic = new LinearLayout(host);
        dynamic.setOrientation(LinearLayout.VERTICAL);

        // Timetable command strip (portal card, rounded-2xl p-16).
        LinearLayout strip = PortalUi.shadowCard(host);
        strip.addView(PortalUi.eyebrow(host, "TIMETABLE COMMAND STRIP"));
        TextView stripTitle = PortalUi.serifHeading(host,
                "See the week at a glance", 24);
        PortalUi.topMargin(stripTitle, 6);
        strip.addView(stripTitle);
        TextView stripSub = PortalUi.muted(host,
                "Use quick filters and device-saved views without "
                        + "changing the official schedule.");
        PortalUi.topMargin(stripSub, 6);
        strip.addView(stripSub);
        List<String> yearLabels = new ArrayList<String>();
        yearLabels.add("All years");
        for (String[] year : data.years) yearLabels.add(year[1]);
        final Spinner yearSpinner = labelledSpinner(strip,
                "Academic year", yearLabels);
        yearSpinner.setSelection(optionIndex(data.years, yearId[0]));
        List<String> termLabels = new ArrayList<String>();
        termLabels.add("All terms");
        for (String[] term : data.terms) termLabels.add(term[1]);
        final Spinner termSpinner = labelledSpinner(strip,
                "Academic term", termLabels);
        termSpinner.setSelection(optionIndex(data.terms, termId[0]));
        final EditText search = new EditText(host);
        search.setHint("Search lesson, teacher, room\u2026");
        search.setContentDescription("Search timetable");
        search.setSingleLine(true);
        PortalUi.styleInput(search);
        PortalUi.topMargin(search, 12);
        strip.addView(search);
        LinearLayout quick = PortalUi.row(host);
        PortalUi.topMargin(quick, 10);
        quick.addView(smallGhost("Show today", () -> {
            dayFilter[0] = todayTimetableDay();
            rerenderGrid[0].run();
        }), PortalUi.weighted());
        Button fullWeek = smallGhost("Show full week", () -> {
            dayFilter[0] = 0;
            rerenderGrid[0].run();
        });
        LinearLayout.LayoutParams fullParams = PortalUi.weighted();
        fullParams.leftMargin = host.dp(8);
        quick.addView(fullWeek, fullParams);
        strip.addView(quick);
        strip.addView(actionRow(
                smallAction("Clear filters", "Clear filters", false,
                        () -> {
                            query[0] = "";
                            dayFilter[0] = 0;
                            search.setText("");
                            rerenderGrid[0].run();
                        }),
                refreshButton("timetable")));
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,
                    int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s,
                    int start, int before, int count) {
                query[0] = s == null ? "" : s.toString();
                rerenderGrid[0].run();
            }
            @Override public void afterTextChanged(
                    android.text.Editable s) { }
        });
        rerenderGrid[0] = () -> renderTimetableGrid(dynamic,
                scopedTimetable(data, yearId[0], termId[0]),
                query[0], dayFilter[0],
                joinMeta(optionLabel(data.terms, termId[0]),
                        optionLabel(data.years, yearId[0])));
        AdapterView.OnItemSelectedListener scopeListener =
                new AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(
                            AdapterView<?> parent, View view,
                            int position, long id) {
                        int yearIndex = yearSpinner
                                .getSelectedItemPosition() - 1;
                        yearId[0] = yearIndex >= 0
                                && yearIndex < data.years.size()
                                ? data.years.get(yearIndex)[0] : null;
                        int termIndex = termSpinner
                                .getSelectedItemPosition() - 1;
                        termId[0] = termIndex >= 0
                                && termIndex < data.terms.size()
                                ? data.terms.get(termIndex)[0] : null;
                        rerenderGrid[0].run();
                    }
                    @Override public void onNothingSelected(
                            AdapterView<?> parent) { }
                };
        yearSpinner.setOnItemSelectedListener(scopeListener);
        termSpinner.setOnItemSelectedListener(scopeListener);
        Button downloadPdf = PortalUi.downloadButton(host,
                "Download timetable PDF", BrandTokens.DOWNLOAD_ROSE);
        downloadPdf.setOnClickListener(view -> exportTimetablePdf(
                scopedTimetable(data, yearId[0], termId[0]),
                query[0], dayFilter[0],
                joinMeta(optionLabel(data.terms, termId[0]),
                        optionLabel(data.years, yearId[0]))));
        PortalUi.topMargin(downloadPdf, 12);
        strip.addView(downloadPdf);
        TextView exportNote = PortalUi.muted(host,
                "The PDF is generated on this device from the synced "
                        + "timetable and works without internet. "
                        + "Editing, publishing and emailing the "
                        + "timetable stay in the school portal.");
        exportNote.setTextSize(12);
        PortalUi.topMargin(exportNote, 8);
        strip.addView(exportNote);
        body.addView(strip);
        body.addView(dynamic);
        rerenderGrid[0].run();

        // Editing is manager work in the portal and is never queued
        // offline: exact Step headings, honest online-only labels.
        if ("super_admin".equals(host.role) || "admin".equals(host.role)) {
            body.addView(onlineOnlyCard("STEP 1", "Bell periods",
                    "Breaks are their own columns, not lessons. Tick the "
                            + "box for first break, second break, or lunch.",
                    "timetable"));
            body.addView(onlineOnlyCard("STEP 2", "Lessons",
                    "A teacher, class, or room cannot be double-booked. "
                            + "Linked blocks cannot cross breaks.",
                    "timetable"));
            body.addView(onlineOnlyCard("STEP 3", "Email timetable PDFs",
                    "The attachment uses the same landscape timetable "
                            + "grid as the website view: periods across, "
                            + "weekdays down, breaks highlighted, rooms "
                            + "and class details included.",
                    "timetable"));
            body.addView(onlineOnlyCard(null, "Publish timetable",
                    "Publishing is done in the school portal; this "
                            + "device shows the published copy from "
                            + "the last sync and can download it as "
                            + "a PDF above without internet.",
                    "timetable"));
        } else {
            body.addView(onlineOnlyCard(null, "Timetable editing",
                    "Timetable changes are made by the school office "
                            + "in the school portal. This device shows "
                            + "the published timetable from the last "
                            + "sync and works without internet.",
                    "timetable"));
        }
    }

    private void renderTimetableGrid(LinearLayout dynamic,
                                     TimetableData data, String query,
                                     int dayFilter, String scopeLabel) {
        dynamic.removeAllViews();
        java.util.List<com.mukuyujuniorschool.portal.structured
                .TimetableEntryEntity> visible =
                visibleTimetableEntries(data, query, dayFilter);
        int covered = 0;
        int[] perDay = new int[6];
        java.util.Set<String> rooms = new java.util.HashSet<String>();
        for (com.mukuyujuniorschool.portal.structured
                .TimetableEntryEntity e : visible) {
            int block = Math.max(1, e.blockLength);
            covered += block;
            if (e.dayOfWeek >= 1 && e.dayOfWeek <= 5) {
                perDay[e.dayOfWeek] += block;
            }
            if (e.room != null && !e.room.trim().isEmpty()) {
                rooms.add(e.room.trim());
            }
        }
        String[] dayNames = {"", "Monday", "Tuesday", "Wednesday",
                "Thursday", "Friday"};
        int busiest = 0;
        for (int d = 1; d <= 5; d++) {
            if (perDay[d] > perDay[busiest]) busiest = d;
        }
        int today = todayTimetableDay();
        int todayCovered = 0;
        for (com.mukuyujuniorschool.portal.structured
                .TimetableEntryEntity e : data.entries) {
            if (e.dayOfWeek == today) {
                todayCovered += Math.max(1, e.blockLength);
            }
        }
        LinearLayout kpiRow1 = PortalUi.row(host);
        PortalUi.topMargin(kpiRow1, 12);
        kpiTile(kpiRow1, "Filtered periods covered",
                Integer.toString(covered),
                "in " + visible.size() + " block(s), across "
                        + data.entries.size() + " total");
        kpiTile(kpiRow1, "Busiest day",
                busiest == 0 ? "\u2014" : dayNames[busiest],
                perDay[busiest] + " covered periods");
        dynamic.addView(kpiRow1);
        LinearLayout kpiRow2 = PortalUi.row(host);
        PortalUi.topMargin(kpiRow2, 8);
        kpiTile(kpiRow2, "Rooms in use", Integer.toString(rooms.size()),
                "unique rooms in view");
        int calendarDay = java.util.Calendar.getInstance()
                .get(java.util.Calendar.DAY_OF_WEEK);
        boolean weekend = calendarDay == java.util.Calendar.SATURDAY
                || calendarDay == java.util.Calendar.SUNDAY;
        kpiTile(kpiRow2, weekend ? "Next school day" : "Today",
                dayNames[today],
                todayCovered + " covered periods");
        dynamic.addView(kpiRow2);

        LinearLayout card = PortalUi.shadowCard(host);
        TextView title = PortalUi.cardTitle(host, "Weekly master timetable");
        card.addView(title);
        String periodLabel = scopeLabel == null ? "" : scopeLabel;
        TextView sub = PortalUi.muted(host, visible.size()
                + " scheduled block(s) covering " + covered + " period(s)"
                + (periodLabel.isEmpty() ? "" : " \u00b7 " + periodLabel));
        PortalUi.topMargin(sub, 6);
        card.addView(sub);
        if (data.periods.isEmpty()) {
            TextView empty = PortalUi.muted(host,
                    "Nothing is scheduled yet for "
                            + (periodLabel.isEmpty()
                                    ? "this selection" : periodLabel)
                            + ". No bell periods for it are on this "
                            + "device; choose All years / All terms, "
                            + "or sync online, then the timetable is "
                            + "available without internet.");
            PortalUi.topMargin(empty, 12);
            card.addView(empty);
        } else if (data.entries.isEmpty()) {
            TextView empty = PortalUi.muted(host,
                    "No lessons are scheduled yet for "
                            + (periodLabel.isEmpty()
                                    ? "this selection" : periodLabel)
                            + ". Bell periods are on this device; "
                            + "lessons appear here after they are "
                            + "published and synced.");
            PortalUi.topMargin(empty, 12);
            card.addView(empty);
        } else if (visible.isEmpty()) {
            TextView empty = PortalUi.muted(host,
                    "Nothing is scheduled for this filter yet.");
            PortalUi.topMargin(empty, 12);
            card.addView(empty);
        } else {
            // Weekly grid: days down, bell periods across (portal
            // sheet), from the same matrix the PDF export writes.
            java.util.List<com.mukuyujuniorschool.portal.parity
                    .TimetableGrid.Period> gridPeriods =
                    gridPeriods(data);
            java.util.List<com.mukuyujuniorschool.portal.parity
                    .TimetableGrid.Entry> gridEntries =
                    gridEntries(data, visible);
            com.mukuyujuniorschool.portal.parity.TimetableGrid.Grid
                    grid = com.mukuyujuniorschool.portal.parity
                            .TimetableGrid.build(gridPeriods,
                                    gridEntries, dayFilter, false);
            String[] headers = grid.headers;
            List<String[]> rows = grid.rows;
            // Height follows the tallest cell per day so empty
            // days do not leave a tall blank box under the grid.
            int tableHeight = 48;
            for (String[] row : rows) {
                int lines = 1;
                for (String cellText : row) {
                    if (cellText != null) {
                        lines = Math.max(lines,
                                cellText.split("\n").length);
                    }
                }
                tableHeight += Math.max(40, lines * 20 + 16);
            }
            card.addView(table(headers, rows),
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            host.dp(Math.min(520, tableHeight))));
            TextView hint = PortalUi.muted(host,
                    "Scroll sideways for the full week. Breaks are "
                            + "their own columns, not lessons.");
            hint.setTextSize(12);
            PortalUi.topMargin(hint, 8);
            card.addView(hint);
            // Portal conflict/validation, computed from the synced
            // replica: overlapping blocks sharing a teacher, class
            // or room. Read-only here; fixing stays in the portal.
            int conflicts = com.mukuyujuniorschool.portal.parity
                    .TimetableGrid.conflicts(gridPeriods, gridEntries);
            TextView validation = PortalUi.muted(host, conflicts == 0
                    ? "No teacher, class or room conflicts in this "
                            + "view."
                    : conflicts + (conflicts == 1
                            ? " possible conflict" : " possible conflicts")
                            + " in this view (same teacher, class or "
                            + "room overlapping). Check in the school "
                            + "portal.");
            validation.setTextSize(12);
            validation.setTextColor(conflicts == 0
                    ? BrandTokens.GOOD : BrandTokens.WARN_IN_CARD);
            PortalUi.topMargin(validation, 6);
            card.addView(validation);
        }
        dynamic.addView(card);
    }

    /** Id when it is one of the synced options, else null (All). */
    private static String optionId(List<String[]> options, String id) {
        if (id != null) {
            for (String[] option : options) {
                if (id.equals(option[0])) return id;
            }
        }
        return null;
    }

    private static int optionIndex(List<String[]> options, String id) {
        if (id != null) {
            for (int i = 0; i < options.size(); i++) {
                if (id.equals(options.get(i)[0])) return i + 1;
            }
        }
        return 0;
    }

    private static String optionLabel(List<String[]> options, String id) {
        if (id != null) {
            for (String[] option : options) {
                if (id.equals(option[0])) return option[1];
            }
        }
        return null;
    }

    /** Year/term-filtered copy; label maps are shared, rows are not. */
    private static TimetableData scopedTimetable(TimetableData data,
                                                 String yearId,
                                                 String termId) {
        TimetableData scoped = new TimetableData();
        scoped.subjects.putAll(data.subjects);
        scoped.classes.putAll(data.classes);
        scoped.teachers.putAll(data.teachers);
        scoped.years.addAll(data.years);
        scoped.terms.addAll(data.terms);
        scoped.schoolName = data.schoolName;
        for (com.mukuyujuniorschool.portal.structured
                .TimetablePeriodEntity period : data.periods) {
            if (com.mukuyujuniorschool.portal.parity.TimetableGrid
                    .inScope(yearId, termId, period.yearId,
                            period.termId)) {
                scoped.periods.add(period);
            }
        }
        for (com.mukuyujuniorschool.portal.structured
                .TimetableEntryEntity entry : data.entries) {
            if (com.mukuyujuniorschool.portal.parity.TimetableGrid
                    .inScope(yearId, termId, entry.yearId, entry.termId)) {
                scoped.entries.add(entry);
            }
        }
        return scoped;
    }

    private static java.util.List<com.mukuyujuniorschool.portal
            .structured.TimetableEntryEntity> visibleTimetableEntries(
                    TimetableData data, String query, int dayFilter) {
        String needle = query == null ? ""
                : query.trim().toLowerCase(java.util.Locale.UK);
        java.util.List<com.mukuyujuniorschool.portal.structured
                .TimetableEntryEntity> visible =
                new ArrayList<com.mukuyujuniorschool.portal.structured
                        .TimetableEntryEntity>();
        for (com.mukuyujuniorschool.portal.structured
                .TimetableEntryEntity e : data.entries) {
            if (dayFilter != 0 && e.dayOfWeek != dayFilter) continue;
            if (!needle.isEmpty()) {
                String haystack = (joinMeta(data.subjects.get(e.subjectId),
                        data.classes.get(e.id),
                        data.teachers.get(e.teacherUserId), e.room)
                        ).toLowerCase(java.util.Locale.UK);
                if (!haystack.contains(needle)) continue;
            }
            visible.add(e);
        }
        return visible;
    }

    private static java.util.List<com.mukuyujuniorschool.portal.parity
            .TimetableGrid.Period> gridPeriods(TimetableData data) {
        java.util.List<com.mukuyujuniorschool.portal.parity
                .TimetableGrid.Period> periods =
                new ArrayList<com.mukuyujuniorschool.portal.parity
                        .TimetableGrid.Period>();
        for (com.mukuyujuniorschool.portal.structured
                .TimetablePeriodEntity p : data.periods) {
            com.mukuyujuniorschool.portal.parity.TimetableGrid.Period
                    period = new com.mukuyujuniorschool.portal.parity
                            .TimetableGrid.Period();
            period.id = p.id;
            period.label = p.label;
            period.startTime = p.startTime;
            period.endTime = p.endTime;
            period.isBreak = p.isBreak;
            periods.add(period);
        }
        return periods;
    }

    private static java.util.List<com.mukuyujuniorschool.portal.parity
            .TimetableGrid.Entry> gridEntries(
                    TimetableData data,
                    java.util.List<com.mukuyujuniorschool.portal
                            .structured.TimetableEntryEntity> entries) {
        java.util.List<com.mukuyujuniorschool.portal.parity
                .TimetableGrid.Entry> out =
                new ArrayList<com.mukuyujuniorschool.portal.parity
                        .TimetableGrid.Entry>();
        for (com.mukuyujuniorschool.portal.structured
                .TimetableEntryEntity e : entries) {
            com.mukuyujuniorschool.portal.parity.TimetableGrid.Entry
                    entry = new com.mukuyujuniorschool.portal.parity
                            .TimetableGrid.Entry();
            entry.id = e.id;
            entry.dayOfWeek = e.dayOfWeek;
            entry.periodId = e.periodId;
            entry.subject = data.subjects.get(e.subjectId);
            entry.classLabel = data.classes.get(e.id);
            entry.teacherName = data.teachers.get(e.teacherUserId);
            entry.teacherId = e.teacherUserId;
            entry.gradeId = e.gradeId;
            entry.streamId = e.streamId;
            entry.room = e.room;
            entry.blockLength = e.blockLength;
            entry.locked = e.locked;
            out.add(entry);
        }
        return out;
    }

    /**
     * Offline timetable PDF: the same weekly grid on screen (year,
     * term, search and day filters applied), landscape A4, saved to
     * Downloads. No lessons in view means no blank PDF.
     */
    private void exportTimetablePdf(final TimetableData data,
                                    String query, int dayFilter,
                                    String scopeLabel) {
        java.util.List<com.mukuyujuniorschool.portal.structured
                .TimetableEntryEntity> visible =
                visibleTimetableEntries(data, query, dayFilter);
        if (data.periods.isEmpty() || visible.isEmpty()) {
            host.showMessage("No timetable lessons are in this view "
                    + "to download. Choose a year and term with a "
                    + "published timetable, or clear the search.");
            return;
        }
        java.util.List<com.mukuyujuniorschool.portal.parity
                .TimetableGrid.Period> periods = gridPeriods(data);
        java.util.List<com.mukuyujuniorschool.portal.parity
                .TimetableGrid.Entry> entries =
                gridEntries(data, visible);
        com.mukuyujuniorschool.portal.parity.TimetableGrid.Grid grid =
                com.mukuyujuniorschool.portal.parity.TimetableGrid
                        .build(periods, entries, dayFilter, true);
        int conflicts = com.mukuyujuniorschool.portal.parity
                .TimetableGrid.conflicts(periods, entries);
        List<String> footer = new ArrayList<String>();
        footer.add(conflicts == 0
                ? "No teacher, class or room conflicts in this view."
                : conflicts + (conflicts == 1
                        ? " possible conflict" : " possible conflicts")
                        + " in this view (same teacher, class or room "
                        + "overlapping).");
        footer.add("Generated offline from the timetable synced to "
                + "this device.");
        List<String> headers = new ArrayList<String>();
        for (String header : grid.headers) {
            headers.add(header.replace("\n", " "));
        }
        final com.mukuyujuniorschool.portal.reports.MarkListFileWriter
                .Sheet sheet = com.mukuyujuniorschool.portal.parity
                        .ExportSheets.sheet(data.schoolName,
                                "Weekly master timetable",
                                joinMeta(scopeLabel,
                                        visible.size()
                                                + " scheduled block(s)"),
                                "Timetable", true, headers, grid.rows,
                                footer);
        final String fileName = "timetable"
                + (scopeLabel == null || scopeLabel.isEmpty() ? ""
                        : "-" + com.mukuyujuniorschool.portal.parity
                                .ExportSheets.slug(scopeLabel))
                + ".pdf";
        new Thread(() -> {
            try {
                java.io.File file = com.mukuyujuniorschool.portal
                        .reports.MarkListFileWriter.writePdf(host, sheet,
                                fileName);
                com.mukuyujuniorschool.portal.reports.ReportFileActions
                        .saveToDownloads(host, file, fileName,
                                com.mukuyujuniorschool.portal.parity
                                        .ExportSheets.MIME_PDF);
                host.runOnUiThread(() -> host.showMessage(
                        "Timetable PDF downloaded to Downloads/"
                                + "Mukuyu Junior School."));
            } catch (Exception failure) {
                host.runOnUiThread(() -> host.showMessage(
                        "Timetable PDF could not be saved: "
                                + failure.getMessage()));
            }
        }).start();
    }

    private static int todayTimetableDay() {
        int day = java.util.Calendar.getInstance()
                .get(java.util.Calendar.DAY_OF_WEEK);
        // Calendar: Sunday=1 .. Saturday=7; portal DAYS Mon=1..Fri=5,
        // weekend falls back to Monday like the portal.
        int portalDay = day - 1;
        return portalDay >= 1 && portalDay <= 5 ? portalDay : 1;
    }

    // ------------------------------------------------------------------
    // Analysis / Mark lists / Students progress / My results
    // ------------------------------------------------------------------

    View analysis() {
        LinearLayout column = host.pageColumn();
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        column.addView(status);
        column.addView(body);
        final AnalysisState state = new AnalysisState(host);
        loadAnalysis(state, status, body);
        return host.scroll(column);
    }

    /** Analysis screen state (portal analysis-view.tsx useState set). */
    private static final class AnalysisState {
        String yearId;
        String termId;
        String gradeId;
        String streamId;
        /** Null = Average; "__unset__" = first exam default. */
        String examId = "__unset__";
        /**
         * Custom weighted calculation selected (segment beside
         * the CATs/Average). examId stays the fallback selection
         * shown when leaving Custom; customWeights are the
         * per-exam weights as entered (percents, zero excludes
         * an exam), applied by AnalysisAnalytics.
         */
        boolean customMode;
        Map<String, Double> customWeights =
                new LinkedHashMap<String, Double>();
        String rankingMode = "marks";
        boolean viewSaved;
        String tab = "selections";
        String search = "";
        String levelFilter = "all";
        String rankSort = "performance";
        boolean showAdmission = true;
        // Export settings: draft vs applied (portal Selections tab).
        String draftFormat = "points-pdf";
        String draftOrientation = "landscape";
        boolean draftUnmarked = true;
        boolean draftAnalytics = true;
        boolean draftLevels = true;
        boolean draftPoints = true;
        String format = "points-pdf";
        String orientation = "landscape";
        boolean includeUnmarked = true;
        boolean includeAnalytics = true;
        boolean includeLevels = true;
        boolean includePoints = true;
        boolean exportSaved;
        boolean binding;
        int requestSeq;

        AnalysisState(NativeShellActivity host) {
            // Inherit the shell period only when the user picked
            // it explicitly; a stale persisted 1990/Term 1 from an
            // older build must fall through to PeriodFallback
            // (latest period with marks) instead of blanking
            // Analysis. Grade/stream inherit so Analysis opens on
            // the class being viewed, not a default grade.
            yearId = host.selection.yearExplicit
                    ? host.selection.yearId : null;
            termId = host.selection.termExplicit
                    ? host.selection.termId : null;
            gradeId = host.selection.gradeId;
            streamId = host.selection.streamId;
            android.content.SharedPreferences view = host
                    .getSharedPreferences("mukuyu.analysis.view.settings",
                            android.content.Context.MODE_PRIVATE);
            String mode = view.getString("mode", null);
            if ("custom".equals(mode)) {
                customMode = true;
            } else if (mode != null) {
                examId = "avg".equals(mode) ? null : mode;
            }
            customWeights = decodeCustomWeights(
                    view.getString("customWeights", null));
            if ("points".equals(view.getString("rankingMode", null))) {
                rankingMode = "points";
            }
            android.content.SharedPreferences export = host
                    .getSharedPreferences("analysis-export-settings",
                            android.content.Context.MODE_PRIVATE);
            format = draftFormat = export.getString("format", format);
            orientation = draftOrientation =
                    export.getString("orientation", orientation);
            includeUnmarked = draftUnmarked =
                    export.getBoolean("includeUnmarked", true);
            includeAnalytics = draftAnalytics =
                    export.getBoolean("includeAnalytics", true);
            includeLevels = draftLevels =
                    export.getBoolean("includeSubjectLevels", true);
            includePoints = draftPoints =
                    export.getBoolean("includeSubjectPoints", true);
        }

        boolean exportDirty() {
            return !draftFormat.equals(format)
                    || !draftOrientation.equals(orientation)
                    || draftUnmarked != includeUnmarked
                    || draftAnalytics != includeAnalytics
                    || draftLevels != includeLevels
                    || draftPoints != includePoints;
        }

        String formatLabel() {
            for (String[] item : ANALYSIS_FORMATS) {
                if (item[0].equals(format)) return item[1];
            }
            return "Analysis report";
        }
    }

    private static final String[][] ANALYSIS_FORMATS = {
            {"points-pdf", "General Merit List · PDF"},
            {"points-only-pdf", "Points Merit List · PDF"},
            {"merit-pdf", "Merit list · PDF"},
            {"subject-levels-pdf", "Subject levels · PDF"},
            {"merit-excel", "Merit list · Excel"},
            {"merit-csv", "Merit list · CSV"},
    };

    private void loadAnalysis(final AnalysisState state,
            final TextView status, final LinearLayout body) {
        if (host.gateway == null) {
            status.setText("Offline mode is not set up on this device "
                    + "yet, so there are no native records to show.");
            return;
        }
        final int token = host.loadToken;
        final int request = ++state.requestSeq;
        status.setText("Loading records from this device…");
        host.gateway.loadDatabase(
                new ShellDataGateway.Callback<MukuyuNativeDatabase>() {
                    @Override public void onResult(
                            final MukuyuNativeDatabase database) {
                        if (database == null) {
                            status.setText("Offline records are not "
                                    + "available on this device yet.");
                            return;
                        }
                        final Object[] holder = new Object[1];
                        host.gateway.runBackground(new Runnable() {
                            @Override public void run() {
                                try {
                                    AnalysisAnalytics.Scope scope =
                                            new AnalysisAnalytics.Scope();
                                    scope.yearId = state.yearId;
                                    scope.termId = state.termId;
                                    scope.gradeId = state.gradeId;
                                    scope.streamId = state.streamId;
                                    scope.examId = state.examId;
                                    scope.customWeights = state.customMode
                                            ? new LinkedHashMap<String,
                                                    Double>(
                                                    state.customWeights)
                                            : null;
                                    scope.rankingMode = state.rankingMode;
                                    holder[0] = new OverviewRepository(
                                            database, host.accountId,
                                            host.schoolId)
                                            .loadAnalysis(scope);
                                } catch (Exception failure) {
                                    holder[0] = failure;
                                }
                            }
                        }, new ShellDataGateway.Callback<Boolean>() {
                            @Override public void onResult(Boolean done) {
                                if (token != host.loadToken
                                        || request != state.requestSeq) {
                                    return;
                                }
                                if (holder[0] instanceof Exception) {
                                    String message = ((Exception) holder[0])
                                            .getMessage();
                                    status.setText(message == null
                                            || message.trim().isEmpty()
                                            ? "Records could not be "
                                                    + "loaded. Nothing was "
                                                    + "changed."
                                            : message);
                                    return;
                                }
                                status.setText("");
                                AnalysisAnalytics.Result result =
                                        (AnalysisAnalytics.Result)
                                                holder[0];
                                // Adopt resolved defaults.
                                state.yearId = result.yearId;
                                state.termId = result.termId;
                                state.gradeId = result.gradeId;
                                state.streamId = result.streamId;
                                state.examId = result.examId;
                                renderAnalysis(state, result, status,
                                        body);
                            }

                            @Override public void onError(String message) {
                                if (token == host.loadToken) {
                                    status.setText(message);
                                }
                            }
                        });
                    }

                    @Override public void onError(String message) {
                        if (token == host.loadToken) {
                            status.setText(message);
                        }
                    }
                });
    }

    private boolean analysisCanDownload() {
        return "super_admin".equals(host.role)
                || "admin".equals(host.role)
                || "teacher".equals(host.role);
    }

    private void renderAnalysis(final AnalysisState state,
            final AnalysisAnalytics.Result result,
            final TextView status, final LinearLayout body) {
        state.binding = true;
        body.removeAllViews();
        final Runnable reload = () -> loadAnalysis(state, status, body);
        final Runnable rerender = () ->
                renderAnalysis(state, result, status, body);

        // Header (portal: serif 30 + subtitle + Print analysis).
        body.addView(host.heading("Analysis"));
        TextView subtitle = PortalUi.muted(host,
                "Merit order for one year and term. Compare CAT 1, "
                        + "CAT 2, the average, or a custom weighting, "
                        + "and see the other terms beside it.");
        PortalUi.topMargin(subtitle, 4);
        body.addView(subtitle);
        if (analysisCanDownload()) {
            Button print = new Button(host);
            print.setText("Print analysis");
            print.setAllCaps(false);
            print.setTextSize(14);
            print.setTypeface(PortalUi.sans(host, 600));
            print.setTextColor(0xFFFFFFFF);
            print.setBackground(PortalUi.rounded(0xFFB45309, 0xFF92400E,
                    PortalUi.RADIUS_MD, host));
            print.setPadding(host.dp(12), host.dp(8), host.dp(12),
                    host.dp(8));
            print.setOnClickListener(view -> printAnalysis(state, result));
            PortalUi.topMargin(print, 12);
            body.addView(print);
        } else {
            TextView disabled = PortalUi.muted(host,
                    "Downloads and printing are disabled by the Super "
                            + "Admin for your role.");
            PortalUi.topMargin(disabled, 12);
            body.addView(disabled);
        }

        if (analysisCanDownload()) {
            body.addView(analysisDownloads(state, result, reload,
                    rerender));
        }

        // PeriodBar: year/term selects + Closing/Opening line.
        LinearLayout periodBar = new LinearLayout(host);
        periodBar.setOrientation(LinearLayout.VERTICAL);
        PortalUi.topMargin(periodBar, 24);
        periodBar.addView(analysisSpinner(state, "Academic year",
                namedOptions(result.years), state.yearId,
                id -> {
                    state.yearId = id;
                    host.selection.yearId = id;
                    host.selection.yearExplicit = true;
                    host.persistSelection();
                    reload.run();
                }));
        periodBar.addView(analysisSpinner(state, "Academic term",
                namedOptions(result.terms), state.termId,
                id -> {
                    state.termId = id;
                    host.selection.termId = id;
                    host.selection.termExplicit = true;
                    host.persistSelection();
                    reload.run();
                }));
        TextView periodLine = PortalUi.muted(host, result.periodLine);
        periodLine.setTextSize(12);
        PortalUi.topMargin(periodLine, 8);
        periodBar.addView(periodLine);
        body.addView(periodBar);
        TextView unmarkedHelp = PortalUi.muted(host,
                "No marks means no score recorded for the selected "
                        + "assessment (or Average/Custom). This option "
                        + "changes downloads only; the screen roster "
                        + "and counts "
                        + "remain unchanged.");
        unmarkedHelp.setTextSize(12);
        PortalUi.topMargin(unmarkedHelp, 12);
        body.addView(unmarkedHelp);

        // Term tiles (selected navy).
        if (result.termTiles != null && !result.termTiles.isEmpty()) {
            LinearLayout termRow = PortalUi.row(host);
            PortalUi.topMargin(termRow, 16);
            for (int i = 0; i < result.termTiles.size(); i++) {
                final OverviewAnalytics.Row tile = result.termTiles.get(i);
                final OverviewAnalytics.NamedRow term =
                        result.terms.get(i);
                boolean selected = "selected".equals(tile.detail);
                LinearLayout view = new LinearLayout(host);
                view.setOrientation(LinearLayout.VERTICAL);
                view.setBackground(PortalUi.rounded(
                        selected ? BrandTokens.NAVY : BrandTokens.CARD,
                        selected ? 0 : BrandTokens.LINE,
                        PortalUi.RADIUS_MD, host));
                view.setPadding(host.dp(12), host.dp(8), host.dp(12),
                        host.dp(8));
                TextView label = PortalUi.muted(host, tile.label);
                label.setTextSize(12);
                label.setAllCaps(true);
                if (selected) label.setTextColor(BrandTokens.PAPER);
                view.addView(label);
                TextView value = PortalUi.serifHeading(host, tile.value,
                        24);
                if (selected) value.setTextColor(BrandTokens.PAPER);
                view.addView(value);
                view.setOnClickListener(view2 -> {
                    state.termId = term.id;
                    reload.run();
                });
                LinearLayout.LayoutParams params = PortalUi.weighted();
                if (i > 0) params.leftMargin = host.dp(8);
                termRow.addView(view, params);
            }
            body.addView(termRow);
        }

        // Filters: grade, stream, exam segmented + Average,
        // Position learners by, Save analysis settings.
        LinearLayout filters = new LinearLayout(host);
        filters.setOrientation(LinearLayout.VERTICAL);
        PortalUi.topMargin(filters, 16);
        filters.addView(analysisSpinner(state, "Grade",
                namedOptions(result.grades), state.gradeId,
                id -> {
                    state.gradeId = id;
                    state.streamId = null;
                    reload.run();
                }));
        List<String[]> streamOptions = new ArrayList<String[]>();
        streamOptions.add(new String[]{null, "All streams"});
        streamOptions.addAll(namedOptions(result.streams));
        filters.addView(analysisSpinner(state, "Stream", streamOptions,
                state.streamId,
                id -> {
                    state.streamId = id;
                    reload.run();
                }));
        LinearLayout examRow = PortalUi.row(host);
        examRow.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, PortalUi.RADIUS_MD, host));
        examRow.setPadding(host.dp(4), host.dp(4), host.dp(4),
                host.dp(4));
        PortalUi.topMargin(examRow, 12);
        for (OverviewAnalytics.NamedRow exam : result.exams) {
            examRow.addView(examSegment(state, exam.name,
                    !state.customMode && exam.id != null
                            && exam.id.equals(state.examId),
                    () -> {
                        state.customMode = false;
                        state.examId = exam.id;
                        state.viewSaved = false;
                        reload.run();
                    }), PortalUi.weighted());
        }
        examRow.addView(examSegment(state, "Average",
                !state.customMode && state.examId == null,
                () -> {
                    state.customMode = false;
                    state.examId = null;
                    state.viewSaved = false;
                    reload.run();
                }), PortalUi.weighted());
        examRow.addView(examSegment(state, "Custom", state.customMode,
                () -> {
                    activateCustomWeights(state, result);
                    reload.run();
                }), PortalUi.weighted());
        filters.addView(examRow);
        if (state.customMode) {
            filters.addView(customWeightsPanel(state, result,
                    reload));
        }
        List<String[]> rankingOptions = new ArrayList<String[]>();
        rankingOptions.add(new String[]{"marks", "Total marks"});
        rankingOptions.add(new String[]{"points",
                "Total subject points"});
        filters.addView(analysisSpinner(state, "Position learners by",
                rankingOptions, state.rankingMode,
                id -> {
                    state.rankingMode = id;
                    state.viewSaved = false;
                    reload.run();
                }));
        Button saveView = PortalUi.smallPrimaryButton(host,
                state.viewSaved ? "Settings saved"
                        : "Save analysis settings");
        saveView.setTextSize(14);
        saveView.setOnClickListener(view -> {
            saveAnalysisViewSettings(state);
            state.viewSaved = true;
            rerender.run();
        });
        PortalUi.topMargin(saveView, 12);
        filters.addView(saveView);
        body.addView(filters);

        // Find learner card.
        final LinearLayout rankingHost = new LinearLayout(host);
        rankingHost.setOrientation(LinearLayout.VERTICAL);
        LinearLayout findCard = analysisCard(null, null);
        PortalUi.topMargin(findCard, 16);
        TextView findLabel = PortalUi.filterLabel(host, "Find learner");
        findCard.addView(findLabel);
        final EditText searchField = new EditText(host);
        searchField.setHint("Name, admission number or roll no.");
        searchField.setText(state.search);
        searchField.setSingleLine(true);
        searchField.setContentDescription("Find learner");
        PortalUi.styleInput(searchField);
        PortalUi.topMargin(searchField, 4);
        findCard.addView(searchField);
        List<String> levels = new ArrayList<String>();
        for (AnalysisAnalytics.LearnerRowOut row : result.rows) {
            String level = row.level == null ? "Unassigned"
                    : row.level;
            if (!levels.contains(level)) levels.add(level);
        }
        Collections.sort(levels);
        List<String[]> levelOptions = new ArrayList<String[]>();
        levelOptions.add(new String[]{"all", "All levels"});
        for (String level : levels) {
            levelOptions.add(new String[]{level, level});
        }
        findCard.addView(analysisSpinner(state, "Filter level",
                levelOptions, state.levelFilter,
                id -> {
                    state.levelFilter = id;
                    renderRankingTable(state, result, rankingHost);
                    android.view.View showingView =
                            body.findViewWithTag("analysis-showing");
                    if (showingView instanceof TextView) {
                        updateShowing(state, result,
                                (TextView) showingView);
                    }
                }));
        List<String[]> sortOptions = new ArrayList<String[]>();
        sortOptions.add(new String[]{"performance", "Best to lowest"});
        sortOptions.add(new String[]{"name", "Name A–Z"});
        sortOptions.add(new String[]{"roll", "Roll number"});
        findCard.addView(analysisSpinner(state, "Sort learners",
                sortOptions, state.rankSort,
                id -> {
                    state.rankSort = id;
                    renderRankingTable(state, result, rankingHost);
                }));
        CheckBox admission = analysisCheck("Show admission numbers",
                state.showAdmission, true,
                checked -> {
                    state.showAdmission = checked;
                    renderRankingTable(state, result, rankingHost);
                });
        PortalUi.topMargin(admission, 8);
        findCard.addView(admission);
        Button reset = PortalUi.smallGhostButton(host, "Reset filters");
        reset.setTextSize(14);
        reset.setOnClickListener(view -> {
            state.search = "";
            state.levelFilter = "all";
            state.rankSort = "performance";
            state.showAdmission = true;
            rerender.run();
        });
        PortalUi.topMargin(reset, 8);
        findCard.addView(reset);
        final TextView showing = PortalUi.muted(host, "");
        showing.setTextSize(12);
        showing.setTag("analysis-showing");
        PortalUi.topMargin(showing, 8);
        findCard.addView(showing);
        body.addView(findCard);
        searchField.addTextChangedListener(
                new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s,
                            int start, int count, int after) { }

                    @Override public void onTextChanged(CharSequence s,
                            int start, int before, int count) { }

                    @Override public void afterTextChanged(
                            android.text.Editable s) {
                        if (state.binding) return;
                        state.search = s.toString();
                        renderRankingTable(state, result, rankingHost);
                        updateShowing(state, result, showing);
                    }
                });

        // KPI Info tiles (2x2 on phone).
        for (int i = 0; i < result.kpiTiles.size(); i += 2) {
            LinearLayout row = PortalUi.row(host);
            PortalUi.topMargin(row, i == 0 ? 24 : 12);
            row.addView(analysisInfoTile(result.kpiTiles.get(i)),
                    tileParams(true));
            if (i + 1 < result.kpiTiles.size()) {
                row.addView(analysisInfoTile(result.kpiTiles.get(i + 1)),
                        tileParams(false));
            } else {
                row.addView(new LinearLayout(host), tileParams(false));
            }
            body.addView(row);
        }

        // Charts as native info bars.
        body.addView(analysisChart("Subject means",
                result.subjectMeans));
        body.addView(analysisChart("Stream means", result.streamMeans));

        // Stream performance summary table.
        LinearLayout summary = analysisCard(
                "Stream performance summary",
                "Mean, learner count and top performer for each stream "
                        + "in this grade.");
        PortalUi.topMargin(summary, 16);
        List<String[]> summaryRows = new ArrayList<String[]>();
        for (AnalysisAnalytics.StreamRow row : result.streamSummary) {
            summaryRows.add(new String[]{row.name,
                    Integer.toString(row.learnerCount),
                    OverviewAnalytics.fmt(row.mean), row.topLearner});
        }
        summary.addView(table(new String[]{"Stream", "Learners", "Mean",
                "Top learner"}, summaryRows),
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        host.dp(Math.min(420,
                                72 + summaryRows.size() * 48))));
        body.addView(summary);

        // Advanced learner analytics.
        LinearLayout advanced = analysisCard("Advanced learner analytics",
                "More than ten decision-support indicators calculated "
                        + "from the selected grade, academic year and "
                        + "term. Use these to plan intervention; they do "
                        + "not replace teacher judgement.");
        PortalUi.topMargin(advanced, 16);
        for (int i = 0; i < result.advancedInsights.size(); i += 2) {
            LinearLayout row = PortalUi.row(host);
            PortalUi.topMargin(row, i == 0 ? 16 : 12);
            row.addView(analysisInsightTile(
                    result.advancedInsights.get(i)), tileParams(true));
            if (i + 1 < result.advancedInsights.size()) {
                row.addView(analysisInsightTile(
                        result.advancedInsights.get(i + 1)),
                        tileParams(false));
            } else {
                row.addView(new LinearLayout(host), tileParams(false));
            }
            advanced.addView(row);
        }
        advanced.addView(analysisSubCard(result.topSupport, true));
        advanced.addView(analysisSubCard(result.subjectCoverage, false));
        advanced.addView(analysisSubCard(result.awards, true));
        advanced.addView(analysisSubCard(result.scoreDistribution,
                false));
        LinearLayout trendCard = analysisSubCard(null, true);
        TextView trendTitle = PortalUi.bodySemibold(host,
                "Term trend snapshot");
        trendTitle.setTextColor(BrandTokens.NAVY);
        trendCard.addView(trendTitle);
        TextView trend = PortalUi.muted(host,
                result.trend == null || result.trend.isEmpty()
                        ? "No term results available." : result.trend);
        PortalUi.topMargin(trend, 8);
        trendCard.addView(trend);
        TextView reviewTitle = PortalUi.bodySemibold(host,
                "Learners needing review");
        reviewTitle.setTextColor(BrandTokens.NAVY);
        PortalUi.topMargin(reviewTitle, 16);
        trendCard.addView(reviewTitle);
        TextView review = PortalUi.body(host,
                result.learnersNeedingReview);
        PortalUi.topMargin(review, 4);
        trendCard.addView(review);
        advanced.addView(trendCard);
        body.addView(advanced);

        // Ranking table.
        PortalUi.topMargin(rankingHost, 16);
        body.addView(rankingHost);
        renderRankingTable(state, result, rankingHost);
        updateShowing(state, result, showing);
        state.binding = false;
    }

    private LinearLayout.LayoutParams tileParams(boolean first) {
        LinearLayout.LayoutParams params = PortalUi.weighted();
        if (first) params.rightMargin = host.dp(12);
        return params;
    }

    private List<String[]> namedOptions(
            List<OverviewAnalytics.NamedRow> rows) {
        List<String[]> options = new ArrayList<String[]>();
        if (rows != null) {
            for (OverviewAnalytics.NamedRow row : rows) {
                options.add(new String[]{row.id, row.name});
            }
        }
        return options;
    }

    private interface AnalysisPick {
        void pick(String id);
    }

    private LinearLayout analysisSpinner(final AnalysisState state,
            String label, final List<String[]> options, String selectedId,
            final AnalysisPick pick) {
        LinearLayout block = new LinearLayout(host);
        block.setOrientation(LinearLayout.VERTICAL);
        PortalUi.topMargin(block, 12);
        block.addView(PortalUi.filterLabel(host, label));
        Spinner spinner = new Spinner(host);
        PortalUi.styleSpinner(spinner);
        PortalUi.topMargin(spinner, 4);
        spinner.setContentDescription(label);
        List<String> labels = new ArrayList<String>();
        int selected = 0;
        for (int i = 0; i < options.size(); i++) {
            labels.add(options.get(i)[1]);
            if (selectedId == null ? options.get(i)[0] == null
                    : selectedId.equals(options.get(i)[0])) {
                selected = i;
            }
        }
        spinner.setAdapter(PortalUi.spinnerAdapter(host, labels));
        spinner.setSelection(selected);
        spinner.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(
                            AdapterView<?> parent, View view,
                            int position, long id) {
                        if (state.binding
                                || position >= options.size()) return;
                        String picked = options.get(position)[0];
                        // Spinner posts its initial callback after
                        // layout, when binding is already false:
                        // picking the already-selected value must
                        // not reload/rebuild (flashing/ANR loop).
                        if (picked == null ? selectedId == null
                                : picked.equals(selectedId)) return;
                        pick.pick(picked);
                    }

                    @Override public void onNothingSelected(
                            AdapterView<?> parent) { }
                });
        block.addView(spinner);
        return block;
    }

    private Button examSegment(AnalysisState state, String label,
            boolean selected, final Runnable action) {
        Button button = new Button(host);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setMinHeight(host.dp(36));
        button.setPadding(host.dp(12), host.dp(6), host.dp(12),
                host.dp(6));
        button.setTextColor(selected ? BrandTokens.PAPER
                : BrandTokens.INK);
        button.setBackground(PortalUi.rounded(
                selected ? BrandTokens.NAVY : 0, 0, PortalUi.RADIUS_MD,
                host));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    /**
     * Enter Custom mode, keeping weights already entered/saved;
     * with no positive weight for this term's assessments, start
     * from an equal split so the segment applies immediately and
     * the inputs below show what is being calculated.
     */
    private void activateCustomWeights(AnalysisState state,
            AnalysisAnalytics.Result result) {
        state.customMode = true;
        state.viewSaved = false;
        boolean anyPositive = false;
        for (OverviewAnalytics.NamedRow exam : result.exams) {
            Double weight = state.customWeights.get(exam.id);
            if (weight != null && weight > 0) anyPositive = true;
        }
        if (!anyPositive && !result.exams.isEmpty()) {
            Map<String, Double> equal =
                    new LinkedHashMap<String, Double>();
            double share = 100.0 / result.exams.size();
            for (OverviewAnalytics.NamedRow exam : result.exams) {
                equal.put(exam.id, share);
            }
            state.customWeights = equal;
        }
    }

    /**
     * Custom weights editor: one numeric weight % input per
     * active assessment plus Apply weights. Weights need not
     * add to 100 (they are normalised); 0 or blank excludes an
     * assessment. Invalid input keeps the current calculation
     * and says why, inline and as a message.
     */
    private LinearLayout customWeightsPanel(
            final AnalysisState state,
            final AnalysisAnalytics.Result result,
            final Runnable reload) {
        LinearLayout panel = analysisCard("Custom weights",
                "Each subject score is the weighted mean of the "
                        + "learner's recorded assessments. A missing "
                        + "assessment is excluded and the remaining "
                        + "weights are renormalised; a recorded zero "
                        + "counts. Weights are normalised, so they "
                        + "need not add up to 100.");
        PortalUi.topMargin(panel, 12);
        TextView showing = PortalUi.muted(host, result.customMode
                ? "Showing " + result.examLabel + "."
                : "The saved weights do not match this term's "
                        + "assessments, so " + result.examLabel
                        + " is shown. Enter weights and apply.");
        showing.setTextSize(12);
        PortalUi.topMargin(showing, 8);
        panel.addView(showing);
        final List<OverviewAnalytics.NamedRow> exams = result.exams;
        final List<EditText> fields = new ArrayList<EditText>();
        for (OverviewAnalytics.NamedRow exam : exams) {
            TextView label = PortalUi.filterLabel(host,
                    exam.name + " weight %");
            PortalUi.topMargin(label, 12);
            panel.addView(label);
            EditText field = new EditText(host);
            field.setHint("0");
            field.setSingleLine(true);
            field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                    | android.text.InputType
                            .TYPE_NUMBER_FLAG_DECIMAL);
            field.setContentDescription(exam.name + " weight percent");
            Double weight = state.customWeights.get(exam.id);
            field.setText(weight == null ? ""
                    : formatCustomWeight(weight));
            PortalUi.styleInput(field);
            panel.addView(field);
            fields.add(field);
        }
        final TextView error = PortalUi.muted(host, "");
        error.setTextSize(12);
        error.setTextColor(0xFFB91C1C);
        error.setVisibility(View.GONE);
        PortalUi.topMargin(error, 8);
        panel.addView(error);
        Button apply = PortalUi.smallPrimaryButton(host,
                "Apply weights");
        apply.setTextSize(14);
        apply.setOnClickListener(view -> {
            Map<String, Double> parsed =
                    new LinkedHashMap<String, Double>();
            boolean anyPositive = false;
            for (int i = 0; i < exams.size(); i++) {
                String text = fields.get(i).getText().toString()
                        .trim();
                if (text.isEmpty()) {
                    parsed.put(exams.get(i).id, 0.0);
                    continue;
                }
                double weight;
                try {
                    weight = Double.parseDouble(text);
                } catch (NumberFormatException invalid) {
                    weight = Double.NaN;
                }
                if (Double.isNaN(weight) || Double.isInfinite(weight)
                        || weight < 0) {
                    String message = "Enter a weight of 0 or more "
                            + "for " + exams.get(i).name
                            + " (for example 40). Nothing was "
                            + "changed.";
                    error.setText(message);
                    error.setVisibility(View.VISIBLE);
                    host.showMessage(message);
                    return;
                }
                parsed.put(exams.get(i).id, weight);
                if (weight > 0) anyPositive = true;
            }
            if (!anyPositive) {
                String message = "Give at least one assessment a "
                        + "weight above 0. Nothing was changed.";
                error.setText(message);
                error.setVisibility(View.VISIBLE);
                host.showMessage(message);
                return;
            }
            state.customWeights = parsed;
            state.customMode = true;
            // Apply commits: persist mode + weights so reopening
            // Analysis restores this calculation.
            saveAnalysisViewSettings(state);
            state.viewSaved = true;
            host.showMessage("Custom weights applied.");
            reload.run();
        });
        PortalUi.topMargin(apply, 12);
        panel.addView(apply);
        return panel;
    }

    private static String formatCustomWeight(double weight) {
        String text = String.format(Locale.US, "%.4f", weight);
        if (text.contains(".")) {
            text = text.replaceAll("0+$", "").replaceAll("\\.$", "");
        }
        return text;
    }

    /** Persist mode (CAT/Average/Custom), weights and ranking. */
    private void saveAnalysisViewSettings(AnalysisState state) {
        host.getSharedPreferences("mukuyu.analysis.view.settings",
                android.content.Context.MODE_PRIVATE).edit()
                .putString("mode", state.customMode ? "custom"
                        : state.examId == null ? "avg"
                        : state.examId)
                .putString("customWeights",
                        encodeCustomWeights(state.customWeights))
                .putString("rankingMode", state.rankingMode)
                .apply();
    }

    private static String encodeCustomWeights(
            Map<String, Double> weights) {
        org.json.JSONObject json = new org.json.JSONObject();
        if (weights != null) {
            for (Map.Entry<String, Double> entry
                    : weights.entrySet()) {
                if (entry.getKey() != null
                        && entry.getValue() != null) {
                    try {
                        json.put(entry.getKey(),
                                entry.getValue().doubleValue());
                    } catch (org.json.JSONException ignored) {
                        // Non-finite weights are never stored.
                    }
                }
            }
        }
        return json.toString();
    }

    private static Map<String, Double> decodeCustomWeights(
            String encoded) {
        Map<String, Double> weights =
                new LinkedHashMap<String, Double>();
        if (encoded == null || encoded.trim().isEmpty()) {
            return weights;
        }
        try {
            org.json.JSONObject json =
                    new org.json.JSONObject(encoded);
            java.util.Iterator<String> keys = json.keys();
            while (keys.hasNext()) {
                String examId = keys.next();
                double weight = json.optDouble(examId, Double.NaN);
                if (!Double.isNaN(weight)
                        && !Double.isInfinite(weight)
                        && weight >= 0) {
                    weights.put(examId, weight);
                }
            }
        } catch (org.json.JSONException corrupt) {
            // Corrupt saved weights fall back to no weights; the
            // Custom panel then starts from an equal split.
            weights.clear();
        }
        return weights;
    }

    /** Weighted/Average subject scores display rounded, CAT exact. */
    private static boolean analysisAverageLike(AnalysisState state) {
        return state.customMode || state.examId == null;
    }

    private interface AnalysisCheck {
        void changed(boolean checked);
    }

    private CheckBox analysisCheck(String label, boolean checked,
            boolean enabled, final AnalysisCheck listener) {
        CheckBox box = new CheckBox(host);
        box.setText(label);
        box.setTextSize(14);
        box.setTextColor(BrandTokens.INK);
        box.setChecked(checked);
        box.setEnabled(enabled);
        box.setBackground(PortalUi.rounded(BrandTokens.PAPER,
                BrandTokens.LINE, PortalUi.RADIUS_MD, host));
        box.setPadding(host.dp(12), host.dp(8), host.dp(12), host.dp(8));
        box.setOnCheckedChangeListener(
                (buttonView, isChecked) -> listener.changed(isChecked));
        return box;
    }

    private LinearLayout analysisCard(String title, String subtitle) {
        LinearLayout card = PortalUi.card(host);
        if (title != null) {
            card.addView(PortalUi.cardTitle(host, title));
        }
        if (subtitle != null) {
            TextView sub = PortalUi.muted(host, subtitle);
            sub.setTextSize(12);
            PortalUi.topMargin(sub, 4);
            card.addView(sub);
        }
        return card;
    }

    private LinearLayout analysisInfoTile(OverviewAnalytics.Tile tile) {
        LinearLayout view = new LinearLayout(host);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, PortalUi.RADIUS_MD, host));
        view.setPadding(host.dp(16), host.dp(16), host.dp(16),
                host.dp(16));
        TextView label = PortalUi.muted(host, tile.title);
        label.setTextSize(12);
        view.addView(label);
        TextView value = PortalUi.serifHeading(host, tile.value, 24);
        PortalUi.topMargin(value, 4);
        view.addView(value);
        if (tile.detail != null && !tile.detail.isEmpty()) {
            TextView hint = PortalUi.muted(host, tile.detail);
            hint.setTextSize(12);
            view.addView(hint);
        }
        return view;
    }

    private LinearLayout analysisInsightTile(
            OverviewAnalytics.Tile tile) {
        LinearLayout view = new LinearLayout(host);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setBackground(PortalUi.rounded(BrandTokens.PAPER,
                BrandTokens.LINE, PortalUi.RADIUS_MD, host));
        view.setPadding(host.dp(12), host.dp(12), host.dp(12),
                host.dp(12));
        TextView label = PortalUi.muted(host, tile.title);
        label.setTextSize(12);
        label.setTypeface(PortalUi.sans(host, 600));
        label.setAllCaps(true);
        view.addView(label);
        TextView value = PortalUi.bodySemibold(host, tile.value);
        value.setTextSize(18);
        value.setTextColor(BrandTokens.NAVY);
        PortalUi.topMargin(value, 4);
        view.addView(value);
        if (tile.detail != null && !tile.detail.isEmpty()) {
            TextView detail = PortalUi.muted(host, tile.detail);
            detail.setTextSize(12);
            PortalUi.topMargin(detail, 4);
            view.addView(detail);
        }
        return view;
    }

    private LinearLayout analysisChart(String title,
            List<ParityAnalytics.GroupMean> means) {
        LinearLayout card = analysisCard(title, null);
        PortalUi.topMargin(card, 16);
        if (means != null) {
            for (ParityAnalytics.GroupMean mean : means) {
                LinearLayout block = new LinearLayout(host);
                block.setOrientation(LinearLayout.VERTICAL);
                PortalUi.topMargin(block, 12);
                LinearLayout row = PortalUi.row(host);
                TextView label = PortalUi.body(host, mean.label);
                row.addView(label, PortalUi.weighted());
                TextView value = PortalUi.bodySemibold(host,
                        OverviewAnalytics.fmt(mean.mean));
                value.setTextColor(BrandTokens.NAVY);
                row.addView(value);
                block.addView(row);
                block.addView(progressBar(mean.mean));
                card.addView(block);
            }
        }
        return card;
    }

    private LinearLayout analysisSubCard(OverviewAnalytics.Section section,
            boolean paper) {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(PortalUi.rounded(
                paper ? BrandTokens.PAPER : BrandTokens.CARD,
                BrandTokens.LINE, PortalUi.RADIUS_MD, host));
        card.setPadding(host.dp(12), host.dp(12), host.dp(12),
                host.dp(12));
        PortalUi.topMargin(card, 16);
        if (section == null) return card;
        TextView title = PortalUi.bodySemibold(host, section.title);
        title.setTextColor(BrandTokens.NAVY);
        card.addView(title);
        for (OverviewAnalytics.Row row : section.rows) {
            if (row.barPercent != null) {
                LinearLayout block = new LinearLayout(host);
                block.setOrientation(LinearLayout.VERTICAL);
                PortalUi.topMargin(block, 8);
                LinearLayout line = PortalUi.row(host);
                line.addView(PortalUi.body(host, row.label),
                        PortalUi.weighted());
                TextView value = PortalUi.bodySemibold(host, row.value);
                value.setTextColor(BrandTokens.NAVY);
                line.addView(value);
                block.addView(line);
                block.addView(progressBar(
                        (int) Math.round(row.barPercent), 100));
                card.addView(block);
            } else {
                TextView line = PortalUi.body(host, "");
                line.setText(analysisBold(row.label + " ", row.value));
                PortalUi.topMargin(line, 8);
                card.addView(line);
            }
        }
        return card;
    }

    private CharSequence analysisBold(String bold, String rest) {
        android.text.SpannableString text =
                new android.text.SpannableString(
                        bold + (rest == null ? "" : rest));
        text.setSpan(new android.text.style.TypefaceSpan(
                PortalUi.sans(host, 700)), 0, bold.length(), 0);
        return text;
    }

    private List<AnalysisAnalytics.LearnerRowOut> filteredRanking(
            AnalysisState state, AnalysisAnalytics.Result result) {
        List<AnalysisAnalytics.LearnerRowOut> rows =
                new ArrayList<AnalysisAnalytics.LearnerRowOut>();
        String query = state.search == null ? ""
                : state.search.trim().toLowerCase(Locale.US);
        for (AnalysisAnalytics.LearnerRowOut row : result.rows) {
            OverviewAnalytics.LearnerRow learner = row.board.learner;
            if (!query.isEmpty()
                    && !containsText(learner.name, query)
                    && !containsText(learner.admissionNumber, query)
                    && !containsText(learner.roll, query)) {
                continue;
            }
            String level = row.level == null ? "Unassigned"
                    : row.level;
            if (!"all".equals(state.levelFilter)
                    && !state.levelFilter.equals(level)) {
                continue;
            }
            rows.add(row);
        }
        if ("name".equals(state.rankSort)) {
            Collections.sort(rows,
                    new Comparator<AnalysisAnalytics.LearnerRowOut>() {
                        @Override public int compare(
                                AnalysisAnalytics.LearnerRowOut a,
                                AnalysisAnalytics.LearnerRowOut b) {
                            return String.valueOf(a.board.learner.name)
                                    .compareTo(String.valueOf(
                                            b.board.learner.name));
                        }
                    });
        } else if ("roll".equals(state.rankSort)) {
            Collections.sort(rows,
                    new Comparator<AnalysisAnalytics.LearnerRowOut>() {
                        @Override public int compare(
                                AnalysisAnalytics.LearnerRowOut a,
                                AnalysisAnalytics.LearnerRowOut b) {
                            return Double.compare(
                                    rollValue(a.board.learner.roll),
                                    rollValue(b.board.learner.roll));
                        }
                    });
        }
        return rows;
    }

    private static boolean containsText(String value, String query) {
        return value != null
                && value.toLowerCase(Locale.US).contains(query);
    }

    private void updateShowing(AnalysisState state,
            AnalysisAnalytics.Result result, TextView showing) {
        showing.setText("Showing "
                + filteredRanking(state, result).size() + " of "
                + result.rows.size() + " learners. Positions use "
                + ("points".equals(state.rankingMode)
                        ? "total subject points" : "total marks")
                + " for the selected assessment mode; total marks is "
                + "the default. Search and level filters affect this "
                + "table only; downloads and grade-wide counts include "
                + "everyone in the selected grade/stream, including "
                + "learners without recorded marks.");
    }

    private void renderRankingTable(AnalysisState state,
            AnalysisAnalytics.Result result, LinearLayout hostView) {
        hostView.removeAllViews();
        List<String> headers = new ArrayList<String>();
        headers.add("Pos");
        headers.add("No.");
        if (state.showAdmission) headers.add("Admission No.");
        headers.add("Learner");
        headers.add("Stream");
        for (OverviewAnalytics.NamedRow subject : result.subjects) {
            headers.add(subject.shortLabel());
        }
        headers.add(result.rankingLabel);
        headers.add("Dev");
        headers.add("Level");
        List<String[]> rows = new ArrayList<String[]>();
        boolean pointsMode = "points".equals(state.rankingMode);
        for (AnalysisAnalytics.LearnerRowOut row
                : filteredRanking(state, result)) {
            List<String> cells = new ArrayList<String>();
            cells.add(row.position == 0 ? "—"
                    : Integer.toString(row.position));
            cells.add(row.board.learner.roll == null ? ""
                    : row.board.learner.roll);
            if (state.showAdmission) {
                cells.add(row.board.learner.admissionNumber == null
                        || row.board.learner.admissionNumber.isEmpty()
                        ? "—" : row.board.learner.admissionNumber);
            }
            cells.add(row.board.learner.name);
            cells.add(row.board.streamName == null ? ""
                    : row.board.streamName);
            for (Double score : row.subjectScores) {
                cells.add(score == null ? "—"
                        : analysisAverageLike(state)
                                ? String.format(Locale.US, "%.0f", score)
                                : trimScore(score));
            }
            cells.add(AnalysisAnalytics.fmtDigits(row.rankingScore,
                    pointsMode ? 0 : 2));
            cells.add(row.rankingScore == null
                    || result.rankingMean == null ? "—"
                    : String.format(Locale.US, "%.1f",
                            row.rankingScore - result.rankingMean));
            cells.add(row.level == null ? "—" : row.level);
            rows.add(cells.toArray(new String[cells.size()]));
        }
        if (rows.isEmpty()) {
            TextView empty = PortalUi.muted(host,
                    "No learners with marks for this period yet. "
                            + "Check the academic year and term above, "
                            + "or enter marks first \u2014 missing marks "
                            + "are never counted as zero.");
            empty.setTextSize(13);
            PortalUi.topMargin(empty, 8);
            hostView.addView(empty);
        }
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, PortalUi.RADIUS_MD, host));
        card.addView(table(headers.toArray(new String[headers.size()]),
                rows), new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        host.dp(Math.min(560, 72 + rows.size() * 48))));
        hostView.addView(card);
    }

    private static String trimScore(double score) {
        return score == Math.floor(score)
                ? Long.toString((long) score)
                : String.format(Locale.US, "%s", score);
    }

    // ---- Analysis downloads card ----

    private LinearLayout analysisDownloads(final AnalysisState state,
            final AnalysisAnalytics.Result result,
            final Runnable reload, final Runnable rerender) {
        LinearLayout card = analysisCard("Analysis downloads",
                "Start with Selections to choose and save a report. "
                        + "Use the next tab for a quick merit-list "
                        + "download, or open Preview & analytics to "
                        + "review graphs and report rows before "
                        + "downloading.");
        PortalUi.topMargin(card, 24);
        List<AnalysisAnalytics.LearnerRowOut> previewRows =
                previewRows(state, result);
        // Wrap-content tabs in a horizontal scroller: equal thirds
        // wrapped "Download Merit List" / "Preview & analytics"
        // onto two clipped lines at 360dp.
        LinearLayout tabs = PortalUi.row(host);
        tabs.addView(analysisTab(state, "selections", "Selections",
                0xFF4338CA, rerender), tabParams(false));
        tabs.addView(analysisTab(state, "download",
                "Download Merit List", 0xFF047857, rerender),
                tabParams(true));
        tabs.addView(analysisTab(state, "preview",
                "Preview & analytics (" + previewRows.size() + ")",
                0xFFD97706, rerender), tabParams(true));
        android.widget.HorizontalScrollView tabsScroll =
                new android.widget.HorizontalScrollView(host);
        tabsScroll.setHorizontalScrollBarEnabled(false);
        tabsScroll.setFillViewport(true);
        tabsScroll.addView(tabs,
                new android.widget.HorizontalScrollView.LayoutParams(
                        android.widget.HorizontalScrollView
                                .LayoutParams.WRAP_CONTENT,
                        android.widget.HorizontalScrollView
                                .LayoutParams.WRAP_CONTENT));
        PortalUi.topMargin(tabsScroll, 16);
        card.addView(tabsScroll);
        if ("download".equals(state.tab)) {
            card.addView(analysisDownloadPanel(state, result,
                    previewRows, rerender));
        } else if ("preview".equals(state.tab)) {
            card.addView(analysisPreviewPanel(state, result, previewRows,
                    rerender));
        } else {
            card.addView(analysisSelectionsPanel(state, result, reload,
                    rerender));
        }
        return card;
    }

    private LinearLayout.LayoutParams tabParams(boolean spaced) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        if (spaced) params.leftMargin = host.dp(8);
        return params;
    }

    private Button analysisTab(final AnalysisState state, String tab,
            String label, int colour, final Runnable rerender) {
        boolean selected = tab.equals(state.tab);
        Button button = new Button(host);
        button.setText(label);
        button.setAllCaps(false);
        // maxLines, not setSingleLine: same one-line tab, and the
        // label stays drawable in screenshot tests.
        button.setMaxLines(1);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(host.dp(PortalUi.CONTROL_HEIGHT_DP));
        button.setTextSize(14);
        button.setTypeface(PortalUi.sans(host, 600));
        button.setTextColor(colour);
        button.setBackground(PortalUi.rounded(
                selected ? BrandTokens.withAlpha(colour, 26) : 0,
                selected ? colour : 0, PortalUi.RADIUS_MD, host));
        button.setPadding(host.dp(12), host.dp(8), host.dp(12),
                host.dp(8));
        button.setOnClickListener(view -> {
            state.tab = tab;
            rerender.run();
        });
        return button;
    }

    private List<AnalysisAnalytics.LearnerRowOut> previewRows(
            AnalysisState state, AnalysisAnalytics.Result result) {
        List<AnalysisAnalytics.LearnerRowOut> rows =
                new ArrayList<AnalysisAnalytics.LearnerRowOut>();
        for (AnalysisAnalytics.LearnerRowOut row : result.rows) {
            // Unmarked means no mark in the SELECTED assessment,
            // not no average: a CAT2-only learner must not appear
            // in a CAT1 download. Recorded zero (value 0) stays.
            if (state.includeUnmarked || row.value != null) {
                rows.add(row);
            }
        }
        return rows;
    }

    private LinearLayout analysisSelectionsPanel(
            final AnalysisState state,
            final AnalysisAnalytics.Result result,
            final Runnable reload, final Runnable rerender) {
        LinearLayout panel = new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        PortalUi.topMargin(panel, 16);
        LinearLayout periodBox = new LinearLayout(host);
        periodBox.setOrientation(LinearLayout.VERTICAL);
        periodBox.setBackground(PortalUi.rounded(0xFFEEF2FF, 0xFFC7D2FE,
                PortalUi.RADIUS_MD, host));
        periodBox.setPadding(host.dp(12), host.dp(12), host.dp(12),
                host.dp(12));
        TextView periodTitle = PortalUi.bodySemibold(host,
                "Download period and assessment");
        periodTitle.setTextColor(0xFF1E1B4B);
        periodBox.addView(periodTitle);
        TextView periodSub = PortalUi.muted(host,
                "Choose the academic year, term, and assessment to use "
                        + "in the downloaded Analysis. CAT 1, CAT 2, "
                        + "Average, and Custom (weighted, set in the "
                        + "filters below) recalculate marks, levels, "
                        + "points, and positions for the selected "
                        + "period.");
        periodSub.setTextSize(12);
        PortalUi.topMargin(periodSub, 4);
        periodBox.addView(periodSub);
        periodBox.addView(analysisSpinner(state, "Academic year",
                namedOptions(result.years), state.yearId,
                id -> {
                    state.yearId = id;
                    reload.run();
                }));
        periodBox.addView(analysisSpinner(state, "Term",
                namedOptions(result.terms), state.termId,
                id -> {
                    state.termId = id;
                    reload.run();
                }));
        List<String[]> assessment = new ArrayList<String[]>();
        for (OverviewAnalytics.NamedRow exam : result.exams) {
            assessment.add(new String[]{exam.id, exam.name});
        }
        assessment.add(new String[]{null, "Average of CATs"});
        assessment.add(new String[]{"__custom__",
                result.customMode ? result.examLabel : "Custom"});
        periodBox.addView(analysisSpinner(state, "Assessment",
                assessment,
                state.customMode ? "__custom__" : state.examId,
                id -> {
                    if ("__custom__".equals(id)) {
                        activateCustomWeights(state, result);
                    } else {
                        state.customMode = false;
                        state.examId = id;
                    }
                    state.viewSaved = false;
                    reload.run();
                }));
        panel.addView(periodBox);

        List<String[]> formats = new ArrayList<String[]>();
        for (String[] item : ANALYSIS_FORMATS) formats.add(item);
        panel.addView(analysisSpinner(state, "Report type", formats,
                state.draftFormat,
                id -> {
                    state.draftFormat = id;
                    state.exportSaved = false;
                    rerender.run();
                }));
        List<String[]> layouts = new ArrayList<String[]>();
        layouts.add(new String[]{"landscape", "Landscape"});
        layouts.add(new String[]{"portrait", "Portrait"});
        panel.addView(analysisSpinner(state, "Page layout", layouts,
                state.draftOrientation,
                id -> {
                    state.draftOrientation = id;
                    state.exportSaved = false;
                }));
        panel.addView(spacedCheck(analysisCheck(
                "Include learners with no marks", state.draftUnmarked,
                true, checked -> {
                    state.draftUnmarked = checked;
                    state.exportSaved = false;
                })));
        panel.addView(spacedCheck(analysisCheck(
                "Include graphs and advanced analytics in downloaded "
                        + "PDFs",
                state.draftAnalytics, true, checked -> {
                    state.draftAnalytics = checked;
                    state.exportSaved = false;
                })));
        boolean general = "points-pdf".equals(state.draftFormat);
        panel.addView(spacedCheck(analysisCheck(
                "Include subject levels in General Merit List",
                general && state.draftLevels, general, checked -> {
                    state.draftLevels = checked;
                    state.exportSaved = false;
                })));
        panel.addView(spacedCheck(analysisCheck(
                "Include subject points (always included in Points "
                        + "Merit List)",
                "points-only-pdf".equals(state.draftFormat)
                        || (general && state.draftPoints),
                general, checked -> {
                    state.draftPoints = checked;
                    state.exportSaved = false;
                })));
        TextView note = PortalUi.muted(host,
                "The General Merit List includes marks, subject points "
                        + "and levels. Points Merit List shows marks and "
                        + "subject points only. Every export includes "
                        + "Total Points immediately followed by Total "
                        + "Marks. Preview graphs remain visible; this "
                        + "checkbox only controls whether analytics are "
                        + "added to downloaded PDFs. Learner search only "
                        + "filters the on-screen roster.");
        note.setTextSize(12);
        PortalUi.topMargin(note, 12);
        panel.addView(note);
        Button apply = PortalUi.smallPrimaryButton(host,
                "Apply & save settings");
        apply.setTextSize(14);
        apply.setOnClickListener(view -> {
            state.format = state.draftFormat;
            state.orientation = state.draftOrientation;
            state.includeUnmarked = state.draftUnmarked;
            state.includeAnalytics = state.draftAnalytics;
            state.includeLevels = state.draftLevels;
            state.includePoints = state.draftPoints;
            host.getSharedPreferences("analysis-export-settings",
                    android.content.Context.MODE_PRIVATE).edit()
                    .putString("format", state.format)
                    .putString("orientation", state.orientation)
                    .putBoolean("includeUnmarked", state.includeUnmarked)
                    .putBoolean("includeAnalytics",
                            state.includeAnalytics)
                    .putBoolean("includeSubjectLevels",
                            state.includeLevels)
                    .putBoolean("includeSubjectPoints",
                            state.includePoints)
                    .apply();
            state.exportSaved = true;
            rerender.run();
        });
        PortalUi.topMargin(apply, 12);
        panel.addView(apply);
        TextView saved = PortalUi.muted(host, state.exportSaved
                ? "Applied and saved for this browser."
                : "Save applies these choices to the preview and next "
                        + "download.");
        if (state.exportSaved) saved.setTextColor(0xFF047857);
        PortalUi.topMargin(saved, 8);
        panel.addView(saved);
        return panel;
    }

    private CheckBox spacedCheck(CheckBox box) {
        PortalUi.topMargin(box, 12);
        return box;
    }

    private String meritPeriod(AnalysisState state,
            AnalysisAnalytics.Result result) {
        return result.termLabel + " · " + result.yearLabel + " · "
                + (!state.customMode && state.examId == null
                        ? "Average of CATs" : result.examLabel)
                + " · Ranked by "
                + ("points".equals(state.rankingMode)
                        ? "total subject points" : "total marks");
    }

    private LinearLayout analysisDownloadPanel(
            final AnalysisState state,
            final AnalysisAnalytics.Result result,
            List<AnalysisAnalytics.LearnerRowOut> previewRows,
            final Runnable rerender) {
        LinearLayout panel = new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(PortalUi.rounded(0xFFECFDF5, 0xFFA7F3D0,
                PortalUi.RADIUS_MD, host));
        panel.setPadding(host.dp(16), host.dp(16), host.dp(16),
                host.dp(16));
        PortalUi.topMargin(panel, 16);
        TextView eyebrow = PortalUi.eyebrow(host,
                "QUICK DOWNLOAD · ONE TAP", 0xFF065F46);
        panel.addView(eyebrow);
        TextView title = PortalUi.cardTitle(host, "Download Merit List");
        PortalUi.topMargin(title, 4);
        panel.addView(title);
        TextView sub = PortalUi.muted(host,
                "Download the selected class and stream immediately "
                        + "using the last applied settings. You do not "
                        + "need to open the preview first.");
        PortalUi.topMargin(sub, 4);
        panel.addView(sub);
        panel.addView(analysisPill(state.formatLabel(), 0xFFE0E7FF,
                0xFF312E81));
        panel.addView(analysisPill(result.gradeName
                + (state.streamId == null ? " · All streams"
                        : " · " + result.streamName),
                0xFFE0F2FE, 0xFF075985));
        panel.addView(analysisPill(meritPeriod(state, result),
                0xFFEDE9FE, 0xFF5B21B6));
        panel.addView(analysisPill(previewRows.size() + " learners · "
                + state.orientation, 0xFFFEF3C7, 0xFF92400E));
        panel.addView(analysisDownloadButton(state, result,
                previewRows));
        if (state.exportDirty()) {
            TextView dirty = PortalUi.muted(host,
                    "There are unapplied changes. This quick download "
                            + "uses your last applied settings.");
            dirty.setBackground(PortalUi.rounded(0xFFFFFBEB, 0xFFFCD34D,
                    PortalUi.RADIUS_MD, host));
            dirty.setPadding(host.dp(12), host.dp(12), host.dp(12),
                    host.dp(12));
            PortalUi.topMargin(dirty, 12);
            panel.addView(dirty);
            Button open = PortalUi.smallGhostButton(host,
                    "Open Selections to apply them.");
            open.setOnClickListener(view -> {
                state.tab = "selections";
                rerender.run();
            });
            PortalUi.topMargin(open, 8);
            panel.addView(open);
        } else {
            TextView applied = PortalUi.muted(host,
                    "Your saved selections, include/exclude choices and "
                            + "analytics option are applied to this "
                            + "download.");
            applied.setTextSize(12);
            applied.setTextColor(0xFF065F46);
            PortalUi.topMargin(applied, 12);
            panel.addView(applied);
        }
        return panel;
    }

    private TextView analysisPill(String text, int bg, int fg) {
        TextView pill = new TextView(host);
        pill.setText(text);
        pill.setTextSize(12);
        pill.setTypeface(PortalUi.sans(host, 600));
        pill.setTextColor(fg);
        pill.setBackground(PortalUi.rounded(bg, 0, 999, host));
        pill.setPadding(host.dp(10), host.dp(4), host.dp(10), host.dp(4));
        PortalUi.topMargin(pill, 8);
        return pill;
    }

    private View analysisDownloadButton(final AnalysisState state,
            final AnalysisAnalytics.Result result,
            final List<AnalysisAnalytics.LearnerRowOut> previewRows) {
        // Every portal format downloads on device now: PDF formats
        // and Merit list Excel are generated from the same matrix
        // the Preview tab shows; CSV keeps its existing writer.
        Button download = PortalUi.downloadButton(host,
                "Download " + state.formatLabel(),
                BrandTokens.DOWNLOAD_GREEN);
        download.setEnabled(!previewRows.isEmpty());
        if (previewRows.isEmpty()) download.setAlpha(0.5f);
        download.setOnClickListener(view -> {
            if ("merit-csv".equals(state.format)) {
                exportMeritCsv(state, result, previewRows);
            } else {
                exportAnalysisFile(state, result, previewRows);
            }
        });
        PortalUi.topMargin(download, 16);
        return download;
    }

    /**
     * Offline Analysis PDF / Excel (.xlsx): paginated A4 in the
     * applied orientation, or a real workbook, saved to Downloads.
     * Analytics footer lines follow the applied include-analytics
     * setting; missing marks stay dash, never zero.
     */
    private void exportAnalysisFile(AnalysisState state,
            AnalysisAnalytics.Result result,
            List<AnalysisAnalytics.LearnerRowOut> previewRows) {
        String extension = com.mukuyujuniorschool.portal.parity
                .ExportSheets.extensionFor(state.format);
        if (extension == null || previewRows.isEmpty()) {
            host.showMessage("Nothing to download for this selection "
                    + "yet.");
            return;
        }
        AnalysisMatrix matrix = analysisMatrix(state, result,
                previewRows);
        List<String> footer = null;
        if (state.includeAnalytics) {
            List<String> kpiLines = new ArrayList<String>();
            if (result.kpiTiles != null) {
                for (OverviewAnalytics.Tile tile : result.kpiTiles) {
                    kpiLines.add(joinMeta(tile.title, tile.value));
                }
            }
            footer = com.mukuyujuniorschool.portal.parity.ExportSheets
                    .analyticsLines(kpiLines, result.subjectMeans,
                            result.streamMeans);
            // Subject positions follow the position-by selector,
            // exactly as previewed in the Preview tab.
            footer.addAll(AnalysisAnalytics
                    .subjectPositionLines(result));
        }
        final com.mukuyujuniorschool.portal.reports.MarkListFileWriter
                .Sheet sheet = com.mukuyujuniorschool.portal.parity
                        .ExportSheets.sheet(null, state.formatLabel(),
                                joinMeta(result.gradeName,
                                        state.streamId == null
                                                ? "All streams"
                                                : result.streamName,
                                        meritPeriod(state, result),
                                        previewRows.size()
                                                + " learners"),
                                "Merit list",
                                !"portrait".equals(state.orientation),
                                matrix.headers, matrix.rows, footer);
        final String fileName = slug(result.gradeName) + "-"
                + slug(!state.customMode && state.examId == null
                        ? "average"
                        : result.examLabel)
                + "-merit-list." + extension;
        final String mime = com.mukuyujuniorschool.portal.parity
                .ExportSheets.mimeFor(state.format);
        final boolean pdf = "pdf".equals(extension);
        new Thread(() -> {
            try {
                java.io.File file;
                if (pdf) {
                    file = com.mukuyujuniorschool.portal.reports
                            .MarkListFileWriter.writePdf(host, sheet,
                                    fileName);
                } else {
                    file = com.mukuyujuniorschool.portal.reports
                            .ReportFileActions.reportFile(host, fileName);
                    java.io.FileOutputStream out =
                            new java.io.FileOutputStream(file);
                    try {
                        out.write(com.mukuyujuniorschool.portal.reports
                                .MarkListFileWriter.xlsxBytes(sheet));
                    } finally {
                        out.close();
                    }
                }
                com.mukuyujuniorschool.portal.reports.ReportFileActions
                        .saveToDownloads(host, file, fileName, mime);
                host.runOnUiThread(() -> host.showMessage(
                        state.formatLabel() + " downloaded with "
                                + previewRows.size() + " learners to "
                                + "Downloads/Mukuyu Junior School."));
            } catch (Exception failure) {
                host.runOnUiThread(() -> host.showMessage(
                        state.formatLabel() + " could not be saved: "
                                + failure.getMessage()));
            }
        }).start();
    }

    private void exportMeritCsv(AnalysisState state,
            AnalysisAnalytics.Result result,
            List<AnalysisAnalytics.LearnerRowOut> previewRows) {
        AnalysisAnalytics.Result export =
                new AnalysisAnalytics.Result();
        export.subjects = result.subjects;
        export.rows = previewRows;
        final String csv = AnalysisAnalytics.meritCsv(export);
        final String fileName = slug(result.gradeName) + "-"
                + slug(!state.customMode && state.examId == null
                        ? "average"
                        : result.examLabel)
                + "-merit-list.csv";
        new Thread(() -> {
            try {
                java.io.File file = new java.io.File(host.getCacheDir(),
                        fileName);
                java.io.FileOutputStream out =
                        new java.io.FileOutputStream(file);
                try {
                    out.write(0xEF);
                    out.write(0xBB);
                    out.write(0xBF);
                    out.write(csv.getBytes("UTF-8"));
                } finally {
                    out.close();
                }
                com.mukuyujuniorschool.portal.reports.ReportFileActions
                        .saveToDownloads(host, file, fileName, "text/csv");
                host.runOnUiThread(() -> host.showMessage(
                        "Analysis merit list downloaded with "
                                + previewRows.size() + " learners, "
                                + (state.includeUnmarked ? "including"
                                        : "excluding")
                                + " those without marks."));
            } catch (Exception failure) {
                host.runOnUiThread(() -> host.showMessage(
                        "Merit list CSV could not be saved: "
                                + failure.getMessage()));
            }
        }).start();
    }

    private static String slug(String value) {
        if (value == null) return "";
        return value.toLowerCase(Locale.US)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }

    private LinearLayout analysisPreviewPanel(final AnalysisState state,
            final AnalysisAnalytics.Result result,
            List<AnalysisAnalytics.LearnerRowOut> previewRows,
            final Runnable rerender) {
        LinearLayout panel = new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        PortalUi.topMargin(panel, 16);
        LinearLayout header = new LinearLayout(host);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackground(PortalUi.rounded(BrandTokens.PAPER,
                BrandTokens.LINE, PortalUi.RADIUS_MD, host));
        header.setPadding(host.dp(12), host.dp(12), host.dp(12),
                host.dp(12));
        TextView format = PortalUi.bodySemibold(host,
                state.formatLabel());
        format.setTextColor(BrandTokens.NAVY);
        header.addView(format);
        TextView meta = PortalUi.muted(host, result.gradeName
                + (state.streamId == null ? " · All streams"
                        : " · " + result.streamName)
                + " · " + meritPeriod(state, result) + " · "
                + previewRows.size() + " learners · "
                + state.orientation);
        meta.setTextSize(12);
        header.addView(meta);
        header.addView(analysisDownloadButton(state, result,
                previewRows));
        panel.addView(header);
        if (state.exportDirty()) {
            TextView dirty = PortalUi.muted(host,
                    "You have changed selections. This preview and "
                            + "download still use the last applied "
                            + "settings; go to Selections and choose "
                            + "“Apply & save settings” to update them.");
            dirty.setBackground(PortalUi.rounded(0xFFFFFBEB, 0xFFFCD34D,
                    PortalUi.RADIUS_MD, host));
            dirty.setPadding(host.dp(12), host.dp(12), host.dp(12),
                    host.dp(12));
            PortalUi.topMargin(dirty, 12);
            panel.addView(dirty);
        }

        LinearLayout analytics = analysisCard(
                "Advanced analytics & graphs",
                "These selected-period insights and graphs always "
                        + "appear in Preview. The Selections checkbox "
                        + "controls PDF downloads only.");
        PortalUi.topMargin(analytics, 16);
        analytics.addView(analysisChart("Subject means",
                result.subjectMeans));
        analytics.addView(analysisChart("Stream means",
                result.streamMeans));
        for (int i = 0; i < result.advancedInsights.size(); i += 2) {
            LinearLayout row = PortalUi.row(host);
            PortalUi.topMargin(row, i == 0 ? 16 : 12);
            row.addView(analysisInsightTile(
                    result.advancedInsights.get(i)), tileParams(true));
            if (i + 1 < result.advancedInsights.size()) {
                row.addView(analysisInsightTile(
                        result.advancedInsights.get(i + 1)),
                        tileParams(false));
            } else {
                row.addView(new LinearLayout(host), tileParams(false));
            }
            analytics.addView(row);
        }
        analytics.addView(analysisSubCard(result.scoreDistribution,
                true));
        LinearLayout trendCard = analysisSubCard(null, true);
        TextView trendTitle = PortalUi.bodySemibold(host,
                "Term trend & learners to review");
        trendTitle.setTextColor(BrandTokens.NAVY);
        trendCard.addView(trendTitle);
        TextView trend = PortalUi.muted(host,
                result.trend == null || result.trend.isEmpty()
                        ? "No term results available." : result.trend);
        PortalUi.topMargin(trend, 4);
        trendCard.addView(trend);
        TextView review = PortalUi.body(host,
                result.learnersNeedingReview);
        PortalUi.topMargin(review, 12);
        trendCard.addView(review);
        analytics.addView(trendCard);
        // Subject positions (ranked by the position-by selector);
        // the same lines ride the PDF/XLSX analytics footer.
        LinearLayout positionsCard = analysisSubCard(null, true);
        TextView positionsTitle = PortalUi.bodySemibold(host,
                "Subject positions");
        positionsTitle.setTextColor(BrandTokens.NAVY);
        positionsCard.addView(positionsTitle);
        for (String line : AnalysisAnalytics
                .subjectPositionLines(result)) {
            TextView positionLine = PortalUi.muted(host, line);
            positionLine.setTextSize(12);
            PortalUi.topMargin(positionLine, 4);
            positionsCard.addView(positionLine);
        }
        analytics.addView(positionsCard);
        panel.addView(analytics);

        TextView rowsTitle = PortalUi.serifHeading(host,
                "Report rows preview", 18);
        PortalUi.topMargin(rowsTitle, 16);
        panel.addView(rowsTitle);
        boolean points = "points-pdf".equals(state.format)
                || "points-only-pdf".equals(state.format);
        boolean pointsOnly = "points-only-pdf".equals(state.format);
        TextView rowsSub = PortalUi.muted(host,
                "One learner per row. "
                        + (pointsOnly
                                ? "Subject marks and points only; levels "
                                        + "are omitted."
                                : points
                                        ? "General Merit List: subject "
                                                + "marks, selected "
                                                + "points/levels, and "
                                                + "overall level."
                                        : "Subject columns match the "
                                                + "selected report type.")
                        + " Total Points is followed by Total Marks.");
        rowsSub.setTextSize(12);
        PortalUi.topMargin(rowsSub, 4);
        panel.addView(rowsSub);
        LinearLayout key = PortalUi.row(host);
        PortalUi.topMargin(key, 8);
        key.addView(analysisPill("Marks · blue", 0xFFEFF6FF,
                0xFF1E40AF));
        key.addView(analysisPill("Points · purple", 0xFFFAF5FF,
                0xFF6B21A8));
        key.addView(analysisPill("Levels · orange", 0xFFFFF7ED,
                0xFF9A3412));
        panel.addView(key);

        AnalysisMatrix matrix = analysisMatrix(state, result,
                previewRows);
        List<String> headers = matrix.headers;
        List<String[]> rows = matrix.rows;
        panel.addView(table(headers.toArray(new String[headers.size()]),
                rows), new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        host.dp(Math.min(560, 72 + rows.size() * 48))));
        return panel;
    }

    /** Preview/download matrix: one definition for both. */
    private static final class AnalysisMatrix {
        final List<String> headers = new ArrayList<String>();
        final List<String[]> rows = new ArrayList<String[]>();
    }

    private AnalysisMatrix analysisMatrix(AnalysisState state,
            AnalysisAnalytics.Result result,
            List<AnalysisAnalytics.LearnerRowOut> previewRows) {
        boolean points = "points-pdf".equals(state.format)
                || "points-only-pdf".equals(state.format);
        boolean pointsOnly = "points-only-pdf".equals(state.format);
        AnalysisMatrix matrix = new AnalysisMatrix();
    
    matrix.headers.add("Pos");
    matrix.headers.add("No.");
    matrix.headers.add("Admission");
    matrix.headers.add("Learner");
    matrix.headers.add("Stream");
    for (OverviewAnalytics.NamedRow subject : result.subjects) {
        matrix.headers.add(subject.shortLabel());
    }
    matrix.headers.add(points ? "Total points" : "Mean");
    if (!points) matrix.headers.add("Total points");
    matrix.headers.add("Total marks");
    if (!pointsOnly) matrix.headers.add("Level / pts");
    
    for (AnalysisAnalytics.LearnerRowOut row : previewRows) {
        List<String> cells = new ArrayList<String>();
        cells.add(row.position == 0 ? "—"
                : Integer.toString(row.position));
        cells.add(row.board.learner.roll == null ? ""
                : row.board.learner.roll);
        cells.add(row.board.learner.admissionNumber == null
                || row.board.learner.admissionNumber.isEmpty()
                ? "—" : row.board.learner.admissionNumber);
        cells.add(row.board.learner.name);
        cells.add(row.board.streamName == null ? ""
                : row.board.streamName);
        for (int i = 0; i < row.subjectScores.size(); i++) {
            Double score = row.subjectScores.get(i);
            if (score == null) {
                cells.add("—");
                continue;
            }
            String label = String.format(Locale.US, "%.0f", score);
            if ("points-pdf".equals(state.format)) {
                if (state.includeLevels) {
                    label += "·" + (row.subjectLevels.get(i) == null
                            ? "—" : row.subjectLevels.get(i));
                }
                if (state.includePoints) {
                    label += "·" + (row.subjectPoints.get(i) == null
                            ? "—" : row.subjectPoints.get(i) + "p");
                }
            } else if (pointsOnly) {
                label += "·" + (row.subjectPoints.get(i) == null
                        ? "—" : row.subjectPoints.get(i) + "p");
            } else if ("subject-levels-pdf".equals(state.format)) {
                label = (analysisAverageLike(state) ? label
                        : trimScore(score)) + " · "
                        + (row.subjectLevels.get(i) == null ? "—"
                                : row.subjectLevels.get(i));
            } else if (!analysisAverageLike(state)) {
                label = trimScore(score);
            }
            cells.add(label);
        }
        if (points) {
            cells.add(row.totalPoints == null ? "—"
                    : Integer.toString(row.totalPoints));
        } else {
            cells.add(OverviewAnalytics.fmt(row.value));
            cells.add(row.totalPoints == null ? "—"
                    : Integer.toString(row.totalPoints));
        }
        cells.add(AnalysisAnalytics.fmtDigits(row.totalMarks, 0));
        if (!pointsOnly) {
            cells.add(points
                    ? (row.level == null ? "—"
                            : row.level) + " · "
                            + (row.levelPoints == null ? "—"
                                    : row.levelPoints)
                            + " pts"
                    : row.level == null ? "—"
                            : row.level);
        }
        matrix.rows.add(cells.toArray(new String[cells.size()]));
    }
        return matrix;
    }

    private void printAnalysis(AnalysisState state,
            AnalysisAnalytics.Result result) {
        StringBuilder html = new StringBuilder();
        html.append("<html><head><meta charset=\"utf-8\"><style>")
                .append("body{font-family:sans-serif;color:#102b49}")
                .append("table{border-collapse:collapse;width:100%}")
                .append("th,td{border:1px solid #e3dac8;padding:4px;"
                        + "font-size:11px;text-align:left}")
                .append("th{background:#f7f1e5;text-transform:uppercase}")
                .append("</style></head><body>");
        html.append("<h1>Analysis</h1><p>")
                .append(escapeHtml(result.gradeName)).append(" · ")
                .append(escapeHtml(state.streamId == null
                        ? "All streams" : result.streamName))
                .append(" · ").append(escapeHtml(meritPeriod(state,
                        result)))
                .append("</p><table><tr><th>Pos</th><th>No.</th>")
                .append("<th>Learner</th><th>Stream</th>");
        for (OverviewAnalytics.NamedRow subject : result.subjects) {
            html.append("<th>").append(escapeHtml(subject.shortLabel()))
                    .append("</th>");
        }
        html.append("<th>").append(escapeHtml(result.rankingLabel))
                .append("</th><th>Dev</th><th>Level</th></tr>");
        boolean pointsMode = "points".equals(state.rankingMode);
        for (AnalysisAnalytics.LearnerRowOut row
                : filteredRanking(state, result)) {
            html.append("<tr><td>")
                    .append(row.position == 0 ? "—" : row.position)
                    .append("</td><td>")
                    .append(escapeHtml(row.board.learner.roll))
                    .append("</td><td>")
                    .append(escapeHtml(row.board.learner.name))
                    .append("</td><td>")
                    .append(escapeHtml(row.board.streamName))
                    .append("</td>");
            for (Double score : row.subjectScores) {
                html.append("<td>").append(score == null ? "—"
                        : analysisAverageLike(state)
                                ? String.format(Locale.US, "%.0f", score)
                                : trimScore(score)).append("</td>");
            }
            html.append("<td>").append(AnalysisAnalytics.fmtDigits(
                    row.rankingScore, pointsMode ? 0 : 2)).append("</td>");
            html.append("<td>").append(row.rankingScore == null
                    || result.rankingMean == null ? "—"
                    : String.format(Locale.US, "%.1f",
                            row.rankingScore - result.rankingMean))
                    .append("</td>");
            html.append("<td>").append(escapeHtml(
                    row.level == null ? "—" : row.level))
                    .append("</td></tr>");
        }
        html.append("</table></body></html>");
        android.webkit.WebView webView = new android.webkit.WebView(host);
        webView.setWebViewClient(new android.webkit.WebViewClient() {
            @Override public void onPageFinished(
                    android.webkit.WebView view, String url) {
                android.print.PrintManager manager =
                        (android.print.PrintManager) host.getSystemService(
                                android.content.Context.PRINT_SERVICE);
                if (manager != null) {
                    manager.print("Analysis",
                            view.createPrintDocumentAdapter("Analysis"),
                            new android.print.PrintAttributes.Builder()
                                    .setMediaSize(android.print
                                            .PrintAttributes.MediaSize
                                            .ISO_A4.asLandscape())
                                    .build());
                    host.showMessage(
                            "Print dialog opened for the class "
                                    + "analysis.");
                } else {
                    host.showMessage(
                            "Printing is unavailable on this device.");
                }
            }
        });
        webView.loadDataWithBaseURL(null, html.toString(), "text/html",
                "UTF-8", null);
    }

    private static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    // ------------------------------------------------------------------
    // Mark lists / Students progress / My results
    // (only these sections of ParityScreens were edited in this tranche)
    // ------------------------------------------------------------------

    private interface DbWork<T> {
        T run(MukuyuNativeDatabase database) throws Exception;
    }

    /** Load from Room off the main thread (marklists/progress/results). */

    private android.widget.Spinner labelledSpinner(LinearLayout parent,
                                                   String label,
                                                   List<String> options) {
        TextView caption = PortalUi.filterLabel(host, label);
        PortalUi.topMargin(caption, 12);
        parent.addView(caption);
        android.widget.Spinner spinner = new android.widget.Spinner(host);
        PortalUi.styleSpinner(spinner);
        PortalUi.topMargin(spinner, 4);
        spinner.setContentDescription(label);
        spinner.setAdapter(PortalUi.spinnerAdapter(host, options));
        parent.addView(spinner);
        return spinner;
    }

    private static String scoreText(Double score) {
        if (score == null) return "";
        return score.doubleValue() == Math.floor(score.doubleValue())
                ? Long.toString(Math.round(score.doubleValue()))
                : String.format(java.util.Locale.US, "%.1f", score);
    }

    private static int rollValue(String roll) {
        if (roll == null) return Integer.MAX_VALUE;
        try {
            double value = Double.parseDouble(roll.trim());
            return value == Math.floor(value) && value >= 1
                    ? (int) value : Integer.MAX_VALUE;
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    // ------------------------------------------------------------------
    // Mark lists: compact download form, NO preview table (portal)
    // ------------------------------------------------------------------

    View markLists() {
        LinearLayout column = host.pageColumn();
        column.addView(host.heading("Mark lists"));
        column.addView(host.bodyText("Download the complete stream "
                + "roster as a paginated PDF or a real Excel workbook. "
                + "Choose page orientation for either format."));
        final TextView status = host.bodyText("");
        final TextView rosterLine = host.bodyText("");
        final List<ShellDataGateway.Option> subjectOptions =
                new ArrayList<ShellDataGateway.Option>();
        final android.widget.Spinner[] subjectSpinner =
                new android.widget.Spinner[1];
        final android.widget.Spinner[] orientationSpinner =
                new android.widget.Spinner[1];
        final android.widget.CheckBox[] includeMarks =
                new android.widget.CheckBox[1];
        final EditText[] blankRowsField = new EditText[1];
        final Runnable[] refreshRoster = new Runnable[1];
        final Button[] downloadButtons = new Button[2];
        refreshRoster[0] = new Runnable() {
            @Override public void run() {
                ShellSelection selection = host.selection;
                if (selection.gradeId == null
                        || selection.streamId == null) {
                    rosterLine.setText("Choose grade and stream.");
                    setMarkListDownloadsEnabled(downloadButtons, false);
                    return;
                }
                final String gradeId = selection.gradeId;
                final String streamId = selection.streamId;
                loadDb(status, database -> database.learnerDao()
                                .activeClassRosterCount(host.accountId, gradeId,
                                        streamId),
                        count -> {
                            rosterLine.setText(count
                                + " learner(s) in this stream will be "
                                + "included. Long lists automatically "
                                + "continue on additional PDF pages.");
                            setMarkListDownloadsEnabled(
                                    downloadButtons, count > 0);
                        }));
            }
        };
        column.addView(picker("marklists", refreshRoster[0],
                ShellSelectionView.Field.YEAR, ShellSelectionView.Field.TERM,
                ShellSelectionView.Field.GRADE, ShellSelectionView.Field.STREAM,
                ShellSelectionView.Field.EXAM));
        LinearLayout card = PortalUi.card(host);
        PortalUi.topMargin(card, 16);
        column.addView(card);
        List<String> subjectLabels = new ArrayList<String>();
        subjectLabels.add("All subjects");
        subjectSpinner[0] = labelledSpinner(card, "Subject", subjectLabels);
        List<String> orientations = new ArrayList<String>();
        orientations.add("Portrait");
        orientations.add("Landscape");
        orientationSpinner[0] = labelledSpinner(card, "Page orientation",
                orientations);
        orientationSpinner[0].setSelection(1);
        includeMarks[0] = new android.widget.CheckBox(host);
        includeMarks[0].setText("Include marks already entered");
        includeMarks[0].setTextSize(14);
        includeMarks[0].setTextColor(BrandTokens.INK);
        includeMarks[0].setTypeface(PortalUi.sans(host, 400));
        includeMarks[0].setChecked(true);
        includeMarks[0].setMinHeight(host.dp(48));
        PortalUi.topMargin(includeMarks[0], 8);
        card.addView(includeMarks[0]);
        TextView blankLabel = PortalUi.filterLabel(host,
                "Extra blank rows");
        PortalUi.topMargin(blankLabel, 12);
        card.addView(blankLabel);
        blankRowsField[0] = new EditText(host);
        blankRowsField[0].setText("0");
        blankRowsField[0].setInputType(
                android.text.InputType.TYPE_CLASS_NUMBER);
        blankRowsField[0].setContentDescription("Extra blank rows");
        PortalUi.styleInput(blankRowsField[0]);
        PortalUi.topMargin(blankRowsField[0], 4);
        card.addView(blankRowsField[0]);
        column.addView(rosterLine);
        column.addView(status);
        Button downloadPdf = PortalUi.downloadButton(host,
                "Download PDF mark list", BrandTokens.DOWNLOAD_ROSE);
        downloadButtons[0] = downloadPdf;
        downloadPdf.setOnClickListener(view -> downloadMarkList(status,
                subjectOptions, subjectSpinner[0], orientationSpinner[0],
                includeMarks[0], blankRowsField[0], true));
        column.addView(downloadPdf);
        Button downloadExcel = PortalUi.downloadButton(host,
                "Download Excel workbook (.xlsx)",
                BrandTokens.DOWNLOAD_BLUE);
        downloadButtons[1] = downloadExcel;
        setMarkListDownloadsEnabled(downloadButtons, false);
        downloadExcel.setOnClickListener(view -> downloadMarkList(status,
                subjectOptions, subjectSpinner[0], orientationSpinner[0],
                includeMarks[0], blankRowsField[0], false));
        column.addView(downloadExcel);
        if (host.gateway != null) {
            host.gateway.loadStructure(
                    new ShellDataGateway.Callback<
                            ShellDataGateway.Structure>() {
                        @Override public void onResult(
                                ShellDataGateway.Structure structure) {
                            subjectOptions.clear();
                            List<String> labels =
                                    new ArrayList<String>();
                            labels.add("All subjects");
                            if (structure.subjects != null) {
                                subjectOptions.addAll(structure.subjects);
                                for (ShellDataGateway.Option subject
                                        : structure.subjects) {
                                    labels.add(subject.label);
                                }
                            }
                            subjectSpinner[0].setAdapter(
                                    PortalUi.spinnerAdapter(host, labels));
                        }
                        @Override public void onError(String message) {
                            status.setText(message);
                        }
                    });
        }
        refreshRoster[0].run();
        return host.scroll(column);
    }

    private static void setMarkListDownloadsEnabled(
            Button[] buttons, boolean enabled) {
        for (Button button : buttons) {
            if (button == null) continue;
            button.setEnabled(enabled);
            button.setAlpha(enabled ? 1f : 0.5f);
        }
    }

    private void downloadMarkList(final TextView status,
            final List<ShellDataGateway.Option> subjectOptions,
            final android.widget.Spinner subjectSpinner,
            final android.widget.Spinner orientationSpinner,
            final android.widget.CheckBox includeMarks,
            final EditText blankRowsField, final boolean pdf) {
        final ShellSelection selection = host.selection.copy();
        if (selection.gradeId == null || selection.streamId == null
                || selection.yearId == null || selection.termId == null
                || selection.examId == null) {
            status.setText("Choose year, term, grade, stream and "
                    + "assessment first.");
            return;
        }
        int blankRows = 0;
        try {
            blankRows = Integer.parseInt(
                    blankRowsField.getText().toString().trim());
        } catch (Exception ignored) {
            blankRows = 0;
        }
        final int extraBlankRows = Math.max(0, Math.min(40, blankRows));
        final boolean filled = includeMarks.isChecked();
        final boolean landscape =
                orientationSpinner.getSelectedItemPosition() == 1;
        int subjectIndex = subjectSpinner.getSelectedItemPosition() - 1;
        final String subjectId = subjectIndex >= 0
                && subjectIndex < subjectOptions.size()
                ? subjectOptions.get(subjectIndex).id : null;
        final String subjectLabel = subjectIndex >= 0
                && subjectIndex < subjectOptions.size()
                ? subjectOptions.get(subjectIndex).label : "All subjects";
        status.setText(pdf ? "Preparing PDF mark list\u2026"
                : "Preparing Excel workbook\u2026");
        loadDb(status, database -> {
            List<com.mukuyujuniorschool.portal.structured.LearnerEntity>
                    roster = new ArrayList<
                    com.mukuyujuniorschool.portal.structured.LearnerEntity>(
                    database.learnerDao().activeClassRosterPage(host.accountId,
                            selection.gradeId, selection.streamId,
                            20000, 0));
            java.util.Collections.sort(roster,
                    new java.util.Comparator<
                            com.mukuyujuniorschool.portal.structured
                                    .LearnerEntity>() {
                        @Override public int compare(
                                com.mukuyujuniorschool.portal.structured
                                        .LearnerEntity a,
                                com.mukuyujuniorschool.portal.structured
                                        .LearnerEntity b) {
                            int byRoll = Integer.compare(rollValue(a.roll),
                                    rollValue(b.roll));
                            return byRoll != 0 ? byRoll
                                    : safe(a.fullName).compareToIgnoreCase(
                                            safe(b.fullName));
                        }
                    });
            List<com.mukuyujuniorschool.portal.structured.SubjectEntity>
                    subjects = database.structureDao().subjectsPage(
                            host.accountId, 500, 0);
            Map<String, Double> scores =
                    new java.util.HashMap<String, Double>();
            if (filled) {
                for (com.mukuyujuniorschool.portal.structured.MarkEntity
                        mark : database.marksDao().marksForPeriodExam(
                                host.accountId, selection.yearId,
                                selection.termId, selection.examId,
                                20000, 0)) {
                    if (mark.score != null) {
                        scores.put(mark.learnerId + "|" + mark.subjectId,
                                mark.score);
                    }
                }
            }
            com.mukuyujuniorschool.portal.reports.MarkListFileWriter.Sheet
                    sheet = new com.mukuyujuniorschool.portal.reports
                            .MarkListFileWriter.Sheet();
            com.mukuyujuniorschool.portal.structured.SchoolProfileEntity
                    profile = database.structureDao().schoolProfile(
                            host.accountId);
            if (profile != null && profile.name != null
                    && !profile.name.trim().isEmpty()) {
                sheet.schoolName = profile.name.trim();
            }
            sheet.title = safe(selection.gradeLabel) + " "
                    + safe(selection.streamLabel) + " mark list";
            sheet.subtitle = safe(selection.termLabel) + " "
                    + safe(selection.yearLabel) + " \u00b7 "
                    + safe(selection.examLabel) + " \u00b7 " + subjectLabel;
            sheet.landscape = landscape;
            sheet.blankRows = extraBlankRows;
            List<String> headers = new ArrayList<String>();
            headers.add("Roll");
            headers.add("Admission Number");
            headers.add("Learner Name");
            headers.add("Gender");
            if (subjectId != null) {
                headers.add("Score");
            } else {
                for (com.mukuyujuniorschool.portal.structured.SubjectEntity
                        subject : subjects) {
                    headers.add(subject.name);
                }
            }
            sheet.headers = headers.toArray(new String[0]);
            sheet.rows = new ArrayList<String[]>();
            for (com.mukuyujuniorschool.portal.structured.LearnerEntity
                    learner : roster) {
                List<String> row = new ArrayList<String>();
                row.add(rollValue(learner.roll) == Integer.MAX_VALUE
                        ? "" : learner.roll.trim());
                row.add(safe(learner.admissionNumber));
                row.add(safe(learner.fullName));
                row.add(safe(learner.gender));
                if (subjectId != null) {
                    row.add(scoreText(scores.get(
                            learner.id + "|" + subjectId)));
                } else {
                    for (com.mukuyujuniorschool.portal.structured
                            .SubjectEntity subject : subjects) {
                        row.add(scoreText(scores.get(
                                learner.id + "|" + subject.id)));
                    }
                }
                sheet.rows.add(row.toArray(new String[0]));
            }
            String stem = (safe(selection.gradeLabel) + "-"
                    + safe(selection.streamLabel) + "-"
                    + safe(selection.yearLabel) + "-"
                    + safe(selection.termLabel) + "-"
                    + (subjectId == null ? "all" : subjectLabel)
                    + "-marklist").replaceAll("[^A-Za-z0-9._-]+", "_");
            if (pdf) {
                java.io.File file = com.mukuyujuniorschool.portal.reports
                        .MarkListFileWriter.writePdf(host, sheet,
                                stem + ".pdf");
                com.mukuyujuniorschool.portal.reports.ReportFileActions
                        .saveToDownloads(host, file, stem + ".pdf",
                                "application/pdf");
                return "PDF mark list downloaded in "
                        + (landscape ? "landscape" : "portrait")
                        + " orientation with " + roster.size()
                        + " learner row(s), saved to Downloads/"
                        + "Mukuyu Junior School.";
            }
            java.io.File file = com.mukuyujuniorschool.portal.reports
                    .ReportFileActions.reportFile(host, stem + ".xlsx");
            java.io.FileOutputStream out =
                    new java.io.FileOutputStream(file);
            try {
                out.write(com.mukuyujuniorschool.portal.reports
                        .MarkListFileWriter.xlsxBytes(sheet));
            } finally {
                out.close();
            }
            com.mukuyujuniorschool.portal.reports.ReportFileActions
                    .saveToDownloads(host, file, stem + ".xlsx",
                            "application/vnd.openxmlformats-officedocument"
                                    + ".spreadsheetml.sheet");
            return "Excel workbook downloaded with " + roster.size()
                    + " learner row(s), saved to Downloads/"
                    + "Mukuyu Junior School.";
        }, message -> status.setText(message));
    }

    // ------------------------------------------------------------------
    // Students progress: portal filter card + exam columns table
    // ------------------------------------------------------------------

    private static final class ProgressData {
        List<String> examLabels = new ArrayList<String>();
        // Each row: name, admission, grade, stream, values..., change
        List<String[]> tableRows = new ArrayList<String[]>();
        List<String[]> csvRows = new ArrayList<String[]>();
        List<String[]> pdfRows = new ArrayList<String[]>();
        List<String> gradeIds = new ArrayList<String>();
        List<String> streamIds = new ArrayList<String>();
        String strip = "";
        int studentCount;
    }

    View studentsProgress() {
        LinearLayout column = host.pageColumn();
        column.addView(PortalUi.eyebrow(host, "TEACHER AND ADMIN VIEW",
                0xFF047857));
        column.addView(host.heading("Students progress"));
        column.addView(host.bodyText("Compare students across any "
                + "combination of academic years, terms, exams, subjects, "
                + "grades, and streams. Positive change compares the "
                + "first selected exam with the latest selected exam."));
        final TextView pill = PortalUi.chip(host, "0 students",
                0xFFD1FAE5, 0xFF065F46);
        // Portal pill hugs its text; a column child stretched it
        // full-width across the page.
        LinearLayout.LayoutParams pillParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        pillParams.topMargin = host.dp(8);
        pillParams.gravity = android.view.Gravity.START;
        column.addView(pill, pillParams);
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        final List<ShellDataGateway.Option> subjectOptions =
                new ArrayList<ShellDataGateway.Option>();
        final android.widget.Spinner[] subjectSpinner =
                new android.widget.Spinner[1];
        final ProgressData[] current = new ProgressData[1];
        final Runnable[] reload = new Runnable[1];
        reload[0] = new Runnable() {
            @Override public void run() {
                loadProgress(status, body, pill, subjectOptions,
                        subjectSpinner[0], current);
            }
        };
        column.addView(picker("students-progress", reload[0],
                ShellSelectionView.Field.YEAR, ShellSelectionView.Field.TERM,
                ShellSelectionView.Field.GRADE,
                ShellSelectionView.Field.STREAM));
        LinearLayout card = PortalUi.card(host);
        PortalUi.topMargin(card, 16);
        column.addView(card);
        List<String> subjectLabels = new ArrayList<String>();
        subjectLabels.add("All subjects (overall)");
        subjectSpinner[0] = labelledSpinner(card, "Subject",
                subjectLabels);
        subjectSpinner[0].setOnItemSelectedListener(
                new android.widget.AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(
                            android.widget.AdapterView<?> parent, View view,
                            int position, long id) {
                        reload[0].run();
                    }
                    @Override public void onNothingSelected(
                            android.widget.AdapterView<?> parent) { }
                });
        TextView note = PortalUi.muted(host,
                "Tap a selector to check or uncheck as many years, "
                        + "terms, and exams as needed. On this device one "
                        + "year and term are chosen above and every exam "
                        + "for the term is shown.");
        note.setTextSize(12);
        PortalUi.topMargin(note, 8);
        card.addView(note);
        String[][] downloads = {
                {"Download class progress CSV", "class", "csv"},
                {"Download stream progress CSV", "stream", "csv"},
                {"Download grade progress CSV", "grade", "csv"},
                {"Download class progress PDF", "class", "pdf"},
                {"Download stream progress PDF", "stream", "pdf"},
                {"Download grade progress PDF", "grade", "pdf"}};
        int[] colours = {BrandTokens.DOWNLOAD_GREEN,
                BrandTokens.DOWNLOAD_BLUE, 0xFF6D28D9,
                BrandTokens.DOWNLOAD_ROSE, BrandTokens.DOWNLOAD_ROSE,
                BrandTokens.DOWNLOAD_ROSE};
        for (int i = 0; i < downloads.length; i++) {
            final String scope = downloads[i][1];
            final boolean pdf = "pdf".equals(downloads[i][2]);
            Button button = PortalUi.downloadButton(host, downloads[i][0],
                    colours[i]);
            button.setOnClickListener(view -> downloadProgress(status,
                    current[0], scope, pdf));
            card.addView(button);
        }
        column.addView(status);
        column.addView(body);
        column.addView(host.bodyText("Progress and downloads use every "
                + "selected year\u2013term\u2013exam combination. Student "
                + "results remain subject to the existing marks-view "
                + "permissions."));
        if (host.gateway != null) {
            host.gateway.loadStructure(
                    new ShellDataGateway.Callback<
                            ShellDataGateway.Structure>() {
                        @Override public void onResult(
                                ShellDataGateway.Structure structure) {
                            subjectOptions.clear();
                            List<String> labels =
                                    new ArrayList<String>();
                            labels.add("All subjects (overall)");
                            if (structure.subjects != null) {
                                subjectOptions.addAll(structure.subjects);
                                for (ShellDataGateway.Option subject
                                        : structure.subjects) {
                                    labels.add(subject.label);
                                }
                            }
                            subjectSpinner[0].setAdapter(
                                    PortalUi.spinnerAdapter(host, labels));
                        }
                        @Override public void onError(String message) {
                            status.setText(message);
                        }
                    });
        }
        reload[0].run();
        return host.scroll(column);
    }

    private void loadProgress(final TextView status,
            final LinearLayout body, final TextView pill,
            final List<ShellDataGateway.Option> subjectOptions,
            final android.widget.Spinner subjectSpinner,
            final ProgressData[] current) {
        final ShellSelection selection = host.selection.copy();
        if (selection.yearId == null || selection.termId == null
                || selection.gradeId == null
                || selection.streamId == null) {
            status.setText("Choose year, term, grade and stream.");
            return;
        }
        int subjectIndex = subjectSpinner == null ? -1
                : subjectSpinner.getSelectedItemPosition() - 1;
        final String subjectId = subjectIndex >= 0
                && subjectIndex < subjectOptions.size()
                ? subjectOptions.get(subjectIndex).id : null;
        final String subjectLabel = subjectIndex >= 0
                && subjectIndex < subjectOptions.size()
                ? subjectOptions.get(subjectIndex).label
                : "All subjects (overall)";
        status.setText("Loading records from this device\u2026");
        loadDb(status, database -> {
            ProgressData data = new ProgressData();
            List<com.mukuyujuniorschool.portal.structured.ExamEntity>
                    allExams = database.structureDao().exams(host.accountId);
            // Scope to the selected term like Analysis/Reports
            // (website activeExamsForPeriod): when term_assessments
            // are configured, only active exams are columns; none
            // configured (or pre-v4 replica) = all exams. Dedupe
            // by exam id so a duplicated configured row cannot
            // create a duplicate column / double-counted Change.
            java.util.Set<String> configuredActive = null;
            try {
                java.util.List<com.mukuyujuniorschool.portal.structured
                        .TermAssessmentEntity> configured = database
                        .v4Dao().termAssessments(host.accountId,
                                selection.yearId, selection.termId);
                if (!configured.isEmpty()) {
                    configuredActive =
                            new java.util.HashSet<String>();
                    for (com.mukuyujuniorschool.portal.structured
                            .TermAssessmentEntity row : configured) {
                        if (row.active) configuredActive.add(row.examId);
                    }
                }
            } catch (Exception ignored) {
                configuredActive = null;
            }
            List<com.mukuyujuniorschool.portal.structured.ExamEntity>
                    exams = new ArrayList<com.mukuyujuniorschool
                            .portal.structured.ExamEntity>();
            java.util.Set<String> seenExamIds =
                    new java.util.HashSet<String>();
            for (com.mukuyujuniorschool.portal.structured.ExamEntity
                    exam : allExams) {
                if (exam.id == null || !seenExamIds.add(exam.id)) {
                    continue;
                }
                if (configuredActive != null
                        && !configuredActive.contains(exam.id)) {
                    continue;
                }
                exams.add(exam);
            }
            Map<String, String> gradeNames =
                    new java.util.HashMap<String, String>();
            for (com.mukuyujuniorschool.portal.structured.GradeEntity grade
                    : database.structureDao().grades(host.accountId)) {
                gradeNames.put(grade.id, grade.name);
            }
            Map<String, String> streamNames =
                    new java.util.HashMap<String, String>();
            for (com.mukuyujuniorschool.portal.structured.StreamEntity stream
                    : database.structureDao().streams(host.accountId)) {
                streamNames.put(stream.id, stream.name);
            }
            // learner|exam -> recorded scores (missing excluded)
            Map<String, List<Double>> scores =
                    new java.util.HashMap<String, List<Double>>();
            // One value per (learner, subject, exam): a duplicate
            // row must not double-weight a subject in the mean.
            java.util.Set<String> seenMarks =
                    new java.util.HashSet<String>();
            for (com.mukuyujuniorschool.portal.structured.ExamEntity exam
                    : exams) {
                data.examLabels.add(safe(selection.yearLabel) + " \u00b7 "
                        + safe(selection.termLabel) + " \u00b7 "
                        + exam.name);
                for (com.mukuyujuniorschool.portal.structured.MarkEntity
                        mark : database.marksDao().marksForPeriodExam(
                                host.accountId, selection.yearId,
                                selection.termId, exam.id, 20000, 0)) {
                    if (mark.score == null) continue;
                    if (subjectId != null
                            && !subjectId.equals(mark.subjectId)) {
                        continue;
                    }
                    if (!seenMarks.add(mark.learnerId + "|"
                            + mark.subjectId + "|" + exam.id)) {
                        continue;
                    }
                    String key = mark.learnerId + "|" + exam.id;
                    List<Double> values = scores.get(key);
                    if (values == null) {
                        values = new ArrayList<Double>();
                        scores.put(key, values);
                    }
                    values.add(mark.score);
                }
            }
            List<com.mukuyujuniorschool.portal.structured.LearnerEntity>
                    learners = database.learnerDao().learnersForGrade(
                            host.accountId, selection.gradeId, 20000, 0);
            for (com.mukuyujuniorschool.portal.structured.LearnerEntity
                    learner : learners) {
                if (!"active".equals(safe(learner.status))
                        && !safe(learner.status).isEmpty()) {
                    continue;
                }
                List<Double> values = new ArrayList<Double>();
                for (com.mukuyujuniorschool.portal.structured.ExamEntity
                        exam : exams) {
                    List<Double> recorded = scores.get(
                            learner.id + "|" + exam.id);
                    if (recorded == null || recorded.isEmpty()) {
                        values.add(null);
                    } else {
                        double sum = 0;
                        for (Double value : recorded) sum += value;
                        values.add(sum / recorded.size());
                    }
                }
                Double first = null;
                Double last = null;
                int recordedCount = 0;
                for (Double value : values) {
                    if (value != null) {
                        if (first == null) first = value;
                        last = value;
                        recordedCount++;
                    }
                }
                Double change = recordedCount > 1 && first != null
                        && last != null ? last - first : null;
                String gradeName = safe(gradeNames.get(learner.gradeId));
                String streamName = safe(streamNames.get(learner.streamId));
                boolean inStream = selection.streamId.equals(
                        learner.streamId);
                List<String> table = new ArrayList<String>();
                table.add(safe(learner.fullName) + "\n"
                        + (learner.admissionNumber == null
                                || learner.admissionNumber.trim().isEmpty()
                                ? "No admission number"
                                : learner.admissionNumber));
                table.add(safe(selection.yearLabel) + ": " + gradeName
                        + " \u00b7 " + (streamName.isEmpty()
                                ? "No stream" : streamName));
                List<String> csv = new ArrayList<String>();
                csv.add(safe(learner.fullName));
                csv.add(safe(learner.admissionNumber));
                csv.add(gradeName);
                csv.add(streamName);
                csv.add(subjectLabel);
                List<String> pdf = new ArrayList<String>();
                pdf.add(safe(learner.fullName));
                pdf.add(gradeName + " / " + streamName);
                for (Double value : values) {
                    table.add(value == null ? "\u2014"
                            : String.format(java.util.Locale.US, "%.1f",
                                    value));
                    csv.add(value == null ? ""
                            : String.format(java.util.Locale.US, "%.1f",
                                    value));
                    pdf.add(value == null ? "\u2014"
                            : String.format(java.util.Locale.US, "%.1f",
                                    value));
                }
                String changeText = change == null ? "\u2014"
                        : (change >= 0 ? "+" : "")
                                + String.format(java.util.Locale.US,
                                        "%.1f", change);
                table.add(changeText);
                csv.add(change == null ? ""
                        : String.format(java.util.Locale.US, "%.1f",
                                change));
                pdf.add(changeText);
                // Scope tag in last hidden position is avoided: rows
                // are filtered by caller scope below via stream/grade
                // names stored in csv row.
                if (inStream) {
                    data.tableRows.add(table.toArray(new String[0]));
                    data.studentCount++;
                }
                data.csvRows.add(csv.toArray(new String[0]));
                data.pdfRows.add(pdf.toArray(new String[0]));
                data.gradeIds.add(safe(learner.gradeId));
                data.streamIds.add(safe(learner.streamId));
            }
            data.strip = "Showing " + (subjectId == null
                    ? "all subjects (overall)" : subjectLabel)
                    + " across " + exams.size() + " selected exam"
                    + (exams.size() == 1 ? "" : "s");
            return data;
        }, data -> {
            current[0] = data;
            status.setText("");
            pill.setText(data.studentCount + " students");
            body.removeAllViews();
            LinearLayout card = PortalUi.card(host);
            card.setPadding(0, 0, 0, 0);
            PortalUi.topMargin(card, 16);
            TextView strip = PortalUi.bodySemibold(host, data.strip);
            strip.setTextSize(12);
            strip.setTextColor(0xFF065F46);
            strip.setBackgroundColor(0xFFF0FDF4);
            strip.setPadding(host.dp(12), host.dp(8), host.dp(12),
                    host.dp(8));
            card.addView(strip);
            List<String> headers = new ArrayList<String>();
            headers.add("Student");
            headers.add("Grade / stream by year");
            headers.addAll(data.examLabels);
            headers.add("Change");
            List<String[]> rows = data.tableRows;
            if (rows.isEmpty() || data.examLabels.isEmpty()) {
                rows = new ArrayList<String[]>();
                String[] empty = new String[headers.size()];
                empty[0] = data.examLabels.isEmpty()
                        ? "Select at least one academic year, term, "
                                + "and exam."
                        : "No students or recorded exam marks match "
                                + "this scope yet.";
                for (int i = 1; i < empty.length; i++) empty[i] = "";
                rows.add(empty);
            }
            DenseTableView table = table(
                    headers.toArray(new String[0]), rows);
            card.addView(table, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    host.dp(Math.min(520, 96 + rows.size() * 56))));
            body.addView(card);
        });
    }

    private void downloadProgress(final TextView status,
            final ProgressData data, final String scope,
            final boolean pdf) {
        if (data == null) {
            status.setText("Progress is still loading. Try again in a "
                    + "moment.");
            return;
        }
        final ShellSelection selection = host.selection.copy();
        status.setText(pdf ? "Preparing PDF\u2026" : "Preparing CSV\u2026");
        loadDb(status, database -> {
            // Filter the grade-wide rows to the requested scope using
            // the grade/stream names carried in each row.
            List<String[]> csvRows = new ArrayList<String[]>();
            List<String[]> pdfRows = new ArrayList<String[]>();
            for (int i = 0; i < data.csvRows.size(); i++) {
                String[] csv = data.csvRows.get(i);
                boolean include;
                if ("grade".equals(scope)) {
                    include = safe(selection.gradeId).equals(
                            data.gradeIds.get(i));
                } else if ("stream".equals(scope)) {
                    include = safe(selection.streamId).equals(
                            data.streamIds.get(i));
                } else {
                    include = safe(selection.gradeId).equals(
                            data.gradeIds.get(i))
                            && safe(selection.streamId).equals(
                                    data.streamIds.get(i));
                }
                if (include) {
                    csvRows.add(csv);
                    pdfRows.add(data.pdfRows.get(i));
                }
            }
            com.mukuyujuniorschool.portal.reports.MarkListFileWriter.Sheet
                    sheet = new com.mukuyujuniorschool.portal.reports
                            .MarkListFileWriter.Sheet();
            com.mukuyujuniorschool.portal.structured.SchoolProfileEntity
                    profile = database.structureDao().schoolProfile(
                            host.accountId);
            if (profile != null && profile.name != null
                    && !profile.name.trim().isEmpty()) {
                sheet.schoolName = profile.name.trim();
            }
            String subject = csvRows.isEmpty() ? "All subjects (overall)"
                    : csvRows.get(0)[4];
            sheet.title = "Students progress \u00b7 " + subject;
            sheet.subtitle = ("class".equals(scope) ? "Class"
                    : "stream".equals(scope) ? "Stream" : "Grade")
                    + " report \u00b7 " + csvRows.size() + " students \u00b7 "
                    + data.examLabels.size() + " selected exams";
            sheet.landscape = true;
            String label = ("grade".equals(scope)
                    ? safe(selection.gradeLabel)
                    : "stream".equals(scope)
                            ? safe(selection.streamLabel)
                            : safe(selection.gradeLabel) + "-"
                                    + safe(selection.streamLabel))
                    .replaceAll("[^A-Za-z0-9]+", "-").toLowerCase(
                            java.util.Locale.US);
            String stem = "mukuyu-students-progress-" + scope + "-"
                    + label;
            if (pdf) {
                List<String> headers = new ArrayList<String>();
                headers.add("Student");
                headers.add("Grade / stream");
                headers.addAll(data.examLabels);
                headers.add("Change");
                sheet.headers = headers.toArray(new String[0]);
                sheet.rows = pdfRows;
                java.io.File file = com.mukuyujuniorschool.portal.reports
                        .MarkListFileWriter.writePdf(host, sheet,
                                stem + ".pdf");
                com.mukuyujuniorschool.portal.reports.ReportFileActions
                        .saveToDownloads(host, file, stem + ".pdf",
                                "application/pdf");
                return "Students progress PDF downloaded for the "
                        + "selected " + scope + ", saved to Downloads/"
                        + "Mukuyu Junior School.";
            }
            List<String> headers = new ArrayList<String>();
            headers.add("Learner");
            headers.add("Admission number");
            headers.add("Grade");
            headers.add("Stream");
            headers.add("Subject");
            headers.addAll(data.examLabels);
            headers.add("Change");
            sheet.headers = headers.toArray(new String[0]);
            sheet.rows = csvRows;
            java.io.File file = com.mukuyujuniorschool.portal.reports
                    .ReportFileActions.reportFile(host, stem + ".csv");
            java.io.FileOutputStream out =
                    new java.io.FileOutputStream(file);
            try {
                out.write(com.mukuyujuniorschool.portal.reports
                        .MarkListFileWriter.csv(sheet).getBytes("UTF-8"));
            } finally {
                out.close();
            }
            com.mukuyujuniorschool.portal.reports.ReportFileActions
                    .saveToDownloads(host, file, stem + ".csv",
                            "text/csv");
            return "Students progress downloaded for the selected "
                    + scope + ", saved to Downloads/Mukuyu Junior School.";
        }, message -> status.setText(message));
    }

    // ------------------------------------------------------------------
    // My results / family: report-card sheet from Room
    // ------------------------------------------------------------------

    private static final class FamilyData {
        String learnerId;
        String learnerName;
        List<String> learnerIds = new ArrayList<String>();
        List<String> learnerNames = new ArrayList<String>();
        com.mukuyujuniorschool.portal.reports.ReportRepository.Bundle
                bundle;
        String message;
        boolean noLinkedLearner;
    }

    View results() {
        LinearLayout column = host.pageColumn();
        if ("student".equals(host.role)) {
            LinearLayout banner = PortalUi.card(host);
            banner.setOrientation(LinearLayout.HORIZONTAL);
            banner.setGravity(android.view.Gravity.CENTER_VERTICAL);
            banner.setContentDescription(
                    "Open my textbooks to see the books assigned to you");
            TextView tile = new TextView(host);
            tile.setBackground(PortalUi.rounded(BrandTokens.NAVY, 0,
                    PortalUi.RADIUS_XL, host));
            tile.setLayoutParams(new LinearLayout.LayoutParams(
                    host.dp(48), host.dp(48)));
            banner.addView(tile);
            LinearLayout texts = new LinearLayout(host);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(host.dp(16), 0, 0, 0);
            texts.addView(PortalUi.cardTitle(host, "My textbooks"));
            TextView bannerSub = PortalUi.muted(host,
                    "View the books your teachers have assigned to you.");
            PortalUi.topMargin(bannerSub, 4);
            texts.addView(bannerSub);
            banner.addView(texts, PortalUi.weighted());
            TextView arrow = PortalUi.bodySemibold(host, "\u2192");
            arrow.setTextColor(BrandTokens.INFO);
            banner.addView(arrow);
            banner.setOnClickListener(view ->
                    host.selectRoute("textbooks", true));
            column.addView(banner);
        }
        final TextView slip = PortalUi.muted(host, "");
        slip.setTextSize(12);
        PortalUi.topMargin(slip, 16);
        column.addView(slip);
        column.addView(host.heading("parent".equals(host.role)
                ? "Your children" : "My results"));
        final TextView sub = host.bodyText("");
        column.addView(sub);
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        final String[] selectedLearnerId = new String[1];
        final android.widget.Spinner[] learnerSpinner =
                new android.widget.Spinner[1];
        final LinearLayout learnerHolder = new LinearLayout(host);
        learnerHolder.setOrientation(LinearLayout.VERTICAL);
        final Runnable[] reload = new Runnable[1];
        reload[0] = new Runnable() {
            @Override public void run() {
                loadFamilyResults(status, body, slip, sub, learnerHolder,
                        learnerSpinner, selectedLearnerId, reload[0]);
            }
        };
        column.addView(picker("results", reload[0],
                ShellSelectionView.Field.YEAR,
                ShellSelectionView.Field.TERM));
        column.addView(learnerHolder);
        Button download = PortalUi.downloadButton(host,
                "Download report card (PDF)", BrandTokens.DOWNLOAD_BLUE);
        download.setOnClickListener(view -> familyReportFile(status,
                selectedLearnerId[0], false));
        column.addView(download);
        Button print = PortalUi.secondaryButton(host,
                "Print / Save as PDF");
        print.setOnClickListener(view -> familyReportFile(status,
                selectedLearnerId[0], true));
        column.addView(print);
        LinearLayout rangeCard = PortalUi.card(host);
        PortalUi.topMargin(rangeCard, 16);
        column.addView(rangeCard);
        rangeCard.addView(PortalUi.cardTitle(host,
                "Report-card download options"));
        TextView rangeLabel = PortalUi.filterLabel(host, "Download range");
        PortalUi.topMargin(rangeLabel, 12);
        rangeCard.addView(rangeLabel);
        android.widget.Spinner rangeSpinner =
                new android.widget.Spinner(host);
        PortalUi.styleSpinner(rangeSpinner);
        PortalUi.topMargin(rangeSpinner, 4);
        rangeSpinner.setContentDescription("Download range");
        List<String> rangeOptions = new ArrayList<String>();
        rangeOptions.add("Current selected term");
        rangeSpinner.setAdapter(PortalUi.spinnerAdapter(host,
                rangeOptions));
        rangeCard.addView(rangeSpinner);
        TextView rangeNote = PortalUi.muted(host,
                "Whole academic year and chosen-terms combined reports "
                        + "are generated in the online portal for now. "
                        + "QR report links are not available offline "
                        + "yet, so no QR box is shown on the sheet.");
        rangeNote.setTextSize(12);
        PortalUi.topMargin(rangeNote, 6);
        rangeCard.addView(rangeNote);
        column.addView(status);
        column.addView(body);
        reload[0].run();
        return host.scroll(column);
    }

    private void loadFamilyResults(final TextView status,
            final LinearLayout body, final TextView slip,
            final TextView sub, final LinearLayout learnerHolder,
            final android.widget.Spinner[] learnerSpinner,
            final String[] selectedLearnerId, final Runnable reload) {
        final ShellSelection selection = host.selection.copy();
        slip.setText("Official result slip \u00b7 "
                + safe(selection.termLabel) + " "
                + safe(selection.yearLabel));
        if (selection.yearId == null || selection.termId == null) {
            status.setText("Choose year and term.");
            return;
        }
        status.setText("Loading records from this device\u2026");
        loadDb(status, database -> {
            FamilyData data = new FamilyData();
            com.mukuyujuniorschool.portal.structured.AccountProfileEntity
                    profile = database.accountDao().accountProfile(
                            host.accountId);
            List<String> ids = new ArrayList<String>();
            if (profile != null && profile.learnerId != null
                    && !profile.learnerId.isEmpty()) {
                ids.add(profile.learnerId);
            }
            for (com.mukuyujuniorschool.portal.structured.ParentLinkEntity
                    link : database.learnerDao().parentLinks(
                            host.accountId)) {
                if (link.learnerId != null && !link.learnerId.isEmpty()
                        && !ids.contains(link.learnerId)) {
                    ids.add(link.learnerId);
                }
            }
            for (String id : ids) {
                com.mukuyujuniorschool.portal.structured.LearnerEntity
                        learner = database.learnerDao().learner(
                                host.accountId, id);
                if (learner != null) {
                    data.learnerIds.add(learner.id);
                    data.learnerNames.add(learner.fullName);
                }
            }
            if (data.learnerIds.isEmpty()) {
                data.noLinkedLearner = true;
                return data;
            }
            data.learnerId = selectedLearnerId[0] != null
                    && data.learnerIds.contains(selectedLearnerId[0])
                    ? selectedLearnerId[0] : data.learnerIds.get(0);
            data.learnerName = data.learnerNames.get(
                    data.learnerIds.indexOf(data.learnerId));
            List<String> examIds = new ArrayList<String>();
            for (com.mukuyujuniorschool.portal.structured.ExamEntity exam
                    : database.structureDao().exams(host.accountId)) {
                examIds.add(exam.id);
            }
            if (examIds.isEmpty()) {
                data.message = "No exams are saved on this device yet. "
                        + "Sync first, then try again.";
                return data;
            }
            com.mukuyujuniorschool.portal.reports.ReportRepository
                    repository = new com.mukuyujuniorschool.portal.reports
                            .ReportRepository(database, host.accountId,
                                    com.mukuyujuniorschool.portal.reports
                                            .ReportFlags.forEnrolledDevice(
                                                    host, true, host.accountId));
            com.mukuyujuniorschool.portal.reports.ReportRepository.Options
                    options = new com.mukuyujuniorschool.portal.reports
                            .ReportRepository.Options();
            options.generatedAtLabel = new java.text.SimpleDateFormat(
                    "d MMM yyyy, HH:mm", java.util.Locale.UK).format(
                            new java.util.Date());
            try {
                data.bundle = repository.individual(
                        new com.mukuyujuniorschool.portal.reports
                                .ReportPeriod(selection.yearId,
                                        selection.termId, examIds),
                        data.learnerId, options);
            } catch (Exception failure) {
                String message = failure.getMessage();
                data.message = message != null
                        && message.contains("No marks are recorded")
                        ? "Marks for this term have not been entered."
                        : message;
            }
            return data;
        }, data -> {
            body.removeAllViews();
            status.setText("");
            if (data.noLinkedLearner) {
                sub.setText("");
                body.addView(unavailableCard("MY RESULTS",
                        "No learner linked on this device",
                        "No learner is linked to this login yet. Ask "
                                + "the school office. Sync online or ask "
                                + "the school office to link the learner.",
                        "results"));
                return;
            }
            selectedLearnerId[0] = data.learnerId;
            learnerHolder.removeAllViews();
            if (data.learnerIds.size() > 1) {
                learnerSpinner[0] = labelledSpinner(learnerHolder,
                        "Learner", data.learnerNames);
                learnerSpinner[0].setSelection(
                        data.learnerIds.indexOf(data.learnerId));
                learnerSpinner[0].setOnItemSelectedListener(
                        new android.widget.AdapterView
                                .OnItemSelectedListener() {
                            @Override public void onItemSelected(
                                    android.widget.AdapterView<?> parent,
                                    View view, int position, long id) {
                                String chosen = data.learnerIds.get(
                                        position);
                                if (!chosen.equals(selectedLearnerId[0])) {
                                    selectedLearnerId[0] = chosen;
                                    reload.run();
                                }
                            }
                            @Override public void onNothingSelected(
                                    android.widget.AdapterView<?> parent) {
                            }
                        });
            }
            if (data.bundle == null || data.bundle.toRender.isEmpty()) {
                sub.setText(data.learnerName);
                body.addView(host.bodyText(data.message == null
                        ? "Marks for this term have not been entered."
                        : data.message));
                return;
            }
            com.mukuyujuniorschool.portal.reports.ReportCalculator
                    .LearnerReport report = data.bundle.toRender.get(0);
            StringBuilder line = new StringBuilder();
            Integer position = report.streamPosition != null
                    ? report.streamPosition : report.gradePosition;
            int outOf = report.streamPosition != null
                    ? report.streamOutOf : report.gradeOutOf;
            if (position != null) {
                line.append("Position ").append(position)
                        .append(" of ").append(outOf).append(" \u00b7 ");
            }
            line.append("mean ").append(report.avgMean == null ? "\u2014"
                    : String.format(java.util.Locale.US, "%.2f",
                            report.avgMean));
            line.append(" \u00b7 ").append(report.overallLevel == null
                    ? "\u2014" : report.overallLevel);
            sub.setText(line.toString());
            final com.mukuyujuniorschool.portal.reports
                    .ReportSheetPreviewView sheet =
                    new com.mukuyujuniorschool.portal.reports
                            .ReportSheetPreviewView(host);
            android.graphics.Bitmap logo = null;
            try {
                logo = android.graphics.BitmapFactory.decodeResource(
                        host.getResources(),
                        com.mukuyujuniorschool.portal.R.drawable
                                .mukuyu_school_brand);
            } catch (Exception ignored) {
                logo = null;
            }
            sheet.show(data.bundle, logo);
            PortalUi.topMargin(sheet, 16);
            body.addView(sheet, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            final Button zoom = host.actionButton(sheet.zoomLabel(), null);
            zoom.setOnClickListener(view ->
                    zoom.setText(sheet.cycleZoom()));
            sheet.setOnZoomChangedListener(label -> zoom.setText(label));
            body.addView(zoom);
            if (data.bundle.hasPendingChanges) {
                body.addView(host.bodyText("Some marks are still "
                        + "waiting to sync, so figures may change after "
                        + "syncing."));
            }
        });
    }

    private void familyReportFile(final TextView status,
                                  final String learnerId,
                                  final boolean print) {
        final ShellSelection selection = host.selection.copy();
        if (learnerId == null || selection.yearId == null
                || selection.termId == null) {
            status.setText("Choose year and term, and wait for the "
                    + "report card to load.");
            return;
        }
        status.setText(print ? "Preparing report card to print\u2026"
                : "Preparing report card PDF\u2026");
        loadDb(status, database -> {
            List<String> examIds = new ArrayList<String>();
            for (com.mukuyujuniorschool.portal.structured.ExamEntity exam
                    : database.structureDao().exams(host.accountId)) {
                examIds.add(exam.id);
            }
            com.mukuyujuniorschool.portal.reports.ReportRepository
                    repository = new com.mukuyujuniorschool.portal.reports
                            .ReportRepository(database, host.accountId,
                                    com.mukuyujuniorschool.portal.reports
                                            .ReportFlags.forEnrolledDevice(
                                                    host, true, host.accountId));
            com.mukuyujuniorschool.portal.reports.ReportRepository.Options
                    options = new com.mukuyujuniorschool.portal.reports
                            .ReportRepository.Options();
            options.generatedAtLabel = new java.text.SimpleDateFormat(
                    "d MMM yyyy, HH:mm", java.util.Locale.UK).format(
                            new java.util.Date());
            com.mukuyujuniorschool.portal.reports.ReportRepository.Bundle
                    bundle = repository.individual(
                            new com.mukuyujuniorschool.portal.reports
                                    .ReportPeriod(selection.yearId,
                                            selection.termId, examIds),
                            learnerId, options);
            String name = bundle.toRender.isEmpty() ? "report-card"
                    : bundle.toRender.get(0).learner.fullName;
            String stem = name.replaceAll("\\s+", "_");
            java.io.File file = com.mukuyujuniorschool.portal.reports
                    .ReportFileActions.reportFile(host, stem + ".pdf");
            com.mukuyujuniorschool.portal.reports.ReportPdfWriter.write(
                    bundle, file, null, host);
            if (print) {
                return new Object[]{file, name,
                        Boolean.valueOf(bundle.hasPendingChanges)};
            }
            com.mukuyujuniorschool.portal.reports.ReportFileActions
                    .saveToDownloads(host, file, stem + ".pdf",
                            "application/pdf");
            return "Report card PDF downloaded, saved to Downloads/"
                    + "Mukuyu Junior School."
                    + (bundle.hasPendingChanges
                            ? " Some records on this card are still "
                                    + "waiting to sync, so figures may "
                                    + "change after syncing."
                            : "");
        }, result -> {
            if (result instanceof Object[]) {
                Object[] pair = (Object[]) result;
                try {
                    com.mukuyujuniorschool.portal.reports
                            .ReportFileActions.print(host,
                                    (java.io.File) pair[0],
                                    "Report card - " + pair[1]);
                    status.setText("Report card sent to print."
                            + (pair.length > 2
                                    && Boolean.TRUE.equals(pair[2])
                                    ? " Some records on this card are "
                                            + "still waiting to sync, so "
                                            + "figures may change after "
                                            + "syncing."
                                    : ""));
                } catch (Exception failure) {
                    status.setText("Printing is not available on this "
                            + "device. Download the PDF instead.");
                }
            } else {
                status.setText(String.valueOf(result));
            }
        });
    }

    // ------------------------------------------------------------------
    // Staff (staff-view.tsx) / Notifications / Newsletters
    // (communications-view.tsx)
    // ------------------------------------------------------------------

    View staff() {
        LinearLayout column = host.pageColumn();
        column.addView(host.heading("Staff and roles"));
        column.addView(host.bodyText("Admins set each password. The super "
                + "admin decides which admin can edit the report, the "
                + "dates, imports, and other teachers."));
        final EditText search = new EditText(host);
        search.setHint("Search name");
        search.setSingleLine(true);
        PortalUi.styleInput(search);
        column.addView(search);
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        column.addView(host.actionButton("Search", () ->
                loadStaff(status, body, search.getText().toString())));
        search.setImeOptions(android.view.inputmethod.EditorInfo
                .IME_ACTION_SEARCH);
        search.setOnEditorActionListener(
                new TextView.OnEditorActionListener() {
                    @Override public boolean onEditorAction(TextView view,
                            int actionId, android.view.KeyEvent event) {
                        loadStaff(status, body,
                                search.getText().toString());
                        return true;
                    }
                });
        column.addView(status);
        column.addView(body);
        loadStaff(status, body, "");
        return host.scroll(column);
    }

    private void loadStaff(final TextView status, final LinearLayout body,
                           final String query) {
        load(status, repository -> repository.staff(query), rows -> {
            body.removeAllViews();
            // Account creation/reset needs email + a password: those
            // are never synced or queued offline, so the exact portal
            // forms are shown disabled-labelled online-only.
            if ("super_admin".equals(host.role)) {
                body.addView(onlineOnlyCard(null, "Role-change approvals",
                        "Teacher-to-admin and admin-to-teacher changes "
                                + "require approval from both the super "
                                + "admin and one deputy super admin. The "
                                + "role changes only after both approvals.",
                        "staff"));
            }
            if ("super_admin".equals(host.role)
                    || "admin".equals(host.role)) {
                LinearLayout reset = portalCard("Reset a password",
                        "Enter the account email. Parent passwords can be "
                                + "reset only by the Super Admin or a "
                                + "deputy.");
                reset.addView(disabledField("Email address"));
                reset.addView(onlineOnlyNote(
                        "Send new password \u2014 online only. Temporary "
                                + "passwords are never stored on this "
                                + "device."));
                body.addView(reset);
                LinearLayout create = portalCard("New account", null);
                create.addView(disabledField("Full name"));
                create.addView(disabledField("Email"));
                create.addView(disabledField(
                        "Initial password (12+ characters; blank "
                                + "generates one)"));
                create.addView(disabledField("Admin / Teacher"));
                create.addView(onlineOnlyNote(
                        "Admin grants: Edit the report card \u00b7 Years "
                                + "and dates \u00b7 Import learners "
                                + "\u00b7 Add teachers. Teacher kinds: "
                                + "Class teacher \u00b7 Subject teacher "
                                + "\u00b7 Head of subject (HOD) \u00b7 "
                                + "Director of Studies (D.O.S.). Create "
                                + "account \u2014 online only; staff "
                                + "accounts and passwords are not created "
                                + "offline."));
                body.addView(create);
            }
            if (!rows.isEmpty()) {
                TextView count = PortalUi.cardTitle(host,
                        rows.size() + (rows.size() == 1
                                ? " person" : " people"));
                PortalUi.topMargin(count, 16);
                body.addView(count);
            }
            if (rows.isEmpty()) {
                LinearLayout empty = portalCard(
                        rows.size() + " people", null);
                empty.addView(PortalUi.muted(host,
                        query == null || query.trim().isEmpty()
                                ? "No staff records are on this device "
                                        + "yet. They appear after the "
                                        + "next sync."
                                : "No staff match \"" + query.trim()
                                        + "\" on this device."));
                body.addView(empty);
            }
            for (ParityRepository.StaffRow row : rows) {
                LinearLayout card = PortalUi.card(host);
                LinearLayout titleRow = PortalUi.row(host);
                TextView name = PortalUi.bodySemibold(host, row.fullName);
                name.setTextColor(BrandTokens.NAVY);
                titleRow.addView(name, PortalUi.weighted());
                titleRow.addView(PortalUi.chip(host, row.roleLabel));
                card.addView(titleRow);
                String meta = joinMeta(
                        row.title == null ? null : row.title.trim(),
                        row.active ? null : "disabled");
                if (!meta.isEmpty()) {
                    TextView metaView = PortalUi.muted(host, meta);
                    metaView.setTextSize(13);
                    PortalUi.topMargin(metaView, 4);
                    card.addView(metaView);
                }
                body.addView(card);
            }
            TextView note = PortalUi.muted(host,
                    "Staff email addresses, privileges, initials and "
                            + "account changes stay in the school portal; "
                            + "they are not part of offline sync.");
            PortalUi.topMargin(note, 12);
            body.addView(note);
        });
    }

    View notifications() {
        return communications(false);
    }

    View newsletters() {
        return communications(true);
    }

    private View communications(final boolean isNewsletter) {
        LinearLayout column = host.pageColumn();
        column.addView(host.eyebrow("MUKUYU JUNIOR SCHOOL \u00b7 PORTAL"));
        column.addView(host.heading(
                isNewsletter ? "Newsletters" : "Notifications"));
        column.addView(host.bodyText(isNewsletter
                ? "School and class updates for parents and students, "
                        + "published directly to their portals."
                : "Opening this page marks visible notifications as "
                        + "read. Reply in the portal or use your email "
                        + "app; senders can see per-recipient read "
                        + "receipts."));
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        // Status above the list: loading/error text below a long
        // inbox was effectively invisible (blank-looking page).
        final TextView status = host.bodyText("");
        column.addView(status);
        column.addView(body);
        load(status, repository -> repository.notifications(), rows -> {
            // Compose card first, like the portal. Class-targeted and
            // one-person audiences and email copies stay online-only;
            // whole-audience sends queue through the outbox.
            if (!isNewsletter && "parent".equals(host.role)) {
                body.addView(onlineOnlyCard(null, "Message a teacher",
                        "Only teachers assigned to a learner linked to "
                                + "your parent account are available. "
                                + "Messages stay in the portal.",
                        "notifications"));
            }
            if (host.isStaff()) {
                LinearLayout compose = PortalUi.shadowCard(host);
                TextView composeTitle = PortalUi.cardTitle(host,
                        isNewsletter ? "Write a newsletter"
                                : "Send a notification");
                compose.addView(composeTitle);
                TextView composeSub = PortalUi.muted(host, isNewsletter
                        ? "Teachers can publish to their assigned "
                                + "classes. Administrators can publish to "
                                + "a class or all parents and students. "
                                + "Newsletters appear in both family "
                                + "portals; email is optional."
                        : "Messages are in-app by default. Email is sent "
                                + "only when you explicitly select the "
                                + "optional email copy.");
                PortalUi.topMargin(composeSub, 6);
                compose.addView(composeSub);
                if (isNewsletter) {
                    if ("admin".equals(host.role)
                            || "super_admin".equals(host.role)) {
                        compose.addView(host.primaryButton(
                                "Publish newsletter", () -> composeDialog(
                                        status, "newsletter", "family",
                                        null, "All parents and students")));
                    } else {
                        compose.addView(onlineOnlyNote(
                                "Class newsletters are published online "
                                        + "for now."));
                    }
                } else {
                    compose.addView(host.primaryButton(
                            "Send notification", () -> composeDialog(
                                    status, "notification", "staff", null,
                                    "All teachers and admins")));
                    if ("admin".equals(host.role)
                            || "super_admin".equals(host.role)) {
                        compose.addView(host.actionButton(
                                "Send to all parents", () -> composeDialog(
                                        status, "notification", "parent",
                                        null, "All parents")));
                    }
                }
                compose.addView(onlineOnlyNote(
                        "Audience: one specific person, parents of an "
                                + "assigned class, and email copies are "
                                + "online only. Sends above save offline "
                                + "and sync when a connection returns."));
                body.addView(compose);
            }

            java.util.List<NotificationEntity> inbox =
                    new ArrayList<NotificationEntity>();
            int unread = 0;
            for (NotificationEntity row : rows) {
                boolean newsletter = "newsletter".equals(row.kind);
                if (newsletter != isNewsletter) continue;
                inbox.add(row);
                if (!row.isRead) unread++;
            }
            LinearLayout inboxCard = PortalUi.shadowCard(host);
            LinearLayout headRow = PortalUi.row(host);
            headRow.addView(PortalUi.cardTitle(host, isNewsletter
                    ? "Family newsletters" : "Your notifications"),
                    PortalUi.weighted());
            headRow.addView(PortalUi.chip(host, unread + " unread"));
            inboxCard.addView(headRow);
            if (inbox.isEmpty()) {
                TextView empty = PortalUi.muted(host, "Nothing here yet.");
                PortalUi.topMargin(empty, 12);
                inboxCard.addView(empty);
            }
            body.addView(inboxCard);
            for (NotificationEntity notice : inbox) {
                body.addView(messageCard(status, notice, isNewsletter));
            }
            TextView note = PortalUi.muted(host,
                    "Sender names, replies, sent history and read "
                            + "receipts stay in the school portal; only "
                            + "messages addressed to this account sync "
                            + "to the device.");
            PortalUi.topMargin(note, 12);
            body.addView(note);
        });
        return host.scroll(column);
    }

    /** Portal message card: unread = info border/tint + Unread pill. */
    private LinearLayout messageCard(final TextView status,
                                     final NotificationEntity notice,
                                     final boolean isNewsletter) {
        LinearLayout card = PortalUi.card(host,
                PortalUi.RADIUS_XL, false);
        if (!notice.isRead) {
            card.setBackground(PortalUi.rounded(
                    BrandTokens.withAlpha(BrandTokens.INFO, 13),
                    BrandTokens.withAlpha(BrandTokens.INFO, 102),
                    PortalUi.CARD_RADIUS_DP, host));
        }
        LinearLayout titleRow = PortalUi.row(host);
        TextView title = PortalUi.bodySemibold(host,
                notice.title == null || notice.title.trim().isEmpty()
                        ? (isNewsletter ? "Newsletter" : "Notification")
                        : notice.title.trim());
        title.setTextColor(BrandTokens.NAVY);
        titleRow.addView(title, PortalUi.weighted());
        if (!notice.isRead) {
            TextView pill = PortalUi.chip(host, "Unread",
                    BrandTokens.INFO, BrandTokens.WHITE);
            LinearLayout.LayoutParams pillParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            pillParams.leftMargin = host.dp(8);
            titleRow.addView(pill, pillParams);
        }
        card.addView(titleRow);
        String meta = joinMeta(notice.scopeLabel,
                fmtDate(notice.createdAt != null ? notice.createdAt
                        : notice.publishedAt));
        if (!meta.isEmpty()) {
            TextView metaView = PortalUi.muted(host, meta);
            metaView.setTextSize(12);
            PortalUi.topMargin(metaView, 4);
            card.addView(metaView);
        }
        if (notice.body != null && !notice.body.trim().isEmpty()) {
            TextView text = PortalUi.body(host, notice.body.trim());
            PortalUi.topMargin(text, 12);
            card.addView(text);
        }
        if (!notice.isRead) {
            final String noticeId = notice.id;
            card.addView(host.actionButton("Mark as read", () ->
                    writeV2(status, repository ->
                                    repository.markNotificationRead(noticeId),
                            "Marked read. It will sync when online.",
                            () -> host.selectRoute(isNewsletter
                                    ? "newsletters" : "notifications",
                                    false))));
        }
        return card;
    }

    // ------------------------------------------------------------------
    // School Services hub (school-services-view.tsx) / Settings cards
    // (settings-view.tsx) / Mail log (mail-view.tsx)
    // ------------------------------------------------------------------

    View servicesHub(boolean readOnly) {
        LinearLayout column = host.pageColumn();
        LinearLayout hero = new LinearLayout(host);
        hero.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable heroBg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable
                                .Orientation.TL_BR,
                        new int[]{BrandTokens.NAVY, 0xFF1B4774, 0xFF2E7182});
        heroBg.setCornerRadius(PortalUi.dpFloat(host, 24));
        hero.setBackground(heroBg);
        hero.setPadding(host.dp(24), host.dp(24), host.dp(24), host.dp(24));
        hero.addView(PortalUi.eyebrow(host,
                "SCHOOL OFFICE \u00b7 CONNECTED WORKFLOWS",
                BrandTokens.BRASS_SOFT));
        TextView heroTitle = PortalUi.serifHeading(host, "School Services", 30);
        heroTitle.setTextColor(BrandTokens.ON_NAVY);
        PortalUi.topMargin(heroTitle, 8);
        hero.addView(heroTitle);
        TextView heroSub = PortalUi.muted(host,
                "Attendance, homework, family engagement, staff requests, "
                        + "learner support and progress tools\u2014kept "
                        + "separate from existing marks and timetable "
                        + "records.");
        heroSub.setTextColor(0xFFD8DEE8);
        PortalUi.topMargin(heroSub, 8);
        hero.addView(heroSub);
        // Portal hero tiles: value over label, white/10 fill, 2x2 phone.
        final LinearLayout heroTiles = PortalUi.row(host);
        PortalUi.topMargin(heroTiles, 20);
        final TextView attendanceTile = heroTile(heroTiles, "Attendance");
        final TextView homeworkTile = heroTile(heroTiles, "Homework");
        hero.addView(heroTiles);
        LinearLayout heroTiles2 = PortalUi.row(host);
        PortalUi.topMargin(heroTiles2, 8);
        final TextView eventsTile = heroTile(heroTiles2, "Events");
        final TextView meetingsTile = heroTile(heroTiles2, "Meetings");
        hero.addView(heroTiles2);
        column.addView(hero);

        final TextView status = host.bodyText("");
        column.addView(status);
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        column.addView(body);
        final boolean admin = "admin".equals(host.role)
                || "super_admin".equals(host.role);
        // Sections render immediately in portal order (01-10) so
        // the hub is never blank while Room loads or if a count
        // fails; only the hero tiles and the two count lines are
        // filled in when the replica answers.
        final TextView[] attendanceSub = new TextView[1];
        final TextView[] guardiansSub = new TextView[1];
        if (host.isStaff()) {
            LinearLayout section = serviceSection("01 \u00b7 DAILY ROLL",
                    "Learner attendance",
                    "Separate from end-of-term attendance notes. "
                            + "Individual daily records stay "
                            + "staff-only.",
                    "Open attendance register",
                    () -> host.selectRoute(
                            ShellRoutes.ATTENDANCE, true));
            attendanceSub[0] = PortalUi.muted(host,
                    "Loading today\u2019s register count\u2026");
            attendanceSub[0].setTextSize(12);
            PortalUi.topMargin(attendanceSub[0], 6);
            section.addView(attendanceSub[0],
                    section.getChildCount() - 1);
            body.addView(section);
        }
        body.addView(serviceSection("02 \u00b7 ASSIGN AND FOLLOW UP",
                "Homework tracker",
                "Work is tracked separately from CAT marks; "
                        + "completion is a learner/parent self-report.",
                "Open homework",
                () -> host.selectRoute(ShellRoutes.HOMEWORK, true)));
        body.addView(serviceSection("03 \u00b7 LEARNING HISTORY",
                "Longitudinal progress transcript",
                "Download a period-by-period CSV from saved "
                        + "assessment marks. Missing subject results "
                        + "are labeled, not treated as zero.",
                host.isStaff() ? "Open students progress" : null,
                host.isStaff() ? () -> host.selectRoute(
                        "students-progress", true) : null));
        body.addView(serviceSection(
                "04 \u00b7 TERM DATES ARE UNCHANGED",
                "School events calendar",
                "Standalone events; no email or portal message is "
                        + "sent automatically.",
                "Open events",
                () -> host.selectRoute(ShellRoutes.EVENTS, true)));
        final LinearLayout[] depthHolders = new LinearLayout[5];
        if (admin) {
            LinearLayout section = serviceSection(
                    "05 \u00b7 RESTRICTED STAFF RECORDS",
                    "Guardian contacts and communication log",
                    "Contact details are limited to administrators "
                            + "and assigned class teachers; not "
                            + "included in family portals or reports.",
                    null, null);
            guardiansSub[0] = PortalUi.muted(host, "");
            guardiansSub[0].setTextSize(12);
            PortalUi.topMargin(guardiansSub[0], 6);
            section.addView(guardiansSub[0]);
            depthHolders[0] = depthHolder(section);
            depthLoading(depthHolders[0]);
            body.addView(section);
        }
        body.addView(serviceSection("06 \u00b7 FAMILY ENGAGEMENT",
                "Parent\u2013teacher meeting requests",
                "Requests are linked-child scoped; this does not "
                        + "book a timetable slot or send an automatic "
                        + "message.",
                "Open meeting requests",
                () -> host.selectRoute(ShellRoutes.MEETINGS, true)));
        if (host.isStaff()) {
            LinearLayout section = serviceSection(
                    "07 \u00b7 STAFF SUPPORT",
                    "Staff absence requests",
                    "Requests are separate from timetable "
                            + "availability; approval does not "
                            + "automatically arrange cover or alter a "
                            + "published schedule.",
                    null, null);
            depthHolders[1] = depthHolder(section);
            depthLoading(depthHolders[1]);
            addOnlineOnlyFooter(section);
            body.addView(section);
        }
        if (admin) {
            LinearLayout followUp = serviceSection(
                    "08 \u00b7 RESTRICTED LEARNER SUPPORT",
                    "Internal follow-up log",
                    "Confidential notes are currently visible only "
                            + "to super admin/deputy super admin; they "
                            + "are not shared to families or report "
                            + "cards.",
                    null, null);
            depthHolders[2] = depthHolder(followUp);
            depthLoading(depthHolders[2]);
            addOnlineOnlyFooter(followUp);
            body.addView(followUp);
            LinearLayout emergency = serviceSection(
                    "09 \u00b7 EMERGENCY READINESS",
                    "Emergency contact & critical health note",
                    "Optional and short; restricted to "
                            + "administrators and the learner\u2019s "
                            + "assigned class teacher. Not part of "
                            + "the general learner record.",
                    null, null);
            depthHolders[3] = depthHolder(emergency);
            depthLoading(depthHolders[3]);
            addOnlineOnlyFooter(emergency);
            body.addView(emergency);
            LinearLayout governance = serviceSection(
                    "10 \u00b7 GOVERNANCE",
                    "Privileged admin activity history",
                    "Read-only history of the new services\u2019 key "
                            + "updates. No credentials, scores, email "
                            + "bodies, or case text are stored in audit "
                            + "summaries.",
                    null, null);
            depthHolders[4] = depthHolder(governance);
            depthLoading(depthHolders[4]);
            addOnlineOnlyFooter(governance);
            body.addView(governance);
        }
        load(status, repository -> repository.services(), data -> {
            attendanceTile.setText(Integer.toString(data.markedToday));
            if (attendanceSub[0] != null) {
                attendanceSub[0].setText(data.presentToday
                        + " present or late of " + data.markedToday
                        + " marked today on this device.");
            }
            if (guardiansSub[0] != null) {
                guardiansSub[0].setText(data.guardians
                        + " guardian records are on this device.");
            }
        });
        // Separate status sink: tile counts must not clobber the
        // services status line (or blank it on success).
        loadV2(new TextView(host), repository -> repository.counts(),
                counts -> {
                    homeworkTile.setText(
                            Integer.toString(counts.homework));
                    eventsTile.setText(
                            Integer.toString(counts.events));
                    meetingsTile.setText(
                            Integer.toString(counts.meetings));
                });
        // Sections 05/07/08/09/10 depth from Room (dummy status
        // sink, like the tile counts above).
        loadDb(new TextView(host), database ->
                com.mukuyujuniorschool.portal.parity.ServicesDepth
                        .load(database, host.accountId),
                data -> renderServicesDepth(data, depthHolders[0],
                        depthHolders[1], depthHolders[2],
                        depthHolders[3], depthHolders[4]));
        return host.scroll(column);
    }

    /** "Online only" pill + portal button for a Services section. */
    private void addOnlineOnlyFooter(LinearLayout section) {
        LinearLayout pillRow = PortalUi.row(host);
        PortalUi.topMargin(pillRow, 10);
        pillRow.addView(PortalUi.chip(host, "Online only"));
        section.addView(pillRow);
        if (host.online) {
            section.addView(host.actionButton(
                    "Open School Services in school portal",
                    () -> host.openPortal("services")));
        }
    }

    private static LinearLayout depthHolder(LinearLayout section) {
        LinearLayout holder = new LinearLayout(section.getContext());
        holder.setOrientation(LinearLayout.VERTICAL);
        section.addView(holder);
        return holder;
    }

    private TextView depthLoading(LinearLayout holder) {
        TextView loading = PortalUi.muted(host,
                "Loading records from this device\u2026");
        loading.setTextSize(12);
        PortalUi.topMargin(loading, 8);
        holder.addView(loading);
        return loading;
    }

    /**
     * Fill 05/07/08/09/10 from Room. Guardian contacts are real
     * synced rows; the other four have no sync entity, so they show
     * related on-device records plus an honest online-only note —
     * never invented absence, support, health or audit rows.
     */
    private void renderServicesDepth(
            com.mukuyujuniorschool.portal.parity.ServicesDepth.Data data,
            LinearLayout guardiansHolder, LinearLayout staffHolder,
            LinearLayout followUpHolder, LinearLayout emergencyHolder,
            LinearLayout governanceHolder) {
        if (guardiansHolder != null) {
            guardiansHolder.removeAllViews();
            if (data.guardians.isEmpty()) {
                TextView empty = PortalUi.muted(host,
                        "No guardian contacts are on this device yet. "
                                + "They appear here after an online "
                                + "sync; the communication log stays "
                                + "in the school portal.");
                PortalUi.topMargin(empty, 8);
                guardiansHolder.addView(empty);
            } else {
                final EditText search = new EditText(host);
                search.setHint("Search guardian, learner or contact");
                search.setContentDescription(
                        "Search guardian contacts");
                search.setSingleLine(true);
                PortalUi.styleInput(search);
                PortalUi.topMargin(search, 8);
                guardiansHolder.addView(search);
                final LinearLayout list = new LinearLayout(host);
                list.setOrientation(LinearLayout.VERTICAL);
                guardiansHolder.addView(list);
                final Runnable[] renderGuardians = new Runnable[1];
                renderGuardians[0] = () -> {
                    String needle = search.getText().toString().trim()
                            .toLowerCase(java.util.Locale.UK);
                    list.removeAllViews();
                    int shown = 0;
                    int matched = 0;
                    for (com.mukuyujuniorschool.portal.parity
                            .ServicesDepth.GuardianRow row
                            : data.guardians) {
                        String haystack = (row.guardianName + " "
                                + row.learnerName + " " + row.value
                                + " " + row.classLabel)
                                .toLowerCase(java.util.Locale.UK);
                        if (!needle.isEmpty()
                                && !haystack.contains(needle)) continue;
                        matched++;
                        if (shown >= 30) continue;
                        shown++;
                        list.addView(listRow(
                                joinMeta(row.guardianName,
                                        row.relationship),
                                joinMeta(row.learnerName,
                                        row.classLabel,
                                        row.preferredChannel.isEmpty()
                                                ? null : "Prefers "
                                                        + row
                                                        .preferredChannel),
                                joinMeta(row.kind, row.value)
                                        + (row.primary
                                                ? " \u00b7 primary" : "")));
                    }
                    TextView count = PortalUi.muted(host, matched
                            + " contact(s) on this device"
                            + (matched > shown
                                    ? "; showing first " + shown
                                            + " \u2014 search to narrow."
                                    : ".")
                            + " The communication log stays in the "
                            + "school portal.");
                    count.setTextSize(12);
                    PortalUi.topMargin(count, 8);
                    list.addView(count);
                };
                liveSearch(search, renderGuardians[0]);
                renderGuardians[0].run();
            }
        }
        if (staffHolder != null) {
            staffHolder.removeAllViews();
            TextView summary = PortalUi.muted(host, data.staffCount
                    + " staff on this device \u00b7 "
                    + data.assignmentCount
                    + " teaching/class assignment(s). Absence "
                    + "requests themselves are not part of offline "
                    + "sync yet, so they cannot be made or approved "
                    + "here.");
            PortalUi.topMargin(summary, 8);
            staffHolder.addView(summary);
            if (data.staff.isEmpty()) {
                TextView empty = PortalUi.muted(host,
                        "No staff directory records are on this device "
                                + "yet; sync online first.");
                PortalUi.topMargin(empty, 8);
                staffHolder.addView(empty);
            }
            int shown = 0;
            for (com.mukuyujuniorschool.portal.parity.ServicesDepth
                    .StaffRow row : data.staff) {
                if (shown++ >= 30) break;
                staffHolder.addView(listRow(row.name, row.roleLabel,
                        row.active ? "Active" : "Inactive"));
            }
            if (data.staffCount > 30) {
                TextView more = PortalUi.muted(host,
                        "Showing first 30 of " + data.staffCount
                                + " staff.");
                more.setTextSize(12);
                PortalUi.topMargin(more, 8);
                staffHolder.addView(more);
            }
        }
        if (followUpHolder != null) {
            followUpHolder.removeAllViews();
            followUpHolder.addView(listRow("Meeting requests waiting",
                    "Open parent\u2013teacher requests on this device",
                    Integer.toString(data.pendingMeetings)));
            followUpHolder.addView(listRow("Parent feedback open",
                    "QR feedback still needing a staff reply",
                    Integer.toString(data.openFeedback)));
            TextView note = PortalUi.muted(host,
                    "These are the family-engagement queues, not the "
                            + "internal log. Confidential follow-up "
                            + "notes are never copied to this device; "
                            + "read and write them in the school "
                            + "portal.");
            note.setTextSize(12);
            PortalUi.topMargin(note, 8);
            followUpHolder.addView(note);
        }
        if (emergencyHolder != null) {
            emergencyHolder.removeAllViews();
            int without = data.learnerCount - data.learnersWithContact;
            emergencyHolder.addView(listRow(
                    "Learners with a guardian contact",
                    "Reachable from contacts synced to this device",
                    data.learnersWithContact + " of "
                            + data.learnerCount));
            emergencyHolder.addView(listRow(
                    "Learners without a guardian contact",
                    "Add contacts in the school portal, then sync",
                    Integer.toString(Math.max(0, without))));
            int shown = 0;
            for (com.mukuyujuniorschool.portal.parity.ServicesDepth
                    .LearnerRow row : data.learnersWithoutContact) {
                if (shown++ >= 20) break;
                emergencyHolder.addView(listRow(row.name,
                        row.classLabel, "No contact"));
            }
            if (without > 20) {
                TextView more = PortalUi.muted(host,
                        "Showing first 20 of " + without
                                + " learners without a contact.");
                more.setTextSize(12);
                PortalUi.topMargin(more, 8);
                emergencyHolder.addView(more);
            }
            TextView note = PortalUi.muted(host,
                    "Emergency and critical health notes themselves "
                            + "stay in the school portal and are never "
                            + "shown from a stale offline copy.");
            note.setTextSize(12);
            PortalUi.topMargin(note, 8);
            emergencyHolder.addView(note);
        }
        if (governanceHolder != null) {
            governanceHolder.removeAllViews();
            governanceHolder.addView(listRow("Changes waiting to sync",
                    "Queued on this device", Integer.toString(
                            data.outboxPending)));
            governanceHolder.addView(listRow("Changes needing attention",
                    "Failed sync operations", Integer.toString(
                            data.outboxFailed)));
            governanceHolder.addView(listRow("Open sync conflicts",
                    "Resolve in the Sync centre", Integer.toString(
                            data.openConflicts)));
            governanceHolder.addView(listRow("Last successful sync",
                    null, data.lastSyncAt == null
                            ? "Not yet" : fmtDateHuman(data.lastSyncAt)));
            if (data.recentActivity.isEmpty()) {
                TextView empty = PortalUi.muted(host,
                        "No changes have been queued from this device "
                                + "yet.");
                PortalUi.topMargin(empty, 8);
                governanceHolder.addView(empty);
            }
            for (com.mukuyujuniorschool.portal.parity.ServicesDepth
                    .ActivityRow row : data.recentActivity) {
                governanceHolder.addView(listRow(
                        joinMeta(capitalise(row.kind.replace('_', ' ')),
                                row.entity.replace('_', ' ')),
                        fmtDateHuman(row.createdAt), row.state));
            }
            TextView note = PortalUi.muted(host,
                    "This is this device\u2019s sync activity only. "
                            + "The privileged admin audit history "
                            + "stays in the school portal; no "
                            + "credentials, scores, email bodies or "
                            + "case text are shown here.");
            note.setTextSize(12);
            PortalUi.topMargin(note, 8);
            governanceHolder.addView(note);
        }
    }

    /** Portal hero stat tile: value 18 semibold over label 12. */
    private TextView heroTile(LinearLayout row, String label) {
        LinearLayout tile = new LinearLayout(host);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setBackground(PortalUi.rounded(
                BrandTokens.withAlpha(BrandTokens.WHITE, 26),
                BrandTokens.withAlpha(BrandTokens.WHITE, 26), 12, host));
        tile.setPadding(host.dp(12), host.dp(8), host.dp(12), host.dp(8));
        TextView valueView = PortalUi.bodySemibold(host, "\u2014");
        valueView.setTextSize(18);
        valueView.setTextColor(BrandTokens.WHITE);
        tile.addView(valueView);
        TextView labelView = PortalUi.muted(host, label);
        labelView.setTextSize(12);
        labelView.setTextColor(BrandTokens.withAlpha(
                BrandTokens.WHITE, 179));
        tile.addView(labelView);
        LinearLayout.LayoutParams params = PortalUi.weighted();
        if (row.getChildCount() > 0) params.leftMargin = host.dp(8);
        row.addView(tile, params);
        return valueView;
    }

    /**
     * Settings sections in portal render order (settings-view.tsx),
     * appended under the shell header. Synced values are read-only on
     * device: no server push policy for editing school setup from the
     * app is proven in this codebase, so editing is labelled online
     * only rather than queued into conflicts.
     */
    void fillSettings(final LinearLayout column) {
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        column.addView(body);
        final TextView status = host.bodyText("");
        column.addView(status);
        loadDb(status, database -> {
            SettingsData data = new SettingsData();
            data.profile = database.accountDao().accountProfile(
                    host.accountId);
            data.school = database.structureDao().schoolProfile(
                    host.accountId);
            data.streams = database.structureDao().streams(host.accountId);
            data.subjects = database.structureDao().subjects(
                    host.accountId);
            data.exams = database.structureDao().exams(host.accountId);
            data.bands = database.structureDao().gradingBands(
                    host.accountId);
            data.years = database.structureDao().years(host.accountId);
            data.terms = database.structureDao().terms(host.accountId);
            for (com.mukuyujuniorschool.portal.structured.GradeEntity g
                    : database.structureDao().grades(host.accountId)) {
                data.grades.put(g.id, g.name);
            }
            for (com.mukuyujuniorschool.portal.structured
                    .AcademicYearEntity y : data.years) {
                data.termDates.addAll(database.structureDao().termDates(
                        host.accountId, y.id));
            }
            return data;
        }, data -> renderSettings(body, data));
    }

    private static final class SettingsData {
        com.mukuyujuniorschool.portal.structured.AccountProfileEntity
                profile;
        com.mukuyujuniorschool.portal.structured.SchoolProfileEntity
                school;
        java.util.List<com.mukuyujuniorschool.portal.structured
                .StreamEntity> streams = new ArrayList<
                        com.mukuyujuniorschool.portal.structured
                                .StreamEntity>();
        java.util.List<com.mukuyujuniorschool.portal.structured
                .SubjectEntity> subjects = new ArrayList<
                        com.mukuyujuniorschool.portal.structured
                                .SubjectEntity>();
        java.util.List<com.mukuyujuniorschool.portal.structured
                .ExamEntity> exams = new ArrayList<
                        com.mukuyujuniorschool.portal.structured
                                .ExamEntity>();
        java.util.List<com.mukuyujuniorschool.portal.structured
                .GradingBandEntity> bands = new ArrayList<
                        com.mukuyujuniorschool.portal.structured
                                .GradingBandEntity>();
        java.util.List<com.mukuyujuniorschool.portal.structured
                .AcademicYearEntity> years = new ArrayList<
                        com.mukuyujuniorschool.portal.structured
                                .AcademicYearEntity>();
        java.util.List<com.mukuyujuniorschool.portal.structured
                .TermEntity> terms = new ArrayList<
                        com.mukuyujuniorschool.portal.structured
                                .TermEntity>();
        java.util.List<com.mukuyujuniorschool.portal.structured
                .TermDateEntity> termDates = new ArrayList<
                        com.mukuyujuniorschool.portal.structured
                                .TermDateEntity>();
        final java.util.Map<String, String> grades =
                new java.util.LinkedHashMap<String, String>();
    }

    private void renderSettings(LinearLayout body, SettingsData data) {
        body.removeAllViews();
        boolean superAdmin = "super_admin".equals(host.role);
        boolean admin = superAdmin || "admin".equals(host.role);
        // 1. Your password (all roles, portal first card).
        LinearLayout password = portalCard("Your password",
                data.profile == null ? null
                        : joinMeta(data.profile.fullName,
                                ParityAnalytics.roleLabel(data.profile.role)
                                        + (data.profile.isDeputy
                                                ? " \u00b7 Deputy" : "")));
        password.addView(onlineOnlyNote(
                "Change the password for this account in the school "
                        + "portal. Passwords are never stored on this "
                        + "device."));
        body.addView(password);
        // 2. Admin / super-admin portal sections, in portal order.
        if (admin) {
            body.addView(onlineOnlyCard(null, "School records backup",
                    "This export includes private school and learner "
                            + "records, parent and guardian contact "
                            + "details, and support information. "
                            + "Passwords and password hashes are "
                            + "excluded.",
                    "settings"));
        }
        if (superAdmin) {
            String[] superSections = {
                    "Role-group viewing and downloads",
                    "Successful parent logins",
                    "Laptop pairing & device access",
                    "Offline sync (Android app)",
                    "Admission-number appearance",
                    "School name on downloaded documents",
                    "Welcome screen designer",
                    "School app icon",
                    "PWA installation popup",
                    "Portal backdrop scenes",
                    "Scanned-report parent messages",
                    "Automatic backup delivery",
                    "Parent WhatsApp group invitation",
                    "Advanced report layout",
                    "Lock or allow marks by year, term and CAT"};
            // One grouped card, portal section order preserved:
            // fifteen identical full cards buried the school
            // setup sections below them.
            LinearLayout portalSections = portalCard(
                    "School portal settings",
                    "These sections are managed in the school "
                            + "portal.");
            for (String heading : superSections) {
                LinearLayout row = PortalUi.row(host);
                PortalUi.topMargin(row, 12);
                TextView title = PortalUi.bodySemibold(host, heading);
                title.setTextColor(BrandTokens.NAVY);
                row.addView(title, PortalUi.weighted());
                TextView pill = PortalUi.chip(host, "Online only");
                LinearLayout.LayoutParams pillParams =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT);
                pillParams.leftMargin = host.dp(8);
                row.addView(pill, pillParams);
                portalSections.addView(row);
            }
            if (host.online) {
                portalSections.addView(host.actionButton(
                        "Open in school portal",
                        () -> host.openPortal("settings")));
            }
            body.addView(portalSections);
        }
        if (!admin) {
            // Portal shows school setup only with the settings
            // permission; other roles get the password card above.
            return;
        }
        // 3. School setup (settings permission): synced, read-only.
        LinearLayout school = portalCard("Report card and school details",
                data.school == null
                        ? "No school profile is on this device yet."
                        : null);
        if (data.school != null) {
            school.addView(dlRow("School name", data.school.name));
            school.addView(dlRow("P.O. Box", data.school.poBox));
            school.addView(dlRow("Motto", data.school.motto));
            school.addView(dlRow("Mission", data.school.mission));
            school.addView(dlRow("Vision", data.school.vision));
            school.addView(dlRow("Head teacher", data.school.headTeacher));
            school.addView(dlRow("Location", data.school.location));
            school.addView(dlRow("Phone", data.school.phone));
            school.addView(dlRow("Email", data.school.email));
            school.addView(dlRow("Academic year",
                    data.school.academicYear));
            school.addView(dlRow("Term", data.school.termName));
            school.addView(dlRow("Closing date", data.school.closingDate));
            school.addView(dlRow("Opening date",
                    data.school.resumptionDate));
        }
        school.addView(onlineOnlyNote("Save report card \u2014 online only."));
        body.addView(school);

        LinearLayout streams = portalCard("Streams",
                data.streams.isEmpty()
                        ? "No streams are on this device yet." : null);
        for (com.mukuyujuniorschool.portal.structured.StreamEntity s
                : data.streams) {
            streams.addView(listRow(
                    joinMeta(data.grades.get(s.gradeId), s.name),
                    s.classTeacherLabel == null ? null
                            : "Class teacher: " + s.classTeacherLabel,
                    null));
        }
        streams.addView(onlineOnlyNote(
                "Add stream / Save / Delete \u2014 online only."));
        body.addView(streams);

        LinearLayout subjects = portalCard("Learning areas",
                data.subjects.isEmpty()
                        ? "No learning areas are on this device yet."
                        : null);
        for (com.mukuyujuniorschool.portal.structured.SubjectEntity s
                : data.subjects) {
            subjects.addView(listRow(s.name,
                    s.code == null ? null : "Short: " + s.code, null));
        }
        subjects.addView(onlineOnlyNote(
                "New learning area / Save subjects \u2014 online only."));
        body.addView(subjects);

        LinearLayout exams = portalCard("Exams",
                data.exams.isEmpty()
                        ? "No exams are on this device yet." : null);
        for (com.mukuyujuniorschool.portal.structured.ExamEntity e
                : data.exams) {
            exams.addView(listRow(e.name, null, null));
        }
        exams.addView(onlineOnlyNote("Save exams \u2014 online only."));
        body.addView(exams);

        LinearLayout cats = portalCard("CATs for a specific year and term",
                "Exams above are the CATs offered each term; which CATs "
                        + "run in a chosen year and term is set online.");
        cats.addView(onlineOnlyNote(
                "Save CATs for this term \u2014 online only."));
        body.addView(cats);

        LinearLayout bands = portalCard("Grading scale",
                data.bands.isEmpty()
                        ? "No grading scale is on this device yet." : null);
        if (!data.bands.isEmpty()) {
            List<String[]> rows = new ArrayList<String[]>();
            for (com.mukuyujuniorschool.portal.structured
                    .GradingBandEntity b : data.bands) {
                rows.add(new String[]{b.code,
                        b.minScore == null ? ""
                                : trimNumber(b.minScore),
                        b.points == null ? ""
                                : Integer.toString(b.points),
                        b.descriptor == null ? "" : b.descriptor});
            }
            bands.addView(table(new String[]{"Level", "From", "Pts",
                    "Subject remark"}, rows),
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            host.dp(Math.min(420,
                                    72 + rows.size() * 48))));
        }
        bands.addView(onlineOnlyNote(
                "Save grading scale \u2014 online only. Missing marks "
                        + "are excluded, never counted as zero."));
        body.addView(bands);

        // 4. Calendar (last in portal).
        LinearLayout dates = portalCard(
                "Report dates for a selected year and term",
                data.termDates.isEmpty()
                        ? "No term dates are on this device yet." : null);
        java.util.Map<String, String> yearNames =
                new java.util.LinkedHashMap<String, String>();
        for (com.mukuyujuniorschool.portal.structured
                .AcademicYearEntity y : data.years) {
            yearNames.put(y.id, y.name);
        }
        java.util.Map<String, String> termNames =
                new java.util.LinkedHashMap<String, String>();
        for (com.mukuyujuniorschool.portal.structured.TermEntity t
                : data.terms) {
            termNames.put(t.id, t.name);
        }
        for (com.mukuyujuniorschool.portal.structured.TermDateEntity d
                : data.termDates) {
            dates.addView(listRow(joinMeta(yearNames.get(d.yearId),
                    termNames.get(d.termId)),
                    joinMeta(d.endsOn == null ? null
                                    : "Closing " + d.endsOn,
                            d.startsOn == null ? null
                                    : "Opening " + d.startsOn,
                            d.reportTitle),
                    null));
        }
        dates.addView(onlineOnlyNote(
                "Closing/opening dates, report title and requirements "
                        + "are edited online only."));
        body.addView(dates);
    }

    private static String trimNumber(double value) {
        return value == Math.floor(value)
                ? Integer.toString((int) value)
                : Double.toString(value);
    }

    /**
     * Mail log (mail-view.tsx). Recipient addresses and bodies are
     * never synced to the device, so this is an honest online-only
     * screen with the exact portal heading and subcopy.
     * WIRING: NativeShellActivity must route "mail" here.
     */
    View mailLog() {
        LinearLayout column = host.pageColumn();
        column.addView(host.heading("Mail log"));
        column.addView(host.bodyText("Password email events are logged "
                + "here for accountability. Temporary passwords are "
                + "never saved in the mail log. Portal notifications "
                + "and newsletters are managed in their dedicated "
                + "in-app areas and do not send email unless the "
                + "sender opts in."));
        LinearLayout card = PortalUi.card(host,
                PortalUi.RADIUS_XL, false);
        TextView note = PortalUi.muted(host,
                "Mail records stay in the school portal. Recipient "
                        + "addresses and message bodies are never copied "
                        + "to this device, so there is no offline mail "
                        + "log to show.");
        card.addView(note);
        if (host.online) {
            card.addView(host.actionButton("Open in school portal",
                    () -> host.openPortal("mail")));
        } else {
            TextView offline = PortalUi.muted(host,
                    "Connect to the internet to open this in the school "
                            + "portal.");
            PortalUi.topMargin(offline, 12);
            card.addView(offline);
        }
        column.addView(card);
        return host.scroll(column);
    }

    // ------------------------------------------------------------------
    // Registry v2 screens (homework, events, textbooks, meetings,
    // parent feedback, documents) — all from Room, all offline.
    // ------------------------------------------------------------------

    private interface V2Work<T> {
        T run(V2Repository repository) throws Exception;
    }

    private <T> void loadV2(final TextView status, final V2Work<T> work,
                            final Render<T> render) {
        if (host.gateway == null) {
            status.setText("Offline mode is not set up on this device yet.");
            return;
        }
        final int token = host.loadToken;
        host.gateway.loadDatabase(
                new ShellDataGateway.Callback<MukuyuNativeDatabase>() {
                    @Override public void onResult(
                            final MukuyuNativeDatabase database) {
                        if (database == null) {
                            status.setText("Offline records are not "
                                    + "available on this device yet.");
                            return;
                        }
                        final Object[] holder = new Object[1];
                        host.gateway.runBackground(new Runnable() {
                            @Override public void run() {
                                try {
                                    holder[0] = work.run(new V2Repository(
                                            database, host.accountId,
                                            host.schoolId));
                                } catch (Exception failure) {
                                    holder[0] = failure;
                                }
                            }
                        }, new ShellDataGateway.Callback<Boolean>() {
                            @Override public void onResult(Boolean done) {
                                if (token != host.loadToken) return;
                                if (holder[0] instanceof Exception) {
                                    String message = ((Exception) holder[0])
                                            .getMessage();
                                    status.setText(message == null
                                            || message.trim().isEmpty()
                                            ? "Records could not be loaded."
                                            : message);
                                    return;
                                }
                                status.setText("");
                                @SuppressWarnings("unchecked")
                                T data = (T) holder[0];
                                render.show(data);
                            }
                            @Override public void onError(String message) {
                                if (token == host.loadToken) {
                                    status.setText(message);
                                }
                            }
                        });
                    }
                    @Override public void onError(String message) {
                        if (token == host.loadToken) status.setText(message);
                    }
                });
    }

    private interface V2Write {
        void run(V2Repository repository) throws Exception;
    }

    private void writeV2(final TextView status, final V2Write write,
                         final String doneMessage, final Runnable refresh) {
        loadV2(status, repository -> {
            write.run(repository);
            return Boolean.TRUE;
        }, done -> {
            host.showMessage(doneMessage);
            if (refresh != null) refresh.run();
        });
    }

    private LinearLayout v2Page(String eyebrow, String title, String intro,
                                LinearLayout body, TextView status) {
        LinearLayout column = host.pageColumn();
        column.addView(host.eyebrow(eyebrow));
        column.addView(host.heading(title));
        column.addView(host.bodyText(intro));
        column.addView(body);
        column.addView(status);
        return column;
    }

    private void addRows(LinearLayout body, java.util.List<V2Repository.Row> rows,
                         String emptyText) {
        if (rows.isEmpty()) {
            body.addView(host.bodyText(emptyText));
        }
        for (V2Repository.Row row : rows) {
            String detail = row.detail
                    + (row.pending ? " · Waiting to sync" : "");
            body.addView(listRow(row.title, detail, row.value));
        }
    }

    View homework() {
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        LinearLayout column = v2Page("HOMEWORK", "Homework",
                "Tasks and learner progress from records on this device. "
                        + "Changes save offline and sync when online.",
                body, status);
        column.addView(backToServices(), 3);
        if (host.isStaff()) {
            // New-task needs grade/subject/period: choose them here
            // instead of sending staff to another tab first.
            column.addView(picker(ShellRoutes.HOMEWORK, () -> { },
                    ShellSelectionView.Field.YEAR,
                    ShellSelectionView.Field.TERM,
                    ShellSelectionView.Field.GRADE,
                    ShellSelectionView.Field.STREAM,
                    ShellSelectionView.Field.SUBJECT), 4);
        }
        loadV2(status, repository -> repository.homework(), rows -> {
            LinearLayout card = sectionCard("HOMEWORK TRACKER",
                    rows.size() + (rows.size() == 1 ? " task" : " tasks"),
                    "Tap a task for learner progress.");
            if (rows.isEmpty()) {
                card.addView(host.bodyText("No homework tasks are on this "
                        + "device yet. They appear after the next sync."));
            }
            for (final V2Repository.Row row : rows) {
                card.addView(listRow(row.title, row.detail, row.value));
                Button progress = smallAction("Learner progress",
                        "Learner progress for " + row.title, false,
                        () -> homeworkProgressDialog(status, row));
                if (host.isStaff()) {
                    Button delete = smallAction("Delete task",
                            "Delete homework task " + row.title, false,
                            () -> confirmDialog("Delete homework?",
                                    "The task and its progress are "
                                            + "removed when this syncs.",
                                    () -> writeV2(status, repository ->
                                                    repository
                                                            .deleteHomeworkTask(
                                                                    row.id),
                                            "Homework deleted. It will "
                                                    + "sync when online.",
                                            () -> host.selectRoute(
                                                    ShellRoutes.HOMEWORK,
                                                    false))));
                    card.addView(actionRow(progress, delete));
                } else {
                    card.addView(actionRow(progress));
                }
            }
            body.addView(card);
            if (host.isStaff()) {
                body.addView(host.primaryButton("New homework task", () ->
                        newHomeworkDialog(status)));
            }
        });
        return host.scroll(column);
    }

    private void homeworkProgressDialog(final TextView status,
                                        final V2Repository.Row task) {
        loadV2(status, repository -> repository.homeworkProgress(task.id), rows -> {
            LinearLayout column = new LinearLayout(host);
            column.setOrientation(LinearLayout.VERTICAL);
            if (rows.isEmpty()) {
                column.addView(host.bodyText("No learner progress rows yet. "
                        + "They are created by the school system and "
                        + "arrive on the next sync."));
            }
            for (final V2Repository.Row row : rows) {
                column.addView(listRow(row.title, row.detail, null));
                if (!"complete".equals(row.detail)) {
                    column.addView(host.actionButton("Mark done", () ->
                            writeV2(status, repository ->
                                            repository.setHomeworkProgress(
                                                    row.id, row.secondaryId, "complete"),
                                    "Marked done. It will sync when online.",
                                    () -> host.selectRoute(ShellRoutes.HOMEWORK, false))));
                }
            }
            PortalUi.showPortalDialog(PortalUi.portalDialog(
                    host, task.title, null, scrollWrap(column))
                    .setPositiveButton("Close", null));
        });
    }

    private void newHomeworkDialog(final TextView status) {
        ShellSelection selection = host.selection;
        if (selection.gradeId == null || selection.subjectId == null
                || selection.yearId == null || selection.termId == null) {
            host.showMessage("Choose year, term, grade and subject "
                    + "above, then add homework.");
            return;
        }
        final EditText title = dialogField("Title");
        final EditText instructions = dialogField("Instructions");
        final EditText due = dialogField("Due date (yyyy-MM-dd)");
        View column = dialogColumn(title, instructions, due);
        PortalUi.showPortalDialog(PortalUi.portalDialog(
                host, "New homework task", null, column)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save offline", (dialog, which) -> {
                    final String titleText = textOf(title);
                    if (titleText.isEmpty()) {
                        host.showMessage("Enter a homework title.");
                        return;
                    }
                    final ShellSelection chosen = selection.copy();
                    writeV2(status, repository -> repository.createHomeworkTask(
                                    titleText, textOf(instructions),
                                    chosen.subjectId, chosen.gradeId,
                                    chosen.streamId, chosen.yearId,
                                    chosen.termId,
                                    textOf(due).isEmpty() ? null : textOf(due)),
                            "Homework saved. Learner progress appears after sync.",
                            () -> host.selectRoute(ShellRoutes.HOMEWORK, false));
                }));
    }

    View events() {
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        LinearLayout column = v2Page("SCHOOL EVENTS", "School events",
                "Events calendar from records on this device.",
                body, status);
        column.addView(backToServices(), 3);
        loadV2(status, repository -> repository.events(), rows -> {
            LinearLayout card = sectionCard("EVENTS CALENDAR",
                    rows.size() + (rows.size() == 1 ? " event" : " events"), "");
            addRows(card, rows, "No school events are on this device yet.");
            for (final V2Repository.Row row : rows) {
                if (host.isStaff()) {
                    card.addView(actionRow(smallAction("Delete",
                            "Delete " + row.title, false,
                            () -> confirmDialog("Delete event?",
                                    "The event is removed when this "
                                            + "syncs.",
                                    () -> writeV2(status, repository ->
                                                    repository
                                                            .deleteEvent(
                                                                    row.id),
                                            "Event deleted. It will sync "
                                                    + "when online.",
                                            () -> host.selectRoute(
                                                    ShellRoutes.EVENTS,
                                                    false))))));
                }
            }
            body.addView(card);
            if (host.isStaff()) {
                body.addView(host.primaryButton("New event", () ->
                        newEventDialog(status)));
            }
        });
        return host.scroll(column);
    }

    private void newEventDialog(final TextView status) {
        final EditText title = dialogField("Title");
        final EditText date = dialogField("Date (yyyy-MM-dd)");
        final EditText venue = dialogField("Venue");
        final EditText details = dialogField("Details");
        PortalUi.showPortalDialog(PortalUi.portalDialog(
                host, "New school event", null,
                dialogColumn(title, date, venue, details))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save offline", (dialog, which) -> {
                    if (textOf(title).isEmpty()) {
                        host.showMessage("Enter an event title.");
                        return;
                    }
                    writeV2(status, repository -> repository.saveEvent(null,
                                    textOf(title),
                                    textOf(date).isEmpty() ? null : textOf(date),
                                    "all", textOf(venue), textOf(details)),
                            "Event saved. It will sync when online.",
                            () -> host.selectRoute(ShellRoutes.EVENTS, false));
                }));
    }

    // ------------------------------------------------------------------
    // Textbooks (textbooks-view.tsx)
    // ------------------------------------------------------------------

    private static final class TextbookData {
        java.util.List<com.mukuyujuniorschool.portal.structured
                .TextbookAssignmentEntity> books = new ArrayList<
                        com.mukuyujuniorschool.portal.structured
                                .TextbookAssignmentEntity>();
        final java.util.Map<String, String> learners =
                new java.util.LinkedHashMap<String, String>();
        final java.util.Map<String, String> classes =
                new java.util.LinkedHashMap<String, String>();
        final java.util.Map<String, String> subjects =
                new java.util.LinkedHashMap<String, String>();
        final java.util.Map<String, String> staff =
                new java.util.LinkedHashMap<String, String>();
        /** assignmentGroupId (or title fallback) -> copy count. */
        final java.util.Map<String, Integer> groupSizes =
                new java.util.LinkedHashMap<String, Integer>();
        /** Roster for the multi-select assign card. */
        final java.util.List<com.mukuyujuniorschool.portal.parity
                .TextbookSelection.LearnerOption> roster =
                new ArrayList<com.mukuyujuniorschool.portal.parity
                        .TextbookSelection.LearnerOption>();
        final java.util.List<String[]> gradeOptions =
                new ArrayList<String[]>();
        final java.util.List<String[]> subjectOptions =
                new ArrayList<String[]>();
    }

    private static String textbookGroupKey(
            com.mukuyujuniorschool.portal.structured
                    .TextbookAssignmentEntity book) {
        return book.assignmentGroupId != null
                && !book.assignmentGroupId.trim().isEmpty()
                ? "g:" + book.assignmentGroupId
                : "t:" + (book.title == null ? ""
                        : book.title.trim().toLowerCase(
                                java.util.Locale.UK));
    }

    View textbooks() {
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        LinearLayout column = host.pageColumn();
        column.addView(host.eyebrow("MUKUYU JUNIOR SCHOOL"));
        TextView heading = PortalUi.serifHeading(host, "Textbooks", 24);
        PortalUi.topMargin(heading, 6);
        column.addView(heading);
        column.addView(host.bodyText("Teachers can share a textbook with "
                + "several learners. Each learner sees only books "
                + "linked to their own account."));
        LinearLayout refreshRow = PortalUi.row(host);
        PortalUi.topMargin(refreshRow, 10);
        refreshRow.addView(refreshButton(ShellRoutes.TEXTBOOKS));
        column.addView(refreshRow);
        column.addView(body);
        column.addView(status);
        loadDb(status, database -> {
            TextbookData data = new TextbookData();
            data.books = database.v2Dao().textbookAssignments(
                    host.accountId, 1000);
            java.util.Map<String, String> grades =
                    new java.util.LinkedHashMap<String, String>();
            for (com.mukuyujuniorschool.portal.structured.GradeEntity g
                    : database.structureDao().grades(host.accountId)) {
                grades.put(g.id, g.name);
            }
            java.util.Map<String, String> streams =
                    new java.util.LinkedHashMap<String, String>();
            for (com.mukuyujuniorschool.portal.structured.StreamEntity s
                    : database.structureDao().streams(host.accountId)) {
                streams.put(s.id, s.name);
            }
            for (com.mukuyujuniorschool.portal.structured.LearnerEntity l
                    : database.learnerDao().learnersPage(
                            host.accountId, 20000, 0)) {
                data.learners.put(l.id, l.fullName);
                data.classes.put(l.id, joinMeta(grades.get(l.gradeId),
                        streams.get(l.streamId)));
                data.roster.add(new com.mukuyujuniorschool.portal.parity
                        .TextbookSelection.LearnerOption(l.id, l.fullName,
                                l.gradeId, grades.get(l.gradeId),
                                l.streamId, streams.get(l.streamId)));
            }
            for (java.util.Map.Entry<String, String> grade
                    : grades.entrySet()) {
                data.gradeOptions.add(new String[]{grade.getKey(),
                        grade.getValue()});
            }
            for (com.mukuyujuniorschool.portal.structured.SubjectEntity s
                    : database.structureDao().subjects(host.accountId)) {
                data.subjects.put(s.id, s.name);
                data.subjectOptions.add(new String[]{s.id, s.name});
            }
            for (com.mukuyujuniorschool.portal.structured
                    .StaffDirectoryEntity s
                    : database.accountDao().staffDirectory(host.accountId)) {
                data.staff.put(s.id, s.fullName);
            }
            for (com.mukuyujuniorschool.portal.structured
                    .TextbookAssignmentEntity b : data.books) {
                String key = textbookGroupKey(b);
                Integer count = data.groupSizes.get(key);
                data.groupSizes.put(key, count == null ? 1 : count + 1);
            }
            return data;
        }, data -> renderTextbooks(body, status, data));
        return host.scroll(column);
    }

    private void renderTextbooks(final LinearLayout body,
                                 final TextView status,
                                 final TextbookData data) {
        body.removeAllViews();
        boolean student = "student".equals(host.role);
        java.util.Set<String> titles = new java.util.HashSet<String>();
        int sharedCopies = 0;
        for (com.mukuyujuniorschool.portal.structured
                .TextbookAssignmentEntity b : data.books) {
            if (b.title != null) {
                titles.add(b.title.trim().toLowerCase(
                        java.util.Locale.UK));
            }
            Integer size = data.groupSizes.get(textbookGroupKey(b));
            if (size != null && size > 1) sharedCopies++;
        }
        LinearLayout kpiRow = PortalUi.row(host);
        PortalUi.topMargin(kpiRow, 12);
        kpiTile(kpiRow, "TITLES", Integer.toString(titles.size()),
                "Distinct books in view");
        kpiTile(kpiRow, "ASSIGNMENTS",
                Integer.toString(data.books.size()), "Learner copies");
        body.addView(kpiRow);
        LinearLayout kpiRow2 = PortalUi.row(host);
        PortalUi.topMargin(kpiRow2, 8);
        // Third KPI spans the phone width instead of leaving a
        // blank half-row beside it (portal shows all three in a
        // row on desktop).
        kpiTile(kpiRow2, "SHARED", Integer.toString(sharedCopies),
                "Copies from shared books");
        body.addView(kpiRow2);

        if (host.isStaff()) {
            LinearLayout assign = PortalUi.shadowCard(host);
            assign.setPadding(host.dp(20), host.dp(20), host.dp(20),
                    host.dp(20));
            assign.addView(PortalUi.cardTitle(host, "Assign a textbook"));
            TextView assignSub = PortalUi.muted(host,
                    "Choose several learners to share the same book "
                            + "details. Each learner receives a separate "
                            + "private assignment; learner choices are "
                            + "restricted to your teaching scope.");
            PortalUi.topMargin(assignSub, 6);
            assign.addView(assignSub);
            // Portal multi-select: search + Grade/Stream/Class
            // filters, Select filtered / Clear, quick-select groups
            // (de-duplicated), checkbox list. Share stays disabled
            // at 0 selected, exactly like the portal.
            final java.util.Set<String> selected =
                    new java.util.LinkedHashSet<String>();
            if (host.selection.learnerId != null
                    && data.learners.containsKey(
                            host.selection.learnerId)) {
                selected.add(host.selection.learnerId);
            }
            final TextView learnersLabel = PortalUi.bodySemibold(host,
                    "Learners (0 selected)");
            PortalUi.topMargin(learnersLabel, 12);
            assign.addView(learnersLabel);
            final EditText learnerSearch = new EditText(host);
            learnerSearch.setHint("Search learners");
            learnerSearch.setContentDescription("Search learners");
            learnerSearch.setSingleLine(true);
            PortalUi.styleInput(learnerSearch);
            PortalUi.topMargin(learnerSearch, 6);
            assign.addView(learnerSearch);
            List<String> gradeLabels = new ArrayList<String>();
            gradeLabels.add("All grades");
            for (String[] grade : data.gradeOptions) {
                gradeLabels.add(grade[1]);
            }
            final Spinner gradeSpinner = labelledSpinner(assign,
                    "Grade", gradeLabels);
            if (host.selection.gradeId != null) {
                for (int i = 0; i < data.gradeOptions.size(); i++) {
                    if (host.selection.gradeId.equals(
                            data.gradeOptions.get(i)[0])) {
                        gradeSpinner.setSelection(i + 1);
                    }
                }
            }
            final List<String> streamNames = com.mukuyujuniorschool
                    .portal.parity.TextbookSelection.streamNames(
                            data.roster);
            List<String> streamLabels = new ArrayList<String>();
            streamLabels.add("All streams");
            streamLabels.addAll(streamNames);
            final Spinner streamSpinner = labelledSpinner(assign,
                    "Stream", streamLabels);
            final List<String> classLabels = com.mukuyujuniorschool
                    .portal.parity.TextbookSelection.classLabels(
                            data.roster);
            List<String> classOptions = new ArrayList<String>();
            classOptions.add("All classes");
            classOptions.addAll(classLabels);
            final Spinner classSpinner = labelledSpinner(assign,
                    "Class", classOptions);
            final LinearLayout checkboxHolder = new LinearLayout(host);
            checkboxHolder.setOrientation(LinearLayout.VERTICAL);
            final TextView showingLine = PortalUi.muted(host, "");
            showingLine.setTextSize(12);
            PortalUi.topMargin(showingLine, 8);
            final Button[] shareRef = new Button[1];
            final Runnable[] refreshSelection = new Runnable[1];
            final Runnable[] refreshList = new Runnable[1];
            refreshSelection[0] = () -> {
                learnersLabel.setText("Learners (" + selected.size()
                        + " selected)");
                if (shareRef[0] != null) {
                    shareRef[0].setText("Share with " + selected.size()
                            + (selected.size() == 1
                                    ? " learner" : " learners"));
                    shareRef[0].setEnabled(!selected.isEmpty());
                    shareRef[0].setAlpha(selected.isEmpty() ? 0.5f : 1f);
                }
            };
            refreshList[0] = () -> {
                int gradeIndex = gradeSpinner.getSelectedItemPosition() - 1;
                String gradeId = gradeIndex >= 0
                        && gradeIndex < data.gradeOptions.size()
                        ? data.gradeOptions.get(gradeIndex)[0] : null;
                int streamIndex =
                        streamSpinner.getSelectedItemPosition() - 1;
                String streamName = streamIndex >= 0
                        && streamIndex < streamNames.size()
                        ? streamNames.get(streamIndex) : null;
                int classIndex = classSpinner.getSelectedItemPosition() - 1;
                String classLabel = classIndex >= 0
                        && classIndex < classLabels.size()
                        ? classLabels.get(classIndex) : null;
                java.util.List<com.mukuyujuniorschool.portal.parity
                        .TextbookSelection.LearnerOption> filtered =
                        com.mukuyujuniorschool.portal.parity
                                .TextbookSelection.filter(data.roster,
                                        learnerSearch.getText().toString(),
                                        gradeId, streamName, classLabel);
                checkboxHolder.removeAllViews();
                if (filtered.isEmpty()) {
                    TextView empty = PortalUi.muted(host, data.roster
                            .isEmpty()
                            ? "No learners are on this device yet. Sync "
                                    + "online first, then learners can "
                                    + "be selected offline."
                            : "No learners match this search and "
                                    + "filters. Clear the search or "
                                    + "choose All to see the roster.");
                    PortalUi.topMargin(empty, 8);
                    checkboxHolder.addView(empty);
                }
                int shown = Math.min(filtered.size(), 200);
                for (int i = 0; i < shown; i++) {
                    final com.mukuyujuniorschool.portal.parity
                            .TextbookSelection.LearnerOption learner =
                            filtered.get(i);
                    CheckBox box = new CheckBox(host);
                    box.setText(learner.classLabel.isEmpty()
                            ? learner.name
                            : learner.name + " \u00b7 "
                                    + learner.classLabel);
                    box.setTextSize(14);
                    box.setTextColor(BrandTokens.INK);
                    box.setTypeface(PortalUi.sans(host, 400));
                    box.setMinHeight(host.dp(48));
                    box.setContentDescription("Select " + learner.name);
                    box.setChecked(selected.contains(learner.id));
                    box.setOnCheckedChangeListener((button, checked) -> {
                        if (checked) {
                            selected.add(learner.id);
                        } else {
                            selected.remove(learner.id);
                        }
                        refreshSelection[0].run();
                    });
                    checkboxHolder.addView(box);
                }
                showingLine.setText(filtered.size() + " learner(s) match"
                        + (filtered.size() > shown
                                ? "; showing first " + shown
                                        + " \u2014 Select filtered "
                                        + "selects all "
                                        + filtered.size() + "."
                                : "."));
                refreshSelection[0].run();
            };
            assign.addView(actionRow(
                    smallAction("Select filtered",
                            "Select all filtered learners", true, () -> {
                                int gradeIndex = gradeSpinner
                                        .getSelectedItemPosition() - 1;
                                String gradeId = gradeIndex >= 0
                                        && gradeIndex < data.gradeOptions
                                                .size()
                                        ? data.gradeOptions
                                                .get(gradeIndex)[0] : null;
                                int streamIndex = streamSpinner
                                        .getSelectedItemPosition() - 1;
                                String streamName = streamIndex >= 0
                                        && streamIndex < streamNames.size()
                                        ? streamNames.get(streamIndex)
                                        : null;
                                int classIndex = classSpinner
                                        .getSelectedItemPosition() - 1;
                                String classLabel = classIndex >= 0
                                        && classIndex < classLabels.size()
                                        ? classLabels.get(classIndex)
                                        : null;
                                com.mukuyujuniorschool.portal.parity
                                        .TextbookSelection.selectFiltered(
                                                selected,
                                                com.mukuyujuniorschool
                                                        .portal.parity
                                                        .TextbookSelection
                                                        .filter(data.roster,
                                                                learnerSearch
                                                                        .getText()
                                                                        .toString(),
                                                                gradeId,
                                                                streamName,
                                                                classLabel));
                                refreshList[0].run();
                            }),
                    smallAction("Clear", "Clear learner selection",
                            false, () -> {
                                selected.clear();
                                refreshList[0].run();
                            })));
            java.util.List<com.mukuyujuniorschool.portal.parity
                    .TextbookSelection.Group> groups =
                    com.mukuyujuniorschool.portal.parity.TextbookSelection
                            .quickGroups(data.roster);
            if (!groups.isEmpty()) {
                TextView groupsLabel = PortalUi.eyebrow(host,
                        "QUICK-SELECT GROUPS");
                PortalUi.topMargin(groupsLabel, 12);
                assign.addView(groupsLabel);
                LinearLayout chips = chipRow();
                for (final com.mukuyujuniorschool.portal.parity
                        .TextbookSelection.Group group : groups) {
                    chips.addView(filterChip(group.label + " ("
                            + group.learnerIds.size() + ")", false, () -> {
                                com.mukuyujuniorschool.portal.parity
                                        .TextbookSelection.selectGroup(
                                                selected, group);
                                refreshList[0].run();
                            }));
                }
                assign.addView(scrollRow(chips));
            }
            assign.addView(showingLine);
            assign.addView(checkboxHolder);
            AdapterView.OnItemSelectedListener filterListener =
                    new AdapterView.OnItemSelectedListener() {
                        @Override public void onItemSelected(
                                AdapterView<?> parent, View view,
                                int position, long id) {
                            refreshList[0].run();
                        }
                        @Override public void onNothingSelected(
                                AdapterView<?> parent) { }
                    };
            gradeSpinner.setOnItemSelectedListener(filterListener);
            streamSpinner.setOnItemSelectedListener(filterListener);
            classSpinner.setOnItemSelectedListener(filterListener);
            liveSearch(learnerSearch, refreshList[0]);
            // Portal field order: title, author, subject, return
            // date, note.
            final EditText title = labelledField(assign, "Textbook title",
                    "e.g. Integrated Science Learner\u2019s Book");
            final EditText author = labelledField(assign,
                    "Author (optional)", "Author or publisher");
            List<String> subjectLabels = new ArrayList<String>();
            subjectLabels.add("No subject");
            for (String[] subject : data.subjectOptions) {
                subjectLabels.add(subject[1]);
            }
            final Spinner subjectSpinner = labelledSpinner(assign,
                    "Subject (optional)", subjectLabels);
            if (host.selection.subjectId != null) {
                for (int i = 0; i < data.subjectOptions.size(); i++) {
                    if (host.selection.subjectId.equals(
                            data.subjectOptions.get(i)[0])) {
                        subjectSpinner.setSelection(i + 1);
                    }
                }
            }
            final EditText due = labelledField(assign,
                    "Return date (optional)", "yyyy-MM-dd");
            final EditText note = labelledField(assign,
                    "Note (optional)",
                    "Page range or reading instruction");
            Button share = host.primaryButton("Share with 0 learners",
                    () -> {
                        if (selected.isEmpty()) {
                            host.showMessage("Choose at least one "
                                    + "learner first.");
                            return;
                        }
                        if (textOf(title).isEmpty()) {
                            host.showMessage(
                                    "Enter the textbook title.");
                            return;
                        }
                        final java.util.List<String> learnerIds =
                                new ArrayList<String>(selected);
                        int subjectIndex = subjectSpinner
                                .getSelectedItemPosition() - 1;
                        final String subjectId = subjectIndex >= 0
                                && subjectIndex < data.subjectOptions
                                        .size()
                                ? data.subjectOptions.get(subjectIndex)[0]
                                : null;
                        writeV2(status, repository -> repository
                                        .createTextbooks(learnerIds,
                                                textOf(title),
                                                textOf(author), subjectId,
                                                textOf(due).isEmpty()
                                                        ? null : textOf(due),
                                                textOf(note).isEmpty()
                                                        ? null
                                                        : textOf(note)),
                                "Textbook shared with " + learnerIds.size()
                                        + (learnerIds.size() == 1
                                                ? " learner" : " learners")
                                        + ". It will sync when online.",
                                () -> host.selectRoute(
                                        ShellRoutes.TEXTBOOKS, false));
                    });
            shareRef[0] = share;
            assign.addView(share);
            refreshList[0].run();
            body.addView(assign);
        }

        final String[] shareFilter = new String[]{"all"};
        final String[] query = new String[]{""};
        final LinearLayout listHolder = new LinearLayout(host);
        listHolder.setOrientation(LinearLayout.VERTICAL);
        LinearLayout assigned = PortalUi.shadowCard(host);
        LinearLayout headRow = PortalUi.row(host);
        headRow.addView(PortalUi.cardTitle(host, student
                ? "Books assigned to you" : "Assigned textbooks"),
                PortalUi.weighted());
        final TextView countPill = PortalUi.chip(host, "");
        headRow.addView(countPill);
        assigned.addView(headRow);
        TextView assignedSub = PortalUi.muted(host, student
                ? "This list is private to your learner account. Shared "
                        + "books show how many learners received the "
                        + "same title."
                : "Book assignments visible within your authorized "
                        + "school scope. Shared books show every learner "
                        + "who received the same title.");
        PortalUi.topMargin(assignedSub, 6);
        assigned.addView(assignedSub);
        // Portal order: count, Download allocation CSV, search,
        // All/Shared/Individual pills, then the cards. Search is
        // live; controls stay visible when the list is empty so
        // the arrangement never collapses to a plain card.
        if (!student) {
            Button csv = host.actionButton(
                    "Download allocation CSV", () ->
                            shareTextbookCsv(data, shareFilter[0],
                                    query[0]));
            if (data.books.isEmpty()) {
                csv.setEnabled(false);
                csv.setAlpha(0.5f);
            }
            assigned.addView(csv);
        }
        TextView findLabel = PortalUi.filterLabel(host,
                "Find an assignment");
        PortalUi.topMargin(findLabel, 12);
        assigned.addView(findLabel);
        final EditText find = new EditText(host);
        find.setHint("Book, learner, subject, or class");
        find.setContentDescription("Search assigned textbooks");
        find.setSingleLine(true);
        PortalUi.styleInput(find);
        assigned.addView(find);
        LinearLayout pills = chipRow();
        final Button[] pillButtons = new Button[3];
        String[][] options = {{"all", "All"}, {"shared", "Shared"},
                {"individual", "Individual"}};
        for (int i = 0; i < options.length; i++) {
            final String value = options[i][0];
            final int index = i;
            pillButtons[i] = filterChip(options[i][1],
                    value.equals(shareFilter[0]), () -> {
                        shareFilter[0] = value;
                        for (int j = 0; j < pillButtons.length; j++) {
                            setChipSelected(pillButtons[j],
                                    options[j][1], j == index);
                        }
                        renderTextbookList(listHolder, status, data,
                                shareFilter[0], query[0], countPill);
                    });
            pills.addView(pillButtons[i]);
        }
        assigned.addView(scrollRow(pills));
        liveSearch(find, () -> {
            query[0] = find.getText().toString();
            renderTextbookList(listHolder, status, data,
                    shareFilter[0], query[0], countPill);
        });
        assigned.addView(listHolder);
        body.addView(assigned);
        renderTextbookList(listHolder, status, data, shareFilter[0],
                query[0], countPill);
    }

    private java.util.List<com.mukuyujuniorschool.portal.structured
            .TextbookAssignmentEntity> filteredTextbooks(
                    TextbookData data, String shareFilter, String query) {
        String needle = query == null ? ""
                : query.trim().toLowerCase(java.util.Locale.UK);
        java.util.List<com.mukuyujuniorschool.portal.structured
                .TextbookAssignmentEntity> out = new ArrayList<
                        com.mukuyujuniorschool.portal.structured
                                .TextbookAssignmentEntity>();
        for (com.mukuyujuniorschool.portal.structured
                .TextbookAssignmentEntity b : data.books) {
            Integer size = data.groupSizes.get(textbookGroupKey(b));
            boolean shared = size != null && size > 1;
            if ("shared".equals(shareFilter) && !shared) continue;
            if ("individual".equals(shareFilter) && shared) continue;
            if (!needle.isEmpty()) {
                String haystack = joinMeta(b.title,
                        data.learners.get(b.learnerId),
                        data.subjects.get(b.subjectId),
                        data.classes.get(b.learnerId))
                        .toLowerCase(java.util.Locale.UK);
                if (!haystack.contains(needle)) continue;
            }
            out.add(b);
        }
        return out;
    }

    private void renderTextbookList(final LinearLayout holder,
                                    final TextView status,
                                    final TextbookData data,
                                    String shareFilter, String query,
                                    TextView countPill) {
        holder.removeAllViews();
        boolean student = "student".equals(host.role);
        java.util.List<com.mukuyujuniorschool.portal.structured
                .TextbookAssignmentEntity> shown =
                filteredTextbooks(data, shareFilter, query);
        countPill.setText(shown.size() + " of " + data.books.size()
                + (data.books.size() == 1 ? " book" : " books"));
        if (shown.isEmpty()) {
            TextView empty = PortalUi.muted(host, !data.books.isEmpty()
                    ? "No assignments match this filter. Clear the "
                            + "search or choose All to see every textbook."
                    : student
                            ? "No textbooks have been assigned yet. Your "
                                    + "teacher\u2019s assignments will "
                                    + "appear here."
                            : "No textbook assignments yet. Assign a book "
                                    + "above; learners will see it in "
                                    + "their own portal.");
            PortalUi.topMargin(empty, 12);
            holder.addView(empty);
            return;
        }
        for (final com.mukuyujuniorschool.portal.structured
                .TextbookAssignmentEntity book : shown) {
            Integer sizeBox = data.groupSizes.get(textbookGroupKey(book));
            final int groupSize = sizeBox == null ? 1 : sizeBox;
            boolean shared = groupSize > 1;
            LinearLayout card = PortalUi.shadowCard(host);
            TextView title = PortalUi.bodySemibold(host,
                    book.title == null ? "" : book.title);
            title.setTextColor(BrandTokens.NAVY);
            card.addView(title);
            if (book.author != null && !book.author.trim().isEmpty()) {
                TextView author = PortalUi.muted(host, book.author.trim());
                PortalUi.topMargin(author, 2);
                card.addView(author);
            }
            LinearLayout pills = PortalUi.row(host);
            PortalUi.topMargin(pills, 8);
            pills.addView(shared
                    ? PortalUi.chipInfo(host,
                            "Shared with " + groupSize + " learners")
                    : PortalUi.chip(host, "Individual copy"));
            if (book.dueDate != null && !book.dueDate.trim().isEmpty()) {
                TextView due = PortalUi.chip(host,
                        "Due " + book.dueDate.trim());
                LinearLayout.LayoutParams dueParams =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT);
                dueParams.leftMargin = host.dp(8);
                pills.addView(due, dueParams);
            }
            card.addView(pills);
            if (book.subjectId != null
                    && data.subjects.get(book.subjectId) != null) {
                card.addView(dlRow("Subject",
                        data.subjects.get(book.subjectId)));
            }
            if (!student) {
                card.addView(dlRow("Learner",
                        data.learners.get(book.learnerId)));
                card.addView(dlRow("Class",
                        data.classes.get(book.learnerId)));
            }
            card.addView(dlRow("Assigned by",
                    data.staff.get(book.assignedBy)));
            if (book.dueDate != null && !book.dueDate.trim().isEmpty()) {
                card.addView(dlRow("Due", book.dueDate.trim()));
            }
            if (book.notes != null && !book.notes.trim().isEmpty()) {
                TextView notes = PortalUi.body(host, book.notes.trim());
                notes.setBackground(PortalUi.rounded(BrandTokens.PAPER,
                        0, 8, host));
                notes.setPadding(host.dp(12), host.dp(8), host.dp(12),
                        host.dp(8));
                PortalUi.topMargin(notes, 12);
                card.addView(notes);
            }
            if ("pending".equals(book.syncState)) {
                TextView pending = PortalUi.muted(host,
                        "Waiting to sync");
                pending.setTextSize(12);
                PortalUi.topMargin(pending, 8);
                card.addView(pending);
            }
            if (host.isStaff()) {
                Button removeCopy = smallAction("Remove",
                        "Remove this copy of " + book.title, false,
                        () -> confirmDialog("Remove textbook "
                                        + "assignment?",
                                "To change it, remove and reassign.",
                                () -> writeV2(status,
                                        repository -> repository
                                                .deleteTextbook(book.id),
                                        "Removed. It will sync when "
                                                + "online.",
                                        () -> host.selectRoute(
                                                ShellRoutes.TEXTBOOKS,
                                                false))));
                if (shared) {
                    Button removeAll = smallAction(
                            "Remove all " + groupSize,
                            "Remove all " + groupSize + " copies",
                            false,
                            () -> confirmDialog("Remove shared "
                                            + "textbook?",
                                    "Remove \u201c" + book.title
                                            + "\u201d from all "
                                            + groupSize
                                            + " learners in this shared "
                                            + "assignment?",
                                    () -> removeTextbookGroup(
                                            status, data, book)));
                    card.addView(actionRow(removeCopy, removeAll));
                } else {
                    card.addView(actionRow(removeCopy));
                }
            }
            holder.addView(card);
        }
    }

    private void removeTextbookGroup(final TextView status,
                                     final TextbookData data,
                                     com.mukuyujuniorschool.portal
                                             .structured
                                             .TextbookAssignmentEntity book) {
        final String key = textbookGroupKey(book);
        final java.util.List<String> ids = new ArrayList<String>();
        for (com.mukuyujuniorschool.portal.structured
                .TextbookAssignmentEntity b : data.books) {
            if (key.equals(textbookGroupKey(b))) ids.add(b.id);
        }
        writeV2(status, repository -> {
            for (String id : ids) repository.deleteTextbook(id);
        }, "Removed " + ids.size() + " textbook assignments. They will "
                + "sync when online.",
                () -> host.selectRoute(ShellRoutes.TEXTBOOKS, false));
    }

    private void shareTextbookCsv(TextbookData data, String shareFilter,
                                  String query) {
        java.util.List<com.mukuyujuniorschool.portal.structured
                .TextbookAssignmentEntity> shown =
                filteredTextbooks(data, shareFilter, query);
        StringBuilder csv = new StringBuilder("\uFEFF");
        csv.append("Textbook,Author / Publisher,Subject,Learner,Grade,"
                + "Stream / Class,Assigned by,Assigned date,Due date,"
                + "Due status,Shared with learners,Learner note\r\n");
        for (com.mukuyujuniorschool.portal.structured
                .TextbookAssignmentEntity b : shown) {
            String classLabel = data.classes.get(b.learnerId);
            String grade = classLabel == null ? ""
                    : classLabel.split(" \u00b7 ")[0];
            String stream = classLabel == null
                    || !classLabel.contains(" \u00b7 ") ? ""
                    : classLabel.substring(
                            classLabel.indexOf(" \u00b7 ") + 3);
            Integer size = data.groupSizes.get(textbookGroupKey(b));
            csv.append(csvRow(b.title, b.author,
                    data.subjects.get(b.subjectId),
                    data.learners.get(b.learnerId), grade, stream,
                    data.staff.get(b.assignedBy), "",
                    b.dueDate == null ? "" : b.dueDate,
                    b.dueDate == null || b.dueDate.trim().isEmpty()
                            ? "No due date" : "Due " + b.dueDate.trim(),
                    size == null ? "1" : Integer.toString(size),
                    b.notes));
        }
        shareText("mukuyu-textbook-allocations.csv", csv.toString(),
                "text/csv");
    }

    View meetings() {
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        LinearLayout column = v2Page("MEETINGS", "Meeting requests",
                "Parent–teacher meeting requests from records on this device.",
                body, status);
        column.addView(backToServices(), 3);
        if ("parent".equals(host.role)) {
            column.addView(picker(ShellRoutes.MEETINGS, () -> { },
                    ShellSelectionView.Field.GRADE,
                    ShellSelectionView.Field.STREAM,
                    ShellSelectionView.Field.LEARNER), 4);
        }
        loadV2(status, repository -> repository.meetings(), rows -> {
            LinearLayout card = sectionCard("MEETING REQUESTS",
                    rows.size() + (rows.size() == 1 ? " request" : " requests"), "");
            addRows(card, rows, "No meeting requests are on this device yet.");
            for (final V2Repository.Row row : rows) {
                if (host.isStaff() && "pending".equals(row.value)) {
                    card.addView(actionRow(smallAction("Respond",
                            "Respond to " + row.title, true,
                            () -> respondMeetingDialog(status, row))));
                }
            }
            body.addView(card);
            if ("parent".equals(host.role)) {
                body.addView(host.primaryButton("Request a meeting", () ->
                        newMeetingDialog(status)));
            }
        });
        return host.scroll(column);
    }

    static String normalizeMeetingMethod(String raw) {
        String m = raw == null ? "" : raw.trim().toLowerCase(java.util.Locale.ROOT).replace(' ', '_').replace('-', '_');
        return ("phone".equals(m) || "email".equals(m)) ? m : "in_person";
    }
    private void newMeetingDialog(final TextView status) {
        final String learnerId = host.selection.learnerId;
        if (learnerId == null) {
            host.showMessage("Choose class, stream and learner above, "
                    + "then request a meeting.");
            return;
        }
        final EditText topic = dialogField("Topic");
        final EditText method = dialogField("Preferred method (in_person / phone / email)");
        final EditText date = dialogField("Preferred date (yyyy-MM-dd)");
        PortalUi.showPortalDialog(PortalUi.portalDialog(
                host, "Request a meeting", null,
                dialogColumn(topic, method, date))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Send offline", (dialog, which) -> {
                    if (textOf(topic).isEmpty()) {
                        host.showMessage("Enter what the meeting is about.");
                        return;
                    }
                    writeV2(status, repository -> repository.createMeeting(
                                    learnerId, textOf(topic),
                                    normalizeMeetingMethod(textOf(method)),
                                    textOf(date).isEmpty() ? null : textOf(date)),
                            "Meeting requested. It will sync when online.",
                            () -> host.selectRoute(ShellRoutes.MEETINGS, false));
                }));
    }

    private void respondMeetingDialog(final TextView status,
                                      final V2Repository.Row row) {
        final EditText response = dialogField("Staff response");
        PortalUi.showPortalDialog(PortalUi.portalDialog(
                host, "Respond to meeting request", null,
                dialogColumn(response))
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Decline", (dialog, which) ->
                        writeV2(status, repository -> repository.respondMeeting(
                                        row.id, "declined", textOf(response)),
                                "Response saved. It will sync when online.",
                                () -> host.selectRoute(ShellRoutes.MEETINGS, false)))
                .setPositiveButton("Accept", (dialog, which) ->
                        writeV2(status, repository -> repository.respondMeeting(
                                        row.id, "accepted", textOf(response)),
                                "Response saved. It will sync when online.",
                                () -> host.selectRoute(ShellRoutes.MEETINGS, false))));
    }

    // ------------------------------------------------------------------
    // Parents Feedback (qr-parent-feedback-inbox.tsx)
    // ------------------------------------------------------------------

    View parentFeedback() {
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        LinearLayout column = host.pageColumn();
        TextView eyebrow = PortalUi.eyebrow(host,
                "FAMILY CONNECTION \u00b7 PRIVATE", 0xFF155E75);
        column.addView(eyebrow);
        TextView heading = PortalUi.serifHeading(host,
                "Messages from scanned report cards", 24);
        PortalUi.topMargin(heading, 6);
        column.addView(heading);
        column.addView(host.bodyText("The Super Admin can review all "
                + "messages. Teachers see messages routed to them or "
                + "their class assignment."));
        LinearLayout refreshRow = PortalUi.row(host);
        PortalUi.topMargin(refreshRow, 10);
        refreshRow.addView(refreshButton("parent-feedback"));
        column.addView(refreshRow);
        column.addView(body);
        column.addView(status);
        loadDb(status, database -> {
            FeedbackData data = new FeedbackData();
            data.rows = database.v2Dao().qrParentFeedback(
                    host.accountId, 500);
            java.util.Map<String, String> grades =
                    new java.util.LinkedHashMap<String, String>();
            for (com.mukuyujuniorschool.portal.structured.GradeEntity g
                    : database.structureDao().grades(host.accountId)) {
                grades.put(g.id, g.name);
            }
            java.util.Map<String, String> streams =
                    new java.util.LinkedHashMap<String, String>();
            for (com.mukuyujuniorschool.portal.structured.StreamEntity s
                    : database.structureDao().streams(host.accountId)) {
                streams.put(s.id, s.name);
            }
            for (com.mukuyujuniorschool.portal.structured.LearnerEntity l
                    : database.learnerDao().learnersPage(
                            host.accountId, 20000, 0)) {
                data.learners.put(l.id, l.fullName);
                data.classes.put(l.id, joinMeta(grades.get(l.gradeId),
                        streams.get(l.streamId)));
            }
            return data;
        }, data -> renderFeedback(body, status, data));
        return host.scroll(column);
    }

    private static final class FeedbackData {
        java.util.List<com.mukuyujuniorschool.portal.structured
                .QrParentFeedbackEntity> rows = new ArrayList<
                        com.mukuyujuniorschool.portal.structured
                                .QrParentFeedbackEntity>();
        final java.util.Map<String, String> learners =
                new java.util.LinkedHashMap<String, String>();
        final java.util.Map<String, String> classes =
                new java.util.LinkedHashMap<String, String>();
    }

    private void renderFeedback(final LinearLayout body,
                                final TextView status,
                                final FeedbackData data) {
        body.removeAllViews();
        final String[] filter = new String[]{"all"};
        final String[] query = new String[]{""};
        final LinearLayout holder = new LinearLayout(host);
        holder.setOrientation(LinearLayout.VERTICAL);
        final EditText search = new EditText(host);
        search.setHint("Search learner, parent, class, or message\u2026");
        search.setContentDescription("Search parent messages");
        search.setSingleLine(true);
        PortalUi.styleInput(search);
        body.addView(search);
        int newCount = 0;
        for (com.mukuyujuniorschool.portal.structured
                .QrParentFeedbackEntity row : data.rows) {
            if ("new".equals(row.status)) newCount++;
        }
        LinearLayout pills = chipRow();
        String[][] options = {{"all",
                "All statuses (" + data.rows.size() + ")"},
                {"new", "New (" + newCount + ")"}, {"read", "Read"},
                {"replied", "Replied"}, {"closed", "Closed"}};
        final Button[] pillButtons = new Button[options.length];
        for (int i = 0; i < options.length; i++) {
            final String value = options[i][0];
            final int index = i;
            pillButtons[i] = filterChip(options[i][1],
                    value.equals(filter[0]), () -> {
                        filter[0] = value;
                        for (int j = 0; j < pillButtons.length; j++) {
                            setChipSelected(pillButtons[j],
                                    options[j][1], j == index);
                        }
                        renderFeedbackList(holder, status, data,
                                filter[0], query[0]);
                    });
            pills.addView(pillButtons[i]);
        }
        body.addView(scrollRow(pills));
        liveSearch(search, () -> {
            query[0] = search.getText().toString();
            renderFeedbackList(holder, status, data, filter[0],
                    query[0]);
        });
        TextView note = PortalUi.muted(host,
                "Replies saved offline are recorded on sync; they do "
                        + "not email the parent (the online reply does).");
        note.setTextSize(12);
        PortalUi.topMargin(note, 8);
        body.addView(note);
        body.addView(holder);
        renderFeedbackList(holder, status, data, filter[0], query[0]);
    }

    private void renderFeedbackList(final LinearLayout holder,
                                    final TextView status,
                                    final FeedbackData data,
                                    String filter, String query) {
        holder.removeAllViews();
        String needle = query == null ? ""
                : query.trim().toLowerCase(java.util.Locale.UK);
        int shown = 0;
        for (final com.mukuyujuniorschool.portal.structured
                .QrParentFeedbackEntity row : data.rows) {
            if (!"all".equals(filter) && !filter.equals(row.status)) {
                continue;
            }
            if (!needle.isEmpty()) {
                String haystack = joinMeta(
                        data.learners.get(row.learnerId), row.parentName,
                        data.classes.get(row.learnerId), row.message)
                        .toLowerCase(java.util.Locale.UK);
                if (!haystack.contains(needle)) continue;
            }
            shown++;
            LinearLayout card = PortalUi.card(host,
                    PortalUi.RADIUS_XL, false);
            LinearLayout titleRow = PortalUi.row(host);
            TextView title = PortalUi.bodySemibold(host, joinMeta(
                    data.learners.get(row.learnerId) == null
                            ? "Learner"
                            : data.learners.get(row.learnerId),
                    data.classes.get(row.learnerId)));
            title.setTextColor(BrandTokens.NAVY);
            titleRow.addView(title, PortalUi.weighted());
            // Status pill colour carries the state (never the
            // stretched oval seen online): New stands out, Replied
            // is settled, Closed is muted.
            int pillFill = "new".equals(row.status) ? 0xFFFEF3C7
                    : "replied".equals(row.status) ? 0xFFD1FAE5
                    : "closed".equals(row.status) ? 0xFFE7E5E4
                    : 0xFFCFFAFE;
            int pillText = "new".equals(row.status) ? 0xFF92400E
                    : "replied".equals(row.status) ? 0xFF065F46
                    : "closed".equals(row.status) ? 0xFF57534E
                    : 0xFF164E63;
            TextView pill = PortalUi.chip(host,
                    capitalise(row.status == null ? "" : row.status),
                    pillFill, pillText);
            LinearLayout.LayoutParams pillParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            pillParams.leftMargin = host.dp(8);
            titleRow.addView(pill, pillParams);
            card.addView(titleRow);
            TextView from = PortalUi.muted(host, "From "
                    + (row.parentName == null ? "Parent" : row.parentName)
                    + (fmtDateHuman(row.createdAt).isEmpty() ? ""
                            : " \u00b7 " + fmtDateHuman(row.createdAt)));
            from.setTextSize(12);
            PortalUi.topMargin(from, 4);
            card.addView(from);
            if (row.recipientScope != null
                    && !row.recipientScope.trim().isEmpty()) {
                TextView routing = PortalUi.muted(host,
                        "School routing: " + row.recipientScope.trim()
                                .replace('_', ' '));
                routing.setTextSize(12);
                routing.setTextColor(0xFF164E63);
                PortalUi.topMargin(routing, 4);
                card.addView(routing);
            }
            if (row.message != null && !row.message.trim().isEmpty()) {
                TextView message = PortalUi.body(host,
                        row.message.trim());
                PortalUi.topMargin(message, 12);
                card.addView(message);
            }
            if (row.staffReply != null
                    && !row.staffReply.trim().isEmpty()) {
                TextView previous = PortalUi.body(host,
                        "Previous reply: " + row.staffReply.trim());
                previous.setBackground(PortalUi.rounded(0xFFECFDF5, 0,
                        12, host));
                previous.setPadding(host.dp(12), host.dp(8), host.dp(12),
                        host.dp(8));
                PortalUi.topMargin(previous, 12);
                card.addView(previous);
            }
            if ("pending".equals(row.syncState)) {
                TextView pending = PortalUi.muted(host,
                        "Waiting to sync");
                pending.setTextSize(12);
                PortalUi.topMargin(pending, 8);
                card.addView(pending);
            }
            Button reply = smallAction("Reply",
                    "Reply to parent message", true,
                    () -> replyFeedbackDialog(status, row));
            Button closeOrReopen = smallAction(
                    "closed".equals(row.status) ? "Reopen" : "Close",
                    "closed".equals(row.status)
                            ? "Reopen this message"
                            : "Close this message",
                    false,
                    () -> writeV2(status, repository ->
                                    repository.replyFeedback(row.id,
                                            "closed".equals(row.status)
                                                    ? "read" : "closed",
                                            row.staffReply),
                            "closed".equals(row.status)
                                    ? "Reopened. It will sync when "
                                            + "online."
                                    : "Closed. It will sync when "
                                            + "online.",
                            () -> host.selectRoute("parent-feedback",
                                    false)));
            if ("new".equals(row.status)) {
                Button markRead = smallAction("Mark read",
                        "Mark this message read", false,
                        () -> writeV2(status, repository ->
                                        repository.replyFeedback(row.id,
                                                "read", row.staffReply),
                                "Marked read. It will sync when "
                                        + "online.",
                                () -> host.selectRoute(
                                        "parent-feedback", false)));
                card.addView(actionRow(reply, markRead, closeOrReopen));
            } else {
                card.addView(actionRow(reply, closeOrReopen));
            }
            holder.addView(card);
        }
        if (shown == 0) {
            LinearLayout empty = PortalUi.card(host,
                    PortalUi.RADIUS_XL, false);
            empty.addView(PortalUi.muted(host, data.rows.isEmpty()
                    ? "No parent feedback is on this device yet."
                    : "No messages match this search or status."));
            holder.addView(empty);
        }
    }

    private void replyFeedbackDialog(final TextView status,
                                     final com.mukuyujuniorschool.portal
                                             .structured
                                             .QrParentFeedbackEntity row) {
        final EditText reply = dialogField("Write a short reply");
        PortalUi.showPortalDialog(PortalUi.portalDialog(
                host, "Reply",
                "Saved offline and recorded on sync. This "
                        + "does not email the parent.",
                dialogColumn(reply))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reply", (dialog, which) -> {
                    if (textOf(reply).isEmpty()) {
                        host.showMessage("Enter a reply.");
                        return;
                    }
                    writeV2(status, repository -> repository.replyFeedback(
                                    row.id, "replied", textOf(reply)),
                            "Reply saved. It will sync when online.",
                            () -> host.selectRoute("parent-feedback",
                                    false));
                }));
    }

    // ------------------------------------------------------------------
    // Documents (live inventory; no documents view in rebuild-c copy)
    // ------------------------------------------------------------------

    View documents() {
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        LinearLayout column = host.pageColumn();
        column.addView(host.eyebrow("SCHOOL DOCUMENTS"));
        column.addView(host.heading("Documents"));
        column.addView(host.bodyText("School documents from records on "
                + "this device. Downloaded documents open offline; "
                + "uploads queue and send when online."));
        LinearLayout refreshRow = PortalUi.row(host);
        PortalUi.topMargin(refreshRow, 10);
        refreshRow.addView(refreshButton(ShellRoutes.DOCUMENTS));
        column.addView(refreshRow);
        column.addView(body);
        column.addView(status);
        loadDocuments(status, body);
        return host.scroll(column);
    }

    private void loadDocuments(final TextView status,
                               final LinearLayout body) {
        loadV2(status, repository -> repository.documents(), allDocs -> {
            body.removeAllViews();
            java.util.Set<String> kinds =
                    new java.util.LinkedHashSet<String>();
            for (com.mukuyujuniorschool.portal.structured.DocumentEntity
                    doc : allDocs) {
                if (doc.kind != null && !doc.kind.trim().isEmpty()) {
                    kinds.add(doc.kind.trim());
                }
            }
            if (host.isStaff()) {
                // Portal add form: title, category, file. Title is
                // carried by the queued upload; category/file-type
                // are not in the sync upload contract, so they are
                // labelled honestly instead of faked.
                LinearLayout upload = portalCard("Upload a document",
                        "PDF, Word, Excel, PowerPoint, image, text or "
                                + "CSV, up to 10 MB. Uploads queue "
                                + "offline and send when online.");
                final EditText docTitle = labelledField(upload,
                        "Title (optional)",
                        "Defaults to the file name");
                TextView categoryNote = PortalUi.muted(host,
                        "Category and file-type are set from the file "
                                + "on this device and can be edited in "
                                + "the school portal (online only).");
                categoryNote.setTextSize(12);
                PortalUi.topMargin(categoryNote, 12);
                upload.addView(categoryNote);
                upload.addView(host.primaryButton("Upload document",
                        () -> host.pickDocument(uri ->
                                queueDocumentUpload(status, uri,
                                        textOf(docTitle)))));
                body.addView(upload);
            }
            final String[] query = new String[]{""};
            final String[] kindFilter = new String[]{"all"};
            LinearLayout card = PortalUi.shadowCard(host);
            LinearLayout headRow = PortalUi.row(host);
            headRow.addView(PortalUi.cardTitle(host, "Documents"),
                    PortalUi.weighted());
            final TextView countPill = PortalUi.chip(host, "");
            headRow.addView(countPill);
            card.addView(headRow);
            final EditText search = new EditText(host);
            search.setHint("Search documents");
            search.setSingleLine(true);
            search.setContentDescription(
                    "Search documents by title or file name");
            PortalUi.styleInput(search);
            card.addView(search);
            final LinearLayout listHolder = new LinearLayout(host);
            listHolder.setOrientation(LinearLayout.VERTICAL);
            LinearLayout pills = chipRow();
            final java.util.List<Button> pillButtons =
                    new ArrayList<Button>();
            final java.util.List<String> pillValues =
                    new ArrayList<String>();
            pillValues.add("all");
            pillValues.addAll(kinds);
            for (final String value : pillValues) {
                Button pill = filterChip(
                        "all".equals(value) ? "All" : value,
                        value.equals(kindFilter[0]), () -> {
                            kindFilter[0] = value;
                            for (int i = 0; i < pillButtons.size(); i++) {
                                setChipSelected(pillButtons.get(i),
                                        "all".equals(pillValues.get(i))
                                                ? "All"
                                                : pillValues.get(i),
                                        pillValues.get(i).equals(value));
                            }
                            renderDocumentList(listHolder, status,
                                    allDocs, query[0], kindFilter[0],
                                    countPill);
                        });
                pillButtons.add(pill);
                pills.addView(pill);
            }
            card.addView(scrollRow(pills));
            card.addView(listHolder);
            body.addView(card);
            // Live, in place: typing or tapping a pill never
            // reloads the screen or jumps the scroll position.
            liveSearch(search, () -> {
                query[0] = search.getText().toString();
                renderDocumentList(listHolder, status, allDocs,
                        query[0], kindFilter[0], countPill);
            });
            renderDocumentList(listHolder, status, allDocs, query[0],
                    kindFilter[0], countPill);
            loadUploadQueue(status, body);
        });
    }

    private void renderDocumentList(
            final LinearLayout holder, final TextView status,
            java.util.List<com.mukuyujuniorschool.portal.structured
                    .DocumentEntity> allDocs,
            String query, String kindFilter, TextView countPill) {
        holder.removeAllViews();
        String needle = query == null ? ""
                : query.trim().toLowerCase(java.util.Locale.UK);
        int shown = 0;
        for (final com.mukuyujuniorschool.portal.structured
                .DocumentEntity doc : allDocs) {
            if (!"all".equals(kindFilter)
                    && !kindFilter.equals(doc.kind)) continue;
            String haystack = ((doc.title == null ? "" : doc.title)
                    + " " + (doc.filename == null ? "" : doc.filename)
                    + " " + (doc.kind == null ? "" : doc.kind))
                    .toLowerCase(java.util.Locale.UK);
            if (!needle.isEmpty() && !haystack.contains(needle)) {
                continue;
            }
            shown++;
            boolean cached = doc.localPath != null
                    && new java.io.File(doc.localPath).isFile();
            holder.addView(listRow(
                    doc.title == null || doc.title.isEmpty()
                            ? doc.filename : doc.title,
                    joinMeta(doc.kind, doc.filename,
                            com.mukuyujuniorschool.portal.documents
                                    .DocumentPolicy
                                    .formatSize(doc.sizeBytes),
                            fmtDateHuman(doc.createdAt)),
                    cached ? "Downloaded" : "Not downloaded"));
            Button open = smallAction(
                    cached ? "Open" : "Download and open",
                    (cached ? "Open " : "Download and open ")
                            + (doc.title == null ? doc.filename
                                    : doc.title),
                    true, () -> openDocument(status, doc));
            if (host.isStaff()) {
                Button delete = smallAction("Delete",
                        "Delete document " + doc.title, false,
                        () -> confirmDialog("Delete document?",
                                "The document is removed for everyone "
                                        + "when this syncs.",
                                () -> writeV2(status,
                                        repository -> repository
                                                .deleteDocument(doc.id),
                                        "Document deleted. It will sync "
                                                + "when online.",
                                        () -> host.selectRoute(
                                                ShellRoutes.DOCUMENTS,
                                                false))));
                holder.addView(actionRow(open, delete));
            } else {
                holder.addView(actionRow(open));
            }
        }
        countPill.setText(shown + " of " + allDocs.size()
                + (allDocs.size() == 1 ? " document" : " documents"));
        if (shown == 0) {
            TextView empty = PortalUi.muted(host, allDocs.isEmpty()
                    ? "No documents yet. Documents synced to this "
                            + "device appear here and downloaded "
                            + "documents open offline."
                    : "No documents on this device match that "
                            + "search or filter.");
            PortalUi.topMargin(empty, 12);
            holder.addView(empty);
        }
    }

    private void loadUploadQueue(final TextView status, final LinearLayout body) {
        // Queue rows read through the gateway database.
        if (host.gateway == null) return;
        host.gateway.loadDatabase(
                new ShellDataGateway.Callback<MukuyuNativeDatabase>() {
                    @Override public void onResult(
                            final MukuyuNativeDatabase database) {
                        if (database == null) return;
                        final Object[] holder = new Object[1];
                        host.gateway.runBackground(new Runnable() {
                            @Override public void run() {
                                holder[0] = database.v2Dao().documentUploads(
                                        host.accountId, 50);
                            }
                        }, new ShellDataGateway.Callback<Boolean>() {
                            @Override public void onResult(Boolean done) {
                                @SuppressWarnings("unchecked")
                                java.util.List<com.mukuyujuniorschool.portal
                                        .structured.DocumentUploadEntity> queue =
                                        (java.util.List<com.mukuyujuniorschool
                                                .portal.structured
                                                .DocumentUploadEntity>) holder[0];
                                if (queue == null || queue.isEmpty()) return;
                                LinearLayout card = sectionCard("UPLOAD QUEUE",
                                        queue.size() + " waiting to upload",
                                        "Uploads send automatically when "
                                                + "a connection returns.");
                                for (com.mukuyujuniorschool.portal.structured
                                        .DocumentUploadEntity row : queue) {
                                    card.addView(listRow(row.title,
                                            joinMeta(row.filename, row.state,
                                                    row.lastError),
                                            com.mukuyujuniorschool.portal
                                                    .documents.DocumentPolicy
                                                    .formatSize(row.sizeBytes)));
                                }
                                body.addView(card);
                            }
                            @Override public void onError(String message) { }
                        });
                    }
                    @Override public void onError(String message) { }
                });
    }

    private void openDocument(final TextView status,
                              final com.mukuyujuniorschool.portal.structured
                                      .DocumentEntity doc) {
        if (host.gateway == null) return;
        status.setText("Preparing document…");
        host.gateway.loadDatabase(
                new ShellDataGateway.Callback<MukuyuNativeDatabase>() {
                    @Override public void onResult(
                            final MukuyuNativeDatabase database) {
                        if (database == null) return;
                        final Object[] holder = new Object[1];
                        host.gateway.runBackground(new Runnable() {
                            @Override public void run() {
                                try {
                                    com.mukuyujuniorschool.portal.documents
                                            .DocumentStore store =
                                            new com.mukuyujuniorschool.portal
                                                    .documents.DocumentStore(
                                                            host, database,
                                                            host.accountId);
                                    com.mukuyujuniorschool.portal.sync
                                            .NativeSyncClient client = null;
                                    String token = null;
                                    if (host.online) {
                                        token = deviceToken(database);
                                        if (token != null) {
                                            client = syncClient();
                                        }
                                    }
                                    java.io.File file = store.ensureCached(
                                            doc, client, token);
                                    holder[0] = store.openIntent(file,
                                            doc.filename, doc.mimeType);
                                } catch (Exception failure) {
                                    holder[0] = failure;
                                }
                            }
                        }, new ShellDataGateway.Callback<Boolean>() {
                            @Override public void onResult(Boolean done) {
                                status.setText("");
                                if (holder[0] instanceof Exception) {
                                    String message = ((Exception) holder[0])
                                            .getMessage();
                                    host.showMessage(message == null
                                            ? "Document could not be opened."
                                            : message);
                                    return;
                                }
                                try {
                                    host.startActivity(
                                            (android.content.Intent) holder[0]);
                                } catch (Exception failure) {
                                    host.showMessage("Install an app that "
                                            + "can open this file type.");
                                }
                            }
                            @Override public void onError(String message) {
                                status.setText(message);
                            }
                        });
                    }
                    @Override public void onError(String message) {
                        status.setText(message);
                    }
                });
    }

    private void queueDocumentUpload(final TextView status,
                                     final android.net.Uri uri,
                                     final String title) {
        if (host.gateway == null) return;
        host.gateway.loadDatabase(
                new ShellDataGateway.Callback<MukuyuNativeDatabase>() {
                    @Override public void onResult(
                            final MukuyuNativeDatabase database) {
                        if (database == null) return;
                        final Object[] holder = new Object[1];
                        host.gateway.runBackground(new Runnable() {
                            @Override public void run() {
                                try {
                                    String filename = queryDisplayName(uri);
                                    String mime = host.getContentResolver()
                                            .getType(uri);
                                    java.io.InputStream in = host
                                            .getContentResolver()
                                            .openInputStream(uri);
                                    if (in == null) {
                                        throw new java.io.IOException(
                                                "That file could not be read.");
                                    }
                                    try {
                                        new com.mukuyujuniorschool.portal
                                                .documents.DocumentStore(
                                                        host, database,
                                                        host.accountId)
                                                .queueUpload(title == null || title.isEmpty()
                                                        ? filename : title,
                                                        filename,
                                                        mime, "staff", null, in);
                                    } finally {
                                        in.close();
                                    }
                                    holder[0] = Boolean.TRUE;
                                } catch (Exception failure) {
                                    holder[0] = failure;
                                }
                            }
                        }, new ShellDataGateway.Callback<Boolean>() {
                            @Override public void onResult(Boolean done) {
                                if (holder[0] instanceof Exception) {
                                    String message = ((Exception) holder[0])
                                            .getMessage();
                                    host.showMessage(message == null
                                            ? "Upload could not be queued."
                                            : message);
                                    return;
                                }
                                host.showMessage("Document queued. It uploads "
                                        + "when a connection returns.");
                                com.mukuyujuniorschool.portal.sync
                                        .SyncScheduler.scheduleSyncSoon(host);
                                host.selectRoute(ShellRoutes.DOCUMENTS, false);
                            }
                            @Override public void onError(String message) {
                                status.setText(message);
                            }
                        });
                    }
                    @Override public void onError(String message) {
                        status.setText(message);
                    }
                });
    }

    private String queryDisplayName(android.net.Uri uri) {
        android.database.Cursor cursor = null;
        try {
            cursor = host.getContentResolver().query(uri, null, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(
                        android.provider.OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    String name = cursor.getString(index);
                    if (name != null && !name.isEmpty()) return name;
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        String segment = uri.getLastPathSegment();
        return segment == null ? "document" : segment;
    }

    private String deviceToken(MukuyuNativeDatabase database) {
        try {
            com.mukuyujuniorschool.portal.structured.DeviceEnrolmentEntity enrolment =
                    database.syncDao().deviceEnrolment(host.accountId);
            if (enrolment == null || enrolment.tokenCipher == null) return null;
            return new com.mukuyujuniorschool.portal.offlineauth.DeviceTokenWrap()
                    .unwrapToken(enrolment.tokenCipher);
        } catch (Exception failure) {
            return null;
        }
    }

    private com.mukuyujuniorschool.portal.sync.NativeSyncClient syncClient() {
        String baseUrl = com.mukuyujuniorschool.portal.sync.NativeSyncFlags
                .fromContext(host).baseUrl();
        return new com.mukuyujuniorschool.portal.sync.NativeSyncClient(
                new com.mukuyujuniorschool.portal.sync.HttpSyncTransport(
                        baseUrl,
                        com.mukuyujuniorschool.portal.BuildConfig.VERSION_CODE));
    }

    private void composeDialog(final TextView status, final String kind,
                               final String toRole, final String toUser,
                               final String scopeLabel) {
        boolean newsletter = "newsletter".equals(kind);
        final EditText title = dialogField(newsletter
                ? "Newsletter title" : "Notification title");
        final EditText bodyField = dialogField(newsletter
                ? "Write the school or class update"
                : "Write the message");
        PortalUi.showPortalDialog(PortalUi.portalDialog(
                host, newsletter ? "Write a newsletter"
                        : "Send a notification",
                "Audience: " + scopeLabel + ". Saved "
                        + "offline and sent when a connection returns; "
                        + "no email copy is sent.",
                dialogColumn(title, bodyField))
                .setNegativeButton("Cancel", null)
                .setPositiveButton(newsletter ? "Publish newsletter"
                        : "Send notification", (dialog, which) -> {
                    if (textOf(title).isEmpty()
                            || textOf(bodyField).isEmpty()) {
                        host.showMessage("Enter a title and message.");
                        return;
                    }
                    writeV2(status, repository -> repository
                                    .composeNotification(textOf(title),
                                            textOf(bodyField), kind,
                                            toRole, toUser, scopeLabel),
                            "Message saved. It will sync when online.",
                            () -> host.selectRoute(newsletter
                                    ? "newsletters" : "notifications",
                                    false));
                }));
    }

    /** Short visible label; the row above names the record. */
    private Button rowAction(String label, String description,
                             Runnable action) {
        Button button = host.actionButton(label, action);
        button.setContentDescription(description);
        return button;
    }

    // ---- dialog helpers ---------------------------------------------------

    private EditText dialogField(String hint) {
        EditText field = new EditText(host);
        field.setHint(hint);
        field.setContentDescription(hint);
        PortalUi.styleInput(field);
        String lower = hint.toLowerCase(java.util.Locale.UK);
        if (lower.contains("message") || lower.contains("instruction")
                || lower.contains("response") || lower.contains("reply")
                || lower.contains("detail")) {
            field.setSingleLine(false);
            field.setMinLines(3);
            field.setGravity(Gravity.TOP | Gravity.START);
        } else {
            field.setSingleLine(true);
        }
        return field;
    }

    /**
     * Scrollable so fields never clip behind the keyboard/small
     * heights at 360dp. No padding here: PortalUi.portalDialog
     * content supplies the p-16, so fields align with the title.
     */
    private View dialogColumn(EditText... fields) {
        LinearLayout column = new LinearLayout(host);
        column.setOrientation(LinearLayout.VERTICAL);
        for (EditText field : fields) column.addView(field);
        return scrollWrap(column);
    }

    /**
     * Dialog scroll area capped at 55% of screen height (max
     * 520dp, same cap as Quick display) so long content scrolls
     * inside the portal dialog instead of pushing its buttons
     * off-screen; short content still wraps.
     */
    private android.widget.ScrollView scrollWrap(View child) {
        android.widget.ScrollView scroll =
                new android.widget.ScrollView(host) {
            @Override protected void onMeasure(int widthSpec,
                    int heightSpec) {
                int cap = Math.min(host.dp(520),
                        getResources().getDisplayMetrics()
                                .heightPixels * 55 / 100);
                if (View.MeasureSpec.getMode(heightSpec)
                        != View.MeasureSpec.UNSPECIFIED) {
                    cap = Math.min(cap,
                            View.MeasureSpec.getSize(heightSpec));
                }
                super.onMeasure(widthSpec,
                        View.MeasureSpec.makeMeasureSpec(cap,
                                View.MeasureSpec.AT_MOST));
            }
        };
        scroll.addView(child);
        return scroll;
    }

    private static String textOf(EditText field) {
        return field.getText() == null ? "" : field.getText().toString().trim();
    }

    private void confirmDialog(String title, String message,
                               final Runnable action) {
        PortalUi.showPortalDialog(PortalUi.portalDialog(
                host, title, message, null)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Yes", (dialog, which) -> action.run()));
    }

    // ------------------------------------------------------------------
    // Shared pieces
    // ------------------------------------------------------------------

    private ShellSelectionView picker(final String route,
            final Runnable reload, ShellSelectionView.Field... fields) {
        return new ShellSelectionView(host, host.gateway, host.selection,
                new ShellSelectionView.Listener() {
                    @Override public void onSelectionChanged(
                            ShellSelection changed) {
                        host.persistSelection();
                        if (route.equals(host.selectedRouteKey())) {
                            reload.run();
                        }
                    }
                }, fields);
    }

    private boolean periodChosen(TextView status) {
        ShellSelection selection = host.selection;
        if (selection.yearId == null || selection.termId == null
                || selection.examId == null) {
            status.setText("Choose year, term and exam.");
            return false;
        }
        return true;
    }

    private static String periodLabel(ShellSelection selection) {
        StringBuilder label = new StringBuilder();
        append(label, selection.termLabel);
        append(label, selection.yearLabel);
        append(label, selection.examLabel);
        return label.length() == 0 ? "Selected period" : label.toString();
    }

    /** Portal dense table (sticky header, horizontal scroll). */
    DenseTableView table(String[] headers, List<String[]> rows) {
        DenseTableView table = new DenseTableView(host);
        table.setCompact(host.flags.compactDensity());
        table.setZoom(host.flags.tableZoom());
        table.setData(headers, rows);
        PortalUi.topMargin(table, 12);
        return table;
    }

    private LinearLayout sectionCard(String eyebrow, String title,
                                     String subtitle) {
        LinearLayout card = PortalUi.card(host);
        card.addView(PortalUi.eyebrow(host, eyebrow));
        TextView titleView = PortalUi.serifHeading(host, title, 24);
        PortalUi.topMargin(titleView, 6);
        card.addView(titleView);
        if (subtitle != null && !subtitle.trim().isEmpty()) {
            TextView sub = PortalUi.muted(host, subtitle);
            PortalUi.topMargin(sub, 6);
            card.addView(sub);
        }
        return card;
    }

    private LinearLayout unavailableCard(String eyebrow, String title,
                                         String subtitle, String route) {
        LinearLayout card = sectionCard(eyebrow, title, subtitle);
        if (host.online) {
            card.addView(host.actionButton("Open in school portal",
                    () -> host.openPortal(route)));
        } else {
            card.addView(host.bodyText("Connect to the internet to open "
                    + "this in the school portal."));
        }
        return card;
    }

    /** Portal Services section: rounded-2xl p-20 shadow-card, gap 24. */
    private LinearLayout serviceSection(String eyebrow, String title,
            String subtitle, String buttonLabel, Runnable action) {
        LinearLayout card = PortalUi.shadowCard(host);
        card.setPadding(host.dp(20), host.dp(20), host.dp(20),
                host.dp(20));
        PortalUi.topMargin(card, 24);
        card.addView(PortalUi.eyebrow(host, eyebrow));
        TextView titleView = PortalUi.serifHeading(host, title, 24);
        PortalUi.topMargin(titleView, 6);
        card.addView(titleView);
        if (subtitle != null && !subtitle.trim().isEmpty()) {
            TextView sub = PortalUi.muted(host, subtitle);
            PortalUi.topMargin(sub, 6);
            card.addView(sub);
        }
        if (buttonLabel != null && action != null) {
            card.addView(host.primaryButton(buttonLabel, action));
        }
        return card;
    }

    private LinearLayout unavailableSection(String eyebrow, String title,
                                            String subtitle) {
        LinearLayout card = serviceSection(eyebrow, title, subtitle
                + (host.online
                        ? " Open it in the school portal."
                        : " It needs an internet connection for now."),
                null, null);
        LinearLayout pillRow = PortalUi.row(host);
        PortalUi.topMargin(pillRow, 10);
        pillRow.addView(PortalUi.chip(host, "Online only"));
        card.addView(pillRow);
        if (host.online) {
            card.addView(host.actionButton(
                    "Open School Services in school portal",
                    () -> host.openPortal("services")));
        }
        return card;
    }

    /** Title + detail row with an optional right-hand value. */
    private View listRow(String title, String detail, String value) {
        LinearLayout row = PortalUi.row(host);
        row.setPadding(0, host.dp(10), 0, host.dp(2));
        LinearLayout texts = new LinearLayout(host);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = PortalUi.body(host,
                title == null ? "" : title);
        titleView.setTypeface(PortalUi.sans(host, 600));
        titleView.setTextColor(BrandTokens.NAVY);
        texts.addView(titleView);
        if (detail != null && !detail.trim().isEmpty()) {
            TextView detailView = PortalUi.muted(host, detail.trim());
            detailView.setTextSize(13);
            texts.addView(detailView);
        }
        row.addView(texts, PortalUi.weighted());
        if (value != null) {
            TextView valueView = PortalUi.body(host, value);
            valueView.setTypeface(PortalUi.sans(host, 700));
            valueView.setGravity(Gravity.END);
            // Cap the value so a long status/date wraps instead of
            // squeezing the title to nothing at 360dp.
            valueView.setMaxWidth(host.dp(132));
            LinearLayout.LayoutParams valueParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            valueParams.leftMargin = host.dp(8);
            row.addView(valueView, valueParams);
        }
        return row;
    }

    /** Label, mean and a portal-style progress bar for a group mean. */
    private View barRow(ParityAnalytics.GroupMean mean) {
        LinearLayout block = new LinearLayout(host);
        block.setOrientation(LinearLayout.VERTICAL);
        PortalUi.topMargin(block, 10);
        LinearLayout row = PortalUi.row(host);
        TextView label = PortalUi.body(host,
                mean.label == null ? "" : mean.label);
        label.setTypeface(PortalUi.sans(host, 600));
        label.setTextColor(BrandTokens.NAVY);
        row.addView(label, PortalUi.weighted());
        TextView value = PortalUi.body(host,
                ParityAnalytics.formatMean(mean.mean)
                        + (mean.recorded == 0 ? " \u00b7 no marks"
                                : " \u00b7 " + mean.recorded + " marks"));
        value.setTextColor(BrandTokens.MUTED);
        value.setTextSize(13);
        value.setGravity(Gravity.END);
        value.setMaxWidth(host.dp(132));
        LinearLayout.LayoutParams valueParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        valueParams.leftMargin = host.dp(8);
        row.addView(value, valueParams);
        block.addView(row);
        block.addView(progressBar(mean.mean));
        return block;
    }

    private View progressBar(Double mean) {
        if (mean == null) return progressBar(0, 0);
        return progressBar((int) Math.round(mean), 100);
    }

    private View progressBar(int done, int total) {
        LinearLayout track = new LinearLayout(host);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(PortalUi.rounded(BrandTokens.LINE, 0, 999, host));
        PortalUi.topMargin(track, 6);
        int percent = total <= 0 ? 0
                : Math.max(0, Math.min(100,
                        (int) Math.round(100.0 * done / total)));
        View fill = new View(host);
        fill.setBackground(PortalUi.rounded(BrandTokens.INFO, 0, 999, host));
        track.addView(fill, new LinearLayout.LayoutParams(0, host.dp(8),
                Math.max(percent, 0)));
        View rest = new View(host);
        track.addView(rest, new LinearLayout.LayoutParams(0, host.dp(8),
                Math.max(100 - percent, 0)));
        track.setContentDescription(percent + " percent");
        return track;
    }

    private TextView tile(LinearLayout row, String label, String value) {
        LinearLayout tile = new LinearLayout(host);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, 14, host));
        tile.setPadding(host.dp(14), host.dp(12), host.dp(14), host.dp(12));
        TextView labelView = PortalUi.muted(host, label);
        labelView.setTextSize(12);
        tile.addView(labelView);
        TextView valueView = PortalUi.serifHeading(host, value,
                value != null && value.length() > 7 ? 18 : 24);
        PortalUi.topMargin(valueView, 6);
        tile.addView(valueView);
        LinearLayout.LayoutParams params = PortalUi.weighted();
        if (row.getChildCount() > 0) params.leftMargin = host.dp(8);
        row.addView(tile, params);
        return valueView;
    }

    private static String percentSuffix(int recorded, int expected) {
        Integer percent = ParityAnalytics.completionPercent(recorded, expected);
        return percent == null ? "" : " (" + percent + "%)";
    }

    private static String levelSuffix(String level) {
        return level == null || level.isEmpty() ? "" : " \u00b7 " + level;
    }

    private static String joinMeta(String... parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) append(out, part);
        return out.toString();
    }

    private static void append(StringBuilder out, String part) {
        if (part == null || part.trim().isEmpty()) return;
        if (out.length() > 0) out.append(" \u00b7 ");
        out.append(part.trim());
    }

    // ------------------------------------------------------------------
    // Parity6-d shared pieces (timetable/textbooks/services/documents/
    // feedback/notifications/newsletters/staff/mail/settings only)
    // ------------------------------------------------------------------

    /** Load from Room off the main thread (direct DAO reads). */
    private <T> void loadDb(final TextView status, final DbWork<T> work,
                            final Render<T> render) {
        if (host.gateway == null) {
            status.setText("Offline mode is not set up on this device "
                    + "yet, so there are no native records to show.");
            return;
        }
        final int token = host.loadToken;
        status.setText("Loading records from this device\u2026");
        host.gateway.loadDatabase(
                new ShellDataGateway.Callback<MukuyuNativeDatabase>() {
                    @Override public void onResult(
                            final MukuyuNativeDatabase database) {
                        if (database == null) {
                            status.setText("Offline records are not "
                                    + "available on this device yet.");
                            return;
                        }
                        final Object[] holder = new Object[1];
                        host.gateway.runBackground(new Runnable() {
                            @Override public void run() {
                                try {
                                    holder[0] = work.run(database);
                                } catch (Exception failure) {
                                    holder[0] = failure;
                                }
                            }
                        }, new ShellDataGateway.Callback<Boolean>() {
                            @Override public void onResult(Boolean done) {
                                if (token != host.loadToken) return;
                                if (holder[0] instanceof Exception) {
                                    String message = ((Exception) holder[0])
                                            .getMessage();
                                    status.setText(message == null
                                            || message.trim().isEmpty()
                                            ? "Records could not be "
                                                    + "loaded. Nothing "
                                                    + "was changed."
                                            : message);
                                    return;
                                }
                                status.setText("");
                                @SuppressWarnings("unchecked")
                                T data = (T) holder[0];
                                render.show(data);
                            }
                            @Override public void onError(String message) {
                                if (token == host.loadToken) {
                                    status.setText(message);
                                }
                            }
                        });
                    }
                    @Override public void onError(String message) {
                        if (token == host.loadToken) status.setText(message);
                    }
                });
    }

    /** Portal card: serif-20 title, muted sub, no invented eyebrow. */
    private LinearLayout portalCard(String title, String subtitle) {
        LinearLayout card = PortalUi.card(host);
        card.addView(PortalUi.cardTitle(host, title));
        if (subtitle != null && !subtitle.trim().isEmpty()) {
            TextView sub = PortalUi.muted(host, subtitle);
            PortalUi.topMargin(sub, 6);
            card.addView(sub);
        }
        return card;
    }

    /** Exact portal heading shown as honest online-only (no fake form). */
    private LinearLayout onlineOnlyCard(String eyebrow, String title,
                                        String subtitle, String route) {
        LinearLayout card = PortalUi.card(host);
        if (eyebrow != null) {
            card.addView(PortalUi.eyebrow(host, eyebrow));
        }
        TextView titleView = PortalUi.cardTitle(host, title);
        if (eyebrow != null) PortalUi.topMargin(titleView, 6);
        card.addView(titleView);
        if (subtitle != null && !subtitle.trim().isEmpty()) {
            TextView sub = PortalUi.muted(host, subtitle);
            PortalUi.topMargin(sub, 6);
            card.addView(sub);
        }
        LinearLayout pillRow = PortalUi.row(host);
        PortalUi.topMargin(pillRow, 10);
        pillRow.addView(PortalUi.chip(host, "Online only"));
        card.addView(pillRow);
        if (host.online && route != null) {
            card.addView(host.actionButton("Open in school portal",
                    () -> host.openPortal(route)));
        }
        return card;
    }

    private TextView onlineOnlyNote(String text) {
        TextView note = PortalUi.muted(host, text);
        note.setTextSize(12);
        PortalUi.topMargin(note, 10);
        return note;
    }

    /** Disabled-labelled portal field (visible exact form, not editable). */
    private EditText disabledField(String hint) {
        EditText field = new EditText(host);
        field.setHint(hint + " (online only)");
        field.setContentDescription(hint + ", online only");
        field.setEnabled(false);
        field.setSingleLine(true);
        PortalUi.styleInput(field);
        field.setAlpha(0.65f);
        return field;
    }

    /** Portal Field: label over inputClass field. */
    private EditText labelledField(LinearLayout parent, String label,
                                   String hint) {
        TextView labelView = PortalUi.body(host, label);
        labelView.setTypeface(PortalUi.sans(host, 500));
        PortalUi.topMargin(labelView, 12);
        parent.addView(labelView);
        EditText field = new EditText(host);
        field.setHint(hint);
        field.setContentDescription(label);
        field.setSingleLine(true);
        PortalUi.styleInput(field);
        LinearLayout.LayoutParams params =
                (LinearLayout.LayoutParams) field.getLayoutParams();
        if (params != null) params.topMargin = host.dp(6);
        parent.addView(field);
        return field;
    }

    /** KPI tile: label 12, serif value, hint 12 (portal SummaryTile). */
    private void kpiTile(LinearLayout row, String label, String value,
                         String hint) {
        LinearLayout tile = new LinearLayout(host);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, PortalUi.RADIUS_MD, host));
        tile.setPadding(host.dp(16), host.dp(16), host.dp(16),
                host.dp(16));
        TextView labelView = PortalUi.muted(host, label);
        labelView.setTextSize(12);
        labelView.setTypeface(PortalUi.sans(host, 600));
        tile.addView(labelView);
        TextView valueView = PortalUi.serifHeading(host, value,
                value != null && value.length() > 9 ? 20 : 30);
        PortalUi.topMargin(valueView, 8);
        tile.addView(valueView);
        if (hint != null && !hint.isEmpty()) {
            TextView hintView = PortalUi.muted(host, hint);
            hintView.setTextSize(12);
            PortalUi.topMargin(hintView, 4);
            tile.addView(hintView);
        }
        LinearLayout.LayoutParams params = PortalUi.weighted();
        if (row.getChildCount() > 0) params.leftMargin = host.dp(8);
        row.addView(tile, params);
    }

    private LinearLayout chipRow() {
        LinearLayout row = PortalUi.row(host);
        PortalUi.topMargin(row, 10);
        return row;
    }

    private android.widget.HorizontalScrollView scrollRow(
            LinearLayout row) {
        android.widget.HorizontalScrollView scroll =
                new android.widget.HorizontalScrollView(host);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        return scroll;
    }

    /** Portal filter pill: selected navy/paper, else card/navy. */
    private Button filterChip(String label, boolean selected,
                              final Runnable action) {
        // Built on the portal small-button base. Never toggle
        // setSingleLine(true) after the base button: screenshots
        // at 360/390/412dp showed blank ovals with no label.
        // The platform 88dp minimum width also inflated pills.
        Button button = PortalUi.smallGhostButton(host, label);
        button.setTextSize(12);
        button.setSingleLine(false);
        button.setEllipsize(null);
        button.setGravity(Gravity.CENTER);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(host.dp(36));
        button.setPadding(host.dp(12), host.dp(4), host.dp(12),
                host.dp(4));
        setChipSelected(button, label, selected);
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.rightMargin = host.dp(8);
        button.setLayoutParams(params);
        return button;
    }

    private void setChipSelected(Button button, String label,
                                 boolean selected) {
        button.setTextColor(selected ? BrandTokens.PAPER
                : BrandTokens.NAVY);
        button.setBackground(PortalUi.rounded(selected
                        ? BrandTokens.NAVY : BrandTokens.CARD,
                selected ? 0 : BrandTokens.LINE, 999, host));
        button.setContentDescription(label
                + (selected ? ", selected" : ""));
    }

    private Button smallGhost(String label, final Runnable action) {
        Button button = PortalUi.smallGhostButton(host, label);
        LinearLayout.LayoutParams params =
                (LinearLayout.LayoutParams) button.getLayoutParams();
        if (params != null) {
            params.width = LinearLayout.LayoutParams.WRAP_CONTENT;
            params.topMargin = 0;
        }
        button.setOnClickListener(view -> action.run());
        return button;
    }

    /**
     * Small in-card action (portal row buttons are compact, not
     * full-width bars): weighted inside an {@link #actionRow} so
     * labels wrap instead of clipping at 360dp.
     */
    private Button smallAction(String label, String description,
                               boolean primary, final Runnable action) {
        Button button = primary
                ? PortalUi.smallPrimaryButton(host, label)
                : PortalUi.smallGhostButton(host, label);
        button.setContentDescription(description == null
                ? label : description);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    /** Row of small actions sharing the card width evenly. */
    private LinearLayout actionRow(Button... buttons) {
        LinearLayout row = PortalUi.row(host);
        PortalUi.topMargin(row, 12);
        for (int i = 0; i < buttons.length; i++) {
            LinearLayout.LayoutParams params = PortalUi.weighted();
            params.topMargin = 0;
            if (i > 0) params.leftMargin = host.dp(8);
            row.addView(buttons[i], params);
        }
        return row;
    }

    /** Portal Refresh: re-read this route from the Room replica. */
    private Button refreshButton(final String route) {
        Button button = smallGhost("Refresh",
                () -> host.selectRoute(route, false));
        button.setContentDescription("Refresh from records on "
                + "this device");
        return button;
    }

    /** Live search: filter as the user types, no separate button. */
    private void liveSearch(EditText field, final Runnable onChange) {
        field.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,
                    int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s,
                    int start, int before, int count) {
                onChange.run();
            }
            @Override public void afterTextChanged(
                    android.text.Editable s) { }
        });
    }

    /** Back link for School Services panel sub-routes. */
    private Button backToServices() {
        Button button = smallGhost("\u2039 School Services",
                () -> host.selectRoute("services", false));
        button.setContentDescription("Back to School Services");
        return button;
    }

    /** Portal dl row: 12 muted term over 14 medium value. */
    private View dlRow(String label, String value) {
        if (value == null || value.trim().isEmpty()) {
            return new View(host);
        }
        LinearLayout block = new LinearLayout(host);
        block.setOrientation(LinearLayout.VERTICAL);
        PortalUi.topMargin(block, 8);
        TextView term = PortalUi.muted(host, label);
        term.setTextSize(12);
        block.addView(term);
        TextView definition = PortalUi.body(host, value.trim());
        definition.setTypeface(PortalUi.sans(host, 500));
        PortalUi.topMargin(definition, 2);
        block.addView(definition);
        return block;
    }

    private static String fmtDate(String iso) {
        if (iso == null || iso.trim().isEmpty()) return "";
        String text = iso.trim().replace('T', ' ');
        if (text.length() > 16) text = text.substring(0, 16);
        return text;
    }

    /**
     * Human date for card meta lines ("21 Dec 2026 \u00b7 14:03")
     * instead of the raw ISO stamp; unparseable values fall back
     * to the trimmed ISO text, never blank when a value exists.
     */
    private static String fmtDateHuman(String iso) {
        String text = fmtDate(iso);
        if (text.length() < 10) return text;
        String[] months = {"Jan", "Feb", "Mar", "Apr", "May", "Jun",
                "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
        try {
            int year = Integer.parseInt(text.substring(0, 4));
            int month = Integer.parseInt(text.substring(5, 7));
            int day = Integer.parseInt(text.substring(8, 10));
            if (month < 1 || month > 12 || day < 1 || day > 31) {
                return text;
            }
            String out = day + " " + months[month - 1] + " " + year;
            if (text.length() >= 16
                    && !"00:00".equals(text.substring(11, 16))) {
                out += " \u00b7 " + text.substring(11, 16);
            }
            return out;
        } catch (NumberFormatException failure) {
            return text;
        }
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

    private static String capitalise(String text) {
        return text == null || text.isEmpty() ? ""
                : Character.toUpperCase(text.charAt(0))
                        + text.substring(1);
    }

    private static String csvRow(String... cells) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) out.append(',');
            String cell = cells[i] == null ? "" : cells[i];
            // Spreadsheet formula guard, like the portal CSV export.
            if (!cell.isEmpty() && "=+-@".indexOf(cell.charAt(0)) >= 0) {
                cell = "'" + cell;
            }
            out.append('"').append(cell.replace("\"", "\"\""))
                    .append('"');
        }
        out.append("\r\n");
        return out.toString();
    }

    private void shareText(String filename, String text, String mime) {
        android.content.Intent intent = new android.content.Intent(
                android.content.Intent.ACTION_SEND);
        intent.setType(mime);
        intent.putExtra(android.content.Intent.EXTRA_SUBJECT, filename);
        intent.putExtra(android.content.Intent.EXTRA_TEXT, text);
        try {
            host.startActivity(android.content.Intent.createChooser(
                    intent, filename));
        } catch (Exception failure) {
            host.showMessage("No app is available to save or share "
                    + "this file.");
        }
    }

}
