package com.filey.manager.ui;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.Window;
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
import com.filey.manager.util.ImageViewerSession;
import com.filey.manager.util.MimeUtils;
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

public class ImageViewerActivity extends BaseFileyActivity {
    public static final String EXTRA_PATHS = "extra_paths";
    public static final String EXTRA_INDEX = "extra_index";
    public static final String EXTRA_SESSION_ID = "extra_session_id";
    public static final String EXTRA_SINGLE_PATH = "extra_single_path";
    public static final String EXTRA_SECURE_MODE = "extra_secure_mode";

    private static final int COLOR_MUTED = 0xFFD8D2C8;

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

    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FileyImageDecode");
        t.setPriority(Thread.NORM_PRIORITY);
        return t;
    });
    private final ExecutorService prefetchIo = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FileyImagePrefetch");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    private final AtomicInteger loadSeq = new AtomicInteger(0);
    private final Handler main = new Handler(Looper.getMainLooper());

    // 3-slot sliding full-res cache (index-1, index, index+1) feeding ImagePagerView directly
    private final Map<String, DecodedImage> decodedCache = new HashMap<>(4);
    private final Set<String> prefetchInFlight = Collections.synchronizedSet(new HashSet<>());

    private List<String> paths = new ArrayList<>();
    private int index = 0;
    private boolean chromeVisible = true;
    private Future<?> activeDecodeFuture;
    private int targetMaxDim = 1600;

    private ImagePagerView pagerView;
    private View topBar, bottomBar;
    private TextView tvFav;
    private ImageView btnFav;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getIntent().getBooleanExtra(EXTRA_SECURE_MODE, false)) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        }
        setContentView(R.layout.activity_image_viewer);

        ThemeHelper.enableEdgeToEdge(this);

        // Tier-1 Swipe Decode: screen-matched crisp cap (1440..2048px) for 120fps swipe;
        // Tier-2 ZoomImageView BitmapRegionDecoder renders 1:1 native pixels on zoom.
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        targetMaxDim = Math.max(2048, Math.min(2560, Math.max(dm.widthPixels, dm.heightPixels)));

        long sessionId = getIntent().getLongExtra(EXTRA_SESSION_ID, 0L);
        ArrayList<String> incoming = ImageViewerSession.getPaths(sessionId);
        if (incoming == null || incoming.isEmpty()) {
            incoming = getIntent().getStringArrayListExtra(EXTRA_PATHS);
        }
        if (incoming == null || incoming.isEmpty()) {
            String single = getIntent().getStringExtra(EXTRA_SINGLE_PATH);
            if (single != null && !single.isEmpty()) {
                incoming = new ArrayList<>(1);
                incoming.add(single);
            }
        }
        if (incoming == null || incoming.isEmpty()) {
            finish();
            return;
        }
        paths = incoming;
        int requestedIdx = ImageViewerSession.getIndex(sessionId, getIntent().getIntExtra(EXTRA_INDEX, 0));
        index = Math.max(0, Math.min(requestedIdx, paths.size() - 1));

        pagerView = findViewById(R.id.image_pager_view);
        topBar = findViewById(R.id.img_top_bar);
        bottomBar = findViewById(R.id.img_bottom_bar);
        ThemeHelper.applyOverlayBarInsets(topBar, bottomBar);
        btnFav = findViewById(R.id.btn_img_fav);
        tvFav = findViewById(R.id.tv_img_fav);

        pagerView.setOnSingleTapListener(() -> {
            chromeVisible = !chromeVisible;
            int vis = chromeVisible ? View.VISIBLE : View.GONE;
            topBar.setVisibility(vis);
            bottomBar.setVisibility(vis);
            ThemeHelper.setImmersiveFullscreen(this, !chromeVisible);
        });

        pagerView.setOnPageChangeListener(delta -> {
            int nextIdx = index + delta;
            if (nextIdx < 0 || nextIdx >= paths.size()) return;
            index = nextIdx;
            // The new currView is ALREADY on screen with the exact bitmap!
            // Only update metadata, neighbors availability, and prefetch the new off-screen slot.
            onCurrentIndexSettled();
        });

        View btnBack = findViewById(R.id.btn_img_back);
        View btnMore = findViewById(R.id.btn_img_more);
        View btnDetails = findViewById(R.id.btn_img_details);
        View btnShare = findViewById(R.id.btn_img_share);
        View btnFavWrap = findViewById(R.id.btn_img_fav_wrap);
        View btnEdit = findViewById(R.id.btn_img_edit);

        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnMore);
        ThemeHelper.applyPressScale(btnDetails);
        ThemeHelper.applyPressScale(btnShare);
        ThemeHelper.applyPressScale(btnFavWrap);
        ThemeHelper.applyPressScale(btnEdit);

        btnBack.setOnClickListener(v -> finish());
        btnMore.setOnClickListener(v -> openMoreMenu());
        btnDetails.setOnClickListener(v -> openDetails());
        btnShare.setOnClickListener(v -> {
            if (index >= 0 && index < paths.size()) {
                FileOps.shareFiles(this, Collections.singletonList(paths.get(index)));
            }
        });

        btnFavWrap.setOnClickListener(v -> {
            if (index >= 0 && index < paths.size()) {
                boolean starred = FavoritesStore.get(this).toggle(paths.get(index));
                applyFavState(starred);
            }
        });

        btnEdit.setOnClickListener(v -> openExternalEditor());

        loadCurrentFresh();
    }

    private void applyFavState(boolean starred) {
        int accent = AccentPalette.getAccentColor(this);
        int muted = getColor(R.color.text_primary);
        int col = starred ? accent : muted;
        btnFav.setColorFilter(col);
        tvFav.setTextColor(starred ? accent : muted);
    }

    private void openMoreMenu() {
        if (index < 0 || index >= paths.size()) return;
        File f = new File(paths.get(index));
        FileItem item = FileItem.fromFile(f, MimeUtils.guessMime(f.getName()));
        FileActionMenuHelper.showForViewer(this, item, true,
                this::handleCurrentFileChanged, this::handleCurrentFileRenamed);
    }

    private void openDetails() {
        if (index < 0 || index >= paths.size()) return;
        File f = new File(paths.get(index));
        DetailsSheetHelper.show(this, f, this::handleCurrentFileChanged, this::handleCurrentFileRenamed);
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
    }

    private void handleCurrentFileChanged() {
        if (index < 0 || index >= paths.size()) {
            finish();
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
                finish();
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
            startActivity(Intent.createChooser(edit, "Edit image"));
        } catch (Throwable t) {
            Toast.makeText(this, "No image editor found", Toast.LENGTH_SHORT).show();
        }
    }

    private String buildSubtitle(long sizeBytes, int origW, int origH) {
        StringBuilder sb = new StringBuilder();
        sb.append(FormatUtils.formatSize(sizeBytes));
        if (origW > 0 && origH > 0) {
            sb.append(" · ").append(origW).append(" × ").append(origH);
        }
        if (paths.size() > 1) {
            sb.append(" · ").append(index + 1).append("/").append(paths.size());
        }
        return sb.toString();
    }

    /** Called on initial open or after delete/edit when all 3 slots need binding. */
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
                        if ((isFinishing() || isDestroyed() || seq != loadSeq.get())) return;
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
        if (index < 0 || index >= paths.size()) return;
        pagerView.setNeighborsAvailable(index > 0, index < paths.size() - 1);
        final String path = paths.get(index);
        final File f = new File(path);
        final long sizeBytes = f.length();

        applyFavState(FavoritesStore.get(this).isFavorite(path));
        MediaPlayerUiHelper.bindImageViewerChrome(this, findViewById(android.R.id.content), paths, index,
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

        // Show 512px cached thumbnail at 0ms while full-res 32-bit HD decodes off-thread (zero black flash)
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
                if (isFinishing() || isDestroyed() || seq != loadSeq.get()) {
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

    /** Called right after interactive swipe settles — currView is ALREADY displaying the right bitmap! */
    private void onCurrentIndexSettled() {
        if (index < 0 || index >= paths.size()) return;
        pagerView.setNeighborsAvailable(index > 0, index < paths.size() - 1);
        final String path = paths.get(index);
        final File f = new File(path);
        final long sizeBytes = f.length();

        applyFavState(FavoritesStore.get(this).isFavorite(path));
        MediaPlayerUiHelper.bindImageViewerChrome(this, findViewById(android.R.id.content), paths, index,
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
            // Fast multi-swipe where neighbor hadn't finished decoding yet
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
                if (isFinishing() || isDestroyed()) return;
                DecodedImage di = decodeFull(p, maxDim);
                if (di == null || di.bitmap == null) return;
                main.post(() -> {
                    if (isFinishing() || isDestroyed() || !isInWindow(p)) {
                        if (!di.bitmap.isRecycled()) di.bitmap.recycle();
                        return;
                    }
                    putCacheSafe(p, di);
                    if (index - 1 >= 0 && p.equals(paths.get(index - 1))) {
                        pagerView.setPrevBitmap(di.bitmap);
                    } else if (index + 1 < paths.size() && p.equals(paths.get(index + 1))) {
                        pagerView.setNextBitmap(di.bitmap);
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

    @Override
    protected boolean shouldApplyDefaultSystemBars() {
        // Preserve dark media viewer system bars while still calling Activity.onPostCreate()
        return false;
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.viewer_stay, R.anim.viewer_exit);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (activeDecodeFuture != null) activeDecodeFuture.cancel(true);
        io.shutdownNow();
        prefetchIo.shutdownNow();
        if (pagerView != null) pagerView.clearAllDrawables();
        // Let ART reclaim native bitmap memory asynchronously off the exit transition frame
        decodedCache.clear();
    }
}
