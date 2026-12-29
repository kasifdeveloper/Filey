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

    // Flagship physics curves
    public static final Interpolator EMPHASIZED_DECEL = new PathInterpolator(0.05f, 0.70f, 0.10f, 1.00f);
    public static final Interpolator EMPHASIZED_ACCEL = new PathInterpolator(0.30f, 0.00f, 0.80f, 0.15f);
    public static final Interpolator STANDARD = new PathInterpolator(0.20f, 0.00f, 0.00f, 1.00f);
    public static final Interpolator SPRING_SOFT = new PathInterpolator(0.34f, 1.42f, 0.64f, 1.00f);
    public static final Interpolator SPRING_SNAPPY = new PathInterpolator(0.28f, 1.28f, 0.56f, 1.00f);

    // Standardized snappy flagship durations (ms)
    public static final long DUR_MICRO = 120L;
    public static final long DUR_SHORT = 165L;
    public static final long DUR_MEDIUM = 195L;
    public static final long DUR_EMPHASIZED = 240L;
    public static final long DUR_EXIT = 155L;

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

        activeContent.animate().cancel();
        activeContent.setTranslationX(0f);
        activeContent.setAlpha(0.88f);
        activeContent.animate()
                .alpha(1f)
                .setDuration(115L)
                .setInterpolator(EMPHASIZED_DECEL)
                .withLayer()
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
}
