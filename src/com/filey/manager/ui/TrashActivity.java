package com.filey.manager.ui;

import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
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
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Flagship Trash Bin 2.0:
 * - Soft rounded sheet framing + sticky "All items" multi-select bar
 * - Live 48dp rounded thumbnails decoded directly from item.trashPath (Photos, Videos, APKs, PDFs, ZIPs)
 * - Tap thumbnail to preview trashed files before restoring
 * - 1-tap Restore pill in normal mode + batch Restore / Delete Forever / Empty Trash via KoshDialog
 */
public class TrashActivity extends BaseFileyActivity {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private TextView tvTitle, tvSub, btnSelectToggle;
    private ImageView ivBack;
    private View barSelectAll, divSelectAll, boxEmpty;
    private KoshCheckCircle chkAll;
    private TextView tvAllLabel, tvAllMeta;
    private LinearLayout listContainer;
    private TextView btnEmptyAll, btnRestoreSel, btnDeleteSel;
    private View barMultiActions;

    private List<TrashStore.TrashItem> items = new ArrayList<>();
    private final Set<Long> selectedIds = new HashSet<>();
    private final Map<Long, RowRefs> rowRefsMap = new HashMap<>();
    private boolean selectionMode = false;
    private long totalTrashBytes = 0L;

    private static final class RowRefs {
        final View row;
        final TextView btnRestore;
        final KoshCheckCircle chk;

        RowRefs(View row, TextView btnRestore, KoshCheckCircle chk) {
            this.row = row;
            this.btnRestore = btnRestore;
            this.chk = chk;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_trash);
        ThumbnailLoader.init(this);

        tvTitle = findViewById(R.id.tv_trash_title);
        tvSub = findViewById(R.id.tv_trash_sub);
        btnSelectToggle = findViewById(R.id.btn_trash_select_toggle);
        ivBack = findViewById(R.id.iv_trash_back);
        barSelectAll = findViewById(R.id.bar_trash_select_all);
        divSelectAll = findViewById(R.id.div_trash_select_all);
        chkAll = findViewById(R.id.chk_trash_all);
        tvAllLabel = findViewById(R.id.tv_trash_all_label);
        tvAllMeta = findViewById(R.id.tv_trash_all_meta);
        boxEmpty = findViewById(R.id.box_trash_empty);
        listContainer = findViewById(R.id.trash_list_container);
        btnEmptyAll = findViewById(R.id.btn_trash_empty_all);
        barMultiActions = findViewById(R.id.bar_trash_multi_actions);
        btnRestoreSel = findViewById(R.id.btn_trash_restore_sel);
        btnDeleteSel = findViewById(R.id.btn_trash_delete_sel);

        int accent = AccentPalette.getAccentColor(this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_trash_empty),
                (ImageView) findViewById(R.id.iv_trash_empty), accent, this);
        GradientDrawable restoreBg = new GradientDrawable();
        restoreBg.setColor(accent);
        restoreBg.setCornerRadius(ThemeHelper.dp(this, 22f));
        btnRestoreSel.setBackground(restoreBg);
        btnRestoreSel.setTextColor(AccentPalette.getOnAccentColor(this));

