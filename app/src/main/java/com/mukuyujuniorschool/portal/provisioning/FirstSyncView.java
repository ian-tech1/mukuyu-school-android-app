package com.mukuyujuniorschool.portal.provisioning;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.Map;

/**
 * First-sync progress and READY surface (design section 6): per-module
 * counts from the bootstrap manifest, partial state labelled not
 * ready, and the OFFLINE MODE READY banner only for a verified report.
 * Shows account/role, last sync (EAT), offline expiry and
 * pending/failed/conflict counts. Activity wiring lands with the
 * shell cutover; this view is flag-gated by its host.
 */
public final class FirstSyncView extends LinearLayout {
    // Web brand tokens (design section 6); duplicated as constants so
    // A7 stacks on A5 only. A6 shell owns the shared token definitions.
    private static final int PAPER = 0xFFF4F0E6;
    private static final int INK = 0xFF1C1915;
    private static final int MUTED = 0xFF6B6258;
    private static final int GOOD = 0xFF1E7A46;
    private static final int BAD = 0xFFB3261E;
    private static final int NAVY = 0xFF0E2A4A;
    private static final int CARD = 0xFFFFFCF7;

    public interface Listener {
        void onRetryOrResume();
        void onTestReadiness();
    }

    private final TextView banner;
    private final TextView detail;
    private final TextView modules;
    private final ProgressBar progress;
    private final Button actionButton;
    private final Button testButton;

    public FirstSyncView(Context context, final Listener listener) {
        super(context);
        setOrientation(VERTICAL);
        setBackgroundColor(PAPER);
        int padding = dp(24);
        setPadding(padding, padding, padding, padding);

        banner = new TextView(context);
        banner.setTextSize(20);
        banner.setTypeface(Typeface.DEFAULT_BOLD);
        banner.setTextColor(INK);
        banner.setGravity(Gravity.CENTER);
        addView(banner);

        detail = new TextView(context);
        detail.setTextSize(14);
        detail.setTextColor(MUTED);
        detail.setGravity(Gravity.CENTER);
        addView(detail);

        progress = new ProgressBar(context, null,
                android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        progressParams.topMargin = dp(20);
        progress.setLayoutParams(progressParams);
        addView(progress);

        modules = new TextView(context);
        modules.setTextSize(13);
        modules.setTextColor(INK);
        LinearLayout.LayoutParams moduleParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        moduleParams.topMargin = dp(16);
        modules.setLayoutParams(moduleParams);
        addView(modules);

        actionButton = new Button(context);
        actionButton.setMinHeight(dp(48));
        actionButton.setBackgroundColor(NAVY);
        actionButton.setTextColor(CARD);
        actionButton.setAllCaps(false);
        actionButton.setOnClickListener(view -> {
            if (listener != null) listener.onRetryOrResume();
        });
        addView(actionButton);

        testButton = new Button(context);
        testButton.setText("Test offline readiness");
        testButton.setMinHeight(dp(48));
        testButton.setBackgroundColor(CARD);
        testButton.setTextColor(INK);
        testButton.setAllCaps(false);
        testButton.setContentDescription(
                "Re-check offline readiness without an internet connection");
        testButton.setOnClickListener(view -> {
            if (listener != null) listener.onTestReadiness();
        });
        addView(testButton);

        showStage(ProvisioningState.Stage.NOT_STARTED, "Offline mode not set up");
    }

    public void showStage(ProvisioningState.Stage stage, String detailText) {
        banner.setText(stage == ProvisioningState.Stage.READY
                ? "OFFLINE MODE READY" : "Setting up offline mode");
        detail.setText(detailText);
        boolean downloading = stage == ProvisioningState.Stage.CAPABILITIES
                || stage == ProvisioningState.Stage.LOGIN
                || stage == ProvisioningState.Stage.PIN_SETUP
                || stage == ProvisioningState.Stage.BOOTSTRAP
                || stage == ProvisioningState.Stage.DELTA
                || stage == ProvisioningState.Stage.VERIFY;
        // While a download is running the buttons must not invite a
        // tap that does nothing (or worse, restarts the flow): label
        // and disable them until the stage settles.
        actionButton.setText(downloading ? "Downloading… keep the app open"
                : stage == ProvisioningState.Stage.FAILED
                        ? "Resume setup" : "Continue");
        actionButton.setEnabled(!downloading);
        testButton.setText(downloading
                ? "Test offline readiness (after download)"
                : "Test offline readiness");
        testButton.setEnabled(!downloading);
        setContentDescription(banner.getText() + ". " + detailText);
    }

    /** Per-module progress from manifest counts, e.g. "learners 412/412". */
    public void showModuleProgress(Map<String, Integer> applied,
                                   Map<String, Integer> expected) {
        StringBuilder text = new StringBuilder();
        int appliedTotal = 0;
        int expectedTotal = 0;
        for (Map.Entry<String, Integer> entry : expected.entrySet()) {
            Integer done = applied.get(entry.getKey());
            int doneCount = done == null ? 0 : done;
            appliedTotal += doneCount;
            expectedTotal += entry.getValue();
            text.append(labelFor(entry.getKey())).append(' ')
                    .append(doneCount).append('/').append(entry.getValue())
                    .append('\n');
        }
        modules.setText(text.toString().trim());
        progress.setProgress(expectedTotal == 0 ? 0
                : (int) (100L * appliedTotal / expectedTotal));
        modules.setContentDescription("Download progress. " + text);
    }

    public void showReport(ReadinessVerifier.ReadyReport report) {
        banner.setText(report.banner());
        banner.setTextColor(report.isReady() ? GOOD : BAD);
        StringBuilder text = new StringBuilder();
        if (report.role != null) text.append("Role: ").append(report.role).append('\n');
        text.append(report.lastSuccessfulSyncAt == null
                ? "Last synced: never on this device"
                : "Last synced " + report.lastSuccessfulSyncAt);
        if (report.grantValidUntil != null) {
            text.append("\nOffline access until ").append(report.grantValidUntil);
        }
        text.append("\nPending: ").append(report.pending + report.failed)
                .append(" · Conflicts: ").append(report.conflicts)
                .append(" · Blocked: ").append(report.blocked);
        if (!report.isReady()) {
            text.append("\nNot ready: ").append(report.state.name());
        }
        detail.setText(text.toString());
        if (!report.isReady()) {
            detail.append("\n" + report.detail());
        }
        progress.setVisibility(report.isReady() ? GONE : VISIBLE);
        actionButton.setEnabled(true);
        testButton.setEnabled(true);
        testButton.setText("Test offline readiness");
        actionButton.setText(report.isReady() ? "Open offline app" : "Resume setup");
        setContentDescription(banner.getText() + ". " + text);
        announceForAccessibility(banner.getText().toString());
    }

    private static String labelFor(String key) {
        if ("bootstrap".equals(key)) return "Records downloaded";
        if ("pull".equals(key)) return "Updates applied";
        return key;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
