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
        void onGenerateWholeClass(ReportPeriod period, String gradeId,
                                  String streamId, ReportOrder order);
        /** In-app sheet preview from local data; no file written. */
        void onPreviewIndividual(ReportPeriod period, String learnerId);
        void onPreviewWholeClass(ReportPeriod period, String gradeId,
                                 String streamId, ReportOrder order);
        /** Learner search against the local database (name/admission). */
        void onLearnerSearch(String query);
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
    private final Spinner orderSpinner;
    private final LinearLayout previewCard;
    private final ReportSheetPreviewView sheetPreview;
    private final TextView previewPageLabel;
    private final TextView previewNote;
    private final Button previewPrevious;
    private final Button previewNext;
    private final Button previewZoom;
    private Listener listener;
    private boolean binding;
    private String currentSearch = "";

    public ReportCardView(Context context) {
        super(context);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(16), dp(24), dp(16), dp(24));
        TextView heading = PortalUi.serifHeading(context, "Report cards", 30);
        column.addView(heading);
        TextView sub = PortalUi.muted(context,
                "Preview or print the year and term you choose, from "
                        + "records on this device. Each card carries the "
                        + "school logo; QR report links are not available "
                        + "offline yet.");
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

        TextView orderLabel = PortalUi.filterLabel(context,
                "Class set order");
        PortalUi.topMargin(orderLabel, 12);
        optionsCard.addView(orderLabel);
        orderSpinner = new Spinner(context);
        PortalUi.styleSpinner(orderSpinner);
        PortalUi.topMargin(orderSpinner, 4);
        orderSpinner.setContentDescription("Class set order");
        List<Option> orderOptions = new ArrayList<Option>();
        for (ReportOrder order : ReportOrder.values()) {
            orderOptions.add(new Option(order.name(), order.label));
        }
        orderSpinner.setAdapter(
                PortalUi.spinnerAdapter(context, orderOptions));
        orderSpinner.setSelection(0);
        optionsCard.addView(orderSpinner);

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
        final Button wholeClass = PortalUi.downloadButton(context,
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
                    listener.onGenerateWholeClass(period, grade.id,
                            stream.id, selectedOrder());
                }
            }
        });

        Button previewIndividual = PortalUi.secondaryButton(context,
                "Preview this sheet");
        optionsCard.addView(previewIndividual);
        previewIndividual.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                ReportPeriod period = selectedPeriod();
                Option learner = selected(learners, learnerSpinner);
                if (period == null) return;
                if (learner == null) {
                    showMessage("Choose a learner to preview the sheet.");
                    return;
                }
                if (listener != null) {
                    listener.onPreviewIndividual(period, learner.id);
                }
            }
        });
        Button previewClass = PortalUi.secondaryButton(context,
                "Preview class set");
        optionsCard.addView(previewClass);
        previewClass.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                ReportPeriod period = selectedPeriod();
                Option grade = selected(grades, gradeSpinner);
                Option stream = selected(streams, streamSpinner);
                if (period == null) return;
                if (grade == null || stream == null) {
                    showMessage("Choose a grade and stream to preview "
                            + "the class set.");
                    return;
                }
                if (listener != null) {
                    listener.onPreviewWholeClass(period, grade.id,
                            stream.id, selectedOrder());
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
                currentSearch = t.toString().trim();
                String query = currentSearch.toLowerCase(
                        java.util.Locale.UK);
                invalidateStale();
                // Local filter is instant; the module also searches
                // the database so learners beyond the first page
                // loaded are still findable by name/admission.
                if (listener != null) {
                    listener.onLearnerSearch(currentSearch);
                }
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

        previewCard = PortalUi.card(context);
        PortalUi.topMargin(previewCard, 16);
        previewCard.setVisibility(View.GONE);
        previewCard.addView(PortalUi.cardTitle(context, "Sheet preview"));
        previewPageLabel = PortalUi.muted(context, "");
        PortalUi.topMargin(previewPageLabel, 4);
        previewCard.addView(previewPageLabel);
        sheetPreview = new ReportSheetPreviewView(context);
        LinearLayout.LayoutParams sheetParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        sheetParams.topMargin = dp(10);
        previewCard.addView(sheetPreview, sheetParams);
        LinearLayout previewNav = PortalUi.row(context);
        PortalUi.topMargin(previewNav, 10);
        previewPrevious = PortalUi.secondaryButton(context, "Previous");
        previewPrevious.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                sheetPreview.showPage(sheetPreview.pageIndex() - 1);
                refreshPreviewNav();
            }
        });
        LinearLayout.LayoutParams prevParams = PortalUi.weighted();
        prevParams.topMargin = 0;
        previewNav.addView(previewPrevious, prevParams);
        previewNext = PortalUi.secondaryButton(context, "Next");
        previewNext.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                sheetPreview.showPage(sheetPreview.pageIndex() + 1);
                refreshPreviewNav();
            }
        });
        LinearLayout.LayoutParams nextParams = PortalUi.weighted();
        nextParams.topMargin = 0;
        nextParams.leftMargin = dp(8);
        previewNav.addView(previewNext, nextParams);
        previewCard.addView(previewNav);
        previewZoom = PortalUi.secondaryButton(context, "Zoom in");
        previewZoom.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                previewZoom.setText(sheetPreview.cycleZoom());
            }
        });
        previewCard.addView(previewZoom);
        previewNote = PortalUi.muted(context, "");
        PortalUi.topMargin(previewNote, 8);
        previewCard.addView(previewNote);
        column.addView(previewCard);

        actionsColumn = new LinearLayout(context);
        actionsColumn.setOrientation(LinearLayout.VERTICAL);
        actionsColumn.setVisibility(View.GONE);
        column.addView(actionsColumn);
        addAction(actionsColumn, "Preview generated PDF", new OnClickListener() {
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
        wireInvalidation(wholeClass);
    }

    /** Changing any selection makes a shown preview/PDF stale. */
    private void wireInvalidation(final Button wholeClass) {
        android.widget.AdapterView.OnItemSelectedListener listener =
                new android.widget.AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(
                            android.widget.AdapterView<?> parent, View view,
                            int position, long id) {
                        if (binding) return;
                        wholeClass.setText("Download all, "
                                + selectedOrder().label.toLowerCase(
                                        java.util.Locale.UK));
                        invalidateStale();
                    }
                    @Override public void onNothingSelected(
                            android.widget.AdapterView<?> parent) { }
                };
        yearSpinner.setOnItemSelectedListener(listener);
        termSpinner.setOnItemSelectedListener(listener);
        gradeSpinner.setOnItemSelectedListener(listener);
        streamSpinner.setOnItemSelectedListener(listener);
        learnerSpinner.setOnItemSelectedListener(listener);
        orderSpinner.setOnItemSelectedListener(listener);
    }

    private void invalidateStale() {
        if (previewCard.getVisibility() == View.VISIBLE) {
            previewCard.setVisibility(View.GONE);
            sheetPreview.clear();
        }
        setReportReady(false);
    }

    public ReportOrder selectedOrder() {
        int index = orderSpinner.getSelectedItemPosition();
        ReportOrder[] orders = ReportOrder.values();
        return index < 0 || index >= orders.length
                ? ReportOrder.BEST_TO_LOWEST : orders[index];
    }

    /** Show the in-app sheet preview (same data/spec as the PDF). */
    public void showSheetPreview(ReportRepository.Bundle bundle,
                                 android.graphics.Bitmap logo,
                                 String note) {
        if (bundle == null || bundle.toRender.isEmpty()) {
            previewCard.setVisibility(View.GONE);
            showMessage("No report data on this device to preview. "
                    + "Sync first, then try again.");
            return;
        }
        sheetPreview.show(bundle, logo);
        previewZoom.setText(sheetPreview.zoomLabel());
        previewNote.setText(note == null ? "" : note);
        previewCard.setVisibility(View.VISIBLE);
        refreshPreviewNav();
    }

    private void refreshPreviewNav() {
        int count = sheetPreview.pageCount();
        previewPageLabel.setText(count == 0 ? ""
                : "Page " + (sheetPreview.pageIndex() + 1)
                        + " of " + count
                        + ". This is the sheet that will download.");
        previewPrevious.setEnabled(sheetPreview.hasPrevious());
        previewNext.setEnabled(sheetPreview.hasNext());
    }

    /**
     * Database search results for {@code query}; ignored if the
     * search box has moved on, so a slow result cannot replace a
     * newer one.
     */
    public void applyLearnerSearch(String query, List<Option> options) {
        if (query == null || !query.trim().equals(currentSearch)) return;
        allLearners.clear();
        if (options != null) allLearners.addAll(options);
        binding = true;
        fill(learners, learnerSpinner, "Select learner", options);
        binding = false;
        if (!currentSearch.isEmpty() && options != null
                && options.size() == 1) {
            binding = true;
            learnerSpinner.setSelection(1);
            binding = false;
        }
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
            box.setOnCheckedChangeListener(
                    new android.widget.CompoundButton
                            .OnCheckedChangeListener() {
                        @Override public void onCheckedChanged(
                                android.widget.CompoundButton button,
                                boolean checked) {
                            if (!binding) invalidateStale();
                        }
                    });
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
        boolean wasBinding = binding;
        binding = true;
        spinner.setAdapter(PortalUi.spinnerAdapter(getContext(), display));
        spinner.setSelection(0);
        binding = wasBinding;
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
