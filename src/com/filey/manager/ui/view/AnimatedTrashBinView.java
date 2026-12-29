package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

/**
 * Google Files-inspired animated Trash Bin illustration for the bottom confirmation sheet.
 * Smoothly lifts & tilts the lid while mini photo/document cards arc into the bin.
 */
public class AnimatedTrashBinView extends View {
    private final Paint binPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint binShadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lidPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardDetailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path binPath = new Path();
    private final RectF cardRect = new RectF();
    private final RectF lidRect = new RectF();
    private final RectF handleRect = new RectF();

    private float animPhase = 0f; // 0..1 continuous cycle
    private ValueAnimator animator;
    private int accentColor;
    private boolean darkMode;

    public AnimatedTrashBinView(Context context) {
        super(context);
        this.darkMode = ThemeHelper.isNightActive(context);
        this.accentColor = AccentPalette.getAccentColor(context);

        binPaint.setStyle(Paint.Style.FILL);
        binPaint.setColor(darkMode ? 0xFFE3E8E7 : 0xFFD9E1DF);

        binShadePaint.setStyle(Paint.Style.STROKE);
        binShadePaint.setStrokeCap(Paint.Cap.ROUND);
        binShadePaint.setColor(darkMode ? 0x26000000 : 0x20000000);

        lidPaint.setStyle(Paint.Style.FILL);
        lidPaint.setColor(darkMode ? 0xFFBFC8C6 : 0xFF9EAAA7);

        cardPaint.setStyle(Paint.Style.FILL);
        cardDetailPaint.setStyle(Paint.Style.FILL);
        cardDetailPaint.setColor(0xD91E2423);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startLoop();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopLoop();
        super.onDetachedFromWindow();
    }

