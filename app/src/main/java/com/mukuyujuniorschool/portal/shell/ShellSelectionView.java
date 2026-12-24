package com.mukuyujuniorschool.portal.shell;

import android.app.DatePickerDialog;
import android.content.Context;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Class/subject/exam/year/term/date/learner pickers backed by the
 * structured DAOs through {@link ShellDataGateway}. Options load
 * asynchronously; streams reload when the grade changes and learners
 * when the stream changes, so a stale cross-class pick can never be
 * saved. 48dp targets, labelled spinners for TalkBack, works in
 * portrait on the Redmi 14C (portal filter grid: two pickers per
 * row, captions above, no clipped columns at 360dp).
 */
public final class ShellSelectionView extends LinearLayout {
    public enum Field { GRADE, STREAM, SUBJECT, EXAM, YEAR, TERM, DATE, LEARNER }

    public interface Listener {
        void onSelectionChanged(ShellSelection selection);
    }

    private final ShellDataGateway gateway;
    private final ShellSelection selection;
    private final Listener listener;
    /**
     * Overview scope mode: portal Grade/Stream selects start with
     * "All grades" / "All streams" (null ids) and never auto-pick the
     * first class. Other screens keep concrete defaults.
     */
    private final boolean allScope;
    private final TextView status;
    private Spinner gradeSpinner;
    private Spinner streamSpinner;
    private Spinner subjectSpinner;
    private Spinner examSpinner;
    private Spinner yearSpinner;
    private Spinner termSpinner;
    private Spinner learnerSpinner;
    private Button dateButton;
    private List<ShellDataGateway.Option> grades = new ArrayList<ShellDataGateway.Option>();
    private List<ShellDataGateway.Option> streams = new ArrayList<ShellDataGateway.Option>();
    private List<ShellDataGateway.Option> subjects = new ArrayList<ShellDataGateway.Option>();
    private List<ShellDataGateway.Option> exams = new ArrayList<ShellDataGateway.Option>();
    private List<ShellDataGateway.Option> years = new ArrayList<ShellDataGateway.Option>();
    private List<ShellDataGateway.Option> terms = new ArrayList<ShellDataGateway.Option>();
    private List<ShellDataGateway.Option> learners = new ArrayList<ShellDataGateway.Option>();
    private boolean binding;
    // Async option loads run on a multi-thread gateway pool, so
    // callbacks can land out of order after a quick picker change.
    // Only the latest request of each kind may bind options or
    // auto-pick; a stale callback must not resurrect the previous
    // grade's streams/learners under the new selection.
    private int streamsRequest;
    private int learnersRequest;

    public ShellSelectionView(Context context, ShellDataGateway gateway,
                              ShellSelection selection, Listener listener,
                              Field... fields) {
        this(context, gateway, selection, listener, false, fields);
    }

    public ShellSelectionView(Context context, ShellDataGateway gateway,
                              ShellSelection selection, Listener listener,
                              boolean allScope, Field... fields) {
        super(context);
        this.gateway = gateway;
        this.selection = selection;
        this.listener = listener;
        this.allScope = allScope;
        setOrientation(VERTICAL);
        // Portal selects sit directly on the page (inputClass boxes
        // in a grid), not inside a card.
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.topMargin = dp(12);
        setLayoutParams(cardParams);
        status = new TextView(context);
        status.setTextColor(BrandTokens.MUTED_IN_CARD);
        status.setTextSize(12);
        status.setTypeface(PortalUi.sans(context, 400));
        addView(status);
        // Portal filter arrangement is a grid row (e.g. Enter marks
        // year/term/exam/grade/stream/subject, Overview scope
        // year/term/grade/stream), not six stacked full-width
        // selects pushing the sheet/roster below the fold. Pair
        // selects two per row in field order; date/learner keep a
        // full-width row of their own.
        LinearLayout pairRow = null;
        for (Field field : fields) {
            if (field == Field.DATE || field == Field.LEARNER) {
                pairRow = null;
                if (field == Field.DATE) addDatePicker();
                else addLearnerPicker();
                continue;
            }
            if (pairRow == null) {
                pairRow = PortalUi.row(getContext());
                PortalUi.topMargin(pairRow, 12);
                addView(pairRow);
            }
            LinearLayout cell = new LinearLayout(getContext());
            cell.setOrientation(VERTICAL);
            LayoutParams cellParams = PortalUi.weighted();
            if (pairRow.getChildCount() > 0) cellParams.leftMargin = dp(12);
            pairRow.addView(cell, cellParams);
            switch (field) {
                case GRADE: gradeSpinner = addSpinner(cell,
                        allScope ? "Grade" : "Class"); break;
                case STREAM: streamSpinner = addSpinner(cell, "Stream"); break;
                case SUBJECT: subjectSpinner = addSpinner(cell, "Subject"); break;
                case EXAM: examSpinner = addSpinner(cell, "Exam"); break;
                case YEAR: yearSpinner = addSpinner(cell, "Year"); break;
                case TERM: termSpinner = addSpinner(cell, "Term"); break;
                default: break;
            }
            if (pairRow.getChildCount() >= 2) pairRow = null;
        }
        wire();
        loadStructure();
    }

