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
        "1. Pair an approved phone",
        "2. Download the encrypted snapshot",
        "3. Read saved records offline",
        "4. Refresh the Windows database",
        "5. Protect and revoke access"
    };
    private final String[] descriptions = {
        "While online, ask the Super Admin to create a separate one-use code under Settings → Device synchronization. Enter it only on the approved phone. It expires after 10 minutes and pairs one device.",
        "Tap Sync while connected to the internet. The phone sends the pairing code once, then downloads the approved record snapshot over HTTPS and stores it encrypted with Android Keystore.",
        "After a successful sync, use Offline school data to view cached learner, mark, attendance and academic setup records without internet. This Android snapshot is read-only; offline edits are not queued.",
        "The phone and Windows app do not transfer directly over Wi-Fi or hotspot. Both use the school HTTPS backend and Neon. After server data is updated, use Refresh from school in Windows to update that laptop's local database.",
        "Only pair a phone controlled by the school. Use Delete this phone's offline data and pairing before handing it over. The Super Admin can revoke a paired device; app data is encrypted locally."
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
