package com.filey.manager.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.drawable.ColorDrawable;
import android.media.ExifInterface;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.animation.DecelerateInterpolator;

import com.filey.manager.R;
import com.filey.manager.data.VaultStore;
import com.filey.manager.ui.view.ImagePagerView;
import com.filey.manager.ui.view.KoshDialog;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Single-Activity In-Window Safe Folder Image Viewer Overlay:
 * - Mounts directly inside VaultActivity for 0ms open/close (no Activity transition).
 * - Decrypts FV3\0 images straight into RAM via VaultStore.decryptToBytes() (zero temp files on disk).
 * - Instant Frame-0 thumbnail placeholder, 3-slot horizontal swipe across all vaulted images,
 *   background neighbor RAM prefetch, pinch/double-tap zoom, and swipe-down-to-dismiss.
 */
public final class VaultImageOverlay {
    private static final int COLOR_BACKDROP = 0xFF0A0908;

    private final Activity activity;
    private final ViewGroup hostContainer;
    private final View rootView;
    private final ColorDrawable backdropDrawable = new ColorDrawable(COLOR_BACKDROP);

    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FileyVaultImgDecode");
        t.setPriority(Thread.NORM_PRIORITY);
        return t;
    });
    private final ExecutorService prefetchIo = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FileyVaultImgPrefetch");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    private final AtomicInteger loadSeq = new AtomicInteger(0);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final DecelerateInterpolator decel = new DecelerateInterpolator(1.9f);

    private final Map<Long, Bitmap> decodedCache = new HashMap<>(4);
    private final Set<Long> prefetchInFlight = Collections.synchronizedSet(new HashSet<>());

    private final ImagePagerView pagerView;
    private final View topBar;
    private final View bottomBar;
    private final int targetMaxDim;

    private List<VaultStore.VaultItem> items = new ArrayList<>();
    private LruCache<Long, Bitmap> thumbCacheRef;
    private int index = 0;
    private boolean showing = false;
    private boolean closing = false;
    private boolean destroyed = false;
    private boolean chromeVisible = true;
    private Future<?> activeDecodeFuture;

    public VaultImageOverlay(Activity activity, ViewGroup hostContainer) {
        this.activity = activity;
        this.hostContainer = hostContainer;

        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        int longest = Math.max(dm.widthPixels, dm.heightPixels);
        this.targetMaxDim = Math.max(1920, Math.min(2560, longest));

        this.rootView = LayoutInflater.from(activity).inflate(R.layout.activity_image_viewer, hostContainer, false);
        this.rootView.setFitsSystemWindows(false);
        this.rootView.setClickable(true);
        this.rootView.setFocusable(true);
        this.rootView.setBackground(backdropDrawable);
        this.rootView.setVisibility(View.GONE);
        hostContainer.addView(this.rootView, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        this.pagerView = rootView.findViewById(R.id.image_pager_view);
        this.topBar = rootView.findViewById(R.id.img_top_bar);
        this.bottomBar = rootView.findViewById(R.id.img_bottom_bar);
        ThemeHelper.applyOverlayBarInsets(this.topBar, this.bottomBar);

        // Privacy-first Safe Folder toolbar: Back + Details only (no unencrypted share/edit leak)
        View btnBack = rootView.findViewById(R.id.btn_img_back);
        View btnMore = rootView.findViewById(R.id.btn_img_more);
        View btnDetails = rootView.findViewById(R.id.btn_img_details);
        if (btnMore != null) btnMore.setVisibility(View.GONE);
        if (bottomBar != null) bottomBar.setVisibility(View.GONE);

        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnDetails);
        if (btnBack != null) btnBack.setOnClickListener(v -> close());
        if (btnDetails != null) btnDetails.setOnClickListener(v -> showVaultItemDetails());

        pagerView.setOnSingleTapListener(() -> {
            if (!showing || closing) return;
            chromeVisible = !chromeVisible;
            if (chromeVisible) {
                MotionSpec.slideInFromTop(topBar, 12f, 180L);
            } else {
                MotionSpec.slideOutToTop(topBar, 12f, 150L);
            }
            ThemeHelper.setImmersiveFullscreen(activity, !chromeVisible);
        });

        pagerView.setOnPageChangeListener(delta -> {
            if (!showing || closing) return;
            int nextIdx = index + delta;
            if (nextIdx < 0 || nextIdx >= items.size()) return;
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
                    topBar.setAlpha(Math.max(0f, 1f - clamped * 3.5f));
                }
            }

            @Override
            public void onDismissTriggered(float currentDy, float velocityY) {
                if (!showing || closing) return;
                closing = true;
                ThemeHelper.setImmersiveFullscreen(activity, false);
                float targetY = Math.max(rootView.getHeight() * 0.45f, currentDy + ThemeHelper.dp(activity, 140f));
                long dur = velocityY > 2200f ? 110L : 145L;
                backdropDrawable.setAlpha(0);
                topBar.animate().alpha(0f).setDuration(85L).start();
                pagerView.animate()
                        .translationY(targetY)
                        .scaleX(0.72f)
                        .scaleY(0.72f)
                        .alpha(0f)
                        .setDuration(dur)
                        .setInterpolator(decel)
                        .withEndAction(VaultImageOverlay.this::finishCloseCleanup)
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
                        .setDuration(150L)
                        .setInterpolator(decel)
                        .start();
                if (chromeVisible) {
                    topBar.animate().alpha(1f).setDuration(130L).start();
                }
            }
        });
    }

    public boolean isShowing() {
        return showing;
    }

    public void show(List<VaultStore.VaultItem> imageItems, int startIndex, LruCache<Long, Bitmap> thumbCache) {
        if (destroyed || imageItems == null || imageItems.isEmpty()) return;

        pagerView.animate().cancel();
        topBar.animate().cancel();

        this.items = new ArrayList<>(imageItems);
        this.thumbCacheRef = thumbCache;
        this.index = Math.max(0, Math.min(startIndex, items.size() - 1));
        this.showing = true;
        this.closing = false;
        this.chromeVisible = true;

        backdropDrawable.setAlpha(255);
        topBar.setVisibility(View.VISIBLE);
        topBar.setAlpha(1f);
        if (bottomBar != null) bottomBar.setVisibility(View.GONE);

        pagerView.setTranslationY(0f);
        boolean reduced = MotionSpec.isReducedMotion(activity);
        pagerView.setScaleX(reduced ? 1f : 0.94f);
        pagerView.setScaleY(reduced ? 1f : 0.94f);
        pagerView.setAlpha(reduced ? 1f : 0.6f);
        if (!reduced) topBar.setAlpha(0f);

        rootView.setVisibility(View.VISIBLE);
        hostContainer.setVisibility(View.VISIBLE);
        applyDarkSystemBarIcons(true);
        loadCurrentFresh();

        if (!reduced) {
            topBar.animate().alpha(1f).setDuration(180L).setInterpolator(MotionSpec.EMPHASIZED_DECEL).start();
            pagerView.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(MotionSpec.DUR_SHORT)
                    .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                    .start();
        }
    }

    public void close() {
        if (!showing || closing) return;
        closing = true;
        ThemeHelper.setImmersiveFullscreen(activity, false);
        if (MotionSpec.isReducedMotion(activity)) {
            finishCloseCleanup();
            return;
        }
        topBar.animate().alpha(0f).setDuration(130L).setInterpolator(MotionSpec.EMPHASIZED_ACCEL).start();
        pagerView.animate()
                .scaleX(0.93f)
                .scaleY(0.93f)
                .alpha(0f)
                .setDuration(170L)
                .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                .withEndAction(this::finishCloseCleanup)
                .start();
    }

    public void closeImmediate() {
        if (!showing) return;
        pagerView.animate().cancel();
        topBar.animate().cancel();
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
        rootView.setVisibility(View.GONE);
        hostContainer.setVisibility(View.GONE);
        pagerView.setTranslationY(0f);
        pagerView.setScaleX(1f);
        pagerView.setScaleY(1f);
        pagerView.setAlpha(1f);
        pagerView.clearAllDrawables();
        clearCache();
        prefetchInFlight.clear();
        items.clear();
        applyDarkSystemBarIcons(false);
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
        clearCache();
    }

    private void clearCache() {
        for (Bitmap b : decodedCache.values()) {
            if (b != null && !b.isRecycled()) b.recycle();
        }
        decodedCache.clear();
    }

    private void loadCurrentFresh() {
        if (!showing || index < 0 || index >= items.size()) return;
        pagerView.setNeighborsAvailable(index > 0, index < items.size() - 1);
        final VaultStore.VaultItem item = items.get(index);

        if (activeDecodeFuture != null) {
            activeDecodeFuture.cancel(true);
            activeDecodeFuture = null;
        }
        final int seq = loadSeq.incrementAndGet();

        Bitmap cached = decodedCache.get(item.id);
        if (cached != null && !cached.isRecycled()) {
            pagerView.setCurrentBitmap(cached);
            bindNeighborSlotsAndPrefetch();
            evictOutsideWindow();
            return;
        }

        // Instant Frame-0 cached thumbnail placeholder while full-res decrypts in RAM (<15ms)
        Bitmap fastThumb = thumbCacheRef != null ? thumbCacheRef.get(item.id) : null;
        pagerView.setCurrentBitmap((fastThumb != null && !fastThumb.isRecycled()) ? fastThumb : null);

        final int maxDim = targetMaxDim;
        activeDecodeFuture = io.submit(() -> {
            if (Thread.currentThread().isInterrupted() || seq != loadSeq.get()) return;
            Bitmap decoded = decodeVaultItemInRam(item, maxDim);
            main.post(() -> {
                if (destroyed || !showing || activity.isFinishing() || activity.isDestroyed() || seq != loadSeq.get()) {
                    if (decoded != null && !decoded.isRecycled()) decoded.recycle();
                    return;
                }
                if (decoded != null) {
                    putCacheSafe(item.id, decoded);
                    pagerView.setCurrentBitmap(decoded);
                    bindNeighborSlotsAndPrefetch();
                    evictOutsideWindow();
                }
            });
        });
    }

    private void onCurrentIndexSettled() {
        if (!showing || index < 0 || index >= items.size()) return;
        pagerView.setNeighborsAvailable(index > 0, index < items.size() - 1);
        final VaultStore.VaultItem item = items.get(index);

        Bitmap cached = decodedCache.get(item.id);
        if (cached != null && !cached.isRecycled()) {
            pagerView.setCurrentBitmap(cached);
            bindNeighborSlotsAndPrefetch();
            evictOutsideWindow();
        } else {
            loadCurrentFresh();
        }
    }

    private void bindNeighborSlotsAndPrefetch() {
        if (!showing || destroyed) return;
        if (index > 0) {
            VaultStore.VaultItem prev = items.get(index - 1);
            Bitmap b = decodedCache.get(prev.id);
            if (b != null && !b.isRecycled()) {
                pagerView.setPrevBitmap(b);
            } else {
                Bitmap t = thumbCacheRef != null ? thumbCacheRef.get(prev.id) : null;
                pagerView.setPrevBitmap((t != null && !t.isRecycled()) ? t : null);
                prefetchItem(prev, -1);
            }
        } else {
            pagerView.setPrevBitmap(null);
        }

        if (index < items.size() - 1) {
            VaultStore.VaultItem next = items.get(index + 1);
            Bitmap b = decodedCache.get(next.id);
            if (b != null && !b.isRecycled()) {
                pagerView.setNextBitmap(b);
            } else {
                Bitmap t = thumbCacheRef != null ? thumbCacheRef.get(next.id) : null;
                pagerView.setNextBitmap((t != null && !t.isRecycled()) ? t : null);
                prefetchItem(next, 1);
            }
        } else {
            pagerView.setNextBitmap(null);
        }
    }

    private void prefetchItem(final VaultStore.VaultItem item, final int expectedDelta) {
        if (item == null || decodedCache.containsKey(item.id)) return;
        if (!prefetchInFlight.add(item.id)) return;
        final int maxDim = targetMaxDim;
        prefetchIo.execute(() -> {
            Bitmap bmp = null;
            try {
                if (!destroyed && showing) {
                    bmp = decodeVaultItemInRam(item, maxDim);
                }
            } finally {
                prefetchInFlight.remove(item.id);
            }
            final Bitmap result = bmp;
            main.post(() -> {
                if (destroyed || !showing || activity.isFinishing() || activity.isDestroyed()) {
                    if (result != null && !result.isRecycled()) result.recycle();
                    return;
                }
                if (result == null) return;
                int targetIdx = index + expectedDelta;
                if (targetIdx >= 0 && targetIdx < items.size() && items.get(targetIdx).id == item.id) {
                    putCacheSafe(item.id, result);
                    if (expectedDelta < 0) pagerView.setPrevBitmap(result);
                    else if (expectedDelta > 0) pagerView.setNextBitmap(result);
                } else {
                    result.recycle();
                }
            });
        });
    }

    private void putCacheSafe(long id, Bitmap bmp) {
        Bitmap old = decodedCache.put(id, bmp);
        if (old != null && old != bmp && !old.isRecycled()) {
            old.recycle();
        }
    }

    private void evictOutsideWindow() {
        Set<Long> keep = new HashSet<>(4);
        for (int i = Math.max(0, index - 1); i <= Math.min(items.size() - 1, index + 1); i++) {
            keep.add(items.get(i).id);
        }
        Iterator<Map.Entry<Long, Bitmap>> it = decodedCache.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, Bitmap> e = it.next();
            if (!keep.contains(e.getKey())) {
                Bitmap b = e.getValue();
                it.remove();
                if (b != null && !b.isRecycled()) b.recycle();
            }
        }
    }

    private Bitmap decodeVaultItemInRam(VaultStore.VaultItem item, int maxDim) {
        byte[] raw = VaultStore.get(activity).decryptToBytes(item);
        if (raw == null || raw.length == 0) return null;
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(raw, 0, raw.length, opts);
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null;

            int sample = 1;
            int w = opts.outWidth;
            int h = opts.outHeight;
            while (w / sample > maxDim || h / sample > maxDim) {
                sample *= 2;
            }
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bmp = BitmapFactory.decodeByteArray(raw, 0, raw.length, opts);
            if (bmp == null) return null;

            int deg = readExifDegrees(raw);
            if (deg != 0) {
                Matrix m = new Matrix();
                m.postRotate(deg);
                Bitmap rot = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
                if (rot != bmp) bmp.recycle();
                bmp = rot;
            }
            return bmp;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int readExifDegrees(byte[] raw) {
        try {
            ExifInterface exif = new ExifInterface(new ByteArrayInputStream(raw));
            int o = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (o == ExifInterface.ORIENTATION_ROTATE_90) return 90;
            if (o == ExifInterface.ORIENTATION_ROTATE_180) return 180;
            if (o == ExifInterface.ORIENTATION_ROTATE_270) return 270;
        } catch (Throwable ignored) {}
        return 0;
    }

    private void showVaultItemDetails() {
        if (!showing || index < 0 || index >= items.size()) return;
        VaultStore.VaultItem it = items.get(index);
        String msg = "Name: " + it.name
                + "\nSize: " + FormatUtils.formatSize(it.size)

                + (it.originalPath != null && !it.originalPath.isEmpty()
                        ? ("\nOriginal: " + it.originalPath) : "");
        KoshDialog.info(activity, R.drawable.ic_kosh_shield, "Safe folder item", msg, "Close");
    }

    @SuppressWarnings("deprecation")
    private void applyDarkSystemBarIcons(boolean forceDarkBackdrop) {
        try {
            Window w = activity.getWindow();
            if (w == null) return;
            boolean dark = forceDarkBackdrop || ThemeHelper.isNightActive(activity);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController ctrl = w.getInsetsController();
                if (ctrl != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(dark ? 0 : mask, mask);
                }
            } else {
                View decor = w.getDecorView();
                if (decor != null) {
                    int flags = decor.getSystemUiVisibility();
                    if (dark) {
                        flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                        }
                    } else {
                        flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                        }
                    }
                    decor.setSystemUiVisibility(flags);
                }
            }
        } catch (Throwable ignored) {}
    }
}
