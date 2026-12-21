package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;

/** Illustrated, offline-first instructions for offline authorization and refreshing school data. */
public final class OfflineHelpActivity extends Activity {
    private static final String STATE_STEP = "offline_help_step";
    private final int[] images = {
        R.drawable.offline_help_sync,
        R.drawable.offline_help_offline,
        R.drawable.offline_help_security,
        R.drawable.offline_help_windows_refresh
    };
    private final String[] titles = {
        "1. Sign in and enroll automatically",
        "2. Download the secure school copy",
        "3. Read and edit the saved copy offline",
        "4. Protect and revoke access"
    };
    private final String[] descriptions = {
        "Sign in online in this Android app using an active school administrator account (an authorized school administrator). The phone enrolls automatically through that authenticated session; no manual code or separate Settings enrollment step is required. The server issues a revocable credential, stored only in encrypted Android storage. Other account roles cannot use this whole-school sync service.",
        "After the Workspace loads online, the first secure synchronization is scheduled automatically. The app also schedules connected-network refreshes while it is idle and queues immediate work when marks are edited. Android may defer background work during Doze or under phone-maker battery controls; open the app while online for a foreground refresh. All traffic uses HTTPS; the phone does not expose a website password or database credential.",
        "After the first successful download, supported offline school data works without internet. The encrypted saved copy lets you search cached learners, marks, and included academic data. Enter or edit a mark from 0 to 100; it is saved locally in Room as pending and sent when a connection is available. A mark is not official until the server accepts it. If another user changed the same mark, both versions are kept until you explicitly choose one. Other records remain read-only, and this is not a complete portal backup.",
        "Use only a school-approved phone protected by a screen lock. When opening cached records offline, Android asks you to verify the phone's screen lock; this is not an administrator enrollment prompt. Accepted marks are attributed to the administrator account that enrolled the phone. The server blocks future sync if that account is deactivated or loses administrator authorization, but cannot remotely erase data already stored on a disconnected phone. Before handing this phone over, synchronize or resolve queued edits, then use Delete this phone's offline data."
    };

    private ImageView illustration;
    private TextView titleView;
    private TextView descriptionView;
    private TextView stepView;
    private Button previousButton;
    private Button nextButton;
    private int step;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BrandTokens.NAVY);
        getWindow().setNavigationBarColor(BrandTokens.NAVY);
        setContentView(R.layout.activity_offline_help);
        PortalUi.applySystemBarInsets(findViewById(R.id.help_root));
        PortalUi.restyleText((TextView) findViewById(R.id.help_eyebrow), 12, 700, BrandTokens.BRASS, false);
        PortalUi.restyleText((TextView) findViewById(R.id.help_heading), 30, 600, BrandTokens.NAVY_HEADING, true);
        illustration = findViewById(R.id.help_illustration);
        titleView = findViewById(R.id.help_title);
        descriptionView = findViewById(R.id.help_description);
        stepView = findViewById(R.id.help_step_count);
        previousButton = findViewById(R.id.help_previous_button);
        nextButton = findViewById(R.id.help_next_button);
        step = savedInstanceState == null ? 0 : savedInstanceState.getInt(STATE_STEP, 0);
        if (step < 0 || step >= images.length) step = 0;
        PortalUi.restyleText(stepView, 12, 700, BrandTokens.BRASS, false);
        PortalUi.restyleText(titleView, 24, 600, BrandTokens.NAVY_HEADING, true);
        PortalUi.restyleText(descriptionView, 14, 400, BrandTokens.MUTED_IN_CARD, false);
        PortalUi.restyleButton(previousButton, false);
        PortalUi.restyleButton(nextButton, true);
        PortalUi.restyleButton((Button) findViewById(R.id.help_close_button), false);
        previousButton.setOnClickListener(view -> showStep(step - 1));
        nextButton.setOnClickListener(view -> showStep(step + 1));
        findViewById(R.id.help_close_button).setOnClickListener(view -> finish());
        showStep(step);
    }

    private void showStep(int requestedStep) {
        if (requestedStep < 0 || requestedStep >= images.length) return;
        step = requestedStep;
        illustration.setImageResource(images[step]);
        illustration.setContentDescription(titles[step] + " illustration");
        titleView.setText(titles[step]);
        descriptionView.setText(descriptions[step]);
        stepView.setText("STEP " + (step + 1) + " OF " + images.length);
        previousButton.setEnabled(step > 0);
        nextButton.setEnabled(step < images.length - 1);
        nextButton.setText(step == images.length - 1 ? "Done" : "Next");
        if (step == images.length - 1) nextButton.setOnClickListener(view -> finish());
        else nextButton.setOnClickListener(view -> showStep(step + 1));
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putInt(STATE_STEP, step);
        super.onSaveInstanceState(outState);
    }
}
