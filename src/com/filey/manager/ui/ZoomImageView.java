package com.filey.manager.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ZoomImageView extends ImageView {
    public interface OnSwipeListener {
        void onSwipeLeft();
        void onSwipeRight();
    }

    public interface OnPageDragListener {
        boolean onPageDragStart(boolean forward);
        void onPageDragProgress(float progress, float touchYNorm);
        void onPageDragEnd(boolean commit, float velocityX);
    }

    public interface OnLongPressListener {
        void onLongPress(float x, float y);
    }

    public interface VectorRegionRenderer {
        Bitmap renderVectorRegion(float nL, float nT, float nR, float nB, int outW, int outH);
    }

    private final Matrix matrix = new Matrix();
    private final float[] values = new float[9];
    private final PointF lastTouch = new PointF();

    private ScaleGestureDetector scaleDetector;
    private GestureDetector gestureDetector;
    private static final ExecutorService REGION_IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FileyRegionDecode");
        t.setPriority(Thread.NORM_PRIORITY);
        return t;
    });

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Paint regionPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF regionNormRect = new RectF();
    private final RectF tempDispRect = new RectF();
    private final RectF drawDstRect = new RectF();

    private VectorRegionRenderer vectorRenderer;
    private String sourcePath;
    private int sourceOrigW = 0;
    private int sourceOrigH = 0;
    private int sourceExifDegrees = 0;
    private Bitmap regionBitmap;
    private int regionGen = 0;

    private float minScale = 1f;
    private float maxScale = 6.0f;
    private float currentScale = 1f;
    private boolean dragging = false;
    private Runnable onSingleTap;
    private OnSwipeListener swipeListener;
    private OnPageDragListener pageDragListener;
    private OnLongPressListener longPressListener;
    private VelocityTracker dragVelocity;
    private float dragTouchSlop = 18f;
    private float dragStartX, dragStartY, dragOriginX, dragLastProgress;
    private boolean pageDragActive = false;
    private boolean pageDragRejected = false;
    private boolean pageDragForward = true;
    private Runnable onMatrixChanged;

    private final Runnable regionRefineTask = this::decodeVisibleRegionAsync;

    public ZoomImageView(Context context) {
        super(context);
        init(context);
    }

    public ZoomImageView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context ctx) {
        setScaleType(ScaleType.MATRIX);
        dragTouchSlop = Math.max(12f, ViewConfiguration.get(ctx).getScaledTouchSlop());
        scaleDetector = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                float factor = detector.getScaleFactor();
                float target = currentScale * factor;
                if (target > maxScale) factor = maxScale / currentScale;
                else if (target < minScale) factor = minScale / currentScale;
                currentScale *= factor;
                matrix.postScale(factor, factor, detector.getFocusX(), detector.getFocusY());
                fixBounds();
                applyMatrix();
                return true;
            }
        });

        gestureDetector = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (currentScale > minScale + 0.15f) {
                    fitToView();
                } else {
                    float target = minScale * 2.5f;
                    float factor = target / currentScale;
                    currentScale = target;
                    matrix.postScale(factor, factor, e.getX(), e.getY());
                    fixBounds();
                    applyMatrix();
                }
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (onSingleTap != null) onSingleTap.run();
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                if (longPressListener != null && e != null) {
                    longPressListener.onLongPress(e.getX(), e.getY());
                }
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (e1 == null || e2 == null || swipeListener == null || pageDragActive) return false;
                if (currentScale > minScale + 0.08f) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > 90f && Math.abs(dx) > Math.abs(dy) * 1.4f && Math.abs(velocityX) > 300f) {
                    if (dx < 0) swipeListener.onSwipeLeft();
                    else swipeListener.onSwipeRight();
                    return true;
                }
                return false;
            }
        });
    }

    public void setOnSingleTapListener(Runnable r) {
        this.onSingleTap = r;
    }

    public void setOnSwipeListener(OnSwipeListener l) {
        this.swipeListener = l;
    }

    public void setOnPageDragListener(OnPageDragListener l) {
        this.pageDragListener = l;
    }

    public void setOnLongPressListener(OnLongPressListener l) {
        this.longPressListener = l;
    }

    public void setOnMatrixChangeListener(Runnable r) {
        this.onMatrixChanged = r;
    }

    public void setMaxScale(float max) {
        this.maxScale = Math.max(2.0f, max);
    }

    public void setVectorRegionRenderer(VectorRegionRenderer renderer) {
        this.vectorRenderer = renderer;
        clearRegionTile();
    }

    public boolean isZoomedIn() {
        return currentScale > minScale + 0.06f;
    }

    public boolean getImageDisplayRect(RectF out) {
        if (out == null || getDrawable() == null) return false;
        int dw = getDrawable().getIntrinsicWidth();
        int dh = getDrawable().getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) return false;
        out.set(0f, 0f, dw, dh);
        matrix.mapRect(out);
        return true;
    }

    /**
     * Supplies original file metadata so mega-resolution photos (>4096px) & tall screenshots
     * automatically decode a 1:1 native BitmapRegionDecoder tile when the user zooms in.
     */
    public void setSourceImageInfo(String path, int origW, int origH, int exifDegrees) {
        if (path != null && path.equals(sourcePath) && origW == sourceOrigW && origH == sourceOrigH) {
            return;
        }
        sourcePath = path;
        sourceOrigW = origW;
        sourceOrigH = origH;
        sourceExifDegrees = exifDegrees;
        clearRegionTile();
    }

    public void clearRegionTile() {
        regionGen++;
        uiHandler.removeCallbacks(regionRefineTask);
        if (regionBitmap != null) {
            Bitmap old = regionBitmap;
            regionBitmap = null;
            if (!old.isRecycled()) old.recycle();
            invalidate();
        }
    }

    private void applyMatrix() {
        setImageMatrix(matrix);
        if (onMatrixChanged != null) onMatrixChanged.run();
        scheduleRegionRefineIfNeeded();
    }

    private void scheduleRegionRefineIfNeeded() {
        uiHandler.removeCallbacks(regionRefineTask);
        Drawable d = getDrawable();
        if (d == null) return;
        if (vectorRenderer != null) {
            if (currentScale <= minScale * 1.15f) {
                if (regionBitmap != null) clearRegionTile();
                return;
            }
            uiHandler.postDelayed(regionRefineTask, 100L);
            return;
        }
        if (sourcePath == null || sourceOrigW <= 0 || sourceOrigH <= 0) return;
        int dw = d.getIntrinsicWidth();
        int dh = d.getIntrinsicHeight();
        boolean hasHigherNativeRes = (sourceOrigW > dw * 1.15f || sourceOrigH > dh * 1.15f);
        if (!hasHigherNativeRes || currentScale <= minScale * 1.05f) {
            if (regionBitmap != null) clearRegionTile();
            return;
        }
        uiHandler.postDelayed(regionRefineTask, 110L);
    }

    private void decodeVisibleRegionAsync() {
        if (getWidth() <= 0 || getHeight() <= 0) return;
        final VectorRegionRenderer vRenderer = vectorRenderer;
        if (vRenderer != null) {
            if (currentScale <= minScale * 1.15f) return;
            RectF disp = new RectF();
            if (!getImageDisplayRect(disp) || disp.width() <= 1f || disp.height() <= 1f) return;
            float visL = Math.max(0f, disp.left);
            float visT = Math.max(0f, disp.top);
            float visR = Math.min(getWidth(), disp.right);
            float visB = Math.min(getHeight(), disp.bottom);
            if (visR <= visL + 2f || visB <= visT + 2f) return;

            final float nL = Math.max(0f, Math.min(1f, (visL - disp.left) / disp.width()));
            final float nT = Math.max(0f, Math.min(1f, (visT - disp.top) / disp.height()));
            final float nR = Math.max(0f, Math.min(1f, (visR - disp.left) / disp.width()));
            final float nB = Math.max(0f, Math.min(1f, (visB - disp.top) / disp.height()));
            if (nR <= nL + 0.005f || nB <= nT + 0.005f) return;

            int rawOutW = Math.max(64, Math.round(visR - visL));
            int rawOutH = Math.max(64, Math.round(visB - visT));
            float cap = 1600f / Math.max(rawOutW, rawOutH);
            final int outW = cap < 1f ? Math.max(64, Math.round(rawOutW * cap)) : rawOutW;
            final int outH = cap < 1f ? Math.max(64, Math.round(rawOutH * cap)) : rawOutH;
            final int gen = ++regionGen;
            REGION_IO.execute(() -> {
                Bitmap tile = vRenderer.renderVectorRegion(nL, nT, nR, nB, outW, outH);
                if (tile == null) return;
                uiHandler.post(() -> {
                    if (gen != regionGen || vectorRenderer != vRenderer || currentScale <= minScale * 1.15f) {
                        if (!tile.isRecycled()) tile.recycle();
                        return;
                    }
                    Bitmap prev = regionBitmap;
                    regionBitmap = tile;
                    regionNormRect.set(nL, nT, nR, nB);
                    invalidate();
                    if (prev != null && prev != tile && !prev.isRecycled()) {
                        prev.recycle();
                    }
                });
            });
            return;
        }

        final String path = sourcePath;
        final int origW = sourceOrigW;
        final int origH = sourceOrigH;
        final int degrees = sourceExifDegrees;
        if (path == null || origW <= 0 || origH <= 0) return;
        if (currentScale <= minScale * 1.05f) return;

        RectF disp = new RectF();
        if (!getImageDisplayRect(disp) || disp.width() <= 1f || disp.height() <= 1f) return;

        float visL = Math.max(0f, disp.left);
        float visT = Math.max(0f, disp.top);
        float visR = Math.min(getWidth(), disp.right);
        float visB = Math.min(getHeight(), disp.bottom);
        if (visR <= visL + 2f || visB <= visT + 2f) return;

        final float nL = Math.max(0f, Math.min(1f, (visL - disp.left) / disp.width()));
        final float nT = Math.max(0f, Math.min(1f, (visT - disp.top) / disp.height()));
        final float nR = Math.max(0f, Math.min(1f, (visR - disp.left) / disp.width()));
        final float nB = Math.max(0f, Math.min(1f, (visB - disp.top) / disp.height()));
        if (nR <= nL + 0.01f || nB <= nT + 0.01f) return;

        final int gen = ++regionGen;
        REGION_IO.execute(() -> {
            BitmapRegionDecoder decoder = null;
            try {
                decoder = BitmapRegionDecoder.newInstance(path, false);
                if (decoder == null) return;
                int rawW = decoder.getWidth();
                int rawH = decoder.getHeight();
                if (rawW <= 0 || rawH <= 0) return;

                // Map oriented normalized rect back to raw file pixel coordinates
                float rL, rT, rR, rB;
                if (degrees == 90) {
                    rL = nT; rT = 1f - nR; rR = nB; rB = 1f - nL;
                } else if (degrees == 180) {
                    rL = 1f - nR; rT = 1f - nB; rR = 1f - nL; rB = 1f - nT;
                } else if (degrees == 270) {
                    rL = 1f - nB; rT = nL; rR = 1f - nT; rB = nR;
                } else {
                    rL = nL; rT = nT; rR = nR; rB = nB;
                }

                int left = Math.max(0, Math.min(rawW - 1, Math.round(rL * rawW)));
                int top = Math.max(0, Math.min(rawH - 1, Math.round(rT * rawH)));
                int right = Math.max(left + 1, Math.min(rawW, Math.round(rR * rawW)));
                int bottom = Math.max(top + 1, Math.min(rawH, Math.round(rB * rawH)));
                Rect crop = new Rect(left, top, right, bottom);

                int sample = 1;
                int maxEdge = Math.max(crop.width(), crop.height());
                while (maxEdge / sample > 2048) sample *= 2;

                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap tile = decoder.decodeRegion(crop, opts);
                if (tile == null) return;

                if (degrees != 0) {
                    Matrix rm = new Matrix();
                    rm.postRotate(degrees);
                    Bitmap rotated = Bitmap.createBitmap(tile, 0, 0, tile.getWidth(), tile.getHeight(), rm, true);
                    if (rotated != tile) tile.recycle();
                    tile = rotated;
                }

                final Bitmap ready = tile;
                uiHandler.post(() -> {
                    if (gen != regionGen || currentScale <= minScale * 1.2f) {
                        if (!ready.isRecycled()) ready.recycle();
                        return;
                    }
                    Bitmap old = regionBitmap;
                    regionBitmap = ready;
                    regionNormRect.set(nL, nT, nR, nB);
                    if (old != null && old != ready && !old.isRecycled()) old.recycle();
                    invalidate();
                });
            } catch (Throwable ignored) {
            } finally {
                if (decoder != null) {
                    try { decoder.recycle(); } catch (Throwable ignored) {}
                }
            }
        });
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (regionBitmap != null && !regionBitmap.isRecycled() && currentScale > minScale * 1.2f) {
            if (getImageDisplayRect(tempDispRect) && tempDispRect.width() > 1f && tempDispRect.height() > 1f) {
                drawDstRect.set(
                        tempDispRect.left + regionNormRect.left * tempDispRect.width(),
                        tempDispRect.top + regionNormRect.top * tempDispRect.height(),
                        tempDispRect.left + regionNormRect.right * tempDispRect.width(),
                        tempDispRect.top + regionNormRect.bottom * tempDispRect.height());
                canvas.drawBitmap(regionBitmap, null, drawDstRect, regionPaint);
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopCurrentAnimation();
        clearRegionTile();
    }

    public void stopAnimation() {
        stopCurrentAnimation();
    }

    private void stopCurrentAnimation() {
        if (Build.VERSION.SDK_INT >= 28) {
            Drawable d = getDrawable();
            if (d instanceof AnimatedImageDrawable) {
                try { ((AnimatedImageDrawable) d).stop(); } catch (Throwable ignored) {}
            }
        }
    }

    @Override
    public void setImageDrawable(Drawable drawable) {
        if (drawable != getDrawable()) {
            stopCurrentAnimation();
        }
        super.setImageDrawable(drawable);
    }

    public void setAnimatedDrawable(Drawable d) {
        stopCurrentAnimation();
        clearRegionTile();
        super.setImageDrawable(d);
        if (getWidth() > 0 && getHeight() > 0) {
            fitToView();
        } else {
            post(this::fitToView);
        }
        if (Build.VERSION.SDK_INT >= 28 && d instanceof AnimatedImageDrawable) {
            try { ((AnimatedImageDrawable) d).start(); } catch (Throwable ignored) {}
        }
    }

    @Override
    public void setImageBitmap(Bitmap bm) {
        stopCurrentAnimation();
        clearRegionTile();
        super.setImageBitmap(bm);
        // Compute exact fit matrix synchronously before the first draw frame
        // to eliminate the 1-frame zoom-flash / matrix fluctuation on swipe.
        if (getWidth() > 0 && getHeight() > 0) {
            fitToView();
        } else {
            post(this::fitToView);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        fitToView();
    }

    public void fitToView() {
        if (getDrawable() == null || getWidth() == 0 || getHeight() == 0) return;
        float vw = getWidth();
        float vh = getHeight();
        float dw = getDrawable().getIntrinsicWidth();
        float dh = getDrawable().getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) return;

        float scale = Math.min(vw / dw, vh / dh);
        minScale = scale;
        maxScale = scale * 6.0f;
        currentScale = scale;

        float dx = (vw - dw * scale) * 0.5f;
        float dy = (vh - dh * scale) * 0.5f;

        matrix.reset();
        matrix.postScale(scale, scale);
        matrix.postTranslate(dx, dy);
        applyMatrix();
    }

    private void fixBounds() {
        if (getDrawable() == null) return;
        matrix.getValues(values);
        float transX = values[Matrix.MTRANS_X];
        float transY = values[Matrix.MTRANS_Y];
        float contentW = getDrawable().getIntrinsicWidth() * currentScale;
        float contentH = getDrawable().getIntrinsicHeight() * currentScale;
        float vw = getWidth();
        float vh = getHeight();

        float fixX = 0f;
        if (contentW <= vw) fixX = (vw - contentW) * 0.5f - transX;
        else if (transX > 0) fixX = -transX;
        else if (transX + contentW < vw) fixX = vw - (transX + contentW);

        float fixY = 0f;
        if (contentH <= vh) fixY = (vh - contentH) * 0.5f - transY;
        else if (transY > 0) fixY = -transY;
        else if (transY + contentH < vh) fixY = vh - (transY + contentH);

        if (fixX != 0f || fixY != 0f) matrix.postTranslate(fixX, fixY);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        scaleDetector.onTouchEvent(ev);

        if (pageDragListener != null) {
            if (dragVelocity == null) dragVelocity = VelocityTracker.obtain();
            dragVelocity.addMovement(ev);
        }

        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_POINTER_DOWN && pageDragActive) {
            pageDragActive = false;
            pageDragRejected = true;
            if (pageDragListener != null) pageDragListener.onPageDragEnd(false, 0f);
        }

        if (!pageDragActive) {
            gestureDetector.onTouchEvent(ev);
        }

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                lastTouch.set(ev.getX(), ev.getY());
                dragStartX = ev.getX();
                dragStartY = ev.getY();
                dragLastProgress = 0f;
                pageDragActive = false;
                pageDragRejected = false;
                dragging = true;
                break;
            case MotionEvent.ACTION_MOVE:
                if (dragging && !scaleDetector.isInProgress() && ev.getPointerCount() == 1) {
                    if (currentScale > minScale + 0.05f) {
                        float dx = ev.getX() - lastTouch.x;
                        float dy = ev.getY() - lastTouch.y;
                        matrix.postTranslate(dx, dy);
                        fixBounds();
                        applyMatrix();
                        lastTouch.set(ev.getX(), ev.getY());
                    } else if (pageDragListener != null && !pageDragRejected) {
                        float dx = ev.getX() - dragStartX;
                        float dy = ev.getY() - dragStartY;
                        if (!pageDragActive) {
                            if (Math.abs(dy) > dragTouchSlop * 1.4f && Math.abs(dy) > Math.abs(dx)) {
                                pageDragRejected = true;
                            } else if (Math.abs(dx) > dragTouchSlop && Math.abs(dx) > Math.abs(dy) * 1.15f) {
                                boolean forward = dx < 0f;
                                if (pageDragListener.onPageDragStart(forward)) {
                                    pageDragActive = true;
                                    pageDragForward = forward;
                                    dragOriginX = ev.getX();
                                } else {
                                    pageDragRejected = true;
                                }
                            }
                        }
                        if (pageDragActive) {
                            float travel = Math.max(1f, getWidth() * 0.64f);
                            float signed = pageDragForward ? (dragOriginX - ev.getX()) : (ev.getX() - dragOriginX);
                            float progress = Math.max(0f, Math.min(1f, signed / travel));
                            float touchYNorm = getHeight() > 0 ? Math.max(0f, Math.min(1f, ev.getY() / (float) getHeight())) : 0.5f;
                            dragLastProgress = progress;
                            pageDragListener.onPageDragProgress(progress, touchYNorm);
                        }
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                if (pageDragActive && pageDragListener != null) {
                    float vx = 0f;
                    if (dragVelocity != null) {
                        dragVelocity.computeCurrentVelocity(1000);
                        vx = dragVelocity.getXVelocity();
                    }
                    boolean fastForward = pageDragForward ? (vx < -380f) : (vx > 380f);
                    boolean fastReverse = pageDragForward ? (vx > 380f) : (vx < -380f);
                    boolean commit = (action == MotionEvent.ACTION_UP) && !fastReverse
                            && (dragLastProgress > 0.22f || (fastForward && dragLastProgress > 0.03f));
                    pageDragActive = false;
                    pageDragListener.onPageDragEnd(commit, vx);
                }
                if (dragVelocity != null) {
                    dragVelocity.recycle();
                    dragVelocity = null;
                }
                break;
        }
        return true;
    }
}
