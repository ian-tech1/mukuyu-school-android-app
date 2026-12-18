package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.content.res.Configuration;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowInsets;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SplashActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService databaseExecutor = Executors.newSingleThreadExecutor();
    private boolean databaseInitializationComplete;
    private boolean minimumSplashTimeComplete;
    private String databaseInitializationError;
    private final Runnable openPortal = () -> {
        if (!databaseInitializationComplete || !minimumSplashTimeComplete || isFinishing() || isDestroyed()) return;
        Intent main = new Intent(SplashActivity.this, MainActivity.class);
        if (databaseInitializationError != null) main.putExtra("offline_database_error", databaseInitializationError);
        if (getIntent() != null && Intent.ACTION_VIEW.equals(getIntent().getAction())) {
            main.setAction(Intent.ACTION_VIEW);
            main.setData(getIntent().getData());
        }
        startActivity(main);
        finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(getResources().getColor(R.color.school_navy));
        getWindow().setNavigationBarColor(getResources().getColor(R.color.school_navy));
        NativeSessionStore.removeLegacyPlaintextWorkspace(this);
        setContentView(R.layout.activity_splash);
        View root = findViewById(R.id.splash_content);
        ImageView logo = findViewById(R.id.splash_logo);
        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
            int compactSize = dp(144);
            logo.setLayoutParams(new LinearLayout.LayoutParams(compactSize, compactSize));
            root.setPadding(dp(16), dp(16), dp(16), dp(16));
            TextView title = findViewById(R.id.splash_title);
            LinearLayout.LayoutParams titleParams = (LinearLayout.LayoutParams) title.getLayoutParams();
            titleParams.topMargin = dp(10);
            title.setLayoutParams(titleParams);
            title.setTextSize(19);
            TextView tagline = findViewById(R.id.splash_tagline);
            LinearLayout.LayoutParams taglineParams = (LinearLayout.LayoutParams) tagline.getLayoutParams();
            taglineParams.topMargin = dp(3);
            tagline.setLayoutParams(taglineParams);
            tagline.setTextSize(12);
            View progress = findViewById(R.id.splash_progress);
            LinearLayout.LayoutParams progressParams = (LinearLayout.LayoutParams) progress.getLayoutParams();
            progressParams.topMargin = dp(14);
            progress.setLayoutParams(progressParams);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarContrastEnforced(false);
            int left = root.getPaddingLeft();
            int top = root.getPaddingTop();
            int right = root.getPaddingRight();
            int bottom = root.getPaddingBottom();
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(left + safe.left, top + safe.top, right + safe.right, bottom + safe.bottom);
                return insets;
            });
            root.requestApplyInsets();
        }
        Animation fade = new AlphaAnimation(0.35f, 1f);
        fade.setDuration(900);
        fade.setRepeatMode(Animation.REVERSE);
        fade.setRepeatCount(1);
        logo.startAnimation(fade);
        findViewById(R.id.splash_content).setVisibility(View.VISIBLE);
        TextView databaseStatus = findViewById(R.id.splash_database_status);
        databaseStatus.setText("Preparing the on-device Room/SQLite database…");
        databaseExecutor.execute(() -> {
            String readyStatus = null;
            String initializationError = null;
            try {
                OfflineCacheStore store = new OfflineCacheStore(getApplicationContext());
                readyStatus = store.getDatabaseStatus();
                boolean online = OfflineReadiness.isNetworkAvailable(getApplicationContext());
                if (OfflineReadiness.hasUsableSnapshot(store)) {
                    readyStatus = OfflineReadiness.statusLine(store, online);
                }
            } catch (Exception exception) {
                initializationError = "The local database could not be opened. Existing local data was not erased.";
            }
            final String status = readyStatus;
            final String error = initializationError;
            runOnUiThread(() -> {
                databaseInitializationComplete = true;
                databaseInitializationError = error;
                databaseStatus.setText(error == null ? status : error + " Offline records are unavailable until it is repaired.");
                openPortal.run();
            });
        });
        handler.postDelayed(() -> {
            minimumSplashTimeComplete = true;
            openPortal.run();
        }, 1500L);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(openPortal);
        databaseExecutor.shutdown();
        super.onDestroy();
    }
}
