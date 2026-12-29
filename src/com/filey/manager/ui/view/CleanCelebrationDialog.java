package com.filey.manager.ui.view;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.WindowInsetsController;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.ThemeHelper;

/**
 * Full-Screen Pure-Java Animated Junk-Cleaned Celebration Dialog:
 * - Animated 0 -> X MB count-up
 * - Pure-Canvas Filey-themed curved wave + multi-ring firework/sparkle burst animation
 * - Live Accent Palette + zero external dependencies
 */
public final class CleanCelebrationDialog {
    private CleanCelebrationDialog() {}

    public static void show(Activity activity, long freedBytes, Runnable onDismiss) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        Dialog dialog = new Dialog(activity, android.R.style.Theme_Material_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(true);

        int bgPrimary = activity.getColor(R.color.bg_primary);
        int textPrimary = activity.getColor(R.color.text_primary);
        int textSecondary = activity.getColor(R.color.text_secondary);
        int accent = AccentPalette.getAccentColor(activity);
        int onAccent = AccentPalette.getOnAccentColor(activity);

        FrameLayout root = new FrameLayout(activity);
        root.setBackgroundColor(bgPrimary);

        // Animated pure-Canvas background wave + sparkles/fireworks
        CelebrationCanvasView canvasView = new CelebrationCanvasView(activity, accent);
        root.addView(canvasView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Top-left 48dp circular theme-aware close button (crisp in both Light & Dark themes)
        ImageView btnClose = new ImageView(activity);
        GradientDrawable closeBg = new GradientDrawable();
        closeBg.setShape(GradientDrawable.OVAL);
        closeBg.setColor(activity.getColor(R.color.fy_card));
        closeBg.setStroke(ThemeHelper.dp(activity, 1), activity.getColor(R.color.surface_rim));
        btnClose.setBackground(closeBg);
        int cPad = ThemeHelper.dp(activity, 13);
        btnClose.setPadding(cPad, cPad, cPad, cPad);
        btnClose.setImageResource(R.drawable.ic_fl_close);
        btnClose.setColorFilter(textPrimary);
        ThemeHelper.applyPressScale(btnClose);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ThemeHelper.dp(activity, 48), ThemeHelper.dp(activity, 48), Gravity.TOP | Gravity.START);
        clp.leftMargin = ThemeHelper.dp(activity, 20);
        clp.topMargin = ThemeHelper.dp(activity, 16);
        root.addView(btnClose, clp);

        // Center hero content (sparkle emblem + animated size + subtitle)
        LinearLayout center = new LinearLayout(activity);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER_HORIZONTAL);
        int padH = ThemeHelper.dp(activity, 28);
        center.setPadding(padH, 0, padH, ThemeHelper.dp(activity, 64));

        // HTML 108dp 38dp-radius #00504E Dual-Tone Squircle Emblem
        FrameLayout emblem = new FrameLayout(activity);
        GradientDrawable embBg = new GradientDrawable();
        embBg.setCornerRadius(ThemeHelper.dp(activity, 38));
        embBg.setColor(com.filey.manager.util.AccentPalette.getHeroContainer(activity));
        emblem.setBackground(embBg);

        ImageView ivSpark = new ImageView(activity);
        ivSpark.setImageResource(R.drawable.ic_fl_clean);
        emblem.addView(ivSpark, new FrameLayout.LayoutParams(
                ThemeHelper.dp(activity, 48), ThemeHelper.dp(activity, 48), Gravity.CENTER));
        center.addView(emblem, new LinearLayout.LayoutParams(
                ThemeHelper.dp(activity, 108), ThemeHelper.dp(activity, 108)));

        TextView tvAmount = new TextView(activity);
        tvAmount.setText(freedBytes > 0L ? "0 B" : "All clean");
        tvAmount.setTextColor(textPrimary);
        tvAmount.setTextSize(46f);
        tvAmount.setFontFeatureSettings("tnum");
        tvAmount.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvAmount.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = ThemeHelper.dp(activity, 24);
        center.addView(tvAmount, alp);

