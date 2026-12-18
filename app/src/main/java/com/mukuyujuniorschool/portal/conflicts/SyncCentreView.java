package com.mukuyujuniorschool.portal.conflicts;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.mukuyujuniorschool.portal.structured.ConflictEntity;
import java.util.List;

/**
 * A8 sync centre: honest pending/failed/conflict/blocked counts, a
 * retry action, and the conflict list with keep-mine / use-school-system
 * choices. Programmatic Java/XML-era view (no new dependencies), 48dp
 * touch targets, text labels (never colour alone). Constructed only by
 * the native shell when native sync is provisioned; inert otherwise.
 * Database work happens on the caller's background thread via Listener.
 */
public final class SyncCentreView extends ScrollView {
    public interface Listener {
        void onRetryRequested();
        void onKeepMine(ConflictEntity conflict);
        void onUseServer(ConflictEntity conflict);
    }

    private final LinearLayout column;
    private final TextView countsText;
    private final LinearLayout conflictColumn;
    private Listener listener;

    public SyncCentreView(Context context) {
        super(context);
        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        column.setPadding(pad, pad, pad, pad);
        TextView title = new TextView(context);
        title.setText("Sync and conflicts");
        title.setTextSize(20);
        column.addView(title);
        countsText = new TextView(context);
        countsText.setTextSize(16);
        column.addView(countsText);
        Button retry = new Button(context);
        retry.setText("Retry sending now");
        retry.setMinHeight(dp(48));
        retry.setContentDescription("Retry sending waiting changes now");
        retry.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) listener.onRetryRequested();
            }
        });
        column.addView(retry);
        conflictColumn = new LinearLayout(context);
        conflictColumn.setOrientation(LinearLayout.VERTICAL);
        column.addView(conflictColumn);
        addView(column);
    }

    public void setListener(Listener listener) { this.listener = listener; }

    public void show(ConflictResolver.Counts counts, List<ConflictEntity> conflicts) {
        countsText.setText(ConflictPresenter.countsLine(
                counts.pending, counts.failed, counts.conflicts, counts.blocked));
        conflictColumn.removeAllViews();
        if (conflicts.isEmpty()) {
            TextView none = new TextView(getContext());
            none.setText("No conflicts need your decision.");
            conflictColumn.addView(none);
            return;
        }
        for (final ConflictEntity conflict : conflicts) {
            TextView heading = new TextView(getContext());
            heading.setText(ConflictPresenter.entityLabel(conflict.entity)
                    + " changed in the school system");
            heading.setTextSize(17);
            conflictColumn.addView(heading);
            for (String line : ConflictPresenter.differences(
                    conflict.localJson, conflict.serverJson)) {
                TextView detail = new TextView(getContext());
                detail.setText(line);
                conflictColumn.addView(detail);
            }
            if (conflict.serverChangedBy != null && !conflict.serverChangedBy.isEmpty()) {
                TextView by = new TextView(getContext());
                by.setText("Changed by " + conflict.serverChangedBy);
                conflictColumn.addView(by);
            }
            Button keep = new Button(getContext());
            keep.setText("Keep mine and send again");
            keep.setMinHeight(dp(48));
            keep.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (listener != null) listener.onKeepMine(conflict);
                }
            });
            conflictColumn.addView(keep);
            Button useServer = new Button(getContext());
            useServer.setText("Use school system version");
            useServer.setMinHeight(dp(48));
            useServer.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (listener != null) listener.onUseServer(conflict);
                }
            });
            conflictColumn.addView(useServer);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