        View btnBack = findViewById(R.id.btn_trash_back);
        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnSelectToggle);
        ThemeHelper.applyPressScale(btnEmptyAll);
        ThemeHelper.applyPressScale(btnRestoreSel);
        ThemeHelper.applyPressScale(btnDeleteSel);

        btnBack.setOnClickListener(v -> {
            if (selectionMode) exitSelectionMode();
            else finish();
        });

        btnSelectToggle.setOnClickListener(v -> {
            if (selectionMode) exitSelectionMode();
            else enterSelectionMode();
        });

        barSelectAll.setOnClickListener(v -> toggleSelectAll());
        btnEmptyAll.setOnClickListener(v -> confirmEmptyTrash());
        btnRestoreSel.setOnClickListener(v -> restoreSelected());
        btnDeleteSel.setOnClickListener(v -> confirmDeleteSelected());

        loadTrash();
    }

    @Override
    public void onBackPressed() {
        if (selectionMode) {
            exitSelectionMode();
            return;
        }
        super.onBackPressed();
    }

    private void loadTrash() {
        io.execute(() -> {
            List<TrashStore.TrashItem> all = TrashStore.get(this).listAllAndPurgeExpired();
            long total = 0L;
            for (TrashStore.TrashItem it : all) total += it.size;
            final long finalTotal = total;

            main.post(() -> {
                items = all;
                totalTrashBytes = finalTotal;

                // Prune selection to still-existing IDs
                Set<Long> validIds = new HashSet<>();
                for (TrashStore.TrashItem it : all) validIds.add(it.id);
                selectedIds.retainAll(validIds);
                if (all.isEmpty()) {
                    selectionMode = false;
                    selectedIds.clear();
                }

                if (all.isEmpty()) {
                    boxEmpty.setVisibility(View.VISIBLE);
                    barSelectAll.setVisibility(View.GONE);
                    divSelectAll.setVisibility(View.GONE);
                    btnSelectToggle.setVisibility(View.GONE);
                    listContainer.removeAllViews();
                    rowRefsMap.clear();
                } else {
                    boxEmpty.setVisibility(View.GONE);
                    barSelectAll.setVisibility(View.VISIBLE);
                    divSelectAll.setVisibility(View.VISIBLE);
                    btnSelectToggle.setVisibility(View.VISIBLE);
                    renderGroupedList(all);
                }
                syncChromeAndSelectionUi();
            });
        });
    }

    private void enterSelectionMode() {
        if (items.isEmpty()) return;
        selectionMode = true;
        syncChromeAndSelectionUi();
    }

    private void exitSelectionMode() {
        selectionMode = false;
        selectedIds.clear();
        syncChromeAndSelectionUi();
    }

    private void toggleSelectAll() {
        if (items.isEmpty()) return;
        if (selectedIds.size() == items.size()) {
            selectedIds.clear();
            if (selectionMode) selectionMode = false;
        } else {
            selectionMode = true;
            selectedIds.clear();
            for (TrashStore.TrashItem it : items) selectedIds.add(it.id);
        }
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
                        + " · " + totalSz);
            }
            btnSelectToggle.setText("Select");
        }

        boolean allSelected = totalCount > 0 && selCount == totalCount;
        chkAll.setChecked(allSelected);
        tvAllLabel.setText(allSelected ? "Deselect all" : "All items");
        tvAllMeta.setText(totalCount + (totalCount == 1 ? " item · " : " items · ") + totalSz);

        // Update every row's selection state cleanly without rebuilding thumbnails
        for (Map.Entry<Long, RowRefs> e : rowRefsMap.entrySet()) {
            boolean checked = selectedIds.contains(e.getKey());
            RowRefs ref = e.getValue();
            ref.chk.setChecked(checked);
            ref.chk.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
            ref.btnRestore.setVisibility(selectionMode ? View.GONE : View.VISIBLE);
            ref.row.setAlpha(selectionMode && !checked ? 0.88f : 1f);
        }

        // Bottom docked bar switching
        if (selectionMode && selCount > 0) {
            btnEmptyAll.setVisibility(View.GONE);
            barMultiActions.setVisibility(View.VISIBLE);
            btnRestoreSel.setText("Restore (" + selCount + ")");
            btnDeleteSel.setText("Delete (" + selCount + ")");
        } else {
            barMultiActions.setVisibility(View.GONE);
            btnEmptyAll.setVisibility(View.VISIBLE);
            if (totalCount == 0) {
                btnEmptyAll.setText("Empty trash");
                btnEmptyAll.setAlpha(0.4f);
                btnEmptyAll.setEnabled(false);
            } else {
                btnEmptyAll.setText("Empty trash · " + totalSz);
                btnEmptyAll.setAlpha(1f);
                btnEmptyAll.setEnabled(true);
            }
        }
    }

    private void renderGroupedList(List<TrashStore.TrashItem> all) {
        listContainer.removeAllViews();
        rowRefsMap.clear();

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

        if (!today.isEmpty()) {
            addSectionLabel("DELETED TODAY (" + today.size() + ")", 14);
            for (TrashStore.TrashItem it : today) addTrashRow(it);
        }
        if (!earlier.isEmpty()) {
            addSectionLabel("EARLIER (" + earlier.size() + ")", today.isEmpty() ? 14 : 12);
            for (TrashStore.TrashItem it : earlier) addTrashRow(it);
        }
    }

    private void addSectionLabel(String title, int topMarginDp) {
        TextView lbl = new TextView(this);
        lbl.setText(title);
        lbl.setTextSize(10.5f);
        lbl.setLetterSpacing(0.12f);
        lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        lbl.setTextColor(getColor(R.color.text_tertiary));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = ThemeHelper.dp(this, 4f);
        lp.topMargin = ThemeHelper.dp(this, topMarginDp);
        lp.bottomMargin = ThemeHelper.dp(this, 8f);
        listContainer.addView(lbl, lp);
    }

    private void addTrashRow(TrashStore.TrashItem item) {
        int accent = AccentPalette.getAccentColor(this);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_flagship_card);
        int padH = ThemeHelper.dp(this, 10f);
        int padV = ThemeHelper.dp(this, 9f);
        row.setPadding(padH, padV, padH, padV);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = ThemeHelper.dp(this, 8f);
        ThemeHelper.applyPressScale(row);

        // 48dp rounded live thumbnail frame
        FrameLayout thumbBox = buildThumbnailTile(item, accent);
        thumbBox.setOnClickListener(v -> {
            if (selectionMode) toggleItemSelection(item.id);
            else previewTrashedItem(item);
        });
        row.addView(thumbBox, new LinearLayout.LayoutParams(
                ThemeHelper.dp(this, 48f), ThemeHelper.dp(this, 48f)));

        // Middle details column
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        mlp.leftMargin = ThemeHelper.dp(this, 11f);
        mlp.rightMargin = ThemeHelper.dp(this, 8f);

        TextView tvName = new TextView(this);
        tvName.setText(item.name);
        tvName.setTextColor(getColor(R.color.text_primary));
        tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvName.setTextSize(13.8f);
        tvName.setSingleLine(true);
        tvName.setEllipsize(TextUtils.TruncateAt.MIDDLE);

        int days = item.daysLeft();
        TextView tvMeta = new TextView(this);
        tvMeta.setText(FormatUtils.formatSize(item.size)
                + " · " + days + (days == 1 ? " day left" : " days left"));
        tvMeta.setTextColor(days <= 3 ? getColor(R.color.kosh_brick) : getColor(R.color.text_secondary));
        tvMeta.setTextSize(11.8f);
        tvMeta.setFontFeatureSettings("tnum");
        tvMeta.setSingleLine(true);

        mid.addView(tvName);
        mid.addView(tvMeta);

        String originHint = formatOriginFolder(item.originalPath);
        if (!originHint.isEmpty()) {
            TextView tvOrigin = new TextView(this);
            tvOrigin.setText("From " + originHint);
            tvOrigin.setTextColor(getColor(R.color.text_tertiary));
            tvOrigin.setTextSize(10.8f);
            tvOrigin.setSingleLine(true);
            tvOrigin.setEllipsize(TextUtils.TruncateAt.START);
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            olp.topMargin = ThemeHelper.dp(this, 1f);
            mid.addView(tvOrigin, olp);
        }

        row.addView(mid, mlp);

        // Right control: 1-tap Restore pill (normal mode) or KoshCheckCircle (multi-select)
        TextView btnRestore = new TextView(this);
        btnRestore.setText("Restore");
        btnRestore.setTextSize(11.5f);
        btnRestore.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btnRestore.setGravity(Gravity.CENTER);
        ThemeHelper.tintAccentPill(btnRestore, accent, this);
        btnRestore.setTextColor(accent);
        int hp = ThemeHelper.dp(this, 12f);
        btnRestore.setPadding(hp, 0, hp, 0);
        ThemeHelper.applyPressScale(btnRestore);
        btnRestore.setOnClickListener(v -> restoreSingle(item));
        row.addView(btnRestore, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, ThemeHelper.dp(this, 30f)));

        KoshCheckCircle chk = new KoshCheckCircle(this);
        chk.setVisibility(View.GONE);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ThemeHelper.dp(this, 22f), ThemeHelper.dp(this, 22f));
        clp.rightMargin = ThemeHelper.dp(this, 4f);
        row.addView(chk, clp);

        row.setOnClickListener(v -> {
            if (selectionMode) {
                toggleItemSelection(item.id);
            } else {
                previewTrashedItem(item);
            }
        });

        row.setOnLongClickListener(v -> {
            if (!selectionMode) {
                toggleItemSelection(item.id);
            } else {
                showItemOptionsDialog(item);
            }
            return true;
        });

        rowRefsMap.put(item.id, new RowRefs(row, btnRestore, chk));
        listContainer.addView(row, rlp);
    }

    private FrameLayout buildThumbnailTile(TrashStore.TrashItem item, int accent) {
        final float radiusPx = ThemeHelper.dp(this, 12f);
        FrameLayout box = new FrameLayout(this);
        box.setBackgroundResource(R.drawable.bg_flagship_icon_badge);
        box.setClipToOutline(true);
        box.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });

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

        // Fallback icon layer
        ImageView ivFallback = new ImageView(this);
        int icoSz = ThemeHelper.dp(this, 22f);
        int tint;
        if (isDir) {
            ivFallback.setImageResource(R.drawable.ic_kosh_folder);
            tint = accent;
        } else if (isImage) {
            ivFallback.setImageResource(R.drawable.ic_kosh_image);
            tint = getColor(R.color.kosh_slate);
        } else if (isVideo) {
            ivFallback.setImageResource(R.drawable.ic_kosh_film);
            tint = getColor(R.color.kosh_mauve);
        } else if (isAudio) {
            ivFallback.setImageResource(R.drawable.ic_kosh_music);
            tint = getColor(R.color.kosh_sage);
        } else if (isApk) {
            ivFallback.setImageResource(R.drawable.ic_kosh_apk);
            tint = getColor(R.color.kosh_sage);
        } else if (isArchive) {
            ivFallback.setImageResource(R.drawable.ic_kosh_archive);
            tint = getColor(R.color.kosh_brass);
        } else {
            ivFallback.setImageResource(R.drawable.ic_kosh_file);
            tint = getColor(R.color.kosh_clay);
        }
        ThemeHelper.tintBadge(box, ivFallback, tint, this);
        box.addView(ivFallback, new FrameLayout.LayoutParams(icoSz, icoSz, Gravity.CENTER));

        // Crisp red "PDF" badge fallback (covered when live Page-1 bitmap decodes)
        if (isPdf) {
            ivFallback.setVisibility(View.GONE);
            TextView tvPdf = new TextView(this);
            tvPdf.setText("PDF");
            tvPdf.setTextColor(Color.WHITE);
            tvPdf.setTextSize(10f);
            tvPdf.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvPdf.setGravity(Gravity.CENTER);
            GradientDrawable pdfBg = new GradientDrawable();
            pdfBg.setColor(0xFFC94A4A);
            pdfBg.setCornerRadius(ThemeHelper.dp(this, 6f));
            tvPdf.setBackground(pdfBg);
            int pw = ThemeHelper.dp(this, 32f);
            int ph = ThemeHelper.dp(this, 20f);
            box.addView(tvPdf, new FrameLayout.LayoutParams(pw, ph, Gravity.CENTER));
        }

        // Live thumbnail layer decoded directly from item.trashPath
        boolean supportsThumb = !isDir && (isImage || isVideo || isApk || isPdf || isAudio);
        if (supportsThumb && item.trashPath != null && !item.trashPath.isEmpty()) {
            ImageView ivThumb = new ImageView(this);
            if (isApk) {
                ivThumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
                int ap = ThemeHelper.dp(this, 6f);
                ivThumb.setPadding(ap, ap, ap, ap);
            } else {
                ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            }
            ivThumb.setVisibility(View.GONE);
            box.addView(ivThumb, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));

            ThumbnailLoader.load(item.trashPath, mime, ivThumb, isPdf ? null : ivFallback);
        }

        // Video play pill overlay
        if (isVideo) {
            FrameLayout playDot = new FrameLayout(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(0x99000000);
            playDot.setBackground(dotBg);
            ImageView ivPlay = new ImageView(this);
            ivPlay.setImageResource(R.drawable.ic_kosh_play);
            ivPlay.setColorFilter(Color.WHITE);
            int ps = ThemeHelper.dp(this, 10f);
            playDot.addView(ivPlay, new FrameLayout.LayoutParams(ps, ps, Gravity.CENTER));
            FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                    ThemeHelper.dp(this, 18f), ThemeHelper.dp(this, 18f), Gravity.BOTTOM | Gravity.END);
            plp.rightMargin = ThemeHelper.dp(this, 3f);
            plp.bottomMargin = ThemeHelper.dp(this, 3f);
            box.addView(playDot, plp);
        }

        return box;
    }

    private void previewTrashedItem(TrashStore.TrashItem item) {
        if (item.isDirectory) {
            showItemOptionsDialog(item);
            return;
        }
        File f = new File(item.trashPath);
        if (!f.exists()) {
            Toast.makeText(this, "File no longer exists in trash", Toast.LENGTH_SHORT).show();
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
        FileRouter.open(this, tempItem, siblings);
    }

    private void showItemOptionsDialog(TrashStore.TrashItem item) {
        int accent = AccentPalette.getAccentColor(this);
        int dangerColor = getColor(R.color.kosh_brick);
        List<FileActionMenuHelper.SheetAction> primary = new ArrayList<>();
        if (!item.isDirectory) {
            primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_eye, "Preview", accent, false,
                    () -> previewTrashedItem(item)));
        }
        primary.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_undo, "Restore", accent, false,
                () -> restoreSingle(item)));

        List<FileActionMenuHelper.SheetAction> danger = new ArrayList<>();
        danger.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_kosh_x, "Delete forever", dangerColor, true,
                () -> KoshDialog.confirm(this, R.drawable.ic_kosh_x, true,
                        "Delete permanently?",
                        "Delete \"" + item.name + "\" forever? This cannot be undone.",
                        "Delete forever", () -> deleteSingleForever(item))));

        String origin = formatOriginFolder(item.originalPath);
        String sub = FormatUtils.formatSize(item.size) + (origin.isEmpty() ? "" : " \u00B7 " + origin);
        FileActionMenuHelper.showCustomTwoColumnMenu(
                this, null, R.drawable.ic_kosh_trash, dangerColor,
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
            int n = TrashStore.get(this).restore(Collections.singletonList(item));
            main.post(() -> {
                Toast.makeText(this, n > 0 ? "Restored " + item.name : "Restore failed",
                        Toast.LENGTH_SHORT).show();
                loadTrash();
            });
        });
    }

    private void deleteSingleForever(TrashStore.TrashItem item) {
        io.execute(() -> {
            TrashStore.get(this).deleteForever(Collections.singletonList(item));
            main.post(() -> {
                Toast.makeText(this, "Deleted permanently", Toast.LENGTH_SHORT).show();
                loadTrash();
            });
        });
    }

    private void restoreSelected() {
        List<TrashStore.TrashItem> batch = getSelectedItems();
        if (batch.isEmpty()) return;
        final AtomicBoolean cancel = new AtomicBoolean(false);
        final KoshProgressSheet sheet = KoshProgressSheet.show(this, R.drawable.ic_kosh_undo, false,
                "Restoring " + batch.size() + (batch.size() == 1 ? " item…" : " items…"),
                false, () -> cancel.set(true));
        io.execute(() -> {
            int n = TrashStore.get(this).restoreWithProgress(batch, cancel, (d, t, name) -> {
                if (sheet != null) sheet.updateItemProgress(d, t, name);
            });
            main.post(() -> {
                if (sheet != null) sheet.dismissSafely();
                selectedIds.clear();
                selectionMode = false;
                Toast.makeText(this, n > 0 ? ("Restored " + n + (n == 1 ? " item" : " items"))
                        : "Restore failed", Toast.LENGTH_SHORT).show();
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
        KoshDialog.confirm(this, R.drawable.ic_kosh_trash, true,
                "Delete permanently?", msg, "Delete forever",
                () -> {
                    final AtomicBoolean cancel = new AtomicBoolean(false);
                    final KoshProgressSheet sheet = KoshProgressSheet.show(this, R.drawable.ic_kosh_x, true,
                            "Deleting " + batch.size() + (batch.size() == 1 ? " item…" : " items…"),
                            false, () -> cancel.set(true));
                    io.execute(() -> {
                        TrashStore.get(this).deleteForeverWithProgress(batch, cancel, (d, t, name) -> {
                            if (sheet != null) sheet.updateItemProgress(d, t, name);
                        });
                        main.post(() -> {
                            if (sheet != null) sheet.dismissSafely();
                            selectedIds.clear();
                            selectionMode = false;
                            Toast.makeText(this, "Deleted permanently", Toast.LENGTH_SHORT).show();
                            loadTrash();
                        });
                    });
                });
    }

    private void confirmEmptyTrash() {
        if (items.isEmpty()) return;
        KoshDialog.confirm(this, R.drawable.ic_kosh_trash, true,
                "Empty trash?",
                "All " + items.size() + " items (" + FormatUtils.formatSize(totalTrashBytes)
                        + ") will be permanently deleted. This cannot be undone.",
                "Empty trash",
                () -> {
                    final AtomicBoolean cancel = new AtomicBoolean(false);
                    final KoshProgressSheet sheet = KoshProgressSheet.show(this, R.drawable.ic_kosh_trash, true,
                            "Emptying Trash…", false, () -> cancel.set(true));
                    io.execute(() -> {
                        TrashStore.get(this).emptyTrashWithProgress(cancel, (d, t, name) -> {
                            if (sheet != null) sheet.updateItemProgress(d, t, name);
                        });
                        main.post(() -> {
                            if (sheet != null) sheet.dismissSafely();
                            selectedIds.clear();
                            selectionMode = false;
                            Toast.makeText(this, "Trash emptied", Toast.LENGTH_SHORT).show();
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

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }
}
