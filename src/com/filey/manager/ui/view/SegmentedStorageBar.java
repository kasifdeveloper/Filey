package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.filey.manager.R;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

public class SegmentedStorageBar extends View {
    public static class Segment {
        public final long bytes;
        public final int color;

        public Segment(long bytes, int color) {
            this.bytes = Math.max(0L, bytes);
            this.color = color;
        }
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pillRect = new RectF();
    private Segment[] segments = new Segment[0];
    private long totalBytes = 0L;
    private float gapPx;
    private float revealFraction = 1f;
    private ValueAnimator revealAnim;

    public SegmentedStorageBar(Context ctx) {
        this(ctx, null);
    }

    public SegmentedStorageBar(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        gapPx = ThemeHelper.dp(ctx, 4f);
    }

    public void setSegments(long totalCapacityBytes, Segment... segs) {
        this.totalBytes = Math.max(1L, totalCapacityBytes);
        this.segments = segs != null ? segs : new Segment[0];
        if (revealAnim != null) {
            revealAnim.cancel();
            revealAnim = null;
        }
        if (MotionSpec.isReducedMotion(getContext()) || !isAttachedToWindow()) {
            revealFraction = 1f;
            invalidate();
            return;
        }
        float startFrac = revealFraction >= 0.99f ? 0.68f : 0f;
        revealFraction = startFrac;
        revealAnim = ValueAnimator.ofFloat(startFrac, 1f);
        revealAnim.setDuration(startFrac > 0f ? 260L : 380L);
        revealAnim.setInterpolator(MotionSpec.M3_STANDARD_SPATIAL);
        revealAnim.addUpdateListener(a -> {
            revealFraction = (float) a.getAnimatedValue();
            invalidate();
        });
        revealAnim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (revealAnim != null) {
            revealAnim.cancel();
            revealAnim = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int h = ThemeHelper.dp(getContext(), 8f);
        int resolvedW = resolveSize(ThemeHelper.dp(getContext(), 200f), widthMeasureSpec);
        int resolvedH = resolveSize(h, heightMeasureSpec);
        setMeasuredDimension(resolvedW, resolvedH);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float radius = h / 2f;
        float x = 0f;
        boolean drewAnySegment = false;

        if (totalBytes > 0 && segments.length > 0 && revealFraction > 0.001f) {
            float maxW = w * revealFraction;
            float minSeg = ThemeHelper.dp(getContext(), 6f);
            for (Segment seg : segments) {
                if (seg == null || seg.bytes <= 0) continue;
                float segW = (seg.bytes / (float) totalBytes) * w;
                if (segW < minSeg) segW = minSeg;
                if (x >= maxW) break;
                float drawEnd = Math.min(maxW, x + segW);
                if (drawEnd - x < 1f) break;
                paint.setColor(seg.color);
                pillRect.set(x, 0f, drawEnd, h);
                canvas.drawRoundRect(pillRect, radius, radius, paint);
                drewAnySegment = true;
                x = drawEnd + gapPx;
            }
        }

        // Remaining free track as a separate rounded pill with a crisp 4dp gap
        float trackStart = drewAnySegment ? x : 0f;
        if (trackStart < w - 1f) {
            paint.setColor(getContext().getColor(R.color.bar_track));
            pillRect.set(trackStart, 0f, w, h);
            canvas.drawRoundRect(pillRect, radius, radius, paint);
        }
    }
}
