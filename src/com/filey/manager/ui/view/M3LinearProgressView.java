package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.animation.LinearInterpolator;
import android.widget.ProgressBar;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

/**
 * Material 3 Expressive Linear Progress Bar (extends ProgressBar for 100% drop-in compatibility):
 * - Rounded-pill active filled bar + exact 4dp gap + rounded-pill empty track bar
 * - Subtle end stop-indicator dot on the empty track
 * - Smooth Material 3 EMPHASIZED_DECEL progress transitions & indeterminate 2-segment wave
 */
public class M3LinearProgressView extends ProgressBar {
    private final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF activeRect = new RectF();
    private final RectF trackRect = new RectF();

    private float displayFrac = 0f;
    private float targetFrac = 0f;
    private ValueAnimator progressAnim;
    private ValueAnimator indetAnim;
    private float indetPhase = 0f;
    private boolean customActiveColor = false;
    private boolean customTrackColor = false;
    private float gapPx;

    public M3LinearProgressView(Context ctx) {
        super(ctx, null, android.R.attr.progressBarStyleHorizontal);
        init(ctx);
    }

    public M3LinearProgressView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs, android.R.attr.progressBarStyleHorizontal);
        init(ctx);
    }

    public M3LinearProgressView(Context ctx, AttributeSet attrs, int defStyleAttr) {
        super(ctx, attrs, defStyleAttr);
        init(ctx);
    }

    private void init(Context ctx) {
        gapPx = ThemeHelper.dp(ctx, 4f);
        activePaint.setStyle(Paint.Style.FILL);
        trackPaint.setStyle(Paint.Style.FILL);
        syncColors(ctx);
        int max = getMax();
        if (max > 0) {
            displayFrac = Math.max(0f, Math.min(1f, (float) getProgress() / (float) max));
            targetFrac = displayFrac;
        }
    }

    public void syncColors(Context ctx) {
        if (ctx == null) return;
        if (!customActiveColor) activePaint.setColor(AccentPalette.getAccentColor(ctx));
        if (!customTrackColor) trackPaint.setColor(ctx.getColor(R.color.surface_rim));
        invalidate();
    }

    public void setBarColors(int activeColor, int trackColor) {
        customActiveColor = true;
        customTrackColor = true;
        activePaint.setColor(activeColor);
        trackPaint.setColor(trackColor);
        invalidate();
    }

    @Override
    public synchronized void setProgress(int progress) {
        super.setProgress(progress);
        int max = getMax();
        float frac = max > 0 ? Math.max(0f, Math.min(1f, (float) progress / (float) max)) : 0f;
        animateToFraction(frac);
    }

    @Override
    public synchronized void setIndeterminate(boolean indeterminate) {
        super.setIndeterminate(indeterminate);
        if (indeterminate) {
            startIndeterminate();
        } else {
            stopIndeterminate();
        }
        invalidate();
    }

    private void animateToFraction(float frac) {
        if (Math.abs(frac - targetFrac) < 0.001f) return;
        targetFrac = frac;
        if (progressAnim != null) progressAnim.cancel();
        boolean canAnim = isAttachedToWindow() && isLaidOut() && !MotionSpec.isReducedMotion(getContext());
        if (!canAnim) {
            displayFrac = frac;
            invalidate();
            return;
        }
        progressAnim = ValueAnimator.ofFloat(displayFrac, frac);
        progressAnim.setDuration(260L);
        progressAnim.setInterpolator(MotionSpec.EMPHASIZED_DECEL);
        progressAnim.addUpdateListener(a -> {
            displayFrac = (float) a.getAnimatedValue();
            invalidate();
        });
        progressAnim.start();
    }

    private void startIndeterminate() {
        if (!isAttachedToWindow() || !isShown() || MotionSpec.isReducedMotion(getContext())) return;
        if (indetAnim != null && indetAnim.isRunning()) return;
        indetAnim = ValueAnimator.ofFloat(0f, 1f);
        indetAnim.setDuration(1550L);
        indetAnim.setRepeatCount(ValueAnimator.INFINITE);
        indetAnim.setInterpolator(new LinearInterpolator());
        indetAnim.addUpdateListener(a -> {
            if (!isShown()) {
                stopIndeterminate();
                return;
            }
            indetPhase = (float) a.getAnimatedValue();
            invalidate();
        });
        indetAnim.start();
    }

    private void stopIndeterminate() {
        if (indetAnim != null) {
            indetAnim.cancel();
            indetAnim = null;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncColors(getContext());
        if (isIndeterminate() && isShown()) startIndeterminate();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (progressAnim != null) progressAnim.cancel();
        stopIndeterminate();
        super.onDetachedFromWindow();
    }

    @Override
    protected synchronized void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float left = getPaddingLeft();
        float right = w - getPaddingRight();
        float top = getPaddingTop();
        float bottom = h - getPaddingBottom();
        float barW = right - left;
        float barH = bottom - top;
        if (barW <= 0f || barH <= 0f) return;

        float radius = barH * 0.5f;

        if (isIndeterminate()) {
            // Material 3 indeterminate: active rounded pill sweeps with 4dp gaps on both sides
            float head = (float) Math.min(1.0, Math.pow(indetPhase, 0.72) * 1.25);
            float tail = (float) Math.max(0.0, Math.pow(Math.max(0f, indetPhase - 0.22f) / 0.78f, 1.35));
            float segL = left + barW * tail;
            float segR = left + barW * head;

            if (segL - gapPx > left + 1f) {
                trackRect.set(left, top, segL - gapPx, bottom);
                canvas.drawRoundRect(trackRect, radius, radius, trackPaint);
            }
            if (segR > segL + 1f) {
                activeRect.set(segL, top, segR, bottom);
                canvas.drawRoundRect(activeRect, radius, radius, activePaint);
            }
            if (segR + gapPx < right - 1f) {
                trackRect.set(segR + gapPx, top, right, bottom);
                canvas.drawRoundRect(trackRect, radius, radius, trackPaint);
            }
            return;
        }

        float f = Math.max(0f, Math.min(1f, displayFrac));
        if (f <= 0.004f) {
            trackRect.set(left, top, right, bottom);
            canvas.drawRoundRect(trackRect, radius, radius, trackPaint);
            return;
        }
        if (f >= 0.996f) {
            activeRect.set(left, top, right, bottom);
            canvas.drawRoundRect(activeRect, radius, radius, activePaint);
            return;
        }

        float splitX = left + barW * f;
        float activeR = Math.max(left + barH, Math.min(right, splitX));
        float trackL = activeR + gapPx;

        activeRect.set(left, top, activeR, bottom);
        canvas.drawRoundRect(activeRect, radius, radius, activePaint);

        if (trackL < right - 1f) {
            trackRect.set(trackL, top, right, bottom);
            canvas.drawRoundRect(trackRect, radius, radius, trackPaint);
            // Subtle Material 3 stop-indicator dot on trailing edge
            float dotR = Math.min(radius * 0.42f, ThemeHelper.dp(getContext(), 2f));
            if (right - trackL > barH * 1.4f && dotR >= 1f) {
                canvas.drawCircle(right - radius, top + radius, dotR, activePaint);
            }
        }
    }
}
