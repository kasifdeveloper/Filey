package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import com.filey.manager.R;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

/**
 * Lightweight Material 3 diagonal pulse skeleton loader (zero external dependencies).
 * Renders rounded placeholder rows with a soft top-left -> bottom-right pulse wave
 * and automatically pauses whenever hidden or detached.
 */
public class M3SkeletonPulseView extends View {

    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shimmerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private ValueAnimator pulseAnim;
    private float phase = 0f;
    private int rowCount = 7;

    private static final float[] TITLE_WIDTHS = {0.52f, 0.44f, 0.60f, 0.38f, 0.56f, 0.47f, 0.50f};
    private static final float[] SUB_WIDTHS = {0.28f, 0.24f, 0.32f, 0.22f, 0.30f, 0.26f, 0.25f};

    public M3SkeletonPulseView(Context ctx) {
        this(ctx, null);
    }

    public M3SkeletonPulseView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        setClickable(false);
        setFocusable(false);
    }

    public void setRowCount(int count) {
        this.rowCount = Math.max(3, Math.min(10, count));
        invalidate();
    }

    private void startPulseIfNeeded() {
        if (MotionSpec.isReducedMotion(getContext())) {
            stopPulse();
            phase = 0.5f;
            invalidate();
            return;
        }
        if (pulseAnim != null && pulseAnim.isRunning()) return;
        pulseAnim = ValueAnimator.ofFloat(-0.6f, 1.6f);
        pulseAnim.setDuration(1350L);
        pulseAnim.setRepeatCount(ValueAnimator.INFINITE);
        pulseAnim.setInterpolator(new LinearInterpolator());
        pulseAnim.addUpdateListener(a -> {
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
        pulseAnim.start();
    }

    private void stopPulse() {
        if (pulseAnim != null) {
            pulseAnim.cancel();
            pulseAnim = null;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (getVisibility() == VISIBLE) startPulseIfNeeded();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopPulse();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && isAttachedToWindow()) startPulseIfNeeded();
        else stopPulse();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        Context ctx = getContext();
        boolean dark = ThemeHelper.isNightActive(ctx);
        int baseColor = dark ? 0x1FFFFFFF : 0x14000000;
        int highlightColor = dark ? 0x38FFFFFF : 0x26000000;
        basePaint.setColor(baseColor);

        float diag = w + h * 0.35f;
        float sweep = Math.max(ThemeHelper.dp(ctx, 110f), w * 0.45f);
        float center = phase * diag;
        LinearGradient grad = new LinearGradient(
                center - sweep, 0f,
                center + sweep, h * 0.35f,
                new int[]{baseColor, highlightColor, baseColor},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP);
        shimmerPaint.setShader(grad);
        Paint p = MotionSpec.isReducedMotion(ctx) ? basePaint : shimmerPaint;

        float padH = ThemeHelper.dp(ctx, 18f);
        float topY = ThemeHelper.dp(ctx, 12f);
        float rowH = ThemeHelper.dp(ctx, 68f);
        float iconSz = ThemeHelper.dp(ctx, 44f);
        float iconR = ThemeHelper.dp(ctx, 14f);
        float gap = ThemeHelper.dp(ctx, 14f);
        float titleH = ThemeHelper.dp(ctx, 13f);
        float subH = ThemeHelper.dp(ctx, 10f);
        float pillR = ThemeHelper.dp(ctx, 6f);
        float textAvail = Math.max(ThemeHelper.dp(ctx, 80f), w - padH * 2f - iconSz - gap);

        for (int i = 0; i < rowCount; i++) {
            float y = topY + i * rowH;
            if (y > h) break;

            float iconTop = y + (rowH - iconSz) * 0.5f;
            rect.set(padH, iconTop, padH + iconSz, iconTop + iconSz);
            canvas.drawRoundRect(rect, iconR, iconR, p);

            float tx = padH + iconSz + gap;
            float titleTop = iconTop + ThemeHelper.dp(ctx, 6f);
            float tw = textAvail * TITLE_WIDTHS[i % TITLE_WIDTHS.length];
            rect.set(tx, titleTop, tx + tw, titleTop + titleH);
            canvas.drawRoundRect(rect, pillR, pillR, p);

            float subTop = titleTop + titleH + ThemeHelper.dp(ctx, 9f);
            float sw = textAvail * SUB_WIDTHS[i % SUB_WIDTHS.length];
            rect.set(tx, subTop, tx + sw, subTop + subH);
            canvas.drawRoundRect(rect, pillR, pillR, p);
        }
    }
}
