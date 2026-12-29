package com.filey.manager.ui;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.engine.StorageEngine;
import com.filey.manager.model.StorageVolumeInfo;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FileyThemeEngine;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Flagship Material 3 Other Storage screen — discovers all installed Cloud & SAF DocumentsProvider
 * storage apps (Drive, OneDrive, MEGA, Acode, Smart Connect, Dropbox, Box, Nextcloud, etc.)
 * plus any connected external SD/USB drives, and launches each storage app directly on tap.
 */
public class OtherStorageActivity extends BaseFileyActivity {

    private static final String ACTION_DOCUMENTS_PROVIDER = "android.content.action.DOCUMENTS_PROVIDER";

    private static final Set<String> EXCLUDED_SYSTEM_PACKAGES = new HashSet<>(Arrays.asList(
            "com.android.externalstorage",
            "com.android.providers.downloads",
            "com.android.providers.downloads.ui",
            "com.android.providers.media",
            "com.android.providers.media.module",
            "com.google.android.providers.media.module",
            "com.android.mtp",
            "com.android.documentsui",
            "com.google.android.documentsui",
            "com.android.traceur",
            "com.android.shell",
            "com.android.bugreport",
            "com.filey.manager"
    ));

    private static final String[] KNOWN_CLOUD_PACKAGES = {
            "com.google.android.apps.docs",         // Google Drive
            "com.microsoft.skydrive",               // OneDrive
            "mega.privacy.android.app",             // MEGA
            "com.dropbox.android",                  // Dropbox
            "com.box.android",                      // Box
            "com.dubox.drive",                      // TeraBox
            "com.pcloud.pcloud",                    // pCloud
            "ch.proton.drive",                      // Proton Drive
            "com.nextcloud.client",                 // Nextcloud
            "com.owncloud.android",                 // ownCloud
            "com.rjil.cloud.tej",                   // JioCloud
            "com.jio.jioplay.cloud",                // JioCloud alt
            "com.digilocker.android",               // DigiLocker
            "com.amazon.drive",                     // Amazon Drive / Photos
            "ru.yandex.disk",                       // Yandex Disk
            "com.icedrive.app"                      // Icedrive
    };

    private static final class StorageAppEntry {
        final String packageName;
        final String label;
        final String subtitle;
        final Drawable icon;

        StorageAppEntry(String packageName, String label, String subtitle, Drawable icon) {
            this.packageName = packageName;
            this.label = label;
            this.subtitle = subtitle;
            this.icon = icon;
        }
    }

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private TextView tvCount;
    private TextView tvDrivesHdr;
    private LinearLayout listDrives;
    private TextView tvAppsHdr;
    private LinearLayout listApps;
    private View emptyCard;

    @Override
    protected boolean shouldApplyDefaultSystemBars() {
        return false;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_other_storage);
        applyMatchingSystemBars();

        View root = findViewById(android.R.id.content);
        AccentPalette.applyToTree(root);

        tvCount = findViewById(R.id.tv_other_count);
        tvDrivesHdr = findViewById(R.id.tv_other_drives_hdr);
        listDrives = findViewById(R.id.list_other_drives);
        tvAppsHdr = findViewById(R.id.tv_other_apps_hdr);
        listApps = findViewById(R.id.list_other_apps);
        emptyCard = findViewById(R.id.empty_other_card);

