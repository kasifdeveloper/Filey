package com.filey.manager.ui;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.data.TrashStore;
import com.filey.manager.engine.CleanEngine;
import com.filey.manager.engine.StorageEngine;
import com.filey.manager.engine.ThumbnailLoader;
import com.filey.manager.model.FileItem;
import com.filey.manager.model.StorageVolumeInfo;
import com.filey.manager.ui.view.CleanCelebrationDialog;
import com.filey.manager.ui.view.JunkIllustrationView;
import com.filey.manager.ui.view.JunkRocketCleanDialog;
import com.filey.manager.ui.view.KoshDialog;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Flagship Clean Dashboard — Compact Google Files card proportions, crisp APK/ZIP/PDF/Media previews,
 * cached-first instant rendering, and native Android Storage Settings launch.
 */
public class CleanupActivity extends BaseFileyActivity {
    private static final int PREVIEW_SQUARE = 0;
    private static final int PREVIEW_PORTRAIT = 1;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private TextView tvUsedTitle, tvTrashSize, tvStatus;
    private ViewGroup barTrack;
    private View barFill, dotTrash;
    private LinearLayout cardsContainer;
    private View containerLoading;
    private com.filey.manager.ui.view.M3LoadingIndicatorView progressLoading;
    private com.filey.manager.ui.view.M3ExpressiveProgressView progressLinear;
    private String lastDashboardSig = "";
    private View ivRefreshIcon;
    private ValueAnimator refreshSpinAnim;
    private boolean scanInFlight = false;
    private final CleanEngine.ScanListener scanListener = new CleanEngine.ScanListener() {
        @Override
        public void onStage1Ready(CleanEngine.CleanReport partial) {
            if (isFinishing() || isDestroyed()) return;
            tvStatus.setVisibility(View.VISIBLE);
            renderDashboardIfChanged(partial);
            updateLoadingIndicators(false, scanInFlight && !partial.stage2Complete);
        }

        @Override
        public void onComplete(CleanEngine.CleanReport full) {
            scanInFlight = false;
            stopRefreshSpin();
            if (isFinishing() || isDestroyed()) return;
            tvStatus.setVisibility(View.VISIBLE);
            renderDashboardIfChanged(full);
            updateLoadingIndicators(false, false);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_cleanup);

        tvUsedTitle = findViewById(R.id.tv_cu_used_title);
        tvTrashSize = findViewById(R.id.tv_cu_trash_size);
        tvStatus = findViewById(R.id.tv_cu_status);
        barTrack = findViewById(R.id.bar_cu_track);
        barFill = findViewById(R.id.bar_cu_fill);
        dotTrash = findViewById(R.id.dot_cu_trash);
        cardsContainer = findViewById(R.id.container_cu_cards);
        containerLoading = findViewById(R.id.container_cu_loading);
        progressLoading = findViewById(R.id.progress_cu_loading);
        progressLinear = findViewById(R.id.progress_cu_linear);

        GradientDrawable fillBg = new GradientDrawable();
        fillBg.setColor(getColor(R.color.fy_hero_text));
        fillBg.setCornerRadius(ThemeHelper.dp(this, 5));
        barFill.setBackground(fillBg);

        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(getColor(R.color.text_tertiary));
        // Keep amber squircle badge from XML (Screen 13 parity)

        View btnBack = findViewById(R.id.btn_cu_back);
        View btnRefresh = findViewById(R.id.btn_cu_refresh);
        ivRefreshIcon = findViewById(R.id.iv_cu_refresh_icon);
        View btnStorageArrow = findViewById(R.id.btn_cu_storage_arrow);
        View cardStorage = findViewById(R.id.card_cu_storage);
        if (cardStorage != null) cardStorage.setBackground(com.filey.manager.util.FileyThemeEngine.rounded(this, AccentPalette.getHeroContainer(this), 34f));
        View rowTrash = findViewById(R.id.row_cu_trash);

        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnRefresh);
        ThemeHelper.applyPressScale(btnStorageArrow);

