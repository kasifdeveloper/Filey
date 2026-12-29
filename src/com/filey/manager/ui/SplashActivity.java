package com.filey.manager.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import com.filey.manager.ui.view.FileyLogoDrawable;

import com.filey.manager.R;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.PermissionHelper;
import com.filey.manager.util.ThemeHelper;

public class SplashActivity extends BaseFileyActivity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable routeRunnable = () -> {
        if (isFinishing() || isDestroyed()) return;
        Class<?> target = PermissionHelper.hasFullStorageAccess(this)
                ? MainActivity.class
                : PermissionActivity.class;
        startActivity(new Intent(this, target));
        if (MotionSpec.isReducedMotion(this)) {
            overridePendingTransition(0, 0);
        } else {
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        }
        finish();
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);
        ImageView ivLogo = findViewById(R.id.iv_splash_logo);
        if (ivLogo != null) ivLogo.setImageDrawable(new FileyLogoDrawable(this));

        View group = findViewById(R.id.splash_brand_group);
        if (group != null && !MotionSpec.isReducedMotion(this)) {
            group.setAlpha(1f);
            group.setTranslationY(ThemeHelper.dp(this, 8f));
            group.setScaleX(0.96f);
            group.setScaleY(0.96f);
            group.animate()
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(240L)
                    .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                    .start();
        }

        handler.postDelayed(routeRunnable, 340);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(routeRunnable);
    }
}
