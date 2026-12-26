package com.filey.manager.ui.view;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.filey.manager.R;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

/**
 * Flagship Bottom Sheet & Reusable Swipe-Down-to-Shrink Popup Engine (Zero AndroidX):
 * - Smooth 1:1 downward finger drag from top handle or top-scrolled content
 * - Progressive shrink (1.0x -> 0.86x) + alpha fade + live window dim-scrim fade
 * - Velocity-aware fling dismiss or silky spring-back when released early
 */
public final class KoshBottomSheet {
    private KoshBottomSheet() {}

    public static Dialog create(Activity activity, View contentView) {
        final float baseDim = ThemeHelper.isNightActive(activity) ? 0.62f : 0.34f;
        final SwipeDismissContainer[] containerRef = new SwipeDismissContainer[1];
        Dialog dialog = new Dialog(activity) {
            private boolean animatingDismiss = false;
            @Override
            public void dismiss() {
                SwipeDismissContainer c = containerRef[0];
                if (animatingDismiss || c == null || c.dismissing || !isShowing()
                        || activity.isFinishing() || activity.isDestroyed()
                        || MotionSpec.isReducedMotion(activity)) {
                    try { super.dismiss(); } catch (Throwable ignored) {}
                    return;
                }
                animatingDismiss = true;
                c.animateProgrammaticDismiss(() -> {
                    try { super.dismiss(); } catch (Throwable ignored) {}
                });
            }
        };
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        SwipeDismissContainer container = new SwipeDismissContainer(activity, dialog, baseDim, true);
        containerRef[0] = container;
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackgroundResource(R.drawable.bg_flagship_sheet);
        int padH = ThemeHelper.dp(activity, 20f);
        int padTop = ThemeHelper.dp(activity, 12f);
        int padBot = ThemeHelper.dp(activity, 24f);
        container.setPadding(padH, padTop, padH, padBot);

        // Refined pill handle: 40dp x 4dp
        View handle = new View(activity);
        handle.setBackgroundResource(R.drawable.bg_kosh_handle);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ThemeHelper.dp(activity, 40f),
                ThemeHelper.dp(activity, 4f));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = ThemeHelper.dp(activity, 16f);
        container.addView(handle, hlp);

        container.addView(contentView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        dialog.setContentView(container);

        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(baseDim);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.BOTTOM;
            w.setAttributes(lp);
        }

