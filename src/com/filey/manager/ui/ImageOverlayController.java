package com.filey.manager.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.drawable.ColorDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.data.FavoritesStore;
import com.filey.manager.engine.FileOps;
import com.filey.manager.engine.ThumbnailLoader;
import com.filey.manager.model.FileItem;
import com.filey.manager.provider.FileyContentProvider;
import com.filey.manager.ui.view.ImagePagerView;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MimeUtils;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Single-Activity In-Window Photo Viewer Overlay (Google Photos / Google Files architecture):
 * - Mounts inside MainActivity's top-most overlay layer for 0ms open/close without Activity transitions.
 * - Supports Swipe-Down-to-Dismiss (live translationY + scale + backdrop alpha + chrome fade),
 *   3-slot horizontal sibling paging, pinch/double-tap zoom, and Share/Favourite/Details/Edit/More.
 */
public final class ImageOverlayController {
    private static final int COLOR_MUTED = 0xFFD8D2C8;
    private static final int COLOR_BACKDROP = 0xFF0A0908;
    private static final int COLOR_TOP_BAR = 0xFF121413;

    private static final class DecodedImage {
        final Bitmap bitmap;
        final int origW;
        final int origH;
        final int exifDegrees;

        DecodedImage(Bitmap bitmap, int origW, int origH, int exifDegrees) {
            this.bitmap = bitmap;
            this.origW = origW;
            this.origH = origH;
            this.exifDegrees = exifDegrees;
        }
    }

