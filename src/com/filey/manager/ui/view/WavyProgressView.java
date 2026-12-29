package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

/**
 * Material 3 Expressive animated sine-wave progress bar & touch scrubber:
 * - Subtle graceful wave (2.4dp amp, 28dp wavelength, 3.6dp rounded-cap stroke)
 * - Exact 4dp gap between active wavy bar and calm rounded remaining track
 * - Smooth Material EMPHASIZED_DECEL amplitude morph on play/pause & smooth progress chase
 */
public class WavyProgressView extends View {
    public interface OnSeekListener {
        void onSeek(float fraction, boolean fromUserFinished);
    }

    private final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path wavePath = new Path();

    private float progress = 0.32f;
    private float amplitudeFactor = 1f;
    private boolean waveActive = true;
    private boolean scrubbable = true;
    private boolean dragging = false;
    private float phase = 0f;
    private long lastTickMs = 0L;
    private OnSeekListener seekListener;
    private ValueAnimator ampAnim;

    private float strokeW;
    private float maxAmp;
    private float wavelength;
    private float gapPx;

    public WavyProgressView(Context ctx) {
        super(ctx);
        init(ctx);
    }

    public WavyProgressView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        init(ctx);
    }

    private void init(Context ctx) {
        strokeW = ThemeHelper.dp(ctx, 3.6f);
        maxAmp = ThemeHelper.dp(ctx, 2.4f);
        wavelength = ThemeHelper.dp(ctx, 28f);
        gapPx = ThemeHelper.dp(ctx, 4f);

        activePaint.setStyle(Paint.Style.STROKE);
        activePaint.setStrokeWidth(strokeW);
        activePaint.setStrokeCap(Paint.Cap.ROUND);
        activePaint.setStrokeJoin(Paint.Join.ROUND);
        activePaint.setColor(AccentPalette.getAccentColor(ctx));

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(strokeW);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setColor(ThemeHelper.isNightActive(ctx)
                ? Color.parseColor("#3B5654")
                : Color.parseColor("#C4D7D4"));

        thumbPaint.setStyle(Paint.Style.FILL);
        thumbPaint.setColor(AccentPalette.getAccentColor(ctx));
    }

    public void setColors(int activeColor, int trackColor) {
        activePaint.setColor(activeColor);
        thumbPaint.setColor(activeColor);
        trackPaint.setColor(trackColor);
        invalidate();
    }

    public void setProgress(float fraction) {
        if (dragging) return;
        progress = Math.max(0f, Math.min(1f, fraction));
        invalidate();
    }

    public float getProgress() {
        return progress;
    }

    public void setWaveActive(boolean active) {
        if (waveActive == active) return;
        waveActive = active;
        lastTickMs = SystemClock.uptimeMillis();
        animateAmplitude(active ? 1f : 0f);
    }

    private void animateAmplitude(float target) {
        if (ampAnim != null) ampAnim.cancel();
        if (!isAttachedToWindow() || MotionSpec.isReducedMotion(getContext())) {
            amplitudeFactor = target;
            invalidate();
            return;
        }
        ampAnim = ValueAnimator.ofFloat(amplitudeFactor, target);
        ampAnim.setDuration(280L);
        ampAnim.setInterpolator(MotionSpec.EMPHASIZED_DECEL);
        ampAnim.addUpdateListener(a -> {
            amplitudeFactor = (float) a.getAnimatedValue();
            invalidate();
        });
        ampAnim.start();
    }

    public void setScrubbable(boolean enabled) {
        scrubbable = enabled;
        invalidate();
    }

    public void setOnSeekListener(OnSeekListener listener) {
        seekListener = listener;
    }

    @Override
    protected void onDetachedFromWindow() {
        if (ampAnim != null) ampAnim.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!scrubbable) return super.onTouchEvent(event);
        int action = event.getActionMasked();
        float w = Math.max(1f, getWidth() - getPaddingLeft() - getPaddingRight());
        float frac = Math.max(0f, Math.min(1f, (event.getX() - getPaddingLeft()) / w));
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            dragging = true;
            progress = frac;
            if (seekListener != null) seekListener.onSeek(progress, false);
            invalidate();
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            dragging = false;
            progress = frac;
            if (seekListener != null) seekListener.onSeek(progress, true);
            invalidate();
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float padX = ThemeHelper.dp(getContext(), 6f);
        float startX = getPaddingLeft() + padX;
        float endX = getWidth() - getPaddingRight() - padX;
        if (endX <= startX) return;

        float cy = getHeight() * 0.5f;
        float splitX = startX + (endX - startX) * progress;
        float halfGap = scrubbable ? (gapPx + ThemeHelper.dp(getContext(), 2f)) : (gapPx * 0.5f);

        // 1. Calm rounded remaining track with exact 4dp gap
        float trackStart = progress > 0.005f ? (splitX + halfGap + strokeW * 0.5f) : startX;
        if (trackStart < endX) {
            canvas.drawLine(trackStart, cy, endX, cy, trackPaint);
        }

        // 2. Active Material 3 undulating wavy segment (or smoothly morphed flat line when paused)
        float activeEnd = progress < 0.995f ? (splitX - halfGap - strokeW * 0.5f) : endX;
        if (activeEnd > startX) {
            float curAmp = maxAmp * amplitudeFactor;
            if (curAmp <= 0.15f) {
                canvas.drawLine(startX, cy, activeEnd, cy, activePaint);
            } else {
                long now = SystemClock.uptimeMillis();
                if (waveActive && !MotionSpec.isReducedMotion(getContext())) {
                    if (lastTickMs > 0L) {
                        float dt = Math.min(0.05f, (now - lastTickMs) / 1000f);
                        phase += dt * 3.8f;
                    }
                    lastTickMs = now;
                }

                wavePath.reset();
                float step = Math.max(2f, ThemeHelper.dp(getContext(), 1.5f));
                float k = (float) (2.0 * Math.PI) / wavelength;
                boolean first = true;
                for (float x = startX; x <= activeEnd; x += step) {
                    float y = cy + (float) Math.sin((x - startX) * k - phase) * curAmp;
                    if (first) {
                        wavePath.moveTo(x, y);
                        first = false;
                    } else {
                        wavePath.lineTo(x, y);
                    }
                }
                float endY = cy + (float) Math.sin((activeEnd - startX) * k - phase) * curAmp;
                wavePath.lineTo(activeEnd, endY);
                canvas.drawPath(wavePath, activePaint);

                if (waveActive && isAttachedToWindow() && getVisibility() == VISIBLE
                        && !MotionSpec.isReducedMotion(getContext())) {
                    postInvalidateOnAnimation();
                }
            }
        }

        // 3. Crisp vertical pill thumb when scrubbable
        if (scrubbable) {
            float thumbW = ThemeHelper.dp(getContext(), 3.6f);
            float thumbH = ThemeHelper.dp(getContext(), 14f);
            canvas.drawRoundRect(
                    splitX - thumbW * 0.5f,
                    cy - thumbH * 0.5f,
                    splitX + thumbW * 0.5f,
                    cy + thumbH * 0.5f,
                    thumbW, thumbW, thumbPaint
            );
        }
    }
}
