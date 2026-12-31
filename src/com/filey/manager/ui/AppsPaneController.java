package com.filey.manager.ui;

import android.app.Activity;
import android.app.Dialog;
import android.app.usage.StorageStatsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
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
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Single-Activity In-Window Apps Manager Controller (Google-Files architecture):
 * - Hosted inside MainActivity's in_window_host for <16ms instant return.
 * - Full AppHolder ViewHolder + one-time ViewOutlineProvider + CategoryFastScroller fling throttle.
 */
public class AppsPaneController {
    private static final String TAB_INSTALLED = "Installed apps";
    private static final String TAB_SYSTEM = "System apps";
    private static final String TAB_APKS = "App install files (APKs)";
    private static final String[] TABS = {TAB_INSTALLED, TAB_SYSTEM, TAB_APKS};

    private static final int FILTER_NONE = 0;
    private static final int FILTER_LARGE = 1;
    private static final int FILTER_UNUSED = 2;
    private static final int FILTER_GAMES = 3;

    private static final long LARGE_APP_THRESHOLD = 100_000_000L;
    private static final long LARGE_APP_FALLBACK_THRESHOLD = 30_000_000L;
    private static final long UNUSED_AGE_MS = 30L * 24L * 60L * 60L * 1000L;

    private static final class AppEntry {
        final String label;
        final String packageName;
        final String version;
        final String apkPath;
        final long apkSize;
        final long updatedAtMs;
        final boolean isSystem;
        final boolean isApkFile;
        final boolean isGame;
        final boolean isLaunchable;
        final Drawable icon;
        final FileItem apkFileItem;

        AppEntry(String label, String packageName, String version, String apkPath,
                 long apkSize, long updatedAtMs, boolean isSystem, boolean isApkFile,
                 boolean isGame, boolean isLaunchable, Drawable icon, FileItem apkFileItem) {
            this.label = label;
            this.packageName = packageName;
            this.version = version;
            this.apkPath = apkPath;
            this.apkSize = apkSize;
            this.updatedAtMs = updatedAtMs;
            this.isSystem = isSystem;
            this.isApkFile = isApkFile;
            this.isGame = isGame;
            this.isLaunchable = isLaunchable;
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
            return !isApkFile && !isSystem && isLaunchable && updatedAtMs > 0L && (now - updatedAtMs) >= UNUSED_AGE_MS;
        }
    }

    private final Activity activity;
    private final View rootView;
    private final Runnable onBack;
    private Runnable onDataMutated;

