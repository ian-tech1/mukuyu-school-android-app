package com.mukuyujuniorschool.portal.overview;

import android.content.Context;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import com.mukuyujuniorschool.portal.parity.ParityAnalytics;
import com.mukuyujuniorschool.portal.reports.ReportFileActions;
import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Renders the scoped Overview sections (school mean by year, awards,
 * mark-entry progress, Performance, Data quality) and the full
 * Interventions section (grade-scope select, active-only toggle, CSV
 * export, 21 tiles, watchlist, 10 advanced insights, role coverage,
 * honest unavailable tiles) from an {@link OverviewAnalytics.Result}.
 * Portal card styling via {@link PortalUi}; no fake numbers or dead
 * buttons: unavailable tiles say why, and Export writes a real CSV to
 * Downloads through the same path as the marks sheet.
 */
public final class OverviewView {
    private OverviewView() { }

    public interface Listener {
        /** gradeId null = all grades. */
        void onInterventionScopeChanged(String gradeId, boolean activeOnly);
        void showMessage(String message);
    }

    public static void renderMeanByYear(Context context,
            LinearLayout container, OverviewAnalytics.Result result) {
        container.removeAllViews();
        if (result.meanByYear == null || result.meanByYear.isEmpty()) {
            container.setVisibility(View.GONE);
            return;
        }
        container.setVisibility(View.VISIBLE);
        LinearLayout card = PortalUi.card(context);
        card.addView(PortalUi.cardTitle(context, "School mean by year"));
        TextView sub = PortalUi.muted(context,
                "Selected grade and stream, every term on this device. "
                        + "Missing marks are excluded.");
        PortalUi.topMargin(sub, 6);
        card.addView(sub);
        LinearLayout row = PortalUi.row(context);
        PortalUi.topMargin(row, 12);
        for (ParityAnalytics.GroupMean year : result.meanByYear) {
            LinearLayout tile = new LinearLayout(context);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setBackground(PortalUi.rounded(BrandTokens.CARD,
                    BrandTokens.LINE, PortalUi.RADIUS_MD, context));
            tile.setPadding(PortalUi.dp(context, 12), PortalUi.dp(context, 12),
                    PortalUi.dp(context, 12), PortalUi.dp(context, 12));
            tile.addView(PortalUi.muted(context, year.label));
            TextView value = PortalUi.serifHeading(context,
                    ParityAnalytics.formatMean(year.mean), 24);
            PortalUi.topMargin(value, 6);
            tile.addView(value);
            LinearLayout.LayoutParams params = PortalUi.weighted();
            params.rightMargin = PortalUi.dp(context, 8);
            row.addView(tile, params);
        }
        card.addView(row);
        container.addView(card);
    }

    public static void renderSections(Context context,
            LinearLayout awards, LinearLayout markEntry,
            LinearLayout performance, LinearLayout dataQuality,
            LinearLayout interventions, OverviewAnalytics.Result result,
            String interventionGradeId, boolean interventionActiveOnly,
            Listener listener) {
        renderAwards(context, awards, result);
        renderMarkEntry(context, markEntry, result);
        renderPerformance(context, performance, result);
        renderDataQuality(context, dataQuality, result);
        renderInterventions(context, interventions, result,
                interventionGradeId, interventionActiveOnly, listener);
    }

    /** Inline error state; keeps the page honest without a toast. */
    public static void renderError(Context context, LinearLayout awards,
            LinearLayout markEntry, LinearLayout performance,
            LinearLayout dataQuality, LinearLayout interventions,
            String message) {
        String text = "Overview figures are unavailable: " + message;
        for (LinearLayout section : new LinearLayout[]{awards, markEntry,
                performance, dataQuality, interventions}) {
            section.removeAllViews();
        }
        LinearLayout card = PortalUi.card(context);
        PortalUi.topMargin(card, 24);
        card.addView(PortalUi.cardTitle(context, "Overview"));
        TextView line = PortalUi.muted(context, text);
        PortalUi.topMargin(line, 8);
        card.addView(line);
        awards.addView(card);
    }

