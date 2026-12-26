package com.filey.manager.util;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.ImageView;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;

public final class ThemeHelper {
    private ThemeHelper() {}

    public static Context wrap(Context base) {
        if (base == null) return null;
        try {
            int mode = AppPrefs.getThemeMode(base);
            int textScale = AppPrefs.getTextScaleIndex(base);
            if (mode == AppPrefs.THEME_SYSTEM && textScale == AppPrefs.TEXT_DEFAULT) {
                return base;
            }
            Configuration config = new Configuration(base.getResources().getConfiguration());
            if (mode != AppPrefs.THEME_SYSTEM) {
                int nightFlag = (mode == AppPrefs.THEME_DARK)
                        ? Configuration.UI_MODE_NIGHT_YES
                        : Configuration.UI_MODE_NIGHT_NO;
                config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | nightFlag;
            }
            if (textScale != AppPrefs.TEXT_DEFAULT) {
                config.fontScale = AppPrefs.getFontScaleMultiplier(base);
            }
            return base.createConfigurationContext(config);
        } catch (Throwable ignored) {
            return base;
        }
    }

    public static boolean isNightActive(Context ctx) {
        int mode = AppPrefs.getThemeMode(ctx);
        if (mode == AppPrefs.THEME_DARK) return true;
        if (mode == AppPrefs.THEME_LIGHT) return false;
        int current = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return current == Configuration.UI_MODE_NIGHT_YES;
    }

