package com.filey.manager.util;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.filey.manager.R;

import java.util.WeakHashMap;

/**
 * Central flagship motion design system for Filey.
 * Pure Java / Android SDK (minSdk 26) — zero external dependencies.
 * Provides Material 3 Emphasized & soft-spring physics curves, standardized durations,
 * GPU hardware-layered 100% opaque transitions, and 2-layer folder drill push/pop.
 */
public final class MotionSpec {

    // Official Material 3 Expressive & Standard physics curves (pure PathInterpolator, zero deps)
    // Spatial: movement, size, position, shape
    public static final Interpolator M3_STANDARD_SPATIAL = new PathInterpolator(0.05f, 0.70f, 0.10f, 1.00f);
    public static final Interpolator M3_EXPRESSIVE_FAST_SPATIAL = new PathInterpolator(0.42f, 1.67f, 0.21f, 0.90f);
    public static final Interpolator M3_EXPRESSIVE_DEFAULT_SPATIAL = new PathInterpolator(0.38f, 1.21f, 0.22f, 1.00f);
    // Effects: alpha/opacity and color (critically damped — zero overshoot)
    public static final Interpolator M3_EFFECTS_FAST = new PathInterpolator(0.31f, 0.94f, 0.34f, 1.00f);
    public static final Interpolator M3_EFFECTS_DEFAULT = new PathInterpolator(0.34f, 0.80f, 0.34f, 1.00f);

    // Legacy aliases tuned for consistency across existing callers
    public static final Interpolator EMPHASIZED_DECEL = new PathInterpolator(0.05f, 0.70f, 0.10f, 1.00f);
    public static final Interpolator EMPHASIZED_ACCEL = new PathInterpolator(0.30f, 0.00f, 0.80f, 0.15f);
    public static final Interpolator STANDARD = new PathInterpolator(0.20f, 0.00f, 0.00f, 1.00f);
    public static final Interpolator SPRING_SOFT = M3_EXPRESSIVE_DEFAULT_SPATIAL;
    public static final Interpolator SPRING_SNAPPY = M3_EXPRESSIVE_FAST_SPATIAL;

    // Standardized durations (ms)
    public static final long DUR_MICRO = 120L;
    public static final long DUR_SHORT = 165L;
    public static final long DUR_MEDIUM = 195L;
    public static final long DUR_EMPHASIZED = 240L;
    public static final long DUR_EXIT = 155L;

    // Material 3 transition durations (ms)
    public static final long DUR_M3_EFFECTS_FAST = 150L;
    public static final long DUR_M3_EFFECTS_DEFAULT = 200L;
    public static final long DUR_M3_SHARED_AXIS = 280L;
    public static final long DUR_M3_FADE_OUT = 80L;
    public static final long DUR_M3_FADE_IN = 140L;
    public static final long DUR_M3_DRILL = 240L;

    private static final String TAG_DRILL_SNAP = "filey_drill_snap";

    private MotionSpec() {}

    public static boolean isReducedMotion(Context ctx) {
        if (ctx == null) return false;
        try {
            float scale = Settings.Global.getFloat(
                    ctx.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return scale <= 0.01f;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static float resolveWidthPx(View v) {
        int w = v.getWidth();
        if (w > 0) return w;
        return v.getResources().getDisplayMetrics().widthPixels;
    }

    private static float resolveHeightPx(View v) {
        int h = v.getHeight();
        if (h > 0) return h;
        return v.getResources().getDisplayMetrics().heightPixels;
    }

    private static final WeakHashMap<Window, ValueAnimator> WINDOW_DIM_ANIMS = new WeakHashMap<>();
    private static final WeakHashMap<View, ObjectAnimator> ACTIVE_ALPHA_ANIMS = new WeakHashMap<>();

    private static void cancelAlphaAnim(View v) {
        if (v == null) return;
        ObjectAnimator prev = ACTIVE_ALPHA_ANIMS.remove(v);
        if (prev != null) {
            try { prev.cancel(); } catch (Throwable ignored) {}
        }
    }

    private static void startTrackedAlpha(View v, float from, float to, long delayMs, long durMs, Interpolator interp) {
        if (v == null) return;
        cancelAlphaAnim(v);
        v.setAlpha(from);
        ObjectAnimator oa = ObjectAnimator.ofFloat(v, View.ALPHA, from, to);
        if (delayMs > 0L) oa.setStartDelay(delayMs);
        oa.setDuration(durMs);
        oa.setInterpolator(interp != null ? interp : M3_EFFECTS_DEFAULT);
        oa.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                if (ACTIVE_ALPHA_ANIMS.get(v) == a) ACTIVE_ALPHA_ANIMS.remove(v);
            }
            @Override public void onAnimationCancel(Animator a) {
                if (ACTIVE_ALPHA_ANIMS.get(v) == a) ACTIVE_ALPHA_ANIMS.remove(v);
            }
        });
        ACTIVE_ALPHA_ANIMS.put(v, oa);
        oa.start();
    }

