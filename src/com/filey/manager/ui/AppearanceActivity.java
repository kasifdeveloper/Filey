package com.filey.manager.ui;


import android.view.ViewGroup;
import com.filey.manager.util.FileyThemeEngine;
import android.widget.ImageView;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.ui.view.KoshSwitch;
import com.filey.manager.ui.view.ThemeMiniatureView;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

public class AppearanceActivity extends BaseFileyActivity {
    private FrameLayout frameLight, frameDark, frameSystem;
    private TextView tvLight, tvDark, tvSystem;
    private ThemeMiniatureView miniLight, miniDark, miniSystem;
    private LinearLayout accentRow;
    private View cardWallpaperTheme;
    private FrameLayout badgeWallpaperPreview;
    private ImageView ivWallpaperPreview;
    private KoshSwitch swWallpaperTheme;
    private SeekBar seekScale;
    private boolean bindingWallpaperToggle = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_appearance);
        AccentPalette.refreshWallpaperIfChanged(this);

        View btnBack = findViewById(R.id.btn_appearance_back);
        ThemeHelper.applyPressScale(btnBack);
        btnBack.setOnClickListener(v -> finish());

        frameLight = findViewById(R.id.frame_theme_light);
        frameDark = findViewById(R.id.frame_theme_dark);
        frameSystem = findViewById(R.id.frame_theme_system);
        tvLight = findViewById(R.id.tv_theme_light);
        tvDark = findViewById(R.id.tv_theme_dark);
        tvSystem = findViewById(R.id.tv_theme_system);
        miniLight = findViewById(R.id.mini_theme_light);
        miniDark = findViewById(R.id.mini_theme_dark);
        miniSystem = findViewById(R.id.mini_theme_system);
        accentRow = findViewById(R.id.accent_row_container);
        if (accentRow != null) accentRow.setTag(AccentPalette.TAG_KEEP_PALETTE);
        cardWallpaperTheme = findViewById(R.id.card_wallpaper_theme);
        badgeWallpaperPreview = findViewById(R.id.badge_wallpaper_preview);
        ivWallpaperPreview = findViewById(R.id.iv_wallpaper_preview);
        swWallpaperTheme = findViewById(R.id.sw_wallpaper_theme);
        if (badgeWallpaperPreview != null) badgeWallpaperPreview.setTag(AccentPalette.TAG_KEEP_PALETTE);
        seekScale = findViewById(R.id.seek_text_scale);

        if (cardWallpaperTheme != null) {
            if (!AccentPalette.isWallpaperThemeSupported()) {
                cardWallpaperTheme.setVisibility(View.GONE);
            } else {
                ThemeHelper.applyPressScale(cardWallpaperTheme);
                cardWallpaperTheme.setOnClickListener(v -> {
                    if (swWallpaperTheme != null) {
                        swWallpaperTheme.setChecked(!swWallpaperTheme.isChecked());
                    }
                });
            }
        }
        if (swWallpaperTheme != null) {
            swWallpaperTheme.setOnCheckedChangeListener((sw, checked) -> {
                if (bindingWallpaperToggle) return;
                if (AppPrefs.isWallpaperThemeEnabled(this) != checked) {
                    AppPrefs.setWallpaperThemeEnabled(this, checked);
                    AccentPalette.invalidateWallpaperCache();
                    recreate();
                }
            });
        }

        View cardLight = findViewById(R.id.card_theme_light);
        View cardDark = findViewById(R.id.card_theme_dark);
        View cardSystem = findViewById(R.id.card_theme_system);
        cardLight.setOnClickListener(v -> selectTheme(AppPrefs.THEME_LIGHT));
        cardDark.setOnClickListener(v -> selectTheme(AppPrefs.THEME_DARK));
        cardSystem.setOnClickListener(v -> selectTheme(AppPrefs.THEME_SYSTEM));

        int curScale = AppPrefs.getTextScaleIndex(this);
        seekScale.setProgress(Math.max(0, Math.min(2, curScale)));
        seekScale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {}
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {
                if (sb.getProgress() != AppPrefs.getTextScaleIndex(AppearanceActivity.this)) {
                    AppPrefs.setTextScaleIndex(AppearanceActivity.this, sb.getProgress());
                    recreate();
                }
            }
        });

        KoshSwitch swSizes = findViewById(R.id.sw_app_folder_sizes);
        swSizes.setChecked(AppPrefs.showFolderSizes(this));
        swSizes.setOnCheckedChangeListener((sw, c) -> AppPrefs.setShowFolderSizes(this, c));

        KoshSwitch swExt = findViewById(R.id.sw_app_extensions);
        swExt.setChecked(AppPrefs.showFileExtensions(this));
        swExt.setOnCheckedChangeListener((sw, c) -> AppPrefs.setShowFileExtensions(this, c));

        KoshSwitch swHidden = findViewById(R.id.sw_show_hidden);
        swHidden.setChecked(AppPrefs.showHiddenFiles(this));
        swHidden.setOnCheckedChangeListener((sw, c) -> AppPrefs.setShowHiddenFiles(this, c));

        renderAppearanceState();
    }

    private void selectTheme(int mode) {
        if (AppPrefs.getThemeMode(this) == mode) return;
        AppPrefs.setThemeMode(this, mode);
        recreate();
    }

    private void renderAppearanceState() {
        int mode = AppPrefs.getThemeMode(this);
        int accent = AccentPalette.getAccentColor(this);
        int cardBg = this.getColor(R.color.fy_card);
        int radius = ThemeHelper.dp(this, 22f);
        int strokeW = ThemeHelper.dp(this, 2f);
        boolean isDarkPrev = ThemeHelper.isNightActive(this);
        boolean wallpaperOn = AccentPalette.isWallpaperThemeSupported()
                && AppPrefs.isWallpaperThemeEnabled(this);

        miniLight.configure(ThemeMiniatureView.MODE_LIGHT, accent);
        miniDark.configure(ThemeMiniatureView.MODE_DARK, accent);
        miniSystem.configure(ThemeMiniatureView.MODE_SYSTEM, accent);

        styleThemeCard(findViewById(R.id.card_theme_light), tvLight, mode == AppPrefs.THEME_LIGHT, accent, cardBg, radius, strokeW);
        styleThemeCard(findViewById(R.id.card_theme_dark), tvDark, mode == AppPrefs.THEME_DARK, accent, cardBg, radius, strokeW);
        styleThemeCard(findViewById(R.id.card_theme_system), tvSystem, mode == AppPrefs.THEME_SYSTEM, accent, cardBg, radius, strokeW);

        TextView secTheme = findViewById(R.id.tv_app_sec_theme);
        TextView secAccent = findViewById(R.id.tv_app_sec_accent);
        TextView secText = findViewById(R.id.tv_app_sec_text);
        if (secTheme != null) secTheme.setTextColor(accent);
        if (secAccent != null) secAccent.setTextColor(accent);
        if (secText != null) secText.setTextColor(accent);

        seekScale.setProgressTintList(ColorStateList.valueOf(accent));
        seekScale.setThumbTintList(ColorStateList.valueOf(accent));

        View prevHero = findViewById(R.id.app_preview_hero);
        if (prevHero != null) prevHero.setBackground(FileyThemeEngine.rounded(this, AccentPalette.getHeroContainer(this), 20f));
        View prevSparkle = findViewById(R.id.app_preview_sparkle_bg);
        if (prevSparkle != null) prevSparkle.setBackground(FileyThemeEngine.rounded(this, isDarkPrev ? accent : AccentPalette.getSoftBg(this), 24f));
        ImageView ivSparkle = findViewById(R.id.iv_app_preview_sparkle);
        if (ivSparkle != null) ivSparkle.setColorFilter(isDarkPrev ? AccentPalette.getOnAccentColor(this) : accent);

        renderWallpaperCard(wallpaperOn, isDarkPrev, accent, cardBg);
        renderAccentSwatches(wallpaperOn);
    }

    private void renderWallpaperCard(boolean wallpaperOn, boolean dark, int activeAccent, int cardBg) {
        if (cardWallpaperTheme == null || !AccentPalette.isWallpaperThemeSupported()) return;

        int wpAccent = AccentPalette.getWallpaperPreviewColor(this, dark);
        int wpSoft = AccentPalette.getWallpaperPreviewSoftBg(this, dark);
        int wpOnAcc = AccentPalette.getWallpaperPreviewOnAccent(this, dark);

        GradientDrawable cardGd = new GradientDrawable();
        cardGd.setCornerRadius(ThemeHelper.dp(this, 26f));
        cardGd.setColor(cardBg);
        if (wallpaperOn) {
            cardGd.setStroke(ThemeHelper.dp(this, 1.8f), activeAccent);
        }
        cardWallpaperTheme.setBackground(cardGd);

        if (badgeWallpaperPreview != null) {
            badgeWallpaperPreview.setBackground(FileyThemeEngine.rounded(
                    this, dark ? wpAccent : wpSoft, 14f));
        }
        if (ivWallpaperPreview != null) {
            ivWallpaperPreview.setColorFilter(dark ? wpOnAcc : wpAccent);
        }
        if (swWallpaperTheme != null) {
            bindingWallpaperToggle = true;
            swWallpaperTheme.setChecked(wallpaperOn);
            bindingWallpaperToggle = false;
        }
    }

    private void styleThemeCard(View card, TextView lbl, boolean selected,
                                int accent, int cardBg, int radius, int strokeW) {
        if (card == null) return;
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(radius);
        gd.setColor(cardBg);
        if (selected) {
            gd.setStroke(strokeW, accent);
        }
        card.setBackground(gd);
        if (lbl != null) lbl.setTextColor(this.getColor(R.color.text_primary));
    }

    private void renderAccentSwatches(boolean wallpaperOn) {
        accentRow.removeAllViews();
        accentRow.setAlpha(wallpaperOn ? 0.58f : 1f);
        int selectedIdx = AppPrefs.getAccentIndex(this);
        boolean night = ThemeHelper.isNightActive(this);
        int dotSize = ThemeHelper.dp(this, 38f);
        int gap = ThemeHelper.dp(this, 6f);

        for (int i = 0; i < AccentPalette.NAMES.length; i++) {
            final int idx = i;
            int col = AccentPalette.getAccentColor(i, night);

            FrameLayout wrap = new FrameLayout(this);
            if (!wallpaperOn && i == selectedIdx) {
                GradientDrawable outer = new GradientDrawable();
                outer.setShape(GradientDrawable.OVAL);
                outer.setColor(col);
                wrap.setBackground(outer);

                View innerRing = new View(this);
                GradientDrawable ring = new GradientDrawable();
                ring.setShape(GradientDrawable.OVAL);
                ring.setColor(Color.TRANSPARENT);
                int onAcc = AccentPalette.getOnAccentColor(this);
                ring.setStroke(ThemeHelper.dp(this, 2f), onAcc);
                innerRing.setBackground(ring);
                int ringSz = ThemeHelper.dp(this, 22f);
                wrap.addView(innerRing, new FrameLayout.LayoutParams(ringSz, ringSz, Gravity.CENTER));

                ImageView chk = new ImageView(this);
                chk.setImageResource(R.drawable.ic_fl_check);
                chk.setColorFilter(onAcc);
                int csz = ThemeHelper.dp(this, 14f);
                wrap.addView(chk, new FrameLayout.LayoutParams(csz, csz, Gravity.CENTER));
            } else {
                GradientDrawable fill = new GradientDrawable();
                fill.setShape(GradientDrawable.OVAL);
                fill.setColor(col);
                wrap.setBackground(fill);
            }

            ThemeHelper.applyPressScale(wrap);
            wrap.setOnClickListener(v -> {
                if (AppPrefs.isWallpaperThemeEnabled(this) || AppPrefs.getAccentIndex(this) != idx) {
                    AppPrefs.setWallpaperThemeEnabled(this, false);
                    AppPrefs.setAccentIndex(this, idx);
                    this.recreate();
                }
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dotSize, dotSize);
            if (i > 0) lp.leftMargin = gap;
            accentRow.addView(wrap, lp);
        }
    }
}
