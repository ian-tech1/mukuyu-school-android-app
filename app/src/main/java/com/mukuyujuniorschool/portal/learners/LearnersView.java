package com.mukuyujuniorschool.portal.learners;

import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;

/**
 * Native learners screen: search, learner detail, register/edit form
 * with an optional guardian section, and archive where authorised.
 * The view owns only widgets; the host Activity supplies grade/stream
 * options, runs repository work off the main thread, confirms
 * possible duplicates, and routes here only when LearnerFlags is on.
 * Parents/students get a read-only view of linked/self learners: the
 * host hides register/edit/archive via setReadOnly and the repository
 * enforces it regardless. Inert until shell wiring.
 */
public final class LearnersView extends ScrollView {
    public static final class Option {
        public final String id;
        public final String label;
        public Option(String id, String label) { this.id = id; this.label = label; }
        @Override public String toString() { return label; }
    }

    public interface Listener {
        void onSearch(String query);
        void onOpenLearner(String learnerId);
        void onRegister(LearnerInput input, GuardianInput guardian,
                        boolean confirmNotDuplicate);
        void onEdit(String learnerId, LearnerInput input, GuardianInput guardian);
        void onArchive(String learnerId);
        /** Portal Move up (direction 1) / Move back (-1) row actions. */
        void onMoveLearner(String learnerId, int direction);
        /** Paste-import into the chosen grade/stream. */
        void onImport(String pasteText, String gradeId, String streamId);
    }

    /** Honest online-only copy for logins/reset (never faked offline). */
    public static final String LOGINS_ONLINE_ONLY =
            "Student and parent logins, and password resets, are done in "
                    + "the online school portal. They need the school "
                    + "server, so they cannot be created or reset offline "
                    + "and no password is stored on this device.";

    private final TextView message;
    private final EditText searchField;
    private final LinearLayout resultsColumn;
    private final TextView detailText;
    private final LinearLayout formColumn;
    private final EditText nameField;
    private final EditText rollField;
    private final Spinner genderSpinner;
    private final Spinner gradeSpinner;
    private final Spinner streamSpinner;
    private final EditText admissionField;
    private final CheckBox guardianToggle;
    private final LinearLayout guardianColumn;
    private final EditText guardianNameField;
    private final EditText guardianRelationshipField;
    private final EditText guardianPhoneField;
    private final EditText guardianEmailField;
    private final Spinner guardianChannelSpinner;
    private final EditText guardianNotesField;
    private final CheckBox confirmDuplicateBox;
    private final Button saveButton;
    private final Button archiveButton;
    private final List<Option> grades = new ArrayList<Option>();
    private final List<Option> streams = new ArrayList<Option>();
    private final Spinner filterGradeSpinner;
    private final Spinner filterStreamSpinner;
    private final LinearLayout importColumn;
    private final Spinner importGradeSpinner;
    private final Spinner importStreamSpinner;
    private final EditText importField;
    private final List<Option> importGrades = new ArrayList<Option>();
    private final List<Option> importStreams = new ArrayList<Option>();
    private List<LearnerRepository.Summary> lastResults =
            new ArrayList<LearnerRepository.Summary>();
    private boolean bindingFilters;
    private Listener listener;
    private String editingLearnerId;
    private String guardianContactId;
    private boolean readOnly;

    public LearnersView(Context context) {
        super(context);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(16), dp(24), dp(16), dp(24));
        TextView heading = PortalUi.serifHeading(context, "Learners", 30);
        column.addView(heading);
        TextView sub = PortalUi.muted(context,
                "Listed by roll number. Paste a spreadsheet, or upload "
                        + "Excel or CSV, to add a whole class. Student and "
                        + "parent logins can be created so families can "
                        + "view results.");
        PortalUi.topMargin(sub, 6);
        column.addView(sub);
        message = PortalUi.muted(context, "");
        PortalUi.topMargin(message, 6);
        column.addView(message);

