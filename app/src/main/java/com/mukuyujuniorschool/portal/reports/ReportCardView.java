package com.mukuyujuniorschool.portal.reports;

import android.content.Context;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;

/**
 * Native report-card screen: explicit period selection (year, term and
 * exams start unselected - there is no "latest" default), grade/stream
 * and learner selection, then preview/open/share/print/save actions
 * once a PDF exists. The view owns only widgets; the host Activity
 * supplies option lists, runs generation off the main thread, handles
 * the SAF picker result and the legacy storage permission, and routes
 * here only when ReportFlags is on. Inert until shell wiring.
 */
public final class ReportCardView extends ScrollView {
    public static final class Option {
        public final String id;
        public final String label;
        public Option(String id, String label) { this.id = id; this.label = label; }
        @Override public String toString() { return label; }
    }

    public interface Listener {
        void onGenerateIndividual(ReportPeriod period, String learnerId);
        void onGenerateWholeClass(ReportPeriod period, String gradeId, String streamId);
        void onPreview();
        void onOpen();
        void onShare();
        void onPrint();
        void onSaveToDownloads();
        void onSaveAs();
    }

    private final TextView message;
    private final Spinner yearSpinner;
    private final Spinner termSpinner;
    private final Spinner gradeSpinner;
    private final Spinner streamSpinner;
    private final Spinner learnerSpinner;
    private final LinearLayout examColumn;
    private final List<Option> years = new ArrayList<Option>();
    private final List<Option> terms = new ArrayList<Option>();
    private final List<Option> grades = new ArrayList<Option>();
    private final List<Option> streams = new ArrayList<Option>();
    private final List<Option> learners = new ArrayList<Option>();
    private final List<Option> allLearners = new ArrayList<Option>();
    private final List<Option> exams = new ArrayList<Option>();
    private final List<CheckBox> examBoxes = new ArrayList<CheckBox>();
    private final LinearLayout actionsColumn;
    private Listener listener;

    public ReportCardView(Context context) {
        super(context);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(16), dp(24), dp(16), dp(24));
        TextView heading = PortalUi.serifHeading(context, "Report cards", 30);
        column.addView(heading);
        TextView sub = PortalUi.muted(context,
                "Print the year and term you choose. Each card carries "
                        + "the school logo and a QR code that opens that "
                        + "learner's report.");
        PortalUi.topMargin(sub, 6);
        column.addView(sub);
        message = PortalUi.muted(context, "");
        PortalUi.topMargin(message, 6);
        column.addView(message);

        // Portal order: download-options card (period + exams +
        // download buttons), then Grade/Stream/learner selects.
        LinearLayout optionsCard = PortalUi.card(context);
        PortalUi.topMargin(optionsCard, 16);
        optionsCard.addView(PortalUi.cardTitle(context,
                "Report-card download options"));
        column.addView(optionsCard);
        yearSpinner = addSpinner(optionsCard, "Academic year");
        termSpinner = addSpinner(optionsCard, "Term");
        TextView examLabel = PortalUi.filterLabel(context,
                "Exams to include");
        PortalUi.topMargin(examLabel, 12);
        optionsCard.addView(examLabel);
        examColumn = new LinearLayout(context);
        examColumn.setOrientation(LinearLayout.VERTICAL);
        optionsCard.addView(examColumn);

