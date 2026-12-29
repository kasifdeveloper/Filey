package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.animation.LinearInterpolator;
import android.widget.SeekBar;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

/**
 * Material 3 Expressive undulating wavy SeekBar for Audio Player (Screen 10)
 * and Video Player (Screen 11):
 * - Graceful subtle wave (2.4dp amp, 28dp wavelength, 3.6dp rounded-cap stroke)
 * - Exact 4dp gap between active wavy segment and calm rounded track
 * - Smooth Material EMPHASIZED_DECEL amplitude morph (flat on pause, wavy on play)
 */
public class WavySeekBar extends SeekBar {

    private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path wavePath = new Path();
    private final RectF thumbRect = new RectF();

    private float phase = 0f;
    private float amplitudeScale = 1f;
    private boolean playing = true;
    private boolean scrubbing = false;
    private ValueAnimator waveAnim;
    private ValueAnimator ampAnim;

    private float strokeW;
    private float maxAmp;
    private float wavelength;
    private float gapPx;
    private float thumbW;
    private float thumbH;

    public WavySeekBar(Context context) {
        super(context);
        init(context);
    }

    public WavySeekBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public WavySeekBar(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context ctx) {
        setProgressDrawable(new ColorDrawable(Color.TRANSPARENT));
        setThumb(new ColorDrawable(Color.TRANSPARENT));
        setSplitTrack(false);

        strokeW = ThemeHelper.dp(ctx, 3.6f);
        maxAmp = ThemeHelper.dp(ctx, 2.4f);
        wavelength = ThemeHelper.dp(ctx, 28f);
        gapPx = ThemeHelper.dp(ctx, 4f);
        thumbW = ThemeHelper.dp(ctx, 4f);
        thumbH = ThemeHelper.dp(ctx, 18f);

        int accent = AccentPalette.getAccentColor(ctx);
        wavePaint.setStyle(Paint.Style.STROKE);
        wavePaint.setStrokeWidth(strokeW);
        wavePaint.setStrokeCap(Paint.Cap.ROUND);
        wavePaint.setStrokeJoin(Paint.Join.ROUND);
        wavePaint.setColor(accent);

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(strokeW);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setColor(ctx.getColor(R.color.fy_scrubber_track));

        thumbPaint.setStyle(Paint.Style.FILL);
        thumbPaint.setColor(accent);
    }

    public void setTheaterDark(boolean theaterDark) {
        trackPaint.setColor(theaterDark ? 0xFF3E4544 : getContext().getColor(R.color.fy_scrubber_track));
        invalidate();
    }

    public void setPlaying(boolean isPlaying) {
        if (this.playing == isPlaying && (isPlaying ? (waveAnim != null && waveAnim.isRunning()) : waveAnim == null)) {
            return;
        }
        this.playing = isPlaying;
        animateAmplitude(isPlaying ? 1f : 0f);
        if (isPlaying) {
            startWave();
        } else {
            stopWave();
        }
    }

    private void animateAmplitude(float target) {
        if (ampAnim != null) ampAnim.cancel();
        if (!isAttachedToWindow() || MotionSpec.isReducedMotion(getContext())) {
            amplitudeScale = target;
            invalidate();
            return;
        }
        ampAnim = ValueAnimator.ofFloat(amplitudeScale, target);
        ampAnim.setDuration(280L);
        ampAnim.setInterpolator(MotionSpec.EMPHASIZED_DECEL);
        ampAnim.addUpdateListener(a -> {
            amplitudeScale = (float) a.getAnimatedValue();
            invalidate();
        });
        ampAnim.start();
    }

    public void setAccentColor(int color) {
        wavePaint.setColor(color);
        thumbPaint.setColor(color);
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int a = event.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            scrubbing = true;
            invalidate();
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            scrubbing = false;
            invalidate();
        }
        return super.onTouchEvent(event);
    }

    private void startWave() {
        if (MotionSpec.isReducedMotion(getContext())) return;
        if (!isAttachedToWindow() || !isShown()) return;
        if (waveAnim != null && waveAnim.isRunning()) return;
        waveAnim = ValueAnimator.ofFloat(phase, phase + (float) (Math.PI * 2.0));
        waveAnim.setDuration(1550L);
        waveAnim.setRepeatCount(ValueAnimator.INFINITE);
        waveAnim.setInterpolator(new LinearInterpolator());
        waveAnim.addUpdateListener(a -> {
            if (!isShown()) {
                stopWave();
                return;
            }
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
        waveAnim.start();
    }

    private void stopWave() {
        if (waveAnim != null) {
            waveAnim.cancel();
            waveAnim = null;
        }
    }

    @Override
    protected void onVisibilityChanged(android.view.View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && isShown() && playing) {
            startWave();
        } else if (!isShown()) {
            stopWave();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && isShown() && playing) {
            startWave();
        } else {
            stopWave();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        int accent = AccentPalette.getAccentColor(getContext());
        wavePaint.setColor(accent);
        thumbPaint.setColor(accent);
        if (playing && isShown()) startWave();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopWave();
        if (ampAnim != null) ampAnim.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected synchronized void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float left = getPaddingLeft() + strokeW;
        float right = w - getPaddingRight() - strokeW;
        if (right <= left) return;

        float cy = h * 0.5f;
        int max = getMax();
        float frac = max > 0 ? Math.max(0f, Math.min(1f, (float) getProgress() / (float) max)) : 0f;
        float thumbX = left + (right - left) * frac;

        // Exact 4dp gap between rounded wave end and rounded track start (expands cleanly when scrubbing)
        float halfEdge = (scrubbing ? (gapPx + thumbW * 0.5f) : (gapPx * 0.5f)) + strokeW * 0.5f;

        // 1. Calm straight rounded remaining track
        float trackStart = frac > 0.005f ? (thumbX + halfEdge) : left;
        if (trackStart < right) {
            canvas.drawLine(trackStart, cy, right, cy, trackPaint);
        }

        // 2. Graceful undulating wavy active segment (or flat rounded bar when paused)
        float activeEnd = frac < 0.995f ? (thumbX - halfEdge) : right;
        if (activeEnd > left) {
            float amp = maxAmp * amplitudeScale;
            if (amp <= 0.15f) {
                canvas.drawLine(left, cy, activeEnd, cy, wavePaint);
            } else {
                wavePath.reset();
                float step = 3f;
                float k = (float) (Math.PI * 2.0) / wavelength;
                boolean first = true;
                for (float x = left; x <= activeEnd; x += step) {
                    float y = cy + amp * (float) Math.sin((x * k) - phase);
                    if (first) {
                        wavePath.moveTo(x, y);
                        first = false;
                    } else {
                        wavePath.lineTo(x, y);
                    }
                }
                float endY = cy + amp * (float) Math.sin((activeEnd * k) - phase);
                wavePath.lineTo(activeEnd, endY);
                canvas.drawPath(wavePath, wavePaint);
            }
        }

        // 3. Subtle Material 3 pill handle while actively scrubbing
        if (scrubbing) {
            thumbRect.set(thumbX - thumbW * 0.5f, cy - thumbH * 0.5f,
                    thumbX + thumbW * 0.5f, cy + thumbH * 0.5f);
            canvas.drawRoundRect(thumbRect, thumbW * 0.5f, thumbW * 0.5f, thumbPaint);
        }
    }
}
