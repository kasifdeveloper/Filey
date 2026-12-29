package com.filey.manager.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.widget.AbsListView;
import android.widget.ListView;

import com.filey.manager.R;
import com.filey.manager.engine.ThumbnailLoader;
import com.filey.manager.util.AccentPalette;
import android.animation.ValueAnimator;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

/**
 * Compact Premium Pure-Java Right-Edge Fast Scroller:
 * - Sleek 28dp x 38dp docked capsule thumb with crisp Lucide-style up/down chevrons.
 * - Compact 26dp floating label pill (e.g., "Dec 2026" or "1/7") tracking thumb Y.
 * - Auto-fades out smoothly 1.2s after scroll/drag ends.
 */
public class CategoryFastScroller extends View {
    public interface LabelProvider {
        String getLabelForPosition(int position);
    }

    private static final long AUTO_HIDE_DELAY_MS = 1000L;

    private final Paint thumbFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF thumbRect = new RectF();
    private final RectF bubbleRect = new RectF();
    private final Path arrowPath = new Path();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private AbsListView listView;
    private LabelProvider labelProvider;
    private AbsListView.OnScrollListener scrollDelegate;
    private int minItemsToShow = 5;

    private float thumbW;
    private float thumbH;
    private float thumbRadius;
    private float edgeInset;
    private float topPad;
    private float bottomPad;
    private float bubbleH;
    private float bubblePadH;
    private float bubbleGap;
    private float strokeW;

    private float scrollFraction = 0f;
    private boolean dragging = false;
    private boolean activeVisible = false;
    private float bubbleScale = 0.92f;
    private ValueAnimator bubbleAnim;
    private String currentLabel = "";

    private final Runnable hideRunnable = () -> {
        if (!dragging) {
            activeVisible = false;
            animate().cancel();
            animate()
                    .alpha(0f)
                    .translationX(thumbW * 0.45f)
                    .setDuration(210L)
                    .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                    .start();
        }
    };

    private void animateBubbleScale(float target) {
        if (bubbleAnim != null) bubbleAnim.cancel();
        if (MotionSpec.isReducedMotion(getContext())) {
            bubbleScale = target;
            invalidate();
            return;
        }
        bubbleAnim = ValueAnimator.ofFloat(bubbleScale, target);
        bubbleAnim.setDuration(target > 0.96f ? 200L : 150L);
        bubbleAnim.setInterpolator(target > 0.96f ? MotionSpec.SPRING_SOFT : MotionSpec.EMPHASIZED_ACCEL);
        bubbleAnim.addUpdateListener(a -> {
            bubbleScale = (float) a.getAnimatedValue();
            invalidate();
        });
        bubbleAnim.start();
    }

    public CategoryFastScroller(Context context) {
        super(context);
        init(context);
    }

