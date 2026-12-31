package com.filey.manager.ui.view;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.OverScroller;

import com.filey.manager.ui.ZoomImageView;
import com.filey.manager.util.ThemeHelper;

/**
 * Pure-Java 3-slot interactive side-by-side horizontal image pager (Zero AndroidX ViewPager).
 * Drags prev/curr/next ZoomImageViews 1:1 with finger + 12dp black gap, snaps with OverScroller,
 * rotates ZoomImageView slots in-place on settle for 0ms zero-flash page turns, and supports
 * Google-Photos-style Swipe-Down-to-Dismiss using raw screen coordinates when unzoomed.
 */
public class ImagePagerView extends FrameLayout {
    public interface OnPageChangeListener {
        /** @param delta +1 for next image, -1 for previous image */
        void onPageTurned(int delta);
    }

    public interface OnVerticalDismissListener {
        /** Continuous 1:1 drag callback during downward swipe (dy in px, progress 0..1). */
        void onDismissDrag(float dy, float progress);
        /** Released past threshold or flung down. */
        void onDismissTriggered(float currentDy, float velocityY);
        /** Released below threshold or interrupted; spring back to rest. */
        void onDismissCanceled();
    }

    private ZoomImageView prevView;
    private ZoomImageView currView;
    private ZoomImageView nextView;

    private Bitmap prevBmp;
    private Bitmap currBmp;
    private Bitmap nextBmp;

    private boolean hasPrev = false;
    private boolean hasNext = false;

    private int pageGapPx;
    private int touchSlop;
    private int minFlingVel;
    private OverScroller scroller;
    private VelocityTracker velocityTracker;

    private float downX, downY, downRawY, lastX;
    private boolean isDragging = false;
    private boolean isVerticalDragging = false;
    private float dragOffsetX = 0f;
    private float dragOffsetY = 0f;
    private int pendingTurnDelta = 0;

    private Runnable onSingleTap;
    private OnPageChangeListener pageChangeListener;
    private OnVerticalDismissListener verticalDismissListener;

    private final Runnable settleRunnable = new Runnable() {
        @Override
        public void run() {
            if (scroller.computeScrollOffset()) {
                dragOffsetX = scroller.getCurrX();
                applyTranslations();
                postOnAnimation(this);
            } else {
                dragOffsetX = scroller.getFinalX();
                if (pendingTurnDelta != 0) {
                    int delta = pendingTurnDelta;
                    pendingTurnDelta = 0;
                    rotateSlots(delta);
                    dragOffsetX = 0f;
                    applyTranslations();
                    if (pageChangeListener != null) {
                        pageChangeListener.onPageTurned(delta);
                    }
                } else {
                    dragOffsetX = 0f;
                    applyTranslations();
                }
            }
        }
    };

    public ImagePagerView(Context context) {
        super(context);
        init(context);
    }

