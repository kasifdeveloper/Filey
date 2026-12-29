package com.filey.manager.ui;

import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.PermissionHelper;
import com.filey.manager.util.ThemeHelper;

public class PermissionActivity extends BaseFileyActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ThemeHelper.enableEdgeToEdge(this);
        setContentView(R.layout.activity_permission);
        ThemeHelper.applySystemBars(this);

        View root = findViewById(R.id.perm_root);
        if (root != null) {
            final int baseH = ThemeHelper.dp(this, 24f);
            final int baseV = ThemeHelper.dp(this, 24f);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                int top = 0;
                int bot = 0;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    android.graphics.Insets bars = insets.getInsets(
                            android.view.WindowInsets.Type.systemBars()
                                    | android.view.WindowInsets.Type.displayCutout());
                    top = bars.top;
                    bot = bars.bottom;
                } else {
                    top = insets.getSystemWindowInsetTop();
                    bot = insets.getSystemWindowInsetBottom();
                }
                v.setPadding(baseH, baseV + top, baseH, baseV + bot);
                return insets;
            });
            root.requestApplyInsets();
        }

        boolean dark = ThemeHelper.isNightActive(this);
        int accent = AccentPalette.getAccentColor(this);
        int onAccent = AccentPalette.getOnAccentColor(this);

        // Hero M3 squircle badge
        styleTonalBadge(findViewById(R.id.perm_shield_badge), findViewById(R.id.iv_perm_shield),
                accent, dark, 28f);

        // Feature row icon badges
        styleTonalBadge(findViewById(R.id.perm_feat_badge_1), findViewById(R.id.iv_perm_feat_1),
                accent, dark, 12f);
        styleTonalBadge(findViewById(R.id.perm_feat_badge_2), findViewById(R.id.iv_perm_feat_2),
                accent, dark, 12f);
        styleTonalBadge(findViewById(R.id.perm_feat_badge_3), findViewById(R.id.iv_perm_feat_3),
                accent, dark, 12f);

        // High-contrast SOLID M3 Primary Filled Pill (readable in both Light & Dark themes)
        TextView btnAllow = findViewById(R.id.btn_allow_storage);
        GradientDrawable allowBg = new GradientDrawable();
        allowBg.setShape(GradientDrawable.RECTANGLE);
        allowBg.setCornerRadius(ThemeHelper.dp(this, 27f));
        allowBg.setColor(accent);
        btnAllow.setBackground(allowBg);
        btnAllow.setTextColor(onAccent);
        ThemeHelper.setCenteredIconText(btnAllow, R.drawable.ic_fl_check, onAccent, "Allow access", 18, 8);
        ThemeHelper.applyPressScale(btnAllow);
        btnAllow.setOnClickListener(v -> PermissionHelper.requestFullStorageAccess(this));

        // Clean M3 Tonal Secondary Pill
        TextView btnExit = findViewById(R.id.btn_perm_exit);
        int exitInk = getColor(R.color.text_primary);
        btnExit.setTextColor(exitInk);
        ThemeHelper.setCenteredIconText(btnExit, R.drawable.ic_fl_close, exitInk, "Not now", 16, 7);
        ThemeHelper.applyPressScale(btnExit);
        btnExit.setOnClickListener(v -> finishAffinity());
    }

    private void styleTonalBadge(View wrap, ImageView icon, int accent, boolean dark, float radiusDp) {
        if (wrap != null) {
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(ThemeHelper.dp(this, radiusDp));
            bg.setColor(ThemeHelper.withAlpha(accent, dark ? 44 : 26));
            wrap.setBackground(bg);
        }
        if (icon != null) {
            icon.setColorFilter(accent);
        }
    }

    private void proceedToMainAfterGrant() {
        try {
            com.filey.manager.engine.StorageEngine.invalidateDirectoryCache(null);
            com.filey.manager.engine.StorageEngine.clearCategoryCache();
            com.filey.manager.engine.StorageEngine.invalidateStatsCache(this);
            com.filey.manager.data.FileIndexDb.get(this).syncAsync();
        } catch (Throwable ignored) {}
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (PermissionHelper.hasFullStorageAccess(this)) {
            proceedToMainAfterGrant();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (PermissionHelper.hasFullStorageAccess(this)) {
            proceedToMainAfterGrant();
        }
    }
}