    public CategoryFastScroller(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public CategoryFastScroller(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context ctx) {
        thumbW = ThemeHelper.dp(ctx, 20f);
        thumbH = ThemeHelper.dp(ctx, 34f);
        thumbRadius = ThemeHelper.dp(ctx, 11f);
        edgeInset = ThemeHelper.dp(ctx, 5f);
        topPad = ThemeHelper.dp(ctx, 16f);
        bottomPad = ThemeHelper.dp(ctx, 92f);
        bubbleH = ThemeHelper.dp(ctx, 24f);
        bubblePadH = ThemeHelper.dp(ctx, 9f);
        bubbleGap = ThemeHelper.dp(ctx, 7f);
        strokeW = Math.max(1f, ThemeHelper.dp(ctx, 1f));

        thumbFillPaint.setStyle(Paint.Style.FILL);
        thumbStrokePaint.setStyle(Paint.Style.STROKE);
        thumbStrokePaint.setStrokeWidth(strokeW);

        arrowPaint.setStyle(Paint.Style.STROKE);
        arrowPaint.setStrokeWidth(ThemeHelper.dp(ctx, 1.55f));
        arrowPaint.setStrokeCap(Paint.Cap.ROUND);
        arrowPaint.setStrokeJoin(Paint.Join.ROUND);

        bubbleFillPaint.setStyle(Paint.Style.FILL);
        bubbleStrokePaint.setStyle(Paint.Style.STROKE);
        bubbleStrokePaint.setStrokeWidth(strokeW);

        bubbleTextPaint.setTextSize(ThemeHelper.dp(ctx, 11f));
        bubbleTextPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        bubbleTextPaint.setTextAlign(Paint.Align.CENTER);

        setAlpha(0f);
        refreshThemeColors();
    }

    public void setMinItemsToShow(int minItems) {
        this.minItemsToShow = Math.max(2, minItems);
    }

    public void setTrackPaddingDp(float topDp, float bottomDp) {
        this.topPad = ThemeHelper.dp(getContext(), topDp);
        this.bottomPad = ThemeHelper.dp(getContext(), bottomDp);
        invalidate();
    }

    public void setScrollListenerDelegate(AbsListView.OnScrollListener delegate) {
        this.scrollDelegate = delegate;
    }

    public void showNow(int currentPosition) {
        if (listView == null || listView.getCount() < minItemsToShow) return;
        int total = listView.getCount();
        scrollFraction = Math.max(0f, Math.min(1f, (float) currentPosition / Math.max(1, total - 1)));
        updateLabel(currentPosition);
        showTemporarily();
        invalidate();
    }

    public void refreshThemeColors() {
        Context ctx = getContext();
        int dock = AccentPalette.getHeroContainer(ctx);
        int rim = AccentPalette.getHeroSubText(ctx);
        int heroText = ctx.getColor(R.color.fy_hero_text);

        thumbFillPaint.setColor(dock);
        thumbStrokePaint.setColor(dragging ? heroText : ThemeHelper.withAlpha(rim, 120));
        arrowPaint.setColor(heroText);

        bubbleFillPaint.setColor(dock);
        bubbleStrokePaint.setColor(dragging ? heroText : ThemeHelper.withAlpha(rim, 120));
        bubbleTextPaint.setColor(heroText);
        invalidate();
    }

    public void attach(AbsListView lv, LabelProvider provider) {
        if (this.listView != null && this.listView != lv) {
            this.listView.setOnScrollListener(null);
            activeVisible = false;
            dragging = false;
            mainHandler.removeCallbacks(hideRunnable);
            setAlpha(0f);
        }
        this.listView = lv;
        this.labelProvider = provider;
        if (lv == null) return;
        lv.setFastScrollEnabled(false);
        lv.setVerticalScrollBarEnabled(false);
        lv.setOnScrollListener(new AbsListView.OnScrollListener() {
            private int lastFirstVisible = -1;

            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {
                ThumbnailLoader.setScrollState(scrollState);
                if (scrollDelegate != null) {
                    scrollDelegate.onScrollStateChanged(view, scrollState);
                }
                if (scrollState != SCROLL_STATE_IDLE) {
                    showTemporarily();
                } else {
                    scheduleHide();
                    if (view.getAdapter() instanceof FileListAdapter) {
                        ((FileListAdapter) view.getAdapter()).prefetchAhead(
                                view.getFirstVisiblePosition(), view.getChildCount(), true);
                    }
                }
            }

            @Override
            public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                if (scrollDelegate != null) {
                    scrollDelegate.onScroll(view, firstVisibleItem, visibleItemCount, totalItemCount);
                }
                boolean firstChanged = (firstVisibleItem != lastFirstVisible);
                if (firstChanged) {
                    boolean down = firstVisibleItem >= lastFirstVisible;
                    lastFirstVisible = firstVisibleItem;
                    if (view.getAdapter() instanceof FileListAdapter) {
                        ((FileListAdapter) view.getAdapter()).prefetchAhead(firstVisibleItem, visibleItemCount, down);
                    }
                }
                if (!dragging && totalItemCount >= minItemsToShow && view.getChildCount() > 0) {
                    View firstChild = view.getChildAt(0);
                    int childH = Math.max(1, firstChild.getHeight());
                    float subOffset = Math.max(0f, Math.min(1f, (float) (view.getPaddingTop() - firstChild.getTop()) / childH));
                    float exactPos = firstVisibleItem + subOffset;
                    float viewportH = Math.max(1f, view.getHeight() - view.getPaddingTop() - view.getPaddingBottom());
                    float visibleSpan = Math.max(0.5f, viewportH / childH);
                    float maxScrollItems = Math.max(1f, totalItemCount - visibleSpan);
                    float nextFrac = Math.max(0f, Math.min(1f, exactPos / maxScrollItems));
                    int labelPos = Math.max(0, Math.min(totalItemCount - 1, Math.round(exactPos)));
                    if (firstChanged || Math.abs(nextFrac - scrollFraction) > 0.0005f) {
                        scrollFraction = nextFrac;
                        updateLabel(labelPos);
                        if (activeVisible) invalidate();
                    }
                }
                if (!dragging && totalItemCount < minItemsToShow && activeVisible) {
                    activeVisible = false;
                    setAlpha(0f);
                }
            }
        });
    }

    private void showTemporarily() {
        if (listView == null || listView.getCount() < minItemsToShow) return;
        mainHandler.removeCallbacks(hideRunnable);
        if (!activeVisible) {
            activeVisible = true;
            refreshThemeColors();
            animate().cancel();
            if (getAlpha() < 0.05f) setTranslationX(thumbW * 0.45f);
            animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(170L)
                    .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                    .start();
        }
        scheduleHide();
    }

    private void scheduleHide() {
        mainHandler.removeCallbacks(hideRunnable);
        if (!dragging) {
            mainHandler.postDelayed(hideRunnable, AUTO_HIDE_DELAY_MS);
        }
    }

    private void updateLabel(int position) {
        if (labelProvider == null) {
            currentLabel = "";
            return;
        }
        String lbl = labelProvider.getLabelForPosition(position);
        currentLabel = lbl != null ? lbl : "";
    }

    private float getTrackTop() {
        return topPad;
    }

    private float getTrackBottom() {
        return Math.max(topPad + thumbH + 1f, getHeight() - bottomPad);
    }

