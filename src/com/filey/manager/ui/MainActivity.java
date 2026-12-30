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
import com.filey.manager.ui.view.FileyLogoDrawable;
import com.filey.manager.ui.view.HeroCarouselView;
import com.filey.manager.ui.view.WavyRingView;
import com.filey.manager.ui.view.MiniEqualizerView;
import com.filey.manager.ui.view.WavyProgressView;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FileyThemeEngine;
import com.filey.manager.util.FileRouter;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.PermissionHelper;
import com.filey.manager.util.MediaPlayerSession;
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
    private MiniEqualizerView miniEqView;
    private WavyProgressView miniWavyProgress;
    private TextView tvHeroStorageOf;
    private com.filey.manager.ui.view.WavyRingView fyScallopedGauge;
    private com.filey.manager.ui.view.SegmentedStorageBar drawerSegStorageBar;
    private TextView tvDrawerStorageUsedLine, tvDrawerCleanBadge, tvDrawerTrashBadge;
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
    private static boolean pendingRestoreAppearance = false;
    private static int pendingAppearanceReturnTab = TAB_HOME;

    public static void markRestoreAppearanceOnRecreate(android.app.Activity a) {
        if (a instanceof MainActivity) {
            pendingRestoreAppearance = true;
            pendingAppearanceReturnTab = ((MainActivity) a).appearanceReturnTab;
        }
    }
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
    private int searchDateFilterMode = 0; // 0=Any, 1=Today, 2=This week, 3=This month
    private int searchSizeFilterMode = 0; // 0=Any, 1=>10MB, 2=>50MB, 3=>100MB

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            setTheme(R.style.Theme_Filey);
        }
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                getSplashScreen().setOnExitAnimationListener(splashView -> {
                    if (splashView == null) return;
                    View iconView = splashView.getIconView();
                    if (iconView != null) {
                        iconView.animate()
                                .scaleX(1.04f)
                                .scaleY(1.04f)
                                .alpha(0f)
                                .setDuration(210L)
                                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                                .start();
                    }
                    View homeRoot = findViewById(R.id.main_window_root);
                    if (homeRoot != null && !MotionSpec.isReducedMotion(this)) {
                        homeRoot.animate().cancel();
                        homeRoot.setScaleX(0.985f);
                        homeRoot.setScaleY(0.985f);
                        homeRoot.animate()
                                .scaleX(1f)
                                .scaleY(1f)
                                .setDuration(220L)
                                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                                .withLayer()
                                .start();
                    }
                    splashView.animate()
                            .alpha(0f)
                            .setDuration(220L)
                            .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                            .withEndAction(() -> {
                                try { splashView.remove(); } catch (Throwable ignored) {}
                            })
                            .start();
                });
            } catch (Throwable ignored) {}
        }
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
                        || v.getPaddingRight() != r || v.getPaddingBottom() != 0) {
                    v.setPadding(l, t, r, 0);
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
        if (pendingRestoreAppearance) {
            pendingRestoreAppearance = false;
            final int retTab = pendingAppearanceReturnTab;
            main.post(() -> {
                if (!isFinishing() && !isDestroyed()) openAppearanceInWindow(retTab);
            });
        }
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

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (mediaOverlay != null && mediaOverlay.isShowing()) {
            mediaOverlay.onConfigurationChanged(newConfig);
        }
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
        miniEqView = findViewById(R.id.mini_eq_view);
        miniWavyProgress = findViewById(R.id.mini_wavy_progress);
        if (miniWavyProgress != null) {
            miniWavyProgress.setScrubbable(false);
            miniWavyProgress.setColors(AccentPalette.getHeroGaugeAccent(this), AccentPalette.getHeroTrack(this));
        }
        btnMiniNext = findViewById(R.id.btn_mini_next);
        miniProgressTrack = findViewById(R.id.mini_progress_track);
        miniProgressFill = findViewById(R.id.mini_progress_fill);
        View btnMiniClose = findViewById(R.id.btn_mini_close);
        if (audioMiniPlayer != null) {
            final int miniRadius = ThemeHelper.dp(this, 32f);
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
            final int artRadius = ThemeHelper.dp(this, 18f);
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
        pbInternalTrack = null;
        pbInternalFill = null;
        tvInternalFree = findViewById(R.id.tv_storage_internal_free);
        tvHeroStorageOf = findViewById(R.id.tv_hero_storage_of);
        fyScallopedGauge = findViewById(R.id.fy_scalloped_gauge);
        View btnHeroCleanUp = findViewById(R.id.btn_hero_clean_up);
        if (btnHeroCleanUp != null) {
            ThemeHelper.applyPressScale(btnHeroCleanUp);
            ThemeHelper.applyPressScale(btnHeroCleanUp);
            btnHeroCleanUp.setOnClickListener(v -> openInWindowTab(1));
        }
        View drawerHome = findViewById(R.id.drawer_item_home);
        if (drawerHome != null) drawerHome.setOnClickListener(v -> closeDrawer());
        View drawerStarred = findViewById(R.id.drawer_item_starred);
        if (drawerStarred != null) drawerStarred.setOnClickListener(v -> {
            closeDrawer();
            openFavoritesInWindow("Starred");
        });
        TextView chipDate = findViewById(R.id.chip_search_date);
        if (chipDate != null) {
            final String[] dateLabels = {"Any date", "Today", "This week", "This month"};
            styleSearchFilterChip(chipDate, R.drawable.ic_lu_calendar, dateLabels[searchDateFilterMode], searchDateFilterMode > 0);
            chipDate.setOnClickListener(v -> showThemedFilterDropdown(chipDate, dateLabels, searchDateFilterMode, idx -> {
                searchDateFilterMode = idx;
                styleSearchFilterChip(chipDate, R.drawable.ic_lu_calendar, dateLabels[searchDateFilterMode], searchDateFilterMode > 0);
                if (etSearch != null && !etSearch.getText().toString().trim().isEmpty()) {
                    applySearchFilter(-1L);
                }
            }));
        }
        TextView chipSize = findViewById(R.id.chip_search_size);
        if (chipSize != null) {
            final String[] sizeLabels = {"Any size", "> 10 MB", "> 50 MB", "> 100 MB"};
            styleSearchFilterChip(chipSize, R.drawable.ic_fl_phone, sizeLabels[searchSizeFilterMode], searchSizeFilterMode > 0);
            chipSize.setOnClickListener(v -> showThemedFilterDropdown(chipSize, sizeLabels, searchSizeFilterMode, idx -> {
                searchSizeFilterMode = idx;
                styleSearchFilterChip(chipSize, R.drawable.ic_fl_phone, sizeLabels[searchSizeFilterMode], searchSizeFilterMode > 0);
                if (etSearch != null && !etSearch.getText().toString().trim().isEmpty()) {
                    applySearchFilter(-1L);
                }
            }));
        }
        View qLarge = findViewById(R.id.search_quick_large);
        if (qLarge != null) qLarge.setOnClickListener(v -> {
            closeSearchOverlay();
            openCleanReviewInWindow("large", "Large files", 0);
        });
        View qShots = findViewById(R.id.search_quick_shots);
        if (qShots != null) qShots.setOnClickListener(v -> {
            closeSearchOverlay();
            openCleanReviewInWindow("screenshots", "Old screenshots", 0);
        });
        View qDl = findViewById(R.id.search_quick_dl);
        if (qDl != null) qDl.setOnClickListener(v -> {
            closeSearchOverlay();
            openCategory(StorageEngine.CAT_DOWNLOADS, "Downloads");
        });
        tvOtherTitle = findViewById(R.id.tv_storage_other_title);
        tvOtherSub = findViewById(R.id.tv_storage_other_sub);
        ivOtherStorage = findViewById(R.id.iv_storage_other);
        tvDrawerStorageSub = findViewById(R.id.tv_drawer_storage_sub);
        drawerSegStorageBar = findViewById(R.id.drawer_seg_storage_bar);
        tvDrawerStorageUsedLine = findViewById(R.id.tv_drawer_storage_used_line);
        tvDrawerCleanBadge = findViewById(R.id.tv_drawer_clean_badge);
        tvDrawerTrashBadge = findViewById(R.id.tv_drawer_trash_badge);

        drawerScrim = findViewById(R.id.drawer_scrim);
        drawerPanel = findViewById(R.id.drawer_panel);
        searchOverlay = findViewById(R.id.search_overlay);

        // Top search pill
        View searchPill = findViewById(R.id.bar_search_pill);
        View btnDrawerMenu = findViewById(R.id.btn_drawer_menu);
        ThemeHelper.applyPressScale(btnDrawerMenu);
        btnDrawerMenu.setOnClickListener(v -> openDrawer());
        ThemeHelper.applyPressScale(searchPill);
        searchPill.setOnClickListener(v -> openSearchOverlay());
        ThemeHelper.applyPressScale(searchPill);

        // Recent "See all"
        findViewById(R.id.btn_recent_see_all).setOnClickListener(v ->
                openCategory(StorageEngine.CAT_RECENT, "Recent"));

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
    private void refreshDrawerLogo() {
        ImageView logo = findViewById(R.id.iv_drawer_logo);
        if (logo != null) {
            if (logo.getDrawable() instanceof FileyLogoDrawable) {
                ((FileyLogoDrawable) logo.getDrawable()).updateFromTheme(this);
            } else {
                logo.setImageDrawable(new FileyLogoDrawable(this));
            }
        }
    }

    private void applyFlagshipAccentsAndBadges() {
        refreshDrawerLogo();
        int accent = AccentPalette.getAccentColor(this);
        int heroBg = AccentPalette.getHeroContainer(this);
        int onAccent = AccentPalette.getOnAccentColor(this);

        // Dynamic Hero Storage Card & Drawer Storage Card
        View heroCard = findViewById(R.id.card_storage_internal);
        if (heroCard != null) heroCard.setBackground(FileyThemeEngine.rounded(this, heroBg, 28f));
        View drawerHero = findViewById(R.id.drawer_storage_card);
        if (drawerHero != null) drawerHero.setBackground(FileyThemeEngine.rounded(this, heroBg, 28f));
        int heroActionBg = AccentPalette.getHeroActionBg(this);
        int heroActionFg = AccentPalette.getHeroActionFg(this);
        int heroGaugeAccent = AccentPalette.getHeroGaugeAccent(this);
        View btnHeroClean = findViewById(R.id.btn_hero_clean_up);
        if (btnHeroClean != null) btnHeroClean.setBackground(FileyThemeEngine.rounded(this, heroActionBg, 26f));
        ImageView ivHeroClean = findViewById(R.id.iv_hero_clean_icon);
        if (ivHeroClean != null) ivHeroClean.setColorFilter(heroActionFg);
        TextView tvHeroClean = findViewById(R.id.tv_hero_clean_label);
        if (tvHeroClean != null) tvHeroClean.setTextColor(heroActionFg);
        if (fyScallopedGauge != null) fyScallopedGauge.setAccentColor(heroGaugeAccent);

        // Categories — Exact Filey Expressive Dual-Tone Squircle Badges
        FileyThemeEngine.styleDualToneBadge(findViewById(R.id.badge_cat_downloads), findViewById(R.id.iv_cat_downloads),
                FileyThemeEngine.getCategoryBg(this, FileyThemeEngine.CAT_DOWNLOADS),
                FileyThemeEngine.getCategoryFg(this, FileyThemeEngine.CAT_DOWNLOADS), 14f, this);
        FileyThemeEngine.styleDualToneBadge(findViewById(R.id.badge_cat_images), findViewById(R.id.iv_cat_images),
                FileyThemeEngine.getCategoryBg(this, FileyThemeEngine.CAT_IMAGES),
                FileyThemeEngine.getCategoryFg(this, FileyThemeEngine.CAT_IMAGES), 14f, this);
        FileyThemeEngine.styleDualToneBadge(findViewById(R.id.badge_cat_videos), findViewById(R.id.iv_cat_videos),
                FileyThemeEngine.getCategoryBg(this, FileyThemeEngine.CAT_VIDEOS),
                FileyThemeEngine.getCategoryFg(this, FileyThemeEngine.CAT_VIDEOS), 14f, this);
        FileyThemeEngine.styleDualToneBadge(findViewById(R.id.badge_cat_audio), findViewById(R.id.iv_cat_audio),
                FileyThemeEngine.getCategoryBg(this, FileyThemeEngine.CAT_AUDIO),
                FileyThemeEngine.getCategoryFg(this, FileyThemeEngine.CAT_AUDIO), 14f, this);
        FileyThemeEngine.styleDualToneBadge(findViewById(R.id.badge_cat_documents), findViewById(R.id.iv_cat_documents),
                FileyThemeEngine.getCategoryBg(this, FileyThemeEngine.CAT_DOCUMENTS),
                FileyThemeEngine.getCategoryFg(this, FileyThemeEngine.CAT_DOCUMENTS), 14f, this);
        FileyThemeEngine.styleDualToneBadge(findViewById(R.id.badge_cat_apps), findViewById(R.id.iv_cat_apps),
                FileyThemeEngine.getCategoryBg(this, FileyThemeEngine.CAT_APPS),
                FileyThemeEngine.getCategoryFg(this, FileyThemeEngine.CAT_APPS), 14f, this);

        // Bottom Collections & Storage Badges
        ImageView ivColStar = findViewById(R.id.iv_col_starred);
        if (ivColStar != null) ivColStar.setColorFilter(accent);
        ImageView ivColSafe = findViewById(R.id.iv_col_safe);
        if (ivColSafe != null) ivColSafe.setColorFilter(accent);
        ImageView ivInternal = findViewById(R.id.iv_storage_internal);
        if (ivInternal != null) ivInternal.setColorFilter(AccentPalette.getHeroSubText(this));
        if (ivOtherStorage != null) ivOtherStorage.setColorFilter(ThemeHelper.isNightActive(this) ? AccentPalette.getHeroSubText(this) : getColor(R.color.text_primary));

        // Inline storage fill bar accent (white on colored hero in Light Mode, accent in Dark Mode)
        GradientDrawable fillGd = new GradientDrawable();
        fillGd.setCornerRadius(ThemeHelper.dp(this, 4f));
        fillGd.setColor(heroGaugeAccent);
        if (pbInternalFill != null) pbInternalFill.setBackground(fillGd);

        // Drawer Dual-Tone Badges
        boolean isDarkMode = ThemeHelper.isNightActive(this);
        FileyThemeEngine.styleDualToneBadge(findViewById(R.id.badge_drawer_clean), findViewById(R.id.iv_drawer_clean),
                isDarkMode ? heroBg : AccentPalette.getSoftBg(this), accent, 11f, this);
        FileyThemeEngine.styleDualToneBadge(findViewById(R.id.badge_drawer_starred), findViewById(R.id.iv_drawer_starred),
                FileyThemeEngine.getCategoryBg(this, FileyThemeEngine.CAT_STARRED),
                FileyThemeEngine.getCategoryFg(this, FileyThemeEngine.CAT_STARRED), 11f, this);
        FileyThemeEngine.styleDualToneBadge(findViewById(R.id.badge_drawer_safe), findViewById(R.id.iv_drawer_safe),
                FileyThemeEngine.getCategoryBg(this, FileyThemeEngine.CAT_DOWNLOADS),
                FileyThemeEngine.getCategoryFg(this, FileyThemeEngine.CAT_DOWNLOADS), 11f, this);
        FileyThemeEngine.styleDualToneBadge(findViewById(R.id.badge_drawer_trash), findViewById(R.id.iv_drawer_trash),
                FileyThemeEngine.getCategoryBg(this, FileyThemeEngine.CAT_TRASH),
                FileyThemeEngine.getCategoryFg(this, FileyThemeEngine.CAT_TRASH), 11f, this);
        FileyThemeEngine.styleDualToneBadge(findViewById(R.id.badge_drawer_appearance), findViewById(R.id.iv_drawer_appearance),
                FileyThemeEngine.getCategoryBg(this, FileyThemeEngine.CAT_AUDIO),
                FileyThemeEngine.getCategoryFg(this, FileyThemeEngine.CAT_AUDIO), 11f, this);
        FileyThemeEngine.styleDualToneBadge(findViewById(R.id.badge_drawer_settings), findViewById(R.id.iv_drawer_settings),
                AccentPalette.getSoftBg(this), accent, 11f, this);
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
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, ThemeHelper.dp(this, 2f), 0, ThemeHelper.dp(this, 4f));

        android.graphics.Typeface exoBold = android.graphics.Typeface.create(
                getResources().getFont(R.font.exo2), android.graphics.Typeface.BOLD);

        TextView title = new TextView(this);
        title.setText("Collections");
        title.setTextSize(22f);
        title.setTypeface(exoBold);
        title.setTextColor(getColor(R.color.text_primary));
        title.setPadding(ThemeHelper.dp(this, 4f), 0, 0, ThemeHelper.dp(this, 12f));
        root.addView(title);

        final android.app.Dialog[] dlgRef = new android.app.Dialog[1];

        // Group 1: Open Starred & Open Safe folder (#151E1D, 28dp radius)
        LinearLayout grp1 = new LinearLayout(this);
        grp1.setOrientation(LinearLayout.VERTICAL);
        grp1.setBackgroundResource(R.drawable.bg_fy_card_28);
        int pv = ThemeHelper.dp(this, 4f);
        grp1.setPadding(0, pv, 0, pv);

        grp1.addView(buildCollectionSheetRow(exoBold, R.drawable.ic_fl_star,
                FileyThemeEngine.getCategoryBg(this, FileyThemeEngine.CAT_STARRED),
                FileyThemeEngine.getCategoryFg(this, FileyThemeEngine.CAT_STARRED), "Open Starred", false, false, () -> {
            if (dlgRef[0] != null) dlgRef[0].dismiss();
            openFavoritesInWindow("Starred");
        }, null));
        grp1.addView(buildCollectionSheetRow(exoBold, R.drawable.ic_fl_lock,
                FileyThemeEngine.getCategoryBg(this, FileyThemeEngine.CAT_DOWNLOADS),
                FileyThemeEngine.getCategoryFg(this, FileyThemeEngine.CAT_DOWNLOADS), "Open Safe folder", false, false, () -> {
            if (dlgRef[0] != null) dlgRef[0].dismiss();
            openSafeFolder();
        }, null));
        root.addView(grp1);

        // Group 2: Hide Safe folder from Home with live KoshSwitch
        LinearLayout grp2 = new LinearLayout(this);
        grp2.setOrientation(LinearLayout.VERTICAL);
        grp2.setBackgroundResource(R.drawable.bg_fy_card_28);
        grp2.setPadding(0, pv, 0, pv);
        LinearLayout.LayoutParams g2lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        g2lp.topMargin = ThemeHelper.dp(this, 10f);
        boolean hidden = AppPrefs.isSafeFolderHidden(this);
        grp2.addView(buildCollectionSheetRow(exoBold, R.drawable.ic_fl_shield,
                FileyThemeEngine.getCategoryBg(this, FileyThemeEngine.CAT_SAFE),
                FileyThemeEngine.getCategoryFg(this, FileyThemeEngine.CAT_SAFE), "Hide Safe folder from Home",
                true, hidden, null, (sw, checked) -> {
                    AppPrefs.setSafeFolderHidden(this, checked);
                    updateSafeFolderVisibility();
                }));
        root.addView(grp2, g2lp);

        dlgRef[0] = com.filey.manager.ui.view.KoshBottomSheet.create(this, root);
        dlgRef[0].show();
    }

    private View buildCollectionSheetRow(android.graphics.Typeface exoBold, int iconRes, int badgeBg, int badgeFg, String label,
                                         boolean isSwitch, boolean initialChecked,
                                         Runnable onClick,
                                         com.filey.manager.ui.view.KoshSwitch.OnCheckedChangeListener switchListener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ThemeHelper.dp(this, 56f)));
        row.setPadding(ThemeHelper.dp(this, 10f), 0, ThemeHelper.dp(this, 14f), 0);

        FrameLayout badge = new FrameLayout(this);
        int bsz = ThemeHelper.dp(this, 38f);
        badge.setBackground(FileyThemeEngine.rounded(this, badgeBg, 12f));
        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(badgeFg);
        int isz = ThemeHelper.dp(this, 20f);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(isz, isz);
        ilp.gravity = Gravity.CENTER;
        badge.addView(iv, ilp);
        row.addView(badge, new LinearLayout.LayoutParams(bsz, bsz));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(15f);
        tv.setTypeface(exoBold);
        tv.setTextColor(getColor(R.color.text_primary));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMarginStart(ThemeHelper.dp(this, 12f));
        row.addView(tv, tlp);

        if (isSwitch) {
            final com.filey.manager.ui.view.KoshSwitch sw = new com.filey.manager.ui.view.KoshSwitch(this);
            sw.setChecked(initialChecked, false);
            if (switchListener != null) sw.setOnCheckedChangeListener(switchListener);
            row.addView(sw, new LinearLayout.LayoutParams(ThemeHelper.dp(this, 52f), ThemeHelper.dp(this, 32f)));
            row.setOnClickListener(v -> sw.setChecked(!sw.isChecked(), true));
        } else {
            ImageView chev = new ImageView(this);
            chev.setImageResource(R.drawable.ic_fl_right);
            chev.setColorFilter(getColor(R.color.text_secondary));
            int csz = ThemeHelper.dp(this, 18f);
            row.addView(chev, new LinearLayout.LayoutParams(csz, csz));
            if (onClick != null) {
                ThemeHelper.applyPressScale(row);
                row.setOnClickListener(v -> onClick.run());
            }
        }
        return row;
    }

    private void updateSafeFolderVisibility() {
        boolean hidden = AppPrefs.isSafeFolderHidden(this);
        cardSafeFolder.setVisibility(hidden ? View.GONE : View.VISIBLE);
    }

    private void openOtherStorage() {
        Intent i = new Intent(this, OtherStorageActivity.class);
        startActivity(i);
        if (!MotionSpec.isReducedMotion(this)) {
            overridePendingTransition(R.anim.activity_open_enter, R.anim.activity_open_exit);
        }
    }

    // ==================== DASHBOARD DATA (0ms CACHED + STAGED REFRESH) ====================

    private void refreshRecentsFast() {
        if (isFinishing() || isDestroyed()) return;
        recentIo.execute(() -> {
            List<FileItem> fullRecents = StorageEngine.loadRecentFiles(this, 200);
            List<FileItem> strip = fullRecents.size() > 16
                    ? new ArrayList<>(fullRecents.subList(0, 16)) : fullRecents;
            main.post(() -> {
                if (!isFinishing() && !isDestroyed()) renderRecentCards(strip);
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
        if (cachedR != null && !cachedR.isEmpty()) {
            List<FileItem> cachedStrip = cachedR.size() > 16
                    ? new ArrayList<>(cachedR.subList(0, 16)) : cachedR;
            renderRecentCards(cachedStrip);
        }

        // Fast-lane recent files refresh: loads 200 in <25ms (zero-syscall) warming both Home strip & Recent See All
        recentIo.execute(() -> {
            List<FileItem> fullRecents = StorageEngine.loadRecentFiles(this, 200);
            List<FileItem> strip = fullRecents.size() > 16
                    ? new ArrayList<>(fullRecents.subList(0, 16)) : fullRecents;
            main.post(() -> {
                if (!isFinishing() && !isDestroyed()) renderRecentCards(strip);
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
                if (!cleanPrewarmed) {
                    cleanPrewarmed = true;
                    // Idle pre-inflate FolderPane so the very first category/folder tap has 0ms inflation lag
                    android.os.Looper.myQueue().addIdleHandler(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            ensureFolderPane();
                        }
                        return false;
                    });
                    // Quietly prewarm top category caches on low-priority background thread for instant 1st-time opens
                    main.postDelayed(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        bgIo.execute(() -> {
                            android.content.Context appCtx = getApplicationContext();
                            String[] warmCats = {
                                    StorageEngine.CAT_RECENT,
                                    StorageEngine.CAT_IMAGES,
                                    StorageEngine.CAT_DOWNLOADS,
                                    StorageEngine.CAT_VIDEOS,
                                    StorageEngine.CAT_DOCUMENTS,
                                    StorageEngine.CAT_AUDIO
                            };
                            for (String wc : warmCats) {
                                try {
                                    if (StorageEngine.getCachedCategory(wc, StorageEngine.SORT_DATE_DESC) == null) {
                                        StorageEngine.listCategory(appCtx, wc, StorageEngine.SORT_DATE_DESC);
                                    }
                                } catch (Throwable ignored) {}
                            }
                            if (CleanEngine.getCachedReport() == null) {
                                try { CleanEngine.prewarm(appCtx); } catch (Throwable ignored) {}
                            }
                        });
                    }, 450L);
                }
            });
        });
    }

    private void renderStorage(List<StorageVolumeInfo> vols) {
        removableVolume = null;
        if (vols != null && !vols.isEmpty()) {
            StorageVolumeInfo internal = vols.get(0);
            String freeSizeOnly = FormatUtils.formatSize(internal.freeBytes);
            String freeStr = freeSizeOnly + " free";
            if (tvHeroStorageOf != null) {
                tvHeroStorageOf.setText("free of " + FormatUtils.formatSize(internal.totalBytes));
            }
            if (fyScallopedGauge != null && internal.totalBytes > 0L) {
                float ratio = Math.max(0f, Math.min(1f, (float) internal.usedBytes / (float) internal.totalBytes));
                int pct = Math.round(ratio * 100f);
                fyScallopedGauge.setProgress(ratio, pct + "%", "used", true);
            }
            String freeNum = freeSizeOnly;
            String freeUnit = "";
            int spIdx = freeSizeOnly.indexOf(' ');
            if (spIdx > 0) {
                freeNum = freeSizeOnly.substring(0, spIdx);
                freeUnit = freeSizeOnly.substring(spIdx + 1) + " ";
            }
            // Keep whole integer display when >= 10 GB like HTML ("33" / "GB free of 119 GB")
            if (freeNum.contains(".") && freeNum.length() >= 4) {
                try {
                    double dv = Double.parseDouble(freeNum);
                    if (dv >= 10.0) freeNum = String.valueOf(Math.round(dv));
                } catch (Exception ignored) {}
            }
            tvInternalFree.setText(freeNum);
            if (tvHeroStorageOf != null) {
                tvHeroStorageOf.setText(freeUnit + "free of " + FormatUtils.formatSize(internal.totalBytes));
            }
            String drawerUsedStr = FormatUtils.formatSize(internal.usedBytes)
                    + " of " + FormatUtils.formatSize(internal.totalBytes) + " used";
            if (tvDrawerStorageUsedLine != null) {
                tvDrawerStorageUsedLine.setText(drawerUsedStr);
            } else if (tvDrawerStorageSub != null) {
                tvDrawerStorageSub.setText(drawerUsedStr);
            }
            if (drawerSegStorageBar != null && internal.totalBytes > 0L) {
                int accentBar = AccentPalette.getHeroSubText(this);
                int trackBar = 0x44FFFFFF;
                drawerSegStorageBar.setSegments(internal.totalBytes,
                        new com.filey.manager.ui.view.SegmentedStorageBar.Segment(internal.usedBytes, accentBar),
                        new com.filey.manager.ui.view.SegmentedStorageBar.Segment(internal.freeBytes, trackBar));
            }

            for (int i = 1; i < vols.size(); i++) {
                if (vols.get(i).isRemovable) {
                    removableVolume = vols.get(i);
                    break;
                }
            }
        }
        if (removableVolume != null) {
            ivOtherStorage.setImageResource(R.drawable.ic_fl_cloud);
            tvOtherTitle.setText(removableVolume.name);
            tvOtherSub.setVisibility(View.VISIBLE);
            tvOtherSub.setText(FormatUtils.formatSize(removableVolume.freeBytes) + " free");
        } else {
            ivOtherStorage.setImageResource(R.drawable.ic_fl_cloud);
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

            // Video play badge only for videos (clean full-bleed 01-home.png parity)
            if (item.isVideo()) {
                int playBoxSz = ThemeHelper.dp(this, 36f);
                FrameLayout playBox = new FrameLayout(this);
                playBox.setBackgroundResource(R.drawable.bg_gf_play_circle);
                ImageView ivPlay = new ImageView(this);
                ivPlay.setImageResource(R.drawable.ic_fl_play);
                ivPlay.setColorFilter(Color.parseColor("#131514"));
                int pIco = ThemeHelper.dp(this, 15f);
                playBox.addView(ivPlay, new FrameLayout.LayoutParams(pIco, pIco, Gravity.CENTER));
                card.addView(playBox, new FrameLayout.LayoutParams(playBoxSz, playBoxSz, Gravity.CENTER));
            }

            card.setMorphTargets(ivThumb, null, null, null);
            card.setOnClickListener(v -> FileRouter.open(MainActivity.this, item, recents));
            card.setOnLongClickListener(v -> {
                FileActionMenuHelper.showForQuickItem(MainActivity.this, item, () -> {
                    markDataMutated();
                    refreshDashboard();
                }, (oldFile, newFile) -> {
                    markDataMutatedKeepCleanCache();
                    refreshRecentsFast();
                });
                return true;
            });
            heroRecentCarousel.addView(card);
        }
        if (heroRecentCarousel.getScrollX() == 0) heroRecentCarousel.resetScroll();
    }

    private int iconForItem(FileItem item) {
        if (item.isImage()) return R.drawable.ic_fl_image;
        if (item.isVideo()) return R.drawable.ic_fl_video;
        if (item.isAudio()) return R.drawable.ic_fl_music;
        return R.drawable.ic_fl_doc;
    }

    // ==================== SLIDE-IN DRAWER ====================

    private void refreshDrawerLiveBadges() {
        io.execute(() -> {
            long trashBytes = 0L;
            try {
                List<com.filey.manager.data.TrashStore.TrashItem> tItems =
                        com.filey.manager.data.TrashStore.get(this).listAll();
                if (tItems != null) {
                    for (com.filey.manager.data.TrashStore.TrashItem ti : tItems) {
                        if (ti != null && ti.size > 0L) trashBytes += ti.size;
                    }
                }
            } catch (Throwable ignored) {}
            long junkBytes = 0L;
            try {
                com.filey.manager.engine.CleanEngine.CleanReport rep =
                        com.filey.manager.engine.CleanEngine.getCachedReport();
                if (rep == null) {
                    rep = com.filey.manager.engine.CleanEngine.loadDiskSnapshotIfFresh(this);
                }
                if (rep != null) {
                    junkBytes = rep.totalJunkBytes();
                    if (junkBytes <= 0L) junkBytes = rep.totalRecoverableBytes();
                }
            } catch (Throwable ignored) {}
            final long finalTrash = trashBytes;
            final long finalJunk = junkBytes;
            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (tvDrawerCleanBadge != null) {
                    if (finalJunk > 0L) {
                        tvDrawerCleanBadge.setText(FormatUtils.formatSize(finalJunk) + " junk");
                        tvDrawerCleanBadge.setTextColor(AccentPalette.getAccentColor(this));
                        tvDrawerCleanBadge.setVisibility(View.VISIBLE);
                    } else {
                        tvDrawerCleanBadge.setVisibility(View.GONE);
                    }
                }
                if (tvDrawerTrashBadge != null) {
                    if (finalTrash > 0L) {
                        tvDrawerTrashBadge.setText(FormatUtils.formatSize(finalTrash));
                        tvDrawerTrashBadge.setVisibility(View.VISIBLE);
                    } else {
                        tvDrawerTrashBadge.setVisibility(View.GONE);
                    }
                }
            });
        });
    }

    private void openDrawer() {
        if (drawerOpen) return;
        drawerOpen = true;
        refreshDrawerLiveBadges();
        drawerScrim.animate().cancel();
        drawerPanel.animate().cancel();
        drawerScrim.setVisibility(View.VISIBLE);
        drawerPanel.setVisibility(View.VISIBLE);
        if (MotionSpec.isReducedMotion(this)) {
            drawerScrim.setAlpha(1f);
            drawerPanel.setTranslationX(0f);
            return;
        }
        drawerScrim.setAlpha(0f);
        drawerScrim.animate()
                .alpha(1f)
                .setDuration(MotionSpec.DUR_MEDIUM)
                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                .withLayer()
                .setListener(null)
                .start();

        int pw = drawerPanel.getWidth();
        float startX = -(pw > 0 ? pw : ThemeHelper.dp(this, 298f));
        drawerPanel.setTranslationX(startX);
        drawerPanel.animate()
                .translationX(0f)
                .setDuration(MotionSpec.DUR_MEDIUM)
                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                .withLayer()
                .setListener(null)
                .start();
    }

    private void closeDrawer() {
        if (!drawerOpen) return;
        drawerOpen = false;
        drawerScrim.animate().cancel();
        drawerPanel.animate().cancel();
        if (MotionSpec.isReducedMotion(this)) {
            drawerScrim.setAlpha(0f);
            drawerScrim.setVisibility(View.GONE);
            drawerPanel.setVisibility(View.GONE);
            return;
        }
        drawerScrim.animate()
                .alpha(0f)
                .setDuration(MotionSpec.DUR_EXIT)
                .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                .withLayer()
                .withEndAction(() -> drawerScrim.setVisibility(View.GONE))
                .start();
        int pw = drawerPanel.getWidth();
        float endX = -(pw > 0 ? pw : ThemeHelper.dp(this, 298f));
        drawerPanel.animate()
                .translationX(endX)
                .setDuration(MotionSpec.DUR_EXIT)
                .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                .withLayer()
                .withEndAction(() -> drawerPanel.setVisibility(View.GONE))
                .start();
    }

    // ==================== INSTANT FTS4 SEARCH OVERLAY ====================

    private void openSearchOverlay() {
        View anchor = findViewById(R.id.bar_search_pill);
        MotionSpec.playSearchContainerEnter(searchOverlay, anchor);
        etSearch.requestFocus();
        showKeyboard(etSearch);
        renderSearchEmptyContent();
    }

    private void clearPressStatesRecursive(View v) {
        if (v == null) return;
        v.setPressed(false);
        v.jumpDrawablesToCurrentState();
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                clearPressStatesRecursive(vg.getChildAt(i));
            }
        }
    }

    private interface OnFilterIndexSelected {
        void onSelected(int index);
    }

    private void showThemedFilterDropdown(View anchor, String[] options, int selectedIdx,
                                          OnFilterIndexSelected callback) {
        if (anchor == null || options == null || options.length == 0) return;
        int accent = AccentPalette.getAccentColor(this);
        boolean night = ThemeHelper.isNightActive(this);

        android.widget.LinearLayout card = new android.widget.LinearLayout(this);
        card.setOrientation(android.widget.LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(getColor(R.color.fy_sheet));
        bg.setCornerRadius(ThemeHelper.dp(this, 20));
        bg.setStroke(ThemeHelper.dp(this, 1), ThemeHelper.withAlpha(accent, night ? 52 : 38));
        card.setBackground(bg);
        card.setElevation(ThemeHelper.dp(this, 12));
        int pad = ThemeHelper.dp(this, 8);
        card.setPadding(pad, pad, pad, pad);

        android.widget.PopupWindow popup = new android.widget.PopupWindow(
                card,
                ThemeHelper.dp(this, 190),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                true);
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setAnimationStyle(0);
        popup.setElevation(ThemeHelper.dp(this, 12));

        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            boolean active = (i == selectedIdx);
            android.widget.LinearLayout row = new android.widget.LinearLayout(this);
            row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            int ph = ThemeHelper.dp(this, 14);
            int pv = ThemeHelper.dp(this, 11);
            row.setPadding(ph, pv, ph, pv);

            android.graphics.drawable.GradientDrawable rBg = new android.graphics.drawable.GradientDrawable();
            rBg.setCornerRadius(ThemeHelper.dp(this, 13));
            rBg.setColor(active ? ThemeHelper.withAlpha(accent, night ? 44 : 28) : android.graphics.Color.TRANSPARENT);
            android.graphics.drawable.GradientDrawable rMask = new android.graphics.drawable.GradientDrawable();
            rMask.setCornerRadius(ThemeHelper.dp(this, 13));
            rMask.setColor(android.graphics.Color.WHITE);
            row.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(ThemeHelper.withAlpha(accent, 34)),
                    rBg, rMask));

            TextView tv = new TextView(this);
            tv.setText(options[i]);
            tv.setTextSize(14f);
            tv.setTextColor(active ? accent : getColor(R.color.text_primary));
            if (active) tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            row.addView(tv, new android.widget.LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (active) {
                ImageView ivChk = new ImageView(this);
                ivChk.setImageResource(R.drawable.ic_fl_check);
                ivChk.setColorFilter(accent);
                int csz = ThemeHelper.dp(this, 16);
                row.addView(ivChk, new android.widget.LinearLayout.LayoutParams(csz, csz));
            }

            row.setOnClickListener(v -> {
                if (MotionSpec.isReducedMotion(this)) {
                    popup.dismiss();
                    if (callback != null) callback.onSelected(idx);
                } else {
                    card.animate().cancel();
                    card.animate()
                            .alpha(0f)
                            .scaleX(0.92f)
                            .scaleY(0.92f)
                            .setDuration(105L)
                            .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                            .withLayer()
                            .withEndAction(() -> {
                                try { popup.dismiss(); } catch (Throwable ignored) {}
                                if (callback != null) callback.onSelected(idx);
                            })
                            .start();
                }
            });
            card.addView(row, new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        if (!MotionSpec.isReducedMotion(this)) {
            card.setAlpha(0f);
            card.setScaleX(0.88f);
            card.setScaleY(0.88f);
            card.setTranslationY(-ThemeHelper.dp(this, 6f));
        }
        popup.showAsDropDown(anchor, 0, ThemeHelper.dp(this, 6));
        if (!MotionSpec.isReducedMotion(this)) {
            card.post(() -> {
                card.setPivotX(card.getWidth() * 0.5f);
                card.setPivotY(0f);
                card.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .translationY(0f)
                        .setDuration(195L)
                        .setInterpolator(MotionSpec.M3_EXPRESSIVE_FAST_SPATIAL)
                        .withLayer()
                        .start();
            });
        }
    }

    private void closeSearchOverlay() {
        clearPressStatesRecursive(searchOverlay);
        hideKeyboard(etSearch);
        etSearch.setText("");
        View anchor = findViewById(R.id.bar_search_pill);
        MotionSpec.playSearchContainerExit(searchOverlay, anchor, () -> clearPressStatesRecursive(searchOverlay));
    }

    private void setupSearch() {
        etSearch = findViewById(R.id.et_home_search);
        btnSearchClear = findViewById(R.id.btn_home_search_clear);
        searchEmptyState = findViewById(R.id.search_empty_state);
        searchResultsState = findViewById(R.id.search_results_state);
        lblRecentSearches = findViewById(R.id.row_recent_searches_header);
        TextView btnClearRecent = findViewById(R.id.btn_clear_recent_searches);
        if (btnClearRecent != null) {
            int clearFg = AccentPalette.getAccentColor(this);
            btnClearRecent.setTextColor(clearFg);
            btnClearRecent.setCompoundDrawablesRelative(null, null, null, null);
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
        final String[][] tiles = {
                {"Images", StorageEngine.CAT_IMAGES},
                {"Videos", StorageEngine.CAT_VIDEOS},
                {"Audio", StorageEngine.CAT_AUDIO},
                {"Documents", StorageEngine.CAT_DOCUMENTS},
                {"Downloads", StorageEngine.CAT_DOWNLOADS},
                {"APKs", StorageEngine.CAT_APPS}
        };
        final int[] tileIcons = {
                R.drawable.ic_fl_image, R.drawable.ic_fl_video, R.drawable.ic_fl_music,
                R.drawable.ic_fl_doc, R.drawable.ic_fl_download, R.drawable.ic_fl_apk
        };
        final int[] tileCats = {
                FileyThemeEngine.CAT_IMAGES, FileyThemeEngine.CAT_VIDEOS, FileyThemeEngine.CAT_AUDIO,
                FileyThemeEngine.CAT_DOCUMENTS, FileyThemeEngine.CAT_DOWNLOADS, FileyThemeEngine.CAT_APPS
        };
        boolean darkSearch = ThemeHelper.isNightActive(this);
        int gap = ThemeHelper.dp(this, 8f);
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (r > 0) rlp.topMargin = gap;
            for (int c = 0; c < 3; c++) {
                final int idx = r * 3 + c;
                int tBg = FileyThemeEngine.getCategoryBg(this, tileCats[idx]);
                int tFg = FileyThemeEngine.getCategoryFg(this, tileCats[idx]);
                LinearLayout tile = new LinearLayout(this);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER);
                tile.setBackground(FileyThemeEngine.rounded(this, tBg, 24f));
                tile.setMinimumHeight(ThemeHelper.dp(this, 82f));
                int p = ThemeHelper.dp(this, 10f);
                tile.setPadding(p, p, p, p);

                ImageView iv = new ImageView(this);
                iv.setImageResource(tileIcons[idx]);
                iv.setColorFilter(darkSearch ? getColor(R.color.fy_hero_text) : tFg);
                int isz = ThemeHelper.dp(this, 28f);
                tile.addView(iv, new LinearLayout.LayoutParams(isz, isz));

                TextView tv = new TextView(this);
                tv.setText(tiles[idx][0]);
                tv.setTextColor(darkSearch ? getColor(R.color.fy_hero_text) : tFg);
                tv.setTextSize(12.5f);
                tv.setTypeface(FileyThemeEngine.getExo2(this, 700));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                tlp.topMargin = ThemeHelper.dp(this, 6f);
                tile.addView(tv, tlp);

                ThemeHelper.applyPressScale(tile);
                tile.setOnClickListener(v -> {
                    closeSearchOverlay();
                    openCategory(tiles[idx][1], tiles[idx][0]);
                });

                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ThemeHelper.dp(this, 78f), 1f);
                if (c > 0) lp.leftMargin = gap;
                row.addView(tile, lp);
            }
            searchShortcutChips.addView(row, rlp);
        }

        // Populate Quick Finds live stats (Large files, Old screenshots, Downloads)
        io.execute(() -> {
            try {
                com.filey.manager.engine.CleanEngine.CleanReport rep = com.filey.manager.engine.CleanEngine.getCachedReport();
                if (rep == null) rep = com.filey.manager.engine.CleanEngine.loadDiskSnapshotIfFresh(MainActivity.this);
                if (rep == null) rep = com.filey.manager.engine.CleanEngine.scan(MainActivity.this);
                final long largeB = rep != null ? rep.largeBytes : 0L;
                final int largeC = rep != null && rep.largeFiles != null ? rep.largeFiles.size() : 0;
                final long shotB = rep != null ? rep.screenshotsBytes : 0L;
                final long dlB = rep != null ? rep.downloadsBytes : 0L;
                main.post(() -> {
                    if (isFinishing()) return;
                    TextView tvLs = findViewById(R.id.tv_quick_large_size);
                    TextView tvLc = findViewById(R.id.tv_quick_large_count);
                    TextView tvSs = findViewById(R.id.tv_quick_shots_sub);
                    TextView tvDs = findViewById(R.id.tv_quick_dl_sub);
                    if (tvLs != null && largeB > 0) tvLs.setText(FormatUtils.formatSize(largeB));
                    if (tvLc != null && largeC > 0) tvLc.setText(largeC + " files");
                    if (tvSs != null && shotB > 0) {
                        tvSs.setText(FormatUtils.formatSize(shotB));
                        tvSs.setVisibility(View.VISIBLE);
                    }
                    if (tvDs != null && dlB > 0) {
                        tvDs.setText(FormatUtils.formatSize(dlB));
                        tvDs.setVisibility(View.VISIBLE);
                    }
                });
            } catch (Throwable ignored) {}
        });

        searchRecentList.removeAllViews();
        List<String> recent = AppPrefs.getRecentSearches(this);
        lblRecentSearches.setVisibility(recent.isEmpty() ? View.GONE : View.VISIBLE);
        searchRecentList.setVisibility(recent.isEmpty() ? View.GONE : View.VISIBLE);
        for (String q : recent) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int pv = ThemeHelper.dp(this, 11f);
            row.setPadding(0, pv, 0, pv);

            ImageView iv = new ImageView(this);
            iv.setImageResource(R.drawable.ic_fl_clock);
            iv.setColorFilter(getColor(R.color.text_tertiary));
            int ico = ThemeHelper.dp(this, 18f);
            row.addView(iv, new LinearLayout.LayoutParams(ico, ico));

            TextView tv = new TextView(this);
            tv.setText(q);
            tv.setTextColor(getColor(R.color.text_primary));
            tv.setTextSize(14f);
            tv.setTypeface(FileyThemeEngine.getExo2(this, 500));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = ThemeHelper.dp(this, 12f);
            row.addView(tv, tlp);

            ImageView btnDel = new ImageView(this);
            btnDel.setImageResource(R.drawable.ic_fl_close);
            btnDel.setColorFilter(getColor(R.color.text_tertiary));
            int delSz = ThemeHelper.dp(this, 32f);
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

    private void styleSearchFilterChip(TextView chip, int startIconRes, String label, boolean active) {
        if (chip == null) return;
        chip.setText(label);
        int textFg;
        int iconFg;
        if (active) {
            int activeBg = AccentPalette.getAccentColor(this);
            chip.setBackground(ThemeHelper.rippleRounded(this, activeBg, 11f));
            textFg = ThemeHelper.contrastColorFor(activeBg);
            iconFg = textFg;
        } else {
            chip.setBackgroundResource(R.drawable.bg_fy_chip_outlined_14);
            textFg = getColor(R.color.text_primary);
            iconFg = getColor(R.color.text_secondary);
        }
        chip.setTextColor(textFg);
        chip.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(iconFg));
        int sz = ThemeHelper.dp(this, 15f);
        android.graphics.drawable.Drawable dStart = getDrawable(startIconRes);
        if (dStart != null) {
            dStart = dStart.mutate();
            dStart.setBounds(0, 0, sz, sz);
            dStart.setTint(iconFg);
        }
        android.graphics.drawable.Drawable dEnd = getDrawable(R.drawable.ic_fl_down);
        if (dEnd != null) {
            dEnd = dEnd.mutate();
            dEnd.setBounds(0, 0, sz, sz);
            dEnd.setTint(iconFg);
        }
        chip.setCompoundDrawablesRelative(dStart, null, dEnd, null);
        chip.setCompoundDrawablePadding(ThemeHelper.dp(this, 6f));
    }

    private void applySearchFilter(long elapsedMs) {
        List<FileItem> filtered = new ArrayList<>();
        long nowMs = System.currentTimeMillis();
        long dayAgo = nowMs - 24L * 3600L * 1000L;
        long weekAgo = nowMs - 7L * 24L * 3600L * 1000L;
        long monthAgo = nowMs - 30L * 24L * 3600L * 1000L;
        long minSizeBytes = 0L;
        if (searchSizeFilterMode == 1) minSizeBytes = 10L * 1024L * 1024L;
        else if (searchSizeFilterMode == 2) minSizeBytes = 50L * 1024L * 1024L;
        else if (searchSizeFilterMode == 3) minSizeBytes = 100L * 1024L * 1024L;

        for (FileItem item : allSearchResults) {
            if (item == null) continue;
            if (searchDateFilterMode == 1 && item.lastModified < dayAgo) continue;
            if (searchDateFilterMode == 2 && item.lastModified < weekAgo) continue;
            if (searchDateFilterMode == 3 && item.lastModified < monthAgo) continue;
            if (minSizeBytes > 0L && (item.isDirectory || item.size < minSizeBytes)) continue;

            if (activeSearchFilter == 0) {
                filtered.add(item);
            } else if (activeSearchFilter == 1) {
                if (item.isImage()) filtered.add(item);
            } else if (activeSearchFilter == 2) {
                if (item.isVideo()) filtered.add(item);
            } else if (activeSearchFilter == 3) {
                if (item.isAudio()) filtered.add(item);
            } else if (activeSearchFilter == 4) {
                String n = item.name != null ? item.name.toLowerCase(Locale.ROOT) : "";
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
            int softBg = AccentPalette.getSoftBg(this);
            tv.setBackground(ThemeHelper.rippleRounded(this, softBg, 11f));
            tv.setTextColor(ThemeHelper.contrastColorFor(softBg));
            tv.setTypeface(null, Typeface.BOLD);
        } else {
            tv.setBackgroundResource(R.drawable.bg_fy_chip_outlined_14);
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

    private View currentActivePane;

    private void prepareInWindowHostVisible() {
        if (inWindowHost == null) return;
        MotionSpec.resetViewTransform(inWindowHost);
        inWindowHost.setVisibility(View.VISIBLE);
    }

    private void notifyInactivePaneControllers(View keepPane) {
        if (folderPane != null && folderPane.getView() != keepPane) folderPane.onHide();
        if (appsPane != null && appsPane.getView() != keepPane) appsPane.onHide();
        if (trashPane != null && trashPane.getView() != keepPane) trashPane.onHide();
        if (cleanReviewPane != null && cleanReviewPane.getView() != keepPane) cleanReviewPane.onHide();
        if (settingsPane != null && settingsPane.getView() != keepPane) settingsPane.onHide();
        if (appearancePane != null && appearancePane.getView() != keepPane) appearancePane.onHide();
    }

    private void hidePaneIfOther(View pane, View keepA, View keepB) {
        if (pane != null && pane != keepA && pane != keepB) {
            pane.animate().cancel();
            pane.setTranslationX(0f);
            pane.setTranslationY(0f);
            pane.setAlpha(1f);
            pane.setVisibility(View.GONE);
        }
    }

    private void hideInactivePaneViews(View keepA, View keepB) {
        if (cleanPane != null) hidePaneIfOther(cleanPane.getView(), keepA, keepB);
        if (storagePane != null) hidePaneIfOther(storagePane.getView(), keepA, keepB);
        if (folderPane != null) hidePaneIfOther(folderPane.getView(), keepA, keepB);
        if (appsPane != null) hidePaneIfOther(appsPane.getView(), keepA, keepB);
        if (trashPane != null) hidePaneIfOther(trashPane.getView(), keepA, keepB);
        if (cleanReviewPane != null) hidePaneIfOther(cleanReviewPane.getView(), keepA, keepB);
        if (settingsPane != null) hidePaneIfOther(settingsPane.getView(), keepA, keepB);
        if (appearancePane != null) hidePaneIfOther(appearancePane.getView(), keepA, keepB);
        if (destPickerPane != null) hidePaneIfOther(destPickerPane.getView(), keepA, keepB);
    }

    private boolean useDepthZForPane(View pane) {
        if (pane == null) return false;
        return (settingsPane != null && pane == settingsPane.getView())
                || (appearancePane != null && pane == appearancePane.getView())
                || (trashPane != null && pane == trashPane.getView())
                || (cleanPane != null && pane == cleanPane.getView())
                || (cleanReviewPane != null && pane == cleanReviewPane.getView())
                || (storagePane != null && pane == storagePane.getView());
    }

    private void showInWindowPane(View targetPane) {
        if (inWindowHost == null || targetPane == null) return;
        final View prevPane = (inWindowHost.getVisibility() == View.VISIBLE
                && currentActivePane != null
                && currentActivePane != targetPane
                && currentActivePane.getVisibility() == View.VISIBLE)
                ? currentActivePane : null;
        final boolean useDepthZ = useDepthZForPane(targetPane);
        final View homeRootView = findViewById(R.id.home_root);

        notifyInactivePaneControllers(targetPane);
        hideInactivePaneViews(targetPane, prevPane);
        currentActivePane = targetPane;
        targetPane.bringToFront();

        if (prevPane == null) {
            // Home -> Pane: Material 3 Shared Axis Z (depth) or Shared Axis X (30dp glide + crossfade)
            MotionSpec.resetViewTransform(targetPane);
            targetPane.setVisibility(View.VISIBLE);
            prepareInWindowHostVisible();
            if (homeRootView != null && !MotionSpec.isReducedMotion(this)) {
                homeRootView.animate().cancel();
                if (useDepthZ) {
                    homeRootView.setTranslationX(0f);
                    homeRootView.animate()
                            .scaleX(0.96f)
                            .scaleY(0.96f)
                            .setDuration(MotionSpec.DUR_M3_SHARED_AXIS)
                            .setInterpolator(MotionSpec.M3_STANDARD_SPATIAL)
                            .withLayer()
                            .setListener(null)
                            .start();
                } else {
                    float shift = ThemeHelper.dp(this, 28f);
                    homeRootView.setScaleX(1f);
                    homeRootView.setScaleY(1f);
                    homeRootView.animate()
                            .translationX(-shift)
                            .setDuration(MotionSpec.DUR_M3_SHARED_AXIS)
                            .setInterpolator(MotionSpec.M3_STANDARD_SPATIAL)
                            .withLayer()
                            .setListener(null)
                            .start();
                }
            }
            if (useDepthZ) {
                MotionSpec.playSharedAxisZ(inWindowHost, null, true, null);
            } else {
                MotionSpec.playSharedAxisX(inWindowHost, null, true, null);
            }
        } else {
            // Pane -> Pane: choreographed Material 3 Shared Axis X or Z
            prepareInWindowHostVisible();
            final Runnable cleanupPrev = () -> {
                if (prevPane != currentActivePane) {
                    MotionSpec.resetViewTransform(prevPane);
                    prevPane.setVisibility(View.GONE);
                }
            };
            if (useDepthZ) {
                MotionSpec.playSharedAxisZ(targetPane, prevPane, true, cleanupPrev);
            } else {
                MotionSpec.playSharedAxisX(targetPane, prevPane, true, cleanupPrev);
            }
        }
    }

    private void popInWindowPane(View targetPane) {
        if (inWindowHost == null || targetPane == null) return;
        final View outgoingPane = (inWindowHost.getVisibility() == View.VISIBLE
                && currentActivePane != null
                && currentActivePane != targetPane
                && currentActivePane.getVisibility() == View.VISIBLE)
                ? currentActivePane : null;
        final boolean useDepthZ = outgoingPane != null
                ? useDepthZForPane(outgoingPane) : useDepthZForPane(targetPane);

        notifyInactivePaneControllers(targetPane);
        hideInactivePaneViews(targetPane, outgoingPane);
        prepareInWindowHostVisible();
        currentActivePane = targetPane;

        targetPane.bringToFront();
        final Runnable cleanupOut = () -> {
            if (outgoingPane != null && outgoingPane != currentActivePane) {
                MotionSpec.resetViewTransform(outgoingPane);
                outgoingPane.setVisibility(View.GONE);
            }
        };
        if (useDepthZ) {
            MotionSpec.playSharedAxisZ(targetPane, outgoingPane, false, cleanupOut);
        } else {
            MotionSpec.playSharedAxisX(targetPane, outgoingPane, false, cleanupOut);
        }
    }

    private void ensureFolderPane() {
        if (folderPane == null && inWindowHost != null) {
            folderPane = new FolderPaneController(this, inWindowHost, this::exitFolderPane);
            folderPane.setOnDataMutated(this::markDataMutatedKeepCleanCache);
            folderPane.getView().setVisibility(View.GONE);
            inWindowHost.addView(folderPane.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
    }

    private void hideAllInWindowPanes() {
        currentActivePane = null;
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

    private void prepareFolderPaneShell() {
        if (inWindowHost == null) return;
        folderReturnTab = (activeTab == TAB_STORAGE) ? TAB_STORAGE : TAB_HOME;
        activeTab = TAB_FOLDER;
        ensureFolderPane();
    }

    private void revealFolderPaneShell() {
        if (folderPane != null) {
            showInWindowPane(folderPane.getView());
        }
    }

    private void openAppsInWindow(int returnTab) {
        if (inWindowHost == null) return;
        appsReturnTab = returnTab;
        activeTab = TAB_APPS;
        if (appsPane == null) {
            appsPane = new AppsPaneController(this, inWindowHost, this::exitAppsPane);
            appsPane.setOnDataMutated(this::markDataMutated);
            appsPane.getView().setVisibility(View.GONE);
            inWindowHost.addView(appsPane.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        appsPane.onShow();
        showInWindowPane(appsPane.getView());
    }

    private void exitAppsPane() {
        int backTarget = appsReturnTab;
        appsReturnTab = TAB_HOME;
        if (backTarget == TAB_STORAGE) {
            if (appsPane != null) appsPane.onHide();
            openInWindowTab(TAB_STORAGE, true);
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
            trashPane.getView().setVisibility(View.GONE);
            inWindowHost.addView(trashPane.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        trashPane.onShow();
        showInWindowPane(trashPane.getView());
    }

    private void exitTrashPane() {
        if (trashPane != null) trashPane.onHide();
        int backTarget = trashReturnTab;
        trashReturnTab = TAB_HOME;
        if (backTarget == TAB_CLEAN) {
            openInWindowTab(TAB_CLEAN, true);
        } else if (backTarget == TAB_SETTINGS) {
            openSettingsInWindow(true);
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
            cleanReviewPane.getView().setVisibility(View.GONE);
            inWindowHost.addView(cleanReviewPane.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        cleanReviewPane.open(type, title);
        showInWindowPane(cleanReviewPane.getView());
    }

    private void exitCleanReviewPane() {
        if (cleanReviewPane != null) cleanReviewPane.onHide();
        int backTarget = cleanReviewReturnTab;
        cleanReviewReturnTab = TAB_CLEAN;
        if (backTarget == TAB_STORAGE) openInWindowTab(TAB_STORAGE, true);
        else openInWindowTab(TAB_CLEAN, true);
    }

    private void openSettingsInWindow() {
        openSettingsInWindow(false);
    }

    private void openSettingsInWindow(boolean isBack) {
        if (inWindowHost == null) return;
        activeTab = TAB_SETTINGS;
        if (settingsPane == null) {
            settingsPane = new SettingsPaneController(
                    this, inWindowHost,
                    this::closeInWindowTab,
                    () -> openAppearanceInWindow(TAB_SETTINGS),
                    () -> openTrashInWindow(TAB_SETTINGS));
            settingsPane.getView().setVisibility(View.GONE);
            inWindowHost.addView(settingsPane.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        settingsPane.onShow();
        if (isBack) popInWindowPane(settingsPane.getView());
        else showInWindowPane(settingsPane.getView());
    }

    private void openAppearanceInWindow(int returnTab) {
        if (inWindowHost == null) return;
        appearanceReturnTab = returnTab;
        activeTab = TAB_APPEARANCE;
        if (appearancePane == null) {
            appearancePane = new AppearancePaneController(this, inWindowHost, this::exitAppearancePane);
            appearancePane.getView().setVisibility(View.GONE);
            inWindowHost.addView(appearancePane.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        appearancePane.onShow();
        showInWindowPane(appearancePane.getView());
    }

    private void exitAppearancePane() {
        if (appearancePane != null) appearancePane.onHide();
        int backTarget = appearanceReturnTab;
        appearanceReturnTab = TAB_HOME;
        if (backTarget == TAB_SETTINGS) openSettingsInWindow(true);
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
            destPickerPane.getView().setVisibility(View.GONE);
            inWindowHost.addView(destPickerPane.getView(), new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        destPickerPane.open(paths, isMove, totalBytes);
        showInWindowPane(destPickerPane.getView());
    }

    private void exitDestinationPickerPane() {
        int backTarget = destPickerReturnTab;
        destPickerReturnTab = TAB_HOME;
        if (backTarget == TAB_FOLDER && folderPane != null) {
            activeTab = TAB_FOLDER;
            folderPane.refreshActiveList();
            popInWindowPane(folderPane.getView());
        } else if (backTarget == TAB_CLEAN) {
            openInWindowTab(TAB_CLEAN, true);
        } else if (backTarget == TAB_STORAGE) {
            openInWindowTab(TAB_STORAGE, true);
        } else {
            closeInWindowTab();
        }
    }

    private void exitFolderPane() {
        if (folderPane != null) folderPane.onHide();
        int backTarget = folderReturnTab;
        folderReturnTab = TAB_HOME;
        if (backTarget == TAB_STORAGE) {
            openInWindowTab(TAB_STORAGE, true);
        } else {
            closeInWindowTab();
        }
    }

    private void openCategory(String category, String title) {
        if (imageOverlay != null && imageOverlay.isShowing()) {
            imageOverlay.closeImmediate();
        }
        prepareFolderPaneShell();
        if (folderPane != null) folderPane.openCategory(category, title);
        revealFolderPaneShell();
    }

    private void openFavoritesInWindow(String title) {
        prepareFolderPaneShell();
        if (folderPane != null) folderPane.openFavorites(title);
        revealFolderPaneShell();
    }

    private void openFolder(String path, String title) {
        prepareFolderPaneShell();
        if (folderPane != null) folderPane.openFolder(path, title);
        revealFolderPaneShell();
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
        openInWindowTab(tab, false);
    }

    private void openInWindowTab(int tab, boolean isBack) {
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
                        () -> openInWindowTab(TAB_STORAGE, false)
                );
                cleanPane.setOnOpenTrash(() -> openTrashInWindow(TAB_CLEAN));
                cleanPane.setOnOpenReview((type, title) -> openCleanReviewInWindow(type, title, TAB_CLEAN));
                cleanPane.setOnDataMutated(this::markDataMutated);
                cleanPane.getView().setVisibility(View.GONE);
                inWindowHost.addView(cleanPane.getView(), new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            }
            cleanDirty = false;
            cleanPane.onShow();
            if (isBack) popInWindowPane(cleanPane.getView());
            else showInWindowPane(cleanPane.getView());
        } else if (tab == TAB_STORAGE) {
            if (storagePane == null) {
                storagePane = new StoragePaneController(
                        this,
                        inWindowHost,
                        () -> openInWindowTab(TAB_CLEAN, true),
                        () -> openInWindowTab(TAB_CLEAN, true),
                        this::openCategory
                );
                storagePane.setOnOpenApps(() -> openAppsInWindow(TAB_STORAGE));
                storagePane.setOnOpenReview((type, title) -> openCleanReviewInWindow(type, title, TAB_STORAGE));
                storagePane.getView().setVisibility(View.GONE);
                inWindowHost.addView(storagePane.getView(), new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            }
            storagePane.onShow();
            if (isBack) popInWindowPane(storagePane.getView());
            else showInWindowPane(storagePane.getView());
        }
    }

    private void closeInWindowTab() {
        final View outgoingPane = currentActivePane;
        final boolean useDepthZ = useDepthZForPane(outgoingPane);
        final View homeRootView = findViewById(R.id.home_root);
        activeTab = TAB_HOME;
        currentActivePane = null;
        if (inWindowHost != null && inWindowHost.getVisibility() == View.VISIBLE) {
            MotionSpec.playExitHostToHome(inWindowHost, homeRootView, useDepthZ, () -> {
                if (activeTab == TAB_HOME) {
                    hideAllInWindowPanes();
                    if (homeDirty) {
                        homeDirty = false;
                        lastDashboardRefreshMs = System.currentTimeMillis();
                        refreshDashboard();
                    }
                }
            });
        } else {
            hideAllInWindowPanes();
            MotionSpec.resetViewTransform(homeRootView);
            if (inWindowHost != null) {
                MotionSpec.resetViewTransform(inWindowHost);
                inWindowHost.setVisibility(View.GONE);
            }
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
        v.setTranslationY(0f);
        v.bringToFront();
        v.requestApplyInsets();
        MotionSpec.fadeScaleInOverlay(v, 115L);
    }

    private void hideViewerOverlayView(View v) {
        if (v == null) return;
        MotionSpec.fadeScaleOutOverlay(v, 95L, () -> {
            v.setScaleX(1f);
            v.setScaleY(1f);
            if (imageOverlayHost != null && !isAnyViewerOverlayShowing()) {
                imageOverlayHost.setVisibility(View.GONE);
                ThemeHelper.applySystemBars(this);
            }
        });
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
        pdfOverlay.show(path);
        showViewerOverlayView(pdfOverlay.getView());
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


    private boolean lastMiniAudioVisible = false;
    private String lastMiniAudioPath = null;

    private void updateAudioMiniPlayer(boolean active, String title, String subtitle, Bitmap artwork,
                                       boolean playing, boolean hasNext, int posMs, int durMs) {
        if (audioMiniPlayer == null) return;
        if (!active) {
            MotionSpec.slideOutOpaqueToBottom(audioMiniPlayer, 72f, 170L, null);
            if (lastMiniAudioVisible) {
                lastMiniAudioVisible = false;
                lastMiniAudioPath = null;
                if (folderPane != null) folderPane.syncAudioMiniPlayerState(false);
            }
            return;
        }
        if (audioMiniPlayer.getVisibility() != View.VISIBLE) {
            MotionSpec.slideInOpaqueFromBottom(audioMiniPlayer, 72f, 220L);
        }
        String curAudioPath = MediaPlayerSession.getActivePath();
        if (!lastMiniAudioVisible || (curAudioPath != null && !curAudioPath.equals(lastMiniAudioPath))) {
            lastMiniAudioVisible = true;
            lastMiniAudioPath = curAudioPath;
            if (folderPane != null) folderPane.syncAudioMiniPlayerState(true);
        }
        int accent = AccentPalette.getAccentColor(this);
        if (btnMiniPlayWrap != null && btnMiniPlayWrap.getBackground() != null) {
            btnMiniPlayWrap.getBackground().mutate().setTint(accent);
        }
        if (tvMiniTitle != null) tvMiniTitle.setText(title != null && !title.isEmpty() ? title : "Audio");
        if (tvMiniSub != null) tvMiniSub.setText(subtitle != null && !subtitle.isEmpty() ? subtitle : (playing ? "Playing" : "Paused"));
        if (btnMiniPlay != null) {
            btnMiniPlay.setImageResource(playing ? R.drawable.ic_fl_pause : R.drawable.ic_fl_play);
            if (miniEqView != null) miniEqView.setPlaying(playing);
        }
        if (btnMiniNext != null) {
            btnMiniNext.setAlpha(hasNext ? 1f : 0.35f);
            btnMiniNext.setEnabled(hasNext);
        }
        if (miniWavyProgress != null) {
            miniWavyProgress.setColors(AccentPalette.getHeroGaugeAccent(this), AccentPalette.getHeroTrack(this));
            miniWavyProgress.setWaveActive(playing);
            miniWavyProgress.setProgress(durMs > 0 ? Math.max(0f, Math.min(1f, (float) posMs / (float) durMs)) : 0f);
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
                ivMiniArt.setImageResource(R.drawable.ic_fl_music);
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
