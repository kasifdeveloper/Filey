package com.filey.manager.ui;

import com.filey.manager.util.FileyThemeEngine;
import android.content.res.ColorStateList;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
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

public class StorageAnalysisActivity extends BaseFileyActivity {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private TextView tvSub, btnFreeUp, btnSeeAll;
    private SegmentedStorageBar barTotal;
    private LinearLayout typesContainer, largestContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_storage_analysis);

        tvSub = findViewById(R.id.tv_sa_sub);
        btnFreeUp = findViewById(R.id.btn_sa_free_up);
        btnSeeAll = findViewById(R.id.btn_sa_see_all);
        barTotal = findViewById(R.id.bar_sa_total);
        typesContainer = findViewById(R.id.container_sa_types);
        largestContainer = findViewById(R.id.container_sa_largest);

        int accent = AccentPalette.getAccentColor(this);
        int onAccent = AccentPalette.getOnAccentColor(this);
        if (btnFreeUp.getBackground() != null) {
            btnFreeUp.getBackground().mutate().setTint(accent);
        }
        btnFreeUp.setTextColor(onAccent);
        ThemeHelper.setCenteredIconText(btnFreeUp, R.drawable.ic_fl_clean, onAccent, btnFreeUp.getText().toString(), 18, 8);
                btnSeeAll.setTextColor(accent);
        btnSeeAll.setCompoundDrawableTintList(ColorStateList.valueOf(accent));
        View dockBottom = findViewById(R.id.dock_sa_bottom);
        if (dockBottom != null) {
            dockBottom.setBackground(FileyThemeEngine.rounded(this, AccentPalette.getHeroContainer(this), 36f));
        }

        View btnBack = findViewById(R.id.btn_sa_back);
        View btnRefresh = findViewById(R.id.btn_sa_refresh);
        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnRefresh);

        btnBack.setOnClickListener(v -> finish());
        btnRefresh.setOnClickListener(v -> loadData(true));
        btnSeeAll.setOnClickListener(v -> {
            Intent i = new Intent(this, CleanReviewActivity.class);
            i.putExtra(CleanReviewActivity.EXTRA_TYPE, CleanEngine.TYPE_LARGE);
            startActivity(i);
        });
        btnFreeUp.setOnClickListener(v -> startActivity(new Intent(this, CleanupActivity.class)));

        loadData(false);
    }

    private void loadData(boolean forceCleanScan) {
        io.execute(() -> {
            List<StorageVolumeInfo> vols = StorageEngine.getStorageVolumes(this);
            CategoryStats stats = StorageEngine.loadCategoryStats(this);
            CleanEngine.CleanReport rep = (forceCleanScan || CleanEngine.getCachedReport() == null)
                    ? CleanEngine.scan(this)
                    : CleanEngine.getCachedReport();

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                render(vols, stats, rep);
            });
        });
    }

    private void render(List<StorageVolumeInfo> vols, CategoryStats s, CleanEngine.CleanReport rep) {
        if (vols.isEmpty()) return;
        StorageVolumeInfo primary = vols.get(0);
        long total = Math.max(1L, primary.totalBytes);
        tvSub.setText(FormatUtils.formatSize(primary.getUsedBytes())
                + " of " + FormatUtils.formatSize(primary.totalBytes) + " used");

        int cImg = getColor(R.color.kosh_slate);
        int cVid = getColor(R.color.kosh_mauve);
        int cDoc = getColor(R.color.kosh_clay);
        int cAud = getColor(R.color.kosh_sage);
        int cApp = Color.parseColor(ThemeHelper.isNightActive(this) ? "#5A626A" : "#A09A8E");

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
        int count = Math.min(6, rep.largeFiles.size());
        if (count == 0) {
            TextView empty = new TextView(this);
            empty.setText("No files over 10 MB found.");
            empty.setTextColor(getColor(R.color.text_tertiary));
            empty.setTextSize(12.5f);
            largestContainer.addView(empty);
        } else {
            for (int i = 0; i < count; i++) {
                addLargestRow(rep.largeFiles.get(i));
            }
        }

        long reclaimable = rep.totalRecoverableBytes();
        ThemeHelper.setCenteredIconText(btnFreeUp, R.drawable.ic_fl_clean, AccentPalette.getOnAccentColor(this), "Free up " + FormatUtils.formatSize(reclaimable), 18, 8);
    }

    private void addTypeRow(String label, long bytes, long total, int color, String catKey) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, ThemeHelper.dp(this, 10), 0, ThemeHelper.dp(this, 10));
        row.setOnClickListener(v -> {
            Intent i = new Intent(this, FolderActivity.class);
            i.putExtra(FolderActivity.EXTRA_CATEGORY, catKey);
            i.putExtra(FolderActivity.EXTRA_TITLE, label);
            startActivity(i);
        });

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView tvName = new TextView(this);
        tvName.setText(label);
        tvName.setTextColor(getColor(R.color.text_primary));
        tvName.setTextSize(14f);
        top.addView(tvName, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        float pct = total > 0 ? (bytes * 100f) / total : 0f;
        TextView tvVal = new TextView(this);
        tvVal.setText(FormatUtils.formatSize(bytes) + " · " + String.format(Locale.US, "%.0f%%", pct));
        tvVal.setTextColor(getColor(R.color.text_secondary));
        tvVal.setTextSize(13f);
        tvVal.setFontFeatureSettings("tnum");
        top.addView(tvVal);
        row.addView(top);

        SegmentedStorageBar mini = new SegmentedStorageBar(this);
        mini.setSegments(total, new SegmentedStorageBar.Segment(bytes, color));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ThemeHelper.dp(this, 4));
        mlp.topMargin = ThemeHelper.dp(this, 8);
        row.addView(mini, mlp);

        typesContainer.addView(row);
    }

    private void addLargestRow(FileItem item) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackgroundResource(R.drawable.bg_fy_card_28);
        int pad = ThemeHelper.dp(this, 12);
        row.setPadding(pad, ThemeHelper.dp(this, 10), pad, ThemeHelper.dp(this, 10));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = ThemeHelper.dp(this, 8);
        row.setOnClickListener(v -> FileRouter.open(this, item, null));

        FrameLayout tile = new FrameLayout(this);
        tile.setBackgroundResource(R.drawable.bg_fy_icon_badge_14);
        ImageView iv = new ImageView(this);
        int iconRes = item.isVideo() ? R.drawable.ic_fl_video
                : (item.isImage() ? R.drawable.ic_fl_image : R.drawable.ic_fl_doc);
        int tint = item.isVideo() ? getColor(R.color.kosh_mauve)
                : (item.isImage() ? getColor(R.color.kosh_slate) : getColor(R.color.kosh_clay));
        iv.setImageResource(iconRes);
        ThemeHelper.tintBadge(tile, iv, tint, this);
        tile.addView(iv, new FrameLayout.LayoutParams(
                ThemeHelper.dp(this, 19), ThemeHelper.dp(this, 19), Gravity.CENTER));
        row.addView(tile, new LinearLayout.LayoutParams(ThemeHelper.dp(this, 42), ThemeHelper.dp(this, 42)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(ThemeHelper.dp(this, 12), 0, ThemeHelper.dp(this, 12), 0);

        TextView tvName = new TextView(this);
        tvName.setText(item.name);
        tvName.setTextColor(getColor(R.color.text_primary));
        tvName.setTextSize(14f);
        tvName.setSingleLine(true);
        texts.addView(tvName);

        TextView tvMeta = new TextView(this);
        File pf = new File(item.path).getParentFile();
        String folder = pf != null ? pf.getName() : "Storage";
        tvMeta.setText(folder + " · " + FormatUtils.formatDate(item.lastModified));
        tvMeta.setTextColor(getColor(R.color.text_tertiary));
        tvMeta.setTextSize(11.5f);
        tvMeta.setSingleLine(true);
        texts.addView(tvMeta);

        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvSize = new TextView(this);
        tvSize.setText(FormatUtils.formatSize(item.size));
        tvSize.setTextColor(getColor(R.color.text_primary));
        tvSize.setTextSize(12.5f);
        tvSize.setFontFeatureSettings("tnum");
        row.addView(tvSize);

        largestContainer.addView(row, rlp);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }
}
