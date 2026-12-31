package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;

import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

/**
 * Authentic Material 3 Expressive Contained LoadingIndicator (Google Files style):
 * - 48dp soft tonal circular container synced to live AccentPalette
 * - Smoothly rotating + spring-morphing M3 Expressive geometric shape inside
 *   (soft clover -> 8-lobe cookie -> rounded squircle -> 6-lobe soft-burst)
 * - Zero per-frame allocations in onDraw; auto-pauses when GONE or detached.
 */
public class M3LoadingIndicatorView extends View {

    private static final int SAMPLES = 72;
    private static final int SHAPE_COUNT = 4;
    private static final long MORPH_STEP_MS = 650L;
    private static final long FULL_CYCLE_MS = MORPH_STEP_MS * SHAPE_COUNT;

    private static final PathInterpolator MORPH_SPRING =
            new PathInterpolator(0.38f, 1.32f, 0.22f, 0.98f);

    private final Paint containerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shapePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path morphPath = new Path();

    // Precomputed polar unit vectors & per-shape normalized radii (zero trig in onDraw)
    private final float[] unitCos = new float[SAMPLES];
    private final float[] unitSin = new float[SAMPLES];
    private final float[][] shapeRadii = new float[SHAPE_COUNT][SAMPLES];

    private boolean contained = true;
    private float cycleFraction = 0f;
    private ValueAnimator animator;

    public M3LoadingIndicatorView(Context context) {
        super(context);
        init(context);
    }

    public M3LoadingIndicatorView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public M3LoadingIndicatorView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context ctx) {
        containerPaint.setStyle(Paint.Style.FILL);
        shapePaint.setStyle(Paint.Style.FILL);

        for (int i = 0; i < SAMPLES; i++) {
            double theta = (2.0 * Math.PI * i) / SAMPLES;
            unitCos[i] = (float) Math.cos(theta);
            unitSin[i] = (float) Math.sin(theta);

            // Shape 0: 4-lobe soft clover
            shapeRadii[0][i] = (float) (0.86 + 0.14 * Math.cos(4.0 * theta));
            // Shape 1: 8-lobe M3 scalloped cookie
            shapeRadii[1][i] = (float) (0.88 + 0.12 * Math.cos(8.0 * theta));
            // Shape 2: Rounded squircle / soft diamond
            shapeRadii[2][i] = (float) (0.90 + 0.10 * Math.cos(4.0 * theta + Math.PI * 0.25)
                    - 0.03 * Math.cos(8.0 * theta));
            // Shape 3: 6-lobe M3 soft-burst
            shapeRadii[3][i] = (float) (0.87 + 0.13 * Math.cos(6.0 * theta));
        }

        refreshTheme(ctx);
    }

    public void setContained(boolean contained) {
        if (this.contained != contained) {
            this.contained = contained;
            invalidate();
        }
    }

    public void refreshTheme(Context ctx) {
        if (ctx == null) return;
        boolean dark = ThemeHelper.isNightActive(ctx);
        int accent = AccentPalette.getAccentColor(ctx);
        int containerBg = dark ? ThemeHelper.withAlpha(accent, 46) : AccentPalette.getSoftBg(ctx);
        containerPaint.setColor(containerBg);
        shapePaint.setColor(accent);
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int def = ThemeHelper.dp(getContext(), 48f);
        int w = resolveSize(def, widthMeasureSpec);
        int h = resolveSize(def, heightMeasureSpec);
        setMeasuredDimension(w, h);
    }

    private void syncAnimationState() {
        boolean shouldRun = isAttachedToWindow() && getVisibility() == VISIBLE && isShown();
        if (shouldRun) {
            startAnim();
        } else {
            stopAnim();
        }
    }

    private void startAnim() {
        if (animator != null && animator.isRunning()) return;
        stopAnim();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(MotionSpec.isReducedMotion(getContext()) ? FULL_CYCLE_MS * 2L : FULL_CYCLE_MS);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            if (!isShown()) {
                stopAnim();
                return;
            }
            cycleFraction = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    private void stopAnim() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refreshTheme(getContext());
        syncAnimationState();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnim();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        syncAnimationState();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        syncAnimationState();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float minDim = Math.min(w, h);
        float outerR = minDim * 0.5f;

        if (contained) {
            canvas.drawCircle(cx, cy, outerR, containerPaint);
        }

        // Compute current shape pair + spring morph fraction + smooth continuous rotation
        float scaled = cycleFraction * SHAPE_COUNT;
        int idxA = ((int) scaled) % SHAPE_COUNT;
        int idxB = (idxA + 1) % SHAPE_COUNT;
        float localT = scaled - (int) scaled;
        // Brief hold at each shape peak then crisp M3 expressive spring morph
        float morphT = localT < 0.25f ? 0f : MORPH_SPRING.getInterpolation(Math.min(1f, (localT - 0.25f) / 0.75f));

        float[] rA = shapeRadii[idxA];
        float[] rB = shapeRadii[idxB];
        float shapeRadius = outerR * (contained ? 0.62f : 0.86f);

        morphPath.rewind();
        for (int i = 0; i < SAMPLES; i++) {
            float rNorm = rA[i] + (rB[i] - rA[i]) * morphT;
            float r = shapeRadius * rNorm;
            float px = unitCos[i] * r;
            float py = unitSin[i] * r;
            if (i == 0) {
                morphPath.moveTo(px, py);
            } else {
                morphPath.lineTo(px, py);
            }
        }
        morphPath.close();

        float rotationDeg = cycleFraction * 360f + idxA * 18f + morphT * 18f;
        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(rotationDeg);
        canvas.drawPath(morphPath, shapePaint);
        canvas.restore();
    }
}
