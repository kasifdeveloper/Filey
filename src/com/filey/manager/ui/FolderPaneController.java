package com.filey.manager.ui;


import com.filey.manager.util.FileyThemeEngine;
import android.text.InputType;
import com.filey.manager.ui.view.KoshDialog;
import com.filey.manager.ui.view.KoshProgressSheet;
import com.filey.manager.ui.view.KoshUndoBar;
import com.filey.manager.ui.view.M3SkeletonPulseView;
import android.app.Activity;
import android.content.Intent;
import android.view.LayoutInflater;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.engine.ThumbnailLoader;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.data.FavoritesStore;
import com.filey.manager.data.FileIndexDb;
import com.filey.manager.data.TrashStore;
import com.filey.manager.data.VaultStore;
import com.filey.manager.engine.FileClipboard;
import com.filey.manager.engine.CleanEngine;
import com.filey.manager.engine.FileOps;
import com.filey.manager.engine.FolderSizeCache;
import com.filey.manager.engine.FolderWatcher;
import com.filey.manager.engine.StorageEngine;
import com.filey.manager.model.FileItem;
import com.filey.manager.service.FileTaskService;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FileRouter;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;


/**
 * In-Window Single-Activity Folder & Category Browser Controller (Google Files Architecture).
 * Mounts inside MainActivity's Window so opening/returning from Images, Videos, Audio,
 * Documents, Downloads, Starred, and Internal Storage never destroys Home's GPU Surface (<16ms return).
 */
public final class FolderPaneController implements FileTaskService.TaskListener {
    private final Activity activity;
    private final Runnable onExitToParent;
    private Runnable onDataMutated;
    private final View rootView;
    private boolean active = false;
    private boolean destroyed = false;


    private static final String TAB_ALL = "All";

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final FolderWatcher folderWatcher = new FolderWatcher();
    private final AtomicInteger loadSeq = new AtomicInteger(0);
    private final Map<String, int[]> scrollMemory = new HashMap<>();
    private Set<String> cachedFavPaths = Collections.emptySet();

    private View toolbarNormal, toolbarSearch, toolbarSelection, bottomSelectionBar, bottomPasteBar, progressBanner;
    private EditText etFolderSearch;
    private View btnFolderSearch, btnFolderSearchClear;
    private boolean folderSearchOpen = false;
    private String folderSearchQuery = "";
    private List<FileItem> allUnfilteredItems = new ArrayList<>();
    private View dividerFolderTabs;
    private TextView tvProgressLabel;
    private ProgressBar pbFolderTask;
    private TextView tvTitle, tvSelCount, tvEmpty, btnPasteConfirm;
    private ImageView btnNewFolder, btnViewToggle, btnSelAll;
    private LinearLayout breadcrumbContainer, folderTabsContainer, listScrollHeader;
    private HorizontalScrollView hsvBreadcrumbs, hsvFolderTabs;
    private ListView lvFiles;
    private M3SkeletonPulseView skeletonView;
    private CategoryFastScroller fastScroller;
    private GridView gvFiles;
    private FileListAdapter adapter;

    private String currentPath;
    private String rootPath;
    private String category;
    private boolean favoritesMode;
    private boolean isPartialCategoryLoad;
    private String baseTitle;
    private boolean gridMode = false;
    private int sortMode = StorageEngine.SORT_NAME_ASC;
    private List<FileItem> allCategoryItems = new ArrayList<>();
    private List<FileItem> currentItems = new ArrayList<>();
    private final List<String> folderTabs = new ArrayList<>();
    private String selectedFolderTab = TAB_ALL;
    private int lastAppliedAccent = 0;


