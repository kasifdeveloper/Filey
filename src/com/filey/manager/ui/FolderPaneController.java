package com.filey.manager.ui;

import android.text.InputType;
import com.filey.manager.ui.view.KoshDialog;
import com.filey.manager.ui.view.KoshProgressSheet;
import com.filey.manager.ui.view.KoshUndoBar;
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
    private LinearLayout breadcrumbContainer, folderTabsContainer;
    private HorizontalScrollView hsvBreadcrumbs, hsvFolderTabs;
    private ListView lvFiles;
    private CategoryFastScroller fastScroller;
    private GridView gvFiles;
    private FileListAdapter adapter;

    private String currentPath;
    private String rootPath;
    private String category;
    private boolean favoritesMode;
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
        lvFiles.setAdapter(adapter);
        if (fastScroller != null) {
            fastScroller.attach(lvFiles, pos -> adapter.getMonthYearLabelAt(pos));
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
        FileTaskService.addListener(this);
        adapter.clearSelection();
        updateSelectionUi();
        folderTabs.clear();
        selectedFolderTab = "All";
        allCategoryItems.clear();
        currentItems.clear();
        adapter.setItems(new ArrayList<>());

        category = cat;
        favoritesMode = favMode;
        currentPath = path;
        baseTitle = title != null ? title : activity.getString(R.string.app_name);
        rootPath = currentPath != null ? currentPath : Environment.getExternalStorageDirectory().getAbsolutePath();
        tvTitle.setText(baseTitle);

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
            if (hsvFolderTabs != null) hsvFolderTabs.setVisibility(View.GONE);
            if (dividerFolderTabs != null) dividerFolderTabs.setVisibility(View.GONE);
        }

        applyFlagshipAccent();
        applyViewMode();
        updatePasteBar();
        attachLiveWatcher();
        loadItems();
    }

    public void onHide() {
        active = false;
        folderWatcher.stop();
        FileTaskService.removeListener(this);
        if (adapter.isSelectionMode()) {
            adapter.clearSelection();
            updateSelectionUi();
        }
    }

    public void onHostResume() {
        if (!active || destroyed) return;
        int curAccent = AccentPalette.getAccentColor(activity);
        if (curAccent != lastAppliedAccent) {
            applyFlagshipAccent();
        }
        updatePasteBar();
        attachLiveWatcher();
    }

    public void refreshActiveList() {
        if (active && !destroyed) {
            loadItems();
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
        if (category != null && folderTabs.size() > 1) {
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

        View btnPasteCancel = rootView.findViewById(R.id.btn_paste_cancel);
        ThemeHelper.applyPressScale(btnPasteCancel);
        ThemeHelper.applyPressScale(btnPasteConfirm);
        btnPasteCancel.setOnClickListener(v -> {
            FileClipboard.clear();
            updatePasteBar();
        });
        btnPasteConfirm.setOnClickListener(v -> executePaste());

        AdapterView.OnItemClickListener clickListener = (parent, view, pos, id) -> {
            FileItem item = adapter.getItem(pos);
            if (item == null) return;
            handleItemClick(item);
        };

        AdapterView.OnItemLongClickListener longClickListener = (parent, view, pos, id) -> {
            FileItem item = adapter.getItem(pos);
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
    }

    private void applyViewMode() {
        boolean useList = !gridMode || isDateGroupedGrid();
        lvFiles.setVisibility(useList ? View.VISIBLE : View.GONE);
        gvFiles.setVisibility(useList ? View.GONE : View.VISIBLE);
        if (fastScroller != null) {
            boolean showFastScroller = useList && (category != null || favoritesMode);
            fastScroller.setVisibility(showFastScroller ? View.VISIBLE : View.GONE);
        }
        if (useList) {
            if (isDateGroupedGrid()) {
                int padH = ThemeHelper.dp(activity, 10);
                lvFiles.setPadding(padH, ThemeHelper.dp(activity, 4), padH, ThemeHelper.dp(activity, 96));
                lvFiles.setDividerHeight(0);
            } else {
                int padH = ThemeHelper.dp(activity, 16);
                lvFiles.setPadding(padH, ThemeHelper.dp(activity, 6), padH, ThemeHelper.dp(activity, 96));
                lvFiles.setDividerHeight(ThemeHelper.dp(activity, 7));
            }
        }
        btnViewToggle.setImageResource(gridMode ? R.drawable.ic_kosh_list : R.drawable.ic_kosh_grid);
    }

    private void updateSelectionUi() {
        boolean sel = adapter.isSelectionMode();
        if (sel) {
            toolbarNormal.setVisibility(View.GONE);
            if (toolbarSearch != null) toolbarSearch.setVisibility(View.GONE);
            if (toolbarSelection.getVisibility() != View.VISIBLE) {
                MotionSpec.slideInOpaqueFromTop(toolbarSelection, 56f, 180L);
            }
        } else {
            if (toolbarSelection.getVisibility() == View.VISIBLE) {
                toolbarSelection.setVisibility(View.GONE);
            }
            toolbarNormal.setVisibility(folderSearchOpen ? View.GONE : View.VISIBLE);
            if (toolbarSearch != null) toolbarSearch.setVisibility(folderSearchOpen ? View.VISIBLE : View.GONE);
        }
        if (sel) {
            if (bottomSelectionBar.getVisibility() != View.VISIBLE) {
                MotionSpec.slideInOpaqueFromBottom(bottomSelectionBar, 72f, 190L);
            }
            int cnt = adapter.getSelectedCount();
            long selBytes = adapter.getSelectedTotalBytes();
            tvSelCount.setText(selBytes > 0 ? cnt + " selected \u00B7 " + FormatUtils.formatSize(selBytes) : cnt + " selected");
            MotionSpec.slideOutOpaqueToBottom(bottomPasteBar, 72f, 150L, null);
        } else {
            MotionSpec.slideOutOpaqueToBottom(bottomSelectionBar, 72f, 160L, null);
            updatePasteBar();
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

    private void playDirectionalGlide(int navDir) {
        if (navDir == 0 || MotionSpec.isReducedMotion(activity)) return;
        View target = (lvFiles != null && lvFiles.getVisibility() == View.VISIBLE) ? lvFiles : gvFiles;
        if (target == null) return;
        float shift = ThemeHelper.dp(activity, 22) * (navDir > 0 ? 1f : -1f);
        target.animate().cancel();
        target.setAlpha(1f);
        target.setTranslationX(shift);
        target.animate()
                .translationX(0f)
                .setDuration(200L)
                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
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

        // Cold Path: ultra-fast lazy listDirectory (~5-15ms), then atomic single-frame commit
        io.execute(() -> {
            if (seq != loadSeq.get()) return;
            List<FileItem> list = StorageEngine.listDirectory(targetPath, sort, showHidden);
            Set<String> favPaths = FavoritesStore.get(activity).getAllPaths();
            cachedFavPaths = favPaths;
            main.post(() -> {
                if (seq != loadSeq.get() || (destroyed || activity.isFinishing()) || (destroyed || activity.isDestroyed())) return;
                commitDirectoryFrame(targetPath, targetTitle, list, favPaths, navDir);
            });
        });
    }

    private void commitDirectoryFrame(String targetPath, String targetTitle, List<FileItem> list,
                                      Set<String> favPaths, int navDir) {
        ViewGroup listHost = (lvFiles != null && lvFiles.getParent() instanceof ViewGroup)
                ? (ViewGroup) lvFiles.getParent() : null;
        MotionSpec.playOpaqueDrillTransition(listHost, navDir, () -> {
            currentPath = targetPath;
            if (targetTitle != null) tvTitle.setText(targetTitle);
            btnNewFolder.setVisibility(isWritableDirectory() ? View.VISIBLE : View.GONE);
            updateBreadcrumbs();
            updatePasteBar();
            hideFolderTabs();
            adapter.setFavoritePaths(favPaths);
            allUnfilteredItems = list;
            if (folderSearchOpen && !folderSearchQuery.isEmpty()) {
                applyCurrentSearchAndTabFilter(false);
            } else {
                currentItems = list;
                adapter.setItems(list);
                tvEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
            }
            restoreScrollPosition(targetPath, navDir);
        });
        attachLiveWatcher();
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

        // 0ms RAM Cache Fast Path for Categories (Images/Videos/Audio/Docs/Downloads)
        if (!favMode && cat != null) {
            List<FileItem> cached = StorageEngine.getCachedCategory(cat, sort);
            if (cached != null) {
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
                    currentItems = partial;
                    adapter.setItems(partial);
                    tvEmpty.setVisibility(View.GONE);
                }));
            }
            final List<FileItem> finalList = list;
            main.post(() -> {
                if (seq != loadSeq.get() || destroyed || activity.isFinishing() || activity.isDestroyed()) return;
                adapter.setFavoritePaths(favPaths);
                if (cat != null) {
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
        Set<String> uniqueFolders = new LinkedHashSet<>();
        for (FileItem item : items) {
            if (item == null || item.path == null) continue;
            String p = item.path;
            int lastSlash = p.lastIndexOf('/');
            if (lastSlash > 0) {
                int prevSlash = p.lastIndexOf('/', lastSlash - 1);
                if (prevSlash >= 0 && prevSlash + 1 < lastSlash) {
                    uniqueFolders.add(p.substring(prevSlash + 1, lastSlash));
                }
            }
        }
        List<String> sortedFolders = new ArrayList<>(uniqueFolders);
        Collections.sort(sortedFolders, String.CASE_INSENSITIVE_ORDER);

        folderTabs.clear();
        folderTabs.add(TAB_ALL);
        folderTabs.addAll(sortedFolders);

        if (!folderTabs.contains(selectedFolderTab)) {
            selectedFolderTab = TAB_ALL;
        }

        if (folderTabs.size() <= 1) {
            hsvFolderTabs.setVisibility(View.GONE);
            dividerFolderTabs.setVisibility(View.GONE);
            return;
        }

        hsvFolderTabs.setVisibility(View.VISIBLE);
        dividerFolderTabs.setVisibility(View.VISIBLE);
        renderFolderTabs();
    }

    private void renderFolderTabs() {
        folderTabsContainer.removeAllViews();
        int accent = AccentPalette.getAccentColor(activity);
        int secondary = activity.getColor(R.color.text_secondary);
        int padH = ThemeHelper.dp(activity, 14);
        int indH = ThemeHelper.dp(activity, 3);
        int indMarginH = ThemeHelper.dp(activity, 10);

        for (final String tabName : folderTabs) {
            final boolean active = tabName.equals(selectedFolderTab);

            LinearLayout tabCol = new LinearLayout(activity);
            tabCol.setOrientation(LinearLayout.VERTICAL);
            tabCol.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.MATCH_PARENT);
            tabCol.setLayoutParams(colLp);

            TextView tv = new TextView(activity);
            tv.setText(tabName);
            tv.setTextSize(14f);
            tv.setMaxLines(1);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(padH, 0, padH, 0);
            tv.setTextColor(active ? accent : secondary);
            tv.setTypeface(active ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.SANS_SERIF);
            LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, 1f);
            tabCol.addView(tv, tvLp);

            View indicator = new View(activity);
            LinearLayout.LayoutParams indLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, indH);
            indLp.leftMargin = indMarginH;
            indLp.rightMargin = indMarginH;
            if (active) {
                GradientDrawable gd = new GradientDrawable();
                gd.setShape(GradientDrawable.RECTANGLE);
                gd.setCornerRadii(new float[]{indH, indH, indH, indH, 0f, 0f, 0f, 0f});
                gd.setColor(accent);
                indicator.setBackground(gd);
            } else {
                indicator.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            }
            tabCol.addView(indicator, indLp);

            ThemeHelper.applyPressScale(tabCol);
            tabCol.setOnClickListener(v -> {
                if (tabName.equals(selectedFolderTab)) return;
                selectedFolderTab = tabName;
                renderFolderTabs();
                applyFolderTabFilter(true);
            });

            folderTabsContainer.addView(tabCol);
        }
    }

    private void applyFolderTabFilter(boolean scrollToTop) {
        List<FileItem> filtered;
        if (TAB_ALL.equals(selectedFolderTab)) {
            filtered = new ArrayList<>(allCategoryItems);
        } else {
            filtered = new ArrayList<>();
            for (FileItem item : allCategoryItems) {
                if (item == null || item.path == null) continue;
                File parent = new File(item.path).getParentFile();
                if (parent != null && selectedFolderTab.equals(parent.getName())) {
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
        adapter.setItems(filtered);
        tvEmpty.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
        if (scrollToTop && !filtered.isEmpty()) {
            lvFiles.setSelection(0);
        }
    }

    private void applyCurrentSearchAndTabFilter(boolean scrollToTop) {
        if (category != null) {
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
        hsvBreadcrumbs.setVisibility(View.VISIBLE);
        List<File> chain = new ArrayList<>();
        File cur = new File(currentPath);
        File root = new File(rootPath);
        while (cur != null) {
            chain.add(0, cur);
            if (cur.getAbsolutePath().equals(root.getAbsolutePath())) break;
            cur = cur.getParentFile();
        }

        int accent = AccentPalette.getAccentColor(activity);
        int padH = ThemeHelper.dp(activity, 12);
        int padV = ThemeHelper.dp(activity, 5);
        for (int i = 0; i < chain.size(); i++) {
            final File seg = chain.get(i);
            final boolean last = (i == chain.size() - 1);

            TextView tv = new TextView(activity);
            tv.setText(i == 0 ? baseTitle : seg.getName());
            tv.setTextSize(12.5f);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(padH, padV, padH, padV);
            if (last) {
                ThemeHelper.tintAccentPill(tv, accent, activity);
                tv.setTextColor(accent);
            } else {
                tv.setBackgroundResource(R.drawable.bg_flagship_btn_tonal);
                tv.setTextColor(activity.getColor(R.color.text_secondary));
            }
            ThemeHelper.applyPressScale(tv);
            tv.setOnClickListener(v -> {
                if (!last) {
                    String targetP = seg.getAbsolutePath();
                    String targetT = targetP.equals(rootPath) ? baseTitle : seg.getName();
                    navigateToFolder(targetP, targetT, -1);
                }
            });
            breadcrumbContainer.addView(tv);

            if (!last) {
                ImageView sep = new ImageView(activity);
                sep.setImageResource(R.drawable.ic_kosh_chev_r);
                sep.setColorFilter(activity.getColor(R.color.text_tertiary));
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ThemeHelper.dp(activity, 14), ThemeHelper.dp(activity, 14));
                slp.leftMargin = ThemeHelper.dp(activity, 4);
                slp.rightMargin = ThemeHelper.dp(activity, 4);
                breadcrumbContainer.addView(sep, slp);
            }
        }
        hsvBreadcrumbs.post(() -> hsvBreadcrumbs.fullScroll(View.FOCUS_RIGHT));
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
                .setIcon(Icon.createWithResource(activity, R.drawable.ic_kosh_folder))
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
        KoshDialog.input(activity, R.drawable.ic_kosh_folder, activity.getString(R.string.action_new_folder),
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
        final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_kosh_lock, false,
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
                    final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_kosh_trash, false,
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
                    final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_kosh_x, true,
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
        KoshDialog.input(activity, R.drawable.ic_kosh_archive, activity.getString(R.string.action_compress),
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





}
