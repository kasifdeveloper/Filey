package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

public class KoshCheckCircle extends View {
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path checkPath = new Path();
    private boolean checked = false;
    private boolean onMediaOverlay = false;
    private float progress = 0f;
    private ValueAnimator animator;

    public KoshCheckCircle(Context ctx) {
        this(ctx, null);
    }

    public KoshCheckCircle(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(ThemeHelper.dp(ctx, 1.6f));
        fillPaint.setStyle(Paint.Style.FILL);
        checkPaint.setStyle(Paint.Style.STROKE);
        checkPaint.setStrokeWidth(ThemeHelper.dp(ctx, 1.9f));
        checkPaint.setStrokeCap(Paint.Cap.ROUND);
        checkPaint.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setChecked(boolean value) {
        if (checked == value) return;
        checked = value;
        boolean canAnimate = isAttachedToWindow() && isLaidOut() && !MotionSpec.isReducedMotion(getContext());
        if (canAnimate) {
            animateTo(value ? 1f : 0f);
        } else {
            if (animator != null) animator.cancel();
            progress = value ? 1f : 0f;
            invalidate();
        }
    }

    public void setCheckedImmediate(boolean value) {
        checked = value;
        if (animator != null) animator.cancel();
        progress = value ? 1f : 0f;
        invalidate();
    }

    private void animateTo(float target) {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(progress, target);
        animator.setDuration(target > 0.5f ? 220L : 140L);
        animator.setInterpolator(target > 0.5f ? MotionSpec.SPRING_SOFT : MotionSpec.EMPHASIZED_ACCEL);
        animator.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (animator != null) animator.cancel();
    }

    public boolean isChecked() {
        return checked;
    }

    public void setOnMediaOverlay(boolean overlay) {
        if (onMediaOverlay == overlay) return;
        onMediaOverlay = overlay;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int s = ThemeHelper.dp(getContext(), 22f);
        setMeasuredDimension(s, s);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) / 2f - strokePaint.getStrokeWidth();
        float p = Math.max(0f, progress);
        float pClamped = Math.min(1f, p);

        // Unchecked outer ring (fades out as fill grows)
        if (pClamped < 0.95f) {
            int ringAlpha = Math.round(255f * (1f - pClamped));
            if (onMediaOverlay) {
                fillPaint.setColor(0x52000000);
                fillPaint.setAlpha(Math.round(0x52 * (1f - pClamped)));
                canvas.drawCircle(cx, cy, r, fillPaint);
                strokePaint.setColor(0xE8FFFFFF);
                strokePaint.setAlpha(Math.round(0xE8 * (1f - pClamped)));
            } else {
                strokePaint.setColor(getContext().getColor(R.color.divider_strong));
                strokePaint.setAlpha(ringAlpha);
            }
            canvas.drawCircle(cx, cy, r, strokePaint);
        }

        // Checked accent fill + progressive 2-segment checkmark draw
        if (p > 0.01f) {
            float fillScale = Math.min(1.08f, 0.55f + 0.45f * p);
            float fillR = (r + strokePaint.getStrokeWidth() * 0.5f) * fillScale;
            fillPaint.setColor(AccentPalette.getAccentColor(getContext()));
            fillPaint.setAlpha(Math.min(255, Math.round(255f * Math.min(1f, p * 1.4f))));
            canvas.drawCircle(cx, cy, fillR, fillPaint);

            float tickT = Math.max(0f, Math.min(1f, (pClamped - 0.18f) / 0.82f));
            if (tickT > 0.01f) {
                checkPaint.setColor(AccentPalette.getOnAccentColor(getContext()));
                float x0 = w * 0.28f, y0 = h * 0.52f;
                float x1 = w * 0.44f, y1 = h * 0.68f;
                float x2 = w * 0.74f, y2 = h * 0.36f;

                checkPath.reset();
                checkPath.moveTo(x0, y0);
                if (tickT <= 0.38f) {
                    float s1 = tickT / 0.38f;
                    checkPath.lineTo(x0 + (x1 - x0) * s1, y0 + (y1 - y0) * s1);
                } else {
                    float s2 = (tickT - 0.38f) / 0.62f;
                    checkPath.lineTo(x1, y1);
                    checkPath.lineTo(x1 + (x2 - x1) * s2, y1 + (y2 - y1) * s2);
                }
                canvas.drawPath(checkPath, checkPaint);
            }
        }
    }
}