        TextView tvSub = new TextView(activity);
        tvSub.setText("Junk files cleaned");
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(14.5f);
        tvSub.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvSub.setGravity(Gravity.CENTER);
        GradientDrawable subBg = new GradientDrawable();
        subBg.setColor(activity.getColor(R.color.fy_pill));
        subBg.setCornerRadius(ThemeHelper.dp(activity, 18));
        tvSub.setBackground(subBg);
        tvSub.setPadding(ThemeHelper.dp(activity, 16), ThemeHelper.dp(activity, 8),
                ThemeHelper.dp(activity, 16), ThemeHelper.dp(activity, 8));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = ThemeHelper.dp(activity, 12);
        center.addView(tvSub, slp);

        root.addView(center, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Bottom 56dp Expressive Done Pill synced to active AccentPalette / Wallpaper theme
        LinearLayout btnDone = new LinearLayout(activity);
        btnDone.setOrientation(LinearLayout.HORIZONTAL);
        btnDone.setGravity(Gravity.CENTER);
        GradientDrawable doneBg = new GradientDrawable();
        doneBg.setColor(accent);
        doneBg.setCornerRadius(ThemeHelper.dp(activity, 28));
        btnDone.setBackground(doneBg);
        int doneFg = onAccent;
        ImageView ivDone = new ImageView(activity);
        ivDone.setImageResource(R.drawable.ic_fl_check);
        ivDone.setColorFilter(doneFg);
        LinearLayout.LayoutParams diLp = new LinearLayout.LayoutParams(
                ThemeHelper.dp(activity, 20), ThemeHelper.dp(activity, 20));
        diLp.rightMargin = ThemeHelper.dp(activity, 8);
        btnDone.addView(ivDone, diLp);

        TextView tvDone = new TextView(activity);
        tvDone.setText("Done");
        tvDone.setTextColor(doneFg);
        tvDone.setTextSize(15.5f);
        tvDone.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnDone.addView(tvDone);
        ThemeHelper.applyPressScale(btnDone);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(activity, 56), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dlp.leftMargin = ThemeHelper.dp(activity, 24);
        dlp.rightMargin = ThemeHelper.dp(activity, 24);
        dlp.bottomMargin = ThemeHelper.dp(activity, 38);
        root.addView(btnDone, dlp);

        dialog.setContentView(root);

        boolean night = ThemeHelper.isNightActive(activity);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setWindowAnimations(0);
            w.setBackgroundDrawable(new ColorDrawable(bgPrimary));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(bgPrimary);
            w.setNavigationBarColor(activity.getColor(R.color.bg_surface));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                w.setAttributes(lp);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                w.setDecorFitsSystemWindows(true);
                WindowInsetsController wic = w.getInsetsController();
                if (wic != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    wic.setSystemBarsAppearance(night ? 0 : mask, mask);
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !night) {
                int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
                w.getDecorView().setSystemUiVisibility(flags);
            }
        }

        // Count-up animator (0 -> freedBytes)
        final ValueAnimator countAnim;
        if (freedBytes > 0L) {
            countAnim = ValueAnimator.ofFloat(0f, 1f);
            countAnim.setDuration(850L);
            countAnim.setInterpolator(new DecelerateInterpolator(2.2f));
            countAnim.addUpdateListener(va -> {
                float frac = (float) va.getAnimatedValue();
                long cur = Math.round(freedBytes * frac);
                tvAmount.setText(FormatUtils.formatSize(cur));
            });
        } else {
            countAnim = null;
        }

        View.OnClickListener closeAction = v -> dialog.dismiss();
        btnClose.setOnClickListener(closeAction);
        btnDone.setOnClickListener(closeAction);

        dialog.setOnDismissListener(d -> {
            if (countAnim != null) countAnim.cancel();
            canvasView.stopAnim();
            if (onDismiss != null) onDismiss.run();
        });

        // Entry polish
        emblem.setScaleX(0.4f);
        emblem.setScaleY(0.4f);
        emblem.setAlpha(0f);
        tvAmount.setAlpha(0f);
        tvAmount.setTranslationY(ThemeHelper.dp(activity, 14));
        tvSub.setAlpha(0f);
        btnDone.setAlpha(0f);
        btnDone.setTranslationY(ThemeHelper.dp(activity, 18));

