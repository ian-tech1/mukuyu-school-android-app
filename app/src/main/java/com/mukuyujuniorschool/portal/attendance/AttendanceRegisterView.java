package com.mukuyujuniorschool.portal.attendance;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Phase 2 native attendance register: tap a learner's status button to
 * cycle present -> absent -> late -> excused; unmarked stays unmarked
 * until tapped (never defaulted to absent). Summary is fraction-only.
 * 48dp targets, text labels. Inert until shell routing.
 */
public final class AttendanceRegisterView extends ScrollView {
    public interface Listener {
        void onSave(Map<String, String> entries);
    }

    private final TextView heading;
    private final TextView summary;
    private final LinearLayout rowsColumn;
    private final Map<String, String> statuses = new LinkedHashMap<String, String>();
    private Listener listener;

    public AttendanceRegisterView(Context context) {
        super(context);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        column.setPadding(pad, pad, pad, pad);
        heading = new TextView(context);
        heading.setTextSize(20);
        column.addView(heading);
        summary = new TextView(context);
        column.addView(summary);
        Button allPresent = new Button(context);
        allPresent.setText("Mark all present");
        allPresent.setMinHeight(dp(48));
        allPresent.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                for (String learnerId : statuses.keySet()) {
                    statuses.put(learnerId, AttendanceCalculator.PRESENT);
                }
                refreshButtons();
                refreshSummary();
            }
        });
        column.addView(allPresent);
        rowsColumn = new LinearLayout(context);
        rowsColumn.setOrientation(LinearLayout.VERTICAL);
        column.addView(rowsColumn);
        Button save = new Button(context);
        save.setText("Save register on this device");
        save.setMinHeight(dp(48));
        save.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) {
                    listener.onSave(new LinkedHashMap<String, String>(statuses));
                }
            }
        });
        column.addView(save);
        addView(column);
    }

    public void setListener(Listener listener) { this.listener = listener; }

    public void showRegister(String title,
                             List<AttendanceRepository.RegisterRow> rows) {
        heading.setText(title);
        rowsColumn.removeAllViews();
        statuses.clear();
        for (final AttendanceRepository.RegisterRow row : rows) {
            statuses.put(row.learnerId, row.status);
            LinearLayout line = new LinearLayout(getContext());
            line.setOrientation(LinearLayout.HORIZONTAL);
            TextView name = new TextView(getContext());
            name.setText(row.fullName + (row.admissionNumber == null
                    ? "" : " (" + row.admissionNumber + ")")
                    + ("pending".equals(row.syncState) ? "  \u00b7 waiting to send" : ""));
            name.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            line.addView(name);
            Button status = new Button(getContext());
            status.setMinHeight(dp(48));
            status.setMinWidth(dp(120));
            status.setTag(row.learnerId);
            status.setContentDescription("Attendance for " + row.fullName
                    + ". Tap to change.");
            status.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    String current = statuses.get(row.learnerId);
                    statuses.put(row.learnerId,
                            AttendanceCalculator.nextStatus(current));
                    refreshButtons();
                    refreshSummary();
                }
            });
            line.addView(status);
            rowsColumn.addView(line);
        }
        if (rows.isEmpty()) {
            summary.setText("No learners in this class on this device yet.");
        }
        refreshButtons();
        refreshSummary();
    }

    public void showMessage(String text) { summary.setText(text); }

    private void refreshButtons() {
        for (int i = 0; i < rowsColumn.getChildCount(); i++) {
            View line = rowsColumn.getChildAt(i);
            if (!(line instanceof LinearLayout)) continue;
            LinearLayout row = (LinearLayout) line;
            for (int j = 0; j < row.getChildCount(); j++) {
                View child = row.getChildAt(j);
                if (child instanceof Button && child.getTag() instanceof String) {
                    String status = statuses.get(child.getTag());
                    ((Button) child).setText(status == null ? "Not marked" : capitalise(status));
                }
            }
        }
    }

    private void refreshSummary() {
        java.util.List<String> marked = new java.util.ArrayList<String>();
        int unmarked = 0;
        for (String status : statuses.values()) {
            if (status == null) unmarked++;
            else marked.add(status);
        }
        AttendanceCalculator.Summary summary =
                AttendanceCalculator.summarise(marked);
        this.summary.setText(summary.fractionLine() + " \u00b7 "
                + summary.breakdownLine()
                + (unmarked > 0 ? " \u00b7 " + unmarked + " not marked" : ""));
    }

    private static String capitalise(String text) {
        return text.isEmpty() ? text
                : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