    public static int dp(Context ctx, float value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    /**
     * Adds a subtle tactile flagship micro-press scale (0.97x) without intercepting clicks or ripples.
     */
    public static void applyPressScale(View v) {
        if (v == null) return;
        v.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(85L).start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(135L).start();
            }
            return false;
        });
    }

    /**
     * Styles a squircle icon badge with a soft translucent tint + subtle specular rim,
     * and tints its Lucide icon to the matching accent color.
     */
    public static void tintBadge(View badge, ImageView icon, int accentColor, Context ctx) {
        if (ctx == null) return;
        boolean dark = isNightActive(ctx);
        int fillAlpha = dark ? 38 : 28;
        int rimAlpha = dark ? 68 : 48;
        if (badge != null) {
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.RECTANGLE);
            gd.setCornerRadius(dp(ctx, 12f));
            gd.setColor(withAlpha(accentColor, fillAlpha));
            gd.setStroke(dp(ctx, 1f), withAlpha(accentColor, rimAlpha));
            badge.setBackground(gd);
        }
        if (icon != null) {
            icon.setColorFilter(accentColor);
        }
    }

    /**
     * Styles a rounded pill container with a soft accent tint + luminous rim.
     */
    public static void tintAccentPill(View view, int accentColor, Context ctx) {
        if (view == null || ctx == null) return;
        boolean dark = isNightActive(ctx);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setCornerRadius(dp(ctx, 24f));
        gd.setColor(withAlpha(accentColor, dark ? 44 : 32));
        gd.setStroke(dp(ctx, 1f), withAlpha(accentColor, dark ? 90 : 64));
        view.setBackground(gd);
    }

    public static int withAlpha(int color, int alpha) {
        return Color.argb(Math.max(0, Math.min(255, alpha)),
                Color.red(color), Color.green(color), Color.blue(color));
    }

    /**
     * Toggles true edge-to-edge immersive fullscreen (hiding both Status Bar & Navigation Bar
     * and extending into display cutouts on Android 9-15). Uses WindowInsetsController on API 30+.
     */
    /**
     * Enables locked edge-to-edge layout ONCE in onCreate() so toggling system bar visibility
     * never resizes the window frame, never causes screen fluctuation, and never double-pads top bars.
     */
    @SuppressWarnings("deprecation")
    public static void enableEdgeToEdge(Activity activity) {
        if (activity == null) return;
        try {
            Window window = activity.getWindow();
            if (window == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.setDecorFitsSystemWindows(false);
                WindowManager.LayoutParams lp = window.getAttributes();
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                window.setAttributes(lp);
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    WindowManager.LayoutParams lp = window.getAttributes();
                    lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                    window.setAttributes(lp);
                }
                View decor = window.getDecorView();
                if (decor != null) {
                    int flags = decor.getSystemUiVisibility();
                    flags |= View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
                    decor.setSystemUiVisibility(flags);
                }
            }
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    public static void setImmersiveFullscreen(Activity activity, boolean immersive) {
        if (activity == null) return;
        try {
            Window window = activity.getWindow();
            if (window == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController ctrl = window.getInsetsController();
                if (ctrl != null) {
                    ctrl.setSystemBarsBehavior(
                            WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    int types = WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars();
                    if (immersive) {
                        ctrl.hide(types);
                    } else {
                        ctrl.show(types);
                    }
                }
            } else {
                View decor = window.getDecorView();
                if (decor == null) return;
                int base = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
                if (immersive) {
                    decor.setSystemUiVisibility(
                            base
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
                } else {
                    int flags = base;
                    if (!isNightActive(activity)) {
                        flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                        }
                    }
                    decor.setSystemUiVisibility(flags);
                }
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Applies live system-bar + display-cutout insets only to floating overlay chrome bars,
     * allowing the underlying image/PDF canvas to bleed 100% edge-to-edge with zero top black bar.
     */
    @SuppressWarnings("deprecation")
    public static void applyOverlayBarInsets(View topBar, View bottomBar) {
        if (topBar != null) {
            final int origL = topBar.getPaddingLeft();
            final int origT = topBar.getPaddingTop();
            final int origR = topBar.getPaddingRight();
            final int origB = topBar.getPaddingBottom();
            topBar.setOnApplyWindowInsetsListener((v, insets) -> {
                int topInset;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    topInset = insets.getInsetsIgnoringVisibility(
                            WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout()).top;
                } else {
                    topInset = insets.getSystemWindowInsetTop();
                }
                v.setPadding(origL, origT + topInset, origR, origB);
                return insets;
            });
            topBar.requestApplyInsets();
        }
        if (bottomBar != null) {
            final android.view.ViewGroup.LayoutParams rawLp = bottomBar.getLayoutParams();
            if (rawLp instanceof android.view.ViewGroup.MarginLayoutParams) {
                final int origBottomMargin = ((android.view.ViewGroup.MarginLayoutParams) rawLp).bottomMargin;
                bottomBar.setOnApplyWindowInsetsListener((v, insets) -> {
                    int botInset;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        botInset = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom;
                    } else {
                        botInset = insets.getSystemWindowInsetBottom();
                    }
                    android.view.ViewGroup.LayoutParams lp = v.getLayoutParams();
                    if (lp instanceof android.view.ViewGroup.MarginLayoutParams) {
                        android.view.ViewGroup.MarginLayoutParams mlp = (android.view.ViewGroup.MarginLayoutParams) lp;
                        int target = origBottomMargin + botInset;
                        if (mlp.bottomMargin != target) {
                            mlp.bottomMargin = target;
                            v.setLayoutParams(mlp);
                        }
                    }
                    return insets;
                });
                bottomBar.requestApplyInsets();
            }
        }
    }

    @SuppressWarnings("deprecation")
    public static void applySystemBars(Activity activity) {
        if (activity == null) return;
        try {
            Window window = activity.getWindow();
            if (window == null) return;
            boolean dark = isNightActive(activity);
            int bgPrimary = activity.getColor(R.color.bg_primary);
            int bgNav = activity.getColor(R.color.bg_nav_bar);
            window.setStatusBarColor(bgPrimary);
            window.setNavigationBarColor(bgNav);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController ctrl = window.getInsetsController();
                if (ctrl != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(dark ? 0 : mask, mask);
                }
            } else {
                View decor = window.getDecorView();
                if (decor == null) return;
                int flags = decor.getSystemUiVisibility();
                if (dark) {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    }
                } else {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    }
                }
                decor.setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {}
    }
}
