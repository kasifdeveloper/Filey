package com.filey.manager.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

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
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);

        View group = findViewById(R.id.splash_brand_group);
        if (!MotionSpec.isReducedMotion(this)) {
            group.setAlpha(0f);
            group.setTranslationY(ThemeHelper.dp(this, 12f));
            group.setScaleX(0.94f);
            group.setScaleY(0.94f);
            group.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(280L)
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