        searchField = field(column, "Search name",
                InputType.TYPE_CLASS_TEXT);
        Button search = primaryButton(column, "Search");
        search.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) {
                    listener.onSearch(searchField.getText().toString());
                }
            }
        });
        // Portal learners filters: grade + stream above the roster.
        filterGradeSpinner = spinner(column, "Filter by grade",
                new String[]{"All grades"});
        filterStreamSpinner = spinner(column, "Filter by stream",
                new String[]{"All streams"});
        android.widget.AdapterView.OnItemSelectedListener filterListener =
                new android.widget.AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(
                            android.widget.AdapterView<?> parent, View view,
                            int position, long id) {
                        if (!bindingFilters) renderResults();
                    }
                    @Override public void onNothingSelected(
                            android.widget.AdapterView<?> parent) { }
                };
        filterGradeSpinner.setOnItemSelectedListener(filterListener);
        filterStreamSpinner.setOnItemSelectedListener(filterListener);
        resultsColumn = new LinearLayout(context);
        resultsColumn.setOrientation(LinearLayout.VERTICAL);

        detailText = PortalUi.body(context, "");
        PortalUi.topMargin(detailText, 12);

        // Portal order: search, roster table, then add/import below.
        PortalUi.topMargin(resultsColumn, 20);
        column.addView(resultsColumn);
        column.addView(detailText);
        formColumn = PortalUi.card(context);
        PortalUi.topMargin(formColumn, 20);
        column.addView(formColumn);
        TextView formHeading = PortalUi.cardTitle(context,
                "Register / edit learner");
        formColumn.addView(formHeading);
        nameField = field(formColumn, "Full name", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        rollField = field(formColumn, "Roll number", InputType.TYPE_CLASS_NUMBER);
        genderSpinner = spinner(formColumn, "Gender",
                new String[]{"Select gender", "MALE", "FEMALE"});
        gradeSpinner = spinner(formColumn, "Grade", new String[]{"Select grade"});
        streamSpinner = spinner(formColumn, "Stream", new String[]{"Select stream"});
        admissionField = field(formColumn,
                "Admission number (leave blank to be assigned on sync)",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);

        guardianToggle = new CheckBox(context);
        styleCheckBox(guardianToggle);
        guardianToggle.setText("Add guardian contact");
        guardianToggle.setMinHeight(dp(48));
        formColumn.addView(guardianToggle);
        guardianColumn = new LinearLayout(context);
        guardianColumn.setOrientation(LinearLayout.VERTICAL);
        guardianColumn.setVisibility(View.GONE);
        formColumn.addView(guardianColumn);
        guardianToggle.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                guardianColumn.setVisibility(
                        guardianToggle.isChecked() ? View.VISIBLE : View.GONE);
            }
        });
        guardianNameField = field(guardianColumn, "Guardian name",
                InputType.TYPE_CLASS_TEXT);
        guardianRelationshipField = field(guardianColumn, "Relationship",
                InputType.TYPE_CLASS_TEXT);
        guardianPhoneField = field(guardianColumn, "Guardian phone",
                InputType.TYPE_CLASS_PHONE);
        guardianEmailField = field(guardianColumn, "Guardian email",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        guardianChannelSpinner = spinner(guardianColumn, "Preferred contact",
                new String[]{"phone", "email", "in_person"});
        guardianNotesField = field(guardianColumn, "Guardian notes",
                InputType.TYPE_CLASS_TEXT);

        confirmDuplicateBox = new CheckBox(context);
        styleCheckBox(confirmDuplicateBox);
        confirmDuplicateBox.setText(
                "This is a different learner from the one already in this class");
        confirmDuplicateBox.setMinHeight(dp(48));
        confirmDuplicateBox.setVisibility(View.GONE);
        formColumn.addView(confirmDuplicateBox);

        saveButton = primaryButton(formColumn, "Save learner on this device");
        saveButton.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { submit(); }
        });
        Button clear = button(formColumn, "Clear form (register a new learner)");
        clear.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { clearForm(); }
        });
        archiveButton = button(formColumn, "Archive learner");
        archiveButton.setVisibility(View.GONE);
        archiveButton.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null && editingLearnerId != null) {
                    listener.onArchive(editingLearnerId);
                }
            }
        });

        // Portal paste/upload import, offline edition: paste rows
        // copied from a spreadsheet (or CSV text) into one class.
        importColumn = PortalUi.card(context);
        PortalUi.topMargin(importColumn, 20);
        column.addView(importColumn);
        importColumn.addView(PortalUi.cardTitle(context,
                "Import learners (paste)"));
        TextView importHint = PortalUi.muted(context,
                "Choose the grade and stream, then paste one learner per "
                        + "line copied from a spreadsheet or CSV: Full "
                        + "name, Gender (MALE/FEMALE), Admission number "
                        + "(optional), Roll number (optional). A header "
                        + "row is fine. If any line is wrong, nothing is "
                        + "imported and the line is named. Imported "
                        + "learners are saved on this device and queued "
                        + "to sync; logins are not created by import.");
        PortalUi.topMargin(importHint, 6);
        importColumn.addView(importHint);
        importGradeSpinner = spinner(importColumn, "Import into grade",
                new String[]{"Select grade"});
        importStreamSpinner = spinner(importColumn, "Import into stream",
                new String[]{"Select stream"});
        importField = new EditText(context);
        importField.setHint("Paste learner lines here");
        importField.setContentDescription("Paste learner lines here");
        importField.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        importField.setMinLines(4);
        importField.setGravity(android.view.Gravity.TOP);
        PortalUi.styleInput(importField);
        PortalUi.topMargin(importField, 12);
        importColumn.addView(importField);
        Button importButton = primaryButton(importColumn,
                "Import learners on this device");
        importButton.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener == null || readOnly) return;
                Option grade = selected(importGrades, importGradeSpinner);
                Option stream = selected(importStreams, importStreamSpinner);
                if (grade == null || stream == null) {
                    showMessage("Choose the grade and stream to import "
                            + "into first.");
                    return;
                }
                listener.onImport(importField.getText().toString(),
                        grade.id, stream.id);
            }
        });
        TextView loginsNote = PortalUi.muted(context, LOGINS_ONLINE_ONLY);
        PortalUi.topMargin(loginsNote, 12);
        importColumn.addView(loginsNote);

        addView(column);
    }

    public void setListener(Listener listener) { this.listener = listener; }

    public void showMessage(String text) { message.setText(text == null ? "" : text); }

    /** Parent/student: hide every write control. Repository enforces too. */
    public void setReadOnly(boolean readOnly) {
        this.readOnly = readOnly;
        formColumn.setVisibility(readOnly ? View.GONE : View.VISIBLE);
        importColumn.setVisibility(readOnly ? View.GONE : View.VISIBLE);
        renderResults();
    }

    public void setGrades(List<Option> options) {
        fill(grades, gradeSpinner, "Select grade", options);
        fill(importGrades, importGradeSpinner, "Select grade", options);
        bindingFilters = true;
        fill(new ArrayList<Option>(), filterGradeSpinner, "All grades", options);
        bindingFilters = false;
    }

    public void setStreams(List<Option> options) {
        fill(streams, streamSpinner, "Select stream", options);
        fill(importStreams, importStreamSpinner, "Select stream", options);
        bindingFilters = true;
        fill(new ArrayList<Option>(), filterStreamSpinner, "All streams", options);
        bindingFilters = false;
    }

    /** Clear the paste box after a successful import. */
    public void clearImport() {
        importField.setText("");
    }

    public void showResults(List<LearnerRepository.Summary> results) {
        lastResults = results == null
                ? new ArrayList<LearnerRepository.Summary>() : results;
        renderResults();
    }

    private void renderResults() {
        String gradeFilter = filterLabel(filterGradeSpinner, "All grades");
        String streamFilter = filterLabel(filterStreamSpinner, "All streams");
        List<LearnerRepository.Summary> results =
                new ArrayList<LearnerRepository.Summary>();
        for (LearnerRepository.Summary summary : lastResults) {
            if (gradeFilter != null && !gradeFilter.equals(summary.gradeName)) {
                continue;
            }
            if (streamFilter != null
                    && !streamFilter.equals(summary.streamName)) {
                continue;
            }
            results.add(summary);
        }
        resultsColumn.removeAllViews();
        if (results.isEmpty()) {
            TextView empty = PortalUi.muted(getContext(),
                    "No learners found on this device.");
            PortalUi.topMargin(empty, 12);
            resultsColumn.addView(empty);
            return;
        }
        // Portal table header: No. | Name | Admission no. |
        // Entry cohort | Gender | Report code. The report code is a
        // server-assigned report-access credential and is NOT synced
        // to this device, so the column says so honestly instead of
        // inventing or leaking a code.
        LinearLayout header = PortalUi.row(getContext());
        header.setBackgroundColor(BrandTokens.PAPER);
        header.setPadding(dp(12), dp(8), dp(12), dp(8));
        header.addView(tableHead("No.", 44));
        header.addView(tableHead("Name", 0));
        header.addView(tableHead("Admission no.", 96));
        header.addView(tableHead("Entry cohort", 84));
        header.addView(tableHead("Gender", 64));
        header.addView(tableHead("Report code", 92));
        // Portal table scrolls sideways on phone width instead of
        // squishing the Name column to nothing.
        LinearLayout tableColumn = new LinearLayout(getContext());
        tableColumn.setOrientation(LinearLayout.VERTICAL);
        tableColumn.addView(header);
        for (final LearnerRepository.Summary summary : results) {
            tableColumn.addView(PortalUi.divider(getContext(),
                    BrandTokens.LINE));
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackgroundColor(BrandTokens.CARD);
            row.setPadding(dp(12), dp(8), dp(12), dp(8));
            row.setContentDescription("Open " + summary.fullName);
            LinearLayout cells = PortalUi.row(getContext());
            cells.addView(tableCell(summary.roll == null
                    || summary.roll.trim().isEmpty() ? "\u2014"
                    : summary.roll.trim(), 44));
            LinearLayout nameCell = new LinearLayout(getContext());
            nameCell.setOrientation(LinearLayout.VERTICAL);
            nameCell.addView(PortalUi.bodySemibold(getContext(),
                    summary.fullName));
            String classLabel = (summary.gradeName == null ? ""
                    : summary.gradeName)
                    + (summary.streamName == null ? ""
                            : " " + summary.streamName);
            if (!classLabel.trim().isEmpty()) {
                TextView classLine = PortalUi.muted(getContext(),
                        classLabel.trim()
                                + (summary.pendingSync
                                        ? "  \u00b7  waiting to send" : ""));
                classLine.setTextSize(12);
                nameCell.addView(classLine);
            }
            cells.addView(nameCell, PortalUi.weighted());
            cells.addView(tableCell(summary.provisionalAdmission
                    ? "On sync" : summary.admissionNumber, 96));
            cells.addView(tableCell(summary.cohortYear == null
                    || summary.cohortYear.trim().isEmpty() ? "\u2014"
                    : summary.cohortYear.trim(), 84));
            cells.addView(tableCell(summary.gender == null ? "\u2014"
                    : summary.gender, 64));
            cells.addView(tableCell("Online only", 92));
            row.addView(cells);
            row.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (listener != null) listener.onOpenLearner(summary.id);
                }
            });
            if (!readOnly) {
                row.addView(rowActions(summary));
            }
            tableColumn.addView(row);
        }
        android.widget.HorizontalScrollView tableScroll =
                new android.widget.HorizontalScrollView(getContext());
        tableScroll.setHorizontalScrollBarEnabled(false);
        tableScroll.addView(tableColumn, new android.view.ViewGroup.LayoutParams(
                dp(652), android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        resultsColumn.addView(tableScroll);
        TextView count = PortalUi.muted(getContext(),
                results.size() + (results.size() == 1 ? " learner" : " learners")
                        + " shown. Scroll the table sideways for all columns. "
                        + "Report codes are shown in the online portal only; "
                        + "they are not saved on this device.");
        count.setTextSize(12);
        PortalUi.topMargin(count, 8);
        resultsColumn.addView(count);
    }

    /**
     * Portal per-row actions, offline-honest: Edit opens the form
     * below (Save), Move up/back and Archive queue through the
     * outbox, and Logins / Reset password explain the online-only
     * rule instead of pretending to work offline.
     */
    private View rowActions(final LearnerRepository.Summary summary) {
        LinearLayout actions = PortalUi.row(getContext());
        PortalUi.topMargin(actions, 4);
        actions.addView(actionButton("Edit", summary.fullName,
                new OnClickListener() {
                    @Override public void onClick(View v) {
                        if (listener != null) {
                            listener.onOpenLearner(summary.id);
                        }
                    }
                }));
        actions.addView(actionButton("Move up", summary.fullName,
                new OnClickListener() {
                    @Override public void onClick(View v) {
                        if (listener != null) {
                            listener.onMoveLearner(summary.id,
                                    LearnerMovePolicy.UP);
                        }
                    }
                }));
        actions.addView(actionButton("Move back", summary.fullName,
                new OnClickListener() {
                    @Override public void onClick(View v) {
                        if (listener != null) {
                            listener.onMoveLearner(summary.id,
                                    LearnerMovePolicy.BACK);
                        }
                    }
                }));
        actions.addView(actionButton("Archive", summary.fullName,
                new OnClickListener() {
                    @Override public void onClick(View v) {
                        if (listener != null) {
                            listener.onArchive(summary.id);
                        }
                    }
                }));
        actions.addView(actionButton("Logins", summary.fullName,
                new OnClickListener() {
                    @Override public void onClick(View v) {
                        showMessage(LOGINS_ONLINE_ONLY);
                    }
                }));
        actions.addView(actionButton("Reset password", summary.fullName,
                new OnClickListener() {
                    @Override public void onClick(View v) {
                        showMessage(LOGINS_ONLINE_ONLY);
                    }
                }));
        android.widget.HorizontalScrollView scroll =
                new android.widget.HorizontalScrollView(getContext());
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(actions);
        return scroll;
    }

    private Button actionButton(String label, String learnerName,
                                OnClickListener click) {
        Button button = PortalUi.smallGhostButton(getContext(), label);
        button.setContentDescription(label + " " + learnerName);
        button.setMinHeight(dp(48));
        button.setOnClickListener(click);
        return button;
    }

    private String filterLabel(Spinner spinner, String allLabel) {
        Object item = spinner.getSelectedItem();
        if (item == null) return null;
        String label = item.toString();
        return allLabel.equals(label) ? null : label;
    }

    private TextView tableHead(String label, int widthDp) {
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
        } else {
            view.setLayoutParams(PortalUi.weighted());
        }
        return view;
    }

    private TextView tableCell(String label, int widthDp) {
        TextView view = PortalUi.body(getContext(),
                label == null ? "\u2014" : label);
        view.setTextSize(13);
        view.setLayoutParams(new LinearLayout.LayoutParams(
                dp(widthDp), LinearLayout.LayoutParams.WRAP_CONTENT));
        return view;
    }

    public void showDetail(LearnerRepository.Detail detail) {
        if (detail == null || detail.summary == null) {
            detailText.setText("");
            return;
        }
        LearnerRepository.Summary s = detail.summary;
        StringBuilder text = new StringBuilder();
        text.append(s.fullName).append("\n");
        text.append(s.provisionalAdmission
                ? "Admission: assigned on sync"
                : "Admission: " + s.admissionNumber).append("\n");
        if (s.gender != null) text.append(s.gender).append("  ·  ");
        if (s.gradeName != null) text.append(s.gradeName).append("  ");
        if (s.streamName != null) text.append(s.streamName);
        if (s.pendingSync) text.append("\nWaiting to send to the school system.");
        if (detail.guardianVisible) {
            if (detail.guardians.isEmpty()) {
                text.append("\nGuardian: none saved on this device.");
            }
            for (LearnerRepository.Guardian guardian : detail.guardians) {
                text.append("\nGuardian: ").append(guardian.name == null
                        ? "" : guardian.name);
                if (guardian.relationship != null) {
                    text.append(" (").append(guardian.relationship).append(")");
                }
                if (guardian.phone != null) text.append("  ").append(guardian.phone);
                if (guardian.email != null) text.append("  ").append(guardian.email);
            }
        }
        detailText.setText(text.toString());
        if (!readOnly && detail.canEdit) {
            editingLearnerId = s.id;
            nameField.setText(s.fullName);
            genderSpinner.setSelection("FEMALE".equals(s.gender) ? 2 : 1);
            selectOption(grades, gradeSpinner, s.gradeId);
            selectOption(streams, streamSpinner, s.streamId);
            admissionField.setText(s.provisionalAdmission ? "" : s.admissionNumber);
            archiveButton.setVisibility(
                    detail.canArchive ? View.VISIBLE : View.GONE);
            if (detail.guardianVisible && !detail.guardians.isEmpty()) {
                LearnerRepository.Guardian guardian = detail.guardians.get(0);
                guardianContactId = guardian.contactId;
                guardianToggle.setChecked(true);
                guardianColumn.setVisibility(View.VISIBLE);
                guardianNameField.setText(guardian.name);
                guardianRelationshipField.setText(guardian.relationship);
                guardianPhoneField.setText(guardian.phone);
                guardianEmailField.setText(guardian.email);
            }
            showMessage("Editing " + s.fullName
                    + ". Enter the roll number, then save.");
        } else {
            editingLearnerId = null;
            archiveButton.setVisibility(View.GONE);
        }
    }

    /** Reveal the confirm box after a possible-duplicate refusal. */
    public void showDuplicateConfirmation(String existingName) {
        confirmDuplicateBox.setVisibility(View.VISIBLE);
        confirmDuplicateBox.setChecked(false);
        showMessage("A learner called " + existingName + " already exists in "
                + "this class. Tick the confirmation only if this is a "
                + "different learner, then save again.");
    }

    public void clearForm() {
        editingLearnerId = null;
        guardianContactId = null;
        nameField.setText("");
        rollField.setText("");
        genderSpinner.setSelection(0);
        gradeSpinner.setSelection(0);
        streamSpinner.setSelection(0);
        admissionField.setText("");
        guardianToggle.setChecked(false);
        guardianColumn.setVisibility(View.GONE);
        guardianNameField.setText("");
        guardianRelationshipField.setText("");
        guardianPhoneField.setText("");
        guardianEmailField.setText("");
        guardianNotesField.setText("");
        confirmDuplicateBox.setVisibility(View.GONE);
        confirmDuplicateBox.setChecked(false);
        archiveButton.setVisibility(View.GONE);
        detailText.setText("");
    }

    private void submit() {
        if (listener == null || readOnly) return;
        LearnerInput input = new LearnerInput();
        input.fullName = nameField.getText().toString();
        String rollText = rollField.getText().toString().trim();
        try {
            input.roll = rollText.isEmpty() ? null : Integer.valueOf(rollText);
        } catch (NumberFormatException e) {
            showMessage("Roll number must be 1 or higher.");
            return;
        }
        int genderIndex = genderSpinner.getSelectedItemPosition();
        input.gender = genderIndex == 1 ? "MALE" : genderIndex == 2 ? "FEMALE" : null;
        Option grade = selected(grades, gradeSpinner);
        Option stream = selected(streams, streamSpinner);
        input.gradeId = grade == null ? null : grade.id;
        input.streamId = stream == null ? null : stream.id;
        input.admissionNumber = admissionField.getText().toString();

        GuardianInput guardian = null;
        if (guardianToggle.isChecked()) {
            guardian = new GuardianInput();
            guardian.id = guardianContactId;
            guardian.name = guardianNameField.getText().toString();
            guardian.relationship = guardianRelationshipField.getText().toString();
            guardian.phone = guardianPhoneField.getText().toString();
            guardian.email = guardianEmailField.getText().toString();
            guardian.preferredChannel = String.valueOf(
                    guardianChannelSpinner.getSelectedItem());
            guardian.notes = guardianNotesField.getText().toString();
        }
        if (editingLearnerId == null) {
            listener.onRegister(input, guardian, confirmDuplicateBox.isChecked());
        } else {
            listener.onEdit(editingLearnerId, input, guardian);
        }
    }

    private EditText field(LinearLayout column, String hint, int inputType) {
        EditText field = new EditText(getContext());
        field.setHint(hint);
        field.setInputType(inputType);
        field.setContentDescription(hint);
        PortalUi.styleInput(field);
        column.addView(field);
        return field;
    }

    private void styleCheckBox(CheckBox box) {
        box.setTextSize(14);
        box.setTextColor(BrandTokens.INK);
        box.setTypeface(PortalUi.sans(getContext(), 400));
        PortalUi.topMargin(box, 8);
    }

    private Spinner spinner(LinearLayout column, String label, String[] values) {
        TextView text = PortalUi.filterLabel(getContext(), label);
        PortalUi.topMargin(text, 12);
        column.addView(text);
        Spinner spinner = new Spinner(getContext());
        PortalUi.styleSpinner(spinner);
        PortalUi.topMargin(spinner, 4);
        spinner.setContentDescription(label);
        spinner.setAdapter(PortalUi.spinnerAdapter(getContext(),
                java.util.Arrays.asList(values)));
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
        if (index <= 0 || index - 1 >= options.size()) return null;
        return options.get(index - 1);
    }

    private void selectOption(List<Option> options, Spinner spinner, String id) {
        for (int i = 0; i < options.size(); i++) {
            if (id != null && id.equals(options.get(i).id)) {
                spinner.setSelection(i + 1);
                return;
            }
        }
        spinner.setSelection(0);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
