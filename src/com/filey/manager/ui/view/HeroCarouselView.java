package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Outline;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.OverScroller;

import com.filey.manager.util.ThemeHelper;

/**
 * Pure-Java Material 3 Multi-Browse Hero Carousel (Zero AndroidX / RecyclerView).
 * Displays 3 simultaneous constant-height slots: Large Hero (~50%), Medium (~34%), Small Peek (~16%).
 * Strictly clamps scrollPos to [0..maxScrollIndex] so boundary overscroll uses a pure whole-strip
 * elastic translationX without ever collapsing or distorting cards, with snappy multi-card momentum fling.
 */
public class HeroCarouselView extends ViewGroup {

    public static class MaskCardLayout extends FrameLayout {
        private final int cornerRadius;
        private float maskWidth = 0f;
        private View centerMediaView;
        private View topEndActionView;
        private View textOverlayView;
        private View rimOverlayView;
        private Runnable lazyBindAction;
        private int lastOutlineW = -1;

        public MaskCardLayout(Context context, int cornerRadiusPx) {
            super(context);
            this.cornerRadius = cornerRadiusPx;
            setClipToOutline(true);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    int w = Math.max(1, Math.round(maskWidth > 0 ? maskWidth : view.getWidth()));
                    int h = Math.max(1, view.getHeight());
                    outline.setRoundRect(0, 0, w, h, cornerRadius);
                }
            });
        }

        public void setMorphTargets(View media, View topEndAction, View textOverlay, View rimOverlay) {
            this.centerMediaView = media;
            this.topEndActionView = topEndAction;
            this.textOverlayView = textOverlay;
            this.rimOverlayView = rimOverlay;
        }

        public void setLazyBindAction(Runnable action) {
            this.lazyBindAction = action;
        }

        public void applyMask(float targetW, float largeW, float medW) {
            float clampedW = Math.max(0f, targetW);
            boolean visible = clampedW > 2f;
            if (!visible && this.maskWidth <= 2f && getVisibility() == INVISIBLE) {
                return;
            }
            this.maskWidth = clampedW;
            if (!visible) {
                if (getVisibility() != INVISIBLE) setVisibility(INVISIBLE);
                return;
            }
            if (lazyBindAction != null) {
                Runnable r = lazyBindAction;
                lazyBindAction = null;
                r.run();
            }
            if (getVisibility() != VISIBLE) setVisibility(VISIBLE);

            int fullW = getWidth();
            if (fullW <= 0) fullW = Math.round(largeW);

            if (centerMediaView != null && fullW > 0) {
                centerMediaView.setTranslationX((maskWidth - fullW) * 0.5f);
            }

            if (topEndActionView != null && fullW > 0) {
                float shift = maskWidth - fullW;
                topEndActionView.setTranslationX(shift);
                float btnAlpha = clamp01((maskWidth - medW * 0.65f) / Math.max(1f, medW * 0.35f));
                topEndActionView.setAlpha(btnAlpha);
                topEndActionView.setClickable(btnAlpha > 0.5f);
            }

            if (textOverlayView != null) {
                float textAlpha = clamp01((maskWidth - medW * 1.06f) / Math.max(1f, largeW - medW * 1.06f));
                textOverlayView.setAlpha(textAlpha);
                textOverlayView.setTranslationY((1f - textAlpha) * ThemeHelper.dp(getContext(), 6f));
            }

            if (rimOverlayView != null) {
                rimOverlayView.setVisibility(maskWidth > 4f ? VISIBLE : INVISIBLE);
            }

            int roundedW = Math.max(1, Math.round(maskWidth));
            if (roundedW != lastOutlineW) {
                lastOutlineW = roundedW;
                invalidateOutline();
            }
        }

        private static float clamp01(float v) {
            return Math.max(0f, Math.min(1f, v));
        }
    }

    private int gapPx;
    private float maxOverscrollPx;
    private int touchSlop;
    private int minFlingVel;
    private OverScroller scroller;
    private VelocityTracker velocityTracker;
    private ValueAnimator overscrollAnim;

    // Strictly clamped [0 .. maxScrollIndex()] — never negative!
    private float scrollPos = 0f;
    // Pure whole-strip elastic boundary offset in px (never alters card widths!)
    private float overscrollPx = 0f;
    private float downX, downY, lastX;
    private boolean isDragging = false;

    private float largeW = 0f;
    private float medW = 0f;
    private float smallW = 0f;

    private final Runnable flingRunnable = new Runnable() {
        @Override
        public void run() {
            if (scroller.computeScrollOffset()) {
                scrollPos = clampScroll(scroller.getCurrX() / 1000f);
                updateChildMorphs();
                postOnAnimation(this);
            } else {
                scrollPos = clampScroll(scroller.getFinalX() / 1000f);
                updateChildMorphs();
            }
        }
    };

    public HeroCarouselView(Context context) {
        super(context);
        init(context);
    }

    public HeroCarouselView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context ctx) {
        gapPx = ThemeHelper.dp(ctx, 8f);
        maxOverscrollPx = ThemeHelper.dp(ctx, 26f);
        ViewConfiguration vc = ViewConfiguration.get(ctx);
        touchSlop = vc.getScaledTouchSlop();
        minFlingVel = Math.max(320, vc.getScaledMinimumFlingVelocity() * 3);
        scroller = new OverScroller(ctx, new PathInterpolator(0.22f, 1f, 0.36f, 1f));
        setClipChildren(false);
        setClipToPadding(false);
    }

    public void resetScroll() {
        removeCallbacks(flingRunnable);
        scroller.abortAnimation();
        cancelOverscrollAnim();
        scrollPos = 0f;
        overscrollPx = 0f;
        updateChildMorphs();
    }

    private float maxScrollIndex() {
        int n = getChildCount();
        return Math.max(0f, n - 1);
    }

    private float clampScroll(float v) {
        return Math.max(0f, Math.min(maxScrollIndex(), v));
    }

    private void cancelOverscrollAnim() {
        if (overscrollAnim != null) {
            overscrollAnim.cancel();
            overscrollAnim = null;
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int totalW = MeasureSpec.getSize(widthMeasureSpec);
        int totalH = MeasureSpec.getSize(heightMeasureSpec);
        int availW = Math.max(1, totalW - getPaddingLeft() - getPaddingRight());
        int cardH = Math.max(1, totalH - getPaddingTop() - getPaddingBottom());

        float usable = Math.max(1f, availW - 2f * gapPx);
        largeW = usable * 0.50f;
        medW = usable * 0.34f;
        smallW = usable * 0.16f;

        int childWSpec = MeasureSpec.makeMeasureSpec(Math.round(largeW), MeasureSpec.EXACTLY);
        int childHSpec = MeasureSpec.makeMeasureSpec(cardH, MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(childWSpec, childHSpec);
        }
        setMeasuredDimension(totalW, totalH);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int top = getPaddingTop();
        int bottom = (b - t) - getPaddingBottom();
        int cardW = Math.round(largeW);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            child.layout(0, top, cardW, bottom);
        }
        scrollPos = clampScroll(scrollPos);
        updateChildMorphs();
    }

    private float widthForRelPos(float rel) {
        if (rel <= -1f) return 0f;
        if (rel < 0f) return largeW * (1f + rel);
        if (rel <= 1f) return largeW + (medW - largeW) * rel;
        if (rel <= 2f) return medW + (smallW - medW) * (rel - 1f);
        if (rel < 3f) return smallW * (3f - rel);
        return 0f;
    }

    private void updateChildMorphs() {
        int n = getChildCount();
        if (n == 0 || largeW <= 0f) return;

        float safePos = clampScroll(scrollPos);
        int padL = getPaddingLeft();
        int baseIdx = Math.max(0, Math.min(n - 1, (int) Math.floor(safePos)));
        float frac = safePos - baseIdx;

        float[] widths = new float[n];
        for (int i = 0; i < n; i++) {
            widths[i] = widthForRelPos(i - safePos);
        }

        float[] lefts = new float[n];
        lefts[baseIdx] = padL - frac * gapPx;
        for (int i = baseIdx + 1; i < n; i++) {
            lefts[i] = lefts[i - 1] + widths[i - 1] + gapPx;
        }
        for (int i = baseIdx - 1; i >= 0; i--) {
            lefts[i] = lefts[i + 1] - widths[i] - gapPx;
        }

        for (int i = 0; i < n; i++) {
            View child = getChildAt(i);
            float w = widths[i];
            child.setTranslationX(lefts[i] + overscrollPx);
            if (child instanceof MaskCardLayout) {
                ((MaskCardLayout) child).applyMask(w, largeW, medW);
            } else {
                child.setVisibility(w > 2f ? VISIBLE : INVISIBLE);
            }
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (getChildCount() <= 1) return false;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!scroller.isFinished()) {
                    removeCallbacks(flingRunnable);
                    scroller.abortAnimation();
                }
                cancelOverscrollAnim();
                downX = lastX = ev.getX();
                downY = ev.getY();
                isDragging = false;
                initVelocityTracker(ev);
                return false;

            case MotionEvent.ACTION_MOVE:
                float dx = ev.getX() - downX;
                float dy = ev.getY() - downY;
                if (Math.abs(dy) > touchSlop && Math.abs(dy) > Math.abs(dx)) {
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    return false;
                }
                if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                    isDragging = true;
                    lastX = ev.getX();
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                return false;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                isDragging = false;
                recycleVelocityTracker();
                return false;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (getChildCount() <= 1) return super.onTouchEvent(ev);
        if (velocityTracker == null) initVelocityTracker(ev);
        else velocityTracker.addMovement(ev);

        // Responsive 0.78x stride for crisp, effortless Google-Files-speed glide
        float stride = Math.max(1f, largeW * 0.78f);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelOverscrollAnim();
                downX = lastX = ev.getX();
                downY = ev.getY();
                return true;

            case MotionEvent.ACTION_MOVE:
                float x = ev.getX();
                float step = x - lastX;
                lastX = x;
                float maxPos = maxScrollIndex();

                // If currently in elastic overscroll, unwind it first before moving scrollPos
                if ((overscrollPx > 0f && step < 0f) || (overscrollPx < 0f && step > 0f)) {
                    float prev = overscrollPx;
                    overscrollPx += step * 0.55f;
                    if ((prev > 0f && overscrollPx < 0f) || (prev < 0f && overscrollPx > 0f)) {
                        overscrollPx = 0f;
                    }
                    updateChildMorphs();
                    return true;
                }

                float next = scrollPos - (step / stride);
                if (next < 0f) {
                    scrollPos = 0f;
                    overscrollPx = Math.min(maxOverscrollPx, overscrollPx + step * 0.26f);
                } else if (next > maxPos) {
                    scrollPos = maxPos;
                    overscrollPx = Math.max(-maxOverscrollPx, overscrollPx + step * 0.26f);
                } else {
                    scrollPos = next;
                    overscrollPx = 0f;
                }
                updateChildMorphs();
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
                if (Math.abs(overscrollPx) > 0.5f) {
                    animateOverscrollBack();
                }
                snapToNearest(vx, stride);
                return true;
        }
        return super.onTouchEvent(ev);
    }

    private void animateOverscrollBack() {
        cancelOverscrollAnim();
        overscrollAnim = ValueAnimator.ofFloat(overscrollPx, 0f);
        overscrollAnim.setDuration(160L);
        overscrollAnim.setInterpolator(new DecelerateInterpolator(2f));
        overscrollAnim.addUpdateListener(anim -> {
            overscrollPx = (Float) anim.getAnimatedValue();
            updateChildMorphs();
        });
        overscrollAnim.start();
    }

    private void snapToNearest(float vx, float stride) {
        int maxIdx = (int) maxScrollIndex();
        int targetIdx;
        if (Math.abs(vx) > minFlingVel) {
            // Multi-card momentum fling (1 to 3 cards based on flick velocity)
            int momentum = Math.round(-vx / (stride * 2.8f));
            if (momentum == 0) momentum = (vx < 0f) ? 1 : -1;
            momentum = Math.max(-3, Math.min(3, momentum));
            int anchor = (vx < 0f) ? (int) Math.floor(scrollPos) : (int) Math.ceil(scrollPos);
            targetIdx = anchor + momentum;
        } else {
            targetIdx = Math.round(scrollPos);
        }
        targetIdx = Math.max(0, Math.min(maxIdx, targetIdx));

        int start = Math.round(scrollPos * 1000f);
        int end = targetIdx * 1000;
        int dist = end - start;
        if (dist == 0) return;

        int dur = Math.max(150, Math.min(260, (int) (Math.abs(dist) / 1000f * 130f) + 110));
        removeCallbacks(flingRunnable);
        scroller.abortAnimation();
        scroller.startScroll(start, 0, dist, 0, dur);
        postOnAnimation(flingRunnable);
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
