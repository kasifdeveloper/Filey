package com.filey.manager.ui.view;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.ThemeHelper;

import java.util.Random;

/**
 * Flagship 60fps Animated Rocket Launcher Junk Cleaner (100% Pure Java Canvas):
 * - Sleek vector rocket with accent nosecone, metallic body shading, glowing porthole,
 *   swept side fins, multi-layer animated exhaust flame, thrust particles & speed streaks
 * - Live freed MB counter + current junk file label during real CleanEngine cleaning
 * - Dramatic rocket liftoff blast-off animation transitioning straight into CleanCelebrationDialog
 */
public final class JunkRocketCleanDialog {
    private static final long MIN_IGNITION_MS = 1050L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Activity activity;
    private final Dialog dialog;
    private final RocketCanvasView rocketView;
    private final TextView tvFreed;
    private final TextView tvStatus;
    private final TextView tvCurrent;
    private final long shownAtMs;
    private volatile boolean finishing = false;
    private volatile boolean dismissed = false;

    private JunkRocketCleanDialog(Activity activity, long estimatedBytes) {
        this.activity = activity;
        this.shownAtMs = System.currentTimeMillis();
        this.dialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);

        int bgColor = activity.getColor(R.color.bg_primary);
        int accent = AccentPalette.getAccentColor(activity);

        FrameLayout root = new FrameLayout(activity);
        root.setBackgroundColor(bgColor);

