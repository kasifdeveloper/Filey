package com.filey.manager.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.filey.manager.R;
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
    private final Path clipPath = new Path();
    private final RectF rect = new RectF();
    private Segment[] segments = new Segment[0];
    private long totalBytes = 0L;
    private float gapPx;

    public SegmentedStorageBar(Context ctx) {
        this(ctx, null);
    }

    public SegmentedStorageBar(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        gapPx = ThemeHelper.dp(ctx, 2f);
    }

    public void setSegments(long totalCapacityBytes, Segment... segs) {
        this.totalBytes = Math.max(1L, totalCapacityBytes);
        this.segments = segs != null ? segs : new Segment[0];
        invalidate();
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
        rect.set(0f, 0f, w, h);
        clipPath.reset();
        clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW);

        int save = canvas.save();
        canvas.clipPath(clipPath);

        // Background track
        paint.setColor(getContext().getColor(R.color.bar_track));
        canvas.drawRect(rect, paint);

        if (totalBytes > 0 && segments.length > 0) {
            float x = 0f;
            int minSeg = ThemeHelper.dp(getContext(), 3f);
            for (Segment seg : segments) {
                if (seg == null || seg.bytes <= 0) continue;
                float segW = (seg.bytes / (float) totalBytes) * w;
                if (segW < minSeg) segW = minSeg;
                if (x >= w) break;
                float drawEnd = Math.min(w, x + segW);
                paint.setColor(seg.color);
                canvas.drawRect(x, 0f, drawEnd, h, paint);
                x = drawEnd + gapPx;
            }
        }
        canvas.restoreToCount(save);
    }
}
