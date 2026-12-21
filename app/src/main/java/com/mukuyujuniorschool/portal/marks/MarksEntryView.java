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
    private final TextView heading;
    private final TextView message;
    private final TextView progressLabel;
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

    public MarksEntryView(Context context) {
        super(context);
        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, dp(16), 0, dp(16));
        heading = PortalUi.cardTitle(context, "");
        column.addView(heading);
        TextView hint = PortalUi.muted(context,
                "Enter a percentage (e.g. 43) or a score as "
                        + "obtained/maximum (e.g. 30/70 or 45/80).");
        PortalUi.topMargin(hint, 8);
        column.addView(hint);
        message = PortalUi.muted(context, "");
        PortalUi.topMargin(message, 8);
        column.addView(message);
        progressLabel = PortalUi.muted(context, "");
        progressLabel.setTextSize(12);
        PortalUi.topMargin(progressLabel, 12);
        column.addView(progressLabel);
        progressHolder = new LinearLayout(context);
        progressHolder.setOrientation(LinearLayout.VERTICAL);
        column.addView(progressHolder);
        rowsColumn = new LinearLayout(context);
        rowsColumn.setOrientation(LinearLayout.VERTICAL);
        column.addView(rowsColumn);
        Button save = PortalUi.primaryButton(context,
                "Save this subject");
        save.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) listener.onSave(entries());
            }
        });
        column.addView(save);

        // Portal spreadsheet import, offline edition: paste
        // admission-or-name + score lines for THIS class. Every line
        // is validated before anything is applied, then the whole
        // sheet saves through the same atomic save as typing.
        LinearLayout importCard = PortalUi.card(context);
        PortalUi.topMargin(importCard, 20);
        column.addView(importCard);
        importCard.addView(PortalUi.cardTitle(context,
                "Import marks (paste)"));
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
                "Import marks into this sheet");
        importButton.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { importPastedMarks(); }
        });
        importCard.addView(importButton);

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
        TextView approveNote = PortalUi.muted(context, APPROVE_ONLINE_ONLY);
        PortalUi.topMargin(approveNote, 12);
        column.addView(approveNote);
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
        for (int i = 0; i < learnerIds.size(); i++) {
            String score = byLearner.get(learnerIds.get(i));
            if (score != null) fields.get(i).setText(score);
        }
        importField.setText("");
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
        listener.onSave(entries());
    }

    private void rebuildRemarksCard(
            java.util.Map<String, String> remarks) {
        remarksColumn.removeAllViews();
        remarkFields.clear();
        if (remarksListener == null || learnerIds.isEmpty()) {
            remarksColumn.setVisibility(View.GONE);
            return;
        }
        remarksColumn.setVisibility(View.VISIBLE);
        remarksColumn.addView(PortalUi.cardTitle(getContext(),
                "Subject remarks"));
        TextView hint = PortalUi.muted(getContext(),
                "A remark for each learner in this subject and term. "
                        + "Saved on this device and queued to sync; "
                        + "clearing a remark removes it on sync.");
        PortalUi.topMargin(hint, 6);
        remarksColumn.addView(hint);
        for (int i = 0; i < learnerIds.size(); i++) {
            String name = i < roster.size()
                    ? roster.get(i).fullName : learnerIds.get(i);
            TextView label = PortalUi.bodySemibold(getContext(), name);
            PortalUi.topMargin(label, 12);
            remarksColumn.addView(label);
            EditText field = new EditText(getContext());
            field.setHint("Remark for " + name);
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

    public void showSheet(String title, List<ClassSheetRow> rows,
                          List<MarksCalculator.Band> bands) {
        heading.setText(title);
        rowsColumn.removeAllViews();
        int filled = 0;
        for (ClassSheetRow row : rows) if (row.score != null) filled++;
        progressLabel.setText("This sheet \u00b7 " + filled + " of "
                + rows.size() + " entered ("
                + (rows.isEmpty() ? 0 : Math.round(100f * filled / rows.size()))
                + "%)");
        progressHolder.removeAllViews();
        progressHolder.addView(PortalUi.progressBar(getContext(),
                rows.isEmpty() ? 0f : (float) filled / rows.size()));
        learnerIds.clear();
        fields.clear();
        roster.clear();
        for (ClassSheetRow row : rows) {
            roster.add(new MarksImportParser.RosterEntry(
                    row.learnerId, row.fullName, row.admissionNumber));
        }
        // Portal table header: No. | Learner | Score | Level
        LinearLayout header = PortalUi.row(getContext());
        header.setBackgroundColor(BrandTokens.PAPER);
        header.setPadding(dp(12), dp(8), dp(12), dp(8));
        header.addView(headCell("No.", 44));
        TextView learnerHead = headCell("Learner", 0);
        learnerHead.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(learnerHead);
        header.addView(headCell("Score", 108));
        header.addView(headCell("Level", 60));
        rowsColumn.addView(header);
        int roll = 0;
        for (ClassSheetRow row : rows) {
            roll++;
            // Portal table row: border-t line, px-12 py-8, on card.
            LinearLayout line = new LinearLayout(getContext());
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(android.view.Gravity.CENTER_VERTICAL);
            line.setBackgroundColor(BrandTokens.CARD);
            line.setPadding(dp(12), dp(8), dp(12), dp(8));
            rowsColumn.addView(PortalUi.divider(getContext(),
                    BrandTokens.LINE));
            TextView rollView = PortalUi.body(getContext(),
                    Integer.toString(roll));
            rollView.setLayoutParams(new LinearLayout.LayoutParams(
                    dp(44), LinearLayout.LayoutParams.WRAP_CONTENT));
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
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            line.addView(names);
            EditText field = new EditText(getContext());
            // Text input so the portal obtained/maximum form (30/70)
            // can actually be typed; parseScore validates on save.
            field.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            PortalUi.styleInput(field);
            field.setMinWidth(dp(96));
            field.setMinHeight(dp(44));
            field.setGravity(android.view.Gravity.CENTER);
            LinearLayout.LayoutParams fieldParams =
                    new LinearLayout.LayoutParams(dp(96),
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            fieldParams.topMargin = 0;
            fieldParams.leftMargin = dp(12);
            field.setLayoutParams(fieldParams);
            field.setHint("0-100");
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
                    new LinearLayout.LayoutParams(dp(52),
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            levelParams.leftMargin = dp(8);
            level.setLayoutParams(levelParams);
            level.setContentDescription(grade == null
                    ? "No level yet for " + row.fullName
                    : "Level " + grade + " for " + row.fullName);
            line.addView(level);
            rowsColumn.addView(line);
            learnerIds.add(row.learnerId);
            fields.add(field);
        }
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
        for (int i = 0; i < learnerIds.size(); i++) {
            entries.add(new MarksRepository.Entry(
                    learnerIds.get(i), fields.get(i).getText().toString()));
        }
        return entries;
    }

    public void showMessage(String text) { message.setText(text); }

    /**
     * Portal "Fill blanks from the previous CAT": copy the previous
     * exam's score into blank fields only. Nothing is saved until
     * "Save this subject" is tapped. Returns how many were filled.
     */
    public int fillBlanks(java.util.Map<String, Double> previousScores) {
        int copied = 0;
        for (int i = 0; i < learnerIds.size(); i++) {
            if (!fields.get(i).getText().toString().trim().isEmpty()) continue;
            Double score = previousScores.get(learnerIds.get(i));
            if (score == null) continue;
            fields.get(i).setText(formatScore(score));
            copied++;
        }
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
        return String.format(Locale.US, "%.1f", value);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
