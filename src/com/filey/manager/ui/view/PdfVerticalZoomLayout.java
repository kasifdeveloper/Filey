package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.OverScroller;

/**
 * Rock-Solid Pinch-to-Zoom & Double-Tap Zoom host for continuous vertical PDF scrolling.
 * - 1.0x: native 120fps ListView vertical scroll & fling
 * - 1.0x..5.0x: spike-free focal-point pinch zoom + double-tap (1x <-> 2.5x)
 * - Zero-jump finger-lift re-anchoring after pinch
 * - Native OverScroller momentum fling + sub-pixel smooth ListView cross-page overflow
 */
public class PdfVerticalZoomLayout extends FrameLayout {

    public interface OnZoomChangeListener {
        void onZoomChanged(float scale);
    }

    public interface OnViewportSettledListener {
        void onViewportSettled(float scale, float panX, float panY, int viewW, int viewH);
    }

    public interface OnLongPressListener {
        void onLongPress(float x, float y);
    }

    private static final float MIN_SCALE = 1.0f;
    private static final float MAX_SCALE = 5.0f;
    private static final float DOUBLE_TAP_SCALE = 2.5f;

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private final OverScroller scroller;
    private final int touchSlop;
    private final int minFlingVelocity;
    private final int maxFlingVelocity;
    private final float minPinchSpan;

    private float scale = 1.0f;
    private float panX = 0f;
    private float panY = 0f;
    private float scrollRemainderY = 0f;

    private float lastX = 0f;
    private float lastY = 0f;
    private int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private boolean isPanning = false;
    private boolean isPinching = false;
    private boolean justFinishedPinch = false;

    private VelocityTracker velocityTracker;
    private int lastFlingX = 0;
    private int lastFlingY = 0;
    private boolean isFlinging = false;

    private ValueAnimator zoomAnim;
    private Runnable onSingleTap;
    private OnZoomChangeListener zoomChangeListener;
    private OnViewportSettledListener viewportSettledListener;
    private OnLongPressListener longPressListener;
    private ListView targetListView;
    private final Handler settleHandler = new Handler(Looper.getMainLooper());
    private final Paint crispPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect crispDstRect = new Rect();
    private Bitmap crispOverlay;
    private float crispScale = 1f;
    private float crispPanX = 0f;
    private float crispPanY = 0f;

    private final Runnable settleTask = () -> {
        if (viewportSettledListener != null && !isPinching && !isFlinging
                && scale > 1.15f && getWidth() > 0 && getHeight() > 0) {
            viewportSettledListener.onViewportSettled(scale, panX, panY, getWidth(), getHeight());
        }
    };

    private final Runnable flingTick = new Runnable() {
        @Override
        public void run() {
            if (!isFlinging || !scroller.computeScrollOffset()) {
                isFlinging = false;
                scheduleViewportSettle();
                return;
            }
            int curX = scroller.getCurrX();
            int curY = scroller.getCurrY();
            float dx = curX - lastFlingX;
            float dy = curY - lastFlingY;
            lastFlingX = curX;
            lastFlingY = curY;

            if (isZoomedIn()) {
                applyPanDelta(dx, dy);
                postOnAnimation(this);
            } else {
                stopFling();
            }
        }
    };

    public PdfVerticalZoomLayout(Context context) {
        this(context, null);
    }

    public PdfVerticalZoomLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        ViewConfiguration vc = ViewConfiguration.get(context);
        this.touchSlop = vc.getScaledTouchSlop();
        this.minFlingVelocity = vc.getScaledMinimumFlingVelocity();
        this.maxFlingVelocity = vc.getScaledMaximumFlingVelocity();
        this.minPinchSpan = 24f * context.getResources().getDisplayMetrics().density;
        this.scroller = new OverScroller(context);

