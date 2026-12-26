package com.filey.manager.ui;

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
import com.filey.manager.util.AccentPalette;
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
    private final SeekBar seekScale;
    private final KoshSwitch swSizes, swExt, swHidden;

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
        seekScale = rootView.findViewById(R.id.seek_text_scale);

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
        activity.recreate();
    }

    private void renderAppearanceState() {
        int mode = AppPrefs.getThemeMode(activity);
        int accent = AccentPalette.getAccentColor(activity);
        int borderIdle = activity.getColor(R.color.surface_rim_strong);
        int radius = ThemeHelper.dp(activity, 12f);
        int strokeW = ThemeHelper.dp(activity, 2f);

        miniLight.configure(ThemeMiniatureView.MODE_LIGHT, accent);
        miniDark.configure(ThemeMiniatureView.MODE_DARK, accent);
        miniSystem.configure(ThemeMiniatureView.MODE_SYSTEM, accent);

        styleThemeFrame(frameLight, tvLight, mode == AppPrefs.THEME_LIGHT, accent, borderIdle, radius, strokeW);
        styleThemeFrame(frameDark, tvDark, mode == AppPrefs.THEME_DARK, accent, borderIdle, radius, strokeW);
        styleThemeFrame(frameSystem, tvSystem, mode == AppPrefs.THEME_SYSTEM, accent, borderIdle, radius, strokeW);

        seekScale.setProgressTintList(ColorStateList.valueOf(accent));
        seekScale.setThumbTintList(ColorStateList.valueOf(accent));

        renderAccentSwatches();
    }

    private void styleThemeFrame(FrameLayout frame, TextView lbl, boolean selected,
                                 int accent, int idle, int radius, int strokeW) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(radius);
        gd.setColor(0x00000000);
        gd.setStroke(selected ? strokeW : ThemeHelper.dp(activity, 1f), selected ? accent : idle);
        frame.setBackground(gd);
        lbl.setTextColor(selected ? accent : activity.getColor(R.color.text_tertiary));
    }

    private void renderAccentSwatches() {
        accentRow.removeAllViews();
        int selectedIdx = AppPrefs.getAccentIndex(activity);
        boolean night = ThemeHelper.isNightActive(activity);
        int outer = ThemeHelper.dp(activity, 38f);
        int inner = ThemeHelper.dp(activity, 28f);
        int gap = ThemeHelper.dp(activity, 10f);

        for (int i = 0; i < AccentPalette.NAMES.length; i++) {
            final int idx = i;
            int col = AccentPalette.getAccentColor(i, night);

            FrameLayout wrap = new FrameLayout(activity);
            if (i == selectedIdx) {
                GradientDrawable ring = new GradientDrawable();
                ring.setShape(GradientDrawable.OVAL);
                ring.setColor(0x00000000);
                ring.setStroke(ThemeHelper.dp(activity, 2f), col);
                wrap.setBackground(ring);
            }

            View dot = new View(activity);
            GradientDrawable fill = new GradientDrawable();
            fill.setShape(GradientDrawable.OVAL);
            fill.setColor(col);
            dot.setBackground(fill);
            wrap.addView(dot, new FrameLayout.LayoutParams(inner, inner, Gravity.CENTER));

            ThemeHelper.applyPressScale(wrap);
            if (i == selectedIdx && !MotionSpec.isReducedMotion(activity)) {
                wrap.setScaleX(0.84f);
                wrap.setScaleY(0.84f);
                wrap.animate().scaleX(1f).scaleY(1f)
                        .setDuration(220L)
                        .setInterpolator(MotionSpec.SPRING_SOFT)
                        .start();
            }
            wrap.setOnClickListener(v -> {
                if (AppPrefs.getAccentIndex(activity) != idx) {
                    AppPrefs.setAccentIndex(activity, idx);
                    activity.recreate();
                }
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(outer, outer);
            if (i > 0) lp.leftMargin = gap;
            accentRow.addView(wrap, lp);
        }
    }
}
