package com.filey.manager.ui;


import com.filey.manager.util.FileyThemeEngine;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.data.FileIndexDb;
import com.filey.manager.data.TrashStore;
import com.filey.manager.engine.CleanEngine;
import com.filey.manager.engine.FileOps;
import com.filey.manager.engine.FolderSizeCache;
import com.filey.manager.engine.StorageEngine;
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
import java.util.ArrayDeque;
import java.util.ArrayList;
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
 * Multi-Mode Flagship Clean Review Screen:
 * - Grouped Duplicates Mode (Filename clusters, Original badge + Copies side-by-side, smart Original-protecting Select-All)
 * - 3-Column Visual Grid (Large files, Blurry photos, Old screenshots, toggleable on others)
 * - List Mode (Downloaded files, WhatsApp clutter, Junk, APKs, toggleable on Grid categories)
 * - Unused Apps Mode (Real icons + sequential batch Uninstall queue)
 * - Dual Bottom Action Bar (Move to Trash + Delete permanently, both KoshDialog-confirmed)
 */
public class CleanReviewActivity extends BaseFileyActivity {
    public static final String EXTRA_TYPE = "extra_type";
    public static final String EXTRA_TITLE = "extra_title";

    private static final int REQ_UNINSTALL = 4701;

    private static final int SORT_SIZE_DESC = 0;
    private static final int SORT_SIZE_ASC = 1;
    private static final int SORT_DATE_DESC = 2;
    private static final int SORT_DATE_ASC = 3;
    private static final int SORT_NAME_ASC = 4;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private String cleanType;
    private boolean isUnusedAppsMode;
    private boolean isDuplicatesMode;
    private boolean isGridMode;
    private int sortMode = SORT_SIZE_DESC;

    private GridView gvItems;
    private ListView lvItems;
    private LinearLayout reviewScrollHeader;
    private CategoryFastScroller fastScroller;
    private TextView tvEmpty, tvSelectAll;
    private KoshCheckCircle chkSelectAll;
    private ImageView btnViewMode, btnSort;

    private View groupFileActions;
    private LinearLayout btnTrash, btnDelete, btnUninstall;
    private ImageView ivTrash, ivDelete, ivUninstall;
    private TextView tvTrash, tvDelete, tvUninstall;

    private List<FileItem> items = new ArrayList<>();
    private final Set<String> selectedPaths = new HashSet<>();

    private List<CleanEngine.DuplicateGroup> duplicateGroups = new ArrayList<>();
    private final List<String> allDuplicateCopyPaths = new ArrayList<>();

    private List<CleanEngine.UnusedAppEntry> unusedApps = new ArrayList<>();
    private final Set<String> selectedPackages = new HashSet<>();
    private final Map<String, Drawable> appIconCache = new HashMap<>();
    private final ArrayDeque<String> uninstallQueue = new ArrayDeque<>();

    private GridFileAdapter gridAdapter;
    private GridRow3ColAdapter gridRowAdapter;
    private ListFileAdapter listAdapter;
    private DuplicateGroupAdapter duplicateAdapter;
    private UnusedAppsAdapter appsAdapter;

    private final CleanEngine.ScanListener stage2WaitListener = new CleanEngine.ScanListener() {
        @Override public void onStage1Ready(CleanEngine.CleanReport partial) {}
        @Override public void onComplete(CleanEngine.CleanReport full) {
            CleanEngine.removeListener(this);
            if (!isFinishing() && !isDestroyed()) {
                loadItems();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_clean_review);

        cleanType = getIntent().getStringExtra(EXTRA_TYPE);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        if (title == null) title = defaultTitleForType(cleanType);
        ((TextView) findViewById(R.id.tv_review_title)).setText(title);

        isUnusedAppsMode = CleanEngine.TYPE_UNUSED_APPS.equals(cleanType);
        isDuplicatesMode = CleanEngine.TYPE_DUPLICATES.equals(cleanType);
        isGridMode = !isUnusedAppsMode && !isDuplicatesMode && defaultGridForType(cleanType);
        sortMode = defaultSortForType(cleanType);

        gvItems = findViewById(R.id.gv_review_items);
        lvItems = findViewById(R.id.lv_review_items);
        reviewScrollHeader = new LinearLayout(this);
        reviewScrollHeader.setOrientation(LinearLayout.VERTICAL);
        reviewScrollHeader.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                android.widget.AbsListView.LayoutParams.MATCH_PARENT,
                android.widget.AbsListView.LayoutParams.WRAP_CONTENT));
        lvItems.addHeaderView(reviewScrollHeader, null, false);
        fastScroller = findViewById(R.id.review_fast_scroller);
        tvEmpty = findViewById(R.id.tv_review_empty);
        tvSelectAll = findViewById(R.id.tv_review_select_all);
        chkSelectAll = findViewById(R.id.chk_review_select_all);
        btnViewMode = findViewById(R.id.btn_review_view_mode);
        btnSort = findViewById(R.id.btn_review_sort);

        groupFileActions = findViewById(R.id.group_review_file_actions);
        btnTrash = findViewById(R.id.btn_review_trash);
        btnDelete = findViewById(R.id.btn_review_delete);
        btnUninstall = findViewById(R.id.btn_review_uninstall);
        ivTrash = findViewById(R.id.iv_review_trash);
        ivDelete = findViewById(R.id.iv_review_delete);
        ivUninstall = findViewById(R.id.iv_review_uninstall);
        tvTrash = findViewById(R.id.tv_review_trash);
        tvDelete = findViewById(R.id.tv_review_delete);
        tvUninstall = findViewById(R.id.tv_review_uninstall);