        this.scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector detector) {
                cancelZoomAnim();
                stopFling();
                isPinching = true;
                isPanning = false;
                justFinishedPinch = false;
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                if (detector.getCurrentSpan() < minPinchSpan) return false;
                float factor = detector.getScaleFactor();
                if (Float.isNaN(factor) || Float.isInfinite(factor) || factor <= 0f) return false;
                // Clamp per-frame spike and ignore micro-jitter for rock-solid pinch feel
                if (Math.abs(factor - 1f) < 0.002f) return true;
                factor = clamp(factor, 0.82f, 1.22f);
                float nextScale = clamp(scale * factor, MIN_SCALE, MAX_SCALE);
                applyScaleAround(nextScale, detector.getFocusX(), detector.getFocusY());
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector detector) {
                isPinching = false;
                justFinishedPinch = true;
                if (scale < 1.05f) {
                    animateTo(1.0f, 0f, 0f);
                } else {
                    notifyZoomChanged();
                }
            }
        });
        this.scaleDetector.setQuickScaleEnabled(false);

        this.gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                cancelZoomAnim();
                stopFling();
                if (scale > 1.15f) {
                    animateTo(1.0f, 0f, 0f);
                } else {
                    float targetScale = DOUBLE_TAP_SCALE;
                    float fx = e.getX();
                    float fy = e.getY();
                    float targetPanX = clamp(fx - (fx - panX) * (targetScale / scale), -(targetScale - 1f) * getWidth(), 0f);
                    float targetPanY = clamp(fy - (fy - panY) * (targetScale / scale), -(targetScale - 1f) * getHeight(), 0f);
                    animateTo(targetScale, targetPanX, targetPanY);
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
                if (longPressListener != null && !isPinching && !isPanning && e != null) {
                    longPressListener.onLongPress(e.getX(), e.getY());
                }
            }
        });
    }

    public void attachListView(ListView lv) {
        this.targetListView = lv;
        if (lv != null) {
            lv.setPivotX(0f);
            lv.setPivotY(0f);
        }
    }

    public void setOnSingleTapListener(Runnable r) { this.onSingleTap = r; }
    public void setOnZoomChangeListener(OnZoomChangeListener l) { this.zoomChangeListener = l; }
    public void setOnViewportSettledListener(OnViewportSettledListener l) { this.viewportSettledListener = l; }
    public void setOnLongPressListener(OnLongPressListener l) { this.longPressListener = l; }

    public float getPanX() { return panX; }
    public float getPanY() { return panY; }
    public float getZoomScale() { return scale; }
    public boolean isZoomedIn() { return scale > 1.04f; }

    public void setCrispOverlay(Bitmap bmp, float forScale, float forPanX, float forPanY) {
        if (bmp == null || bmp.isRecycled()) return;
        if (isPinching || isFlinging
                || Math.abs(forScale - scale) > 0.02f
                || Math.abs(forPanX - panX) > 2f
                || Math.abs(forPanY - panY) > 2f
                || scale <= 1.15f) {
            bmp.recycle();
            return;
        }
        Bitmap old = crispOverlay;
        crispOverlay = bmp;
        crispScale = forScale;
        crispPanX = forPanX;
        crispPanY = forPanY;
        invalidate();
        if (old != null && old != bmp && !old.isRecycled()) old.recycle();
    }

    public void clearCrispOverlay() {
        settleHandler.removeCallbacks(settleTask);
        if (crispOverlay != null) {
            Bitmap old = crispOverlay;
            crispOverlay = null;
            invalidate();
            if (!old.isRecycled()) old.recycle();
        }
    }

    private void scheduleViewportSettle() {
        settleHandler.removeCallbacks(settleTask);
        if (scale > 1.15f && !isPinching && !isFlinging && viewportSettledListener != null) {
            settleHandler.postDelayed(settleTask, 140L);
        }
    }

    public void resetZoom() {
        cancelZoomAnim();
        stopFling();
        scale = 1.0f;
        panX = 0f;
        panY = 0f;
        scrollRemainderY = 0f;
        justFinishedPinch = false;
        applyTransform();
        notifyZoomChanged();
    }

    private View getTransformChild() {
        if (targetListView != null) return targetListView;
        return getChildCount() > 0 ? getChildAt(0) : null;
    }

    private void applyScaleAround(float nextScale, float focusX, float focusY) {
        if (Math.abs(nextScale - scale) < 0.0005f) return;
        float ratio = nextScale / scale;
        panX = focusX - (focusX - panX) * ratio;
        panY = focusY - (focusY - panY) * ratio;
        scale = nextScale;
        clampPan();
        applyTransform();
    }

    private void applyPanDelta(float dx, float dy) {
        panX += dx;
        float prevPanY = panY;
        float desiredPanY = prevPanY + dy;
        float minY = -(scale - 1f) * getHeight();
        float clampedPanY = clamp(desiredPanY, minY, 0f);
        float overflowY = desiredPanY - clampedPanY;
        panY = clampedPanY;
        clampPan();
        applyTransform();

        // Sub-pixel accurate ListView scroll when zoomed pan reaches top/bottom edge
        if (targetListView != null && Math.abs(overflowY) >= 0.1f) {
            scrollRemainderY += (-overflowY / scale);
            int scrollDelta = (int) scrollRemainderY;
            if (scrollDelta != 0) {
                scrollRemainderY -= scrollDelta;
                targetListView.scrollListBy(scrollDelta);
            }
        }
    }

    private void clampPan() {
        float w = getWidth();
        float h = getHeight();
        if (scale <= 1.001f || w <= 0f || h <= 0f) {
            panX = 0f;
            panY = 0f;
            return;
        }
        float minX = -(scale - 1f) * w;
        float minY = -(scale - 1f) * h;
        panX = clamp(panX, minX, 0f);
        panY = clamp(panY, minY, 0f);
    }

    private void applyTransform() {
        clearCrispOverlay();
        View child = getTransformChild();
        if (child == null) return;
        child.setPivotX(0f);
        child.setPivotY(0f);
        child.setScaleX(scale);
        child.setScaleY(scale);
        child.setTranslationX(panX);
        child.setTranslationY(panY);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (crispOverlay != null && !crispOverlay.isRecycled() && scale > 1.15f
                && Math.abs(crispScale - scale) <= 0.02f
                && Math.abs(crispPanX - panX) <= 2f
                && Math.abs(crispPanY - panY) <= 2f) {
            crispDstRect.set(0, 0, getWidth(), getHeight());
            canvas.drawBitmap(crispOverlay, null, crispDstRect, crispPaint);
        }
    }

    private void animateTo(final float targetScale, final float targetPanX, final float targetPanY) {
        cancelZoomAnim();
        stopFling();
        final float startScale = scale;
        final float startPanX = panX;
        final float startPanY = panY;
        zoomAnim = ValueAnimator.ofFloat(0f, 1f);
        zoomAnim.setDuration(220L);
        zoomAnim.setInterpolator(new DecelerateInterpolator(2.0f));
        zoomAnim.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            scale = startScale + (targetScale - startScale) * t;
            panX = startPanX + (targetPanX - startPanX) * t;
            panY = startPanY + (targetPanY - startPanY) * t;
            clampPan();
            applyTransform();
            if (t >= 0.999f) {
                notifyZoomChanged();
            }
        });
        zoomAnim.start();
    }

    private void cancelZoomAnim() {
        if (zoomAnim != null) {
            zoomAnim.cancel();
            zoomAnim = null;
        }
    }

    private void stopFling() {
        isFlinging = false;
        removeCallbacks(flingTick);
        if (!scroller.isFinished()) {
            scroller.abortAnimation();
        }
    }

    private void recycleVelocityTracker() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    private void notifyZoomChanged() {
        if (zoomChangeListener != null) {
            zoomChangeListener.onZoomChanged(scale);
        }
        if (scale > 1.15f) {
            scheduleViewportSettle();
        } else {
            clearCrispOverlay();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        clampPan();
        applyTransform();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        cancelZoomAnim();
        stopFling();
        recycleVelocityTracker();
        clearCrispOverlay();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            stopFling();
        }
        scaleDetector.onTouchEvent(ev);
        gestureDetector.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (isPinching || ev.getPointerCount() > 1) {
            return true;
        }
        if (!isZoomedIn()) {
            return false;
        }
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                activePointerId = ev.getPointerId(0);
                lastX = ev.getX();
                lastY = ev.getY();
                isPanning = false;
                justFinishedPinch = false;
                recycleVelocityTracker();
                velocityTracker = VelocityTracker.obtain();
                velocityTracker.addMovement(ev);
                return false;
            case MotionEvent.ACTION_MOVE:
                int idx = ev.findPointerIndex(activePointerId);
                if (idx < 0) {
                    activePointerId = ev.getPointerId(0);
                    lastX = ev.getX(0);
                    lastY = ev.getY(0);
                    return false;
                }
                float dx = ev.getX(idx) - lastX;
                float dy = ev.getY(idx) - lastY;
                if (Math.hypot(dx, dy) > touchSlop) {
                    isPanning = true;
                    lastX = ev.getX(idx);
                    lastY = ev.getY(idx);
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                isPanning = false;
                justFinishedPinch = false;
                recycleVelocityTracker();
                return false;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();

        // Always re-anchor remaining pointer on finger lift (prevents post-pinch teleport jump!)
        if (action == MotionEvent.ACTION_POINTER_UP) {
            int liftedIdx = ev.getActionIndex();
            int remainingIdx = (liftedIdx == 0) ? 1 : 0;
            if (remainingIdx < ev.getPointerCount()) {
                activePointerId = ev.getPointerId(remainingIdx);
                lastX = ev.getX(remainingIdx);
                lastY = ev.getY(remainingIdx);
                justFinishedPinch = true;
            }
            return true;
        }

        if (isPinching || ev.getPointerCount() > 1) {
            recycleVelocityTracker();
            return true;
        }

        if (!isZoomedIn()) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                isPanning = false;
                justFinishedPinch = false;
                recycleVelocityTracker();
            }
            return true;
        }

        if (velocityTracker == null) {
            velocityTracker = VelocityTracker.obtain();
        }
        velocityTracker.addMovement(ev);

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                stopFling();
                activePointerId = ev.getPointerId(0);
                lastX = ev.getX();
                lastY = ev.getY();
                justFinishedPinch = false;
                return true;

            case MotionEvent.ACTION_MOVE: {
                int idx = ev.findPointerIndex(activePointerId);
                if (idx < 0) {
                    activePointerId = ev.getPointerId(0);
                    lastX = ev.getX(0);
                    lastY = ev.getY(0);
                    justFinishedPinch = false;
                    return true;
                }
                float x = ev.getX(idx);
                float y = ev.getY(idx);
                if (justFinishedPinch) {
                    // Seed anchor cleanly on first single-finger move after pinch
                    lastX = x;
                    lastY = y;
                    justFinishedPinch = false;
                    return true;
                }
                float dx = x - lastX;
                float dy = y - lastY;
                lastX = x;
                lastY = y;
                applyPanDelta(dx, dy);
                return true;
            }

            case MotionEvent.ACTION_UP: {
                float vx = 0f, vy = 0f;
                if (velocityTracker != null && !justFinishedPinch) {
                    velocityTracker.computeCurrentVelocity(1000, maxFlingVelocity);
                    vx = velocityTracker.getXVelocity(activePointerId);
                    vy = velocityTracker.getYVelocity(activePointerId);
                }
                recycleVelocityTracker();
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                isPanning = false;
                justFinishedPinch = false;

                if (Math.hypot(vx, vy) > minFlingVelocity) {
                    lastFlingX = 0;
                    lastFlingY = 0;
                    scroller.fling(0, 0, Math.round(vx), Math.round(vy),
                            -100000, 100000, -100000, 100000);
                    isFlinging = true;
                    postOnAnimation(flingTick);
                } else {
                    scheduleViewportSettle();
                }
                return true;
            }

            case MotionEvent.ACTION_CANCEL:
                recycleVelocityTracker();
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                isPanning = false;
                justFinishedPinch = false;
                scheduleViewportSettle();
                return true;
        }
        return true;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
