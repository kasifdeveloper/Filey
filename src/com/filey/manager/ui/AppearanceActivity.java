package com.filey.manager.ui;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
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
    private SeekBar seekScale;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_appearance);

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
        seekScale = findViewById(R.id.seek_text_scale);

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
        int borderIdle = getColor(R.color.surface_rim_strong);
        int radius = ThemeHelper.dp(this, 12f);
        int strokeW = ThemeHelper.dp(this, 2f);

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
        gd.setStroke(selected ? strokeW : ThemeHelper.dp(this, 1f), selected ? accent : idle);
        frame.setBackground(gd);
        lbl.setTextColor(selected ? accent : getColor(R.color.text_tertiary));
    }

    private void renderAccentSwatches() {
        accentRow.removeAllViews();
        int selectedIdx = AppPrefs.getAccentIndex(this);
        boolean night = ThemeHelper.isNightActive(this);
        int outer = ThemeHelper.dp(this, 38f);
        int inner = ThemeHelper.dp(this, 28f);
        int gap = ThemeHelper.dp(this, 10f);

        for (int i = 0; i < AccentPalette.NAMES.length; i++) {
            final int idx = i;
            int col = AccentPalette.getAccentColor(i, night);

            FrameLayout wrap = new FrameLayout(this);
            if (i == selectedIdx) {
                GradientDrawable ring = new GradientDrawable();
                ring.setShape(GradientDrawable.OVAL);
                ring.setColor(0x00000000);
                ring.setStroke(ThemeHelper.dp(this, 2f), col);
                wrap.setBackground(ring);
            }

            View dot = new View(this);
            GradientDrawable fill = new GradientDrawable();
            fill.setShape(GradientDrawable.OVAL);
            fill.setColor(col);
            dot.setBackground(fill);
            wrap.addView(dot, new FrameLayout.LayoutParams(inner, inner, Gravity.CENTER));

            wrap.setOnClickListener(v -> {
                if (AppPrefs.getAccentIndex(this) != idx) {
                    AppPrefs.setAccentIndex(this, idx);
                    recreate();
                }
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(outer, outer);
            if (i > 0) lp.leftMargin = gap;
            accentRow.addView(wrap, lp);
        }
    }
}