    private static final android.util.LruCache<String, Drawable> APP_ICON_CACHE =
            new android.util.LruCache<>(120);
    private static volatile List<AppEntry> SESSION_CACHE = null;
    private static volatile boolean SESSION_CACHE_USAGE = false;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService iconIo = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());

    private final AppsAdapter adapter;
    private final View toolbarNormal, toolbarSelection, hsvChips, cardUsageBanner;
    private final TextView btnUsageAllow;
    private final com.filey.manager.ui.view.M3LoadingIndicatorView progressLoading;
    private boolean lastUsageGranted = false;
    private boolean dataLoaded = false;
    private boolean hasLoadedOnce = false;
    private boolean isLoadingPhase1 = false;
    private android.content.BroadcastReceiver pkgReceiver;
    private final TextView tvAppsCount, tvEmpty, tvSelCount;
    private final LinearLayout tabsContainer, chipsContainer;
    private final ListView lvApps;

    private final List<AppEntry> allEntries = new ArrayList<>();
    private final Set<String> selectedKeys = new HashSet<>();
    private String selectedTab = TAB_INSTALLED;
    private int activeFilter = FILTER_NONE;

    public AppsPaneController(Activity activity, ViewGroup parent, Runnable onBack) {
        this.activity = activity;
        this.onBack = onBack;
        this.rootView = LayoutInflater.from(activity).inflate(R.layout.activity_apps_manager, parent, false);
        this.rootView.setFitsSystemWindows(false);
        this.rootView.setPadding(0, 0, 0, 0);
        AccentPalette.applyToTree(rootView);

        toolbarNormal = rootView.findViewById(R.id.apps_toolbar_normal);
        toolbarSelection = rootView.findViewById(R.id.apps_toolbar_selection);
        tvSelCount = rootView.findViewById(R.id.tv_apps_sel_count);
        hsvChips = rootView.findViewById(R.id.hsv_apps_chips);
        chipsContainer = rootView.findViewById(R.id.apps_chips_container);
        cardUsageBanner = rootView.findViewById(R.id.card_apps_usage_banner);
        btnUsageAllow = rootView.findViewById(R.id.btn_apps_usage_allow);
        lastUsageGranted = StorageEngine.hasUsageStatsPermission(activity);
        styleUsageBanner();
        if (btnUsageAllow != null) {
            ThemeHelper.applyPressScale(btnUsageAllow);
            btnUsageAllow.setOnClickListener(v -> promptUsageAccessUnlock());
        }
        updateUsageBanner();

        View btnBack = rootView.findViewById(R.id.btn_apps_back);
        ThemeHelper.applyPressScale(btnBack);
        btnBack.setOnClickListener(v -> handleBack());

        View btnSelClose = rootView.findViewById(R.id.btn_apps_sel_close);
        View btnSelShare = rootView.findViewById(R.id.btn_apps_sel_share);
        View btnSelUninstall = rootView.findViewById(R.id.btn_apps_sel_uninstall);
        ThemeHelper.applyPressScale(btnSelClose);
        ThemeHelper.applyPressScale(btnSelShare);
        ThemeHelper.applyPressScale(btnSelUninstall);

        btnSelClose.setOnClickListener(v -> clearSelection());
        btnSelShare.setOnClickListener(v -> shareSelectedApps());
        btnSelUninstall.setOnClickListener(v -> uninstallSelectedApps());

        tvAppsCount = rootView.findViewById(R.id.tv_apps_count);
        tvEmpty = rootView.findViewById(R.id.tv_apps_empty);
        progressLoading = rootView.findViewById(R.id.progress_apps_loading);
        tabsContainer = rootView.findViewById(R.id.apps_tabs_container);
        lvApps = rootView.findViewById(R.id.lv_installed_apps);

        // Unified scrollable header: Tabs -> Biggest 3-card row -> Filter chips -> Usage banner
        LinearLayout scrollHeader = new LinearLayout(activity);
        scrollHeader.setOrientation(LinearLayout.VERTICAL);
        scrollHeader.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                android.widget.AbsListView.LayoutParams.MATCH_PARENT,
                android.widget.AbsListView.LayoutParams.WRAP_CONTENT));
        int[] headerIds = {
                R.id.hsv_apps_tabs, R.id.apps_biggest_section,
                R.id.hsv_apps_chips, R.id.card_apps_usage_banner
        };
        for (int hid : headerIds) {
            View hv = rootView.findViewById(hid);
            if (hv != null && hv.getParent() instanceof ViewGroup) {
                ((ViewGroup) hv.getParent()).removeView(hv);
                scrollHeader.addView(hv);
            }
        }
        lvApps.addHeaderView(scrollHeader, null, false);

        adapter = new AppsAdapter();
        lvApps.setAdapter(adapter);

        lvApps.setOnItemClickListener((p, v, pos, id) -> {
            AppEntry entry = adapter.getItemSafe(pos - lvApps.getHeaderViewsCount());
            if (entry == null) return;
            if (!selectedKeys.isEmpty()) {
                toggleSelection(entry);
            } else {
                showAppOptions(entry);
            }
        });
        lvApps.setOnItemLongClickListener((p, v, pos, id) -> {
            AppEntry entry = adapter.getItemSafe(pos - lvApps.getHeaderViewsCount());
            if (entry != null) toggleSelection(entry);
            return true;
        });

        renderTabs();
    }

    public View getView() {
        return rootView;
    }

    public void setOnDataMutated(Runnable r) {
        this.onDataMutated = r;
    }

    public void onShow() {
        registerPkgReceiver();
        selectedTab = TAB_INSTALLED;
        activeFilter = FILTER_NONE;
        boolean nowGranted = StorageEngine.hasUsageStatsPermission(activity);
        updateUsageBanner();
        renderTabs();
        renderFilterChips();
        if (!hasLoadedOnce && SESSION_CACHE != null && !SESSION_CACHE.isEmpty() && SESSION_CACHE_USAGE == nowGranted) {
            lastUsageGranted = nowGranted;
            hasLoadedOnce = true;
            dataLoaded = true;
            allEntries.clear();
            allEntries.addAll(SESSION_CACHE);
            pruneUninstalledAppsNow();
            setLoadingVisible(false);
            updateUsageBanner();
            applyTabFilter(true);
            return;
        }
        if (!hasLoadedOnce || nowGranted != lastUsageGranted) {
            lastUsageGranted = nowGranted;
            if (hasLoadedOnce) StorageEngine.invalidateStatsCache(activity);
            hasLoadedOnce = true;
            loadApps();
        } else {
            pruneUninstalledAppsNow();
            applyTabFilter(true);
        }
    }

    public void onHostResume() {
        boolean nowGranted = StorageEngine.hasUsageStatsPermission(activity);
        if (nowGranted != lastUsageGranted) {
            lastUsageGranted = nowGranted;
            StorageEngine.invalidateStatsCache(activity);
            if (onDataMutated != null) onDataMutated.run();
            updateUsageBanner();
            loadApps();
        } else {
            updateUsageBanner();
            pruneUninstalledAppsNow();
        }
    }

    public void onHide() {
        ThumbnailLoader.setScrollFling(false);
        unregisterPkgReceiver();
        if (!selectedKeys.isEmpty()) clearSelection();
    }

    public void handleBack() {
        if (!selectedKeys.isEmpty()) {
            clearSelection();
        } else if (onBack != null) {
            onBack.run();
        }
    }

    public void destroy() {
        unregisterPkgReceiver();
        io.shutdownNow();
        iconIo.shutdownNow();
    }

    private void setLoadingVisible(boolean loading) {
        isLoadingPhase1 = loading;
        if (progressLoading != null) {
            if (loading) progressLoading.refreshTheme(activity);
            progressLoading.setVisibility(loading ? View.VISIBLE : View.GONE);
        }
        if (loading && tvEmpty != null) {
            tvEmpty.setVisibility(View.GONE);
        }
    }

    private void registerPkgReceiver() {
        if (pkgReceiver != null) return;
        pkgReceiver = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || intent.getData() == null) return;
                String pkg = intent.getData().getSchemeSpecificPart();
                if (pkg == null || pkg.isEmpty()) return;
                String action = intent.getAction();
                if (Intent.ACTION_PACKAGE_REMOVED.equals(action)
                        || Intent.ACTION_PACKAGE_FULLY_REMOVED.equals(action)) {
                    boolean replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false);
                    if (replacing) return;
                    com.filey.manager.engine.CleanEngine.removePackageFromCache(activity, pkg);
                    APP_ICON_CACHE.remove(pkg);
                    main.post(() -> removePackageFromUi(pkg));
                }
            }
        };
        try {
            android.content.IntentFilter f = new android.content.IntentFilter();
            f.addAction(Intent.ACTION_PACKAGE_REMOVED);
            f.addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED);
            f.addDataScheme("package");
            if (Build.VERSION.SDK_INT >= 33) {
                activity.registerReceiver(pkgReceiver, f, Context.RECEIVER_EXPORTED);
            } else {
                activity.registerReceiver(pkgReceiver, f);
            }
        } catch (Throwable ignored) {
            pkgReceiver = null;
        }
    }

    private void unregisterPkgReceiver() {
        if (pkgReceiver != null) {
            try { activity.unregisterReceiver(pkgReceiver); } catch (Throwable ignored) {}
            pkgReceiver = null;
        }
    }

    private void removePackageFromUi(String pkg) {
        if (pkg == null || activity.isFinishing() || activity.isDestroyed()) return;
        selectedKeys.remove("pkg:" + pkg);
        boolean removed = false;
        for (int i = allEntries.size() - 1; i >= 0; i--) {
            AppEntry e = allEntries.get(i);
            if (!e.isApkFile && pkg.equals(e.packageName)) {
                allEntries.remove(i);
                removed = true;
            }
        }
        if (SESSION_CACHE != null) {
            List<AppEntry> copy = new ArrayList<>(SESSION_CACHE);
            for (int i = copy.size() - 1; i >= 0; i--) {
                AppEntry e = copy.get(i);
                if (!e.isApkFile && pkg.equals(e.packageName)) copy.remove(i);
            }
            SESSION_CACHE = copy;
        }
        if (removed) {
            applyTabFilter(false);
            updateSelectionUi();
            if (onDataMutated != null) onDataMutated.run();
        }
    }

    private void pruneUninstalledAppsNow() {
        if (allEntries.isEmpty()) return;
        PackageManager pm = activity.getPackageManager();
        List<String> gone = new ArrayList<>();
        for (AppEntry e : allEntries) {
            if (e.isApkFile || e.isSystem) continue;
            try {
                pm.getApplicationInfo(e.packageName, 0);
            } catch (Throwable notFound) {
                gone.add(e.packageName);
            }
        }
        for (String pkg : gone) {
            com.filey.manager.engine.CleanEngine.removePackageFromCache(activity, pkg);
            APP_ICON_CACHE.remove(pkg);
            removePackageFromUi(pkg);
        }
    }

    private void bindLazyAppIcon(final ImageView iv, final String pkg) {
        if (iv == null || pkg == null) return;
        iv.setTag(pkg);
        Drawable cached = APP_ICON_CACHE.get(pkg);
        if (cached != null) {
            iv.setImageDrawable(cached);
            return;
        }
        iv.setImageResource(R.drawable.ic_fl_apps);
        final java.lang.ref.WeakReference<ImageView> ref = new java.lang.ref.WeakReference<>(iv);
        iconIo.execute(() -> {
            ImageView check = ref.get();
            if (check == null || !pkg.equals(check.getTag())) return;
            Drawable loadedIcon = null;
            try {
                loadedIcon = activity.getPackageManager().getApplicationIcon(pkg);
            } catch (Throwable ignored) {}
            if (loadedIcon == null) return;
            APP_ICON_CACHE.put(pkg, loadedIcon);
            final Drawable finalIcon = loadedIcon;
            main.post(() -> {
                ImageView target = ref.get();
                if (target != null && pkg.equals(target.getTag()) && !activity.isFinishing() && !activity.isDestroyed()) {
                    target.setImageDrawable(finalIcon);
                }
            });
        });
    }

    private void styleUsageBanner() {
        int ac = AccentPalette.getAccentColor(activity);
        int onAc = AccentPalette.getOnAccentColor(activity);
        boolean dark = ThemeHelper.isNightActive(activity);
        if (cardUsageBanner != null) {
            GradientDrawable cardBg = new GradientDrawable();
            cardBg.setShape(GradientDrawable.RECTANGLE);
            cardBg.setCornerRadius(ThemeHelper.dp(activity, 22f));
            cardBg.setColor(activity.getColor(R.color.fy_card));
            cardBg.setStroke(ThemeHelper.dp(activity, 1f), ThemeHelper.withAlpha(ac, dark ? 44 : 36));
            cardUsageBanner.setBackground(cardBg);
        }
        ImageView ivIco = rootView.findViewById(R.id.iv_apps_usage_ico);
        if (ivIco != null) {
            GradientDrawable icoBg = new GradientDrawable();
            icoBg.setShape(GradientDrawable.OVAL);
            icoBg.setColor(dark ? ThemeHelper.withAlpha(ac, 36) : AccentPalette.getSoftBg(activity));
            ivIco.setBackground(icoBg);
            ivIco.setColorFilter(ac);
        }
        if (btnUsageAllow != null) {
            GradientDrawable pill = new GradientDrawable();
            pill.setShape(GradientDrawable.RECTANGLE);
            pill.setCornerRadius(ThemeHelper.dp(activity, 19f));
            pill.setColor(ac);
            android.graphics.drawable.RippleDrawable ripple = new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(ThemeHelper.withAlpha(onAc, 48)), pill, null);
            btnUsageAllow.setBackground(ripple);
            btnUsageAllow.setTextColor(onAc);
            android.graphics.drawable.Drawable shield = activity.getDrawable(R.drawable.ic_fl_shield);
            if (shield != null) {
                shield = shield.mutate();
                int sz = ThemeHelper.dp(activity, 16f);
                shield.setBounds(0, 0, sz, sz);
                shield.setTint(onAc);
                btnUsageAllow.setCompoundDrawablesRelative(shield, null, null, null);
            }
            btnUsageAllow.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(onAc));
        }
    }

    private void updateUsageBanner() {
        if (cardUsageBanner == null) return;
        boolean show = dataLoaded && !StorageEngine.hasUsageStatsPermission(activity) && !TAB_APKS.equals(selectedTab);
        int targetVis = show ? View.VISIBLE : View.GONE;
        if (show) {
            styleUsageBanner();
            cardUsageBanner.setAlpha(1f);
            cardUsageBanner.setTranslationY(0f);
        }
        if (cardUsageBanner.getVisibility() != targetVis) {
            cardUsageBanner.setVisibility(targetVis);
        }
    }

    private void promptUsageAccessUnlock() {
        if (Build.VERSION.SDK_INT >= 33) {
            KoshDialog.confirm(
                    activity,
                    R.drawable.ic_fl_info,
                    false,
                    "Enable exact app sizes",
                    "On Android 13+, follow these quick steps:\n\n"
                            + "1. Tap 'Usage Access' \u2192 tap Filey (if Android shows 'Restricted setting', tap OK & come back)\n"
                            + "2. Tap 'App Info' \u2192 tap \u22EE (top-right) \u2192 Allow restricted settings\n"
                            + "3. Open 'Usage Access' again \u2192 turn Filey ON",
                    "Usage Access",
                    this::openUsageAccessSettings,
                    "App Info",
                    () -> openSystemAppInfo(activity.getPackageName())
            );
        } else {
            openUsageAccessSettings();
        }
    }

    private void openUsageAccessSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
            i.setData(Uri.fromParts("package", activity.getPackageName(), null));
            activity.startActivity(i);
        } catch (Throwable t) {
            try {
                activity.startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            } catch (Throwable t2) {
                Toast.makeText(activity, "Open Settings > Usage access", Toast.LENGTH_SHORT).show();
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
        if (sel) {
            toolbarNormal.setVisibility(View.GONE);
            if (toolbarSelection.getVisibility() != View.VISIBLE) {
                MotionSpec.popInSelectionBarFromTop(toolbarSelection);
            }
            MotionSpec.animateCounterText(tvSelCount, selectedKeys.size() + " selected");
        } else {
            MotionSpec.popOutSelectionBarToTop(toolbarSelection);
            toolbarNormal.setVisibility(View.VISIBLE);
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
            FileOps.shareFiles(activity, paths);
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
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(i);
        }
        if (!targets.isEmpty() && onDataMutated != null) onDataMutated.run();
    }

    private View slidingTabIndicator;
    private final TextView[] tabViews = new TextView[TABS.length];
    private int lastAnimatedTabIdx = -1;

    private int indexOfSelectedTab() {
        for (int i = 0; i < TABS.length; i++) {
            if (TABS[i].equals(selectedTab)) return i;
        }
        return 0;
    }

    private void positionSlidingTabIndicator(int targetIdx, boolean animate) {
        if (slidingTabIndicator == null || targetIdx < 0 || targetIdx >= tabViews.length) return;
        final TextView target = tabViews[targetIdx];
        if (target == null) return;
        Runnable apply = () -> {
            int w = target.getWidth();
            if (w <= 0) return;
            ViewGroup.LayoutParams lp = slidingTabIndicator.getLayoutParams();
            if (lp != null && lp.width != w) {
                lp.width = w;
                slidingTabIndicator.setLayoutParams(lp);
            }
            float targetX = target.getLeft();
            slidingTabIndicator.animate().cancel();
            if (!animate || MotionSpec.isReducedMotion(activity) || lastAnimatedTabIdx < 0) {
                slidingTabIndicator.setTranslationX(targetX);
            } else {
                slidingTabIndicator.animate()
                        .translationX(targetX)
                        .setDuration(250L)
                        .setInterpolator(MotionSpec.M3_EXPRESSIVE_FAST_SPATIAL)
                        .withLayer()
                        .start();
            }
            lastAnimatedTabIdx = targetIdx;
        };
        if (target.getWidth() > 0) apply.run();
        else target.post(apply);
    }

    private void renderTabs() {
        if (tabsContainer == null) return;
        int activeBg = AccentPalette.getAccentColor(activity);
        int activeFg = ThemeHelper.contrastColorFor(activeBg);
        int normalFg = activity.getColor(R.color.text_primary);
        int gap = ThemeHelper.dp(activity, 4f);
        Typeface bold = Typeface.create(activity.getResources().getFont(R.font.exo2), Typeface.BOLD);

        if (slidingTabIndicator == null || tabsContainer.getChildCount() == 0) {
            tabsContainer.removeAllViews();
            android.widget.FrameLayout host = new android.widget.FrameLayout(activity);
            host.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));

            slidingTabIndicator = new View(activity);
            slidingTabIndicator.setBackground(ThemeHelper.rippleRounded(activity, activeBg, 22f));
            host.addView(slidingTabIndicator, new android.widget.FrameLayout.LayoutParams(
                    0, android.widget.FrameLayout.LayoutParams.MATCH_PARENT));

            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            host.addView(row, new android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT));

            for (int i = 0; i < TABS.length; i++) {
                final int tabIdx = i;
                final String tabName = TABS[i];
                TextView pill = new TextView(activity);
                pill.setText(tabName);
                pill.setTextSize(13f);
                pill.setMaxLines(1);
                pill.setGravity(Gravity.CENTER);
                pill.setTypeface(bold);
                pill.setBackgroundColor(Color.TRANSPARENT);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                if (i > 0) lp.setMarginStart(gap);
                pill.setLayoutParams(lp);
                ThemeHelper.applyPressScale(pill);
                pill.setOnClickListener(v -> {
                    if (tabName.equals(selectedTab)) return;
                    selectedTab = tabName;
                    activeFilter = FILTER_NONE;
                    clearSelection();
                    renderTabs();
                    renderFilterChips();
                    updateUsageBanner();
                    applyTabFilter(true);
                    MotionSpec.playSubtleContentSwap(lvApps);
                });
                tabViews[i] = pill;
                row.addView(pill);
            }
            tabsContainer.addView(host);
            lastAnimatedTabIdx = -1;
        } else {
            slidingTabIndicator.setBackground(ThemeHelper.rippleRounded(activity, activeBg, 22f));
        }

        int activeIdx = indexOfSelectedTab();
        for (int i = 0; i < tabViews.length; i++) {
            if (tabViews[i] != null) {
                tabViews[i].setTextColor(i == activeIdx ? activeFg : normalFg);
            }
        }
        positionSlidingTabIndicator(activeIdx, lastAnimatedTabIdx >= 0 && lastAnimatedTabIdx != activeIdx);
    }

    private void renderBiggestAppsRow(List<AppEntry> filtered) {
        LinearLayout section = rootView.findViewById(R.id.apps_biggest_section);
        if (section == null) return;
        section.removeAllViews();
        if (filtered == null || filtered.isEmpty()) {
            section.setVisibility(View.GONE);
            return;
        }
        List<AppEntry> bySize = new ArrayList<>(filtered);
        java.util.Collections.sort(bySize, (a, b) -> Long.compare(b.apkSize, a.apkSize));
        int count = Math.min(3, bySize.size());
        if (count == 0) {
            section.setVisibility(View.GONE);
            return;
        }
        section.setVisibility(View.VISIBLE);
        Typeface bold = Typeface.create(activity.getResources().getFont(R.font.exo2), Typeface.BOLD);

        TextView hdr = new TextView(activity);
        hdr.setText("Biggest");
        hdr.setTextSize(18f);
        hdr.setTypeface(bold);
        hdr.setTextColor(activity.getColor(R.color.text_primary));
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(ThemeHelper.dp(activity, 4f), 0, 0, 0);
        section.addView(hdr, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ThemeHelper.dp(activity, 40f)));

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int gap = ThemeHelper.dp(activity, 8f);
        for (int i = 0; i < count; i++) {
            final AppEntry app = bySize.get(i);
            LinearLayout card = new LinearLayout(activity);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setBackgroundResource(R.drawable.bg_fy_card_30);
            card.setPadding(ThemeHelper.dp(activity, 6f), ThemeHelper.dp(activity, 14f),
                    ThemeHelper.dp(activity, 6f), ThemeHelper.dp(activity, 10f));
            ThemeHelper.applyPressScale(card);
            card.setOnClickListener(v -> showAppOptions(app));

            ImageView iv = new ImageView(activity);
            int isz = ThemeHelper.dp(activity, 52f);
            if (app.isApkFile) {
                iv.setImageResource(R.drawable.ic_fl_apk);
            } else if (app.icon != null) {
                iv.setImageDrawable(app.icon);
            } else {
                bindLazyAppIcon(iv, app.packageName);
            }
            card.addView(iv, new LinearLayout.LayoutParams(isz, isz));

            TextView tvName = new TextView(activity);
            tvName.setText(app.label);
            tvName.setTextSize(12f);
            tvName.setTypeface(bold);
            tvName.setTextColor(activity.getColor(R.color.text_primary));
            tvName.setSingleLine(true);
            tvName.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tvName.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = ThemeHelper.dp(activity, 5f);
            card.addView(tvName, nlp);

            TextView tvSz = new TextView(activity);
            tvSz.setText(FormatUtils.formatSize(app.apkSize));
            tvSz.setTextSize(15f);
            tvSz.setTypeface(bold);
            tvSz.setTextColor(AccentPalette.getAccentColor(activity));
            tvSz.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = ThemeHelper.dp(activity, 2f);
            card.addView(tvSz, slp);

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) clp.setMarginStart(gap);
            row.addView(card, clp);
        }
        section.addView(row);
    }

    private void renderFilterChips() {
        if (chipsContainer == null || hsvChips == null) return;
        boolean showChips = !TAB_APKS.equals(selectedTab) && !allEntries.isEmpty();
        hsvChips.setVisibility(showChips ? View.VISIBLE : View.GONE);
        if (!showChips) return;

        chipsContainer.removeAllViews();
        addFilterChip(FILTER_LARGE, "MB+", activity.getColor(R.color.fy_badge_amber_fg), "Large apps");
        addFilterChip(FILTER_UNUSED, "Z", activity.getColor(R.color.fy_badge_blue_fg), "Unused apps");
        addFilterChip(FILTER_GAMES, "G", activity.getColor(R.color.fy_badge_purple_fg), "Games");
    }

    private void addFilterChip(final int filterId, String badgeText, int badgeColor, String label) {
        boolean active = (activeFilter == filterId);
        int accent = AccentPalette.getAccentColor(activity);

        LinearLayout chip = new LinearLayout(activity);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(ThemeHelper.dp(activity, 10), ThemeHelper.dp(activity, 6),
                ThemeHelper.dp(activity, 13), ThemeHelper.dp(activity, 6));

        if (active) {
            int activeChipBg = AccentPalette.getSoftBg(activity);
            chip.setBackground(ThemeHelper.rippleRoundedStroke(activity, activeChipBg, accent, 1f, 11f));
        } else {
            chip.setBackground(ThemeHelper.rippleRoundedStroke(activity, activity.getColor(R.color.bg_card), activity.getColor(R.color.surface_rim), 1f, 11f));
        }

        TextView badge = new TextView(activity);
        badge.setText(badgeText);
        badge.setTextSize(8.5f);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setTextColor(badgeColor);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(ThemeHelper.withAlpha(badgeColor, 38));
        badge.setBackground(badgeBg);
        int bSz = ThemeHelper.dp(activity, 22);
        chip.addView(badge, new LinearLayout.LayoutParams(bSz, bSz));

        TextView tv = new TextView(activity);
        tv.setText(label);
        tv.setTextSize(12.5f);
        tv.setTypeface(active ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.SANS_SERIF);
        tv.setTextColor(active ? ThemeHelper.contrastColorFor(AccentPalette.getSoftBg(activity)) : activity.getColor(R.color.text_primary));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = ThemeHelper.dp(activity, 7);
        chip.addView(tv, tlp);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = ThemeHelper.dp(activity, 8);
        chip.setLayoutParams(clp);

        chip.setOnClickListener(v -> {
            activeFilter = (activeFilter == filterId) ? FILTER_NONE : filterId;
            renderFilterChips();
            applyTabFilter(true);
        });
        chipsContainer.addView(chip);
    }

    private void loadApps() {
        if (allEntries.isEmpty()) {
            setLoadingVisible(true);
            if (tvAppsCount != null) tvAppsCount.setText("");
        }
        io.execute(() -> {
            PackageManager pm = activity.getPackageManager();
            boolean hasUsage = StorageEngine.hasUsageStatsPermission(activity);
            StorageStatsManager ssm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? (StorageStatsManager) activity.getSystemService(Context.STORAGE_STATS_SERVICE) : null;
            Map<String, Long> lastUsedMap = new HashMap<>();
            if (hasUsage) {
                try {
                    UsageStatsManager usm = (UsageStatsManager) activity.getSystemService(Context.USAGE_STATS_SERVICE);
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

            List<PackageInfo> userPkgs = new ArrayList<>();
            List<PackageInfo> sysPkgs = new ArrayList<>();
            try {
                List<PackageInfo> pkgs = pm.getInstalledPackages(0);
                for (PackageInfo pi : pkgs) {
                    if (pi == null || pi.applicationInfo == null) continue;
                    ApplicationInfo ai = pi.applicationInfo;
                    String apk = ai.publicSourceDir != null ? ai.publicSourceDir : ai.sourceDir;
                    if (apk == null) continue;
                    if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) sysPkgs.add(pi);
                    else userPkgs.add(pi);
                }
            } catch (Throwable ignored) {}

            // PHASE 1 (Fast ~150-300ms): Installed user apps only, lazy icons -> show UI immediately!
            final List<AppEntry> phase1 = new ArrayList<>(userPkgs.size());
            for (PackageInfo pi : userPkgs) {
                AppEntry entry = buildAppEntry(pm, pi, ssm, hasUsage, lastUsedMap, false);
                if (entry != null) phase1.add(entry);
            }
            main.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                dataLoaded = true;
                setLoadingVisible(false);
                allEntries.clear();
                allEntries.addAll(phase1);
                updateUsageBanner();
                applyTabFilter(false);
            });

            // PHASE 2 (Silent Background): System apps + APK files -> merge without blocking user
            final List<AppEntry> phase2 = new ArrayList<>(phase1.size() + sysPkgs.size() + 16);
            phase2.addAll(phase1);
            for (PackageInfo pi : sysPkgs) {
                AppEntry entry = buildAppEntry(pm, pi, ssm, hasUsage, lastUsedMap, true);
                if (entry != null) phase2.add(entry);
            }
            try {
                List<FileItem> apks = StorageEngine.listCategory(activity, StorageEngine.CAT_APPS, StorageEngine.SORT_DATE_DESC);
                for (FileItem fi : apks) {
                    if (fi == null || fi.path == null) continue;
                    phase2.add(new AppEntry(fi.name, fi.path, "APK", fi.path, fi.size, fi.lastModified, false, true, false, false, null, fi));
                }
            } catch (Throwable ignored) {}

            SESSION_CACHE = new ArrayList<>(phase2);
            SESSION_CACHE_USAGE = hasUsage;

            main.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                allEntries.clear();
                allEntries.addAll(phase2);
                if (!TAB_INSTALLED.equals(selectedTab)) {
                    applyTabFilter(false);
                }
                if (hasUsage && onDataMutated != null) onDataMutated.run();
            });
        });
    }

    private AppEntry buildAppEntry(PackageManager pm, PackageInfo pi, StorageStatsManager ssm,
                                   boolean hasUsage, Map<String, Long> lastUsedMap, boolean sys) {
        try {
            ApplicationInfo ai = pi.applicationInfo;
            String apk = ai.publicSourceDir != null ? ai.publicSourceDir : ai.sourceDir;
            if (apk == null) return null;
            boolean game = (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
            if (!game && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                game = (ai.category == ApplicationInfo.CATEGORY_GAME);
            }
            long size = StorageEngine.computeAppTotalBytes(activity, ai, ssm, hasUsage);
            CharSequence lblCs = ai.loadLabel(pm);
            String label = lblCs != null ? lblCs.toString() : pi.packageName;
            Drawable cachedIcon = APP_ICON_CACHE.get(pi.packageName);
            String ver = pi.versionName != null ? pi.versionName : "1.0";
            long lastActivity = pi.lastUpdateTime > 0 ? pi.lastUpdateTime : pi.firstInstallTime;
            if (hasUsage) {
                Long lu = lastUsedMap.get(pi.packageName);
                if (lu != null && lu > 0L) {
                    lastActivity = lu;
                } else if (pi.firstInstallTime > 0L) {
                    lastActivity = pi.firstInstallTime;
                }
            }
            boolean launchable = !sys
                    && !com.filey.manager.engine.CleanEngine.isSystemHelperPackage(pi.packageName)
                    && pm.getLaunchIntentForPackage(pi.packageName) != null;
            return new AppEntry(label, pi.packageName, ver, apk, size, lastActivity, sys, false, game, launchable, cachedIcon, null);
        } catch (Throwable ignored) {
            return null;
        }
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
        renderFilterChips();
        renderBiggestAppsRow(filtered);
        }
        if (tvEmpty != null) {
            tvEmpty.setVisibility(!isLoadingPhase1 && filtered.isEmpty() ? View.VISIBLE : View.GONE);
        }
        if (scrollToTop && !filtered.isEmpty()) {
            lvApps.setSelection(0);
        }
    }

    private void showAppOptions(AppEntry app) {
        if (app.isApkFile && app.apkFileItem != null) {
            FileActionMenuHelper.showForListItem(activity, app.apkFileItem, null);
            return;
        }
        int accent = AccentPalette.getAccentColor(activity);
        int neutral = activity.getColor(R.color.text_secondary);
        int dangerColor = AccentPalette.getAccentColor(activity);

        List<FileActionMenuHelper.SheetAction> primary = new ArrayList<>();
        primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_fl_check, "Select", accent, false,
                () -> toggleSelection(app)));
        primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_fl_share, "Share", neutral, false,
                () -> FileOps.shareFiles(activity, Collections.singletonList(app.apkPath))));
        primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_fl_zip, "Compress", neutral, false,
                () -> compressApk(app)));
        primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_fl_info, "App info", neutral, false,
                () -> openSystemAppInfo(app.packageName)));

        List<FileActionMenuHelper.SheetAction> danger = null;
        if (!app.isSystem) {
            danger = new ArrayList<>();
            danger.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_fl_trash, "Uninstall", dangerColor, true, () -> {
                Intent i = new Intent(Intent.ACTION_DELETE);
                i.setData(Uri.parse("package:" + app.packageName));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(i);
            }));
        }

        Drawable sheetIcon = app.icon != null ? app.icon : APP_ICON_CACHE.get(app.packageName);
        if (sheetIcon == null && !app.isApkFile) {
            try {
                sheetIcon = activity.getPackageManager().getApplicationIcon(app.packageName);
                if (sheetIcon != null) APP_ICON_CACHE.put(app.packageName, sheetIcon);
            } catch (Throwable ignored) {}
        }
        FileActionMenuHelper.showCustomTwoColumnMenu(
                activity, sheetIcon, R.drawable.ic_fl_apps, accent,
                app.label, "v" + app.version + " \u00B7 " + FormatUtils.formatSize(app.apkSize),
                primary, danger);
    }

    private void openSystemAppInfo(String pkg) {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.fromParts("package", pkg, null));
            activity.startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(activity, "Cannot open App info", Toast.LENGTH_SHORT).show();
        }
    }

    private View makeCompactAction(int iconRes, String label, int tint, Runnable onClick) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(ThemeHelper.dp(activity, 6), ThemeHelper.dp(activity, 10),
                ThemeHelper.dp(activity, 6), ThemeHelper.dp(activity, 10));

        ImageView iv = new ImageView(activity);
        iv.setImageResource(iconRes);
        iv.setColorFilter(tint);
        row.addView(iv, new LinearLayout.LayoutParams(ThemeHelper.dp(activity, 18), ThemeHelper.dp(activity, 18)));

        TextView tv = new TextView(activity);
        tv.setText(label);
        tv.setTextColor(tint == AccentPalette.getAccentColor(activity) ? tint : activity.getColor(R.color.text_primary));
        tv.setTextSize(14f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = ThemeHelper.dp(activity, 14);
        row.addView(tv, tlp);

        row.setOnClickListener(v -> onClick.run());
        return row;
    }

    private void compressApk(AppEntry app) {
        Toast.makeText(activity, "Compressing " + app.label + "\u2026", Toast.LENGTH_SHORT).show();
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
                StorageEngine.invalidateStatsCache(activity);
                main.post(() -> {
                    Toast.makeText(activity, "Saved Downloads/Filey_APKs/" + outZip.getName(),
                            Toast.LENGTH_SHORT).show();
                    if (onDataMutated != null) onDataMutated.run();
                });
            } catch (Exception e) {
                main.post(() -> Toast.makeText(activity, "Compress failed", Toast.LENGTH_SHORT).show());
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
        final View vRowDivider;
        final GradientDrawable rowCardBg;
        final GradientDrawable rowRippleMask;
        final android.graphics.drawable.RippleDrawable rowRippleBg;
        int lastCornerMask = -1;
        AppEntry boundApp;
        int lastIconMode = 0;
        int lastCheckState = -1;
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
                this.ivStar.setImageResource(R.drawable.ic_fl_phone);
                this.ivStar.setColorFilter(this.ivStar.getContext().getColor(R.color.fy_star_gold));
            }

            this.checkBg = new GradientDrawable();
            this.checkBg.setShape(GradientDrawable.OVAL);
            if (this.ivCheck != null) {
                this.ivCheck.setBackground(this.checkBg);
            }

            this.vRowDivider = cv.findViewById(R.id.v_row_divider);
            this.rowCardBg = new GradientDrawable();
            this.rowCardBg.setShape(GradientDrawable.RECTANGLE);
            this.rowRippleMask = new GradientDrawable();
            this.rowRippleMask.setShape(GradientDrawable.RECTANGLE);
            this.rowRippleMask.setColor(0xFFFFFFFF);
            this.rowRippleBg = new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(cv.getContext().getColor(R.color.bg_card_ripple)),
                    this.rowCardBg, this.rowRippleMask);
            this.apkBadgeBg = new GradientDrawable();
            this.apkBadgeBg.setShape(GradientDrawable.RECTANGLE);
            this.apkBadgeBg.setCornerRadius(dp12);
            this.apkBadgeBg.setColor(ThemeHelper.withAlpha(brassColor, isNight ? 38 : 28));
            this.apkBadgeBg.setStroke(dp1, ThemeHelper.withAlpha(brassColor, isNight ? 68 : 48));
        }
    }

    private final class AppsAdapter extends BaseAdapter {
        private final List<AppEntry> items = new ArrayList<>();
        private final LayoutInflater inflater = LayoutInflater.from(activity);
        private final int dp1 = ThemeHelper.dp(activity, 1f);
        private final int dp1_5 = ThemeHelper.dp(activity, 1.5f);
        private final int dp12 = ThemeHelper.dp(activity, 12f);
        private final int brassColor = activity.getColor(R.color.kosh_brass);
        private final int tertiaryColor = activity.getColor(R.color.text_tertiary);
        private final boolean isNight = ThemeHelper.isNightActive(activity);
        private int cachedAccent = AccentPalette.getAccentColor(activity);
        private final ViewOutlineProvider thumbOutline = new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp12);
            }
        };

        void setItems(List<AppEntry> list) {
            ThumbnailLoader.setScrollFling(false);
            cachedAccent = AccentPalette.getAccentColor(activity);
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
                            h.checkBg.setStroke(dp1_5, ThemeHelper.withAlpha(cachedAccent, 95));
                            h.ivCheck.setImageResource(R.drawable.ic_fl_check);
                            h.ivCheck.setColorFilter(ThemeHelper.contrastColorFor(cachedAccent));
                            ThemeHelper.popInCheck(h.ivCheck);
                        } else {
                            boolean dark = ThemeHelper.isNightActive(h.ivCheck.getContext());
                            h.checkBg.setColor(activity.getColor(R.color.fy_ring_overlay));
                            h.checkBg.setStroke(dp1_5, ThemeHelper.withAlpha(tertiaryColor, 195));
                            h.ivCheck.setImageDrawable(null);
                        }
                    }
                }
            }

            boolean isFirstApp = (pos == 0);
            boolean isLastApp = (pos == getCount() - 1);
            int cMask = (isFirstApp ? 1 : 0) | (isLastApp ? 2 : 0) | (isSelected ? 4 : 0);
            if (h.lastCornerMask != cMask || h.lastAccent != cachedAccent) {
                h.lastCornerMask = cMask;
                float dp28 = ThemeHelper.dp(activity, 28f);
                float topR = isFirstApp ? dp28 : 0f;
                float botR = isLastApp ? dp28 : 0f;
                float[] rad = new float[]{topR, topR, topR, topR, botR, botR, botR, botR};
                h.rowCardBg.setCornerRadii(rad);
                h.rowRippleMask.setCornerRadii(rad);
                boolean darkM = ThemeHelper.isNightActive(activity);
                int cardCol = activity.getColor(R.color.fy_card);
                int selCol = ThemeHelper.withAlpha(cachedAccent, darkM ? 38 : 26);
                h.rowCardBg.setColor(isSelected ? selCol : cardCol);
                h.rowCardBg.setStroke(0, 0);
                cv.setBackground(h.rowRippleBg);
            }
            if (h.vRowDivider != null) {
                int dVis = isLastApp ? View.GONE : View.VISIBLE;
                if (h.vRowDivider.getVisibility() != dVis) h.vRowDivider.setVisibility(dVis);
            }

            if (h.ivStar != null) {
                int starVis = View.GONE;
                if (h.ivStar.getVisibility() != starVis) h.ivStar.setVisibility(starVis);
            }

            if (app.isApkFile) {
                if (h.lastIconMode != 1) {
                    h.lastIconMode = 1;
                    if (h.badge != null) h.badge.setBackground(h.apkBadgeBg);
                    if (h.icon != null) {
                        h.icon.setImageResource(R.drawable.ic_fl_apps);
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
                    if (app.icon != null) {
                        h.thumb.setTag(app.packageName);
                        h.thumb.setImageDrawable(app.icon);
                    } else {
                        bindLazyAppIcon(h.thumb, app.packageName);
                    }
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
}
