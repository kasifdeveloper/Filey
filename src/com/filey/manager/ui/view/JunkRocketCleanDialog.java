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
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.ThemeHelper;

import java.util.Random;

/**
 * Flagship 60fps Material 3 Expressive Rocket Junk Cleaner (100% Pure Java Canvas):
 * - Theme-synced aerodynamic aerospace rocket with ceramic metallic fuselage, beveled accent fins,
 *   tinted glass viewport, orbital precision halo, smooth plasma exhaust & micro-vapor particles
 * - Authentic Material 3 straight 6dp LinearProgressIndicator (4dp gap + trailing 4dp stop dot)
 * - Fluid anticipation-dip + smooth liftoff transition into CleanCelebrationDialog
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
    private final M3ExpressiveProgressView progressBar;
    private final LinearLayout bottomCard;
    private final long shownAtMs;
    private volatile boolean finishing = false;
    private volatile boolean dismissed = false;

    private JunkRocketCleanDialog(Activity activity, long estimatedBytes) {
        this.activity = activity;
        this.shownAtMs = System.currentTimeMillis();
        this.dialog = new Dialog(activity, android.R.style.Theme_Material_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);

        boolean night = ThemeHelper.isNightActive(activity);
        int bgColor = activity.getColor(R.color.bg_primary);
        int accent = AccentPalette.getAccentColor(activity);

        FrameLayout root = new FrameLayout(activity);
        root.setBackgroundColor(bgColor);

        rocketView = new RocketCanvasView(activity, accent, night);
        root.addView(rocketView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // M3 Expressive Floating Telemetry Card
        bottomCard = new LinearLayout(activity);
        bottomCard.setOrientation(LinearLayout.VERTICAL);
        bottomCard.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(activity.getColor(R.color.fy_sheet));
        cardBg.setCornerRadius(ThemeHelper.dp(activity, 34));
        cardBg.setStroke(ThemeHelper.dp(activity, 1), activity.getColor(R.color.surface_rim));
        bottomCard.setBackground(cardBg);
        int cPad = ThemeHelper.dp(activity, 22);
        bottomCard.setPadding(cPad, ThemeHelper.dp(activity, 20), cPad, ThemeHelper.dp(activity, 20));

        // Theme-synced tonal status pill
        LinearLayout statusPill = new LinearLayout(activity);
        statusPill.setOrientation(LinearLayout.HORIZONTAL);
        statusPill.setGravity(Gravity.CENTER_VERTICAL);
        int pillBgColor = night ? AccentPalette.getHeroContainer(activity) : AccentPalette.getSoftBg(activity);
        int pillFgColor = night ? AccentPalette.getHeroSubText(activity) : accent;
        GradientDrawable spBg = new GradientDrawable();
        spBg.setColor(pillBgColor);
        spBg.setCornerRadius(ThemeHelper.dp(activity, 20));
        statusPill.setBackground(spBg);
        statusPill.setPadding(ThemeHelper.dp(activity, 12), ThemeHelper.dp(activity, 6),
                ThemeHelper.dp(activity, 14), ThemeHelper.dp(activity, 6));

        ImageView ivClean = new ImageView(activity);
        ivClean.setImageResource(R.drawable.ic_fl_clean);
        ivClean.setColorFilter(pillFgColor);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(
                ThemeHelper.dp(activity, 17), ThemeHelper.dp(activity, 17));
        icLp.rightMargin = ThemeHelper.dp(activity, 7);
        statusPill.addView(ivClean, icLp);

        tvStatus = new TextView(activity);
        tvStatus.setText("Cleaning junk files\u2026");
        tvStatus.setTextColor(pillFgColor);
        tvStatus.setTextSize(13f);
        tvStatus.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        statusPill.addView(tvStatus);
        bottomCard.addView(statusPill, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 42sp Tabular Freed Counter
        tvFreed = new TextView(activity);
        tvFreed.setText(estimatedBytes > 0L ? "0 B" : "Cleaning\u2026");
        tvFreed.setTextColor(activity.getColor(R.color.text_primary));
        tvFreed.setTextSize(42f);
        tvFreed.setFontFeatureSettings("tnum");
        tvFreed.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvFreed.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = ThemeHelper.dp(activity, 12);
        bottomCard.addView(tvFreed, fLp);

        // Authentic Material 3 straight 6dp LinearProgressIndicator (4dp gap + trailing stop dot)
        progressBar = new M3ExpressiveProgressView(activity);
        progressBar.refreshTheme(activity);
        progressBar.setIndeterminate(false);
        progressBar.setProgress(8);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(activity, 10));
        pLp.topMargin = ThemeHelper.dp(activity, 14);
        bottomCard.addView(progressBar, pLp);

        // Current cache item pill
        LinearLayout curPill = new LinearLayout(activity);
        curPill.setOrientation(LinearLayout.HORIZONTAL);
        curPill.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable cpBg = new GradientDrawable();
        cpBg.setColor(activity.getColor(R.color.fy_pill));
        cpBg.setCornerRadius(ThemeHelper.dp(activity, 14));
        curPill.setBackground(cpBg);
        curPill.setPadding(ThemeHelper.dp(activity, 12), ThemeHelper.dp(activity, 8),
                ThemeHelper.dp(activity, 12), ThemeHelper.dp(activity, 8));

        ImageView ivFile = new ImageView(activity);
        ivFile.setImageResource(R.drawable.ic_lu_trash_x);
        ivFile.setColorFilter(activity.getColor(R.color.text_secondary));
        LinearLayout.LayoutParams fiLp = new LinearLayout.LayoutParams(
                ThemeHelper.dp(activity, 14), ThemeHelper.dp(activity, 14));
        fiLp.rightMargin = ThemeHelper.dp(activity, 8);
        curPill.addView(ivFile, fiLp);

        tvCurrent = new TextView(activity);
        tvCurrent.setText("Scanning cache\u2026");
        tvCurrent.setTextColor(activity.getColor(R.color.text_secondary));
        tvCurrent.setTextSize(12.5f);
        tvCurrent.setSingleLine(true);
        tvCurrent.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        curPill.addView(tvCurrent, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = ThemeHelper.dp(activity, 14);
        bottomCard.addView(curPill, cLp);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        int sideM = ThemeHelper.dp(activity, 20);
        cardLp.leftMargin = sideM;
        cardLp.rightMargin = sideM;
        cardLp.bottomMargin = ThemeHelper.dp(activity, 34);
        root.addView(bottomCard, cardLp);

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setWindowAnimations(0);
            w.setBackgroundDrawable(new ColorDrawable(bgColor));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(bgColor);
            w.setNavigationBarColor(bgColor);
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
        final int pct = Math.max(8, Math.min(99, Math.round(frac * 100f)));
        MAIN.post(() -> {
            if (dismissed || finishing || activity.isFinishing() || activity.isDestroyed()) return;
            tvFreed.setText(FormatUtils.formatSize(freedBytes));
            if (currentName != null && !currentName.isEmpty()) {
                tvCurrent.setText(currentName);
            }
            rocketView.setThrustPower(0.35f + frac * 0.65f);
            progressBar.setProgress(pct);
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
            tvStatus.setText("All clean");
            progressBar.setProgress(100);
            tvCurrent.setText("All junk cleared");
            bottomCard.animate()
                    .alpha(0f)
                    .translationY(ThemeHelper.dp(activity, 26))
                    .setDuration(340L)
                    .setStartDelay(120L)
                    .setInterpolator(new DecelerateInterpolator(2f))
                    .start();
            rocketView.triggerLiftoff(() -> {
                if (onDone != null) onDone.run();
                MAIN.postDelayed(this::dismissSafely, 90L);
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

    /**
     * Premium 60fps Aerospace Rocket Canvas:
     * - Theme-aware ambient speed streaks & orbital halo rings (crisp in Light and Dark themes)
     * - Sculpted ceramic-white fuselage with subtle rim lighting, beveled accent delta fins,
     *   dark aerospace glass viewport, volumetric plasma plume & smooth anticipation-dip liftoff.
     */
    private static final class RocketCanvasView extends View {
        private static final int STREAK_COUNT = 26;
        private static final int VAPOR_COUNT = 22;

        private final int accentColor;
        private final int accentDark;
        private final int accentLight;
        private final boolean night;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path bodyPath = new Path();
        private final Path leftFinPath = new Path();
        private final Path rightFinPath = new Path();
        private final Path flameOuterPath = new Path();
        private final Path flameMidPath = new Path();
        private final Path flameCorePath = new Path();
        private final RectF ovalRect = new RectF();

        private RadialGradient ambientGlowShader;
        private LinearGradient flameOuterShader;
        private LinearGradient flameMidShader;
        private LinearGradient flameCoreShader;
        private LinearGradient bodyShader;
        private LinearGradient finDarkShader;
        private LinearGradient glassShader;
        private float cachedShaderDp = -1f;

        private final float[] sx = new float[STREAK_COUNT];
        private final float[] sy = new float[STREAK_COUNT];
        private final float[] sLen = new float[STREAK_COUNT];
        private final float[] sSpd = new float[STREAK_COUNT];

        private final float[] pX = new float[VAPOR_COUNT];
        private final float[] pY = new float[VAPOR_COUNT];
        private final float[] pVx = new float[VAPOR_COUNT];
        private final float[] pVy = new float[VAPOR_COUNT];
        private final float[] pLife = new float[VAPOR_COUNT];
        private final float[] pSize = new float[VAPOR_COUNT];
        private final boolean[] pSpark = new boolean[VAPOR_COUNT];

        private final Random rng = new Random(7321L);
        private ValueAnimator loopAnim;
        private ValueAnimator liftoffAnim;
        private float phase = 0f;
        private float thrust = 0.45f;
        private float liftoffFrac = 0f;
        private boolean streaksInit = false;

        RocketCanvasView(Context ctx, int accentColor, boolean night) {
            super(ctx);
            this.accentColor = accentColor;
            this.night = night;
            this.accentDark = blendColor(accentColor, Color.BLACK, 0.28f);
            this.accentLight = blendColor(accentColor, Color.WHITE, 0.45f);
            for (int i = 0; i < VAPOR_COUNT; i++) {
                pLife[i] = rng.nextFloat();
                pSize[i] = 3f + rng.nextFloat() * 7f;
                pSpark[i] = (i % 3 == 0);
            }
        }

        private static int blendColor(int c1, int c2, float ratio) {
            float inv = 1f - ratio;
            int r = Math.round(Color.red(c1) * inv + Color.red(c2) * ratio);
            int g = Math.round(Color.green(c1) * inv + Color.green(c2) * ratio);
            int b = Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio);
            return Color.rgb(r, g, b);
        }

        private void ensureCachedShaders(float dp) {
            if (cachedShaderDp == dp && bodyShader != null) return;
            cachedShaderDp = dp;

            int glowAlpha = night ? 78 : 48;
            ambientGlowShader = new RadialGradient(
                    0f, 0f, 128f * dp,
                    new int[]{
                            Color.argb(glowAlpha, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                            Color.argb(glowAlpha / 3, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.48f, 1f},
                    Shader.TileMode.CLAMP);

            float nozzleY = 58f * dp;
            int plumeTint = blendColor(accentLight, 0xFFFFB74D, 0.42f);
            flameOuterShader = new LinearGradient(
                    0f, nozzleY, 0f, nozzleY + 135f * dp,
                    new int[]{
                            Color.argb(215, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                            Color.argb(145, Color.red(plumeTint), Color.green(plumeTint), Color.blue(plumeTint)),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.52f, 1f},
                    Shader.TileMode.CLAMP);

            flameMidShader = new LinearGradient(
                    0f, nozzleY, 0f, nozzleY + 92f * dp,
                    new int[]{0xFFFFF8E1, plumeTint, Color.TRANSPARENT},
                    new float[]{0f, 0.58f, 1f},
                    Shader.TileMode.CLAMP);

            flameCoreShader = new LinearGradient(
                    0f, nozzleY, 0f, nozzleY + 56f * dp,
                    Color.WHITE, Color.argb(0, 255, 255, 255),
                    Shader.TileMode.CLAMP);

            bodyShader = new LinearGradient(
                    -24f * dp, 0f, 24f * dp, 0f,
                    new int[]{0xFFE8EEF2, 0xFFFFFFFF, 0xFFF7FAFC, 0xFFD5DFE6},
                    new float[]{0f, 0.30f, 0.62f, 1f},
                    Shader.TileMode.CLAMP);

            finDarkShader = new LinearGradient(
                    -42f * dp, 24f * dp, 42f * dp, 64f * dp,
                    accentColor, accentDark,
                    Shader.TileMode.CLAMP);

            int glassTop = blendColor(accentDark, 0xFF102027, 0.55f);
            int glassBot = blendColor(accentColor, 0xFF0A1418, 0.38f);
            glassShader = new LinearGradient(
                    -8f * dp, -18f * dp, 8f * dp, 2f * dp,
                    glassTop, glassBot,
                    Shader.TileMode.CLAMP);
        }

        void setThrustPower(float t) {
            this.thrust = Math.max(0.35f, Math.min(1.0f, t));
        }

        void startEngineLoop() {
            if (loopAnim != null) loopAnim.cancel();
            loopAnim = ValueAnimator.ofFloat(0f, 1000f);
            loopAnim.setDuration(18000L);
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
            liftoffAnim.setDuration(620L);
            liftoffAnim.setInterpolator(new PathInterpolator(0.45f, 0f, 0.2f, 1f));
            liftoffAnim.addUpdateListener(a -> {
                liftoffFrac = (float) a.getAnimatedValue();
                thrust = 1.0f + liftoffFrac * 0.7f;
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

        private void ensureStreaks(int w, int h) {
            if (streaksInit || w <= 0 || h <= 0) return;
            streaksInit = true;
            for (int i = 0; i < STREAK_COUNT; i++) {
                sx[i] = rng.nextFloat() * w;
                sy[i] = rng.nextFloat() * h;
                sLen[i] = 8f + rng.nextFloat() * 18f;
                sSpd[i] = 2.8f + rng.nextFloat() * 6.4f;
            }
        }

        private void stepPhysics() {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            ensureStreaks(w, h);
            float dp = getResources().getDisplayMetrics().density;
            float speedMult = 0.85f + thrust * 1.35f + liftoffFrac * 5.2f;
            for (int i = 0; i < STREAK_COUNT; i++) {
                sy[i] += sSpd[i] * speedMult * 0.5f * dp;
                if (sy[i] > h + 30f * dp) {
                    sy[i] = -24f * dp;
                    sx[i] = rng.nextFloat() * w;
                }
            }

            float baseX = w * 0.5f;
            float baseY = getRocketCenterY(h, dp) + 64f * dp;
            for (int i = 0; i < VAPOR_COUNT; i++) {
                pLife[i] -= pSpark[i] ? 0.048f : 0.032f;
                if (pLife[i] <= 0f) {
                    pLife[i] = 0.72f + rng.nextFloat() * 0.28f;
                    pX[i] = baseX + (rng.nextFloat() - 0.5f) * 14f * dp;
                    pY[i] = baseY;
                    pVx[i] = (rng.nextFloat() - 0.5f) * (pSpark[i] ? 2.6f : 1.8f) * dp;
                    pVy[i] = (4.2f + rng.nextFloat() * 5.6f) * dp * (0.85f + thrust * 0.45f);
                    pSize[i] = (pSpark[i] ? (1.8f + rng.nextFloat() * 2.2f) : (4.5f + rng.nextFloat() * 8.5f)) * dp;
                } else {
                    pX[i] += pVx[i];
                    pY[i] += pVy[i];
                    if (!pSpark[i]) {
                        pVx[i] *= 0.98f;
                    }
                }
            }
        }

        private float getSpringSurge() {
            // Smooth spring-like upward surge trying to lift off, settling softly back
            float cyc = (phase * 13.5f) % 1.0f;
            if (cyc < 0.36f) {
                float t = cyc / 0.36f;
                return (float) Math.sin(t * Math.PI * 0.5f);
            } else {
                float t = (cyc - 0.36f) / 0.64f;
                float decay = (float) Math.exp(-3.2 * t);
                return (float) (Math.cos(t * Math.PI * 1.15) * decay * 0.5f + 0.5f * (1f - t));
            }
        }

        private float getRocketCenterY(int h, float dp) {
            float restY = h * 0.38f;
            if (liftoffFrac <= 0f) {
                float surge = getSpringSurge();
                float tensionLift = thrust * 9f * dp;
                return restY - tensionLift - (surge * 12f * dp);
            }
            // Brief soft spring crouch then smooth upward launch off-screen
            float dip = (float) Math.sin(Math.min(1f, liftoffFrac * 5.0f) * Math.PI) * 7f * dp * (1f - liftoffFrac);
            float travel = h * 0.92f;
            return restY + dip - (liftoffFrac * travel);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            ensureStreaks(w, h);
            float dp = getResources().getDisplayMetrics().density;
            ensureCachedShaders(dp);

            float cx = w * 0.5f;
            float rCy = getRocketCenterY(h, dp);

            // 1. Minimal atmospheric speed streaks (visible in both Light and Dark themes)
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            int streakRgb = night ? Color.WHITE : accentColor;
            for (int i = 0; i < STREAK_COUNT; i++) {
                int baseAlpha = night ? (22 + (i % 4) * 14) : (18 + (i % 4) * 12);
                int alpha = Math.min(130, (int) (baseAlpha * (0.75f + thrust * 0.4f + liftoffFrac * 0.9f)));
                paint.setColor(Color.argb(alpha, Color.red(streakRgb), Color.green(streakRgb), Color.blue(streakRgb)));
                paint.setStrokeWidth((1.1f + (i % 3) * 0.35f) * dp);
                float len = (sLen[i] * (0.65f + thrust * 0.45f) + liftoffFrac * 34f) * dp;
                canvas.drawLine(sx[i], sy[i], sx[i], sy[i] + len, paint);
            }

            // 2. Soft orbital radial halo & precision concentric rings behind rocket
            float haloY = h * 0.38f;
            float haloAlpha = Math.max(0f, 1f - liftoffFrac * 1.6f);
            if (haloAlpha > 0.01f) {
                float pulse = 1f + 0.045f * (float) Math.sin(phase * 14f);
                paint.setStyle(Paint.Style.FILL);
                paint.setShader(ambientGlowShader);
                paint.setAlpha((int) (255 * haloAlpha));
                canvas.save();
                canvas.translate(cx, haloY);
                canvas.scale(pulse, pulse);
                canvas.drawCircle(0f, 0f, 128f * dp, paint);
                canvas.restore();
                paint.setAlpha(255);
                paint.setShader(null);

                // Two crisp concentric precision rings
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.2f * dp);
                float ringR1 = (84f + 5f * (float) Math.sin(phase * 12f)) * dp;
                float ringR2 = (112f + 7f * (float) Math.cos(phase * 10f)) * dp;
                paint.setColor(Color.argb((int) ((night ? 44 : 34) * haloAlpha),
                        Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)));
                canvas.drawCircle(cx, haloY, ringR1, paint);
                paint.setColor(Color.argb((int) ((night ? 24 : 18) * haloAlpha),
                        Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)));
                canvas.drawCircle(cx, haloY, ringR2, paint);
            }

            // 3. Soft vapor mist & fine plasma micro-sparks
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < VAPOR_COUNT; i++) {
                float life = Math.max(0f, pLife[i]);
                if (life <= 0.02f) continue;
                if (pSpark[i]) {
                    int a = (int) (life * (night ? 210 : 175));
                    paint.setColor(Color.argb(a, Color.red(accentLight), Color.green(accentLight), Color.blue(accentLight)));
                    canvas.drawCircle(pX[i], pY[i], pSize[i] * (0.45f + life * 0.55f), paint);
                } else {
                    int a = (int) (life * (night ? 44 : 34));
                    paint.setColor(Color.argb(a, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)));
                    float radius = pSize[i] * (1.35f - life * 0.55f);
                    canvas.drawCircle(pX[i], pY[i], radius, paint);
                }
            }

            // 4. Clean spring-loaded upward poise (zero vibration/jitter)
            float springAmt = liftoffFrac > 0f ? Math.min(1f, liftoffFrac * 2.2f) : getSpringSurge() * 0.45f;
            float scaleY = 1f + springAmt * 0.032f;
            float scaleX = 1f - springAmt * 0.016f;

            canvas.save();
            canvas.translate(cx, rCy);
            canvas.scale(scaleX, scaleY);

            // 5. Three-layer volumetric plasma thrust plume
            float flicker = 0.90f + 0.20f * (float) Math.sin(phase * 125f);
            float flameLen = (52f + thrust * 42f + liftoffFrac * 86f) * dp * flicker;
            float flameW = (14.5f + thrust * 3.8f) * dp;
            float nozzleY = 58f * dp;

            flameOuterPath.reset();
            flameOuterPath.moveTo(-flameW, nozzleY);
            flameOuterPath.cubicTo(-flameW * 1.05f, nozzleY + flameLen * 0.36f, -flameW * 0.38f, nozzleY + flameLen * 0.78f, 0f, nozzleY + flameLen);
            flameOuterPath.cubicTo(flameW * 0.38f, nozzleY + flameLen * 0.78f, flameW * 1.05f, nozzleY + flameLen * 0.36f, flameW, nozzleY);
            flameOuterPath.close();
            paint.setShader(flameOuterShader);
            canvas.drawPath(flameOuterPath, paint);

            float midLen = flameLen * 0.68f;
            float midW = flameW * 0.62f;
            flameMidPath.reset();
            flameMidPath.moveTo(-midW, nozzleY);
            flameMidPath.quadTo(-midW * 0.82f, nozzleY + midLen * 0.50f, 0f, nozzleY + midLen);
            flameMidPath.quadTo(midW * 0.82f, nozzleY + midLen * 0.50f, midW, nozzleY);
            flameMidPath.close();
            paint.setShader(flameMidShader);
            canvas.drawPath(flameMidPath, paint);

            float coreLen = flameLen * 0.40f;
            float coreW = flameW * 0.32f;
            flameCorePath.reset();
            flameCorePath.moveTo(-coreW, nozzleY);
            flameCorePath.quadTo(-coreW * 0.6f, nozzleY + coreLen * 0.52f, 0f, nozzleY + coreLen);
            flameCorePath.quadTo(coreW * 0.6f, nozzleY + coreLen * 0.52f, coreW, nozzleY);
            flameCorePath.close();
            paint.setShader(flameCoreShader);
            canvas.drawPath(flameCorePath, paint);
            paint.setShader(null);

            // 6. Sleek Delta-Swept Side Fins with subtle bevel gradient
            leftFinPath.reset();
            leftFinPath.moveTo(-21f * dp, 14f * dp);
            leftFinPath.cubicTo(-37f * dp, 28f * dp, -43f * dp, 45f * dp, -40f * dp, 62f * dp);
            leftFinPath.quadTo(-30f * dp, 52f * dp, -19f * dp, 48f * dp);
            leftFinPath.close();

            rightFinPath.reset();
            rightFinPath.moveTo(21f * dp, 14f * dp);
            rightFinPath.cubicTo(37f * dp, 28f * dp, 43f * dp, 45f * dp, 40f * dp, 62f * dp);
            rightFinPath.quadTo(30f * dp, 52f * dp, 19f * dp, 48f * dp);
            rightFinPath.close();

            paint.setShader(finDarkShader);
            canvas.drawPath(leftFinPath, paint);
            canvas.drawPath(rightFinPath, paint);
            paint.setShader(null);

            // 7. Sculpted Titanium Engine Bell
            paint.setColor(0xFF2B343B);
            ovalRect.set(-13.5f * dp, 48f * dp, 13.5f * dp, 60f * dp);
            canvas.drawRoundRect(ovalRect, 5f * dp, 5f * dp, paint);
            paint.setColor(Color.argb(110, 255, 255, 255));
            ovalRect.set(-9f * dp, 50f * dp, 9f * dp, 52.5f * dp);
            canvas.drawRoundRect(ovalRect, 1.5f * dp, 1.5f * dp, paint);

            // 8. Tapered Ceramic-Metallic Aerospace Fuselage
            bodyPath.reset();
            bodyPath.moveTo(0f, -74f * dp);
            bodyPath.cubicTo(21f * dp, -46f * dp, 27f * dp, 4f * dp, 18.5f * dp, 50f * dp);
            bodyPath.lineTo(-18.5f * dp, 50f * dp);
            bodyPath.cubicTo(-27f * dp, 4f * dp, -21f * dp, -46f * dp, 0f, -74f * dp);
            bodyPath.close();
            paint.setShader(bodyShader);
            canvas.drawPath(bodyPath, paint);
            paint.setShader(null);

            // 9. Theme-Synced Nosecone & Precision Tail Collar (clipped to fuselage)
            canvas.save();
            canvas.clipPath(bodyPath);
            paint.setColor(accentColor);
            canvas.drawRect(-30f * dp, -78f * dp, 30f * dp, -39f * dp, paint);
            // Subtle specular sheen along nosecone left edge
            paint.setColor(Color.argb(55, 255, 255, 255));
            canvas.drawRect(-14f * dp, -78f * dp, -5f * dp, -39f * dp, paint);
            // Clean minimal tail accent ring
            paint.setColor(accentColor);
            canvas.drawRect(-24f * dp, 38f * dp, 24f * dp, 43.5f * dp, paint);
            canvas.restore();

            // Subtle fuselage contour rim so white ceramic pops crisply in Light mode
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.1f * dp);
            paint.setColor(night ? Color.argb(38, 255, 255, 255) : Color.argb(32, 15, 23, 42));
            canvas.drawPath(bodyPath, paint);
            paint.setStyle(Paint.Style.FILL);

            // 10. Premium Tinted Aerospace Viewport (theme-synced dark glass, zero cartoon blue)
            paint.setColor(night ? 0xFFCFD8DC : 0xFF334155);
            canvas.drawCircle(0f, -8f * dp, 12.2f * dp, paint);
            paint.setShader(glassShader);
            canvas.drawCircle(0f, -8f * dp, 9.4f * dp, paint);
            paint.setShader(null);
            // Crisp specular arc highlight
            paint.setColor(Color.argb(175, 255, 255, 255));
            canvas.drawCircle(-3.2f * dp, -11.2f * dp, 2.3f * dp, paint);
            paint.setColor(Color.argb(80, 255, 255, 255));
            canvas.drawCircle(-5.4f * dp, -7.8f * dp, 1.1f * dp, paint);

            // 11. Minimal Center Stabilizer Spine
            paint.setColor(accentColor);
            ovalRect.set(-2.0f * dp, 24f * dp, 2.0f * dp, 57f * dp);
            canvas.drawRoundRect(ovalRect, 2.0f * dp, 2.0f * dp, paint);

            canvas.restore();
        }
    }
}
