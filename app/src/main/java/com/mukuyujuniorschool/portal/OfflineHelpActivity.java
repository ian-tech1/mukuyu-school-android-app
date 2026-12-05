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
        R.drawable.offline_help_windows_refresh,
        R.drawable.offline_help_security
    };
    private final String[] titles = {
        "1. Admin creates a code",
        "2. Pair and sync this phone",
        "3. Read the saved copy offline",
        "4. Windows sync is separate",
        "5. Protect and revoke access"
    };
    private final String[] descriptions = {
        "The Super Admin signs in to the online school portal, opens Settings → Device synchronization, and selects Create device pairing code. The code is shown once, works once, expires after 10 minutes, and is for one device only. Ask for a separate code for every approved phone or laptop; keep each code private.",
        "Connect this phone to the internet (Wi-Fi, mobile data, or a hotspot that has internet). In the app tap Sync, enter this phone's code, then tap Pair and sync. The phone securely connects to the school server over HTTPS; it does not pair directly with another phone or laptop and does not receive a website password or database credential.",
        "After the first successful download, tap Offline school data to view this phone's last saved copy without internet. It is encrypted and read-only: you can search supported academic setup, learners, marks, attendance, and term notes, but Android does not save or upload edits made offline. When paired, the app quietly refreshes a copy older than 30 minutes when opened or when internet returns; tap Sync to refresh immediately. Check the last-downloaded time because a disconnected phone can still show an older copy.",
        "The Windows laptop needs its own Super Admin code and its own online pairing. On Windows, Refresh from school downloads records only; Sync now (two-way) is a separate manual action for supported laptop changes and server updates. Both devices connect separately to the school server—hotspot provides internet but does not transfer records directly between devices.",
        "Use only a school-approved phone with a screen lock. The Super Admin can revoke a lost phone to block future server sync, but cannot remotely erase records already cached on a disconnected phone. Before handing this phone over, use Delete this phone's offline data and pairing."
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
