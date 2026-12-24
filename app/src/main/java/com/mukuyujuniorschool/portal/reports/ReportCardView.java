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
 * Native report-card screen: period selection preselected to the
 * latest year/term with recorded marks (all exams ticked, changeable),
 * grade/stream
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
        /** Owning grade for stream options; null when not applicable. */
        public final String gradeId;
        public Option(String id, String label) { this(id, label, null); }
        public Option(String id, String label, String gradeId) {
            this.id = id; this.label = label; this.gradeId = gradeId;
        }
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
        /**
         * Any selection/input that a preview or generated PDF was
         * built from changed: the host must drop its preview bundle
         * and generated file (and ignore in-flight results) so a
         * stale sheet can never be shared/printed/downloaded.
         */
        void onSelectionChanged();
        void onPreview();
        /** Share/print/download the sheet currently previewed
         *  (generates its PDF first, then the file action). */
        void onPreviewShare();
        void onPreviewPrint();
        void onPreviewDownload();
        /** Load saved attendance for exact selection. */
        void onLoadAttendance(String learnerId, String yearId,
                              String termId);
        /** Portal Attendance and conduct editor save (offline). */
        void onSaveAttendance(String learnerId, String yearId,
                              String termId, Integer daysPresent,
                              Integer daysExpected, String conduct,
                              String comment);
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
    private final List<Option> allStreams = new ArrayList<Option>();
    private final List<Option> orderOptions = new ArrayList<Option>();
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
    private final TextView selectionSummary;
    private final EditText daysPresentField;
    private final EditText daysExpectedField;
    private final Spinner conductSpinner;
    private final EditText commentField;
    private final Button saveAttendanceButton;
    private final List<Option> conductOptions =
            new ArrayList<Option>();
    private String attendanceKey;
    private boolean attendanceLoaded;
    private boolean reportReady;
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
                "Print the year and term you choose. Each card carries "
                        + "the school logo.");
        PortalUi.topMargin(sub, 6);
        column.addView(sub);
        TextView qrNote = PortalUi.muted(context,
                "From records on this device. QR report links are not "
                        + "available offline yet, so no QR box is shown "
                        + "on the offline sheet.");
        qrNote.setTextSize(12);
        PortalUi.topMargin(qrNote, 4);
        column.addView(qrNote);
        message = PortalUi.muted(context, "");
        PortalUi.topMargin(message, 6);
        column.addView(message);

        // Selects (year/term, search, grade/stream/order/learner)
        // sit above the download-options card added further below,
        // so a download is never tapped before its selection is
        // visible on screen.
        yearSpinner = addSpinner(column, "Academic year");
        termSpinner = addSpinner(column, "Term");
        LinearLayout optionsCard = PortalUi.card(context);
        PortalUi.topMargin(optionsCard, 16);
        optionsCard.addView(PortalUi.cardTitle(context,
                "Report-card download options"));
        TextView optionsSub = PortalUi.muted(context,
                "The academic year follows the selector above. Your "
                        + "current single-term report remains the "
                        + "default.");
        PortalUi.topMargin(optionsSub, 6);
        optionsCard.addView(optionsSub);
        TextView examLabel = PortalUi.filterLabel(context,
                "Exams to include");
        PortalUi.topMargin(examLabel, 12);
        optionsCard.addView(examLabel);
        examColumn = new LinearLayout(context);
        examColumn.setOrientation(LinearLayout.VERTICAL);
        optionsCard.addView(examColumn);

        selectionSummary = PortalUi.bodySemibold(context,
                "Export selection: Current selected term");
        selectionSummary.setTextColor(BrandTokens.NAVY);
        PortalUi.topMargin(selectionSummary, 12);
        optionsCard.addView(selectionSummary);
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
                if (grade == null || stream == null || grade.id == null
                        || grade.id.trim().isEmpty() || stream.id == null
                        || stream.id.trim().isEmpty()) {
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
                if (grade == null || stream == null || grade.id == null
                        || grade.id.trim().isEmpty() || stream.id == null
                        || stream.id.trim().isEmpty()) {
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

        // Portal search, then Grade / Stream / order / learner.
        final EditText learnerSearch = new EditText(context);
        learnerSearch.setHint(
                "Find a learner by name or admission number");
        learnerSearch.setSingleLine(true);
        learnerSearch.setContentDescription(
                "Find a learner by name or admission number");
        PortalUi.styleInput(learnerSearch);
        PortalUi.topMargin(learnerSearch, 16);
        column.addView(learnerSearch);
        gradeSpinner = addSpinner(column, "Grade");
        streamSpinner = addSpinner(column, "Stream");
        TextView orderLabel = PortalUi.filterLabel(context,
                "Order");
        PortalUi.topMargin(orderLabel, 12);
        column.addView(orderLabel);
        orderSpinner = new Spinner(context);
        PortalUi.styleSpinner(orderSpinner);
        PortalUi.topMargin(orderSpinner, 4);
        orderSpinner.setContentDescription("Order");
        for (ReportOrder order : ReportOrder.values()) {
            orderOptions.add(new Option(order.name(), order.label));
        }
        orderSpinner.setAdapter(
                PortalUi.spinnerAdapter(context, orderOptions));
        orderSpinner.setSelection(0);
        column.addView(orderSpinner);

        learnerSpinner = addSpinner(column, "Learner");
        column.addView(optionsCard);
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
        previewZoom = PortalUi.secondaryButton(context,
                sheetPreview.zoomLabel());
        previewZoom.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                previewZoom.setText(sheetPreview.cycleZoom());
            }
        });
        sheetPreview.setOnZoomChangedListener(
                new ReportSheetPreviewView.OnZoomChangedListener() {
                    @Override public void onZoomChanged(String label) {
                        previewZoom.setText(label);
                    }
                });
        previewCard.addView(previewZoom);
        // Share/Print/Download for the sheet being previewed, in
        // the preview card itself (the module generates this
        // bundle's PDF, then runs the file action).
        LinearLayout previewActions = PortalUi.row(context);
        PortalUi.topMargin(previewActions, 10);
        Button previewShare = PortalUi.secondaryButton(context, "Share");
        previewShare.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) listener.onPreviewShare();
            }
        });
        LinearLayout.LayoutParams shareParams = PortalUi.weighted();
        shareParams.topMargin = 0;
        previewActions.addView(previewShare, shareParams);
        Button previewPrint = PortalUi.secondaryButton(context, "Print");
        previewPrint.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) listener.onPreviewPrint();
            }
        });
        LinearLayout.LayoutParams printParams = PortalUi.weighted();
        printParams.topMargin = 0;
        printParams.leftMargin = dp(8);
        previewActions.addView(previewPrint, printParams);
        Button previewDownload = PortalUi.secondaryButton(context,
                "Download");
        previewDownload.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) listener.onPreviewDownload();
            }
        });
        LinearLayout.LayoutParams downloadParams = PortalUi.weighted();
        downloadParams.topMargin = 0;
        downloadParams.leftMargin = dp(8);
        previewActions.addView(previewDownload, downloadParams);
        previewCard.addView(previewActions);
        previewNote = PortalUi.muted(context, "");
        PortalUi.topMargin(previewNote, 8);
        previewCard.addView(previewNote);
        column.addView(previewCard);

        // Portal KJSEA pathway card: estimates are automatic; the
        // official-values editor needs data that is not synced.
        LinearLayout pathwayCard = PortalUi.card(context);
        PortalUi.topMargin(pathwayCard, 16);
        column.addView(pathwayCard);
        pathwayCard.addView(PortalUi.cardTitle(context,
                "KJSEA pathway results"));
        TextView pathwaySub = PortalUi.muted(context,
                "The school-based estimates on the sheet update "
                        + "automatically from recorded marks. Official "
                        + "KNEC pathway values are entered in the online "
                        + "portal; they are not saved on this device yet.");
        PortalUi.topMargin(pathwaySub, 6);
        pathwayCard.addView(pathwaySub);
        // Portal Attendance and conduct editor, saved offline.
        LinearLayout attendanceCard = PortalUi.card(context);
        PortalUi.topMargin(attendanceCard, 16);
        column.addView(attendanceCard);
        attendanceCard.addView(PortalUi.cardTitle(context,
                "Attendance and conduct"));
        TextView attendanceSub = PortalUi.muted(context,
                "Saved for this year and term. Leave the boxes blank "
                        + "and save to remove them from the report. This "
                        + "is separate from the class-teacher initials "
                        + "already used after the remarks section.");
        PortalUi.topMargin(attendanceSub, 6);
        attendanceCard.addView(attendanceSub);
        daysPresentField = attendanceField(attendanceCard,
                "Days present", true);
        daysExpectedField = attendanceField(attendanceCard,
                "Days expected", true);
        TextView conductLabel = PortalUi.filterLabel(context, "Conduct");
        PortalUi.topMargin(conductLabel, 12);
        attendanceCard.addView(conductLabel);
        conductSpinner = new Spinner(context);
        PortalUi.styleSpinner(conductSpinner);
        PortalUi.topMargin(conductSpinner, 4);
        conductSpinner.setContentDescription("Conduct");
        conductOptions.add(new Option("", "\u2014"));
        for (String conduct : new String[]{"Excellent", "Very good",
                "Good", "Fair", "Needs support"}) {
            conductOptions.add(new Option(conduct, conduct));
        }
        conductSpinner.setAdapter(PortalUi.spinnerAdapter(context,
                conductOptions));
        attendanceCard.addView(conductSpinner);
        commentField = attendanceField(attendanceCard,
                "Class teacher comment", false);
        commentField.setFilters(new android.text.InputFilter[]{
                new android.text.InputFilter.LengthFilter(180)});
        // Editing attendance/conduct makes a shown sheet stale too.
        android.text.TextWatcher attendanceWatcher =
                new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(
                            CharSequence t, int a, int b, int c) { }
                    @Override public void onTextChanged(
                            CharSequence t, int a, int b, int c) { }
                    @Override public void afterTextChanged(
                            android.text.Editable t) {
                        if (!binding) invalidateStale();
                    }
                };
        daysPresentField.addTextChangedListener(attendanceWatcher);
        daysExpectedField.addTextChangedListener(attendanceWatcher);
        commentField.addTextChangedListener(attendanceWatcher);
        conductSpinner.setOnItemSelectedListener(
                new android.widget.AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(
                            android.widget.AdapterView<?> parent, View view,
                            int position, long id) {
                        if (!binding) invalidateStale();
                    }
                    @Override public void onNothingSelected(
                            android.widget.AdapterView<?> parent) { }
                });
        saveAttendanceButton = PortalUi.primaryButton(context,
                "Save attendance");
        saveAttendanceButton.setEnabled(false);
        saveAttendanceButton.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                Option learner = selected(learners, learnerSpinner);
                Option year = selected(years, yearSpinner);
                Option term = selected(terms, termSpinner);
                if (learner == null || year == null || term == null
                        || !attendanceLoaded
                        || !attendanceKey(learner.id, year.id, term.id)
                                .equals(attendanceKey)) {
                    showMessage("Saved attendance is still loading. "
                            + "Wait for it before saving.");
                    return;
                }
                Integer present;
                Integer expected;
                try {
                    present = parseDays(daysPresentField);
                    expected = parseDays(daysExpectedField);
                } catch (NumberFormatException e) {
                    showMessage("Days present and days expected must "
                            + "be whole numbers, or blank.");
                    return;
                }
                Object conduct = conductSpinner.getSelectedItem();
                if (listener != null) {
                    listener.onSaveAttendance(learner.id, year.id,
                            term.id, present, expected,
                            conduct == null || "\u2014".equals(conduct.toString())
                                    ? "" : conduct.toString(),
                            commentField.getText().toString());
                }
            }
        });
        attendanceCard.addView(saveAttendanceButton);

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
                        if (parent == gradeSpinner) refilterStreams();
                        wholeClass.setText("Download all, "
                                + selectedOrder().label.toLowerCase(
                                        java.util.Locale.UK));
                        Option year = selected(years, yearSpinner);
                        Option term = selected(terms, termSpinner);
                        selectionSummary.setText("Export selection: "
                                + "Current selected term"
                                + (term == null ? "" : " \u00b7 "
                                        + term.label)
                                + (year == null ? "" : " \u00b7 "
                                        + year.label));
                        invalidateStale();
                        if (parent == yearSpinner
                                || parent == termSpinner
                                || parent == learnerSpinner) {
                            refreshAttendanceSelection();
                        }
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
        if (listener != null) listener.onSelectionChanged();
    }

    /** Hide any sheet preview (host-side invalidation, e.g. save). */
    public void clearPreview() {
        if (previewCard.getVisibility() == View.VISIBLE) {
            previewCard.setVisibility(View.GONE);
            sheetPreview.clear();
        }
        setReportReady(false);
    }

    public ReportOrder selectedOrder() {
        int index = orderSpinner.getSelectedItemPosition();
        if (index < 0 || index >= orderOptions.size()) {
            return ReportOrder.BEST_TO_LOWEST;
        }
        try {
            return ReportOrder.valueOf(orderOptions.get(index).id);
        } catch (IllegalArgumentException e) {
            return ReportOrder.BEST_TO_LOWEST;
        }
    }

    private EditText attendanceField(LinearLayout card, String label,
                                     boolean numeric) {
        TextView text = PortalUi.filterLabel(getContext(), label);
        PortalUi.topMargin(text, 12);
        card.addView(text);
        EditText field = new EditText(getContext());
        field.setSingleLine(true);
        field.setContentDescription(label);
        if (numeric) {
            field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        }
        PortalUi.styleInput(field);
        PortalUi.topMargin(field, 4);
        card.addView(field);
        return field;
    }

    private static Integer parseDays(EditText field) {
        String text = field.getText().toString().trim();
        return text.isEmpty() ? null : Integer.valueOf(text);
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
        String name = sheetPreview.learnerName();
        previewPageLabel.setText(count == 0 ? ""
                : (name.isEmpty() ? "" : name + " — ")
                        + "Page " + (sheetPreview.pageIndex() + 1)
                        + " of " + count
                        + ". Pinch or double-tap to zoom. "
                        + "This is the sheet that will download.");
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
        // Merge into the full roster instead of replacing it: a
        // search result is a subset, and overwriting allLearners
        // shrank the roster so clearing the search lost learners
        // until the screen was rebuilt.
        List<Option> merged = mergeOptions(allLearners, options);
        allLearners.clear();
        allLearners.addAll(merged);
        binding = true;
        fill(learners, learnerSpinner, "Select learner", options);
        binding = false;
        if (!currentSearch.isEmpty() && options != null
                && options.size() == 1) {
            binding = true;
            learnerSpinner.setSelection(1);
            binding = false;
        }
        refreshAttendanceSelection();
    }

    /**
     * Union of two option lists by id: existing order kept, labels
     * refreshed from {@code incoming}, new ids appended. Pure and
     * static so the roster-merge rule is unit-testable.
     */
    static List<Option> mergeOptions(List<Option> existing,
                                     List<Option> incoming) {
        List<Option> out = new ArrayList<Option>();
        java.util.Map<String, Integer> indexById =
                new java.util.HashMap<String, Integer>();
        if (existing != null) {
            for (Option option : existing) {
                if (option == null || option.id == null) continue;
                indexById.put(option.id, out.size());
                out.add(option);
            }
        }
        if (incoming != null) {
            for (Option option : incoming) {
                if (option == null || option.id == null) continue;
                Integer index = indexById.get(option.id);
                if (index == null) {
                    indexById.put(option.id, out.size());
                    out.add(option);
                } else {
                    out.set(index.intValue(), option);
                }
            }
        }
        return out;
    }

    /**
     * Streams for the selected grade. Options without a gradeId
     * (legacy callers) are always shown; with gradeIds, no grade
     * selected means no stream is offered yet.
     */
    static List<Option> streamsForGrade(List<Option> all, String gradeId) {
        List<Option> out = new ArrayList<Option>();
        if (all == null) return out;
        boolean anyGradeId = false;
        for (Option option : all) {
            if (option != null && option.gradeId != null) anyGradeId = true;
        }
        for (Option option : all) {
            if (option == null) continue;
            if (!anyGradeId || (gradeId != null
                    && gradeId.equals(option.gradeId))) {
                out.add(option);
            }
        }
        return out;
    }


    static String attendanceKey(String learnerId, String yearId,
                                String termId) {
        if (learnerId == null || learnerId.trim().isEmpty()
                || yearId == null || yearId.trim().isEmpty()
                || termId == null || termId.trim().isEmpty()) return null;
        return learnerId.trim() + "|" + yearId.trim() + "|"
                + termId.trim();
    }

    private String currentAttendanceKey() {
        Option learner = selected(learners, learnerSpinner);
        Option year = selected(years, yearSpinner);
        Option term = selected(terms, termSpinner);
        return learner == null || year == null || term == null ? null
                : attendanceKey(learner.id, year.id, term.id);
    }

    /** Clear + disable until saved note for exact selection loads. */
    private void refreshAttendanceSelection() {
        String key = currentAttendanceKey();
        if (key != null && key.equals(attendanceKey)) return;
        attendanceKey = key;
        attendanceLoaded = false;
        boolean wasBinding = binding;
        binding = true;
        daysPresentField.setText("");
        daysExpectedField.setText("");
        commentField.setText("");
        conductSpinner.setSelection(0);
        binding = wasBinding;
        setAttendanceEnabled(false);
        if (key == null || listener == null) return;
        Option learner = selected(learners, learnerSpinner);
        Option year = selected(years, yearSpinner);
        Option term = selected(terms, termSpinner);
        listener.onLoadAttendance(learner.id, year.id, term.id);
    }

    /** Force reload (e.g. database became available). */
    public void reloadAttendance() {
        attendanceKey = null;
        refreshAttendanceSelection();
    }

    private void setAttendanceEnabled(boolean enabled) {
        daysPresentField.setEnabled(enabled);
        daysExpectedField.setEnabled(enabled);
        conductSpinner.setEnabled(enabled);
        commentField.setEnabled(enabled);
        saveAttendanceButton.setEnabled(enabled);
    }

    /** Populate only if selection still matches (stale guard). */
    public void showAttendance(String learnerId, String yearId,
            String termId, Integer present, Integer expected,
            String conduct, String comment) {
        String key = attendanceKey(learnerId, yearId, termId);
        if (key == null || !key.equals(currentAttendanceKey())) return;
        attendanceKey = key;
        boolean wasBinding = binding;
        binding = true;
        daysPresentField.setText(present == null ? ""
                : String.valueOf(present));
        daysExpectedField.setText(expected == null ? ""
                : String.valueOf(expected));
        commentField.setText(comment == null ? "" : comment);
        int index = 0;
        if (conduct != null && !conduct.trim().isEmpty()) {
            index = -1;
            for (int i = 0; i < conductOptions.size(); i++) {
                if (conduct.trim().equals(conductOptions.get(i).id)) {
                    index = i; break;
                }
            }
            if (index < 0) {
                conductOptions.add(new Option(conduct.trim(),
                        conduct.trim()));
                conductSpinner.setAdapter(PortalUi.spinnerAdapter(
                        getContext(), conductOptions));
                index = conductOptions.size() - 1;
            }
        }
        conductSpinner.setSelection(index);
        binding = wasBinding;
        attendanceLoaded = true;
        setAttendanceEnabled(true);
    }

    public void attendanceLoadFailed(String learnerId, String yearId,
                                     String termId) {
        String key = attendanceKey(learnerId, yearId, termId);
        if (key == null || !key.equals(currentAttendanceKey())) return;
        attendanceLoaded = false;
        setAttendanceEnabled(false);
        showMessage("Saved attendance could not be loaded, so saving "
                + "is disabled to avoid overwriting it.");
    }

    public void setListener(Listener listener) { this.listener = listener; refreshAttendanceSelection(); }

    public void showMessage(String text) { message.setText(text == null ? "" : text); }

    /** Show preview/open/share/print/save once a PDF has been generated. */
    public void setReportReady(boolean ready) {
        reportReady = ready;
        actionsColumn.setVisibility(ready ? View.VISIBLE : View.GONE);
    }

    public void setYears(List<Option> options) {
        setYears(options, null);
    }

    /**
     * Preselect the resolved current period (latest year/term with
     * recorded marks, from PeriodFallback via the gateway) so
     * results open on the term that has results instead of an
     * unselected placeholder the user must hunt through. The user
     * can still change it.
     */
    public void setYears(List<Option> options, String defaultId) {
        fill(years, yearSpinner, "Select academic year", options);
        selectById(years, yearSpinner, defaultId);
        refreshAttendanceSelection();
    }


    public void setTerms(List<Option> options) {
        setTerms(options, null);
    }

    public void setTerms(List<Option> options, String defaultId) {
        fill(terms, termSpinner, "Select term", options);
        selectById(terms, termSpinner, defaultId);
        refreshAttendanceSelection();
    }

    private void selectById(List<Option> options, Spinner spinner,
            String id) {
        if (id == null) return;
        for (int i = 0; i < options.size(); i++) {
            if (id.equals(options.get(i).id)) {
                boolean wasBinding = binding;
                binding = true;
                spinner.setSelection(i + 1);
                binding = wasBinding;
                return;
            }
        }
    }


    /** Spinner index for preselectId (0 = placeholder when absent). */
    static int preselectIndex(List<Option> options, String preselectId) {
        if (options == null || preselectId == null) return 0;
        for (int i = 0; i < options.size(); i++) {
            Option option = options.get(i);
            if (option != null && preselectId.equals(option.id)) {
                return i + 1;
            }
        }
        return 0;
    }

    public void setGrades(List<Option> options) {
        setGrades(options, null, null);
    }

    /** Preselect the shell's current grade/stream when known. */
    public void setGrades(List<Option> options, String defaultGradeId,
            String defaultStreamId) {
        pendingDefaultStreamId = defaultStreamId;
        fill(grades, gradeSpinner, "Select grade", options);
        selectById(grades, gradeSpinner, defaultGradeId);
        refilterStreams();
    }

    private String pendingDefaultStreamId;

    public void setStreams(List<Option> options) {
        allStreams.clear();
        if (options != null) allStreams.addAll(options);
        refilterStreams();
    }

    /** Re-offer only the selected grade's streams. */
    private void refilterStreams() {
        Option grade = selected(grades, gradeSpinner);
        Option current = selected(streams, streamSpinner);
        List<Option> filtered = streamsForGrade(allStreams,
                grade == null ? null : grade.id);
        boolean gradeFirst = grade == null && filtered.isEmpty()
                && !allStreams.isEmpty();
        fill(streams, streamSpinner,
                gradeFirst ? "Select grade first" : "Select stream",
                filtered);
        if (current != null) {
            for (int i = 0; i < filtered.size(); i++) {
                if (current.id != null
                        && current.id.equals(filtered.get(i).id)) {
                    binding = true;
                    streamSpinner.setSelection(i + 1);
                    binding = false;
                    break;
                }
            }
        } else if (pendingDefaultStreamId != null) {
            selectById(streams, streamSpinner, pendingDefaultStreamId);
        }
    }

    public void setLearners(List<Option> options) {
        allLearners.clear();
        if (options != null) allLearners.addAll(options);
        fill(learners, learnerSpinner, "Select learner", options);
        refreshAttendanceSelection();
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
            // Preselect every exam (same set My results uses) so a
            // report generates in one tap; untick to narrow it.
            boolean wasBinding = binding;
            binding = true;
            box.setChecked(true);
            binding = wasBinding;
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
        fill(target, spinner, placeholder, options, null);
    }

    private void fill(List<Option> target, Spinner spinner, String placeholder,
                      List<Option> options, String preselectId) {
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
        spinner.setSelection(preselectIndex(options, preselectId));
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
