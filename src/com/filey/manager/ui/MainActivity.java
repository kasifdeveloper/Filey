package com.filey.manager.ui;

import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.net.Uri;
import android.provider.MediaStore;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import com.filey.manager.ui.view.KoshDialog;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.data.FileIndexDb;
import com.filey.manager.engine.CleanEngine;
import com.filey.manager.engine.StorageEngine;
import com.filey.manager.engine.ThumbnailLoader;
import com.filey.manager.model.CategoryStats;
import com.filey.manager.model.FileItem;
import com.filey.manager.model.StorageVolumeInfo;
import com.filey.manager.ui.view.HeroCarouselView;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FileRouter;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.PermissionHelper;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import android.database.Cursor;
import android.provider.OpenableColumns;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.Collections;

/**
 * Flagship Home Dashboard combining the Google Files Home layout structure with
 * layered specular-rim cards, soft-tinted squircle Lucide badges, live Theme Studio
 * accent harmony, inline storage meter, tactile micro-press animations, and instant FTS4 search.
 */
public class MainActivity extends BaseFileyActivity
        implements FileRouter.InWindowImageHost, FileRouter.InWindowViewerHost, DestinationPickerPaneController.InWindowDestinationHost {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService recentIo = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FileyRecentIO");
        t.setPriority(Thread.MAX_PRIORITY - 1);
        return t;
    });
    private final ExecutorService bgIo = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FileyBgPrewarm");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicInteger searchSeq = new AtomicInteger(0);
    private Runnable pendingSearch;

    // Home views
    
    private String lastRecentSig = "";
    private ContentObserver recentMediaObserver;
    private final Runnable debouncedRecentRefresh = this::refreshRecentsFast;
    private View recentHeader;
    private HeroCarouselView heroRecentCarousel;
    private TextView tvDlSize, tvImgSize, tvVidSize, tvAudSize, tvDocSize, tvAppSize;
    private View cardSafeFolder, pbInternalTrack, pbInternalFill;
    private TextView tvInternalFree, tvOtherTitle, tvOtherSub, tvDrawerStorageSub;
    private ImageView ivOtherStorage;
    private StorageVolumeInfo removableVolume;

    // Drawer views
    private View drawerScrim, drawerPanel;
    private boolean drawerOpen = false;
    private boolean reopenDrawerOnResume = false;
    private int lastAppliedAccent = 0;
    private long lastIndexSyncMs = 0L;
    private long lastDashboardRefreshMs = 0L;
    private boolean cleanPrewarmed = false;
    private int lastInternalBarW = -1;
    private String lastStatsSig = "";
    private Runnable pendingResumeWork;

    // Search overlay views
    private View searchOverlay;
    private FrameLayout inWindowHost;
    private CleanPaneController cleanPane;
    private StoragePaneController storagePane;
    private FolderPaneController folderPane;
    private AppsPaneController appsPane;
    private TrashPaneController trashPane;
    private CleanReviewPaneController cleanReviewPane;
    private SettingsPaneController settingsPane;
    private AppearancePaneController appearancePane;
    private DestinationPickerPaneController destPickerPane;
    private FrameLayout imageOverlayHost;
    private ImageOverlayController imageOverlay;
    private PdfOverlayController pdfOverlay;
    private TextOverlayController textOverlay;
    private ZipOverlayController zipOverlay;
    private MediaOverlayController mediaOverlay;
    private View audioMiniPlayer, miniArtBox, btnMiniPlayWrap, btnMiniNext, miniProgressTrack, miniProgressFill;
    private ImageView ivMiniArt, btnMiniPlay;
    private TextView tvMiniTitle, tvMiniSub;
    private static final int REQ_OPEN_SAF_DOC = 4092;
    private static final int TAB_HOME = 0;
    private static final int TAB_CLEAN = 1;
    private static final int TAB_STORAGE = 2;
    private static final int TAB_FOLDER = 3;
    private static final int TAB_APPS = 4;
    private static final int TAB_TRASH = 5;
    private static final int TAB_CLEAN_REVIEW = 6;
    private static final int TAB_SETTINGS = 7;
    private static final int TAB_APPEARANCE = 8;
    private static final int TAB_DEST_PICKER = 9;
    private int activeTab = TAB_HOME;
    private int folderReturnTab = TAB_HOME;
    private int appsReturnTab = TAB_HOME;
    private int trashReturnTab = TAB_HOME;
    private int cleanReviewReturnTab = TAB_CLEAN;
    private int appearanceReturnTab = TAB_HOME;
    private int destPickerReturnTab = TAB_HOME;
    private boolean homeDirty = false;
    private boolean cleanDirty = false;
    private final android.view.animation.DecelerateInterpolator paneDecel =
            new android.view.animation.DecelerateInterpolator(1.8f);
    private EditText etSearch;
    private View btnSearchClear, searchEmptyState, searchResultsState, lblRecentSearches;
    private LinearLayout searchRecentList, searchShortcutChips, searchFilterChips;
    private TextView tvSearchSummary, tvSearchTiming;
    private ListView lvSearch;
    private FileListAdapter searchAdapter;
    private List<FileItem> allSearchResults = new ArrayList<>();
    private int activeSearchFilter = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            setTheme(R.style.Theme_Filey);
        }
        super.onCreate(savedInstanceState);
        if (!PermissionHelper.hasFullStorageAccess(this)) {
            startActivity(new Intent(this, PermissionActivity.class));
            finish();
            return;
        }
        ThemeHelper.enableEdgeToEdge(this);
        setContentView(R.layout.activity_main);
        View windowRoot = findViewById(R.id.main_window_root);
        if (windowRoot instanceof ViewGroup) {
            final ViewGroup vg = (ViewGroup) windowRoot;
            vg.setOnApplyWindowInsetsListener((v, insets) -> {
                for (int i = 0; i < vg.getChildCount(); i++) {
                    vg.getChildAt(i).dispatchApplyWindowInsets(insets);
                }
                return insets;
            });
        }
        View contentHost = findViewById(R.id.main_content_insets_host);
        if (contentHost != null) {
            final int[] cachedInsets = new int[4];
            contentHost.setOnApplyWindowInsetsListener((v, insets) -> {
                int l, t, r, b;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    android.graphics.Insets bars = insets.getInsetsIgnoringVisibility(
                            android.view.WindowInsets.Type.statusBars()
                            | android.view.WindowInsets.Type.navigationBars()
                            | android.view.WindowInsets.Type.displayCutout());
                    l = bars.left;
                    t = bars.top;
                    r = bars.right;
                    b = bars.bottom;
                } else {
                    l = insets.getSystemWindowInsetLeft();
                    t = insets.getSystemWindowInsetTop();
                    r = insets.getSystemWindowInsetRight();
                    b = insets.getSystemWindowInsetBottom();
                    if (t > 0) cachedInsets[1] = t; else t = cachedInsets[1];
                    if (b > 0) cachedInsets[3] = b; else b = cachedInsets[3];
                    if (l > 0) cachedInsets[0] = l; else l = cachedInsets[0];
                    if (r > 0) cachedInsets[2] = r; else r = cachedInsets[2];
                }
                if (v.getPaddingLeft() != l || v.getPaddingTop() != t
                        || v.getPaddingRight() != r || v.getPaddingBottom() != b) {
                    v.setPadding(l, t, r, b);
                }
                return insets;
            });
            contentHost.requestApplyInsets();
        }
        bindViews();
        setupSearch();
        // Hydrate cached sizes & recent strip immediately on Frame 0 (zero layout jump)
        try {
            CategoryStats cachedS = StorageEngine.getCachedCategoryStats();
            if (cachedS != null) renderCategorySizes(cachedS);
            List<FileItem> cachedR = StorageEngine.getCachedRecentFiles();
            if (cachedR != null && !cachedR.isEmpty()) renderRecentCards(cachedR);
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (heroRecentCarousel == null) return;
        int curAccent = AccentPalette.getAccentColor(this);
        if (curAccent != lastAppliedAccent) {
            lastAppliedAccent = curAccent;
            applyFlagshipAccentsAndBadges();
        }
        updateSafeFolderVisibility();
        if (activeTab == TAB_CLEAN && cleanPane != null) cleanPane.onHostResume();
        else if (activeTab == TAB_STORAGE && storagePane != null) storagePane.onHostResume();
        else if (activeTab == TAB_FOLDER && folderPane != null) folderPane.onHostResume();
        else if (activeTab == TAB_APPS && appsPane != null) appsPane.onHostResume();
        if (reopenDrawerOnResume) {
            reopenDrawerOnResume = false;
            if (!drawerOpen) openDrawerInstant();
        }
        // Always refresh Recent row immediately (non-blocking ~20ms fast lane) & observe live MediaStore changes
        refreshRecentsFast();
        registerRecentMediaObserver();

        // Defer heavier IO/DB/stats refresh until after the Activity return transition completes
        if (pendingResumeWork != null) main.removeCallbacks(pendingResumeWork);
        final boolean firstLoad = (lastDashboardRefreshMs == 0L);
        pendingResumeWork = () -> {
            if (isFinishing() || isDestroyed()) return;
            long now = System.currentTimeMillis();
            if (now - lastIndexSyncMs > 90_000L) {
                lastIndexSyncMs = now;
                FileIndexDb.get(this).syncAsync();
            }
            if (lastDashboardRefreshMs == 0L || StorageEngine.getCachedCategoryStats() == null) {
                lastDashboardRefreshMs = now;
                refreshDashboard();
            } else if (now - lastDashboardRefreshMs > 45_000L) {
                lastDashboardRefreshMs = now;
                io.execute(() -> {
                    if (!StorageEngine.isStatsCacheFresh(this)) {
                        main.post(() -> {
                            if (!isFinishing() && !isDestroyed()) refreshDashboard();
                        });
                    }
                });
            }
        };
        main.postDelayed(pendingResumeWork, firstLoad ? 0L : 240L);
    }

    @Override
    protected void onPause() {
        unregisterRecentMediaObserver();
        main.removeCallbacks(debouncedRecentRefresh);
        if (pendingResumeWork != null) main.removeCallbacks(pendingResumeWork);
        if (folderPane != null) folderPane.onHostPause();
        if (mediaOverlay != null && mediaOverlay.isShowing()) mediaOverlay.onHostPause();
        super.onPause();
    }

    private void bindViews() {
        recentHeader = findViewById(R.id.recent_section_header);
        heroRecentCarousel = findViewById(R.id.hero_recent_carousel);
        audioMiniPlayer = findViewById(R.id.audio_mini_player);
        miniArtBox = findViewById(R.id.mini_art_box);
        ivMiniArt = findViewById(R.id.iv_mini_art);
        tvMiniTitle = findViewById(R.id.tv_mini_title);
        tvMiniSub = findViewById(R.id.tv_mini_sub);
        btnMiniPlayWrap = findViewById(R.id.btn_mini_play_wrap);
        btnMiniPlay = findViewById(R.id.btn_mini_play);
        btnMiniNext = findViewById(R.id.btn_mini_next);
        miniProgressTrack = findViewById(R.id.mini_progress_track);
        miniProgressFill = findViewById(R.id.mini_progress_fill);
        View btnMiniClose = findViewById(R.id.btn_mini_close);
        if (audioMiniPlayer != null) {
            final int miniRadius = ThemeHelper.dp(this, 18f);
            audioMiniPlayer.setClipToOutline(true);
            audioMiniPlayer.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), miniRadius);
                }
            });
            audioMiniPlayer.setOnClickListener(v -> {
                if (mediaOverlay != null && mediaOverlay.isMinimized()) {
                    showViewerOverlayView(mediaOverlay.getView());
                    mediaOverlay.expandFromMiniPlayer();
                }
            });
        }
        if (miniArtBox != null) {
            final int artRadius = ThemeHelper.dp(this, 11f);
            miniArtBox.setClipToOutline(true);
            miniArtBox.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), artRadius);
                }
            });
        }
        View miniPlayClick = btnMiniPlayWrap != null ? btnMiniPlayWrap : btnMiniPlay;
        if (miniPlayClick != null) {
            ThemeHelper.applyPressScale(miniPlayClick);
            miniPlayClick.setOnClickListener(v -> {
                if (mediaOverlay != null) mediaOverlay.togglePlayPauseFromMini();
            });
        }
        if (btnMiniNext != null) {
            ThemeHelper.applyPressScale(btnMiniNext);
            btnMiniNext.setOnClickListener(v -> {
                if (mediaOverlay != null) mediaOverlay.nextTrackFromMini();
            });
        }
        if (btnMiniClose != null) {
            ThemeHelper.applyPressScale(btnMiniClose);
            btnMiniClose.setOnClickListener(v -> {
                if (mediaOverlay != null) mediaOverlay.stopFromMiniPlayer();
            });
        }

        tvDlSize = findViewById(R.id.tv_cat_downloads_size);
        tvImgSize = findViewById(R.id.tv_cat_images_size);
        tvVidSize = findViewById(R.id.tv_cat_videos_size);
        tvAudSize = findViewById(R.id.tv_cat_audio_size);
        tvDocSize = findViewById(R.id.tv_cat_documents_size);
        tvAppSize = findViewById(R.id.tv_cat_apps_size);

        cardSafeFolder = findViewById(R.id.card_col_safe_folder);
        pbInternalTrack = findViewById(R.id.pb_internal_track);
        pbInternalFill = findViewById(R.id.pb_internal_fill);
        tvInternalFree = findViewById(R.id.tv_storage_internal_free);
        tvOtherTitle = findViewById(R.id.tv_storage_other_title);
        tvOtherSub = findViewById(R.id.tv_storage_other_sub);
        ivOtherStorage = findViewById(R.id.iv_storage_other);
        tvDrawerStorageSub = findViewById(R.id.tv_drawer_storage_sub);

        drawerScrim = findViewById(R.id.drawer_scrim);
        drawerPanel = findViewById(R.id.drawer_panel);
        searchOverlay = findViewById(R.id.search_overlay);

        // Top search pill
        View searchPill = findViewById(R.id.bar_search_pill);
        findViewById(R.id.btn_drawer_menu).setOnClickListener(v -> openDrawer());
        searchPill.setOnClickListener(v -> openSearchOverlay());
        ThemeHelper.applyPressScale(searchPill);

        // Recent "See all"
        findViewById(R.id.btn_recent_see_all).setOnClickListener(v ->
                openCategory(StorageEngine.CAT_IMAGES, "Recent media"));

        // Categories (2x3) with tactile press scale
        wireCard(R.id.card_cat_downloads, () -> openCategory(StorageEngine.CAT_DOWNLOADS, "Downloads"));
        wireCard(R.id.card_cat_images, () -> openCategory(StorageEngine.CAT_IMAGES, "Images"));
        wireCard(R.id.card_cat_videos, () -> openCategory(StorageEngine.CAT_VIDEOS, "Videos"));
        wireCard(R.id.card_cat_audio, () -> openCategory(StorageEngine.CAT_AUDIO, "Audio"));
        wireCard(R.id.card_cat_documents, () -> openCategory(StorageEngine.CAT_DOCUMENTS, "Documents"));
        wireCard(R.id.card_cat_apps, () -> openAppsInWindow(TAB_HOME));

        // Collections
        wireCard(R.id.card_col_starred, () -> openFavoritesInWindow("Starred"));
        wireCard(R.id.card_col_safe_folder, this::openSafeFolder);
        findViewById(R.id.btn_collections_more).setOnClickListener(this::showCollectionsMenu);

        // All storage
        wireCard(R.id.card_storage_internal, () -> {
            File ext = Environment.getExternalStorageDirectory();
            if (ext != null) openFolder(ext.getAbsolutePath(), "Internal storage");
        });
        wireCard(R.id.card_storage_other, this::openOtherStorage);

        inWindowHost = findViewById(R.id.in_window_host);
        imageOverlayHost = findViewById(R.id.image_overlay_host);
        if (imageOverlayHost != null) {
            imageOverlayHost.setOnApplyWindowInsetsListener((v, insets) -> {
                for (int i = 0; i < imageOverlayHost.getChildCount(); i++) {
                    imageOverlayHost.getChildAt(i).dispatchApplyWindowInsets(insets);
                }
                return insets;
            });
        }


        // Drawer bindings
        drawerScrim.setOnClickListener(v -> closeDrawer());
        findViewById(R.id.drawer_item_clean).setOnClickListener(v -> { closeDrawer(); openInWindowTab(TAB_CLEAN); });
        findViewById(R.id.drawer_item_safe).setOnClickListener(v -> launchFromDrawer(VaultActivity.class));
        findViewById(R.id.drawer_item_trash).setOnClickListener(v -> { closeDrawer(); openTrashInWindow(TAB_HOME); });
        findViewById(R.id.drawer_item_appearance).setOnClickListener(v -> {
            closeDrawer();
            openAppearanceInWindow(TAB_HOME);
        });
        findViewById(R.id.drawer_item_settings).setOnClickListener(v -> {
            closeDrawer();
            openSettingsInWindow();
        });
    }

    private void wireCard(int id, Runnable action) {
        View v = findViewById(id);
        if (v == null) return;
        v.setOnClickListener(view -> action.run());
    }

    /**
     * Applies soft-tinted squircle Lucide badges and live Theme Studio accent harmony
     * across Home cards, floating dock, inline storage bar, and drawer.
     */
    private void applyFlagshipAccentsAndBadges() {
        int accent = AccentPalette.getAccentColor(this);

        // Categories — refined earth-tone category palette
        ThemeHelper.tintBadge(findViewById(R.id.badge_cat_downloads), findViewById(R.id.iv_cat_downloads), getColor(R.color.cat_downloads), this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_cat_images), findViewById(R.id.iv_cat_images), getColor(R.color.cat_images), this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_cat_videos), findViewById(R.id.iv_cat_videos), getColor(R.color.cat_videos), this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_cat_audio), findViewById(R.id.iv_cat_audio), getColor(R.color.cat_audio), this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_cat_documents), findViewById(R.id.iv_cat_documents), getColor(R.color.cat_documents), this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_cat_apps), findViewById(R.id.iv_cat_apps), accent, this);

        // Collections — synced to active Theme Studio accent
        ThemeHelper.tintBadge(findViewById(R.id.badge_col_starred), findViewById(R.id.iv_col_starred), accent, this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_col_safe), findViewById(R.id.iv_col_safe), accent, this);

        // All storage
        ThemeHelper.tintBadge(findViewById(R.id.badge_storage_internal), findViewById(R.id.iv_storage_internal), accent, this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_storage_other), ivOtherStorage, getColor(R.color.kosh_slate), this);

        // Inline storage fill bar accent
        GradientDrawable fillGd = new GradientDrawable();
        fillGd.setCornerRadius(ThemeHelper.dp(this, 4f));
        fillGd.setColor(accent);
        pbInternalFill.setBackground(fillGd);

        // Floating dock Clean pill highlight synced with active accent

        // Drawer badges
        ThemeHelper.tintBadge(findViewById(R.id.badge_drawer_clean), findViewById(R.id.iv_drawer_clean), getColor(R.color.kosh_sage), this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_drawer_safe), findViewById(R.id.iv_drawer_safe), accent, this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_drawer_trash), findViewById(R.id.iv_drawer_trash), getColor(R.color.kosh_brick), this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_drawer_appearance), findViewById(R.id.iv_drawer_appearance), accent, this);
        ThemeHelper.tintBadge(findViewById(R.id.badge_drawer_settings), findViewById(R.id.iv_drawer_settings), getColor(R.color.text_secondary), this);
    }

    private void openSafeFolder() {
        startActivity(new Intent(this, VaultActivity.class));
        if (!MotionSpec.isReducedMotion(this)) {
            overridePendingTransition(R.anim.vault_enter, R.anim.viewer_stay);
        }
    }

    private void launchFromDrawer(Class<?> target) {
        reopenDrawerOnResume = true;
        startActivity(new Intent(this, target));
        if (target == VaultActivity.class && !MotionSpec.isReducedMotion(this)) {
            overridePendingTransition(R.anim.vault_enter, R.anim.viewer_stay);
        }
    }

    private void openDrawerInstant() {
        drawerOpen = true;
        drawerScrim.setVisibility(View.VISIBLE);
        drawerScrim.setAlpha(1f);
        drawerPanel.setVisibility(View.VISIBLE);
        drawerPanel.setTranslationX(0f);
    }

    private void showCollectionsMenu(View anchor) {
        boolean hidden = AppPrefs.isSafeFolderHidden(this);
        int accent = AccentPalette.getAccentColor(this);
        int brass = getColor(R.color.kosh_brass);
        List<FileActionMenuHelper.SheetAction> actions = new ArrayList<>();
        actions.add(new FileActionMenuHelper.SheetAction(
                hidden ? R.drawable.ic_kosh_eye : R.drawable.ic_kosh_eye_off,
                hidden ? "Show Safe folder" : "Hide Safe folder",
                accent, false, () -> {
                    AppPrefs.setSafeFolderHidden(this, !hidden);
                    updateSafeFolderVisibility();
                }));
        actions.add(new FileActionMenuHelper.SheetAction(
                R.drawable.ic_kosh_star, "Open Starred", brass, false,
                () -> openCategory(FolderActivity.CAT_FAVORITES, getString(R.string.cat_favorites))));
        if (!hidden) {
            actions.add(new FileActionMenuHelper.SheetAction(
                    R.drawable.ic_kosh_shield, "Open Safe folder", accent, false,
                    this::openSafeFolder));
        }
        FileActionMenuHelper.showCustomTwoColumnMenu(
                this, null, R.drawable.ic_kosh_shield, accent,
                "Collections", "Starred & Safe folder", actions, null);
    }

    private void updateSafeFolderVisibility() {
        boolean hidden = AppPrefs.isSafeFolderHidden(this);
        cardSafeFolder.setVisibility(hidden ? View.GONE : View.VISIBLE);
    }

    private void openOtherStorage() {
        if (removableVolume != null) {
            openFolder(removableVolume.rootPath, removableVolume.name);
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_OPEN_SAF_DOC);
        } catch (Throwable t) {
            Toast.makeText(this, "No external or cloud provider available", Toast.LENGTH_SHORT).show();
        }
    }

    // ==================== DASHBOARD DATA (0ms CACHED + STAGED REFRESH) ====================

    private void refreshRecentsFast() {
        if (isFinishing() || isDestroyed()) return;
        recentIo.execute(() -> {
            List<FileItem> recents = StorageEngine.loadRecentFiles(this, 16);
            main.post(() -> {
                if (!isFinishing() && !isDestroyed()) renderRecentCards(recents);
            });
        });
    }

    private void registerRecentMediaObserver() {
        if (recentMediaObserver != null) return;
        try {
            recentMediaObserver = new ContentObserver(main) {
                @Override
                public void onChange(boolean selfChange) {
                    onChange(selfChange, null);
                }

                @Override
                public void onChange(boolean selfChange, Uri uri) {
                    main.removeCallbacks(debouncedRecentRefresh);
                    main.postDelayed(debouncedRecentRefresh, 250L);
                }
            };
            getContentResolver().registerContentObserver(
                    MediaStore.Files.getContentUri("external"), true, recentMediaObserver);
        } catch (Throwable ignored) {
            recentMediaObserver = null;
        }
    }

    private void unregisterRecentMediaObserver() {
        if (recentMediaObserver == null) return;
        try {
            getContentResolver().unregisterContentObserver(recentMediaObserver);
        } catch (Throwable ignored) {}
        recentMediaObserver = null;
    }

    private void refreshDashboard() {
        CategoryStats cachedS = StorageEngine.getCachedCategoryStats();
        if (cachedS != null) renderCategorySizes(cachedS);
        List<FileItem> cachedR = StorageEngine.getCachedRecentFiles();
        if (cachedR != null && !cachedR.isEmpty()) renderRecentCards(cachedR);

        // Fast-lane recent files refresh: never waits behind category scan or CleanEngine prewarm
        recentIo.execute(() -> {
            List<FileItem> recents = StorageEngine.loadRecentFiles(this, 16);
            main.post(() -> {
                if (!isFinishing() && !isDestroyed()) renderRecentCards(recents);
            });
        });

        io.execute(() -> {
            List<StorageVolumeInfo> vols = StorageEngine.getStorageVolumes(this);
            main.post(() -> {
                if (!isFinishing() && !isDestroyed()) renderStorage(vols);
            });

            boolean needStats = !StorageEngine.isStatsCacheFresh(this);
            final CategoryStats stats = needStats ? StorageEngine.loadCategoryStats(this) : null;
            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (stats != null) renderCategorySizes(stats);
                if (!cleanPrewarmed && CleanEngine.getCachedReport() == null) {
                    cleanPrewarmed = true;
                    main.postDelayed(() -> {
                        if (!isFinishing() && !isDestroyed() && CleanEngine.getCachedReport() == null) {
                            bgIo.execute(() -> {
                                try { CleanEngine.prewarm(getApplicationContext()); } catch (Throwable ignored) {}
                            });
                        }
                    }, 1500L);
                }
            });
        });
    }

    private void renderStorage(List<StorageVolumeInfo> vols) {
        removableVolume = null;
        if (vols != null && !vols.isEmpty()) {
            StorageVolumeInfo internal = vols.get(0);
            String freeStr = FormatUtils.formatSize(internal.freeBytes) + " free";
            tvInternalFree.setText(freeStr);
            tvDrawerStorageSub.setText(FormatUtils.formatSize(internal.usedBytes)
                    + " used \u00B7 " + freeStr);

            final float usedRatio = internal.totalBytes > 0L
                    ? Math.max(0.04f, Math.min(1f, (float) internal.usedBytes / (float) internal.totalBytes))
                    : 0f;
            pbInternalTrack.post(() -> {
                int trackW = pbInternalTrack.getWidth();
                if (trackW > 0) {
                    int targetW = Math.max(ThemeHelper.dp(this, 6f), Math.round(trackW * usedRatio));
                    if (targetW != lastInternalBarW) {
                        lastInternalBarW = targetW;
                        ViewGroup.LayoutParams lp = pbInternalFill.getLayoutParams();
                        lp.width = targetW;
                        pbInternalFill.setLayoutParams(lp);
                    }
                }
            });

            for (int i = 1; i < vols.size(); i++) {
                if (vols.get(i).isRemovable) {
                    removableVolume = vols.get(i);
                    break;
                }
            }
        }
        if (removableVolume != null) {
            ivOtherStorage.setImageResource(R.drawable.ic_kosh_drive);
            tvOtherTitle.setText(removableVolume.name);
            tvOtherSub.setVisibility(View.VISIBLE);
            tvOtherSub.setText(FormatUtils.formatSize(removableVolume.freeBytes) + " free");
        } else {
            ivOtherStorage.setImageResource(R.drawable.ic_kosh_cloud);
            tvOtherTitle.setText("Other storage");
            tvOtherSub.setText("");
            tvOtherSub.setVisibility(View.GONE);
        }
    }

    private void renderCategorySizes(CategoryStats s) {
        if (s == null) return;
        String sig = s.downloadsBytes + "|" + s.imagesBytes + "|" + s.videosBytes
                + "|" + s.audioBytes + "|" + s.documentsBytes + "|" + s.appsBytes;
        if (sig.equals(lastStatsSig)) return;
        lastStatsSig = sig;
        tvDlSize.setText(FormatUtils.formatSize(s.downloadsBytes));
        tvImgSize.setText(FormatUtils.formatSize(s.imagesBytes));
        tvVidSize.setText(FormatUtils.formatSize(s.videosBytes));
        tvAudSize.setText(FormatUtils.formatSize(s.audioBytes));
        tvDocSize.setText(FormatUtils.formatSize(s.documentsBytes));
        tvAppSize.setText(FormatUtils.formatSize(s.appsBytes));
    }

    private void renderRecentCards(List<FileItem> recents) {
        if (heroRecentCarousel == null) return;
        if (recents == null || recents.isEmpty()) {
            lastRecentSig = "";
            heroRecentCarousel.removeAllViews();
            recentHeader.setVisibility(View.GONE);
            heroRecentCarousel.setVisibility(View.GONE);
            return;
        }
        StringBuilder sig = new StringBuilder(recents.size() * 32);
        for (FileItem fi : recents) {
            if (fi != null) sig.append(fi.path).append('|').append(fi.lastModified).append(';');
        }
        String newSig = sig.toString();
        if (newSig.equals(lastRecentSig) && heroRecentCarousel.getChildCount() > 0) {
            recentHeader.setVisibility(View.VISIBLE);
            heroRecentCarousel.setVisibility(View.VISIBLE);
            return;
        }
        lastRecentSig = newSig;
        heroRecentCarousel.removeAllViews();
        recentHeader.setVisibility(View.VISIBLE);
        heroRecentCarousel.setVisibility(View.VISIBLE);

        final int radius = ThemeHelper.dp(this, 24f);

        for (int i = 0; i < recents.size(); i++) {
            final FileItem item = recents.get(i);
            HeroCarouselView.MaskCardLayout card = new HeroCarouselView.MaskCardLayout(this, radius);
            card.setBackgroundColor(getColor(R.color.bg_card));

            ImageView ivThumb = new ImageView(this);
            ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(ivThumb, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

            ImageView ivFallback = new ImageView(this);
            int fbSz = ThemeHelper.dp(this, 34f);
            ivFallback.setImageResource(iconForItem(item));
            ivFallback.setColorFilter(getColor(R.color.text_secondary));
            card.addView(ivFallback, new FrameLayout.LayoutParams(fbSz, fbSz, Gravity.CENTER));

            if (ThumbnailLoader.supportsThumbnail(item.path, item.mimeType)) {
                if (i < 4) {
                    ThumbnailLoader.load(item.path, item.mimeType, ivThumb, ivFallback);
                } else {
                    ivThumb.setVisibility(View.GONE);
                    ivFallback.setVisibility(View.VISIBLE);
                    card.setLazyBindAction(() -> ThumbnailLoader.load(item.path, item.mimeType, ivThumb, ivFallback));
                }
            } else {
                ivThumb.setVisibility(View.GONE);
                ivFallback.setVisibility(View.VISIBLE);
            }

            // Bottom gradient scrim
            View scrim = new View(this);
            scrim.setBackgroundResource(R.drawable.bg_gf_scrim_bottom);
            card.addView(scrim, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, ThemeHelper.dp(this, 80f), Gravity.BOTTOM));

            // Video play badge
            if (item.isVideo()) {
                int playBoxSz = ThemeHelper.dp(this, 36f);
                FrameLayout playBox = new FrameLayout(this);
                playBox.setBackgroundResource(R.drawable.bg_gf_play_circle);
                ImageView ivPlay = new ImageView(this);
                ivPlay.setImageResource(R.drawable.ic_kosh_play);
                ivPlay.setColorFilter(Color.parseColor("#131514"));
                int pIco = ThemeHelper.dp(this, 15f);
                playBox.addView(ivPlay, new FrameLayout.LayoutParams(pIco, pIco, Gravity.CENTER));
                card.addView(playBox, new FrameLayout.LayoutParams(playBoxSz, playBoxSz, Gravity.CENTER));
            }

            // Top-right 3-dot circular dark scrim button
            int menuSz = ThemeHelper.dp(this, 30f);
            FrameLayout btnMore = new FrameLayout(this);
            btnMore.setBackgroundResource(R.drawable.bg_gf_circle_dark);
            ImageView ivMore = new ImageView(this);
            ivMore.setImageResource(R.drawable.ic_kosh_dots_v);
            ivMore.setColorFilter(Color.WHITE);
            int mIco = ThemeHelper.dp(this, 15f);
            btnMore.addView(ivMore, new FrameLayout.LayoutParams(mIco, mIco, Gravity.CENTER));
            FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(menuSz, menuSz, Gravity.TOP | Gravity.END);
            mlp.topMargin = ThemeHelper.dp(this, 10f);
            mlp.rightMargin = ThemeHelper.dp(this, 10f);
            btnMore.setOnClickListener(v -> FileActionMenuHelper.showForQuickItem(MainActivity.this, item, () -> {
                markDataMutated();
                refreshDashboard();
            }, (oldFile, newFile) -> {
                markDataMutatedKeepCleanCache();
                refreshRecentsFast();
            }));
            card.addView(btnMore, mlp);

            // Bottom text stack: filename + parent folder (fades in smoothly when card becomes Hero)
            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);
            int padH = ThemeHelper.dp(this, 12f);
            int padB = ThemeHelper.dp(this, 11f);
            textCol.setPadding(padH, 0, padH, padB);

            TextView tvName = new TextView(this);
            tvName.setText(item.name);
            tvName.setTextColor(Color.WHITE);
            tvName.setTextSize(13f);
            tvName.setTypeface(null, Typeface.BOLD);
            tvName.setSingleLine(true);
            tvName.setEllipsize(TextUtils.TruncateAt.END);

            File parent = new File(item.path).getParentFile();
            TextView tvFolder = new TextView(this);
            tvFolder.setText(parent != null ? parent.getName() : "Storage");
            tvFolder.setTextColor(Color.parseColor("#D8DCD9"));
            tvFolder.setTextSize(11.5f);
            tvFolder.setSingleLine(true);
            tvFolder.setEllipsize(TextUtils.TruncateAt.END);

            textCol.addView(tvName);
            textCol.addView(tvFolder);
            card.addView(textCol, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

            card.setMorphTargets(ivThumb, btnMore, textCol, null);
            card.setOnClickListener(v -> FileRouter.open(MainActivity.this, item, recents));
            heroRecentCarousel.addView(card);
        }
        heroRecentCarousel.resetScroll();
    }

    private int iconForItem(FileItem item) {
        if (item.isImage()) return R.drawable.ic_kosh_image;
        if (item.isVideo()) return R.drawable.ic_kosh_film;
        if (item.isAudio()) return R.drawable.ic_kosh_music;
        return R.drawable.ic_kosh_file;
    }

    // ==================== SLIDE-IN DRAWER ====================

    private void openDrawer() {
        if (drawerOpen) return;
        drawerOpen = true;
        drawerScrim.animate().cancel();
        drawerScrim.setVisibility(View.VISIBLE);
        drawerScrim.setAlpha(0f);
        drawerScrim.animate()
                .alpha(1f)
                .setDuration(MotionSpec.DUR_MEDIUM)
                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                .setListener(null)
                .start();

        drawerPanel.animate().cancel();
        drawerPanel.setVisibility(View.VISIBLE);
        float startX = -ThemeHelper.dp(this, 298f);
        drawerPanel.setTranslationX(startX);
        drawerPanel.animate()
                .translationX(0f)
                .setDuration(MotionSpec.DUR_MEDIUM)
                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                .setListener(null)
                .start();
    }

    private void closeDrawer() {
        if (!drawerOpen) return;
        drawerOpen = false;
        drawerScrim.animate().cancel();
        drawerScrim.animate()
                .alpha(0f)
                .setDuration(MotionSpec.DUR_EXIT)
                .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                .withEndAction(() -> drawerScrim.setVisibility(View.GONE))
                .start();
        float endX = -ThemeHelper.dp(this, 298f);
        drawerPanel.animate().cancel();
        drawerPanel.animate()
                .translationX(endX)
                .setDuration(MotionSpec.DUR_EXIT)
                .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                .withEndAction(() -> drawerPanel.setVisibility(View.GONE))
                .start();
    }

    // ==================== INSTANT FTS4 SEARCH OVERLAY ====================

    private void openSearchOverlay() {
        MotionSpec.slideInFromBottom(searchOverlay, 18f, MotionSpec.DUR_SHORT);
        etSearch.requestFocus();
        showKeyboard(etSearch);
        renderSearchEmptyContent();
    }

    private void closeSearchOverlay() {
        hideKeyboard(etSearch);
        etSearch.setText("");
        MotionSpec.slideOutToBottom(searchOverlay, 14f, 160L);
    }

    private void setupSearch() {
        etSearch = findViewById(R.id.et_home_search);
        btnSearchClear = findViewById(R.id.btn_home_search_clear);
        searchEmptyState = findViewById(R.id.search_empty_state);
        searchResultsState = findViewById(R.id.search_results_state);
        lblRecentSearches = findViewById(R.id.row_recent_searches_header);
        View btnClearRecent = findViewById(R.id.btn_clear_recent_searches);
        if (btnClearRecent != null) {
            btnClearRecent.setOnClickListener(v -> {
                AppPrefs.clearRecentSearches(MainActivity.this);
                renderSearchEmptyContent();
            });
        }
        searchRecentList = findViewById(R.id.search_recent_list);
        searchShortcutChips = findViewById(R.id.search_shortcut_chips);
        searchFilterChips = findViewById(R.id.search_filter_chips);
        tvSearchSummary = findViewById(R.id.tv_search_summary);
        tvSearchTiming = findViewById(R.id.tv_search_timing);
        lvSearch = findViewById(R.id.lv_home_search_results);

        findViewById(R.id.btn_search_back).setOnClickListener(v -> closeSearchOverlay());
        btnSearchClear.setOnClickListener(v -> etSearch.setText(""));

        searchAdapter = new FileListAdapter(this);
        searchAdapter.setOnMoreClickListener(item -> FileActionMenuHelper.showForQuickItem(MainActivity.this, item, () -> {
            boolean gone = item != null && item.path != null && !new File(item.path).exists();
            if (gone) {
                for (int i = allSearchResults.size() - 1; i >= 0; i--) {
                    FileItem fi = allSearchResults.get(i);
                    if (fi != null && item.path.equals(fi.path)) allSearchResults.remove(i);
                }
                applySearchFilter(-1L);
                markDataMutatedKeepCleanCache();
            } else {
                markDataMutated();
                String curQ = etSearch != null ? etSearch.getText().toString().trim() : "";
                if (!curQ.isEmpty()) {
                    etSearch.setText(curQ);
                    etSearch.setSelection(curQ.length());
                }
            }
        }, (oldFile, newFile) -> {
            String oldP = oldFile.getAbsolutePath();
            boolean isDir = newFile.isDirectory();
            String mime = isDir ? "inode/directory" : FormatUtils.guessMimeType(newFile.getName());
            for (int i = 0; i < allSearchResults.size(); i++) {
                FileItem fi = allSearchResults.get(i);
                if (fi != null && oldP.equals(fi.path)) {
                    allSearchResults.set(i, new FileItem(newFile.getName(), newFile.getAbsolutePath(),
                            isDir ? fi.size : newFile.length(), newFile.lastModified(), isDir, mime, fi.childCount));
                }
            }
            applySearchFilter(-1L);
            markDataMutatedKeepCleanCache();
        }));
        lvSearch.setAdapter(searchAdapter);
        lvSearch.setOnScrollListener(ThumbnailLoader.createScrollFlingListener());
        lvSearch.setOnItemClickListener((parent, view, pos, id) -> {
            FileItem item = searchAdapter.getFileItemAt(pos);
            if (item == null) return;
            String q = etSearch.getText().toString().trim();
            if (!q.isEmpty()) AppPrefs.pushRecentSearch(MainActivity.this, q);
            if (item.isDirectory) openFolder(item.path, item.name);
            else FileRouter.open(MainActivity.this, item, allSearchResults);
        });

        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                String q = etSearch.getText().toString().trim();
                if (!q.isEmpty()) AppPrefs.pushRecentSearch(MainActivity.this, q);
                hideKeyboard(etSearch);
                return true;
            }
            return false;
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                String q = s.toString().trim();
                btnSearchClear.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                if (pendingSearch != null) main.removeCallbacks(pendingSearch);
                final int seq = searchSeq.incrementAndGet();
                if (q.isEmpty()) {
                    searchEmptyState.setVisibility(View.VISIBLE);
                    searchResultsState.setVisibility(View.GONE);
                    renderSearchEmptyContent();
                    return;
                }
                searchEmptyState.setVisibility(View.GONE);
                searchResultsState.setVisibility(View.VISIBLE);
                pendingSearch = () -> io.execute(() -> {
                    FileIndexDb index = FileIndexDb.get(MainActivity.this);
                    FileIndexDb.SearchResult sr = index.search(q, null, 200);
                    final List<FileItem> res;
                    final long elapsedMs;
                    if (sr.fromIndex) {
                        res = sr.items;
                        elapsedMs = sr.elapsedMs;
                    } else {
                        index.syncAsync();
                        long t0 = System.nanoTime();
                        res = StorageEngine.searchFiles(MainActivity.this, q, null, 200);
                        elapsedMs = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);
                    }
                    main.post(() -> {
                        if (seq != searchSeq.get() || isFinishing()) return;
                        allSearchResults = res;
                        activeSearchFilter = 0;
                        renderSearchFilterChips();
                        applySearchFilter(elapsedMs);
                    });
                });
                main.postDelayed(pendingSearch, 70L);
            }
        });
    }

    private void renderSearchEmptyContent() {
        searchShortcutChips.removeAllViews();
        String[][] shortcuts = {
                {"Images", StorageEngine.CAT_IMAGES},
                {"Videos", StorageEngine.CAT_VIDEOS},
                {"Audio", StorageEngine.CAT_AUDIO},
                {"Documents", StorageEngine.CAT_DOCUMENTS},
                {"Downloads", StorageEngine.CAT_DOWNLOADS}
        };
        for (String[] sc : shortcuts) {
            TextView chip = makeChip(sc[0], false);
            chip.setOnClickListener(v -> {
                closeSearchOverlay();
                openCategory(sc[1], sc[0]);
            });
            searchShortcutChips.addView(chip);
        }

        searchRecentList.removeAllViews();
        List<String> recent = AppPrefs.getRecentSearches(this);
        lblRecentSearches.setVisibility(recent.isEmpty() ? View.GONE : View.VISIBLE);
        for (String q : recent) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int pv = ThemeHelper.dp(this, 12f);
            row.setPadding(0, pv, 0, pv);

            ImageView iv = new ImageView(this);
            iv.setImageResource(R.drawable.ic_kosh_clock);
            iv.setColorFilter(getColor(R.color.text_tertiary));
            int ico = ThemeHelper.dp(this, 16f);
            row.addView(iv, new LinearLayout.LayoutParams(ico, ico));

            TextView tv = new TextView(this);
            tv.setText(q);
            tv.setTextColor(getColor(R.color.text_primary));
            tv.setTextSize(14.5f);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = ThemeHelper.dp(this, 14f);
            row.addView(tv, tlp);

            ImageView btnDel = new ImageView(this);
            btnDel.setImageResource(R.drawable.ic_kosh_close);
            btnDel.setColorFilter(getColor(R.color.text_tertiary));
            int delSz = ThemeHelper.dp(this, 30f);
            int delPad = ThemeHelper.dp(this, 7f);
            btnDel.setPadding(delPad, delPad, delPad, delPad);
            btnDel.setOnClickListener(v -> {
                AppPrefs.removeRecentSearch(MainActivity.this, q);
                renderSearchEmptyContent();
            });
            row.addView(btnDel, new LinearLayout.LayoutParams(delSz, delSz));

            row.setOnClickListener(v -> {
                etSearch.setText(q);
                etSearch.setSelection(q.length());
            });
            searchRecentList.addView(row);
        }
    }

    private void renderSearchFilterChips() {
        searchFilterChips.removeAllViews();
        String[] labels = {"All", "Images", "Videos", "Audio", "Documents", "APKs", ">10 MB", ">100 MB", "This week"};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView chip = makeChip(labels[i], activeSearchFilter == idx);
            chip.setOnClickListener(v -> {
                activeSearchFilter = idx;
                renderSearchFilterChips();
                applySearchFilter(-1L);
            });
            searchFilterChips.addView(chip);
        }
    }

    private void applySearchFilter(long elapsedMs) {
        List<FileItem> filtered = new ArrayList<>();
        long weekAgo = System.currentTimeMillis() - 7L * 24L * 3600L * 1000L;
        for (FileItem item : allSearchResults) {
            if (activeSearchFilter == 0) {
                filtered.add(item);
            } else if (activeSearchFilter == 1) {
                if (item.isImage()) filtered.add(item);
            } else if (activeSearchFilter == 2) {
                if (item.isVideo()) filtered.add(item);
            } else if (activeSearchFilter == 3) {
                if (item.isAudio()) filtered.add(item);
            } else if (activeSearchFilter == 4) {
                String n = item.name.toLowerCase(Locale.ROOT);
                if (n.endsWith(".pdf") || n.endsWith(".doc") || n.endsWith(".docx")
                        || n.endsWith(".xls") || n.endsWith(".xlsx") || n.endsWith(".ppt")
                        || n.endsWith(".pptx") || n.endsWith(".txt")) {
                    filtered.add(item);
                }
            } else if (activeSearchFilter == 5) {
                if (!item.isDirectory && item.name != null && item.name.toLowerCase(Locale.ROOT).endsWith(".apk")) filtered.add(item);
            } else if (activeSearchFilter == 6) {
                if (!item.isDirectory && item.size >= 10L * 1024L * 1024L) filtered.add(item);
            } else if (activeSearchFilter == 7) {
                if (!item.isDirectory && item.size >= 100L * 1024L * 1024L) filtered.add(item);
            } else if (activeSearchFilter == 8) {
                if (item.lastModified >= weekAgo) filtered.add(item);
            }
        }
        searchAdapter.setItems(filtered);
        tvSearchSummary.setText(filtered.size() + (filtered.size() == 1 ? " result" : " results"));
        if (elapsedMs >= 0L) {
            tvSearchTiming.setText(elapsedMs + " ms");
        }
    }

    private TextView makeChip(String text, boolean active) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13f);
        if (active) {
            int accent = AccentPalette.getAccentColor(this);
            ThemeHelper.tintAccentPill(tv, accent, this);
            tv.setTextColor(accent);
            tv.setTypeface(null, Typeface.BOLD);
        } else {
            tv.setBackgroundResource(R.drawable.bg_flagship_btn_tonal);
            tv.setTextColor(getColor(R.color.text_primary));
        }
        int ph = ThemeHelper.dp(this, 14f);
        int pv = ThemeHelper.dp(this, 7f);
        tv.setPadding(ph, pv, ph, pv);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = ThemeHelper.dp(this, 8f);
        tv.setLayoutParams(lp);
        return tv;
    }

    // ==================== NAVIGATION HELPERS ====================

    private void markDataMutated() {
        markDataMutated(true);
    }

    private void markDataMutatedKeepCleanCache() {
        markDataMutated(false);
    }

    private void markDataMutated(boolean invalidateCleanCache) {
        homeDirty = true;
        cleanDirty = true;
        StorageEngine.invalidateStatsCache(this);
        if (invalidateCleanCache) {
            CleanEngine.invalidateCache();
        }
        refreshRecentsFast();
    }

    private void prepareInWindowHostVisible() {
        if (inWindowHost == null) return;
        inWindowHost.animate().cancel();
        inWindowHost.setAlpha(1f);
        inWindowHost.setTranslationY(0f);
        inWindowHost.setVisibility(View.VISIBLE);
    }

    private void animatePaneEnter(View paneView) {
        if (paneView == null) return;
        paneView.animate().cancel();
        if (MotionSpec.isReducedMotion(this)) {
            paneView.setAlpha(1f);
            paneView.setTranslationY(0f);
            paneView.setScaleX(1f);
            paneView.setScaleY(1f);
            return;
        }
        paneView.setAlpha(0f);
        paneView.setTranslationY(ThemeHelper.dp(this, 18f));
        paneView.setScaleX(0.985f);
        paneView.setScaleY(0.985f);
        paneView.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(230L)
                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                .setListener(null)
                .start();
    }

    private void ensureFolderPane() {
        if (folderPane == null && inWindowHost != null) {
            folderPane = new FolderPaneController(this, inWindowHost, this::exitFolderPane);
            folderPane.setOnDataMutated(this::markDataMutatedKeepCleanCache);
            inWindowHost.addView(folderPane.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
    }

    private void hideAllInWindowPanes() {
        if (cleanPane != null) cleanPane.getView().setVisibility(View.GONE);
        if (storagePane != null) storagePane.getView().setVisibility(View.GONE);
        if (folderPane != null) { folderPane.onHide(); folderPane.getView().setVisibility(View.GONE); }
        if (appsPane != null) { appsPane.onHide(); appsPane.getView().setVisibility(View.GONE); }
        if (trashPane != null) { trashPane.onHide(); trashPane.getView().setVisibility(View.GONE); }
        if (cleanReviewPane != null) { cleanReviewPane.onHide(); cleanReviewPane.getView().setVisibility(View.GONE); }
        if (settingsPane != null) { settingsPane.onHide(); settingsPane.getView().setVisibility(View.GONE); }
        if (appearancePane != null) { appearancePane.onHide(); appearancePane.getView().setVisibility(View.GONE); }
        if (destPickerPane != null) destPickerPane.getView().setVisibility(View.GONE);
    }

    private void showFolderPaneShell() {
        if (inWindowHost == null) return;
        folderReturnTab = (activeTab == TAB_STORAGE) ? TAB_STORAGE : TAB_HOME;
        activeTab = TAB_FOLDER;
        ensureFolderPane();
        hideAllInWindowPanes();
        prepareInWindowHostVisible();
        if (folderPane != null) {
            folderPane.getView().setVisibility(View.VISIBLE);
            animatePaneEnter(folderPane.getView());
        }
    }

    private void openAppsInWindow(int returnTab) {
        if (inWindowHost == null) return;
        appsReturnTab = returnTab;
        activeTab = TAB_APPS;
        if (appsPane == null) {
            appsPane = new AppsPaneController(this, inWindowHost, this::exitAppsPane);
            appsPane.setOnDataMutated(this::markDataMutated);
            inWindowHost.addView(appsPane.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        hideAllInWindowPanes();
        prepareInWindowHostVisible();
        appsPane.getView().setVisibility(View.VISIBLE);
        animatePaneEnter(appsPane.getView());
        appsPane.onShow();
    }

    private void exitAppsPane() {
        int backTarget = appsReturnTab;
        appsReturnTab = TAB_HOME;
        if (backTarget == TAB_STORAGE) {
            if (appsPane != null) appsPane.onHide();
            openInWindowTab(TAB_STORAGE);
        } else {
            if (appsPane != null) appsPane.onHide();
            closeInWindowTab();
        }
    }

    private void openTrashInWindow(int returnTab) {
        if (inWindowHost == null) return;
        trashReturnTab = returnTab;
        activeTab = TAB_TRASH;
        if (trashPane == null) {
            trashPane = new TrashPaneController(this, inWindowHost, this::exitTrashPane);
            trashPane.setOnDataMutated(this::markDataMutated);
            inWindowHost.addView(trashPane.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        hideAllInWindowPanes();
        prepareInWindowHostVisible();
        trashPane.getView().setVisibility(View.VISIBLE);
        animatePaneEnter(trashPane.getView());
        trashPane.onShow();
    }

    private void exitTrashPane() {
        if (trashPane != null) trashPane.onHide();
        int backTarget = trashReturnTab;
        trashReturnTab = TAB_HOME;
        if (backTarget == TAB_CLEAN) {
            openInWindowTab(TAB_CLEAN);
        } else if (backTarget == TAB_SETTINGS) {
            openSettingsInWindow();
        } else {
            closeInWindowTab();
        }
    }

    private void openCleanReviewInWindow(String type, String title, int returnTab) {
        if (inWindowHost == null) return;
        cleanReviewReturnTab = returnTab;
        activeTab = TAB_CLEAN_REVIEW;
        if (cleanReviewPane == null) {
            cleanReviewPane = new CleanReviewPaneController(this, inWindowHost, this::exitCleanReviewPane);
            cleanReviewPane.setOnDataMutated(this::markDataMutatedKeepCleanCache);
            inWindowHost.addView(cleanReviewPane.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        hideAllInWindowPanes();
        prepareInWindowHostVisible();
        cleanReviewPane.getView().setVisibility(View.VISIBLE);
        animatePaneEnter(cleanReviewPane.getView());
        cleanReviewPane.open(type, title);
    }

    private void exitCleanReviewPane() {
        if (cleanReviewPane != null) cleanReviewPane.onHide();
        int backTarget = cleanReviewReturnTab;
        cleanReviewReturnTab = TAB_CLEAN;
        if (backTarget == TAB_STORAGE) openInWindowTab(TAB_STORAGE);
        else openInWindowTab(TAB_CLEAN);
    }

    private void openSettingsInWindow() {
        if (inWindowHost == null) return;
        activeTab = TAB_SETTINGS;
        if (settingsPane == null) {
            settingsPane = new SettingsPaneController(
                    this, inWindowHost,
                    this::closeInWindowTab,
                    () -> openAppearanceInWindow(TAB_SETTINGS),
                    () -> openTrashInWindow(TAB_SETTINGS));
            inWindowHost.addView(settingsPane.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        hideAllInWindowPanes();
        prepareInWindowHostVisible();
        settingsPane.getView().setVisibility(View.VISIBLE);
        animatePaneEnter(settingsPane.getView());
        settingsPane.onShow();
    }

    private void openAppearanceInWindow(int returnTab) {
        if (inWindowHost == null) return;
        appearanceReturnTab = returnTab;
        activeTab = TAB_APPEARANCE;
        if (appearancePane == null) {
            appearancePane = new AppearancePaneController(this, inWindowHost, this::exitAppearancePane);
            inWindowHost.addView(appearancePane.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        hideAllInWindowPanes();
        prepareInWindowHostVisible();
        appearancePane.getView().setVisibility(View.VISIBLE);
        animatePaneEnter(appearancePane.getView());
        appearancePane.onShow();
    }

    private void exitAppearancePane() {
        if (appearancePane != null) appearancePane.onHide();
        int backTarget = appearanceReturnTab;
        appearanceReturnTab = TAB_HOME;
        if (backTarget == TAB_SETTINGS) openSettingsInWindow();
        else closeInWindowTab();
    }

    @Override
    public void openDestinationPickerInWindow(ArrayList<String> paths, boolean isMove, long totalBytes) {
        if (inWindowHost == null || paths == null || paths.isEmpty()) return;
        destPickerReturnTab = activeTab;
        activeTab = TAB_DEST_PICKER;
        if (destPickerPane == null) {
            destPickerPane = new DestinationPickerPaneController(this, inWindowHost, this::exitDestinationPickerPane);
            destPickerPane.setOnDataMutated(this::markDataMutated);
            inWindowHost.addView(destPickerPane.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        hideAllInWindowPanes();
        prepareInWindowHostVisible();
        destPickerPane.getView().setVisibility(View.VISIBLE);
        animatePaneEnter(destPickerPane.getView());
        destPickerPane.open(paths, isMove, totalBytes);
    }

    private void exitDestinationPickerPane() {
        int backTarget = destPickerReturnTab;
        destPickerReturnTab = TAB_HOME;
        if (backTarget == TAB_FOLDER && folderPane != null) {
            activeTab = TAB_FOLDER;
            hideAllInWindowPanes();
            prepareInWindowHostVisible();
            folderPane.getView().setVisibility(View.VISIBLE);
            folderPane.refreshActiveList();
        } else if (backTarget == TAB_CLEAN) {
            openInWindowTab(TAB_CLEAN);
        } else if (backTarget == TAB_STORAGE) {
            openInWindowTab(TAB_STORAGE);
        } else {
            closeInWindowTab();
        }
    }

    private void exitFolderPane() {
        if (folderPane != null) folderPane.onHide();
        int backTarget = folderReturnTab;
        folderReturnTab = TAB_HOME;
        if (backTarget == TAB_STORAGE) {
            openInWindowTab(TAB_STORAGE);
        } else {
            closeInWindowTab();
        }
    }

    private void openCategory(String category, String title) {
        showFolderPaneShell();
        if (folderPane != null) folderPane.openCategory(category, title);
    }

    private void openFavoritesInWindow(String title) {
        showFolderPaneShell();
        if (folderPane != null) folderPane.openFavorites(title);
    }

    private void openFolder(String path, String title) {
        showFolderPaneShell();
        if (folderPane != null) folderPane.openFolder(path, title);
    }

    private void showKeyboard(View v) {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT);
        } catch (Throwable ignored) {}
    }

    private void hideKeyboard(View v) {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
        } catch (Throwable ignored) {}
    }

    private void openInWindowTab(int tab) {
        if (inWindowHost == null) return;
        if (tab == TAB_HOME) {
            closeInWindowTab();
            return;
        }
        activeTab = tab;
        if (tab == TAB_CLEAN) {
            if (cleanPane == null) {
                cleanPane = new CleanPaneController(
                        this,
                        inWindowHost,
                        this::closeInWindowTab,
                        () -> openInWindowTab(TAB_STORAGE)
                );
                cleanPane.setOnOpenTrash(() -> openTrashInWindow(TAB_CLEAN));
                cleanPane.setOnOpenReview((type, title) -> openCleanReviewInWindow(type, title, TAB_CLEAN));
                cleanPane.setOnDataMutated(this::markDataMutated);
                inWindowHost.addView(cleanPane.getView(), new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            }
            cleanDirty = false;
            hideAllInWindowPanes();
            prepareInWindowHostVisible();
            cleanPane.getView().setVisibility(View.VISIBLE);
            animatePaneEnter(cleanPane.getView());
            cleanPane.onShow();
        } else if (tab == TAB_STORAGE) {
            if (storagePane == null) {
                storagePane = new StoragePaneController(
                        this,
                        inWindowHost,
                        () -> openInWindowTab(TAB_CLEAN),
                        () -> openInWindowTab(TAB_CLEAN),
                        this::openCategory
                );
                storagePane.setOnOpenApps(() -> openAppsInWindow(TAB_STORAGE));
                storagePane.setOnOpenReview((type, title) -> openCleanReviewInWindow(type, title, TAB_STORAGE));
                inWindowHost.addView(storagePane.getView(), new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            }
            hideAllInWindowPanes();
            prepareInWindowHostVisible();
            storagePane.getView().setVisibility(View.VISIBLE);
            animatePaneEnter(storagePane.getView());
            storagePane.onShow();
        }
    }

    private void closeInWindowTab() {
        activeTab = TAB_HOME;
        if (inWindowHost != null && inWindowHost.getVisibility() == View.VISIBLE) {
            inWindowHost.animate().cancel();
            inWindowHost.animate()
                    .alpha(0f)
                    .translationY(ThemeHelper.dp(this, 14f))
                    .setDuration(170L)
                    .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                    .withEndAction(() -> {
                        if (activeTab == TAB_HOME) {
                            hideAllInWindowPanes();
                            inWindowHost.setVisibility(View.GONE);
                            inWindowHost.setAlpha(1f);
                            inWindowHost.setTranslationY(0f);
                            if (homeDirty) {
                                homeDirty = false;
                                lastDashboardRefreshMs = System.currentTimeMillis();
                                refreshDashboard();
                            }
                        }
                    })
                    .start();
        } else {
            hideAllInWindowPanes();
            if (inWindowHost != null) inWindowHost.setVisibility(View.GONE);
            if (homeDirty) {
                homeDirty = false;
                lastDashboardRefreshMs = System.currentTimeMillis();
                refreshDashboard();
            }
        }
    }

    @Override
    public void openImageOverlay(ArrayList<String> imagePaths, int startIndex) {
        if (imageOverlayHost == null || imagePaths == null || imagePaths.isEmpty()) return;
        if (etSearch != null) hideKeyboard(etSearch);
        if (imageOverlay == null) {
            imageOverlay = new ImageOverlayController(this, imageOverlayHost);
            imageOverlay.setOnDataMutated(() -> {
                markDataMutated();
                if (activeTab == TAB_FOLDER && folderPane != null) {
                    folderPane.refreshActiveList();
                } else if (activeTab == TAB_TRASH && trashPane != null) {
                    trashPane.refreshActiveList();
                } else if (activeTab == TAB_HOME) {
                    homeDirty = false;
                    lastDashboardRefreshMs = System.currentTimeMillis();
                    refreshDashboard();
                }
            });
            imageOverlayHost.addView(imageOverlay.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        imageOverlay.getView().setVisibility(View.VISIBLE);
        imageOverlay.getView().bringToFront();
        imageOverlay.show(imagePaths, startIndex);
    }

    private void onOverlayDataMutated() {
        markDataMutated();
        if (activeTab == TAB_FOLDER && folderPane != null) {
            folderPane.refreshActiveList();
        } else if (activeTab == TAB_TRASH && trashPane != null) {
            trashPane.refreshActiveList();
        } else if (activeTab == TAB_HOME) {
            homeDirty = false;
            lastDashboardRefreshMs = System.currentTimeMillis();
            refreshDashboard();
        }
    }

    private boolean isAnyViewerOverlayShowing() {
        return (imageOverlay != null && imageOverlay.isShowing())
                || (pdfOverlay != null && pdfOverlay.isShowing())
                || (textOverlay != null && textOverlay.isShowing())
                || (zipOverlay != null && zipOverlay.isShowing())
                || (mediaOverlay != null && mediaOverlay.isShowing());
    }

    private void showViewerOverlayView(View v) {
        if (imageOverlayHost == null || v == null) return;
        if (v.getParent() == null) {
            imageOverlayHost.addView(v, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        imageOverlayHost.setVisibility(View.VISIBLE);
        v.animate().cancel();
        v.setTranslationY(0f);
        v.setVisibility(View.VISIBLE);
        v.bringToFront();
        v.requestApplyInsets();
        if (MotionSpec.isReducedMotion(this)) {
            v.setAlpha(1f);
            v.setScaleX(1f);
            v.setScaleY(1f);
            return;
        }
        v.setAlpha(0f);
        v.setScaleX(0.96f);
        v.setScaleY(0.96f);
        v.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(MotionSpec.DUR_SHORT)
                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                .start();
    }

    private void hideViewerOverlayView(View v) {
        if (v == null) return;
        v.animate().cancel();
        if (MotionSpec.isReducedMotion(this)) {
            v.setVisibility(View.GONE);
            v.setAlpha(1f);
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setTranslationY(0f);
            if (imageOverlayHost != null && !isAnyViewerOverlayShowing()) {
                imageOverlayHost.setVisibility(View.GONE);
                ThemeHelper.applySystemBars(this);
            }
            return;
        }
        v.animate()
                .alpha(0f)
                .scaleX(0.96f)
                .scaleY(0.96f)
                .setDuration(160L)
                .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                .withEndAction(() -> {
                    v.setVisibility(View.GONE);
                    v.setAlpha(1f);
                    v.setScaleX(1f);
                    v.setScaleY(1f);
                    v.setTranslationY(0f);
                    if (imageOverlayHost != null && !isAnyViewerOverlayShowing()) {
                        imageOverlayHost.setVisibility(View.GONE);
                        ThemeHelper.applySystemBars(this);
                    }
                })
                .start();
    }

    @Override
    public void openPdfOverlay(String path) {
        if (imageOverlayHost == null || path == null || path.isEmpty()) return;
        if (etSearch != null) hideKeyboard(etSearch);
        if (pdfOverlay == null) {
            pdfOverlay = new PdfOverlayController(this, imageOverlayHost, () -> {
                if (pdfOverlay != null) hideViewerOverlayView(pdfOverlay.getView());
            });
            pdfOverlay.setOnDataMutated(this::onOverlayDataMutated);
        }
        showViewerOverlayView(pdfOverlay.getView());
        pdfOverlay.show(path);
    }

    @Override
    public void openTextOverlay(String path) {
        if (imageOverlayHost == null || path == null || path.isEmpty()) return;
        if (etSearch != null) hideKeyboard(etSearch);
        if (textOverlay == null) {
            textOverlay = new TextOverlayController(this, imageOverlayHost, () -> {
                if (textOverlay != null) hideViewerOverlayView(textOverlay.getView());
            });
            textOverlay.setOnDataMutated(this::onOverlayDataMutated);
        }
        View tv = textOverlay.getView();
        if (tv.getParent() == null) {
            imageOverlayHost.addView(tv, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        imageOverlayHost.setVisibility(View.VISIBLE);
        tv.animate().cancel();
        tv.setAlpha(1f);
        tv.setTranslationY(0f);
        tv.setVisibility(View.VISIBLE);
        tv.bringToFront();
        tv.requestApplyInsets();
        textOverlay.show(path);
    }

    @Override
    public void openZipOverlay(String path) {
        if (imageOverlayHost == null || path == null || path.isEmpty()) return;
        if (etSearch != null) hideKeyboard(etSearch);
        if (zipOverlay == null) {
            zipOverlay = new ZipOverlayController(this, imageOverlayHost, () -> {
                if (zipOverlay != null) hideViewerOverlayView(zipOverlay.getView());
            });
            zipOverlay.setOnDataMutated(this::onOverlayDataMutated);
        }
        showViewerOverlayView(zipOverlay.getView());
        zipOverlay.show(path);
    }

    @Override
    public void openMediaOverlay(String path, boolean isAudio) {
        if (imageOverlayHost == null || path == null || path.isEmpty()) return;
        if (etSearch != null) hideKeyboard(etSearch);
        if (mediaOverlay == null) {
            mediaOverlay = new MediaOverlayController(this, imageOverlayHost, () -> {
                if (mediaOverlay != null) {
                    View mv = mediaOverlay.getView();
                    if (imageOverlayHost != null && mv.getParent() == imageOverlayHost) {
                        imageOverlayHost.removeView(mv);
                    }
                    if (imageOverlayHost != null && !isAnyViewerOverlayShowing()) {
                        imageOverlayHost.setVisibility(View.GONE);
                        ThemeHelper.applySystemBars(this);
                    }
                }
            });
        }
        mediaOverlay.setOnDataMutated(this::onOverlayDataMutated);
        mediaOverlay.setMiniPlayerListener(this::updateAudioMiniPlayer);
        showViewerOverlayView(mediaOverlay.getView());
        mediaOverlay.show(path, isAudio);
    }


    private void updateAudioMiniPlayer(boolean active, String title, String subtitle, Bitmap artwork,
                                       boolean playing, boolean hasNext, int posMs, int durMs) {
        if (audioMiniPlayer == null) return;
        if (!active) {
            MotionSpec.slideOutToBottom(audioMiniPlayer, 22f, 170L);
            return;
        }
        if (audioMiniPlayer.getVisibility() != View.VISIBLE) {
            MotionSpec.slideInFromBottom(audioMiniPlayer, 26f, MotionSpec.DUR_MEDIUM);
        }
        int accent = AccentPalette.getAccentColor(this);
        if (btnMiniPlayWrap != null && btnMiniPlayWrap.getBackground() != null) {
            btnMiniPlayWrap.getBackground().mutate().setTint(accent);
        }
        if (tvMiniTitle != null) tvMiniTitle.setText(title != null && !title.isEmpty() ? title : "Audio");
        if (tvMiniSub != null) tvMiniSub.setText(subtitle != null && !subtitle.isEmpty() ? subtitle : (playing ? "Playing" : "Paused"));
        if (btnMiniPlay != null) {
            btnMiniPlay.setImageResource(playing ? R.drawable.ic_kosh_pause : R.drawable.ic_kosh_play);
        }
        if (btnMiniNext != null) {
            btnMiniNext.setAlpha(hasNext ? 1f : 0.35f);
            btnMiniNext.setEnabled(hasNext);
        }
        if (miniProgressTrack != null && miniProgressFill != null) {
            miniProgressFill.setBackgroundColor(accent);
            int trackW = miniProgressTrack.getWidth();
            if (trackW > 0 && durMs > 0) {
                float frac = Math.max(0f, Math.min(1f, (float) posMs / (float) durMs));
                ViewGroup.LayoutParams flp = miniProgressFill.getLayoutParams();
                int targetW = Math.round(trackW * frac);
                if (flp != null && flp.width != targetW) {
                    flp.width = targetW;
                    miniProgressFill.setLayoutParams(flp);
                }
            }
        }
        if (ivMiniArt != null) {
            if (artwork != null && !artwork.isRecycled()) {
                ViewGroup.LayoutParams lp = ivMiniArt.getLayoutParams();
                if (lp != null && (lp.width != ViewGroup.LayoutParams.MATCH_PARENT
                        || lp.height != ViewGroup.LayoutParams.MATCH_PARENT)) {
                    lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                    lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                    ivMiniArt.setLayoutParams(lp);
                }
                ivMiniArt.setImageTintList(null);
                ivMiniArt.clearColorFilter();
                ivMiniArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
                ivMiniArt.setImageBitmap(artwork);
            } else {
                ViewGroup.LayoutParams lp = ivMiniArt.getLayoutParams();
                int sz = ThemeHelper.dp(this, 20f);
                if (lp != null && (lp.width != sz || lp.height != sz)) {
                    lp.width = sz;
                    lp.height = sz;
                    ivMiniArt.setLayoutParams(lp);
                }
                ivMiniArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
                ivMiniArt.setImageResource(R.drawable.ic_kosh_music);
                ivMiniArt.setImageTintList(android.content.res.ColorStateList.valueOf(accent));
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (imageOverlay != null && imageOverlay.isShowing()) {
            imageOverlay.close();
            return;
        }
        if (pdfOverlay != null && pdfOverlay.isShowing()) {
            pdfOverlay.handleBack();
            return;
        }
        if (textOverlay != null && textOverlay.isShowing()) {
            textOverlay.handleBack();
            return;
        }
        if (zipOverlay != null && zipOverlay.isShowing()) {
            zipOverlay.close();
            return;
        }
        if (mediaOverlay != null && mediaOverlay.isShowing()) {
            mediaOverlay.handleBack();
            return;
        }
        if (drawerOpen) {
            closeDrawer();
            return;
        }
        if (searchOverlay.getVisibility() == View.VISIBLE) {
            closeSearchOverlay();
            return;
        }
        if (activeTab == TAB_FOLDER && folderPane != null) {
            folderPane.handleBack();
            return;
        }
        if (activeTab == TAB_APPS && appsPane != null) {
            appsPane.handleBack();
            return;
        }
        if (activeTab == TAB_TRASH && trashPane != null) {
            trashPane.handleBack();
            return;
        }
        if (activeTab == TAB_CLEAN_REVIEW) {
            exitCleanReviewPane();
            return;
        }
        if (activeTab == TAB_APPEARANCE) {
            exitAppearancePane();
            return;
        }
        if (activeTab == TAB_SETTINGS) {
            closeInWindowTab();
            return;
        }
        if (activeTab == TAB_DEST_PICKER && destPickerPane != null) {
            destPickerPane.handleBack();
            return;
        }
        if (activeTab == TAB_STORAGE) {
            openInWindowTab(TAB_CLEAN);
            return;
        }
        if (activeTab != TAB_HOME) {
            closeInWindowTab();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == CleanReviewPaneController.REQ_UNINSTALL && cleanReviewPane != null) {
            cleanReviewPane.onActivityResult(requestCode, resultCode, data);
        } else if (requestCode == REQ_OPEN_SAF_DOC && resultCode == RESULT_OK && data != null && data.getData() != null) {
            handlePickedSafDocument(data.getData());
        }
    }


    private void handlePickedSafDocument(final Uri uri) {
        if (uri == null) return;
        Toast.makeText(this, "Opening file…", Toast.LENGTH_SHORT).show();
        io.execute(() -> {
            String displayName = null;
            Cursor c = null;
            try {
                c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
                if (c != null && c.moveToFirst()) {
                    int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0) displayName = c.getString(idx);
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) try { c.close(); } catch (Throwable ignored) {}
            }
            if (displayName == null || displayName.trim().isEmpty()) {
                displayName = "cloud_file_" + System.currentTimeMillis();
            }
            displayName = displayName.replaceAll("[\\\\/:*?\"<>|]", "_");

            File cacheDir = new File(getCacheDir(), "saf_imports");
            if (!cacheDir.exists()) cacheDir.mkdirs();
            File outFile = new File(cacheDir, displayName);
            boolean copied = false;
            InputStream in = null;
            FileOutputStream out = null;
            try {
                in = getContentResolver().openInputStream(uri);
                if (in != null) {
                    out = new FileOutputStream(outFile);
                    byte[] buf = new byte[32768];
                    int r;
                    while ((r = in.read(buf)) != -1) out.write(buf, 0, r);
                    out.flush();
                    copied = outFile.exists() && outFile.length() > 0;
                }
            } catch (Throwable ignored) {
            } finally {
                if (in != null) try { in.close(); } catch (Throwable ignored) {}
                if (out != null) try { out.close(); } catch (Throwable ignored) {}
            }

            final boolean ok = copied;
            final File target = outFile;
            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (ok) {
                    String mime = FormatUtils.guessMimeType(target.getName());
                    FileItem fi = new FileItem(target.getName(), target.getAbsolutePath(),
                            target.length(), target.lastModified(), false, mime, 0);
                    FileRouter.open(MainActivity.this, fi, Collections.singletonList(fi));
                } else {
                    Toast.makeText(MainActivity.this, "Cannot open selected cloud file", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        if (mediaOverlay != null && mediaOverlay.isShowing()) {
            mediaOverlay.onPictureInPictureModeChanged(isInPictureInPictureMode);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (cleanPane != null) cleanPane.destroy();
        if (storagePane != null) storagePane.destroy();
        if (folderPane != null) folderPane.destroy();
        if (appsPane != null) appsPane.destroy();
        if (trashPane != null) trashPane.destroy();
        if (cleanReviewPane != null) cleanReviewPane.destroy();
        if (settingsPane != null) settingsPane.destroy();
        if (imageOverlay != null) imageOverlay.destroy();
        if (pdfOverlay != null) pdfOverlay.destroy();
        if (textOverlay != null) textOverlay.destroy();
        if (zipOverlay != null) zipOverlay.destroy();
        if (mediaOverlay != null) mediaOverlay.destroy();
        io.shutdownNow();
        recentIo.shutdownNow();
        bgIo.shutdownNow();
    }
}
