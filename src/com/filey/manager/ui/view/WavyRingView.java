package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import com.filey.manager.util.MotionSpec;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

/**
 * Exact handoff Screen 01 Home storage meter:
 * 12-wave sinusoidal active arc for used space + plain rounded track arc for free space
 * with centered 26sp bold "%" + 12sp "used" label. Pure Android Framework View (minSdk 26).
 */
public class WavyRingView extends View {

    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pctPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path wavePath = new Path();

    private float progress = 0.72f;
    private int activeColor = 0xFF9DF1EC;
    private int trackColor = 0xFF2F7471;
    private int textColor = 0xFFEAFFFD;

    private String valueText = "0%";
    private String subText = "used";
    private ValueAnimator anim;

    public WavyRingView(Context context) {
        super(context);
        init(context);
    }

    public WavyRingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public WavyRingView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context c) {
        activeColor = AccentPalette.getHeroGaugeAccent(c);
        trackColor = AccentPalette.getHeroTrack(c);
        textColor = c.getColor(R.color.fy_hero_text);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeCap(Paint.Cap.ROUND);
        ringPaint.setStrokeJoin(Paint.Join.ROUND);
        ringPaint.setStrokeWidth(ThemeHelper.dp(c, 7.5f));

        Typeface bold = Typeface.DEFAULT_BOLD;
        Typeface regular = Typeface.DEFAULT;
        try {
            regular = c.getResources().getFont(R.font.exo2);
            bold = Typeface.create(regular, Typeface.BOLD);
        } catch (Throwable ignored) {}

        pctPaint.setTypeface(bold);
        pctPaint.setTextSize(ThemeHelper.dp(c, 26f));
        pctPaint.setTextAlign(Paint.Align.CENTER);
        pctPaint.setColor(textColor);

        subPaint.setTypeface(regular);
        subPaint.setTextSize(ThemeHelper.dp(c, 12f));
        subPaint.setTextAlign(Paint.Align.CENTER);
        subPaint.setColor(textColor);

        syncThemeColors(c);
    }

    public void syncThemeColors(Context c) {
        if (c == null) return;
        activeColor = AccentPalette.getHeroGaugeAccent(c);
        int heroBg = AccentPalette.getHeroContainer(c);
        // Subtle lighter/contrasting track inside the hero container
        trackColor = blendColor(heroBg, 0xFFFFFFFF, 0.24f);
        textColor = c.getColor(R.color.fy_hero_text);
        pctPaint.setColor(textColor);
        subPaint.setColor(textColor);
        invalidate();
    }

    public void setAccentColor(int accent) {
        syncThemeColors(getContext());
    }

    public void setColors(int active, int track) {
        this.activeColor = active;
        this.trackColor = track;
        invalidate();
    }

    public void setProgress(float p) {
        this.progress = Math.max(0f, Math.min(1f, p));
        invalidate();
    }

    public void setProgress(float ratio, String value, String sub, boolean animate) {
        final float target = Math.max(0f, Math.min(1f, ratio));
        if (value != null) this.valueText = value;
        if (sub != null) this.subText = sub;
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        if (animate) {
            float start = this.progress;
            anim = ValueAnimator.ofFloat(start, target);
            anim.setDuration(600L);
            anim.setInterpolator(MotionSpec.EMPHASIZED_DECEL);
            anim.addUpdateListener(a -> {
                this.progress = (Float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        } else {
            this.progress = target;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        float cx = w / 2f;
        float cy = h / 2f;
        float amp = ThemeHelper.dp(getContext(), 2.0f);
        float r = Math.min(cx, cy) - ringPaint.getStrokeWidth() / 2f - amp;
        if (r <= 0) return;

        // 1. Wavy active arc (used storage)
        if (progress > 0.005f) {
            double sweep = 2.0 * Math.PI * progress;
            wavePath.reset();
            int steps = 200;
            for (int i = 0; i <= steps; i++) {
                double t = sweep * i / steps;
                double radius = r + amp * Math.sin(10.0 * t);
                double a = t - Math.PI / 2.0;
                float x = cx + (float) (radius * Math.cos(a));
                float y = cy + (float) (radius * Math.sin(a));
                if (i == 0) wavePath.moveTo(x, y);
                else wavePath.lineTo(x, y);
            }
            ringPaint.setColor(activeColor);
            canvas.drawPath(wavePath, ringPaint);
        }

        // 2. Plain rounded track arc (free space) with exact 4dp visual gap between rounded caps
        float visualGapPx = ringPaint.getStrokeWidth() + ThemeHelper.dp(getContext(), 4f);
        float gap = (float) Math.toDegrees(visualGapPx / Math.max(1f, r));
        float rest = 360f * (1f - progress) - 2f * gap;
        if (rest > 0f) {
            ringPaint.setColor(trackColor);
            canvas.drawArc(
                    cx - r, cy - r, cx + r, cy + r,
                    -90f + 360f * progress + gap, rest, false, ringPaint);
        }

        // 3. Center "72%" + "used" labels
        if (valueText != null && !valueText.isEmpty()) {
            Paint.FontMetrics fmPct = pctPaint.getFontMetrics();
            float pctH = fmPct.descent - fmPct.ascent;
            float subGap = ThemeHelper.dp(getContext(), 2f);
            float totalH = pctH + subGap + ThemeHelper.dp(getContext(), 14f);
            float basePct = cy - totalH / 2f - fmPct.ascent;
            canvas.drawText(valueText, cx, basePct, pctPaint);
            if (subText != null && !subText.isEmpty()) {
                canvas.drawText(subText, cx, basePct + subGap + ThemeHelper.dp(getContext(), 13f), subPaint);
            }
        }
    }

    private static int blendColor(int base, int overlay, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(((base >> 16) & 0xFF) * inv + ((overlay >> 16) & 0xFF) * ratio);
        int g = Math.round(((base >> 8) & 0xFF) * inv + ((overlay >> 8) & 0xFF) * ratio);
        int b = Math.round((base & 0xFF) * inv + (overlay & 0xFF) * ratio);
        return (0xFF << 24) | (r << 16) | (g << 8) | b;
    }
}