    private static void renderAwards(Context context, LinearLayout awards,
                                     OverviewAnalytics.Result result) {
        awards.removeAllViews();
        awards.addView(PortalUi.cardTitle(context,
                "Class and school awards"));
        TextView scope = PortalUi.muted(context, result.scopeLabel);
        PortalUi.topMargin(scope, 6);
        awards.addView(scope);
        if (!result.topLearners.isEmpty()) {
            OverviewAnalytics.LearnerSummary best = result.topLearners.get(0);
            TextView line = PortalUi.body(context, "Best student overall: "
                    + best.name + " \u00b7 "
                    + ParityAnalytics.formatMean(best.average)
                    + (best.band == null ? "" : " \u00b7 " + best.band)
                    + " \u00b7 " + best.classLabel);
            PortalUi.topMargin(line, 8);
            awards.addView(line);
            int position = 1;
            for (OverviewAnalytics.LearnerSummary learner
                    : result.topLearners) {
                TextView row = PortalUi.body(context, position++ + ". "
                        + learner.name + " \u00b7 "
                        + ParityAnalytics.formatMean(learner.average)
                        + (learner.band == null ? ""
                                : " \u00b7 " + learner.band));
                PortalUi.topMargin(row, 6);
                awards.addView(row);
            }
        } else {
            TextView line = PortalUi.muted(context,
                    "Awards appear once marks are recorded for the "
                            + "selected year, term, grade and stream.");
            PortalUi.topMargin(line, 8);
            awards.addView(line);
        }
    }

    private static void renderMarkEntry(Context context,
            LinearLayout markEntry, OverviewAnalytics.Result result) {
        markEntry.removeAllViews();
        markEntry.addView(PortalUi.cardTitle(context,
                "Mark entry this term"));
        int percent = result.completionPercent == null
                ? 0 : result.completionPercent;
        TextView line = PortalUi.muted(context, result.recordedMarks
                + " of " + result.expectedMarks + " expected scores are in ("
                + percent + "%) for " + result.scopeLabel
                + ". Expected = learners x " + result.subjectCount
                + " subjects x " + result.examCount + " exam(s).");
        PortalUi.topMargin(line, 8);
        markEntry.addView(line);
        markEntry.addView(PortalUi.progressBar(context, percent / 100f));
    }

    private static void renderPerformance(Context context,
            LinearLayout performance, OverviewAnalytics.Result result) {
        performance.removeAllViews();
        performance.addView(sectionHeading(context, "Performance"));

        LinearLayout subjects = PortalUi.card(context);
        PortalUi.topMargin(subjects, 12);
        subjects.addView(PortalUi.cardTitle(context, "Subject means"));
        addGroupBars(context, subjects, result.subjectMeans, 12);
        performance.addView(subjects);

        if (result.examMeans != null && result.examMeans.size() > 1) {
            LinearLayout exams = PortalUi.card(context);
            PortalUi.topMargin(exams, 24);
            exams.addView(PortalUi.cardTitle(context, "Exam means"));
            addGroupBars(context, exams, result.examMeans, 12);
            performance.addView(exams);
        }

        LinearLayout leading = PortalUi.card(context);
        PortalUi.topMargin(leading, 24);
        leading.addView(PortalUi.cardTitle(context, "Leading learner"));
        if (!result.topLearners.isEmpty()) {
            OverviewAnalytics.LearnerSummary best = result.topLearners.get(0);
            TextView line = PortalUi.body(context, best.name + " \u00b7 "
                    + ParityAnalytics.formatMean(best.average) + " \u00b7 "
                    + best.classLabel);
            PortalUi.topMargin(line, 8);
            leading.addView(line);
        } else {
            leading.addView(mutedLine(context,
                    "No recorded marks in the selected scope yet."));
        }
        performance.addView(leading);

        LinearLayout ranking = PortalUi.card(context);
        PortalUi.topMargin(ranking, 24);
        ranking.addView(PortalUi.cardTitle(context,
                "Grade performance ranking"));
        TextView rankingSub = PortalUi.muted(context,
                "All grades in the selected year and term.");
        PortalUi.topMargin(rankingSub, 6);
        ranking.addView(rankingSub);
        addGroupBars(context, ranking, result.gradeMeans, 12);
        performance.addView(ranking);

        LinearLayout streams = PortalUi.card(context);
        PortalUi.topMargin(streams, 24);
        streams.addView(PortalUi.cardTitle(context, "Stream ranking"));
        TextView streamsSub = PortalUi.muted(context,
                "Streams in the selected grade, year and term.");
        PortalUi.topMargin(streamsSub, 6);
        streams.addView(streamsSub);
        addGroupBars(context, streams, result.streamMeans, 12);
        performance.addView(streams);

        LinearLayout support = PortalUi.card(context);
        PortalUi.topMargin(support, 24);
        support.addView(PortalUi.cardTitle(context, "Needs support"));
        if (result.bottomLearners.isEmpty()) {
            support.addView(mutedLine(context,
                    "No recorded marks in the selected scope yet."));
        } else {
            for (OverviewAnalytics.LearnerSummary learner
                    : result.bottomLearners) {
                TextView row = PortalUi.body(context, learner.name
                        + " \u00b7 "
                        + ParityAnalytics.formatMean(learner.average)
                        + (learner.band == null ? ""
                                : " \u00b7 " + learner.band)
                        + (learner.weakestSubject == null ? ""
                                : " \u00b7 weakest "
                                        + learner.weakestSubject + " "
                                        + ParityAnalytics.formatMean(
                                                learner.weakestSubjectMean)));
                PortalUi.topMargin(row, 6);
                support.addView(row);
            }
        }
        performance.addView(support);

        LinearLayout distribution = PortalUi.card(context);
        PortalUi.topMargin(distribution, 24);
        distribution.addView(PortalUi.cardTitle(context,
                "Performance distribution"));
        if (result.bandDistribution != null) {
            for (Map.Entry<String, Integer> entry
                    : result.bandDistribution.entrySet()) {
                TextView row = PortalUi.body(context, entry.getKey()
                        + " \u00b7 " + entry.getValue() + " learners");
                PortalUi.topMargin(row, 6);
                distribution.addView(row);
            }
        }
        TextView incomplete = PortalUi.muted(context,
                result.incompleteLearners
                        + " learners have incomplete marks; "
                        + result.noMarksLearners
                        + " have no marks in the selected scope.");
        PortalUi.topMargin(incomplete, 8);
        distribution.addView(incomplete);
        performance.addView(distribution);
    }

