package com.mukuyujuniorschool.portal.marks;

import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.mukuyujuniorschool.portal.structured.ClassSheetRow;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;

/**
 * Phase 2 native marks sheet: one row per learner (name, admission
 * number, mark field, grade), save button, and a merit summary.
 * Class/subject/exam selection is supplied by the shell (A6) as a
 * MarksRepository.Selection; this view owns only the sheet. 48dp
 * targets, TalkBack labels per learner. Inert until routed by shell.
 */
public final class MarksEntryView extends ScrollView {
    public interface Listener {
        void onSave(List<MarksRepository.Entry> entries);
    }

    /**
     * Optional subject-remarks host. The shell wires this to
     * MarksRepository.saveRemarks/remarksForSheet; until it does, the
     * remarks editor stays hidden and an honest note shows instead
     * of a dead button.
     */
    public interface RemarksListener {
        void onSaveRemarks(java.util.Map<String, String> remarksByLearnerId);
    }

    /** Honest online-only copy for approve (never faked offline). */
    public static final String APPROVE_ONLINE_ONLY =
            "Approving marks is done in the online school portal. "
                    + "Approval state is not saved on this device, so "
                    + "marks entered here sync as recorded marks for "
                    + "approval online.";

    private final LinearLayout column;
    private final EditText maximumField;
    private final TextView message;
    private final TextView progressCount;
    private final LinearLayout missingColumn;
    private final Button saveButton;
    private final List<TextView> levelViews =
            new ArrayList<TextView>();
    private final List<Boolean> dirtyFields = new ArrayList<Boolean>();
    // Provenance, separate from dirty: only a plain score the
    // teacher actually typed means obtained/subject-maximum.
    // Programmatic values (spreadsheet import, fill-from-previous
    // CAT) are already percentages/fractions and must never be
    // reinterpreted under a maximum other than 100.
    private final List<Boolean> typedFields = new ArrayList<Boolean>();
    // Stored text per row as loaded: the dirty watcher compares
    // against this, so typing a value and reverting it to the
    // stored one is not a change (no rewrite/un-approve/queue).
    private final List<String> originalTexts = new ArrayList<String>();
    private List<MarksCalculator.Band> currentBands =
            new ArrayList<MarksCalculator.Band>();
    private boolean applyingProgrammatic;
    private final LinearLayout progressHolder;
    private final LinearLayout rowsColumn;
    private final LinearLayout remarksColumn;
    private final TextView remarksNote;
    private final EditText importField;
    private final List<String> learnerIds = new ArrayList<String>();
    private final List<EditText> fields = new ArrayList<EditText>();
    private final List<EditText> remarkFields = new ArrayList<EditText>();
    private final List<MarksImportParser.RosterEntry> roster =
            new ArrayList<MarksImportParser.RosterEntry>();
    private Listener listener;
    private RemarksListener remarksListener;
    /** Notified on every unsaved change so the host can stash a
     *  draft: changing selection/route must never silently discard
     *  typed marks or remarks. */
    public interface DirtyListener { void onDirtyChanged(); }
    private DirtyListener dirtyListener;
    private final List<String> originalRemarks =
            new ArrayList<String>();
    public void setDirtyListener(DirtyListener l) { dirtyListener = l; }
    private void notifyDirty() {
        if (dirtyListener != null) dirtyListener.onDirtyChanged();
    }

