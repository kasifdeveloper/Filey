package com.filey.manager.ui;

import com.filey.manager.util.FileyThemeEngine;
import android.content.res.ColorStateList;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.engine.CleanEngine;
import com.filey.manager.engine.StorageEngine;
import com.filey.manager.model.CategoryStats;
import com.filey.manager.model.FileItem;
import com.filey.manager.model.StorageVolumeInfo;
import com.filey.manager.ui.view.SegmentedStorageBar;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FileRouter;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * In-Window Single-Activity Storage Analysis Controller (Google Files Architecture).
 * Opens and returns to Home in <16ms with zero Activity launch/destroy.
 */
public final class StoragePaneController {
    public interface CategoryOpener {
        void openCategory(String catKey, String label);
    }

    private final Activity activity;
    private final Runnable onBack;
    private final Runnable onOpenClean;
    private final CategoryOpener categoryOpener;
    private Runnable onOpenApps;
    private CleanPaneController.OnOpenReviewListener onOpenReview;
    private final View rootView;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private final TextView tvSub, btnFreeUp, btnSeeAll;
    private final SegmentedStorageBar barTotal;
    private final LinearLayout typesContainer, largestContainer;
    private boolean destroyed = false;

    public StoragePaneController(Activity activity, ViewGroup parent,
                                 Runnable onBack, Runnable onOpenClean,
                                 CategoryOpener categoryOpener) {
        this.activity = activity;
        this.onBack = onBack;
        this.onOpenClean = onOpenClean;
        this.categoryOpener = categoryOpener;

        this.rootView = LayoutInflater.from(activity).inflate(R.layout.activity_storage_analysis, parent, false);
        AccentPalette.applyToTree(this.rootView);
        this.rootView.setFitsSystemWindows(false);
        this.rootView.setClickable(true);

        tvSub = rootView.findViewById(R.id.tv_sa_sub);
        btnFreeUp = rootView.findViewById(R.id.btn_sa_free_up);
        btnSeeAll = rootView.findViewById(R.id.btn_sa_see_all);
        barTotal = rootView.findViewById(R.id.bar_sa_total);
        typesContainer = rootView.findViewById(R.id.container_sa_types);
        largestContainer = rootView.findViewById(R.id.container_sa_largest);

        applyAccents();

        View btnBack = rootView.findViewById(R.id.btn_sa_back);
        View btnRefresh = rootView.findViewById(R.id.btn_sa_refresh);
        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnRefresh);

