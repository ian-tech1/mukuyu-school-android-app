package com.mukuyujuniorschool.portal.overview;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import com.mukuyujuniorschool.portal.parity.ParityAnalytics;
import com.mukuyujuniorschool.portal.reports.ReportFileActions;
import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;
import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * Renders the Overview sections in exact portal order/measures
 * (dashboard-view.tsx + school-intelligence-center.tsx): School mean
 * by year, awards, Mark entry this term, Performance (subject-means
 * bars, Leading learner, improved/support lists, Learner focus
 * board), Data quality (tiles interleaved with cards), Interventions
 * (21 intelligence tiles, 10 advanced cards, Role coverage summary).
 * Every value comes from {@link OverviewAnalytics.Result} (Room);
 * buttons are real (CSV export, clipboard, print, snapshot) or
 * honest online-only notes where no entity exists offline.
 */
public final class OverviewView {
    private OverviewView() { }

    public interface Listener {
        /** gradeId null = all grades. */
        void onInterventionScopeChanged(String gradeId, boolean activeOnly);
        void showMessage(String message);
        /** "performance" or "quality" anchor scroll, as online. */
        void scrollToSection(String section);
    }

    // ------------------------------------------------------------------
    // School mean by year
    // ------------------------------------------------------------------

    public static void renderMeanByYear(Context context,
            LinearLayout container, OverviewAnalytics.Result result) {
        container.removeAllViews();
        container.setVisibility(View.VISIBLE);
        // Generic fallback label ("Term" when no term is scoped)
        // would read as a truncated heading; omit it then.
        boolean scopedTerm = result.termLabel != null
                && !result.termLabel.trim().isEmpty()
                && !"Term".equals(result.termLabel.trim());
        container.addView(PortalUi.cardTitle(context,
                scopedTerm ? "School mean by year \u00b7 "
                        + result.termLabel : "School mean by year"));
        TextView sub = PortalUi.muted(context,
                "Compare the same term and grade/stream scope across "
                        + "years. Select a year above to open its "
                        + "detailed dashboard results.");
        PortalUi.topMargin(sub, 4);
        container.addView(sub);
        List<OverviewAnalytics.YearTile> tiles = result.meanByYearTiles;
        if (tiles == null) return;
        for (int i = 0; i < tiles.size(); i += 2) {
            LinearLayout row = PortalUi.row(context);
            PortalUi.topMargin(row, i == 0 ? 12 : 8);
            row.addView(yearTile(context, result, tiles.get(i)),
                    tileParams(context, true));
            if (i + 1 < tiles.size()) {
                row.addView(yearTile(context, result, tiles.get(i + 1)),
                        tileParams(context, false));
            } else {
                row.addView(new LinearLayout(context),
                        tileParams(context, false));
            }
            container.addView(row);
        }
    }

    private static LinearLayout yearTile(Context context,
            OverviewAnalytics.Result result,
            OverviewAnalytics.YearTile tile) {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setBackground(PortalUi.rounded(
                tile.selected ? BrandTokens.NAVY : BrandTokens.CARD,
                tile.selected ? 0 : BrandTokens.LINE,
                PortalUi.RADIUS_XL, context));
        int pad = PortalUi.dp(context, 12);
        view.setPadding(pad, pad, pad, pad);
        boolean scopedTerm = result.termLabel != null
                && !result.termLabel.trim().isEmpty()
                && !"Term".equals(result.termLabel.trim());
        TextView label = PortalUi.muted(context, tile.label
                + (scopedTerm ? " \u00b7 " + result.termLabel : "")
                + (tile.selected ? " \u00b7 selected" : ""));
        label.setTextSize(12);
        label.setAllCaps(true);
        if (tile.selected) label.setTextColor(BrandTokens.PAPER);
        view.addView(label);
        TextView value = PortalUi.serifHeading(context,
                OverviewAnalytics.fmt(tile.mean), 24);
        if (tile.selected) value.setTextColor(BrandTokens.PAPER);
        view.addView(value);
        return view;
    }

    // ------------------------------------------------------------------
    // Sections
    // ------------------------------------------------------------------

    public static void renderSections(Context context,
            LinearLayout awards, LinearLayout markEntry,
            LinearLayout performance, LinearLayout dataQuality,
            LinearLayout interventions, OverviewAnalytics.Result result,
            String interventionGradeId, boolean interventionActiveOnly,
            FocusController focus, Listener listener) {
        renderAwards(context, awards, result);
        renderMarkEntry(context, markEntry, result);
        renderPerformance(context, performance, result, focus, listener);
        renderDataQuality(context, dataQuality, result);
        renderInterventions(context, interventions, result,
                interventionGradeId, interventionActiveOnly, listener);
    }

    /**
     * Fill every Overview section with a visible loading placeholder.
     * Called synchronously when the dashboard is built, before the
     * async Room load returns, so the awards/mark-entry cards and the
     * Performance/Data quality/Interventions anchors are never blank
     * white cards while figures load (or if the load never returns).
     */
    public static void renderLoading(Context context, LinearLayout awards,
            LinearLayout markEntry, LinearLayout performance,
            LinearLayout dataQuality, LinearLayout interventions) {
        String loading = "Loading overview figures from this device\u2026";
        placeholder(context, awards, "Awards", loading, null);
        placeholder(context, markEntry, "Mark entry this term", loading,
                null);
        sectionPlaceholder(context, performance, "Performance", loading);
        sectionPlaceholder(context, dataQuality, "Data quality", loading);
        sectionPlaceholder(context, interventions, "Interventions",
                loading);
    }

    /** Placeholder for the school-mean-by-year block above the KPIs. */
    public static void renderMeanByYearPlaceholder(Context context,
            LinearLayout container, String message) {
        container.removeAllViews();
        container.setVisibility(View.VISIBLE);
        container.addView(PortalUi.cardTitle(context,
                "School mean by year"));
        TextView line = PortalUi.muted(context, message);
        PortalUi.topMargin(line, 4);
        container.addView(line);
    }

    /**
     * Inline error in place of the figures: the awards card carries
     * the message and a Retry button, and every other section shows
     * why it is empty instead of a blank card/anchor. {@code retry}
     * may be null only when retrying cannot help.
     */
    public static void renderError(Context context, LinearLayout awards,
            LinearLayout markEntry, LinearLayout performance,
            LinearLayout dataQuality, LinearLayout interventions,
            String message, Runnable retry) {
        String unavailable = "Unavailable until overview figures load. "
                + "Use Retry above.";
        placeholder(context, awards, "Overview",
                "Overview figures are unavailable: " + message, retry);
        placeholder(context, markEntry, "Mark entry this term",
                unavailable, null);
        sectionPlaceholder(context, performance, "Performance",
                unavailable);
        sectionPlaceholder(context, dataQuality, "Data quality",
                unavailable);
        sectionPlaceholder(context, interventions, "Interventions",
                unavailable);
    }

    /** Title + message (+ optional Retry) inside an existing card. */
    private static void placeholder(Context context, LinearLayout card,
            String title, String message, final Runnable retry) {
        card.removeAllViews();
        card.setVisibility(View.VISIBLE);
        card.addView(PortalUi.cardTitle(context, title));
        TextView line = PortalUi.muted(context, message);
        PortalUi.topMargin(line, 8);
        card.addView(line);
        if (retry != null) {
            Button retryButton = PortalUi.smallPrimaryButton(context,
                    "Retry");
            retryButton.setContentDescription(
                    "Retry loading overview figures");
            PortalUi.topMargin(retryButton, 12);
            retryButton.setOnClickListener(view -> retry.run());
            card.addView(retryButton);
        }
    }

    /** Title + message card inside a bare section container. */
    private static void sectionPlaceholder(Context context,
            LinearLayout section, String title, String message) {
        section.removeAllViews();
        section.setVisibility(View.VISIBLE);
        LinearLayout card = PortalUi.card(context);
        PortalUi.topMargin(card, 24);
        placeholder(context, card, title, message, null);
        section.addView(card);
    }

    private static void renderAwards(Context context, LinearLayout awards,
                                     OverviewAnalytics.Result result) {
        awards.removeAllViews();
        awards.addView(PortalUi.cardTitle(context, result.awardsTitle));
        for (OverviewAnalytics.Row row : result.awardRows) {
            TextView line = PortalUi.body(context, "");
            line.setText(boldPrefix(context, row.label, " " + row.value));
            PortalUi.topMargin(line, 8);
            awards.addView(line);
        }
        TextView footnote = PortalUi.muted(context,
                "All ties are included. North/South awards are based on "
                        + "stream names containing \u201cNorth\u201d or "
                        + "\u201cSouth\u201d.");
        footnote.setTextSize(12);
        PortalUi.topMargin(footnote, 8);
        awards.addView(footnote);
    }

