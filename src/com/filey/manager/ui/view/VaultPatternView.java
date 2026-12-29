package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java 3x3 tactile Pattern Lock view for Filey Safe Folder 3.0.
 * - Automatic intermediate-node bridging (e.g. 0->2 bridges 1, 0->8 bridges 4)
 * - Live smooth finger trail, expanding node ripple rings, active dot pop, haptic ticks,
 *   and damped horizontal shake on error
 */
public class VaultPatternView extends View {
    public interface OnPatternListener {
        void onPatternStart();
        void onPatternComplete(String patternSeq);
    }

    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ripplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path linePath = new Path();

    private final List<Integer> selected = new ArrayList<>(9);
    private final boolean[] used = new boolean[9];
    private final float[] nodeX = new float[9];
    private final float[] nodeY = new float[9];
    private final float[] nodePulse = new float[9];
    private final ValueAnimator[] nodeAnims = new ValueAnimator[9];

    private int accentColor = 0xFFC8A96E;
    private int errorColor = 0xFFD9534F;
    private int idleDotColor = 0x66888888;
    private boolean errorState = false;
    private boolean drawing = false;
    private float touchX, touchY;
    private float hitRadius;
    private float dotRadius;
    private float activeDotRadius;
    private float haloRadius;

    private OnPatternListener listener;
    private final Runnable clearRunnable = this::clearPattern;

    public VaultPatternView(Context context) {
        super(context);
        init(context);
    }

