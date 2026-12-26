package com.filey.manager.util;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.content.Context;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;

/**
 * Central flagship motion design system for Filey.
 * Pure Java / Android SDK (minSdk 26) — zero external dependencies.
 * Provides Material 3 Emphasized & soft-spring physics curves, standardized durations,
 * and reusable null-safe view transition helpers that respect system AnimatorDurationScale.
 */
public final class MotionSpec {

    // Flagship physics curves
    public static final Interpolator EMPHASIZED_DECEL = new PathInterpolator(0.05f, 0.70f, 0.10f, 1.00f);
    public static final Interpolator EMPHASIZED_ACCEL = new PathInterpolator(0.30f, 0.00f, 0.80f, 0.15f);
    public static final Interpolator STANDARD = new PathInterpolator(0.20f, 0.00f, 0.00f, 1.00f);
    public static final Interpolator SPRING_SOFT = new PathInterpolator(0.34f, 1.42f, 0.64f, 1.00f);
    public static final Interpolator SPRING_SNAPPY = new PathInterpolator(0.28f, 1.28f, 0.56f, 1.00f);

    // Standardized durations (ms)
    public static final long DUR_MICRO = 140L;
    public static final long DUR_SHORT = 200L;
    public static final long DUR_MEDIUM = 260L;
    public static final long DUR_EMPHASIZED = 320L;
    public static final long DUR_EXIT = 200L;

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
        if (v == null) return;
        v.animate().cancel();
        if (isReducedMotion(v.getContext())) {
            v.setAlpha(1f);
            v.setTranslationY(0f);
            v.setVisibility(View.VISIBLE);
            return;
        }
        float dy = ThemeHelper.dp(v.getContext(), distDp);
        if (v.getVisibility() != View.VISIBLE) {
            v.setAlpha(0f);
            v.setTranslationY(dy);
            v.setVisibility(View.VISIBLE);
        }
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_DECEL)
                .setListener(null)
                .start();
    }

    public static void slideOutToBottom(View v, float distDp, long dur) {
        if (v == null || v.getVisibility() == View.GONE) return;
        v.animate().cancel();
        if (isReducedMotion(v.getContext())) {
            v.setAlpha(1f);
            v.setTranslationY(0f);
            v.setVisibility(View.GONE);
            return;
        }
        float dy = ThemeHelper.dp(v.getContext(), distDp);
        v.animate()
                .alpha(0f)
                .translationY(dy)
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_ACCEL)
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

    public static void slideInFromTop(View v, float distDp, long dur) {
        if (v == null) return;
        v.animate().cancel();
        if (isReducedMotion(v.getContext())) {
            v.setAlpha(1f);
            v.setTranslationY(0f);
            v.setVisibility(View.VISIBLE);
            return;
        }
        float dy = -ThemeHelper.dp(v.getContext(), distDp);
        if (v.getVisibility() != View.VISIBLE) {
            v.setAlpha(0f);
            v.setTranslationY(dy);
            v.setVisibility(View.VISIBLE);
        }
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_DECEL)
                .setListener(null)
                .start();
    }

    public static void slideOutToTop(View v, float distDp, long dur) {
        if (v == null || v.getVisibility() == View.GONE) return;
        v.animate().cancel();
        if (isReducedMotion(v.getContext())) {
            v.setAlpha(1f);
            v.setTranslationY(0f);
            v.setVisibility(View.GONE);
            return;
        }
        float dy = -ThemeHelper.dp(v.getContext(), distDp);
        v.animate()
                .alpha(0f)
                .translationY(dy)
                .setDuration(dur)
                .setInterpolator(EMPHASIZED_ACCEL)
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

    public static void popIn(View v, long dur) {
        if (v == null) return;
        v.animate().cancel();
        if (isReducedMotion(v.getContext())) {
            v.setAlpha(1f);
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setVisibility(View.VISIBLE);
            return;
        }
        v.setVisibility(View.VISIBLE);
        v.setAlpha(0f);
        v.setScaleX(0.84f);
        v.setScaleY(0.84f);
        v.animate()
                .alpha(1f)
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
                .alpha(0f)
                .scaleX(0.86f)
                .scaleY(0.86f)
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
     * Smooth 140ms alpha reveal for asynchronously decoded thumbnails.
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
        anim.setDuration(380L);
        anim.setInterpolator(STANDARD);
        anim.start();
    }

    /**
     * Gentle staggered entrance for rows inside bottom sheets or card containers.
     */
    public static void staggerReveal(ViewGroup container, int maxItems, long stepMs) {
        if (container == null || isReducedMotion(container.getContext())) return;
        int count = Math.min(container.getChildCount(), maxItems);
        float dy = ThemeHelper.dp(container.getContext(), 12f);
        for (int i = 0; i < count; i++) {
            View child = container.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            child.animate().cancel();
            child.setAlpha(0f);
            child.setTranslationY(dy);
            child.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(i * stepMs)
                    .setDuration(DUR_MEDIUM)
                    .setInterpolator(EMPHASIZED_DECEL)
                    .setListener(null)
                    .start();
        }
    }
}
