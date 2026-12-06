package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

/** Illustrated, offline-first instructions for pairing and refreshing school data. */
public final class OfflineHelpActivity extends Activity {
    private static final String STATE_STEP = "offline_help_step";
    private final int[] images = {
        R.drawable.offline_help_pairing,
        R.drawable.offline_help_sync,
        R.drawable.offline_help_offline,
        R.drawable.offline_help_security
    };
    private final String[] titles = {
        "1. Admin creates a code",
        "2. Pair and sync this phone",
        "3. Read and edit the saved copy offline",
        "4. Protect and revoke access"
    };
    private final String[] descriptions = {
        "The Super Admin signs in to the online school portal, opens Settings → Device synchronization, and selects Create device pairing code. The code is shown once, works once, expires after 10 minutes, and is for one Android phone only. Keep it private; it authorizes the paired device under that Super Admin account.",
        "Connect this phone to Wi-Fi, mobile data, or a hotspot with internet. In the app tap Sync, enter the one-use code, then tap Pair and sync. The phone connects to the existing school server over HTTPS. It does not communicate directly with another phone or expose a website password or database credential.",
        "After the first successful download, Offline school data works without internet. The saved copy is encrypted; you can search supported learners, marks, attendance and academic setup. Enter or edit a recorded mark from 0 to 100; it is saved locally in Room and shown as pending. Pending edits are sent when a connection returns or when you tap Sync. A mark is not official until the server accepts it. If another user changed the same mark, both versions are kept until you explicitly choose one. Other records remain read-only, and this is not a complete portal backup.",
        "Use only a school-approved phone protected by a screen lock. Accepted mark edits are attributed to the Super Admin who issued the pairing code. The Super Admin can revoke a lost phone to block future server sync, but cannot remotely erase data already stored on a disconnected phone. Before handing this phone over, synchronize or resolve queued edits, then use Delete this phone's offline data and pairing."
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
        getWindow().setStatusBarColor(getResources().getColor(R.color.school_navy));
        getWindow().setNavigationBarColor(getResources().getColor(R.color.school_navy));
        setContentView(R.layout.activity_offline_help);
        illustration = findViewById(R.id.help_illustration);
        titleView = findViewById(R.id.help_title);
        descriptionView = findViewById(R.id.help_description);
        stepView = findViewById(R.id.help_step_count);
        previousButton = findViewById(R.id.help_previous_button);
        nextButton = findViewById(R.id.help_next_button);
        step = savedInstanceState == null ? 0 : savedInstanceState.getInt(STATE_STEP, 0);
        if (step < 0 || step >= images.length) step = 0;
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
        stepView.setText("Step " + (step + 1) + " of " + images.length);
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