        root.setAlpha(0f);
        dialog.show();
        root.animate().alpha(1f).setDuration(240L).start();
        canvasView.startAnim();
        if (countAnim != null) countAnim.start();

        emblem.animate().scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(420L)
                .setInterpolator(new OvershootInterpolator(1.8f))
                .start();
        tvAmount.animate().alpha(1f).translationY(0f)
                .setDuration(320L).setStartDelay(80L)
                .setInterpolator(new DecelerateInterpolator(2f))
                .start();
        tvSub.animate().alpha(1f)
                .setDuration(300L).setStartDelay(180L)
                .start();
        btnDone.animate().alpha(1f).translationY(0f)
                .setDuration(340L).setStartDelay(260L)
                .setInterpolator(new DecelerateInterpolator(2f))
                .start();
    }

    /**
     * Pure-Canvas celebration wave + expanding firework bursts + floating sparkles.
     */
    private static final class CelebrationCanvasView extends View {
        private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path wavePath = new Path();
        private final Path rimPath = new Path();
        private final Path starPath = new Path();
        private LinearGradient cachedWaveShader;
        private int cachedWaveW = -1, cachedWaveH = -1;

        private final int accent;
        private final int surfaceColor;
        private final int[] palette;
        private float burstT = 0f;
        private float twinklePhase = 0f;
        private ValueAnimator burstAnim;
        private ValueAnimator twinkleAnim;

        // Normalized burst centers (xFrac, yFrac, delay)
        private static final float[][] BURSTS = {
                {0.20f, 0.24f, 0.00f},
                {0.82f, 0.22f, 0.14f},
                {0.16f, 0.62f, 0.24f},
                {0.85f, 0.58f, 0.10f},
                {0.50f, 0.16f, 0.20f}
        };

        // Ambient floating sparkle stars (xFrac, yFrac, radiusDp, colorIdx, phaseOffset)
        private static final float[][] STARS = {
                {0.12f, 0.36f, 4.2f, 0, 0.0f},
                {0.28f, 0.14f, 3.4f, 1, 1.1f},
                {0.72f, 0.15f, 4.0f, 2, 2.3f},
                {0.89f, 0.38f, 3.6f, 3, 0.7f},
                {0.24f, 0.72f, 3.8f, 4, 1.9f},
                {0.76f, 0.70f, 4.2f, 0, 2.8f},
                {0.38f, 0.26f, 2.8f, 2, 3.4f},
                {0.64f, 0.28f, 3.0f, 1, 4.2f}
        };

        CelebrationCanvasView(Context ctx, int accent) {
            super(ctx);
            this.accent = accent;
            this.surfaceColor = ctx.getColor(R.color.bg_surface);
            this.palette = new int[]{
                    accent,
                    ctx.getColor(R.color.kosh_brass),
                    ctx.getColor(R.color.kosh_sage),
                    ctx.getColor(R.color.kosh_slate),
                    ctx.getColor(R.color.kosh_mauve)
            };
            wavePaint.setStyle(Paint.Style.FILL);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(ThemeHelper.dp(ctx, 2f));
            sparkPaint.setStrokeCap(Paint.Cap.ROUND);
        }

        void startAnim() {
            stopAnim();
            burstAnim = ValueAnimator.ofFloat(0f, 1f);
            burstAnim.setDuration(1300L);
            burstAnim.setInterpolator(new DecelerateInterpolator(1.8f));
            burstAnim.addUpdateListener(va -> {
                burstT = (float) va.getAnimatedValue();
                invalidate();
            });
            burstAnim.start();

            twinkleAnim = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2.0));
            twinkleAnim.setDuration(3200L);
            twinkleAnim.setRepeatCount(ValueAnimator.INFINITE);
            twinkleAnim.setInterpolator(new LinearInterpolator());
            twinkleAnim.addUpdateListener(va -> {
                twinklePhase = (float) va.getAnimatedValue();
                invalidate();
            });
            twinkleAnim.start();
        }

        void stopAnim() {
            if (burstAnim != null) {
                burstAnim.cancel();
                burstAnim = null;
            }
            if (twinkleAnim != null) {
                twinkleAnim.cancel();
                twinkleAnim = null;
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float dp = getResources().getDisplayMetrics().density;

            // 1. Soft bottom curved Filey hill wave
            float waveTop = h * 0.78f;
            wavePath.reset();
            wavePath.moveTo(0, waveTop + 18f * dp);
            wavePath.cubicTo(w * 0.28f, waveTop - 32f * dp,
                    w * 0.68f, waveTop + 34f * dp,
                    w, waveTop - 10f * dp);
            wavePath.lineTo(w, h);
            wavePath.lineTo(0, h);
            wavePath.close();

            if (cachedWaveShader == null || cachedWaveW != w || cachedWaveH != h) {
                cachedWaveW = (int) w;
                cachedWaveH = (int) h;
                cachedWaveShader = new LinearGradient(
                        0, waveTop - 24f * dp, 0, h,
                        (accent & 0x00FFFFFF) | 0x24000000,
                        surfaceColor,
                        Shader.TileMode.CLAMP);
            }
            wavePaint.setShader(cachedWaveShader);
            canvas.drawPath(wavePath, wavePaint);

            rimPath.reset();
            rimPath.moveTo(0, waveTop + 18f * dp);
            rimPath.cubicTo(w * 0.28f, waveTop - 32f * dp,
                    w * 0.68f, waveTop + 34f * dp,
                    w, waveTop - 10f * dp);
            rimPaint.setColor((accent & 0x00FFFFFF) | 0x55000000);
            canvas.drawPath(rimPath, rimPaint);

            // 2. Expanding firework bursts
            sparkPaint.setStyle(Paint.Style.STROKE);
            sparkPaint.setStrokeWidth(2.4f * dp);
            for (int b = 0; b < BURSTS.length; b++) {
                float cx = w * BURSTS[b][0];
                float cy = h * BURSTS[b][1];
                float localT = Math.max(0f, Math.min(1f, (burstT - BURSTS[b][2]) / (1f - BURSTS[b][2])));
                if (localT <= 0f) continue;

                float maxR = 38f * dp;
                float rInner = maxR * (0.28f + 0.56f * localT);
                float rOuter = maxR * (0.48f + 0.52f * localT);
                int alpha = Math.round(230f * (1f - localT * 0.78f));
                int baseColor = palette[b % palette.length];
                sparkPaint.setColor((baseColor & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24));

                int rays = 10;
                for (int r = 0; r < rays; r++) {
                    double ang = (Math.PI * 2.0 * r / rays) + b * 0.35;
                    float cos = (float) Math.cos(ang);
                    float sin = (float) Math.sin(ang);
                    canvas.drawLine(cx + cos * rInner, cy + sin * rInner,
                            cx + cos * rOuter, cy + sin * rOuter, sparkPaint);
                }
            }

            // 3. Ambient twinkling 4-point sparkles & dots
            sparkPaint.setStyle(Paint.Style.FILL);
            for (float[] s : STARS) {
                float sx = w * s[0];
                float sy = h * s[1];
                float rad = s[2] * dp;
                int col = palette[((int) s[3]) % palette.length];
                float pulse = 0.55f + 0.45f * (float) Math.sin(twinklePhase + s[4]);
                int alpha = Math.round(215f * pulse);
                sparkPaint.setColor((col & 0x00FFFFFF) | (alpha << 24));

                float scaled = rad * (0.75f + 0.35f * pulse);
                starPath.rewind();
                starPath.moveTo(sx, sy - scaled * 1.4f);
                starPath.quadTo(sx, sy, sx + scaled * 1.4f, sy);
                starPath.quadTo(sx, sy, sx, sy + scaled * 1.4f);
                starPath.quadTo(sx, sy, sx - scaled * 1.4f, sy);
                starPath.quadTo(sx, sy, sx, sy - scaled * 1.4f);
                starPath.close();
                canvas.drawPath(starPath, sparkPaint);
            }
        }
    }
}
