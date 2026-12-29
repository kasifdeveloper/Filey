package com.filey.manager.ui;


import android.graphics.Color;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.ui.view.KoshSwitch;
import com.filey.manager.ui.view.ThemeMiniatureView;
import android.widget.ImageView;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FileyThemeEngine;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

/**
 * In-window Single-Activity Appearance / Theme Studio pane hosted inside MainActivity's in_window_host.
 */
public class AppearancePaneController {
    private final Activity activity;
    private final View rootView;
    private final Runnable onBack;

    private final FrameLayout frameLight, frameDark, frameSystem;
    private final TextView tvLight, tvDark, tvSystem;
    private final ThemeMiniatureView miniLight, miniDark, miniSystem;
    private final LinearLayout accentRow;
    private final View cardWallpaperTheme;
    private final FrameLayout badgeWallpaperPreview;
    private final ImageView ivWallpaperPreview;
    private final KoshSwitch swWallpaperTheme;
    private final SeekBar seekScale;
    private final KoshSwitch swSizes, swExt, swHidden;
    private boolean bindingWallpaperToggle = false;

    public AppearancePaneController(Activity activity, ViewGroup parent, Runnable onBack) {
        this.activity = activity;
        this.onBack = onBack;
        this.rootView = LayoutInflater.from(activity).inflate(R.layout.activity_appearance, parent, false);

        View btnBack = rootView.findViewById(R.id.btn_appearance_back);
        ThemeHelper.applyPressScale(btnBack);
        btnBack.setOnClickListener(v -> { if (this.onBack != null) this.onBack.run(); });

        frameLight = rootView.findViewById(R.id.frame_theme_light);
        frameDark = rootView.findViewById(R.id.frame_theme_dark);
        frameSystem = rootView.findViewById(R.id.frame_theme_system);
        tvLight = rootView.findViewById(R.id.tv_theme_light);
        tvDark = rootView.findViewById(R.id.tv_theme_dark);
        tvSystem = rootView.findViewById(R.id.tv_theme_system);
        miniLight = rootView.findViewById(R.id.mini_theme_light);
        miniDark = rootView.findViewById(R.id.mini_theme_dark);
        miniSystem = rootView.findViewById(R.id.mini_theme_system);
        accentRow = rootView.findViewById(R.id.accent_row_container);
        if (accentRow != null) accentRow.setTag(AccentPalette.TAG_KEEP_PALETTE);
        cardWallpaperTheme = rootView.findViewById(R.id.card_wallpaper_theme);
        badgeWallpaperPreview = rootView.findViewById(R.id.badge_wallpaper_preview);
        ivWallpaperPreview = rootView.findViewById(R.id.iv_wallpaper_preview);
        swWallpaperTheme = rootView.findViewById(R.id.sw_wallpaper_theme);
        if (badgeWallpaperPreview != null) badgeWallpaperPreview.setTag(AccentPalette.TAG_KEEP_PALETTE);
        AccentPalette.applyToTree(rootView);
        seekScale = rootView.findViewById(R.id.seek_text_scale);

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
                if (AppPrefs.isWallpaperThemeEnabled(activity) != checked) {
                    AppPrefs.setWallpaperThemeEnabled(activity, checked);
                    AccentPalette.invalidateWallpaperCache();
                    MainActivity.markRestoreAppearanceOnRecreate(activity);
                    activity.recreate();
                }
            });
        }

        View cardLight = rootView.findViewById(R.id.card_theme_light);
        View cardDark = rootView.findViewById(R.id.card_theme_dark);
        View cardSystem = rootView.findViewById(R.id.card_theme_system);
        ThemeHelper.applyPressScale(cardLight);
        ThemeHelper.applyPressScale(cardDark);
        ThemeHelper.applyPressScale(cardSystem);
        cardLight.setOnClickListener(v -> selectTheme(AppPrefs.THEME_LIGHT));
        cardDark.setOnClickListener(v -> selectTheme(AppPrefs.THEME_DARK));
        cardSystem.setOnClickListener(v -> selectTheme(AppPrefs.THEME_SYSTEM));

        seekScale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {}
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {
                if (sb.getProgress() != AppPrefs.getTextScaleIndex(activity)) {
                    AppPrefs.setTextScaleIndex(activity, sb.getProgress());
                    MainActivity.markRestoreAppearanceOnRecreate(activity);
                    activity.recreate();
                }
            }
        });

        swSizes = rootView.findViewById(R.id.sw_app_folder_sizes);
        swSizes.setOnCheckedChangeListener((sw, c) -> AppPrefs.setShowFolderSizes(activity, c));

        swExt = rootView.findViewById(R.id.sw_app_extensions);
        swExt.setOnCheckedChangeListener((sw, c) -> AppPrefs.setShowFileExtensions(activity, c));

        swHidden = rootView.findViewById(R.id.sw_show_hidden);
        swHidden.setOnCheckedChangeListener((sw, c) -> AppPrefs.setShowHiddenFiles(activity, c));
    }

    public View getView() {
        return rootView;
    }

    public void onShow() {
        AccentPalette.refreshWallpaperIfChanged(activity);
        int curScale = AppPrefs.getTextScaleIndex(activity);
        seekScale.setProgress(Math.max(0, Math.min(2, curScale)));
        swSizes.setChecked(AppPrefs.showFolderSizes(activity));
        swExt.setChecked(AppPrefs.showFileExtensions(activity));
        swHidden.setChecked(AppPrefs.showHiddenFiles(activity));
        renderAppearanceState();
    }

    public void onHide() {}

    private void selectTheme(int mode) {
        if (AppPrefs.getThemeMode(activity) == mode) return;
        AppPrefs.setThemeMode(activity, mode);
        MainActivity.markRestoreAppearanceOnRecreate(activity);
        activity.recreate();
    }

    private void renderAppearanceState() {
        int mode = AppPrefs.getThemeMode(activity);
        int accent = AccentPalette.getAccentColor(activity);
        int cardBg = activity.getColor(R.color.fy_card);
        int radius = ThemeHelper.dp(activity, 22f);
        int strokeW = ThemeHelper.dp(activity, 2f);
        boolean isDarkPrev = ThemeHelper.isNightActive(activity);
        boolean wallpaperOn = AccentPalette.isWallpaperThemeSupported()
                && AppPrefs.isWallpaperThemeEnabled(activity);

        miniLight.configure(ThemeMiniatureView.MODE_LIGHT, accent);
        miniDark.configure(ThemeMiniatureView.MODE_DARK, accent);
        miniSystem.configure(ThemeMiniatureView.MODE_SYSTEM, accent);

        styleThemeCard(rootView.findViewById(R.id.card_theme_light), tvLight, mode == AppPrefs.THEME_LIGHT, accent, cardBg, radius, strokeW);
        styleThemeCard(rootView.findViewById(R.id.card_theme_dark), tvDark, mode == AppPrefs.THEME_DARK, accent, cardBg, radius, strokeW);
        styleThemeCard(rootView.findViewById(R.id.card_theme_system), tvSystem, mode == AppPrefs.THEME_SYSTEM, accent, cardBg, radius, strokeW);

        TextView secTheme = rootView.findViewById(R.id.tv_app_sec_theme);
        TextView secAccent = rootView.findViewById(R.id.tv_app_sec_accent);
        TextView secText = rootView.findViewById(R.id.tv_app_sec_text);
        if (secTheme != null) secTheme.setTextColor(accent);
        if (secAccent != null) secAccent.setTextColor(accent);
        if (secText != null) secText.setTextColor(accent);

        seekScale.setProgressTintList(ColorStateList.valueOf(accent));

        View prevHero = rootView.findViewById(R.id.app_preview_hero);
        if (prevHero != null) prevHero.setBackground(FileyThemeEngine.rounded(activity, AccentPalette.getHeroContainer(activity), 20f));
        View prevSparkle = rootView.findViewById(R.id.app_preview_sparkle_bg);
        if (prevSparkle != null) prevSparkle.setBackground(FileyThemeEngine.rounded(activity,
                isDarkPrev ? accent : AccentPalette.getSoftBg(activity), 24f));
        ImageView ivSparkle = rootView.findViewById(R.id.iv_app_preview_sparkle);
        if (ivSparkle != null) ivSparkle.setColorFilter(isDarkPrev ? AccentPalette.getOnAccentColor(activity) : accent);

        renderWallpaperCard(wallpaperOn, isDarkPrev, accent, cardBg);
        renderAccentSwatches(wallpaperOn);
    }

    private void renderWallpaperCard(boolean wallpaperOn, boolean dark, int activeAccent, int cardBg) {
        if (cardWallpaperTheme == null || !AccentPalette.isWallpaperThemeSupported()) return;

        int wpAccent = AccentPalette.getWallpaperPreviewColor(activity, dark);
        int wpSoft = AccentPalette.getWallpaperPreviewSoftBg(activity, dark);
        int wpOnAcc = AccentPalette.getWallpaperPreviewOnAccent(activity, dark);

        GradientDrawable cardGd = new GradientDrawable();
        cardGd.setCornerRadius(ThemeHelper.dp(activity, 26f));
        cardGd.setColor(cardBg);
        if (wallpaperOn) {
            cardGd.setStroke(ThemeHelper.dp(activity, 1.8f), activeAccent);
        }
        cardWallpaperTheme.setBackground(cardGd);

        if (badgeWallpaperPreview != null) {
            badgeWallpaperPreview.setBackground(FileyThemeEngine.rounded(
                    activity, dark ? wpAccent : wpSoft, 14f));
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
        if (lbl != null) lbl.setTextColor(activity.getColor(R.color.text_primary));
    }

    private void renderAccentSwatches(boolean wallpaperOn) {
        accentRow.removeAllViews();
        accentRow.setAlpha(wallpaperOn ? 0.58f : 1f);
        int selectedIdx = AppPrefs.getAccentIndex(activity);
        boolean night = ThemeHelper.isNightActive(activity);
        int dotSize = ThemeHelper.dp(activity, 38f);
        int gap = ThemeHelper.dp(activity, 6f);

        for (int i = 0; i < AccentPalette.NAMES.length; i++) {
            final int idx = i;
            int col = AccentPalette.getAccentColor(i, night);

            FrameLayout wrap = new FrameLayout(activity);
            if (!wallpaperOn && i == selectedIdx) {
                GradientDrawable outer = new GradientDrawable();
                outer.setShape(GradientDrawable.OVAL);
                outer.setColor(col);
                wrap.setBackground(outer);

                View innerRing = new View(activity);
                GradientDrawable ring = new GradientDrawable();
                ring.setShape(GradientDrawable.OVAL);
                ring.setColor(Color.TRANSPARENT);
                int onAcc = AccentPalette.getOnAccentColor(activity);
                ring.setStroke(ThemeHelper.dp(activity, 2f), onAcc);
                innerRing.setBackground(ring);
                int ringSz = ThemeHelper.dp(activity, 22f);
                wrap.addView(innerRing, new FrameLayout.LayoutParams(ringSz, ringSz, Gravity.CENTER));

                ImageView chk = new ImageView(activity);
                chk.setImageResource(R.drawable.ic_fl_check);
                chk.setColorFilter(onAcc);
                int csz = ThemeHelper.dp(activity, 14f);
                wrap.addView(chk, new FrameLayout.LayoutParams(csz, csz, Gravity.CENTER));
            } else {
                GradientDrawable fill = new GradientDrawable();
                fill.setShape(GradientDrawable.OVAL);
                fill.setColor(col);
                wrap.setBackground(fill);
            }

            ThemeHelper.applyPressScale(wrap);
            wrap.setOnClickListener(v -> {
                if (AppPrefs.isWallpaperThemeEnabled(activity) || AppPrefs.getAccentIndex(activity) != idx) {
                    AppPrefs.setWallpaperThemeEnabled(activity, false);
                    AppPrefs.setAccentIndex(activity, idx);
                    MainActivity.markRestoreAppearanceOnRecreate(activity);
                    activity.recreate();
                }
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dotSize, dotSize);
            if (i > 0) lp.leftMargin = gap;
            accentRow.addView(wrap, lp);
        }
    }
}
