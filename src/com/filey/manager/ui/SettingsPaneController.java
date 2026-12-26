package com.filey.manager.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.data.VaultStore;
import com.filey.manager.engine.ThumbnailLoader;
import com.filey.manager.ui.view.KoshDialog;
import com.filey.manager.ui.view.KoshSwitch;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.ThemeHelper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * In-window Single-Activity Settings pane hosted inside MainActivity's in_window_host.
 */
public class SettingsPaneController {
    private final Activity activity;
    private final View rootView;
    private final Runnable onBack;
    private final Runnable onOpenAppearance;
    private final Runnable onOpenTrash;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private final TextView tvThemeVal, tvViewVal, tvVaultVal;
    private final View accentDot;
    private final KoshSwitch swHidden;

    public SettingsPaneController(Activity activity,
                                  ViewGroup parent,
                                  Runnable onBack,
                                  Runnable onOpenAppearance,
                                  Runnable onOpenTrash) {
        this.activity = activity;
        this.onBack = onBack;
        this.onOpenAppearance = onOpenAppearance;
        this.onOpenTrash = onOpenTrash;
        this.rootView = LayoutInflater.from(activity).inflate(R.layout.activity_settings, parent, false);

        tvThemeVal = rootView.findViewById(R.id.tv_set_theme_val);
        tvViewVal = rootView.findViewById(R.id.tv_set_view_val);
        tvVaultVal = rootView.findViewById(R.id.tv_set_vault_val);
        accentDot = rootView.findViewById(R.id.v_set_accent_dot);
        swHidden = rootView.findViewById(R.id.sw_set_hidden);

        View btnBack = rootView.findViewById(R.id.btn_set_back);
        View rowTheme = rootView.findViewById(R.id.row_set_theme);
        View rowAccent = rootView.findViewById(R.id.row_set_accent);
        View rowView = rootView.findViewById(R.id.row_set_view);
        View rowVault = rootView.findViewById(R.id.row_set_vault);
        View rowTrash = rootView.findViewById(R.id.row_set_trash);
        View rowCache = rootView.findViewById(R.id.row_set_cache);
        View rowAbout = rootView.findViewById(R.id.row_set_about);

        ThemeHelper.applyPressScale(btnBack);

        btnBack.setOnClickListener(v -> { if (this.onBack != null) this.onBack.run(); });
        rowTheme.setOnClickListener(v -> {
            if (this.onOpenAppearance != null) this.onOpenAppearance.run();
            else activity.startActivity(new Intent(activity, AppearanceActivity.class));
        });
        rowAccent.setOnClickListener(v -> {
            if (this.onOpenAppearance != null) this.onOpenAppearance.run();
            else activity.startActivity(new Intent(activity, AppearanceActivity.class));
        });
        rowView.setOnClickListener(v -> showDefaultViewPicker());

        swHidden.setOnCheckedChangeListener((sw, checked) -> AppPrefs.setShowHiddenFiles(activity, checked));

        rowVault.setOnClickListener(v -> activity.startActivity(new Intent(activity, VaultActivity.class)));
        rowTrash.setOnClickListener(v -> {
            if (this.onOpenTrash != null) this.onOpenTrash.run();
            else activity.startActivity(new Intent(activity, TrashActivity.class));
        });

        rowCache.setOnClickListener(v -> {
            long freed = ThumbnailLoader.getDiskCacheSizeBytes();
            ThumbnailLoader.clearCache();
            String msg = freed > 0L
                    ? ("Cleared " + FormatUtils.formatSize(freed) + " thumbnail cache")
                    : "Thumbnail cache cleared";
            Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show();
        });
        rowAbout.setOnClickListener(v ->
                KoshDialog.info(activity, R.drawable.ic_kosh_info, "Filey",
                        "Version 4.18.4",
                        "Close"));
    }

    public View getView() {
        return rootView;
    }

    public void onShow() {
        refreshValues();
    }

    public void onHide() {}

    public void destroy() {
        io.shutdownNow();
    }

    private void refreshValues() {
        int theme = AppPrefs.getThemeMode(activity);
        tvThemeVal.setText(theme == AppPrefs.THEME_DARK ? "Dark" : theme == AppPrefs.THEME_LIGHT ? "Light" : "System");

        int accent = AccentPalette.getAccentColor(activity);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(accent);
        accentDot.setBackground(gd);

        ThemeHelper.tintBadge(rootView.findViewById(R.id.badge_set_theme), rootView.findViewById(R.id.iv_set_theme), accent, activity);
        ThemeHelper.tintBadge(rootView.findViewById(R.id.badge_set_accent), rootView.findViewById(R.id.iv_set_accent), accent, activity);
        ThemeHelper.tintBadge(rootView.findViewById(R.id.badge_set_view), rootView.findViewById(R.id.iv_set_view), activity.getColor(R.color.cat_documents), activity);
        ThemeHelper.tintBadge(rootView.findViewById(R.id.badge_set_hidden), rootView.findViewById(R.id.iv_set_hidden), activity.getColor(R.color.cat_apps), activity);
        ThemeHelper.tintBadge(rootView.findViewById(R.id.badge_set_vault), rootView.findViewById(R.id.iv_set_vault), accent, activity);
        ThemeHelper.tintBadge(rootView.findViewById(R.id.badge_set_trash), rootView.findViewById(R.id.iv_set_trash), activity.getColor(R.color.cat_images), activity);
        ThemeHelper.tintBadge(rootView.findViewById(R.id.badge_set_cache), rootView.findViewById(R.id.iv_set_cache), activity.getColor(R.color.cat_videos), activity);
        ThemeHelper.tintBadge(rootView.findViewById(R.id.badge_set_about), rootView.findViewById(R.id.iv_set_about), accent, activity);

        int vm = AppPrefs.getDefaultViewMode(activity);
        tvViewVal.setText(vm == AppPrefs.VIEW_GRID ? "Grid" : vm == AppPrefs.VIEW_COMPACT ? "Columns" : "List");

        swHidden.setChecked(AppPrefs.showHiddenFiles(activity));

        io.execute(() -> {
            int vaultCount = VaultStore.get(activity).listAll().size();
            main.post(() -> {
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    tvVaultVal.setText(vaultCount + (vaultCount == 1 ? " item" : " items"));
                }
            });
        });
    }

    private void showDefaultViewPicker() {
        String[] labels = {"List", "Grid"};
        int[] modes = {AppPrefs.VIEW_LIST, AppPrefs.VIEW_GRID};
        KoshDialog.choices(activity, R.drawable.ic_kosh_grid, "Default view", labels, null, which -> {
            AppPrefs.setDefaultViewMode(activity, modes[which]);
            refreshValues();
        });
    }

}
