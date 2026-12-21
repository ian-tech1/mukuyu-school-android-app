package com.mukuyujuniorschool.portal.shell;

import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.mukuyujuniorschool.portal.marks.MarksCalculator;
import com.mukuyujuniorschool.portal.parity.ParityAnalytics;
import com.mukuyujuniorschool.portal.parity.ParityRepository;
import com.mukuyujuniorschool.portal.parity.V2Repository;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.NotificationEntity;
import java.util.ArrayList;
import java.util.List;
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
    // Timetable
    // ------------------------------------------------------------------

    View timetable() {
        LinearLayout column = host.pageColumn();
        column.addView(host.eyebrow("TIMETABLE"));
        column.addView(host.heading("Timetable"));
        column.addView(host.bodyText("Lessons for your classes, from records "
                + "on this device."));
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        column.addView(body);
        final TextView status = host.bodyText("");
        column.addView(status);
        loadV2(status, repository -> repository.timetable(), rows -> {
            LinearLayout card = sectionCard("LESSON TIMES",
                    rows.isEmpty() ? "No timetable on this device yet"
                            : rows.size() + " lessons",
                    "Published lesson days, periods, rooms and teachers "
                            + "from records on this device. Timetable "
                            + "editing stays in the school portal.");
            if (rows.isEmpty()) {
                card.addView(host.bodyText("No published timetable has "
                        + "synced to this device yet. Sync online, then "
                        + "it is available without internet."));
            }
            body.addView(card);
            // Portal timetable is a grid: one table per day,
            // Period | Time | Subject | Class | Teacher | Room.
            String currentDay = null;
            List<String[]> dayRows = new ArrayList<String[]>();
            for (int i = 0; i <= rows.size(); i++) {
                String day = i < rows.size() ? rows.get(i).day : null;
                if (currentDay != null && !currentDay.equals(day)) {
                    LinearLayout dayCard = sectionCard("TIMETABLE",
                            currentDay, dayRows.size() + " lessons");
                    dayCard.addView(table(new String[]{"Period", "Time",
                            "Subject", "Class", "Teacher", "Room"}, dayRows),
                            new LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    host.dp(Math.min(420,
                                            72 + dayRows.size() * 48))));
                    body.addView(dayCard);
                    dayRows = new ArrayList<String[]>();
                }
                if (i < rows.size()) {
                    V2Repository.Row row = rows.get(i);
                    currentDay = row.day;
                    dayRows.add(new String[]{row.period, row.time,
                            row.subject, row.classLabel, row.teacher,
                            row.room});
                }
            }
        });
        return host.scroll(column);
    }

    // ------------------------------------------------------------------
    // Analysis / Mark lists / Students progress / My results
    // ------------------------------------------------------------------

    View analysis() {
        LinearLayout column = host.pageColumn();
        column.addView(host.eyebrow("ANALYSIS"));
        column.addView(host.heading("Analysis"));
        column.addView(host.bodyText("Performance from marks on this "
                + "device. Missing marks are excluded, never counted "
                + "as zero."));
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        column.addView(picker("analysis", () -> loadAnalysis(status, body),
                ShellSelectionView.Field.YEAR, ShellSelectionView.Field.TERM,
                ShellSelectionView.Field.GRADE, ShellSelectionView.Field.EXAM));
        column.addView(status);
        column.addView(body);
        loadAnalysis(status, body);
        return host.scroll(column);
    }

    private void loadAnalysis(final TextView status, final LinearLayout body) {
        if (!periodChosen(status)) return;
        final ShellSelection selection = host.selection.copy();
        load(status, repository -> repository.analysis(selection.gradeId,
                        selection.yearId, selection.termId, selection.examId),
                data -> {
                    body.removeAllViews();
                    LinearLayout summary = sectionCard("SCHOOL OVERVIEW",
                            data.scopeLabel + " \u00b7 " + periodLabel(selection),
                            data.recordedMarks + " of " + data.expectedMarks
                                    + " expected scores are in"
                                    + percentSuffix(data.recordedMarks,
                                            data.expectedMarks) + ".");
                    LinearLayout tiles = PortalUi.row(host);
                    PortalUi.topMargin(tiles, 12);
                    tile(tiles, "Learners in selected scope",
                            Integer.toString(data.learnerCount));
                    tile(tiles, "Mean", ParityAnalytics.formatMean(data.mean));
                    summary.addView(tiles);
                    summary.addView(progressBar(data.recordedMarks,
                            data.expectedMarks));
                    if (data.recordedMarks == 0) {
                        summary.addView(host.bodyText("No marks are recorded "
                                + "for this period on this device yet."));
                    }
                    body.addView(summary);

                    LinearLayout subjects = sectionCard("PERFORMANCE",
                            data.scopeLabel + " subject means",
                            "Best first; subjects with no marks yet show "
                                    + "no mean.");
                    for (ParityAnalytics.GroupMean mean : data.subjectMeans) {
                        subjects.addView(barRow(mean));
                    }
                    body.addView(subjects);

                    LinearLayout grades = sectionCard("DATA QUALITY",
                            "Grade performance ranking",
                            "Every grade on this device for this period.");
                    if (data.gradeMeans.isEmpty()) {
                        grades.addView(host.bodyText("No grade marks yet."));
                    }
                    for (ParityAnalytics.GroupMean mean : data.gradeMeans) {
                        grades.addView(barRow(mean));
                    }
                    body.addView(grades);

                    LinearLayout top = sectionCard("PERFORMANCE",
                            "Top five learners",
                            "By average over recorded marks in "
                                    + data.scopeLabel + ".");
                    if (data.topLearners.isEmpty()) {
                        top.addView(host.bodyText("No learner has recorded "
                                + "marks for this period yet."));
                    }
                    for (MarksCalculator.LearnerResult result : data.topLearners) {
                        top.addView(listRow(
                                result.position + ". " + result.fullName,
                                result.recordedCount + " subjects recorded",
                                ParityAnalytics.formatMean(result.average)
                                        + levelSuffix(result.grade)));
                    }
                    body.addView(top);

                    LinearLayout distribution = sectionCard("DATA QUALITY",
                            "Performance distribution",
                            "Learner averages by level in " + data.scopeLabel
                                    + ". " + data.incompleteLearners
                                    + " learners have incomplete marks.");
                    for (Map.Entry<String, Integer> entry
                            : data.bandDistribution.entrySet()) {
                        distribution.addView(listRow(entry.getKey(),
                                "learners", Integer.toString(entry.getValue())));
                    }
                    body.addView(distribution);

                    LinearLayout gender = sectionCard("DATA QUALITY",
                            "Performance by gender",
                            "Mean of recorded marks in " + data.scopeLabel + ".");
                    for (ParityAnalytics.GroupMean mean : data.genderMeans) {
                        gender.addView(barRow(mean));
                    }
                    body.addView(gender);
                });
    }

    View markLists() {
        LinearLayout column = host.pageColumn();
        column.addView(host.eyebrow("MARK LISTS"));
        column.addView(host.heading("Mark lists"));
        column.addView(host.bodyText("Class merit from marks on this "
                + "device. Learners with no recorded marks are unranked, "
                + "never last with zero."));
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        column.addView(picker("marklists", () -> loadMarkList(status, body),
                ShellSelectionView.Field.YEAR, ShellSelectionView.Field.TERM,
                ShellSelectionView.Field.GRADE, ShellSelectionView.Field.STREAM,
                ShellSelectionView.Field.EXAM));
        column.addView(status);
        column.addView(body);
        loadMarkList(status, body);
        return host.scroll(column);
    }

    private void loadMarkList(final TextView status, final LinearLayout body) {
        ShellSelection selection = host.selection;
        if (selection.gradeId == null || selection.streamId == null) {
            status.setText("Choose class and stream to load the mark list.");
            return;
        }
        if (!periodChosen(status)) return;
        final ShellSelection chosen = selection.copy();
        load(status, repository -> repository.markList(chosen.gradeId,
                        chosen.streamId, chosen.yearId, chosen.termId,
                        chosen.examId),
                data -> {
                    body.removeAllViews();
                    LinearLayout summary = sectionCard("MARK LIST",
                            chosen.classLabel() + " \u00b7 "
                                    + periodLabel(chosen),
                            data.recordedMarks + " of " + data.expectedMarks
                                    + " expected scores are in"
                                    + percentSuffix(data.recordedMarks,
                                            data.expectedMarks) + ".");
                    LinearLayout tiles = PortalUi.row(host);
                    PortalUi.topMargin(tiles, 12);
                    tile(tiles, "Learners", Integer.toString(data.learnerCount));
                    tile(tiles, "Class mean",
                            ParityAnalytics.formatMean(data.classMean));
                    summary.addView(tiles);
                    body.addView(summary);

                    DenseTableView table = new DenseTableView(host);
                    table.setCompact(host.flags.compactDensity());
                    table.setZoom(host.flags.tableZoom());
                    List<String[]> rows = new ArrayList<String[]>();
                    for (MarksCalculator.LearnerResult result : data.merit) {
                        rows.add(new String[]{
                                result.position == 0 ? "\u2014"
                                        : Integer.toString(result.position),
                                result.fullName,
                                ParityAnalytics.formatScore(result.total),
                                ParityAnalytics.formatMean(result.average),
                                result.grade == null ? "\u2014" : result.grade,
                                Integer.toString(result.recordedCount)});
                    }
                    table.setData(new String[]{"Position", "Learner", "Total",
                            "Average", "Level", "Subjects"}, rows);
                    LinearLayout tableCard = sectionCard("MERIT LIST",
                            "Best to lowest",
                            "Totals and averages cover recorded marks only.");
                    tableCard.addView(table, new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            host.dp(Math.min(420,
                                    72 + rows.size() * 48))));
                    body.addView(tableCard);

                    LinearLayout subjects = sectionCard("SUBJECT MEANS",
                            chosen.classLabel() + " subject means",
                            "Best first; no mean means no marks yet.");
                    for (ParityAnalytics.GroupMean mean : data.subjectMeans) {
                        subjects.addView(barRow(mean));
                    }
                    body.addView(subjects);
                });
    }

    View studentsProgress() {
        LinearLayout column = host.pageColumn();
        column.addView(host.eyebrow("STUDENTS PROGRESS"));
        column.addView(host.heading("Students progress"));
        column.addView(host.bodyText("One learner across every term on "
                + "this device."));
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        column.addView(picker("students-progress",
                () -> loadProgress(status, body),
                ShellSelectionView.Field.GRADE, ShellSelectionView.Field.STREAM,
                ShellSelectionView.Field.LEARNER));
        column.addView(status);
        column.addView(body);
        loadProgress(status, body);
        return host.scroll(column);
    }

    private void loadProgress(final TextView status, final LinearLayout body) {
        if (host.selection.learnerId == null) {
            status.setText("Choose class, stream and learner.");
            return;
        }
        final String learnerId = host.selection.learnerId;
        load(status, repository -> repository.progress(learnerId), data -> {
            body.removeAllViews();
            if (data.learnerName == null) {
                body.addView(sectionCard("STUDENTS PROGRESS",
                        "Learner not on this device",
                        "This learner is not in the synced records yet. "
                                + "Sync online, then try again."));
                return;
            }
            LinearLayout summary = sectionCard("LEARNER FOCUS",
                    data.learnerName, data.classLabel);
            LinearLayout tiles = PortalUi.row(host);
            PortalUi.topMargin(tiles, 12);
            tile(tiles, "Overall mean",
                    ParityAnalytics.formatMean(data.overallMean));
            tile(tiles, "Attendance", ParityAnalytics.attendanceFraction(
                    data.attendancePresent, data.attendanceRecorded));
            summary.addView(tiles);
            summary.addView(host.bodyText(data.recordedMarks
                    + " recorded marks on this device. Attendance is a "
                    + "fraction of recorded days, present or late."));
            body.addView(summary);

            LinearLayout trend = sectionCard("PROGRESS",
                    "Mean by term and exam",
                    "Oldest first, from recorded marks only.");
            if (data.periodMeans.isEmpty()) {
                trend.addView(host.bodyText("No marks recorded yet."));
            }
            if (!data.periodMeans.isEmpty()) {
                List<String[]> tableRows = new ArrayList<String[]>();
                for (ParityAnalytics.GroupMean mean : data.periodMeans) {
                    tableRows.add(new String[]{mean.label,
                            ParityAnalytics.formatMean(mean.mean),
                            Integer.toString(mean.recorded)});
                }
                trend.addView(table(new String[]{"Term / exam", "Mean",
                        "Marks"}, tableRows),
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                host.dp(Math.min(420,
                                        72 + tableRows.size() * 48))));
            }
            body.addView(trend);

            LinearLayout subjects = sectionCard("SUBJECTS",
                    "Strongest and focus next",
                    "Subject means across every synced term, best first.");
            if (data.subjectMeans.isEmpty()) {
                subjects.addView(host.bodyText("No subject marks yet."));
            }
            if (!data.subjectMeans.isEmpty()) {
                List<String[]> tableRows = new ArrayList<String[]>();
                for (ParityAnalytics.GroupMean mean : data.subjectMeans) {
                    tableRows.add(new String[]{mean.label,
                            ParityAnalytics.formatMean(mean.mean),
                            Integer.toString(mean.recorded)});
                }
                subjects.addView(table(new String[]{"Subject", "Mean",
                        "Marks"}, tableRows),
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                host.dp(Math.min(420,
                                        72 + tableRows.size() * 48))));
            }
            body.addView(subjects);
        });
    }

    View results() {
        LinearLayout column = host.pageColumn();
        column.addView(host.eyebrow("MY RESULTS"));
        column.addView(host.heading("My results"));
        column.addView(host.bodyText("Recorded marks from this device. "
                + "Missing marks are not shown as zero."));
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        column.addView(body);
        final TextView status = host.bodyText("");
        column.addView(status);
        load(status, repository -> repository.results(), data -> {
            if (data.noLinkedLearner) {
                body.addView(unavailableCard("MY RESULTS",
                        "No learner linked on this device",
                        "This account has no learner linked in the synced "
                                + "records yet, so there are no results to "
                                + "show offline. Sync online or ask the "
                                + "school office to link the learner.",
                        "results"));
                return;
            }
            LinearLayout summary = sectionCard("MY RESULTS", data.learnerName,
                    data.classLabel);
            LinearLayout tiles = PortalUi.row(host);
            PortalUi.topMargin(tiles, 12);
            tile(tiles, "Mean", ParityAnalytics.formatMean(data.mean));
            tile(tiles, "Recorded marks", Integer.toString(data.rows.size()));
            summary.addView(tiles);
            body.addView(summary);
            LinearLayout marks = sectionCard("MARKS", "Subject marks",
                    "Every recorded mark on this device, by term.");
            if (data.rows.isEmpty()) {
                marks.addView(host.bodyText("No marks are recorded for "
                        + "this learner on this device yet."));
            }
            if (!data.rows.isEmpty()) {
                List<String[]> tableRows = new ArrayList<String[]>();
                for (ParityRepository.ResultRow row : data.rows) {
                    tableRows.add(new String[]{row.subjectName,
                            row.periodLabel,
                            ParityAnalytics.formatScore(row.score)
                                    + levelSuffix(row.level)});
                }
                marks.addView(table(new String[]{"Subject", "Period",
                        "Score"}, tableRows),
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                host.dp(Math.min(420,
                                        72 + tableRows.size() * 48))));
            }
            body.addView(marks);
            body.addView(host.actionButton("Documents",
                    () -> host.selectRoute("documents", true)));
        });
        return host.scroll(column);
    }

    // ------------------------------------------------------------------
    // Staff / Notifications / Newsletters
    // ------------------------------------------------------------------

    View staff() {
        LinearLayout column = host.pageColumn();
        column.addView(host.eyebrow("STAFF"));
        column.addView(host.heading("Staff and roles"));
        column.addView(host.bodyText("Staff directory from records on this "
                + "device. Adding or editing staff accounts stays in the "
                + "school portal."));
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
            LinearLayout card = sectionCard("STAFF DIRECTORY",
                    rows.size() + (rows.size() == 1 ? " person" : " people"),
                    "Synced staff directory for this account.");
            if (rows.isEmpty()) {
                card.addView(host.bodyText(query == null || query.trim().isEmpty()
                        ? "No staff records are on this device yet. They "
                                + "appear after the next sync."
                        : "No staff match \"" + query.trim() + "\" on this "
                                + "device."));
            }
            if (!rows.isEmpty()) {
                List<String[]> tableRows = new ArrayList<String[]>();
                for (ParityRepository.StaffRow row : rows) {
                    tableRows.add(new String[]{row.fullName, row.roleLabel,
                            row.title == null ? "" : row.title.trim(),
                            row.active ? "Active" : "Inactive"});
                }
                card.addView(table(new String[]{"Name", "Role", "Title",
                        "Status"}, tableRows),
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                host.dp(Math.min(520,
                                        72 + tableRows.size() * 48))));
            }
            body.addView(card);
        });
    }

    View notifications() {
        LinearLayout column = host.pageColumn();
        column.addView(host.eyebrow("NOTIFICATIONS"));
        column.addView(host.heading("Notifications"));
        column.addView(host.bodyText("In-app notices, parent messages and "
                + "read receipts"));
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        column.addView(body);
        final TextView status = host.bodyText("");
        column.addView(status);
        load(status, repository -> repository.notifications(), rows -> {
            int unread = 0;
            for (NotificationEntity row : rows) if (!row.isRead) unread++;
            LinearLayout summary = PortalUi.card(host);
            LinearLayout row = PortalUi.row(host);
            row.addView(PortalUi.cardTitle(host, "Notifications"),
                    PortalUi.weighted());
            row.addView(PortalUi.chip(host, unread + " unread"));
            summary.addView(row);
            TextView note = PortalUi.muted(host,
                    "Notices synced to this device, newest first. "
                            + "Marking read and sending work offline and "
                            + "sync when a connection returns. "
                            + "Class-parent notices are sent online.");
            PortalUi.topMargin(note, 6);
            summary.addView(note);
            body.addView(summary);
            if (rows.isEmpty()) {
                body.addView(sectionCard("NOTIFICATIONS", "No notifications",
                        "No notices are on this device yet. They appear "
                                + "after the next sync."));
            }
            for (NotificationEntity notice : rows) {
                LinearLayout card = PortalUi.card(host);
                LinearLayout titleRow = PortalUi.row(host);
                titleRow.addView(PortalUi.cardTitle(host,
                        notice.title == null || notice.title.trim().isEmpty()
                                ? "Notification" : notice.title.trim()),
                        PortalUi.weighted());
                if (!notice.isRead) {
                    titleRow.addView(PortalUi.chip(host, "Unread"));
                }
                card.addView(titleRow);
                String meta = joinMeta(notice.audience, notice.publishedAt);
                if (!meta.isEmpty()) {
                    TextView metaView = PortalUi.muted(host, meta);
                    PortalUi.topMargin(metaView, 4);
                    card.addView(metaView);
                }
                if (notice.body != null && !notice.body.trim().isEmpty()) {
                    TextView text = PortalUi.body(host, notice.body.trim());
                    PortalUi.topMargin(text, 8);
                    card.addView(text);
                }
                if (!notice.isRead) {
                    final String noticeId = notice.id;
                    card.addView(host.actionButton("Mark read", () ->
                            writeV2(status, repository ->
                                    repository.markNotificationRead(noticeId),
                                    "Marked read. It will sync when online.",
                                    () -> host.selectRoute("notifications", false))));
                }
                body.addView(card);
            }
            if (host.isStaff()) {
                body.addView(host.actionButton("Message all staff", () ->
                        composeDialog(status, "notification", "staff", null,
                                "All teachers and admins")));
            }
            if ("admin".equals(host.role) || "super_admin".equals(host.role)) {
                body.addView(host.actionButton("Notice to all parents", () ->
                        composeDialog(status, "notification", "parent", null,
                                "All parents")));
                body.addView(host.actionButton("Newsletter to all families", () ->
                        composeDialog(status, "newsletter", "family", null,
                                "All parents and students")));
            }
        });
        return host.scroll(column);
    }

    View newsletters() {
        LinearLayout column = host.pageColumn();
        column.addView(host.eyebrow("NEWSLETTERS"));
        column.addView(host.heading("Newsletters"));
        column.addView(host.bodyText("Publish class or school updates for "
                + "parents and students"));
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        column.addView(body);
        final TextView status = host.bodyText("");
        column.addView(status);
        load(status, repository -> repository.notifications(), rows -> {
            int shown = 0;
            for (NotificationEntity notice : rows) {
                if (!"newsletter".equals(notice.kind)) continue;
                shown++;
                LinearLayout card = sectionCard("NEWSLETTER",
                        notice.title == null || notice.title.trim().isEmpty()
                                ? "Newsletter" : notice.title.trim(),
                        joinMeta(notice.scopeLabel, notice.createdAt));
                if (notice.body != null && !notice.body.trim().isEmpty()) {
                    card.addView(host.bodyText(notice.body.trim()));
                }
                body.addView(card);
            }
            if (shown == 0) {
                body.addView(sectionCard("NEWSLETTER INBOX",
                        "No newsletters on this device yet",
                        "Family newsletters synced to this device appear "
                                + "here and read offline. Class newsletters "
                                + "are sent online for now."));
            }
            if ("admin".equals(host.role) || "super_admin".equals(host.role)) {
                body.addView(host.actionButton("New family newsletter", () ->
                        composeDialog(status, "newsletter", "family", null,
                                "All parents and students")));
            }
            body.addView(host.actionButton("Open notifications",
                    () -> host.selectRoute("notifications", true)));
        });
        return host.scroll(column);
    }

    // ------------------------------------------------------------------
    // School Services hub / Settings cards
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
        final LinearLayout heroTiles = PortalUi.row(host);
        PortalUi.topMargin(heroTiles, 16);
        final TextView attendanceTile = tile(heroTiles, "Attendance", "\u2014");
        final TextView homeworkTile = tile(heroTiles, "Homework", "\u2014");
        hero.addView(heroTiles);
        LinearLayout heroTiles2 = PortalUi.row(host);
        PortalUi.topMargin(heroTiles2, 8);
        final TextView eventsTile = tile(heroTiles2, "Events", "\u2014");
        final TextView meetingsTile = tile(heroTiles2, "Meeting requests", "\u2014");
        hero.addView(heroTiles2);
        column.addView(hero);

        final TextView status = host.bodyText("");
        column.addView(status);
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        column.addView(body);
        load(status, repository -> repository.services(), data -> {
            attendanceTile.setText(data.markedToday == 0 ? "Not marked"
                    : data.presentToday + "/" + data.markedToday);
            body.removeAllViews();
            body.addView(serviceSection("01 \u00b7 DAILY ROLL",
                    "Learner attendance",
                    host.isStaff()
                            ? "Daily register from records on this device. "
                                    + data.presentToday + " present or late "
                                    + "of " + data.markedToday + " marked today."
                            : "Attendance registers are for staff accounts.",
                    host.isStaff() ? "Open attendance register" : null,
                    host.isStaff() ? () -> host.selectRoute(
                            ShellRoutes.ATTENDANCE, true) : null));
            body.addView(serviceSection("02 \u00b7 ASSIGN AND FOLLOW UP",
                    "Homework tracker",
                    "Homework tasks and learner progress from records "
                            + "on this device; works offline.",
                    "Open homework",
                    () -> host.selectRoute(ShellRoutes.HOMEWORK, true)));
            body.addView(serviceSection("03 \u00b7 LEARNING HISTORY",
                    "Longitudinal progress transcript",
                    "Learner progress across terms from marks and "
                            + "attendance on this device.",
                    host.isStaff() ? "Open students progress" : null,
                    host.isStaff() ? () -> host.selectRoute(
                            "students-progress", true) : null));
            body.addView(serviceSection(
                    "04 \u00b7 TERM DATES ARE UNCHANGED",
                    "School events calendar",
                    "School events from records on this device; works offline.",
                    "Open events",
                    () -> host.selectRoute(ShellRoutes.EVENTS, true)));
            body.addView(serviceSection("05 \u00b7 RESTRICTED",
                    "Guardian contacts and communication log",
                    data.guardians + " guardian records are on this device. "
                            + "Contact details and the communication log "
                            + "stay in the school portal.",
                    null, null));
            body.addView(serviceSection("06 \u00b7 FAMILY ENGAGEMENT",
                    "Parent\u2013teacher meeting requests",
                    "Meeting requests from records on this device; "
                            + "requests and responses work offline.",
                    "Open meeting requests",
                    () -> host.selectRoute(ShellRoutes.MEETINGS, true)));
            body.addView(unavailableSection("07 \u00b7 STAFF SUPPORT",
                    "Staff absence requests",
                    "Staff absence requests are not part of offline sync yet."));
            body.addView(unavailableSection("08 \u00b7 RESTRICTED",
                    "Internal follow-up log",
                    "Support follow-up records stay in the school portal."));
            body.addView(unavailableSection("09 \u00b7 EMERGENCY READINESS",
                    "Emergency contact & critical health note",
                    "Emergency and health records stay in the school "
                            + "portal and are never shown from a stale "
                            + "offline copy."));
            body.addView(unavailableSection("10 \u00b7 GOVERNANCE",
                    "Privileged admin activity history",
                    "Admin activity history stays in the school portal."));
            if (host.online) {
                body.addView(host.actionButton(
                        "Open School Services in school portal",
                        () -> host.openPortal("services")));
            }
        });
        loadV2(status, repository -> repository.counts(), counts -> {
            homeworkTile.setText(Integer.toString(counts.homework));
            eventsTile.setText(Integer.toString(counts.events));
            meetingsTile.setText(Integer.toString(counts.meetings));
        });
        return host.scroll(column);
    }

    /** Account + school cards appended to the Settings page. */
    void fillSettings(final LinearLayout column) {
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        column.addView(body);
        final TextView status = host.bodyText("");
        column.addView(status);
        load(status, repository -> repository.settings(), data -> {
            LinearLayout account = sectionCard("ACCOUNT", "Your account",
                    "From the synced account record on this device.");
            if (data.profile == null) {
                account.addView(host.bodyText("No account record is on "
                        + "this device yet."));
            } else {
                account.addView(listRow(data.profile.fullName,
                        ParityAnalytics.roleLabel(data.profile.role)
                                + (data.profile.isDeputy ? " \u00b7 Deputy" : ""),
                        null));
                if (data.profile.email != null
                        && !data.profile.email.trim().isEmpty()) {
                    account.addView(listRow("Email",
                            data.profile.email.trim(), null));
                }
            }
            body.addView(account);

            LinearLayout school = sectionCard("SCHOOL", "School profile",
                    data.learners + " learners and " + data.staff
                            + " staff records on this device.");
            if (data.school == null) {
                school.addView(host.bodyText("No school profile is on "
                        + "this device yet."));
            } else {
                school.addView(listRow(data.school.name,
                        data.school.motto, null));
                if (data.school.address != null
                        && !data.school.address.trim().isEmpty()) {
                    school.addView(listRow("Address",
                            data.school.address.trim(), null));
                }
                String contact = joinMeta(data.school.phone, data.school.email);
                if (!contact.isEmpty()) {
                    school.addView(listRow("Contact", contact, null));
                }
            }
            body.addView(school);
        });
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
        if (host.isStaff()) {
            // New-task needs grade/subject/period: choose them here
            // instead of sending staff to another tab first.
            column.addView(picker(ShellRoutes.HOMEWORK, () -> { },
                    ShellSelectionView.Field.YEAR,
                    ShellSelectionView.Field.TERM,
                    ShellSelectionView.Field.GRADE,
                    ShellSelectionView.Field.STREAM,
                    ShellSelectionView.Field.SUBJECT), 3);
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
                card.addView(host.actionButton("Learner progress", () ->
                        homeworkProgressDialog(status, row)));
                if (host.isStaff()) {
                    card.addView(host.actionButton("Delete task", () ->
                            confirmDialog("Delete homework?",
                                    "The task and its progress are removed "
                                            + "when this syncs.",
                                    () -> writeV2(status, repository ->
                                                    repository.deleteHomeworkTask(row.id),
                                            "Homework deleted. It will sync when online.",
                                            () -> host.selectRoute(ShellRoutes.HOMEWORK, false)))));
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
            int pad = host.dp(16);
            column.setPadding(pad, pad, pad, pad);
            if (rows.isEmpty()) {
                column.addView(host.bodyText("No learner progress rows yet. "
                        + "They are created by the school system and "
                        + "arrive on the next sync."));
            }
            for (final V2Repository.Row row : rows) {
                column.addView(listRow(row.title, row.detail, null));
                if (!"done".equals(row.detail)) {
                    column.addView(host.actionButton("Mark done", () ->
                            writeV2(status, repository ->
                                            repository.setHomeworkProgress(
                                                    row.id, row.secondaryId, "done"),
                                    "Marked done. It will sync when online.",
                                    () -> host.selectRoute(ShellRoutes.HOMEWORK, false))));
                }
            }
            new android.app.AlertDialog.Builder(host)
                    .setTitle(task.title)
                    .setView(scrollWrap(column))
                    .setPositiveButton("Close", null)
                    .show();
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
        new android.app.AlertDialog.Builder(host)
                .setTitle("New homework task")
                .setView(column)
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
                })
                .show();
    }

    View events() {
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        LinearLayout column = v2Page("SCHOOL EVENTS", "School events",
                "Events calendar from records on this device.",
                body, status);
        loadV2(status, repository -> repository.events(), rows -> {
            LinearLayout card = sectionCard("EVENTS CALENDAR",
                    rows.size() + (rows.size() == 1 ? " event" : " events"), "");
            addRows(card, rows, "No school events are on this device yet.");
            for (final V2Repository.Row row : rows) {
                if (host.isStaff()) {
                    card.addView(rowAction("Delete", "Delete " + row.title, () ->
                            confirmDialog("Delete event?",
                                    "The event is removed when this syncs.",
                                    () -> writeV2(status, repository ->
                                                    repository.deleteEvent(row.id),
                                            "Event deleted. It will sync when online.",
                                            () -> host.selectRoute(ShellRoutes.EVENTS, false)))));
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
        new android.app.AlertDialog.Builder(host)
                .setTitle("New school event")
                .setView(dialogColumn(title, date, venue, details))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save offline", (dialog, which) -> {
                    if (textOf(title).isEmpty()) {
                        host.showMessage("Enter an event title.");
                        return;
                    }
                    writeV2(status, repository -> repository.saveEvent(null,
                                    textOf(title),
                                    textOf(date).isEmpty() ? null : textOf(date),
                                    "school", textOf(venue), textOf(details)),
                            "Event saved. It will sync when online.",
                            () -> host.selectRoute(ShellRoutes.EVENTS, false));
                })
                .show();
    }

    View textbooks() {
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        LinearLayout column = v2Page("MUKUYU JUNIOR SCHOOL", "Textbooks",
                "Textbook assignments from records on this device.",
                body, status);
        if (host.isStaff()) {
            column.addView(picker(ShellRoutes.TEXTBOOKS, () -> { },
                    ShellSelectionView.Field.GRADE,
                    ShellSelectionView.Field.STREAM,
                    ShellSelectionView.Field.LEARNER), 3);
        }
        loadV2(status, repository -> repository.textbooks(), rows -> {
            LinearLayout card = sectionCard("TEXTBOOK ASSIGNMENTS",
                    rows.size() + (rows.size() == 1 ? " book" : " books"), "");
            addRows(card, rows, "No textbook assignments are on this device yet.");
            for (final V2Repository.Row row : rows) {
                if (host.isStaff()) {
                    card.addView(rowAction("Remove", "Remove " + row.title, () ->
                            confirmDialog("Remove textbook assignment?",
                                    "To change it, remove and reassign.",
                                    () -> writeV2(status, repository ->
                                                    repository.deleteTextbook(row.id),
                                            "Removed. It will sync when online.",
                                            () -> host.selectRoute(ShellRoutes.TEXTBOOKS, false)))));
                }
            }
            body.addView(card);
            if (host.isStaff()) {
                body.addView(host.primaryButton("Assign textbook", () ->
                        newTextbookDialog(status)));
            }
        });
        return host.scroll(column);
    }

    private void newTextbookDialog(final TextView status) {
        final String learnerId = host.selection.learnerId;
        if (learnerId == null) {
            host.showMessage("Choose class, stream and learner above, "
                    + "then assign a textbook.");
            return;
        }
        final EditText title = dialogField("Book title");
        final EditText author = dialogField("Author");
        final EditText due = dialogField("Return by (yyyy-MM-dd)");
        new android.app.AlertDialog.Builder(host)
                .setTitle("Assign textbook")
                .setView(dialogColumn(title, author, due))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save offline", (dialog, which) -> {
                    if (textOf(title).isEmpty()) {
                        host.showMessage("Enter the book title.");
                        return;
                    }
                    writeV2(status, repository -> repository.createTextbook(
                                    learnerId, textOf(title), textOf(author),
                                    host.selection.subjectId,
                                    textOf(due).isEmpty() ? null : textOf(due),
                                    null),
                            "Textbook assigned. It will sync when online.",
                            () -> host.selectRoute(ShellRoutes.TEXTBOOKS, false));
                })
                .show();
    }

    View meetings() {
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        LinearLayout column = v2Page("MEETINGS", "Meeting requests",
                "Parent–teacher meeting requests from records on this device.",
                body, status);
        if ("parent".equals(host.role)) {
            column.addView(picker(ShellRoutes.MEETINGS, () -> { },
                    ShellSelectionView.Field.GRADE,
                    ShellSelectionView.Field.STREAM,
                    ShellSelectionView.Field.LEARNER), 3);
        }
        loadV2(status, repository -> repository.meetings(), rows -> {
            LinearLayout card = sectionCard("MEETING REQUESTS",
                    rows.size() + (rows.size() == 1 ? " request" : " requests"), "");
            addRows(card, rows, "No meeting requests are on this device yet.");
            for (final V2Repository.Row row : rows) {
                if (host.isStaff() && "pending".equals(row.value)) {
                    card.addView(rowAction("Respond", "Respond to " + row.title, () ->
                            respondMeetingDialog(status, row)));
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

    private void newMeetingDialog(final TextView status) {
        final String learnerId = host.selection.learnerId;
        if (learnerId == null) {
            host.showMessage("Choose class, stream and learner above, "
                    + "then request a meeting.");
            return;
        }
        final EditText topic = dialogField("Topic");
        final EditText method = dialogField("Preferred method (in person / phone)");
        final EditText date = dialogField("Preferred date (yyyy-MM-dd)");
        new android.app.AlertDialog.Builder(host)
                .setTitle("Request a meeting")
                .setView(dialogColumn(topic, method, date))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Send offline", (dialog, which) -> {
                    if (textOf(topic).isEmpty()) {
                        host.showMessage("Enter what the meeting is about.");
                        return;
                    }
                    writeV2(status, repository -> repository.createMeeting(
                                    learnerId, textOf(topic),
                                    textOf(method).isEmpty() ? "in_person"
                                            : textOf(method),
                                    textOf(date).isEmpty() ? null : textOf(date)),
                            "Meeting requested. It will sync when online.",
                            () -> host.selectRoute(ShellRoutes.MEETINGS, false));
                })
                .show();
    }

    private void respondMeetingDialog(final TextView status,
                                      final V2Repository.Row row) {
        final EditText response = dialogField("Staff response");
        new android.app.AlertDialog.Builder(host)
                .setTitle("Respond to meeting request")
                .setView(dialogColumn(response))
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
                                () -> host.selectRoute(ShellRoutes.MEETINGS, false)))
                .show();
    }

    View parentFeedback() {
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        LinearLayout column = v2Page("PARENTS FEEDBACK", "Parents Feedback",
                "QR parent feedback from records on this device. Replies "
                        + "saved offline are recorded on sync; they do not "
                        + "email the parent (the online reply does).",
                body, status);
        loadV2(status, repository -> repository.feedback(), rows -> {
            LinearLayout card = sectionCard("QR PARENT FEEDBACK",
                    rows.size() + (rows.size() == 1 ? " message" : " messages"), "");
            addRows(card, rows, "No parent feedback is on this device yet.");
            for (final V2Repository.Row row : rows) {
                card.addView(rowAction("Reply", "Reply to " + row.title, () ->
                        replyFeedbackDialog(status, row)));
            }
            body.addView(card);
        });
        return host.scroll(column);
    }

    private void replyFeedbackDialog(final TextView status,
                                     final V2Repository.Row row) {
        final EditText reply = dialogField("Staff reply");
        new android.app.AlertDialog.Builder(host)
                .setTitle("Reply to parent feedback")
                .setMessage("Saved offline and recorded on sync. This "
                        + "does not email the parent.")
                .setView(dialogColumn(reply))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save reply", (dialog, which) -> {
                    if (textOf(reply).isEmpty()) {
                        host.showMessage("Enter a reply.");
                        return;
                    }
                    writeV2(status, repository -> repository.replyFeedback(
                                    row.id, "replied", textOf(reply)),
                            "Reply saved. It will sync when online.",
                            () -> host.selectRoute("parent-feedback", false));
                })
                .show();
    }

    View documents() {
        final LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        final TextView status = host.bodyText("");
        LinearLayout column = v2Page("SCHOOL DOCUMENTS", "Documents",
                "School documents from records on this device. Downloaded "
                        + "documents open offline; uploads queue and send "
                        + "when online.",
                body, status);
        final EditText search = new EditText(host);
        search.setHint("Search documents");
        search.setSingleLine(true);
        search.setContentDescription("Search documents by title or file name");
        PortalUi.styleInput(search);
        column.addView(search, 3);
        column.addView(host.actionButton("Search", () ->
                loadDocuments(status, body,
                        search.getText().toString())), 4);
        search.setImeOptions(android.view.inputmethod.EditorInfo
                .IME_ACTION_SEARCH);
        search.setOnEditorActionListener(
                new TextView.OnEditorActionListener() {
                    @Override public boolean onEditorAction(TextView view,
                            int actionId, android.view.KeyEvent event) {
                        loadDocuments(status, body,
                                search.getText().toString());
                        return true;
                    }
                });
        loadDocuments(status, body, "");
        return host.scroll(column);
    }

    private void loadDocuments(final TextView status,
                               final LinearLayout body,
                               final String query) {
        final String needle = query == null ? ""
                : query.trim().toLowerCase(java.util.Locale.UK);
        loadV2(status, repository -> repository.documents(), allDocs -> {
            body.removeAllViews();
            java.util.List<com.mukuyujuniorschool.portal.structured
                    .DocumentEntity> docs =
                    new java.util.ArrayList<com.mukuyujuniorschool.portal
                            .structured.DocumentEntity>();
            for (com.mukuyujuniorschool.portal.structured.DocumentEntity doc
                    : allDocs) {
                String haystack = ((doc.title == null ? "" : doc.title)
                        + " " + (doc.filename == null ? "" : doc.filename))
                        .toLowerCase(java.util.Locale.UK);
                if (needle.isEmpty() || haystack.contains(needle)) {
                    docs.add(doc);
                }
            }
            LinearLayout card = sectionCard("DOCUMENTS",
                    docs.size() + (docs.size() == 1 ? " document" : " documents"),
                    "PDF, Word, Excel, PowerPoint, images, text and CSV.");
            if (docs.isEmpty()) {
                card.addView(host.bodyText(needle.isEmpty()
                        ? "No documents are on this device yet."
                        : "No documents on this device match that search."));
            }
            for (final com.mukuyujuniorschool.portal.structured.DocumentEntity doc : docs) {
                boolean cached = doc.localPath != null
                        && new java.io.File(doc.localPath).isFile();
                card.addView(listRow(
                        doc.title == null || doc.title.isEmpty()
                                ? doc.filename : doc.title,
                        joinMeta(doc.filename,
                                com.mukuyujuniorschool.portal.documents
                                        .DocumentPolicy.formatSize(doc.sizeBytes)),
                        cached ? "Downloaded" : "Not downloaded"));
                card.addView(host.actionButton(
                        cached ? "Open" : "Download and open",
                        () -> openDocument(status, doc)));
                if (host.isStaff()) {
                    card.addView(host.actionButton("Delete document", () ->
                            confirmDialog("Delete document?",
                                    "The document is removed for everyone "
                                            + "when this syncs.",
                                    () -> writeV2(status, repository ->
                                                    repository.deleteDocument(doc.id),
                                            "Document deleted. It will sync when online.",
                                            () -> host.selectRoute(ShellRoutes.DOCUMENTS, false)))));
                }
            }
            if (host.isStaff()) {
                LinearLayout upload = sectionCard("UPLOAD",
                        "Upload a document",
                        "PDF, Word, Excel, PowerPoint, image, text or CSV, "
                                + "up to 10 MB. Uploads queue offline.");
                upload.addView(host.primaryButton("Upload document", () ->
                        host.pickDocument(uri -> queueDocumentUpload(status, uri))));
                body.addView(upload);
            }
            body.addView(card);
            loadUploadQueue(status, body);
        });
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
                                     final android.net.Uri uri) {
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
                                                .queueUpload(filename, filename,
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
        final EditText title = dialogField("Title");
        final EditText bodyField = dialogField("Message");
        new android.app.AlertDialog.Builder(host)
                .setTitle(scopeLabel)
                .setView(dialogColumn(title, bodyField))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Send offline", (dialog, which) -> {
                    if (textOf(title).isEmpty() || textOf(bodyField).isEmpty()) {
                        host.showMessage("Enter a title and message.");
                        return;
                    }
                    writeV2(status, repository -> repository.composeNotification(
                                    textOf(title), textOf(bodyField), kind,
                                    toRole, toUser, scopeLabel),
                            "Message saved. It will sync when online.",
                            () -> host.selectRoute("notifications", false));
                })
                .show();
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

    /** Scrollable so fields never clip behind the keyboard/small
     *  heights at 360dp. */
    private View dialogColumn(EditText... fields) {
        LinearLayout column = new LinearLayout(host);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = host.dp(16);
        column.setPadding(pad, pad, pad, pad);
        for (EditText field : fields) column.addView(field);
        return scrollWrap(column);
    }

    private android.widget.ScrollView scrollWrap(View child) {
        android.widget.ScrollView scroll = new android.widget.ScrollView(host);
        scroll.addView(child);
        return scroll;
    }

    private static String textOf(EditText field) {
        return field.getText() == null ? "" : field.getText().toString().trim();
    }

    private void confirmDialog(String title, String message,
                               final Runnable action) {
        new android.app.AlertDialog.Builder(host)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Yes", (dialog, which) -> action.run())
                .show();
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

    private LinearLayout serviceSection(String eyebrow, String title,
            String subtitle, String buttonLabel, Runnable action) {
        LinearLayout card = sectionCard(eyebrow, title, subtitle);
        if (buttonLabel != null && action != null) {
            card.addView(host.primaryButton(buttonLabel, action));
        }
        return card;
    }

    private LinearLayout unavailableSection(String eyebrow, String title,
                                            String subtitle) {
        return sectionCard(eyebrow, title, subtitle
                + (host.online
                        ? " Open School Services in the school portal below."
                        : " It needs an internet connection for now."));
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
}
