package com.filey.manager.ui.view;

import android.app.Activity;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.util.ThemeHelper;

import java.lang.ref.WeakReference;

/**
 * HTML M3 Expressive Floating Undo Pill Snackbar (Zero AndroidX).
 */
public final class KoshUndoBar {

    private static final long AUTO_DISMISS_MS = 2600L;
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

            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setColor(activity.getColor(R.color.fy_pill));
            bg.setCornerRadius(ThemeHelper.dp(activity, 28f));
            bg.setStroke(ThemeHelper.dp(activity, 1f), activity.getColor(R.color.surface_rim));

            LinearLayout bar = new LinearLayout(activity);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setBackground(bg);
            bar.setElevation(ThemeHelper.dp(activity, 8f));
            bar.setPadding(ThemeHelper.dp(activity, 14f), ThemeHelper.dp(activity, 10f),
                    ThemeHelper.dp(activity, 10f), ThemeHelper.dp(activity, 10f));
            bar.setClickable(true);

            ImageView ivInfo = new ImageView(activity);
            ivInfo.setImageResource(R.drawable.ic_fl_check);
            ivInfo.setColorFilter(com.filey.manager.util.AccentPalette.getAccentColor(activity));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ThemeHelper.dp(activity, 20f), ThemeHelper.dp(activity, 20f));
            ilp.rightMargin = ThemeHelper.dp(activity, 10f);
            bar.addView(ivInfo, ilp);

            TextView tvMsg = new TextView(activity);
            tvMsg.setText(message);
            tvMsg.setTextColor(activity.getColor(R.color.text_primary));
            tvMsg.setTextSize(13.5f);
            tvMsg.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tvMsg.setMaxLines(2);
            tvMsg.setEllipsize(TextUtils.TruncateAt.END);
            bar.addView(tvMsg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (actionLabel != null && !actionLabel.isEmpty() && onAction != null) {
                LinearLayout actPill = new LinearLayout(activity);
                actPill.setOrientation(LinearLayout.HORIZONTAL);
                actPill.setGravity(Gravity.CENTER_VERTICAL);
                GradientDrawable pBg = new GradientDrawable();
                pBg.setColor(com.filey.manager.util.AccentPalette.getHeroContainer(activity));
                pBg.setCornerRadius(ThemeHelper.dp(activity, 20f));
                actPill.setBackground(pBg);
                actPill.setPadding(ThemeHelper.dp(activity, 12f), ThemeHelper.dp(activity, 8f),
                        ThemeHelper.dp(activity, 14f), ThemeHelper.dp(activity, 8f));

                int heroFg = activity.getColor(R.color.fy_hero_text);
                ImageView ivUndo = new ImageView(activity);
                ivUndo.setImageResource(R.drawable.ic_lu_undo);
                ivUndo.setColorFilter(heroFg);
                LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                        ThemeHelper.dp(activity, 15f), ThemeHelper.dp(activity, 15f));
                ulp.rightMargin = ThemeHelper.dp(activity, 6f);
                actPill.addView(ivUndo, ulp);

                TextView btnAct = new TextView(activity);
                btnAct.setText(actionLabel);
                btnAct.setTextColor(heroFg);
                btnAct.setTextSize(13f);
                btnAct.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                actPill.addView(btnAct);

                ThemeHelper.applyPressScale(actPill);
                actPill.setOnClickListener(v -> {
                    dismissBar(bar, true);
                    onAction.run();
                });
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ThemeHelper.dp(activity, 38f));
                alp.leftMargin = ThemeHelper.dp(activity, 10f);
                bar.addView(actPill, alp);
            }

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
            int mH = ThemeHelper.dp(activity, 16f);
            lp.leftMargin = mH;
            lp.rightMargin = mH;
            lp.bottomMargin = ThemeHelper.dp(activity, 84f);

            host.addView(bar, lp);
            activeBarRef = new WeakReference<>(bar);

            bar.setAlpha(0f);
            bar.setScaleX(0.96f);
            bar.setScaleY(0.96f);
            bar.setTranslationY(ThemeHelper.dp(activity, 36f));
            bar.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationY(0f)
                    .setDuration(185L)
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
            bar.animate()
                    .alpha(0f)
                    .scaleX(0.96f)
                    .scaleY(0.96f)
                    .translationY(ThemeHelper.dp(bar.getContext(), 28f))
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