    public FolderPaneController(Activity activity, ViewGroup parent, Runnable onExitToParent) {
        this.activity = activity;
        this.onExitToParent = onExitToParent;

        this.rootView = LayoutInflater.from(activity).inflate(R.layout.activity_folder, parent, false);
        AccentPalette.applyToTree(this.rootView);
        this.rootView.setFitsSystemWindows(false);
        this.rootView.setClickable(true);

        toolbarNormal = rootView.findViewById(R.id.toolbar_normal);
        toolbarSearch = rootView.findViewById(R.id.toolbar_search);
        btnFolderSearch = rootView.findViewById(R.id.btn_folder_search);
        etFolderSearch = rootView.findViewById(R.id.et_folder_search);
        btnFolderSearchClear = rootView.findViewById(R.id.btn_folder_search_clear);
        toolbarSelection = rootView.findViewById(R.id.toolbar_selection);
        bottomSelectionBar = rootView.findViewById(R.id.bottom_selection_bar);
        bottomPasteBar = rootView.findViewById(R.id.bottom_paste_bar);
        progressBanner = rootView.findViewById(R.id.folder_progress_banner);
        tvProgressLabel = rootView.findViewById(R.id.tv_folder_progress_label);
        pbFolderTask = rootView.findViewById(R.id.pb_folder_task);
        rootView.findViewById(R.id.btn_folder_progress_cancel).setOnClickListener(v -> FileTaskService.cancelCurrent(activity));

        tvTitle = rootView.findViewById(R.id.tv_folder_title);
        tvSelCount = rootView.findViewById(R.id.tv_sel_count);
        tvEmpty = rootView.findViewById(R.id.tv_empty);
        btnPasteConfirm = rootView.findViewById(R.id.btn_paste_confirm);
        btnNewFolder = rootView.findViewById(R.id.btn_new_folder);
        if (btnNewFolder != null) {
            btnNewFolder.setBackground(FileyThemeEngine.rounded(activity, AccentPalette.getAccentColor(activity), 22f));
            btnNewFolder.setColorFilter(AccentPalette.getOnAccentColor(activity));
        }
        btnViewToggle = rootView.findViewById(R.id.btn_view_toggle);
        btnSelAll = rootView.findViewById(R.id.btn_sel_all);
        breadcrumbContainer = rootView.findViewById(R.id.breadcrumb_container);
        hsvBreadcrumbs = rootView.findViewById(R.id.hsv_breadcrumbs);
        hsvFolderTabs = rootView.findViewById(R.id.hsv_folder_tabs);
        folderTabsContainer = rootView.findViewById(R.id.folder_tabs_container);
        dividerFolderTabs = rootView.findViewById(R.id.divider_folder_tabs);
        lvFiles = rootView.findViewById(R.id.lv_files);
        fastScroller = rootView.findViewById(R.id.fast_scroller);
        gvFiles = rootView.findViewById(R.id.gv_files);

        adapter = new FileListAdapter(activity);
        listScrollHeader = new LinearLayout(activity);
        listScrollHeader.setOrientation(LinearLayout.VERTICAL);
        listScrollHeader.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                android.widget.AbsListView.LayoutParams.MATCH_PARENT,
                android.widget.AbsListView.LayoutParams.WRAP_CONTENT));
        lvFiles.addHeaderView(listScrollHeader, null, false);
        lvFiles.setAdapter(adapter);
        if (fastScroller != null) {
            fastScroller.setMinItemsToShow(5);
            fastScroller.setVisibility(View.GONE);
        }
        gvFiles.setAdapter(adapter);
        gvFiles.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            private int lastFirst = -1;
            @Override
            public void onScrollStateChanged(android.widget.AbsListView view, int scrollState) {
                ThumbnailLoader.setScrollState(scrollState);
                if (scrollState == SCROLL_STATE_IDLE && adapter != null) {
                    adapter.prefetchAhead(view.getFirstVisiblePosition(), view.getChildCount(), true);
                }
            }
            @Override
            public void onScroll(android.widget.AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                if (firstVisibleItem != lastFirst) {
                    boolean down = firstVisibleItem >= lastFirst;
                    lastFirst = firstVisibleItem;
                    if (adapter != null) adapter.prefetchAhead(firstVisibleItem, visibleItemCount, down);
                }
            }
        });

        setupActions();
    }

    public View getView() {
        return rootView;
    }

    public void setOnDataMutated(Runnable r) {
        this.onDataMutated = r;
    }

    private void notifyMutated() {
        if (onDataMutated != null) onDataMutated.run();
    }

    public void openCategory(String cat, String title) {
        resetState(cat, false, null, title);
    }

    public void openFavorites(String title) {
        resetState(null, true, null, title);
    }

    public void openFolder(String path, String title) {
        resetState(null, false, path, title);
    }

    private void resetState(String cat, boolean favMode, String path, String title) {
        active = true;
        loadSeq.incrementAndGet();
        FileTaskService.addListener(this);

        String nextTitle = title != null ? title : activity.getString(R.string.app_name);
        boolean titleChanged = !nextTitle.equals(baseTitle);
        boolean catChanged = (cat == null ? category != null : !cat.equals(category));

        category = cat;
        favoritesMode = favMode;
        currentPath = path;
        baseTitle = nextTitle;
        rootPath = currentPath != null ? currentPath : Environment.getExternalStorageDirectory().getAbsolutePath();

        if (category != null) {
            sortMode = StorageEngine.SORT_DATE_DESC;
            gridMode = StorageEngine.CAT_IMAGES.equals(category)
                    || StorageEngine.CAT_VIDEOS.equals(category);
            adapter.setCategoryMode(true);
            adapter.setGroupByDay(true);
            adapter.setGridMode(gridMode);
        } else {
            sortMode = StorageEngine.SORT_NAME_ASC;
            gridMode = false;
            adapter.setCategoryMode(false);
            adapter.setGroupByDay(false);
            adapter.setGridMode(false);
        }

        // Immediately clear previous section's gallery/hero state when switching sections or titles
        // (e.g. Recent media -> Images) so stale frames or titles never leak or fluctuate.
        if (catChanged || titleChanged || cat == null || StorageEngine.getCachedCategory(cat, sortMode) == null) {
            CategoryHeroBuilder.resetGalleryHostState(rootView);
        }
        if (cat == null || StorageEngine.getCachedCategory(cat, sortMode) == null) {
            CategoryHeroBuilder.bind(activity, rootView, null, null, null);
        }
        folderTabs.clear();
        if (folderTabsContainer != null) folderTabsContainer.removeAllViews();
        selectedFolderTab = "All";
        allCategoryItems.clear();
        currentItems.clear();
        adapter.clearSelection();
        adapter.setItems(new ArrayList<>());
        if (hsvFolderTabs != null) hsvFolderTabs.setVisibility(View.GONE);
        if (dividerFolderTabs != null) dividerFolderTabs.setVisibility(View.GONE);
        if (tvEmpty != null) tvEmpty.setVisibility(View.GONE);

        tvTitle.setText(baseTitle);
        prefillCategorySubtitle(cat, favMode);
        updateEditorialHeaderMeta(baseTitle);

        // Sync selection toolbars without flashing empty/hardcoded chips (loadItems commits real chips + items atomically)
        updateSelectionUi(false);
        applyFlagshipAccent();
        applyViewMode();
        updatePasteBar();
        attachLiveWatcher();
        loadItems();
    }

    private void prefillCategorySubtitle(String cat, boolean favMode) {
        TextView tvSub = rootView != null ? rootView.findViewById(R.id.tv_folder_subtitle) : null;
        if (tvSub == null) return;
        if (favMode) {
            tvSub.setText("");
            tvSub.setVisibility(View.GONE);
            return;
        }
        if (cat != null) {
            com.filey.manager.model.CategoryStats s = StorageEngine.getCachedCategoryStats();
            long bytes = -1L;
            if (StorageEngine.CAT_RECENT.equals(cat)) {
                List<FileItem> rec = StorageEngine.getCachedCategory(StorageEngine.CAT_RECENT, sortMode);
                if (rec != null && !rec.isEmpty()) {
                    long total = 0L;
                    for (FileItem fi : rec) {
                        if (fi != null && fi.size > 0L) total += fi.size;
                    }
                    bytes = total;
                }
            } else if (s != null) {
                if (StorageEngine.CAT_DOWNLOADS.equals(cat)) bytes = s.downloadsBytes;
                else if (StorageEngine.CAT_IMAGES.equals(cat)) bytes = s.imagesBytes;
                else if (StorageEngine.CAT_VIDEOS.equals(cat)) bytes = s.videosBytes;
                else if (StorageEngine.CAT_AUDIO.equals(cat)) bytes = s.audioBytes;
                else if (StorageEngine.CAT_DOCUMENTS.equals(cat)) bytes = s.documentsBytes;
                else if ("apks".equals(cat)) bytes = s.appsBytes;
            }
            if (bytes > 0L) {
                tvSub.setText(FormatUtils.formatSize(bytes));
                tvSub.setVisibility(View.VISIBLE);
            } else {
                tvSub.setText("");
                tvSub.setVisibility(View.GONE);
            }
        } else {
            tvSub.setText("");
            tvSub.setVisibility(View.GONE);
        }
    }

    public void onHide() {
        active = false;
        loadSeq.incrementAndGet();
        folderWatcher.stop();
        FileTaskService.removeListener(this);
        if (rootView != null) {
            rootView.animate().cancel();
            rootView.setTranslationX(0f);
            rootView.setAlpha(1f);
            View svGal = rootView.findViewById(R.id.sv_media_gallery);
            if (svGal != null) svGal.setVisibility(View.GONE);
            View hero = rootView.findViewById(R.id.category_hero_container);
            if (hero != null) hero.setVisibility(View.GONE);
            if (hsvFolderTabs != null) hsvFolderTabs.setVisibility(View.GONE);
            if (dividerFolderTabs != null) dividerFolderTabs.setVisibility(View.GONE);
            if (fastScroller != null) fastScroller.setVisibility(View.GONE);
        }
        adapter.setItems(new ArrayList<>());
        if (adapter.isSelectionMode()) {
            adapter.clearSelection();
            updateSelectionUi(false);
        }
    }

    public void onHostResume() {
        if (!active || destroyed) return;
        int curAccent = AccentPalette.getAccentColor(activity);
        if (curAccent != lastAppliedAccent) {
            applyFlagshipAccent();
        }
        updatePasteBar();
        if (adapter != null) {
            adapter.flushDeferredMeta();
        }
        attachLiveWatcher();
    }

    public void refreshActiveList() {
        if (active && !destroyed) {
            loadItems();
        }
    }

    public void syncAudioMiniPlayerState(boolean miniVisible) {
        if (!active || destroyed) return;
        View svGal = rootView != null ? rootView.findViewById(R.id.sv_media_gallery) : null;
        if (svGal != null && svGal.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) svGal.getLayoutParams();
            int targetBottom = miniVisible ? ThemeHelper.dp(activity, 108f) : 0;
            if (mlp.bottomMargin != targetBottom) {
                mlp.bottomMargin = targetBottom;
                svGal.setLayoutParams(mlp);
            }
        }
        if (StorageEngine.CAT_AUDIO.equals(category)) {
            applyCurrentSearchAndTabFilter(false);
        }
    }

    public void onHostPause() {
        folderWatcher.stop();
    }

    public void destroy() {
        destroyed = true;
        active = false;
        folderWatcher.stop();
        FileTaskService.removeListener(this);
        io.shutdownNow();
    }

    public boolean handleBack() {
        if (folderSearchOpen) {
            closeFolderSearch(true);
            return true;
        }
        if (adapter.isSelectionMode()) {
            adapter.clearSelection();
            updateSelectionUi();
            return true;
        }
        if (isWritableDirectory() && !currentPath.equals(rootPath)) {
            File parent = new File(currentPath).getParentFile();
            if (parent != null) {
                String parentPath = parent.getAbsolutePath();
                String parentTitle = parentPath.equals(rootPath) ? baseTitle : parent.getName();
                navigateToFolder(parentPath, parentTitle, -1);
                return true;
            }
        }
        if (onExitToParent != null) {
            onExitToParent.run();
            return true;
        }
        return false;
    }

    private void applyFlagshipAccent() {
        int accent = AccentPalette.getAccentColor(activity);
        lastAppliedAccent = accent;
        if (btnPasteConfirm != null && btnPasteConfirm.getBackground() != null) {
            btnPasteConfirm.getBackground().mutate().setTint(accent);
            btnPasteConfirm.setTextColor(AccentPalette.getOnAccentColor(activity));
        }
        if (btnSelAll != null) {
            btnSelAll.setColorFilter(accent);
        }
        if ((category != null || favoritesMode) && folderTabs.size() > 1) {
            renderFolderTabs();
        }
        if (fastScroller != null) {
            fastScroller.refreshThemeColors();
        }
    }





    @Override
    public void onTaskProgress(String label, int percent) {
        progressBanner.setVisibility(View.VISIBLE);
        tvProgressLabel.setText(label);
        pbFolderTask.setProgress(percent);
    }

    @Override
    public void onTaskFinished(boolean success, String message) {
        progressBanner.setVisibility(View.GONE);
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
        if (success) notifyMutated();
        loadItems();
    }





    private void attachLiveWatcher() {
        if (isWritableDirectory()) {
            folderWatcher.watch(currentPath, dirPath -> {
                if ((destroyed || activity.isFinishing()) || (destroyed || activity.isDestroyed())) return;
                FolderSizeCache.invalidatePath(dirPath);
                FileIndexDb.get(activity).syncAsync();
                if (!adapter.isSelectionMode()) {
                    loadItems();
                }
            });
        } else {
            folderWatcher.stop();
        }
    }

    private void setupActions() {
        View btnBack = rootView.findViewById(R.id.btn_back);
        View btnSort = rootView.findViewById(R.id.btn_sort);
        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnSort);
        ThemeHelper.applyPressScale(btnNewFolder);
        ThemeHelper.applyPressScale(btnViewToggle);

        btnBack.setOnClickListener(v -> handleBack());
        btnSort.setOnClickListener(v -> showSortDialog());
        if (btnFolderSearch != null) {
            ThemeHelper.applyPressScale(btnFolderSearch);
            btnFolderSearch.setOnClickListener(v -> openFolderSearch());
        }
        View btnSearchBack = rootView.findViewById(R.id.btn_folder_search_back);
        if (btnSearchBack != null) {
            ThemeHelper.applyPressScale(btnSearchBack);
            btnSearchBack.setOnClickListener(v -> closeFolderSearch(true));
        }
        if (btnFolderSearchClear != null) {
            ThemeHelper.applyPressScale(btnFolderSearchClear);
            btnFolderSearchClear.setOnClickListener(v -> {
                if (etFolderSearch != null) etFolderSearch.setText("");
            });
        }
        if (etFolderSearch != null) {
            etFolderSearch.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence cs, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence cs, int a, int b, int c) {}
                @Override public void afterTextChanged(Editable e) {
                    folderSearchQuery = e != null ? e.toString().trim() : "";
                    if (btnFolderSearchClear != null) {
                        btnFolderSearchClear.setVisibility(folderSearchQuery.isEmpty() ? View.GONE : View.VISIBLE);
                    }
                    applyCurrentSearchAndTabFilter(true);
                }
            });
        }
        btnNewFolder.setOnClickListener(v -> showNewFolderDialog());
        btnViewToggle.setOnClickListener(v -> toggleGridMode());

        View btnSelClose = rootView.findViewById(R.id.btn_sel_close);
        ThemeHelper.applyPressScale(btnSelClose);
        ThemeHelper.applyPressScale(btnSelAll);
        btnSelClose.setOnClickListener(v -> {
            adapter.clearSelection();
            updateSelectionUi();
        });
        btnSelAll.setOnClickListener(v -> {
            adapter.selectAll();
            updateSelectionUi();
        });

        int[] selIds = {
                R.id.btn_act_share, R.id.btn_act_copy, R.id.btn_act_move,
                R.id.btn_act_rename, R.id.btn_act_zip, R.id.btn_act_fav, R.id.btn_act_delete
        };
        for (int id : selIds) {
            ThemeHelper.applyPressScale(rootView.findViewById(id));
        }

        rootView.findViewById(R.id.btn_act_share).setOnClickListener(v -> {
            FileOps.shareFiles(activity, adapter.getSelectedPaths());
            adapter.clearSelection();
            updateSelectionUi();
        });
        rootView.findViewById(R.id.btn_act_copy).setOnClickListener(v -> startClipboardOp(FileClipboard.MODE_COPY));
        rootView.findViewById(R.id.btn_act_move).setOnClickListener(v -> startClipboardOp(FileClipboard.MODE_MOVE));
        View btnActRename = rootView.findViewById(R.id.btn_act_rename);
        if (btnActRename != null) {
            btnActRename.setOnClickListener(v -> {
                List<String> sel = adapter.getSelectedPaths();
                if (sel.isEmpty()) return;
                if (sel.size() == 1) {
                    File f = new File(sel.get(0));
                    FileRenameHelper.showRenameDialog(activity, f, (oldF, newF) -> {
                        adapter.clearSelection();
                        updateSelectionUi();
                        notifyMutated();
                        applyRenameOptimistically(oldF.getAbsolutePath(), newF);
                    });
                } else {
                    FileRenameHelper.showBatchRenameDialog(activity, sel, renamedMap -> {
                        adapter.clearSelection();
                        updateSelectionUi();
                        if (!renamedMap.isEmpty()) {
                            notifyMutated();
                            applyBatchRenameOptimistically(renamedMap);
                        }
                    });
                }
            });
        }
        rootView.findViewById(R.id.btn_act_zip).setOnClickListener(v -> showCompressDialog(adapter.getSelectedPaths()));
        rootView.findViewById(R.id.btn_act_fav).setOnClickListener(v -> {
            List<String> paths = adapter.getSelectedPaths();
            io.execute(() -> {
                FavoritesStore.get(activity).addAll(paths);
                main.post(() -> {
                    Toast.makeText(activity, "Added to Favorites", Toast.LENGTH_SHORT).show();
                    adapter.clearSelection();
                    updateSelectionUi();
                    loadItems();
                });
            });
        });
        View btnActVault = rootView.findViewById(R.id.btn_act_vault);
        if (btnActVault != null) {
            btnActVault.setOnClickListener(v -> lockSelectedToVault(adapter.getSelectedPaths()));
        }
        rootView.findViewById(R.id.btn_act_delete).setOnClickListener(v -> confirmDelete(adapter.getSelectedPaths()));
        if (btnSelAll != null) {
            btnSelAll.setColorFilter(AccentPalette.getAccentColor(activity));
            ThemeHelper.applyPressScale(btnSelAll);
        }
        View btnActMore = rootView.findViewById(R.id.btn_act_more);
        if (btnActMore != null) {
            ThemeHelper.applyPressScale(btnActMore);
            btnActMore.setOnClickListener(v -> {
                int cnt = adapter.getSelectedCount();
                int accentCol = AccentPalette.getAccentColor(activity);
                int neutralCol = activity.getColor(R.color.text_primary);
                java.util.List<FileActionMenuHelper.SheetAction> actions = new java.util.ArrayList<>();
                if (cnt == 1) {
                    actions.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_fl_edit, "Rename", accentCol, false, () -> {
                        View r = rootView.findViewById(R.id.btn_act_rename);
                        if (r != null) r.performClick();
                    }));
                }
                actions.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_fl_zip, "Compress", neutralCol, false, () -> {
                    View z = rootView.findViewById(R.id.btn_act_zip);
                    if (z != null) z.performClick();
                }));
                actions.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_fl_star, "Starred", ThemeHelper.isNightActive(activity) ? 0xFFFFD08A : 0xFF8B6A2E, false, () -> {
                    View f = rootView.findViewById(R.id.btn_act_fav);
                    if (f != null) f.performClick();
                }));
                actions.add(new FileActionMenuHelper.SheetAction(R.drawable.ic_fl_lock, "Safe folder", accentCol, false, () -> {
                    View vt = rootView.findViewById(R.id.btn_act_vault);
                    if (vt != null) vt.performClick();
                }));
                FileActionMenuHelper.showCustomTwoColumnMenu(
                        activity, null, R.drawable.ic_fl_more, accentCol,
                        cnt + (cnt == 1 ? " item selected" : " items selected"),
                        "More actions", actions, null);
            });
        }

        View btnPasteCancel = rootView.findViewById(R.id.btn_paste_cancel);
        ThemeHelper.applyPressScale(btnPasteCancel);
        ThemeHelper.applyPressScale(btnPasteConfirm);
        btnPasteCancel.setOnClickListener(v -> {
            FileClipboard.clear();
            updatePasteBar();
        });
        btnPasteConfirm.setOnClickListener(v -> executePaste());

        AdapterView.OnItemClickListener clickListener = (parent, view, pos, id) -> {
            Object raw = parent.getItemAtPosition(pos);
            FileItem item = (raw instanceof FileItem) ? (FileItem) raw : null;
            if (item == null) return;
            handleItemClick(item);
        };

        AdapterView.OnItemLongClickListener longClickListener = (parent, view, pos, id) -> {
            Object raw = parent.getItemAtPosition(pos);
            FileItem item = (raw instanceof FileItem) ? (FileItem) raw : null;
            if (item == null) return true;
            handleItemLongClick(item);
            return true;
        };

        lvFiles.setOnItemClickListener(clickListener);
        lvFiles.setOnItemLongClickListener(longClickListener);
        gvFiles.setOnItemClickListener(clickListener);
        gvFiles.setOnItemLongClickListener(longClickListener);

        adapter.setOnMoreClickListener(this::showItemMenu);
        adapter.setOnTileInteractionListener(new FileListAdapter.OnTileInteractionListener() {
            @Override
            public void onTileClick(FileItem item) {
                handleItemClick(item);
            }

            @Override
            public void onTileLongClick(FileItem item) {
                handleItemLongClick(item);
            }

            @Override
            public void onSelectionChanged() {
                updateSelectionUi();
            }
        });
    }

    private void handleItemClick(FileItem item) {
        if (item == null) return;
        if (adapter.isSelectionMode()) {
            adapter.toggleSelection(item.path);
            updateSelectionUi();
        } else if (item.isDirectory) {
            saveCurrentScrollPosition();
            category = null;
            favoritesMode = false;
            adapter.setCategoryMode(false);
            adapter.setGroupByDay(sortMode == StorageEngine.SORT_DATE_DESC);
            hideFolderTabs();
            applyViewMode();
            navigateToFolder(item.path, item.name, +1);
        } else {
            openFileExternal(item);
        }
    }

    private void handleItemLongClick(FileItem item) {
        if (item == null) return;
        adapter.toggleSelection(item.path);
        updateSelectionUi();
    }

    private boolean isWritableDirectory() {
        return !favoritesMode && category == null && currentPath != null;
    }

    private boolean isDateGroupedGrid() {
        return gridMode && (category != null || sortMode == StorageEngine.SORT_DATE_DESC);
    }

    private void toggleGridMode() {
        gridMode = !gridMode;
        adapter.setGridMode(gridMode);
        applyViewMode();
        if (category != null || favoritesMode) {
            refreshCategoryHero(currentItems);
        }
    }

    private void applyViewMode() {
        boolean searching = folderSearchOpen && !folderSearchQuery.isEmpty();
        boolean expectsCustomGallery = !favoritesMode && !searching && gridMode
                && (StorageEngine.CAT_IMAGES.equals(category) || StorageEngine.CAT_VIDEOS.equals(category));
        boolean useList = !gridMode || isDateGroupedGrid();
        if (expectsCustomGallery) {
            lvFiles.setVisibility(View.GONE);
            gvFiles.setVisibility(View.GONE);
        } else {
            lvFiles.setVisibility(useList ? View.VISIBLE : View.GONE);
            gvFiles.setVisibility(useList ? View.GONE : View.VISIBLE);
        }
        if (fastScroller != null) {
            if (category != null && !favoritesMode) {
                fastScroller.setMinItemsToShow(5);
                fastScroller.setVisibility(View.VISIBLE);
                if (useList) {
                    fastScroller.attach(lvFiles, pos -> adapter.getFastScrollLabelAt(
                            Math.max(0, pos - lvFiles.getHeaderViewsCount()), sortMode));
                } else {
                    fastScroller.attach(gvFiles, pos -> adapter.getFastScrollLabelAt(pos, sortMode));
                }
            } else {
                fastScroller.setVisibility(View.GONE);
            }
        }
        if (hsvBreadcrumbs != null) {
            ViewGroup targetBcParent = useList ? listScrollHeader : (ViewGroup) rootView.findViewById(R.id.folder_pinned_header_slot);
            if (targetBcParent != null && hsvBreadcrumbs.getParent() != targetBcParent) {
                if (hsvBreadcrumbs.getParent() instanceof ViewGroup) {
                    ((ViewGroup) hsvBreadcrumbs.getParent()).removeView(hsvBreadcrumbs);
                }
                targetBcParent.addView(hsvBreadcrumbs, 0);
            }
        }
        if (useList) {
            int padH = ThemeHelper.dp(activity, 8);
            int padTop = ThemeHelper.dp(activity, 10);
            lvFiles.setPadding(padH, padTop, padH, ThemeHelper.dp(activity, 116));
            lvFiles.setDividerHeight(0);
        }
        btnViewToggle.setImageResource(gridMode ? R.drawable.ic_lu_list : R.drawable.ic_lu_layout_grid);
    }

    private void updateSelectionUi() {
        updateSelectionUi(true);
    }

    private void updateSelectionUi(boolean refreshHero) {
        boolean sel = adapter.isSelectionMode();
        boolean enteringOrExiting = (sel && toolbarSelection.getVisibility() != View.VISIBLE)
                || (!sel && toolbarSelection.getVisibility() == View.VISIBLE);
        if (sel) {
            toolbarNormal.setVisibility(View.INVISIBLE);
            if (toolbarSearch != null) toolbarSearch.setVisibility(View.GONE);
            if (toolbarSelection.getVisibility() != View.VISIBLE) {
                MotionSpec.popInSelectionBarFromTop(toolbarSelection);
            }
            if (bottomSelectionBar.getVisibility() != View.VISIBLE) {
                int dockBg = AccentPalette.getHeroContainer(activity);
                if (!Integer.valueOf(dockBg).equals(bottomSelectionBar.getTag())) {
                    android.graphics.drawable.GradientDrawable dockGd = new android.graphics.drawable.GradientDrawable();
                    dockGd.setColor(dockBg);
                    dockGd.setCornerRadius(ThemeHelper.dp(activity, 29f));
                    dockGd.setStroke(ThemeHelper.dp(activity, 1f),
                            ThemeHelper.isNightActive(activity) ? 0x28FFFFFF : 0x22FFFFFF);
                    bottomSelectionBar.setBackground(dockGd);
                    bottomSelectionBar.setTag(dockBg);
                    int[] actIds = {R.id.btn_act_share, R.id.btn_act_copy, R.id.btn_act_move, R.id.btn_act_delete, R.id.btn_act_more};
                    for (int aid : actIds) {
                        View av = bottomSelectionBar.findViewById(aid);
                        if (av != null) ThemeHelper.applyPressScale(av);
                    }
                }
                MotionSpec.popInSelectionBarFromBottom(bottomSelectionBar);
            }
            int cnt = adapter.getSelectedCount();
            long selBytes = adapter.getSelectedTotalBytes();
            MotionSpec.animateCounterText(tvSelCount, cnt + " selected");
            TextView tvSelSz = rootView.findViewById(R.id.tv_sel_size);
            if (tvSelSz != null) {
                tvSelSz.setText(selBytes > 0 ? FormatUtils.formatSize(selBytes) : "");
                tvSelSz.setVisibility(selBytes > 0 ? View.VISIBLE : View.GONE);
            }
            if (btnSelAll != null) btnSelAll.setColorFilter(AccentPalette.getAccentColor(activity));
            if (bottomPasteBar.getVisibility() == View.VISIBLE) {
                MotionSpec.popOutSelectionBarToBottom(bottomPasteBar);
            }
        } else {
            if (toolbarSelection.getVisibility() == View.VISIBLE) {
                MotionSpec.popOutSelectionBarToTop(toolbarSelection);
            }
            toolbarNormal.setVisibility(folderSearchOpen ? View.INVISIBLE : View.VISIBLE);
            if (toolbarSearch != null) toolbarSearch.setVisibility(folderSearchOpen ? View.VISIBLE : View.GONE);
            MotionSpec.popOutSelectionBarToBottom(bottomSelectionBar);
            updatePasteBar();
        }
        if (refreshHero && (category != null || favoritesMode) && !enteringOrExiting) {
            refreshCategoryHero(currentItems);
        } else if (refreshHero && (category != null || favoritesMode) && enteringOrExiting) {
            main.postDelayed(() -> {
                if (!destroyed && !activity.isFinishing() && !activity.isDestroyed()) {
                    refreshCategoryHero(currentItems);
                }
            }, 130L);
        }
    }

    private void updatePasteBar() {
        boolean show = !adapter.isSelectionMode() && isWritableDirectory() && FileClipboard.hasItems();
        if (show) {
            if (bottomPasteBar.getVisibility() != View.VISIBLE) {
                MotionSpec.slideInOpaqueFromBottom(bottomPasteBar, 72f, 210L);
            }
        } else {
            MotionSpec.slideOutOpaqueToBottom(bottomPasteBar, 72f, 160L, null);
        }
        if (show) {
            boolean isMove = FileClipboard.getMode() == FileClipboard.MODE_MOVE;
            btnPasteConfirm.setText(isMove ? R.string.action_move_here : R.string.action_copy_here);
        }
    }

    private void startClipboardOp(int mode) {
        List<String> paths = adapter.getSelectedPaths();
        if (paths.isEmpty()) return;
        FileClipboard.set(paths, mode);
        adapter.clearSelection();
        updateSelectionUi();
        Toast.makeText(activity, mode == FileClipboard.MODE_MOVE
                ? "Navigate to destination and tap Move here"
                : "Navigate to destination and tap Copy here", Toast.LENGTH_SHORT).show();
    }

    private void executePaste() {
        if (!isWritableDirectory() || !FileClipboard.hasItems()) return;
        List<String> src = FileClipboard.getPaths();
        boolean isMove = FileClipboard.getMode() == FileClipboard.MODE_MOVE;
        String dest = currentPath;
        FileClipboard.clear();
        updatePasteBar();

        progressBanner.setVisibility(View.VISIBLE);
        pbFolderTask.setProgress(0);
        tvProgressLabel.setText(isMove ? "Moving..." : "Copying...");
        FileTaskService.startCopyOrMove(activity, src, dest, isMove);
    }

    private void saveCurrentScrollPosition() {
        if (currentPath == null || lvFiles == null) return;
        int pos = lvFiles.getFirstVisiblePosition();
        View first = lvFiles.getChildAt(0);
        int top = (first == null) ? 0 : (first.getTop() - lvFiles.getPaddingTop());
        scrollMemory.put(currentPath, new int[]{pos, top});
    }

    private void restoreScrollPosition(String path, int navDir) {
        if (lvFiles == null) return;
        if (navDir < 0 && path != null && scrollMemory.containsKey(path)) {
            int[] saved = scrollMemory.get(path);
            if (saved != null && saved.length == 2) {
                lvFiles.setSelectionFromTop(saved[0], saved[1]);
                return;
            }
        }
        if (navDir != 0) {
            lvFiles.setSelection(0);
            if (gvFiles != null) gvFiles.setSelection(0);
        }
    }

    private void clearVisibleRowPressState() {
        if (lvFiles != null) {
            for (int i = 0; i < lvFiles.getChildCount(); i++) {
                View c = lvFiles.getChildAt(i);
                if (c != null) {
                    c.setPressed(false);
                    c.jumpDrawablesToCurrentState();
                }
            }
        }
        if (gvFiles != null) {
            for (int i = 0; i < gvFiles.getChildCount(); i++) {
                View c = gvFiles.getChildAt(i);
                if (c != null) {
                    c.setPressed(false);
                    c.jumpDrawablesToCurrentState();
                }
            }
        }
    }

    private void playDirectionalGlide(int navDir) {
        clearVisibleRowPressState();
        if (navDir == 0 || MotionSpec.isReducedMotion(activity)) return;
        View target = (lvFiles != null && lvFiles.getVisibility() == View.VISIBLE) ? lvFiles : gvFiles;
        if (target == null) return;
        float offset = ThemeHelper.dp(activity, 28f) * (navDir > 0 ? 1f : -1f);
        target.animate().cancel();
        target.setAlpha(1f);
        target.setTranslationX(offset);
        target.animate()
                .translationX(0f)
                .setDuration(115L)
                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                .withLayer()
                .setListener(null)
                .start();
    }

    /**
     * Atomic single-frame folder navigation: updates tvTitle, breadcrumbs, list items,
     * and scroll position TOGETHER in one UI frame (0ms on RAM cache hit!).
     */
    private void navigateToFolder(final String targetPath, final String targetTitle, final int navDir) {
        final int seq = loadSeq.incrementAndGet();
        final int sort = sortMode;
        final boolean showHidden = AppPrefs.showHiddenFiles(activity);

        // 0ms RAM Cache Fast Path (instant Back & re-open!)
        List<FileItem> cached = StorageEngine.getCachedDirectory(targetPath, sort, showHidden);
        if (cached != null) {
            commitDirectoryFrame(targetPath, targetTitle, cached, cachedFavPaths, navDir);
            StorageEngine.prewarmSubfoldersAsync(cached, sort, showHidden);
            // Quietly verify mtime on background thread; refresh only if folder changed on disk
            io.execute(() -> {
                if (seq != loadSeq.get()) return;
                Set<String> favPaths = FavoritesStore.get(activity).getAllPaths();
                cachedFavPaths = favPaths;
                if (!StorageEngine.isCachedDirectoryFresh(targetPath, sort, showHidden)) {
                    List<FileItem> fresh = StorageEngine.listDirectory(targetPath, sort, showHidden);
                    main.post(() -> {
                        if (seq != loadSeq.get() || (destroyed || activity.isFinishing()) || (destroyed || activity.isDestroyed())) return;
                        commitDirectoryFrame(targetPath, targetTitle, fresh, favPaths, 0);
                    });
                } else {
                    main.post(() -> {
                        if (seq != loadSeq.get() || (destroyed || activity.isFinishing()) || (destroyed || activity.isDestroyed())) return;
                        adapter.setFavoritePaths(favPaths);
                    });
                }
            });
            return;
        }

        // Cold Path: single-syscall Os.stat + <25ms progressive first-page for heavy folders (>120 items)
        io.execute(() -> {
            if (seq != loadSeq.get()) return;
            final boolean[] emittedFirstPage = {false};
            List<FileItem> list = StorageEngine.listDirectoryProgressive(targetPath, sort, showHidden, partial -> {
                if (seq != loadSeq.get()) return;
                emittedFirstPage[0] = true;
                main.post(() -> {
                    if (seq != loadSeq.get() || destroyed || activity.isFinishing() || activity.isDestroyed()) return;
                    commitDirectoryFrame(targetPath, targetTitle, partial, cachedFavPaths, navDir);
                });
            });
            Set<String> favPaths = FavoritesStore.get(activity).getAllPaths();
            cachedFavPaths = favPaths;
            main.post(() -> {
                if (seq != loadSeq.get() || destroyed || activity.isFinishing() || activity.isDestroyed()) return;
                if (emittedFirstPage[0]) {
                    // Seamless full-list merge preserving current scroll offset (zero re-transition flicker)
                    int savedPos = lvFiles != null ? lvFiles.getFirstVisiblePosition() : 0;
                    View topChild = (lvFiles != null && lvFiles.getChildCount() > 0) ? lvFiles.getChildAt(0) : null;
                    int savedTop = topChild != null ? (topChild.getTop() - lvFiles.getPaddingTop()) : 0;
                    adapter.setFavoritePaths(favPaths);
                    allUnfilteredItems = list;
                    if (folderSearchOpen && !folderSearchQuery.isEmpty()) {
                        applyCurrentSearchAndTabFilter(false);
                    } else {
                        currentItems = list;
                        setSkeletonVisible(false);
                        adapter.setItems(list);
                        tvEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
                    }
                    if (lvFiles != null && (savedPos > 0 || savedTop != 0)) {
                        lvFiles.setSelectionFromTop(savedPos, savedTop);
                    }
                } else {
                    commitDirectoryFrame(targetPath, targetTitle, list, favPaths, navDir);
                }
                StorageEngine.prewarmSubfoldersAsync(list, sort, showHidden);
            });
        });
    }

    private void commitDirectoryFrame(String targetPath, String targetTitle, List<FileItem> list,
                                      Set<String> favPaths, int navDir) {
        ViewGroup listHost = (lvFiles != null && lvFiles.getParent() instanceof ViewGroup)
                ? (ViewGroup) lvFiles.getParent() : null;
        if (navDir != 0) adapter.setDeferAsyncMeta(true);
        clearVisibleRowPressState();
        MotionSpec.playOpaqueDrillTransition(listHost, navDir, () -> {
            currentPath = targetPath;
            if (targetTitle != null) tvTitle.setText(targetTitle);
        updateEditorialHeaderMeta(targetTitle);
            btnNewFolder.setVisibility(isWritableDirectory() ? View.VISIBLE : View.GONE);
            updateBreadcrumbs();
            updatePasteBar();
            hideFolderTabs();
            CategoryHeroBuilder.bind(activity, rootView, null, null, null);
            adapter.setFavoritePaths(favPaths);
            allUnfilteredItems = list;
            if (folderSearchOpen && !folderSearchQuery.isEmpty()) {
                applyCurrentSearchAndTabFilter(false);
            } else {
                currentItems = list;
                setSkeletonVisible(false);
                        adapter.setItems(list);
                tvEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
            }
            restoreScrollPosition(targetPath, navDir);
        });
        attachLiveWatcher();
    }

    private void setSkeletonVisible(boolean show) {
        if (lvFiles == null || !(lvFiles.getParent() instanceof ViewGroup)) return;
        ViewGroup host = (ViewGroup) lvFiles.getParent();
        if (show) {
            if (skeletonView == null) {
                skeletonView = new M3SkeletonPulseView(activity);
                skeletonView.setVisibility(View.GONE);
                host.addView(skeletonView, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            if (skeletonView.getVisibility() != View.VISIBLE) {
                MotionSpec.fadeIn(skeletonView, MotionSpec.DUR_M3_EFFECTS_FAST);
            }
        } else if (skeletonView != null && skeletonView.getVisibility() == View.VISIBLE) {
            MotionSpec.fadeOutGone(skeletonView, MotionSpec.DUR_M3_EFFECTS_FAST);
        }
    }

    private void loadItems() {
        if (!favoritesMode && category == null && currentPath != null) {
            StorageEngine.invalidateDirectoryCache(currentPath);
            String title = currentPath.equals(rootPath) ? baseTitle : new File(currentPath).getName();
            navigateToFolder(currentPath, title, 0);
            return;
        }
        final int seq = loadSeq.incrementAndGet();
        btnNewFolder.setVisibility(View.GONE);
        updateBreadcrumbs();
        updatePasteBar();
        attachLiveWatcher();

        final boolean favMode = favoritesMode;
        final String cat = category;
        final int sort = sortMode;

        // 0ms Instant Fast Path for Starred (eliminates async flash/jerk when opening from Dashboard)
        if (favMode) {
            Set<String> favPathsNow = FavoritesStore.get(activity).getAllPaths();
            cachedFavPaths = favPathsNow;
            List<FileItem> favList = FavoritesStore.get(activity).loadFavoriteItems();
            StorageEngine.sortItems(favList, sort);
            isPartialCategoryLoad = false;
            adapter.setFavoritePaths(favPathsNow);
            allCategoryItems = favList;
            rebuildFolderTabs(favList);
            applyFolderTabFilter(false);
            return;
        }

        // 0ms RAM Cache Fast Path for Categories (Images/Videos/Audio/Docs/Downloads)
        if (!favMode && cat != null) {
            List<FileItem> cached = StorageEngine.getCachedCategory(cat, sort);
            if (cached != null) {
                isPartialCategoryLoad = false;
                adapter.setFavoritePaths(cachedFavPaths);
                allCategoryItems = cached;
                rebuildFolderTabs(cached);
                applyFolderTabFilter(false);
                io.execute(() -> {
                    if (seq != loadSeq.get()) return;
                    Set<String> favPaths = FavoritesStore.get(activity).getAllPaths();
                    cachedFavPaths = favPaths;
                    if (!StorageEngine.isCategoryCacheFresh(activity, cat, sort)) {
                        List<FileItem> fresh = StorageEngine.listCategory(activity, cat, sort);
                        main.post(() -> {
                            if (seq != loadSeq.get() || destroyed || activity.isFinishing() || activity.isDestroyed()) return;
                            adapter.setFavoritePaths(favPaths);
                            allCategoryItems = fresh;
                            rebuildFolderTabs(fresh);
                            applyFolderTabFilter(false);
                        });
                    } else {
                        main.post(() -> {
                            if (seq != loadSeq.get() || destroyed || activity.isFinishing() || activity.isDestroyed()) return;
                            adapter.setFavoritePaths(favPaths);
                        });
                    }
                });
                return;
            }
        }

        if (!favMode && cat != null) {
            List<String> savedTabs = AppPrefs.getCachedCategoryTabs(activity, cat);
            if (savedTabs.size() > 1) {
                folderTabs.clear();
                folderTabs.addAll(savedTabs);
                if (!folderTabs.contains(selectedFolderTab)) selectedFolderTab = TAB_ALL;
                hsvFolderTabs.setVisibility(View.VISIBLE);
                dividerFolderTabs.setVisibility(View.VISIBLE);
                renderFolderTabs();
            }
        }

        if (tvEmpty != null) tvEmpty.setVisibility(View.GONE);
        if (adapter.getCount() == 0) setSkeletonVisible(true);
        io.execute(() -> {
            if (seq != loadSeq.get()) return;
            Set<String> favPaths = FavoritesStore.get(activity).getAllPaths();
            cachedFavPaths = favPaths;
            List<FileItem> list;
            if (favMode) {
                list = FavoritesStore.get(activity).loadFavoriteItems();
                StorageEngine.sortItems(list, sort);
            } else {
                list = StorageEngine.listCategoryProgressive(activity, cat, sort, partial -> main.post(() -> {
                    if (seq != loadSeq.get() || destroyed || activity.isFinishing() || activity.isDestroyed()) return;
                    adapter.setFavoritePaths(favPaths);
                    allCategoryItems = partial;
                    isPartialCategoryLoad = true;
                    if (folderTabs.size() <= 1) {
                        rebuildFolderTabs(partial);
                    }
                    applyFolderTabFilter(false);
                    tvEmpty.setVisibility(View.GONE);
                }));
            }
            final List<FileItem> finalList = list;
            main.post(() -> {
                if (seq != loadSeq.get() || destroyed || activity.isFinishing() || activity.isDestroyed()) return;
                isPartialCategoryLoad = false;
                adapter.setFavoritePaths(favPaths);
                if (cat != null || favoritesMode) {
                    allCategoryItems = finalList;
                    rebuildFolderTabs(finalList);
                    applyFolderTabFilter(false);
                } else {
                    hideFolderTabs();
                    allUnfilteredItems = finalList;
                    if (folderSearchOpen && !folderSearchQuery.isEmpty()) {
                        applyCurrentSearchAndTabFilter(false);
                    } else {
                        currentItems = finalList;
                        adapter.setItems(finalList);
                        refreshCategoryHero(currentItems);
                        tvEmpty.setVisibility(finalList.isEmpty() ? View.VISIBLE : View.GONE);
                    }
                }
            });
        });
    }

    private void hideFolderTabs() {
        folderTabs.clear();
        selectedFolderTab = TAB_ALL;
        if (hsvFolderTabs != null) hsvFolderTabs.setVisibility(View.GONE);
        if (dividerFolderTabs != null) dividerFolderTabs.setVisibility(View.GONE);
    }

    private void rebuildFolderTabs(List<FileItem> items) {
        String activeCat = favoritesMode ? FolderActivity.CAT_FAVORITES : category;
        List<String> nextTabs = CategoryHeroBuilder.buildCategoryChipLabels(activeCat, items);
        if (activeCat != null && nextTabs.size() > 1 && items != null && items.size() >= 90) {
            AppPrefs.setCachedCategoryTabs(activity, activeCat, nextTabs);
        } else if (activeCat != null && nextTabs.size() > 1 && items != null && !items.isEmpty()
                && AppPrefs.getCachedCategoryTabs(activity, activeCat).isEmpty()) {
            AppPrefs.setCachedCategoryTabs(activity, activeCat, nextTabs);
        }

        boolean sameTabs = nextTabs.equals(folderTabs);
        folderTabs.clear();
        folderTabs.addAll(nextTabs);

        if (!folderTabs.contains(selectedFolderTab)) {
            selectedFolderTab = TAB_ALL;
            sameTabs = false;
        }

        if (folderTabs.size() <= 1) {
            hsvFolderTabs.setVisibility(View.GONE);
            dividerFolderTabs.setVisibility(View.GONE);
            return;
        }

        boolean alreadyVisible = hsvFolderTabs.getVisibility() == View.VISIBLE && folderTabsContainer.getChildCount() == folderTabs.size();
        hsvFolderTabs.setVisibility(View.VISIBLE);
        dividerFolderTabs.setVisibility(View.VISIBLE);
        if (!sameTabs || !alreadyVisible) {
            renderFolderTabs();
        }
    }

    private void renderFolderTabs() {
        folderTabsContainer.removeAllViews();
        int activeBg = AccentPalette.getSoftBg(activity);
        int activeFg = ThemeHelper.contrastColorFor(activeBg);
        int normalFg = activity.getColor(R.color.text_primary);
        int padH = ThemeHelper.dp(activity, 13f);
        int chipH = ThemeHelper.dp(activity, 34f);
        int gap = ThemeHelper.dp(activity, 6f);
        Typeface bold = Typeface.create(activity.getResources().getFont(R.font.exo2), Typeface.BOLD);

        for (int i = 0; i < folderTabs.size(); i++) {
            final String tabName = folderTabs.get(i);
            final boolean active = tabName.equals(selectedFolderTab);

            TextView chip = new TextView(activity);
            chip.setText(tabName);
            chip.setTextSize(12.5f);
            chip.setIncludeFontPadding(false);
            chip.setMaxLines(1);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(padH, 0, padH, 0);
            chip.setTypeface(bold);
            chip.setTextColor(active ? activeFg : normalFg);
            if (active) {
                chip.setBackground(ThemeHelper.rippleRounded(activity, activeBg, 11f));
            } else {
                chip.setBackgroundResource(R.drawable.bg_fy_chip_outlined_14);
            }

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, chipH);
            if (i > 0) lp.setMarginStart(gap);
            chip.setLayoutParams(lp);

            ThemeHelper.applyPressScale(chip);
            chip.setOnClickListener(v -> {
                if (tabName.equals(selectedFolderTab)) return;
                selectedFolderTab = tabName;
                renderFolderTabs();
                applyFolderTabFilter(true);
            });

            folderTabsContainer.addView(chip);
        }
    }

    private void refreshCategoryHero(List<FileItem> items) {
        applyViewMode();
        boolean sel = adapter != null && adapter.isSelectionMode();
        boolean searching = folderSearchOpen && !folderSearchQuery.isEmpty();
        String activeCat = favoritesMode ? FolderActivity.CAT_FAVORITES : category;
        CategoryHeroBuilder.bind(activity, rootView, activeCat, items, sel, searching, this::loadItems,
                new CategoryHeroBuilder.MediaActionCallback() {
                    @Override
                    public void onSelectItems(List<FileItem> groupItems) {
                        if (groupItems == null || groupItems.isEmpty()) return;
                        if (groupItems.size() > 1) {
                            List<String> gPaths = new ArrayList<>(groupItems.size());
                            for (FileItem fi : groupItems) {
                                if (fi != null && fi.path != null) gPaths.add(fi.path);
                            }
                            adapter.toggleGroupSelection(gPaths);
                        } else {
                            FileItem fi = groupItems.get(0);
                            if (fi != null && fi.path != null) adapter.toggleSelection(fi.path);
                        }
                        updateSelectionUi();
                    }

                    @Override
                    public void onOpenItemMenu(FileItem item, View anchor) {
                        if (item != null) showItemMenu(item);
                    }
                }, gridMode, listScrollHeader, adapter != null ? new java.util.HashSet<>(adapter.getSelectedPaths()) : null);
        if (isPartialCategoryLoad && TAB_ALL.equals(selectedFolderTab) && !searching) {
            prefillCategorySubtitle(category, favoritesMode);
        }
        View galCheck = rootView.findViewById(R.id.sv_media_gallery);
        if (fastScroller != null && (galCheck == null || galCheck.getVisibility() != View.VISIBLE)) {
            if (category != null && !favoritesMode) {
                boolean useListNow = !gridMode || isDateGroupedGrid();
                fastScroller.setMinItemsToShow(5);
                fastScroller.setVisibility(View.VISIBLE);
                if (useListNow) {
                    fastScroller.attach(lvFiles, pos -> adapter.getFastScrollLabelAt(
                            Math.max(0, pos - lvFiles.getHeaderViewsCount()), sortMode));
                } else {
                    fastScroller.attach(gvFiles, pos -> adapter.getFastScrollLabelAt(pos, sortMode));
                }
            } else {
                fastScroller.setVisibility(View.GONE);
            }
        }
    }

    private void applyFolderTabFilter(boolean scrollToTop) {
        List<FileItem> filtered;
        if (TAB_ALL.equals(selectedFolderTab)) {
            filtered = new ArrayList<>(allCategoryItems);
        } else {
            String activeCat = favoritesMode ? FolderActivity.CAT_FAVORITES : category;
            filtered = new ArrayList<>();
            for (FileItem item : allCategoryItems) {
                if (CategoryHeroBuilder.matchesCategoryChip(activeCat, selectedFolderTab, item)) {
                    filtered.add(item);
                }
            }
        }
        if (!folderSearchQuery.isEmpty()) {
            String ql = folderSearchQuery.toLowerCase(java.util.Locale.ROOT);
            List<FileItem> matched = new ArrayList<>();
            for (FileItem item : filtered) {
                if (item != null && item.name != null
                        && item.name.toLowerCase(java.util.Locale.ROOT).contains(ql)) {
                    matched.add(item);
                }
            }
            filtered = matched;
        }
        currentItems = filtered;
        setSkeletonVisible(false);
        adapter.setItems(filtered);
        refreshCategoryHero(filtered);
        tvEmpty.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
        if (scrollToTop && !filtered.isEmpty()) {
            lvFiles.setSelection(0);
        }
    }

    private void applyCurrentSearchAndTabFilter(boolean scrollToTop) {
        if (category != null || favoritesMode) {
            applyFolderTabFilter(scrollToTop);
            return;
        }
        List<FileItem> source = allUnfilteredItems != null ? allUnfilteredItems : new ArrayList<>();
        List<FileItem> out;
        if (folderSearchQuery.isEmpty()) {
            out = new ArrayList<>(source);
        } else {
            String ql = folderSearchQuery.toLowerCase(java.util.Locale.ROOT);
            out = new ArrayList<>();
            for (FileItem item : source) {
                if (item != null && item.name != null
                        && item.name.toLowerCase(java.util.Locale.ROOT).contains(ql)) {
                    out.add(item);
                }
            }
        }
        currentItems = out;
        adapter.setItems(out);
        tvEmpty.setVisibility(out.isEmpty() ? View.VISIBLE : View.GONE);
        if (scrollToTop && !out.isEmpty()) {
            lvFiles.setSelection(0);
        }
    }

    private void openFolderSearch() {
        if (toolbarSearch == null || etFolderSearch == null) return;
        folderSearchOpen = true;
        toolbarNormal.setVisibility(View.GONE);
        MotionSpec.slideInOpaqueFromTop(toolbarSearch, 56f, 180L);
        etFolderSearch.requestFocus();
        try {
            InputMethodManager imm = (InputMethodManager) activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(etFolderSearch, InputMethodManager.SHOW_IMPLICIT);
        } catch (Throwable ignored) {}
    }

    private void closeFolderSearch(boolean refilter) {
        if (!folderSearchOpen && folderSearchQuery.isEmpty()) return;
        folderSearchOpen = false;
        folderSearchQuery = "";
        if (etFolderSearch != null) {
            etFolderSearch.setText("");
            etFolderSearch.clearFocus();
            try {
                InputMethodManager imm = (InputMethodManager) activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.hideSoftInputFromWindow(etFolderSearch.getWindowToken(), 0);
            } catch (Throwable ignored) {}
        }
        if (toolbarSearch != null) toolbarSearch.setVisibility(View.GONE);
        if (toolbarNormal != null && !adapter.isSelectionMode()) toolbarNormal.setVisibility(View.VISIBLE);
        if (refilter) applyCurrentSearchAndTabFilter(false);
    }

    private void updateBreadcrumbs() {
        breadcrumbContainer.removeAllViews();
        if (!isWritableDirectory()) {
            hsvBreadcrumbs.setVisibility(View.GONE);
            return;
        }
        List<File> chain = new ArrayList<>();
        File cur = new File(currentPath);
        File root = new File(rootPath);
        while (cur != null) {
            chain.add(0, cur);
            if (cur.getAbsolutePath().equals(root.getAbsolutePath())) break;
            cur = cur.getParentFile();
        }

        // Hide redundant breadcrumb bar at root (Screens 04 & 05 parity)
        if (chain.size() <= 1) {
            hsvBreadcrumbs.setVisibility(View.GONE);
            return;
        }
        hsvBreadcrumbs.setVisibility(View.VISIBLE);

        int accent = AccentPalette.getAccentColor(activity);
        int chipH = ThemeHelper.dp(activity, 28);
        int padH = ThemeHelper.dp(activity, 10);
        int iconSz = ThemeHelper.dp(activity, 13);
        int iconGap = ThemeHelper.dp(activity, 5);
        int secColor = activity.getColor(R.color.text_secondary);

        for (int i = 0; i < chain.size(); i++) {
            final File seg = chain.get(i);
            final boolean last = (i == chain.size() - 1);

            LinearLayout chip = new LinearLayout(activity);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(padH, 0, padH, 0);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, chipH);
            chip.setLayoutParams(clp);

            if (last) {
                chip.setBackground(FileyThemeEngine.rounded(activity, AccentPalette.getSoftBg(activity), 14f));
            } else {
                chip.setBackground(FileyThemeEngine.rounded(activity, activity.getColor(R.color.fy_pill), 14f));
            }

            if (i == 0) {
                ImageView homeIcon = new ImageView(activity);
                homeIcon.setImageResource(R.drawable.ic_fl_phone);
                homeIcon.setColorFilter(last ? accent : secColor);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(iconSz, iconSz);
                ilp.rightMargin = iconGap;
                chip.addView(homeIcon, ilp);
            }

            TextView tv = new TextView(activity);
            tv.setText(i == 0 ? baseTitle : seg.getName());
            tv.setTextSize(11.5f);
            tv.setIncludeFontPadding(false);
            tv.setSingleLine(true);
            tv.setGravity(Gravity.CENTER_VERTICAL);
            tv.setTypeface(FileyThemeEngine.getExo2(activity, last ? 700 : 500));
            tv.setTextColor(last ? accent : secColor);
            chip.addView(tv);

            ThemeHelper.applyPressScale(chip);
            chip.setOnClickListener(v -> {
                if (!last) {
                    String targetP = seg.getAbsolutePath();
                    String targetT = targetP.equals(rootPath) ? baseTitle : seg.getName();
                    navigateToFolder(targetP, targetT, -1);
                }
            });
            breadcrumbContainer.addView(chip);
            if (last && !MotionSpec.isReducedMotion(activity)) {
                chip.setAlpha(0f);
                chip.setTranslationX(ThemeHelper.dp(activity, 14f));
                chip.animate()
                        .alpha(1f)
                        .translationX(0f)
                        .setDuration(180L)
                        .setInterpolator(MotionSpec.M3_STANDARD_SPATIAL)
                        .start();
            }

            if (!last) {
                ImageView sep = new ImageView(activity);
                sep.setImageResource(R.drawable.ic_fl_right);
                sep.setColorFilter(activity.getColor(R.color.text_tertiary));
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ThemeHelper.dp(activity, 14), ThemeHelper.dp(activity, 14));
                slp.gravity = Gravity.CENTER_VERTICAL;
                slp.leftMargin = ThemeHelper.dp(activity, 4);
                slp.rightMargin = ThemeHelper.dp(activity, 4);
                breadcrumbContainer.addView(sep, slp);
            }
        }
        hsvBreadcrumbs.post(() -> {
            int maxScroll = Math.max(0, breadcrumbContainer.getWidth() - hsvBreadcrumbs.getWidth());
            hsvBreadcrumbs.smoothScrollTo(maxScroll, 0);
        });
    }

    private void pinFolderShortcut(FileItem item) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Toast.makeText(activity, "Shortcuts require Android 8+", Toast.LENGTH_SHORT).show();
            return;
        }
        ShortcutManager sm = activity.getSystemService(ShortcutManager.class);
        if (sm == null || !sm.isRequestPinShortcutSupported()) {
            Toast.makeText(activity, "Launcher does not support pinned shortcuts", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent launch = new Intent(activity, FolderActivity.class);
        launch.setAction(Intent.ACTION_VIEW);
        launch.putExtra(FolderActivity.EXTRA_PATH, item.path);
        launch.putExtra(FolderActivity.EXTRA_TITLE, item.name);
        ShortcutInfo info = new ShortcutInfo.Builder(activity, "folder_" + Math.abs(item.path.hashCode()))
                .setShortLabel(item.name)
                .setLongLabel(item.name)
                .setIcon(Icon.createWithResource(activity, R.drawable.ic_fl_folder))
                .setIntent(launch)
                .build();
        sm.requestPinShortcut(info, null);
    }

    private void showItemMenu(FileItem item) {
        FileActionMenuHelper.showForListItem(activity, item, new FileActionMenuHelper.ListCallbacks() {
            @Override
            public void onSelect(FileItem fi) {
                adapter.toggleSelection(fi.path);
                updateSelectionUi();
            }

            @Override
            public void onRename(FileItem fi) {
                showRenameDialog(fi);
            }

            @Override
            public void onCompress(FileItem fi) {
                showCompressDialog(Collections.singletonList(fi.path));
            }

            @Override
            public void onClipboardSet(int mode, FileItem fi) {
                updatePasteBar();
                Toast.makeText(activity,
                        mode == FileClipboard.MODE_MOVE ? "Ready to move" : "Copied to clipboard",
                        Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onPinShortcut(FileItem fi) {
                pinFolderShortcut(fi);
            }

            @Override
            public void onChanged() {
                notifyMutated();
                if (item != null && item.path != null && !new File(item.path).exists()) {
                    removePathsOptimistically(Collections.singletonList(item.path));
                } else {
                    loadItems();
                }
            }
        });
    }

    private void showNewFolderDialog() {
        if (!isWritableDirectory()) return;
        KoshDialog.input(activity, R.drawable.ic_lu_folder_plus, activity.getString(R.string.action_new_folder),
                activity.getString(R.string.action_new_folder), "", InputType.TYPE_CLASS_TEXT, "Create", name -> {
                    if (name.isEmpty()) return;
                    io.execute(() -> {
                        boolean ok = FileOps.createFolder(activity, currentPath, name);
                        main.post(() -> {
                            if (ok) { notifyMutated(); loadItems(); }
                            else Toast.makeText(activity, "Could not create folder", Toast.LENGTH_SHORT).show();
                        });
                    });
                });
    }

    private void showRenameDialog(FileItem item) {
        FileRenameHelper.showRenameDialog(activity, item, (oldFile, newFile) -> {
            notifyMutated();
            applyRenameOptimistically(oldFile.getAbsolutePath(), newFile);
        });
    }

    private void applyRenameOptimistically(String oldPath, File newFile) {
        if (oldPath == null || newFile == null) return;
        Map<String, File> single = Collections.singletonMap(oldPath, newFile);
        applyBatchRenameOptimistically(single);
    }

    private void applyBatchRenameOptimistically(Map<String, File> renamedMap) {
        if (renamedMap == null || renamedMap.isEmpty()) return;
        StorageEngine.renamePathsInCategoryCache(renamedMap);
        replaceRenamedInList(allCategoryItems, renamedMap);
        replaceRenamedInList(allUnfilteredItems, renamedMap);
        replaceRenamedInList(currentItems, renamedMap);
        if (category != null) {
            applyFolderTabFilter(false);
        } else if (folderSearchOpen && !folderSearchQuery.isEmpty()) {
            applyCurrentSearchAndTabFilter(false);
        } else {
            adapter.setItems(currentItems);
        }
    }

    private static void replaceRenamedInList(List<FileItem> list, Map<String, File> renamedMap) {
        if (list == null || list.isEmpty()) return;
        for (int i = 0; i < list.size(); i++) {
            FileItem fi = list.get(i);
            if (fi == null || fi.path == null) continue;
            File nf = renamedMap.get(fi.path);
            if (nf != null) {
                boolean isDir = nf.isDirectory();
                String mime = isDir ? "inode/directory" : FormatUtils.guessMimeType(nf.getName());
                list.set(i, new FileItem(nf.getName(), nf.getAbsolutePath(),
                        isDir ? fi.size : nf.length(), nf.lastModified(), isDir, mime, fi.childCount));
            }
        }
    }

    private void lockSelectedToVault(List<String> paths) {
        if (paths == null || paths.isEmpty()) return;
        List<String> filePaths = new ArrayList<>();
        for (String path : paths) {
            File f = new File(path);
            if (f.exists() && f.isFile()) filePaths.add(path);
        }
        if (filePaths.isEmpty()) {
            Toast.makeText(activity, "Select files (not folders) to move to Safe folder", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!VaultStore.get(activity).hasLock()) {
            activity.startActivity(new Intent(activity, VaultActivity.class));
            return;
        }
        final java.util.concurrent.atomic.AtomicBoolean cancel = new java.util.concurrent.atomic.AtomicBoolean(false);
        final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_fl_lock, false,
                "Moving to Safe folder…", true, () -> cancel.set(true));
        io.execute(() -> {
            int n = VaultStore.get(activity).lockFilesSmart(filePaths, cancel,
                    (bd, bt, d, t, name) -> { if (sheet != null) sheet.updateSmartProgress(bd, bt, d, t, name); });
            Set<String> parents = new HashSet<>();
            for (String fp : filePaths) {
                File par = new File(fp).getParentFile();
                if (par != null) parents.add(par.getAbsolutePath());
            }
            for (String par : parents) FolderSizeCache.invalidatePath(par);
            main.post(() -> {
                if (sheet != null) sheet.dismissSafely();
                adapter.clearSelection();
                updateSelectionUi();
                if (n > 0) {
                    notifyMutated();
                    removePathsOptimistically(filePaths);
                    Toast.makeText(activity, "Moved " + n + (n == 1 ? " file" : " files") + " to Safe folder", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void confirmDelete(List<String> paths) {
        if (paths.isEmpty()) return;
        KoshDialog.trashOrDelete(activity,
                activity.getString(R.string.action_move_to_trash),
                "Move " + paths.size() + (paths.size() == 1 ? " item" : " items") + " to Trash? Items stay in Trash for 30 days.",
                activity.getString(R.string.action_move_to_trash),
                () -> {
                    final AtomicBoolean cancel = new AtomicBoolean(false);
                    final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_fl_trash, false,
                            "Moving " + paths.size() + (paths.size() == 1 ? " item" : " items") + " to Trash…",
                            false, () -> cancel.set(true));
                    io.execute(() -> {
                        final List<TrashStore.TrashItem> trashed = TrashStore.get(activity)
                                .moveToTrashSmart(paths, cancel, (bd, bt, d, t, name) -> {
                                    if (sheet != null) sheet.updateSmartProgress(bd, bt, d, t, name);
                                });
                        FolderSizeCache.invalidatePath(currentPath);
                        StorageEngine.invalidateStatsCache(activity);
                        List<String> trashedPaths = new ArrayList<>();
                        for (TrashStore.TrashItem ti : trashed) {
                            if (ti != null && ti.originalPath != null) trashedPaths.add(ti.originalPath);
                        }
                        CleanEngine.removePathsFromCache(activity, trashedPaths);
                        main.post(() -> {
                            if (sheet != null) sheet.dismissSafely();
                            if (!trashed.isEmpty()) notifyMutated();
                            removePathsOptimistically(trashedPaths);
                        if (!trashed.isEmpty()) {
                            String msg = trashed.size() == 1 ? "Moved to Trash" : (trashed.size() + " items moved to Trash");
                            KoshUndoBar.show(activity, msg, "UNDO", () -> io.execute(() -> {
                                TrashStore.get(activity).restore(trashed);
                                FolderSizeCache.invalidatePath(currentPath);
                                StorageEngine.invalidateStatsCache(activity);
                                main.post(() -> {
                                    notifyMutated();
                                    Toast.makeText(activity, "Restored", Toast.LENGTH_SHORT).show();
                                    loadItems();
                                });
                            }));
                        }
                        });
                    });
                },
                activity.getString(R.string.action_delete_forever),
                () -> {
                    final AtomicBoolean cancel = new AtomicBoolean(false);
                    final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_lu_trash_x, true,
                            "Deleting " + paths.size() + (paths.size() == 1 ? " item…" : " items…"),
                            false, () -> cancel.set(true));
                    io.execute(() -> {
                        int n = FileOps.deleteAllSmart(activity, paths, cancel, (bd, bt, d, t, name) -> {
                            if (sheet != null) sheet.updateSmartProgress(bd, bt, d, t, name);
                        });
                        List<String> deletedPaths = new ArrayList<>();
                        for (String p : paths) {
                            if (p != null && !new File(p).exists()) deletedPaths.add(p);
                        }
                        CleanEngine.removePathsFromCache(activity, deletedPaths);
                        main.post(() -> {
                            if (sheet != null) sheet.dismissSafely();
                            if (n > 0) notifyMutated();
                            Toast.makeText(activity, cancel.get() ? ("Cancelled (" + n + " deleted)") : ("Deleted " + n + " item(s)"), Toast.LENGTH_SHORT).show();
                            removePathsOptimistically(deletedPaths);
                        });
                    });
                });
    }

    private void removePathsOptimistically(Collection<String> removedPaths) {
        adapter.clearSelection();
        updateSelectionUi();
        if (removedPaths == null || removedPaths.isEmpty()) return;
        Set<String> removed = new HashSet<>(removedPaths);
        if (currentPath != null) StorageEngine.invalidateDirectoryCache(currentPath);
        StorageEngine.removePathsFromCategoryCache(removed);
        pruneListByPaths(allCategoryItems, removed);
        pruneListByPaths(allUnfilteredItems, removed);
        pruneListByPaths(currentItems, removed);
        if (category != null) {
            rebuildFolderTabs(allCategoryItems);
            applyFolderTabFilter(false);
        } else if (folderSearchOpen && !folderSearchQuery.isEmpty()) {
            applyCurrentSearchAndTabFilter(false);
        } else {
            adapter.setItems(currentItems);
            tvEmpty.setVisibility(currentItems.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private static void pruneListByPaths(List<FileItem> list, Set<String> removed) {
        if (list == null || list.isEmpty()) return;
        for (int i = list.size() - 1; i >= 0; i--) {
            FileItem fi = list.get(i);
            if (fi == null || fi.path == null || removed.contains(fi.path)) {
                list.remove(i);
            }
        }
    }

    private void showSortDialog() {
        boolean isCategory = (category != null || favoritesMode);
        ViewSortSheetHelper.show(activity, adapter.getViewMode(), sortMode, isCategory, (newViewMode, newSortMode) -> {
            gridMode = (newViewMode == AppPrefs.VIEW_GRID);
            sortMode = newSortMode;
            adapter.setViewMode(newViewMode);
            adapter.setGroupByDay(category != null || newSortMode == StorageEngine.SORT_DATE_DESC);
            applyViewMode();
            MotionSpec.playSubtleContentSwap((lvFiles != null && lvFiles.getParent() instanceof ViewGroup)
                ? (ViewGroup) lvFiles.getParent() : null);
            loadItems();
        });
    }

    private void showFileInfoDialog(FileItem item) {
        DetailsSheetHelper.show(activity, item);
    }

    private void showCompressDialog(List<String> paths) {
        if (paths == null || paths.isEmpty()) return;
        File first = new File(paths.get(0));
        File parent = isWritableDirectory() ? new File(currentPath) : first.getParentFile();
        if (parent == null) return;
        String defaultName = (paths.size() == 1 ? first.getName() : "Archive") + ".zip";
        KoshDialog.input(activity, R.drawable.ic_lu_file_archive, activity.getString(R.string.action_compress),
                "Archive name", defaultName, InputType.TYPE_CLASS_TEXT, activity.getString(R.string.action_compress), name -> {
                    if (name.isEmpty()) return;
                    if (!name.toLowerCase().endsWith(".zip")) name += ".zip";
                    File destZip = new File(parent, name);
                    adapter.clearSelection();
                    updateSelectionUi();
                    progressBanner.setVisibility(View.VISIBLE);
                    pbFolderTask.setProgress(0);
                    tvProgressLabel.setText("Compressing...");
                    FileTaskService.startCompress(activity, paths, destZip.getAbsolutePath());
                });
    }

    private void openFileExternal(FileItem item) {
        FileRouter.open(activity, item, currentItems);
    }






    private void updateEditorialHeaderMeta(String titleStr) {
        try {
            if (tvTitle == null) return;
            View rootV = toolbarNormal != null ? toolbarNormal : (View) tvTitle.getParent();
            if (rootV == null) return;
            TextView tvSub = rootV.findViewById(R.id.tv_folder_subtitle);
            com.filey.manager.ui.view.SegmentedStorageBar seg = rootV.findViewById(R.id.seg_storage_bar);
            if (tvSub == null || seg == null) return;
            String extRoot = android.os.Environment.getExternalStorageDirectory().getAbsolutePath();
            boolean isRootStorage = "Internal storage".equalsIgnoreCase(titleStr)
                    || (currentPath != null && currentPath.equals(extRoot));
            if (isRootStorage) {
                android.os.StatFs sf = new android.os.StatFs(extRoot);
                long total = sf.getTotalBytes();
                long avail = sf.getAvailableBytes();
                long used = Math.max(0L, total - avail);
                tvSub.setVisibility(View.VISIBLE);
                tvSub.setText(com.filey.manager.util.FormatUtils.formatSize(used)
                        + " of " + com.filey.manager.util.FormatUtils.formatSize(total) + " used");
                seg.setVisibility(View.VISIBLE);
                int accentUsed = AccentPalette.getAccentColor(activity);
                int trackAvail = activity.getColor(R.color.fy_wave_track);
                seg.setSegments(total,
                        new com.filey.manager.ui.view.SegmentedStorageBar.Segment(used, accentUsed),
                        new com.filey.manager.ui.view.SegmentedStorageBar.Segment(avail, trackAvail));
                if (hsvBreadcrumbs != null) hsvBreadcrumbs.setVisibility(View.GONE);
            } else {
                seg.setVisibility(View.GONE);
            }
        } catch (Exception ignored) {}
    }

}
