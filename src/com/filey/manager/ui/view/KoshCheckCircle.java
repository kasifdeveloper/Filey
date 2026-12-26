package com.filey.manager.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

public class KoshCheckCircle extends View {
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path checkPath = new Path();
    private boolean checked = false;
    private boolean onMediaOverlay = false;

    public KoshCheckCircle(Context ctx) {
        this(ctx, null);
    }

    public KoshCheckCircle(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(ThemeHelper.dp(ctx, 1.6f));
        fillPaint.setStyle(Paint.Style.FILL);
        checkPaint.setStyle(Paint.Style.STROKE);
        checkPaint.setStrokeWidth(ThemeHelper.dp(ctx, 1.9f));
        checkPaint.setStrokeCap(Paint.Cap.ROUND);
        checkPaint.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setChecked(boolean value) {
        if (checked == value) return;
        checked = value;
        invalidate();
    }

    public boolean isChecked() {
        return checked;
    }

    public void setOnMediaOverlay(boolean overlay) {
        if (onMediaOverlay == overlay) return;
        onMediaOverlay = overlay;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int s = ThemeHelper.dp(getContext(), 22f);
        setMeasuredDimension(s, s);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) / 2f - strokePaint.getStrokeWidth();

        if (checked) {
            fillPaint.setColor(AccentPalette.getAccentColor(getContext()));
            canvas.drawCircle(cx, cy, r + strokePaint.getStrokeWidth() * 0.5f, fillPaint);

            checkPaint.setColor(AccentPalette.getOnAccentColor(getContext()));
            checkPath.reset();
            checkPath.moveTo(w * 0.28f, h * 0.52f);
            checkPath.lineTo(w * 0.44f, h * 0.68f);
            checkPath.lineTo(w * 0.74f, h * 0.36f);
            canvas.drawPath(checkPath, checkPaint);
        } else {
            if (onMediaOverlay) {
                fillPaint.setColor(0x52000000);
                canvas.drawCircle(cx, cy, r, fillPaint);
                strokePaint.setColor(0xE8FFFFFF);
            } else {
                strokePaint.setColor(getContext().getColor(R.color.divider_strong));
            }
            canvas.drawCircle(cx, cy, r, strokePaint);
        }
    }
}
