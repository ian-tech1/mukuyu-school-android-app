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
import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;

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
        column.setPadding(0, dp(16), 0, 0);
        heading = PortalUi.cardTitle(context, "");
        column.addView(heading);
        summary = PortalUi.muted(context, "");
        PortalUi.topMargin(summary, 6);
        column.addView(summary);
        Button allPresent = PortalUi.secondaryButton(context,
                "Mark all present");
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
        Button save = PortalUi.primaryButton(context,
                "Save class register");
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
        // Portal register table header: Learner | Roll | Status
        // (12sp uppercase muted, p-8, border-b line).
        LinearLayout header = new LinearLayout(getContext());
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setPadding(dp(8), dp(8), dp(8), dp(8));
        header.addView(headerCell("Learner", 0, 1f));
        header.addView(headerCell("Roll", dp(44), 0f));
        TextView statusHead = headerCell("Status", dp(128), 0f);
        LinearLayout.LayoutParams statusHeadParams =
                (LinearLayout.LayoutParams) statusHead.getLayoutParams();
        statusHeadParams.leftMargin = dp(8);
        header.addView(statusHead);
        rowsColumn.addView(header);
        rowsColumn.addView(PortalUi.divider(getContext(),
                BrandTokens.LINE));
        for (final AttendanceRepository.RegisterRow row : rows) {
            statuses.put(row.learnerId, row.status);
            // Portal register table row: border-b line/70, p-8.
            LinearLayout line = new LinearLayout(getContext());
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(android.view.Gravity.CENTER_VERTICAL);
            line.setPadding(dp(8), dp(8), dp(8), dp(8));
            LinearLayout names = new LinearLayout(getContext());
            names.setOrientation(LinearLayout.VERTICAL);
            names.addView(PortalUi.bodySemibold(getContext(), row.fullName));
            String meta = "pending".equals(row.syncState)
                    ? "waiting to send" : "";
            if (!meta.trim().isEmpty()) {
                TextView metaView = PortalUi.muted(getContext(), meta.trim());
                metaView.setTextSize(12);
                names.addView(metaView);
            }
            names.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            line.addView(names);
            TextView roll = PortalUi.muted(getContext(),
                    row.roll == null ? "" : row.roll);
            roll.setLayoutParams(new LinearLayout.LayoutParams(
                    dp(44), LinearLayout.LayoutParams.WRAP_CONTENT));
            line.addView(roll);
            Button status = PortalUi.secondaryButton(getContext(), "");
            status.setMinWidth(dp(104));
            status.setPadding(dp(8), dp(8), dp(8), dp(8));
            LinearLayout.LayoutParams statusParams =
                    new LinearLayout.LayoutParams(dp(116),
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            statusParams.topMargin = 0;
            statusParams.leftMargin = dp(8);
            status.setLayoutParams(statusParams);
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
            rowsColumn.addView(PortalUi.divider(getContext(),
                    BrandTokens.withAlpha(BrandTokens.LINE, 179)));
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
                    Button button = (Button) child;
                    button.setText(status == null
                            ? "Choose status\u2026" : capitalise(status));
                    int tint = statusTint(status);
                    button.setTextColor(tint);
                    button.setBackground(PortalUi.rounded(
                            BrandTokens.withAlpha(tint, 26),
                            BrandTokens.withAlpha(tint, 77),
                            PortalUi.RADIUS_MD, getContext()));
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
        this.summary.setText(summary.present + " present \u00b7 "
                + summary.absent + " absent \u00b7 " + summary.late
                + " late \u00b7 " + summary.excused
                + " excused (visible classes) \u00b7 "
                + summary.fractionLine()
                + (unmarked > 0 ? " \u00b7 " + unmarked + " not marked" : ""));
    }

    private TextView headerCell(String text, int width, float weight) {
        TextView cell = PortalUi.muted(getContext(), text);
        cell.setTextSize(12);
        cell.setTypeface(PortalUi.sans(getContext(), 600));
        cell.setLetterSpacing(0.05f);
        cell.setLayoutParams(new LinearLayout.LayoutParams(
                width, LinearLayout.LayoutParams.WRAP_CONTENT, weight));
        return cell;
    }

    public static int statusTint(String status) {
        if (AttendanceCalculator.PRESENT.equals(status)) {
            return BrandTokens.GOOD;
        }
        if (AttendanceCalculator.ABSENT.equals(status)) {
            return BrandTokens.BAD;
        }
        if (AttendanceCalculator.LATE.equals(status)) {
            return BrandTokens.WARN_IN_CARD;
        }
        if (AttendanceCalculator.EXCUSED.equals(status)) {
            return BrandTokens.INFO;
        }
        return BrandTokens.NAVY;
    }

    private static String capitalise(String text) {
        return text.isEmpty() ? text
                : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
