package com.filey.manager.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

/**
 * Exact Screen 09 4-bar animated mint equalizer (4dp bars, 3dp gap, 2dp radius).
 * Zero per-frame allocations and strict isShown() visibility lifecycle gating.
 */
public class MiniEqualizerView extends View {
    private static final float[] PHASES = {0.0f, 0.28f, 0.56f, 0.82f};
    private static final float[] PAUSED_FRACS = {0.55f, 1.0f, 0.39f, 0.78f};

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float barW;
    private float gap;
    private float radius;
    private boolean playing = true;

    public MiniEqualizerView(Context ctx) {
        super(ctx);
        init(ctx);
    }

    public MiniEqualizerView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        init(ctx);
    }

    private void init(Context ctx) {
        barPaint.setStyle(Paint.Style.FILL);
        barPaint.setColor(AccentPalette.getAccentColor(ctx));
        barW = ThemeHelper.dp(ctx, 4f);
        gap = ThemeHelper.dp(ctx, 3f);
        radius = ThemeHelper.dp(ctx, 2f);
    }

    public void setBarColor(int color) {
        barPaint.setColor(color);
        invalidate();
    }

    public void setPlaying(boolean isPlaying) {
        playing = isPlaying;
        if (isShown()) invalidate();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (playing && visibility == VISIBLE && isShown()) {
            postInvalidateOnAnimation();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (playing && visibility == VISIBLE && isShown()) {
            postInvalidateOnAnimation();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float totalW = 4f * barW + 3f * gap;
        float startX = (w - totalW) * 0.5f;
        float t = playing ? (SystemClock.uptimeMillis() % 1100L) / 1100f : 0.25f;

        for (int i = 0; i < 4; i++) {
            float wave = playing
                    ? 0.28f + 0.72f * (float) Math.abs(Math.sin((t + PHASES[i]) * Math.PI * 2.0))
                    : PAUSED_FRACS[i];
            float bh = Math.max(barW, h * wave);
            float left = startX + i * (barW + gap);
            canvas.drawRoundRect(left, h - bh, left + barW, h, radius, radius, barPaint);
        }

        if (playing && isAttachedToWindow() && isShown()) {
            postInvalidateOnAnimation();
        }
    }
}
