package com.filey.manager.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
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
import com.filey.manager.data.TrashStore;
import com.filey.manager.engine.ThumbnailLoader;
import com.filey.manager.model.FileItem;
import com.filey.manager.ui.view.KoshCheckCircle;
import com.filey.manager.ui.view.KoshDialog;
import com.filey.manager.ui.view.KoshProgressSheet;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FileRouter;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Single-Activity In-Window Trash Bin Controller (Google-Files architecture):
 * - Hosted inside MainActivity's in_window_host for <16ms instant return.
 * - Uses recycled ListView + ViewHolder + static ViewOutlineProvider + fling-aware ThumbnailLoader.
 */
public class TrashPaneController {
    private final Activity activity;
    private final View rootView;
    private final Runnable onBack;
    private Runnable onDataMutated;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private final TextView tvTitle, tvSub, btnSelectToggle;
    private final ImageView ivBack;
    private final View barSelectAll, divSelectAll, boxEmpty;
    private final KoshCheckCircle chkAll;
    private final TextView tvAllLabel, tvAllMeta;
    private final ListView lvTrash;
    private final TextView btnEmptyAll, btnRestoreSel, btnDeleteSel;
    private final View barMultiActions;

    private final TrashListAdapter adapter;
    private List<TrashStore.TrashItem> items = new ArrayList<>();
    private final List<Object> displayRows = new ArrayList<>();
    private final Set<Long> selectedIds = new HashSet<>();
    private boolean selectionMode = false;
    private long totalTrashBytes = 0L;

    public TrashPaneController(Activity activity, ViewGroup parent, Runnable onBack) {
        this.activity = activity;
        this.onBack = onBack;
        this.rootView = LayoutInflater.from(activity).inflate(R.layout.pane_trash, parent, false);

        ThumbnailLoader.init(activity);

        tvTitle = rootView.findViewById(R.id.tv_trash_title);
        tvSub = rootView.findViewById(R.id.tv_trash_sub);
        btnSelectToggle = rootView.findViewById(R.id.btn_trash_select_toggle);
        ivBack = rootView.findViewById(R.id.iv_trash_back);
        barSelectAll = rootView.findViewById(R.id.bar_trash_select_all);
        divSelectAll = rootView.findViewById(R.id.div_trash_select_all);
        chkAll = rootView.findViewById(R.id.chk_trash_all);
        tvAllLabel = rootView.findViewById(R.id.tv_trash_all_label);
        tvAllMeta = rootView.findViewById(R.id.tv_trash_all_meta);
        boxEmpty = rootView.findViewById(R.id.box_trash_empty);
        lvTrash = rootView.findViewById(R.id.lv_trash_items);
        btnEmptyAll = rootView.findViewById(R.id.btn_trash_empty_all);
        barMultiActions = rootView.findViewById(R.id.bar_trash_multi_actions);
        btnRestoreSel = rootView.findViewById(R.id.btn_trash_restore_sel);
        btnDeleteSel = rootView.findViewById(R.id.btn_trash_delete_sel);

        applyAccents();

        View btnBack = rootView.findViewById(R.id.btn_trash_back);
        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnSelectToggle);
        ThemeHelper.applyPressScale(btnEmptyAll);
        ThemeHelper.applyPressScale(btnRestoreSel);
        ThemeHelper.applyPressScale(btnDeleteSel);

        btnBack.setOnClickListener(v -> handleBack());
        btnSelectToggle.setOnClickListener(v -> {
            if (selectionMode) exitSelectionMode();
            else enterSelectionMode();
        });
        barSelectAll.setOnClickListener(v -> toggleSelectAll());
        btnEmptyAll.setOnClickListener(v -> confirmEmptyTrash());
        btnRestoreSel.setOnClickListener(v -> restoreSelected());
        btnDeleteSel.setOnClickListener(v -> confirmDeleteSelected());