    public VaultPatternView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public VaultPatternView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context ctx) {
        accentColor = AccentPalette.getAccentColor(ctx);
        errorColor = ctx.getColor(R.color.fy_pattern_error);
        idleDotColor = ctx.getColor(R.color.fy_pattern_idle);
        dotRadius = ThemeHelper.dp(ctx, 5.5f);
        activeDotRadius = ThemeHelper.dp(ctx, 7.5f);
        haloRadius = ThemeHelper.dp(ctx, 21f);
        hitRadius = ThemeHelper.dp(ctx, 30f);

        dotPaint.setStyle(Paint.Style.FILL);
        haloPaint.setStyle(Paint.Style.FILL);
        ripplePaint.setStyle(Paint.Style.STROKE);
        ripplePaint.setStrokeWidth(ThemeHelper.dp(ctx, 2f));
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(ThemeHelper.dp(ctx, 3.5f));
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setOnPatternListener(OnPatternListener listener) {
        this.listener = listener;
    }

    public void setColors(int accent, int error, int idleDot) {
        this.accentColor = accent;
        this.errorColor = error;
        this.idleDotColor = idleDot;
        invalidate();
    }

    public void clearPattern() {
        removeCallbacks(clearRunnable);
        selected.clear();
        for (int i = 0; i < 9; i++) {
            used[i] = false;
            nodePulse[i] = 1f;
            if (nodeAnims[i] != null) {
                nodeAnims[i].cancel();
                nodeAnims[i] = null;
            }
        }
        errorState = false;
        drawing = false;
        invalidate();
    }

    public void showErrorAndClear() {
        removeCallbacks(clearRunnable);
        errorState = true;
        drawing = false;
        invalidate();
        MotionSpec.shakeHorizontal(this);
        postDelayed(clearRunnable, 650L);
    }

    private void triggerNodePulse(int idx) {
        if (idx < 0 || idx >= 9) return;
        if (nodeAnims[idx] != null) {
            nodeAnims[idx].cancel();
            nodeAnims[idx] = null;
        }
        if (MotionSpec.isReducedMotion(getContext())) {
            nodePulse[idx] = 1f;
            invalidate();
            return;
        }
        nodePulse[idx] = 0f;
        ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(240L);
        va.setInterpolator(MotionSpec.EMPHASIZED_DECEL);
        va.addUpdateListener(anim -> {
            nodePulse[idx] = (float) anim.getAnimatedValue();
            invalidate();
        });
        nodeAnims[idx] = va;
        va.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(clearRunnable);
        for (int i = 0; i < 9; i++) {
            if (nodeAnims[i] != null) {
                nodeAnims[i].cancel();
                nodeAnims[i] = null;
            }
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        int side = Math.min(w - getPaddingLeft() - getPaddingRight(),
                h - getPaddingTop() - getPaddingBottom());
        float startX = (w - side) * 0.5f;
        float startY = (h - side) * 0.5f;
        float cell = side / 3f;
        hitRadius = Math.min(cell * 0.36f, ThemeHelper.dp(getContext(), 34f));
        for (int i = 0; i < 9; i++) {
            int row = i / 3;
            int col = i % 3;
            nodeX[i] = startX + cell * (col + 0.5f);
            nodeY[i] = startY + cell * (row + 0.5f);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int activeColor = errorState ? errorColor : accentColor;

        // Draw connecting trail
        if (!selected.isEmpty()) {
            linePath.reset();
            int first = selected.get(0);
            linePath.moveTo(nodeX[first], nodeY[first]);
            for (int i = 1; i < selected.size(); i++) {
                int idx = selected.get(i);
                linePath.lineTo(nodeX[idx], nodeY[idx]);
            }
            if (drawing) {
                linePath.lineTo(touchX, touchY);
            }
            linePaint.setColor(withAlpha(activeColor, errorState ? 210 : 185));
            canvas.drawPath(linePath, linePaint);
        }

        // Draw 3x3 nodes
        for (int i = 0; i < 9; i++) {
            if (used[i]) {
                float p = nodePulse[i];
                // Expanding tactile ripple ring on connect
                if (p < 0.99f) {
                    float rippleR = haloRadius * (0.72f + 0.62f * p);
                    int rippleAlpha = Math.max(0, (int) (135f * (1f - p)));
                    ripplePaint.setColor(withAlpha(activeColor, rippleAlpha));
                    canvas.drawCircle(nodeX[i], nodeY[i], rippleR, ripplePaint);
                }
                float haloScale = p < 1f ? (0.75f + 0.25f * p) : 1f;
                haloPaint.setColor(withAlpha(activeColor, 42));
                canvas.drawCircle(nodeX[i], nodeY[i], haloRadius * haloScale, haloPaint);

                float popBoost = p < 1f ? (float) Math.sin(Math.PI * p) * 0.28f : 0f;
                float r = activeDotRadius * (1f + popBoost);
                dotPaint.setColor(activeColor);
                canvas.drawCircle(nodeX[i], nodeY[i], r, dotPaint);
            } else {
                dotPaint.setColor(idleDotColor);
                canvas.drawCircle(nodeX[i], nodeY[i], dotRadius, dotPaint);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        int action = event.getActionMasked();
        float x = event.getX();
        float y = event.getY();

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                clearPattern();
                drawing = true;
                touchX = x;
                touchY = y;
                if (listener != null) listener.onPatternStart();
                detectNode(x, y);
                invalidate();
                return true;

            case MotionEvent.ACTION_MOVE:
                if (!drawing) return false;
                touchX = x;
                touchY = y;
                detectNode(x, y);
                invalidate();
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!drawing) return false;
                drawing = false;
                invalidate();
                if (!selected.isEmpty() && listener != null) {
                    StringBuilder sb = new StringBuilder(selected.size());
                    for (int idx : selected) sb.append(idx);
                    listener.onPatternComplete(sb.toString());
                } else {
                    clearPattern();
                }
                return true;
        }
        return super.onTouchEvent(event);
    }

    private void detectNode(float x, float y) {
        float r2 = hitRadius * hitRadius;
        for (int i = 0; i < 9; i++) {
            if (used[i]) continue;
            float dx = x - nodeX[i];
            float dy = y - nodeY[i];
            if (dx * dx + dy * dy <= r2) {
                addNodeWithBridge(i);
                break;
            }
        }
    }

    private void addNodeWithBridge(int target) {
        if (!selected.isEmpty()) {
            int prev = selected.get(selected.size() - 1);
            int r1 = prev / 3, c1 = prev % 3;
            int r2 = target / 3, c2 = target % 3;
            if (((r1 + r2) & 1) == 0 && ((c1 + c2) & 1) == 0) {
                int mid = ((r1 + r2) / 2) * 3 + ((c1 + c2) / 2);
                if (!used[mid]) {
                    used[mid] = true;
                    selected.add(mid);
                    triggerNodePulse(mid);
                }
            }
        }
        used[target] = true;
        selected.add(target);
        triggerNodePulse(target);
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }
}
