package com.filey.manager.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;

/**
 * Pure-Canvas Filey-themed hero illustration for the Junk Files card:
 * swooping sweep path, floating tilted file chips in Filey's muted flagship palette,
 * subtle dust motes, and a clean sweeping broom in Filey's live accent.
 */
public class JunkIllustrationView extends View {
    private final Paint curvePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path wavePath = new Path();
    private final RectF rect = new RectF();

    public JunkIllustrationView(Context context) {
        super(context);
        init();
    }

    public JunkIllustrationView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        curvePaint.setStyle(Paint.Style.STROKE);
        curvePaint.setStrokeCap(Paint.Cap.ROUND);
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float dp = getResources().getDisplayMetrics().density;
        int accent = AccentPalette.getAccentColor(getContext());
        int textSecondary = getContext().getColor(R.color.text_secondary);
        int bgCard = getContext().getColor(R.color.bg_card);

        // 1. Swooping horizontal wave trail
        curvePaint.setColor((textSecondary & 0x00FFFFFF) | 0x55000000);
        curvePaint.setStrokeWidth(1.5f * dp);
        wavePath.reset();
        wavePath.moveTo(w * 0.06f, h * 0.80f);
        wavePath.cubicTo(w * 0.22f, h * 0.22f, w * 0.42f, h * 0.78f, w * 0.56f, h * 0.48f);
        wavePath.cubicTo(w * 0.68f, h * 0.25f, w * 0.78f, h * 0.26f, w * 0.84f, h * 0.44f);
        canvas.drawPath(wavePath, curvePaint);

        // 2. Subtle floating dust dots / sparks
        fillPaint.setColor((textSecondary & 0x00FFFFFF) | 0x66000000);
        float[][] dots = {
                {0.11f, 0.46f, 2.2f}, {0.22f, 0.26f, 1.8f}, {0.35f, 0.22f, 2.0f},
                {0.48f, 0.72f, 2.0f}, {0.61f, 0.68f, 1.8f}, {0.72f, 0.24f, 2.2f},
                {0.26f, 0.72f, 1.6f}, {0.64f, 0.28f, 1.6f}
        };
        for (float[] d : dots) {
            canvas.drawCircle(w * d[0], h * d[1], d[2] * dp, fillPaint);
        }

        // 3. Five floating tilted file chips in Filey's curated flagship palette
        int[] chipColors = {
                getContext().getColor(R.color.kosh_mauve),
                getContext().getColor(R.color.kosh_slate),
                getContext().getColor(R.color.kosh_brick),
                getContext().getColor(R.color.kosh_brass),
                getContext().getColor(R.color.kosh_sage)
        };
        float[][] chips = {
                {0.17f, 0.50f, -24f, 24f},
                {0.28f, 0.63f, 28f, 22f},
                {0.42f, 0.42f, -14f, 25f},
                {0.56f, 0.43f, 18f, 24f},
                {0.70f, 0.62f, -18f, 24f}
        };
        for (int i = 0; i < chips.length; i++) {
            float cx = w * chips[i][0];
            float cy = h * chips[i][1];
            float rot = chips[i][2];
            float sz = chips[i][3] * dp;
            canvas.save();
            canvas.translate(cx, cy);
            canvas.rotate(rot);

            fillPaint.setColor(chipColors[i]);
            rect.set(-sz * 0.5f, -sz * 0.5f, sz * 0.5f, sz * 0.5f);
            canvas.drawRoundRect(rect, 6f * dp, 6f * dp, fillPaint);

            // Inner minimal glyph strokes
            strokePaint.setColor(bgCard);
            strokePaint.setStrokeWidth(1.8f * dp);
            float r = sz * 0.24f;
            if (i % 2 == 0) {
                canvas.drawLine(-r, -r * 0.4f, r, -r * 0.4f, strokePaint);
                canvas.drawLine(-r, r * 0.35f, r * 0.6f, r * 0.35f, strokePaint);
            } else {
                canvas.drawCircle(0, 0, r * 0.7f, strokePaint);
            }
            canvas.restore();
        }

        // 4. Sweeping Broom + Dustpan on right in Filey's live accent
        float bx = w * 0.85f;
        float by = h * 0.56f;
        canvas.save();
        canvas.translate(bx, by);
        canvas.rotate(18f);

        // Dustpan subtle backdrop
        fillPaint.setColor((textSecondary & 0x00FFFFFF) | 0x38000000);
        rect.set(-6f * dp, -6f * dp, 24f * dp, 22f * dp);
        canvas.drawRoundRect(rect, 5f * dp, 5f * dp, fillPaint);

        // Broom handle
        strokePaint.setColor(getContext().getColor(R.color.kosh_clay));
        strokePaint.setStrokeWidth(3.6f * dp);
        canvas.drawLine(0f, -34f * dp, 0f, -8f * dp, strokePaint);

        // Broom head (live accent)
        fillPaint.setColor(accent);
        Path head = new Path();
        head.moveTo(-11f * dp, -8f * dp);
        head.lineTo(11f * dp, -8f * dp);
        head.lineTo(18f * dp, 14f * dp);
        head.lineTo(-18f * dp, 14f * dp);
        head.close();
        canvas.drawPath(head, fillPaint);

        // Accent band across broom head
        strokePaint.setColor(bgCard);
        strokePaint.setStrokeWidth(2.2f * dp);
        canvas.drawLine(-11f * dp, -1f * dp, 11f * dp, -1f * dp, strokePaint);

        canvas.restore();
    }
}
