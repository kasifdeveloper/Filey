package com.filey.manager.ui;

import com.filey.manager.ui.view.KoshDialog;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.data.VaultStore;
import com.filey.manager.engine.ThumbnailLoader;
import com.filey.manager.ui.view.KoshSwitch;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.ThemeHelper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SettingsActivity extends BaseFileyActivity {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private TextView tvThemeVal, tvViewVal, tvVaultVal;
    private View accentDot;
    private KoshSwitch swHidden;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        tvThemeVal = findViewById(R.id.tv_set_theme_val);
        tvViewVal = findViewById(R.id.tv_set_view_val);
        tvVaultVal = findViewById(R.id.tv_set_vault_val);
        accentDot = findViewById(R.id.v_set_accent_dot);
        swHidden = findViewById(R.id.sw_set_hidden);

        View btnBack = findViewById(R.id.btn_set_back);
        View rowTheme = findViewById(R.id.row_set_theme);
        View rowAccent = findViewById(R.id.row_set_accent);
        View rowView = findViewById(R.id.row_set_view);
        View rowVault = findViewById(R.id.row_set_vault);
        View rowTrash = findViewById(R.id.row_set_trash);
        View rowCache = findViewById(R.id.row_set_cache);
        View rowAbout = findViewById(R.id.row_set_about);

        ThemeHelper.applyPressScale(btnBack);

        btnBack.setOnClickListener(v -> finish());
        rowTheme.setOnClickListener(v -> startActivity(new Intent(this, AppearanceActivity.class)));
        rowAccent.setOnClickListener(v -> startActivity(new Intent(this, AppearanceActivity.class)));
        rowView.setOnClickListener(v -> showDefaultViewPicker());

        swHidden.setOnCheckedChangeListener((sw, checked) -> AppPrefs.setShowHiddenFiles(this, checked));

        rowVault.setOnClickListener(v -> startActivity(new Intent(this, VaultActivity.class)));
        rowTrash.setOnClickListener(v -> startActivity(new Intent(this, TrashActivity.class)));

        rowCache.setOnClickListener(v -> {
            long freed = ThumbnailLoader.getDiskCacheSizeBytes();
            ThumbnailLoader.clearCache();
            String msg = freed > 0L
                    ? ("Cleared " + FormatUtils.formatSize(freed) + " thumbnail cache")
                    : "Thumbnail cache cleared";
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        });
        rowAbout.setOnClickListener(v -> SettingsPaneController.showAboutDialog(this));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshValues();
    }

    private void refreshValues() {
        int theme = AppPrefs.getThemeMode(this);
        tvThemeVal.setText(theme == AppPrefs.THEME_DARK ? "Dark" : theme == AppPrefs.THEME_LIGHT ? "Light" : "System");

        int accent = AccentPalette.getAccentColor(this);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(accent);
        accentDot.setBackground(gd);

        // Flagship soft-tinted squircle Lucide badges
        ThemeHelper.tintBadge(findViewById(R.id.badge_set_theme), findViewById(R.id.iv_set_theme), accent, this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_set_accent), findViewById(R.id.iv_set_accent), accent, this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_set_view), findViewById(R.id.iv_set_view), getColor(R.color.cat_documents), this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_set_hidden), findViewById(R.id.iv_set_hidden), accent, this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_set_vault), findViewById(R.id.iv_set_vault), accent, this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_set_trash), findViewById(R.id.iv_set_trash), getColor(R.color.cat_images), this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_set_cache), findViewById(R.id.iv_set_cache), getColor(R.color.cat_videos), this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_set_about), findViewById(R.id.iv_set_about), accent, this);

        TextView tvAboutVal = findViewById(R.id.tv_set_about_val);
        if (tvAboutVal != null) {
            tvAboutVal.setText("v" + SettingsPaneController.getAppVersionName(this));
        }

        int vm = AppPrefs.getDefaultViewMode(this);
        tvViewVal.setText(vm == AppPrefs.VIEW_GRID ? "Grid" : vm == AppPrefs.VIEW_COMPACT ? "Columns" : "List");

        swHidden.setChecked(AppPrefs.showHiddenFiles(this));

        io.execute(() -> {
            int vaultCount = VaultStore.get(this).listAll().size();
            main.post(() -> tvVaultVal.setText(vaultCount + (vaultCount == 1 ? " item" : " items")));
        });
    }

    private void showDefaultViewPicker() {
        String[] labels = {"List", "Grid"};
        int[] modes = {AppPrefs.VIEW_LIST, AppPrefs.VIEW_GRID};
        KoshDialog.choices(this, R.drawable.ic_lu_layout_grid, "Default view", labels, null, which -> {
            AppPrefs.setDefaultViewMode(this, modes[which]);
            refreshValues();
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }
}
