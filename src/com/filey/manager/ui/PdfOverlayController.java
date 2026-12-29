package com.filey.manager.ui;

import com.filey.manager.util.FileyThemeEngine;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import java.util.Arrays;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import com.filey.manager.ui.view.KoshBottomSheet;
import com.filey.manager.engine.PdfTextExtractor;
import android.graphics.RectF;
import com.filey.manager.ui.view.PdfTextSelectionOverlay;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import android.widget.ScrollView;
import android.graphics.Paint;
import android.graphics.Matrix;
import android.content.Context;
import android.content.ClipboardManager;
import android.content.ClipData;
import android.media.MediaScannerConnection;
import android.app.Activity;
import android.view.LayoutInflater;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.text.InputType;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import java.util.concurrent.atomic.AtomicInteger;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.data.FavoritesStore;
import com.filey.manager.engine.FileOps;
import com.filey.manager.model.FileItem;
import com.filey.manager.ui.view.KoshDialog;
import com.filey.manager.ui.view.PdfAnnotationView;
import com.filey.manager.ui.view.PdfVerticalZoomLayout;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.ArrayList;

/**
 * Flagship PDF Viewer (Google-Files Layout + 3D Book-Style Page-Flip):
 * - Vertical Mode (default): Edge-to-edge continuous scroll + right-edge compact "1/7" + Up/Down draggable scrubber
 * - Horizontal Mode: Hardware-accelerated 3D Book-Style page-turn (left spine pivot + rotationY + dynamic fold shadow)
 * - Bottom-right Filey-accent Edit/Markup FAB with full Pen/Highlighter/Eraser/Undo/Redo/Save Copy
 * - Tap anywhere to hide/show top bar & Edit FAB cleanly
 */
public class PdfOverlayController {
    public static final String EXTRA_PATH = "extra_path";

    private static final int[] PEN_COLORS = new int[] {
            0xFFE53935, // Crimson Red
            0xFF1E88E5, // Cobalt Blue
            0xFF111111, // Ink Black
            0xFF2E7D32  // Forest Green
    };
    private static final int[] HIGHLIGHTER_COLORS = new int[] {
            0x7AFFCA28, // Warm Amber
            0x7A66BB6A, // Mint Green
            0x7AFF8A65  // Coral Peach
    };

    private static final long BOOK_FLIP_DURATION_MS = 205L;
    private static final long HORIZ_PILL_HIDE_MS = 1600L;

    private final Activity activity;
    private final View rootView;
    private final Runnable onClose;
    private Runnable onDataMutated;
    private boolean showing = false;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object rendererLock = new Object();

    private ParcelFileDescriptor pfd;
    private PdfRenderer renderer;

    private PdfVerticalZoomLayout verticalZoomHost;
    private PdfTextSelectionOverlay textSelectionOverlay;
    private final Map<Integer, List<PdfTextExtractor.TextSpan>> pageSpansCache = new HashMap<>();
    private ListView verticalList;
    private PdfVerticalAdapter verticalAdapter;
    private CategoryFastScroller fastScroller;

    private View bookStage;
    private ZoomImageView pageView;
    private View underShadow;
    private FrameLayout flipOverlay;
    private ImageView ivFlipPage;
    private View vFlipShadow;
    private PdfAnnotationView annotationView;

    private TextView tvHorizPill, btnSaveCopy;
    private View topContainer, viewActions, markupBar, btnEditFab;
    private ImageView ivStar, ivEditFab;

    // Markup toolbar views
    private View btnPen, btnHi, btnEraser, btnUndo, btnRedo, btnVis;
    private ImageView ivPen, ivHi, ivEraser, ivUndo, ivRedo, ivVis;
    private View vPenColorBar, vHiColorBar;

    private File pdfFile;
    private int totalPages = 0;
    private View pdfSearchBar;
    private EditText etPdfSearch;
    private TextView tvPdfSearchCount;
    private boolean pdfSearchOpen = false;
    private String[] pdfPageTextCache;
    private final List<Integer> pdfSearchMatches = new ArrayList<>();
    private int pdfSearchMatchIdx = -1;
    private final AtomicInteger pdfSearchSeq = new AtomicInteger(0);
    private Runnable pendingPdfSearch;
    private int currentPage = 0;
    private float currentVerticalZoom = 1.0f;
    private final java.util.concurrent.atomic.AtomicInteger crispViewportSeq = new java.util.concurrent.atomic.AtomicInteger(0);
    private Bitmap currentBitmap;
    private boolean horizontalMode = false;
    private boolean nightMode = false;
    private static final ColorMatrixColorFilter NIGHT_PDF_FILTER = new ColorMatrixColorFilter(new ColorMatrix(new float[]{
            -1f,  0f,  0f, 0f, 242f,
             0f, -1f,  0f, 0f, 240f,
             0f,  0f, -1f, 0f, 235f,
             0f,  0f,  0f, 1f,   0f
    }));
    private boolean chromeVisible = true;
    private boolean editMode = false;
    private boolean savingCopy = false;
    private boolean flipping = false;
    private ValueAnimator activeFlipAnim;
    private boolean liveDragForward = true;
    private int liveDragTargetPage = -1;
    private Bitmap liveDragOutgoing;
    private Bitmap liveDragIncoming;
    private float liveDragProgress = 0f;
    private float liveDragTouchY = 0.5f;
    private int penColorIdx = 0;
    private int hiColorIdx = 0;

    // Memory-aware LRU bitmap cache (up to 44 MB) for ultra-crisp High-DPI pages without OOM
    private final LruCache<Integer, Bitmap> pageCache = new LruCache<Integer, Bitmap>(44 * 1024) {
        @Override
        protected int sizeOf(Integer key, Bitmap value) {
            return value == null ? 1 : Math.max(1, value.getByteCount() / 1024);
        }
    };
    private final Set<Integer> inFlightPages = Collections.synchronizedSet(new HashSet<>());
    private float[] pageAspectRatios;

    private final Runnable hideHorizPillRunnable = () -> {
        if (tvHorizPill != null && horizontalMode && !editMode) {
            tvHorizPill.animate().alpha(0f).setDuration(220L).start();
        }
    };

