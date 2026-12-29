package com.filey.manager.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

/**
 * Dynamic theme-matched Filey geometric folder emblem (96x96 coordinate space).
 * Automatically reflects the active AccentPalette (all 7 presets + Adaptive Wallpaper Theme)
 * in both Light and Dark modes at 0ms.
 */
public final class FileyLogoDrawable extends Drawable {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path backShell = new Path();
    private final Path docSheet = new Path();
    private final Path docBar = new Path();
    private final Path frontPocket = new Path();
    private final Path fMark = new Path();
    private final RectF tmp = new RectF();

    private int shellColor;
    private int sheetColor;
    private int sheetBarColor;
    private int frontColor;
    private int glyphColor;
    private int highlightColor;

    public FileyLogoDrawable(Context ctx) {
        updateFromTheme(ctx);
        buildPaths();
    }

    public void updateFromTheme(Context ctx) {
        if (ctx == null) return;
        boolean dark = ThemeHelper.isNightActive(ctx);
        int accent = AccentPalette.getAccentColor(ctx);
        int hero = AccentPalette.getHeroContainer(ctx);
        int heroSub = AccentPalette.getHeroSubText(ctx);
        int onAccent = AccentPalette.getOnAccentColor(ctx);

        shellColor = dark ? hero : darken(hero, 0.22f);
        frontColor = accent;
        sheetColor = blend(Color.WHITE, accent, 0.07f);
        sheetBarColor = dark ? heroSub : blend(accent, Color.WHITE, 0.45f);
        glyphColor = onAccent;
        highlightColor = (0x8C << 24) | (sheetColor & 0x00FFFFFF);
        invalidateSelf();
    }

    private void buildPaths() {
        // Back folder shell (14..82, 19..77)
        backShell.reset();
        backShell.moveTo(14f, 26f);
        backShell.cubicTo(14f, 22.13f, 17.13f, 19f, 21f, 19f);
        backShell.lineTo(37.2f, 19f);
        backShell.cubicTo(39.36f, 19f, 41.4f, 19.99f, 42.73f, 21.7f);
        backShell.lineTo(46.6f, 26.6f);
        backShell.lineTo(75f, 26.6f);
        backShell.cubicTo(78.87f, 26.6f, 82f, 29.73f, 82f, 33.6f);
        backShell.lineTo(82f, 70f);
        backShell.cubicTo(82f, 73.87f, 78.87f, 77f, 75f, 77f);
        backShell.lineTo(21f, 77f);
        backShell.cubicTo(17.13f, 77f, 14f, 73.87f, 14f, 70f);
        backShell.close();

        // Elevated document sheet
        docSheet.reset();
        tmp.set(21.5f, 29f, 74.5f, 52f);
        docSheet.addRoundRect(tmp, new float[]{5f, 5f, 5f, 5f, 0f, 0f, 0f, 0f}, Path.Direction.CW);

        // Document header bar
        docBar.reset();
        tmp.set(27.5f, 34.2f, 50.5f, 37.2f);
        docBar.addRoundRect(tmp, 1.5f, 1.5f, Path.Direction.CW);

        // Front pocket
        frontPocket.reset();
        tmp.set(14f, 37.8f, 82f, 77f);
        frontPocket.addRoundRect(tmp, 7f, 7f, Path.Direction.CW);

        // Geometric 'F' emblem
        fMark.reset();
        tmp.set(28f, 46.5f, 49.5f, 50.5f);
        fMark.addRoundRect(tmp, 2f, 2f, Path.Direction.CW);
        tmp.set(28f, 46.5f, 32.5f, 68.5f);
        fMark.addRoundRect(tmp, 2f, 2f, Path.Direction.CW);
        tmp.set(28f, 55.5f, 45.2f, 59.5f);
        fMark.addRoundRect(tmp, 2f, 2f, Path.Direction.CW);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        float sx = b.width() / 96f;
        float sy = b.height() / 96f;

        canvas.save();
        canvas.translate(b.left, b.top);
        canvas.scale(sx, sy);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(shellColor);
        canvas.drawPath(backShell, paint);

        paint.setColor(sheetColor);
        canvas.drawPath(docSheet, paint);

        paint.setColor(sheetBarColor);
        canvas.drawPath(docBar, paint);

        paint.setColor(frontColor);
        canvas.drawPath(frontPocket, paint);

        // Subtle top rim highlight
        paint.setColor(highlightColor);
        tmp.set(18f, 38.2f, 78f, 39.8f);
        canvas.drawRoundRect(tmp, 0.8f, 0.8f, paint);

        // Geometric 'F' + precision dot
        paint.setColor(glyphColor);
        canvas.drawPath(fMark, paint);

        paint.setColor((0x52 << 24) | (glyphColor & 0x00FFFFFF));
        canvas.drawCircle(62.2f, 57.5f, 4f, paint);

        canvas.restore();
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    private static int blend(int c1, int c2, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(Color.red(c1) * inv + Color.red(c2) * ratio);
        int g = Math.round(Color.green(c1) * inv + Color.green(c2) * ratio);
        int b = Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio);
        return Color.rgb(r, g, b);
    }

    private static int darken(int color, float amount) {
        float f = Math.max(0f, 1f - amount);
        return Color.rgb(
                Math.round(Color.red(color) * f),
                Math.round(Color.green(color) * f),
                Math.round(Color.blue(color) * f));
    }
}
