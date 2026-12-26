package com.filey.manager.ui;

import android.graphics.drawable.GradientDrawable;
import android.app.Activity;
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
import com.filey.manager.engine.ZipEngine;
import com.filey.manager.model.ZipEntryItem;
import com.filey.manager.service.FileTaskService;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MotionSpec;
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

public class ZipOverlayController implements FileTaskService.TaskListener {
    public static final String EXTRA_ZIP_PATH = "extra_zip_path";

    private final Activity activity;
    private final View rootView;
    private final Runnable onClose;
    private Runnable onDataMutated;
    private boolean showing = false;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private String zipPath;
    private TextView tvTitle, tvSubtitle, tvEmpty, btnExtract, tvProgLabel;
    private View progressBanner;
    private ProgressBar pbExtract;
    private ZipAdapter adapter;

    public ZipOverlayController(Activity activity, ViewGroup parent, Runnable onClose) {
        this.activity = activity;
        this.onClose = onClose;
        this.rootView = LayoutInflater.from(activity).inflate(R.layout.activity_zip_viewer, parent, false);
        this.rootView.setClickable(true);

        tvTitle = rootView.findViewById(R.id.tv_zip_title);
        tvSubtitle = rootView.findViewById(R.id.tv_zip_subtitle);
        tvEmpty = rootView.findViewById(R.id.tv_zip_empty);
        btnExtract = rootView.findViewById(R.id.btn_zip_extract);
        progressBanner = rootView.findViewById(R.id.zip_progress_banner);
        tvProgLabel = rootView.findViewById(R.id.tv_zip_progress_label);
        pbExtract = rootView.findViewById(R.id.pb_zip_extract);
        ListView lv = rootView.findViewById(R.id.lv_zip_entries);

        int accent = AccentPalette.getAccentColor(activity);
        if (btnExtract.getBackground() != null) {
            btnExtract.getBackground().mutate().setTint(accent);
        }
        btnExtract.setTextColor(AccentPalette.getOnAccentColor(activity));

        View btnBack = rootView.findViewById(R.id.btn_zip_back);
        View btnSelAll = rootView.findViewById(R.id.btn_zip_select_all);
        View btnMore = rootView.findViewById(R.id.btn_zip_more);
        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnSelAll);
        ThemeHelper.applyPressScale(btnMore);
        btnMore.setOnClickListener(v -> showArchiveMoreMenu());
        ThemeHelper.applyPressScale(btnExtract);

        adapter = new ZipAdapter();
        lv.setAdapter(adapter);
        lv.setOnItemClickListener((parentView, view, pos, id) -> {
            ZipEntryItem entry = adapter.getItem(pos);
            if (entry == null) return;
            if (entry.isDirectory) {
                adapter.toggle(entry.entryName);
                updateExtractButton();
            } else {
                showEntryActionSheet(entry);
            }
        });

        btnBack.setOnClickListener(v -> close());
        btnSelAll.setOnClickListener(v -> {
            adapter.toggleAll();
            updateExtractButton();
        });
        rootView.findViewById(R.id.btn_zip_progress_cancel).setOnClickListener(v ->
                FileTaskService.cancelCurrent(activity));

