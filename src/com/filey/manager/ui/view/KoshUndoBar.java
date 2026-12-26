package com.filey.manager.ui.view;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

import java.lang.ref.WeakReference;

/**
 * Pure-Java Material 3 / Google-Files-style floating Undo Snackbar (Zero AndroidX).
 * Docks cleanly above bottom bars, auto-dismisses in 4.5s, and supports 1-tap UNDO.
 */
public final class KoshUndoBar {

    private static final long AUTO_DISMISS_MS = 4500L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final PathInterpolator EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);

    private static WeakReference<View> activeBarRef = new WeakReference<>(null);
    private static Runnable activeDismissTask;

    private KoshUndoBar() {}

    public static void show(Activity activity, String message, String actionLabel, Runnable onAction) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        MAIN.post(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            View root = activity.findViewById(android.R.id.content);
            if (!(root instanceof ViewGroup)) return;
            ViewGroup host = (ViewGroup) root;

            dismissCurrentImmediate();

            boolean dark = ThemeHelper.isNightActive(activity);
            int bgColor = dark ? Color.parseColor("#2A2E2C") : Color.parseColor("#1D2120");
            int rimColor = dark ? Color.parseColor("#26FFFFFF") : Color.parseColor("#18FFFFFF");
            int accent = AccentPalette.getAccentColor(activity);

            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setColor(bgColor);
            bg.setCornerRadius(ThemeHelper.dp(activity, 14f));
            bg.setStroke(ThemeHelper.dp(activity, 1f), rimColor);

            LinearLayout bar = new LinearLayout(activity);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setBackground(bg);
            int padH = ThemeHelper.dp(activity, 16f);
            int padV = ThemeHelper.dp(activity, 12f);
            bar.setPadding(padH, padV, ThemeHelper.dp(activity, 10f), padV);
            bar.setClickable(true);

            TextView tvMsg = new TextView(activity);
            tvMsg.setText(message);
            tvMsg.setTextColor(Color.parseColor("#F3F1EC"));
            tvMsg.setTextSize(13.5f);
            tvMsg.setMaxLines(2);
            tvMsg.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            bar.addView(tvMsg, mlp);

            if (actionLabel != null && !actionLabel.isEmpty() && onAction != null) {
                TextView btnAct = new TextView(activity);
                btnAct.setText(actionLabel);
                btnAct.setTextColor(accent);
                btnAct.setTextSize(13.5f);
                btnAct.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                int bpH = ThemeHelper.dp(activity, 12f);
                int bpV = ThemeHelper.dp(activity, 6f);
                btnAct.setPadding(bpH, bpV, bpH, bpV);
                ThemeHelper.applyPressScale(btnAct);
                btnAct.setOnClickListener(v -> {
                    dismissBar(bar, true);
                    onAction.run();
                });
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                alp.leftMargin = ThemeHelper.dp(activity, 8f);
                bar.addView(btnAct, alp);
            }

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
            int mH = ThemeHelper.dp(activity, 16f);
            lp.leftMargin = mH;
            lp.rightMargin = mH;
            lp.bottomMargin = ThemeHelper.dp(activity, 84f);

            host.addView(bar, lp);
            activeBarRef = new WeakReference<>(bar);

            bar.setAlpha(1f);
            bar.setTranslationY(ThemeHelper.dp(activity, 120f));
            bar.animate()
                    .translationY(0f)
                    .setDuration(175L)
                    .setInterpolator(EASE)
                    .withLayer()
                    .start();

            activeDismissTask = () -> dismissBar(bar, true);
            MAIN.postDelayed(activeDismissTask, AUTO_DISMISS_MS);
        });
    }

    private static void dismissCurrentImmediate() {
        if (activeDismissTask != null) {
            MAIN.removeCallbacks(activeDismissTask);
            activeDismissTask = null;
        }
        View old = activeBarRef.get();
        activeBarRef.clear();
        if (old != null && old.getParent() instanceof ViewGroup) {
            old.animate().cancel();
            ((ViewGroup) old.getParent()).removeView(old);
        }
    }

    private static void dismissBar(View bar, boolean animate) {
        if (activeDismissTask != null) {
            MAIN.removeCallbacks(activeDismissTask);
            activeDismissTask = null;
        }
        if (bar == null) return;
        if (activeBarRef.get() == bar) activeBarRef.clear();
        bar.animate().cancel();
        if (animate) {
            bar.setAlpha(1f);
            bar.animate()
                    .translationY(ThemeHelper.dp(bar.getContext(), 120f))
                    .setDuration(145L)
                    .setInterpolator(EASE)
                    .withLayer()
                    .withEndAction(() -> {
                        if (bar.getParent() instanceof ViewGroup) {
                            ((ViewGroup) bar.getParent()).removeView(bar);
                        }
                    })
                    .start();
        } else if (bar.getParent() instanceof ViewGroup) {
            ((ViewGroup) bar.getParent()).removeView(bar);
        }
    }
}
