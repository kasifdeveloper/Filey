package com.filey.manager.ui;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.LayoutInflater;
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
 * In-Window Single-Activity Clean Dashboard Controller (Google Files Architecture).
 * Runs inside MainActivity's Window with zero Activity launch/destroy or GPU Surface rebuild.
 */
public final class CleanPaneController {
    private static final int PREVIEW_SQUARE = 0;
    private static final int PREVIEW_PORTRAIT = 1;

    private final Activity activity;
    private final Runnable onBack;
    private final Runnable onOpenStorage;
    public interface OnOpenReviewListener {
        void onOpenReview(String type, String title);
    }

    private Runnable onOpenTrash;
    private Runnable onDataMutated;
    private OnOpenReviewListener onOpenReview;
    private final View rootView;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private final TextView tvUsedTitle, tvTrashSize, tvStatus;
    private final ViewGroup barTrack;
    private final View barFill, dotTrash;
    private final LinearLayout cardsContainer;
    private final View containerLoading;
    private final com.filey.manager.ui.view.M3LoadingIndicatorView progressLoading;
    private final com.filey.manager.ui.view.M3ExpressiveProgressView progressLinear;
    private View btnRefresh;
    private View ivRefreshIcon;
    private ValueAnimator refreshSpinAnim;
    private String lastDashboardSig = "";
    private boolean scanInFlight = false;
    private boolean destroyed = false;

    private final CleanEngine.ScanListener scanListener = new CleanEngine.ScanListener() {
        @Override
        public void onStage1Ready(CleanEngine.CleanReport partial) {
            if (destroyed || activity.isFinishing() || activity.isDestroyed()) return;
            tvStatus.setVisibility(View.VISIBLE);
            renderDashboardIfChanged(partial);
            updateLoadingIndicators(false, scanInFlight && !partial.stage2Complete);
        }

        @Override
        public void onComplete(CleanEngine.CleanReport full) {
            scanInFlight = false;
            stopRefreshSpin();
            if (destroyed || activity.isFinishing() || activity.isDestroyed()) return;
            tvStatus.setVisibility(View.VISIBLE);
            renderDashboardIfChanged(full);
            updateLoadingIndicators(false, false);
        }
    };

    public CleanPaneController(Activity activity, ViewGroup parent, Runnable onBack, Runnable onOpenStorage) {
        this.activity = activity;
        this.onBack = onBack;
        this.onOpenStorage = onOpenStorage;

        this.rootView = LayoutInflater.from(activity).inflate(R.layout.activity_cleanup, parent, false);
        AccentPalette.applyToTree(rootView);
        this.rootView.setFitsSystemWindows(false);
        this.rootView.setClickable(true);

        tvUsedTitle = rootView.findViewById(R.id.tv_cu_used_title);
        tvTrashSize = rootView.findViewById(R.id.tv_cu_trash_size);
        tvStatus = rootView.findViewById(R.id.tv_cu_status);
        barTrack = rootView.findViewById(R.id.bar_cu_track);
        barFill = rootView.findViewById(R.id.bar_cu_fill);
        dotTrash = rootView.findViewById(R.id.dot_cu_trash);
        cardsContainer = rootView.findViewById(R.id.container_cu_cards);
        containerLoading = rootView.findViewById(R.id.container_cu_loading);
        progressLoading = rootView.findViewById(R.id.progress_cu_loading);
        progressLinear = rootView.findViewById(R.id.progress_cu_linear);

        applyAccents();

        View btnBack = rootView.findViewById(R.id.btn_cu_back);
        btnRefresh = rootView.findViewById(R.id.btn_cu_refresh);
        ivRefreshIcon = rootView.findViewById(R.id.iv_cu_refresh_icon);
        View btnStorageArrow = rootView.findViewById(R.id.btn_cu_storage_arrow);
        View cardStorage = rootView.findViewById(R.id.card_cu_storage);
        if (cardStorage != null) cardStorage.setBackground(com.filey.manager.util.FileyThemeEngine.rounded(activity, AccentPalette.getHeroContainer(activity), 34f));
        View rowTrash = rootView.findViewById(R.id.row_cu_trash);

        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnRefresh);
        ThemeHelper.applyPressScale(btnStorageArrow);

