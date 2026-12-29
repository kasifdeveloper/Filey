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
import android.widget.SeekBar;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

/**
 * Material 3 Expressive Slider with exact 4dp gaps on both sides of the rounded vertical handle,
 * rounded active & inactive track pills, discrete step dots, and smooth Material press feedback.
 */
public class M3GapSeekBar extends SeekBar {
    private final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF activeRect = new RectF();
    private final RectF trackRect = new RectF();
    private final RectF handleRect = new RectF();
    private final Path segPath = new Path();

    private float gapPx;
    private float trackH;
    private float handleW;
    private float handleH;
    private float pressExpand = 0f;
    private ValueAnimator pressAnim;

    public M3GapSeekBar(Context ctx) {
        super(ctx);
        init(ctx);
    }

    public M3GapSeekBar(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        init(ctx);
    }

    public M3GapSeekBar(Context ctx, AttributeSet attrs, int defStyleAttr) {
        super(ctx, attrs, defStyleAttr);
        init(ctx);
    }

    private void init(Context ctx) {
        setProgressDrawable(new ColorDrawable(Color.TRANSPARENT));
        setThumb(new ColorDrawable(Color.TRANSPARENT));
        setSplitTrack(false);

        gapPx = ThemeHelper.dp(ctx, 4f);
        trackH = ThemeHelper.dp(ctx, 12f);
        handleW = ThemeHelper.dp(ctx, 4f);
        handleH = ThemeHelper.dp(ctx, 22f);

        activePaint.setStyle(Paint.Style.FILL);
        trackPaint.setStyle(Paint.Style.FILL);
        handlePaint.setStyle(Paint.Style.FILL);
        dotPaint.setStyle(Paint.Style.FILL);
        syncColors(ctx);
    }

    public void syncColors(Context ctx) {
        if (ctx == null) return;
        int accent = AccentPalette.getAccentColor(ctx);
        activePaint.setColor(accent);
        handlePaint.setColor(accent);
        trackPaint.setColor(com.filey.manager.util.AccentPalette.getSoftBg(ctx));
        dotPaint.setColor(ThemeHelper.contrastColorFor(accent));
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncColors(getContext());
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int a = event.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            animatePress(1f);
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            animatePress(0f);
        }
        return super.onTouchEvent(event);
    }

    private void animatePress(float target) {
        if (pressAnim != null) pressAnim.cancel();
        if (MotionSpec.isReducedMotion(getContext())) {
            pressExpand = target;
            invalidate();
            return;
        }
        pressAnim = ValueAnimator.ofFloat(pressExpand, target);
        pressAnim.setDuration(160L);
        pressAnim.setInterpolator(MotionSpec.EMPHASIZED_DECEL);
        pressAnim.addUpdateListener(anim -> {
            pressExpand = (float) anim.getAnimatedValue();
            invalidate();
        });
        pressAnim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (pressAnim != null) pressAnim.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected synchronized void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float pad = handleW * 0.5f + ThemeHelper.dp(getContext(), 2f);
        float left = getPaddingLeft() + pad;
        float right = w - getPaddingRight() - pad;
        if (right <= left) return;

        float cy = h * 0.5f;
        float halfT = trackH * 0.5f;
        float rOuter = halfT;
        float rInner = ThemeHelper.dp(getContext(), 3f);

        int max = getMax();
        float frac = max > 0 ? Math.max(0f, Math.min(1f, (float) getProgress() / (float) max)) : 0f;
        float cx = left + (right - left) * frac;

        float curHandleW = handleW - pressExpand * ThemeHelper.dp(getContext(), 0.8f);
        float curHandleH = handleH + pressExpand * ThemeHelper.dp(getContext(), 3f);
        float halfHW = curHandleW * 0.5f;
        float halfHH = curHandleH * 0.5f;

        // 1. Active M3 Expressive segmented pill (6dp outer left cap, 3dp crisp inner right corner)
        float activeRight = cx - halfHW - gapPx;
        if (activeRight > left + 1f) {
            activeRect.set(left, cy - halfT, activeRight, cy + halfT);
            segPath.reset();
            segPath.addRoundRect(activeRect, new float[]{
                    rOuter, rOuter, rInner, rInner, rInner, rInner, rOuter, rOuter
            }, Path.Direction.CW);
            canvas.drawPath(segPath, activePaint);
        }

        // 2. Inactive M3 Expressive segmented pill (3dp crisp inner left corner, 6dp outer right cap)
        float trackLeft = cx + halfHW + gapPx;
        if (trackLeft < right - 1f) {
            trackRect.set(trackLeft, cy - halfT, right, cy + halfT);
            segPath.reset();
            segPath.addRoundRect(trackRect, new float[]{
                    rInner, rInner, rOuter, rOuter, rOuter, rOuter, rInner, rInner
            }, Path.Direction.CW);
            canvas.drawPath(segPath, trackPaint);
        }

        // 3. Authentic M3 Expressive inset stop-dots (centered cleanly INSIDE the rounded end caps)
        if (max > 0 && max <= 6) {
            float dotR = ThemeHelper.dp(getContext(), 1.75f);
            float dotMinX = left + halfT;
            float dotMaxX = right - halfT;
            for (int i = 0; i <= max; i++) {
                float sx = dotMinX + (dotMaxX - dotMinX) * ((float) i / (float) max);
                boolean inActive = (sx + dotR) < (activeRight - ThemeHelper.dp(getContext(), 2f));
                boolean inInactive = (sx - dotR) > (trackLeft + ThemeHelper.dp(getContext(), 2f));
                if (inActive || inInactive) {
                    dotPaint.setColor(inActive
                            ? ThemeHelper.contrastColorFor(activePaint.getColor())
                            : activePaint.getColor());
                    dotPaint.setAlpha(inActive ? 165 : 115);
                    canvas.drawCircle(sx, cy, dotR, dotPaint);
                }
            }
        }

        // 4. Crisp vertical rounded pill handle
        handleRect.set(cx - halfHW, cy - halfHH, cx + halfHW, cy + halfHH);
        canvas.drawRoundRect(handleRect, halfHW, halfHW, handlePaint);
    }
}