    private static CharSequence boldPrefix(Context context, String bold,
                                           String rest) {
        android.text.SpannableString text =
                new android.text.SpannableString(bold + rest);
        text.setSpan(new android.text.style.TypefaceSpan(
                PortalUi.sans(context, 700)), 0, bold.length(), 0);
        return text;
    }

    private static void renderMarkEntry(Context context,
            LinearLayout markEntry, OverviewAnalytics.Result result) {
        markEntry.removeAllViews();
        markEntry.addView(PortalUi.cardTitle(context,
                "Mark entry this term"));
        TextView line = PortalUi.muted(context, result.markEntryLine);
        PortalUi.topMargin(line, 4);
        markEntry.addView(line);
        int percent = result.completionPercent == null
                ? 0 : result.completionPercent;
        View bar = PortalUi.progressBar(context, percent / 100f);
        PortalUi.topMargin(bar, 12);
        markEntry.addView(bar);
        if (result.openSubjectsLine != null) {
            TextView open = PortalUi.body(context,
                    result.openSubjectsLine);
            PortalUi.topMargin(open, 12);
            markEntry.addView(open);
        }
    }

    private static void renderPerformance(Context context,
            LinearLayout performance, OverviewAnalytics.Result result,
            FocusController focus, Listener listener) {
        performance.removeAllViews();

        LinearLayout chart = shadowCard14(context);
        PortalUi.topMargin(chart, 24);
        chart.addView(PortalUi.cardTitle(context,
                result.focusGradeName + " subject means"));
        addBars(context, chart, result.focusSubjectMeans);
        // Subject / Mean table (visible in the live portal inventory).
        for (ParityAnalytics.GroupMean mean : result.focusSubjectMeans) {
            chart.addView(rowLine(context, mean.label,
                    OverviewAnalytics.fmt(mean.mean)));
        }
        performance.addView(chart);

        LinearLayout leading = shadowCard14(context);
        PortalUi.topMargin(leading, 16);
        leading.addView(PortalUi.cardTitle(context, "Leading learner"));
        OverviewAnalytics.Board top = result.leadingLearner;
        if (top != null) {
            TextView name = PortalUi.serifHeading(context,
                    top.learner.name, 24);
            PortalUi.topMargin(name, 16);
            leading.addView(name);
            TextView meta = PortalUi.muted(context, top.classLabel());
            PortalUi.topMargin(meta, 4);
            leading.addView(meta);
            TextView mean = PortalUi.bodySemibold(context,
                    OverviewAnalytics.fmt(top.avgMean));
            mean.setTextSize(30);
            mean.setTextColor(BrandTokens.INFO);
            PortalUi.topMargin(mean, 16);
            leading.addView(mean);
            leading.addView(PortalUi.body(context,
                    (top.level == null ? "" : top.level + " \u00b7 ")
                            + "school position " + top.position + " of "
                            + top.outOf));
        } else {
            TextView none = PortalUi.muted(context, "No marks yet.");
            PortalUi.topMargin(none, 16);
            leading.addView(none);
        }
        TextView examTitle = PortalUi.bodySemibold(context, "Exam means");
        PortalUi.topMargin(examTitle, 24);
        leading.addView(examTitle);
        for (ParityAnalytics.GroupMean mean : result.examMeans) {
            leading.addView(rowLine(context, mean.label,
                    OverviewAnalytics.fmt(mean.mean)));
        }
        performance.addView(leading);

        LinearLayout improved = shadowCard14(context);
        PortalUi.topMargin(improved, 16);
        improved.addView(PortalUi.cardTitle(context,
                result.improvedTitle));
        if (result.improvedRows.isEmpty()) {
            improved.addView(mutedLine(context, "Need both exams."));
        }
        for (String row : result.improvedRows) {
            improved.addView(listLine(context, row));
        }
        performance.addView(improved);

        LinearLayout concern = shadowCard14(context);
        PortalUi.topMargin(concern, 16);
        concern.addView(PortalUi.cardTitle(context,
                "Needs support (mean under 41)"));
        if (result.concernRows.isEmpty()) {
            concern.addView(mutedLine(context, "Nobody is under 41."));
        }
        for (String row : result.concernRows) {
            concern.addView(listLine(context, row));
        }
        performance.addView(concern);

        LinearLayout focusContainer = new LinearLayout(context);
        focusContainer.setOrientation(LinearLayout.VERTICAL);
        performance.addView(focusContainer);
        if (focus != null) {
            focus.attach(context, focusContainer, result, listener);
        }
    }

    private static void renderDataQuality(Context context,
            LinearLayout dataQuality, OverviewAnalytics.Result result) {
        dataQuality.removeAllViews();
        if (result.dataQualityBlocks == null) return;
        for (OverviewAnalytics.Block block : result.dataQualityBlocks) {
            if (block.tiles != null) {
                addTileGrid(context, dataQuality, block.tiles, false);
            } else {
                dataQuality.addView(sectionCard(context, block.section,
                        24));
            }
        }
    }

    private static LinearLayout sectionCard(Context context,
            OverviewAnalytics.Section section, int topMarginDp) {
        LinearLayout card = shadowCard14(context);
        PortalUi.topMargin(card, topMarginDp);
        card.addView(PortalUi.cardTitle(context, section.title));
        if (section.sub != null) {
            TextView sub = PortalUi.muted(context, section.sub);
            if (section.title.startsWith("Subject pass-rate")
                    || section.title.startsWith("Learner subject")
                    || section.title.startsWith("Most consistent")
                    || section.title.startsWith("Largest subject")) {
                sub.setTextSize(12);
            }
            PortalUi.topMargin(sub, 4);
            card.addView(sub);
        }
        if (section.rows.isEmpty() && section.emptyText != null) {
            card.addView(mutedLine(context, section.emptyText));
        }
        boolean boxes = "Performance distribution".equals(section.title)
                || "Learner record status".equals(section.title);
        if (boxes) {
            for (int i = 0; i < section.rows.size(); i += 2) {
                LinearLayout row = PortalUi.row(context);
                PortalUi.topMargin(row, 12);
                row.addView(boxView(context, section.rows.get(i)),
                        tileParams(context, true));
                if (i + 1 < section.rows.size()) {
                    row.addView(boxView(context,
                            section.rows.get(i + 1)),
                            tileParams(context, false));
                } else {
                    row.addView(new LinearLayout(context),
                            tileParams(context, false));
                }
                card.addView(row);
            }
        } else {
            for (OverviewAnalytics.Row row : section.rows) {
                card.addView(sectionRow(context, row));
            }
        }
        if (section.footer != null) {
            TextView footer = PortalUi.muted(context, section.footer);
            footer.setTextSize(12);
            PortalUi.topMargin(footer, 12);
            card.addView(footer);
        }
        return card;
    }