    public ImagePagerView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context ctx) {
        pageGapPx = ThemeHelper.dp(ctx, 12);
        ViewConfiguration vc = ViewConfiguration.get(ctx);
        touchSlop = vc.getScaledTouchSlop();
        minFlingVel = Math.max(500, vc.getScaledMinimumFlingVelocity() * 4);
        scroller = new OverScroller(ctx, new DecelerateInterpolator(2.0f));

        prevView = createSlot(ctx);
        currView = createSlot(ctx);
        nextView = createSlot(ctx);

        addView(prevView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        addView(currView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        addView(nextView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    private ZoomImageView createSlot(Context ctx) {
        ZoomImageView zv = new ZoomImageView(ctx);
        zv.setOnSingleTapListener(() -> {
            if (onSingleTap != null) onSingleTap.run();
        });
        return zv;
    }

    public void setOnSingleTapListener(Runnable r) {
        this.onSingleTap = r;
    }

    public void setOnPageChangeListener(OnPageChangeListener l) {
        this.pageChangeListener = l;
    }

    public void setOnVerticalDismissListener(OnVerticalDismissListener l) {
        this.verticalDismissListener = l;
    }

    public void setNeighborsAvailable(boolean hasPrev, boolean hasNext) {
        this.hasPrev = hasPrev;
        this.hasNext = hasNext;
        prevView.setVisibility(hasPrev ? VISIBLE : INVISIBLE);
        nextView.setVisibility(hasNext ? VISIBLE : INVISIBLE);
    }

    public void setCurrentBitmap(Bitmap bmp) {
        currBmp = bmp;
        if (bmp != null && !bmp.isRecycled()) {
            currView.setImageBitmap(bmp);
        } else {
            currView.setImageDrawable(null);
        }
    }

    public void setCurrentAnimatedDrawable(Drawable d) {
        currBmp = null;
        if (d != null) {
            currView.setAnimatedDrawable(d);
        } else {
            currView.setImageDrawable(null);
        }
    }

    public void setCurrentSourceInfo(String path, int origW, int origH, int exifDegrees) {
        currView.setSourceImageInfo(path, origW, origH, exifDegrees);
    }

    public void setPrevSourceInfo(String path, int origW, int origH, int exifDegrees) {
        prevView.setSourceImageInfo(path, origW, origH, exifDegrees);
    }

    public void setNextSourceInfo(String path, int origW, int origH, int exifDegrees) {
        nextView.setSourceImageInfo(path, origW, origH, exifDegrees);
    }

    public void setPrevBitmap(Bitmap bmp) {
        prevBmp = bmp;
        if (bmp != null && !bmp.isRecycled()) {
            prevView.setImageBitmap(bmp);
        } else {
            prevView.setImageDrawable(null);
        }
    }

    public void setNextBitmap(Bitmap bmp) {
        nextBmp = bmp;
        if (bmp != null && !bmp.isRecycled()) {
            nextView.setImageBitmap(bmp);
        } else {
            nextView.setImageDrawable(null);
        }
    }

    public boolean isBitmapAttached(Bitmap bmp) {
        return bmp != null && (bmp == prevBmp || bmp == currBmp || bmp == nextBmp);
    }

    public void clearAllDrawables() {
        removeCallbacks(settleRunnable);
        scroller.abortAnimation();
        isDragging = false;
        isVerticalDragging = false;
        dragOffsetX = 0f;
        dragOffsetY = 0f;
        pendingTurnDelta = 0;
        prevBmp = null;
        currBmp = null;
        nextBmp = null;
        prevView.setSourceImageInfo(null, 0, 0, 0);
        currView.setSourceImageInfo(null, 0, 0, 0);
        nextView.setSourceImageInfo(null, 0, 0, 0);
        prevView.setImageDrawable(null);
        currView.setImageDrawable(null);
        nextView.setImageDrawable(null);
        applyTranslations();
    }

    private int pageStride() {
        return getWidth() + pageGapPx;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        applyTranslations();
    }

    private void applyTranslations() {
        int stride = pageStride();
        if (stride <= 0) return;
        prevView.setTranslationX(-stride + dragOffsetX);
        currView.setTranslationX(dragOffsetX);
        nextView.setTranslationX(stride + dragOffsetX);
    }

    private void rotateSlots(int delta) {
        if (delta > 0) {
            ZoomImageView oldPrev = prevView;
            prevView = currView;
            prevBmp = currBmp;

            currView = nextView;
            currBmp = nextBmp;

            nextView = oldPrev;
            nextBmp = null;
            nextView.setImageDrawable(null);
            prevView.stopAnimation();
            prevView.fitToView();
        } else if (delta < 0) {
            ZoomImageView oldNext = nextView;
            nextView = currView;
            nextBmp = currBmp;

            currView = prevView;
            currBmp = prevBmp;

            prevView = oldNext;
            prevBmp = null;
            prevView.setImageDrawable(null);
            nextView.stopAnimation();
            nextView.fitToView();
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (ev.getPointerCount() > 1) {
            isDragging = false;
            if (isVerticalDragging) {
                isVerticalDragging = false;
                if (verticalDismissListener != null) verticalDismissListener.onDismissCanceled();
            }
            return false;
        }
        if (currView.isZoomedIn()) {
            return false;
        }

        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!scroller.isFinished()) {
                    removeCallbacks(settleRunnable);
                    scroller.abortAnimation();
                    if (pendingTurnDelta != 0) {
                        int d = pendingTurnDelta;
                        pendingTurnDelta = 0;
                        rotateSlots(d);
                        dragOffsetX = 0f;
                        applyTranslations();
                        if (pageChangeListener != null) pageChangeListener.onPageTurned(d);
                    }
                }
                downX = lastX = ev.getX();
                downY = ev.getY();
                downRawY = ev.getRawY();
                isDragging = false;
                isVerticalDragging = false;
                dragOffsetY = 0f;
                initVelocityTracker(ev);
                return false;

            case MotionEvent.ACTION_MOVE:
                float dx = ev.getX() - downX;
                float dy = ev.getY() - downY;
                if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.15f) {
                    isDragging = true;
                    isVerticalDragging = false;
                    lastX = ev.getX();
                    return true;
                }
                if (verticalDismissListener != null
                        && dy > touchSlop
                        && Math.abs(dy) > Math.abs(dx) * 1.25f) {
                    isVerticalDragging = true;
                    isDragging = false;
                    downRawY = ev.getRawY() - dy;
                    dragOffsetY = dy;
                    return true;
                }
                return false;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                isDragging = false;
                isVerticalDragging = false;
                recycleVelocityTracker();
                return false;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (velocityTracker == null) initVelocityTracker(ev);
        else velocityTracker.addMovement(ev);

        if (isVerticalDragging) {
            return handleVerticalDismissTouch(ev);
        }

        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = ev.getX();
                downY = ev.getY();
                downRawY = ev.getRawY();
                return true;

            case MotionEvent.ACTION_MOVE:
                if (ev.getPointerCount() > 1) {
                    settleAfterDrag(0f);
                    isDragging = false;
                    return true;
                }
                float x = ev.getX();
                float step = x - lastX;
                lastX = x;

                float nextOffset = dragOffsetX + step;
                if (nextOffset > 0 && !hasPrev) {
                    nextOffset = dragOffsetX + step * 0.28f;
                } else if (nextOffset < 0 && !hasNext) {
                    nextOffset = dragOffsetX + step * 0.28f;
                }
                dragOffsetX = nextOffset;
                applyTranslations();
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                float vx = 0f;
                if (velocityTracker != null) {
                    velocityTracker.computeCurrentVelocity(1000);
                    vx = velocityTracker.getXVelocity();
                }
                recycleVelocityTracker();
                isDragging = false;
                settleAfterDrag(vx);
                return true;
        }
        return super.onTouchEvent(ev);
    }

    private boolean handleVerticalDismissTouch(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                if (ev.getPointerCount() > 1) {
                    isVerticalDragging = false;
                    dragOffsetY = 0f;
                    recycleVelocityTracker();
                    if (verticalDismissListener != null) verticalDismissListener.onDismissCanceled();
                    return true;
                }
                float rawDy = ev.getRawY() - downRawY;
                dragOffsetY = rawDy < 0f ? rawDy * 0.22f : rawDy;
                float h = Math.max(1f, getHeight());
                float progress = Math.max(0f, Math.min(1f, dragOffsetY / (h * 0.42f)));
                if (verticalDismissListener != null) {
                    verticalDismissListener.onDismissDrag(dragOffsetY, progress);
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                float vy = 0f;
                if (velocityTracker != null) {
                    velocityTracker.computeCurrentVelocity(1000);
                    vy = velocityTracker.getYVelocity();
                }
                recycleVelocityTracker();
                isVerticalDragging = false;
                float finalDy = dragOffsetY;
                dragOffsetY = 0f;

                float threshold = getHeight() * 0.16f;
                boolean dismiss = ev.getActionMasked() == MotionEvent.ACTION_UP
                        && (finalDy > threshold || (vy > minFlingVel && finalDy > touchSlop * 2f));
                if (verticalDismissListener != null) {
                    if (dismiss) {
                        verticalDismissListener.onDismissTriggered(finalDy, vy);
                    } else {
                        verticalDismissListener.onDismissCanceled();
                    }
                }
                return true;
        }
        return true;
    }

    private void settleAfterDrag(float vx) {
        int stride = pageStride();
        if (stride <= 0) {
            dragOffsetX = 0f;
            applyTranslations();
            return;
        }
        float threshold = getWidth() * 0.24f;
        int targetX = 0;
        pendingTurnDelta = 0;

        if (hasNext && (dragOffsetX < -threshold || (vx < -minFlingVel && dragOffsetX < -touchSlop))) {
            targetX = -stride;
            pendingTurnDelta = +1;
        } else if (hasPrev && (dragOffsetX > threshold || (vx > minFlingVel && dragOffsetX > touchSlop))) {
            targetX = stride;
            pendingTurnDelta = -1;
        }

        int startX = Math.round(dragOffsetX);
        int dist = targetX - startX;
        int duration = Math.max(160, Math.min(280, (int) (Math.abs(dist) / (float) stride * 260f) + 90));
        removeCallbacks(settleRunnable);
        scroller.abortAnimation();
        scroller.startScroll(startX, 0, dist, 0, duration);
        postOnAnimation(settleRunnable);
    }

    private void initVelocityTracker(MotionEvent ev) {
        if (velocityTracker == null) velocityTracker = VelocityTracker.obtain();
        else velocityTracker.clear();
        velocityTracker.addMovement(ev);
    }

    private void recycleVelocityTracker() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }
}
