package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;

import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

/**
 * Authentic Material 3 LinearProgressIndicator for Filey:
 * - Straight 6dp fully rounded pill thickness (zero wave)
 * - Exact 4dp gap between filled active indicator and unfilled track segments
 * - Signature Material 3 stop-indicator dot at the trailing right end of the unfilled track
 * - Smooth 60fps Material 3 two-segment cubic-bezier indeterminate animation
 */
public class M3ExpressiveProgressView extends View {

    // Official Material 3 indeterminate linear progress timing curves
    private static final PathInterpolator LINE1_HEAD = new PathInterpolator(0.2f, 0f, 0.8f, 1f);
    private static final PathInterpolator LINE1_TAIL = new PathInterpolator(0.4f, 0f, 1f, 1f);
    private static final PathInterpolator LINE2_HEAD = new PathInterpolator(0f, 0f, 0.65f, 1f);
    private static final PathInterpolator LINE2_TAIL = new PathInterpolator(0.1f, 0f, 0.45f, 1f);

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private int accentColor;
    private int trackColor;
    private boolean indeterminate = false;
    private float targetProgress = 0f;
    private float drawnProgress = 0f;
    private float cycleFraction = 0f;

    private ValueAnimator indetAnim;
    private ValueAnimator progressAnim;

    public M3ExpressiveProgressView(Context context) {
        super(context);
        init(context);
    }