    private void startLoop() {
        stopLoop();
        if (MotionSpec.isReducedMotion(getContext())) {
            animPhase = 0.38f;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(2400L);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            animPhase = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    private void stopLoop() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static float easeOutCubic(float t) {
        float inv = 1f - clamp01(t);
        return 1f - inv * inv * inv;
    }

    private static float easeInOutQuad(float t) {
        t = clamp01(t);
        return t < 0.5f ? 2f * t * t : 1f - (float) Math.pow(-2f * t + 2f, 2) / 2f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float cx = w * 0.5f;
        float binTop = h * 0.44f;
        float binBot = h * 0.90f;
        float topHalfW = w * 0.21f;
        float botHalfW = w * 0.17f;

        // Lid open factor: opens smoothly 0.05..0.24, stays open 0.24..0.72, closes 0.72..0.88
        float lidOpen;
        if (animPhase < 0.05f) {
            lidOpen = 0f;
        } else if (animPhase < 0.24f) {
            lidOpen = easeOutCubic((animPhase - 0.05f) / 0.19f);
        } else if (animPhase < 0.72f) {
            lidOpen = 1f;
        } else if (animPhase < 0.88f) {
            lidOpen = 1f - easeInOutQuad((animPhase - 0.72f) / 0.16f);
        } else {
            lidOpen = 0f;
        }

        // Draw falling photo/file cards BEHIND the front of the bin body
        drawFallingCard(canvas, cx - w * 0.03f, binTop, w, h,
                clamp01((animPhase - 0.18f) / 0.36f), 0xFFF5C451, -18f, true);
        drawFallingCard(canvas, cx + w * 0.05f, binTop, w, h,
                clamp01((animPhase - 0.32f) / 0.36f), accentColor, 14f, false);

        // Draw subtle inner rim peek when lid is open
        if (lidOpen > 0.05f) {
            Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            rimPaint.setColor(darkMode ? 0xFF2B3230 : 0xFFAAB5B2);
            canvas.drawOval(cx - topHalfW * 0.92f, binTop - h * 0.03f,
                    cx + topHalfW * 0.92f, binTop + h * 0.04f, rimPaint);
        }

        // Draw tapered rounded trash bin body
        binPath.reset();
        float cr = w * 0.05f;
        binPath.moveTo(cx - topHalfW, binTop);
        binPath.lineTo(cx + topHalfW, binTop);
        binPath.lineTo(cx + botHalfW, binBot - cr);
        binPath.quadTo(cx + botHalfW, binBot, cx + botHalfW - cr, binBot);
        binPath.lineTo(cx - botHalfW + cr, binBot);
        binPath.quadTo(cx - botHalfW, binBot, cx - botHalfW, binBot - cr);
        binPath.close();
        canvas.drawPath(binPath, binPaint);

        // Subtle vertical ridges on bin body
        binShadePaint.setStrokeWidth(Math.max(2f, w * 0.025f));
        float ridgeTop = binTop + (binBot - binTop) * 0.22f;
        float ridgeBot = binBot - (binBot - binTop) * 0.18f;
        canvas.drawLine(cx - topHalfW * 0.42f, ridgeTop, cx - botHalfW * 0.42f, ridgeBot, binShadePaint);
        canvas.drawLine(cx, ridgeTop, cx, ridgeBot, binShadePaint);
        canvas.drawLine(cx + topHalfW * 0.42f, ridgeTop, cx + botHalfW * 0.42f, ridgeBot, binShadePaint);

        // Draw animated lid (lifts up & tilts left)
        canvas.save();
        float lidBaseY = binTop - h * 0.04f;
        float liftY = lidOpen * h * 0.14f;
        float tiltDeg = -22f * lidOpen;
        canvas.translate(0f, -liftY);
        canvas.rotate(tiltDeg, cx - topHalfW * 0.6f, lidBaseY);

        float lidHalfW = topHalfW * 1.14f;
        float lidH = h * 0.055f;
        lidRect.set(cx - lidHalfW, lidBaseY - lidH, cx + lidHalfW, lidBaseY);
        canvas.drawRoundRect(lidRect, lidH * 0.5f, lidH * 0.5f, lidPaint);

        // Lid handle
        float hHalfW = topHalfW * 0.36f;
        float hTop = lidBaseY - lidH - h * 0.045f;
        handleRect.set(cx - hHalfW, hTop, cx + hHalfW, lidBaseY - lidH + 2f);
        canvas.drawRoundRect(handleRect, h * 0.025f, h * 0.025f, lidPaint);

        canvas.restore();
    }

    private void drawFallingCard(Canvas canvas, float x, float binTop, float w, float h,
                                 float t, int color, float baseRot, boolean isPhoto) {
        if (t <= 0.01f || t >= 0.99f) return;

        float startY = binTop - h * 0.28f;
        float endY = binTop + h * 0.08f;
        float y = startY + (endY - startY) * easeInOutQuad(t);
        float alphaFrac = t < 0.2f ? (t / 0.2f) : (t > 0.78f ? (1f - t) / 0.22f : 1f);
        int alpha = Math.round(255f * clamp01(alphaFrac));
        float scale = 0.85f + 0.15f * (1f - Math.abs(t - 0.45f));

        float cw = w * 0.19f * scale;
        float ch = w * 0.19f * scale;

        canvas.save();
        canvas.translate(x, y);
        canvas.rotate(baseRot + t * 20f);
        cardPaint.setColor(Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color)));
        cardRect.set(-cw * 0.5f, -ch * 0.5f, cw * 0.5f, ch * 0.5f);
        canvas.drawRoundRect(cardRect, cw * 0.22f, cw * 0.22f, cardPaint);

        if (isPhoto) {
            cardDetailPaint.setAlpha(Math.round(alpha * 0.65f));
            // Tiny mountain icon inside mini photo card
            Path p = new Path();
            p.moveTo(-cw * 0.28f, ch * 0.24f);
            p.lineTo(-cw * 0.06f, -ch * 0.06f);
            p.lineTo(cw * 0.10f, ch * 0.12f);
            p.lineTo(cw * 0.20f, 0f);
            p.lineTo(cw * 0.30f, ch * 0.24f);
            p.close();
            canvas.drawPath(p, cardDetailPaint);
        }
        canvas.restore();
    }
}