        // Portal download colours: blue single PDF, rose whole set.
        Button individual = PortalUi.downloadButton(context,
                "Download this PDF", BrandTokens.DOWNLOAD_BLUE);
        optionsCard.addView(individual);
        individual.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                ReportPeriod period = selectedPeriod();
                Option learner = selected(learners, learnerSpinner);
                if (period == null) return;
                if (learner == null) {
                    showMessage("Choose a learner for the individual report.");
                    return;
                }
                if (listener != null) {
                    listener.onGenerateIndividual(period, learner.id);
                }
            }
        });
        Button wholeClass = PortalUi.downloadButton(context,
                "Download all, best to lowest",
                BrandTokens.DOWNLOAD_ROSE);
        optionsCard.addView(wholeClass);
        wholeClass.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                ReportPeriod period = selectedPeriod();
                Option grade = selected(grades, gradeSpinner);
                Option stream = selected(streams, streamSpinner);
                if (period == null) return;
                if (grade == null || stream == null) {
                    showMessage("Choose a grade and stream for the class report.");
                    return;
                }
                if (listener != null) {
                    listener.onGenerateWholeClass(period, grade.id, stream.id);
                }
            }
        });

        gradeSpinner = addSpinner(column, "Grade");
        streamSpinner = addSpinner(column, "Stream");
        // Portal report search: filter the learner list by name.
        TextView searchLabel = PortalUi.filterLabel(context,
                "Search learner");
        PortalUi.topMargin(searchLabel, 12);
        column.addView(searchLabel);
        final EditText learnerSearch = new EditText(context);
        learnerSearch.setHint("Type a learner name");
        learnerSearch.setSingleLine(true);
        PortalUi.styleInput(learnerSearch);
        PortalUi.topMargin(learnerSearch, 4);
        column.addView(learnerSearch);
        learnerSpinner = addSpinner(column, "Learner (individual report)");
        learnerSearch.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence t, int a,
                    int b, int c) { }
            @Override public void onTextChanged(CharSequence t, int a,
                    int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable t) {
                String query = t.toString().trim().toLowerCase(
                        java.util.Locale.UK);
                List<Option> filtered = new ArrayList<Option>();
                for (Option option : allLearners) {
                    if (query.isEmpty() || option.label.toLowerCase(
                            java.util.Locale.UK).contains(query)) {
                        filtered.add(option);
                    }
                }
                fill(learners, learnerSpinner, "Select learner", filtered);
                if (!query.isEmpty() && filtered.size() == 1) {
                    learnerSpinner.setSelection(1);
                }
            }
        });

        actionsColumn = new LinearLayout(context);
        actionsColumn.setOrientation(LinearLayout.VERTICAL);
        actionsColumn.setVisibility(View.GONE);
        column.addView(actionsColumn);
        addAction(actionsColumn, "Preview", new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) listener.onPreview();
            }
        });
        addAction(actionsColumn, "Open in PDF viewer", new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) listener.onOpen();
            }
        });
        addAction(actionsColumn, "Share", new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) listener.onShare();
            }
        });
        addAction(actionsColumn, "Print", new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) listener.onPrint();
            }
        });
        addAction(actionsColumn, "Save to Downloads", new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) listener.onSaveToDownloads();
            }
        });
        addAction(actionsColumn, "Save as…", new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) listener.onSaveAs();
            }
        });

        addView(column);
    }

    public void setListener(Listener listener) { this.listener = listener; }

    public void showMessage(String text) { message.setText(text == null ? "" : text); }

    /** Show preview/open/share/print/save once a PDF has been generated. */
    public void setReportReady(boolean ready) {
        actionsColumn.setVisibility(ready ? View.VISIBLE : View.GONE);
    }

    public void setYears(List<Option> options) {
        fill(years, yearSpinner, "Select academic year", options);
    }

    public void setTerms(List<Option> options) {
        fill(terms, termSpinner, "Select term", options);
    }

    public void setGrades(List<Option> options) {
        fill(grades, gradeSpinner, "Select grade", options);
    }

    public void setStreams(List<Option> options) {
        fill(streams, streamSpinner, "Select stream", options);
    }

    public void setLearners(List<Option> options) {
        allLearners.clear();
        if (options != null) allLearners.addAll(options);
        fill(learners, learnerSpinner, "Select learner", options);
    }

    public void setExams(List<Option> options) {
        exams.clear();
        examBoxes.clear();
        examColumn.removeAllViews();
        if (options != null) exams.addAll(options);
        for (Option exam : exams) {
            CheckBox box = new CheckBox(getContext());
            box.setTextSize(14);
            box.setTextColor(BrandTokens.INK);
            box.setTypeface(PortalUi.sans(getContext(), 400));
            box.setText(exam.label);
            box.setMinHeight(dp(48));
            box.setContentDescription("Include " + exam.label + " in the report");
            examColumn.addView(box);
            examBoxes.add(box);
        }
        if (exams.isEmpty()) {
            TextView empty = PortalUi.muted(getContext(),
                    "No exams are saved on this device yet. Sync first.");
            examColumn.addView(empty);
        }
    }

    /** Null (with a message shown) until year, term and an exam are chosen. */
    public ReportPeriod selectedPeriod() {
        Option year = selected(years, yearSpinner);
        Option term = selected(terms, termSpinner);
        if (year == null || term == null) {
            showMessage("Choose the academic year and term for the report. "
                    + "No period is selected automatically.");
            return null;
        }
        List<String> examIds = new ArrayList<String>();
        for (int i = 0; i < exams.size(); i++) {
            if (examBoxes.get(i).isChecked()) examIds.add(exams.get(i).id);
        }
        if (examIds.isEmpty()) {
            showMessage("Tick at least one exam to include in the report.");
            return null;
        }
        return new ReportPeriod(year.id, term.id, examIds);
    }

    private Spinner addSpinner(LinearLayout column, String label) {
        TextView text = PortalUi.filterLabel(getContext(), label);
        PortalUi.topMargin(text, 12);
        column.addView(text);
        Spinner spinner = new Spinner(getContext());
        PortalUi.styleSpinner(spinner);
        PortalUi.topMargin(spinner, 4);
        spinner.setContentDescription(label);
        column.addView(spinner);
        return spinner;
    }

    private Button button(LinearLayout column, String text) {
        Button button = PortalUi.secondaryButton(getContext(), text);
        column.addView(button);
        return button;
    }

    private Button primaryButton(LinearLayout column, String text) {
        Button button = PortalUi.primaryButton(getContext(), text);
        column.addView(button);
        return button;
    }

    private void addAction(LinearLayout column, String text,
                           OnClickListener listener) {
        Button button = button(column, text);
        button.setOnClickListener(listener);
    }

    private void fill(List<Option> target, Spinner spinner, String placeholder,
                      List<Option> options) {
        target.clear();
        List<Option> display = new ArrayList<Option>();
        display.add(new Option(null, placeholder));
        if (options != null) {
            target.addAll(options);
            display.addAll(options);
        }
        spinner.setAdapter(PortalUi.spinnerAdapter(getContext(), display));
        spinner.setSelection(0);
    }

    private Option selected(List<Option> options, Spinner spinner) {
        int index = spinner.getSelectedItemPosition();
        // Index 0 is the placeholder; real options follow it.
        if (index <= 0 || index - 1 >= options.size()) return null;
        return options.get(index - 1);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
