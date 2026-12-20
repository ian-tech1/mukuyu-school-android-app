package com.mukuyujuniorschool.portal.conflicts;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.mukuyujuniorschool.portal.shell.PortalUi;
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
        column.setPadding(0, dp(16), 0, dp(24));
        TextView title = PortalUi.serifHeading(context,
                "Sync and conflicts", 30);
        column.addView(title);
        countsText = PortalUi.muted(context, "");
        PortalUi.topMargin(countsText, 8);
        column.addView(countsText);
        Button retry = PortalUi.primaryButton(context, "Retry sending now");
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
            TextView none = PortalUi.muted(getContext(),
                    "No conflicts need your decision.");
            PortalUi.topMargin(none, 12);
            conflictColumn.addView(none);
            return;
        }
        for (final ConflictEntity conflict : conflicts) {
            TextView heading = PortalUi.cardTitle(getContext(),
                    ConflictPresenter.entityLabel(conflict.entity)
                            + " changed in the school system");
            PortalUi.topMargin(heading, 20);
            conflictColumn.addView(heading);
            for (String line : ConflictPresenter.differences(
                    conflict.localJson, conflict.serverJson)) {
                TextView detail = PortalUi.body(getContext(), line);
                PortalUi.topMargin(detail, 4);
                conflictColumn.addView(detail);
            }
            if (conflict.serverChangedBy != null && !conflict.serverChangedBy.isEmpty()) {
                TextView by = PortalUi.muted(getContext(),
                        "Changed by " + conflict.serverChangedBy);
                PortalUi.topMargin(by, 4);
                conflictColumn.addView(by);
            }
            Button keep = PortalUi.primaryButton(getContext(),
                    "Keep mine and send again");
            keep.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    if (listener != null) listener.onKeepMine(conflict);
                }
            });
            conflictColumn.addView(keep);
            Button useServer = PortalUi.secondaryButton(getContext(),
                    "Use school system version");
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
