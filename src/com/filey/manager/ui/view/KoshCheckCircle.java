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
        strokePaint.setStrokeWidth(ThemeHelper.dp(ctx, 1.8f));
        fillPaint.setStyle(Paint.Style.FILL);
        checkPaint.setStyle(Paint.Style.STROKE);
        checkPaint.setStrokeWidth(ThemeHelper.dp(ctx, 2.5f));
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
        int s = ThemeHelper.dp(getContext(), 24f);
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

        // Unchecked outer ring + soft tonal disc (fades out as accent fill expands)
        if (pClamped < 0.95f) {
            float fade = 1f - pClamped;
            if (onMediaOverlay) {
                fillPaint.setColor(0x5C000000);
                fillPaint.setAlpha(Math.round(0x5C * fade));
                canvas.drawCircle(cx, cy, r, fillPaint);
                strokePaint.setColor(0xF0FFFFFF);
                strokePaint.setAlpha(Math.round(0xF0 * fade));
            } else {
                boolean dark = ThemeHelper.isNightActive(getContext());
                fillPaint.setColor(dark ? 0x1AFFFFFF : 0x10000000);
                fillPaint.setAlpha(Math.round((dark ? 0x1A : 0x10) * fade));
                canvas.drawCircle(cx, cy, r, fillPaint);
                strokePaint.setColor(getContext().getColor(R.color.text_secondary));
                strokePaint.setAlpha(Math.round(175f * fade));
            }
            canvas.drawCircle(cx, cy, r, strokePaint);
        }

        // Checked accent fill + subtle rim + progressive 2-segment bold checkmark
        if (p > 0.01f) {
            int accent = AccentPalette.getAccentColor(getContext());
            float fillScale = Math.min(1.06f, 0.58f + 0.42f * p);
            float fillR = (r + strokePaint.getStrokeWidth() * 0.45f) * fillScale;
            fillPaint.setColor(accent);
            fillPaint.setAlpha(Math.min(255, Math.round(255f * Math.min(1f, p * 1.45f))));
            canvas.drawCircle(cx, cy, fillR, fillPaint);

            if (onMediaOverlay) {
                strokePaint.setColor(0xFFFFFFFF);
                strokePaint.setAlpha(Math.min(255, Math.round(235f * pClamped)));
                canvas.drawCircle(cx, cy, fillR - strokePaint.getStrokeWidth() * 0.3f, strokePaint);
            }

            float tickT = Math.max(0f, Math.min(1f, (pClamped - 0.16f) / 0.84f));
            if (tickT > 0.01f) {
                checkPaint.setColor(ThemeHelper.contrastColorFor(accent));
                float x0 = w * 0.27f, y0 = h * 0.52f;
                float x1 = w * 0.43f, y1 = h * 0.68f;
                float x2 = w * 0.74f, y2 = h * 0.35f;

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