    public ShellSelection selection() { return selection; }

    private Spinner addSpinner(LinearLayout cell, String label) {
        TextView caption = PortalUi.filterLabel(getContext(), label);
        cell.addView(caption);
        Spinner spinner = new Spinner(getContext());
        PortalUi.styleSpinner(spinner);
        PortalUi.topMargin(spinner, 4);
        spinner.setContentDescription(label);
        cell.addView(spinner);
        return spinner;
    }

    private void addDatePicker() {
        TextView caption = PortalUi.filterLabel(getContext(), "Date");
        PortalUi.topMargin(caption, 12);
        addView(caption);
        dateButton = PortalUi.secondaryButton(getContext(), "");
        dateButton.setContentDescription("Choose attendance date");
        refreshDateButton();
        dateButton.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) {
                int[] ymd = parseDate(selection.date);
                new DatePickerDialog(getContext(),
                        new DatePickerDialog.OnDateSetListener() {
                            @Override public void onDateSet(android.widget.DatePicker picker,
                                                            int year, int month, int day) {
                                selection.date = String.format(Locale.US,
                                        "%04d-%02d-%02d", year, month + 1, day);
                                refreshDateButton();
                                notifyChanged();
                            }
                        }, ymd[0], ymd[1] - 1, ymd[2]).show();
            }
        });
        addView(dateButton);
    }

    private void refreshDateButton() {
        if (dateButton != null) {
            dateButton.setText(selection.date == null ? "Choose date" : selection.date);
        }
    }

    private void addLearnerPicker() {
        // Search first, then the learner list it filters.
        LinearLayout searchRow = new LinearLayout(getContext());
        searchRow.setOrientation(HORIZONTAL);
        final EditText query = new EditText(getContext());
        query.setHint("Search learner");
        query.setSingleLine(true);
        query.setContentDescription("Search learner by name or admission number");
        PortalUi.styleInput(query);
        LayoutParams queryParams = new LayoutParams(0,
                LayoutParams.WRAP_CONTENT, 1f);
        queryParams.topMargin = 0;
        query.setLayoutParams(queryParams);
        searchRow.addView(query);
        Button search = PortalUi.primaryButton(getContext(), "Search");
        LayoutParams searchParams = new LayoutParams(dp(88),
                LayoutParams.WRAP_CONTENT);
        searchParams.topMargin = 0;
        searchParams.leftMargin = dp(10);
        search.setLayoutParams(searchParams);
        search.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) {
                if (gateway == null) {
                    status.setText(
                            "Offline mode is not set up on this device yet.");
                    return;
                }
                String text = query.getText().toString().trim();
                if (text.isEmpty()) {
                    loadLearners();
                    return;
                }
                final int request = ++learnersRequest;
                gateway.searchLearners(text,
                        new ShellDataGateway.Callback<List<ShellDataGateway.Option>>() {
                            @Override public void onResult(
                                    List<ShellDataGateway.Option> value) {
                                if (request != learnersRequest) return;
                                learners = orEmpty(value);
                                bindLearners();
                                status.setText(learners.isEmpty()
                                        ? "No learner on this device matches that search."
                                        : learners.size() + " learner(s) found.");
                            }
                            @Override public void onError(String message) {
                                if (request != learnersRequest) return;
                                status.setText(message);
                            }
                        });
            }
        });
        searchRow.addView(search);
        LayoutParams rowParams = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = dp(12);
        addView(searchRow, rowParams);
        LinearLayout learnerCell = new LinearLayout(getContext());
        learnerCell.setOrientation(VERTICAL);
        PortalUi.topMargin(learnerCell, 12);
        addView(learnerCell);
        learnerSpinner = addSpinner(learnerCell, "Learner");
    }

    private void wire() {
        if (gradeSpinner != null) {
            gradeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> parent, View view,
                                                     int position, long id) {
                    if (binding || position >= grades.size()) return;
                    ShellDataGateway.Option option = grades.get(position);
                    if (!sameId(option.id, selection.gradeId)) {
                        selection.setGrade(option.id, option.label);
                        loadStreams();
                        notifyChanged();
                    }
                }
                @Override public void onNothingSelected(AdapterView<?> parent) { }
            });
        }
        if (streamSpinner != null) {
            streamSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> parent, View view,
                                                     int position, long id) {
                    if (binding || position >= streams.size()) return;
                    ShellDataGateway.Option option = streams.get(position);
                    if (!sameId(option.id, selection.streamId)) {
                        selection.setStream(option.id, option.label);
                        loadLearners();
                        notifyChanged();
                    }
                }
                @Override public void onNothingSelected(AdapterView<?> parent) { }
            });
        }
        bindSimple(subjectSpinner, new Picker() {
            @Override public List<ShellDataGateway.Option> options() { return subjects; }
            @Override public void pick(ShellDataGateway.Option option) {
                selection.subjectId = option.id;
                selection.subjectLabel = option.label;
            }
            @Override public String currentId() { return selection.subjectId; }
        });
        bindSimple(examSpinner, new Picker() {
            @Override public List<ShellDataGateway.Option> options() { return exams; }
            @Override public void pick(ShellDataGateway.Option option) {
                selection.examId = option.id;
                selection.examLabel = option.label;
            }
            @Override public String currentId() { return selection.examId; }
        });
        bindSimple(yearSpinner, new Picker() {
            @Override public List<ShellDataGateway.Option> options() { return years; }
            @Override public void pick(ShellDataGateway.Option option) {
                selection.yearId = option.id;
                selection.yearLabel = option.label;
                selection.yearExplicit = true;
            }
            @Override public String currentId() { return selection.yearId; }
        });
        bindSimple(termSpinner, new Picker() {
            @Override public List<ShellDataGateway.Option> options() { return terms; }
            @Override public void pick(ShellDataGateway.Option option) {
                selection.termId = option.id;
                selection.termLabel = option.label;
                selection.termExplicit = true;
            }
            @Override public String currentId() { return selection.termId; }
        });
        if (learnerSpinner != null) {
            learnerSpinner.setOnItemSelectedListener(
                    new AdapterView.OnItemSelectedListener() {
                        @Override public void onItemSelected(AdapterView<?> parent, View view,
                                                             int position, long id) {
                            if (binding || position >= learners.size()) return;
                            ShellDataGateway.Option option = learners.get(position);
                            if (!option.id.equals(selection.learnerId)) {
                                selection.learnerId = option.id;
                                selection.learnerLabel = option.label;
                                notifyChanged();
                            }
                        }
                        @Override public void onNothingSelected(AdapterView<?> parent) { }
                    });
        }
    }

    private interface Picker {
        List<ShellDataGateway.Option> options();
        void pick(ShellDataGateway.Option option);
        String currentId();
    }

    private void bindSimple(final Spinner spinner, final Picker picker) {
        if (spinner == null) return;
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view,
                                                 int position, long id) {
                if (binding || position >= picker.options().size()) return;
                ShellDataGateway.Option option = picker.options().get(position);
                if (option.id.equals(picker.currentId())) return;
                picker.pick(option);
                notifyChanged();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
    }

    private void loadStructure() {
        if (gateway == null) {
            status.setText("Offline mode is not set up on this device yet.");
            return;
        }
        status.setText(allScope ? "Loading grades from this device…"
                : "Loading classes from this device…");
        gateway.loadStructure(new ShellDataGateway.Callback<ShellDataGateway.Structure>() {
            @Override public void onResult(ShellDataGateway.Structure value) {
                grades = orEmpty(value.grades);
                if (allScope) {
                    List<ShellDataGateway.Option> withAll =
                            new ArrayList<ShellDataGateway.Option>();
                    withAll.add(new ShellDataGateway.Option(
                            null, "All grades"));
                    withAll.addAll(grades);
                    grades = withAll;
                }
                subjects = orEmpty(value.subjects);
                exams = orEmpty(value.exams);
                years = orEmpty(value.years);
                terms = orEmpty(value.terms);
                // Validate explicit picks against the synced
                // options first: a deleted year/term clears and
                // falls through to the active default below,
                // before any adapter is bound to a missing id.
                selection.clearStaleExplicitYear(optionIds(years));
                selection.clearStaleExplicitTerm(optionIds(terms));
                // A persisted grade/subject/exam whose id was
                // deleted or replaced on the server must not keep
                // binding queries to a missing id while the spinner
                // shows the first option: clear it so the defaults
                // below pick a real option. (Stream is cleared in
                // loadStreams, against that grade's streams.)
                selection.clearStaleGrade(optionIds(grades));
                selection.clearStaleSubject(optionIds(subjects));
                selection.clearStaleExam(optionIds(exams));
                // Explicit-but-stale period heal: an old build's
                // spinner auto-pick could persist 1990/Term 1 (or
                // this year/Term 1) as "explicit"; those are real
                // synced rows, so the stale-id clear above never
                // fires and every results screen opens empty. If
                // the selected period has no recorded marks, is
                // not after the resolved default, and the default
                // period does have marks, drop the explicit flags
                // once so the default below applies. A user who
                // then picks the old period again in this session
                // keeps it until the shell reloads structure.
                selection.healExplicitPeriodToDefault(
                        value.markPeriodKeys,
                        value.defaultYearId,
                        yearLabelOf(years, value.defaultYearId),
                        value.defaultTermId,
                        yearLabelOf(terms, value.defaultTermId));
                if (selection.yearId == null || !selection.yearExplicit) {
                    applyDefault(years, value.defaultYearId, new Picker() {
                        @Override public List<ShellDataGateway.Option> options() { return years; }
                        @Override public void pick(ShellDataGateway.Option option) {
                            selection.yearId = option.id;
                            selection.yearLabel = option.label;
                        }
                        @Override public String currentId() {
                            return selection.yearId;
                        }
                    });
                }
                if (selection.termId == null || !selection.termExplicit) {
                    applyDefault(terms, value.defaultTermId, new Picker() {
                        @Override public List<ShellDataGateway.Option> options() { return terms; }
                        @Override public void pick(ShellDataGateway.Option option) {
                            selection.termId = option.id;
                            selection.termLabel = option.label;
                        }
                        @Override public String currentId() {
                            return selection.termId;
                        }
                    });
                }
                if (selection.examId == null) {
                    applyDefault(exams, value.defaultExamId, new Picker() {
                        @Override public List<ShellDataGateway.Option> options() { return exams; }
                        @Override public void pick(ShellDataGateway.Option option) {
                            selection.examId = option.id;
                            selection.examLabel = option.label;
                        }
                        @Override public String currentId() {
                            return selection.examId;
                        }
                    });
                }
                if (!allScope && selection.gradeId == null
                        && !grades.isEmpty()) {
                    selection.setGrade(grades.get(0).id, grades.get(0).label);
                }
                if (allScope && selection.gradeId == null) {
                    selection.gradeLabel = "All grades";
                    if (selection.streamId == null) {
                        selection.streamLabel = "All streams";
                    }
                }
                // Subject has no Structure default id, so default it
                // explicitly to the first subject (mirroring grade and
                // stream above). Relying on the Spinner's posted
                // onItemSelected callback to pick it made
                // completeForMarks() timing-dependent: the callback is
                // posted to the message queue and only fires after
                // layout, so the marks sheet could stay incomplete
                // (and ShellWiringInstrumentedTest flaky) until then.
                if (selection.subjectId == null && !subjects.isEmpty()) {
                    selection.subjectId = subjects.get(0).id;
                    selection.subjectLabel = subjects.get(0).label;
                }
                binding = true;
                setAdapter(gradeSpinner, grades, selection.gradeId);
                setAdapter(subjectSpinner, subjects, selection.subjectId);
                setAdapter(examSpinner, exams, selection.examId);
                setAdapter(yearSpinner, years, selection.yearId);
                setAdapter(termSpinner, terms, selection.termId);
                binding = false;
                status.setText(grades.isEmpty()
                        || (allScope && grades.size() == 1)
                        ? "No classes on this device yet. Finish offline setup online first."
                        : "");
                loadStreams();
                notifyChanged();
            }
            @Override public void onError(String message) {
                status.setText(message);
            }
        });
    }

    private static String yearLabelOf(
            List<ShellDataGateway.Option> options, String id) {
        if (options != null && id != null) {
            for (ShellDataGateway.Option option : options) {
                if (id.equals(option.id) && option.label != null) {
                    return option.label;
                }
            }
        }
        return "";
    }

    private static List<String> optionIds(
            List<ShellDataGateway.Option> options) {
        List<String> ids = new ArrayList<String>();
        for (ShellDataGateway.Option option : options) {
            if (option.id != null) ids.add(option.id);
        }
        return ids;
    }

    private void applyDefault(List<ShellDataGateway.Option> options, String id,
                              Picker picker) {
        if (id == null) return;
        for (ShellDataGateway.Option option : options) {
            if (id.equals(option.id)) {
                picker.pick(option);
                return;
            }
        }
    }

    private void loadStreams() {
        if (gateway == null) return;
        if (streamSpinner == null) {
            loadLearners();
            return;
        }
        if (allScope && selection.gradeId == null) {
            loadAllStreams();
            return;
        }
        final int request = ++streamsRequest;
        final String requestedGradeId = selection.gradeId;
        gateway.loadStreams(requestedGradeId,
                new ShellDataGateway.Callback<List<ShellDataGateway.Option>>() {
                    @Override public void onResult(List<ShellDataGateway.Option> value) {
                        if (request != streamsRequest
                                || !sameId(requestedGradeId,
                                        selection.gradeId)) {
                            return;
                        }
                        streams = orEmpty(value);
                        // A stream from another grade (or deleted)
                        // must not stay selected under this grade.
                        // An empty result for a concrete grade is
                        // authoritative: no stream of this grade
                        // exists on the device.
                        if (streams.isEmpty() && !allScope
                                && selection.streamId != null) {
                            selection.setStream(null, null);
                        } else {
                            selection.clearStaleStream(
                                    optionIds(streams));
                        }
                        if (allScope) {
                            List<ShellDataGateway.Option> withAll =
                                    new ArrayList<ShellDataGateway.Option>();
                            withAll.add(new ShellDataGateway.Option(
                                    null, "All streams"));
                            withAll.addAll(streams);
                            streams = withAll;
                            if (selection.streamId == null) {
                                selection.streamLabel = "All streams";
                            }
                        } else if (selection.streamId == null
                                && !streams.isEmpty()) {
                            selection.setStream(streams.get(0).id, streams.get(0).label);
                        }
                        binding = true;
                        setAdapter(streamSpinner, streams, selection.streamId);
                        binding = false;
                        loadLearners();
                        notifyChanged();
                    }
                    @Override public void onError(String message) {
                        if (request != streamsRequest) return;
                        status.setText(message);
                    }
                });
    }

    /**
     * Portal stream options under "All grades" are every stream,
     * labelled "{Grade} · {Stream}".
     */
    private void loadAllStreams() {
        final List<ShellDataGateway.Option> realGrades =
                new ArrayList<ShellDataGateway.Option>();
        for (ShellDataGateway.Option grade : grades) {
            if (grade.id != null) realGrades.add(grade);
        }
        final List<ShellDataGateway.Option> collected =
                new ArrayList<ShellDataGateway.Option>();
        collected.add(new ShellDataGateway.Option(null, "All streams"));
        if (realGrades.isEmpty()) {
            streams = collected;
            binding = true;
            setAdapter(streamSpinner, streams, selection.streamId);
            binding = false;
            notifyChanged();
            return;
        }
        final int request = ++streamsRequest;
        final int[] remaining = new int[]{realGrades.size()};
        for (final ShellDataGateway.Option grade : realGrades) {
            gateway.loadStreams(grade.id,
                    new ShellDataGateway.Callback<List<ShellDataGateway.Option>>() {
                        @Override public void onResult(
                                List<ShellDataGateway.Option> value) {
                            for (ShellDataGateway.Option stream
                                    : orEmpty(value)) {
                                collected.add(new ShellDataGateway.Option(
                                        stream.id,
                                        grade.label + " \u00b7 "
                                                + stream.label));
                            }
                            finish();
                        }
                        @Override public void onError(String message) {
                            finish();
                        }
                        private void finish() {
                            remaining[0]--;
                            if (remaining[0] > 0
                                    || request != streamsRequest) {
                                return;
                            }
                            streams = collected;
                            selection.clearStaleStream(
                                    optionIds(streams));
                            if (selection.streamId == null) {
                                selection.streamLabel = "All streams";
                            }
                            binding = true;
                            setAdapter(streamSpinner, streams,
                                    selection.streamId);
                            binding = false;
                            loadLearners();
                            notifyChanged();
                        }
                    });
        }
    }

    private static boolean sameId(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private void loadLearners() {
        if (gateway == null || learnerSpinner == null) return;
        final int request = ++learnersRequest;
        final String requestedGradeId = selection.gradeId;
        final String requestedStreamId = selection.streamId;
        gateway.loadLearners(requestedGradeId, requestedStreamId,
                new ShellDataGateway.Callback<List<ShellDataGateway.Option>>() {
                    @Override public void onResult(List<ShellDataGateway.Option> value) {
                        if (request != learnersRequest
                                || !sameId(requestedGradeId,
                                        selection.gradeId)
                                || !sameId(requestedStreamId,
                                        selection.streamId)) {
                            return;
                        }
                        learners = orEmpty(value);
                        bindLearners();
                    }
                    @Override public void onError(String message) {
                        if (request != learnersRequest) return;
                        status.setText(message);
                    }
                });
    }

    private void bindLearners() {
        if (learnerSpinner == null) return;
        String previousLearnerId = selection.learnerId;
        boolean stillPresent = false;
        for (ShellDataGateway.Option option : learners) {
            if (option.id.equals(selection.learnerId)) stillPresent = true;
        }
        if (!stillPresent) {
            selection.learnerId = null;
            selection.learnerLabel = null;
            if (!learners.isEmpty()) {
                selection.learnerId = learners.get(0).id;
                selection.learnerLabel = learners.get(0).label;
            }
        }
        binding = true;
        setAdapter(learnerSpinner, learners, selection.learnerId);
        binding = false;
        // Posted spinner callbacks are equality-guarded in wire(); do not
        // re-notify here when the learner pick did not change either.
        if (previousLearnerId == null
                ? selection.learnerId != null
                : !previousLearnerId.equals(selection.learnerId)) {
            notifyChanged();
        }
    }

    private void setAdapter(Spinner spinner, List<ShellDataGateway.Option> options,
                            String selectedId) {
        if (spinner == null) return;
        ArrayAdapter<ShellDataGateway.Option> adapter =
                PortalUi.spinnerAdapter(getContext(), options);
        spinner.setAdapter(adapter);
        for (int i = 0; i < options.size(); i++) {
            if (selectedId != null && selectedId.equals(options.get(i).id)) {
                spinner.setSelection(i);
                return;
            }
        }
    }

    private static List<ShellDataGateway.Option> orEmpty(
            List<ShellDataGateway.Option> options) {
        return options == null
                ? new ArrayList<ShellDataGateway.Option>() : options;
    }

    private void notifyChanged() {
        if (listener != null) listener.onSelectionChanged(selection);
    }

    private static int[] parseDate(String date) {
        Calendar now = Calendar.getInstance();
        int[] out = {now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1,
                now.get(Calendar.DAY_OF_MONTH)};
        if (date != null && date.matches("\\d{4}-\\d{2}-\\d{2}")) {
            out[0] = Integer.parseInt(date.substring(0, 4));
            out[1] = Integer.parseInt(date.substring(5, 7));
            out[2] = Integer.parseInt(date.substring(8, 10));
        }
        return out;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
