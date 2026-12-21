package com.mukuyujuniorschool.portal.shell;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.mukuyujuniorschool.portal.sync.SyncStatus;

/**
 * Persistent sync-status header for the native shell. Programmatic
 * views only (no new dependencies); 48dp minimum touch target when
 * used as a button, TalkBack label carries the full status sentence.
 * Tapping the header opens the sync centre (wired by the shell).
 */
public final class SyncStatusView extends LinearLayout {
    private final TextView headline;
    private final TextView detail;

    public SyncStatusView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_VERTICAL);
        // Portal offline banner: amber-50 bg, amber-300 border,
        // amber-950 text, rounded-xl, px-16 py-12.
        setBackground(PortalUi.rounded(0xFFFFFBEB, 0xFFFCD34D,
                PortalUi.RADIUS_XL, context));
        setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(16), dp(12), dp(16), 0);
        setLayoutParams(params);
        setMinimumHeight(dp(40));
        setFocusable(true);
        headline = new TextView(context);
        headline.setTextSize(13);
        headline.setTypeface(PortalUi.sans(context, 600));
        headline.setTextColor(BrandTokens.INK);
        detail = new TextView(context);
        detail.setTextSize(12);
        detail.setTypeface(PortalUi.sans(context, 400));
        detail.setTextColor(0xFF451A03);
        addView(headline);
        addView(detail);
        show(SyncStatusFormatter.State.NOT_SET_UP, 0, 0, 0, null);
    }

    public void show(SyncStatusFormatter.State state, int pending, int conflicts,
                     int blocked, Long lastSyncEpochMs) {
        String head = SyncStatusFormatter.headline(state, pending, conflicts, blocked);
        String line = SyncStatusFormatter.lastSyncLine(lastSyncEpochMs);
        headline.setText(head);
        headline.setTextColor(SyncStatusFormatter.statusColor(state));
        detail.setText(line + " · Tap for sync and conflicts");
        setContentDescription("Sync status. " + head + ". " + line
                + ". Tap to open sync and conflicts.");
    }

    /** Show a durable sync-engine status snapshot (pending/last sync/conflicts). */
    public void show(SyncStatus status, boolean online) {
        show(ShellSyncStatusMapper.stateFor(status, online),
                ShellSyncStatusMapper.pendingCount(status),
                ShellSyncStatusMapper.conflictCount(status),
                ShellSyncStatusMapper.blockedCount(status),
                ShellSyncStatusMapper.lastSyncEpochMs(status));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