        rocketView = new RocketCanvasView(activity, accent);
        root.addView(rocketView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout bottomInfo = new LinearLayout(activity);
        bottomInfo.setOrientation(LinearLayout.VERTICAL);
        bottomInfo.setGravity(Gravity.CENTER_HORIZONTAL);
        int hPad = ThemeHelper.dp(activity, 28);
        bottomInfo.setPadding(hPad, 0, hPad, ThemeHelper.dp(activity, 64));

        tvFreed = new TextView(activity);
        tvFreed.setText(estimatedBytes > 0L ? "0 B" : "Cleaning…");
        tvFreed.setTextColor(activity.getColor(R.color.text_primary));
        tvFreed.setTextSize(34f);
        tvFreed.setTypeface(Typeface.DEFAULT_BOLD);
        tvFreed.setGravity(Gravity.CENTER);
        bottomInfo.addView(tvFreed);

        tvStatus = new TextView(activity);
        tvStatus.setText("Cleaning junk files…");
        tvStatus.setTextColor(accent);
        tvStatus.setTextSize(15f);
        tvStatus.setTypeface(Typeface.DEFAULT_BOLD);
        tvStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = ThemeHelper.dp(activity, 6);
        bottomInfo.addView(tvStatus, stLp);

        tvCurrent = new TextView(activity);
        tvCurrent.setText("Cleaning…");
        tvCurrent.setTextColor(activity.getColor(R.color.text_secondary));
        tvCurrent.setTextSize(12.5f);
        tvCurrent.setSingleLine(true);
        tvCurrent.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        tvCurrent.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = ThemeHelper.dp(activity, 6);
        bottomInfo.addView(tvCurrent, cLp);

        root.addView(bottomInfo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(bgColor));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(bgColor);
            w.setNavigationBarColor(bgColor);
        }
    }

    public static JunkRocketCleanDialog show(Activity activity, long estimatedBytes) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return null;
        JunkRocketCleanDialog d = new JunkRocketCleanDialog(activity, estimatedBytes);
        try {
            d.dialog.show();
            d.rocketView.startEngineLoop();
        } catch (Throwable ignored) {
            d.dismissed = true;
        }
        return d;
    }

    public void onProgress(int done, int total, long freedBytes, String currentName) {
        if (dismissed || finishing) return;
        final float frac = total > 0 ? Math.min(1f, (float) done / (float) total) : 0.5f;
        MAIN.post(() -> {
            if (dismissed || finishing || activity.isFinishing() || activity.isDestroyed()) return;
            tvFreed.setText(FormatUtils.formatSize(freedBytes));
            if (currentName != null && !currentName.isEmpty()) {
                tvCurrent.setText(currentName);
            }
            rocketView.setThrustPower(0.35f + frac * 0.65f);
        });
    }

    public void launchAndDismiss(long finalFreedBytes, Runnable onDone) {
        if (dismissed || finishing) return;
        finishing = true;
        long elapsed = System.currentTimeMillis() - shownAtMs;
        long delay = Math.max(0L, MIN_IGNITION_MS - elapsed);

        MAIN.postDelayed(() -> {
            if (dismissed || activity.isFinishing() || activity.isDestroyed()) {
                if (onDone != null) onDone.run();
                return;
            }
            tvFreed.setText(FormatUtils.formatSize(finalFreedBytes));
            tvStatus.setText("Blast off!");
            tvCurrent.setText("All junk cleared");
            rocketView.triggerLiftoff(() -> {
                dismissSafely();
                if (onDone != null) onDone.run();
            });
        }, delay);
    }

    public void dismissSafely() {
        if (dismissed) return;
        dismissed = true;
        MAIN.post(() -> {
            rocketView.stopAll();
            try {
                if (dialog.isShowing() && !activity.isFinishing() && !activity.isDestroyed()) {
                    dialog.dismiss();
                }
            } catch (Throwable ignored) {}
        });
    }

    /** Custom 60fps Canvas Rocket Launcher with particles, speed streaks, glowing thrust & liftoff. */
    private static final class RocketCanvasView extends View {
        private static final int STAR_COUNT = 36;
        private static final int PARTICLE_COUNT = 28;

        private final int accentColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path bodyPath = new Path();
        private final Path leftFinPath = new Path();
        private final Path rightFinPath = new Path();
        private final Path flameOuterPath = new Path();
        private final Path flameInnerPath = new Path();
        private final RectF ovalRect = new RectF();

        private final float[] starX = new float[STAR_COUNT];
        private final float[] starY = new float[STAR_COUNT];
        private final float[] starR = new float[STAR_COUNT];
        private final float[] starSpd = new float[STAR_COUNT];

        private final float[] pX = new float[PARTICLE_COUNT];
        private final float[] pY = new float[PARTICLE_COUNT];
        private final float[] pVx = new float[PARTICLE_COUNT];
        private final float[] pVy = new float[PARTICLE_COUNT];
        private final float[] pLife = new float[PARTICLE_COUNT];
        private final float[] pSize = new float[PARTICLE_COUNT];

        private final Random rng = new Random(4910L);
        private ValueAnimator loopAnim;
        private ValueAnimator liftoffAnim;
        private float phase = 0f;
        private float thrust = 0.55f;
        private float liftoffFrac = 0f; // 0 = pad ignition, 1 = launched off-screen
        private boolean starsInit = false;

        RocketCanvasView(Context ctx, int accentColor) {
            super(ctx);
            this.accentColor = accentColor;
            for (int i = 0; i < PARTICLE_COUNT; i++) {
                pLife[i] = rng.nextFloat();
                pSize[i] = 4f + rng.nextFloat() * 8f;
            }
        }

        void setThrustPower(float t) {
            this.thrust = Math.max(0.35f, Math.min(1.0f, t));
        }

        void startEngineLoop() {
            if (loopAnim != null) loopAnim.cancel();
            loopAnim = ValueAnimator.ofFloat(0f, 1000f);
            loopAnim.setDuration(16000L);
            loopAnim.setRepeatCount(ValueAnimator.INFINITE);
            loopAnim.setInterpolator(new LinearInterpolator());
            loopAnim.addUpdateListener(a -> {
                phase = (float) a.getAnimatedValue();
                stepPhysics();
                invalidate();
            });
            loopAnim.start();
        }

        void triggerLiftoff(Runnable onComplete) {
            if (liftoffAnim != null) liftoffAnim.cancel();
            liftoffAnim = ValueAnimator.ofFloat(0f, 1f);
            liftoffAnim.setDuration(540L);
            liftoffAnim.setInterpolator(new AccelerateInterpolator(2.1f));
            liftoffAnim.addUpdateListener(a -> {
                liftoffFrac = (float) a.getAnimatedValue();
                thrust = 1.0f + liftoffFrac * 0.6f;
                invalidate();
            });
            liftoffAnim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    stopAll();
                    if (onComplete != null) onComplete.run();
                }
            });
            liftoffAnim.start();
        }

        void stopAll() {
            if (loopAnim != null) {
                loopAnim.cancel();
                loopAnim = null;
            }
            if (liftoffAnim != null) {
                liftoffAnim.cancel();
                liftoffAnim = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            stopAll();
            super.onDetachedFromWindow();
        }

        private void ensureStars(int w, int h) {
            if (starsInit || w <= 0 || h <= 0) return;
            starsInit = true;
            for (int i = 0; i < STAR_COUNT; i++) {
                starX[i] = rng.nextFloat() * w;
                starY[i] = rng.nextFloat() * h;
                starR[i] = 1.2f + rng.nextFloat() * 2.4f;
                starSpd[i] = 2.5f + rng.nextFloat() * 7.5f;
            }
        }

        private void stepPhysics() {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            ensureStars(w, h);
            float dp = getResources().getDisplayMetrics().density;
            float speedMult = 1f + thrust * 1.4f + liftoffFrac * 4.5f;
            for (int i = 0; i < STAR_COUNT; i++) {
                starY[i] += starSpd[i] * speedMult * 0.45f * dp;
                if (starY[i] > h + 20f) {
                    starY[i] = -10f;
                    starX[i] = rng.nextFloat() * w;
                }
            }
            float baseX = w * 0.5f;
            float baseY = getRocketCenterY(h) + 64f * dp;
            for (int i = 0; i < PARTICLE_COUNT; i++) {
                pLife[i] -= 0.042f;
                if (pLife[i] <= 0f) {
                    pLife[i] = 0.7f + rng.nextFloat() * 0.3f;
                    pX[i] = baseX + (rng.nextFloat() - 0.5f) * 20f * dp;
                    pY[i] = baseY;
                    pVx[i] = (rng.nextFloat() - 0.5f) * 3.8f * dp;
                    pVy[i] = (4.5f + rng.nextFloat() * 6.5f) * dp * (0.8f + thrust * 0.5f);
                    pSize[i] = (3.5f + rng.nextFloat() * 6.5f) * dp;
                } else {
                    pX[i] += pVx[i];
                    pY[i] += pVy[i];
                }
            }
        }

        private float getRocketCenterY(int h) {
            float restY = h * 0.42f;
            float travel = h * 0.85f;
            return restY - (liftoffFrac * travel);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            ensureStars(w, h);
            float dp = getResources().getDisplayMetrics().density;

            // 1. Stars & speed streaks
            for (int i = 0; i < STAR_COUNT; i++) {
                int alpha = (int) (55 + (i % 5) * 24);
                paint.setShader(null);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.argb(alpha, 255, 255, 255));
                if (liftoffFrac > 0.08f || thrust > 0.75f) {
                    float streakLen = (6f + liftoffFrac * 28f) * dp;
                    paint.setStrokeWidth(starR[i] * 0.8f);
                    paint.setStyle(Paint.Style.STROKE);
                    canvas.drawLine(starX[i], starY[i], starX[i], starY[i] + streakLen, paint);
                } else {
                    canvas.drawCircle(starX[i], starY[i], starR[i] * dp * 0.6f, paint);
                }
            }

            // 2. Launchpad radial glow ring (fades out as rocket lifts off)
            float cx = w * 0.5f;
            float padY = h * 0.57f;
            float padAlpha = Math.max(0f, 1f - liftoffFrac * 1.8f);
            if (padAlpha > 0.01f) {
                float glowR = (88f + (float) Math.sin(phase * 14f) * 8f) * dp;
                paint.setStyle(Paint.Style.FILL);
                paint.setShader(new RadialGradient(
                        cx, padY, glowR,
                        Color.argb((int) (95 * padAlpha), Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, padY, glowR, paint);
                paint.setShader(null);

                // Sleek concentric launchpad ellipse
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2f * dp);
                paint.setColor(Color.argb((int) (90 * padAlpha), Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)));
                ovalRect.set(cx - 58f * dp, padY - 12f * dp, cx + 58f * dp, padY + 12f * dp);
                canvas.drawOval(ovalRect, paint);
            }

            // 3. Exhaust thrust particles
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < PARTICLE_COUNT; i++) {
                float life = Math.max(0f, pLife[i]);
                if (life <= 0.02f) continue;
                int a = (int) (life * 190);
                if (life > 0.55f) {
                    paint.setColor(Color.argb(a, 255, 214, 102));
                } else if (life > 0.28f) {
                    paint.setColor(Color.argb(a, 255, 138, 61));
                } else {
                    paint.setColor(Color.argb((int) (a * 0.65f), 200, 200, 210));
                }
                canvas.drawCircle(pX[i], pY[i], pSize[i] * (0.4f + life * 0.6f), paint);
            }

            // 4. Rocket vibration during ignition (smooths out on liftoff)
            float jitterScale = (1f - liftoffFrac) * thrust;
            float jx = (float) Math.sin(phase * 95f) * 2.1f * dp * jitterScale;
            float jy = (float) Math.cos(phase * 120f) * 1.4f * dp * jitterScale;
            float rCx = cx + jx;
            float rCy = getRocketCenterY(h) + jy;

            canvas.save();
            canvas.translate(rCx, rCy);

            // 5. Animated multi-layered exhaust flame
            float flicker = 0.86f + 0.28f * (float) Math.sin(phase * 140f);
            float flameLen = (48f + thrust * 38f + liftoffFrac * 68f) * dp * flicker;
            float flameW = (17f + thrust * 5f) * dp;
            float nozzleY = 56f * dp;

            flameOuterPath.reset();
            flameOuterPath.moveTo(-flameW, nozzleY);
            flameOuterPath.quadTo(-flameW * 0.9f, nozzleY + flameLen * 0.55f, 0f, nozzleY + flameLen);
            flameOuterPath.quadTo(flameW * 0.9f, nozzleY + flameLen * 0.55f, flameW, nozzleY);
            flameOuterPath.close();
            paint.setShader(new LinearGradient(
                    0f, nozzleY, 0f, nozzleY + flameLen,
                    new int[]{Color.parseColor("#FFB74D"), Color.parseColor("#FF7043"), Color.TRANSPARENT},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawPath(flameOuterPath, paint);

            float innerLen = flameLen * 0.62f;
            float innerW = flameW * 0.52f;
            flameInnerPath.reset();
            flameInnerPath.moveTo(-innerW, nozzleY);
            flameInnerPath.quadTo(-innerW * 0.7f, nozzleY + innerLen * 0.55f, 0f, nozzleY + innerLen);
            flameInnerPath.quadTo(innerW * 0.7f, nozzleY + innerLen * 0.55f, innerW, nozzleY);
            flameInnerPath.close();
            paint.setShader(new LinearGradient(
                    0f, nozzleY, 0f, nozzleY + innerLen,
                    Color.WHITE, Color.parseColor("#FFE082"),
                    Shader.TileMode.CLAMP));
            canvas.drawPath(flameInnerPath, paint);
            paint.setShader(null);

            // 6. Swept Side Fins (accent colored)
            leftFinPath.reset();
            leftFinPath.moveTo(-25f * dp, 18f * dp);
            leftFinPath.quadTo(-48f * dp, 34f * dp, -46f * dp, 62f * dp);
            leftFinPath.lineTo(-22f * dp, 48f * dp);
            leftFinPath.close();

            rightFinPath.reset();
            rightFinPath.moveTo(25f * dp, 18f * dp);
            rightFinPath.quadTo(48f * dp, 34f * dp, 46f * dp, 62f * dp);
            rightFinPath.lineTo(22f * dp, 48f * dp);
            rightFinPath.close();

            paint.setColor(accentColor);
            canvas.drawPath(leftFinPath, paint);
            canvas.drawPath(rightFinPath, paint);

            // 7. Engine Nozzle
            paint.setColor(Color.parseColor("#455A64"));
            ovalRect.set(-15f * dp, 46f * dp, 15f * dp, 58f * dp);
            canvas.drawRoundRect(ovalRect, 4f * dp, 4f * dp, paint);

            // 8. Sleek Metallic Fuselage
            bodyPath.reset();
            bodyPath.moveTo(0f, -68f * dp);
            bodyPath.cubicTo(24f * dp, -42f * dp, 30f * dp, 8f * dp, 21f * dp, 48f * dp);
            bodyPath.lineTo(-21f * dp, 48f * dp);
            bodyPath.cubicTo(-30f * dp, 8f * dp, -24f * dp, -42f * dp, 0f, -68f * dp);
            bodyPath.close();
            paint.setShader(new LinearGradient(
                    -26f * dp, 0f, 26f * dp, 0f,
                    new int[]{Color.parseColor("#F5F7FA"), Color.parseColor("#FFFFFF"), Color.parseColor("#CFD8DC")},
                    new float[]{0f, 0.38f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawPath(bodyPath, paint);
            paint.setShader(null);

            // 9. Accent Nosecone Cap (clipped cleanly to fuselage)
            canvas.save();
            canvas.clipPath(bodyPath);
            paint.setColor(accentColor);
            canvas.drawRect(-32f * dp, -72f * dp, 32f * dp, -34f * dp, paint);
            // Bottom accent stripe
            paint.setColor(Color.argb(220, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)));
            canvas.drawRect(-26f * dp, 34f * dp, 26f * dp, 42f * dp, paint);
            canvas.restore();

            // 10. Glowing Porthole Window
            paint.setColor(Color.parseColor("#37474F"));
            canvas.drawCircle(0f, -6f * dp, 13.5f * dp, paint);
            paint.setShader(new RadialGradient(
                    -3f * dp, -9f * dp, 12f * dp,
                    Color.parseColor("#80DEEA"), Color.parseColor("#0277BD"),
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(0f, -6f * dp, 10.2f * dp, paint);
            paint.setShader(null);
            // Specular highlight dot on glass
            paint.setColor(Color.argb(190, 255, 255, 255));
            canvas.drawCircle(-3.5f * dp, -9.5f * dp, 3f * dp, paint);

            // 11. Center Stabilizer Fin
            paint.setColor(accentColor);
            ovalRect.set(-2.5f * dp, 22f * dp, 2.5f * dp, 56f * dp);
            canvas.drawRoundRect(ovalRect, 2.5f * dp, 2.5f * dp, paint);

            canvas.restore();
        }
    }
}