        btnBack.setOnClickListener(v -> finish());
        btnRefresh.setOnClickListener(v -> {
            startRefreshSpin();
            lastDashboardSig = "";
            tvStatus.setText("Refreshing\u2026");
            tvStatus.setVisibility(View.VISIBLE);
            io.execute(() -> {
                StorageEngine.invalidateStatsCache(this);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    loadStorageAndTrashHeader();
                    runScan(true, true);
                });
            });
        });
        View.OnClickListener openNativeStorageSettings = v -> openSystemStorageSettings();
        btnStorageArrow.setOnClickListener(openNativeStorageSettings);
        cardStorage.setOnClickListener(openNativeStorageSettings);
        rowTrash.setOnClickListener(v ->
                startActivity(new Intent(this, TrashActivity.class)));

        // Instant Frame-0 hydration from cached report (zero scanning banner jump!)
        CleanEngine.CleanReport cached = CleanEngine.getCachedReport();
        if (cached != null) {
            renderDashboardIfChanged(cached);
        }

        loadStorageAndTrashHeader();
        runScan(cached == null, cached == null);
    }

    private void updateLoadingIndicators(boolean showCentered, boolean showLinear) {
        if (progressLoading != null) progressLoading.refreshTheme(this);
        if (progressLinear != null) progressLinear.refreshTheme(this);
        if (containerLoading != null) {
            containerLoading.setVisibility(showCentered ? View.VISIBLE : View.GONE);
        }
        if (progressLinear != null) {
            if (showLinear && !showCentered) {
                progressLinear.setIndeterminate(true);
                progressLinear.setVisibility(View.VISIBLE);
            } else {
                progressLinear.setIndeterminate(false);
                progressLinear.setVisibility(View.GONE);
            }
        }
    }

    private void startRefreshSpin() {
        if (ivRefreshIcon == null || refreshSpinAnim != null) return;
        refreshSpinAnim = ValueAnimator.ofFloat(0f, 360f);
        refreshSpinAnim.setDuration(680L);
        refreshSpinAnim.setRepeatCount(ValueAnimator.INFINITE);
        refreshSpinAnim.setInterpolator(new LinearInterpolator());
        refreshSpinAnim.addUpdateListener(a -> {
            if (ivRefreshIcon != null) ivRefreshIcon.setRotation((float) a.getAnimatedValue());
        });
        refreshSpinAnim.start();
    }

    private void stopRefreshSpin() {
        if (refreshSpinAnim != null) {
            refreshSpinAnim.cancel();
            refreshSpinAnim = null;
        }
        if (ivRefreshIcon != null) {
            float cur = ivRefreshIcon.getRotation() % 360f;
            ivRefreshIcon.setRotation(cur);
            ivRefreshIcon.animate().rotation(cur == 0f ? 0f : 360f).setDuration(220L).start();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadStorageAndTrashHeader();
        CleanEngine.CleanReport cached = CleanEngine.getCachedReport();
        if (cached != null) {
            renderDashboardIfChanged(cached);
        }
    }

    /**
     * Opens Android's native Device Storage Settings (matching Google Files),
     * falling back gracefully to Filey's StorageAnalysisActivity if unavailable.
     */
    private void openSystemStorageSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
            return;
        } catch (Throwable ignored) {}
        try {
            startActivity(new Intent(Settings.ACTION_MEMORY_CARD_SETTINGS));
            return;
        } catch (Throwable ignored) {}
        try {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        } catch (Throwable ignored) {
            startActivity(new Intent(this, StorageAnalysisActivity.class));
        }
    }

    private void loadStorageAndTrashHeader() {
        io.execute(() -> {
            List<StorageVolumeInfo> vols = StorageEngine.getStorageVolumes(this);
            List<TrashStore.TrashItem> trash = TrashStore.get(this).listAll();
            long trashBytes = 0L;
            if (trash != null) {
                for (TrashStore.TrashItem t : trash) trashBytes += t.size;
            }
            final long finalTrash = trashBytes;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                tvTrashSize.setText(FormatUtils.formatSize(finalTrash) + " in Trash");
                if (vols != null && !vols.isEmpty()) {
                    StorageVolumeInfo v = vols.get(0);
                    tvUsedTitle.setText(FormatUtils.formatSize(v.usedBytes) + " of "
                            + FormatUtils.formatSize(v.totalBytes) + " used");
                    final float ratio = v.totalBytes > 0L
                            ? Math.max(0.03f, Math.min(1f, (float) v.usedBytes / (float) v.totalBytes))
                            : 0f;
                    barTrack.post(() -> {
                        int tw = barTrack.getWidth();
                        if (tw > 0) {
                            int targetW = Math.max(ThemeHelper.dp(this, 8), Math.round(tw * ratio));
                            ViewGroup.LayoutParams lp = barFill.getLayoutParams();
                            if (lp.width != targetW) {
                                if (MotionSpec.isReducedMotion(this)) {
                                    lp.width = targetW;
                                    barFill.setLayoutParams(lp);
                                } else {
                                    float startScale = Math.max(0.02f, Math.min(1f, (float) Math.max(0, lp.width) / (float) targetW));
                                    lp.width = targetW;
                                    barFill.setLayoutParams(lp);
                                    barFill.setPivotX(0f);
                                    barFill.setScaleX(startScale);
                                    barFill.animate().cancel();
                                    barFill.animate()
                                            .scaleX(1f)
                                            .setDuration(480L)
                                            .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                                            .start();
                                }
                            }
                        }
                    });
                }
            });
        });
    }

    private void runScan(boolean force, boolean showQuietIndicator) {
        if (scanInFlight && !force) return;
        CleanEngine.CleanReport cached = CleanEngine.getCachedReport();
        if (!force && cached != null && cached.stage2Complete) {
            tvStatus.setVisibility(View.VISIBLE);
            renderDashboardIfChanged(cached);
            return;
        }
        scanInFlight = true;
        startRefreshSpin();
        boolean emptyState = (cached == null && cardsContainer.getChildCount() == 0);
        if (emptyState) {
            tvStatus.setText("Scanning\u2026");
            tvStatus.setVisibility(View.VISIBLE);
            updateLoadingIndicators(true, false);
        } else {
            updateLoadingIndicators(false, true);
        }
        CleanEngine.scanAsync(this, force, scanListener);
    }

    private void renderDashboardIfChanged(CleanEngine.CleanReport rep) {
        if (rep == null) return;
        String sig = rep.totalJunkBytes() + "|" + rep.duplicates.size() + "|" + rep.oldScreenshots.size()
                + "|" + rep.blurryPhotos.size() + "|" + rep.largeFiles.size() + "|" + rep.unusedApps.size()
                + "|" + rep.downloadedFiles.size() + "|" + rep.whatsappClutter.size() + "|" + rep.memesMedia.size() + "|" + rep.emptyFolders.size();
        if (sig.equals(lastDashboardSig) && cardsContainer.getChildCount() > 0) return;
        lastDashboardSig = sig;
        renderDashboard(rep);
    }

    private void renderDashboard(CleanEngine.CleanReport rep) {
        if (tvStatus != null) {
            long rec = rep.totalRecoverableBytes();
            tvStatus.setVisibility(View.VISIBLE);
            tvStatus.setText(rec > 0L ? FormatUtils.formatSize(rec) : "All clean");
        }
        cardsContainer.removeAllViews();
        int cardsAdded = 0;

        // 1. Junk Files Hero Card
        long junkTotal = rep.totalJunkBytes();
        if (junkTotal > 0L || !rep.junkItems.isEmpty()) {
            addJunkHeroCard(junkTotal, rep.junkItems.size());
            cardsAdded++;
        }

        // 2. Delete duplicates Card
        if (!rep.duplicates.isEmpty()) {
            addFilePreviewCard(
                    "Delete duplicates",
                    FormatUtils.formatSize(rep.duplicatesBytes) + ", " + countLabel(rep.duplicates.size(), "file"),
                    "Select files",
                    rep.duplicates,
                    PREVIEW_SQUARE,
                    () -> openReview(CleanEngine.TYPE_DUPLICATES, "Duplicates"));
            cardsAdded++;
        }

        // 3. Delete old screenshots Card (4 portrait previews)
        if (!rep.oldScreenshots.isEmpty()) {
            addFilePreviewCard(
                    "Delete old screenshots",
                    FormatUtils.formatSize(rep.screenshotsBytes) + ", " + countLabel(rep.oldScreenshots.size(), "file"),
                    "Select files",
                    rep.oldScreenshots,
                    PREVIEW_PORTRAIT,
                    () -> openReview(CleanEngine.TYPE_SCREENSHOTS, "Old screenshots"));
            cardsAdded++;
        }

        // 4. Delete blurry photos Card
        if (!rep.blurryPhotos.isEmpty()) {
            addFilePreviewCard(
                    "Delete blurry photos",
                    FormatUtils.formatSize(rep.blurryBytes) + ", " + countLabel(rep.blurryPhotos.size(), "file"),
                    "Select files",
                    rep.blurryPhotos,
                    PREVIEW_SQUARE,
                    () -> openReview(CleanEngine.TYPE_BLURRY, "Blurry photos"));
            cardsAdded++;
        }

        // 5. Delete large files Card
        if (!rep.largeFiles.isEmpty()) {
            addFilePreviewCard(
                    "Delete large files",
                    FormatUtils.formatSize(rep.largeBytes) + ", " + countLabel(rep.largeFiles.size(), "file"),
                    "Select files",
                    rep.largeFiles,
                    PREVIEW_SQUARE,
                    () -> openReview(CleanEngine.TYPE_LARGE, "Large files"));
            cardsAdded++;
        }

        // 6. Delete unused apps Card (4 circular real app icons)
        if (!rep.unusedApps.isEmpty()) {
            addUnusedAppsCard(rep.unusedApps, rep.unusedAppsBytes);
            cardsAdded++;
        }

        // 7. Delete downloaded files Card
        if (!rep.downloadedFiles.isEmpty()) {
            addFilePreviewCard(
                    "Delete downloaded files",
                    FormatUtils.formatSize(rep.downloadsBytes) + ", " + countLabel(rep.downloadedFiles.size(), "file"),
                    "Select files",
                    rep.downloadedFiles,
                    PREVIEW_SQUARE,
                    () -> openReview(CleanEngine.TYPE_DOWNLOADS, "Downloaded files"));
            cardsAdded++;
        }

        // 8. WhatsApp & Telegram Sent Clutter (when present)
        if (!rep.whatsappClutter.isEmpty()) {
            addFilePreviewCard(
                    "Clean WhatsApp & Telegram",
                    FormatUtils.formatSize(rep.whatsappBytes) + ", " + countLabel(rep.whatsappClutter.size(), "file"),
                    "Select files",
                    rep.whatsappClutter,
                    PREVIEW_SQUARE,
                    () -> openReview(CleanEngine.TYPE_WHATSAPP, "WhatsApp & Telegram"));
            cardsAdded++;
        }

        if (!rep.memesMedia.isEmpty()) {
            addFilePreviewCard(
                    "Delete memes & forwarded",
                    FormatUtils.formatSize(rep.memesBytes) + ", " + countLabel(rep.memesMedia.size(), "file"),
                    "Select files",
                    rep.memesMedia,
                    PREVIEW_SQUARE,
                    () -> openReview(CleanEngine.TYPE_MEMES, "Memes & forwarded"));
            cardsAdded++;
        }

        if (!rep.emptyFolders.isEmpty()) {
            addFilePreviewCard(
                    "Remove empty folders",
                    countLabel(rep.emptyFolders.size(), "folder"),
                    "Select folders",
                    rep.emptyFolders,
                    PREVIEW_SQUARE,
                    () -> openReview(CleanEngine.TYPE_EMPTY_FOLDERS, "Empty folders"));
            cardsAdded++;
        }

        addAllCleanFooter(cardsAdded == 0);
    }

    private void addJunkHeroCard(long junkTotalBytes, int itemCount) {
        LinearLayout card = makeCleanCardContainer();
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badge = new FrameLayout(this);
        GradientDrawable badgeBg = new GradientDrawable();
        boolean isNightJunk = ThemeHelper.isNightActive(this);
        badgeBg.setColor(getColor(R.color.fy_badge_green_bg));
        badgeBg.setCornerRadius(ThemeHelper.dp(this, 14));
        badge.setBackground(badgeBg);
        ImageView ivIcon = new ImageView(this);
        ivIcon.setImageResource(R.drawable.ic_fl_clean_solid);
        ivIcon.setColorFilter(getColor(R.color.fy_badge_green_fg));
        badge.addView(ivIcon, new FrameLayout.LayoutParams(
                ThemeHelper.dp(this, 22), ThemeHelper.dp(this, 22), Gravity.CENTER));
        header.addView(badge, new LinearLayout.LayoutParams(
                ThemeHelper.dp(this, 46), ThemeHelper.dp(this, 46)));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMarginStart(ThemeHelper.dp(this, 12));
        tlp.setMarginEnd(ThemeHelper.dp(this, 8));

        TextView tvTitle = new TextView(this);
        tvTitle.setText("Junk files");
        tvTitle.setTextColor(getColor(R.color.text_primary));
        tvTitle.setTextSize(16f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        textCol.addView(tvTitle);

        TextView tvSub = new TextView(this);
        String sub = junkTotalBytes > 0L
                ? FormatUtils.formatSize(junkTotalBytes)
                : (countLabel(itemCount, "item") + " ready to clean");
        tvSub.setText(sub);
        tvSub.setTextColor(getColor(R.color.text_secondary));
        tvSub.setTextSize(12.5f);
        textCol.addView(tvSub);
        header.addView(textCol, tlp);

        int accent = AccentPalette.getAccentColor(this);
        int onAccent = AccentPalette.getOnAccentColor(this);
        TextView btnClean = new TextView(this);
        btnClean.setTextColor(onAccent);
        btnClean.setTextSize(13.5f);
        btnClean.setTypeface(Typeface.DEFAULT_BOLD);
        btnClean.setGravity(Gravity.CENTER);
        ThemeHelper.setCenteredIconText(btnClean, R.drawable.ic_lu_sparkles, onAccent, "Clean", 16, 6);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(accent);
        btnBg.setCornerRadius(ThemeHelper.dp(this, 22));
        btnClean.setBackground(btnBg);
        btnClean.setPadding(ThemeHelper.dp(this, 16), 0, ThemeHelper.dp(this, 16), 0);
        ThemeHelper.applyPressScale(btnClean);
        btnClean.setOnClickListener(v -> confirmAndCleanJunk(junkTotalBytes));
        header.addView(btnClean, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ThemeHelper.dp(this, 40)));

        card.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.setOnClickListener(v -> confirmAndCleanJunk(junkTotalBytes));
        cardsContainer.addView(card);
    }

    private void confirmAndCleanJunk(long estimatedBytes) {
        KoshDialog.confirm(this, R.drawable.ic_fl_clean, false,
                "Clean junk files?",
                "Safely remove " + FormatUtils.formatSize(estimatedBytes)
                        + " of temporary files, empty folders, and thumbnail cache.",
                "Clean",
                () -> {
                    JunkRocketCleanDialog rocket = JunkRocketCleanDialog.show(this, estimatedBytes);
                    io.execute(() -> {
                        long freed = CleanEngine.cleanJunkWithProgress(this,
                                (done, total, curFreed, name) -> {
                                    if (rocket != null) rocket.onProgress(done, total, curFreed, name);
                                });
                        if (rocket != null) {
                            rocket.launchAndDismiss(freed, () -> {
                                if (isFinishing() || isDestroyed()) return;
                                onJunkCleaned(freed);
                            });
                        } else {
                            runOnUiThread(() -> {
                                if (isFinishing() || isDestroyed()) return;
                                onJunkCleaned(freed);
                            });
                        }
                    });
                });
    }

    protected void onJunkCleaned(long freedBytes) {
        CleanCelebrationDialog.show(this, freedBytes, () -> {
            if (isFinishing() || isDestroyed()) return;
            loadStorageAndTrashHeader();
            CleanEngine.CleanReport rep = CleanEngine.getCachedReport();
            if (rep != null) {
                lastDashboardSig = "";
                renderDashboardIfChanged(rep);
            }
        });
    }

    private void addFilePreviewCard(String title, String subtitle, String ctaLabel,
                                    List<FileItem> items, int previewStyle, Runnable onCta) {
        LinearLayout card = makeCleanCardContainer();
        String lowerT = title != null ? title.toLowerCase(Locale.US) : "";
        int badgeColor;
        int iconRes;
        String cleanTitle = title != null ? title.replace("Delete ", "").replace("Remove ", "") : "";
        if (!cleanTitle.isEmpty()) {
            cleanTitle = Character.toUpperCase(cleanTitle.charAt(0)) + cleanTitle.substring(1);
        }
        if (lowerT.contains("screenshot") || lowerT.contains("meme") || lowerT.contains("blurry") || lowerT.contains("photo")) {
            boolean isNightCat = ThemeHelper.isNightActive(this);
            badgeColor = getColor(R.color.fy_badge_red_bg);
            iconRes = R.drawable.ic_fl_image;
        } else if (lowerT.contains("empty") || lowerT.contains("folder")) {
            badgeColor = AccentPalette.getSoftBg(this);
            iconRes = R.drawable.ic_fl_folder;
        } else {
            badgeColor = getColor(R.color.fy_badge_blue_bg);
            iconRes = R.drawable.ic_fl_doc;
        }
        String cleanSub = subtitle != null ? subtitle.replace(", ", " \u00B7 ") : "";
        card.addView(buildCleanCardHeader(badgeColor, iconRes, cleanTitle, cleanSub, "Review", onCta));

        int count = Math.min(4, items.size());
        int gap = ThemeHelper.dp(this, 7);
        int corner = ThemeHelper.dp(this, 14);
        int tileH = ThemeHelper.dp(this, 78);

        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 4; i++) {
            if (i < count) {
                View tile = buildFilePreviewTile(items.get(i), corner);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, tileH, 1f);
                if (i < 3) lp.rightMargin = gap;
                strip.addView(tile, lp);
            } else {
                View spacer = new View(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, tileH, 1f);
                if (i < 3) lp.rightMargin = gap;
                strip.addView(spacer, lp);
            }
        }
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = ThemeHelper.dp(this, 12);
        card.addView(strip, slp);
        card.setOnClickListener(v -> onCta.run());
        cardsContainer.addView(card);
    }

    private LinearLayout buildCleanCardHeader(int badgeColor, int iconRes, String title, String subtitle,
                                              String pillLabel, Runnable onCta) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badge = new FrameLayout(this);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(badgeColor);
        badgeBg.setCornerRadius(ThemeHelper.dp(this, 14));
        badge.setBackground(badgeBg);
        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        boolean isNightHdr = ThemeHelper.isNightActive(this);
        iv.setColorFilter(iconRes == R.drawable.ic_fl_folder ? AccentPalette.getAccentColor(this) : getColor(iconRes == R.drawable.ic_fl_image ? R.color.fy_badge_red_fg : (iconRes == R.drawable.ic_fl_apps ? R.color.fy_badge_purple_fg : R.color.fy_badge_blue_fg)));
        badge.addView(iv, new FrameLayout.LayoutParams(
                ThemeHelper.dp(this, 22), ThemeHelper.dp(this, 22), Gravity.CENTER));
        header.addView(badge, new LinearLayout.LayoutParams(
                ThemeHelper.dp(this, 46), ThemeHelper.dp(this, 46)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.setMarginStart(ThemeHelper.dp(this, 12));
        clp.setMarginEnd(ThemeHelper.dp(this, 8));

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(getColor(R.color.text_primary));
        tvT.setTextSize(16f);
        tvT.setTypeface(Typeface.DEFAULT_BOLD);
        tvT.setSingleLine(true);
        tvT.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(tvT);

        TextView tvS = new TextView(this);
        tvS.setText(subtitle);
        tvS.setTextColor(getColor(R.color.text_secondary));
        tvS.setTextSize(12.5f);
        tvS.setSingleLine(true);
        col.addView(tvS);
        header.addView(col, clp);

        TextView btn = new TextView(this);
        btn.setText(pillLabel);
        btn.setTextColor(ThemeHelper.isNightActive(this) ? AccentPalette.getHeroSubText(this) : AccentPalette.getAccentColor(this));
        btn.setTextSize(13.5f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        GradientDrawable pBg = new GradientDrawable();
        pBg.setColor(ThemeHelper.isNightActive(this) ? AccentPalette.getHeroContainer(this) : AccentPalette.getSoftBg(this));
        pBg.setCornerRadius(ThemeHelper.dp(this, 22));
        btn.setBackground(pBg);
        btn.setPadding(ThemeHelper.dp(this, 18), 0, ThemeHelper.dp(this, 18), 0);
        ThemeHelper.applyPressScale(btn);
        btn.setOnClickListener(v -> onCta.run());
        header.addView(btn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ThemeHelper.dp(this, 40)));
        return header;
    }

    private View buildFilePreviewTile(FileItem item, int cornerPx) {
        FrameLayout tile = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(getColor(R.color.bg_card_elevated));
        bg.setCornerRadius(cornerPx);
        bg.setStroke(ThemeHelper.dp(this, 1), getColor(R.color.surface_rim));
        tile.setBackground(bg);
        tile.setClipToOutline(true);
        tile.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cornerPx);
            }
        });

        String lower = item.name != null ? item.name.toLowerCase(Locale.US) : "";
        boolean isMedia = item.isImage() || item.isVideo();

        if (isMedia) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ThumbnailLoader.load(this, item, iv, R.drawable.ic_fl_image);

            if (item.isVideo()) {
                ImageView play = new ImageView(this);
                play.setImageResource(R.drawable.ic_fl_play);
                play.setColorFilter(Color.WHITE);
                GradientDrawable pbg = new GradientDrawable();
                pbg.setShape(GradientDrawable.OVAL);
                pbg.setColor(0x88000000);
                play.setBackground(pbg);
                int pp = ThemeHelper.dp(this, 5);
                play.setPadding(pp, pp, pp, pp);
                int psz = ThemeHelper.dp(this, 22);
                tile.addView(play, new FrameLayout.LayoutParams(psz, psz, Gravity.CENTER));
            }
        } else if (lower.endsWith(".pdf")) {
            // Live PDF Page-1 preview with crisp red PDF fallback badge
            TextView badge = new TextView(this);
            badge.setText("PDF");
            badge.setTextColor(Color.WHITE);
            badge.setTextSize(10.5f);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setGravity(Gravity.CENTER);
            GradientDrawable pbg = new GradientDrawable();
            pbg.setColor(AccentPalette.getAccentColor(this));
            pbg.setCornerRadius(ThemeHelper.dp(this, 5));
            badge.setBackground(pbg);
            tile.addView(badge, new FrameLayout.LayoutParams(
                    ThemeHelper.dp(this, 34), ThemeHelper.dp(this, 22), Gravity.CENTER));

            ImageView ivPdf = new ImageView(this);
            ivPdf.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ivPdf.setVisibility(View.GONE);
            tile.addView(ivPdf, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ThumbnailLoader.load(item.path, "application/pdf", ivPdf, null);
        } else if (lower.endsWith(".apk")) {
            // Real full-color APK icon (NO colorFilter so icon never renders as a solid block!)
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int pad = ThemeHelper.dp(this, 12);
            iv.setPadding(pad, pad, pad, pad);
            iv.setImageResource(R.drawable.ic_fl_apk);
            tile.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ThumbnailLoader.load(this, item, iv, R.drawable.ic_fl_apk);
        } else {
            // Rich icon + crisp extension micro-label for ZIP/RAR/MP3/DOC/XLS/TXT
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER);

            ImageView iv = new ImageView(this);
            int iconRes;
            int tint;
            if (lower.endsWith(".zip") || lower.endsWith(".rar") || lower.endsWith(".7z")
                    || lower.endsWith(".tar") || lower.endsWith(".gz")) {
                iconRes = R.drawable.ic_fl_zip;
                tint = getColor(R.color.kosh_brass);
            } else if (item.isAudio()) {
                iconRes = R.drawable.ic_fl_music;
                tint = AccentPalette.getAccentColor(this);
            } else if (item.isDirectory) {
                iconRes = R.drawable.ic_fl_folder;
                tint = AccentPalette.getAccentColor(this);
            } else {
                iconRes = R.drawable.ic_fl_doc;
                tint = getColor(R.color.kosh_slate);
            }
            iv.setImageResource(iconRes);
            iv.setColorFilter(tint);
            int sz = ThemeHelper.dp(this, 22);
            col.addView(iv, new LinearLayout.LayoutParams(sz, sz));

            String ext = extractShortExt(lower);
            if (!ext.isEmpty()) {
                TextView tvExt = new TextView(this);
                tvExt.setText(ext);
                tvExt.setTextColor(getColor(R.color.text_tertiary));
                tvExt.setTextSize(9.5f);
                tvExt.setTypeface(Typeface.DEFAULT_BOLD);
                LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                elp.topMargin = ThemeHelper.dp(this, 3);
                col.addView(tvExt, elp);
            }
            tile.addView(col, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        return tile;
    }

    private static String extractShortExt(String lowerName) {
        if (lowerName == null) return "";
        int dot = lowerName.lastIndexOf('.');
        if (dot < 0 || dot == lowerName.length() - 1) return "";
        String ext = lowerName.substring(dot + 1).toUpperCase(Locale.US);
        return ext.length() > 4 ? ext.substring(0, 4) : ext;
    }

    private void addUnusedAppsCard(List<CleanEngine.UnusedAppEntry> apps, long totalBytes) {
        LinearLayout card = makeCleanCardContainer();
        Runnable openApps = () -> openReview(CleanEngine.TYPE_UNUSED_APPS, "Unused apps");
        card.addView(buildCleanCardHeader(
                getColor(R.color.fy_badge_purple_bg), R.drawable.ic_fl_apps,
                "Unused apps",
                FormatUtils.formatSize(totalBytes) + " \u00B7 " + countLabel(apps.size(), "app"),
                "Review", openApps));

        PackageManager pm = getPackageManager();
        int count = Math.min(4, apps.size());
        int gap = ThemeHelper.dp(this, 8);
        int circleSz = ThemeHelper.dp(this, 52);

        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < 4; i++) {
            FrameLayout slot = new FrameLayout(this);
            if (i < count) {
                CleanEngine.UnusedAppEntry app = apps.get(i);
                FrameLayout circle = new FrameLayout(this);
                circle.setClipToOutline(true);
                circle.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        outline.setOval(0, 0, view.getWidth(), view.getHeight());
                    }
                });
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                try {
                    Drawable icon = pm.getApplicationIcon(app.packageName);
                    iv.setImageDrawable(icon);
                } catch (Throwable ignored) {
                    iv.setImageResource(R.drawable.ic_fl_apk);
                    iv.setColorFilter(AccentPalette.getAccentColor(this));
                }
                circle.addView(iv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                slot.addView(circle, new FrameLayout.LayoutParams(circleSz, circleSz, Gravity.CENTER));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, circleSz + ThemeHelper.dp(this, 4), 1f);
            if (i < 3) lp.rightMargin = gap;
            strip.addView(slot, lp);
        }
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = ThemeHelper.dp(this, 12);
        card.addView(strip, slp);
        card.setOnClickListener(v -> openApps.run());
        cardsContainer.addView(card);
    }

    private void addCardTextAndCta(LinearLayout card, String title, String subtitle, String ctaLabel, Runnable onCta) {
        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(getColor(R.color.text_primary));
        tvTitle.setTextSize(16.5f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = ThemeHelper.dp(this, 10);
        card.addView(tvTitle, tlp);

        TextView tvSub = new TextView(this);
        tvSub.setText(subtitle);
        tvSub.setTextColor(getColor(R.color.text_secondary));
        tvSub.setTextSize(12.5f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = ThemeHelper.dp(this, 2);
        card.addView(tvSub, slp);

        LinearLayout ctaRow = new LinearLayout(this);
        ctaRow.setGravity(Gravity.END);
        LinearLayout.LayoutParams crp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crp.topMargin = ThemeHelper.dp(this, 12);

        TextView btn = new TextView(this);
        btn.setText(ctaLabel);
        btn.setTextColor(getColor(R.color.text_primary));
        btn.setTextSize(13f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(ThemeHelper.dp(this, 16), ThemeHelper.dp(this, 8),
                ThemeHelper.dp(this, 16), ThemeHelper.dp(this, 8));

        GradientDrawable outlineBg = new GradientDrawable();
        outlineBg.setColor(Color.TRANSPARENT);
        outlineBg.setCornerRadius(ThemeHelper.dp(this, 18));
        outlineBg.setStroke(ThemeHelper.dp(this, 1), getColor(R.color.surface_rim_strong));
        btn.setBackground(outlineBg);
        btn.setOnClickListener(v -> onCta.run());

        ctaRow.addView(btn);
        card.addView(ctaRow, crp);
        card.setOnClickListener(v -> onCta.run());
    }

    private void addAllCleanFooter(boolean completelyClean) {
        if (!completelyClean) return;
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        footer.setPadding(0, ThemeHelper.dp(this, completelyClean ? 42 : 14), 0, ThemeHelper.dp(this, 12));

        FrameLayout badge = new FrameLayout(this);
        badge.setBackgroundResource(R.drawable.bg_fy_icon_badge_14);
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_fl_clean);
        ThemeHelper.tintBadge(badge, iv, AccentPalette.getAccentColor(this), this);
        badge.addView(iv, new FrameLayout.LayoutParams(ThemeHelper.dp(this, 20), ThemeHelper.dp(this, 20), Gravity.CENTER));
        footer.addView(badge, new LinearLayout.LayoutParams(ThemeHelper.dp(this, 42), ThemeHelper.dp(this, 42)));



        cardsContainer.addView(footer);
    }

    private LinearLayout makeCleanCardContainer() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_fy_card_28);
        int padH = ThemeHelper.dp(this, 14);
        card.setPadding(padH, padH, padH, ThemeHelper.dp(this, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ThemeHelper.dp(this, 10);
        card.setLayoutParams(lp);
        return card;
    }

    private void openReview(String type, String title) {
        Intent i = new Intent(this, CleanReviewActivity.class);
        i.putExtra(CleanReviewActivity.EXTRA_TYPE, type);
        i.putExtra(CleanReviewActivity.EXTRA_TITLE, title);
        startActivity(i);
    }

    private static String countLabel(int n, String singular) {
        return n + " " + (n == 1 ? singular : singular + "s");
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        CleanEngine.removeListener(scanListener);
        io.shutdownNow();
    }
}