    private static void renderDataQuality(Context context,
            LinearLayout dataQuality, OverviewAnalytics.Result result) {
        dataQuality.removeAllViews();
        dataQuality.addView(sectionHeading(context, "Data quality"));
        TextView sub = PortalUi.muted(context,
                "Counts from the records on this device for "
                        + result.scopeLabel + ".");
        PortalUi.topMargin(sub, 6);
        dataQuality.addView(sub);
        addTileGrid(context, dataQuality, result.dataQualityTiles);
    }

    private static void renderInterventions(Context context,
            final LinearLayout interventions,
            final OverviewAnalytics.Result result,
            final String interventionGradeId,
            final boolean interventionActiveOnly,
            final Listener listener) {
        interventions.removeAllViews();
        TextView heading = PortalUi.serifHeading(context,
                "Advanced school intelligence & governance", 24);
        PortalUi.topMargin(heading, 24);
        interventions.addView(heading);
        TextView sub = PortalUi.muted(context,
                "Interventions for " + result.interventionScopeLabel
                        + (interventionActiveOnly
                                ? ", active learners only" : ", all learners")
                        + ", computed from the records on this device.");
        PortalUi.topMargin(sub, 6);
        interventions.addView(sub);

        LinearLayout controls = PortalUi.card(context);
        PortalUi.topMargin(controls, 12);
        controls.addView(PortalUi.filterLabel(context, "Grade scope"));
        final List<String> gradeIds = new ArrayList<String>();
        final List<String> gradeLabels = new ArrayList<String>();
        gradeIds.add(null);
        gradeLabels.add("All grades");
        int selected = 0;
        if (result.gradeOptions != null) {
            for (OverviewAnalytics.NamedRow grade : result.gradeOptions) {
                if (grade.id != null && grade.id.equals(interventionGradeId)) {
                    selected = gradeIds.size();
                }
                gradeIds.add(grade.id);
                gradeLabels.add(grade.name == null ? "Grade" : grade.name);
            }
        }
        Spinner gradeSpinner = new Spinner(context);
        PortalUi.styleSpinner(gradeSpinner);
        PortalUi.topMargin(gradeSpinner, 4);
        gradeSpinner.setContentDescription("Interventions grade scope");
        gradeSpinner.setAdapter(
                PortalUi.spinnerAdapter(context, gradeLabels));
        gradeSpinner.setSelection(selected);
        controls.addView(gradeSpinner);

        final CheckBox activeOnly = new CheckBox(context);
        activeOnly.setText("Active learners only");
        activeOnly.setChecked(interventionActiveOnly);
        activeOnly.setTextColor(BrandTokens.INK);
        PortalUi.topMargin(activeOnly, 8);
        controls.addView(activeOnly);

        final boolean[] binding = {true};
        gradeSpinner.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(
                            AdapterView<?> parent, View view, int position,
                            long id) {
                        if (binding[0] || position >= gradeIds.size()) return;
                        String gradeId = gradeIds.get(position);
                        boolean same = gradeId == null
                                ? interventionGradeId == null
                                : gradeId.equals(interventionGradeId);
                        if (!same) {
                            listener.onInterventionScopeChanged(gradeId,
                                    activeOnly.isChecked());
                        }
                    }

                    @Override public void onNothingSelected(
                            AdapterView<?> parent) { }
                });
        activeOnly.setOnCheckedChangeListener(
                (button, checked) -> {
                    if (!binding[0]) {
                        listener.onInterventionScopeChanged(
                                interventionGradeId, checked);
                    }
                });
        binding[0] = false;

        Button export = PortalUi.secondaryButton(context,
                "Export interventions (CSV)");
        export.setOnClickListener(view -> exportCsv(context, result,
                interventions, listener));
        controls.addView(export);
        interventions.addView(controls);

        addTileGrid(context, interventions, result.interventionTiles);

        LinearLayout watchlist = PortalUi.card(context);
        PortalUi.topMargin(watchlist, 24);
        watchlist.addView(PortalUi.cardTitle(context,
                "Learner risk watchlist"));
        if (result.needsSupport.isEmpty() && result.watchlist.isEmpty()) {
            watchlist.addView(mutedLine(context,
                    "No learner with recorded marks in this scope is "
                            + "averaging below "
                            + ParityAnalytics.formatMean(
                                    result.watchThreshold) + "."));
        } else {
            addWatchlistRows(context, watchlist, result.needsSupport,
                    "Needs support");
            addWatchlistRows(context, watchlist, result.watchlist,
                    "Watchlist");
        }
        interventions.addView(watchlist);

        TextView insightsHeading = PortalUi.serifHeading(context,
                "Advanced insights", 24);
        PortalUi.topMargin(insightsHeading, 24);
        interventions.addView(insightsHeading);
        addTileGrid(context, interventions, result.insights);

        LinearLayout roleCoverage = PortalUi.card(context);
        PortalUi.topMargin(roleCoverage, 24);
        roleCoverage.addView(PortalUi.cardTitle(context, "Role coverage"));
        for (String line : result.roleCoverageLines) {
            TextView row = PortalUi.body(context, line);
            PortalUi.topMargin(row, 6);
            roleCoverage.addView(row);
        }
        interventions.addView(roleCoverage);

        LinearLayout unavailable = PortalUi.card(context);
        PortalUi.topMargin(unavailable, 24);
        unavailable.addView(PortalUi.cardTitle(context,
                "Not available offline"));
        for (OverviewAnalytics.Tile tile : result.unavailableTiles) {
            TextView row = PortalUi.body(context, tile.title + ": "
                    + tile.detail);
            PortalUi.topMargin(row, 6);
            unavailable.addView(row);
        }
        interventions.addView(unavailable);
    }

    private static void addWatchlistRows(Context context,
            LinearLayout card,
            List<OverviewAnalytics.LearnerSummary> learners, String label) {
        if (learners.isEmpty()) return;
        TextView heading = PortalUi.bodySemibold(context,
                label + " (" + learners.size() + ")");
        PortalUi.topMargin(heading, 10);
        card.addView(heading);
        int shown = 0;
        for (OverviewAnalytics.LearnerSummary learner : learners) {
            if (shown++ >= 15) {
                card.addView(mutedLine(context, "And "
                        + (learners.size() - 15)
                        + " more in the CSV export."));
                break;
            }
            String attendance = learner.recordedDays == 0
                    ? "no attendance recorded"
                    : learner.presentDays + "/" + learner.recordedDays
                            + " days present";
            TextView row = PortalUi.body(context, learner.name + " \u00b7 "
                    + learner.classLabel + " \u00b7 "
                    + ParityAnalytics.formatMean(learner.average)
                    + (learner.band == null ? "" : " \u00b7 " + learner.band)
                    + " \u00b7 " + learner.recordedSubjects + "/"
                    + learner.expectedSubjects + " subjects \u00b7 "
                    + attendance
                    + (learner.weakestSubject == null ? ""
                            : " \u00b7 weakest " + learner.weakestSubject
                                    + " " + ParityAnalytics.formatMean(
                                            learner.weakestSubjectMean)));
            PortalUi.topMargin(row, 6);
            card.addView(row);
        }
    }

    private static void exportCsv(final Context context,
            final OverviewAnalytics.Result result, final View anchor,
            final Listener listener) {
        new Thread(() -> {
            try {
                String csv = OverviewAnalytics.toCsv(result);
                File file = new File(context.getCacheDir(),
                        "interventions.csv");
                FileOutputStream out = new FileOutputStream(file);
                try {
                    out.write(csv.getBytes("UTF-8"));
                } finally {
                    out.close();
                }
                ReportFileActions.saveToDownloads(context, file,
                        "Interventions.csv", "text/csv");
                anchor.post(() -> listener.showMessage(
                        "Saved to Downloads/Mukuyu Junior School: "
                                + "Interventions.csv"));
            } catch (final Exception failure) {
                anchor.post(() -> listener.showMessage(
                        "CSV export failed: " + failure.getMessage()));
            }
        }).start();
    }

    private static void addTileGrid(Context context, LinearLayout parent,
            List<OverviewAnalytics.Tile> tiles) {
        if (tiles == null) return;
        LinearLayout row = null;
        for (int i = 0; i < tiles.size(); i++) {
            if (i % 2 == 0) {
                row = PortalUi.row(context);
                PortalUi.topMargin(row, 12);
                parent.addView(row);
            }
            row.addView(tileView(context, tiles.get(i)), tileParams(context));
        }
        if (tiles.size() % 2 == 1 && row != null) {
            LinearLayout spacer = new LinearLayout(context);
            row.addView(spacer, tileParams(context));
        }
    }

    private static LinearLayout.LayoutParams tileParams(Context context) {
        LinearLayout.LayoutParams params = PortalUi.weighted();
        params.rightMargin = PortalUi.dp(context, 8);
        return params;
    }

    private static LinearLayout tileView(Context context,
                                         OverviewAnalytics.Tile tile) {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, PortalUi.RADIUS_MD, context));
        int pad = PortalUi.dp(context, 14);
        view.setPadding(pad, pad, pad, pad);
        TextView title = PortalUi.muted(context, tile.title);
        title.setTextSize(12);
        title.setTypeface(PortalUi.sans(context, 600));
        view.addView(title);
        TextView value = PortalUi.serifHeading(context, tile.value, 22);
        PortalUi.topMargin(value, 6);
        if (!tile.available) value.setTextColor(BrandTokens.MUTED_IN_CARD);
        view.addView(value);
        TextView detail = PortalUi.muted(context, tile.detail);
        detail.setTextSize(12);
        PortalUi.topMargin(detail, 6);
        view.addView(detail);
        return view;
    }

    private static void addGroupBars(Context context, LinearLayout card,
            List<ParityAnalytics.GroupMean> groups, int limit) {
        if (groups == null || groups.isEmpty()) {
            card.addView(mutedLine(context,
                    "No recorded marks in the selected scope yet."));
            return;
        }
        int shown = 0;
        for (ParityAnalytics.GroupMean group : groups) {
            if (shown++ >= limit) break;
            TextView label = PortalUi.bodySemibold(context,
                    (group.label == null ? "" : group.label) + " \u00b7 "
                            + ParityAnalytics.formatMean(group.mean)
                            + " (" + group.recorded + " marks)");
            PortalUi.topMargin(label, 10);
            card.addView(label);
            card.addView(PortalUi.progressBar(context,
                    group.mean == null ? 0f : (float) (group.mean / 100.0)));
        }
    }

    private static TextView sectionHeading(Context context, String text) {
        TextView heading = PortalUi.serifHeading(context, text, 24);
        PortalUi.topMargin(heading, 24);
        return heading;
    }

    private static TextView mutedLine(Context context, String text) {
        TextView line = PortalUi.muted(context, text);
        PortalUi.topMargin(line, 8);
        return line;
    }
}