        btnExtract.setOnClickListener(v -> {
            if (zipPath == null) return;
            List<String> sel = adapter.getSelected();
            MotionSpec.slideInFromTop(progressBanner, 14f, MotionSpec.DUR_SHORT);
            pbExtract.setProgress(0);
            tvProgLabel.setText("Extracting...");
            FileTaskService.startExtract(activity, zipPath, sel);
        });
    }

    public View getView() { return rootView; }
    public boolean isShowing() { return showing; }
    public void setOnDataMutated(Runnable r) { this.onDataMutated = r; }

    public void show(String path) {
        if (path == null || path.isEmpty()) return;
        this.zipPath = path;
        this.showing = true;
        File f = new File(zipPath);
        tvTitle.setText(f.getName());
        tvSubtitle.setText(FormatUtils.formatSize(f.length()));
        progressBanner.setVisibility(View.GONE);
        tvEmpty.setVisibility(View.GONE);
        FileTaskService.addListener(this);
        loadEntries();
    }

    public void close() {
        if (!showing) return;
        showing = false;
        FileTaskService.removeListener(this);
        if (onClose != null) onClose.run();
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
                    Toast.makeText(activity, "Invalid or unsupported archive", Toast.LENGTH_SHORT).show();
                    close();
                });
            }
        });
    }

    private void updateExtractButton() {
        int n = adapter.getSelectedCount();
        if (n > 0) {
            btnExtract.setText(activity.getString(R.string.action_extract_selected) + " (" + n + ")");
        } else {
            btnExtract.setText(R.string.action_extract_all);
        }
    }

    @Override
    public void onTaskProgress(String label, int percent) {
        if (progressBanner.getVisibility() != View.VISIBLE) MotionSpec.slideInFromTop(progressBanner, 14f, MotionSpec.DUR_SHORT);
        tvProgLabel.setText(label);
        pbExtract.setProgress(percent);
    }

    @Override
    public void onTaskFinished(boolean success, String message) {
        MotionSpec.slideOutToTop(progressBanner, 12f, 160L);
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }

    private static final class ZipHolder {
        final View badge;
        final ImageView icon;
        final ImageView check;
        final TextView name;
        final TextView meta;
        final GradientDrawable badgeBg;
        final GradientDrawable checkBg;
        int lastBadgeTint = 0;
        int lastSelState = -1;

        ZipHolder(View cv, int dp12, int dp1, int accent, boolean isNight) {
            this.badge = cv.findViewById(R.id.badge_file_icon);
            View thumb = cv.findViewById(R.id.iv_file_thumb);
            this.icon = cv.findViewById(R.id.iv_file_icon);
            this.check = cv.findViewById(R.id.iv_file_check);
            View star = cv.findViewById(R.id.iv_file_star);
            View more = cv.findViewById(R.id.btn_file_more);
            this.name = cv.findViewById(R.id.tv_file_name);
            this.meta = cv.findViewById(R.id.tv_file_meta);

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
        FileActionMenuHelper.showForViewer(activity, item, false, () -> {
            if (onDataMutated != null) onDataMutated.run();
            if (zipPath == null || !new File(zipPath).exists()) close();
        }, (oldFile, newFile) -> {
            zipPath = newFile.getAbsolutePath();
            if (tvTitle != null) tvTitle.setText(newFile.getName());
            if (onDataMutated != null) onDataMutated.run();
        });
    }

    private int resolveEntryIcon(String name) {
        String l = name != null ? name.toLowerCase(Locale.US) : "";
        if (l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") || l.endsWith(".webp") || l.endsWith(".gif") || l.endsWith(".heic") || l.endsWith(".bmp")) {
            return R.drawable.ic_kosh_image;
        }
        if (l.endsWith(".mp4") || l.endsWith(".mkv") || l.endsWith(".webm") || l.endsWith(".avi") || l.endsWith(".mov") || l.endsWith(".3gp")) {
            return R.drawable.ic_kosh_film;
        }
        if (l.endsWith(".mp3") || l.endsWith(".m4a") || l.endsWith(".wav") || l.endsWith(".ogg") || l.endsWith(".flac") || l.endsWith(".aac") || l.endsWith(".opus")) {
            return R.drawable.ic_kosh_music;
        }
        if (l.endsWith(".apk")) return R.drawable.ic_kosh_apk;
        if (l.endsWith(".zip") || l.endsWith(".rar") || l.endsWith(".7z") || l.endsWith(".tar") || l.endsWith(".gz")) {
            return R.drawable.ic_kosh_archive;
        }
        return R.drawable.ic_kosh_file;
    }

    private int resolveEntryTint(String name) {
        String l = name != null ? name.toLowerCase(Locale.US) : "";
        if (l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") || l.endsWith(".webp") || l.endsWith(".gif") || l.endsWith(".heic") || l.endsWith(".bmp")) {
            return activity.getColor(R.color.kosh_slate);
        }
        if (l.endsWith(".mp4") || l.endsWith(".mkv") || l.endsWith(".webm") || l.endsWith(".avi") || l.endsWith(".mov") || l.endsWith(".3gp")) {
            return activity.getColor(R.color.kosh_mauve);
        }
        if (l.endsWith(".mp3") || l.endsWith(".m4a") || l.endsWith(".wav") || l.endsWith(".ogg") || l.endsWith(".flac") || l.endsWith(".aac") || l.endsWith(".opus")) {
            return activity.getColor(R.color.kosh_sage);
        }
        if (l.endsWith(".apk")) return activity.getColor(R.color.kosh_sage);
        if (l.endsWith(".zip") || l.endsWith(".rar") || l.endsWith(".7z") || l.endsWith(".tar") || l.endsWith(".gz")) {
            return activity.getColor(R.color.kosh_brass);
        }
        return activity.getColor(R.color.kosh_clay);
    }

    private void showEntryActionSheet(final ZipEntryItem entry) {
        if (zipPath == null || entry == null) return;
        final String baseName = new File(entry.entryName).getName();
        final boolean selected = adapter.isSelected(entry.entryName);
        final int accent = AccentPalette.getAccentColor(activity);
        final int iconRes = resolveEntryIcon(baseName);
        final int iconTint = resolveEntryTint(baseName);
        final String sizeStr = FormatUtils.formatSize(entry.size);
        final String parentRel = entry.entryName.contains("/")
                ? entry.entryName.substring(0, entry.entryName.lastIndexOf('/'))
                : "Archive root";

        List<FileActionMenuHelper.SheetAction> actions = Arrays.asList(
                new FileActionMenuHelper.SheetAction(
                        R.drawable.ic_kosh_eye,
                        "Preview / Open",
                        accent,
                        false,
                        () -> previewSingleEntry(entry, baseName)),
                new FileActionMenuHelper.SheetAction(
                        R.drawable.ic_kosh_download,
                        "Extract here",
                        activity.getColor(R.color.kosh_sage),
                        false,
                        () -> extractSingleEntryToParent(entry, baseName)),
                new FileActionMenuHelper.SheetAction(
                        R.drawable.ic_kosh_check,
                        selected ? "Deselect" : "Select",
                        selected ? activity.getColor(R.color.kosh_brass) : 0,
                        false,
                        () -> {
                            adapter.toggle(entry.entryName);
                            updateExtractButton();
                        }),
                new FileActionMenuHelper.SheetAction(
                        R.drawable.ic_kosh_info,
                        "Details",
                        0,
                        false,
                        () -> KoshDialog.info(
                                activity,
                                iconRes,
                                baseName,
                                "Size: " + sizeStr + "\nPath: " + entry.entryName + "\nArchive: " + new File(zipPath).getName(),
                                "OK"))
        );

        FileActionMenuHelper.showCustomTwoColumnMenu(
                activity,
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
                File dir = new File(activity.getCacheDir(), "zip_preview");
                if (!dir.exists()) dir.mkdirs();
                File out = new File(dir, baseName);
                ZipEngine.extractSingleEntry(zipPath, entry.entryName, out);
                FileItem item = new FileItem(out.getName(), out.getAbsolutePath(), out.length(),
                        out.lastModified(), false, FormatUtils.guessMimeType(out.getName()), 0);
                main.post(() -> FileRouter.open(activity, item, null));
            } catch (Throwable t) {
                main.post(() -> Toast.makeText(activity, "Could not preview file", Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void extractSingleEntryToParent(final ZipEntryItem entry, final String baseName) {
        io.execute(() -> {
            try {
                File parentDir = new File(zipPath).getParentFile();
                if (parentDir == null) parentDir = activity.getExternalFilesDir(null);
                File dest = new File(parentDir, baseName);
                int idx = 1;
                while (dest.exists()) {
                    int dot = baseName.lastIndexOf('.');
                    String n = dot > 0 ? baseName.substring(0, dot) + "_" + idx + baseName.substring(dot) : baseName + "_" + idx;
                    dest = new File(parentDir, n);
                    idx++;
                }
                final File finalDest = ZipEngine.extractSingleEntry(zipPath, entry.entryName, dest);
                main.post(() -> {
                    if (onDataMutated != null) onDataMutated.run();
                    Toast.makeText(activity, "Extracted: " + finalDest.getName(), Toast.LENGTH_SHORT).show();
                });
            } catch (Throwable t) {
                main.post(() -> Toast.makeText(activity, "Extract failed", Toast.LENGTH_SHORT).show());
            }
        });
    }

    private class ZipAdapter extends BaseAdapter {
        private final List<ZipEntryItem> items = new ArrayList<>();
        private final Set<String> selected = new HashSet<>();
        private final LayoutInflater inflater = LayoutInflater.from(activity);
        private final int dp1 = ThemeHelper.dp(activity, 1f);
        private final int dp12 = ThemeHelper.dp(activity, 12f);
        private final int accent = AccentPalette.getAccentColor(activity);
        private final boolean isNight = ThemeHelper.isNightActive(activity);
        private final int fillAlpha = isNight ? 38 : 28;
        private final int rimAlpha = isNight ? 68 : 48;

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
                    : activity.getColor(FormatUtils.tintForMime(false, mime, item.displayName));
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
            int selState = isSel ? 1 : 0;
            if (h.lastSelState != selState) {
                h.lastSelState = selState;
                if (h.check != null) h.check.setVisibility(isSel ? View.VISIBLE : View.GONE);
                cv.setBackgroundResource(isSel ? R.drawable.bg_selected_row : R.drawable.bg_flagship_card);
            }
            return cv;
        }
    }

    public void destroy() {
        FileTaskService.removeListener(this);
        io.shutdownNow();
    }
}