        View btnBack = findViewById(R.id.btn_other_back);
        View btnPicker = findViewById(R.id.btn_other_picker);
        TextView btnEmptyPicker = findViewById(R.id.btn_other_empty_picker);

        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnPicker);
        ThemeHelper.applyPressScale(btnEmptyPicker);

        btnBack.setOnClickListener(v -> finishWithSlide());
        btnPicker.setOnClickListener(v -> openSystemDocumentPicker());
        btnEmptyPicker.setOnClickListener(v -> openSystemDocumentPicker());

        int accent = AccentPalette.getAccentColor(this);
        int onAccent = AccentPalette.getOnAccentColor(this);
        int heroBg = AccentPalette.getHeroContainer(this);

        View heroCard = findViewById(R.id.card_other_hero);
        if (heroCard != null) {
            heroCard.setBackground(FileyThemeEngine.rounded(this, heroBg, 28f));
        }
        FileyThemeEngine.styleDualToneBadge(
                findViewById(R.id.badge_other_hero),
                findViewById(R.id.iv_other_hero),
                accent, onAccent, 16f, this);

        if (btnEmptyPicker != null) {
            btnEmptyPicker.setBackground(FileyThemeEngine.rounded(this, accent, 22f));
            btnEmptyPicker.setTextColor(onAccent);
        }

        loadStorageProviders();
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyMatchingSystemBars();
    }

    @SuppressWarnings("deprecation")
    private void applyMatchingSystemBars() {
        try {
            Window w = getWindow();
            if (w == null) return;
            boolean dark = ThemeHelper.isNightActive(this);
            int topColor = getColor(R.color.fy_card);
            int navColor = getColor(R.color.fy_canvas);
            w.setStatusBarColor(topColor);
            w.setNavigationBarColor(navColor);
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController c = w.getInsetsController();
                if (c != null) {
                    int flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    c.setSystemBarsAppearance(dark ? 0 : flags, flags);
                }
            } else {
                int vis = w.getDecorView().getSystemUiVisibility();
                if (dark) {
                    vis &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    vis &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                } else {
                    vis |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    vis |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
                w.getDecorView().setSystemUiVisibility(vis);
            }
        } catch (Throwable ignored) {}
    }

    private void loadStorageProviders() {
        io.execute(() -> {
            List<StorageVolumeInfo> removableDrives = new ArrayList<>();
            try {
                List<StorageVolumeInfo> vols = StorageEngine.getStorageVolumes(this);
                for (int i = 1; i < vols.size(); i++) {
                    if (vols.get(i).isRemovable) {
                        removableDrives.add(vols.get(i));
                    }
                }
            } catch (Throwable ignored) {}

            List<StorageAppEntry> apps = discoverCloudAndDocumentProviders();

            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                renderDrives(removableDrives);
                renderApps(apps, removableDrives.size());
            });
        });
    }

    private List<StorageAppEntry> discoverCloudAndDocumentProviders() {
        PackageManager pm = getPackageManager();
        Map<String, StorageAppEntry> byPkg = new LinkedHashMap<>();

        // 1. Discover all SAF DocumentsProvider apps (same mechanism as Files by Google:
        //    Acode, Drive, MEGA, OneDrive, Smart Connect, Dropbox, Box, Nextcloud, etc.)
        try {
            Intent intent = new Intent(ACTION_DOCUMENTS_PROVIDER);
            int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PackageManager.MATCH_ALL : 0;
            List<ResolveInfo> providers = pm.queryIntentContentProviders(intent, flags);
            if (providers != null) {
                for (ResolveInfo ri : providers) {
                    if (ri == null || ri.providerInfo == null) continue;
                    ProviderInfo pi = ri.providerInfo;
                    String pkg = pi.packageName;
                    if (pkg == null || pkg.isEmpty() || EXCLUDED_SYSTEM_PACKAGES.contains(pkg)) continue;
                    if (pkg.startsWith("com.android.providers.")) continue;
                    if (byPkg.containsKey(pkg)) continue;
                    boolean isSysApp = pi.applicationInfo != null
                            && (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    if (isSysApp && !isKnownCloudPackage(pkg) && pm.getLaunchIntentForPackage(pkg) == null) {
                        continue;
                    }

                    String label = resolveAppLabel(pm, pi.applicationInfo, ri);
                    Drawable icon = resolveAppIcon(pm, pi.applicationInfo, ri);
                    String sub = isKnownCloudPackage(pkg) ? "Cloud storage" : "Connected storage";
                    byPkg.put(pkg, new StorageAppEntry(pkg, label, sub, icon));
                }
            }
        } catch (Throwable ignored) {}

        // 2. Also include installed well-known Cloud Storage apps even if they don't expose SAF
        for (String pkg : KNOWN_CLOUD_PACKAGES) {
            if (byPkg.containsKey(pkg)) continue;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                if (ai == null || !ai.enabled) continue;
                CharSequence cs = pm.getApplicationLabel(ai);
                String label = (cs != null && cs.length() > 0) ? cs.toString() : pkg;
                Drawable icon = pm.getApplicationIcon(ai);
                byPkg.put(pkg, new StorageAppEntry(pkg, label, "Cloud storage", icon));
            } catch (Throwable ignored) {}
        }

        List<StorageAppEntry> result = new ArrayList<>(byPkg.values());
        Collections.sort(result, (a, b) -> a.label.toLowerCase(Locale.US).compareTo(b.label.toLowerCase(Locale.US)));
        return result;
    }

    private static boolean isKnownCloudPackage(String pkg) {
        for (String known : KNOWN_CLOUD_PACKAGES) {
            if (known.equals(pkg)) return true;
        }
        return false;
    }

    private static String resolveAppLabel(PackageManager pm, ApplicationInfo ai, ResolveInfo ri) {
        try {
            if (ai != null) {
                CharSequence appLabel = pm.getApplicationLabel(ai);
                if (appLabel != null && appLabel.length() > 0) return appLabel.toString();
            }
            CharSequence provLabel = ri.loadLabel(pm);
            if (provLabel != null && provLabel.length() > 0) return provLabel.toString();
        } catch (Throwable ignored) {}
        return ai != null && ai.packageName != null ? ai.packageName : "Storage";
    }

    private Drawable resolveAppIcon(PackageManager pm, ApplicationInfo ai, ResolveInfo ri) {
        try {
            if (ai != null) {
                Drawable d = pm.getApplicationIcon(ai);
                if (d != null) return d;
            }
            Drawable d = ri.loadIcon(pm);
            if (d != null) return d;
        } catch (Throwable ignored) {}
        return getDrawable(R.drawable.ic_fl_cloud);
    }

    private void renderDrives(List<StorageVolumeInfo> drives) {
        listDrives.removeAllViews();
        if (drives == null || drives.isEmpty()) {
            tvDrivesHdr.setVisibility(View.GONE);
            listDrives.setVisibility(View.GONE);
            return;
        }
        tvDrivesHdr.setVisibility(View.VISIBLE);
        listDrives.setVisibility(View.VISIBLE);

        int accent = AccentPalette.getAccentColor(this);
        int onAccent = AccentPalette.getOnAccentColor(this);
        for (int i = 0; i < drives.size(); i++) {
            final StorageVolumeInfo vol = drives.get(i);
            LinearLayout row = buildRowContainer();

            FrameLayout badge = new FrameLayout(this);
            int bsz = ThemeHelper.dp(this, 44f);
            ImageView iv = new ImageView(this);
            int isz = ThemeHelper.dp(this, 22f);
            iv.setImageResource(R.drawable.ic_fl_folder);
            badge.addView(iv, new FrameLayout.LayoutParams(isz, isz, Gravity.CENTER));
            FileyThemeEngine.styleDualToneBadge(badge, iv, accent, onAccent, 14f, this);
            row.addView(badge, new LinearLayout.LayoutParams(bsz, bsz));

            String sub = vol.totalBytes > 0L
                    ? (FormatUtils.formatSize(vol.freeBytes) + " free of " + FormatUtils.formatSize(vol.totalBytes))
                    : "Removable drive";
            row.addView(buildTextColumn(vol.name, sub), textColumnLp());
            row.addView(buildChevron(), chevronLp());

            ThemeHelper.applyPressScale(row);
            row.setOnClickListener(v -> {
                Intent intent = new Intent(this, FolderActivity.class);
                intent.putExtra(FolderActivity.EXTRA_PATH, vol.rootPath);
                intent.putExtra(FolderActivity.EXTRA_TITLE, vol.name);
                startActivity(intent);
                if (!MotionSpec.isReducedMotion(this)) {
                    overridePendingTransition(R.anim.activity_open_enter, R.anim.activity_open_exit);
                }
            });

            listDrives.addView(row);
            if (i < drives.size() - 1) listDrives.addView(buildHairlineDivider());
        }
    }

    private void renderApps(List<StorageAppEntry> apps, int driveCount) {
        listApps.removeAllViews();
        int total = apps.size() + driveCount;
        if (total == 0) {
            tvCount.setText("No connected storage apps");
        } else {
            tvCount.setText(apps.size() + (apps.size() == 1 ? " storage app" : " storage apps")
                    + (driveCount > 0 ? (" \u00B7 " + driveCount + (driveCount == 1 ? " drive" : " drives")) : ""));
        }

        if (apps.isEmpty()) {
            tvAppsHdr.setVisibility(View.GONE);
            listApps.setVisibility(View.GONE);
            emptyCard.setVisibility(driveCount == 0 ? View.VISIBLE : View.GONE);
            return;
        }

        tvAppsHdr.setVisibility(View.VISIBLE);
        listApps.setVisibility(View.VISIBLE);
        emptyCard.setVisibility(View.GONE);

        int pillBg = getColor(R.color.fy_pill);
        int bsz = ThemeHelper.dp(this, 44f);
        int isz = ThemeHelper.dp(this, 28f);

        for (int i = 0; i < apps.size(); i++) {
            final StorageAppEntry entry = apps.get(i);
            LinearLayout row = buildRowContainer();

            FrameLayout iconBox = new FrameLayout(this);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(pillBg);
            bg.setCornerRadius(ThemeHelper.dp(this, 14f));
            iconBox.setBackground(bg);

            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if (entry.icon != null) {
                iv.setImageDrawable(entry.icon);
            } else {
                iv.setImageResource(R.drawable.ic_fl_cloud);
                iv.setColorFilter(getColor(R.color.text_primary));
            }
            iconBox.addView(iv, new FrameLayout.LayoutParams(isz, isz, Gravity.CENTER));
            row.addView(iconBox, new LinearLayout.LayoutParams(bsz, bsz));

            row.addView(buildTextColumn(entry.label, entry.subtitle), textColumnLp());
            row.addView(buildChevron(), chevronLp());

            ThemeHelper.applyPressScale(row);
            row.setOnClickListener(v -> launchStorageApp(entry));

            listApps.addView(row);
            if (i < apps.size() - 1) listApps.addView(buildHairlineDivider());
        }
    }

    private void launchStorageApp(StorageAppEntry entry) {
        if (entry == null || entry.packageName == null) return;
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(entry.packageName);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
                return;
            }
        } catch (Throwable ignored) {}

        // Fallback for provider-only apps with no launcher activity
        openSystemDocumentPicker();
    }

    private void openSystemDocumentPicker() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(this, "No document picker available", Toast.LENGTH_SHORT).show();
        }
    }

    private LinearLayout buildRowContainer() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setFocusable(true);
        int ph = ThemeHelper.dp(this, 10f);
        int pv = ThemeHelper.dp(this, 11f);
        row.setPadding(ph, pv, ph, pv);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private LinearLayout buildTextColumn(String title, String subtitle) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(getColor(R.color.text_primary));
        tvTitle.setTextSize(15f);
        tvTitle.setTypeface(getResources().getFont(R.font.exo2), Typeface.BOLD);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(tvTitle);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(this);
            tvSub.setText(subtitle);
            tvSub.setTextColor(getColor(R.color.text_secondary));
            tvSub.setTextSize(12.5f);
            tvSub.setTypeface(getResources().getFont(R.font.exo2));
            tvSub.setSingleLine(true);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = ThemeHelper.dp(this, 1f);
            col.addView(tvSub, slp);
        }
        return col;
    }

    private LinearLayout.LayoutParams textColumnLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginStart(ThemeHelper.dp(this, 14f));
        lp.setMarginEnd(ThemeHelper.dp(this, 8f));
        return lp;
    }

    private ImageView buildChevron() {
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_fl_right);
        iv.setColorFilter(getColor(R.color.text_tertiary));
        return iv;
    }

    private LinearLayout.LayoutParams chevronLp() {
        int sz = ThemeHelper.dp(this, 18f);
        return new LinearLayout.LayoutParams(sz, sz);
    }

    private View buildHairlineDivider() {
        View div = new View(this);
        boolean dark = ThemeHelper.isNightActive(this);
        div.setBackgroundColor(dark ? Color.argb(22, 255, 255, 255) : Color.argb(18, 0, 0, 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ThemeHelper.dp(this, 0.75f)));
        lp.setMarginStart(ThemeHelper.dp(this, 68f));
        lp.setMarginEnd(ThemeHelper.dp(this, 12f));
        div.setLayoutParams(lp);
        return div;
    }

    private void finishWithSlide() {
        finish();
        if (!MotionSpec.isReducedMotion(this)) {
            overridePendingTransition(R.anim.activity_close_enter, R.anim.activity_close_exit);
        }
    }

    @Override
    public void onBackPressed() {
        finishWithSlide();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }
}