    public MarksEntryView(Context context) {
        super(context);
        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, dp(16), 0, dp(16));
        // Portal out-of card (p-3): plain scores typed after setting
        // a maximum are saved as obtained/maximum percentages;
        // untouched stored percentages are never reinterpreted.
        LinearLayout maximumCard = PortalUi.card(context);
        maximumCard.setPadding(dp(12), dp(12), dp(12), dp(12));
        column.addView(maximumCard);
        TextView maximumLabel = PortalUi.bodySemibold(context,
                "Marks for this subject are out of:");
        maximumCard.addView(maximumLabel);
        maximumField = new EditText(context);
        maximumField.setText("100");
        maximumField.setInputType(InputType.TYPE_CLASS_NUMBER);
        maximumField.setContentDescription(
                "Marks for this subject are out of");
        PortalUi.styleInput(maximumField);
        // Changing the maximum re-reads every typed plain score:
        // refresh levels live and clear a stale invalid error, so
        // the sheet never shows grades for the old maximum.
        maximumField.addTextChangedListener(
                new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(
                            CharSequence s, int a, int b, int c) { }
                    @Override public void onTextChanged(
                            CharSequence s, int a, int b, int c) { }
                    @Override public void afterTextChanged(
                            android.text.Editable s) {
                        if (parseMaximum(s.toString()) > 0) {
                            maximumField.setError(null);
                        }
                        for (int i = 0; i < fields.size(); i++) {
                            refreshLevel(i);
                        }
                    }
                });
        maximumField.setLayoutParams(new LinearLayout.LayoutParams(
                dp(128), LinearLayout.LayoutParams.WRAP_CONTENT));
        maximumCard.addView(maximumField);
        TextView maximumNote = PortalUi.muted(context,
                "Enter marks normally (e.g. 34 out of 50); the system "
                        + "saves the percentage. You can also enter 34/50 "
                        + "directly.");
        maximumNote.setTextSize(12);
        PortalUi.topMargin(maximumNote, 6);
        maximumCard.addView(maximumNote);
        // Portal hint card: px-3 py-2, exact copy.
        LinearLayout hintCard = PortalUi.card(context);
        hintCard.setPadding(dp(12), dp(8), dp(12), dp(8));
        PortalUi.topMargin(hintCard, 16);
        column.addView(hintCard);
        TextView hint = PortalUi.muted(context,
                "Enter a percentage (e.g. 43) or a score as "
                        + "obtained/maximum (e.g. 30/70 or 45/80). "
                        + "Fraction scores are automatically converted "
                        + "to a percentage for grading, analysis and "
                        + "reports when saved.");
        hintCard.addView(hint);
        message = PortalUi.muted(context, "");
        PortalUi.topMargin(message, 8);
        column.addView(message);
        LinearLayout progressRow = PortalUi.row(context);
        PortalUi.topMargin(progressRow, 16);
        TextView progressLabel = PortalUi.muted(context, "This sheet");
        progressLabel.setTextSize(12);
        progressRow.addView(progressLabel, PortalUi.weighted());
        progressCount = PortalUi.muted(context,
                "No sheet loaded yet");
        progressCount.setTextSize(12);
        progressCount.setGravity(android.view.Gravity.END);
        progressRow.addView(progressCount);
        column.addView(progressRow);
        progressHolder = new LinearLayout(context);
        progressHolder.setOrientation(LinearLayout.VERTICAL);
        column.addView(progressHolder);
        rowsColumn = new LinearLayout(context);
        rowsColumn.setOrientation(LinearLayout.VERTICAL);
        // Never a blank gap before a sheet is chosen/loaded.
        TextView sheetPlaceholder = PortalUi.muted(context,
                "No marks sheet loaded yet. Choose the year, term, "
                        + "exam, grade, stream and subject above and "
                        + "the learners will appear here.");
        PortalUi.topMargin(sheetPlaceholder, 12);
        rowsColumn.addView(sheetPlaceholder);
        column.addView(rowsColumn);
        saveButton = PortalUi.primaryButton(context,
                "Save this subject");
        // Saving an unloaded/empty sheet must not look possible.
        saveButton.setEnabled(false);
        saveButton.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null && validMaximumOrShowError()) listener.onSave(entries());
            }
        });
        column.addView(saveButton);

        // Portal Subject remarks card (host-wired; see RemarksListener).
        remarksColumn = PortalUi.card(context);
        PortalUi.topMargin(remarksColumn, 20);
        remarksColumn.setVisibility(View.GONE);
        column.addView(remarksColumn);
        remarksNote = PortalUi.muted(context,
                "Subject remarks are shown on report cards. Editing "
                        + "remarks in the app is not available in this "
                        + "build yet.");
        PortalUi.topMargin(remarksNote, 16);
        column.addView(remarksNote);
        // Portal spreadsheet import, offline edition: paste
        // admission-or-name + score lines for THIS class. Every line
        // is validated before anything is applied, then the whole
        // sheet saves through the same atomic save as typing.
        LinearLayout importCard = PortalUi.card(context);
        PortalUi.topMargin(importCard, 20);
        column.addView(importCard);
        importCard.addView(PortalUi.eyebrow(context,
                "SPREADSHEET IMPORT", BrandTokens.INFO));
        TextView importTitle = PortalUi.cardTitle(context,
                "Paste or upload marks");
        PortalUi.topMargin(importTitle, 6);
        importCard.addView(importTitle);
        TextView importHint = PortalUi.muted(context,
                "Paste one learner per line copied from a spreadsheet "
                        + "or CSV: Admission number or full name, Score. "
                        + "Scores may be a percentage (43) or obtained/"
                        + "maximum (30/70). A blank score is missing and "
                        + "is skipped, never imported as zero. If any "
                        + "line is wrong, nothing is imported and the "
                        + "line is named.");
        PortalUi.topMargin(importHint, 6);
        importCard.addView(importHint);
        importField = new EditText(context);
        importField.setHint("Paste marks lines here");
        importField.setContentDescription("Paste marks lines here");
        importField.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        importField.setMinLines(4);
        importField.setGravity(android.view.Gravity.TOP);
        PortalUi.styleInput(importField);
        PortalUi.topMargin(importField, 12);
        importCard.addView(importField);
        Button importButton = PortalUi.primaryButton(context,
                "Validate and save uploaded marks");
        importButton.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { importPastedMarks(); }
        });
        importCard.addView(importButton);

        // Portal Approve card; approval itself stays online-only.
        LinearLayout approveCard = PortalUi.card(context);
        PortalUi.topMargin(approveCard, 16);
        column.addView(approveCard);
        approveCard.addView(PortalUi.cardTitle(context,
                "Approve recorded marks"));
        TextView approveSub = PortalUi.muted(context,
                "Approval applies to existing marks for the selected "
                        + "academic year, term and grade/stream. Any "
                        + "later edit or import changes the affected mark "
                        + "back to Recorded so it must be reviewed again.");
        PortalUi.topMargin(approveSub, 6);
        approveCard.addView(approveSub);
        TextView approveNote = PortalUi.muted(context, APPROVE_ONLINE_ONLY);
        PortalUi.topMargin(approveNote, 6);
        approveCard.addView(approveNote);
        // Portal Missing marks card, computed for this sheet.
        missingColumn = PortalUi.card(context);
        PortalUi.topMargin(missingColumn, 16);
        column.addView(missingColumn);
        rebuildMissingCard();
        addView(column);
    }

    public void setListener(Listener listener) { this.listener = listener; }

    public void setRemarksListener(RemarksListener listener) {
        this.remarksListener = listener;
        remarksNote.setVisibility(listener == null
                ? View.VISIBLE : View.GONE);
        rebuildRemarksCard(null);
    }

    /** Fill the remarks editor from the device replica. */
    public void showRemarks(java.util.Map<String, String> remarks) {
        rebuildRemarksCard(remarks);
    }

    private void importPastedMarks() {
        if (listener == null) return;
        // Validate the maximum BEFORE touching any field or
        // clearing the paste box: an invalid maximum must leave
        // the sheet and the pasted text exactly as they were.
        if (!validMaximumOrShowError()) return;
        if (roster.isEmpty()) {
            showMessage("Choose a class and load its sheet before "
                    + "importing marks.");
            return;
        }
        MarksImportParser.Result parsed = MarksImportParser.parse(
                importField.getText().toString(), roster);
        if (!parsed.errors.isEmpty()) {
            StringBuilder text = new StringBuilder(
                    "Import stopped; nothing was changed.\n");
            for (String error : parsed.errors) {
                text.append(error).append("\n");
            }
            showMessage(text.toString().trim());
            return;
        }
        java.util.Map<String, String> byLearner =
                new java.util.HashMap<String, String>();
        for (MarksRepository.Entry entry : parsed.entries) {
            byLearner.put(entry.learnerId, entry.scoreText);
        }
        applyingProgrammatic = true;
        try {
            for (int i = 0; i < learnerIds.size(); i++) {
                String score = byLearner.get(learnerIds.get(i));
                if (score != null) {
                    fields.get(i).setText(score);
                    dirtyFields.set(i, Boolean.valueOf(
                            filledIsDirty(score, originalText(i))));
                    typedFields.set(i, Boolean.FALSE);
                }
            }
        } finally {
            // Never leave the guard stuck on: later typing would
            // stop marking cells dirty and saves would lose marks.
            applyingProgrammatic = false;
        }
        refreshAllLevels();
        refreshProgressAndMissing();
        // Keep the pasted text until the save is known to have
        // landed: clearing it here destroyed the only copy when
        // the host refused the save (selection changed, read-only,
        // repository lock). Re-importing the same paste is safe:
        // cells already holding those values stay clean.
        notifyDirty();
        showMessage("Imported " + parsed.entries.size()
                + (parsed.entries.size() == 1 ? " mark" : " marks")
                + (parsed.skippedMissing > 0
                        ? ", skipped " + parsed.skippedMissing
                                + " blank (missing)"
                        : "")
                + ". Saving this sheet on this device now.");
        // One atomic save for the whole sheet, locks/deadline/
        // assignment enforced by the repository; a refusal saves
        // nothing and is reported by the host.
        if (validMaximumOrShowError()) listener.onSave(entries());
    }

    private void rebuildRemarksCard(
            java.util.Map<String, String> remarks) {
        remarksColumn.removeAllViews();
        remarkFields.clear();
        originalRemarks.clear();
        if (remarksListener == null || learnerIds.isEmpty()) {
            remarksColumn.setVisibility(View.GONE);
            return;
        }
        remarksColumn.setVisibility(View.VISIBLE);
        remarksColumn.addView(PortalUi.cardTitle(getContext(),
                "Subject remarks for the report card"));
        TextView hint = PortalUi.muted(getContext(),
                "A remark written here replaces the automatic level "
                        + "remark for this subject, this year and this "
                        + "term \u2014 and only when that switch is on in "
                        + "report layout. Clear a remark and save to go "
                        + "back to the automatic one. Initials are not "
                        + "typed here; they come from the subject "
                        + "teacher's saved initials. Saved on this device "
                        + "and queued to sync.");
        PortalUi.topMargin(hint, 6);
        remarksColumn.addView(hint);
        for (int i = 0; i < learnerIds.size(); i++) {
            String name = i < roster.size()
                    ? roster.get(i).fullName : learnerIds.get(i);
            TextView label = PortalUi.bodySemibold(getContext(), name);
            PortalUi.topMargin(label, 12);
            remarksColumn.addView(label);
            EditText field = new EditText(getContext());
            field.setHint("Leave blank to use the automatic remark");
            field.setFilters(new android.text.InputFilter[]{
                    new android.text.InputFilter.LengthFilter(500)});
            field.setContentDescription("Subject remark for " + name);
            field.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            PortalUi.styleInput(field);
            PortalUi.topMargin(field, 4);
            if (remarks != null) {
                String existing = remarks.get(learnerIds.get(i));
                if (existing != null) field.setText(existing);
            }
            originalRemarks.add(field.getText().toString());
            field.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence a,
                        int b, int c, int d) { }
                @Override public void onTextChanged(CharSequence a,
                        int b, int c, int d) { }
                @Override public void afterTextChanged(
                        android.text.Editable a) { notifyDirty(); }
            });
            remarksColumn.addView(field);
            remarkFields.add(field);
        }
        Button saveRemarks = PortalUi.primaryButton(getContext(),
                "Save subject remarks");
        saveRemarks.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (remarksListener == null) return;
                java.util.Map<String, String> byLearner =
                        new java.util.LinkedHashMap<String, String>();
                for (int i = 0; i < learnerIds.size()
                        && i < remarkFields.size(); i++) {
                    byLearner.put(learnerIds.get(i),
                            remarkFields.get(i).getText().toString());
                }
                remarksListener.onSaveRemarks(byLearner);
            }
        });
        remarksColumn.addView(saveRemarks);
    }

    private String sheetTitle;

    public void showSheet(String title, List<ClassSheetRow> rows,
                          List<MarksCalculator.Band> bands) {
        // Portal has no sheet title; the filters identify the sheet.
        setContentDescription(title);
        // A maximum set for one selection must not leak into the
        // next sheet; a same-selection reload (after save) keeps it.
        if (title != null && !title.equals(sheetTitle)) {
            maximumField.setText("100");
            maximumField.setError(null);
        }
        sheetTitle = title;
        currentBands = bands == null
                ? new ArrayList<MarksCalculator.Band>() : bands;
        rowsColumn.removeAllViews();
        learnerIds.clear();
        fields.clear();
        levelViews.clear();
        dirtyFields.clear();
        typedFields.clear();
        originalTexts.clear();
        roster.clear();
        for (ClassSheetRow row : rows) {
            roster.add(new MarksImportParser.RosterEntry(
                    row.learnerId, row.fullName, row.admissionNumber));
        }
        // Portal table scrolls sideways on phone, but the Score
        // input must be fully visible without scrolling at 360dp.
        // Shared DesktopTableGeometry: header and body columns are
        // identical (424dp total; the old 412dp container clipped
        // and misaligned Level by the 12dp Score gap).
        LinearLayout tableColumn = new LinearLayout(getContext());
        tableColumn.setOrientation(LinearLayout.VERTICAL);
        tableColumn.setBackgroundColor(BrandTokens.CARD);
        // Portal table header: No. | Learner | Score | Level
        LinearLayout header = PortalUi.row(getContext());
        header.setBackgroundColor(BrandTokens.PAPER);
        header.setPadding(dp(com.mukuyujuniorschool.portal.shell
                        .DesktopTableGeometry.MARKS_ROW_PADDING_DP),
                dp(8), dp(com.mukuyujuniorschool.portal.shell
                        .DesktopTableGeometry.MARKS_ROW_PADDING_DP), dp(8));
        header.addView(headCell("No.", com.mukuyujuniorschool.portal
                .shell.DesktopTableGeometry.MARKS_NO_DP));
        header.addView(headCell("Learner", com.mukuyujuniorschool.portal
                .shell.DesktopTableGeometry.MARKS_LEARNER_DP));
        TextView scoreHead = headCell("Score", com.mukuyujuniorschool
                .portal.shell.DesktopTableGeometry.MARKS_SCORE_COLUMN_DP);
        scoreHead.setPadding(dp(com.mukuyujuniorschool.portal.shell
                .DesktopTableGeometry.MARKS_SCORE_GAP_DP), 0, 0, 0);
        header.addView(scoreHead);
        TextView levelHead = headCell("Level", com.mukuyujuniorschool
                .portal.shell.DesktopTableGeometry.MARKS_LEVEL_COLUMN_DP);
        levelHead.setPadding(dp(com.mukuyujuniorschool.portal.shell
                .DesktopTableGeometry.MARKS_LEVEL_GAP_DP), 0, 0, 0);
        header.addView(levelHead);
        tableColumn.addView(header);
        int roll = 0;
        for (ClassSheetRow row : rows) {
            roll++;
            // Portal table row: border-t line, px-12 py-8, on card.
            LinearLayout line = new LinearLayout(getContext());
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(android.view.Gravity.CENTER_VERTICAL);
            line.setBackgroundColor(BrandTokens.CARD);
            line.setPadding(dp(com.mukuyujuniorschool.portal.shell
                            .DesktopTableGeometry.MARKS_ROW_PADDING_DP),
                    dp(8), dp(com.mukuyujuniorschool.portal.shell
                            .DesktopTableGeometry.MARKS_ROW_PADDING_DP),
                    dp(8));
            tableColumn.addView(PortalUi.divider(getContext(),
                    BrandTokens.LINE));
            TextView rollView = PortalUi.body(getContext(),
                    Integer.toString(roll));
            rollView.setLayoutParams(new LinearLayout.LayoutParams(
                    dp(com.mukuyujuniorschool.portal.shell
                            .DesktopTableGeometry.MARKS_NO_DP),
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            line.addView(rollView);
            LinearLayout names = new LinearLayout(getContext());
            names.setOrientation(LinearLayout.VERTICAL);
            TextView name = PortalUi.bodySemibold(getContext(), row.fullName);
            names.addView(name);
            String meta = (row.admissionNumber == null ? ""
                    : row.admissionNumber)
                    + ("pending".equals(row.markSyncState)
                            ? "  \u00b7 waiting to send" : "");
            if (!meta.trim().isEmpty()) {
                TextView metaView = PortalUi.muted(getContext(), meta.trim());
                metaView.setTextSize(12);
                names.addView(metaView);
            }
            names.setLayoutParams(new LinearLayout.LayoutParams(
                    dp(com.mukuyujuniorschool.portal.shell
                            .DesktopTableGeometry.MARKS_LEARNER_DP),
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            line.addView(names);
            EditText field = new EditText(getContext());
            // Text input so the portal obtained/maximum form (30/70)
            // can actually be typed; parseScore validates on save.
            field.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            PortalUi.styleInput(field);
            field.setMinWidth(dp(com.mukuyujuniorschool.portal.shell
                    .DesktopTableGeometry.MARKS_SCORE_INPUT_DP));
            field.setMinHeight(dp(44));
            field.setGravity(android.view.Gravity.CENTER);
            LinearLayout.LayoutParams fieldParams =
                    new LinearLayout.LayoutParams(dp(
                            com.mukuyujuniorschool.portal.shell
                                    .DesktopTableGeometry
                                    .MARKS_SCORE_INPUT_DP),
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            fieldParams.topMargin = 0;
            fieldParams.leftMargin = dp(com.mukuyujuniorschool.portal
                    .shell.DesktopTableGeometry.MARKS_SCORE_GAP_DP);
            field.setLayoutParams(fieldParams);
            field.setContentDescription("Mark for " + row.fullName
                    + ". Leave blank if missing.");
            if (row.score != null) {
                field.setText(formatScore(row.score));
            }
            line.addView(field);
            String grade = MarksCalculator.gradeFor(row.score, bands);
            TextView level = PortalUi.bodySemibold(getContext(),
                    grade == null ? "\u2014" : grade);
            level.setTextColor(levelColour(grade));
            level.setGravity(android.view.Gravity.CENTER);
            LinearLayout.LayoutParams levelParams =
                    new LinearLayout.LayoutParams(dp(
                            com.mukuyujuniorschool.portal.shell
                                    .DesktopTableGeometry
                                    .MARKS_LEVEL_VALUE_DP),
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            levelParams.leftMargin = dp(com.mukuyujuniorschool.portal
                    .shell.DesktopTableGeometry.MARKS_LEVEL_GAP_DP);
            level.setLayoutParams(levelParams);
            level.setContentDescription(grade == null
                    ? "No level yet for " + row.fullName
                    : "Level " + grade + " for " + row.fullName);
            line.addView(level);
            tableColumn.addView(line);
            final int index = learnerIds.size();
            learnerIds.add(row.learnerId);
            fields.add(field);
            levelViews.add(level);
            dirtyFields.add(Boolean.FALSE);
            typedFields.add(Boolean.FALSE);
            originalTexts.add(field.getText().toString().trim());
            field.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s,
                        int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s,
                        int a, int b, int c) { }
                @Override public void afterTextChanged(
                        android.text.Editable s) {
                    if (!applyingProgrammatic
                            && index < dirtyFields.size()) {
                        // Dirty means different from the stored
                        // value: reverting an edit un-dirties the
                        // cell instead of rewriting/un-approving
                        // an unchanged mark on save.
                        boolean changed = !s.toString().trim()
                                .equals(originalText(index));
                        dirtyFields.set(index,
                                Boolean.valueOf(changed));
                        if (index < typedFields.size()) {
                            typedFields.set(index,
                                    Boolean.valueOf(changed));
                        }
                    }
                    if (!applyingProgrammatic) {
                        refreshLevel(index);
                        refreshProgressAndMissing();
                        notifyDirty();
                    }
                }
            });
        }
        android.widget.HorizontalScrollView tableScroll =
                new android.widget.HorizontalScrollView(getContext());
        tableScroll.setHorizontalScrollBarEnabled(false);
        PortalUi.topMargin(tableScroll, 12);
        tableScroll.addView(tableColumn,
                new android.view.ViewGroup.LayoutParams(dp(
                        com.mukuyujuniorschool.portal.shell
                                .DesktopTableGeometry.marksTableWidthDp()),
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        rowsColumn.addView(tableScroll);
        refreshProgressAndMissing();
        saveButton.setEnabled(!rows.isEmpty());
        if (rows.isEmpty()) {
            message.setText("No learners in this class on this device yet.");
        }
        // Remarks fields follow the sheet; the host refills them via
        // showRemarks after loading the replica values.
        rebuildRemarksCard(null);
    }

    private TextView headCell(String label, int widthDp) {
        TextView view = new TextView(getContext());
        view.setText(label);
        view.setTextSize(12);
        view.setTypeface(PortalUi.sans(getContext(), 600));
        view.setTextColor(BrandTokens.MUTED);
        view.setAllCaps(true);
        view.setLetterSpacing(0.05f);
        if (widthDp > 0) {
            view.setLayoutParams(new LinearLayout.LayoutParams(
                    dp(widthDp), LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        return view;
    }

    public List<MarksRepository.Entry> entries() {
        List<MarksRepository.Entry> entries = new ArrayList<MarksRepository.Entry>();
        int maximum = subjectMaximum();
        for (int i = 0; i < learnerIds.size(); i++) {
            // Only changed cells save: untouched fraction marks
            // (42.857.. shown 42.9) must never be rewritten,
            // un-approved or queued by an unrelated save.
            if (i >= dirtyFields.size()
                    || !dirtyFields.get(i).booleanValue()) continue;
            String text = fields.get(i).getText().toString().trim();
            // Portal out-of: a plain score typed while a maximum
            // other than 100 is set means obtained/maximum. Imported
            // / filled / stored percentages stay percentages.
            boolean typed = i < typedFields.size()
                    && typedFields.get(i).booleanValue();
            entries.add(new MarksRepository.Entry(learnerIds.get(i),
                    effectiveScoreText(text, maximum, typed)));
        }
        return entries;
    }

    /** -1 when invalid: never silently treat a typed maximum
     *  (blank, 0, >1000, non-numeric) as 100, which would save
     *  plain scores as wrong percentages. */
    static int parseMaximum(String text) {
        try {
            int value = Integer.parseInt(
                    text == null ? "" : text.trim());
            return value >= 1 && value <= 1000 ? value : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * Score text as saved/graded: only a teacher-typed plain score
     * is read against the subject maximum. A programmatic plain
     * value (import, fill-from-previous) is already a percentage,
     * and an explicit fraction is always itself.
     */
    static String effectiveScoreText(String text, int maximum,
                                     boolean typedByTeacher) {
        if (text == null) return "";
        String trimmed = text.trim();
        if (typedByTeacher && maximum != 100 && maximum > 0
                && !trimmed.isEmpty() && trimmed.indexOf('/') < 0) {
            return trimmed + "/" + maximum;
        }
        return trimmed;
    }

    /**
     * Rows entries() will not submit because they are untouched.
     * The repository only counts unchanged among submitted rows,
     * so the host adds this for an honest sheet-wide total (a
     * no-change save otherwise reports "0 unchanged").
     */
    public int unchangedCount() {
        return countUnchanged(learnerIds.size(), dirtyFields);
    }

    /** Unsaved score + remark cells (draft-preservation guard). */
    public int unsavedCount() {
        int count = 0;
        for (Boolean dirty : dirtyFields) {
            if (dirty != null && dirty.booleanValue()) count++;
        }
        for (int i = 0; i < remarkFields.size(); i++) {
            String original = i < originalRemarks.size()
                    ? originalRemarks.get(i) : "";
            if (!remarkFields.get(i).getText().toString()
                    .equals(original)) count++;
        }
        return count;
    }

    /** Dirty score text by learner id, for host draft stash. */
    public java.util.Map<String, String> draftScores() {
        java.util.Map<String, String> draft =
                new java.util.LinkedHashMap<String, String>();
        for (int i = 0; i < learnerIds.size()
                && i < fields.size(); i++) {
            if (i < dirtyFields.size()
                    && dirtyFields.get(i).booleanValue()) {
                draft.put(learnerIds.get(i),
                        fields.get(i).getText().toString());
            }
        }
        return draft;
    }

    /** Changed remark text by learner id, for host draft stash. */
    public java.util.Map<String, String> draftRemarks() {
        java.util.Map<String, String> draft =
                new java.util.LinkedHashMap<String, String>();
        for (int i = 0; i < learnerIds.size()
                && i < remarkFields.size(); i++) {
            String original = i < originalRemarks.size()
                    ? originalRemarks.get(i) : "";
            String text = remarkFields.get(i).getText().toString();
            if (!text.equals(original)) {
                draft.put(learnerIds.get(i), text);
            }
        }
        return draft;
    }

    public String draftMaximum() {
        return maximumField.getText().toString();
    }

    /**
     * Restore a stashed draft onto a freshly loaded sheet of the
     * same selection. Cells whose stored value now equals the
     * draft (saved meanwhile) stay clean.
     */
    public int applyDraft(java.util.Map<String, String> scores,
                          java.util.Map<String, String> remarks,
                          String maximum) {
        int restored = 0;
        if (maximum != null && !maximum.trim().isEmpty()) {
            maximumField.setText(maximum);
        }
        if (scores != null) {
            applyingProgrammatic = true;
            try {
                for (int i = 0; i < learnerIds.size()
                        && i < fields.size(); i++) {
                    String text = scores.get(learnerIds.get(i));
                    if (text == null) continue;
                    fields.get(i).setText(text);
                    boolean changed = !text.trim()
                            .equals(originalText(i));
                    dirtyFields.set(i, Boolean.valueOf(changed));
                    typedFields.set(i, Boolean.valueOf(changed));
                    if (changed) restored++;
                }
            } finally { applyingProgrammatic = false; }
        }
        if (remarks != null) {
            for (int i = 0; i < learnerIds.size()
                    && i < remarkFields.size(); i++) {
                String text = remarks.get(learnerIds.get(i));
                if (text == null) continue;
                remarkFields.get(i).setText(text);
                String original = i < originalRemarks.size()
                        ? originalRemarks.get(i) : "";
                if (!text.equals(original)) restored++;
            }
        }
        refreshAllLevels();
        refreshProgressAndMissing();
        return restored;
    }

    static int countUnchanged(int total, List<Boolean> dirty) {
        int unchanged = 0;
        for (int i = 0; i < total; i++) {
            if (i >= dirty.size() || !dirty.get(i).booleanValue()) {
                unchanged++;
            }
        }
        return unchanged;
    }

    /** True only when a save actually queued something to sync. */
    public static boolean saveHasChanges(int saved, int cleared) {
        return saved > 0 || cleared > 0;
    }

    /**
     * Honest save status: a no-change save queues nothing, so it
     * must not claim to be syncing or waiting to sync.
     */
    public static String saveStatusText(int saved, int cleared,
                                        int unchanged, boolean online) {
        if (!saveHasChanges(saved, cleared)) {
            return "No changes to save: " + unchanged
                    + " unchanged. Nothing was queued to sync.";
        }
        return "Saved on this device: " + saved + " changed, "
                + cleared + " cleared, " + unchanged + " unchanged. "
                + (online ? "Syncing automatically now."
                        : "Waiting to sync until you are online.");
    }

    private String originalText(int index) {
        return index >= 0 && index < originalTexts.size()
                ? originalTexts.get(index) : "";
    }

    private boolean validMaximumOrShowError() {
        if (parseMaximum(maximumField.getText().toString()) > 0) {
            maximumField.setError(null);
            return true;
        }
        maximumField.setError(
                "Enter a maximum between 1 and 1000");
        maximumField.requestFocus();
        showMessage("Marks were not saved: enter a maximum "
                + "between 1 and 1000 (for example 70), then save "
                + "again. Nothing was changed.");
        return false;
    }

    private int subjectMaximum() {
        int value = parseMaximum(
                maximumField.getText().toString());
        // Display-only fallback; saving is gated above.
        return value > 0 ? value : 100;
    }

    /** Live level for one row from the typed score (portal behaviour). */
    private void refreshLevel(int index) {
        if (index < 0 || index >= fields.size()
                || index >= levelViews.size()) {
            return;
        }
        String text = fields.get(index).getText().toString().trim();
        Double score = null;
        if (!text.isEmpty()) {
            try {
                boolean typed = index < typedFields.size()
                        && typedFields.get(index).booleanValue();
                String effective = effectiveScoreText(
                        text, subjectMaximum(), typed);
                score = MarksCalculator.parseScore(effective);
            } catch (IllegalArgumentException ignored) {
                score = null;
            }
        }
        String grade = MarksCalculator.gradeFor(score, currentBands);
        TextView level = levelViews.get(index);
        level.setText(grade == null ? "\u2014" : grade);
        level.setTextColor(levelColour(grade));
    }

    /** Programmatic import/fill suppresses the watcher that
     *  refreshes Level, so refresh every row explicitly. */
    private void refreshAllLevels() {
        for (int i = 0; i < fields.size(); i++) refreshLevel(i);
    }

    private void refreshProgressAndMissing() {
        int filled = 0;
        for (EditText field : fields) {
            if (!field.getText().toString().trim().isEmpty()) filled++;
        }
        int total = fields.size();
        progressCount.setText(filled + " of " + total + " entered ("
                + (total == 0 ? 0 : Math.round(100f * filled / total))
                + "%)");
        progressHolder.removeAllViews();
        progressHolder.addView(PortalUi.progressBar(getContext(),
                total == 0 ? 0f : (float) filled / total));
        rebuildMissingCard();
    }

    /**
     * Portal "Missing marks and teacher follow-up", computed for
     * this subject/CAT sheet on this device. The all-subjects,
     * all-CATs scope and teacher-assignment list need data this
     * view is not given; the card says so instead of inventing it.
     */
    private void rebuildMissingCard() {
        if (missingColumn == null) return;
        missingColumn.removeAllViews();
        missingColumn.addView(PortalUi.cardTitle(getContext(),
                "Missing marks and teacher follow-up"));
        TextView sub = PortalUi.muted(getContext(),
                "Checks the selected grade/stream for the selected year "
                        + "and term. Only CATs enabled for that term are "
                        + "counted when a term CAT list has been "
                        + "configured. On this device the list below "
                        + "covers this subject and CAT sheet; the full "
                        + "all-subjects list and teacher follow-up are "
                        + "in the online portal.");
        PortalUi.topMargin(sub, 6);
        missingColumn.addView(sub);
        List<String> missing = new ArrayList<String>();
        for (int i = 0; i < fields.size() && i < roster.size(); i++) {
            if (fields.get(i).getText().toString().trim().isEmpty()) {
                MarksImportParser.RosterEntry entry = roster.get(i);
                missing.add((entry.admissionNumber == null
                        || entry.admissionNumber.trim().isEmpty()
                        ? "No admission" : entry.admissionNumber)
                        + " \u00b7 " + entry.fullName);
            }
        }
        LinearLayout stats = PortalUi.row(getContext());
        PortalUi.topMargin(stats, 12);
        missingColumn.addView(stats);
        statBox(stats, "Missing mark cells",
                Integer.toString(missing.size()));
        statBox(stats, "Learners affected",
                Integer.toString(missing.size()));
        if (missing.isEmpty()) {
            TextView none = PortalUi.muted(getContext(), fields.isEmpty()
                    ? "Choose a class and load its sheet to check for "
                            + "missing marks."
                    : "No missing mark cells for the selected period "
                            + "and roster.");
            if (!fields.isEmpty()) {
                none.setTextColor(BrandTokens.GOOD);
            }
            PortalUi.topMargin(none, 12);
            missingColumn.addView(none);
            return;
        }
        TextView first = PortalUi.bodySemibold(getContext(),
                "First missing marks");
        PortalUi.topMargin(first, 12);
        missingColumn.addView(first);
        int shown = Math.min(50, missing.size());
        for (int i = 0; i < shown; i++) {
            TextView line = PortalUi.body(getContext(), missing.get(i));
            PortalUi.topMargin(line, 4);
            missingColumn.addView(line);
        }
        if (missing.size() > shown) {
            TextView more = PortalUi.muted(getContext(),
                    "and " + (missing.size() - shown) + " more on this "
                            + "sheet.");
            PortalUi.topMargin(more, 4);
            missingColumn.addView(more);
        }
    }

    private void statBox(LinearLayout row, String label, String value) {
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(PortalUi.rounded(BrandTokens.PAPER, 0, 4,
                getContext()));
        box.setPadding(dp(12), dp(12), dp(12), dp(12));
        TextView labelView = PortalUi.muted(getContext(), label);
        labelView.setTextSize(12);
        box.addView(labelView);
        TextView valueView = PortalUi.bodySemibold(getContext(), value);
        valueView.setTextSize(24);
        box.addView(valueView);
        LinearLayout.LayoutParams params = PortalUi.weighted();
        params.topMargin = 0;
        if (row.getChildCount() > 0) params.leftMargin = dp(8);
        row.addView(box, params);
    }

    public void showMessage(String text) { message.setText(text); }

    /**
     * Portal "Fill blanks from the previous CAT": copy the previous
     * exam's score into blank fields only. Nothing is saved until
     * "Save this subject" is tapped. Returns how many were filled.
     */
    /** Filled/imported value is dirty only if it differs from stored. */
    static boolean filledIsDirty(String filled, String original) {
        return !(filled == null ? "" : filled.trim())
                .equals(original == null ? "" : original.trim());
    }

    public int fillBlanks(java.util.Map<String, Double> previousScores) {
        int copied = 0;
        if (previousScores == null) return 0;
        applyingProgrammatic = true;
        try {
            for (int i = 0; i < learnerIds.size(); i++) {
                if (!fields.get(i).getText().toString().trim().isEmpty()) continue;
                Double score = previousScores.get(learnerIds.get(i));
                if (score == null) continue;
                String filled = formatScore(score);
                fields.get(i).setText(filled);
                // Filling a cleared cell back to its stored value is
                // not a change: do not rewrite/un-approve/queue it.
                dirtyFields.set(i, Boolean.valueOf(
                        filledIsDirty(filled, originalText(i))));
                typedFields.set(i, Boolean.FALSE);
                copied++;
            }
        } finally {
            applyingProgrammatic = false;
        }
        refreshAllLevels();
        refreshProgressAndMissing();
        notifyDirty();
        return copied;
    }

    public void showMerit(List<MarksCalculator.LearnerResult> merit) {
        StringBuilder text = new StringBuilder("Merit list\n");
        for (MarksCalculator.LearnerResult result : merit) {
            if (result.position == 0) {
                text.append(result.fullName).append(": no marks recorded\n");
            } else {
                text.append(result.position).append(". ").append(result.fullName)
                        .append("  total ").append(formatScore(result.total))
                        .append("  average ").append(formatScore(result.average))
                        .append(result.grade == null ? "" : "  " + result.grade)
                        .append("\n");
            }
        }
        message.setText(text.toString());
    }

    /** Portal levelTone: EE good, ME info, AE warn, else bad. */
    public static int levelColour(String grade) {
        if (grade == null) return BrandTokens.MUTED;
        if (grade.startsWith("EE")) return BrandTokens.GOOD;
        if (grade.startsWith("ME")) return BrandTokens.INFO;
        if (grade.startsWith("AE")) return BrandTokens.WARN_IN_CARD;
        return BrandTokens.BAD;
    }

    static String formatScore(Double value) {
        if (value == null) return "";
        if (value == Math.floor(value)) {
            return String.format(Locale.US, "%d", value.longValue());
        }
        // Preserve fraction marks exactly (30/70 = 42.857...):
        // rounding to 1dp here rewrote copied/stored marks.
        return java.math.BigDecimal.valueOf(value)
                .setScale(6, java.math.RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
