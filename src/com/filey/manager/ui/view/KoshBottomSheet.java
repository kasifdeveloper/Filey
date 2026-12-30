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
        container.setBackgroundResource(R.drawable.bg_fy_sheet_40);
        int padH = ThemeHelper.dp(activity, 16f);
        int padTop = ThemeHelper.dp(activity, 10f);
        int padBot = ThemeHelper.dp(activity, 20f);
        container.setPadding(padH, padTop, padH, padBot);

        // Sleek M3 Expressive pill handle: 36dp x 4dp
        View handle = new View(activity);
        handle.setBackgroundResource(R.drawable.bg_fy_drag_handle);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ThemeHelper.dp(activity, 36f),
                ThemeHelper.dp(activity, 4f));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = ThemeHelper.dp(activity, 12f);
        container.addView(handle, hlp);

        container.addView(contentView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        final boolean reduced = MotionSpec.isReducedMotion(activity);
        if (!reduced) {
            container.setVisibility(View.INVISIBLE);
        }
        dialog.setContentView(container);

        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setWindowAnimations(0);
            w.setDimAmount(reduced ? baseDim : 0f);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.BOTTOM;
            w.setAttributes(lp);
        }

        if (!reduced) {
            container.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    container.getViewTreeObserver().removeOnPreDrawListener(this);
                    float startY = (container.getHeight() > 0 ? container.getHeight() : ThemeHelper.dp(activity, 260f))
                            + ThemeHelper.dp(activity, 16f);
                    container.setTranslationY(startY);
                    container.setAlpha(1f);
                    container.setScaleX(1f);
                    container.setScaleY(1f);
                    container.setVisibility(View.VISIBLE);
                    MotionSpec.animateWindowDim(dialog.getWindow(), 0f, baseDim, MotionSpec.DUR_M3_EFFECTS_DEFAULT, MotionSpec.M3_EFFECTS_DEFAULT);
                    container.animate()
                            .translationY(0f)
                            .setDuration(290L)
                            .setInterpolator(MotionSpec.M3_EXPRESSIVE_DEFAULT_SPATIAL)
                            .withLayer()
                            .start();
                    return true;
                }
            });
        }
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
                    dragY = (bottomAnchored && rawDy < 0f) ? 0f : (rawDy < 0f ? rawDy * 0.18f : rawDy);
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
            if (bottomAnchored && dy < 0f) dy = 0f;
            float h = Math.max(ThemeHelper.dp(getContext(), 220f), getHeight());
            float progress = Math.max(0f, Math.min(1f, dy / (h * 0.85f)));
            setPivotX(getWidth() * 0.5f);
            setPivotY(bottomAnchored ? getHeight() : getHeight() * 0.5f);
            setTranslationY(dy);
            float scale = 1f - progress * 0.08f;
            setScaleX(scale);
            setScaleY(scale);
            setAlpha(1f);
            updateWindowDim(baseDim * (1f - progress * 0.85f));
        }

        public void animateProgrammaticDismiss(Runnable onDone) {
            dismissing = true;
            setAlpha(1f);
            long dur = bottomAnchored ? 150L : 120L;
            MotionSpec.animateWindowDim(dialog != null ? dialog.getWindow() : null, baseDim, 0f, dur, MotionSpec.EMPHASIZED_ACCEL);
            float dy = bottomAnchored
                    ? (Math.max(getHeight(), ThemeHelper.dp(getContext(), 280f)) + ThemeHelper.dp(getContext(), 72f))
                    : ThemeHelper.dp(getContext(), 20f);
            float endScale = bottomAnchored ? 1f : 0.92f;
            animate().cancel();
            animate()
                    .translationY(dy)
                    .scaleX(endScale)
                    .scaleY(endScale)
                    .setDuration(dur)
                    .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                    .withLayer()
                    .withEndAction(() -> {
                        setVisibility(View.INVISIBLE);
                        if (onDone != null) onDone.run();
                    })
                    .start();
        }

        private void animateDismissOut(float h, float vy) {
            dismissing = true;
            long dur = vy > 2000f ? 115L : 150L;
            float curDim = baseDim * Math.max(0f, 1f - Math.min(1f, dragY / (h * 0.85f)) * 0.85f);
            MotionSpec.animateWindowDim(dialog != null ? dialog.getWindow() : null, curDim, 0f, dur, MotionSpec.EMPHASIZED_ACCEL);
            setAlpha(1f);
            animate()
                    .translationY(h + ThemeHelper.dp(getContext(), 72f))
                    .scaleX(0.96f)
                    .scaleY(0.96f)
                    .setDuration(dur)
                    .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                    .withLayer()
                    .withEndAction(() -> {
                        setVisibility(View.INVISIBLE);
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
