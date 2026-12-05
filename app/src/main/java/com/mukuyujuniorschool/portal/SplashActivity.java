package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.widget.ImageView;

public class SplashActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable openPortal = () -> {
        startActivity(new Intent(SplashActivity.this, MainActivity.class));
        finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(getResources().getColor(R.color.school_navy));
        getWindow().setNavigationBarColor(getResources().getColor(R.color.school_navy));
        setContentView(R.layout.activity_splash);
        ImageView logo = findViewById(R.id.splash_logo);
        Animation fade = new AlphaAnimation(0.35f, 1f);
        fade.setDuration(900);
        fade.setRepeatMode(Animation.REVERSE);
        fade.setRepeatCount(1);
        logo.startAnimation(fade);
        findViewById(R.id.splash_content).setVisibility(View.VISIBLE);
        handler.postDelayed(openPortal, 1500L);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(openPortal);
        super.onDestroy();
    }
}
