package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

public class KoshSwitch extends View {
    public interface OnCheckedChangeListener {
        void onCheckedChanged(KoshSwitch view, boolean isChecked);
    }

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final RectF thumbRect = new RectF();
    private boolean checked = false;
    private float progress = 0f;
    private ValueAnimator animator;
    private OnCheckedChangeListener listener;

    public KoshSwitch(Context ctx) {
        this(ctx, null);
    }

    public KoshSwitch(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        setClickable(true);
        setFocusable(true);
        setOnClickListener(v -> toggle());
    }

    public void setOnCheckedChangeListener(OnCheckedChangeListener l) {
        this.listener = l;
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean value) {
        setChecked(value, false);
    }

    public void setChecked(boolean value, boolean notify) {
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
        if (notify && listener != null) {
            listener.onCheckedChanged(this, checked);
        }
    }

    public void toggle() {
        setChecked(!checked, true);
    }

    private void animateTo(float target) {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(progress, target);
        animator.setDuration(220L);
        animator.setInterpolator(MotionSpec.SPRING_SNAPPY);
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

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = ThemeHelper.dp(getContext(), 42f);
        int h = ThemeHelper.dp(getContext(), 25f);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float r = h / 2f;
        float clamped = Math.max(0f, Math.min(1f, progress));

        int offTrack = getContext().getColor(R.color.bg_card_pressed);
        int onTrack = AccentPalette.getAccentColor(getContext());
        trackPaint.setColor(blend(offTrack, onTrack, clamped));
        trackRect.set(0f, 0f, w, h);
        canvas.drawRoundRect(trackRect, r, r, trackPaint);

        float pad = ThemeHelper.dp(getContext(), 3f);
        float thumbR = (h - pad * 2f) / 2f;
        float startX = pad + thumbR;
        float endX = w - pad - thumbR;
        float cx = startX + (endX - startX) * progress;
        float cy = h / 2f;

        // Subtle liquid pill elongation mid-travel
        float midPulse = (float) Math.sin(Math.PI * clamped);
        float halfW = thumbR * (1f + 0.22f * midPulse);
        float halfH = thumbR * (1f - 0.04f * midPulse);
        cx = Math.max(pad + halfW, Math.min(w - pad - halfW, cx));

        int offThumb = getContext().getColor(R.color.text_tertiary);
        int onThumb = AccentPalette.getOnAccentColor(getContext());
        thumbPaint.setColor(blend(offThumb, onThumb, clamped));
        thumbRect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH);
        canvas.drawRoundRect(thumbRect, halfH, halfH, thumbPaint);
    }

    private int blend(int c1, int c2, float t) {
        int a = Math.round(((c1 >> 24) & 0xff) * (1 - t) + ((c2 >> 24) & 0xff) * t);
        int r = Math.round(((c1 >> 16) & 0xff) * (1 - t) + ((c2 >> 16) & 0xff) * t);
        int g = Math.round(((c1 >> 8) & 0xff) * (1 - t) + ((c2 >> 8) & 0xff) * t);
        int b = Math.round((c1 & 0xff) * (1 - t) + (c2 & 0xff) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
