package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FileyThemeEngine;
import com.filey.manager.util.ThemeHelper;

/**
 * Material 3 Expressive 12-lobe scalloped/cookie storage ring gauge (Screen 01 Home).
 */
public class ScallopedGaugeView extends View {
    private static final int LOBES = 12;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pctPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path fullPath = new Path();
    private final Path progPath = new Path();
    private final PathMeasure pathMeasure = new PathMeasure();

    private float progress = 0.72f;
    private String centerText = "72%";
    private String subText = "used";
    private ValueAnimator animator;

    public ScallopedGaugeView(Context ctx) {
        super(ctx);
        init(ctx);
    }

    public ScallopedGaugeView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        init(ctx);
    }

    private void init(Context ctx) {
        float stroke = ThemeHelper.dp(ctx, 4.5f);

        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(ctx.getColor(R.color.fy_gauge_fill));

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(stroke);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setColor(ctx.getColor(R.color.fy_gauge_track));

        progressPaint.setStyle(Paint.Style.STROKE);
        progressPaint.setStrokeWidth(stroke);
        progressPaint.setStrokeCap(Paint.Cap.ROUND);
        progressPaint.setColor(AccentPalette.getHeroGaugeAccent(ctx));

        pctPaint.setTextAlign(Paint.Align.CENTER);
        pctPaint.setColor(ctx.getColor(R.color.fy_hero_text));
        pctPaint.setTextSize(ThemeHelper.dp(ctx, 22f));
        pctPaint.setTypeface(FileyThemeEngine.getExo2(ctx, 700));

        subPaint.setTextAlign(Paint.Align.CENTER);
        subPaint.setColor(ThemeHelper.withAlpha(AccentPalette.getHeroSubText(ctx), 0xB3));
        subPaint.setTextSize(ThemeHelper.dp(ctx, 11.5f));
        subPaint.setTypeface(FileyThemeEngine.getExo2(ctx, 500));
    }

    public void setAccentColor(int color) {
        progressPaint.setColor(color);
        invalidate();
    }

    public void setProgress(float fraction, String label, String sub, boolean animate) {
        float target = Math.max(0f, Math.min(1f, fraction));
        if (label != null) centerText = label;
        if (sub != null) subText = sub;
        if (animator != null) animator.cancel();
        if (!animate) {
            progress = target;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(progress, target);
        animator.setDuration(520L);
        animator.setInterpolator(new DecelerateInterpolator(2f));
        animator.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildScallopPath(w, h);
    }

    private void rebuildScallopPath(int w, int h) {
        fullPath.reset();
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float pad = progressPaint.getStrokeWidth() + ThemeHelper.dp(getContext(), 4f);
        float baseR = Math.min(w, h) * 0.5f - pad;
        if (baseR <= 4f) return;
        float amp = baseR * 0.068f;
        int steps = 180;
        for (int i = 0; i <= steps; i++) {
            double theta = -Math.PI / 2.0 + (2.0 * Math.PI * i / steps);
            float r = (float) (baseR + amp * Math.cos(LOBES * (theta + Math.PI / 2.0)));
            float x = cx + (float) (r * Math.cos(theta));
            float y = cy + (float) (r * Math.sin(theta));
            if (i == 0) fullPath.moveTo(x, y);
            else fullPath.lineTo(x, y);
        }
        fullPath.close();
        pathMeasure.setPath(fullPath, true);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (fullPath.isEmpty()) return;

        canvas.drawPath(fullPath, fillPaint);
        canvas.drawPath(fullPath, trackPaint);

        float len = pathMeasure.getLength();
        if (len > 0f && progress > 0.005f) {
            progPath.reset();
            pathMeasure.getSegment(0f, len * progress, progPath, true);
            canvas.drawPath(progPath, progressPaint);
        }

        float cx = getWidth() * 0.5f;
        float cy = getHeight() * 0.5f;
        canvas.drawText(centerText, cx, cy + ThemeHelper.dp(getContext(), 4f), pctPaint);
        canvas.drawText(subText, cx, cy + ThemeHelper.dp(getContext(), 19f), subPaint);
    }
}
