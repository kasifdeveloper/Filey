package com.filey.manager.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.filey.manager.util.ThemeHelper;

public class ThemeMiniatureView extends View {
    public static final int MODE_SYSTEM = 0;
    public static final int MODE_LIGHT = 1;
    public static final int MODE_DARK = 2;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path clip = new Path();
    private int mode = MODE_DARK;
    private int accentColor = Color.parseColor("#C7A97B");

    public ThemeMiniatureView(Context ctx) {
        this(ctx, null);
    }

    public ThemeMiniatureView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
    }

    public void configure(int themeMode, int accent) {
        this.mode = themeMode;
        this.accentColor = accent;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = ThemeHelper.dp(getContext(), 54f);
        int h = ThemeHelper.dp(getContext(), 76f);
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float r = ThemeHelper.dp(getContext(), 10f);

        rect.set(0f, 0f, w, h);
        clip.reset();
        clip.addRoundRect(rect, r, r, Path.Direction.CW);

        int save = canvas.save();
        canvas.clipPath(clip);

        if (mode == MODE_SYSTEM) {
            drawHalf(canvas, 0f, w / 2f, w, h, false);
            drawHalf(canvas, w / 2f, w, w, h, true);
        } else {
            drawHalf(canvas, 0f, w, w, h, mode == MODE_DARK);
        }
        canvas.restoreToCount(save);

        // Outer hairline border
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(ThemeHelper.dp(getContext(), 1f));
        paint.setColor(mode == MODE_LIGHT ? Color.parseColor("#D0CABD") : Color.parseColor("#2F2F37"));
        canvas.drawRoundRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, r, r, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawHalf(Canvas canvas, float left, float right, float w, float h, boolean dark) {
        int sc = canvas.save();
        canvas.clipRect(left, 0f, right, h);

        int bg = dark ? Color.parseColor("#0B0B0D") : Color.parseColor("#FBFAF7");
        int card = dark ? Color.parseColor("#17171B") : Color.parseColor("#FFFFFF");
        int line = dark ? Color.parseColor("#2F2F37") : Color.parseColor("#D0CABD");
        int ink = dark ? Color.parseColor("#F3F1EC") : Color.parseColor("#16140F");

        paint.setColor(bg);
        canvas.drawRect(0f, 0f, w, h, paint);

        float pad = ThemeHelper.dp(getContext(), 7f);
        // Header bar line
        paint.setColor(ink);
        canvas.drawRoundRect(pad, pad + 2f, w * 0.62f, pad + 6f, 2f, 2f, paint);

        // Accent progress bar
        paint.setColor(line);
        canvas.drawRoundRect(pad, pad + 13f, w - pad, pad + 17f, 2f, 2f, paint);
        paint.setColor(accentColor);
        canvas.drawRoundRect(pad, pad + 13f, w * 0.64f, pad + 17f, 2f, 2f, paint);

        // Two miniature rows/cards
        paint.setColor(card);
        canvas.drawRoundRect(pad, pad + 24f, w - pad, pad + 40f, 4f, 4f, paint);
        canvas.drawRoundRect(pad, pad + 44f, w - pad, pad + 56f, 4f, 4f, paint);

        // Bottom hairline bar
        paint.setColor(line);
        canvas.drawRect(0f, h - 10f, w, h - 9f, paint);
        paint.setColor(accentColor);
        canvas.drawCircle(w * 0.25f, h - 5f, 2.2f, paint);

        canvas.restoreToCount(sc);
    }
}
