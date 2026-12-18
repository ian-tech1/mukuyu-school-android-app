package com.mukuyujuniorschool.portal.shell;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Persistent sync-status header for the native shell. Programmatic
 * views only (no new dependencies); 48dp minimum touch target when
 * used as a button, TalkBack label carries the full status sentence.
 */
public final class SyncStatusView extends LinearLayout {
    private final TextView headline;
    private final TextView detail;

    public SyncStatusView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundColor(BrandTokens.PAPER);
        int padding = dp(12);
        setPadding(padding, dp(8), padding, dp(8));
        setMinimumHeight(dp(48));
        headline = new TextView(context);
        headline.setTextSize(14);
        headline.setTypeface(Typeface.DEFAULT_BOLD);
        headline.setTextColor(BrandTokens.INK);
        detail = new TextView(context);
        detail.setTextSize(12);
        detail.setTextColor(BrandTokens.MUTED);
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
        detail.setText(line);
        setContentDescription("Sync status. " + head + ". " + line + ".");
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
