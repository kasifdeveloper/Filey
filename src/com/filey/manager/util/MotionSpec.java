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

    /**
     * Smoothly animates a Dialog window's dimAmount in sync with sheet/dialog motion.
     */
    public static void animateWindowDim(Window w, float fromDim, float toDim, long dur, Interpolator interp) {
        if (w == null) return;
        try {
            ValueAnimator va = ValueAnimator.ofFloat(fromDim, toDim);
            va.setDuration(dur);
            va.setInterpolator(interp != null ? interp : STANDARD);
            va.addUpdateListener(anim -> {
                try {
                    float val = (Float) anim.getAnimatedValue();
                    w.setDimAmount(Math.max(0f, Math.min(1f, val)));
                } catch (Throwable ignored) {}
            });
            va.start();
        } catch (Throwable ignored) {}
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
        v.setTranslationX(resolveWidthPx(v));
        v.animate()
                .translationX(0f)
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_DECEL)
                .withLayer()
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        v.setTranslationX(0f);
                        v.animate().setListener(null);
                        if (onEnd != null) onEnd.run();
                    }
                })
                .start();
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
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        v.setVisibility(View.GONE);
                        v.setTranslationX(0f);
                        v.setAlpha(1f);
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
        // Clean up any previous in-flight snapshot immediately (rapid-tap safe)
        cleanupDrillSnapshot(host);

        if (navDir == 0 || isReducedMotion(host.getContext())
                || host.getWidth() <= 0 || host.getHeight() <= 0) {
            if (commitData != null) commitData.run();
            resetVisibleChildrenTranslation(host);
            return;
        }

        final int w = host.getWidth();
        final int h = host.getHeight();
        Bitmap snap = null;
        try {
            snap = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(snap);
            c.drawColor(host.getContext().getColor(R.color.bg_primary));
            host.draw(c);
        } catch (Throwable ignored) {
            if (snap != null) {
                try { snap.recycle(); } catch (Throwable ignored2) {}
                snap = null;
            }
        }

        if (commitData != null) commitData.run();

        // Identify the active visible content view after commit (ListView, GridView, or empty view)
        View activeContent = null;
        for (int i = 0; i < host.getChildCount(); i++) {
            View ch = host.getChildAt(i);
            if (ch != null && ch.getVisibility() == View.VISIBLE && !TAG_DRILL_SNAP.equals(ch.getTag())) {
                activeContent = ch;
            }
        }

        if (snap == null || activeContent == null) {
            if (snap != null) {
                try { snap.recycle(); } catch (Throwable ignored) {}
            }
            resetVisibleChildrenTranslation(host);
            return;
        }

        final Bitmap finalSnap = snap;
        final ImageView snapView = new ImageView(host.getContext());
        snapView.setTag(TAG_DRILL_SNAP);
        snapView.setTag(R.id.filey_snap_bmp_tag, finalSnap);
        snapView.setScaleType(ImageView.ScaleType.FIT_XY);
        snapView.setImageBitmap(finalSnap);
        snapView.setClickable(false);
        snapView.setFocusable(false);

        final View incoming = activeContent;
        // Ensure incoming surface is 100% solid opaque so outgoing snapshot never bleeds through
        incoming.setBackgroundColor(host.getContext().getColor(R.color.bg_primary));
        incoming.animate().cancel();
        incoming.setAlpha(1f);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);

        final Runnable finishCleanup = () -> {
            incoming.setTranslationX(0f);
            incoming.setAlpha(1f);
            if (snapView.getParent() == host) {
                host.removeView(snapView);
            }
            snapView.setImageDrawable(null);
            if (!finalSnap.isRecycled()) {
                finalSnap.recycle();
            }
        };

        if (navDir > 0) {
            // Forward (drilling into subfolder): outgoing parallax left, incoming slides from right
            host.addView(snapView, 0, lp);
            incoming.bringToFront();
            snapView.setTranslationX(0f);
            incoming.setTranslationX(w);

            snapView.animate()
                    .translationX(-w * 0.22f)
                    .setDuration(175L)
                    .setInterpolator(EMPHASIZED_DECEL)
                    .withLayer()
                    .start();
            incoming.animate()
                    .translationX(0f)
                    .setDuration(175L)
                    .setInterpolator(EMPHASIZED_DECEL)
                    .withLayer()
                    .withEndAction(finishCleanup)
                    .start();
        } else {
            // Back (going up to parent): incoming glides from -22% -> 0, outgoing pops right 0 -> +100%
            host.addView(snapView, lp);
            snapView.bringToFront();
            incoming.setTranslationX(-w * 0.22f);
            snapView.setTranslationX(0f);

            incoming.animate()
                    .translationX(0f)
                    .setDuration(165L)
                    .setInterpolator(EMPHASIZED_DECEL)
                    .withLayer()
                    .start();
            snapView.animate()
                    .translationX(w)
                    .setDuration(165L)
                    .setInterpolator(EMPHASIZED_DECEL)
                    .withLayer()
                    .withEndAction(finishCleanup)
                    .start();
        }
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
