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
        load(status, repository -> repository.assignments(),
                assignments -> {
                    LinearLayout card = sectionCard("YOUR CLASSES",
                            "Teaching assignments",
                            "Classes and subjects assigned to this account "
                                    + "in the synced records.");
                    if (assignments.isEmpty()) {
                        card.addView(host.bodyText("No class or subject "
                                + "assignments are on this device yet. They "
                                + "appear after the next sync."));
                    } else {
                        for (ParityRepository.AssignmentRow row : assignments) {
                            card.addView(listRow(row.label,
                                    ParityAnalytics.roleLabel(row.kind), null));
                        }
                    }
                    body.addView(card);
                    body.addView(unavailableCard("LESSON TIMES",
                            "Timetable entries are not downloaded yet",
                            "Lesson days, periods and rooms are not part of "
                                    + "offline sync yet, so they cannot be "
                                    + "shown without internet. Your assignments "
                                    + "above are the synced part.",
                            "timetable"));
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
                ShellSelectionView.Field.GRADE, ShellSelectionView.Field.YEAR,
                ShellSelectionView.Field.TERM, ShellSelectionView.Field.EXAM));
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
                ShellSelectionView.Field.GRADE, ShellSelectionView.Field.STREAM,
                ShellSelectionView.Field.YEAR, ShellSelectionView.Field.TERM,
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
                            LinearLayout.LayoutParams.MATCH_PARENT, host.dp(420)));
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
            for (ParityAnalytics.GroupMean mean : data.periodMeans) {
                trend.addView(barRow(mean));
            }
            body.addView(trend);

            LinearLayout subjects = sectionCard("SUBJECTS",
                    "Strongest and focus next",
                    "Subject means across every synced term, best first.");
            if (data.subjectMeans.isEmpty()) {
                subjects.addView(host.bodyText("No subject marks yet."));
            }
            for (ParityAnalytics.GroupMean mean : data.subjectMeans) {
                subjects.addView(barRow(mean));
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
            for (ParityRepository.ResultRow row : data.rows) {
                marks.addView(listRow(row.subjectName, row.periodLabel,
                        ParityAnalytics.formatScore(row.score)
                                + levelSuffix(row.level)));
            }
            body.addView(marks);
            body.addView(host.actionButton("Report cards",
                    () -> host.selectRoute("reports", true)));
        });
        return host.scroll(column);
    }

    // ------------------------------------------------------------------
    // Staff / Notifications / Newsletters
    // ------------------------------------------------------------------

    View staff() {
        LinearLayout column = host.pageColumn();
        column.addView(host.eyebrow("STAFF"));
        column.addView(host.heading("Staff"));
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
            for (ParityRepository.StaffRow row : rows) {
                String detail = row.roleLabel
                        + (row.title == null || row.title.trim().isEmpty()
                                ? "" : " \u00b7 " + row.title.trim());
                card.addView(listRow(row.fullName, detail,
                        row.active ? "Active" : "Inactive"));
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
                    "Notices synced to this device, newest first. Sending "
                            + "notices and read receipts stay in the school "
                            + "portal.");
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
                body.addView(card);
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
        column.addView(unavailableCard("NEWSLETTER INBOX",
                "Newsletters are not downloaded yet",
                "Newsletter inbox and sent history are not part of offline "
                        + "sync yet, so they cannot be read or sent without "
                        + "internet. Notifications synced to this device "
                        + "are available offline.",
                "newsletters"));
        column.addView(host.actionButton("Open notifications",
                () -> host.selectRoute("notifications", true)));
        return host.scroll(column);
    }

    // ------------------------------------------------------------------
    // School Services hub / Settings cards
    // ------------------------------------------------------------------

    View servicesHub(boolean readOnly) {
        LinearLayout column = host.pageColumn();
        LinearLayout hero = new LinearLayout(host);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setBackground(PortalUi.rounded(BrandTokens.NAVY, 0, 24, host));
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
        final TextView attendanceTile = tile(heroTiles, "Attendance today", "\u2014");
        tile(heroTiles, "Homework", "\u2014");
        hero.addView(heroTiles);
        LinearLayout heroTiles2 = PortalUi.row(host);
        PortalUi.topMargin(heroTiles2, 8);
        tile(heroTiles2, "Events", "\u2014");
        tile(heroTiles2, "Meeting requests", "\u2014");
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
            body.addView(unavailableSection("02 \u00b7 ASSIGN AND FOLLOW UP",
                    "Homework tracker",
                    "Homework is not part of offline sync yet."));
            body.addView(serviceSection("03 \u00b7 LEARNING HISTORY",
                    "Longitudinal progress transcript",
                    "Learner progress across terms from marks and "
                            + "attendance on this device.",
                    host.isStaff() ? "Open students progress" : null,
                    host.isStaff() ? () -> host.selectRoute(
                            "students-progress", true) : null));
            body.addView(unavailableSection(
                    "04 \u00b7 TERM DATES ARE UNCHANGED",
                    "School events calendar",
                    "Events are not part of offline sync yet."));
            body.addView(serviceSection("05 \u00b7 RESTRICTED",
                    "Guardian contacts and communication log",
                    data.guardians + " guardian records are on this device. "
                            + "Contact details and the communication log "
                            + "stay in the school portal.",
                    null, null));
            body.addView(unavailableSection("06 \u00b7 FAMILY ENGAGEMENT",
                    "Parent\u2013teacher meeting requests",
                    "Meeting requests are not part of offline sync yet."));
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
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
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
            valueView.setTypeface(Typeface.DEFAULT_BOLD);
            valueView.setGravity(Gravity.END);
            row.addView(valueView);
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
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setTextColor(BrandTokens.NAVY);
        row.addView(label, PortalUi.weighted());
        TextView value = PortalUi.body(host,
                ParityAnalytics.formatMean(mean.mean)
                        + (mean.recorded == 0 ? " \u00b7 no marks"
                                : " \u00b7 " + mean.recorded + " marks"));
        value.setTextColor(BrandTokens.MUTED);
        value.setTextSize(13);
        row.addView(value);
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
        TextView valueView = PortalUi.serifHeading(host, value, 24);
        PortalUi.topMargin(valueView, 6);
        tile.addView(valueView);
        LinearLayout.LayoutParams params = PortalUi.weighted();
        params.rightMargin = host.dp(6);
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

    private static String joinMeta(String first, String second) {
        StringBuilder out = new StringBuilder();
        append(out, first);
        append(out, second);
        return out.toString();
    }

    private static void append(StringBuilder out, String part) {
        if (part == null || part.trim().isEmpty()) return;
        if (out.length() > 0) out.append(" \u00b7 ");
        out.append(part.trim());
    }
}
