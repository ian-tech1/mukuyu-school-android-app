package com.mukuyujuniorschool.portal.learners;

import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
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
        /** Portal bulk card: move selected to grade/stream. */
        void onBulkMove(List<String> learnerIds, String gradeId,
                        String streamId);
        /** Portal bulk card: archive selected (Super Admin). */
        void onBulkArchive(List<String> learnerIds);
        /** Portal archived card: restore one learner. */
        void onRestoreArchived(String learnerId);
        /** Portal archived card: reload archived list from device. */
        void onRefreshArchived(String query);
        /** Next roster page (same query/filters). */
        void onLoadMore();
        /** Next archived page (same archived query). */
        void onLoadMoreArchived(String query);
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
    private final Spinner filterYearSpinner;
    private final Spinner filterGradeSpinner;
    private final Spinner filterStreamSpinner;
    private final LinearLayout importColumn;
    private final Spinner importGradeSpinner;
    private final Spinner importStreamSpinner;
    private final EditText importField;
    private final List<Option> importGrades = new ArrayList<Option>();
    private final List<Option> importStreams = new ArrayList<Option>();
    private boolean explicitYearOptions;
    private String lastYearSelection = LearnerYearFilter.ALL_YEARS;
    private List<LearnerRepository.Summary> lastResults =
            new ArrayList<LearnerRepository.Summary>();
    private int resultsTotal = -1;
    private int archivedTotal = -1;
    private boolean bindingFilters;
    private final Button autoCreateButton;
    private final LinearLayout promoteCard;
    private final LinearLayout deleteCard;
    private final LinearLayout bulkCard;
    private final Spinner bulkGradeSpinner;
    private final Spinner bulkStreamSpinner;
    private final List<Option> bulkGrades = new ArrayList<Option>();
    private final List<Option> bulkStreams = new ArrayList<Option>();
    private final Button bulkMoveButton;
    private final Button bulkArchiveButton;
    private final LinearLayout archivedCard;
    private final EditText archivedSearchField;
    private final TextView archivedCount;
    private final LinearLayout archivedColumn;
    private List<LearnerRepository.Summary> lastArchived =
            new ArrayList<LearnerRepository.Summary>();
    private final java.util.Set<String> selectedIds =
            new java.util.LinkedHashSet<String>();
    private final TextView readOnlyNote;
    private final TextView importCount;
    private EditText archivedSearch;
    private TextView archivedCountView;
    private LinearLayout archivedRows;
    private boolean adminCards;
    private boolean superAdminCards;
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
        // Portal header action (admin / can-edit): logins themselves
        // stay online-only, so the tap explains that honestly.
        autoCreateButton = PortalUi.primaryButton(context,
                "Auto-create student logins");
        autoCreateButton.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                showMessage(LOGINS_ONLINE_ONLY);
            }
        });
        column.addView(autoCreateButton);
        message = PortalUi.muted(context, "");
        PortalUi.topMargin(message, 6);
        column.addView(message);

        // Portal header filters, in portal order: Year / Grade /
        // Stream selects with no visible labels (content descriptions
        // keep them accessible), in one row at the top, not stacked
        // full-width. Online, Year picks an academic-year placement;
        // placements are not synced to this device, so offline Year
        // filters by the entry cohort year saved on the learner (see
        // LearnerYearFilter) and says so in its accessible name and
        // the roster count line.
        LinearLayout filterRow = PortalUi.row(context);
        PortalUi.topMargin(filterRow, 8);
        column.addView(filterRow);
        LinearLayout yearCell = new LinearLayout(context);
        yearCell.setOrientation(LinearLayout.VERTICAL);
        filterRow.addView(yearCell, PortalUi.weighted());
        filterYearSpinner = spinnerNoLabel(yearCell,
                "Year (entry cohort saved on this device)",
                new String[]{LearnerYearFilter.ALL_YEARS});
        LinearLayout gradeCell = new LinearLayout(context);
        gradeCell.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams gradeParams = PortalUi.weighted();
        gradeParams.leftMargin = dp(8);
        filterRow.addView(gradeCell, gradeParams);
        filterGradeSpinner = spinnerNoLabel(gradeCell, "Grade",
                new String[]{"All grades"});
        LinearLayout streamCell = new LinearLayout(context);
        streamCell.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams streamParams = PortalUi.weighted();
        streamParams.leftMargin = dp(8);
        filterRow.addView(streamCell, streamParams);
        filterStreamSpinner = spinnerNoLabel(streamCell, "Stream",
                new String[]{"All streams"});
        android.widget.AdapterView.OnItemSelectedListener filterListener =
                new android.widget.AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(
                            android.widget.AdapterView<?> parent, View view,
                            int position, long id) {
                        if (bindingFilters) return;
                        // Grade/Stream filter in the repository query
                        // (like Year): filtering only the loaded page
                        // hid learners beyond the first 50, and the
                        // stream label ("Grade - Stream") never equals
                        // a summary stream name anyway.
                        if (listener != null) {
                            listener.onSearch(
                                    searchField.getText().toString());
                        } else {
                            renderResults();
                        }
                    }
                    @Override public void onNothingSelected(
                            android.widget.AdapterView<?> parent) { }
                };
        filterYearSpinner.setOnItemSelectedListener(
                new android.widget.AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(
                            android.widget.AdapterView<?> parent, View view,
                            int position, long id) {
                        if (bindingFilters) return;
                        // Spinner also reports its initial/restored
                        // selection; only a real change re-searches.
                        String now = selectedYear();
                        if (now.equals(lastYearSelection)) return;
                        lastYearSelection = now;
                        // Year filters in the repository query so it
                        // covers the whole roster, not only the page
                        // already loaded; without a listener (preview)
                        // fall back to filtering what is shown.
                        if (listener != null) {
                            listener.onSearch(
                                    searchField.getText().toString());
                        } else {
                            renderResults();
                        }
                    }
                    @Override public void onNothingSelected(
                            android.widget.AdapterView<?> parent) { }
                });
        filterGradeSpinner.setOnItemSelectedListener(filterListener);
        filterStreamSpinner.setOnItemSelectedListener(filterListener);
        // Portal role-gated cards, in portal order, before search:
        // promote (admin), delete-all (super), bulk, archived (super).
        promoteCard = buildPromoteCard(context);
        column.addView(promoteCard);
        deleteCard = buildDeleteCard(context);
        column.addView(deleteCard);
        bulkCard = new LinearLayout(context);
        bulkCard.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bulkInner = PortalUi.card(context);
        PortalUi.topMargin(bulkInner, 20);
        bulkCard.addView(bulkInner);
        bulkInner.addView(PortalUi.cardTitle(context,
                "Bulk promotion / demotion / stream change"));
        TextView bulkSub = PortalUi.muted(context,
                "Choose the destination academic year as well as grade "
                        + "and stream. Learners are placed only in that "
                        + "year; historical year placements remain "
                        + "separate.");
        PortalUi.topMargin(bulkSub, 6);
        bulkInner.addView(bulkSub);
        TextView bulkSub2 = PortalUi.muted(context,
                "Select several learners in the list below, then move "
                        + "them to any grade and stream. Their historical "
                        + "marks remain attached to their learner "
                        + "records. Offline, the move changes the current "
                        + "grade and stream; a destination-year placement "
                        + "is done in the online portal.");
        PortalUi.topMargin(bulkSub2, 6);
        bulkInner.addView(bulkSub2);
        bulkGradeSpinner = spinner(bulkInner, "Destination grade",
                new String[]{"Destination grade"});
        bulkStreamSpinner = spinner(bulkInner, "Destination stream",
                new String[]{"Destination stream"});
        bulkMoveButton = primaryButton(bulkInner, "Move 0 selected");
        bulkMoveButton.setEnabled(false);
        bulkMoveButton.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener == null || readOnly) return;
                Option grade = selected(bulkGrades, bulkGradeSpinner);
                Option stream = selected(bulkStreams, bulkStreamSpinner);
                if (selectedIds.isEmpty()) {
                    showMessage("Select one or more learners first.");
                    return;
                }
                if (grade == null || stream == null) {
                    showMessage("Choose a destination grade and stream.");
                    return;
                }
                listener.onBulkMove(new ArrayList<String>(selectedIds),
                        grade.id, stream.id);
            }
        });
        bulkArchiveButton = PortalUi.secondaryButton(context,
                "Archive selected");
        bulkArchiveButton.setTextColor(BrandTokens.BAD);
        bulkArchiveButton.setEnabled(false);
        bulkArchiveButton.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null && !readOnly
                        && !selectedIds.isEmpty()) {
                    listener.onBulkArchive(
                            new ArrayList<String>(selectedIds));
                }
            }
        });
        bulkInner.addView(bulkArchiveButton);
        column.addView(bulkCard);
        archivedCard = buildArchivedCard(context);
        archivedSearchField = archivedSearch;
        archivedCount = archivedCountView;
        archivedColumn = archivedRows;
        column.addView(archivedCard);
        applyAdminCardVisibility();
        LinearLayout searchRow = PortalUi.row(context);
        PortalUi.topMargin(searchRow, 16);
        column.addView(searchRow);
        LinearLayout searchCell = new LinearLayout(context);
        searchCell.setOrientation(LinearLayout.VERTICAL);
        searchRow.addView(searchCell, PortalUi.weighted());
        searchField = field(searchCell, "Search name",
                InputType.TYPE_CLASS_TEXT);
        Button search = PortalUi.primaryButton(context, "Search");
        LinearLayout.LayoutParams searchParams =
                new LinearLayout.LayoutParams(dp(96),
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        searchParams.leftMargin = dp(12);
        searchParams.topMargin = dp(10); // aligns with styled input
        search.setLayoutParams(searchParams);
        searchRow.addView(search);
        search.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) {
                    listener.onSearch(searchField.getText().toString());
                }
            }
        });
        resultsColumn = new LinearLayout(context);
        resultsColumn.setOrientation(LinearLayout.VERTICAL);
        TextView rosterPlaceholder = PortalUi.muted(context,
                "Loading learner records saved on this device\u2026");
        PortalUi.topMargin(rosterPlaceholder, 12);
        resultsColumn.addView(rosterPlaceholder);

        detailText = PortalUi.body(context, "");
        PortalUi.topMargin(detailText, 12);

        // Portal order: search, add form, import card, roster table.
        PortalUi.topMargin(resultsColumn, 20);
        formColumn = PortalUi.card(context);
        PortalUi.topMargin(formColumn, 20);
        TextView formHeading = PortalUi.cardTitle(context,
                "Register / edit learner");
        formColumn.addView(formHeading);
        nameField = field(formColumn, "Full name", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        rollField = field(formColumn, "Roll number", InputType.TYPE_CLASS_NUMBER);
        genderSpinner = spinner(formColumn, "Gender",
                new String[]{"Select gender", "Female", "Male"});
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

        saveButton = primaryButton(formColumn, "Add learner");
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
        importColumn.addView(PortalUi.eyebrow(context,
                "ROSTER SPREADSHEET", BrandTokens.INFO));
        TextView importTitle = PortalUi.cardTitle(context,
                "Paste or upload learners");
        PortalUi.topMargin(importTitle, 6);
        importColumn.addView(importTitle);
        TextView importPill = PortalUi.chip(context,
                "Excel-ready \u00b7 preview first");
        PortalUi.topMargin(importPill, 8);
        importColumn.addView(importPill);
        TextView importHint = PortalUi.muted(context,
                "Paste directly from Excel or upload .xlsx / CSV. "
                        + "Columns: roll, learner name, gender and stream. "
                        + "Review the preview before saving. On this "
                        + "device, paste one learner per line: Full name, "
                        + "Gender (MALE/FEMALE), Admission number "
                        + "(optional), Roll number (optional). If any line "
                        + "is wrong, nothing is imported and the line is "
                        + "named. Logins are not created by import.");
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
        importCount = PortalUi.bodySemibold(context,
                "0 learner rows ready");
        PortalUi.topMargin(importCount, 8);
        importColumn.addView(importCount);
        importField.addTextChangedListener(
                new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(
                            CharSequence s, int a, int b, int c) { }
                    @Override public void onTextChanged(
                            CharSequence s, int a, int b, int c) { }
                    @Override public void afterTextChanged(
                            android.text.Editable s) {
                        int rows = 0;
                        for (String line : s.toString().split("\n")) {
                            if (!line.trim().isEmpty()) rows++;
                        }
                        importCount.setText(rows + " learner row"
                                + (rows == 1 ? "" : "s") + " ready");
                    }
                });
        Button importButton = primaryButton(importColumn,
                "Update the roll");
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

        // Portal arrangement (2026-12-21 tour): add row first,
        // then paste/upload import, then the roster table. Edit
        // scrolls back up to this form (see showDetail).
        column.addView(formColumn);
        column.addView(importColumn);
        column.addView(detailText);
        column.addView(resultsColumn);
        readOnlyNote = PortalUi.muted(context,
                "You can view this stream. Adding learners is for the "
                        + "admin or its class teacher.");
        PortalUi.topMargin(readOnlyNote, 20);
        readOnlyNote.setVisibility(View.GONE);
        column.addView(readOnlyNote);
        addView(column);
    }

    public void setListener(Listener listener) { this.listener = listener; }

    public void showMessage(String text) { message.setText(text == null ? "" : text); }

    /** Initial-load message; cleared once results arrive. */
    public static final String LOADING_MESSAGE =
            "Loading learner records saved on this device...";

    /** Clear the loading message only (never a result/refusal). */
    public void clearLoadingMessage() {
        if (LOADING_MESSAGE.equals(String.valueOf(message.getText()))) {
            message.setText("");
        }
    }

    /** Parent/student: hide every write control. Repository enforces too. */
    public void setReadOnly(boolean readOnly) {
        this.readOnly = readOnly;
        formColumn.setVisibility(readOnly ? View.GONE : View.VISIBLE);
        importColumn.setVisibility(readOnly ? View.GONE : View.VISIBLE);
        readOnlyNote.setVisibility(readOnly ? View.VISIBLE : View.GONE);
        autoCreateButton.setVisibility(readOnly ? View.GONE : View.VISIBLE);
        applyAdminCardVisibility();
        renderResults();
    }

    /** Portal role-gated cards: promote (admin), delete/bulk/archived. */
    public void setAdminCards(boolean admin, boolean superAdmin) {
        adminCards = admin;
        superAdminCards = superAdmin;
        applyAdminCardVisibility();
    }

    private void applyAdminCardVisibility() {
        promoteCard.setVisibility(adminCards && !readOnly
                ? View.VISIBLE : View.GONE);
        deleteCard.setVisibility(superAdminCards && !readOnly
                ? View.VISIBLE : View.GONE);
        bulkCard.setVisibility(superAdminCards && !readOnly
                ? View.VISIBLE : View.GONE);
        archivedCard.setVisibility(superAdminCards && !readOnly
                ? View.VISIBLE : View.GONE);
    }

    private LinearLayout buildPromoteCard(Context context) {
        LinearLayout card = PortalUi.card(context);
        PortalUi.topMargin(card, 20);
        card.addView(PortalUi.cardTitle(context,
                "End of year \u2014 promote this class"));
        TextView sub = PortalUi.muted(context,
                "Choose the destination grade and see the destination "
                        + "academic year before promoting. Example: Grade 7 "
                        + "North in 2026 should progress to Grade 8 North "
                        + "in 2027, then Grade 9 North in 2028; repeats "
                        + "should be handled by an explicit placement "
                        + "decision. Historical marks stay permanently.");
        PortalUi.topMargin(sub, 6);
        card.addView(sub);
        Button promote = PortalUi.primaryButton(context, "Promote class");
        promote.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                showMessage("Promoting a class into a destination "
                        + "academic year is done in the online school "
                        + "portal; year placements are not saved on this "
                        + "device. Bulk move below changes grade and "
                        + "stream for the current placement.");
            }
        });
        card.addView(promote);
        return card;
    }

    private LinearLayout buildDeleteCard(Context context) {
        LinearLayout card = PortalUi.card(context);
        PortalUi.topMargin(card, 20);
        TextView title = PortalUi.cardTitle(context,
                "Delete all learner details in a class");
        title.setTextColor(BrandTokens.BAD);
        card.addView(title);
        TextView sub = PortalUi.muted(context,
                "Super admin only. This permanently removes every learner "
                        + "in the selected class together with their marks, "
                        + "logins and parent links. A safety copy of the "
                        + "whole school is saved first, and can be restored "
                        + "from Settings.");
        PortalUi.topMargin(sub, 6);
        card.addView(sub);
        Button delete = PortalUi.secondaryButton(context,
                "Delete everything in this class");
        delete.setTextColor(BrandTokens.BAD);
        delete.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                showMessage("Deleting a whole class is done in the "
                        + "online school portal, where the safety copy "
                        + "is saved first. It cannot be done offline.");
            }
        });
        card.addView(delete);
        return card;
    }

    private LinearLayout buildArchivedCard(Context context) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(PortalUi.rounded(0xFFFFFBEB, 0xFFFDE68A,
                PortalUi.RADIUS_2XL, context));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        PortalUi.topMargin(card, 20);
        card.addView(PortalUi.cardTitle(context,
                "Archived learners \u00b7 restore"));
        TextView sub = PortalUi.muted(context,
                "Restore a learner archived from the active list. Their "
                        + "admission number, marks, cohort, report code, "
                        + "parent links and movement history remain "
                        + "unchanged.");
        PortalUi.topMargin(sub, 6);
        card.addView(sub);
        archivedCountView = PortalUi.chip(context, "0 archived");
        PortalUi.topMargin(archivedCountView, 8);
        card.addView(archivedCountView);
        archivedSearch = new EditText(context);
        archivedSearch.setHint(
                "Search archived names or admission number");
        archivedSearch.setSingleLine(true);
        archivedSearch.setContentDescription(
                "Search archived names or admission number");
        PortalUi.styleInput(archivedSearch);
        // Long portal hint must fit the card at 360dp, not clip.
        archivedSearch.setTextSize(13);
        card.addView(archivedSearch);
        Button refresh = PortalUi.secondaryButton(context,
                "Refresh archived list");
        refresh.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) {
                    listener.onRefreshArchived(
                            archivedSearchField.getText().toString());
                }
            }
        });
        card.addView(refresh);
        archivedRows = new LinearLayout(context);
        archivedRows.setOrientation(LinearLayout.VERTICAL);
        card.addView(archivedRows);
        return card;
    }

    /** Archived learners on this device, with portal Restore rows. */
    public void showArchived(List<LearnerRepository.Summary> archived) {
        showArchived(archived, archived == null ? 0 : archived.size());
    }

    public void showArchived(List<LearnerRepository.Summary> archived,
                             int total) {
        lastArchived = archived == null
                ? new ArrayList<LearnerRepository.Summary>()
                : new ArrayList<LearnerRepository.Summary>(archived);
        archivedTotal = total;
        renderArchived();
    }

    /** Append the next archived page; duplicates by id are dropped. */
    public void appendArchived(List<LearnerRepository.Summary> page,
                               int total) {
        archivedTotal = total;
        if (page != null) {
            java.util.Set<String> seen = new java.util.HashSet<String>();
            for (LearnerRepository.Summary row : lastArchived) {
                seen.add(row.id);
            }
            for (LearnerRepository.Summary row : page) {
                if (seen.add(row.id)) lastArchived.add(row);
            }
        }
        renderArchived();
    }

    private void renderArchived() {
        archivedCount.setText(archivedTotal > lastArchived.size()
                ? lastArchived.size() + " of " + archivedTotal
                        + " archived"
                : lastArchived.size() + " archived");
        archivedColumn.removeAllViews();
        if (lastArchived.isEmpty()) {
            TextView empty = PortalUi.muted(getContext(),
                    "No archived learners found.");
            PortalUi.topMargin(empty, 12);
            archivedColumn.addView(empty);
            return;
        }
        for (final LearnerRepository.Summary summary : lastArchived) {
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackground(PortalUi.rounded(BrandTokens.WHITE,
                    0xFFFDE68A, PortalUi.RADIUS_XL, getContext()));
            row.setPadding(dp(12), dp(12), dp(12), dp(12));
            PortalUi.topMargin(row, 8);
            row.addView(PortalUi.bodySemibold(getContext(),
                    summary.fullName));
            String detail = (summary.gradeName == null ? ""
                    : summary.gradeName)
                    + (summary.streamName == null ? ""
                            : " \u00b7 " + summary.streamName)
                    + " \u00b7 Admission "
                    + (summary.provisionalAdmission
                            ? "not assigned" : summary.admissionNumber);
            TextView detailView = PortalUi.muted(getContext(),
                    detail.trim());
            detailView.setTextSize(12);
            row.addView(detailView);
            Button restore = PortalUi.primaryButton(getContext(),
                    "Restore learner");
            restore.setContentDescription(
                    "Restore learner " + summary.fullName);
            restore.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (listener != null && !readOnly) {
                        listener.onRestoreArchived(summary.id);
                    }
                }
            });
            row.addView(restore);
            archivedColumn.addView(row);
        }
        if (archivedTotal > lastArchived.size()) {
            Button more = PortalUi.secondaryButton(getContext(),
                    "Show more archived (" + lastArchived.size()
                            + " of " + archivedTotal + ")");
            more.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (listener != null) {
                        listener.onLoadMoreArchived(
                                archivedSearchField.getText().toString());
                    }
                }
            });
            archivedColumn.addView(more);
        }
    }

    /** Clear bulk selection after a bulk move/archive. */
    public void clearSelection() {
        selectedIds.clear();
        updateBulkButtons();
        renderResults();
    }

    private void updateBulkButtons() {
        bulkMoveButton.setText("Move " + selectedIds.size() + " selected");
        bulkMoveButton.setEnabled(!selectedIds.isEmpty());
        bulkArchiveButton.setEnabled(!selectedIds.isEmpty());
    }

    public void setGrades(List<Option> options) {
        fill(grades, gradeSpinner, "Select grade", options);
        fill(importGrades, importGradeSpinner, "Select grade", options);
        fill(bulkGrades, bulkGradeSpinner, "Destination grade", options);
        bindingFilters = true;
        fillFilter(filterGradeSpinner, "All grades", options);
        bindingFilters = false;
    }

    public void setStreams(List<Option> options) {
        fill(streams, streamSpinner, "Select stream", options);
        fill(importStreams, importStreamSpinner, "Select stream", options);
        fill(bulkStreams, bulkStreamSpinner, "Destination stream",
                options);
        bindingFilters = true;
        fillFilter(filterStreamSpinner, "All streams", options);
        bindingFilters = false;
    }

    /** Clear the paste box after a successful import. */
    public void clearImport() {
        importField.setText("");
    }

    public void showResults(List<LearnerRepository.Summary> results) {
        showResults(results, results == null ? 0 : results.size());
    }

    public void showResults(List<LearnerRepository.Summary> results,
                            int total) {
        lastResults = results == null
                ? new ArrayList<LearnerRepository.Summary>()
                : new ArrayList<LearnerRepository.Summary>(results);
        resultsTotal = total;
        if (!explicitYearOptions) {
            // Host did not supply roster-wide options: derive them
            // from what is loaded rather than offering nothing.
            applyYearOptions(LearnerYearFilter.options(lastResults));
        }
        renderResults();
    }

    /** Append the next roster page; duplicates by id are dropped. */
    public void appendResults(List<LearnerRepository.Summary> page,
                              int total) {
        resultsTotal = total;
        if (page != null) {
            java.util.Set<String> seen = new java.util.HashSet<String>();
            for (LearnerRepository.Summary row : lastResults) {
                seen.add(row.id);
            }
            for (LearnerRepository.Summary row : page) {
                if (seen.add(row.id)) lastResults.add(row);
            }
        }
        renderResults();
    }

    /** Selected Grade filter id, or null for All grades. */
    public String selectedGradeId() {
        Option option = selected(grades, filterGradeSpinner);
        return option == null ? null : option.id;
    }

    /** Selected Stream filter id, or null for All streams. */
    public String selectedStreamId() {
        Option option = selected(streams, filterStreamSpinner);
        return option == null ? null : option.id;
    }

    /** Currently selected Year entry (LearnerYearFilter values). */
    public String selectedYear() {
        Object item = filterYearSpinner.getSelectedItem();
        return item == null ? LearnerYearFilter.ALL_YEARS
                : item.toString();
    }

    /**
     * Roster-wide Year entries from the repository (every cohort year
     * on device for this actor). Selection is preserved when it
     * still exists, so a refresh never silently resets the filter.
     */
    public void setYearOptions(List<String> options) {
        explicitYearOptions = true;
        applyYearOptions(options == null || options.isEmpty()
                ? LearnerYearFilter.options(lastResults) : options);
    }

    private void applyYearOptions(List<String> options) {
        String selected = selectedYear();
        bindingFilters = true;
        filterYearSpinner.setAdapter(filterAdapter(options));
        int index = options.indexOf(selected);
        filterYearSpinner.setSelection(index >= 0 ? index : 0);
        lastYearSelection = selectedYear();
        bindingFilters = false;
    }

    private void renderResults() {
        Object yearItem = filterYearSpinner.getSelectedItem();
        String yearFilter = yearItem == null
                ? LearnerYearFilter.ALL_YEARS : yearItem.toString();
        // Year/Grade/Stream were applied in the repository query;
        // re-filtering the loaded page here would hide rows again.
        boolean gradeFilter = selectedGradeId() != null;
        boolean streamFilter = selectedStreamId() != null;
        List<LearnerRepository.Summary> results =
                new ArrayList<LearnerRepository.Summary>(lastResults);
        resultsColumn.removeAllViews();
        if (results.isEmpty()) {
            boolean filtered = !LearnerYearFilter.ALL_YEARS.equals(yearFilter)
                    || gradeFilter || streamFilter;
            TextView empty = PortalUi.muted(getContext(),
                    filtered
                            ? "No learners match the Year, Grade and "
                                    + "Stream filters above. Choose "
                                    + "\u201cAll years\u201d to see every "
                                    + "learner saved on this device."
                            : "No learners found on this device.");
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
        final List<LearnerRepository.Summary> shown = results;
        CheckBox selectAll = new CheckBox(getContext());
        selectAll.setContentDescription("Select all learners shown");
        selectAll.setLayoutParams(new LinearLayout.LayoutParams(
                dp(com.mukuyujuniorschool.portal.shell
                        .DesktopTableGeometry.LEARNERS_COLUMN_DP[0]),
                LinearLayout.LayoutParams.WRAP_CONTENT));
        boolean allSelected = !shown.isEmpty();
        for (LearnerRepository.Summary summary : shown) {
            if (!selectedIds.contains(summary.id)) allSelected = false;
        }
        selectAll.setChecked(allSelected);
        selectAll.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (((CheckBox) v).isChecked()) {
                    for (LearnerRepository.Summary summary : shown) {
                        selectedIds.add(summary.id);
                    }
                } else {
                    for (LearnerRepository.Summary summary : shown) {
                        selectedIds.remove(summary.id);
                    }
                }
                updateBulkButtons();
                renderResults();
            }
        });
        // One shared column geometry for header and body
        // (DesktopTableGeometry): Name is a fixed column, not
        // weighted independently in header and body.
        int[] learnerCols = com.mukuyujuniorschool.portal.shell
                .DesktopTableGeometry.LEARNERS_COLUMN_DP;
        header.addView(selectAll);
        header.addView(tableHead("No.", learnerCols[1]));
        header.addView(tableHead("Name", learnerCols[2]));
        header.addView(tableHead("Admission no.", learnerCols[3]));
        header.addView(tableHead("Entry cohort", learnerCols[4]));
        header.addView(tableHead("Gender", learnerCols[5]));
        header.addView(tableHead("Report code", learnerCols[6]));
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
            CheckBox select = new CheckBox(getContext());
            select.setContentDescription("Select " + summary.fullName);
            select.setLayoutParams(new LinearLayout.LayoutParams(
                    dp(learnerCols[0]),
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            select.setChecked(selectedIds.contains(summary.id));
            select.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (((CheckBox) v).isChecked()) {
                        selectedIds.add(summary.id);
                    } else {
                        selectedIds.remove(summary.id);
                    }
                    updateBulkButtons();
                }
            });
            cells.addView(select);
            cells.addView(tableCell(summary.roll == null
                    || summary.roll.trim().isEmpty() ? "\u2014"
                    : summary.roll.trim(), learnerCols[1]));
            LinearLayout nameCell = new LinearLayout(getContext());
            nameCell.setOrientation(LinearLayout.VERTICAL);
            TextView nameView = PortalUi.bodySemibold(getContext(),
                    summary.fullName);
            nameView.setSingleLine(true);
            nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            // Match the column width so a long name ellipsises
            // inside it instead of drawing over Admission no.
            nameView.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            nameCell.addView(nameView);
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
                classLine.setSingleLine(true);
                classLine.setEllipsize(
                        android.text.TextUtils.TruncateAt.END);
                classLine.setLayoutParams(new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
                nameCell.addView(classLine);
            }
            nameCell.setLayoutParams(new LinearLayout.LayoutParams(
                    dp(learnerCols[2]),
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            cells.addView(nameCell);
            cells.addView(tableCell(summary.provisionalAdmission
                    ? "On sync" : summary.admissionNumber, learnerCols[3]));
            cells.addView(tableCell(summary.cohortYear == null
                    || summary.cohortYear.trim().isEmpty() ? "\u2014"
                    : "Grade 7\u20139 entry "
                            + summary.cohortYear.trim(), learnerCols[4]));
            cells.addView(tableCell(summary.gender == null ? "\u2014"
                    : summary.gender, learnerCols[5]));
            cells.addView(tableCell("Online only", learnerCols[6]));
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
                dp(com.mukuyujuniorschool.portal.shell
                        .DesktopTableGeometry.learnersTableWidthDp()),
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        resultsColumn.addView(tableScroll);
        TextView count = PortalUi.muted(getContext(),
                (resultsTotal > results.size()
                        ? results.size() + " of " + resultsTotal
                                + " learners shown. "
                        : results.size()
                                + (results.size() == 1 ? " learner"
                                        : " learners") + " shown. ")
                        + "Scroll the table sideways for all columns. "
                        + (LearnerYearFilter.ALL_YEARS.equals(yearFilter)
                                ? ""
                                : "Year here is the entry cohort saved on "
                                        + "this device; year placements are "
                                        + "in the online portal. ")
                        + "Report codes are shown in the online portal only; "
                        + "they are not saved on this device.");
        count.setTextSize(12);
        PortalUi.topMargin(count, 8);
        resultsColumn.addView(count);
        if (resultsTotal > lastResults.size()) {
            Button more = PortalUi.secondaryButton(getContext(),
                    "Show more learners (" + lastResults.size()
                            + " of " + resultsTotal + ")");
            more.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (listener != null) listener.onLoadMore();
                }
            });
            resultsColumn.addView(more);
        }
    }

    /**
     * Portal per-row actions, offline-honest: Edit opens the form
     * above (Save), Move up/back and Archive queue through the
     * outbox, and Logins / Reset password explain the online-only
     * rule instead of pretending to work offline.
     */
    private View rowActions(final LearnerRepository.Summary summary) {
        LinearLayout actions = PortalUi.row(getContext());
        PortalUi.topMargin(actions, 4);
        actions.addView(actionButton("Edit", summary.fullName, false,
                new OnClickListener() {
                    @Override public void onClick(View v) {
                        if (listener != null) {
                            listener.onOpenLearner(summary.id);
                        }
                    }
                }));
        actions.addView(actionButton("Move up", summary.fullName, false,
                new OnClickListener() {
                    @Override public void onClick(View v) {
                        if (listener != null) {
                            listener.onMoveLearner(summary.id,
                                    LearnerMovePolicy.UP);
                        }
                    }
                }));
        actions.addView(actionButton("Move back", summary.fullName, false,
                new OnClickListener() {
                    @Override public void onClick(View v) {
                        if (listener != null) {
                            listener.onMoveLearner(summary.id,
                                    LearnerMovePolicy.BACK);
                        }
                    }
                }));
        actions.addView(actionButton("Reset password", summary.fullName,
                false, new OnClickListener() {
                    @Override public void onClick(View v) {
                        showMessage(LOGINS_ONLINE_ONLY);
                    }
                }));
        actions.addView(actionButton("Logins", summary.fullName, false,
                new OnClickListener() {
                    @Override public void onClick(View v) {
                        showMessage(LOGINS_ONLINE_ONLY);
                    }
                }));
        actions.addView(actionButton("Archive", summary.fullName, true,
                new OnClickListener() {
                    @Override public void onClick(View v) {
                        if (listener != null) {
                            listener.onArchive(summary.id);
                        }
                    }
                }));
        android.widget.HorizontalScrollView scroll =
                new android.widget.HorizontalScrollView(getContext());
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(actions);
        return scroll;
    }

    /** Portal row action: text-sm semibold info (Archive in bad). */
    private Button actionButton(String label, String learnerName,
                                boolean destructive,
                                OnClickListener click) {
        Button button = new Button(getContext());
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(PortalUi.sans(getContext(), 600));
        button.setTextColor(destructive
                ? BrandTokens.BAD : BrandTokens.INFO);
        button.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        button.setPadding(dp(8), dp(8), dp(8), dp(8));
        button.setMinHeight(dp(48));
        button.setContentDescription(label + " " + learnerName);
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
            genderSpinner.setSelection("FEMALE".equals(s.gender) ? 1 : 2);
            saveButton.setText("Save");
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
            // The form sits above the roster (portal order); bring
            // it into view so Edit never looks like it did nothing.
            post(new Runnable() {
                @Override public void run() {
                    smoothScrollTo(0, Math.max(0, formColumn.getTop()
                            - dp(16)));
                }
            });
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
        saveButton.setText("Add learner");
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
        input.gender = genderIndex == 1 ? "FEMALE" : genderIndex == 2 ? "MALE" : null;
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

    /** Portal filter select: no visible label, accessible name kept. */
    private Spinner spinnerNoLabel(LinearLayout column, String label,
                                   String[] values) {
        Spinner spinner = new Spinner(getContext());
        PortalUi.styleSpinner(spinner);
        // Three selects share one phone-width row: tighter padding
        // than a full-width select so "All streams" is not clipped.
        spinner.setPadding(dp(8), 0, dp(22), 0);
        spinner.setContentDescription(label);
        spinner.setAdapter(filterAdapter(
                java.util.Arrays.<Object>asList((Object[]) values)));
        column.addView(spinner);
        return spinner;
    }

    /**
     * Adapter for the Year/Grade/Stream header selects: 13sp closed
     * text with no extra padding (fits "All streams" in a third of
     * 360dp), full 14sp/48dp dropdown rows where the whole label
     * always shows.
     */
    private <T> ArrayAdapter<T> filterAdapter(List<T> items) {
        final Context context = getContext();
        return new ArrayAdapter<T>(context,
                android.R.layout.simple_spinner_item, items) {
            @Override public View getView(int position, View convertView,
                    ViewGroup parent) {
                TextView view = (TextView) super.getView(
                        position, convertView, parent);
                view.setTypeface(PortalUi.sans(context, 400));
                view.setTextSize(13);
                view.setTextColor(BrandTokens.INK);
                view.setMinHeight(dp(44));
                view.setGravity(android.view.Gravity.CENTER_VERTICAL);
                view.setPadding(0, 0, 0, 0);
                view.setSingleLine(true);
                view.setEllipsize(
                        android.text.TextUtils.TruncateAt.END);
                return view;
            }
            @Override public View getDropDownView(int position,
                    View convertView, ViewGroup parent) {
                TextView view = (TextView) super.getDropDownView(
                        position, convertView, parent);
                view.setTypeface(PortalUi.sans(context, 400));
                view.setTextSize(14);
                view.setTextColor(BrandTokens.INK);
                view.setMinHeight(dp(48));
                view.setGravity(android.view.Gravity.CENTER_VERTICAL);
                view.setPadding(dp(16), 0, dp(8), 0);
                view.setSingleLine(false);
                view.setEllipsize(null);
                view.setBackgroundColor(BrandTokens.CARD);
                return view;
            }
        };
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

    /** Header-filter variant of fill(): compact adapter, same shape. */
    private void fillFilter(Spinner spinner, String placeholder,
                            List<Option> options) {
        List<Option> display = new ArrayList<Option>();
        display.add(new Option(null, placeholder));
        if (options != null) display.addAll(options);
        spinner.setAdapter(filterAdapter(display));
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