        btnBack.setOnClickListener(v -> { if (this.onBack != null) this.onBack.run(); });
        btnRefresh.setOnClickListener(v -> loadData(true));
        btnSeeAll.setOnClickListener(v -> {
            if (onOpenReview != null) {
                onOpenReview.onOpenReview(CleanEngine.TYPE_LARGE, "Large files");
                return;
            }
            Intent i = new Intent(activity, CleanReviewActivity.class);
            i.putExtra(CleanReviewActivity.EXTRA_TYPE, CleanEngine.TYPE_LARGE);
            activity.startActivity(i);
        });
        btnFreeUp.setOnClickListener(v -> {
            if (this.onOpenClean != null) this.onOpenClean.run();
        });
    }

    public void setOnOpenApps(Runnable onOpenApps) {
        this.onOpenApps = onOpenApps;
    }

    public void setOnOpenReview(CleanPaneController.OnOpenReviewListener onOpenReview) {
        this.onOpenReview = onOpenReview;
    }

    public View getView() {
        return rootView;
    }

    public void onShow() {
        applyAccents();
        loadData(false);
    }

    public void onHostResume() {
        loadData(false);
    }

    public void destroy() {
        destroyed = true;
        io.shutdownNow();
    }

    private void applyAccents() {
        int accent = AccentPalette.getAccentColor(activity);
        int onAccent = AccentPalette.getOnAccentColor(activity);
        if (btnFreeUp.getBackground() != null) {
            btnFreeUp.getBackground().mutate().setTint(accent);
        }
        btnFreeUp.setTextColor(onAccent);
        ThemeHelper.setCenteredIconText(btnFreeUp, R.drawable.ic_fl_clean, onAccent, btnFreeUp.getText().toString(), 18, 8);
                btnSeeAll.setTextColor(accent);
        btnSeeAll.setCompoundDrawableTintList(ColorStateList.valueOf(accent));
        View dockBottom = rootView.findViewById(R.id.dock_sa_bottom);
        if (dockBottom != null) {
            dockBottom.setBackground(FileyThemeEngine.rounded(activity, AccentPalette.getHeroContainer(activity), 36f));
        }
    }

    private void loadData(boolean forceRefresh) {
        if (destroyed) return;
        io.execute(() -> {
            List<StorageVolumeInfo> vols = StorageEngine.getStorageVolumes(activity);
            CategoryStats stats = StorageEngine.loadCategoryStatsIfNeeded(activity, forceRefresh);
            CleanEngine.CleanReport rep = CleanEngine.getCachedReport();
            if (rep == null || forceRefresh) {
                CleanEngine.scanAsync(activity, forceRefresh, new CleanEngine.ScanListener() {
                    @Override
                    public void onStage1Ready(CleanEngine.CleanReport partial) {
                        if (!destroyed && !activity.isFinishing() && !activity.isDestroyed()) {
                            render(vols, stats, partial);
                        }
                    }

                    @Override
                    public void onComplete(CleanEngine.CleanReport full) {
                        if (!destroyed && !activity.isFinishing() && !activity.isDestroyed()) {
                            render(vols, stats, full);
                        }
                    }
                });
            }
            final CleanEngine.CleanReport initialRep = rep;
            activity.runOnUiThread(() -> {
                if (destroyed || activity.isFinishing() || activity.isDestroyed()) return;
                render(vols, stats, initialRep);
            });
        });
    }

    private void render(List<StorageVolumeInfo> vols, CategoryStats s, CleanEngine.CleanReport rep) {
        if (vols == null || vols.isEmpty() || s == null) return;
        StorageVolumeInfo primary = vols.get(0);
        long total = Math.max(1L, primary.totalBytes);
        tvSub.setText(FormatUtils.formatSize(primary.getUsedBytes())
                + " of " + FormatUtils.formatSize(primary.totalBytes) + " used");

        int cImg = activity.getColor(R.color.kosh_slate);
        int cVid = activity.getColor(R.color.kosh_mauve);
        int cDoc = activity.getColor(R.color.kosh_clay);
        int cAud = activity.getColor(R.color.kosh_sage);
        int cApp = Color.parseColor(ThemeHelper.isNightActive(activity) ? "#5A626A" : "#A09A8E");

        barTotal.setSegments(total,
                new SegmentedStorageBar.Segment(s.imagesBytes, cImg),
                new SegmentedStorageBar.Segment(s.videosBytes, cVid),
                new SegmentedStorageBar.Segment(s.documentsBytes, cDoc),
                new SegmentedStorageBar.Segment(s.appsBytes, cApp));

        typesContainer.removeAllViews();
        addTypeRow("Images", s.imagesBytes, total, cImg, StorageEngine.CAT_IMAGES);
        addTypeRow("Video", s.videosBytes, total, cVid, StorageEngine.CAT_VIDEOS);
        addTypeRow("Apps", s.appsBytes, total, cApp, StorageEngine.CAT_APPS);
        addTypeRow("Documents", s.documentsBytes, total, cDoc, StorageEngine.CAT_DOCUMENTS);
        addTypeRow("Audio", s.audioBytes, total, cAud, StorageEngine.CAT_AUDIO);

        largestContainer.removeAllViews();
        if (rep == null) {
            TextView loading = new TextView(activity);
            loading.setText("Checking large files\u2026");
            loading.setTextColor(activity.getColor(R.color.text_tertiary));
            loading.setTextSize(12.5f);
            largestContainer.addView(loading);
            ThemeHelper.setCenteredIconText(btnFreeUp, R.drawable.ic_fl_clean, AccentPalette.getOnAccentColor(activity), "Clean storage", 18, 8);
            return;
        }

        int count = Math.min(6, rep.largeFiles.size());
        if (count == 0) {
            TextView empty = new TextView(activity);
            empty.setText("No files over 10 MB found.");
            empty.setTextColor(activity.getColor(R.color.text_tertiary));
            empty.setTextSize(12.5f);
            largestContainer.addView(empty);
        } else {
            for (int i = 0; i < count; i++) {
                addLargestRow(rep.largeFiles.get(i));
            }
        }

        long reclaimable = rep.totalRecoverableBytes();
        ThemeHelper.setCenteredIconText(btnFreeUp, R.drawable.ic_fl_clean, AccentPalette.getOnAccentColor(activity), "Free up " + FormatUtils.formatSize(reclaimable), 18, 8);
    }

    private void addTypeRow(String label, long bytes, long total, int color, String catKey) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, ThemeHelper.dp(activity, 10), 0, ThemeHelper.dp(activity, 10));
        row.setOnClickListener(v -> {
            if (StorageEngine.CAT_APPS.equals(catKey)) {
                if (onOpenApps != null) onOpenApps.run();
                else activity.startActivity(new Intent(activity, AppsManagerActivity.class));
            } else if (categoryOpener != null) {
                categoryOpener.openCategory(catKey, label);
            } else {
                Intent i = new Intent(activity, FolderActivity.class);
                i.putExtra(FolderActivity.EXTRA_CATEGORY, catKey);
                i.putExtra(FolderActivity.EXTRA_TITLE, label);
                activity.startActivity(i);
            }
        });

        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView tvName = new TextView(activity);
        tvName.setText(label);
        tvName.setTextColor(activity.getColor(R.color.text_primary));
        tvName.setTextSize(14f);
        top.addView(tvName, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        float pct = total > 0 ? (bytes * 100f) / total : 0f;
        TextView tvVal = new TextView(activity);
        tvVal.setText(FormatUtils.formatSize(bytes) + " \u00B7 " + String.format(Locale.US, "%.0f%%", pct));
        tvVal.setTextColor(activity.getColor(R.color.text_secondary));
        tvVal.setTextSize(13f);
        tvVal.setFontFeatureSettings("tnum");
        top.addView(tvVal);
        row.addView(top);

        SegmentedStorageBar mini = new SegmentedStorageBar(activity);
        mini.setSegments(total, new SegmentedStorageBar.Segment(bytes, color));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ThemeHelper.dp(activity, 4));
        mlp.topMargin = ThemeHelper.dp(activity, 8);
        row.addView(mini, mlp);

        typesContainer.addView(row);
    }

    private void addLargestRow(FileItem item) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackgroundResource(R.drawable.bg_fy_card_28);
        int pad = ThemeHelper.dp(activity, 12);
        row.setPadding(pad, ThemeHelper.dp(activity, 10), pad, ThemeHelper.dp(activity, 10));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = ThemeHelper.dp(activity, 8);
        row.setOnClickListener(v -> FileRouter.open(activity, item, null));

        FrameLayout tile = new FrameLayout(activity);
        tile.setBackgroundResource(R.drawable.bg_fy_icon_badge_14);
        ImageView iv = new ImageView(activity);
        int iconRes = item.isVideo() ? R.drawable.ic_fl_video
                : (item.isImage() ? R.drawable.ic_fl_image : R.drawable.ic_fl_doc);
        int tint = item.isVideo() ? activity.getColor(R.color.kosh_mauve)
                : (item.isImage() ? activity.getColor(R.color.kosh_slate) : activity.getColor(R.color.kosh_clay));
        iv.setImageResource(iconRes);
        ThemeHelper.tintBadge(tile, iv, tint, activity);
        tile.addView(iv, new FrameLayout.LayoutParams(
                ThemeHelper.dp(activity, 19), ThemeHelper.dp(activity, 19), Gravity.CENTER));
        row.addView(tile, new LinearLayout.LayoutParams(ThemeHelper.dp(activity, 42), ThemeHelper.dp(activity, 42)));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(ThemeHelper.dp(activity, 12), 0, ThemeHelper.dp(activity, 12), 0);

        TextView tvName = new TextView(activity);
        tvName.setText(item.name);
        tvName.setTextColor(activity.getColor(R.color.text_primary));
        tvName.setTextSize(14f);
        tvName.setSingleLine(true);
        texts.addView(tvName);

        TextView tvMeta = new TextView(activity);
        File pf = new File(item.path).getParentFile();
        String folder = pf != null ? pf.getName() : "Storage";
        tvMeta.setText(folder + " \u00B7 " + FormatUtils.formatDate(item.lastModified));
        tvMeta.setTextColor(activity.getColor(R.color.text_tertiary));
        tvMeta.setTextSize(11.5f);
        tvMeta.setSingleLine(true);
        texts.addView(tvMeta);

        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvSize = new TextView(activity);
        tvSize.setText(FormatUtils.formatSize(item.size));
        tvSize.setTextColor(activity.getColor(R.color.text_primary));
        tvSize.setTextSize(12.5f);
        tvSize.setFontFeatureSettings("tnum");
        row.addView(tvSize);

        largestContainer.addView(row, rlp);
    }
}