    private static LinearLayout boxView(Context context,
                                        OverviewAnalytics.Row row) {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, PortalUi.RADIUS_MD, context));
        int pad = PortalUi.dp(context, 12);
        view.setPadding(pad, pad, pad, pad);
        TextView label = PortalUi.muted(context, row.label);
        label.setTextSize(12);
        view.addView(label);
        TextView value = PortalUi.serifHeading(context, row.value, 24);
        PortalUi.topMargin(value, 4);
        view.addView(value);
        if (row.detail != null) {
            TextView detail = PortalUi.muted(context, row.detail);
            detail.setTextSize(12);
            view.addView(detail);
        }
        return view;
    }

    private static View sectionRow(Context context,
                                   OverviewAnalytics.Row row) {
        LinearLayout block = new LinearLayout(context);
        block.setOrientation(LinearLayout.VERTICAL);
        PortalUi.topMargin(block, 12);
        LinearLayout line = PortalUi.row(context);
        TextView label = PortalUi.body(context, row.label);
        line.addView(label, PortalUi.weighted());
        if (row.value != null && !row.value.isEmpty()) {
            TextView value = PortalUi.bodySemibold(context, row.value);
            value.setGravity(Gravity.END);
            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            params.leftMargin = PortalUi.dp(context, 12);
            line.addView(value, params);
        }
        block.addView(line);
        if (row.detail != null && !row.detail.isEmpty()) {
            TextView detail = PortalUi.muted(context, row.detail);
            detail.setTextSize(12);
            PortalUi.topMargin(detail, 2);
            block.addView(detail);
        }
        if (row.barPercent != null) {
            View bar = PortalUi.progressBar(context,
                    (float) (row.barPercent / 100.0));
            PortalUi.topMargin(bar, 4);
            block.addView(bar);
        }
        return block;
    }

    // ------------------------------------------------------------------
    // Interventions
    // ------------------------------------------------------------------

    private static void renderInterventions(Context context,
            final LinearLayout interventions,
            final OverviewAnalytics.Result result,
            final String interventionGradeId,
            final boolean interventionActiveOnly,
            final Listener listener) {
        interventions.removeAllViews();

        LinearLayout intelligence = new LinearLayout(context);
        intelligence.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable gradient = PortalUi.rounded(0xFFECFDF5,
                0xFFA7F3D0, PortalUi.RADIUS_2XL, context);
        gradient.setOrientation(GradientDrawable.Orientation.TL_BR);
        gradient.setColors(new int[]{0xFFECFDF5, 0xFFFFFFFF, 0xFFFFFBEB});
        intelligence.setBackground(gradient);
        intelligence.setElevation(PortalUi.dp(context, 3));
        int pad = PortalUi.dp(context, 16);
        intelligence.setPadding(pad, pad, pad, pad);
        PortalUi.topMargin(intelligence, 24);
        intelligence.addView(PortalUi.eyebrow(context,
                "SCHOOL INTELLIGENCE CENTER", BrandTokens.GOOD));
        TextView title = PortalUi.serifHeading(context,
                "21 non-timetable features", 24);
        PortalUi.topMargin(title, 4);
        intelligence.addView(title);
        TextView sub = PortalUi.muted(context,
                "Academic, learner, data-quality, and administration "
                        + "insights calculated from the current school "
                        + "records.");
        PortalUi.topMargin(sub, 4);
        intelligence.addView(sub);

        final boolean[] expanded = {false};
        final LinearLayout tileHost = new LinearLayout(context);
        tileHost.setOrientation(LinearLayout.VERTICAL);
        final Button toggle = pillButton(context, "Show all insights");
        toggle.setOnClickListener(view -> {
            expanded[0] = !expanded[0];
            toggle.setText(expanded[0] ? "Compact insights"
                    : "Show all insights");
            renderIntelligenceTiles(context, tileHost, result,
                    expanded[0]);
        });
        PortalUi.topMargin(toggle, 12);
        intelligence.addView(toggle);

        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.VERTICAL);
        PortalUi.topMargin(controls, 16);
        controls.addView(PortalUi.filterLabel(context, "Grade scope"));
        final List<String> gradeIds = new ArrayList<String>();
        final List<String> gradeLabels = new ArrayList<String>();
        gradeIds.add(null);
        gradeLabels.add("All grades");
        int selected = 0;
        if (result.gradeOptions != null) {
            for (OverviewAnalytics.NamedRow grade : result.gradeOptions) {
                if (grade.id != null
                        && grade.id.equals(interventionGradeId)) {
                    selected = gradeIds.size();
                }
                gradeIds.add(grade.id);
                gradeLabels.add(grade.name == null ? "Grade" : grade.name);
            }
        }
        Spinner gradeSpinner = new Spinner(context);
        PortalUi.styleSpinner(gradeSpinner);
        PortalUi.topMargin(gradeSpinner, 4);
        gradeSpinner.setContentDescription("Grade scope");
        gradeSpinner.setAdapter(
                PortalUi.spinnerAdapter(context, gradeLabels));
        gradeSpinner.setSelection(selected);
        controls.addView(gradeSpinner);

        final CheckBox activeOnly = new CheckBox(context);
        activeOnly.setText("Active learners only");
        activeOnly.setChecked(interventionActiveOnly);
        activeOnly.setTextColor(BrandTokens.NAVY);
        activeOnly.setTextSize(12);
        activeOnly.setTypeface(PortalUi.sans(context, 600));
        activeOnly.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, PortalUi.RADIUS_LG, context));
        activeOnly.setPadding(PortalUi.dp(context, 12),
                PortalUi.dp(context, 8), PortalUi.dp(context, 12),
                PortalUi.dp(context, 8));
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
        activeOnly.setOnCheckedChangeListener((button, checked) -> {
            if (!binding[0]) {
                listener.onInterventionScopeChanged(
                        interventionGradeId, checked);
            }
        });
        binding[0] = false;

        Button export = PortalUi.downloadButton(context,
                "Export intervention queue", 0xFF0E7490);
        export.setOnClickListener(view -> exportCsv(context,
                OverviewAnalytics.interventionCsv(result),
                "mukuyu-learner-support-queue.csv", interventions,
                listener));
        controls.addView(export);
        intelligence.addView(controls);
        intelligence.addView(tileHost);
        renderIntelligenceTiles(context, tileHost, result, false);
        TextView scopeLine = PortalUi.muted(context,
                result.intelligenceScopeLine);
        scopeLine.setTextSize(12);
        PortalUi.topMargin(scopeLine, 16);
        intelligence.addView(scopeLine);
        interventions.addView(intelligence);

        TextView advancedTitle = PortalUi.serifHeading(context,
                "Advanced school intelligence & governance", 24);
        PortalUi.topMargin(advancedTitle, 24);
        interventions.addView(advancedTitle);
        TextView advancedSub = PortalUi.muted(context,
                "Ten additional insights based on the active academic "
                        + "year and term. These are advisory alerts; they "
                        + "do not change marks or learner records.");
        PortalUi.topMargin(advancedSub, 4);
        interventions.addView(advancedSub);
        if (result.advancedCards != null) {
            for (OverviewAnalytics.Section card : result.advancedCards) {
                interventions.addView(advancedCard(context, card));
            }
        }

        LinearLayout roleCard = shadowCard14(context);
        PortalUi.topMargin(roleCard, 16);
        TextView roleTitle = PortalUi.serifHeading(context,
                "Role coverage summary", 18);
        roleCard.addView(roleTitle);
        TextView roleSub = PortalUi.muted(context,
                "Use Staff and roles to assign the existing class-teacher, "
                        + "subject-teacher, HOD and DOS responsibilities. "
                        + "This audit does not grant or change permissions.");
        PortalUi.topMargin(roleSub, 4);
        roleCard.addView(roleSub);
        if (result.roleCoverageTiles != null) {
            for (OverviewAnalytics.Tile tile : result.roleCoverageTiles) {
                LinearLayout box = boxView(context,
                        new OverviewAnalytics.Row(tile.title, tile.value,
                                null, tile.detail));
                PortalUi.topMargin(box, 12);
                roleCard.addView(box);
            }
        }
        interventions.addView(roleCard);

        if (result.unavailableTiles != null) {
            StringBuilder note = new StringBuilder();
            for (OverviewAnalytics.Tile tile : result.unavailableTiles) {
                if (note.length() > 0) note.append("\n");
                note.append(tile.title).append(": ").append(tile.detail);
            }
            TextView unavailable = PortalUi.muted(context, note.toString());
            unavailable.setTextSize(12);
            PortalUi.topMargin(unavailable, 16);
            interventions.addView(unavailable);
        }
    }

    private static void renderIntelligenceTiles(Context context,
            LinearLayout host, OverviewAnalytics.Result result,
            boolean expanded) {
        host.removeAllViews();
        if (result.interventionTiles == null) return;
        int limit = expanded ? result.interventionTiles.size()
                : Math.min(8, result.interventionTiles.size());
        List<OverviewAnalytics.Tile> shown =
                result.interventionTiles.subList(0, limit);
        addTileGrid(context, host, shown, true);
    }

    private static LinearLayout advancedCard(Context context,
            OverviewAnalytics.Section section) {
        LinearLayout card = shadowCard14(context);
        PortalUi.topMargin(card, 16);
        card.addView(PortalUi.serifHeading(context, section.title, 18));
        if (section.sub != null) {
            TextView sub = PortalUi.muted(context, section.sub);
            sub.setTextSize(12);
            PortalUi.topMargin(sub, 4);
            card.addView(sub);
        }
        if (section.rows.isEmpty() && section.emptyText != null) {
            card.addView(mutedLine(context, section.emptyText));
        }
        for (OverviewAnalytics.Row row : section.rows) {
            boolean bigNumber = row.detail != null
                    && row.label.matches("\\d+|\\u2014|\\d+\\.\\d+ pts");
            if (bigNumber) {
                TextView value = PortalUi.bodySemibold(context, row.label);
                value.setTextSize(30);
                value.setTextColor(BrandTokens.NAVY);
                PortalUi.topMargin(value, 8);
                card.addView(value);
                TextView detail = PortalUi.muted(context, row.detail);
                PortalUi.topMargin(detail, 4);
                card.addView(detail);
            } else {
                card.addView(sectionRow(context, row));
            }
        }
        if (section.footer != null) {
            String[] parts = section.footer.split("\n", 2);
            TextView heading = PortalUi.bodySemibold(context, parts[0]);
            PortalUi.topMargin(heading, 12);
            card.addView(heading);
            if (parts.length > 1) {
                TextView text = PortalUi.muted(context, parts[1]);
                text.setTextSize(12);
                PortalUi.topMargin(text, 4);
                card.addView(text);
            }
        }
        return card;
    }

    // ------------------------------------------------------------------
    // Tiles / bars / shared pieces
    // ------------------------------------------------------------------

    static LinearLayout shadowCard14(Context context) {
        return PortalUi.card(context, PortalUi.RADIUS_MD, true);
    }

    static void addTileGrid(Context context, LinearLayout parent,
            List<OverviewAnalytics.Tile> tiles, boolean intelligence) {
        if (tiles == null) return;
        for (int i = 0; i < tiles.size(); i += 2) {
            LinearLayout row = PortalUi.row(context);
            PortalUi.topMargin(row, intelligence ? 12 : 24);
            if (i > 0) PortalUi.topMargin(row, 12);
            row.addView(tileView(context, tiles.get(i), intelligence),
                    tileParams(context, true));
            if (i + 1 < tiles.size()) {
                row.addView(tileView(context, tiles.get(i + 1),
                        intelligence), tileParams(context, false));
            } else {
                row.addView(new LinearLayout(context),
                        tileParams(context, false));
            }
            parent.addView(row);
        }
    }

    private static LinearLayout.LayoutParams tileParams(Context context,
                                                        boolean first) {
        LinearLayout.LayoutParams params = PortalUi.weighted();
        if (first) params.rightMargin = PortalUi.dp(context, 12);
        return params;
    }

    static LinearLayout tileView(Context context,
            OverviewAnalytics.Tile tile, boolean intelligence) {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        if (intelligence) {
            view.setBackground(PortalUi.rounded(0xCCFFFFFF, 0xFFFFFFFF,
                    PortalUi.RADIUS_XL, context));
            int pad = PortalUi.dp(context, 12);
            view.setPadding(pad, pad, pad, pad);
            TextView label = PortalUi.muted(context, tile.title);
            label.setTextSize(12);
            view.addView(label);
            TextView value = PortalUi.bodySemibold(context, tile.value);
            value.setTextSize(18);
            value.setTextColor(BrandTokens.NAVY);
            PortalUi.topMargin(value, 4);
            view.addView(value);
            TextView hint = PortalUi.muted(context, tile.detail);
            hint.setTextSize(12);
            PortalUi.topMargin(hint, 4);
            view.addView(hint);
            return view;
        }
        view.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, PortalUi.RADIUS_MD, context));
        view.setElevation(PortalUi.dp(context, 3));
        int pad = PortalUi.dp(context, 16);
        view.setPadding(pad, pad, pad, pad);
        TextView label = PortalUi.muted(context, tile.title);
        label.setTextSize(12);
        label.setTypeface(PortalUi.sans(context, 600));
        view.addView(label);
        TextView value = PortalUi.serifHeading(context, tile.value, 30);
        PortalUi.topMargin(value, 8);
        if (!tile.available) value.setTextColor(BrandTokens.MUTED_IN_CARD);
        view.addView(value);
        if (tile.detail != null && !tile.detail.isEmpty()) {
            TextView hint = PortalUi.muted(context, tile.detail);
            hint.setTextSize(12);
            PortalUi.topMargin(hint, 4);
            view.addView(hint);
        }
        return view;
    }

    static void addBars(Context context, LinearLayout card,
            List<ParityAnalytics.GroupMean> groups) {
        if (groups == null || groups.isEmpty()) {
            card.addView(mutedLine(context, "No marks yet."));
            return;
        }
        for (ParityAnalytics.GroupMean group : groups) {
            LinearLayout block = new LinearLayout(context);
            block.setOrientation(LinearLayout.VERTICAL);
            PortalUi.topMargin(block, 12);
            LinearLayout line = PortalUi.row(context);
            TextView label = PortalUi.body(context,
                    group.label == null ? "" : group.label);
            line.addView(label, PortalUi.weighted());
            TextView value = PortalUi.bodySemibold(context,
                    OverviewAnalytics.fmt(group.mean));
            line.addView(value);
            block.addView(line);
            View bar = PortalUi.progressBar(context,
                    group.mean == null ? 0f
                            : (float) (group.mean / 100.0));
            PortalUi.topMargin(bar, 4);
            block.addView(bar);
            card.addView(block);
        }
    }

    static View rowLine(Context context, String label, String value) {
        LinearLayout line = PortalUi.row(context);
        PortalUi.topMargin(line, 8);
        line.addView(PortalUi.body(context, label), PortalUi.weighted());
        line.addView(PortalUi.body(context, value));
        return line;
    }

    static TextView listLine(Context context, String text) {
        TextView line = PortalUi.body(context, text);
        PortalUi.topMargin(line, 8);
        return line;
    }

    static TextView mutedLine(Context context, String text) {
        TextView line = PortalUi.muted(context, text);
        PortalUi.topMargin(line, 12);
        return line;
    }

    static Button pillButton(Context context, String label) {
        Button button = PortalUi.smallGhostButton(context, label);
        button.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, 999, context));
        button.setTextSize(12);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        button.setLayoutParams(params);
        return button;
    }

    static void exportCsv(final Context context, final String csv,
            final String fileName, final View anchor,
            final Listener listener) {
        new Thread(() -> {
            try {
                File file = new File(context.getCacheDir(), fileName);
                FileOutputStream out = new FileOutputStream(file);
                try {
                    out.write(0xEF);
                    out.write(0xBB);
                    out.write(0xBF);
                    out.write(csv.getBytes("UTF-8"));
                } finally {
                    out.close();
                }
                ReportFileActions.saveToDownloads(context, file,
                        fileName, "text/csv");
                anchor.post(() -> listener.showMessage(
                        "Saved to Downloads/Mukuyu Junior School: "
                                + fileName));
            } catch (final Exception failure) {
                anchor.post(() -> listener.showMessage(
                        "CSV export failed: " + failure.getMessage()));
            }
        }).start();
    }

    /** Portal Print overview, via the Android print framework. */
    public static void printOverview(Context context,
            OverviewAnalytics.Result result, Listener listener) {
        try {
            StringBuilder html = new StringBuilder();
            html.append("<html><head><meta charset='utf-8'>")
                    .append("<style>body{font-family:sans-serif;")
                    .append("color:#1c1915}h1{color:#0e2a4a}")
                    .append("table{border-collapse:collapse}")
                    .append("td,th{border:1px solid #e3dac8;")
                    .append("padding:6px 10px;text-align:left}</style>")
                    .append("</head><body>");
            html.append("<h1>School overview</h1><p>")
                    .append(escape(result.termLabel)).append(" \u00b7 ")
                    .append(escape(result.yearLabel)).append(" \u00b7 ")
                    .append(escape(result.scopeLabel)).append("</p>");
            html.append("<table><tr><th>Measure</th><th>Value</th></tr>");
            html.append("<tr><td>Learners in selected scope</td><td>")
                    .append(result.learnerCount).append("</td></tr>");
            html.append("<tr><td>School mean</td><td>")
                    .append(OverviewAnalytics.fmt(result.schoolMean))
                    .append("</td></tr>");
            html.append("<tr><td>Top class</td><td>")
                    .append(escape(result.topClassLabel))
                    .append("</td></tr>");
            html.append("<tr><td>Top stream</td><td>")
                    .append(escape(result.topStreamLabel))
                    .append("</td></tr></table>");
            html.append("<h2>").append(escape(result.awardsTitle))
                    .append("</h2>");
            for (OverviewAnalytics.Row row : result.awardRows) {
                html.append("<p><strong>").append(escape(row.label))
                        .append("</strong> ").append(escape(row.value))
                        .append("</p>");
            }
            html.append("<h2>Mark entry this term</h2><p>")
                    .append(escape(result.markEntryLine))
                    .append("</p></body></html>");
            WebView webView = new WebView(context);
            webView.setWebViewClient(new WebViewClient() {
                @Override public void onPageFinished(WebView view,
                                                     String url) {
                    PrintManager manager = (PrintManager) context
                            .getSystemService(Context.PRINT_SERVICE);
                    if (manager != null) {
                        manager.print("Mukuyu overview",
                                view.createPrintDocumentAdapter(
                                        "Mukuyu overview"),
                                new PrintAttributes.Builder().build());
                    }
                }
            });
            webView.loadDataWithBaseURL(null, html.toString(),
                    "text/html", "UTF-8", null);
        } catch (Exception failure) {
            listener.showMessage("Print is unavailable: "
                    + failure.getMessage());
        }
    }

    private static String escape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    // ------------------------------------------------------------------
    // Learner focus board + command-card tools (shared state)
    // ------------------------------------------------------------------

    /**
     * Portal focus-board state: command-card filters (Record status /
     * Gender / Cohort / Rows to show / Incomplete marks only / pins)
     * and focus-board filters drive the same ranked rows, as online.
     */
    public static final class FocusController {
        public String search = "";
        public String gradeId;
        public String streamId;
        public String sort = "performance";
        public String statusFilter = "all";
        public String genderFilter = "all";
        public String cohortFilter = "all";
        public boolean incompleteOnly;
        public int maxRows = 40;
        public boolean compact;
        public boolean open;
        public String selectedId;
        public final Set<String> pinned = new HashSet<String>();
        public final List<String> compareIds = new ArrayList<String>();
        public String snapshotSavedAt;

        private Context context;
        private LinearLayout focusHost;
        private LinearLayout commandHost;
        private OverviewAnalytics.Result result;
        private Listener listener;
        private Runnable refreshAction;
        private boolean binding;

        public FocusController(Context context) {
            SharedPreferences prefs = context.getSharedPreferences(
                    "mukuyu-dashboard-pins-v1", Context.MODE_PRIVATE);
            Set<String> saved = prefs.getStringSet("pins", null);
            if (saved != null) pinned.addAll(saved);
        }

        void attach(Context context, LinearLayout focusHost,
                OverviewAnalytics.Result result, Listener listener) {
            this.context = context;
            this.focusHost = focusHost;
            this.result = result;
            this.listener = listener;
            renderFocus();
            renderCommandTools();
        }

        public void bindCommandTools(LinearLayout commandHost,
                                     Runnable refreshAction) {
            this.commandHost = commandHost;
            this.refreshAction = refreshAction;
            renderCommandTools();
        }

        public List<OverviewAnalytics.Board> filteredRows() {
            List<OverviewAnalytics.Board> rows =
                    new ArrayList<OverviewAnalytics.Board>();
            if (result == null || result.focusBoards == null) return rows;
            String query = search == null ? ""
                    : search.trim().toLowerCase(Locale.US);
            for (OverviewAnalytics.Board board : result.focusBoards) {
                if (!query.isEmpty()
                        && !contains(board.learner.name, query)
                        && !contains(board.learner.admissionNumber, query)
                        && !contains(board.learner.cohortYear, query)) {
                    continue;
                }
                if (gradeId != null
                        && !gradeId.equals(board.learner.gradeId)) continue;
                if (streamId != null
                        && !streamId.equals(board.learner.streamId)) {
                    continue;
                }
                String status = OverviewAnalytics.blank(
                        board.learner.status) ? "Unknown"
                        : board.learner.status;
                if (!"all".equals(statusFilter)
                        && !statusFilter.equals(status)) continue;
                if (!"all".equals(genderFilter)
                        && !genderFilter.equals(board.learner.gender)) {
                    continue;
                }
                String cohort = OverviewAnalytics.blank(
                        board.learner.cohortYear) ? "Unspecified"
                        : board.learner.cohortYear;
                if (!"all".equals(cohortFilter)
                        && !cohortFilter.equals(cohort)) continue;
                if (incompleteOnly && board.coveragePercent >= 100) {
                    continue;
                }
                rows.add(board);
            }
            if ("name".equals(sort)) {
                Collections.sort(rows,
                        new Comparator<OverviewAnalytics.Board>() {
                            @Override public int compare(
                                    OverviewAnalytics.Board a,
                                    OverviewAnalytics.Board b) {
                                return String.valueOf(a.learner.name)
                                        .compareTo(String.valueOf(
                                                b.learner.name));
                            }
                        });
            } else if ("support".equals(sort)) {
                Collections.sort(rows,
                        new Comparator<OverviewAnalytics.Board>() {
                            @Override public int compare(
                                    OverviewAnalytics.Board a,
                                    OverviewAnalytics.Board b) {
                                return Double.compare(
                                        a.avgMean == null ? 101 : a.avgMean,
                                        b.avgMean == null ? 101 : b.avgMean);
                            }
                        });
            } else {
                Collections.sort(rows,
                        new Comparator<OverviewAnalytics.Board>() {
                            @Override public int compare(
                                    OverviewAnalytics.Board a,
                                    OverviewAnalytics.Board b) {
                                return Double.compare(
                                        b.avgMean == null ? -1 : b.avgMean,
                                        a.avgMean == null ? -1 : a.avgMean);
                            }
                        });
            }
            return rows;
        }

        private static boolean contains(String value, String query) {
            return value != null
                    && value.toLowerCase(Locale.US).contains(query);
        }

        private void changed() {
            renderFocus();
            renderCommandTools();
        }

        private void savePins() {
            if (context == null) return;
            context.getSharedPreferences("mukuyu-dashboard-pins-v1",
                    Context.MODE_PRIVATE).edit()
                    .putStringSet("pins", new HashSet<String>(pinned))
                    .apply();
        }

        // ---- command card tools ----

        private void renderCommandTools() {
            if (commandHost == null || context == null
                    || result == null) return;
            binding = true;
            commandHost.removeAllViews();
            LinearLayout buttons = new LinearLayout(context);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            PortalUi.topMargin(buttons, 16);
            Button refresh = PortalUi.smallPrimaryButton(context,
                    "Refresh data");
            refresh.setTextSize(12);
            refresh.setOnClickListener(view -> {
                if (refreshAction != null) refreshAction.run();
            });
            buttons.addView(refresh);
            Button export = PortalUi.downloadButton(context,
                    "Export filtered CSV", BrandTokens.DOWNLOAD_GREEN);
            export.setTextSize(12);
            export.setOnClickListener(view -> exportFocusCsv());
            LinearLayout.LayoutParams exportParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            exportParams.leftMargin = PortalUi.dp(context, 8);
            buttons.addView(export, exportParams);
            commandHost.addView(buttons);

            LinearLayout buttons2 = new LinearLayout(context);
            buttons2.setOrientation(LinearLayout.HORIZONTAL);
            PortalUi.topMargin(buttons2, 8);
            Button print = PortalUi.smallGhostButton(context,
                    "Print overview");
            print.setTextSize(12);
            print.setOnClickListener(view ->
                    printOverview(context, result, listener));
            buttons2.addView(print);
            Button snapshot = PortalUi.smallGhostButton(context,
                    snapshotSavedAt == null ? "Save snapshot"
                            : "Snapshot saved " + snapshotSavedAt);
            snapshot.setTextSize(12);
            snapshot.setOnClickListener(view -> saveSnapshot());
            LinearLayout.LayoutParams snapshotParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            snapshotParams.leftMargin = PortalUi.dp(context, 8);
            buttons2.addView(snapshot, snapshotParams);
            Button density = PortalUi.smallGhostButton(context,
                    compact ? "Compact rows \u2713" : "Comfortable rows");
            density.setTextSize(12);
            if (compact) {
                density.setBackground(PortalUi.rounded(
                        BrandTokens.withAlpha(BrandTokens.INFO, 26),
                        BrandTokens.INFO, PortalUi.RADIUS_LG, context));
                density.setTextColor(BrandTokens.INFO);
            }
            density.setOnClickListener(view -> {
                compact = !compact;
                changed();
            });
            LinearLayout.LayoutParams densityParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            densityParams.leftMargin = PortalUi.dp(context, 8);
            buttons2.addView(density, densityParams);
            commandHost.addView(buttons2);

            List<String> statuses = new ArrayList<String>();
            statuses.add("All statuses");
            if (result.statusOptions != null) {
                statuses.addAll(result.statusOptions);
            }
            commandHost.addView(filterSpinner("Record status", statuses,
                    "all".equals(statusFilter) ? 0
                            : statuses.indexOf(statusFilter),
                    position -> statusFilter = position == 0 ? "all"
                            : statuses.get(position)));
            List<String> genders = new ArrayList<String>();
            genders.add("All genders");
            genders.add("Boys");
            genders.add("Girls");
            commandHost.addView(filterSpinner("Gender", genders,
                    "MALE".equals(genderFilter) ? 1
                            : "FEMALE".equals(genderFilter) ? 2 : 0,
                    position -> genderFilter = position == 1 ? "MALE"
                            : position == 2 ? "FEMALE" : "all"));
            List<String> cohorts = new ArrayList<String>();
            cohorts.add("All cohorts");
            if (result.cohortOptions != null) {
                cohorts.addAll(result.cohortOptions);
            }
            commandHost.addView(filterSpinner("Cohort", cohorts,
                    "all".equals(cohortFilter) ? 0
                            : cohorts.indexOf(cohortFilter),
                    position -> cohortFilter = position == 0 ? "all"
                            : cohorts.get(position)));
            List<String> rowOptions = new ArrayList<String>();
            rowOptions.add("10 rows");
            rowOptions.add("20 rows");
            rowOptions.add("40 rows");
            rowOptions.add("All rows");
            commandHost.addView(filterSpinner("Rows to show", rowOptions,
                    maxRows == 10 ? 0 : maxRows == 20 ? 1
                            : maxRows < 0 ? 3 : 2,
                    position -> maxRows = position == 0 ? 10
                            : position == 1 ? 20
                            : position == 3 ? -1 : 40));

            LinearLayout chips = new LinearLayout(context);
            chips.setOrientation(LinearLayout.HORIZONTAL);
            chips.setGravity(Gravity.CENTER_VERTICAL);
            PortalUi.topMargin(chips, 8);
            Button incomplete = pillButton(context,
                    "Incomplete marks only"
                            + (incompleteOnly ? " \u2713" : ""));
            if (incompleteOnly) {
                incomplete.setBackground(PortalUi.rounded(
                        BrandTokens.withAlpha(BrandTokens.WARN, 26),
                        BrandTokens.WARN, 999, context));
                incomplete.setTextColor(BrandTokens.WARN);
            }
            incomplete.setOnClickListener(view -> {
                incompleteOnly = !incompleteOnly;
                changed();
            });
            chips.addView(incomplete);
            TextView pinnedLabel = PortalUi.chip(context,
                    "Pinned learners: " + pinned.size());
            LinearLayout.LayoutParams pinnedParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            pinnedParams.leftMargin = PortalUi.dp(context, 8);
            chips.addView(pinnedLabel, pinnedParams);
            Button clearPins = pillButton(context, "Clear pins");
            clearPins.setOnClickListener(view -> {
                pinned.clear();
                savePins();
                changed();
            });
            LinearLayout.LayoutParams clearParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            clearParams.leftMargin = PortalUi.dp(context, 8);
            chips.addView(clearPins, clearParams);
            commandHost.addView(chips);

            TextView matches = PortalUi.muted(context,
                    filteredRows().size() + " records match all filters");
            matches.setTextSize(12);
            PortalUi.topMargin(matches, 8);
            commandHost.addView(matches);
            binding = false;
        }

        private interface Pick {
            void pick(int position);
        }

        private LinearLayout filterSpinner(String label,
                List<String> options, int selected, final Pick pick) {
            LinearLayout block = new LinearLayout(context);
            block.setOrientation(LinearLayout.VERTICAL);
            PortalUi.topMargin(block, 8);
            block.addView(PortalUi.filterLabel(context, label));
            Spinner spinner = new Spinner(context);
            PortalUi.styleSpinner(spinner);
            PortalUi.topMargin(spinner, 4);
            spinner.setContentDescription(label);
            spinner.setAdapter(PortalUi.spinnerAdapter(context, options));
            if (selected >= 0 && selected < options.size()) {
                spinner.setSelection(selected);
            }
            spinner.setOnItemSelectedListener(
                    new AdapterView.OnItemSelectedListener() {
                        @Override public void onItemSelected(
                                AdapterView<?> parent, View view,
                                int position, long id) {
                            if (binding) return;
                            pick.pick(position);
                            changed();
                        }

                        @Override public void onNothingSelected(
                                AdapterView<?> parent) { }
                    });
            block.addView(spinner);
            return block;
        }

        private void saveSnapshot() {
            SimpleDateFormat format =
                    new SimpleDateFormat("HH:mm", Locale.UK);
            format.setTimeZone(TimeZone.getTimeZone("Africa/Nairobi"));
            snapshotSavedAt = format.format(new Date());
            context.getSharedPreferences("mukuyu-overview-snapshot",
                    Context.MODE_PRIVATE).edit()
                    .putString("savedAt", snapshotSavedAt)
                    .putString("statusFilter", statusFilter)
                    .putString("genderFilter", genderFilter)
                    .putString("cohortFilter", cohortFilter)
                    .putBoolean("incompleteOnly", incompleteOnly)
                    .putInt("maxRows", maxRows)
                    .putBoolean("compact", compact)
                    .apply();
            listener.showMessage("Overview snapshot saved on this device.");
            renderCommandTools();
        }

        private void exportFocusCsv() {
            String fileName = "mukuyu-overview-learners-"
                    + slug(result.yearLabel) + "-" + slug(result.termLabel)
                    + "-" + slug(result.gradeScopeLabel) + "-"
                    + slug(result.streamScopeLabel) + ".csv";
            exportCsv(context,
                    OverviewAnalytics.focusCsv(result, filteredRows()),
                    fileName, commandHost, listener);
            listener.showMessage("Filtered learner list exported.");
        }

        private static String slug(String value) {
            if (value == null) return "";
            return value.toLowerCase(Locale.US)
                    .replaceAll("[^a-z0-9]+", "-")
                    .replaceAll("^-|-$", "");
        }

        // ---- focus board ----

        private void renderFocus() {
            if (focusHost == null || context == null
                    || result == null) return;
            binding = true;
            focusHost.removeAllViews();
            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(PortalUi.rounded(BrandTokens.CARD,
                    BrandTokens.withAlpha(BrandTokens.INFO, 51),
                    PortalUi.RADIUS_2XL, context));
            card.setElevation(PortalUi.dp(context, 3));
            int pad = PortalUi.dp(context, 16);
            card.setPadding(pad, pad, pad, pad);
            PortalUi.topMargin(card, 24);
            card.addView(PortalUi.eyebrow(context, "LIVE DASHBOARD TOOL",
                    BrandTokens.INFO));
            TextView title = PortalUi.serifHeading(context,
                    "Learner focus board", 24);
            PortalUi.topMargin(title, 4);
            card.addView(title);
            TextView sub = PortalUi.muted(context,
                    "Search, filter and select a learner to inspect their "
                            + "current performance without leaving "
                            + "Performance.");
            PortalUi.topMargin(sub, 4);
            card.addView(sub);
            Button toggle = pillButton(context,
                    open ? "Hide focus board" : "Show focus board");
            toggle.setOnClickListener(view -> {
                open = !open;
                renderFocus();
            });
            PortalUi.topMargin(toggle, 12);
            card.addView(toggle);
            if (open) {
                renderFocusBody(card);
            }
            focusHost.addView(card);
            binding = false;
        }

        private void renderFocusBody(LinearLayout card) {
            TextView findLabel = PortalUi.filterLabel(context,
                    "Find learner");
            PortalUi.topMargin(findLabel, 16);
            card.addView(findLabel);
            EditText searchField = new EditText(context);
            searchField.setHint("Name, admission no. or cohort");
            searchField.setText(search);
            searchField.setSingleLine(true);
            searchField.setContentDescription("Find learner");
            PortalUi.styleInput(searchField);
            PortalUi.topMargin(searchField, 4);
            card.addView(searchField);

            List<String> gradeLabels = new ArrayList<String>();
            gradeLabels.add("All grades");
            final List<String> gradeIds = new ArrayList<String>();
            gradeIds.add(null);
            if (result.gradeOptions != null) {
                for (OverviewAnalytics.NamedRow grade
                        : result.gradeOptions) {
                    gradeLabels.add(grade.name);
                    gradeIds.add(grade.id);
                }
            }
            card.addView(filterSpinner("Grade", gradeLabels,
                    Math.max(0, gradeIds.indexOf(gradeId)),
                    position -> {
                        gradeId = gradeIds.get(position);
                        streamId = null;
                    }));
            List<String> streamLabels = new ArrayList<String>();
            streamLabels.add("All streams");
            final List<String> streamIds = new ArrayList<String>();
            streamIds.add(null);
            if (result.streamOptions != null) {
                for (OverviewAnalytics.NamedRow stream
                        : result.streamOptions) {
                    if (gradeId == null
                            || gradeId.equals(stream.gradeId)) {
                        streamLabels.add(stream.name);
                        streamIds.add(stream.id);
                    }
                }
            }
            card.addView(filterSpinner("Stream", streamLabels,
                    Math.max(0, streamIds.indexOf(streamId)),
                    position -> streamId = streamIds.get(position)));
            List<String> sortLabels = new ArrayList<String>();
            sortLabels.add("Highest mean");
            sortLabels.add("Needs support first");
            sortLabels.add("Name A\u2013Z");
            card.addView(filterSpinner("Sort by", sortLabels,
                    "support".equals(sort) ? 1
                            : "name".equals(sort) ? 2 : 0,
                    position -> sort = position == 1 ? "support"
                            : position == 2 ? "name" : "performance"));
            Button clear = PortalUi.smallGhostButton(context, "Clear");
            clear.setTextSize(12);
            clear.setOnClickListener(view -> {
                search = "";
                gradeId = null;
                streamId = null;
                sort = "performance";
                statusFilter = "all";
                genderFilter = "all";
                cohortFilter = "all";
                incompleteOnly = false;
                maxRows = 40;
                selectedId = null;
                changed();
            });
            PortalUi.topMargin(clear, 8);
            card.addView(clear);

            searchField.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s,
                        int start, int count, int after) { }

                @Override public void onTextChanged(CharSequence s,
                        int start, int before, int count) { }

                @Override public void afterTextChanged(Editable s) {
                    if (binding) return;
                    search = s.toString();
                    // Re-render rows only, keeping the field focused.
                    renderFocusRows(card);
                    renderCommandTools();
                }
            });

            LinearLayout rowsHost = new LinearLayout(context);
            rowsHost.setOrientation(LinearLayout.VERTICAL);
            rowsHost.setTag("focus-rows");
            card.addView(rowsHost);
            renderFocusRows(card);
        }

        private void renderFocusRows(LinearLayout card) {
            LinearLayout rowsHost = null;
            for (int i = 0; i < card.getChildCount(); i++) {
                View child = card.getChildAt(i);
                if ("focus-rows".equals(child.getTag())) {
                    rowsHost = (LinearLayout) child;
                }
            }
            if (rowsHost == null) return;
            rowsHost.removeAllViews();
            List<OverviewAnalytics.Board> rows = filteredRows();
            LinearLayout header = PortalUi.row(context);
            PortalUi.topMargin(header, 16);
            TextView count = PortalUi.muted(context, rows.size()
                    + " matching learner" + (rows.size() == 1 ? "" : "s"));
            count.setTextSize(12);
            count.setTypeface(PortalUi.sans(context, 600));
            count.setAllCaps(true);
            header.addView(count, PortalUi.weighted());
            TextView tap = PortalUi.muted(context, "Tap a row to inspect");
            tap.setTextSize(12);
            header.addView(tap);
            rowsHost.addView(header);

            OverviewAnalytics.Board selected = null;
            for (OverviewAnalytics.Board board : rows) {
                if (board.learner.id != null
                        && board.learner.id.equals(selectedId)) {
                    selected = board;
                }
            }
            if (selected == null && !rows.isEmpty()) selected = rows.get(0);

            int limit = maxRows < 0 ? rows.size()
                    : Math.min(maxRows, rows.size());
            for (int i = 0; i < limit; i++) {
                rowsHost.addView(focusRow(rows.get(i), i, selected, card));
            }
            if (rows.isEmpty()) {
                TextView empty = PortalUi.muted(context,
                        "No learners match these filters.");
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, PortalUi.dp(context, 24), 0,
                        PortalUi.dp(context, 24));
                rowsHost.addView(empty);
            }
            if (limit < rows.size()) {
                TextView showing = PortalUi.muted(context,
                        "Showing " + limit + " of " + rows.size()
                                + " matches. Increase rows or narrow the "
                                + "search.");
                showing.setTextSize(12);
                PortalUi.topMargin(showing, 8);
                rowsHost.addView(showing);
            }
            rowsHost.addView(selectedPanel(selected));
            if (!compareIds.isEmpty()) {
                rowsHost.addView(comparePanel(rows));
            }
        }

        private View focusRow(final OverviewAnalytics.Board board,
                int index, OverviewAnalytics.Board selected,
                final LinearLayout card) {
            boolean isSelected = selected != null
                    && board.learner.id != null
                    && board.learner.id.equals(selected.learner.id);
            LinearLayout row = PortalUi.row(context);
            row.setBackground(PortalUi.rounded(
                    isSelected
                            ? BrandTokens.withAlpha(BrandTokens.INFO, 26)
                            : BrandTokens.CARD,
                    isSelected ? BrandTokens.INFO : BrandTokens.LINE,
                    PortalUi.RADIUS_XL, context));
            int pad = PortalUi.dp(context, compact ? 8 : 12);
            row.setPadding(pad, pad, pad, pad);
            PortalUi.topMargin(row, 8);
            LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView name = PortalUi.bodySemibold(context,
                    "name".equals(sort) ? board.learner.name
                            : (index + 1) + ". " + board.learner.name);
            name.setTextColor(BrandTokens.NAVY);
            texts.addView(name);
            TextView meta = PortalUi.muted(context,
                    (board.gradeName == null ? "Grade" : board.gradeName)
                            + " \u00b7 " + (board.streamName == null
                                    ? "No stream" : board.streamName));
            meta.setTextSize(12);
            texts.addView(meta);
            row.addView(texts, PortalUi.weighted());
            boolean low = board.avgMean != null && board.avgMean < 41;
            TextView mean = PortalUi.chip(context,
                    OverviewAnalytics.fmt(board.avgMean),
                    BrandTokens.withAlpha(
                            low ? BrandTokens.BAD : BrandTokens.GOOD, 26),
                    low ? BrandTokens.BAD : BrandTokens.GOOD);
            row.addView(mean);
            Button pin = textButton(pinned.contains(board.learner.id)
                    ? "\u2605" : "\u2606");
            pin.setContentDescription(
                    (pinned.contains(board.learner.id) ? "Unpin "
                            : "Pin ") + board.learner.name);
            pin.setOnClickListener(view -> {
                if (pinned.contains(board.learner.id)) {
                    pinned.remove(board.learner.id);
                } else if (pinned.size() < 12) {
                    pinned.add(board.learner.id);
                }
                savePins();
                changed();
            });
            row.addView(pin);
            Button compare = textButton("\u21c4");
            compare.setContentDescription(
                    "Compare " + board.learner.name);
            if (compareIds.contains(board.learner.id)) {
                compare.setTextColor(BrandTokens.INFO);
            }
            compare.setOnClickListener(view -> {
                if (compareIds.contains(board.learner.id)) {
                    compareIds.remove(board.learner.id);
                } else if (compareIds.size() < 2) {
                    compareIds.add(board.learner.id);
                } else {
                    compareIds.remove(0);
                    compareIds.add(board.learner.id);
                }
                renderFocusRows(card);
            });
            row.addView(compare);
            row.setOnClickListener(view -> {
                selectedId = board.learner.id;
                renderFocusRows(card);
            });
            return row;
        }

        private Button textButton(String label) {
            Button button = new Button(context);
            button.setText(label);
            button.setAllCaps(false);
            button.setTextSize(12);
            button.setTextColor(BrandTokens.MUTED_IN_CARD);
            button.setBackgroundColor(0);
            button.setMinWidth(PortalUi.dp(context, 36));
            button.setMinHeight(PortalUi.dp(context, 36));
            button.setPadding(PortalUi.dp(context, 8), 0,
                    PortalUi.dp(context, 8), 0);
            return button;
        }

        private View selectedPanel(
                final OverviewAnalytics.Board selected) {
            LinearLayout panel = new LinearLayout(context);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setBackground(PortalUi.rounded(BrandTokens.CARD,
                    BrandTokens.LINE, PortalUi.RADIUS_XL, context));
            int pad = PortalUi.dp(context, 16);
            panel.setPadding(pad, pad, pad, pad);
            PortalUi.topMargin(panel, 16);
            if (selected == null) {
                panel.addView(PortalUi.muted(context,
                        "Select a learner to see their focus summary."));
                return panel;
            }
            panel.addView(PortalUi.eyebrow(context, "SELECTED LEARNER",
                    BrandTokens.INFO));
            LinearLayout header = PortalUi.row(context);
            TextView name = PortalUi.cardTitle(context,
                    selected.learner.name);
            header.addView(name, PortalUi.weighted());
            header.addView(PortalUi.chipInfo(context,
                    OverviewAnalytics.fmt(selected.avgMean)));
            PortalUi.topMargin(header, 4);
            panel.addView(header);
            TextView meta = PortalUi.muted(context,
                    (OverviewAnalytics.blank(
                            selected.learner.admissionNumber)
                            ? "No admission number"
                            : selected.learner.admissionNumber)
                            + " \u00b7 " + (selected.level == null
                                    ? "Result level pending"
                                    : selected.level));
            meta.setTextSize(12);
            panel.addView(meta);
            LinearLayout boxes = PortalUi.row(context);
            PortalUi.topMargin(boxes, 16);
            boxes.addView(miniBox("Position",
                    selected.position + " / " + selected.outOf),
                    tileParams(context, true));
            boxes.addView(miniBox("Mark coverage",
                    selected.coveragePercent + "%"),
                    tileParams(context, false));
            panel.addView(boxes);
            String[] extremes = extremesOf(selected);
            TextView strongest = PortalUi.body(context, "");
            strongest.setText(boldPrefix(context, "Strongest: ",
                    extremes[0]));
            PortalUi.topMargin(strongest, 16);
            panel.addView(strongest);
            TextView focusNext = PortalUi.body(context, "");
            focusNext.setText(boldPrefix(context, "Focus next: ",
                    extremes[1]));
            PortalUi.topMargin(focusNext, 8);
            panel.addView(focusNext);
            LinearLayout actions = new LinearLayout(context);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            PortalUi.topMargin(actions, 16);
            Button copy = pillButton(context, "Copy summary");
            copy.setOnClickListener(view -> copySummary(selected));
            actions.addView(copy);
            Button performance = pillButton(context, "View performance");
            performance.setOnClickListener(view ->
                    listener.scrollToSection("performance"));
            LinearLayout.LayoutParams perfParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            perfParams.leftMargin = PortalUi.dp(context, 8);
            actions.addView(performance, perfParams);
            Button quality = pillButton(context, "View data quality");
            quality.setOnClickListener(view ->
                    listener.scrollToSection("quality"));
            LinearLayout.LayoutParams qualityParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            qualityParams.leftMargin = PortalUi.dp(context, 8);
            actions.addView(quality, qualityParams);
            panel.addView(actions);
            return panel;
        }

        private LinearLayout miniBox(String label, String value) {
            LinearLayout box = new LinearLayout(context);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackground(PortalUi.rounded(BrandTokens.CARD,
                    BrandTokens.LINE, PortalUi.RADIUS_LG, context));
            int pad = PortalUi.dp(context, 8);
            box.setPadding(pad, pad, pad, pad);
            TextView labelView = PortalUi.muted(context, label);
            labelView.setTextSize(12);
            box.addView(labelView);
            TextView valueView = PortalUi.bodySemibold(context, value);
            valueView.setTextColor(BrandTokens.NAVY);
            box.addView(valueView);
            return box;
        }

        private String[] extremesOf(OverviewAnalytics.Board board) {
            // Strongest/weakest subject averages from the board cells.
            String strongest = "Not enough marks";
            String weakest = "Complete more marks";
            Double strongestAvg = null;
            Double weakestAvg = null;
            for (java.util.Map.Entry<String, Double> entry
                    : board.subjectAvgs.entrySet()) {
                if (entry.getValue() == null) continue;
                String subjectName = subjectName(entry.getKey());
                if (strongestAvg == null
                        || entry.getValue() > strongestAvg) {
                    strongestAvg = entry.getValue();
                    strongest = subjectName + " \u00b7 "
                            + OverviewAnalytics.fmt(strongestAvg);
                }
                if (weakestAvg == null || entry.getValue() < weakestAvg) {
                    weakestAvg = entry.getValue();
                    weakest = subjectName + " \u00b7 "
                            + OverviewAnalytics.fmt(weakestAvg);
                }
            }
            return new String[]{strongest, weakest};
        }

        private String subjectName(String subjectId) {
            if (result.focusSubjectMeans != null) {
                for (ParityAnalytics.GroupMean mean
                        : result.focusSubjectMeans) {
                    if (subjectId != null
                            && subjectId.equals(mean.key)) {
                        return mean.label;
                    }
                }
            }
            return "Subject";
        }

        private void copySummary(OverviewAnalytics.Board selected) {
            String summary = selected.learner.name + " \u00b7 "
                    + (selected.gradeName == null ? "Grade"
                            : selected.gradeName)
                    + " \u00b7 " + (selected.streamName == null
                            ? "No stream" : selected.streamName)
                    + " \u00b7 " + result.termLabel + " "
                    + result.yearLabel + " \u00b7 mean "
                    + OverviewAnalytics.fmt(selected.avgMean)
                    + " \u00b7 position " + selected.position + "/"
                    + selected.outOf + " \u00b7 coverage "
                    + selected.coveragePercent + "%";
            ClipboardManager clipboard = (ClipboardManager) context
                    .getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(
                        ClipData.newPlainText("Learner summary", summary));
                listener.showMessage("Learner summary copied.");
            } else {
                listener.showMessage("Copy is unavailable on this device.");
            }
        }

        private View comparePanel(List<OverviewAnalytics.Board> rows) {
            LinearLayout panel = new LinearLayout(context);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setBackground(PortalUi.rounded(
                    BrandTokens.withAlpha(BrandTokens.INFO, 13),
                    BrandTokens.withAlpha(BrandTokens.INFO, 51),
                    PortalUi.RADIUS_XL, context));
            int pad = PortalUi.dp(context, 16);
            panel.setPadding(pad, pad, pad, pad);
            PortalUi.topMargin(panel, 16);
            panel.addView(PortalUi.eyebrow(context,
                    "SIDE-BY-SIDE COMPARISON", BrandTokens.INFO));
            TextView sub = PortalUi.muted(context,
                    "Select up to two learner rows using \u21c4.");
            PortalUi.topMargin(sub, 4);
            panel.addView(sub);
            Button clear = pillButton(context, "Clear comparison");
            clear.setOnClickListener(view -> {
                compareIds.clear();
                renderFocus();
            });
            PortalUi.topMargin(clear, 8);
            panel.addView(clear);
            for (String id : compareIds) {
                for (OverviewAnalytics.Board board : rows) {
                    if (!id.equals(board.learner.id)) continue;
                    LinearLayout card = new LinearLayout(context);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setBackground(PortalUi.rounded(BrandTokens.CARD,
                            BrandTokens.LINE, PortalUi.RADIUS_LG,
                            context));
                    int cardPad = PortalUi.dp(context, 12);
                    card.setPadding(cardPad, cardPad, cardPad, cardPad);
                    PortalUi.topMargin(card, 8);
                    card.addView(PortalUi.bodySemibold(context,
                            board.learner.name));
                    LinearLayout stats = PortalUi.row(context);
                    PortalUi.topMargin(stats, 8);
                    stats.addView(compareStat(
                            OverviewAnalytics.fmt(board.avgMean), "Mean",
                            BrandTokens.INFO), PortalUi.weighted());
                    stats.addView(compareStat(
                            Integer.toString(board.position), "Position",
                            BrandTokens.NAVY), PortalUi.weighted());
                    stats.addView(compareStat(
                            board.coveragePercent + "%", "Coverage",
                            BrandTokens.NAVY), PortalUi.weighted());
                    card.addView(stats);
                    panel.addView(card);
                }
            }
            return panel;
        }

        private LinearLayout compareStat(String value, String label,
                                         int colour) {
            LinearLayout stat = new LinearLayout(context);
            stat.setOrientation(LinearLayout.VERTICAL);
            stat.setGravity(Gravity.CENTER);
            TextView valueView = PortalUi.bodySemibold(context, value);
            valueView.setTextSize(18);
            valueView.setTextColor(colour);
            valueView.setGravity(Gravity.CENTER);
            stat.addView(valueView);
            TextView labelView = PortalUi.muted(context, label);
            labelView.setTextSize(12);
            labelView.setGravity(Gravity.CENTER);
            stat.addView(labelView);
            return stat;
        }
    }
}