    public M3ExpressiveProgressView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public M3ExpressiveProgressView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context ctx) {
        trackPaint.setStyle(Paint.Style.FILL);
        fillPaint.setStyle(Paint.Style.FILL);
        dotPaint.setStyle(Paint.Style.FILL);
        refreshTheme(ctx);
    }

    public void refreshTheme(Context ctx) {
        if (ctx == null) return;
        boolean dark = ThemeHelper.isNightActive(ctx);
        accentColor = AccentPalette.getAccentColor(ctx);
        trackColor = ThemeHelper.withAlpha(accentColor, dark ? 54 : 38);
        trackPaint.setColor(trackColor);
        fillPaint.setColor(accentColor);
        dotPaint.setColor(accentColor);
        invalidate();
    }

    public void setIndeterminate(boolean value) {
        if (indeterminate == value) return;
        indeterminate = value;
        if (indeterminate) {
            startIndeterminateAnim();
        } else {
            stopIndeterminateAnim();
        }
        invalidate();
    }

    public void setProgress(int percent) {
        float clamped = Math.max(0f, Math.min(100f, percent)) / 100f;
        targetProgress = clamped;
        if (progressAnim != null) progressAnim.cancel();
        progressAnim = ValueAnimator.ofFloat(drawnProgress, targetProgress);
        progressAnim.setDuration(150L);
        progressAnim.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        progressAnim.addUpdateListener(a -> {
            drawnProgress = (float) a.getAnimatedValue();
            invalidate();
        });
        progressAnim.start();
    }

    private void startIndeterminateAnim() {
        stopIndeterminateAnim();
        indetAnim = ValueAnimator.ofFloat(0f, 1f);
        indetAnim.setDuration(1800L);
        indetAnim.setRepeatCount(ValueAnimator.INFINITE);
        indetAnim.setInterpolator(new LinearInterpolator());
        indetAnim.addUpdateListener(a -> {
            cycleFraction = (float) a.getAnimatedValue();
            invalidate();
        });
        indetAnim.start();
    }

    private void stopIndeterminateAnim() {
        if (indetAnim != null) {
            indetAnim.cancel();
            indetAnim = null;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (indeterminate && indetAnim == null) startIndeterminateAnim();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopIndeterminateAnim();
        if (progressAnim != null) {
            progressAnim.cancel();
            progressAnim = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float barH = ThemeHelper.dp(getContext(), 6f);
        float gap = ThemeHelper.dp(getContext(), 4f);
        float r = barH * 0.5f;
        float top = (h - barH) * 0.5f;
        float bot = top + barH;
        float cy = h * 0.5f;
        float stopDotRadius = ThemeHelper.dp(getContext(), 2f); // 4dp dot inside 6dp track end
        float stopDotX = w - r;

        if (!indeterminate) {
            float p = Math.max(0f, Math.min(1f, drawnProgress));
            if (p <= 0.002f) {
                // Fully unfilled track + trailing stop dot
                drawCapsule(canvas, 0f, top, w, bot, r, trackPaint);
                canvas.drawCircle(stopDotX, cy, stopDotRadius, dotPaint);
                return;
            }
            if (p >= 0.998f) {
                // Fully filled active bar
                drawCapsule(canvas, 0f, top, w, bot, r, fillPaint);
                return;
            }

            float activeEnd = Math.max(barH, w * p);
            if (activeEnd > w) activeEnd = w;
            drawCapsule(canvas, 0f, top, activeEnd, bot, r, fillPaint);

            float trackStart = activeEnd + gap;
            if (w - trackStart >= barH) {
                drawCapsule(canvas, trackStart, top, w, bot, r, trackPaint);
                // Trailing Material 3 stop-indicator dot
                if (stopDotX - stopDotRadius >= trackStart + 1f) {
                    canvas.drawCircle(stopDotX, cy, stopDotRadius, dotPaint);
                }
            }
            return;
        }

        // Indeterminate Material 3 two-segment sliding choreography with exact 4dp gaps
        float f = cycleFraction;

        // Line 1: head 0..750ms, tail 333..1183ms (normalized to 1800ms)
        float l1Head = evalSegment(f, 0f / 1800f, 750f / 1800f, LINE1_HEAD);
        float l1Tail = evalSegment(f, 333f / 1800f, 850f / 1800f, LINE1_TAIL);

        // Line 2: head 1000..1567ms, tail 1267..1800ms
        float l2Head = evalSegment(f, 1000f / 1800f, 567f / 1800f, LINE2_HEAD);
        float l2Tail = evalSegment(f, 1267f / 1800f, 533f / 1800f, LINE2_TAIL);

        float a1Start = l1Tail * w;
        float a1End = l1Head * w;
        float a2Start = l2Tail * w;
        float a2End = l2Head * w;

        boolean has1 = (a1End - a1Start) >= 2f;
        boolean has2 = (a2End - a2Start) >= 2f;

        // Collect active segments sorted left-to-right (line 2 is behind line 1)
        float s1 = 0f, e1 = 0f, s2 = 0f, e2 = 0f;
        int count = 0;
        if (has2 && has1) {
            if (a2Start <= a1Start) {
                s1 = a2Start; e1 = a2End;
                s2 = a1Start; e2 = a1End;
            } else {
                s1 = a1Start; e1 = a1End;
                s2 = a2Start; e2 = a2End;
            }
            count = 2;
        } else if (has1) {
            s1 = a1Start; e1 = a1End;
            count = 1;
        } else if (has2) {
            s1 = a2Start; e1 = a2End;
            count = 1;
        }

        // Draw unfilled track segments separated by exact 4dp gaps around active bars
        float cursor = 0f;
        if (count >= 1) {
            float tEnd = s1 - gap;
            if (tEnd - cursor >= barH * 0.6f) {
                drawCapsule(canvas, cursor, top, tEnd, bot, r, trackPaint);
            }
            cursor = e1 + gap;
        }
        if (count == 2) {
            float tEnd = s2 - gap;
            if (tEnd - cursor >= barH * 0.6f) {
                drawCapsule(canvas, cursor, top, tEnd, bot, r, trackPaint);
            }
            cursor = e2 + gap;
        }
        boolean hasTrailingTrack = (w - cursor >= barH * 0.6f);
        if (hasTrailingTrack) {
            drawCapsule(canvas, cursor, top, w, bot, r, trackPaint);
            if (stopDotX - stopDotRadius >= cursor + 1f) {
                canvas.drawCircle(stopDotX, cy, stopDotRadius, dotPaint);
            }
        }

        // Draw active filled capsules
        if (count >= 1) {
            drawCapsule(canvas, s1, top, Math.max(s1 + barH * 0.5f, e1), bot, r, fillPaint);
        }
        if (count == 2) {
            drawCapsule(canvas, s2, top, Math.max(s2 + barH * 0.5f, e2), bot, r, fillPaint);
        }
    }

    private void drawCapsule(Canvas canvas, float left, float top, float right, float bottom,
                             float radius, Paint paint) {
        if (right <= left) return;
        float clampedL = Math.max(0f, left);
        float clampedR = Math.min(getWidth(), right);
        if (clampedR <= clampedL) return;
        rect.set(clampedL, top, clampedR, bottom);
        canvas.drawRoundRect(rect, radius, radius, paint);
    }

    private static float evalSegment(float fraction, float start, float duration, PathInterpolator interp) {
        if (fraction <= start) return 0f;
        float local = (fraction - start) / duration;
        if (local >= 1f) return 1f;
        return interp.getInterpolation(local);
    }
}
