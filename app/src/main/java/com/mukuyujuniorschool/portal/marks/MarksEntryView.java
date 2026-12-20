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

    private final LinearLayout column;
    private final TextView heading;
    private final TextView message;
    private final LinearLayout rowsColumn;
    private final List<String> learnerIds = new ArrayList<String>();
    private final List<EditText> fields = new ArrayList<EditText>();
    private Listener listener;

    public MarksEntryView(Context context) {
        super(context);
        setBackgroundColor(BrandTokens.PAPER);
        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(BrandTokens.PAPER);
        int pad = dp(4);
        column.setPadding(pad, dp(12), pad, dp(20));
        heading = PortalUi.cardTitle(context, "");
        column.addView(heading);
        message = PortalUi.muted(context, "");
        PortalUi.topMargin(message, 6);
        column.addView(message);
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
        addView(column);
    }

    public void setListener(Listener listener) { this.listener = listener; }

    public void showSheet(String title, List<ClassSheetRow> rows,
                          List<MarksCalculator.Band> bands) {
        heading.setText(title);
        rowsColumn.removeAllViews();
        learnerIds.clear();
        fields.clear();
        for (ClassSheetRow row : rows) {
            LinearLayout line = PortalUi.card(getContext());
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView name = PortalUi.body(getContext(), "");
            String grade = MarksCalculator.gradeFor(row.score, bands);
            name.setText(row.fullName
                    + (row.admissionNumber == null ? "" : " (" + row.admissionNumber + ")")
                    + (grade == null ? "" : "  " + grade)
                    + ("pending".equals(row.markSyncState) ? "  \u00b7 waiting to send" : ""));
            name.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            line.addView(name);
            EditText field = new EditText(getContext());
            field.setInputType(InputType.TYPE_CLASS_NUMBER
                    | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            PortalUi.styleInput(field);
            field.setMinWidth(dp(96));
            field.setGravity(android.view.Gravity.CENTER);
            LinearLayout.LayoutParams fieldParams =
                    new LinearLayout.LayoutParams(dp(104),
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
            rowsColumn.addView(line);
            learnerIds.add(row.learnerId);
            fields.add(field);
        }
        if (rows.isEmpty()) {
            message.setText("No learners in this class on this device yet.");
        }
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