    /**
     * Smoothly animates a Dialog window's dimAmount in sync with sheet/dialog motion.
     */
    public static void animateWindowDim(Window w, float fromDim, float toDim, long dur, Interpolator interp) {
        if (w == null) return;
        final float f = Math.max(0f, Math.min(1f, fromDim));
        final float t = Math.max(0f, Math.min(1f, toDim));
        try {
            ValueAnimator prev = WINDOW_DIM_ANIMS.remove(w);
            if (prev != null) prev.cancel();
            if (dur <= 0L || Math.abs(t - f) < 0.005f || isReducedMotion(w.getContext())) {
                w.setDimAmount(t);
                return;
            }
            w.setDimAmount(f);
            ValueAnimator va = ValueAnimator.ofFloat(f, t);
            va.setDuration(dur);
            va.setInterpolator(interp != null ? interp : STANDARD);
            va.addUpdateListener(a -> {
                try {
                    w.setDimAmount((float) a.getAnimatedValue());
                } catch (Throwable ignored) {}
            });
            va.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (WINDOW_DIM_ANIMS.get(w) == animation) WINDOW_DIM_ANIMS.remove(w);
                }
                @Override
                public void onAnimationCancel(Animator animation) {
                    if (WINDOW_DIM_ANIMS.get(w) == animation) WINDOW_DIM_ANIMS.remove(w);
                }
            });
            WINDOW_DIM_ANIMS.put(w, va);
            va.start();
        } catch (Throwable ignored) {
            try { w.setDimAmount(t); } catch (Throwable ignored2) {}
        }
    }

    // ==================== 100% OPAQUE ZERO-GHOSTING TRANSITIONS ====================

    /**
     * Full-width 100% opaque GPU-layered horizontal push from right edge (zero alpha bleed).
     */
    public static void slideInOpaqueFromRight(View v, long dur, Runnable onEnd) {
        if (v == null) return;
        v.animate().cancel();
        v.setAlpha(1f);
        v.setScaleX(1f);
        v.setScaleY(1f);
        v.setTranslationY(0f);
        v.setVisibility(View.VISIBLE);
        if (isReducedMotion(v.getContext())) {
            v.setTranslationX(0f);
            if (onEnd != null) onEnd.run();
            return;
        }
        final float startX = resolveWidthPx(v);
        v.setTranslationX(startX);
        v.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                v.getViewTreeObserver().removeOnPreDrawListener(this);
                if (v.getVisibility() != View.VISIBLE) {
                    v.setTranslationX(0f);
                    return true;
                }
                v.setTranslationX(resolveWidthPx(v));
                v.animate()
                        .translationX(0f)
                        .setDuration(dur)
                        .setInterpolator(EMPHASIZED_DECEL)
                        .withLayer()
                        .setListener(new AnimatorListenerAdapter() {
                            private boolean cancelled = false;
                            @Override
                            public void onAnimationCancel(Animator animation) {
                                cancelled = true;
                                v.setTranslationX(0f);
                                v.animate().setListener(null);
                            }
                            @Override
                            public void onAnimationEnd(Animator animation) {
                                v.animate().setListener(null);
                                if (!cancelled) {
                                    v.setTranslationX(0f);
                                    if (onEnd != null) onEnd.run();
                                }
                            }
                        })
                        .start();
                return false;
            }
        });
    }

    /**
     * Full-width 100% opaque GPU-layered horizontal pop to right edge (zero alpha bleed).
     */
    public static void slideOutOpaqueToRight(View v, long dur, Runnable onEnd) {
        if (v == null || v.getVisibility() == View.GONE) {
            if (onEnd != null) onEnd.run();
            return;
        }
        v.animate().cancel();
        v.setAlpha(1f);
        if (isReducedMotion(v.getContext())) {
            v.setVisibility(View.GONE);
            v.setTranslationX(0f);
            if (onEnd != null) onEnd.run();
            return;
        }
        v.animate()
                .translationX(resolveWidthPx(v))
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_ACCEL)
                .withLayer()
                .setListener(new AnimatorListenerAdapter() {
                    private boolean cancelled = false;
                    @Override
                    public void onAnimationCancel(Animator animation) {
                        cancelled = true;
                        v.animate().setListener(null);
                    }
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        v.animate().setListener(null);
                        if (!cancelled) {
                            v.setVisibility(View.GONE);
                            v.setTranslationX(0f);
                            v.setAlpha(1f);
                            if (onEnd != null) onEnd.run();
                        }
                    }
                })
                .start();
    }

    /**
     * Zero-blink full-screen overlay entrance: locks translationY=0 so the top bar never flashes
     * mid-screen while heavy viewers (e.g. PdfRenderer) initialize on frame 1.
     */
    public static void fadeScaleInOverlay(View v, long dur) {
        if (v == null) return;
        v.animate().cancel();
        v.setTranslationX(0f);
        v.setTranslationY(0f);
        if (isReducedMotion(v.getContext())) {
            v.setAlpha(1f);
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setVisibility(View.VISIBLE);
            return;
        }
        v.setAlpha(0f);
        v.setScaleX(0.985f);
        v.setScaleY(0.985f);
        v.setVisibility(View.VISIBLE);
        v.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_DECEL)
                .withLayer()
                .setListener(null)
                .start();
    }

    /**
     * Crisp full-screen overlay dismissal matching fadeScaleInOverlay.
     */
    public static void fadeScaleOutOverlay(View v, long dur, Runnable onEnd) {
        if (v == null || v.getVisibility() == View.GONE) {
            if (onEnd != null) onEnd.run();
            return;
        }
        v.animate().cancel();
        if (isReducedMotion(v.getContext())) {
            v.setVisibility(View.GONE);
            v.setAlpha(1f);
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setTranslationY(0f);
            if (onEnd != null) onEnd.run();
            return;
        }
        v.animate()
                .alpha(0f)
                .scaleX(0.985f)
                .scaleY(0.985f)
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_ACCEL)
                .withLayer()
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        v.setVisibility(View.GONE);
                        v.setAlpha(1f);
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                        v.setTranslationY(0f);
                        v.animate().setListener(null);
                        if (onEnd != null) onEnd.run();
                    }
                })
                .start();
    }

    /**
     * 100% opaque GPU-layered slide-up from bottom (pass distDp <= 0 for full-screen height slide).
     */
    public static void slideInOpaqueFromBottom(View v, float distDp, long dur) {
        if (v == null) return;
        v.animate().cancel();
        v.setAlpha(1f);
        v.setScaleX(1f);
        v.setScaleY(1f);
        v.setTranslationX(0f);
        if (isReducedMotion(v.getContext())) {
            v.setTranslationY(0f);
            v.setVisibility(View.VISIBLE);
            return;
        }
        float dy = distDp > 0f ? ThemeHelper.dp(v.getContext(), distDp) : resolveHeightPx(v);
        if (v.getVisibility() != View.VISIBLE) {
            v.setTranslationY(dy);
            v.setVisibility(View.VISIBLE);
        }
        v.animate()
                .translationY(0f)
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_DECEL)
                .withLayer()
                .setListener(null)
                .start();
    }

    /**
     * 100% opaque GPU-layered slide-down to bottom (pass distDp <= 0 for full-screen height slide).
     */
    public static void slideOutOpaqueToBottom(View v, float distDp, long dur, Runnable onEnd) {
        if (v == null || v.getVisibility() == View.GONE) {
            if (onEnd != null) onEnd.run();
            return;
        }
        v.animate().cancel();
        v.setAlpha(1f);
        if (isReducedMotion(v.getContext())) {
            v.setTranslationY(0f);
            v.setVisibility(View.GONE);
            if (onEnd != null) onEnd.run();
            return;
        }
        float dy = distDp > 0f ? ThemeHelper.dp(v.getContext(), distDp) : resolveHeightPx(v);
        v.animate()
                .translationY(dy)
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_ACCEL)
                .withLayer()
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        v.setVisibility(View.GONE);
                        v.setAlpha(1f);
                        v.setTranslationY(0f);
                        v.animate().setListener(null);
                        if (onEnd != null) onEnd.run();
                    }
                })
                .start();
    }

    /**
     * 100% opaque GPU-layered slide-down from top (zero alpha overlap on toolbars/bars).
     */
    public static void slideInOpaqueFromTop(View v, float distDp, long dur) {
        if (v == null) return;
        v.animate().cancel();
        v.setAlpha(1f);
        v.setTranslationX(0f);
        if (isReducedMotion(v.getContext())) {
            v.setTranslationY(0f);
            v.setVisibility(View.VISIBLE);
            return;
        }
        float dy = -(distDp > 0f ? ThemeHelper.dp(v.getContext(), distDp) : resolveHeightPx(v));
        if (v.getVisibility() != View.VISIBLE) {
            v.setTranslationY(dy);
            v.setVisibility(View.VISIBLE);
        }
        v.animate()
                .translationY(0f)
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_DECEL)
                .withLayer()
                .setListener(null)
                .start();
    }

    /**
     * Flagship GPU-layered snappy selection bar enter from top (135ms, zero frame-drop).
     */
    public static void popInSelectionBarFromTop(View v) {
        if (v == null) return;
        v.animate().cancel();
        if (isReducedMotion(v.getContext())) {
            v.setAlpha(1f);
            v.setScaleY(1f);
            v.setTranslationY(0f);
            v.setVisibility(View.VISIBLE);
            return;
        }
        if (v.getVisibility() != View.VISIBLE) {
            v.setAlpha(0f);
            v.setScaleY(1f);
            v.setTranslationY(-ThemeHelper.dp(v.getContext(), 14f));
            v.setVisibility(View.VISIBLE);
        }
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(105L)
                .setInterpolator(EMPHASIZED_DECEL)
                .setListener(null)
                .start();
    }

    /**
     * Flagship GPU-layered snappy selection bar exit to top (110ms).
     */
    public static void popOutSelectionBarToTop(View v) {
        if (v == null || v.getVisibility() == View.GONE) return;
        v.animate().cancel();
        if (isReducedMotion(v.getContext())) {
            v.setVisibility(View.GONE);
            v.setAlpha(1f);
            v.setScaleY(1f);
            v.setTranslationY(0f);
            return;
        }
        float dy = -ThemeHelper.dp(v.getContext(), 12f);
        v.animate()
                .alpha(0f)
                .translationY(dy)
                .setDuration(85L)
                .setInterpolator(EMPHASIZED_ACCEL)
                .setListener(new AnimatorListenerAdapter() {
                    private boolean cancelled = false;
                    @Override public void onAnimationCancel(Animator a) { cancelled = true; v.animate().setListener(null); }
                    @Override public void onAnimationEnd(Animator a) {
                        v.animate().setListener(null);
                        if (!cancelled) {
                            v.setVisibility(View.GONE);
                            v.setAlpha(1f);
                            v.setScaleY(1f);
                            v.setTranslationY(0f);
                        }
                    }
                })
                .start();
    }

    /**
     * Flagship GPU-layered snappy selection bar enter from bottom (140ms, spring-decel).
     */
    public static void popInSelectionBarFromBottom(View v) {
        if (v == null) return;
        v.animate().cancel();
        if (isReducedMotion(v.getContext())) {
            v.setAlpha(1f);
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setTranslationY(0f);
            v.setVisibility(View.VISIBLE);
            return;
        }
        if (v.getVisibility() != View.VISIBLE) {
            v.setAlpha(0f);
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setTranslationY(ThemeHelper.dp(v.getContext(), 28f));
            v.setVisibility(View.VISIBLE);
        }
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(105L)
                .setInterpolator(EMPHASIZED_DECEL)
                .setListener(null)
                .start();
    }

    /**
     * Flagship GPU-layered snappy selection bar exit to bottom (110ms).
     */
    public static void popOutSelectionBarToBottom(View v) {
        if (v == null || v.getVisibility() == View.GONE) return;
        v.animate().cancel();
        if (isReducedMotion(v.getContext())) {
            v.setVisibility(View.GONE);
            v.setAlpha(1f);
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setTranslationY(0f);
            return;
        }
        float dy = ThemeHelper.dp(v.getContext(), 24f);
        v.animate()
                .alpha(0f)
                .translationY(dy)
                .setDuration(85L)
                .setInterpolator(EMPHASIZED_ACCEL)
                .setListener(new AnimatorListenerAdapter() {
                    private boolean cancelled = false;
                    @Override public void onAnimationCancel(Animator a) { cancelled = true; v.animate().setListener(null); }
                    @Override public void onAnimationEnd(Animator a) {
                        v.animate().setListener(null);
                        if (!cancelled) {
                            v.setVisibility(View.GONE);
                            v.setAlpha(1f);
                            v.setScaleX(1f);
                            v.setScaleY(1f);
                            v.setTranslationY(0f);
                        }
                    }
                })
                .start();
    }

    /**
     * 100% opaque GPU-layered slide-up to top (zero alpha overlap on toolbars/bars).
     */
    public static void slideOutOpaqueToTop(View v, float distDp, long dur) {
        if (v == null || v.getVisibility() == View.GONE) return;
        v.animate().cancel();
        v.setAlpha(1f);
        if (isReducedMotion(v.getContext())) {
            v.setTranslationY(0f);
            v.setVisibility(View.GONE);
            return;
        }
        float dy = -(distDp > 0f ? ThemeHelper.dp(v.getContext(), distDp) : resolveHeightPx(v));
        v.animate()
                .translationY(dy)
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_ACCEL)
                .withLayer()
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        v.setVisibility(View.GONE);
                        v.setAlpha(1f);
                        v.setTranslationY(0f);
                        v.animate().setListener(null);
                    }
                })
                .start();
    }

    /**
     * Premium 2-layer 100% opaque folder-in-folder push/pop transition (iOS / Pixel style).
     * Captures outgoing viewport into a fast RGB_565 snapshot before committing the new folder,
     * then animates outgoing & incoming layers smoothly with GPU hardware acceleration.
     * Rapid-tap safe: cancels & recycles any previous in-flight snapshot cleanly.
     */
    public static void playOpaqueDrillTransition(ViewGroup host, int navDir, Runnable commitData) {
        if (host == null) {
            if (commitData != null) commitData.run();
            return;
        }
        cleanupDrillSnapshot(host);
        if (commitData != null) commitData.run();
        resetVisibleChildrenTranslation(host);

        if (navDir == 0 || isReducedMotion(host.getContext())) return;

        View activeContent = null;
        for (int i = 0; i < host.getChildCount(); i++) {
            View ch = host.getChildAt(i);
            if (ch != null && ch.getVisibility() == View.VISIBLE && !TAG_DRILL_SNAP.equals(ch.getTag())) {
                activeContent = ch;
            }
        }
        if (activeContent == null) return;

        final float dx = ThemeHelper.dp(host.getContext(), 24f) * (navDir > 0 ? 1f : -1f);
        cancelAlphaAnim(activeContent);
        activeContent.animate().cancel();
        activeContent.setTranslationX(dx);
        activeContent.setTranslationY(0f);
        activeContent.setScaleX(1f);
        activeContent.setScaleY(1f);
        activeContent.setAlpha(0f);
        activeContent.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(DUR_M3_DRILL)
                .setInterpolator(M3_STANDARD_SPATIAL)
                .setListener(null)
                .start();
    }

    private static void cleanupDrillSnapshot(ViewGroup host) {
        for (int i = host.getChildCount() - 1; i >= 0; i--) {
            View ch = host.getChildAt(i);
            if (ch != null && TAG_DRILL_SNAP.equals(ch.getTag())) {
                ch.animate().cancel();
                Object bmpObj = ch.getTag(R.id.filey_snap_bmp_tag);
                if (ch instanceof ImageView) ((ImageView) ch).setImageDrawable(null);
                host.removeViewAt(i);
                if (bmpObj instanceof Bitmap && !((Bitmap) bmpObj).isRecycled()) {
                    ((Bitmap) bmpObj).recycle();
                }
            }
        }
    }

    private static void resetVisibleChildrenTranslation(ViewGroup host) {
        for (int i = 0; i < host.getChildCount(); i++) {
            View ch = host.getChildAt(i);
            if (ch != null) {
                ch.animate().cancel();
                ch.setTranslationX(0f);
                ch.setAlpha(1f);
            }
        }
    }

    // ==================== LEGACY / CHROME HELPERS ====================

    public static void fadeIn(View v, long dur) {
        if (v == null) return;
        v.animate().cancel();
        if (isReducedMotion(v.getContext())) {
            v.setAlpha(1f);
            v.setVisibility(View.VISIBLE);
            return;
        }
        if (v.getVisibility() != View.VISIBLE) {
            v.setAlpha(0f);
            v.setVisibility(View.VISIBLE);
        }
        v.animate()
                .alpha(1f)
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_DECEL)
                .setListener(null)
                .start();
    }

    public static void fadeOutGone(View v, long dur) {
        if (v == null || v.getVisibility() == View.GONE) return;
        v.animate().cancel();
        if (isReducedMotion(v.getContext())) {
            v.setAlpha(1f);
            v.setVisibility(View.GONE);
            return;
        }
        v.animate()
                .alpha(0f)
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_ACCEL)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        v.setVisibility(View.GONE);
                        v.setAlpha(1f);
                        v.animate().setListener(null);
                    }
                })
                .start();
    }

    public static void slideInFromBottom(View v, float distDp, long dur) {
        slideInOpaqueFromBottom(v, distDp, dur);
    }

    public static void slideOutToBottom(View v, float distDp, long dur) {
        slideOutOpaqueToBottom(v, distDp, dur, null);
    }

    public static void slideInFromTop(View v, float distDp, long dur) {
        slideInOpaqueFromTop(v, distDp, dur);
    }

    public static void slideOutToTop(View v, float distDp, long dur) {
        slideOutOpaqueToTop(v, distDp, dur);
    }

    public static void popIn(View v, long dur) {
        if (v == null) return;
        v.animate().cancel();
        v.setAlpha(1f);
        if (isReducedMotion(v.getContext())) {
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setVisibility(View.VISIBLE);
            return;
        }
        v.setVisibility(View.VISIBLE);
        v.setScaleX(0.86f);
        v.setScaleY(0.86f);
        v.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(dur)
                .setInterpolator(SPRING_SOFT)
                .setListener(null)
                .start();
    }

    public static void popOutGone(View v, long dur) {
        if (v == null || v.getVisibility() == View.GONE) return;
        v.animate().cancel();
        if (isReducedMotion(v.getContext())) {
            v.setAlpha(1f);
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setVisibility(View.GONE);
            return;
        }
        v.animate()
                .scaleX(0.84f)
                .scaleY(0.84f)
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_ACCEL)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        v.setVisibility(View.GONE);
                        v.setAlpha(1f);
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                        v.animate().setListener(null);
                    }
                })
                .start();
    }

    /**
     * Smooth 120ms alpha reveal for asynchronously decoded thumbnails.
     * Call only on async decode completion (not on synchronous RAM cache hits).
     */
    public static void fadeInThumbnail(ImageView iv) {
        if (iv == null) return;
        iv.animate().cancel();
        if (isReducedMotion(iv.getContext())) {
            iv.setAlpha(1f);
            return;
        }
        iv.setAlpha(0f);
        iv.animate()
                .alpha(1f)
                .setDuration(DUR_MICRO)
                .setInterpolator(EMPHASIZED_DECEL)
                .setListener(null)
                .start();
    }

    public static void resetThumbnailAlpha(ImageView iv) {
        if (iv == null) return;
        iv.animate().cancel();
        if (iv.getAlpha() != 1f) iv.setAlpha(1f);
    }

    /**
     * Damped horizontal shake for wrong PIN / pattern / validation errors.
     */
    public static void shakeHorizontal(View v) {
        if (v == null || isReducedMotion(v.getContext())) return;
        float d = ThemeHelper.dp(v.getContext(), 11f);
        ObjectAnimator anim = ObjectAnimator.ofFloat(
                v, View.TRANSLATION_X,
                0f, -d, d, -d * 0.65f, d * 0.65f, -d * 0.3f, d * 0.3f, 0f);
        anim.setDuration(340L);
        anim.setInterpolator(STANDARD);
        anim.start();
    }

    /**
     * Gentle 100% opaque staggered glide for rows inside bottom sheets or card containers.
     */
    public static void staggerReveal(ViewGroup container, int maxItems, long stepMs) {
        if (container == null || isReducedMotion(container.getContext())) return;
        int count = Math.min(container.getChildCount(), maxItems);
        float dy = ThemeHelper.dp(container.getContext(), 8f);
        for (int i = 0; i < count; i++) {
            View child = container.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            child.animate().cancel();
            child.setAlpha(1f);
            child.setTranslationY(dy);
            child.animate()
                    .translationY(0f)
                    .setStartDelay(i * stepMs)
                    .setDuration(DUR_SHORT)
                    .setInterpolator(EMPHASIZED_DECEL)
                    .setListener(null)
                    .start();
        }
    }

    // ==================== MATERIAL 3 SHARED AXIS & DEPTH TRANSITIONS ====================

    /**
     * Resets all transform properties cleanly so interrupted transitions never leave ghost states.
     */
    public static void resetViewTransform(View v) {
        if (v == null) return;
        cancelAlphaAnim(v);
        v.animate().cancel();
        v.setAlpha(1f);
        v.setTranslationX(0f);
        v.setTranslationY(0f);
        v.setScaleX(1f);
        v.setScaleY(1f);
    }

    /**
     * Frame-locked Home -> In-Window Host Material 3 entrance (zero flash, zero double-layer stall).
     * Both homeRoot and host begin on the exact same post-layout frame.
     */
    public static void playEnterHostFromHome(View host, View homeRoot, boolean useDepthZ) {
        if (host == null) return;
        cancelAlphaAnim(host);
        host.animate().cancel();
        host.setTranslationY(0f);
        host.setVisibility(View.VISIBLE);
        if (isReducedMotion(host.getContext())) {
            resetViewTransform(host);
            if (homeRoot != null) resetViewTransform(homeRoot);
            return;
        }
        final float shiftIn = ThemeHelper.dp(host.getContext(), 36f);
        final float shiftHome = ThemeHelper.dp(host.getContext(), 24f);
        if (useDepthZ) {
            host.setTranslationX(0f);
            host.setScaleX(0.94f);
            host.setScaleY(0.94f);
        } else {
            host.setScaleX(1f);
            host.setScaleY(1f);
            host.setTranslationX(shiftIn);
        }
        host.setAlpha(0f);

        host.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                host.getViewTreeObserver().removeOnPreDrawListener(this);
                if (host.getVisibility() != View.VISIBLE) {
                    resetViewTransform(host);
                    return true;
                }
                if (homeRoot != null) {
                    cancelAlphaAnim(homeRoot);
                    homeRoot.animate().cancel();
                    if (useDepthZ) {
                        homeRoot.setTranslationX(0f);
                        homeRoot.animate()
                                .scaleX(0.965f)
                                .scaleY(0.965f)
                                .setDuration(DUR_M3_SHARED_AXIS)
                                .setInterpolator(M3_STANDARD_SPATIAL)
                                .setListener(null)
                                .start();
                    } else {
                        homeRoot.setScaleX(1f);
                        homeRoot.setScaleY(1f);
                        homeRoot.animate()
                                .translationX(-shiftHome)
                                .setDuration(DUR_M3_SHARED_AXIS)
                                .setInterpolator(M3_STANDARD_SPATIAL)
                                .setListener(null)
                                .start();
                    }
                }
                host.animate()
                        .translationX(0f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(1f)
                        .setDuration(DUR_M3_SHARED_AXIS)
                        .setInterpolator(M3_STANDARD_SPATIAL)
                        .setListener(new AnimatorListenerAdapter() {
                            @Override public void onAnimationEnd(Animator a) {
                                host.animate().setListener(null);
                                host.setTranslationX(0f);
                                host.setScaleX(1f);
                                host.setScaleY(1f);
                                host.setAlpha(1f);
                            }
                        })
                        .start();
                return false;
            }
        });
    }

    /**
     * Official Material 3 Shared Axis X (36dp horizontal glide + unified fade, frame-locked).
     */
    public static void playSharedAxisX(View incoming, View outgoing, boolean forward, Runnable onEnd) {
        final float dir = forward ? 1f : -1f;
        if (incoming != null) {
            cancelAlphaAnim(incoming);
            incoming.animate().cancel();
            incoming.setTranslationY(0f);
            incoming.setScaleX(1f);
            incoming.setScaleY(1f);
            incoming.setVisibility(View.VISIBLE);
        }
        if (outgoing != null) {
            cancelAlphaAnim(outgoing);
            outgoing.animate().cancel();
        }
        if ((incoming != null && isReducedMotion(incoming.getContext()))
                || (outgoing != null && isReducedMotion(outgoing.getContext()))) {
            if (incoming != null) resetViewTransform(incoming);
            if (outgoing != null) {
                resetViewTransform(outgoing);
                outgoing.setVisibility(View.GONE);
            }
            if (onEnd != null) onEnd.run();
            return;
        }
        final float shiftPx = ThemeHelper.dp(
                incoming != null ? incoming.getContext() : outgoing.getContext(), 36f);

        if (incoming != null) {
            incoming.setTranslationX(shiftPx * dir);
            incoming.setAlpha(0f);
            incoming.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    incoming.getViewTreeObserver().removeOnPreDrawListener(this);
                    if (incoming.getVisibility() != View.VISIBLE) {
                        resetViewTransform(incoming);
                        return true;
                    }
                    if (outgoing != null && outgoing.getVisibility() == View.VISIBLE) {
                        outgoing.animate()
                                .translationX(-shiftPx * 0.75f * dir)
                                .alpha(0f)
                                .setDuration(200L)
                                .setInterpolator(M3_STANDARD_SPATIAL)
                                .setListener(null)
                                .start();
                    }
                    incoming.animate()
                            .translationX(0f)
                            .alpha(1f)
                            .setDuration(DUR_M3_SHARED_AXIS)
                            .setInterpolator(M3_STANDARD_SPATIAL)
                            .setListener(new AnimatorListenerAdapter() {
                                private boolean cancelled = false;
                                @Override public void onAnimationCancel(Animator a) {
                                    cancelled = true;
                                    incoming.animate().setListener(null);
                                }
                                @Override public void onAnimationEnd(Animator a) {
                                    incoming.animate().setListener(null);
                                    if (!cancelled) {
                                        incoming.setTranslationX(0f);
                                        incoming.setAlpha(1f);
                                        if (onEnd != null) onEnd.run();
                                    }
                                }
                            })
                            .start();
                    return false;
                }
            });
        } else if (onEnd != null) {
            onEnd.run();
        }
    }

    /**
     * Official Material 3 Shared Axis Z (depth scale + unified fade, frame-locked).
     */
    public static void playSharedAxisZ(View incoming, View outgoing, boolean forward, Runnable onEnd) {
        if (incoming != null) {
            cancelAlphaAnim(incoming);
            incoming.animate().cancel();
            incoming.setTranslationX(0f);
            incoming.setTranslationY(0f);
            incoming.setVisibility(View.VISIBLE);
        }
        if (outgoing != null) {
            cancelAlphaAnim(outgoing);
            outgoing.animate().cancel();
        }
        if ((incoming != null && isReducedMotion(incoming.getContext()))
                || (outgoing != null && isReducedMotion(outgoing.getContext()))) {
            if (incoming != null) resetViewTransform(incoming);
            if (outgoing != null) {
                resetViewTransform(outgoing);
                outgoing.setVisibility(View.GONE);
            }
            if (onEnd != null) onEnd.run();
            return;
        }

        final float inStartScale = forward ? 0.94f : 1.035f;
        final float outEndScale = forward ? 1.035f : 0.94f;

        if (incoming != null) {
            incoming.setScaleX(inStartScale);
            incoming.setScaleY(inStartScale);
            incoming.setAlpha(0f);
            incoming.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    incoming.getViewTreeObserver().removeOnPreDrawListener(this);
                    if (incoming.getVisibility() != View.VISIBLE) {
                        resetViewTransform(incoming);
                        return true;
                    }
                    if (outgoing != null && outgoing.getVisibility() == View.VISIBLE) {
                        outgoing.animate()
                                .scaleX(outEndScale)
                                .scaleY(outEndScale)
                                .alpha(0f)
                                .setDuration(200L)
                                .setInterpolator(M3_STANDARD_SPATIAL)
                                .setListener(null)
                                .start();
                    }
                    incoming.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .alpha(1f)
                            .setDuration(DUR_M3_SHARED_AXIS)
                            .setInterpolator(M3_STANDARD_SPATIAL)
                            .setListener(new AnimatorListenerAdapter() {
                                private boolean cancelled = false;
                                @Override public void onAnimationCancel(Animator a) {
                                    cancelled = true;
                                    incoming.animate().setListener(null);
                                }
                                @Override public void onAnimationEnd(Animator a) {
                                    incoming.animate().setListener(null);
                                    if (!cancelled) {
                                        incoming.setScaleX(1f);
                                        incoming.setScaleY(1f);
                                        incoming.setAlpha(1f);
                                        if (onEnd != null) onEnd.run();
                                    }
                                }
                            })
                            .start();
                    return false;
                }
            });
        } else if (onEnd != null) {
            onEnd.run();
        }
    }

    /**
     * Dismisses a top-level in-window host back to Home with exact symmetric 250ms M3 reverse.
     */
    public static void playExitHostToHome(View host, View homeRoot, boolean useDepthZ, Runnable onEnd) {
        if (host == null || host.getVisibility() != View.VISIBLE) {
            if (homeRoot != null) resetViewTransform(homeRoot);
            if (onEnd != null) onEnd.run();
            return;
        }
        cancelAlphaAnim(host);
        host.animate().cancel();
        if (isReducedMotion(host.getContext())) {
            resetViewTransform(host);
            host.setVisibility(View.GONE);
            if (homeRoot != null) resetViewTransform(homeRoot);
            if (onEnd != null) onEnd.run();
            return;
        }

        if (homeRoot != null) {
            cancelAlphaAnim(homeRoot);
            homeRoot.animate().cancel();
            if (useDepthZ) {
                homeRoot.setTranslationX(0f);
                if (homeRoot.getScaleX() > 0.99f) {
                    homeRoot.setScaleX(0.965f);
                    homeRoot.setScaleY(0.965f);
                }
                homeRoot.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(1f)
                        .setDuration(250L)
                        .setInterpolator(M3_STANDARD_SPATIAL)
                        .setListener(null)
                        .start();
            } else {
                float shift = ThemeHelper.dp(host.getContext(), 24f);
                homeRoot.setScaleX(1f);
                homeRoot.setScaleY(1f);
                if (Math.abs(homeRoot.getTranslationX()) < 1f) {
                    homeRoot.setTranslationX(-shift);
                }
                homeRoot.animate()
                        .translationX(0f)
                        .alpha(1f)
                        .setDuration(250L)
                        .setInterpolator(M3_STANDARD_SPATIAL)
                        .setListener(null)
                        .start();
            }
        }

        float endScale = useDepthZ ? 0.94f : 1f;
        float endTx = useDepthZ ? 0f : ThemeHelper.dp(host.getContext(), 36f);
        host.animate()
                .alpha(0f)
                .scaleX(endScale)
                .scaleY(endScale)
                .translationX(endTx)
                .setDuration(235L)
                .setInterpolator(M3_STANDARD_SPATIAL)
                .setListener(new AnimatorListenerAdapter() {
                    private boolean cancelled = false;
                    @Override public void onAnimationCancel(Animator a) {
                        cancelled = true;
                        host.animate().setListener(null);
                    }
                    @Override public void onAnimationEnd(Animator a) {
                        host.animate().setListener(null);
                        if (!cancelled) {
                            host.setVisibility(View.GONE);
                            resetViewTransform(host);
                            if (homeRoot != null) resetViewTransform(homeRoot);
                            if (onEnd != null) onEnd.run();
                        }
                    }
                })
                .start();
    }

    /**
     * Official Material 3 Fade Through (quick exit + subtle 0.96->1.0 scale & fade-in).
     */
    public static void playFadeThrough(View incoming, View outgoing, Runnable onEnd) {
        if (incoming != null) {
            incoming.animate().cancel();
            incoming.setTranslationX(0f);
            incoming.setTranslationY(0f);
            incoming.setVisibility(View.VISIBLE);
        }
        if (outgoing != null) outgoing.animate().cancel();
        if ((incoming != null && isReducedMotion(incoming.getContext()))
                || (outgoing != null && isReducedMotion(outgoing.getContext()))) {
            if (incoming != null) resetViewTransform(incoming);
            if (outgoing != null) {
                resetViewTransform(outgoing);
                outgoing.setVisibility(View.GONE);
            }
            if (onEnd != null) onEnd.run();
            return;
        }
        if (outgoing != null && outgoing.getVisibility() == View.VISIBLE) {
            outgoing.animate()
                    .alpha(0f)
                    .setDuration(DUR_M3_FADE_OUT)
                    .setInterpolator(M3_EFFECTS_FAST)
                    .setListener(null)
                    .start();
        }
        if (incoming != null) {
            incoming.setAlpha(0f);
            incoming.setScaleX(0.96f);
            incoming.setScaleY(0.96f);
            incoming.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setStartDelay(55L)
                    .setDuration(DUR_M3_FADE_IN)
                    .setInterpolator(M3_STANDARD_SPATIAL)
                    .withLayer()
                    .setListener(new AnimatorListenerAdapter() {
                        @Override public void onAnimationEnd(Animator a) {
                            incoming.animate().setListener(null);
                            if (onEnd != null) onEnd.run();
                        }
                    })
                    .start();
        } else if (onEnd != null) {
            onEnd.run();
        }
    }

    /**
     * Reusable Material 3 Expressive tactile press scale (0.97 press, spring release).
     * Never consumes click/long-click events.
     */
    public static void attachTactilePress(View v) {
        if (v == null) return;
        v.setOnTouchListener((view, event) -> {
            if (isReducedMotion(view.getContext())) return false;
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                view.animate().cancel();
                view.animate()
                        .scaleX(0.97f)
                        .scaleY(0.97f)
                        .setDuration(90L)
                        .setInterpolator(M3_EFFECTS_FAST)
                        .start();
            } else if (action == android.view.MotionEvent.ACTION_UP
                    || action == android.view.MotionEvent.ACTION_CANCEL) {
                view.animate().cancel();
                view.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(210L)
                        .setInterpolator(M3_EXPRESSIVE_FAST_SPATIAL)
                        .start();
            }
            return false;
        });
    }

    /**
     * Material 3 Container Transform for top Search Pill -> Fullscreen Search Overlay.
     */
    public static void playSearchContainerEnter(View overlay, View anchor) {
        if (overlay == null) return;
        cancelAlphaAnim(overlay);
        overlay.animate().cancel();
        overlay.setVisibility(View.VISIBLE);
        if (isReducedMotion(overlay.getContext())) {
            resetViewTransform(overlay);
            return;
        }
        float pivotY = ThemeHelper.dp(overlay.getContext(), 56f);
        if (anchor != null && anchor.getHeight() > 0) {
            int[] loc = new int[2];
            anchor.getLocationInWindow(loc);
            pivotY = loc[1] + anchor.getHeight() * 0.5f;
        }
        final float py = pivotY;
        overlay.setPivotX(resolveWidthPx(overlay) * 0.5f);
        overlay.setPivotY(py);
        overlay.setTranslationX(0f);
        overlay.setTranslationY(-ThemeHelper.dp(overlay.getContext(), 10f));
        overlay.setScaleX(0.93f);
        overlay.setScaleY(0.90f);
        overlay.animate()
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(195L)
                .setInterpolator(M3_STANDARD_SPATIAL)
                .withLayer()
                .setListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator a) {
                        overlay.animate().setListener(null);
                        overlay.setScaleX(1f);
                        overlay.setScaleY(1f);
                        overlay.setTranslationY(0f);
                    }
                })
                .start();
        startTrackedAlpha(overlay, 0f, 1f, 0L, 180L, M3_EFFECTS_DEFAULT);
    }

    /**
     * Material 3 Container Transform collapse back into top Search Pill.
     */
    public static void playSearchContainerExit(View overlay, View anchor, Runnable onEnd) {
        if (overlay == null || overlay.getVisibility() == View.GONE) {
            if (onEnd != null) onEnd.run();
            return;
        }
        cancelAlphaAnim(overlay);
        overlay.animate().cancel();
        if (isReducedMotion(overlay.getContext())) {
            resetViewTransform(overlay);
            overlay.setVisibility(View.GONE);
            if (onEnd != null) onEnd.run();
            return;
        }
        float pivotY = ThemeHelper.dp(overlay.getContext(), 56f);
        if (anchor != null && anchor.getHeight() > 0) {
            int[] loc = new int[2];
            anchor.getLocationInWindow(loc);
            pivotY = loc[1] + anchor.getHeight() * 0.5f;
        }
        overlay.setPivotX(resolveWidthPx(overlay) * 0.5f);
        overlay.setPivotY(pivotY);
        overlay.animate()
                .scaleX(0.94f)
                .scaleY(0.91f)
                .translationY(-ThemeHelper.dp(overlay.getContext(), 8f))
                .setDuration(175L)
                .setInterpolator(M3_STANDARD_SPATIAL)
                .withLayer()
                .setListener(new AnimatorListenerAdapter() {
                    private boolean cancelled = false;
                    @Override public void onAnimationCancel(Animator a) {
                        cancelled = true;
                        overlay.animate().setListener(null);
                    }
                    @Override public void onAnimationEnd(Animator a) {
                        overlay.animate().setListener(null);
                        if (!cancelled) {
                            overlay.setVisibility(View.GONE);
                            resetViewTransform(overlay);
                            if (onEnd != null) onEnd.run();
                        }
                    }
                })
                .start();
        startTrackedAlpha(overlay, overlay.getAlpha(), 0f, 0L, 140L, M3_EFFECTS_FAST);
    }

    /**
     * Subtle Material 3 Fade Through for in-place list/grid/tab/volume swaps (zero blank flash).
     */
    public static void playSubtleContentSwap(View target) {
        if (target == null || isReducedMotion(target.getContext())) return;
        cancelAlphaAnim(target);
        target.animate().cancel();
        target.setScaleX(0.985f);
        target.setScaleY(0.985f);
        target.setTranslationY(ThemeHelper.dp(target.getContext(), 6f));
        target.animate()
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(195L)
                .setInterpolator(M3_STANDARD_SPATIAL)
                .withLayer()
                .setListener(null)
                .start();
        startTrackedAlpha(target, 0.35f, 1f, 0L, DUR_M3_EFFECTS_FAST, M3_EFFECTS_FAST);
    }

    /**
     * Subtle vertical counter roll for multi-select counts (e.g. "1 selected" -> "2 selected").
     */
    public static void animateCounterText(android.widget.TextView tv, String newText) {
        if (tv == null) return;
        CharSequence cur = tv.getText();
        String safe = newText != null ? newText : "";
        if (cur != null && safe.equals(cur.toString())) return;
        tv.setText(safe);
        if (isReducedMotion(tv.getContext()) || tv.getVisibility() != View.VISIBLE) {
            tv.setAlpha(1f);
            tv.setTranslationY(0f);
            return;
        }
        cancelAlphaAnim(tv);
        tv.animate().cancel();
        tv.setTranslationY(ThemeHelper.dp(tv.getContext(), 6f));
        tv.animate()
                .translationY(0f)
                .setDuration(140L)
                .setInterpolator(M3_EXPRESSIVE_FAST_SPATIAL)
                .setListener(null)
                .start();
        startTrackedAlpha(tv, 0.35f, 1f, 0L, 115L, M3_EFFECTS_FAST);
    }

    /**
     * Google Photos / Material 3 Expressive scale-expand + fade reveal for full-screen media viewers.
     */
    public static void playMediaViewerEnter(View v) {
        if (v == null) return;
        cancelAlphaAnim(v);
        v.animate().cancel();
        v.setTranslationX(0f);
        v.setTranslationY(0f);
        v.setVisibility(View.VISIBLE);
        if (isReducedMotion(v.getContext())) {
            resetViewTransform(v);
            return;
        }
        v.setPivotX(resolveWidthPx(v) * 0.5f);
        v.setPivotY(resolveHeightPx(v) * 0.5f);
        v.setScaleX(0.91f);
        v.setScaleY(0.91f);
        v.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(195L)
                .setInterpolator(M3_STANDARD_SPATIAL)
                .withLayer()
                .setListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator a) {
                        v.animate().setListener(null);
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                    }
                })
                .start();
        startTrackedAlpha(v, 0f, 1f, 0L, 180L, M3_EFFECTS_DEFAULT);
    }

    /**
     * Symmetric Material 3 collapse + fade exit for full-screen media viewers.
     */
    public static void playMediaViewerExit(View v, Runnable onEnd) {
        if (v == null || v.getVisibility() == View.GONE) {
            if (onEnd != null) onEnd.run();
            return;
        }
        cancelAlphaAnim(v);
        v.animate().cancel();
        if (isReducedMotion(v.getContext())) {
            resetViewTransform(v);
            v.setVisibility(View.GONE);
            if (onEnd != null) onEnd.run();
            return;
        }
        v.setPivotX(resolveWidthPx(v) * 0.5f);
        v.setPivotY(resolveHeightPx(v) * 0.5f);
        v.animate()
                .scaleX(0.92f)
                .scaleY(0.92f)
                .setDuration(185L)
                .setInterpolator(M3_STANDARD_SPATIAL)
                .withLayer()
                .setListener(new AnimatorListenerAdapter() {
                    private boolean cancelled = false;
                    @Override public void onAnimationCancel(Animator a) {
                        cancelled = true;
                        v.animate().setListener(null);
                    }
                    @Override public void onAnimationEnd(Animator a) {
                        v.animate().setListener(null);
                        if (!cancelled) {
                            v.setVisibility(View.GONE);
                            resetViewTransform(v);
                            if (onEnd != null) onEnd.run();
                        }
                    }
                })
                .start();
        startTrackedAlpha(v, v.getAlpha(), 0f, 0L, 145L, M3_EFFECTS_FAST);
    }
}