        adapter = new TrashListAdapter();
        lvTrash.setAdapter(adapter);
        lvTrash.setOnScrollListener(ThumbnailLoader.createScrollFlingListener());
    }

    public View getView() {
        return rootView;
    }

    public void setOnDataMutated(Runnable r) {
        this.onDataMutated = r;
    }

    public void onShow() {
        applyAccents();
        adapter.refreshTheme();
        loadTrash();
    }

    public void refreshActiveList() {
        loadTrash();
    }

    public void onHide() {
        ThumbnailLoader.setScrollFling(false);
        if (selectionMode) exitSelectionMode();
    }

    public void handleBack() {
        if (selectionMode) {
            exitSelectionMode();
        } else if (onBack != null) {
            onBack.run();
        }
    }

    public void destroy() {
        io.shutdownNow();
    }

    private void applyAccents() {
        int accent = AccentPalette.getAccentColor(activity);
        ThemeHelper.tintBadge(rootView.findViewById(R.id.badge_trash_empty),
                (ImageView) rootView.findViewById(R.id.iv_trash_empty), accent, activity);
        GradientDrawable restoreBg = new GradientDrawable();
        restoreBg.setColor(accent);
        restoreBg.setCornerRadius(ThemeHelper.dp(activity, 22f));
        btnRestoreSel.setBackground(restoreBg);
        btnRestoreSel.setTextColor(AccentPalette.getOnAccentColor(activity));
    }

    private void notifyMutated() {
        if (onDataMutated != null) onDataMutated.run();
    }

    private void loadTrash() {
        io.execute(() -> {
            List<TrashStore.TrashItem> all = TrashStore.get(activity).listAllAndPurgeExpired();
            long total = 0L;
            for (TrashStore.TrashItem it : all) total += it.size;
            final long finalTotal = total;

            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            long startOfToday = cal.getTimeInMillis();

            List<TrashStore.TrashItem> today = new ArrayList<>();
            List<TrashStore.TrashItem> earlier = new ArrayList<>();
            for (TrashStore.TrashItem it : all) {
                if (it.deletedAt >= startOfToday) today.add(it);
                else earlier.add(it);
            }
            List<Object> rows = new ArrayList<>(all.size() + 2);
            if (!today.isEmpty()) {
                rows.add("DELETED TODAY (" + today.size() + ")");
                rows.addAll(today);
            }
            if (!earlier.isEmpty()) {
                rows.add("EARLIER (" + earlier.size() + ")");
                rows.addAll(earlier);
            }

            main.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                items = all;
                totalTrashBytes = finalTotal;
                displayRows.clear();
                displayRows.addAll(rows);

                Set<Long> validIds = new HashSet<>();
                for (TrashStore.TrashItem it : all) validIds.add(it.id);
                selectedIds.retainAll(validIds);
                if (all.isEmpty()) {
                    selectionMode = false;
                    selectedIds.clear();
                }

                boolean empty = all.isEmpty();
                boxEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
                lvTrash.setVisibility(empty ? View.GONE : View.VISIBLE);
                barSelectAll.setVisibility(empty ? View.GONE : View.VISIBLE);
                divSelectAll.setVisibility(empty ? View.GONE : View.VISIBLE);
                btnSelectToggle.setVisibility(empty ? View.GONE : View.VISIBLE);

                ThumbnailLoader.setScrollFling(false);
                adapter.notifyDataSetChanged();
                syncChromeAndSelectionUi();
            });
        });
    }

    private void enterSelectionMode() {
        if (items.isEmpty()) return;
        selectionMode = true;
        adapter.notifyDataSetChanged();
        syncChromeAndSelectionUi();
    }

    private void exitSelectionMode() {
        selectionMode = false;
        selectedIds.clear();
        adapter.notifyDataSetChanged();
        syncChromeAndSelectionUi();
    }

    private void toggleSelectAll() {
        if (items.isEmpty()) return;
        if (selectedIds.size() == items.size()) {
            selectedIds.clear();
            selectionMode = false;
        } else {
            selectionMode = true;
            selectedIds.clear();
            for (TrashStore.TrashItem it : items) selectedIds.add(it.id);
        }
        adapter.notifyDataSetChanged();
        syncChromeAndSelectionUi();
    }

    private void toggleItemSelection(long id) {
        if (selectedIds.contains(id)) {
            selectedIds.remove(id);
            if (selectedIds.isEmpty()) selectionMode = false;
        } else {
            selectionMode = true;
            selectedIds.add(id);
        }
        adapter.notifyDataSetChanged();
        syncChromeAndSelectionUi();
    }

    private void syncChromeAndSelectionUi() {
        int totalCount = items.size();
        int selCount = selectedIds.size();
        String totalSz = FormatUtils.formatSize(totalTrashBytes);

        if (selectionMode) {
            ivBack.setImageResource(R.drawable.ic_kosh_x);
            tvTitle.setText(selCount == 0 ? "Select items" : (selCount + " selected"));
            long selBytes = 0L;
            for (TrashStore.TrashItem it : items) {
                if (selectedIds.contains(it.id)) selBytes += it.size;
            }
            tvSub.setText(selCount == 0 ? "" : FormatUtils.formatSize(selBytes));
            btnSelectToggle.setText("Done");
        } else {
            ivBack.setImageResource(R.drawable.ic_kosh_arrow_l);
            tvTitle.setText("Trash");
            if (totalCount == 0) {
                tvSub.setText("0 items");
            } else {
                tvSub.setText(totalCount + (totalCount == 1 ? " item" : " items")
                        + " \u00B7 " + totalSz);
            }
            btnSelectToggle.setText("Select");
        }

        boolean allSelected = totalCount > 0 && selCount == totalCount;
        chkAll.setChecked(allSelected);
        tvAllLabel.setText(allSelected ? "Deselect all" : "All items");
        tvAllMeta.setText(totalCount + (totalCount == 1 ? " item \u00B7 " : " items \u00B7 ") + totalSz);

        if (selectionMode && selCount > 0) {
            btnEmptyAll.setVisibility(View.GONE);
            if (barMultiActions.getVisibility() != View.VISIBLE) {
                MotionSpec.slideInOpaqueFromBottom(barMultiActions, 64f, 180L);
            }
            btnRestoreSel.setText("Restore (" + selCount + ")");
            btnDeleteSel.setText("Delete (" + selCount + ")");
        } else {
            if (barMultiActions.getVisibility() == View.VISIBLE) {
                MotionSpec.slideOutOpaqueToBottom(barMultiActions, 64f, 150L, null);
            }
            if (btnEmptyAll.getVisibility() != View.VISIBLE) {
                btnEmptyAll.setAlpha(1f); btnEmptyAll.setVisibility(View.VISIBLE);
            }
            if (totalCount == 0) {
                btnEmptyAll.setText("Empty trash");
                btnEmptyAll.setAlpha(0.4f);
                btnEmptyAll.setEnabled(false);
            } else {
                btnEmptyAll.setText("Empty trash \u00B7 " + totalSz);
                btnEmptyAll.setAlpha(1f);
                btnEmptyAll.setEnabled(true);
            }
        }
    }

    private void previewTrashedItem(TrashStore.TrashItem item) {
        if (item.isDirectory) {
            showItemOptionsDialog(item);
            return;
        }
        File f = new File(item.trashPath);
        if (!f.exists()) {
            Toast.makeText(activity, "File no longer exists in trash", Toast.LENGTH_SHORT).show();
            loadTrash();
            return;
        }
        String mime = item.mimeType != null && !item.mimeType.isEmpty()
                ? item.mimeType : FormatUtils.guessMimeType(item.name);
        FileItem tempItem = new FileItem(
                item.name, item.trashPath, item.size, item.deletedAt, false, mime, 0);

        List<FileItem> siblings = new ArrayList<>();
        if (mime.startsWith("image/")) {
            for (TrashStore.TrashItem it : items) {
                if (!it.isDirectory && it.mimeType != null && it.mimeType.startsWith("image/")) {
                    siblings.add(new FileItem(
                            it.name, it.trashPath, it.size, it.deletedAt, false, it.mimeType, 0));
                }
            }
        }
        FileRouter.open(activity, tempItem, siblings);
    }

    private void showItemOptionsDialog(TrashStore.TrashItem item) {
        int accent = AccentPalette.getAccentColor(activity);
        int dangerColor = activity.getColor(R.color.kosh_brick);
        List<FileActionMenuHelper.SheetAction> primary = new ArrayList<>();
        if (!item.isDirectory) {
            primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_eye, "Preview", accent, false,
                    () -> previewTrashedItem(item)));
        }
        primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_undo, "Restore", accent, false,
                () -> restoreSingle(item)));

        List<FileActionMenuHelper.SheetAction> danger = new ArrayList<>();
        danger.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_x, "Delete forever", dangerColor, true,
                () -> KoshDialog.confirm(activity, R.drawable.ic_kosh_x, true,
                        "Delete permanently?",
                        "Delete \"" + item.name + "\" forever? This cannot be undone.",
                        "Delete forever", () -> deleteSingleForever(item))));

        String origin = formatOriginFolder(item.originalPath);
        String sub = FormatUtils.formatSize(item.size) + (origin.isEmpty() ? "" : " \u00B7 " + origin);
        FileActionMenuHelper.showCustomTwoColumnMenu(
                activity, null, R.drawable.ic_kosh_trash, dangerColor,
                item.name, sub, primary, danger);
    }

    private String formatOriginFolder(String originalPath) {
        if (originalPath == null || originalPath.isEmpty()) return "";
        File parent = new File(originalPath).getParentFile();
        if (parent == null) return "";
        String p = parent.getAbsolutePath();
        String ext = Environment.getExternalStorageDirectory().getAbsolutePath();
        if (p.equals(ext)) return "Internal storage";
        if (p.startsWith(ext + "/")) return p.substring(ext.length() + 1);
        return parent.getName();
    }

    private void restoreSingle(TrashStore.TrashItem item) {
        io.execute(() -> {
            int n = TrashStore.get(activity).restore(Collections.singletonList(item));
            main.post(() -> {
                Toast.makeText(activity, n > 0 ? "Restored " + item.name : "Restore failed",
                        Toast.LENGTH_SHORT).show();
                notifyMutated();
                loadTrash();
            });
        });
    }

    private void deleteSingleForever(TrashStore.TrashItem item) {
        io.execute(() -> {
            TrashStore.get(activity).deleteForever(Collections.singletonList(item));
            main.post(() -> {
                Toast.makeText(activity, "Deleted permanently", Toast.LENGTH_SHORT).show();
                notifyMutated();
                loadTrash();
            });
        });
    }

    private void restoreSelected() {
        List<TrashStore.TrashItem> batch = getSelectedItems();
        if (batch.isEmpty()) return;
        final AtomicBoolean cancel = new AtomicBoolean(false);
        final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_kosh_undo, false,
                "Restoring " + batch.size() + (batch.size() == 1 ? " item…" : " items…"),
                false, () -> cancel.set(true));
        io.execute(() -> {
            int n = TrashStore.get(activity).restoreWithProgress(batch, cancel, (d, t, name) -> {
                if (sheet != null) sheet.updateItemProgress(d, t, name);
            });
            main.post(() -> {
                if (sheet != null) sheet.dismissSafely();
                selectedIds.clear();
                selectionMode = false;
                Toast.makeText(activity, n > 0 ? ("Restored " + n + (n == 1 ? " item" : " items"))
                        : "Restore failed", Toast.LENGTH_SHORT).show();
                notifyMutated();
                loadTrash();
            });
        });
    }

    private void confirmDeleteSelected() {
        List<TrashStore.TrashItem> batch = getSelectedItems();
        if (batch.isEmpty()) return;
        long bytes = 0L;
        for (TrashStore.TrashItem it : batch) bytes += it.size;
        String msg = "Permanently delete " + batch.size()
                + (batch.size() == 1 ? " item" : " items")
                + " (" + FormatUtils.formatSize(bytes) + ")? This cannot be undone.";
        KoshDialog.confirm(activity, R.drawable.ic_kosh_trash, true,
                "Delete permanently?", msg, "Delete forever",
                () -> {
                    final AtomicBoolean cancel = new AtomicBoolean(false);
                    final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_kosh_x, true,
                            "Deleting " + batch.size() + (batch.size() == 1 ? " item…" : " items…"),
                            false, () -> cancel.set(true));
                    io.execute(() -> {
                        TrashStore.get(activity).deleteForeverWithProgress(batch, cancel, (d, t, name) -> {
                            if (sheet != null) sheet.updateItemProgress(d, t, name);
                        });
                        main.post(() -> {
                            if (sheet != null) sheet.dismissSafely();
                            selectedIds.clear();
                            selectionMode = false;
                            Toast.makeText(activity, "Deleted permanently", Toast.LENGTH_SHORT).show();
                            notifyMutated();
                            loadTrash();
                        });
                    });
                });
    }

    private void confirmEmptyTrash() {
        if (items.isEmpty()) return;
        KoshDialog.confirm(activity, R.drawable.ic_kosh_trash, true,
                "Empty trash?",
                "All " + items.size() + " items (" + FormatUtils.formatSize(totalTrashBytes)
                        + ") will be permanently deleted. This cannot be undone.",
                "Empty trash",
                () -> {
                    final AtomicBoolean cancel = new AtomicBoolean(false);
                    final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_kosh_trash, true,
                            "Emptying Trash…", false, () -> cancel.set(true));
                    io.execute(() -> {
                        TrashStore.get(activity).emptyTrashWithProgress(cancel, (d, t, name) -> {
                            if (sheet != null) sheet.updateItemProgress(d, t, name);
                        });
                        main.post(() -> {
                            if (sheet != null) sheet.dismissSafely();
                            selectedIds.clear();
                            selectionMode = false;
                            Toast.makeText(activity, "Trash emptied", Toast.LENGTH_SHORT).show();
                            notifyMutated();
                            loadTrash();
                        });
                    });
                });
    }

    private List<TrashStore.TrashItem> getSelectedItems() {
        List<TrashStore.TrashItem> out = new ArrayList<>();
        for (TrashStore.TrashItem it : items) {
            if (selectedIds.contains(it.id)) out.add(it);
        }
        return out;
    }

    // ==================== Recycled 120fps Trash List Adapter ====================

    private static final int TYPE_HEADER = 0;
    private static final int TYPE_TRASH_ITEM = 1;

    private static final class TrashHolder {
        final LinearLayout card;
        final FrameLayout thumbBox;
        final ImageView ivFallback;
        final TextView tvPdf;
        final ImageView ivThumb;
        final FrameLayout playDot;
        final TextView tvName;
        final TextView tvMeta;
        final TextView tvOrigin;
        final TextView btnRestore;
        final KoshCheckCircle chk;
        final GradientDrawable badgeBg;
        final GradientDrawable restoreBg;
        TrashStore.TrashItem boundItem;
        int lastTint = 0;
        int lastAccent = 0;

        TrashHolder(LinearLayout card, FrameLayout thumbBox, ImageView ivFallback, TextView tvPdf,
                    ImageView ivThumb, FrameLayout playDot, TextView tvName, TextView tvMeta,
                    TextView tvOrigin, TextView btnRestore, KoshCheckCircle chk,
                    GradientDrawable badgeBg, GradientDrawable restoreBg) {
            this.card = card;
            this.thumbBox = thumbBox;
            this.ivFallback = ivFallback;
            this.tvPdf = tvPdf;
            this.ivThumb = ivThumb;
            this.playDot = playDot;
            this.tvName = tvName;
            this.tvMeta = tvMeta;
            this.tvOrigin = tvOrigin;
            this.btnRestore = btnRestore;
            this.chk = chk;
            this.badgeBg = badgeBg;
            this.restoreBg = restoreBg;
        }
    }

    private final class TrashListAdapter extends BaseAdapter {
        private final int dp1 = ThemeHelper.dp(activity, 1f);
        private final int dp3 = ThemeHelper.dp(activity, 3f);
        private final int dp4 = ThemeHelper.dp(activity, 4f);
        private final int dp6 = ThemeHelper.dp(activity, 6f);
        private final int dp8 = ThemeHelper.dp(activity, 8f);
        private final int dp9 = ThemeHelper.dp(activity, 9f);
        private final int dp10 = ThemeHelper.dp(activity, 10f);
        private final int dp11 = ThemeHelper.dp(activity, 11f);
        private final int dp12 = ThemeHelper.dp(activity, 12f);
        private final int dp18 = ThemeHelper.dp(activity, 18f);
        private final int dp20 = ThemeHelper.dp(activity, 20f);
        private final int dp22 = ThemeHelper.dp(activity, 22f);
        private final int dp30 = ThemeHelper.dp(activity, 30f);
        private final int dp32 = ThemeHelper.dp(activity, 32f);
        private final int dp48 = ThemeHelper.dp(activity, 48f);

        private int accent;
        private boolean isNight;
        private int colPrimary, colSecondary, colTertiary, colBrick;
        private int colSlate, colMauve, colSage, colBrass, colClay;

        private final ViewOutlineProvider thumbOutline = new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp12);
            }
        };

        TrashListAdapter() {
            refreshTheme();
        }

        void refreshTheme() {
            accent = AccentPalette.getAccentColor(activity);
            isNight = ThemeHelper.isNightActive(activity);
            colPrimary = activity.getColor(R.color.text_primary);
            colSecondary = activity.getColor(R.color.text_secondary);
            colTertiary = activity.getColor(R.color.text_tertiary);
            colBrick = activity.getColor(R.color.kosh_brick);
            colSlate = activity.getColor(R.color.kosh_slate);
            colMauve = activity.getColor(R.color.kosh_mauve);
            colSage = activity.getColor(R.color.kosh_sage);
            colBrass = activity.getColor(R.color.kosh_brass);
            colClay = activity.getColor(R.color.kosh_clay);
        }

        @Override public int getCount() { return displayRows.size(); }
        @Override public Object getItem(int pos) { return displayRows.get(pos); }
        @Override public long getItemId(int pos) { return pos; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int pos) {
            return (displayRows.get(pos) instanceof String) ? TYPE_HEADER : TYPE_TRASH_ITEM;
        }
        @Override public boolean isEnabled(int pos) {
            return displayRows.get(pos) instanceof TrashStore.TrashItem;
        }

        @Override
        public View getView(int pos, View cv, ViewGroup parent) {
            Object obj = displayRows.get(pos);
            if (obj instanceof String) {
                TextView lbl;
                if (cv instanceof TextView) {
                    lbl = (TextView) cv;
                } else {
                    lbl = new TextView(activity);
                    lbl.setTextSize(10.5f);
                    lbl.setLetterSpacing(0.12f);
                    lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                    lbl.setTextColor(colTertiary);
                    lbl.setPadding(dp4, dp12, 0, dp8);
                }
                lbl.setText((String) obj);
                return lbl;
            }

            TrashHolder h;
            FrameLayout wrap;
            if (cv instanceof FrameLayout && cv.getTag() instanceof TrashHolder) {
                wrap = (FrameLayout) cv;
                h = (TrashHolder) cv.getTag();
            } else {
                wrap = new FrameLayout(activity);
                wrap.setPadding(0, 0, 0, dp8);

                LinearLayout card = new LinearLayout(activity);
                card.setOrientation(LinearLayout.HORIZONTAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setBackgroundResource(R.drawable.bg_flagship_card);
                card.setPadding(dp10, dp9, dp10, dp9);

                // 48dp rounded thumbnail container
                FrameLayout thumbBox = new FrameLayout(activity);
                GradientDrawable badgeBg = new GradientDrawable();
                badgeBg.setShape(GradientDrawable.RECTANGLE);
                badgeBg.setCornerRadius(dp12);
                thumbBox.setBackground(badgeBg);
                thumbBox.setClipToOutline(true);
                thumbBox.setOutlineProvider(thumbOutline);

                ImageView ivFallback = new ImageView(activity);
                thumbBox.addView(ivFallback, new FrameLayout.LayoutParams(dp22, dp22, Gravity.CENTER));

                TextView tvPdf = new TextView(activity);
                tvPdf.setText("PDF");
                tvPdf.setTextColor(Color.WHITE);
                tvPdf.setTextSize(10f);
                tvPdf.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                tvPdf.setGravity(Gravity.CENTER);
                GradientDrawable pdfBg = new GradientDrawable();
                pdfBg.setColor(0xFFC94A4A);
                pdfBg.setCornerRadius(dp6);
                tvPdf.setBackground(pdfBg);
                tvPdf.setVisibility(View.GONE);
                thumbBox.addView(tvPdf, new FrameLayout.LayoutParams(dp32, dp20, Gravity.CENTER));

                ImageView ivThumb = new ImageView(activity);
                ivThumb.setVisibility(View.GONE);
                thumbBox.addView(ivThumb, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

                FrameLayout playDot = new FrameLayout(activity);
                GradientDrawable dotBg = new GradientDrawable();
                dotBg.setShape(GradientDrawable.OVAL);
                dotBg.setColor(0x99000000);
                playDot.setBackground(dotBg);
                ImageView ivPlay = new ImageView(activity);
                ivPlay.setImageResource(R.drawable.ic_kosh_play);
                ivPlay.setColorFilter(Color.WHITE);
                playDot.addView(ivPlay, new FrameLayout.LayoutParams(dp10, dp10, Gravity.CENTER));
                FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp18, dp18, Gravity.BOTTOM | Gravity.END);
                plp.rightMargin = dp3;
                plp.bottomMargin = dp3;
                playDot.setVisibility(View.GONE);
                thumbBox.addView(playDot, plp);

                card.addView(thumbBox, new LinearLayout.LayoutParams(dp48, dp48));

                // Middle text column
                LinearLayout mid = new LinearLayout(activity);
                mid.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                mlp.leftMargin = dp11;
                mlp.rightMargin = dp8;

                TextView tvName = new TextView(activity);
                tvName.setTextColor(colPrimary);
                tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                tvName.setTextSize(13.8f);
                tvName.setSingleLine(true);
                tvName.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                mid.addView(tvName);

                TextView tvMeta = new TextView(activity);
                tvMeta.setTextSize(11.8f);
                tvMeta.setFontFeatureSettings("tnum");
                tvMeta.setSingleLine(true);
                mid.addView(tvMeta);

                TextView tvOrigin = new TextView(activity);
                tvOrigin.setTextColor(colTertiary);
                tvOrigin.setTextSize(10.8f);
                tvOrigin.setSingleLine(true);
                tvOrigin.setEllipsize(TextUtils.TruncateAt.START);
                LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                olp.topMargin = dp1;
                mid.addView(tvOrigin, olp);

                card.addView(mid, mlp);

                // Right control: Restore pill or Checkbox
                TextView btnRestore = new TextView(activity);
                btnRestore.setText("Restore");
                btnRestore.setTextSize(11.5f);
                btnRestore.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                btnRestore.setGravity(Gravity.CENTER);
                btnRestore.setPadding(dp12, 0, dp12, 0);
                GradientDrawable restoreBg = new GradientDrawable();
                restoreBg.setShape(GradientDrawable.RECTANGLE);
                restoreBg.setCornerRadius(dp18);
                btnRestore.setBackground(restoreBg);
                card.addView(btnRestore, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp30));

                KoshCheckCircle chk = new KoshCheckCircle(activity);
                chk.setVisibility(View.GONE);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp22, dp22);
                clp.rightMargin = dp4;
                card.addView(chk, clp);

                wrap.addView(card, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

                h = new TrashHolder(card, thumbBox, ivFallback, tvPdf, ivThumb, playDot,
                        tvName, tvMeta, tvOrigin, btnRestore, chk, badgeBg, restoreBg);
                wrap.setTag(h);

                final TrashHolder holderRef = h;
                thumbBox.setOnClickListener(v -> {
                    if (holderRef.boundItem == null) return;
                    if (selectionMode) toggleItemSelection(holderRef.boundItem.id);
                    else previewTrashedItem(holderRef.boundItem);
                });
                btnRestore.setOnClickListener(v -> {
                    if (holderRef.boundItem != null) restoreSingle(holderRef.boundItem);
                });
                card.setOnClickListener(v -> {
                    if (holderRef.boundItem == null) return;
                    if (selectionMode) toggleItemSelection(holderRef.boundItem.id);
                    else previewTrashedItem(holderRef.boundItem);
                });
                card.setOnLongClickListener(v -> {
                    if (holderRef.boundItem == null) return true;
                    if (!selectionMode) toggleItemSelection(holderRef.boundItem.id);
                    else showItemOptionsDialog(holderRef.boundItem);
                    return true;
                });
            }

            TrashStore.TrashItem item = (TrashStore.TrashItem) obj;
            h.boundItem = item;

            h.tvName.setText(item.name);
            int days = item.daysLeft();
            h.tvMeta.setText(FormatUtils.formatSize(item.size)
                    + " \u00B7 " + days + (days == 1 ? " day left" : " days left"));
            h.tvMeta.setTextColor(days <= 3 ? colBrick : colSecondary);

            String originHint = formatOriginFolder(item.originalPath);
            if (!originHint.isEmpty()) {
                h.tvOrigin.setText("From " + originHint);
                if (h.tvOrigin.getVisibility() != View.VISIBLE) h.tvOrigin.setVisibility(View.VISIBLE);
            } else if (h.tvOrigin.getVisibility() != View.GONE) {
                h.tvOrigin.setVisibility(View.GONE);
            }

            if (h.lastAccent != accent) {
                h.lastAccent = accent;
                h.restoreBg.setColor(ThemeHelper.withAlpha(accent, isNight ? 42 : 28));
                h.restoreBg.setStroke(dp1, ThemeHelper.withAlpha(accent, isNight ? 80 : 54));
                h.btnRestore.setTextColor(accent);
            }

            boolean checked = selectionMode && selectedIds.contains(item.id);
            h.chk.setChecked(checked);
            int chkVis = selectionMode ? View.VISIBLE : View.GONE;
            int resVis = selectionMode ? View.GONE : View.VISIBLE;
            if (h.chk.getVisibility() != chkVis) h.chk.setVisibility(chkVis);
            if (h.btnRestore.getVisibility() != resVis) h.btnRestore.setVisibility(resVis);
            h.card.setAlpha(selectionMode && !checked ? 0.88f : 1f);

            // Bind thumbnail / icon
            String name = item.name != null ? item.name : "";
            String lower = name.toLowerCase(Locale.US);
            String mime = item.mimeType != null && !item.mimeType.isEmpty()
                    ? item.mimeType : FormatUtils.guessMimeType(name);
            boolean isDir = item.isDirectory;
            boolean isImage = !isDir && mime.startsWith("image/");
            boolean isVideo = !isDir && mime.startsWith("video/");
            boolean isAudio = !isDir && mime.startsWith("audio/");
            boolean isPdf = !isDir && (lower.endsWith(".pdf") || "application/pdf".equals(mime));
            boolean isApk = !isDir && (lower.endsWith(".apk")
                    || "application/vnd.android.package-archive".equals(mime));
            boolean isArchive = !isDir && (lower.endsWith(".zip") || lower.endsWith(".rar")
                    || lower.endsWith(".7z") || lower.endsWith(".tar")
                    || lower.endsWith(".tgz") || lower.endsWith(".gz"));

            int iconRes;
            int tint;
            if (isDir) { iconRes = R.drawable.ic_kosh_folder; tint = accent; }
            else if (isImage) { iconRes = R.drawable.ic_kosh_image; tint = colSlate; }
            else if (isVideo) { iconRes = R.drawable.ic_kosh_film; tint = colMauve; }
            else if (isAudio) { iconRes = R.drawable.ic_kosh_music; tint = colSage; }
            else if (isApk) { iconRes = R.drawable.ic_kosh_apk; tint = colSage; }
            else if (isArchive) { iconRes = R.drawable.ic_kosh_archive; tint = colBrass; }
            else { iconRes = R.drawable.ic_kosh_file; tint = colClay; }

            if (h.lastTint != tint) {
                h.lastTint = tint;
                h.badgeBg.setColor(ThemeHelper.withAlpha(tint, isNight ? 38 : 28));
                h.badgeBg.setStroke(dp1, ThemeHelper.withAlpha(tint, isNight ? 68 : 48));
                h.ivFallback.setColorFilter(tint);
            }
            h.ivFallback.setImageResource(iconRes);

            int pdfVis = isPdf ? View.VISIBLE : View.GONE;
            if (h.tvPdf.getVisibility() != pdfVis) h.tvPdf.setVisibility(pdfVis);
            int playVis = isVideo ? View.VISIBLE : View.GONE;
            if (h.playDot.getVisibility() != playVis) h.playDot.setVisibility(playVis);

            boolean supportsThumb = !isDir && (isImage || isVideo || isApk || isPdf || isAudio);
            if (supportsThumb && item.trashPath != null && !item.trashPath.isEmpty()) {
                if (isApk) {
                    h.ivThumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    h.ivThumb.setPadding(dp6, dp6, dp6, dp6);
                } else {
                    h.ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    h.ivThumb.setPadding(0, 0, 0, 0);
                }
                if (isPdf) h.ivFallback.setVisibility(View.GONE);
                ThumbnailLoader.load(item.trashPath, mime, h.ivThumb, isPdf ? null : h.ivFallback);
            } else {
                ThumbnailLoader.load(null, null, h.ivThumb, h.ivFallback);
                if (isPdf) h.ivFallback.setVisibility(View.GONE);
            }

            return wrap;
        }
    }
}