    private final Activity activity;
    private final ViewGroup hostContainer;
    private final View rootView;
    private final ColorDrawable backdropDrawable;

    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FileyOverlayDecode");
        t.setPriority(Thread.NORM_PRIORITY);
        return t;
    });
    private final ExecutorService prefetchIo = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FileyOverlayPrefetch");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    private final AtomicInteger loadSeq = new AtomicInteger(0);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final DecelerateInterpolator decel = new DecelerateInterpolator(1.9f);

    private final Map<String, DecodedImage> decodedCache = new HashMap<>(4);
    private final Set<String> prefetchInFlight = Collections.synchronizedSet(new HashSet<>());

    private final ImagePagerView pagerView;
    private final View topBar, bottomBar;
    private final TextView tvFav;
    private final ImageView btnFav;

    private List<String> paths = new ArrayList<>();
    private int index = 0;
    private boolean showing = false;
    private boolean closing = false;
    private boolean destroyed = false;
    private boolean chromeVisible = true;
    private Future<?> activeDecodeFuture;
    private final int targetMaxDim;
    private Runnable onDataMutated;

    public ImageOverlayController(Activity activity, ViewGroup hostContainer) {
        this.activity = activity;
        this.hostContainer = hostContainer;
        this.backdropDrawable = new ColorDrawable(activity.getColor(R.color.fy_theater_bg));

        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        // Tier-1 Swipe Decode: screen-matched crisp cap (1440..2048px, ~6-8MB) for 120fps zero-stutter swipe;
        // Tier-2 ZoomImageView BitmapRegionDecoder automatically renders 1:1 native pixels on zoom (>1.35x).
        int longest = Math.max(dm.widthPixels, dm.heightPixels);
        this.targetMaxDim = Math.max(2048, Math.min(2560, longest));

        this.rootView = LayoutInflater.from(activity).inflate(R.layout.activity_image_viewer, hostContainer, false);
        this.rootView.setFitsSystemWindows(false);
        this.rootView.setClickable(true);
        this.rootView.setFocusable(true);
        this.rootView.setBackground(backdropDrawable);

        this.pagerView = rootView.findViewById(R.id.image_pager_view);
        this.topBar = rootView.findViewById(R.id.img_top_bar);
        this.bottomBar = rootView.findViewById(R.id.img_bottom_bar);
        ThemeHelper.applyOverlayBarInsets(this.topBar, this.bottomBar);
        this.btnFav = rootView.findViewById(R.id.btn_img_fav);
        this.tvFav = rootView.findViewById(R.id.tv_img_fav);

        pagerView.setOnSingleTapListener(() -> {
            if (!showing || closing) return;
            chromeVisible = !chromeVisible;
            if (chromeVisible) {
                MotionSpec.slideInOpaqueFromTop(topBar, 56f, 180L);
                MotionSpec.slideInOpaqueFromBottom(bottomBar, 72f, 180L);
            } else {
                MotionSpec.slideOutOpaqueToTop(topBar, 56f, 150L);
                MotionSpec.slideOutOpaqueToBottom(bottomBar, 72f, 150L, null);
            }
            ThemeHelper.setImmersiveFullscreen(activity, !chromeVisible);
        });

        pagerView.setOnPageChangeListener(delta -> {
            if (!showing || closing) return;
            int nextIdx = index + delta;
            if (nextIdx < 0 || nextIdx >= paths.size()) return;
            index = nextIdx;
            onCurrentIndexSettled();
        });

        pagerView.setOnVerticalDismissListener(new ImagePagerView.OnVerticalDismissListener() {
            @Override
            public void onDismissDrag(float dy, float progress) {
                if (!showing || closing) return;
                float clamped = Math.max(0f, Math.min(1f, progress));
                backdropDrawable.setAlpha(Math.round(255f * (1f - clamped * 0.86f)));
                float scale = 1f - clamped * 0.22f;
                pagerView.setTranslationY(dy);
                pagerView.setScaleX(scale);
                pagerView.setScaleY(scale);
                if (chromeVisible) {
                    float chromeAlpha = Math.max(0f, 1f - clamped * 3.5f);
                    topBar.setAlpha(chromeAlpha);
                    bottomBar.setAlpha(chromeAlpha);
                }
            }

            @Override
            public void onDismissTriggered(float currentDy, float velocityY) {
                if (!showing || closing) return;
                closing = true;
                ThemeHelper.setImmersiveFullscreen(activity, false);
                float targetY = Math.max(rootView.getHeight(), currentDy + ThemeHelper.dp(activity, 260f));
                long dur = velocityY > 2200f ? 125L : 165L;
                backdropDrawable.setAlpha(0);
                topBar.setVisibility(View.GONE);
                bottomBar.setVisibility(View.GONE);
                pagerView.setAlpha(1f);
                pagerView.animate()
                        .translationY(targetY)
                        .scaleX(0.84f)
                        .scaleY(0.84f)
                        .setDuration(dur)
                        .setInterpolator(decel)
                        .withEndAction(ImageOverlayController.this::finishCloseCleanup)
                        .start();
            }

            @Override
            public void onDismissCanceled() {
                if (!showing || closing) return;
                backdropDrawable.setAlpha(255);
                pagerView.animate()
                        .translationY(0f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(1f)
                        .setDuration(160L)
                        .setInterpolator(decel)
                        .start();
                if (chromeVisible) {
                    topBar.animate().alpha(1f).setDuration(140L).start();
                    bottomBar.animate().alpha(1f).setDuration(140L).start();
                }
            }
        });

        View btnBack = rootView.findViewById(R.id.btn_img_back);
        View btnMore = rootView.findViewById(R.id.btn_img_more);
        View btnDetails = rootView.findViewById(R.id.btn_img_details);
        View btnShare = rootView.findViewById(R.id.btn_img_share);
        View btnFavWrap = rootView.findViewById(R.id.btn_img_fav_wrap);
        View btnEdit = rootView.findViewById(R.id.btn_img_edit);

        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnMore);
        ThemeHelper.applyPressScale(btnDetails);
        ThemeHelper.applyPressScale(btnShare);
        ThemeHelper.applyPressScale(btnFavWrap);
        ThemeHelper.applyPressScale(btnEdit);

        btnBack.setOnClickListener(v -> close());
        btnMore.setOnClickListener(v -> openMoreMenu());
        btnDetails.setOnClickListener(v -> openDetails());
        btnShare.setOnClickListener(v -> {
            if (index >= 0 && index < paths.size()) {
                FileOps.shareFiles(activity, Collections.singletonList(paths.get(index)));
            }
        });
        btnFavWrap.setOnClickListener(v -> {
            if (index >= 0 && index < paths.size()) {
                boolean starred = FavoritesStore.get(activity).toggle(paths.get(index));
                applyFavState(starred);
                notifyMutated();
            }
        });
        btnEdit.setOnClickListener(v -> openExternalEditor());
    }

    public View getView() {
        return rootView;
    }

    public void setOnDataMutated(Runnable r) {
        this.onDataMutated = r;
    }

    public boolean isShowing() {
        return showing;
    }

    public void show(List<String> incomingPaths, int startIndex) {
        if (destroyed || incomingPaths == null || incomingPaths.isEmpty()) return;

        pagerView.animate().cancel();
        topBar.animate().cancel();
        bottomBar.animate().cancel();

        paths = new ArrayList<>(incomingPaths);
        index = Math.max(0, Math.min(startIndex, paths.size() - 1));
        showing = true;
        closing = false;
        chromeVisible = true;

        backdropDrawable.setAlpha(255);
        topBar.setVisibility(View.VISIBLE);
        bottomBar.setVisibility(View.VISIBLE);
        topBar.setAlpha(1f);
        bottomBar.setAlpha(1f);

        pagerView.setTranslationY(0f);
        pagerView.setScaleX(1f);
        pagerView.setScaleY(1f);
        pagerView.setAlpha(1f);
        topBar.setTranslationY(0f);
        bottomBar.setTranslationY(0f);

        hostContainer.setVisibility(View.VISIBLE);
        topBar.requestApplyInsets();
        bottomBar.requestApplyInsets();
        applyDarkSystemBars();
        loadCurrentFresh();

        rootView.setVisibility(View.GONE);
        MotionSpec.playMediaViewerEnter(rootView);
    }

    public void close() {
        if (!showing || closing) return;
        closing = true;
        ThemeHelper.setImmersiveFullscreen(activity, false);
        if (MotionSpec.isReducedMotion(activity)) {
            finishCloseCleanup();
            return;
        }
        MotionSpec.playMediaViewerExit(rootView, this::finishCloseCleanup);
    }

    public void closeImmediate() {
        if (!showing && !closing) return;
        rootView.animate().cancel();
        ThemeHelper.setImmersiveFullscreen(activity, false);
        finishCloseCleanup();
    }

    private void finishCloseCleanup() {
        showing = false;
        closing = false;
        loadSeq.incrementAndGet();
        if (activeDecodeFuture != null) {
            activeDecodeFuture.cancel(true);
            activeDecodeFuture = null;
        }
        rootView.animate().cancel();
        rootView.setTranslationY(0f);
        rootView.setAlpha(1f);
        rootView.setVisibility(View.GONE);
        hostContainer.setVisibility(View.GONE);
        pagerView.setTranslationY(0f);
        pagerView.setScaleX(1f);
        pagerView.setScaleY(1f);
        pagerView.setAlpha(1f);
        pagerView.clearAllDrawables();
        decodedCache.clear();
        prefetchInFlight.clear();
        paths.clear();
        ThemeHelper.applySystemBars(activity);
    }

    public void destroy() {
        destroyed = true;
        showing = false;
        closing = false;
        if (activeDecodeFuture != null) {
            activeDecodeFuture.cancel(true);
            activeDecodeFuture = null;
        }
        io.shutdownNow();
        prefetchIo.shutdownNow();
        pagerView.clearAllDrawables();
        decodedCache.clear();
    }

    @SuppressWarnings("deprecation")
    private void applyDarkSystemBars() {
        try {
            Window w = activity.getWindow();
            if (w == null) return;
            w.setStatusBarColor(COLOR_TOP_BAR);
            w.setNavigationBarColor(COLOR_BACKDROP);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController ctrl = w.getInsetsController();
                if (ctrl != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(0, mask);
                }
            } else {
                View decor = w.getDecorView();
                if (decor != null) {
                    int flags = decor.getSystemUiVisibility();
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    }
                    decor.setSystemUiVisibility(flags);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void notifyMutated() {
        if (onDataMutated != null) onDataMutated.run();
    }

    private void applyFavState(boolean starred) {
        int accent = AccentPalette.getAccentColor(activity);
        int muted = activity.getColor(R.color.text_primary);
        int col = starred ? accent : muted;
        btnFav.setColorFilter(col);
        tvFav.setTextColor(starred ? accent : muted);
    }

    private void openMoreMenu() {
        if (index < 0 || index >= paths.size()) return;
        File f = new File(paths.get(index));
        FileItem item = FileItem.fromFile(f, MimeUtils.guessMime(f.getName()));
        FileActionMenuHelper.showForViewer(activity, item, true,
                this::handleCurrentFileChanged, this::handleCurrentFileRenamed);
    }

    private void openDetails() {
        if (index < 0 || index >= paths.size()) return;
        File f = new File(paths.get(index));
        DetailsSheetHelper.show(activity, f, this::handleCurrentFileChanged, this::handleCurrentFileRenamed);
    }

    private void handleCurrentFileRenamed(File oldFile, File newFile) {
        if (oldFile == null || newFile == null) return;
        String oldPath = oldFile.getAbsolutePath();
        String newPath = newFile.getAbsolutePath();
        if (index >= 0 && index < paths.size() && oldPath.equals(paths.get(index))) {
            paths.set(index, newPath);
        } else {
            int pos = paths.indexOf(oldPath);
            if (pos >= 0) paths.set(pos, newPath);
        }
        DecodedImage cached = decodedCache.remove(oldPath);
        if (cached != null) {
            decodedCache.put(newPath, cached);
        }
        notifyMutated();
    }

    private void handleCurrentFileChanged() {
        notifyMutated();
        if (index < 0 || index >= paths.size()) {
            close();
            return;
        }
        String p = paths.get(index);
        File f = new File(p);
        if (!f.exists()) {
            paths.remove(index);
            pagerView.clearAllDrawables();
            DecodedImage removed = decodedCache.remove(p);
            if (removed != null && removed.bitmap != null && !removed.bitmap.isRecycled()) {
                removed.bitmap.recycle();
            }
            if (paths.isEmpty()) {
                close();
            } else {
                if (index >= paths.size()) index = paths.size() - 1;
                loadCurrentFresh();
            }
        } else {
            loadCurrentFresh();
        }
    }

    private void openExternalEditor() {
        if (index < 0 || index >= paths.size()) return;
        try {
            File f = new File(paths.get(index));
            Uri uri = FileyContentProvider.uriForFile(f);
            Intent edit = new Intent(Intent.ACTION_EDIT);
            edit.setDataAndType(uri, MimeUtils.guessMime(f.getName()));
            edit.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(edit, "Edit image"));
        } catch (Throwable t) {
            Toast.makeText(activity, "No image editor found", Toast.LENGTH_SHORT).show();
        }
    }

    private String buildSubtitle(long sizeBytes, int origW, int origH) {
        StringBuilder sb = new StringBuilder();
        sb.append(FormatUtils.formatSize(sizeBytes));
        if (origW > 0 && origH > 0) {
            sb.append(" \u00B7 ").append(origW).append(" \u00D7 ").append(origH);
        }
        if (paths.size() > 1) {
            sb.append(" \u00B7 ").append(index + 1).append("/").append(paths.size());
        }
        return sb.toString();
    }

    private static boolean isPossiblyAnimated(String p) {
        if (p == null) return false;
        String l = p.toLowerCase(Locale.US);
        return l.endsWith(".gif") || l.endsWith(".webp");
    }

    private void tryLoadAnimatedAsync(final String path, final int seq) {
        if (Build.VERSION.SDK_INT < 28 || !isPossiblyAnimated(path)) return;
        io.submit(() -> {
            if (Thread.currentThread().isInterrupted() || seq != loadSeq.get()) return;
            try {
                File af = new File(path);
                if (!af.exists()) return;
                final int maxDim = targetMaxDim;
                Drawable d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(af), (decoder, info, s) -> {
                    android.util.Size sz = info.getSize();
                    int sw = sz.getWidth();
                    int sh = sz.getHeight();
                    int longest = Math.max(sw, sh);
                    if (longest > maxDim && maxDim > 0) {
                        float ratio = (float) maxDim / (float) longest;
                        decoder.setTargetSize(Math.max(1, Math.round(sw * ratio)), Math.max(1, Math.round(sh * ratio)));
                    }
                });
                if (d instanceof AnimatedImageDrawable) {
                    main.post(() -> {
                        if ((destroyed || !showing || activity.isFinishing() || activity.isDestroyed() || seq != loadSeq.get())) return;
                        pagerView.setCurrentAnimatedDrawable(d);
                    });
                }
            } catch (Throwable ignored) {}
        });
    }

    private static boolean isPreviewRatioCompatible(String path, Bitmap preview) {
        if (preview == null || preview.isRecycled() || preview.getWidth() <= 0 || preview.getHeight() <= 0) {
            return false;
        }
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return false;
            float imgMin = Math.min(o.outWidth, o.outHeight);
            float imgMax = Math.max(o.outWidth, o.outHeight);
            float preMin = Math.min(preview.getWidth(), preview.getHeight());
            float preMax = Math.max(preview.getWidth(), preview.getHeight());
            float imgRatio = imgMax / imgMin;
            float preRatio = preMax / preMin;
            return Math.abs(imgRatio - preRatio) <= 0.08f;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void loadCurrentFresh() {
        if (!showing || index < 0 || index >= paths.size()) return;
        pagerView.setNeighborsAvailable(index > 0, index < paths.size() - 1);
        final String path = paths.get(index);
        final File f = new File(path);
        final long sizeBytes = f.length();

        applyFavState(FavoritesStore.get(activity).isFavorite(path));
        MediaPlayerUiHelper.bindImageViewerChrome(activity, rootView, paths, index,
                targetIdx -> { index = targetIdx; loadCurrentFresh(); },
                this::openMoreMenu,
                this::openMoreMenu);

        if (activeDecodeFuture != null) {
            activeDecodeFuture.cancel(true);
            activeDecodeFuture = null;
        }
        final int seq = loadSeq.incrementAndGet();

        DecodedImage cached = decodedCache.get(path);
        if (cached != null && cached.bitmap != null && !cached.bitmap.isRecycled()) {
            pagerView.setCurrentBitmap(cached.bitmap);
            pagerView.setCurrentSourceInfo(path, cached.origW, cached.origH, cached.exifDegrees);
            tryLoadAnimatedAsync(path, seq);
            bindNeighborSlotsAndPrefetch();
            evictOutsideWindow();
            return;
        }

        Bitmap fastPreview = ThumbnailLoader.getMemoryCached(path);
        if (isPreviewRatioCompatible(path, fastPreview)) {
            pagerView.setCurrentBitmap(fastPreview);
        } else {
            pagerView.setCurrentBitmap(null);
        }
        final int maxDim = targetMaxDim;
        activeDecodeFuture = io.submit(() -> {
            if (Thread.currentThread().isInterrupted() || seq != loadSeq.get()) return;
            DecodedImage decoded = decodeFull(path, maxDim);
            main.post(() -> {
                if (destroyed || !showing || activity.isFinishing() || activity.isDestroyed() || seq != loadSeq.get()) {
                    if (decoded != null && decoded.bitmap != null && !decoded.bitmap.isRecycled()) {
                        decoded.bitmap.recycle();
                    }
                    return;
                }
                if (decoded != null && decoded.bitmap != null) {
                    putCacheSafe(path, decoded);
                    pagerView.setCurrentBitmap(decoded.bitmap);
                    pagerView.setCurrentSourceInfo(path, decoded.origW, decoded.origH, decoded.exifDegrees);
                    tryLoadAnimatedAsync(path, seq);
                    bindNeighborSlotsAndPrefetch();
                    evictOutsideWindow();
                }
            });
        });
    }

    private void onCurrentIndexSettled() {
        if (!showing || index < 0 || index >= paths.size()) return;
        pagerView.setNeighborsAvailable(index > 0, index < paths.size() - 1);
        final String path = paths.get(index);
        final File f = new File(path);
        final long sizeBytes = f.length();

        applyFavState(FavoritesStore.get(activity).isFavorite(path));
        MediaPlayerUiHelper.bindImageViewerChrome(activity, rootView, paths, index,
                targetIdx -> { index = targetIdx; loadCurrentFresh(); },
                this::openMoreMenu,
                this::openMoreMenu);

        if (activeDecodeFuture != null) {
            activeDecodeFuture.cancel(true);
            activeDecodeFuture = null;
        }
        final int seq = loadSeq.incrementAndGet();

        DecodedImage cached = decodedCache.get(path);
        if (cached != null && cached.bitmap != null && !cached.bitmap.isRecycled()) {
            if (!pagerView.isBitmapAttached(cached.bitmap)) {
                pagerView.setCurrentBitmap(cached.bitmap);
            }
            pagerView.setCurrentSourceInfo(path, cached.origW, cached.origH, cached.exifDegrees);
            tryLoadAnimatedAsync(path, seq);
            bindNeighborSlotsAndPrefetch();
            evictOutsideWindow();
        } else {
            loadCurrentFresh();
        }
    }

    private void bindNeighborSlotsAndPrefetch() {
        if (index - 1 >= 0) {
            String prevPath = paths.get(index - 1);
            DecodedImage di = decodedCache.get(prevPath);
            if (di != null && di.bitmap != null && !di.bitmap.isRecycled()) {
                pagerView.setPrevBitmap(di.bitmap);
                pagerView.setPrevSourceInfo(prevPath, di.origW, di.origH, di.exifDegrees);
            } else {
                pagerView.setPrevBitmap(null);
                prefetchSlot(prevPath);
            }
        } else {
            pagerView.setPrevBitmap(null);
        }

        if (index + 1 < paths.size()) {
            String nextPath = paths.get(index + 1);
            DecodedImage di = decodedCache.get(nextPath);
            if (di != null && di.bitmap != null && !di.bitmap.isRecycled()) {
                pagerView.setNextBitmap(di.bitmap);
                pagerView.setNextSourceInfo(nextPath, di.origW, di.origH, di.exifDegrees);
            } else {
                pagerView.setNextBitmap(null);
                prefetchSlot(nextPath);
            }
        } else {
            pagerView.setNextBitmap(null);
        }
    }

    private void prefetchSlot(final String p) {
        if (decodedCache.containsKey(p) || !prefetchInFlight.add(p)) return;
        final int maxDim = targetMaxDim;
        prefetchIo.execute(() -> {
            try {
                if (destroyed || !showing || activity.isFinishing() || activity.isDestroyed()) return;
                DecodedImage di = decodeFull(p, maxDim);
                if (di == null || di.bitmap == null) return;
                main.post(() -> {
                    if (destroyed || !showing || activity.isFinishing() || activity.isDestroyed() || !isInWindow(p)) {
                        if (!di.bitmap.isRecycled()) di.bitmap.recycle();
                        return;
                    }
                    putCacheSafe(p, di);
                    if (index - 1 >= 0 && p.equals(paths.get(index - 1))) {
                        pagerView.setPrevBitmap(di.bitmap);
                        pagerView.setPrevSourceInfo(p, di.origW, di.origH, di.exifDegrees);
                    } else if (index + 1 < paths.size() && p.equals(paths.get(index + 1))) {
                        pagerView.setNextBitmap(di.bitmap);
                        pagerView.setNextSourceInfo(p, di.origW, di.origH, di.exifDegrees);
                    } else if (index >= 0 && index < paths.size() && p.equals(paths.get(index))) {
                        pagerView.setCurrentBitmap(di.bitmap);
                        pagerView.setCurrentSourceInfo(p, di.origW, di.origH, di.exifDegrees);
                        tryLoadAnimatedAsync(p, loadSeq.get());
                    }
                });
            } finally {
                prefetchInFlight.remove(p);
            }
        });
    }

    private void putCacheSafe(String path, DecodedImage di) {
        DecodedImage old = decodedCache.put(path, di);
        if (old != null && old.bitmap != null && old.bitmap != di.bitmap
                && !pagerView.isBitmapAttached(old.bitmap) && !old.bitmap.isRecycled()) {
            old.bitmap.recycle();
        }
    }

    private void evictOutsideWindow() {
        Set<String> keep = new HashSet<>(3);
        if (index >= 0 && index < paths.size()) keep.add(paths.get(index));
        if (index - 1 >= 0) keep.add(paths.get(index - 1));
        if (index + 1 < paths.size()) keep.add(paths.get(index + 1));

        Iterator<Map.Entry<String, DecodedImage>> it = decodedCache.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, DecodedImage> e = it.next();
            if (!keep.contains(e.getKey())) {
                DecodedImage di = e.getValue();
                if (di != null && di.bitmap != null
                        && !pagerView.isBitmapAttached(di.bitmap) && !di.bitmap.isRecycled()) {
                    di.bitmap.recycle();
                }
                it.remove();
            }
        }
    }

    private boolean isInWindow(String path) {
        if (path == null) return false;
        if (index >= 0 && index < paths.size() && path.equals(paths.get(index))) return true;
        if (index - 1 >= 0 && path.equals(paths.get(index - 1))) return true;
        return index + 1 < paths.size() && path.equals(paths.get(index + 1));
    }

    private DecodedImage decodeFull(String path, int maxDim) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            int origW = o.outWidth;
            int origH = o.outHeight;
            if (origW <= 0 || origH <= 0) return null;

            int degrees = 0;
            try {
                ExifInterface exif = new ExifInterface(path);
                int ori = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                if (ori == ExifInterface.ORIENTATION_ROTATE_90) degrees = 90;
                else if (ori == ExifInterface.ORIENTATION_ROTATE_180) degrees = 180;
                else if (ori == ExifInterface.ORIENTATION_ROTATE_270) degrees = 270;
            } catch (Throwable ignored) {}

            int orientedW = (degrees == 90 || degrees == 270) ? origH : origW;
            int orientedH = (degrees == 90 || degrees == 270) ? origW : origH;

            // Android 9+ (API 28+): Native ImageDecoder (same engine Google Files uses)
            // Exact target sizing with zero power-of-2 crushing + native C++ EXIF rotation (no 2nd copy).
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                try {
                    android.graphics.ImageDecoder.Source src =
                            android.graphics.ImageDecoder.createSource(new File(path));
                    Bitmap bmp = android.graphics.ImageDecoder.decodeBitmap(src, (decoder, info, s) -> {
                        decoder.setAllocator(android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE);
                        android.util.Size sz = info.getSize();
                        int sw = sz.getWidth();
                        int sh = sz.getHeight();
                        int longest = Math.max(sw, sh);
                        if (longest > maxDim && maxDim > 0) {
                            float ratio = (float) maxDim / (float) longest;
                            int tw = Math.max(1, Math.round(sw * ratio));
                            int th = Math.max(1, Math.round(sh * ratio));
                            decoder.setTargetSize(tw, th);
                        }
                    });
                    if (bmp != null) {
                        return new DecodedImage(bmp, orientedW, orientedH, degrees);
                    }
                } catch (Throwable ignored) {
                    // Fall through to BitmapFactory for rare formats
                }
            }

            // Android 8 (API 26-27) fallback: never crush below maxDim with power-of-2 sample
            int sample = 1;
            int big = Math.max(origW, origH);
            while (big / (sample * 2) >= maxDim) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bmp = BitmapFactory.decodeFile(path, o);
            if (bmp == null) return null;

            if (degrees != 0) {
                Matrix m = new Matrix();
                m.postRotate(degrees);
                Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
                if (rotated != bmp) bmp.recycle();
                bmp = rotated;
            }
            return new DecodedImage(bmp, orientedW, orientedH, degrees);
        } catch (Throwable t) {
            return null;
        }
    }
}