    private float getThumbCenterY() {
        float minY = getTrackTop() + thumbH / 2f;
        float maxY = Math.max(minY, getTrackBottom() - thumbH / 2f);
        return minY + scrollFraction * (maxY - minY);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (listView == null || listView.getCount() < minItemsToShow || getVisibility() != VISIBLE) {
            return false;
        }
        if (!dragging && (!activeVisible || getAlpha() < 0.25f)) {
            return false;
        }

        float x = event.getX();
        float y = event.getY();
        float touchZoneLeft = getWidth() - thumbW - ThemeHelper.dp(getContext(), 14f);

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                float cy = getThumbCenterY();
                boolean nearThumb = x >= touchZoneLeft && Math.abs(y - cy) <= thumbH * 0.95f;
                if (nearThumb) {
                    dragging = true;
                    ThumbnailLoader.setScrollFling(true);
                    mainHandler.removeCallbacks(hideRunnable);
                    activeVisible = true;
                    animate().cancel();
                    setAlpha(1f);
                    setTranslationX(0f);
                    animateBubbleScale(1.04f);
                    refreshThemeColors();
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    scrubToY(y);
                    return true;
                }
                return false;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!dragging) return false;
                scrubToY(y);
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (!dragging) return false;
                dragging = false;
                ThumbnailLoader.setScrollFling(false);
                animateBubbleScale(0.94f);
                refreshThemeColors();
                scheduleHide();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            }
            default:
                return false;
        }
    }

    private void scrubToY(float y) {
        float minY = getTrackTop() + thumbH / 2f;
        float maxY = Math.max(minY + 1f, getTrackBottom() - thumbH / 2f);
        scrollFraction = Math.max(0f, Math.min(1f, (y - minY) / (maxY - minY)));

        int total = listView.getCount();
        int target = Math.max(0, Math.min(total - 1, Math.round(scrollFraction * (total - 1))));
        listView.setSelection(target);
        updateLabel(target);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getAlpha() <= 0.01f || getWidth() <= 0 || getHeight() <= 0) return;

        float cy = getThumbCenterY();
        float curW = dragging ? thumbW + ThemeHelper.dp(getContext(), 3.5f) : thumbW;
        float curH = dragging ? thumbH + ThemeHelper.dp(getContext(), 4f) : thumbH;
        float right = getWidth() - edgeInset;
        float left = right - curW;
        float top = cy - curH / 2f;
        float bottom = cy + curH / 2f;
        float curR = curW * 0.5f;

        // Ultra-compact detached floating stadium pill thumb
        thumbRect.set(left, top, right, bottom);
        canvas.drawRoundRect(thumbRect, curR, curR, thumbFillPaint);
        canvas.drawRoundRect(thumbRect, curR, curR, thumbStrokePaint);

        // Crisp micro Up / Down Chevrons centered inside floating pill
        float cx = (left + right) * 0.5f;
        float chevW = ThemeHelper.dp(getContext(), 2.9f);
        float chevH = ThemeHelper.dp(getContext(), 2.5f);
        float chevGap = ThemeHelper.dp(getContext(), 2.3f);

        // Up chevron
        arrowPath.reset();
        arrowPath.moveTo(cx - chevW, cy - chevGap);
        arrowPath.lineTo(cx, cy - chevGap - chevH);
        arrowPath.lineTo(cx + chevW, cy - chevGap);
        canvas.drawPath(arrowPath, arrowPaint);

        // Down chevron
        arrowPath.reset();
        arrowPath.moveTo(cx - chevW, cy + chevGap);
        arrowPath.lineTo(cx, cy + chevGap + chevH);
        arrowPath.lineTo(cx + chevW, cy + chevGap);
        canvas.drawPath(arrowPath, arrowPaint);

        // Compact Floating Label Pill ("Dec 2026" or "1/7")
        if (currentLabel != null && !currentLabel.isEmpty()) {
            float textW = bubbleTextPaint.measureText(currentLabel);
            float bw = Math.max(ThemeHelper.dp(getContext(), 38f), textW + bubblePadH * 2f);
            float bRight = left - bubbleGap;
            float bLeft = bRight - bw;
            float bTop = cy - bubbleH / 2f;
            float bBottom = cy + bubbleH / 2f;
            float br = bubbleH / 2f;

            canvas.save();
            canvas.scale(bubbleScale, bubbleScale, bRight, cy);
            bubbleRect.set(bLeft, bTop, bRight, bBottom);
            canvas.drawRoundRect(bubbleRect, br, br, bubbleFillPaint);
            canvas.drawRoundRect(bubbleRect, br, br, bubbleStrokePaint);

            Paint.FontMetrics fm = bubbleTextPaint.getFontMetrics();
            float textY = cy - (fm.ascent + fm.descent) / 2f;
            canvas.drawText(currentLabel, (bLeft + bRight) / 2f, textY, bubbleTextPaint);
            canvas.restore();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        mainHandler.removeCallbacks(hideRunnable);
        if (bubbleAnim != null) bubbleAnim.cancel();
        ThumbnailLoader.setScrollFling(false);
        super.onDetachedFromWindow();
    }
}