        dialog.setOnShowListener(d -> {
            if (MotionSpec.isReducedMotion(activity)) return;
            container.setTranslationY(ThemeHelper.dp(activity, 42f));
            container.setScaleX(0.97f);
            container.setScaleY(0.97f);
            container.setAlpha(0f);
            container.animate()
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(MotionSpec.DUR_MEDIUM)
                    .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                    .start();
            if (contentView instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) contentView;
                if (vg.getChildCount() == 1 && vg.getChildAt(0) instanceof ViewGroup) {
                    MotionSpec.staggerReveal((ViewGroup) vg.getChildAt(0), 6, 22L);
                } else {
                    MotionSpec.staggerReveal(vg, 6, 22L);
                }
            }
        });
        return dialog;
    }

    /**
     * Reusable container that adds flagship Swipe-Down-to-Shrink dismissal to both
     * KoshBottomSheet and KoshDialog floating popups.
     */
    public static final class SwipeDismissContainer extends LinearLayout {
        private final Dialog dialog;
        private final float baseDim;
        private final boolean bottomAnchored;
        private final int touchSlop;
        private final int minFlingVel;
        private final int topHandleZonePx;
        private final DecelerateInterpolator decel = new DecelerateInterpolator(2.0f);

        private VelocityTracker velocityTracker;
        private float downX, downY, downRawY;
        private float dragY = 0f;
        private boolean dragging = false;
        private boolean dismissing = false;

        public SwipeDismissContainer(Context ctx, Dialog dialog, float baseDim, boolean bottomAnchored) {
            super(ctx);
            this.dialog = dialog;
            this.baseDim = baseDim;
            this.bottomAnchored = bottomAnchored;
            ViewConfiguration vc = ViewConfiguration.get(ctx);
            this.touchSlop = vc.getScaledTouchSlop();
            this.minFlingVel = Math.max(600, vc.getScaledMinimumFlingVelocity() * 4);
            this.topHandleZonePx = ThemeHelper.dp(ctx, 64f);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (dismissing) return true;
            if (ev.getPointerCount() > 1) return false;

            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getX();
                    downY = ev.getY();
                    downRawY = ev.getRawY();
                    dragY = 0f;
                    dragging = false;
                    initTracker(ev);
                    return false;

                case MotionEvent.ACTION_MOVE:
                    float dx = ev.getX() - downX;
                    float dy = ev.getY() - downY;
                    if (dy > touchSlop && Math.abs(dy) > Math.abs(dx) * 1.15f) {
                        boolean inTopZone = downY <= topHandleZonePx;
                        if (inTopZone || !canAnyChildScrollUp(this, ev.getRawX(), ev.getRawY())) {
                            dragging = true;
                            downRawY = ev.getRawY() - dy;
                            dragY = dy;
                            return true;
                        }
                    }
                    return false;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    recycleTracker();
                    return false;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (dismissing) return true;
            if (velocityTracker == null) initTracker(ev);
            else velocityTracker.addMovement(ev);

            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getX();
                    downY = ev.getY();
                    downRawY = ev.getRawY();
                    return true;

                case MotionEvent.ACTION_MOVE:
                    if (!dragging) {
                        float dx = ev.getX() - downX;
                        float dy = ev.getY() - downY;
                        if (dy > touchSlop && Math.abs(dy) > Math.abs(dx) * 1.1f) {
                            dragging = true;
                            downRawY = ev.getRawY() - dy;
                        } else {
                            return true;
                        }
                    }
                    float rawDy = ev.getRawY() - downRawY;
                    dragY = rawDy < 0f ? rawDy * 0.18f : rawDy;
                    applyDragVisuals(dragY);
                    return true;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    float vy = 0f;
                    if (velocityTracker != null) {
                        velocityTracker.computeCurrentVelocity(1000);
                        vy = velocityTracker.getYVelocity();
                    }
                    recycleTracker();
                    if (!dragging) return true;
                    dragging = false;

                    float h = Math.max(ThemeHelper.dp(getContext(), 220f), getHeight());
                    boolean shouldDismiss = ev.getActionMasked() == MotionEvent.ACTION_UP
                            && (dragY > h * 0.24f || (vy > minFlingVel && dragY > touchSlop * 2f));
                    if (shouldDismiss) {
                        animateDismissOut(h, vy);
                    } else {
                        animateSpringBack();
                    }
                    return true;
            }
            return super.onTouchEvent(ev);
        }

        private void applyDragVisuals(float dy) {
            float h = Math.max(ThemeHelper.dp(getContext(), 220f), getHeight());
            float progress = Math.max(0f, Math.min(1f, dy / (h * 0.85f)));
            setPivotX(getWidth() * 0.5f);
            setPivotY(bottomAnchored ? getHeight() : getHeight() * 0.5f);
            setTranslationY(dy);
            float scale = 1f - progress * 0.14f;
            setScaleX(scale);
            setScaleY(scale);
            setAlpha(1f - progress * 0.65f);
            updateWindowDim(baseDim * (1f - progress * 0.85f));
        }

        public void animateProgrammaticDismiss(Runnable onDone) {
            dismissing = true;
            updateWindowDim(0f);
            float dy = ThemeHelper.dp(getContext(), bottomAnchored ? 32f : 14f);
            float endScale = bottomAnchored ? 0.97f : 0.93f;
            animate().cancel();
            animate()
                    .translationY(dy)
                    .scaleX(endScale)
                    .scaleY(endScale)
                    .alpha(0f)
                    .setDuration(165L)
                    .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                    .withEndAction(onDone)
                    .start();
        }

        private void animateDismissOut(float h, float vy) {
            dismissing = true;
            long dur = vy > 2000f ? 135L : 185L;
            updateWindowDim(0f);
            animate()
                    .translationY(h * 0.92f)
                    .scaleX(0.84f)
                    .scaleY(0.84f)
                    .alpha(0f)
                    .setDuration(dur)
                    .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                    .withEndAction(() -> {
                        try {
                            if (dialog != null && dialog.isShowing()) dialog.dismiss();
                        } catch (Throwable ignored) {}
                    })
                    .start();
        }

        private void animateSpringBack() {
            updateWindowDim(baseDim);
            animate()
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(230L)
                    .setInterpolator(MotionSpec.SPRING_SOFT)
                    .start();
        }

        private void updateWindowDim(float dim) {
            try {
                Window w = dialog != null ? dialog.getWindow() : null;
                if (w != null) {
                    w.setDimAmount(Math.max(0f, Math.min(1f, dim)));
                }
            } catch (Throwable ignored) {}
        }

        private static boolean canAnyChildScrollUp(View v, float rawX, float rawY) {
            if (v instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) v;
                int[] loc = new int[2];
                for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                    View child = vg.getChildAt(i);
                    if (child.getVisibility() != VISIBLE) continue;
                    child.getLocationOnScreen(loc);
                    if (rawX >= loc[0] && rawX <= loc[0] + child.getWidth()
                            && rawY >= loc[1] && rawY <= loc[1] + child.getHeight()) {
                        if (child.canScrollVertically(-1)) return true;
                        if (canAnyChildScrollUp(child, rawX, rawY)) return true;
                    }
                }
            }
            return false;
        }

        private void initTracker(MotionEvent ev) {
            if (velocityTracker == null) velocityTracker = VelocityTracker.obtain();
            else velocityTracker.clear();
            velocityTracker.addMovement(ev);
        }

        private void recycleTracker() {
            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
        }
    }
}