        btnBack.setOnClickListener(v -> { if (this.onBack != null) this.onBack.run(); });
        btnRefresh.setOnClickListener(v -> onRefreshClicked());
        View.OnClickListener openNativeStorageSettings = v -> openSystemStorageSettings();
        btnStorageArrow.setOnClickListener(openNativeStorageSettings);
        cardStorage.setOnClickListener(openNativeStorageSettings);
        rowTrash.setOnClickListener(v -> {
            if (onOpenTrash != null) onOpenTrash.run();
            else activity.startActivity(new Intent(activity, TrashActivity.class));
        });
    }

    public void setOnOpenTrash(Runnable onOpenTrash) {
        this.onOpenTrash = onOpenTrash;
    }

    public void setOnDataMutated(Runnable onDataMutated) {
        this.onDataMutated = onDataMutated;
    }

    public void setOnOpenReview(OnOpenReviewListener onOpenReview) {
        this.onOpenReview = onOpenReview;
    }

    public View getView() {
        return rootView;
    }

    public void onShow() {
        applyAccents();
        CleanEngine.CleanReport cached = CleanEngine.getCachedReport();
        if (cached == null) {
            cached = CleanEngine.loadDiskSnapshotIfFresh(activity);
        }
        if (cached != null) {
            tvStatus.setVisibility(View.VISIBLE);
            renderDashboardIfChanged(cached);
        }
        prewarmSystemStorageIntent();
        loadStorageAndTrashHeader();
        runScan(false, cached == null);
    }

    public void onHostResume() {
        loadStorageAndTrashHeader();
        CleanEngine.CleanReport cached = CleanEngine.getCachedReport();
        if (cached != null) {
            renderDashboardIfChanged(cached);
        } else {
            if (onDataMutated != null) onDataMutated.run();
            runScan(false, false);
        }
    }

    private void onRefreshClicked() {
        if (destroyed) return;
        startRefreshSpin();
        lastDashboardSig = "";
        tvStatus.setText("Refreshing\u2026");
        tvStatus.setVisibility(View.VISIBLE);
        io.execute(() -> {
            StorageEngine.invalidateStatsCache(activity);
            activity.runOnUiThread(() -> {
                if (destroyed || activity.isFinishing() || activity.isDestroyed()) return;
                loadStorageAndTrashHeader();
                runScan(true, true);
            });
        });
    }

    private void startRefreshSpin() {
        View target = ivRefreshIcon != null ? ivRefreshIcon : btnRefresh;
        if (target == null) return;
        if (refreshSpinAnim != null) return;
        refreshSpinAnim = ValueAnimator.ofFloat(0f, 360f);
        refreshSpinAnim.setDuration(680L);
        refreshSpinAnim.setRepeatCount(ValueAnimator.INFINITE);
        refreshSpinAnim.setInterpolator(new LinearInterpolator());
        refreshSpinAnim.addUpdateListener(a -> target.setRotation((float) a.getAnimatedValue()));
        refreshSpinAnim.start();
    }

    private void stopRefreshSpin() {
        if (refreshSpinAnim != null) {
            refreshSpinAnim.cancel();
            refreshSpinAnim = null;
        }
        View target = ivRefreshIcon != null ? ivRefreshIcon : btnRefresh;
        if (target != null) {
            float cur = target.getRotation() % 360f;
            target.setRotation(cur);
            target.animate().rotation(cur == 0f ? 0f : 360f).setDuration(220L).start();
        }
    }

    public void destroy() {
        destroyed = true;
        stopRefreshSpin();
        CleanEngine.removeListener(scanListener);
        io.shutdownNow();
    }

    private void updateLoadingIndicators(boolean showCentered, boolean showLinear) {
        if (progressLoading != null) progressLoading.refreshTheme(activity);
        if (progressLinear != null) progressLinear.refreshTheme(activity);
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

    private void applyAccents() {
        if (progressLoading != null) progressLoading.refreshTheme(activity);
        if (progressLinear != null) progressLinear.refreshTheme(activity);
        GradientDrawable fillBg = new GradientDrawable();
        fillBg.setColor(activity.getColor(R.color.fy_hero_text));
        fillBg.setCornerRadius(ThemeHelper.dp(activity, 5));
        barFill.setBackground(fillBg);

        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(activity.getColor(R.color.text_tertiary));
        // Keep amber squircle badge from XML (Screen 13 parity)
    }

    private volatile Intent cachedSystemStorageIntent;

    private void prewarmSystemStorageIntent() {
        if (cachedSystemStorageIntent != null) return;
        io.execute(() -> {
            try {
                android.content.pm.PackageManager pm = activity.getPackageManager();
                String[] actions = {
                        Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
                        Settings.ACTION_MEMORY_CARD_SETTINGS,
                        Settings.ACTION_SETTINGS
                };
                for (String action : actions) {
                    Intent probe = new Intent(action);
                    android.content.pm.ResolveInfo ri = pm.resolveActivity(probe, 0);
                    if (ri != null && ri.activityInfo != null) {
                        probe.setClassName(ri.activityInfo.packageName, ri.activityInfo.name);
                        probe.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        cachedSystemStorageIntent = probe;
                        return;
                    }
                }
            } catch (Throwable ignored) {}
        });
    }

    private void openSystemStorageSettings() {
        Intent prewarmed = cachedSystemStorageIntent;
        if (prewarmed != null) {
            try {
                activity.startActivity(prewarmed);
                return;
            } catch (Throwable ignored) {
                cachedSystemStorageIntent = null;
            }
        }
        try {
            Intent i = new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            activity.startActivity(i);
            return;
        } catch (Throwable ignored) {}
        try {
            Intent i = new Intent(Settings.ACTION_MEMORY_CARD_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            activity.startActivity(i);
            return;
        } catch (Throwable ignored) {}
        try {
            Intent i = new Intent(Settings.ACTION_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(i);
        } catch (Throwable ignored) {}
    }

    private void loadStorageAndTrashHeader() {
        if (destroyed) return;
        io.execute(() -> {
            List<StorageVolumeInfo> vols = StorageEngine.getStorageVolumes(activity);
            List<TrashStore.TrashItem> trash = TrashStore.get(activity).listAll();
            long trashBytes = 0L;
            if (trash != null) {
                for (TrashStore.TrashItem t : trash) trashBytes += t.size;
            }
            final long finalTrash = trashBytes;
            activity.runOnUiThread(() -> {
                if (destroyed || activity.isFinishing() || activity.isDestroyed()) return;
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
                            int targetW = Math.max(ThemeHelper.dp(activity, 8), Math.round(tw * ratio));
                            ViewGroup.LayoutParams lp = barFill.getLayoutParams();
                            if (lp.width != targetW) {
                                if (MotionSpec.isReducedMotion(activity)) {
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
        CleanEngine.scanAsync(activity, force, scanListener);
    }

    private void renderDashboardIfChanged(CleanEngine.CleanReport rep) {
        if (rep == null) return;
        String sig = rep.totalJunkBytes() + "|" + rep.duplicates.size() + "|" + rep.duplicateGroups.size() + "|" + rep.oldScreenshots.size()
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

        long junkTotal = rep.totalJunkBytes();
        boolean hasRealJunk = !rep.junkItems.isEmpty() || rep.junkBytes > 0L || rep.thumbCacheBytes >= 128L * 1024L;
        if (hasRealJunk && (junkTotal > 0L || !rep.junkItems.isEmpty())) {
            addJunkHeroCard(junkTotal, rep.junkItems.size());
            cardsAdded++;
        }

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

        if (!rep.downloadedFiles.isEmpty()) {
            addFilePreviewCard(
                    "Delete downloaded files",
                    FormatUtils.formatSize(rep.downloadsBytes) + ", " + countLabel(rep.downloadedFiles.size(), "file"),
                    "Select files",
                    rep.downloadedFiles,
                    PREVIEW_SQUARE,
                    () -> openReview(CleanEngine.TYPE_DOWNLOADS, "Downloads"));
            cardsAdded++;
        }

        if (!rep.whatsappClutter.isEmpty()) {
            addFilePreviewCard(
                    "Delete WhatsApp media",
                    FormatUtils.formatSize(rep.whatsappBytes) + ", " + countLabel(rep.whatsappClutter.size(), "file"),
                    "Select files",
                    rep.whatsappClutter,
                    PREVIEW_SQUARE,
                    () -> openReview(CleanEngine.TYPE_WHATSAPP, "WhatsApp media"));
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

        if (!rep.unusedApps.isEmpty()) {
            addUnusedAppsCard(rep.unusedApps, rep.unusedAppsBytes);
            cardsAdded++;
        }
        if (cardsAdded > 0) {
            MotionSpec.staggerReveal(cardsContainer, 5, 36L);
        }

        addAllCleanFooter(cardsAdded == 0);
    }

    private void addJunkHeroCard(long junkTotalBytes, int itemCount) {
        LinearLayout card = makeCleanCardContainer();
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        // 46dp tonal-green squircle + crisp solid sparkle (Light/Dark aware)
        FrameLayout badge = new FrameLayout(activity);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(activity.getColor(R.color.fy_badge_green_bg));
        badgeBg.setCornerRadius(ThemeHelper.dp(activity, 14));
        badge.setBackground(badgeBg);
        ImageView ivIcon = new ImageView(activity);
        ivIcon.setImageResource(R.drawable.ic_fl_clean_solid);
        ivIcon.setColorFilter(activity.getColor(R.color.fy_badge_green_fg));
        badge.addView(ivIcon, new FrameLayout.LayoutParams(
                ThemeHelper.dp(activity, 22), ThemeHelper.dp(activity, 22), Gravity.CENTER));
        header.addView(badge, new LinearLayout.LayoutParams(
                ThemeHelper.dp(activity, 46), ThemeHelper.dp(activity, 46)));

        LinearLayout textCol = new LinearLayout(activity);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMarginStart(ThemeHelper.dp(activity, 12));
        tlp.setMarginEnd(ThemeHelper.dp(activity, 8));

        TextView tvTitle = new TextView(activity);
        tvTitle.setText("Junk files");
        tvTitle.setTextColor(activity.getColor(R.color.text_primary));
        tvTitle.setTextSize(16f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        textCol.addView(tvTitle);

        TextView tvSub = new TextView(activity);
        String sub = junkTotalBytes > 0L
                ? FormatUtils.formatSize(junkTotalBytes)
                : (countLabel(itemCount, "item") + " ready to clean");
        tvSub.setText(sub);
        tvSub.setTextColor(activity.getColor(R.color.text_secondary));
        tvSub.setTextSize(12.5f);
        textCol.addView(tvSub);
        header.addView(textCol, tlp);

        int accent = AccentPalette.getAccentColor(activity);
        int onAccent = AccentPalette.getOnAccentColor(activity);
        TextView btnClean = new TextView(activity);
        btnClean.setTextColor(onAccent);
        btnClean.setTextSize(13.5f);
        btnClean.setTypeface(Typeface.DEFAULT_BOLD);
        btnClean.setGravity(Gravity.CENTER);
        ThemeHelper.setCenteredIconText(btnClean, R.drawable.ic_lu_sparkles, onAccent, "Clean", 16, 6);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(accent);
        btnBg.setCornerRadius(ThemeHelper.dp(activity, 22));
        btnClean.setBackground(btnBg);
        btnClean.setPadding(ThemeHelper.dp(activity, 16), 0, ThemeHelper.dp(activity, 16), 0);
        ThemeHelper.applyPressScale(btnClean);
        btnClean.setOnClickListener(v -> confirmAndCleanJunk(junkTotalBytes));
        header.addView(btnClean, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ThemeHelper.dp(activity, 40)));

        card.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.setOnClickListener(v -> confirmAndCleanJunk(junkTotalBytes));
        cardsContainer.addView(card);
    }

    private void confirmAndCleanJunk(long estimatedBytes) {
        String confirmTitle = estimatedBytes > 0L
                ? ("Clean " + FormatUtils.formatSize(estimatedBytes) + "?")
                : "Clean junk files?";
        KoshDialog.confirm(activity, R.drawable.ic_fl_clean, false,
                confirmTitle,
                null,
                "Clean",
                () -> {
                    JunkRocketCleanDialog rocket = JunkRocketCleanDialog.show(activity, estimatedBytes);
                    io.execute(() -> {
                        long freed = CleanEngine.cleanJunkWithProgress(activity,
                                (done, total, curFreed, name) -> {
                                    if (rocket != null) rocket.onProgress(done, total, curFreed, name);
                                });
                        if (rocket != null) {
                            rocket.launchAndDismiss(freed, () -> {
                                if (activity.isFinishing() || activity.isDestroyed()) return;
                                onJunkCleaned(freed);
                            });
                        } else {
                            activity.runOnUiThread(() -> {
                                if (activity.isFinishing() || activity.isDestroyed()) return;
                                onJunkCleaned(freed);
                            });
                        }
                    });
                });
    }

    protected void onJunkCleaned(long freedBytes) {
        CleanCelebrationDialog.show(activity, freedBytes, () -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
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
            badgeColor = activity.getColor(R.color.fy_badge_red_bg);
            iconRes = R.drawable.ic_fl_image;
        } else if (lowerT.contains("empty") || lowerT.contains("folder")) {
            badgeColor = AccentPalette.getSoftBg(activity);
            iconRes = R.drawable.ic_fl_folder;
        } else {
            badgeColor = activity.getColor(R.color.fy_badge_blue_bg);
            iconRes = R.drawable.ic_fl_doc;
        }
        String cleanSub = subtitle != null ? subtitle.replace(", ", " \u00B7 ") : "";
        card.addView(buildCleanCardHeader(badgeColor, iconRes, cleanTitle, cleanSub, "Review", onCta));

        int count = Math.min(4, items.size());
        int gap = ThemeHelper.dp(activity, 7);
        int corner = ThemeHelper.dp(activity, 14);
        int tileH = ThemeHelper.dp(activity, 78);

        LinearLayout strip = new LinearLayout(activity);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 4; i++) {
            if (i < count) {
                View tile = buildFilePreviewTile(items.get(i), corner);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, tileH, 1f);
                if (i < 3) lp.rightMargin = gap;
                strip.addView(tile, lp);
            } else {
                View spacer = new View(activity);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, tileH, 1f);
                if (i < 3) lp.rightMargin = gap;
                strip.addView(spacer, lp);
            }
        }
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = ThemeHelper.dp(activity, 12);
        card.addView(strip, slp);
        card.setOnClickListener(v -> onCta.run());
        cardsContainer.addView(card);
    }

    private LinearLayout buildCleanCardHeader(int badgeColor, int iconRes, String title, String subtitle,
                                              String pillLabel, Runnable onCta) {
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badge = new FrameLayout(activity);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(badgeColor);
        badgeBg.setCornerRadius(ThemeHelper.dp(activity, 14));
        badge.setBackground(badgeBg);
        ImageView iv = new ImageView(activity);
        iv.setImageResource(iconRes);
        int iconTint = iconRes == R.drawable.ic_fl_folder ? AccentPalette.getAccentColor(activity)
                : activity.getColor(iconRes == R.drawable.ic_fl_image ? R.color.fy_badge_red_fg
                : (iconRes == R.drawable.ic_fl_apps ? R.color.fy_badge_purple_fg : R.color.fy_badge_blue_fg));
        iv.setColorFilter(iconTint);
        badge.addView(iv, new FrameLayout.LayoutParams(
                ThemeHelper.dp(activity, 22), ThemeHelper.dp(activity, 22), Gravity.CENTER));
        header.addView(badge, new LinearLayout.LayoutParams(
                ThemeHelper.dp(activity, 46), ThemeHelper.dp(activity, 46)));

        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.setMarginStart(ThemeHelper.dp(activity, 12));
        clp.setMarginEnd(ThemeHelper.dp(activity, 8));

        TextView tvT = new TextView(activity);
        tvT.setText(title);
        tvT.setTextColor(activity.getColor(R.color.text_primary));
        tvT.setTextSize(16f);
        tvT.setTypeface(Typeface.DEFAULT_BOLD);
        tvT.setSingleLine(true);
        tvT.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(tvT);

        TextView tvS = new TextView(activity);
        tvS.setText(subtitle);
        tvS.setTextColor(activity.getColor(R.color.text_secondary));
        tvS.setTextSize(12.5f);
        tvS.setSingleLine(true);
        col.addView(tvS);
        header.addView(col, clp);

        TextView btn = new TextView(activity);
        btn.setText(pillLabel);
        boolean isNightHdr = ThemeHelper.isNightActive(activity);
        btn.setTextColor(isNightHdr ? AccentPalette.getHeroSubText(activity) : AccentPalette.getAccentColor(activity));
        btn.setTextSize(13.5f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        GradientDrawable pBg = new GradientDrawable();
        pBg.setColor(isNightHdr ? AccentPalette.getHeroContainer(activity) : AccentPalette.getSoftBg(activity));
        pBg.setCornerRadius(ThemeHelper.dp(activity, 22));
        btn.setBackground(pBg);
        btn.setPadding(ThemeHelper.dp(activity, 18), 0, ThemeHelper.dp(activity, 18), 0);
        ThemeHelper.applyPressScale(btn);
        btn.setOnClickListener(v -> onCta.run());
        header.addView(btn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ThemeHelper.dp(activity, 40)));
        return header;
    }

    private View buildFilePreviewTile(FileItem item, int cornerPx) {
        FrameLayout tile = new FrameLayout(activity);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(activity.getColor(R.color.bg_card_elevated));
        bg.setCornerRadius(cornerPx);
        bg.setStroke(ThemeHelper.dp(activity, 1), activity.getColor(R.color.surface_rim));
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
            ImageView iv = new ImageView(activity);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ThumbnailLoader.load(activity, item, iv, R.drawable.ic_fl_image);

            if (item.isVideo()) {
                ImageView play = new ImageView(activity);
                play.setImageResource(R.drawable.ic_fl_play);
                play.setColorFilter(Color.WHITE);
                GradientDrawable pbg = new GradientDrawable();
                pbg.setShape(GradientDrawable.OVAL);
                pbg.setColor(0x88000000);
                play.setBackground(pbg);
                int pp = ThemeHelper.dp(activity, 5);
                play.setPadding(pp, pp, pp, pp);
                int psz = ThemeHelper.dp(activity, 22);
                tile.addView(play, new FrameLayout.LayoutParams(psz, psz, Gravity.CENTER));
            }
        } else if (lower.endsWith(".pdf")) {
            // Live PDF Page-1 preview with crisp red PDF fallback badge
            TextView badge = new TextView(activity);
            badge.setText("PDF");
            badge.setTextColor(Color.WHITE);
            badge.setTextSize(10.5f);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setGravity(Gravity.CENTER);
            GradientDrawable pbg = new GradientDrawable();
            pbg.setColor(AccentPalette.getAccentColor(activity));
            pbg.setCornerRadius(ThemeHelper.dp(activity, 5));
            badge.setBackground(pbg);
            tile.addView(badge, new FrameLayout.LayoutParams(
                    ThemeHelper.dp(activity, 34), ThemeHelper.dp(activity, 22), Gravity.CENTER));

            ImageView ivPdf = new ImageView(activity);
            ivPdf.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ivPdf.setVisibility(View.GONE);
            tile.addView(ivPdf, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ThumbnailLoader.load(item.path, "application/pdf", ivPdf, null);
        } else if (lower.endsWith(".apk")) {
            // Real full-color APK icon (NO colorFilter so icon never renders as a solid block!)
            ImageView iv = new ImageView(activity);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int pad = ThemeHelper.dp(activity, 12);
            iv.setPadding(pad, pad, pad, pad);
            iv.setImageResource(R.drawable.ic_fl_apk);
            tile.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ThumbnailLoader.load(activity, item, iv, R.drawable.ic_fl_apk);
        } else {
            // Rich icon + crisp extension micro-label for ZIP/RAR/MP3/DOC/XLS/TXT
            LinearLayout col = new LinearLayout(activity);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER);

            ImageView iv = new ImageView(activity);
            int iconRes;
            int tint;
            if (lower.endsWith(".zip") || lower.endsWith(".rar") || lower.endsWith(".7z")
                    || lower.endsWith(".tar") || lower.endsWith(".gz")) {
                iconRes = R.drawable.ic_fl_zip;
                tint = activity.getColor(R.color.kosh_brass);
            } else if (item.isAudio()) {
                iconRes = R.drawable.ic_fl_music;
                tint = AccentPalette.getAccentColor(activity);
            } else if (item.isDirectory) {
                iconRes = R.drawable.ic_fl_folder;
                tint = AccentPalette.getAccentColor(activity);
            } else {
                iconRes = R.drawable.ic_fl_doc;
                tint = activity.getColor(R.color.kosh_slate);
            }
            iv.setImageResource(iconRes);
            iv.setColorFilter(tint);
            int sz = ThemeHelper.dp(activity, 22);
            col.addView(iv, new LinearLayout.LayoutParams(sz, sz));

            String ext = extractShortExt(lower);
            if (!ext.isEmpty()) {
                TextView tvExt = new TextView(activity);
                tvExt.setText(ext);
                tvExt.setTextColor(activity.getColor(R.color.text_tertiary));
                tvExt.setTextSize(9.5f);
                tvExt.setTypeface(Typeface.DEFAULT_BOLD);
                LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                elp.topMargin = ThemeHelper.dp(activity, 3);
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
                activity.getColor(R.color.fy_badge_purple_bg), R.drawable.ic_fl_apps,
                "Unused apps",
                FormatUtils.formatSize(totalBytes) + " \u00B7 " + countLabel(apps.size(), "app"),
                "Review", openApps));

        PackageManager pm = activity.getPackageManager();
        int count = Math.min(4, apps.size());
        int gap = ThemeHelper.dp(activity, 8);
        int circleSz = ThemeHelper.dp(activity, 52);

        LinearLayout strip = new LinearLayout(activity);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < 4; i++) {
            FrameLayout slot = new FrameLayout(activity);
            if (i < count) {
                CleanEngine.UnusedAppEntry app = apps.get(i);
                FrameLayout circle = new FrameLayout(activity);
                circle.setClipToOutline(true);
                circle.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        outline.setOval(0, 0, view.getWidth(), view.getHeight());
                    }
                });
                ImageView iv = new ImageView(activity);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setImageResource(R.drawable.ic_fl_apk);
                iv.setColorFilter(AccentPalette.getAccentColor(activity));
                final String pkgName = app.packageName;
                iv.setTag(pkgName);
                io.execute(() -> {
                    try {
                        final Drawable icon = pm.getApplicationIcon(pkgName);
                        if (icon != null && !destroyed) {
                            activity.runOnUiThread(() -> {
                                if (!destroyed && pkgName.equals(iv.getTag())) {
                                    iv.clearColorFilter();
                                    iv.setImageDrawable(icon);
                                }
                            });
                        }
                    } catch (Throwable ignored) {}
                });
                circle.addView(iv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                slot.addView(circle, new FrameLayout.LayoutParams(circleSz, circleSz, Gravity.CENTER));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, circleSz + ThemeHelper.dp(activity, 4), 1f);
            if (i < 3) lp.rightMargin = gap;
            strip.addView(slot, lp);
        }
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = ThemeHelper.dp(activity, 12);
        card.addView(strip, slp);
        card.setOnClickListener(v -> openApps.run());
        cardsContainer.addView(card);
    }

    private void addCardTextAndCta(LinearLayout card, String title, String subtitle, String ctaLabel, Runnable onCta) {
        TextView tvTitle = new TextView(activity);
        tvTitle.setText(title);
        tvTitle.setTextColor(activity.getColor(R.color.text_primary));
        tvTitle.setTextSize(16.5f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = ThemeHelper.dp(activity, 10);
        card.addView(tvTitle, tlp);

        TextView tvSub = new TextView(activity);
        tvSub.setText(subtitle);
        tvSub.setTextColor(activity.getColor(R.color.text_secondary));
        tvSub.setTextSize(12.5f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = ThemeHelper.dp(activity, 2);
        card.addView(tvSub, slp);

        LinearLayout ctaRow = new LinearLayout(activity);
        ctaRow.setGravity(Gravity.END);
        LinearLayout.LayoutParams crp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crp.topMargin = ThemeHelper.dp(activity, 12);

        TextView btn = new TextView(activity);
        btn.setText(ctaLabel);
        btn.setTextColor(activity.getColor(R.color.text_primary));
        btn.setTextSize(13f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(ThemeHelper.dp(activity, 16), ThemeHelper.dp(activity, 8),
                ThemeHelper.dp(activity, 16), ThemeHelper.dp(activity, 8));

        GradientDrawable outlineBg = new GradientDrawable();
        outlineBg.setColor(Color.TRANSPARENT);
        outlineBg.setCornerRadius(ThemeHelper.dp(activity, 18));
        outlineBg.setStroke(ThemeHelper.dp(activity, 1), activity.getColor(R.color.surface_rim_strong));
        btn.setBackground(outlineBg);
        btn.setOnClickListener(v -> onCta.run());

        ctaRow.addView(btn);
        card.addView(ctaRow, crp);
        card.setOnClickListener(v -> onCta.run());
    }

    private void addAllCleanFooter(boolean completelyClean) {
        if (!completelyClean) return;
        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        footer.setPadding(0, ThemeHelper.dp(activity, completelyClean ? 42 : 14), 0, ThemeHelper.dp(activity, 12));

        FrameLayout badge = new FrameLayout(activity);
        badge.setBackgroundResource(R.drawable.bg_fy_icon_badge_14);
        ImageView iv = new ImageView(activity);
        iv.setImageResource(R.drawable.ic_fl_clean);
        ThemeHelper.tintBadge(badge, iv, AccentPalette.getAccentColor(activity), activity);
        badge.addView(iv, new FrameLayout.LayoutParams(ThemeHelper.dp(activity, 20), ThemeHelper.dp(activity, 20), Gravity.CENTER));
        footer.addView(badge, new LinearLayout.LayoutParams(ThemeHelper.dp(activity, 42), ThemeHelper.dp(activity, 42)));



        cardsContainer.addView(footer);
    }

    private LinearLayout makeCleanCardContainer() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_fy_card_28);
        int padH = ThemeHelper.dp(activity, 14);
        card.setPadding(padH, padH, padH, ThemeHelper.dp(activity, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ThemeHelper.dp(activity, 10);
        card.setLayoutParams(lp);
        return card;
    }

    private void openReview(String type, String title) {
        if (onOpenReview != null) {
            onOpenReview.onOpenReview(type, title);
            return;
        }
        Intent i = new Intent(activity, CleanReviewActivity.class);
        i.putExtra(CleanReviewActivity.EXTRA_TYPE, type);
        i.putExtra(CleanReviewActivity.EXTRA_TITLE, title);
        activity.startActivity(i);
    }

    private static String countLabel(int n, String singular) {
        return n + " " + (n == 1 ? singular : singular + "s");
    }


}