        View btnBack = findViewById(R.id.btn_review_back);
        View rowSelectAll = findViewById(R.id.row_review_select_all);

        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnViewMode);
        ThemeHelper.applyPressScale(btnSort);
        ThemeHelper.applyPressScale(btnTrash);
        ThemeHelper.applyPressScale(btnDelete);
        ThemeHelper.applyPressScale(btnUninstall);

        btnBack.setOnClickListener(v -> finish());
        rowSelectAll.setOnClickListener(v -> toggleSelectAll());
        btnSort.setOnClickListener(v -> showSortDialog());

        lvItems.setOnScrollListener(ThumbnailLoader.createScrollFlingListener());
        gvItems.setOnScrollListener(ThumbnailLoader.createScrollFlingListener());

        if (isUnusedAppsMode) {
            btnViewMode.setVisibility(View.GONE);
            groupFileActions.setVisibility(View.GONE);
            btnUninstall.setVisibility(View.VISIBLE);
            appsAdapter = new UnusedAppsAdapter();
            reparentReviewHeader(true);
            lvItems.setAdapter(appsAdapter);
            lvItems.setVisibility(View.VISIBLE);
            gvItems.setVisibility(View.GONE);
            if (fastScroller != null) {
                fastScroller.setMinItemsToShow(5);
                fastScroller.attach(lvItems, pos -> (pos + 1) + "/" + Math.max(1, lvItems.getCount()));
            }
        } else if (isDuplicatesMode) {
            btnViewMode.setVisibility(View.GONE);
            groupFileActions.setVisibility(View.VISIBLE);
            btnUninstall.setVisibility(View.GONE);
            duplicateAdapter = new DuplicateGroupAdapter();
            reparentReviewHeader(true);
            lvItems.setAdapter(duplicateAdapter);
            lvItems.setVisibility(View.VISIBLE);
            gvItems.setVisibility(View.GONE);
            if (fastScroller != null) {
                fastScroller.setMinItemsToShow(5);
                fastScroller.attach(lvItems, pos -> (pos + 1) + "/" + Math.max(1, lvItems.getCount()));
            }
        } else {
            btnViewMode.setVisibility(View.VISIBLE);
            groupFileActions.setVisibility(View.VISIBLE);
            btnUninstall.setVisibility(View.GONE);
            gridAdapter = new GridFileAdapter();
        gridRowAdapter = new GridRow3ColAdapter();
            listAdapter = new ListFileAdapter();
            gvItems.setAdapter(gridAdapter);
            lvItems.setAdapter(listAdapter);
            btnViewMode.setOnClickListener(v -> {
                isGridMode = !isGridMode;
                applyViewMode();
            });
            applyViewMode();
        }

        btnTrash.setOnClickListener(v -> confirmMoveToTrash());
        btnDelete.setOnClickListener(v -> confirmDeletePermanently());
        btnUninstall.setOnClickListener(v -> confirmBatchUninstall());

        updateSelectionUi();
        loadItems();
    }

    private boolean defaultGridForType(String type) {
        return CleanEngine.TYPE_LARGE.equals(type)
                || CleanEngine.TYPE_BLURRY.equals(type)
                || CleanEngine.TYPE_SCREENSHOTS.equals(type)
                || CleanEngine.TYPE_MEMES.equals(type);
    }

    private int defaultSortForType(String type) {
        if (CleanEngine.TYPE_BLURRY.equals(type)
                || CleanEngine.TYPE_SCREENSHOTS.equals(type)
                || CleanEngine.TYPE_DOWNLOADS.equals(type)) {
            return SORT_DATE_DESC;
        }
        return SORT_SIZE_DESC;
    }

    private String defaultTitleForType(String type) {
        if (CleanEngine.TYPE_DUPLICATES.equals(type)) return "Duplicates";
        if (CleanEngine.TYPE_BLURRY.equals(type)) return "Blurry photos";
        if (CleanEngine.TYPE_SCREENSHOTS.equals(type)) return "Old screenshots";
        if (CleanEngine.TYPE_DOWNLOADS.equals(type)) return "Downloaded files";
        if (CleanEngine.TYPE_UNUSED_APPS.equals(type)) return "Unused apps";
        if (CleanEngine.TYPE_WHATSAPP.equals(type)) return "WhatsApp & Telegram";
        if (CleanEngine.TYPE_LARGE.equals(type)) return "Large files";
        if (CleanEngine.TYPE_APKS.equals(type)) return "Old APKs";
        if (CleanEngine.TYPE_MEMES.equals(type)) return "Memes & forwarded";
        if (CleanEngine.TYPE_EMPTY_FOLDERS.equals(type)) return "Empty folders";
        if (CleanEngine.TYPE_ALL.equals(type)) return "Review all";
        return "Junk files";
    }

    private void reparentReviewHeader(boolean toList) {
        ViewGroup target = toList ? reviewScrollHeader : (ViewGroup) findViewById(R.id.review_pinned_slot);
        if (target == null) return;
        int[] ids = { R.id.hsv_review_chips, R.id.row_review_select_all };
        for (int id : ids) {
            View v = findViewById(id);
            if (v != null && v.getParent() != target) {
                if (v.getParent() instanceof ViewGroup) {
                    ((ViewGroup) v.getParent()).removeView(v);
                }
                target.addView(v);
            }
        }
        View slot = findViewById(R.id.review_pinned_slot);
        if (slot != null) slot.setVisibility(toList ? View.GONE : View.VISIBLE);
    }

    private void applyViewMode() {
        if (isUnusedAppsMode || isDuplicatesMode) return;
        btnViewMode.setImageResource(isGridMode ? R.drawable.ic_lu_list : R.drawable.ic_lu_layout_grid);
        reparentReviewHeader(true);
        gvItems.setVisibility(View.GONE);
        lvItems.setVisibility(View.VISIBLE);
        lvItems.setDividerHeight(isGridMode ? 0 : ThemeHelper.dp(this, 4f));
        lvItems.setAdapter(isGridMode ? gridRowAdapter : listAdapter);
        if (fastScroller != null) {
            fastScroller.setMinItemsToShow(5);
            fastScroller.attach(lvItems, pos -> {
                int idx = Math.max(0, pos - lvItems.getHeaderViewsCount());
                int itemPos = isGridMode ? Math.min(items.size(), idx * 3 + 1) : Math.min(items.size(), idx + 1);
                return Math.max(1, itemPos) + "/" + Math.max(1, items.size());
            });
        }
        notifyAdapters();
    }

    private void notifyAdapters() {
        if (gridAdapter != null) gridAdapter.notifyDataSetChanged();
        if (gridRowAdapter != null) gridRowAdapter.notifyDataSetChanged();
        if (listAdapter != null) listAdapter.notifyDataSetChanged();
        if (duplicateAdapter != null) duplicateAdapter.notifyDataSetChanged();
        if (appsAdapter != null) appsAdapter.notifyDataSetChanged();
    }

    private void loadItems() {
        io.execute(() -> {
            CleanEngine.CleanReport rep = CleanEngine.getCachedReport();
            if (rep == null) rep = CleanEngine.scan(this);

            if (isUnusedAppsMode) {
                PackageManager pm = getPackageManager();
                List<CleanEngine.UnusedAppEntry> existingApps = new ArrayList<>();
                for (CleanEngine.UnusedAppEntry e : rep.unusedApps) {
                    try {
                        pm.getApplicationInfo(e.packageName, 0);
                        existingApps.add(e);
                    } catch (Throwable ignored) {}
                }
                sortUnusedApps(existingApps);
                main.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    unusedApps = existingApps;
                    selectedPackages.clear();
                    tvEmpty.setVisibility(existingApps.isEmpty() ? View.VISIBLE : View.GONE);
                    notifyAdapters();
                    updateSelectionUi();
                });
                return;
            }

            if (isDuplicatesMode) {
                List<CleanEngine.DuplicateGroup> liveGroups = new ArrayList<>();
                List<String> copyPaths = new ArrayList<>();
                for (CleanEngine.DuplicateGroup g : rep.duplicateGroups) {
                    List<FileItem> existingInGroup = new ArrayList<>();
                    if (g.original != null && new File(g.original.path).exists()) {
                        existingInGroup.add(g.original);
                    }
                    if (g.copies != null) {
                        for (FileItem c : g.copies) {
                            if (c != null && new File(c.path).exists()) existingInGroup.add(c);
                        }
                    }
                    if (existingInGroup.size() >= 2) {
                        FileItem orig = existingInGroup.get(0);
                        List<FileItem> copies = new ArrayList<>(existingInGroup.subList(1, existingInGroup.size()));
                        liveGroups.add(new CleanEngine.DuplicateGroup(orig, copies));
                        for (FileItem c : copies) copyPaths.add(c.path);
                    }
                }
                sortDuplicateGroups(liveGroups);
                final boolean waitStage2 = liveGroups.isEmpty() && !rep.stage2Complete;
                main.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    duplicateGroups = liveGroups;
                    allDuplicateCopyPaths.clear();
                    allDuplicateCopyPaths.addAll(copyPaths);
                    selectedPaths.clear();
                    if (waitStage2) {
                        tvEmpty.setText("Scanning duplicates…");
                        tvEmpty.setVisibility(View.VISIBLE);
                        CleanEngine.scanAsync(CleanReviewActivity.this, false, stage2WaitListener);
                    } else {
                        tvEmpty.setText("Nothing to clean here");
                        tvEmpty.setVisibility(liveGroups.isEmpty() ? View.VISIBLE : View.GONE);
                    }
                    notifyAdapters();
                    updateSelectionUi();
                });
                return;
            }

            List<FileItem> raw = new ArrayList<>();
            if (CleanEngine.TYPE_ALL.equals(cleanType)) raw.addAll(rep.getAllUniqueItems());
            else if (CleanEngine.TYPE_BLURRY.equals(cleanType)) raw.addAll(rep.blurryPhotos);
            else if (CleanEngine.TYPE_SCREENSHOTS.equals(cleanType)) raw.addAll(rep.oldScreenshots);
            else if (CleanEngine.TYPE_DOWNLOADS.equals(cleanType)) raw.addAll(rep.downloadedFiles);
            else if (CleanEngine.TYPE_WHATSAPP.equals(cleanType)) raw.addAll(rep.whatsappClutter);
            else if (CleanEngine.TYPE_LARGE.equals(cleanType)) raw.addAll(rep.largeFiles);
            else if (CleanEngine.TYPE_APKS.equals(cleanType)) raw.addAll(rep.oldApks);
        else if (CleanEngine.TYPE_MEMES.equals(cleanType)) raw.addAll(rep.memesMedia);
        else if (CleanEngine.TYPE_EMPTY_FOLDERS.equals(cleanType)) raw.addAll(rep.emptyFolders);
            else raw.addAll(rep.junkItems);

            List<FileItem> existing = new ArrayList<>(raw.size());
            for (FileItem fi : raw) {
                if (fi != null && fi.path != null) existing.add(fi);
            }
            sortFiles(existing);

            final boolean waitStage2 = existing.isEmpty() && !rep.stage2Complete
                    && CleanEngine.TYPE_BLURRY.equals(cleanType);
            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                items = existing;
                selectedPaths.clear();
                if (waitStage2) {
                    tvEmpty.setText("Scanning photos…");
                    tvEmpty.setVisibility(View.VISIBLE);
                    CleanEngine.scanAsync(CleanReviewActivity.this, false, stage2WaitListener);
                } else {
                    tvEmpty.setText("Nothing to clean here");
                    tvEmpty.setVisibility(existing.isEmpty() ? View.VISIBLE : View.GONE);
                }
                notifyAdapters();
                updateSelectionUi();
            });
        });
    }

    private void sortFiles(List<FileItem> list) {
        Collections.sort(list, (a, b) -> {
            switch (sortMode) {
                case SORT_SIZE_ASC:
                    return Long.compare(a.size, b.size);
                case SORT_DATE_DESC:
                    return Long.compare(b.lastModified, a.lastModified);
                case SORT_DATE_ASC:
                    return Long.compare(a.lastModified, b.lastModified);
                case SORT_NAME_ASC:
                    return safeName(a.name).compareToIgnoreCase(safeName(b.name));
                case SORT_SIZE_DESC:
                default:
                    return Long.compare(b.size, a.size);
            }
        });
    }

    private void sortDuplicateGroups(List<CleanEngine.DuplicateGroup> list) {
        Collections.sort(list, (a, b) -> {
            switch (sortMode) {
                case SORT_SIZE_ASC:
                    return Long.compare(a.recoverableBytes, b.recoverableBytes);
                case SORT_NAME_ASC:
                    return safeName(a.displayName).compareToIgnoreCase(safeName(b.displayName));
                case SORT_SIZE_DESC:
                default:
                    return Long.compare(b.recoverableBytes, a.recoverableBytes);
            }
        });
    }

    private void sortUnusedApps(List<CleanEngine.UnusedAppEntry> list) {
        Collections.sort(list, (a, b) -> {
            switch (sortMode) {
                case SORT_DATE_ASC:
                    return Long.compare(a.lastUsedMs, b.lastUsedMs);
                case SORT_NAME_ASC:
                    return safeName(a.appName).compareToIgnoreCase(safeName(b.appName));
                case SORT_SIZE_DESC:
                default:
                    return Long.compare(b.sizeBytes, a.sizeBytes);
            }
        });
    }

    private static String safeName(String s) {
        return s != null ? s : "";
    }

    private void showSortDialog() {
        if (isUnusedAppsMode) {
            String[] opts = {"Largest first", "Least recently used", "Name (A\u2013Z)"};
            KoshDialog.choices(this, R.drawable.ic_fl_sort, "Sort apps", opts, null, idx -> {
                if (idx == 0) sortMode = SORT_SIZE_DESC;
                else if (idx == 1) sortMode = SORT_DATE_ASC;
                else sortMode = SORT_NAME_ASC;
                sortUnusedApps(unusedApps);
                notifyAdapters();
            });
        } else if (isDuplicatesMode) {
            String[] opts = {"Largest first", "Smallest first", "Name (A\u2013Z)"};
            KoshDialog.choices(this, R.drawable.ic_fl_sort, "Sort duplicates", opts, null, idx -> {
                if (idx == 0) sortMode = SORT_SIZE_DESC;
                else if (idx == 1) sortMode = SORT_SIZE_ASC;
                else sortMode = SORT_NAME_ASC;
                sortDuplicateGroups(duplicateGroups);
                notifyAdapters();
            });
        } else {
            String[] rawOpts = {"Largest first", "Smallest first", "Newest first", "Oldest first", "Name (A\u2013Z)"};
            String[] opts = new String[rawOpts.length];
            for (int i = 0; i < rawOpts.length; i++) opts[i] = (i == sortMode ? rawOpts[i] + "  \u2713" : rawOpts[i]);
            KoshDialog.choices(this, R.drawable.ic_fl_sort, "Sort files", opts, null, idx -> {
                sortMode = idx;
                sortFiles(items);
                notifyAdapters();
            });
        }
    }

    private void toggleSelectAll() {
        if (isUnusedAppsMode) {
            if (unusedApps.isEmpty()) return;
            if (selectedPackages.size() == unusedApps.size()) {
                selectedPackages.clear();
            } else {
                for (CleanEngine.UnusedAppEntry e : unusedApps) selectedPackages.add(e.packageName);
            }
        } else if (isDuplicatesMode) {
            if (allDuplicateCopyPaths.isEmpty()) return;
            boolean allCopiesSelected = true;
            for (String p : allDuplicateCopyPaths) {
                if (!selectedPaths.contains(p)) {
                    allCopiesSelected = false;
                    break;
                }
            }
            if (allCopiesSelected) {
                selectedPaths.clear();
            } else {
                // Smart Duplicates Select-All: selects ONLY copies and protects Originals!
                selectedPaths.clear();
                selectedPaths.addAll(allDuplicateCopyPaths);
            }
        } else {
            if (items.isEmpty()) return;
            if (selectedPaths.size() == items.size()) {
                selectedPaths.clear();
            } else {
                for (FileItem fi : items) selectedPaths.add(fi.path);
            }
        }
        notifyAdapters();
        updateSelectionUi();
    }

    private void toggleFileSelection(String path) {
        if (selectedPaths.contains(path)) selectedPaths.remove(path);
        else selectedPaths.add(path);
        notifyAdapters();
        updateSelectionUi();
    }

    private void toggleAppSelection(String pkg) {
        if (selectedPackages.contains(pkg)) selectedPackages.remove(pkg);
        else selectedPackages.add(pkg);
        notifyAdapters();
        updateSelectionUi();
    }

    private long computeSelectedBytes() {
        long sum = 0L;
        if (isUnusedAppsMode) {
            for (CleanEngine.UnusedAppEntry e : unusedApps) {
                if (selectedPackages.contains(e.packageName)) sum += e.sizeBytes;
            }
        } else if (isDuplicatesMode) {
            for (CleanEngine.DuplicateGroup g : duplicateGroups) {
                if (g.original != null && selectedPaths.contains(g.original.path)) sum += g.original.size;
                if (g.copies != null) {
                    for (FileItem c : g.copies) {
                        if (selectedPaths.contains(c.path)) sum += c.size;
                    }
                }
            }
        } else {
            for (FileItem fi : items) {
                if (selectedPaths.contains(fi.path)) sum += fi.size;
            }
        }
        return sum;
    }

    private void updateSelectionUi() {
        int accent = AccentPalette.getAccentColor(this);
        int onAccent = AccentPalette.getOnAccentColor(this);
        int mutedBg = getColor(R.color.bg_card_elevated);
        int mutedFg = getColor(R.color.text_tertiary);
        int rim = getColor(R.color.surface_rim_strong);
        int brick = AccentPalette.getAccentColor(this);
        float radius = ThemeHelper.dp(this, 23);

        int count = isUnusedAppsMode ? selectedPackages.size() : selectedPaths.size();
        long bytes = computeSelectedBytes();
        boolean hasSel = count > 0;

        boolean allChecked;
        if (isUnusedAppsMode) {
            allChecked = !unusedApps.isEmpty() && count == unusedApps.size();
        } else if (isDuplicatesMode) {
            allChecked = !allDuplicateCopyPaths.isEmpty();
            for (String p : allDuplicateCopyPaths) {
                if (!selectedPaths.contains(p)) {
                    allChecked = false;
                    break;
                }
            }
        } else {
            allChecked = !items.isEmpty() && count == items.size();
        }

        chkSelectAll.setChecked(allChecked);
        TextView tvSelCnt = findViewById(R.id.tv_review_sel_count);
        TextView tvSelSz = findViewById(R.id.tv_review_sel_size);
        if (tvSelCnt != null) tvSelCnt.setText(count + " selected");
        if (tvSelSz != null) tvSelSz.setText(FormatUtils.formatSize(bytes));
        TextView tvSub = findViewById(R.id.tv_review_subtitle);
        if (tvSub != null && !items.isEmpty()) {
            long totB = 0L;
            for (FileItem fi : items) if (fi != null) totB += fi.size;
            tvSub.setText(items.size() + " files \u00B7 " + FormatUtils.formatSize(totB));
            tvSub.setVisibility(View.VISIBLE);
        }
        TextView chipLargest = findViewById(R.id.chip_review_largest);
        if (chipLargest != null) {
            int softBg = AccentPalette.getSoftBg(this);
            chipLargest.setBackground(ThemeHelper.rippleRounded(this, softBg, 11f));
            int chipCol = ThemeHelper.contrastColorFor(softBg);
            chipLargest.setTextColor(chipCol);
            ThemeHelper.setCenteredIconText(chipLargest, R.drawable.ic_lu_arrow_down_wide, chipCol, "Largest first", 15, 6);
        }
        int chipIdleCol = this.getColor(R.color.text_primary);
        TextView chipOldest = findViewById(R.id.chip_review_oldest);
        if (chipOldest != null) {
            ThemeHelper.setCenteredIconText(chipOldest, R.drawable.ic_fl_clock, chipIdleCol, "Oldest", 15, 6);
        }
        TextView chip30d = findViewById(R.id.chip_review_30d);
        if (chip30d != null) {
            ThemeHelper.setCenteredIconText(chip30d, R.drawable.ic_lu_calendar, chipIdleCol, "30+ days", 15, 6);
        }
        tvSelectAll.setText("");

        if (isUnusedAppsMode) {
            GradientDrawable uBg = new GradientDrawable();
            uBg.setCornerRadius(radius);
            if (hasSel) {
                uBg.setColor(accent);
                tvUninstall.setText("Uninstall " + count + (count == 1 ? " app (" : " apps (")
                        + FormatUtils.formatSize(bytes) + ")");
                tvUninstall.setTextColor(onAccent);
                ivUninstall.setColorFilter(onAccent);
                btnUninstall.setAlpha(1f);
            } else {
                uBg.setColor(mutedBg);
                tvUninstall.setText("Uninstall");
                tvUninstall.setTextColor(mutedFg);
                ivUninstall.setColorFilter(mutedFg);
                btnUninstall.setAlpha(0.7f);
            }
            btnUninstall.setBackground(uBg);
            btnUninstall.setEnabled(hasSel);
            return;
        }

        // Move to Trash pill
        GradientDrawable trashBg = new GradientDrawable();
        trashBg.setCornerRadius(radius);
        if (hasSel) {
            trashBg.setColor(accent);
            tvTrash.setText("Move to Trash");
            tvTrash.setTextColor(onAccent);
            ivTrash.setColorFilter(onAccent);
            btnTrash.setAlpha(1f);
        } else {
            trashBg.setColor(mutedBg);
            tvTrash.setText("Move to Trash");
            tvTrash.setTextColor(mutedFg);
            ivTrash.setColorFilter(mutedFg);
            btnTrash.setAlpha(0.7f);
        }
        btnTrash.setBackground(trashBg);
        btnTrash.setEnabled(hasSel);

        // Compact filled dark-red Delete pill (Screen 14 exact — zero clipping!)
        GradientDrawable delBg = new GradientDrawable();
        delBg.setCornerRadius(radius);
        if (hasSel) {
            boolean darkDel = ThemeHelper.isNightActive(this);
            delBg.setColor(darkDel ? getColor(R.color.fy_danger_bg) : AccentPalette.getSoftBg(this));
            int delFg = darkDel ? getColor(R.color.fy_danger_fg) : AccentPalette.getAccentColor(this);
            tvDelete.setText("Delete");
            tvDelete.setTextColor(delFg);
            ivDelete.setColorFilter(delFg);
            btnDelete.setAlpha(1f);
        } else {
            delBg.setColor(mutedBg);
            tvDelete.setText("Delete");
            tvDelete.setTextColor(mutedFg);
            ivDelete.setColorFilter(mutedFg);
            btnDelete.setAlpha(0.7f);
        }
        btnDelete.setBackground(delBg);
        btnDelete.setEnabled(hasSel);
    }

    private void confirmMoveToTrash() {
        if (selectedPaths.isEmpty()) return;
        int n = selectedPaths.size();
        long bytes = computeSelectedBytes();
        KoshDialog.confirm(this, R.drawable.ic_fl_trash, false,
                "Move " + n + (n == 1 ? " item" : " items") + " to Trash?",
                FormatUtils.formatSize(bytes) + " will be moved to Trash and can be restored within 30 days.",
                "Move to Trash",
                () -> {
                    List<String> sel = new ArrayList<>(selectedPaths);
                    final AtomicBoolean cancel = new AtomicBoolean(false);
                    final KoshProgressSheet sheet = KoshProgressSheet.show(this, R.drawable.ic_fl_trash, false,
                            "Moving " + sel.size() + (sel.size() == 1 ? " item" : " items") + " to Trash…",
                            false, () -> cancel.set(true));
                    io.execute(() -> {
                        int moved = TrashStore.get(this).moveToTrashSmart(sel, cancel, (bd, bt, d, t, name) -> {
                            if (sheet != null) sheet.updateSmartProgress(bd, bt, d, t, name);
                        }).size();
                        FileIndexDb.get(this).removePathsAsync(sel);
                        FolderSizeCache.clearAll();
                        StorageEngine.invalidateStatsCache(this);
                        CleanEngine.removePathsFromCache(this, sel);
                        List<String> actuallyRemoved = new ArrayList<>();
                        for (String p : sel) {
                            if (p != null && !new File(p).exists()) actuallyRemoved.add(p);
                        }
                        final List<String> removedNow = actuallyRemoved.isEmpty() && moved > 0 ? sel : actuallyRemoved;
                        main.post(() -> {
                            if (sheet != null) sheet.dismissSafely();
                            if (isFinishing() || isDestroyed()) return;
                            pruneDeletedPathsFromUi(removedNow);
                            Toast.makeText(this, "Moved " + moved + " item(s) to Trash", Toast.LENGTH_SHORT).show();
                        });
                    });
                });
    }

    private void confirmDeletePermanently() {
        if (selectedPaths.isEmpty()) return;
        int n = selectedPaths.size();
        long bytes = computeSelectedBytes();
        KoshDialog.confirm(this, R.drawable.ic_fl_trash, true,
                "Delete " + n + (n == 1 ? " item" : " items") + " permanently?",
                FormatUtils.formatSize(bytes) + " will be permanently erased from storage. This cannot be undone.",
                "Delete forever",
                () -> {
                    List<String> sel = new ArrayList<>(selectedPaths);
                    final AtomicBoolean cancel = new AtomicBoolean(false);
                    final KoshProgressSheet sheet = KoshProgressSheet.show(this, R.drawable.ic_fl_close, true,
                            "Deleting " + sel.size() + (sel.size() == 1 ? " item…" : " items…"),
                            false, () -> cancel.set(true));
                    io.execute(() -> {
                        int deleted = FileOps.deleteAllSmart(this, sel, cancel, (bd, bt, d, t, name) -> {
                            if (sheet != null) sheet.updateSmartProgress(bd, bt, d, t, name);
                        });
                        FolderSizeCache.clearAll();
                        StorageEngine.invalidateStatsCache(this);
                        CleanEngine.removePathsFromCache(this, sel);
                        List<String> actuallyRemoved = new ArrayList<>();
                        for (String p : sel) {
                            if (p != null && !new File(p).exists()) actuallyRemoved.add(p);
                        }
                        final List<String> removedNow = actuallyRemoved.isEmpty() && deleted > 0 ? sel : actuallyRemoved;
                        main.post(() -> {
                            if (sheet != null) sheet.dismissSafely();
                            if (isFinishing() || isDestroyed()) return;
                            pruneDeletedPathsFromUi(removedNow);
                            Toast.makeText(this, "Deleted " + deleted + " item(s)", Toast.LENGTH_SHORT).show();
                        });
                    });
                });
    }

    private void pruneDeletedPathsFromUi(List<String> removedPaths) {
        if (removedPaths == null || removedPaths.isEmpty()) return;
        Set<String> removed = new HashSet<>(removedPaths);
        selectedPaths.removeAll(removed);
        if (isDuplicatesMode) {
            List<CleanEngine.DuplicateGroup> nextGroups = new ArrayList<>();
            List<String> nextCopies = new ArrayList<>();
            for (CleanEngine.DuplicateGroup g : duplicateGroups) {
                if (g == null) continue;
                List<FileItem> alive = new ArrayList<>();
                if (g.original != null && g.original.path != null && !removed.contains(g.original.path)) {
                    alive.add(g.original);
                }
                if (g.copies != null) {
                    for (FileItem c : g.copies) {
                        if (c != null && c.path != null && !removed.contains(c.path)) alive.add(c);
                    }
                }
                if (alive.size() >= 2) {
                    FileItem orig = alive.get(0);
                    List<FileItem> copies = new ArrayList<>(alive.subList(1, alive.size()));
                    nextGroups.add(new CleanEngine.DuplicateGroup(orig, copies));
                    for (FileItem c : copies) nextCopies.add(c.path);
                }
            }
            duplicateGroups = nextGroups;
            allDuplicateCopyPaths.clear();
            allDuplicateCopyPaths.addAll(nextCopies);
            tvEmpty.setText("Nothing to clean here");
            tvEmpty.setVisibility(duplicateGroups.isEmpty() ? View.VISIBLE : View.GONE);
        } else {
            for (int i = items.size() - 1; i >= 0; i--) {
                FileItem fi = items.get(i);
                if (fi == null || fi.path == null || removed.contains(fi.path)) {
                    items.remove(i);
                }
            }
            tvEmpty.setText("Nothing to clean here");
            tvEmpty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        }
        notifyAdapters();
        updateSelectionUi();
    }

    private void confirmBatchUninstall() {
        if (selectedPackages.isEmpty()) return;
        int n = selectedPackages.size();
        long bytes = computeSelectedBytes();
        KoshDialog.confirm(this, R.drawable.ic_fl_apps, true,
                "Uninstall " + n + (n == 1 ? " app?" : " apps?"),
                "Android will prompt you to confirm uninstalling each selected app ("
                        + FormatUtils.formatSize(bytes) + ").",
                "Uninstall",
                () -> {
                    uninstallQueue.clear();
                    uninstallQueue.addAll(selectedPackages);
                    launchNextUninstall();
                });
    }

    private void launchNextUninstall() {
        if (uninstallQueue.isEmpty()) {
            io.execute(() -> {
                CleanEngine.scan(this);
                main.post(() -> {
                    if (!isFinishing() && !isDestroyed()) loadItems();
                });
            });
            return;
        }
        String pkg = uninstallQueue.poll();
        if (pkg == null) {
            launchNextUninstall();
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable ignored) {
            launchNextUninstall();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_UNINSTALL) {
            launchNextUninstall();
        }
    }

    private static String parentFolderName(String path) {
        if (path == null) return "Internal storage";
        File p = new File(path).getParentFile();
        if (p == null || p.getName() == null || p.getName().isEmpty()) return "Internal storage";
        return p.getName();
    }

    // ==================== Grouped Duplicates Cluster Adapter ====================

    private final class DuplicateGroupAdapter extends BaseAdapter {
        private final int dupCornerPx = ThemeHelper.dp(CleanReviewActivity.this, 12);
        private final ViewOutlineProvider dupOutline12 = new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dupCornerPx);
            }
        };
        @Override
        public int getCount() {
            return duplicateGroups.size();
        }

        @Override
        public CleanEngine.DuplicateGroup getItem(int position) {
            return duplicateGroups.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            CleanEngine.DuplicateGroup group = duplicateGroups.get(position);
            LinearLayout cluster = new LinearLayout(CleanReviewActivity.this);
            cluster.setOrientation(LinearLayout.VERTICAL);
            int ph = ThemeHelper.dp(CleanReviewActivity.this, 16);
            cluster.setPadding(ph, ThemeHelper.dp(CleanReviewActivity.this, 12), ph, ThemeHelper.dp(CleanReviewActivity.this, 10));

            // Cluster header row (filename + recoverable summary)
            LinearLayout header = new LinearLayout(CleanReviewActivity.this);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);

            TextView tvTitle = new TextView(CleanReviewActivity.this);
            tvTitle.setText(group.displayName);
            tvTitle.setTextColor(getColor(R.color.text_primary));
            tvTitle.setTextSize(14.5f);
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            tvTitle.setMaxLines(1);
            tvTitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            header.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvMeta = new TextView(CleanReviewActivity.this);
            int copyCount = group.copies != null ? group.copies.size() : 0;
            tvMeta.setText(copyCount + (copyCount == 1 ? " copy" : " copies"));
            tvMeta.setTextColor(getColor(R.color.text_tertiary));
            tvMeta.setTextSize(12f);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.leftMargin = ThemeHelper.dp(CleanReviewActivity.this, 10);
            header.addView(tvMeta, mlp);

            cluster.addView(header);

            // Build ordered list: [Original, Copy 1, Copy 2, ...]
            List<FileItem> allInCluster = new ArrayList<>();
            if (group.original != null) allInCluster.add(group.original);
            if (group.copies != null) allInCluster.addAll(group.copies);

            int gap = ThemeHelper.dp(CleanReviewActivity.this, 10);
            for (int i = 0; i < allInCluster.size(); i += 2) {
                LinearLayout row = new LinearLayout(CleanReviewActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = ThemeHelper.dp(CleanReviewActivity.this, 10);

                View leftCard = buildDuplicateTileCard(allInCluster.get(i), i == 0, allInCluster);
                LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp1.rightMargin = gap / 2;
                row.addView(leftCard, lp1);

                if (i + 1 < allInCluster.size()) {
                    View rightCard = buildDuplicateTileCard(allInCluster.get(i + 1), false, allInCluster);
                    LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    lp2.leftMargin = gap / 2;
                    row.addView(rightCard, lp2);
                } else {
                    View spacer = new View(CleanReviewActivity.this);
                    LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, 1, 1f);
                    lp2.leftMargin = gap / 2;
                    row.addView(spacer, lp2);
                }
                cluster.addView(row, rlp);
            }

            // Subtle cluster separator
            View div = new View(CleanReviewActivity.this);
            div.setBackgroundColor(getColor(R.color.divider));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(CleanReviewActivity.this, 1));
            dlp.topMargin = ThemeHelper.dp(CleanReviewActivity.this, 14);
            cluster.addView(div, dlp);

            return cluster;
        }

        private View buildDuplicateTileCard(final FileItem item, boolean isOriginal, final List<FileItem> siblings) {
            LinearLayout card = new LinearLayout(CleanReviewActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);

            int corner = dupCornerPx;
            SquareTileLayout preview = new SquareTileLayout(CleanReviewActivity.this);
            preview.setBackgroundColor(getColor(R.color.bg_card_elevated));
            preview.setClipToOutline(true);
            preview.setOutlineProvider(dupOutline12);

            String lower = item.name != null ? item.name.toLowerCase(Locale.US) : "";
            if (item.isImage() || item.isVideo()) {
                ImageView iv = new ImageView(CleanReviewActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                preview.addView(iv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                ThumbnailLoader.load(CleanReviewActivity.this, item, iv, R.drawable.ic_fl_image);
            } else if (lower.endsWith(".pdf")) {
                TextView tvPdf = new TextView(CleanReviewActivity.this);
                tvPdf.setText("PDF");
                tvPdf.setTextColor(Color.WHITE);
                tvPdf.setTextSize(12f);
                tvPdf.setTypeface(Typeface.DEFAULT_BOLD);
                tvPdf.setGravity(Gravity.CENTER);
                GradientDrawable pbg = new GradientDrawable();
                pbg.setColor(AccentPalette.getAccentColor(CleanReviewActivity.this));
                pbg.setCornerRadius(ThemeHelper.dp(CleanReviewActivity.this, 6));
                tvPdf.setBackground(pbg);
                preview.addView(tvPdf, new FrameLayout.LayoutParams(
                        ThemeHelper.dp(CleanReviewActivity.this, 44), ThemeHelper.dp(CleanReviewActivity.this, 26), Gravity.CENTER));
            } else {
                ImageView iv = new ImageView(CleanReviewActivity.this);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                if (lower.endsWith(".apk")) {
                    iv.setImageResource(R.drawable.ic_fl_apps);
                    ThumbnailLoader.load(CleanReviewActivity.this, item, iv, R.drawable.ic_fl_apps);
                } else {
                    iv.setImageResource(FormatUtils.iconForMime(false, item.mimeType, item.name));
                    iv.setColorFilter(getColor(R.color.text_secondary));
                }
                int sz = ThemeHelper.dp(CleanReviewActivity.this, 36);
                preview.addView(iv, new FrameLayout.LayoutParams(sz, sz, Gravity.CENTER));
            }

            // Top scrim with checkbox + expand/play preview
            LinearLayout topScrim = new LinearLayout(CleanReviewActivity.this);
            topScrim.setOrientation(LinearLayout.HORIZONTAL);
            topScrim.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable scrimBg = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0xBC000000, 0x38000000, 0x00000000});
            topScrim.setBackground(scrimBg);
            int pad = ThemeHelper.dp(CleanReviewActivity.this, 8);
            topScrim.setPadding(pad, pad, pad, ThemeHelper.dp(CleanReviewActivity.this, 10));

            boolean checked = selectedPaths.contains(item.path);
            KoshCheckCircle chk = new KoshCheckCircle(CleanReviewActivity.this);
            chk.setOnMediaOverlay(true);
            chk.setChecked(checked);
            topScrim.addView(chk, new LinearLayout.LayoutParams(
                    ThemeHelper.dp(CleanReviewActivity.this, 22), ThemeHelper.dp(CleanReviewActivity.this, 22)));

            topScrim.addView(new View(CleanReviewActivity.this),
                    new LinearLayout.LayoutParams(0, 1, 1f));

            ImageView btnPreview = new ImageView(CleanReviewActivity.this);
            btnPreview.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            int pPad = ThemeHelper.dp(CleanReviewActivity.this, 4);
            btnPreview.setPadding(pPad, pPad, pPad, pPad);
            if (item.isVideo()) {
                GradientDrawable playCircle = new GradientDrawable();
                playCircle.setShape(GradientDrawable.OVAL);
                playCircle.setColor(0xEEFFFFFF);
                btnPreview.setBackground(playCircle);
                btnPreview.setImageResource(R.drawable.ic_fl_play);
                btnPreview.setColorFilter(0xFF111111);
            } else {
                btnPreview.setImageResource(R.drawable.ic_lu_external_link);
                btnPreview.setColorFilter(Color.WHITE);
            }
            btnPreview.setOnClickListener(v -> FileRouter.open(CleanReviewActivity.this, item, siblings));
            topScrim.addView(btnPreview, new LinearLayout.LayoutParams(
                    ThemeHelper.dp(CleanReviewActivity.this, 24), ThemeHelper.dp(CleanReviewActivity.this, 24)));

            preview.addView(topScrim, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(CleanReviewActivity.this, 44), Gravity.TOP));

            // Bottom-left "Original" pill badge on the preserved Original file
            if (isOriginal) {
                TextView badge = new TextView(CleanReviewActivity.this);
                badge.setText("Original");
                badge.setTextColor(Color.WHITE);
                badge.setTextSize(11f);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                GradientDrawable bbg = new GradientDrawable();
                bbg.setColor(0xCC121417);
                bbg.setCornerRadius(ThemeHelper.dp(CleanReviewActivity.this, 10));
                bbg.setStroke(ThemeHelper.dp(CleanReviewActivity.this, 1),
                        (AccentPalette.getAccentColor(CleanReviewActivity.this) & 0x00FFFFFF) | 0xAA000000);
                badge.setBackground(bbg);
                badge.setPadding(ThemeHelper.dp(CleanReviewActivity.this, 9), ThemeHelper.dp(CleanReviewActivity.this, 3),
                        ThemeHelper.dp(CleanReviewActivity.this, 9), ThemeHelper.dp(CleanReviewActivity.this, 3));
                FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.START);
                blp.leftMargin = ThemeHelper.dp(CleanReviewActivity.this, 8);
                blp.bottomMargin = ThemeHelper.dp(CleanReviewActivity.this, 8);
                preview.addView(badge, blp);
            }

            if (checked) {
                View selBorder = new View(CleanReviewActivity.this);
                GradientDrawable sb = new GradientDrawable();
                sb.setColor(0x1E000000);
                sb.setCornerRadius(corner);
                sb.setStroke(ThemeHelper.dp(CleanReviewActivity.this, 2.5f),
                        AccentPalette.getAccentColor(CleanReviewActivity.this));
                selBorder.setBackground(sb);
                preview.addView(selBorder, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }

            card.addView(preview, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView tvFolder = new TextView(CleanReviewActivity.this);
            tvFolder.setText(parentFolderName(item.path));
            tvFolder.setTextColor(getColor(R.color.text_primary));
            tvFolder.setTextSize(13f);
            tvFolder.setMaxLines(1);
            tvFolder.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            flp.topMargin = ThemeHelper.dp(CleanReviewActivity.this, 6);
            card.addView(tvFolder, flp);

            TextView tvSize = new TextView(CleanReviewActivity.this);
            tvSize.setText(FormatUtils.formatSize(item.size));
            tvSize.setTextColor(getColor(R.color.text_secondary));
            tvSize.setTextSize(12f);
            tvSize.setMaxLines(1);
            card.addView(tvSize);

            card.setOnClickListener(v -> toggleFileSelection(item.path));
            return card;
        }
    }

    // ==================== 3-Column Visual Grid Adapter ====================

    private static final class SquareTileLayout extends FrameLayout {
        SquareTileLayout(Context ctx) {
            super(ctx);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, widthMeasureSpec);
        }
    }

    private final class GridFileAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public FileItem getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            GridHolder h;
            if (convertView == null) {
                SquareTileLayout root = new SquareTileLayout(CleanReviewActivity.this);
                int corner = ThemeHelper.dp(CleanReviewActivity.this, 8);
                root.setBackgroundColor(getColor(R.color.bg_card_elevated));
                root.setClipToOutline(true);
                root.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), corner);
                    }
                });

                ImageView ivThumb = new ImageView(CleanReviewActivity.this);
                ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                root.addView(ivThumb, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                // Non-media center icon / PDF badge + bottom filename
                LinearLayout nonMediaBox = new LinearLayout(CleanReviewActivity.this);
                nonMediaBox.setOrientation(LinearLayout.VERTICAL);
                nonMediaBox.setGravity(Gravity.CENTER);
                int pad = ThemeHelper.dp(CleanReviewActivity.this, 8);
                nonMediaBox.setPadding(pad, ThemeHelper.dp(CleanReviewActivity.this, 26), pad, pad);

                ImageView ivCenterIcon = new ImageView(CleanReviewActivity.this);
                ivCenterIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                nonMediaBox.addView(ivCenterIcon, new LinearLayout.LayoutParams(
                        ThemeHelper.dp(CleanReviewActivity.this, 36), ThemeHelper.dp(CleanReviewActivity.this, 36)));

                TextView tvPdfBadge = new TextView(CleanReviewActivity.this);
                tvPdfBadge.setText("PDF");
                tvPdfBadge.setTextColor(Color.WHITE);
                tvPdfBadge.setTextSize(11f);
                tvPdfBadge.setTypeface(Typeface.DEFAULT_BOLD);
                tvPdfBadge.setGravity(Gravity.CENTER);
                GradientDrawable pbg = new GradientDrawable();
                pbg.setColor(AccentPalette.getAccentColor(CleanReviewActivity.this));
                pbg.setCornerRadius(ThemeHelper.dp(CleanReviewActivity.this, 6));
                tvPdfBadge.setBackground(pbg);
                nonMediaBox.addView(tvPdfBadge, new LinearLayout.LayoutParams(
                        ThemeHelper.dp(CleanReviewActivity.this, 38), ThemeHelper.dp(CleanReviewActivity.this, 24)));

                TextView tvTileName = new TextView(CleanReviewActivity.this);
                tvTileName.setTextColor(getColor(R.color.text_primary));
                tvTileName.setTextSize(11f);
                tvTileName.setMaxLines(1);
                tvTileName.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                tvTileName.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                nlp.topMargin = ThemeHelper.dp(CleanReviewActivity.this, 8);
                nonMediaBox.addView(tvTileName, nlp);

                root.addView(nonMediaBox, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                // Top dark gradient scrim with Checkbox | Size | Play/Expand
                // Screen 14 exact: Check circle at TOP-RIGHT + Dark pill size at BOTTOM-LEFT (zero clutter)
                KoshCheckCircle chk = new KoshCheckCircle(CleanReviewActivity.this);
                chk.setOnMediaOverlay(true);
                FrameLayout.LayoutParams chklp = new FrameLayout.LayoutParams(
                        ThemeHelper.dp(CleanReviewActivity.this, 24), ThemeHelper.dp(CleanReviewActivity.this, 24), Gravity.TOP | Gravity.END);
                chklp.topMargin = ThemeHelper.dp(CleanReviewActivity.this, 7);
                chklp.setMarginEnd(ThemeHelper.dp(CleanReviewActivity.this, 7));
                root.addView(chk, chklp);

                TextView tvSize = new TextView(CleanReviewActivity.this);
                tvSize.setTextColor(Color.WHITE);
                tvSize.setTextSize(11f);
                tvSize.setTypeface(Typeface.DEFAULT_BOLD);
                tvSize.setMaxLines(1);
                tvSize.setEllipsize(TextUtils.TruncateAt.END);
                tvSize.setBackground(FileyThemeEngine.rounded(CleanReviewActivity.this, 0xCC0B1211, 10f));
                tvSize.setPadding(ThemeHelper.dp(CleanReviewActivity.this, 8f), ThemeHelper.dp(CleanReviewActivity.this, 3f),
                        ThemeHelper.dp(CleanReviewActivity.this, 8f), ThemeHelper.dp(CleanReviewActivity.this, 3f));
                FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
                slp.setMarginStart(ThemeHelper.dp(CleanReviewActivity.this, 7));
                slp.bottomMargin = ThemeHelper.dp(CleanReviewActivity.this, 7);
                root.addView(tvSize, slp);

                ImageView btnPreview = new ImageView(CleanReviewActivity.this);
                btnPreview.setVisibility(View.GONE);

                // Selection border overlay
                View selBorder = new View(CleanReviewActivity.this);
                GradientDrawable sb = new GradientDrawable();
                sb.setColor(0x1E000000);
                sb.setCornerRadius(corner);
                sb.setStroke(ThemeHelper.dp(CleanReviewActivity.this, 2.5f),
                        AccentPalette.getAccentColor(CleanReviewActivity.this));
                selBorder.setBackground(sb);
                selBorder.setVisibility(View.GONE);
                root.addView(selBorder, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                h = new GridHolder();
                h.ivThumb = ivThumb;
                h.nonMediaBox = nonMediaBox;
                h.ivCenterIcon = ivCenterIcon;
                h.tvPdfBadge = tvPdfBadge;
                h.tvTileName = tvTileName;
                h.chk = chk;
                h.tvSize = tvSize;
                h.btnPreview = btnPreview;
                h.selBorder = selBorder;
                h.playCircle = new GradientDrawable();
                h.playCircle.setShape(GradientDrawable.OVAL);
                h.playCircle.setColor(0xEEFFFFFF);
                final GridHolder holderRef = h;
                btnPreview.setOnClickListener(v -> {
                    if (holderRef.boundItem != null) FileRouter.open(CleanReviewActivity.this, holderRef.boundItem, items);
                });
                root.setOnClickListener(v -> {
                    if (holderRef.boundItem != null) toggleFileSelection(holderRef.boundItem.path);
                });
                root.setOnLongClickListener(v -> {
                    if (holderRef.boundItem != null) FileRouter.open(CleanReviewActivity.this, holderRef.boundItem, items);
                    return true;
                });
                root.setTag(h);
                convertView = root;
            } else {
                h = (GridHolder) convertView.getTag();
            }

            final FileItem item = items.get(position);
            h.boundItem = item;
            boolean checked = selectedPaths.contains(item.path);
            h.chk.setChecked(checked);
            int selVis = checked ? View.VISIBLE : View.GONE;
            if (h.selBorder.getVisibility() != selVis) h.selBorder.setVisibility(selVis);
            h.tvSize.setText(FormatUtils.formatSize(item.size));

            String lower = item.name != null ? item.name.toLowerCase(Locale.US) : "";
            boolean isMedia = item.isImage() || item.isVideo();
            boolean isPdf = lower.endsWith(".pdf");
            if (isMedia || isPdf) {
                if (h.ivThumb.getVisibility() != View.VISIBLE) h.ivThumb.setVisibility(View.VISIBLE);
                if (h.nonMediaBox.getVisibility() != View.GONE) h.nonMediaBox.setVisibility(View.GONE);
                ThumbnailLoader.load(CleanReviewActivity.this, item, h.ivThumb, isPdf ? R.drawable.ic_fl_doc : R.drawable.ic_fl_image);
            } else {
                if (h.ivThumb.getVisibility() != View.GONE) h.ivThumb.setVisibility(View.GONE);
                if (h.nonMediaBox.getVisibility() != View.VISIBLE) h.nonMediaBox.setVisibility(View.VISIBLE);
                h.tvTileName.setText(item.name);
                if (h.ivCenterIcon.getVisibility() != View.VISIBLE) h.ivCenterIcon.setVisibility(View.VISIBLE);
                if (h.tvPdfBadge.getVisibility() != View.GONE) h.tvPdfBadge.setVisibility(View.GONE);
                if (lower.endsWith(".apk")) {
                    h.ivCenterIcon.clearColorFilter();
                    h.ivCenterIcon.setImageResource(R.drawable.ic_fl_apps);
                    ThumbnailLoader.load(CleanReviewActivity.this, item, h.ivCenterIcon, R.drawable.ic_fl_apps);
                } else if (item.isAudio()) {
                    h.ivCenterIcon.clearColorFilter();
                    h.ivCenterIcon.setImageResource(R.drawable.ic_fl_music);
                    ThumbnailLoader.load(CleanReviewActivity.this, item, h.ivCenterIcon, R.drawable.ic_fl_music);
                } else {
                    h.ivCenterIcon.setImageResource(FormatUtils.iconForMime(false, item.mimeType, item.name));
                    h.ivCenterIcon.setColorFilter(getColor(R.color.text_secondary));
                }
            }

            int vidMode = item.isVideo() ? 1 : 0;
            if (h.lastVideoMode != vidMode) {
                h.lastVideoMode = vidMode;
                if (vidMode == 1) {
                    h.btnPreview.setBackground(h.playCircle);
                    h.btnPreview.setImageResource(R.drawable.ic_fl_play);
                    h.btnPreview.setColorFilter(0xFF111111);
                } else {
                    h.btnPreview.setBackground(null);
                    h.btnPreview.setImageResource(R.drawable.ic_lu_external_link);
                    h.btnPreview.setColorFilter(Color.WHITE);
                }
            }

            return convertView;
        }
    }

    private static final class GridHolder {
        ImageView ivThumb, ivCenterIcon, btnPreview;
        View nonMediaBox, selBorder;
        TextView tvPdfBadge, tvTileName, tvSize;
        KoshCheckCircle chk;
        GradientDrawable playCircle;
        FileItem boundItem;
        int lastVideoMode = -1;
    }

    // ==================== List Mode File Adapter ====================

    private final class ListFileAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public FileItem getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ListHolder h;
            if (convertView == null) {
                LinearLayout row = new LinearLayout(CleanReviewActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                int ph = ThemeHelper.dp(CleanReviewActivity.this, 16);
                int pv = ThemeHelper.dp(CleanReviewActivity.this, 9);
                row.setPadding(ph, pv, ph, pv);

                int thumbSz = ThemeHelper.dp(CleanReviewActivity.this, 48);
                int corner = ThemeHelper.dp(CleanReviewActivity.this, 10);
                FrameLayout thumbBox = new FrameLayout(CleanReviewActivity.this);
                GradientDrawable tbg = new GradientDrawable();
                tbg.setColor(getColor(R.color.bg_card_elevated));
                tbg.setCornerRadius(corner);
                tbg.setStroke(ThemeHelper.dp(CleanReviewActivity.this, 1), getColor(R.color.surface_rim));
                thumbBox.setBackground(tbg);
                thumbBox.setClipToOutline(true);
                thumbBox.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), corner);
                    }
                });

                ImageView ivThumb = new ImageView(CleanReviewActivity.this);
                ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                thumbBox.addView(ivThumb, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                ImageView ivIcon = new ImageView(CleanReviewActivity.this);
                ivIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                int iconSz = ThemeHelper.dp(CleanReviewActivity.this, 22);
                thumbBox.addView(ivIcon, new FrameLayout.LayoutParams(iconSz, iconSz, Gravity.CENTER));

                TextView tvPdf = new TextView(CleanReviewActivity.this);
                tvPdf.setText("PDF");
                tvPdf.setTextColor(Color.WHITE);
                tvPdf.setTextSize(10f);
                tvPdf.setTypeface(Typeface.DEFAULT_BOLD);
                tvPdf.setGravity(Gravity.CENTER);
                GradientDrawable pbg = new GradientDrawable();
                pbg.setColor(AccentPalette.getAccentColor(CleanReviewActivity.this));
                pbg.setCornerRadius(ThemeHelper.dp(CleanReviewActivity.this, 5));
                tvPdf.setBackground(pbg);
                thumbBox.addView(tvPdf, new FrameLayout.LayoutParams(
                        ThemeHelper.dp(CleanReviewActivity.this, 32), ThemeHelper.dp(CleanReviewActivity.this, 20), Gravity.CENTER));

                row.addView(thumbBox, new LinearLayout.LayoutParams(thumbSz, thumbSz));

                LinearLayout textCol = new LinearLayout(CleanReviewActivity.this);
                textCol.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tlp.leftMargin = ThemeHelper.dp(CleanReviewActivity.this, 14);
                tlp.rightMargin = ThemeHelper.dp(CleanReviewActivity.this, 12);

                TextView tvName = new TextView(CleanReviewActivity.this);
                tvName.setTextColor(getColor(R.color.text_primary));
                tvName.setTextSize(14.5f);
                tvName.setMaxLines(1);
                tvName.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                textCol.addView(tvName);

                TextView tvSub = new TextView(CleanReviewActivity.this);
                tvSub.setTextColor(getColor(R.color.text_secondary));
                tvSub.setTextSize(12.5f);
                tvSub.setMaxLines(1);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                slp.topMargin = ThemeHelper.dp(CleanReviewActivity.this, 3);
                textCol.addView(tvSub, slp);

                row.addView(textCol, tlp);

                KoshCheckCircle chk = new KoshCheckCircle(CleanReviewActivity.this);
                row.addView(chk, new LinearLayout.LayoutParams(
                        ThemeHelper.dp(CleanReviewActivity.this, 22), ThemeHelper.dp(CleanReviewActivity.this, 22)));

                h = new ListHolder();
                h.thumbBox = thumbBox;
                h.ivThumb = ivThumb;
                h.ivIcon = ivIcon;
                h.tvPdf = tvPdf;
                h.tvName = tvName;
                h.tvSub = tvSub;
                h.chk = chk;
                final ListHolder holderRef = h;
                thumbBox.setOnClickListener(v -> {
                    if (holderRef.boundItem != null) FileRouter.open(CleanReviewActivity.this, holderRef.boundItem, items);
                });
                row.setOnClickListener(v -> {
                    if (holderRef.boundItem != null) toggleFileSelection(holderRef.boundItem.path);
                });
                row.setTag(h);
                convertView = row;
            } else {
                h = (ListHolder) convertView.getTag();
            }

            final FileItem item = items.get(position);
            h.boundItem = item;
            boolean checked = selectedPaths.contains(item.path);
            h.chk.setChecked(checked);
            h.tvName.setText(item.name);
            String dateStr = FormatUtils.formatDate(item.lastModified);
            h.tvSub.setText(dateStr.isEmpty()
                    ? FormatUtils.formatSize(item.size)
                    : FormatUtils.formatSize(item.size) + ", " + dateStr);

            String lower = item.name != null ? item.name.toLowerCase(Locale.US) : "";
            if (item.isImage() || item.isVideo()) {
                if (h.ivThumb.getVisibility() != View.VISIBLE) h.ivThumb.setVisibility(View.VISIBLE);
                h.ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                if (h.ivIcon.getVisibility() != View.GONE) h.ivIcon.setVisibility(View.GONE);
                if (h.tvPdf.getVisibility() != View.GONE) h.tvPdf.setVisibility(View.GONE);
                ThumbnailLoader.load(CleanReviewActivity.this, item, h.ivThumb, R.drawable.ic_fl_image);
            } else if (lower.endsWith(".pdf")) {
                if (h.ivThumb.getVisibility() != View.GONE) h.ivThumb.setVisibility(View.GONE);
                if (h.ivIcon.getVisibility() != View.GONE) h.ivIcon.setVisibility(View.GONE);
                if (h.tvPdf.getVisibility() != View.VISIBLE) h.tvPdf.setVisibility(View.VISIBLE);
            } else if (lower.endsWith(".apk")) {
                if (h.ivThumb.getVisibility() != View.VISIBLE) h.ivThumb.setVisibility(View.VISIBLE);
                if (h.ivIcon.getVisibility() != View.GONE) h.ivIcon.setVisibility(View.GONE);
                if (h.tvPdf.getVisibility() != View.GONE) h.tvPdf.setVisibility(View.GONE);
                h.ivThumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
                ThumbnailLoader.load(CleanReviewActivity.this, item, h.ivThumb, R.drawable.ic_fl_apps);
            } else {
                if (h.ivThumb.getVisibility() != View.GONE) h.ivThumb.setVisibility(View.GONE);
                if (h.ivIcon.getVisibility() != View.VISIBLE) h.ivIcon.setVisibility(View.VISIBLE);
                if (h.tvPdf.getVisibility() != View.GONE) h.tvPdf.setVisibility(View.GONE);
                h.ivIcon.setImageResource(FormatUtils.iconForMime(false, item.mimeType, item.name));
                h.ivIcon.setColorFilter(item.isAudio()
                        ? AccentPalette.getAccentColor(CleanReviewActivity.this)
                        : getColor(R.color.text_secondary));
            }

            return convertView;
        }
    }

    private static final class ListHolder {
        FrameLayout thumbBox;
        ImageView ivThumb, ivIcon;
        TextView tvPdf, tvName, tvSub;
        KoshCheckCircle chk;
        FileItem boundItem;
    }

    // ==================== Unused Apps List Adapter ====================

    private final class UnusedAppsAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return unusedApps.size();
        }

        @Override
        public CleanEngine.UnusedAppEntry getItem(int position) {
            return unusedApps.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            AppHolder h;
            if (convertView == null) {
                LinearLayout row = new LinearLayout(CleanReviewActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                int ph = ThemeHelper.dp(CleanReviewActivity.this, 16);
                int pv = ThemeHelper.dp(CleanReviewActivity.this, 11);
                row.setPadding(ph, pv, ph, pv);

                int iconSz = ThemeHelper.dp(CleanReviewActivity.this, 44);
                int corner = ThemeHelper.dp(CleanReviewActivity.this, 12);
                ImageView ivApp = new ImageView(CleanReviewActivity.this);
                ivApp.setScaleType(ImageView.ScaleType.CENTER_CROP);
                ivApp.setClipToOutline(true);
                ivApp.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), corner);
                    }
                });
                row.addView(ivApp, new LinearLayout.LayoutParams(iconSz, iconSz));

                LinearLayout col = new LinearLayout(CleanReviewActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                clp.leftMargin = ThemeHelper.dp(CleanReviewActivity.this, 14);
                clp.rightMargin = ThemeHelper.dp(CleanReviewActivity.this, 12);

                TextView tvName = new TextView(CleanReviewActivity.this);
                tvName.setTextColor(getColor(R.color.text_primary));
                tvName.setTextSize(15f);
                tvName.setMaxLines(1);
                tvName.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(tvName);

                TextView tvSub = new TextView(CleanReviewActivity.this);
                tvSub.setTextColor(getColor(R.color.text_secondary));
                tvSub.setTextSize(12.5f);
                tvSub.setMaxLines(1);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                slp.topMargin = ThemeHelper.dp(CleanReviewActivity.this, 3);
                col.addView(tvSub, slp);

                row.addView(col, clp);

                KoshCheckCircle chk = new KoshCheckCircle(CleanReviewActivity.this);
                row.addView(chk, new LinearLayout.LayoutParams(
                        ThemeHelper.dp(CleanReviewActivity.this, 22), ThemeHelper.dp(CleanReviewActivity.this, 22)));

                h = new AppHolder();
                h.ivApp = ivApp;
                h.tvName = tvName;
                h.tvSub = tvSub;
                h.chk = chk;
                final AppHolder holderRef = h;
                row.setOnClickListener(v -> {
                    if (holderRef.boundPkg != null) toggleAppSelection(holderRef.boundPkg);
                });
                row.setTag(h);
                convertView = row;
            } else {
                h = (AppHolder) convertView.getTag();
            }

            final CleanEngine.UnusedAppEntry app = unusedApps.get(position);
            h.boundPkg = app.packageName;
            h.tvName.setText(app.appName);
            String usedStr = FormatUtils.formatRelativeOrShortDate(app.lastUsedMs);
            h.tvSub.setText(usedStr.isEmpty()
                    ? FormatUtils.formatSize(app.sizeBytes)
                    : FormatUtils.formatSize(app.sizeBytes) + ", " + usedStr);
            h.chk.setChecked(selectedPackages.contains(app.packageName));

            h.ivApp.setTag(app.packageName);
            Drawable cached = appIconCache.get(app.packageName);
            if (cached != null) {
                h.ivApp.clearColorFilter();
                h.ivApp.setImageDrawable(cached);
            } else {
                h.ivApp.setImageResource(R.drawable.ic_fl_apps);
                h.ivApp.setColorFilter(AccentPalette.getAccentColor(CleanReviewActivity.this));
                final String pkg = app.packageName;
                final ImageView targetIv = h.ivApp;
                io.execute(() -> {
                    Drawable loaded = null;
                    try {
                        loaded = getPackageManager().getApplicationIcon(pkg);
                    } catch (Throwable ignored) {}
                    if (loaded != null) {
                        appIconCache.put(pkg, loaded);
                        final Drawable finalIcon = loaded;
                        main.post(() -> {
                            if (!isFinishing() && !isDestroyed() && pkg.equals(targetIv.getTag())) {
                                targetIv.clearColorFilter();
                                targetIv.setImageDrawable(finalIcon);
                            }
                        });
                    }
                });
            }

            return convertView;
        }
    }

    private static final class AppHolder {
        ImageView ivApp;
        TextView tvName, tvSub;
        KoshCheckCircle chk;
        String boundPkg;
    }

    @Override
    protected void onDestroy() {
        CleanEngine.removeListener(stage2WaitListener);
        super.onDestroy();
        io.shutdownNow();
    }

    private final class GridRow3ColAdapter extends BaseAdapter {
        @Override public int getCount() { return (items.size() + 2) / 3; }
        @Override public Object getItem(int position) { return position; }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int rowPos, View convertView, ViewGroup parent) {
            LinearLayout row;
            int gap = ThemeHelper.dp(CleanReviewActivity.this, 6f);
            if (convertView instanceof LinearLayout && "grid3row".equals(convertView.getTag())) {
                row = (LinearLayout) convertView;
            } else {
                row = new LinearLayout(CleanReviewActivity.this);
                row.setTag("grid3row");
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(0, 0, 0, gap);
                row.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                for (int c = 0; c < 3; c++) {
                    FrameLayout cellHost = new FrameLayout(CleanReviewActivity.this);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (c > 0) lp.setMarginStart(gap);
                    row.addView(cellHost, lp);
                }
            }
            for (int c = 0; c < 3; c++) {
                FrameLayout cellHost = (FrameLayout) row.getChildAt(c);
                int idx = rowPos * 3 + c;
                if (idx < items.size()) {
                    cellHost.setVisibility(View.VISIBLE);
                    View existing = cellHost.getChildCount() > 0 ? cellHost.getChildAt(0) : null;
                    View bound = gridAdapter.getView(idx, existing, cellHost);
                    if (bound.getParent() != cellHost) {
                        cellHost.removeAllViews();
                        cellHost.addView(bound, new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    }
                } else {
                    cellHost.setVisibility(View.INVISIBLE);
                }
            }
            return row;
        }
    }
}
