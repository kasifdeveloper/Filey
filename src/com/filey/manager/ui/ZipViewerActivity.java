package com.filey.manager.ui;

import com.filey.manager.util.FileyThemeEngine;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import android.app.Dialog;
import android.graphics.Typeface;
import android.widget.LinearLayout;
import com.filey.manager.model.FileItem;
import com.filey.manager.ui.view.KoshBottomSheet;
import com.filey.manager.util.FileRouter;
import java.util.Collections;
import com.filey.manager.R;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.engine.ZipEngine;
import com.filey.manager.model.ZipEntryItem;
import com.filey.manager.service.FileTaskService;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.ThemeHelper;

import com.filey.manager.ui.view.KoshDialog;
import java.util.Locale;
import java.util.Arrays;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ZipViewerActivity extends BaseFileyActivity implements FileTaskService.TaskListener {
    public static final String EXTRA_ZIP_PATH = "extra_zip_path";
    public static final String EXTRA_SECURE_MODE = "extra_secure_mode";

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private String zipPath;
    private TextView tvTitle, tvSubtitle, tvEmpty, btnExtract, tvProgLabel;
    private View progressBanner;
    private com.filey.manager.ui.view.WavyProgressView pbExtract;
    private ImageView btnSelAllIcon;
    private ZipAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getIntent().getBooleanExtra(EXTRA_SECURE_MODE, false)) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        }
        setContentView(R.layout.activity_zip_viewer);

        zipPath = getIntent().getStringExtra(EXTRA_ZIP_PATH);
        if (zipPath == null) {
            finish();
            return;
        }

        tvTitle = findViewById(R.id.tv_zip_title);
        tvSubtitle = findViewById(R.id.tv_zip_subtitle);
        tvEmpty = findViewById(R.id.tv_zip_empty);
        btnExtract = findViewById(R.id.btn_zip_extract);
        progressBanner = findViewById(R.id.zip_progress_banner);
        tvProgLabel = findViewById(R.id.tv_zip_progress_label);
        pbExtract = findViewById(R.id.pb_zip_extract);
        if (pbExtract != null) {
            pbExtract.setScrubbable(false);
            pbExtract.setWaveActive(false);
        }
        ListView lv = findViewById(R.id.lv_zip_entries);

        File f = new File(zipPath);
        tvTitle.setText(f.getName());
        tvSubtitle.setText(FormatUtils.formatSize(f.length()));

        int accent = AccentPalette.getAccentColor(this);
        int onAccent = AccentPalette.getOnAccentColor(this);
        if (btnExtract.getBackground() != null) {
            btnExtract.getBackground().mutate().setTint(accent);
        }
        btnExtract.setTextColor(onAccent);
        ThemeHelper.setCenteredIconText(btnExtract, R.drawable.ic_lu_file_archive, onAccent, getString(R.string.action_extract_all), 18, 8);
                View dockBottom = findViewById(R.id.dock_zip_bottom);
        if (dockBottom != null) {
            dockBottom.setBackground(FileyThemeEngine.rounded(this, AccentPalette.getHeroContainer(this), 36f));
        }

        View btnBack = findViewById(R.id.btn_zip_back);
        View btnSelAll = findViewById(R.id.btn_zip_select_all);
        if (btnSelAll instanceof ImageView) btnSelAllIcon = (ImageView) btnSelAll;
        View btnMore = findViewById(R.id.btn_zip_more);
        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnSelAll);
        ThemeHelper.applyPressScale(btnMore);
        btnMore.setOnClickListener(v -> showArchiveMoreMenu());
        ThemeHelper.applyPressScale(btnExtract);

        adapter = new ZipAdapter();
        lv.setAdapter(adapter);
        lv.setOnItemClickListener((parent, view, pos, id) -> {
            ZipEntryItem entry = adapter.getItem(pos);
            if (entry == null) return;
            if (entry.isDirectory) {
                adapter.toggle(entry.entryName);
                updateExtractButton();
            } else {
                showEntryActionSheet(entry);
            }
        });

        btnBack.setOnClickListener(v -> finish());
        btnSelAll.setOnClickListener(v -> {
            adapter.toggleAll();
            updateExtractButton();
        });
        TextView btnProgCancel = findViewById(R.id.btn_zip_progress_cancel);
        if (btnProgCancel != null) {
            btnProgCancel.setTextColor(accent);
            ThemeHelper.applyPressScale(btnProgCancel);
            btnProgCancel.setOnClickListener(v -> FileTaskService.cancelCurrent(this));
        }

        btnExtract.setOnClickListener(v -> {
            List<String> sel = adapter.getSelected();
            MotionSpec.slideInOpaqueFromTop(progressBanner, 56f, 180L);
            if (pbExtract != null) {
                pbExtract.setProgress(0f);
                pbExtract.setWaveActive(true);
            }
            tvProgLabel.setText("Extracting...");
            FileTaskService.startExtract(this, zipPath, sel);
        });

        loadEntries();
    }

    @Override
    protected void onStart() {
        super.onStart();
        FileTaskService.addListener(this);
    }

    @Override
    protected void onStop() {
        super.onStop();
        FileTaskService.removeListener(this);
    }

    private void loadEntries() {
        io.execute(() -> {
            try {
                List<ZipEntryItem> list = ZipEngine.listEntries(zipPath);
                long uncompressed = 0L;
                for (ZipEntryItem e : list) uncompressed += e.size;
                final long totalSize = uncompressed;
                main.post(() -> {
                    adapter.setItems(list);
                    tvEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
                    tvSubtitle.setText(list.size() + " items · " + FormatUtils.formatSize(totalSize));
                    updateExtractButton();
                });
            } catch (Exception e) {
                main.post(() -> {
                    Toast.makeText(this, "Invalid or unsupported archive", Toast.LENGTH_SHORT).show();
                    finish();
                });
            }
        });
    }

    private void updateExtractButton() {
        int n = adapter.getSelectedCount();
        int accent = AccentPalette.getAccentColor(this);
        if (btnSelAllIcon != null) {
            btnSelAllIcon.setColorFilter(n > 0 ? accent : getColor(R.color.text_primary));
        }
        if (n > 0) {
            ThemeHelper.setCenteredIconText(btnExtract, R.drawable.ic_lu_file_archive, AccentPalette.getOnAccentColor(this), getString(R.string.action_extract_selected) + " (" + n + ")", 18, 8);
        } else {
            ThemeHelper.setCenteredIconText(btnExtract, R.drawable.ic_lu_file_archive, AccentPalette.getOnAccentColor(this), getString(R.string.action_extract_all), 18, 8);
        }
    }

    @Override
    public void onTaskProgress(String label, int percent) {
        if (progressBanner.getVisibility() != View.VISIBLE) MotionSpec.slideInOpaqueFromTop(progressBanner, 56f, 180L);
        tvProgLabel.setText(label);
        if (pbExtract != null) {
            pbExtract.setWaveActive(true);
            pbExtract.setProgress(Math.max(0f, Math.min(1f, percent / 100f)));
        }
    }

    @Override
    public void onTaskFinished(boolean success, String message) {
        if (pbExtract != null) pbExtract.setWaveActive(false);
        MotionSpec.slideOutOpaqueToTop(progressBanner, 56f, 160L);
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private static final class ZipHolder {
        final View badge;
        final ImageView icon;
        final ImageView check;
        final TextView name;
        final TextView meta;
        final View divider;
        final GradientDrawable badgeBg;
        final GradientDrawable checkBg;
        final GradientDrawable rowBg;
        int lastBadgeTint = 0;
        int lastCardState = -1;

        ZipHolder(View cv, int dp12, int dp1, int accent, boolean isNight) {
            this.badge = cv.findViewById(R.id.badge_file_icon);
            View thumb = cv.findViewById(R.id.iv_file_thumb);
            this.icon = cv.findViewById(R.id.iv_file_icon);
            this.check = cv.findViewById(R.id.iv_file_check);
            View star = cv.findViewById(R.id.iv_file_star);
            View more = cv.findViewById(R.id.btn_file_more);
            this.name = cv.findViewById(R.id.tv_file_name);
            this.meta = cv.findViewById(R.id.tv_file_meta);
            this.divider = cv.findViewById(R.id.v_row_divider);
            this.rowBg = new GradientDrawable();
            this.rowBg.setShape(GradientDrawable.RECTANGLE);

            if (thumb != null) thumb.setVisibility(View.GONE);
            if (this.icon != null) this.icon.setVisibility(View.VISIBLE);
            if (star != null) star.setVisibility(View.GONE);
            if (more != null) more.setVisibility(View.GONE);

            this.badgeBg = new GradientDrawable();
            this.badgeBg.setShape(GradientDrawable.RECTANGLE);
            this.badgeBg.setCornerRadius(dp12);
            if (this.badge != null) this.badge.setBackground(this.badgeBg);

            this.checkBg = new GradientDrawable();
            this.checkBg.setShape(GradientDrawable.RECTANGLE);
            this.checkBg.setCornerRadius(dp12);
            this.checkBg.setColor(ThemeHelper.withAlpha(accent, isNight ? 38 : 28));
            this.checkBg.setStroke(dp1, ThemeHelper.withAlpha(accent, isNight ? 68 : 48));
            if (this.check != null) {
                this.check.setBackground(this.checkBg);
                this.check.setColorFilter(accent);
            }
        }
    }

    private void showArchiveMoreMenu() {
        if (zipPath == null) return;
        File f = new File(zipPath);
        if (!f.exists()) return;
        FileItem item = new FileItem(f.getName(), f.getAbsolutePath(), f.length(),
                f.lastModified(), false, FormatUtils.guessMimeType(f.getName()), 0);
        FileActionMenuHelper.showForViewer(this, item, false, () -> {
            if (zipPath == null || !new File(zipPath).exists()) finish();
        }, (oldFile, newFile) -> {
            zipPath = newFile.getAbsolutePath();
            if (tvTitle != null) tvTitle.setText(newFile.getName());
        });
    }

    private int resolveEntryIcon(String name) {
        String l = name != null ? name.toLowerCase(Locale.US) : "";
        if (l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") || l.endsWith(".webp") || l.endsWith(".gif") || l.endsWith(".heic") || l.endsWith(".bmp")) {
            return R.drawable.ic_fl_image;
        }
        if (l.endsWith(".mp4") || l.endsWith(".mkv") || l.endsWith(".webm") || l.endsWith(".avi") || l.endsWith(".mov") || l.endsWith(".3gp")) {
            return R.drawable.ic_fl_video;
        }
        if (l.endsWith(".mp3") || l.endsWith(".m4a") || l.endsWith(".wav") || l.endsWith(".ogg") || l.endsWith(".flac") || l.endsWith(".aac") || l.endsWith(".opus")) {
            return R.drawable.ic_fl_music;
        }
        if (l.endsWith(".apk")) return R.drawable.ic_fl_apk;
        if (l.endsWith(".zip") || l.endsWith(".rar") || l.endsWith(".7z") || l.endsWith(".tar") || l.endsWith(".gz")) {
            return R.drawable.ic_fl_zip;
        }
        return R.drawable.ic_fl_doc;
    }

    private int resolveEntryTint(String name) {
        String l = name != null ? name.toLowerCase(Locale.US) : "";
        if (l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") || l.endsWith(".webp") || l.endsWith(".gif") || l.endsWith(".heic") || l.endsWith(".bmp")) {
            return this.getColor(R.color.kosh_slate);
        }
        if (l.endsWith(".mp4") || l.endsWith(".mkv") || l.endsWith(".webm") || l.endsWith(".avi") || l.endsWith(".mov") || l.endsWith(".3gp")) {
            return this.getColor(R.color.kosh_mauve);
        }
        if (l.endsWith(".mp3") || l.endsWith(".m4a") || l.endsWith(".wav") || l.endsWith(".ogg") || l.endsWith(".flac") || l.endsWith(".aac") || l.endsWith(".opus")) {
            return this.getColor(R.color.kosh_sage);
        }
        if (l.endsWith(".apk")) return this.getColor(R.color.kosh_sage);
        if (l.endsWith(".zip") || l.endsWith(".rar") || l.endsWith(".7z") || l.endsWith(".tar") || l.endsWith(".gz")) {
            return this.getColor(R.color.kosh_brass);
        }
        return this.getColor(R.color.kosh_clay);
    }

    private void showEntryActionSheet(final ZipEntryItem entry) {
        if (zipPath == null || entry == null) return;
        final String baseName = new File(entry.entryName).getName();
        final boolean selected = adapter.isSelected(entry.entryName);
        final int accent = AccentPalette.getAccentColor(this);
        final int iconRes = resolveEntryIcon(baseName);
        final int iconTint = resolveEntryTint(baseName);
        final String sizeStr = FormatUtils.formatSize(entry.size);
        final String parentRel = entry.entryName.contains("/")
                ? entry.entryName.substring(0, entry.entryName.lastIndexOf('/'))
                : "Archive root";

        List<FileActionMenuHelper.SheetAction> actions = Arrays.asList(
                new FileActionMenuHelper.SheetAction(
                        R.drawable.ic_lu_eye,
                        "Preview",
                        accent,
                        false,
                        () -> previewSingleEntry(entry, baseName)),
                new FileActionMenuHelper.SheetAction(
                        R.drawable.ic_fl_download,
                        "Extract",
                        this.getColor(R.color.kosh_sage),
                        false,
                        () -> extractSingleEntryToParent(entry, baseName)),
                new FileActionMenuHelper.SheetAction(
                        R.drawable.ic_fl_check,
                        selected ? "Deselect" : "Select",
                        selected ? this.getColor(R.color.kosh_brass) : 0,
                        false,
                        () -> {
                            adapter.toggle(entry.entryName);
                            updateExtractButton();
                        }),
                new FileActionMenuHelper.SheetAction(
                        R.drawable.ic_fl_info,
                        "Details",
                        0,
                        false,
                        () -> KoshDialog.info(
                                this,
                                iconRes,
                                baseName,
                                "Size: " + sizeStr + "\nPath: " + entry.entryName + "\nArchive: " + new File(zipPath).getName(),
                                "OK"))
        );

        FileActionMenuHelper.showCustomTwoColumnMenu(
                this,
                null,
                iconRes,
                iconTint,
                baseName,
                sizeStr + " · " + parentRel,
                actions,
                Collections.emptyList()
        );
    }

    private void previewSingleEntry(final ZipEntryItem entry, final String baseName) {
        io.execute(() -> {
            try {
                File dir = new File(getCacheDir(), "zip_preview");
                if (!dir.exists()) dir.mkdirs();
                File out = new File(dir, baseName);
                ZipEngine.extractSingleEntry(zipPath, entry.entryName, out);
                FileItem item = new FileItem(out.getName(), out.getAbsolutePath(), out.length(),
                        out.lastModified(), false, FormatUtils.guessMimeType(out.getName()), 0);
                main.post(() -> FileRouter.open(ZipViewerActivity.this, item, null));
            } catch (Throwable t) {
                main.post(() -> Toast.makeText(ZipViewerActivity.this, "Could not preview file", Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void extractSingleEntryToParent(final ZipEntryItem entry, final String baseName) {
        io.execute(() -> {
            try {
                File parentDir = new File(zipPath).getParentFile();
                if (parentDir == null) parentDir = getExternalFilesDir(null);
                File dest = new File(parentDir, baseName);
                int idx = 1;
                while (dest.exists()) {
                    int dot = baseName.lastIndexOf('.');
                    String n = dot > 0 ? baseName.substring(0, dot) + "_" + idx + baseName.substring(dot) : baseName + "_" + idx;
                    dest = new File(parentDir, n);
                    idx++;
                }
                final File finalDest = ZipEngine.extractSingleEntry(zipPath, entry.entryName, dest);
                main.post(() -> Toast.makeText(ZipViewerActivity.this, "Extracted: " + finalDest.getName(), Toast.LENGTH_SHORT).show());
            } catch (Throwable t) {
                main.post(() -> Toast.makeText(ZipViewerActivity.this, "Extract failed", Toast.LENGTH_SHORT).show());
            }
        });
    }

    private class ZipAdapter extends BaseAdapter {
        private final List<ZipEntryItem> items = new ArrayList<>();
        private final Set<String> selected = new HashSet<>();
        private final LayoutInflater inflater = LayoutInflater.from(ZipViewerActivity.this);
        private final int dp1 = ThemeHelper.dp(ZipViewerActivity.this, 1f);
        private final int dp12 = ThemeHelper.dp(ZipViewerActivity.this, 12f);
        private final float r20 = ThemeHelper.dp(ZipViewerActivity.this, 20f);
        private final int accent = AccentPalette.getAccentColor(ZipViewerActivity.this);
        private final boolean isNight = ThemeHelper.isNightActive(ZipViewerActivity.this);
        private final int cardColor = getColor(R.color.fy_card);
        private final int selCardColor = blendArgb(cardColor, accent, isNight ? 0.18f : 0.12f);
        private final int fillAlpha = isNight ? 38 : 28;
        private final int rimAlpha = isNight ? 68 : 48;

        private int blendArgb(int base, int overlay, float ratio) {
            float inv = 1f - ratio;
            int r = Math.round(((base >> 16) & 0xFF) * inv + ((overlay >> 16) & 0xFF) * ratio);
            int g = Math.round(((base >> 8) & 0xFF) * inv + ((overlay >> 8) & 0xFF) * ratio);
            int b = Math.round((base & 0xFF) * inv + (overlay & 0xFF) * ratio);
            return 0xFF000000 | (r << 16) | (g << 8) | b;
        }

        void setItems(List<ZipEntryItem> list) {
            items.clear();
            items.addAll(list);
            notifyDataSetChanged();
        }

        boolean isSelected(String name) { return selected.contains(name); }

        void toggle(String name) {
            if (selected.contains(name)) selected.remove(name);
            else selected.add(name);
            notifyDataSetChanged();
        }

        void toggleAll() {
            if (selected.size() == items.size()) selected.clear();
            else {
                selected.clear();
                for (ZipEntryItem e : items) selected.add(e.entryName);
            }
            notifyDataSetChanged();
        }

        int getSelectedCount() { return selected.size(); }
        List<String> getSelected() { return new ArrayList<>(selected); }

        @Override public int getCount() { return items.size(); }
        @Override public ZipEntryItem getItem(int pos) { return items.get(pos); }
        @Override public long getItemId(int pos) { return pos; }

        @Override
        public View getView(int pos, View cv, ViewGroup parent) {
            ZipHolder h;
            if (cv != null && cv.getTag() instanceof ZipHolder) {
                h = (ZipHolder) cv.getTag();
            } else {
                cv = inflater.inflate(R.layout.item_file_row, parent, false);
                h = new ZipHolder(cv, dp12, dp1, accent, isNight);
                cv.setTag(h);
            }

            ZipEntryItem item = items.get(pos);
            boolean isSel = selected.contains(item.entryName);

            String mime = FormatUtils.guessMimeType(item.displayName);
            if (h.icon != null) {
                h.icon.setImageResource(FormatUtils.iconForMime(item.isDirectory, mime, item.displayName));
            }
            int tint = item.isDirectory
                    ? accent
                    : getColor(FormatUtils.tintForMime(false, mime, item.displayName));
            if (h.lastBadgeTint != tint) {
                h.lastBadgeTint = tint;
                if (h.badge != null) {
                    h.badgeBg.setColor(ThemeHelper.withAlpha(tint, fillAlpha));
                    h.badgeBg.setStroke(dp1, ThemeHelper.withAlpha(tint, rimAlpha));
                }
                if (h.icon != null) h.icon.setColorFilter(tint);
            }

            if (h.name != null) h.name.setText(item.displayName);
            if (h.meta != null) {
                h.meta.setText(item.isDirectory ? item.entryName : FormatUtils.formatSize(item.size) + " · " + item.entryName);
            }
            int total = items.size();
            int posType = (total <= 1) ? 0 : (pos == 0 ? 1 : (pos == total - 1 ? 3 : 2));
            int cardState = (posType << 1) | (isSel ? 1 : 0);
            if (h.lastCardState != cardState) {
                h.lastCardState = cardState;
                if (h.check != null) h.check.setVisibility(isSel ? View.VISIBLE : View.GONE);
                float topR = (posType == 0 || posType == 1) ? r20 : 0f;
                float botR = (posType == 0 || posType == 3) ? r20 : 0f;
                h.rowBg.setCornerRadii(new float[]{topR, topR, topR, topR, botR, botR, botR, botR});
                h.rowBg.setColor(isSel ? selCardColor : cardColor);
                cv.setBackground(h.rowBg);
                if (h.divider != null) {
                    h.divider.setVisibility((posType == 1 || posType == 2) ? View.VISIBLE : View.GONE);
                }
            }
            return cv;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }
}
