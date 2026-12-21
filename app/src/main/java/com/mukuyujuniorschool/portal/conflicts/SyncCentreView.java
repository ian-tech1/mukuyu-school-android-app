package com.mukuyujuniorschool.portal.conflicts;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;
import com.mukuyujuniorschool.portal.structured.ConflictEntity;
import java.util.List;

/**
 * Sync centre, arranged like the online portal pages: eyebrow +
 * serif heading, then portal cards (status card with counts and the
 * send action inside it, conflicts card). No plain text floating on
 * the backdrop and no duplicated banner text — the shell hides its
 * amber sync banner on this route because this screen IS the sync
 * status. Database work happens on the caller's background thread
 * via Listener.
 */
public final class SyncCentreView extends ScrollView {
    public interface Listener {
        void onRetryRequested();
        void onKeepMine(ConflictEntity conflict);
        void onUseServer(ConflictEntity conflict);
    }

    private final TextView headlineText;
    private final TextView detailText;
    private final TextView errorText;
    private final TextView countsText;
    private final Button retryButton;
    private final LinearLayout conflictColumn;
    private Listener listener;

    public SyncCentreView(Context context) {
        super(context);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        // Portal main: px-16 py-24.
        column.setPadding(dp(16), dp(24), dp(16), dp(24));
        column.addView(PortalUi.eyebrow(context, "OFFLINE SYNC"));
        TextView title = PortalUi.serifHeading(context,
                "Sync and conflicts", 30);
        column.addView(title);
        TextView intro = PortalUi.muted(context,
                "Changes you save offline are kept safely on this device "
                        + "and sent to the school system when you are "
                        + "online. Nothing is sent twice.");
        PortalUi.topMargin(intro, 8);
        column.addView(intro);

        LinearLayout statusCard = PortalUi.shadowCard(context);
        PortalUi.topMargin(statusCard, 16);
        headlineText = PortalUi.cardTitle(context, "Loading sync status…");
        statusCard.addView(headlineText);
        detailText = PortalUi.muted(context, "");
        PortalUi.topMargin(detailText, 6);
        statusCard.addView(detailText);
        errorText = PortalUi.body(context, "");
        errorText.setTextColor(BrandTokens.BAD);
        errorText.setVisibility(View.GONE);
        PortalUi.topMargin(errorText, 8);
        statusCard.addView(errorText);
        countsText = PortalUi.bodySemibold(context, "");
        PortalUi.topMargin(countsText, 12);
        statusCard.addView(countsText);
        retryButton = PortalUi.primaryButton(context, "Send waiting changes now");
        retryButton.setContentDescription("Send waiting changes now");
        retryButton.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) listener.onRetryRequested();
            }
        });
        statusCard.addView(retryButton);
        column.addView(statusCard);

        LinearLayout conflictsCard = PortalUi.card(context);
        PortalUi.topMargin(conflictsCard, 16);
        conflictsCard.addView(PortalUi.eyebrow(context, "CONFLICTS"));
        TextView conflictsTitle = PortalUi.cardTitle(context,
                "Changes that need your decision");
        PortalUi.topMargin(conflictsTitle, 4);
        conflictsCard.addView(conflictsTitle);
        conflictColumn = new LinearLayout(context);
        conflictColumn.setOrientation(LinearLayout.VERTICAL);
        conflictsCard.addView(conflictColumn);
        column.addView(conflictsCard);
        addView(column);
    }

    public void setListener(Listener listener) { this.listener = listener; }

    /**
     * @param headline portal-style status headline (counts included)
     * @param detail last-sync line (+ offline note when offline)
     * @param error real reason sync last failed, or null; shown in
     *              the status card, never silent waiting
     */
    public void show(ConflictResolver.Counts counts,
            List<ConflictEntity> conflicts, String headline,
            String detail, String error) {
        headlineText.setText(headline);
        detailText.setText(detail == null ? "" : detail);
        if (error == null || error.trim().isEmpty()) {
            errorText.setVisibility(View.GONE);
        } else {
            errorText.setText(error);
            errorText.setVisibility(View.VISIBLE);
        }
        countsText.setText(ConflictPresenter.countsLine(
                counts.pending, counts.failed, counts.conflicts, counts.blocked));
        int waiting = counts.pending + counts.failed;
        String retryLabel = waiting > 0
                ? "Send " + waiting + (waiting == 1 ? " waiting change" : " waiting changes") + " now"
                : "Check for updates now";
        retryButton.setText(retryLabel);
        retryButton.setContentDescription(retryLabel);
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
                TextView detailLine = PortalUi.body(getContext(), line);
                PortalUi.topMargin(detailLine, 4);
                conflictColumn.addView(detailLine);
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
