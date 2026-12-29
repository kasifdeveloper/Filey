package com.filey.manager.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Build;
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
import com.filey.manager.util.FileyThemeEngine;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.ThemeHelper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * In-window Single-Activity Settings pane (Screen 19 — Expressive Dual-Tone).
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
    private final KoshSwitch swHidden, swFolderSizes, swFileExt;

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
        AccentPalette.applyToTree(rootView);

        tvThemeVal = rootView.findViewById(R.id.tv_set_theme_val);
        tvViewVal = rootView.findViewById(R.id.tv_set_view_val);
        tvVaultVal = rootView.findViewById(R.id.tv_set_vault_val);
        accentDot = rootView.findViewById(R.id.v_set_accent_dot);
        swHidden = rootView.findViewById(R.id.sw_set_hidden);
        swFolderSizes = rootView.findViewById(R.id.sw_set_folder_sizes);
        swFileExt = rootView.findViewById(R.id.sw_set_file_ext);

        View btnBack = rootView.findViewById(R.id.btn_set_back);
        View rowTheme = rootView.findViewById(R.id.row_set_theme);
        View rowView = rootView.findViewById(R.id.row_set_view);
        View rowVault = rootView.findViewById(R.id.row_set_vault);
        View rowTrash = rootView.findViewById(R.id.row_set_trash);
        View rowCache = rootView.findViewById(R.id.row_set_cache);
        View rowAbout = rootView.findViewById(R.id.row_set_about);

        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(rowTheme);

        btnBack.setOnClickListener(v -> { if (this.onBack != null) this.onBack.run(); });
        rowTheme.setOnClickListener(v -> {
            if (this.onOpenAppearance != null) this.onOpenAppearance.run();
            else activity.startActivity(new Intent(activity, AppearanceActivity.class));
        });
        rowView.setOnClickListener(v -> showDefaultViewPicker());

        swHidden.setOnCheckedChangeListener((sw, checked) -> AppPrefs.setShowHiddenFiles(activity, checked));
        if (swFolderSizes != null) {
            swFolderSizes.setOnCheckedChangeListener((sw, checked) -> AppPrefs.setShowFolderSizes(activity, checked));
        }
        if (swFileExt != null) {
            swFileExt.setOnCheckedChangeListener((sw, checked) -> AppPrefs.setShowFileExtensions(activity, checked));
        }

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
        rowAbout.setOnClickListener(v -> showAboutDialog(activity));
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
        String themeName = theme == AppPrefs.THEME_DARK ? "Dark" : theme == AppPrefs.THEME_LIGHT ? "Light" : "System";
        String accentName = AccentPalette.getActiveAccentName(activity);
        int scaleIdx = AppPrefs.getTextScaleIndex(activity);
        String scaleName = scaleIdx == 0 ? "Small text" : scaleIdx == 2 ? "Large text" : "Default text size";
        tvThemeVal.setText(themeName + " · " + accentName + " · " + scaleName);

        int accent = AccentPalette.getAccentColor(activity);
        int heroBg = AccentPalette.getHeroContainer(activity);
        View rowTheme = rootView.findViewById(R.id.row_set_theme);
        if (rowTheme != null) rowTheme.setBackground(FileyThemeEngine.rounded(activity, heroBg, 28f));

        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(accent);
        accentDot.setBackground(gd);

        FileyThemeEngine.styleDualToneBadge(rootView.findViewById(R.id.badge_set_theme),
                rootView.findViewById(R.id.iv_set_theme), accent, AccentPalette.getOnAccentColor(activity), 16f, activity);
        FileyThemeEngine.styleDualToneBadge(rootView.findViewById(R.id.badge_set_view),
                rootView.findViewById(R.id.iv_set_view),
                FileyThemeEngine.getCategoryBg(activity, FileyThemeEngine.CAT_AUDIO),
                FileyThemeEngine.getCategoryFg(activity, FileyThemeEngine.CAT_AUDIO), 12f, activity);
        FileyThemeEngine.styleDualToneBadge(rootView.findViewById(R.id.badge_set_hidden),
                rootView.findViewById(R.id.iv_set_hidden),
                FileyThemeEngine.getCategoryBg(activity, FileyThemeEngine.CAT_DOWNLOADS),
                FileyThemeEngine.getCategoryFg(activity, FileyThemeEngine.CAT_DOWNLOADS), 12f, activity);
        FileyThemeEngine.styleDualToneBadge(rootView.findViewById(R.id.badge_set_folder_sizes),
                rootView.findViewById(R.id.iv_set_folder_sizes),
                FileyThemeEngine.getCategoryBg(activity, FileyThemeEngine.CAT_DOCUMENTS),
                FileyThemeEngine.getCategoryFg(activity, FileyThemeEngine.CAT_DOCUMENTS), 12f, activity);
        FileyThemeEngine.styleDualToneBadge(rootView.findViewById(R.id.badge_set_file_ext),
                rootView.findViewById(R.id.iv_set_file_ext),
                FileyThemeEngine.getCategoryBg(activity, FileyThemeEngine.CAT_DOCUMENTS),
                FileyThemeEngine.getCategoryFg(activity, FileyThemeEngine.CAT_DOCUMENTS), 12f, activity);
        FileyThemeEngine.styleDualToneBadge(rootView.findViewById(R.id.badge_set_vault),
                rootView.findViewById(R.id.iv_set_vault),
                FileyThemeEngine.getCategoryBg(activity, FileyThemeEngine.CAT_DOWNLOADS),
                FileyThemeEngine.getCategoryFg(activity, FileyThemeEngine.CAT_DOWNLOADS), 12f, activity);
        FileyThemeEngine.styleDualToneBadge(rootView.findViewById(R.id.badge_set_trash),
                rootView.findViewById(R.id.iv_set_trash),
                FileyThemeEngine.getCategoryBg(activity, FileyThemeEngine.CAT_TRASH),
                FileyThemeEngine.getCategoryFg(activity, FileyThemeEngine.CAT_TRASH), 12f, activity);
        FileyThemeEngine.styleDualToneBadge(rootView.findViewById(R.id.badge_set_cache),
                rootView.findViewById(R.id.iv_set_cache),
                FileyThemeEngine.getCategoryBg(activity, FileyThemeEngine.CAT_VIDEOS),
                FileyThemeEngine.getCategoryFg(activity, FileyThemeEngine.CAT_VIDEOS), 12f, activity);
        FileyThemeEngine.styleDualToneBadge(rootView.findViewById(R.id.badge_set_about),
                rootView.findViewById(R.id.iv_set_about),
                heroBg, activity.getColor(R.color.fy_hero_text), 12f, activity);

        TextView tvAboutVal = rootView.findViewById(R.id.tv_set_about_val);
        if (tvAboutVal != null) {
            tvAboutVal.setText("v" + getAppVersionName(activity));
        }

        int vm = AppPrefs.getDefaultViewMode(activity);
        tvViewVal.setText(vm == AppPrefs.VIEW_GRID ? "Grid" : vm == AppPrefs.VIEW_COMPACT ? "Columns" : "List");

        swHidden.setChecked(AppPrefs.showHiddenFiles(activity));
        if (swFolderSizes != null) swFolderSizes.setChecked(AppPrefs.showFolderSizes(activity));
        if (swFileExt != null) swFileExt.setChecked(AppPrefs.showFileExtensions(activity));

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
        KoshDialog.choices(activity, R.drawable.ic_lu_layout_grid, "Default view", labels, null, which -> {
            AppPrefs.setDefaultViewMode(activity, modes[which]);
            refreshValues();
        });
    }

    public static String getAppVersionName(Context ctx) {
        if (ctx == null) return "1";
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (pi != null && pi.versionName != null && !pi.versionName.trim().isEmpty()) {
                return pi.versionName.trim();
            }
        } catch (Throwable ignored) {}
        return "1";
    }

    @SuppressWarnings("deprecation")
    public static long getAppVersionCode(Context ctx) {
        if (ctx == null) return 1L;
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (pi != null) {
                return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                        ? pi.getLongVersionCode()
                        : pi.versionCode;
            }
        } catch (Throwable ignored) {}
        return 1L;
    }

    public static void showAboutDialog(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        String verName = getAppVersionName(activity);
        long verCode = getAppVersionCode(activity);
        String body = "Version " + verName + "\n\n"
                + "Filey is a fast, clean, and privacy-first file manager designed with Material 3.\n\n"
                + "\u2022 Smart Storage & Cleanup \u2014 Spot large files, duplicates, junk, and unused apps effortlessly.\n"
                + "\u2022 Built-in Media & Readers \u2014 Cinema Video & Audio player with gesture controls, Book-style PDF reader, Archive viewer, and Image viewer.\n"
                + "\u2022 Encrypted Safe Folder \u2014 Keep your private photos, videos, and documents securely locked on your device.\n"
                + "\u2022 100% Offline & Private \u2014 No ads, no tracking, and all your files stay strictly on your phone.";
        KoshDialog.info(activity, R.drawable.ic_dt_info, "About Filey", body, "Close");
    }
}
