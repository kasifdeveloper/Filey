package com.filey.manager.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

public class ThemeMiniatureView extends View {
    public static final int MODE_SYSTEM = 0;
    public static final int MODE_LIGHT = 1;
    public static final int MODE_DARK = 2;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path clip = new Path();
    private int mode = MODE_DARK;
    private int accentColor;

    public ThemeMiniatureView(Context ctx) {
        this(ctx, null);
    }

    public ThemeMiniatureView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        this.accentColor = AccentPalette.getAccentColor(ctx);
    }

    public void configure(int themeMode, int accent) {
        this.mode = themeMode;
        this.accentColor = accent;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int s = ThemeHelper.dp(getContext(), 50f);
        setMeasuredDimension(resolveSize(s, widthMeasureSpec), resolveSize(s, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float r = ThemeHelper.dp(getContext(), 14f);

        rect.set(0f, 0f, w, h);
        clip.reset();
        clip.addRoundRect(rect, r, r, Path.Direction.CW);

        int save = canvas.save();
        canvas.clipPath(clip);
        paint.setStyle(Paint.Style.FILL);
        if (mode == MODE_LIGHT) {
            paint.setColor(0xFFF4F7F6);
            canvas.drawRect(0f, 0f, w, h, paint);
        } else if (mode == MODE_DARK) {
            paint.setColor(0xFF0E1615);
            canvas.drawRect(0f, 0f, w, h, paint);
        } else {
            paint.setColor(0xFFF4F7F6);
            canvas.drawRect(0f, 0f, w / 2f, h, paint);
            paint.setColor(0xFF0E1615);
            canvas.drawRect(w / 2f, 0f, w, h, paint);
        }
        canvas.restoreToCount(save);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(ThemeHelper.dp(getContext(), 1f));
        paint.setColor(mode == MODE_LIGHT ? 0x33000000 : 0x38FFFFFF);
        float inset = paint.getStrokeWidth() * 0.5f;
        canvas.drawRoundRect(inset, inset, w - inset, h - inset, r, r, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