    public PdfOverlayController(Activity activity, ViewGroup parent, Runnable onClose) {
        this.activity = activity;
        this.onClose = onClose;
        this.rootView = LayoutInflater.from(activity).inflate(R.layout.activity_pdf_viewer, parent, false);
        AccentPalette.applyToTree(this.rootView);
        this.rootView.setClickable(true);

        topContainer = rootView.findViewById(R.id.pdf_top_container);
        ThemeHelper.applyOverlayBarInsets(topContainer, null);
        verticalZoomHost = rootView.findViewById(R.id.pdf_vertical_zoom_host);
        verticalList = rootView.findViewById(R.id.pdf_vertical_list);
        if (topContainer != null) {
            topContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or2, ob) -> {
                int h = b - t;
                if (h > 0 && h != (ob - ot)) {
                    syncTopBarClearance(h);
                }
            });
        }
        verticalZoomHost.attachListView(verticalList);
        fastScroller = rootView.findViewById(R.id.pdf_fast_scroller);
        bookStage = rootView.findViewById(R.id.pdf_book_stage);
        textSelectionOverlay = rootView.findViewById(R.id.pdf_text_selection_overlay);
        if (textSelectionOverlay != null) {
            textSelectionOverlay.setOnOpenReaderListener(this::openSelectableTextSheet);
        }
        pageView = rootView.findViewById(R.id.pdf_page_view);
        underShadow = rootView.findViewById(R.id.pdf_under_shadow);
        flipOverlay = rootView.findViewById(R.id.pdf_flip_overlay);
        ivFlipPage = rootView.findViewById(R.id.iv_pdf_flip_page);
        vFlipShadow = rootView.findViewById(R.id.v_pdf_flip_shadow);
        annotationView = rootView.findViewById(R.id.pdf_annotation_view);

        tvHorizPill = rootView.findViewById(R.id.tv_pdf_horiz_pill);
        viewActions = rootView.findViewById(R.id.pdf_view_actions);
        btnSaveCopy = rootView.findViewById(R.id.btn_pdf_save_copy);
        markupBar = rootView.findViewById(R.id.pdf_markup_bar);
        if (markupBar != null) markupBar.setBackground(FileyThemeEngine.rounded(activity, AccentPalette.getHeroContainer(activity), 36f));
        btnEditFab = rootView.findViewById(R.id.btn_pdf_edit_fab);
        ivEditFab = rootView.findViewById(R.id.iv_pdf_edit_fab);
        ivStar = rootView.findViewById(R.id.iv_pdf_star);

        btnPen = rootView.findViewById(R.id.btn_markup_pen);
        btnHi = rootView.findViewById(R.id.btn_markup_highlighter);
        btnEraser = rootView.findViewById(R.id.btn_markup_eraser);
        btnUndo = rootView.findViewById(R.id.btn_markup_undo);
        btnRedo = rootView.findViewById(R.id.btn_markup_redo);
        btnVis = rootView.findViewById(R.id.btn_markup_visibility);
        ivPen = rootView.findViewById(R.id.iv_markup_pen);
        ivHi = rootView.findViewById(R.id.iv_markup_highlighter);
        ivEraser = rootView.findViewById(R.id.iv_markup_eraser);
        ivUndo = rootView.findViewById(R.id.iv_markup_undo);
        ivRedo = rootView.findViewById(R.id.iv_markup_redo);
        ivVis = rootView.findViewById(R.id.iv_markup_visibility);
        vPenColorBar = rootView.findViewById(R.id.v_pen_color_bar);
        vHiColorBar = rootView.findViewById(R.id.v_hi_color_bar);

        annotationView.bindZoomView(pageView);
        annotationView.setOnHistoryChangedListener(this::updateUndoRedoUi);

        // Style Filey-accent Edit FAB & Save Copy pill
        int accent = AccentPalette.getAccentColor(activity);
        int onAccent = AccentPalette.getOnAccentColor(activity);

        GradientDrawable fabBg = new GradientDrawable();
        fabBg.setColor(accent);
        fabBg.setCornerRadius(ThemeHelper.dp(activity, 16f));
        btnEditFab.setBackground(fabBg);
        ivEditFab.setColorFilter(onAccent);

        GradientDrawable saveBg = new GradientDrawable();
        saveBg.setColor(accent);
        saveBg.setCornerRadius(ThemeHelper.dp(activity, 17f));
        btnSaveCopy.setBackground(saveBg);
        btnSaveCopy.setTextColor(onAccent);

        // Configure right-edge compact "1/7" + Up/Down scrubber for PDFs
        fastScroller.setMinItemsToShow(2);
        fastScroller.setTrackPaddingDp(66f, 92f);
        fastScroller.attach(verticalList, pos -> (pos + 1) + "/" + Math.max(1, totalPages));
        fastScroller.setScrollListenerDelegate(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {}

            @Override
            public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                if (!horizontalMode && !editMode && totalPages > 0 && visibleItemCount > 0) {
                    int mid = Math.min(totalPages - 1, firstVisibleItem);
                    if (view.getChildCount() > 1) {
                        View firstChild = view.getChildAt(0);
                        if (firstChild != null && firstChild.getBottom() < view.getHeight() / 3) {
                            mid = Math.min(totalPages - 1, firstVisibleItem + 1);
                        }
                    }
                    if (mid != currentPage) {
                        currentPage = mid;
                        annotationView.setCurrentPage(currentPage);
                    }
                }
            }
        });

        // Subtle fold shadow gradient for 3D book-turn leaf
        GradientDrawable foldGrad = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x55000000, 0x1A000000, 0x00000000, 0x22000000});
        vFlipShadow.setBackground(foldGrad);

        View btnBack = rootView.findViewById(R.id.btn_pdf_back);
        View btnShare = rootView.findViewById(R.id.btn_pdf_share);
        View btnStar = rootView.findViewById(R.id.btn_pdf_star);
        View btnMore = rootView.findViewById(R.id.btn_pdf_more);

        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnShare);
        ThemeHelper.applyPressScale(btnStar);
        ThemeHelper.applyPressScale(btnMore);
        ThemeHelper.applyPressScale(btnEditFab);
        ThemeHelper.applyPressScale(btnSaveCopy);
        ThemeHelper.applyPressScale(tvHorizPill);

        
        btnBack.setOnClickListener(v -> {
            if (editMode) setEditMode(false);
            else close();
        });
        btnShare.setOnClickListener(v ->
                FileOps.shareFiles(activity, Collections.singletonList(pdfFile.getAbsolutePath())));
        btnStar.setOnClickListener(v -> {
            boolean starred = FavoritesStore.get(activity).toggle(pdfFile.getAbsolutePath());
            applyStarState(starred);
        });
        btnMore.setOnClickListener(v -> {
            FileItem item = FileItem.fromFile(pdfFile, "application/pdf");
            FileActionMenuHelper.ExtraAction modeToggle = new FileActionMenuHelper.ExtraAction(
                    horizontalMode ? R.drawable.ic_lu_list : R.drawable.ic_lu_layers,
                    horizontalMode ? "Vertical" : "Book view",
                    () -> {
                        horizontalMode = !horizontalMode;
                        AppPrefs.setPdfHorizontalMode(activity, horizontalMode);
                        applyReadingMode();
                        Toast.makeText(activity,
                                horizontalMode ? "Book flip mode" : "Vertical scroll mode",
                                Toast.LENGTH_SHORT).show();
                    });
            FileActionMenuHelper.ExtraAction nightToggle = new FileActionMenuHelper.ExtraAction(
                    R.drawable.ic_lu_eye,
                    nightMode ? "Day mode" : "Night mode",
                    this::toggleNightReadingMode);
            FileActionMenuHelper.ExtraAction jumpAction = new FileActionMenuHelper.ExtraAction(
                    R.drawable.ic_fl_search,
                    "Go to page",
                    this::showJumpToPageDialog);
            FileActionMenuHelper.showForViewer(activity, item, false,
                    Arrays.asList(modeToggle, nightToggle, jumpAction),
                    () -> { if (pdfFile == null || !pdfFile.exists()) close(); },
                    (oldFile, newFile) -> {
                        pdfFile = newFile;
                        TextView titleTv = rootView.findViewById(R.id.tv_pdf_title);
                        if (titleTv != null) titleTv.setText(newFile.getName());
                    });
        });

        // Tap PDF to toggle immersive reading chrome; vertical zoom upgrades visible pages to Ultra-HD
        pageView.setOnSingleTapListener(() -> {
            if (!editMode && !flipping) toggleChrome();
        });
        verticalZoomHost.setOnSingleTapListener(() -> {
            if (!editMode) toggleChrome();
        });
        pageView.setMaxScale(8.0f);
        pageView.setVectorRegionRenderer((nL, nT, nR, nB, outW, outH) ->
                renderVectorPageCropSync(currentPage, nL, nT, nR, nB, outW, outH));

        View btnPdfSearch = rootView.findViewById(R.id.btn_pdf_search);
        pdfSearchBar = rootView.findViewById(R.id.pdf_search_bar);
        etPdfSearch = rootView.findViewById(R.id.et_pdf_search);
        tvPdfSearchCount = rootView.findViewById(R.id.tv_pdf_search_count);
        View btnPdfSearchPrev = rootView.findViewById(R.id.btn_pdf_search_prev);
        View btnPdfSearchNext = rootView.findViewById(R.id.btn_pdf_search_next);
        View btnPdfSearchClose = rootView.findViewById(R.id.btn_pdf_search_close);
        if (btnPdfSearch != null) {
            ThemeHelper.applyPressScale(btnPdfSearch);
            btnPdfSearch.setOnClickListener(v -> openPdfSearch());
        }
        if (btnPdfSearchPrev != null) {
            ThemeHelper.applyPressScale(btnPdfSearchPrev);
            btnPdfSearchPrev.setOnClickListener(v -> stepPdfSearchMatch(-1));
        }
        if (btnPdfSearchNext != null) {
            ThemeHelper.applyPressScale(btnPdfSearchNext);
            btnPdfSearchNext.setOnClickListener(v -> stepPdfSearchMatch(1));
        }
        if (btnPdfSearchClose != null) {
            ThemeHelper.applyPressScale(btnPdfSearchClose);
            btnPdfSearchClose.setOnClickListener(v -> closePdfSearch());
        }
        if (etPdfSearch != null) {
            etPdfSearch.setOnEditorActionListener((v, actionId, ev) -> {
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                    runPdfSearchNow(etPdfSearch.getText().toString().trim());
                    return true;
                }
                return false;
            });
            etPdfSearch.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence cs, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence cs, int a, int b, int c) {}
                @Override public void afterTextChanged(Editable e) {
                    final String q = e != null ? e.toString().trim() : "";
                    if (pendingPdfSearch != null) main.removeCallbacks(pendingPdfSearch);
                    if (q.isEmpty()) {
                        pdfSearchSeq.incrementAndGet();
                        pdfSearchMatches.clear();
                        pdfSearchMatchIdx = -1;
                        if (tvPdfSearchCount != null) tvPdfSearchCount.setText("");
                        return;
                    }
                    pendingPdfSearch = () -> runPdfSearchNow(q);
                    main.postDelayed(pendingPdfSearch, 240L);
                }
            });
        }
        View btnSelectText = rootView.findViewById(R.id.btn_pdf_select_text);
        if (btnSelectText != null) {
            btnSelectText.setOnClickListener(v -> openSelectableTextSheet());
        }
        pageView.setOnLongPressListener((x, y) -> startDirectTextSelectionBook(x, y));
        verticalZoomHost.setOnLongPressListener((x, y) -> startDirectTextSelectionVertical(x, y));

        verticalZoomHost.setOnZoomChangeListener(scale -> {
            if (textSelectionOverlay != null) textSelectionOverlay.clearSelection();
            currentVerticalZoom = scale;
            if (!horizontalMode && !editMode && scale >= 1.45f) {
                upgradeVisibleVerticalPagesForZoom(scale);
            }
        });
        verticalZoomHost.setOnViewportSettledListener((scale, panX, panY, viewW, viewH) -> {
            if (!horizontalMode && !editMode && scale > 1.15f) {
                renderVerticalCrispViewportAsync(scale, panX, panY, viewW, viewH);
            }
        });

        // Horizontal 3D Book-Style Page-Flip on swipe left/right
        pageView.setOnSwipeListener(new ZoomImageView.OnSwipeListener() {
            @Override
            public void onSwipeLeft() {
                if (!editMode && horizontalMode && currentPage < totalPages - 1) {
                    flipToPage(currentPage + 1, true);
                }
            }

            @Override
            public void onSwipeRight() {
                if (!editMode && horizontalMode && currentPage > 0) {
                    flipToPage(currentPage - 1, false);
                }
            }
        });
        pageView.setOnPageDragListener(new ZoomImageView.OnPageDragListener() {
            @Override
            public boolean onPageDragStart(boolean forward) {
                return beginInteractivePageDrag(forward);
            }

            @Override
            public void onPageDragProgress(float progress, float touchYNorm) {
                updateInteractivePageDrag(progress, touchYNorm);
            }

            @Override
            public void onPageDragEnd(boolean commit, float velocityX) {
                finishInteractivePageDrag(commit, velocityX);
            }
        });

        tvHorizPill.setOnClickListener(v -> showJumpToPageDialog());
        btnEditFab.setOnClickListener(v -> setEditMode(true));
        btnSaveCopy.setOnClickListener(v -> saveAnnotatedCopy());

        // Markup toolbar controls
        btnPen.setOnClickListener(v -> {
            if (annotationView.getActiveTool() == PdfAnnotationView.TOOL_PEN) {
                penColorIdx = (penColorIdx + 1) % PEN_COLORS.length;
                annotationView.setPenColor(PEN_COLORS[penColorIdx]);
                vPenColorBar.setBackgroundColor(PEN_COLORS[penColorIdx]);
            } else {
                annotationView.setActiveTool(PdfAnnotationView.TOOL_PEN);
            }
            updateMarkupToolUi();
        });
        btnHi.setOnClickListener(v -> {
            if (annotationView.getActiveTool() == PdfAnnotationView.TOOL_HIGHLIGHTER) {
                hiColorIdx = (hiColorIdx + 1) % HIGHLIGHTER_COLORS.length;
                annotationView.setHighlighterColor(HIGHLIGHTER_COLORS[hiColorIdx]);
                vHiColorBar.setBackgroundColor(0xFF000000 | (HIGHLIGHTER_COLORS[hiColorIdx] & 0x00FFFFFF));
            } else {
                annotationView.setActiveTool(PdfAnnotationView.TOOL_HIGHLIGHTER);
            }
            updateMarkupToolUi();
        });
        btnEraser.setOnClickListener(v -> {
            annotationView.setActiveTool(PdfAnnotationView.TOOL_ERASER);
            updateMarkupToolUi();
        });
        btnUndo.setOnClickListener(v -> annotationView.undo());
        btnRedo.setOnClickListener(v -> annotationView.redo());
        btnVis.setOnClickListener(v -> {
            boolean nextVis = !annotationView.isAnnotationsVisible();
            annotationView.setAnnotationsVisible(nextVis);
            ivVis.setImageResource(nextVis ? R.drawable.ic_lu_eye : R.drawable.ic_lu_eye_off);
            ivVis.setColorFilter(nextVis ? activity.getColor(R.color.fy_hero_text) : AccentPalette.getHeroSubText(activity));
        });

        verticalAdapter = new PdfVerticalAdapter();
        verticalList.setAdapter(verticalAdapter);
    }

    public View getView() { return rootView; }
    public boolean isShowing() { return showing; }
    public void setOnDataMutated(Runnable r) { this.onDataMutated = r; }

    public void show(String path) {
        if (path == null || path.isEmpty()) return;
        closeRendererResources();
        this.pdfFile = new File(path);
        this.showing = true;
        this.editMode = false;
        this.chromeVisible = true;
        this.currentPage = 0;
        this.currentVerticalZoom = 1.0f;
        this.horizontalMode = AppPrefs.isPdfHorizontalMode(activity);

        ((TextView) rootView.findViewById(R.id.tv_pdf_title)).setText(pdfFile.getName());
        applyStarState(FavoritesStore.get(activity).isFavorite(path));
        if (verticalZoomHost != null) verticalZoomHost.resetZoom();
        topContainer.setVisibility(View.VISIBLE);
        topContainer.setTranslationY(0f);
        topContainer.setAlpha(1f);
        viewActions.setVisibility(View.VISIBLE);
        btnSaveCopy.setVisibility(View.GONE);
        markupBar.setVisibility(View.GONE);
        btnEditFab.setVisibility(View.VISIBLE);
        btnEditFab.setTranslationY(0f);
        btnEditFab.setAlpha(1f);
        annotationView.setEditMode(false);

        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY);
            renderer = new PdfRenderer(pfd);
            totalPages = renderer.getPageCount();
            pageAspectRatios = new float[Math.max(1, totalPages)];
            pdfPageTextCache = new String[Math.max(1, totalPages)];
            closePdfSearch();
            for (int i = 0; i < pageAspectRatios.length; i++) pageAspectRatios[i] = 1.414f;
            applyReadingMode();
        } catch (Exception e) {
            Toast.makeText(activity, "Cannot open PDF", Toast.LENGTH_SHORT).show();
            close();
        }
    }

    public boolean handleBack() {
        if (pdfSearchOpen) {
            closePdfSearch();
            return true;
        }
        if (textSelectionOverlay != null && textSelectionOverlay.hasActiveSelection()) {
            textSelectionOverlay.clearSelection();
            return true;
        }
        if (editMode) {
            setEditMode(false);
            return true;
        }
        close();
        return true;
    }

    public void close() {
        if (!showing) return;
        showing = false;
        ThemeHelper.setImmersiveFullscreen(activity, false);
        ThemeHelper.applySystemBars(activity);
        closeRendererResources();
        if (onClose != null) onClose.run();
    }

    private void closeRendererResources() {
        main.removeCallbacks(hideHorizPillRunnable);
        if (activeFlipAnim != null) {
            activeFlipAnim.cancel();
            activeFlipAnim = null;
        }
        flipping = false;
        inFlightPages.clear();
        pageCache.evictAll();
        pageSpansCache.clear();
        if (textSelectionOverlay != null) textSelectionOverlay.clearSelection();
        if (pageView != null) pageView.setImageDrawable(null);
        if (ivFlipPage != null) ivFlipPage.setImageDrawable(null);
        currentBitmap = null;
        synchronized (rendererLock) {
            try { if (renderer != null) renderer.close(); } catch (Throwable ignored) {}
            renderer = null;
        }
        try { if (pfd != null) pfd.close(); } catch (Throwable ignored) {}
        pfd = null;
        totalPages = 0;
    }

    private void applyReadingMode() {
        if (textSelectionOverlay != null) textSelectionOverlay.clearSelection();
        boolean useSinglePage = horizontalMode || editMode;
        if (verticalZoomHost != null) {
            if (useSinglePage) verticalZoomHost.resetZoom();
            verticalZoomHost.setVisibility(useSinglePage ? View.GONE : View.VISIBLE);
        }
        verticalList.setVisibility(useSinglePage ? View.GONE : View.VISIBLE);
        fastScroller.setVisibility(useSinglePage ? View.GONE : View.VISIBLE);
        bookStage.setVisibility(useSinglePage ? View.VISIBLE : View.GONE);
        tvHorizPill.setVisibility((horizontalMode && !editMode && totalPages > 1) ? View.VISIBLE : View.GONE);

        annotationView.setCurrentPage(currentPage);
        if (useSinglePage) {
            renderCurrentPageImmediate();
            if (horizontalMode && !editMode) {
                flashHorizPill();
            }
        } else {
            int measuredTopH = topContainer != null ? topContainer.getHeight() : 0;
            syncTopBarClearance(measuredTopH);
            verticalAdapter.notifyDataSetChanged();
            verticalList.setSelectionFromTop(currentPage, 0);
            verticalList.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (topContainer != null && topContainer.getHeight() > 0) {
                    syncTopBarClearance(topContainer.getHeight());
                }
                if (currentPage == 0) {
                    verticalList.setSelectionFromTop(0, 0);
                }
                if (totalPages > 1) {
                    fastScroller.showNow(currentPage);
                }
            });
        }
    }

    private void toggleNightReadingMode() {
        nightMode = !nightMode;
        if (pageView != null) pageView.setColorFilter(nightMode ? NIGHT_PDF_FILTER : null);
        if (verticalList != null) {
            for (int i = 0; i < verticalList.getChildCount(); i++) {
                View child = verticalList.getChildAt(i);
                if (child != null && child.getTag() instanceof PageHolder) {
                    ((PageHolder) child.getTag()).iv.setColorFilter(nightMode ? NIGHT_PDF_FILTER : null);
                }
            }
        }
        Toast.makeText(activity, nightMode ? "Night reading mode on" : "Day reading mode on", Toast.LENGTH_SHORT).show();
    }


    private void openPdfSearch() {
        if (pdfSearchBar == null || etPdfSearch == null) return;
        pdfSearchOpen = true;
        MotionSpec.slideInOpaqueFromTop(pdfSearchBar, 56f, 180L);
        etPdfSearch.requestFocus();
        try {
            InputMethodManager imm = (InputMethodManager) activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(etPdfSearch, InputMethodManager.SHOW_IMPLICIT);
        } catch (Throwable ignored) {}
    }

    private void closePdfSearch() {
        pdfSearchSeq.incrementAndGet();
        if (pendingPdfSearch != null) {
            main.removeCallbacks(pendingPdfSearch);
            pendingPdfSearch = null;
        }
        pdfSearchOpen = false;
        pdfSearchMatches.clear();
        pdfSearchMatchIdx = -1;
        if (tvPdfSearchCount != null) tvPdfSearchCount.setText("");
        if (etPdfSearch != null) {
            etPdfSearch.setText("");
            etPdfSearch.clearFocus();
            try {
                InputMethodManager imm = (InputMethodManager) activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.hideSoftInputFromWindow(etPdfSearch.getWindowToken(), 0);
            } catch (Throwable ignored) {}
        }
        MotionSpec.slideOutOpaqueToTop(pdfSearchBar, 56f, 150L);
    }

    private void runPdfSearchNow(final String query) {
        if (pdfFile == null || totalPages <= 0 || query == null || query.isEmpty()) return;
        final int seq = pdfSearchSeq.incrementAndGet();
        final String ql = query.toLowerCase(java.util.Locale.ROOT);
        if (tvPdfSearchCount != null) tvPdfSearchCount.setText("…");
        final File targetFile = pdfFile;
        final int pages = totalPages;
        final String[] cache = pdfPageTextCache;
        io.execute(() -> {
            List<Integer> matches = new ArrayList<>();
            for (int i = 0; i < pages; i++) {
                if (seq != pdfSearchSeq.get()) return;
                String txt = (cache != null && i < cache.length) ? cache[i] : null;
                if (txt == null) {
                    txt = PdfTextExtractor.extractPureJava(targetFile, i);
                    if (txt == null) txt = "";
                    if (cache != null && i < cache.length) cache[i] = txt;
                }
                if (!txt.isEmpty() && txt.toLowerCase(java.util.Locale.ROOT).contains(ql)) {
                    matches.add(i);
                }
            }
            main.post(() -> {
                if (seq != pdfSearchSeq.get() || activity.isFinishing() || activity.isDestroyed()) return;
                pdfSearchMatches.clear();
                pdfSearchMatches.addAll(matches);
                if (matches.isEmpty()) {
                    pdfSearchMatchIdx = -1;
                    if (tvPdfSearchCount != null) tvPdfSearchCount.setText("0/0");
                } else {
                    pdfSearchMatchIdx = 0;
                    if (tvPdfSearchCount != null) tvPdfSearchCount.setText("1/" + matches.size());
                    goToPage(matches.get(0));
                }
            });
        });
    }

    private void stepPdfSearchMatch(int delta) {
        if (pdfSearchMatches.isEmpty()) return;
        int n = pdfSearchMatches.size();
        pdfSearchMatchIdx = (pdfSearchMatchIdx + delta + n) % n;
        if (tvPdfSearchCount != null) tvPdfSearchCount.setText((pdfSearchMatchIdx + 1) + "/" + n);
        goToPage(pdfSearchMatches.get(pdfSearchMatchIdx));
    }

    private void goToPage(int target) {
        if (totalPages <= 0) return;
        int clamped = Math.max(0, Math.min(totalPages - 1, target));
        if (horizontalMode && !editMode && clamped != currentPage) {
            flipToPage(clamped, clamped > currentPage);
            return;
        }
        currentPage = clamped;
        annotationView.setCurrentPage(currentPage);
        if (horizontalMode || editMode) {
            renderCurrentPageImmediate();
            if (horizontalMode && !editMode) flashHorizPill();
        } else {
            verticalList.smoothScrollToPosition(currentPage);
            fastScroller.showNow(currentPage);
        }
    }

    private void flashHorizPill() {
        if (totalPages <= 1 || !horizontalMode || editMode) return;
        tvHorizPill.setText((currentPage + 1) + "/" + totalPages);
        tvHorizPill.setVisibility(View.VISIBLE);
        tvHorizPill.animate().cancel();
        tvHorizPill.animate().alpha(1f).setDuration(140L).start();
        main.removeCallbacks(hideHorizPillRunnable);
        main.postDelayed(hideHorizPillRunnable, HORIZ_PILL_HIDE_MS);
    }

    /**
     * Hardware-accelerated 3D Book-Style Page-Turn animation around the left book spine.
     * - forward = true (Next Page): outgoing page turns smoothly 0deg -> -98deg revealing incoming page underneath.
     * - forward = false (Prev Page): incoming page turns smoothly -98deg -> 0deg over the outgoing page.
     */
    private void finishActiveFlipImmediately() {
        if (activeFlipAnim != null) {
            ValueAnimator anim = activeFlipAnim;
            activeFlipAnim = null;
            anim.end();
        }
    }

    private void flipToPage(final int targetPage, final boolean forward) {
        if (renderer == null || targetPage < 0 || targetPage >= totalPages) return;
        if (flipping) {
            if (activeFlipAnim != null) {
                finishActiveFlipImmediately();
            } else {
                return;
            }
        }
        flipping = true;

        final Bitmap outgoing = currentBitmap;
        Bitmap cachedTarget = pageCache.get(targetPage);
        if (cachedTarget != null && !cachedTarget.isRecycled()) {
            currentPage = targetPage;
            annotationView.setCurrentPage(currentPage);
            flashHorizPill();
            runBookFlipAnimation(outgoing, cachedTarget, forward);
            prefetchAdjacentPages(targetPage);
            return;
        }

        // Render target page off-thread, then immediately trigger smooth 3D book flip
        io.execute(() -> {
            Bitmap targetBmp = renderPageBitmapSync(targetPage);
            main.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (targetBmp == null) {
                    flipping = false;
                    return;
                }
                pageCache.put(targetPage, targetBmp);
                currentPage = targetPage;
                annotationView.setCurrentPage(currentPage);
                flashHorizPill();
                runBookFlipAnimation(outgoing, targetBmp, forward);
                prefetchAdjacentPages(targetPage);
            });
        });
    }

    /**
     * Applies a single real-time 3D paper-fold frame driven either by live finger drag (progress 0..1)
     * or by the release/button ValueAnimator — guaranteeing zero visual jump on finger release.
     */
    private void applyPageCurlFrame(float t, boolean forward, float touchYNorm) {
        float c = Math.max(0f, Math.min(1f, t));
        float foldCurve = (float) Math.sin(c * Math.PI);
        float cornerBias = (touchYNorm - 0.5f) * 2f; // -1 top corner .. +1 bottom corner
        float stageW = Math.max(1f, bookStage.getWidth());
        if (forward) {
            flipOverlay.setRotationY(-108f * c);
            flipOverlay.setRotationX(-3.2f * cornerBias * foldCurve);
            flipOverlay.setScaleY(1f - 0.042f * foldCurve);
            flipOverlay.setTranslationX(-c * stageW * 0.04f);
            flipOverlay.setAlpha(c > 0.86f ? Math.max(0f, 1f - (c - 0.86f) / 0.14f) : 1f);
            vFlipShadow.setAlpha(foldCurve * 0.62f);
            underShadow.setAlpha((1f - c) * 0.30f);
        } else {
            flipOverlay.setRotationY(-108f * (1f - c));
            flipOverlay.setRotationX(-3.2f * cornerBias * foldCurve);
            flipOverlay.setScaleY(1f - 0.042f * foldCurve);
            flipOverlay.setTranslationX(-(1f - c) * stageW * 0.04f);
            flipOverlay.setAlpha(c < 0.14f ? (0.35f + 0.65f * (c / 0.14f)) : 1f);
            vFlipShadow.setAlpha(foldCurve * 0.62f);
            underShadow.setAlpha(c * 0.28f);
        }
    }

    private void resetFlipOverlayState() {
        flipOverlay.setLayerType(View.LAYER_TYPE_NONE, null);
        flipOverlay.setVisibility(View.GONE);
        flipOverlay.setRotationY(0f);
        flipOverlay.setRotationX(0f);
        flipOverlay.setScaleY(1f);
        flipOverlay.setTranslationX(0f);
        flipOverlay.setAlpha(1f);
        ivFlipPage.setImageDrawable(null);
        underShadow.setVisibility(View.GONE);
        underShadow.setAlpha(0f);
    }

    private boolean beginInteractivePageDrag(boolean forward) {
        if (editMode || !horizontalMode || renderer == null || bookStage.getWidth() <= 0) {
            return false;
        }
        if (flipping) {
            if (activeFlipAnim != null) {
                finishActiveFlipImmediately();
            } else {
                return false;
            }
        }
        int target = forward ? (currentPage + 1) : (currentPage - 1);
        if (target < 0 || target >= totalPages) return false;
        Bitmap outgoing = currentBitmap;
        Bitmap incoming = pageCache.get(target);
        if (outgoing == null || outgoing.isRecycled()) return false;
        if (incoming == null || incoming.isRecycled()) {
            // Neighbor not in cache yet: kick off async prefetch and let fling fallback handle if needed
            prefetchAdjacentPages(currentPage);
            return false;
        }

        if (activeFlipAnim != null) {
            activeFlipAnim.cancel();
            activeFlipAnim = null;
        }

        flipping = true;
        liveDragForward = forward;
        liveDragTargetPage = target;
        liveDragOutgoing = outgoing;
        liveDragIncoming = incoming;
        liveDragProgress = 0f;
        liveDragTouchY = 0.5f;

        float density = activity.getResources().getDisplayMetrics().density;
        flipOverlay.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        flipOverlay.setCameraDistance(14000f * density);
        flipOverlay.setPivotX(0f);
        flipOverlay.setPivotY(bookStage.getHeight() * 0.5f);
        alignFlipShadowToPageBounds(forward ? outgoing : incoming);
        flipOverlay.setVisibility(View.VISIBLE);
        underShadow.setVisibility(View.VISIBLE);

        if (forward) {
            pageView.setImageBitmap(incoming);
            ivFlipPage.setImageBitmap(outgoing);
        } else {
            ivFlipPage.setImageBitmap(incoming);
        }
        applyPageCurlFrame(0f, forward, 0.5f);
        return true;
    }

    private void updateInteractivePageDrag(float progress, float touchYNorm) {
        if (!flipping || liveDragTargetPage < 0) return;
        liveDragProgress = progress;
        liveDragTouchY = touchYNorm;
        applyPageCurlFrame(progress, liveDragForward, touchYNorm);
    }

    private void finishInteractivePageDrag(final boolean commit, float velocityX) {
        if (!flipping || liveDragTargetPage < 0) return;
        final float startP = liveDragProgress;
        final float endP = commit ? 1f : 0f;
        final boolean forward = liveDragForward;
        final int targetPage = liveDragTargetPage;
        final Bitmap outgoing = liveDragOutgoing;
        final Bitmap incoming = liveDragIncoming;
        final float touchY = liveDragTouchY;

        float remaining = Math.abs(endP - startP);
        long dur = Math.max(85L, Math.min(180L, (long) (remaining * 210f)));
        if (Math.abs(velocityX) > 1200f) {
            dur = Math.max(70L, (long) (dur * 0.72f));
        }

        activeFlipAnim = ValueAnimator.ofFloat(startP, endP);
        activeFlipAnim.setDuration(dur);
        activeFlipAnim.setInterpolator(new PathInterpolator(0.18f, 0.0f, 0.12f, 1f));
        activeFlipAnim.addUpdateListener(anim -> {
            float t = (float) anim.getAnimatedValue();
            applyPageCurlFrame(t, forward, touchY);
        });
        activeFlipAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (commit) {
                    currentPage = targetPage;
                    currentBitmap = incoming;
                    if (!forward) {
                        pageView.setImageBitmap(incoming);
                    }
                    annotationView.setCurrentPage(currentPage);
                    annotationView.invalidate();
                    flashHorizPill();
                    prefetchAdjacentPages(currentPage);
                } else {
                    // Cancelled drag: smoothly restored outgoing page
                    if (forward && outgoing != null && !outgoing.isRecycled()) {
                        pageView.setImageBitmap(outgoing);
                    }
                }
                resetFlipOverlayState();
                liveDragTargetPage = -1;
                liveDragOutgoing = null;
                liveDragIncoming = null;
                flipping = false;
                activeFlipAnim = null;
            }
        });
        activeFlipAnim.start();
    }

    private void runBookFlipAnimation(final Bitmap outgoing, final Bitmap incoming, final boolean forward) {
        if (outgoing == null || outgoing.isRecycled() || bookStage.getWidth() <= 0) {
            currentBitmap = incoming;
            pageView.setImageBitmap(incoming);
            annotationView.invalidate();
            flipping = false;
            return;
        }

        if (activeFlipAnim != null) {
            activeFlipAnim.cancel();
            activeFlipAnim = null;
        }

        float density = activity.getResources().getDisplayMetrics().density;
        flipOverlay.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        flipOverlay.setCameraDistance(14000f * density);
        flipOverlay.setPivotX(0f); // Left book spine
        flipOverlay.setPivotY(bookStage.getHeight() * 0.5f);
        alignFlipShadowToPageBounds(forward ? outgoing : incoming);
        flipOverlay.setVisibility(View.VISIBLE);
        underShadow.setVisibility(View.VISIBLE);

        if (forward) {
            currentBitmap = incoming;
            pageView.setImageBitmap(incoming);
            annotationView.invalidate();
            ivFlipPage.setImageBitmap(outgoing);
        } else {
            ivFlipPage.setImageBitmap(incoming);
        }
        applyPageCurlFrame(0f, forward, 0.5f);

        activeFlipAnim = ValueAnimator.ofFloat(0f, 1f);
        activeFlipAnim.setDuration(BOOK_FLIP_DURATION_MS);
        activeFlipAnim.setInterpolator(new PathInterpolator(0.18f, 0.0f, 0.12f, 1f));
        activeFlipAnim.addUpdateListener(anim -> {
            float t = (float) anim.getAnimatedValue();
            applyPageCurlFrame(t, forward, 0.5f);
        });
        activeFlipAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (!forward) {
                    currentBitmap = incoming;
                    pageView.setImageBitmap(incoming);
                    annotationView.invalidate();
                }
                resetFlipOverlayState();
                flipping = false;
                activeFlipAnim = null;
            }
        });
        activeFlipAnim.start();
    }

    private void renderCurrentPageImmediate() {
        if (renderer == null || totalPages == 0) return;
        final int idx = currentPage;
        annotationView.setCurrentPage(idx);

        Bitmap cached = pageCache.get(idx);
        if (cached != null && !cached.isRecycled()) {
            currentBitmap = cached;
            pageView.setImageBitmap(cached);
            annotationView.invalidate();
            prefetchAdjacentPages(idx);
            return;
        }

        io.execute(() -> {
            Bitmap bmp = renderPageBitmapSync(idx);
            if (bmp == null) return;
            pageCache.put(idx, bmp);
            main.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (currentPage == idx) {
                    currentBitmap = bmp;
                    pageView.setImageBitmap(bmp);
                    annotationView.invalidate();
                }
                prefetchAdjacentPages(idx);
            });
        });
    }

    private void prefetchAdjacentPages(final int center) {
        int[] neighbors = new int[]{center + 1, center - 1, center + 2};
        for (int n : neighbors) {
            if (n >= 0 && n < totalPages && pageCache.get(n) == null && inFlightPages.add(n)) {
                final int target = n;
                io.execute(() -> {
                    try {
                        Bitmap bmp = renderPageBitmapSync(target);
                        if (bmp != null) pageCache.put(target, bmp);
                    } finally {
                        inFlightPages.remove(target);
                    }
                });
            }
        }
    }

    private int computeCrispTargetWidth(float zoomFactor) {
        int screenW = Math.max(720, activity.getResources().getDisplayMetrics().widthPixels - ThemeHelper.dp(activity, 8f));
        float mult = zoomFactor >= 1.45f ? Math.min(2.8f, Math.max(2.4f, zoomFactor * 1.15f)) : 1.35f;
        int minBase = zoomFactor >= 1.45f ? 2200 : 1100;
        int maxCap = zoomFactor >= 1.45f ? 2800 : 1440;
        return Math.min(maxCap, Math.max(minBase, Math.round(screenW * mult)));
    }

    private void alignFlipShadowToPageBounds(Bitmap bmp) {
        if (vFlipShadow == null || bookStage == null || bmp == null || bmp.getWidth() <= 0 || bmp.getHeight() <= 0) return;
        int sw = bookStage.getWidth();
        int sh = bookStage.getHeight();
        if (sw <= 0 || sh <= 0) return;
        float scale = Math.min((float) sw / bmp.getWidth(), (float) sh / bmp.getHeight());
        int pw = Math.max(1, Math.round(bmp.getWidth() * scale));
        int ph = Math.max(1, Math.round(bmp.getHeight() * scale));
        int left = Math.max(0, (sw - pw) / 2);
        int top = Math.max(0, (sh - ph) / 2);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(pw, ph);
        lp.leftMargin = left;
        lp.topMargin = top;
        vFlipShadow.setLayoutParams(lp);
    }

    private Bitmap renderVectorPageCropSync(int pageIdx, float nL, float nT, float nR, float nB, int outW, int outH) {
        try {
            synchronized (rendererLock) {
                if (renderer == null || pageIdx < 0 || pageIdx >= totalPages) return null;
                PdfRenderer.Page page = renderer.openPage(pageIdx);
                int pw = Math.max(1, page.getWidth());
                int ph = Math.max(1, page.getHeight());
                Bitmap bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                c.drawColor(Color.WHITE);
                Matrix m = new Matrix();
                float sx = outW / Math.max(1f, (nR - nL) * pw);
                float sy = outH / Math.max(1f, (nB - nT) * ph);
                m.setScale(sx, sy);
                m.postTranslate(-nL * pw * sx, -nT * ph * sy);
                page.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                page.close();
                return bmp;
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void renderVerticalCrispViewportAsync(final float scale, final float panX, final float panY,
                                                  final int viewW, final int viewH) {
        if (verticalList == null || verticalZoomHost == null || totalPages <= 0) return;
        int first = verticalList.getFirstVisiblePosition();
        int count = verticalList.getChildCount();
        if (count <= 0) return;

        final java.util.List<float[]> slices = new java.util.ArrayList<>(count);
        int lvLeft = verticalList.getLeft();
        int lvTop = verticalList.getTop();
        for (int i = 0; i < count; i++) {
            View child = verticalList.getChildAt(i);
            if (child == null) continue;
            int pageIdx = first + i;
            if (pageIdx < 0 || pageIdx >= totalPages) continue;
            float sL = (lvLeft + child.getLeft()) * scale + panX;
            float sT = (lvTop + child.getTop()) * scale + panY;
            float sR = (lvLeft + child.getRight()) * scale + panX;
            float sB = (lvTop + child.getBottom()) * scale + panY;
            if (sR <= 0f || sB <= 0f || sL >= viewW || sT >= viewH) continue;
            slices.add(new float[]{pageIdx, sL, sT, sR, sB});
        }
        if (slices.isEmpty()) return;

        float cap = 1600f / Math.max(viewW, viewH);
        final float resScale = cap < 1f ? cap : 1f;
        final int outW = Math.max(64, Math.round(viewW * resScale));
        final int outH = Math.max(64, Math.round(viewH * resScale));
        final int seq = crispViewportSeq.incrementAndGet();

        io.execute(() -> {
            if (seq != crispViewportSeq.get()) return;
            Bitmap composite = null;
            try {
                composite = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(composite);
                Paint whitePaint = new Paint();
                whitePaint.setColor(Color.WHITE);
                synchronized (rendererLock) {
                    if (renderer == null || seq != crispViewportSeq.get()) {
                        composite.recycle();
                        return;
                    }
                    for (float[] sl : slices) {
                        if (seq != crispViewportSeq.get()) {
                            composite.recycle();
                            return;
                        }
                        int pageIdx = (int) sl[0];
                        if (pageIdx < 0 || pageIdx >= totalPages) continue;
                        float oL = sl[1] * resScale;
                        float oT = sl[2] * resScale;
                        float oR = sl[3] * resScale;
                        float oB = sl[4] * resScale;
                        Rect clip = new Rect(
                                Math.max(0, Math.round(oL)),
                                Math.max(0, Math.round(oT)),
                                Math.min(outW, Math.round(oR)),
                                Math.min(outH, Math.round(oB))
                        );
                        if (clip.width() <= 1 || clip.height() <= 1) continue;
                        PdfRenderer.Page page = renderer.openPage(pageIdx);
                        int pw = Math.max(1, page.getWidth());
                        int ph = Math.max(1, page.getHeight());
                        canvas.drawRect(clip, whitePaint);
                        Matrix m = new Matrix();
                        m.setScale((oR - oL) / pw, (oB - oT) / ph);
                        m.postTranslate(oL, oT);
                        page.render(composite, clip, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        page.close();
                    }
                }
                final Bitmap finalBmp = composite;
                main.post(() -> {
                    if (seq != crispViewportSeq.get() || verticalZoomHost == null) {
                        if (!finalBmp.isRecycled()) finalBmp.recycle();
                        return;
                    }
                    verticalZoomHost.setCrispOverlay(finalBmp, scale, panX, panY);
                });
            } catch (Throwable ignored) {
                if (composite != null && !composite.isRecycled()) composite.recycle();
            }
        });
    }

    private void openSelectableTextSheet() {
        if (pdfFile == null || totalPages <= 0) return;
        final int pageIdx = Math.max(0, Math.min(totalPages - 1, currentPage));
        Toast.makeText(activity, "Extracting text from page " + (pageIdx + 1) + "...", Toast.LENGTH_SHORT).show();
        io.execute(() -> {
            String extracted = "";
            try {
                synchronized (rendererLock) {
                    PdfRenderer.Page openPage = null;
                    try {
                        if (renderer != null && android.os.Build.VERSION.SDK_INT >= 35) {
                            openPage = renderer.openPage(pageIdx);
                        }
                        extracted = PdfTextExtractor.extractPageText(openPage, pdfFile, pageIdx);
                    } finally {
                        if (openPage != null) {
                            try { openPage.close(); } catch (Throwable ignored) {}
                        }
                    }
                }
            } catch (Throwable ignored) {}
            final String text = extracted == null ? "" : extracted.trim();
            main.post(() -> {
                if (!showing || activity.isFinishing() || activity.isDestroyed()) return;
                if (text.isEmpty()) {
                    Toast.makeText(activity, "No selectable text found on page " + (pageIdx + 1) + " (scanned image page)", Toast.LENGTH_LONG).show();
                    return;
                }
                PdfTextReaderSheet.show(activity, pageIdx + 1, text);
            });
        });
    }

    private void startDirectTextSelectionBook(float touchX, float touchY) {
        if (editMode || pdfFile == null || totalPages <= 0 || textSelectionOverlay == null) return;
        RectF pageRect = new RectF();
        if (!pageView.getImageDisplayRect(pageRect) || pageRect.width() <= 1f || pageRect.height() <= 1f) return;
        if (!pageRect.contains(touchX, touchY)) return;
        int pageIdx = Math.max(0, Math.min(totalPages - 1, currentPage));
        launchDirectTextSelection(pageIdx, pageRect, touchX, touchY);
    }

    private void startDirectTextSelectionVertical(float touchX, float touchY) {
        if (editMode || pdfFile == null || totalPages <= 0 || textSelectionOverlay == null
                || verticalList == null || verticalZoomHost == null) return;
        float scale = verticalZoomHost.getZoomScale();
        float panX = verticalZoomHost.getPanX();
        float panY = verticalZoomHost.getPanY();
        int first = verticalList.getFirstVisiblePosition();
        int count = verticalList.getChildCount();
        int lvLeft = verticalList.getLeft();
        int lvTop = verticalList.getTop();
        for (int i = 0; i < count; i++) {
            View child = verticalList.getChildAt(i);
            if (child == null) continue;
            int pageIdx = first + i;
            if (pageIdx < 0 || pageIdx >= totalPages) continue;
            float sL = (lvLeft + child.getLeft()) * scale + panX;
            float sT = (lvTop + child.getTop()) * scale + panY;
            float sR = (lvLeft + child.getRight()) * scale + panX;
            float sB = (lvTop + child.getBottom()) * scale + panY;
            if (touchX >= sL && touchX <= sR && touchY >= sT && touchY <= sB) {
                launchDirectTextSelection(pageIdx, new RectF(sL, sT, sR, sB), touchX, touchY);
                return;
            }
        }
    }

    private void launchDirectTextSelection(final int pageIdx, final RectF pageRect,
                                           final float touchX, final float touchY) {
        final List<PdfTextExtractor.TextSpan> cached = pageSpansCache.get(pageIdx);
        if (cached != null) {
            if (cached.isEmpty()) {
                Toast.makeText(activity, "No selectable text on page " + (pageIdx + 1) + " (scanned image)", Toast.LENGTH_SHORT).show();
            } else {
                textSelectionOverlay.refreshThemeColors();
                textSelectionOverlay.startSelectionAt(touchX, touchY, pageRect, cached);
            }
            return;
        }
        io.execute(() -> {
            float pw = 612f;
            float ph = 792f;
            synchronized (rendererLock) {
                if (renderer != null && pageIdx >= 0 && pageIdx < totalPages) {
                    PdfRenderer.Page p = null;
                    try {
                        p = renderer.openPage(pageIdx);
                        pw = Math.max(1f, p.getWidth());
                        ph = Math.max(1f, p.getHeight());
                    } catch (Throwable ignored) {
                    } finally {
                        if (p != null) {
                            try { p.close(); } catch (Throwable ignored) {}
                        }
                    }
                }
            }
            final List<PdfTextExtractor.TextSpan> spans = PdfTextExtractor.extractPageSpans(pdfFile, pageIdx, pw, ph);
            main.post(() -> {
                if ((!showing || activity.isFinishing() || activity.isDestroyed()) || textSelectionOverlay == null) return;
                pageSpansCache.put(pageIdx, spans);
                if (spans == null || spans.isEmpty()) {
                    Toast.makeText(activity, "No selectable text on page " + (pageIdx + 1) + " (scanned image)", Toast.LENGTH_SHORT).show();
                    return;
                }
                textSelectionOverlay.refreshThemeColors();
                textSelectionOverlay.startSelectionAt(touchX, touchY, pageRect, spans);
            });
        });
    }

    private Bitmap renderPageBitmapSync(int idx) {
        return renderPageBitmapAtWidthSync(idx, computeCrispTargetWidth(1.5f));
    }

    private Bitmap renderPageBitmapAtWidthSync(int idx, int desiredW) {
        try {
            synchronized (rendererLock) {
                if (renderer == null || idx < 0 || idx >= totalPages) return null;
                PdfRenderer.Page page = renderer.openPage(idx);
                int pw = Math.max(1, page.getWidth());
                int ph = Math.max(1, page.getHeight());
                float aspect = (float) ph / (float) pw;
                if (pageAspectRatios != null && idx < pageAspectRatios.length) {
                    pageAspectRatios[idx] = aspect;
                }
                int maxH = desiredW >= 2500 ? 3960 : 3400;
                int w = Math.max(600, desiredW);
                int h = Math.max(1, Math.round(w * aspect));
                if (h > maxH) {
                    h = maxH;
                    w = Math.max(1, Math.round(h / aspect));
                }
                Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                c.drawColor(Color.WHITE);
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                page.close();
                return bmp;
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void toggleChrome() {
        setChromeVisible(!chromeVisible);
    }

    private void setChromeVisible(boolean visible) {
        if (chromeVisible == visible) return;
        chromeVisible = visible;
        ThemeHelper.setImmersiveFullscreen(activity, !visible);
        int topH = topContainer.getHeight() > 0 ? topContainer.getHeight() : ThemeHelper.dp(activity, 60f);
        int fabShift = ThemeHelper.dp(activity, 88f);
        if (visible) {
            topContainer.setVisibility(View.VISIBLE);
            topContainer.animate().translationY(0f).alpha(1f).setDuration(180L).start();
            if (!editMode) {
                btnEditFab.setVisibility(View.VISIBLE);
                btnEditFab.animate().translationY(0f).alpha(1f).setDuration(180L).start();
                if (horizontalMode && totalPages > 1) flashHorizPill();
            }
        } else {
            topContainer.animate().translationY(-topH).alpha(0f).setDuration(180L)
                    .withEndAction(() -> {
                        if (!chromeVisible) topContainer.setVisibility(View.GONE);
                    }).start();
            btnEditFab.animate().translationY(fabShift).alpha(0f).setDuration(180L)
                    .withEndAction(() -> {
                        if (!chromeVisible) btnEditFab.setVisibility(View.GONE);
                    }).start();
        }
    }

    private void applyStarState(boolean starred) {
        int color = starred ? AccentPalette.getAccentColor(activity) : activity.getColor(R.color.text_primary);
        ivStar.setColorFilter(color);
    }

    private void setEditMode(boolean enabled) {
        this.editMode = enabled;
        if (enabled && !chromeVisible) setChromeVisible(true);
        annotationView.setEditMode(enabled);
        viewActions.setVisibility(enabled ? View.GONE : View.VISIBLE);
        btnSaveCopy.setVisibility(enabled ? View.VISIBLE : View.GONE);
        if (enabled) {
            MotionSpec.popOutGone(btnEditFab, 150L);
            MotionSpec.slideInOpaqueFromBottom(markupBar, 68f, 180L);
        } else {
            MotionSpec.slideOutOpaqueToBottom(markupBar, 68f, 160L, null);
            MotionSpec.popIn(btnEditFab, MotionSpec.DUR_SHORT);
        }
        applyReadingMode();
        if (enabled) {
            pageView.fitToView();
            annotationView.setActiveTool(PdfAnnotationView.TOOL_PEN);
            annotationView.setPenColor(PEN_COLORS[penColorIdx]);
            annotationView.setHighlighterColor(HIGHLIGHTER_COLORS[hiColorIdx]);
            updateMarkupToolUi();
            updateUndoRedoUi();
        }
    }

    private void syncTopBarClearance(int topBarHeightPx) {
        int fallbackPx = ThemeHelper.dp(activity, 96f);
        int topH = topBarHeightPx > 0 ? topBarHeightPx : fallbackPx;
        int padTop = topH + ThemeHelper.dp(activity, 8f);
        if (verticalList != null && verticalList.getPaddingTop() != padTop) {
            boolean atTop = !horizontalMode && !editMode && currentPage == 0
                    && verticalList.getFirstVisiblePosition() == 0;
            verticalList.setPadding(
                    verticalList.getPaddingLeft(),
                    padTop,
                    verticalList.getPaddingRight(),
                    verticalList.getPaddingBottom());
            if (atTop) {
                verticalList.setSelectionFromTop(0, 0);
            }
        }
        if (tvHorizPill != null && tvHorizPill.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) tvHorizPill.getLayoutParams();
            int wantMargin = topH + ThemeHelper.dp(activity, 10f);
            if (lp.topMargin != wantMargin) {
                lp.topMargin = wantMargin;
                tvHorizPill.setLayoutParams(lp);
            }
        }
        if (fastScroller != null) {
            float density = activity.getResources().getDisplayMetrics().density;
            float topDp = (topH / Math.max(1f, density)) + 8f;
            fastScroller.setTrackPaddingDp(topDp, 92f);
        }
    }

    private void updateMarkupToolUi() {
        int tool = annotationView.getActiveTool();
        boolean dark = ThemeHelper.isNightActive(activity);
        int activeBg = dark ? AccentPalette.getAccentColor(activity) : AccentPalette.getHeroBright(activity);
        int onAccent = dark ? AccentPalette.getOnAccentColor(activity) : 0xFFFFFFFF;
        int inactiveFg = AccentPalette.getHeroSubText(activity);
        int radius = ThemeHelper.dp(activity, 12f);

        applyToolPill(btnPen, ivPen, tool == PdfAnnotationView.TOOL_PEN, activeBg, onAccent, inactiveFg, radius);
        applyToolPill(btnHi, ivHi, tool == PdfAnnotationView.TOOL_HIGHLIGHTER, activeBg, onAccent, inactiveFg, radius);
        applyToolPill(btnEraser, ivEraser, tool == PdfAnnotationView.TOOL_ERASER, activeBg, onAccent, inactiveFg, radius);
    }

    private void applyToolPill(View container, ImageView icon, boolean active, int bgColor, int activeFg, int inactiveFg, int radius) {
        if (active) {
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(bgColor);
            gd.setCornerRadius(radius);
            container.setBackground(gd);
            icon.setColorFilter(activeFg);
        } else {
            container.setBackground(null);
            icon.setColorFilter(inactiveFg);
        }
    }

    private void updateUndoRedoUi() {
        boolean canU = annotationView.canUndo();
        boolean canR = annotationView.canRedo();
        ivUndo.setAlpha(canU ? 1f : 0.32f);
        ivRedo.setAlpha(canR ? 1f : 0.32f);
    }

    private void saveAnnotatedCopy() {
        if (savingCopy || renderer == null) return;
        savingCopy = true;
        btnSaveCopy.setEnabled(false);
        btnSaveCopy.setText("Saving\u2026");

        final File outFile = buildOutputCopyFile(pdfFile);
        io.execute(() -> {
            PdfDocument outDoc = new PdfDocument();
            boolean ok = false;
            try {
                synchronized (rendererLock) {
                    int total = renderer.getPageCount();
                    for (int i = 0; i < total; i++) {
                        PdfRenderer.Page srcPage = renderer.openPage(i);
                        int pw = srcPage.getWidth();
                        int ph = srcPage.getHeight();
                        int bmpW = Math.min(2000, pw * 2);
                        int bmpH = Math.min(2800, ph * 2);
                        Bitmap pageBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888);
                        Canvas bmpCanvas = new Canvas(pageBmp);
                        bmpCanvas.drawColor(0xFFFFFFFF);
                        srcPage.render(pageBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                        srcPage.close();

                        PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(pw, ph, i + 1).create();
                        PdfDocument.Page outPage = outDoc.startPage(info);
                        Canvas c = outPage.getCanvas();
                        c.drawBitmap(pageBmp, null, new Rect(0, 0, pw, ph), null);
                        pageBmp.recycle();

                        annotationView.drawPageStrokesToCanvas(c, i, pw, ph);
                        outDoc.finishPage(outPage);
                    }
                }
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    outDoc.writeTo(fos);
                    fos.flush();
                }
                ok = true;
            } catch (Throwable ignored) {
            } finally {
                try { outDoc.close(); } catch (Throwable ignored) {}
            }

            final boolean success = ok;
            if (success) {
                try {
                    MediaScannerConnection.scanFile(activity.getApplicationContext(),
                            new String[]{ outFile.getAbsolutePath() }, null, null);
                } catch (Throwable ignored) {}
            }
            main.post(() -> {
                savingCopy = false;
                if (activity.isFinishing() || activity.isDestroyed()) return;
                btnSaveCopy.setEnabled(true);
                btnSaveCopy.setText("Save copy");
                if (success) {
                    Toast.makeText(activity, "Saved copy: " + outFile.getName(), Toast.LENGTH_LONG).show();
                    setEditMode(false);
                } else {
                    Toast.makeText(activity, "Could not save PDF copy", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private static File buildOutputCopyFile(File original) {
        File parent = original.getParentFile();
        String name = original.getName();
        String base = name.toLowerCase().endsWith(".pdf") ? name.substring(0, name.length() - 4) : name;
        File candidate = new File(parent, base + "_edited.pdf");
        int n = 2;
        while (candidate.exists()) {
            candidate = new File(parent, base + "_edited_" + n + ".pdf");
            n++;
        }
        return candidate;
    }

    private void showJumpToPageDialog() {
        if (renderer == null || totalPages <= 1) return;
        KoshDialog.input(activity, R.drawable.ic_fl_doc, "Go to page",
                "1 - " + totalPages, "", InputType.TYPE_CLASS_NUMBER, "Go", val -> {
                    try {
                        int p = Integer.parseInt(val);
                        if (p >= 1 && p <= totalPages) {
                            goToPage(p - 1);
                        }
                    } catch (Throwable ignored) {}
                });
    }

    private void upgradeVisibleVerticalPagesForZoom(float zoomScale) {
        if (verticalList == null || renderer == null || totalPages == 0) return;
        int first = Math.max(0, verticalList.getFirstVisiblePosition());
        int last = Math.min(totalPages - 1, verticalList.getLastVisiblePosition());
        int desiredW = computeCrispTargetWidth(zoomScale);
        for (int idx = first; idx <= last; idx++) {
            Bitmap existing = pageCache.get(idx);
            if (existing == null || existing.isRecycled() || existing.getWidth() < desiredW - 220) {
                requestVerticalPageRender(idx, desiredW, true);
            }
        }
    }

    private void requestVerticalPageRender(final int idx) {
        requestVerticalPageRender(idx, computeCrispTargetWidth(currentVerticalZoom), false);
    }

    private void requestVerticalPageRender(final int idx, final int desiredW, final boolean forceUpgrade) {
        if (renderer == null || idx < 0 || idx >= totalPages) return;
        Bitmap cached = pageCache.get(idx);
        if (!forceUpgrade && cached != null && !cached.isRecycled()) return;
        if (forceUpgrade && cached != null && !cached.isRecycled() && cached.getWidth() >= desiredW - 120) return;
        if (!inFlightPages.add(idx)) return;
        io.execute(() -> {
            try {
                Bitmap bmp = renderPageBitmapAtWidthSync(idx, desiredW);
                if (bmp == null) return;
                float aspect = (pageAspectRatios != null && idx < pageAspectRatios.length)
                        ? pageAspectRatios[idx] : 1.414f;
                pageCache.put(idx, bmp);
                final Bitmap finalBmp = bmp;
                final float finalAspect = aspect;
                main.post(() -> {
                    if (!activity.isFinishing() && !activity.isDestroyed()) {
                        bindRenderedPageToVisibleChild(idx, finalBmp, finalAspect);
                    }
                });
            } catch (Throwable ignored) {
            } finally {
                inFlightPages.remove(idx);
            }
        });
    }

    private void bindRenderedPageToVisibleChild(int pageIdx, Bitmap bmp, float aspect) {
        if (verticalList == null || bmp == null || bmp.isRecycled()) return;
        int first = verticalList.getFirstVisiblePosition();
        int last = verticalList.getLastVisiblePosition();
        if (pageIdx < first || pageIdx > last) return;
        View child = verticalList.getChildAt(pageIdx - first);
        if (child == null || !(child.getTag() instanceof PageHolder)) return;
        PageHolder h = (PageHolder) child.getTag();
        if (h.boundPage != pageIdx) return;

        int availW = verticalAdapter != null ? verticalAdapter.availW
                : Math.max(300, activity.getResources().getDisplayMetrics().widthPixels - ThemeHelper.dp(activity, 8f));
        int targetH = Math.round(availW * aspect);
        if (Math.abs(h.lastH - targetH) > 4) {
            h.lastH = targetH;
            ViewGroup.LayoutParams lp = child.getLayoutParams();
            if (lp != null) {
                lp.height = targetH;
                child.setLayoutParams(lp);
            }
        }
        h.iv.setColorFilter(nightMode ? NIGHT_PDF_FILTER : null);
        h.iv.setImageBitmap(bmp);
    }

    private static final class PageHolder {
        final ImageView iv;
        int boundPage = -1;
        int lastH = -1;

        PageHolder(ImageView iv) {
            this.iv = iv;
        }
    }

    private final class PdfVerticalAdapter extends BaseAdapter {
        final int availW = Math.max(300, activity.getResources().getDisplayMetrics().widthPixels - ThemeHelper.dp(activity, 8f));
        final float cardRadius = ThemeHelper.dp(activity, 4f);

        @Override
        public int getCount() {
            return totalPages;
        }

        @Override
        public Object getItem(int position) {
            return position;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            FrameLayout card;
            PageHolder h;
            if (convertView instanceof FrameLayout && convertView.getTag() instanceof PageHolder) {
                card = (FrameLayout) convertView;
                h = (PageHolder) card.getTag();
            } else {
                card = new FrameLayout(activity);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.WHITE);
                bg.setCornerRadius(cardRadius);
                card.setBackground(bg);
                card.setClipToOutline(true);

                ImageView iv = new ImageView(activity);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                card.addView(iv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                h = new PageHolder(iv);
                card.setTag(h);
            }

            h.boundPage = position;
            float aspect = (pageAspectRatios != null && position < pageAspectRatios.length)
                    ? pageAspectRatios[position] : 1.414f;
            int targetH = Math.round(availW * aspect);
            if (h.lastH != targetH) {
                h.lastH = targetH;
                ViewGroup.LayoutParams existingLp = card.getLayoutParams();
                if (existingLp instanceof AbsListView.LayoutParams) {
                    existingLp.height = targetH;
                    card.setLayoutParams(existingLp);
                } else {
                    card.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, targetH));
                }
            }

            Bitmap bmp = pageCache.get(position);
            h.iv.setColorFilter(nightMode ? NIGHT_PDF_FILTER : null);
            if (bmp != null && !bmp.isRecycled()) {
                h.iv.setImageBitmap(bmp);
            } else {
                h.iv.setImageDrawable(null);
                requestVerticalPageRender(position);
            }
            if (position + 1 < totalPages && pageCache.get(position + 1) == null) {
                requestVerticalPageRender(position + 1);
            }
            if (position - 1 >= 0 && pageCache.get(position - 1) == null) {
                requestVerticalPageRender(position - 1);
            }
            return card;
        }
    }

    public void destroy() {
        io.shutdownNow();
        closeRendererResources();
    }
}
