package com.filey.manager.ui;

import android.app.Dialog;
import android.app.usage.StorageStatsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.engine.FileOps;
import com.filey.manager.engine.StorageEngine;
import com.filey.manager.engine.ThumbnailLoader;
import com.filey.manager.model.FileItem;
import com.filey.manager.ui.view.KoshBottomSheet;
import com.filey.manager.ui.view.KoshDialog;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FileRouter;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class AppsManagerActivity extends BaseFileyActivity {
    private static final String TAB_INSTALLED = "Installed apps";
    private static final String TAB_SYSTEM = "System apps";
    private static final String TAB_APKS = "App install files (APKs)";
    private static final String[] TABS = {TAB_INSTALLED, TAB_SYSTEM, TAB_APKS};

    private static final int FILTER_NONE = 0;
    private static final int FILTER_LARGE = 1;
    private static final int FILTER_UNUSED = 2;
    private static final int FILTER_GAMES = 3;

    private static final long LARGE_APP_THRESHOLD = 100_000_000L; // 100 MB (SI)
    private static final long LARGE_APP_FALLBACK_THRESHOLD = 30_000_000L; // 30 MB APK fallback before Usage Access
    private static final long UNUSED_AGE_MS = 30L * 24L * 60L * 60L * 1000L; // 30 days

    private static class AppEntry {
        final String label;
        final String packageName;
        final String version;
        final String apkPath;
        final long apkSize;
        final long updatedAtMs;
        final boolean isSystem;
        final boolean isApkFile;
        final boolean isGame;
        final Drawable icon;
        final FileItem apkFileItem;

        AppEntry(String label, String packageName, String version, String apkPath,
                 long apkSize, long updatedAtMs, boolean isSystem, boolean isApkFile,
                 boolean isGame, Drawable icon, FileItem apkFileItem) {
            this.label = label;
            this.packageName = packageName;
            this.version = version;
            this.apkPath = apkPath;
            this.apkSize = apkSize;
            this.updatedAtMs = updatedAtMs;
            this.isSystem = isSystem;
            this.isApkFile = isApkFile;
            this.isGame = isGame;
            this.icon = icon;
            this.apkFileItem = apkFileItem;
        }

        String selectionKey() {
            return isApkFile ? apkPath : ("pkg:" + packageName);
        }

        boolean isLarge(boolean hasUsage) {
            long thresh = hasUsage ? LARGE_APP_THRESHOLD : LARGE_APP_FALLBACK_THRESHOLD;
            return !isApkFile && apkSize >= thresh;
        }

        boolean isUnused(long now) {
            return !isApkFile && updatedAtMs > 0L && (now - updatedAtMs) >= UNUSED_AGE_MS;
        }
    }

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private AppsAdapter adapter;
    private View toolbarNormal, toolbarSelection, hsvChips, cardUsageBanner;
    private TextView btnUsageAllow;
    private boolean lastUsageGranted = false;
    private TextView tvAppsCount, tvEmpty, tvSelCount;
    private LinearLayout tabsContainer, chipsContainer;
    private ListView lvApps;
    private CategoryFastScroller fastScroller;

    private final List<AppEntry> allEntries = new ArrayList<>();
    private final Set<String> selectedKeys = new HashSet<>();
    private String selectedTab = TAB_INSTALLED;
    private int activeFilter = FILTER_NONE;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_apps_manager);

        toolbarNormal = findViewById(R.id.apps_toolbar_normal);
        toolbarSelection = findViewById(R.id.apps_toolbar_selection);
        tvSelCount = findViewById(R.id.tv_apps_sel_count);
        hsvChips = findViewById(R.id.hsv_apps_chips);
        chipsContainer = findViewById(R.id.apps_chips_container);
        cardUsageBanner = findViewById(R.id.card_apps_usage_banner);
        btnUsageAllow = findViewById(R.id.btn_apps_usage_allow);
        lastUsageGranted = StorageEngine.hasUsageStatsPermission(this);
        if (btnUsageAllow != null) {
            int ac = AccentPalette.getAccentColor(this);
            ThemeHelper.tintAccentPill(btnUsageAllow, ac, this);
            btnUsageAllow.setTextColor(ac);
            ThemeHelper.applyPressScale(btnUsageAllow);
            btnUsageAllow.setOnClickListener(v -> promptUsageAccessUnlock());
        }
        updateUsageBanner();

        View btnBack = findViewById(R.id.btn_apps_back);
        ThemeHelper.applyPressScale(btnBack);
        btnBack.setOnClickListener(v -> finish());

        View btnSelClose = findViewById(R.id.btn_apps_sel_close);
        View btnSelShare = findViewById(R.id.btn_apps_sel_share);
        View btnSelUninstall = findViewById(R.id.btn_apps_sel_uninstall);
        ThemeHelper.applyPressScale(btnSelClose);
        ThemeHelper.applyPressScale(btnSelShare);
        ThemeHelper.applyPressScale(btnSelUninstall);

        btnSelClose.setOnClickListener(v -> clearSelection());
        btnSelShare.setOnClickListener(v -> shareSelectedApps());
        btnSelUninstall.setOnClickListener(v -> uninstallSelectedApps());

        tvAppsCount = findViewById(R.id.tv_apps_count);
        tvEmpty = findViewById(R.id.tv_apps_empty);
        tabsContainer = findViewById(R.id.apps_tabs_container);
        lvApps = findViewById(R.id.lv_installed_apps);
        fastScroller = findViewById(R.id.apps_fast_scroller);

        adapter = new AppsAdapter();
        lvApps.setAdapter(adapter);
        if (fastScroller != null) {
            fastScroller.attach(lvApps, pos -> {
                AppEntry e = adapter.getItemSafe(pos);
                if (e == null || e.label == null || e.label.isEmpty()) return "";
                char c = Character.toUpperCase(e.label.charAt(0));
                return Character.isLetter(c) ? String.valueOf(c) : "#";
            });
        }

        lvApps.setOnItemClickListener((p, v, pos, id) -> {
            AppEntry entry = adapter.getItemSafe(pos);
            if (entry == null) return;
            if (!selectedKeys.isEmpty()) {
                toggleSelection(entry);
            } else {
                showAppOptions(entry);
            }
        });
        lvApps.setOnItemLongClickListener((p, v, pos, id) -> {
            AppEntry entry = adapter.getItemSafe(pos);
            if (entry != null) toggleSelection(entry);
            return true;
        });

        renderTabs();
        renderFilterChips();
        loadApps();
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean nowGranted = StorageEngine.hasUsageStatsPermission(this);
        updateUsageBanner();
        if (nowGranted != lastUsageGranted) {
            lastUsageGranted = nowGranted;
            StorageEngine.invalidateStatsCache(this);
            loadApps();
        }
        if (fastScroller != null) fastScroller.refreshThemeColors();
    }

    private void updateUsageBanner() {
        if (cardUsageBanner == null) return;
        boolean show = !StorageEngine.hasUsageStatsPermission(this) && !TAB_APKS.equals(selectedTab);
        cardUsageBanner.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void promptUsageAccessUnlock() {
        if (Build.VERSION.SDK_INT >= 33) {
            KoshDialog.confirm(
                    this,
                    R.drawable.ic_kosh_info,
                    false,
                    "Enable exact app sizes",
                    "On Android 13+, sideloaded apps need Restricted Settings unlocked once:\n\n"
                            + "1. Tap 'App Info' \u2192 tap \u22EE (top-right) \u2192 Allow restricted settings\n"
                            + "2. Tap 'Usage Access' \u2192 turn Filey ON",
                    "App Info",
                    () -> openSystemAppInfo(getPackageName()),
                    "Usage Access",
                    this::openUsageAccessSettings
            );
        } else {
            openUsageAccessSettings();
        }
    }

    private void openUsageAccessSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
            i.setData(Uri.fromParts("package", getPackageName(), null));
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            } catch (Throwable t2) {
                Toast.makeText(this, "Open Settings > Usage access", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void toggleSelection(AppEntry entry) {
        String k = entry.selectionKey();
        if (!selectedKeys.add(k)) selectedKeys.remove(k);
        updateSelectionUi();
        adapter.notifyDataSetChanged();
    }

    private void clearSelection() {
        selectedKeys.clear();
        updateSelectionUi();
        adapter.notifyDataSetChanged();
    }

    private void updateSelectionUi() {
        boolean sel = !selectedKeys.isEmpty();
        toolbarNormal.setVisibility(sel ? View.GONE : View.VISIBLE);
        toolbarSelection.setVisibility(sel ? View.VISIBLE : View.GONE);
        if (sel) {
            tvSelCount.setText(selectedKeys.size() + " selected");
        }
    }

    private void shareSelectedApps() {
        List<String> paths = new ArrayList<>();
        for (AppEntry e : adapter.items) {
            if (selectedKeys.contains(e.selectionKey()) && e.apkPath != null) {
                paths.add(e.apkPath);
            }
        }
        clearSelection();
        if (!paths.isEmpty()) {
            FileOps.shareFiles(this, paths);
        }
    }

    private void uninstallSelectedApps() {
        List<AppEntry> targets = new ArrayList<>();
        for (AppEntry e : adapter.items) {
            if (selectedKeys.contains(e.selectionKey()) && !e.isApkFile && !e.isSystem) {
                targets.add(e);
            }
        }
        clearSelection();
        for (AppEntry app : targets) {
            Intent i = new Intent(Intent.ACTION_DELETE);
            i.setData(Uri.parse("package:" + app.packageName));
            startActivity(i);
        }
    }

    private void renderTabs() {
        if (tabsContainer == null) return;
        tabsContainer.removeAllViews();
        int accent = AccentPalette.getAccentColor(this);
        int secondary = getColor(R.color.text_secondary);
        int padH = ThemeHelper.dp(this, 14);
        int indH = ThemeHelper.dp(this, 3);
        int indMarginH = ThemeHelper.dp(this, 10);

        for (final String tabName : TABS) {
            final boolean active = tabName.equals(selectedTab);

            LinearLayout tabCol = new LinearLayout(this);
            tabCol.setOrientation(LinearLayout.VERTICAL);
            tabCol.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
            tabCol.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.MATCH_PARENT));

            TextView tv = new TextView(this);
            tv.setText(tabName);
            tv.setTextSize(13.5f);
            tv.setMaxLines(1);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(padH, 0, padH, 0);
            tv.setTextColor(active ? accent : secondary);
            tv.setTypeface(active ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.SANS_SERIF);
            tabCol.addView(tv, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, 1f));

            View indicator = new View(this);
            LinearLayout.LayoutParams indLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, indH);
            indLp.leftMargin = indMarginH;
            indLp.rightMargin = indMarginH;
            if (active) {
                GradientDrawable gd = new GradientDrawable();
                gd.setShape(GradientDrawable.RECTANGLE);
                gd.setCornerRadii(new float[]{indH, indH, indH, indH, 0f, 0f, 0f, 0f});
                gd.setColor(accent);
                indicator.setBackground(gd);
            } else {
                indicator.setBackgroundColor(Color.TRANSPARENT);
            }
            tabCol.addView(indicator, indLp);

            ThemeHelper.applyPressScale(tabCol);
            tabCol.setOnClickListener(v -> {
                if (tabName.equals(selectedTab)) return;
                selectedTab = tabName;
                activeFilter = FILTER_NONE;
                clearSelection();
                renderTabs();
                renderFilterChips();
                updateUsageBanner();
                applyTabFilter(true);
            });
            tabsContainer.addView(tabCol);
        }
    }

    private void renderFilterChips() {
        if (chipsContainer == null || hsvChips == null) return;
        boolean showChips = !TAB_APKS.equals(selectedTab);
        hsvChips.setVisibility(showChips ? View.VISIBLE : View.GONE);
        if (!showChips) return;

        chipsContainer.removeAllViews();
        addFilterChip(FILTER_LARGE, "MB+", 0xFFD99B26, "Large apps");
        addFilterChip(FILTER_UNUSED, "Z", 0xFF4F86C6, "Unused apps");
        addFilterChip(FILTER_GAMES, "G", 0xFF8E63CE, "Games");
    }

    private void addFilterChip(final int filterId, String badgeText, int badgeColor, String label) {
        boolean active = (activeFilter == filterId);
        int accent = AccentPalette.getAccentColor(this);

        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(ThemeHelper.dp(this, 10), ThemeHelper.dp(this, 6),
                ThemeHelper.dp(this, 13), ThemeHelper.dp(this, 6));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(ThemeHelper.dp(this, 18));
        if (active) {
            bg.setColor(ThemeHelper.withAlpha(accent, 42));
            bg.setStroke(ThemeHelper.dp(this, 1), accent);
        } else {
            bg.setColor(getColor(R.color.bg_card));
            bg.setStroke(ThemeHelper.dp(this, 1), getColor(R.color.surface_rim));
        }
        chip.setBackground(bg);

        TextView badge = new TextView(this);
        badge.setText(badgeText);
        badge.setTextSize(8.5f);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setTextColor(badgeColor);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(ThemeHelper.withAlpha(badgeColor, 38));
        badge.setBackground(badgeBg);
        int bSz = ThemeHelper.dp(this, 22);
        chip.addView(badge, new LinearLayout.LayoutParams(bSz, bSz));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(12.5f);
        tv.setTypeface(active ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.SANS_SERIF);
        tv.setTextColor(active ? accent : getColor(R.color.text_primary));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = ThemeHelper.dp(this, 7);
        chip.addView(tv, tlp);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = ThemeHelper.dp(this, 8);
        chip.setLayoutParams(clp);

        ThemeHelper.applyPressScale(chip);
        chip.setOnClickListener(v -> {
            activeFilter = (activeFilter == filterId) ? FILTER_NONE : filterId;
            renderFilterChips();
            applyTabFilter(true);
        });
        chipsContainer.addView(chip);
    }

    private void loadApps() {
        io.execute(() -> {
            List<AppEntry> loaded = new ArrayList<>();
            PackageManager pm = getPackageManager();
            boolean hasUsage = StorageEngine.hasUsageStatsPermission(this);
            StorageStatsManager ssm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? (StorageStatsManager) getSystemService(STORAGE_STATS_SERVICE) : null;
            Map<String, Long> lastUsedMap = new HashMap<>();
            if (hasUsage) {
                try {
                    UsageStatsManager usm = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
                    if (usm != null) {
                        long end = System.currentTimeMillis();
                        long start = end - (60L * 24L * 60L * 60L * 1000L);
                        List<UsageStats> usList = usm.queryUsageStats(UsageStatsManager.INTERVAL_MONTHLY, start, end);
                        if (usList != null) {
                            for (UsageStats u : usList) {
                                if (u == null || u.getPackageName() == null) continue;
                                Long prev = lastUsedMap.get(u.getPackageName());
                                long lu = u.getLastTimeUsed();
                                if (prev == null || lu > prev) lastUsedMap.put(u.getPackageName(), lu);
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }
            try {
                List<PackageInfo> pkgs = pm.getInstalledPackages(0);
                for (PackageInfo pi : pkgs) {
                    if (pi == null || pi.applicationInfo == null) continue;
                    ApplicationInfo ai = pi.applicationInfo;
                    String apk = ai.publicSourceDir != null ? ai.publicSourceDir : ai.sourceDir;
                    if (apk == null) continue;
                    boolean sys = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    boolean game = (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
                    if (!game && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        game = (ai.category == ApplicationInfo.CATEGORY_GAME);
                    }
                    long size = StorageEngine.computeAppTotalBytes(this, ai, ssm, hasUsage);
                    CharSequence lblCs = ai.loadLabel(pm);
                    String label = lblCs != null ? lblCs.toString() : pi.packageName;
                    Drawable icon = null;
                    try { icon = ai.loadIcon(pm); } catch (Throwable ignored) {}
                    String ver = pi.versionName != null ? pi.versionName : "1.0";
                    long lastActivity = pi.lastUpdateTime > 0 ? pi.lastUpdateTime : pi.firstInstallTime;
                    if (hasUsage) {
                        Long lu = lastUsedMap.get(pi.packageName);
                        if (lu != null && lu > 0L) {
                            lastActivity = lu;
                        } else if (pi.firstInstallTime > 0L) {
                            // Never opened in the last 60 days: use install time instead of auto-update time
                            lastActivity = pi.firstInstallTime;
                        }
                    }
                    loaded.add(new AppEntry(label, pi.packageName, ver, apk, size, lastActivity, sys, false, game, icon, null));
                }
            } catch (Throwable ignored) {}

            try {
                List<FileItem> apks = StorageEngine.listCategory(this, StorageEngine.CAT_APPS, StorageEngine.SORT_DATE_DESC);
                for (FileItem fi : apks) {
                    if (fi == null || fi.path == null) continue;
                    loaded.add(new AppEntry(fi.name, fi.path, "APK", fi.path, fi.size, fi.lastModified, false, true, false, null, fi));
                }
            } catch (Throwable ignored) {}

            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                allEntries.clear();
                allEntries.addAll(loaded);
                applyTabFilter(false);
            });
        });
    }

    private void applyTabFilter(boolean scrollToTop) {
        List<AppEntry> filtered = new ArrayList<>();
        long totalBytes = 0L;
        long now = System.currentTimeMillis();

        for (AppEntry e : allEntries) {
            boolean tabMatch;
            if (TAB_INSTALLED.equals(selectedTab)) {
                tabMatch = !e.isSystem && !e.isApkFile;
            } else if (TAB_SYSTEM.equals(selectedTab)) {
                tabMatch = e.isSystem && !e.isApkFile;
            } else {
                tabMatch = e.isApkFile;
            }
            if (!tabMatch) continue;

            if (!TAB_APKS.equals(selectedTab)) {
                if (activeFilter == FILTER_LARGE) {
                    long thresh = lastUsageGranted ? LARGE_APP_THRESHOLD : LARGE_APP_FALLBACK_THRESHOLD;
                    if (e.apkSize < thresh) continue;
                }
                if (activeFilter == FILTER_UNUSED && !e.isUnused(now)) continue;
                if (activeFilter == FILTER_GAMES && !e.isGame) continue;
            }
            filtered.add(e);
            totalBytes += e.apkSize;
        }

        if (TAB_APKS.equals(selectedTab)) {
            Collections.sort(filtered, (a, b) -> Long.compare(b.updatedAtMs, a.updatedAtMs));
        } else if (activeFilter == FILTER_LARGE) {
            Collections.sort(filtered, (a, b) -> Long.compare(b.apkSize, a.apkSize));
        } else if (activeFilter == FILTER_UNUSED) {
            Collections.sort(filtered, (a, b) -> Long.compare(a.updatedAtMs, b.updatedAtMs));
        } else {
            Collections.sort(filtered, (a, b) -> a.label.compareToIgnoreCase(b.label));
        }

        adapter.setItems(filtered);
        if (tvAppsCount != null) {
            String unit = TAB_APKS.equals(selectedTab) ? " APKs" : " apps";
            tvAppsCount.setText(filtered.size() + unit + " \u00B7 " + FormatUtils.formatSize(totalBytes));
        }
        if (tvEmpty != null) {
            tvEmpty.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
        }
        if (scrollToTop && !filtered.isEmpty()) {
            lvApps.setSelection(0);
        }
    }

    private void showAppOptions(AppEntry app) {
        if (app.isApkFile && app.apkFileItem != null) {
            FileActionMenuHelper.showForListItem(this, app.apkFileItem, null);
            return;
        }
        int accent = AccentPalette.getAccentColor(this);
        int neutral = getColor(R.color.text_secondary);
        int dangerColor = getColor(R.color.kosh_brick);

        List<FileActionMenuHelper.SheetAction> primary = new ArrayList<>();
        primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_check, "Select", accent, false,
                () -> toggleSelection(app)));
        primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_share, "Share", neutral, false,
                () -> FileOps.shareFiles(this, Collections.singletonList(app.apkPath))));
        primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_archive, "Compress", neutral, false,
                () -> compressApk(app)));
        primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_info, "App info", neutral, false,
                () -> openSystemAppInfo(app.packageName)));

        List<FileActionMenuHelper.SheetAction> danger = null;
        if (!app.isSystem) {
            danger = new ArrayList<>();
            danger.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_trash, "Uninstall", dangerColor, true, () -> {
                Intent i = new Intent(Intent.ACTION_DELETE);
                i.setData(Uri.parse("package:" + app.packageName));
                startActivity(i);
            }));
        }

        FileActionMenuHelper.showCustomTwoColumnMenu(
                this, app.icon, R.drawable.ic_kosh_apps, accent,
                app.label, "v" + app.version + " \u00B7 " + FormatUtils.formatSize(app.apkSize),
                primary, danger);
    }

    private void openSystemAppInfo(String pkg) {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.fromParts("package", pkg, null));
            startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(this, "Cannot open App info", Toast.LENGTH_SHORT).show();
        }
    }

    private View makeCompactAction(int iconRes, String label, int tint, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(ThemeHelper.dp(this, 6), ThemeHelper.dp(this, 10),
                ThemeHelper.dp(this, 6), ThemeHelper.dp(this, 10));

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(tint);
        row.addView(iv, new LinearLayout.LayoutParams(ThemeHelper.dp(this, 18), ThemeHelper.dp(this, 18)));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(tint == getColor(R.color.kosh_brick) ? tint : getColor(R.color.text_primary));
        tv.setTextSize(14f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = ThemeHelper.dp(this, 14);
        row.addView(tv, tlp);

        ThemeHelper.applyPressScale(row);
        row.setOnClickListener(v -> onClick.run());
        return row;
    }

    private void compressApk(AppEntry app) {
        Toast.makeText(this, "Compressing " + app.label + "…", Toast.LENGTH_SHORT).show();
        io.execute(() -> {
            try {
                File outDir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS), "Filey_APKs");
                if (!outDir.exists()) outDir.mkdirs();
                String safeName = app.label.replaceAll("[^a-zA-Z0-9._-]", "_");
                File outZip = new File(outDir, safeName + "_v" + app.version + ".zip");
                byte[] buf = new byte[64 * 1024];
                try (FileInputStream in = new FileInputStream(app.apkPath);
                     ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outZip))) {
                    zos.putNextEntry(new ZipEntry(safeName + ".apk"));
                    int n;
                    while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                    zos.closeEntry();
                }
                StorageEngine.invalidateStatsCache(this);
                main.post(() -> Toast.makeText(this, "Saved Downloads/Filey_APKs/" + outZip.getName(),
                        Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                main.post(() -> Toast.makeText(this, "Compress failed", Toast.LENGTH_SHORT).show());
            }
        });
    }

    private static final class AppHolder {
        final View badge;
        final ImageView thumb;
        final ImageView icon;
        final ImageView ivCheck;
        final ImageView ivStar;
        final View btnMore;
        final TextView tvName;
        final TextView tvMeta;
        final GradientDrawable checkBg;
        final GradientDrawable apkBadgeBg;
        AppEntry boundApp;
        int lastIconMode = 0;    // 0=unset, 1=apk, 2=app
        int lastCheckState = -1; // 0=gone, 1=unsel, 2=sel
        int lastAccent = 0;

        AppHolder(View cv, ViewOutlineProvider thumbOutline, int dp12, int dp1, int brassColor, boolean isNight) {
            this.badge = cv.findViewById(R.id.badge_file_icon);
            this.thumb = cv.findViewById(R.id.iv_file_thumb);
            this.icon = cv.findViewById(R.id.iv_file_icon);
            this.ivCheck = cv.findViewById(R.id.iv_file_check);
            this.ivStar = cv.findViewById(R.id.iv_file_star);
            this.btnMore = cv.findViewById(R.id.btn_file_more);
            this.tvName = cv.findViewById(R.id.tv_file_name);
            this.tvMeta = cv.findViewById(R.id.tv_file_meta);

            if (this.thumb != null) {
                this.thumb.setClipToOutline(true);
                this.thumb.setOutlineProvider(thumbOutline);
            }
            if (this.ivStar != null) {
                this.ivStar.setImageResource(R.drawable.ic_kosh_storage);
                this.ivStar.setColorFilter(0xFFD99B26);
            }

            this.checkBg = new GradientDrawable();
            this.checkBg.setShape(GradientDrawable.OVAL);
            if (this.ivCheck != null) {
                this.ivCheck.setBackground(this.checkBg);
            }

            this.apkBadgeBg = new GradientDrawable();
            this.apkBadgeBg.setShape(GradientDrawable.RECTANGLE);
            this.apkBadgeBg.setCornerRadius(dp12);
            this.apkBadgeBg.setColor(ThemeHelper.withAlpha(brassColor, isNight ? 38 : 28));
            this.apkBadgeBg.setStroke(dp1, ThemeHelper.withAlpha(brassColor, isNight ? 68 : 48));
        }
    }

    private class AppsAdapter extends BaseAdapter {
        private final List<AppEntry> items = new ArrayList<>();
        private final LayoutInflater inflater = LayoutInflater.from(AppsManagerActivity.this);
        private final int dp1 = ThemeHelper.dp(AppsManagerActivity.this, 1f);
        private final int dp1_5 = ThemeHelper.dp(AppsManagerActivity.this, 1.5f);
        private final int dp12 = ThemeHelper.dp(AppsManagerActivity.this, 12f);
        private final int brassColor = getColor(R.color.kosh_brass);
        private final int tertiaryColor = getColor(R.color.text_tertiary);
        private final boolean isNight = ThemeHelper.isNightActive(AppsManagerActivity.this);
        private int cachedAccent = AccentPalette.getAccentColor(AppsManagerActivity.this);
        private final ViewOutlineProvider thumbOutline = new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp12);
            }
        };

        void setItems(List<AppEntry> list) {
            ThumbnailLoader.setScrollFling(false);
            cachedAccent = AccentPalette.getAccentColor(AppsManagerActivity.this);
            items.clear();
            items.addAll(list);
            notifyDataSetChanged();
        }

        AppEntry getItemSafe(int pos) {
            if (pos < 0 || pos >= items.size()) return null;
            return items.get(pos);
        }

        @Override public int getCount() { return items.size(); }
        @Override public AppEntry getItem(int pos) { return items.get(pos); }
        @Override public long getItemId(int pos) { return pos; }

        @Override
        public View getView(int pos, View cv, ViewGroup parent) {
            AppHolder h;
            if (cv != null && cv.getTag() instanceof AppHolder) {
                h = (AppHolder) cv.getTag();
            } else {
                cv = inflater.inflate(R.layout.item_file_row, parent, false);
                h = new AppHolder(cv, thumbOutline, dp12, dp1, brassColor, isNight);
                cv.setTag(h);
                if (h.btnMore != null) {
                    final AppHolder holderRef = h;
                    h.btnMore.setOnClickListener(v -> {
                        if (holderRef.boundApp != null) showAppOptions(holderRef.boundApp);
                    });
                }
            }

            AppEntry app = items.get(pos);
            h.boundApp = app;

            boolean hasSel = !selectedKeys.isEmpty();
            boolean isSelected = hasSel && selectedKeys.contains(app.selectionKey());
            if (h.ivCheck != null) {
                int targetCheckState = !hasSel ? 0 : (isSelected ? 2 : 1);
                if (h.lastCheckState != targetCheckState || h.lastAccent != cachedAccent) {
                    h.lastCheckState = targetCheckState;
                    h.lastAccent = cachedAccent;
                    if (targetCheckState == 0) {
                        h.ivCheck.setVisibility(View.GONE);
                    } else {
                        h.ivCheck.setVisibility(View.VISIBLE);
                        if (targetCheckState == 2) {
                            h.checkBg.setColor(cachedAccent);
                            h.checkBg.setStroke(dp1_5, Color.WHITE);
                            h.ivCheck.setImageResource(R.drawable.ic_kosh_check);
                            h.ivCheck.setColorFilter(Color.WHITE);
                        } else {
                            h.checkBg.setColor(Color.TRANSPARENT);
                            h.checkBg.setStroke(dp1_5, tertiaryColor);
                            h.ivCheck.setImageDrawable(null);
                        }
                    }
                }
            }

            // Show subtle warm gold MB+ indicator via star slot for large apps when not selecting
            if (h.ivStar != null) {
                int starVis = (!hasSel && app.isLarge(lastUsageGranted)) ? View.VISIBLE : View.GONE;
                if (h.ivStar.getVisibility() != starVis) h.ivStar.setVisibility(starVis);
            }

            if (app.isApkFile) {
                if (h.lastIconMode != 1) {
                    h.lastIconMode = 1;
                    if (h.badge != null) h.badge.setBackground(h.apkBadgeBg);
                    if (h.icon != null) {
                        h.icon.setImageResource(R.drawable.ic_kosh_apps);
                        h.icon.setColorFilter(brassColor);
                    }
                }
                ThumbnailLoader.load(app.apkPath, "application/vnd.android.package-archive", h.thumb, h.icon);
            } else {
                ThumbnailLoader.load(null, null, h.thumb, h.icon);
                if (h.lastIconMode != 2) {
                    h.lastIconMode = 2;
                    if (h.badge != null) h.badge.setBackground(null);
                }
                if (h.icon != null && h.icon.getVisibility() != View.GONE) h.icon.setVisibility(View.GONE);
                if (h.thumb != null) {
                    if (h.thumb.getVisibility() != View.VISIBLE) h.thumb.setVisibility(View.VISIBLE);
                    h.thumb.setImageDrawable(app.icon);
                }
            }

            if (h.tvName != null) h.tvName.setText(app.label);
            if (h.tvMeta != null) {
                String relTime = app.updatedAtMs > 0L ? FormatUtils.formatRelativeOrShortDate(app.updatedAtMs) : "";
                String meta = FormatUtils.formatSize(app.apkSize)
                        + (relTime.isEmpty() ? "" : " \u00B7 " + relTime);
                h.tvMeta.setText(meta);
            }

            if (h.btnMore != null) {
                int moreVis = hasSel ? View.GONE : View.VISIBLE;
                if (h.btnMore.getVisibility() != moreVis) h.btnMore.setVisibility(moreVis);
            }
            return cv;
        }
    }

    @Override
    public void onBackPressed() {
        if (!selectedKeys.isEmpty()) {
            clearSelection();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }
}
