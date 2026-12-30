package com.filey.manager.util;

import android.app.Activity;
import android.app.UiModeManager;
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

    public static void syncApplicationNightMode(Context ctx) {
        if (ctx == null || Build.VERSION.SDK_INT < 31) return;
        try {
            Context app = ctx.getApplicationContext();
            UiModeManager um = (app != null ? app : ctx).getSystemService(UiModeManager.class);
            if (um == null) return;
            int mode = AppPrefs.getThemeMode(ctx);
            int target = (mode == AppPrefs.THEME_DARK)
                    ? UiModeManager.MODE_NIGHT_YES
                    : (mode == AppPrefs.THEME_LIGHT)
                    ? UiModeManager.MODE_NIGHT_NO
                    : UiModeManager.MODE_NIGHT_AUTO;
            um.setApplicationNightMode(target);
        } catch (Throwable ignored) {}
    }

    public static boolean isSystemNightNow(Context ctx) {
        if (ctx == null) return false;
        Context app = ctx.getApplicationContext();
        int current = (app != null ? app : ctx).getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return current == Configuration.UI_MODE_NIGHT_YES;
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
            if (MotionSpec.isReducedMotion(view.getContext())) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                view.animate().cancel();
                view.animate()
                        .scaleX(0.965f)
                        .scaleY(0.965f)
                        .setDuration(85L)
                        .setInterpolator(MotionSpec.M3_EFFECTS_FAST)
                        .start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                view.animate().cancel();
                view.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(210L)
                        .setInterpolator(MotionSpec.M3_EXPRESSIVE_FAST_SPATIAL)
                        .start();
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
    public static void setSystemBarAppearance(Activity activity, boolean darkBg) {
        if (activity == null) return;
        try {
            Window window = activity.getWindow();
            if (window == null) return;
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController ctrl = window.getInsetsController();
                if (ctrl != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(darkBg ? 0 : mask, mask);
                }
            } else {
                View decor = window.getDecorView();
                if (decor != null) {
                    int flags = decor.getSystemUiVisibility();
                    if (darkBg) {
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
            }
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
    public static int getFallbackStatusBarHeight(Context ctx) {
        if (ctx == null) return 0;
        int resId = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
        int px = resId > 0 ? ctx.getResources().getDimensionPixelSize(resId) : 0;
        return Math.max(px, dp(ctx, 24));
    }

    public static void applyOverlayBarInsets(View topBar, View bottomBar) {
        if (topBar != null) {
            final int origL = topBar.getPaddingLeft();
            final int origT = topBar.getPaddingTop();
            final int origR = topBar.getPaddingRight();
            final int origB = topBar.getPaddingBottom();
            final int fallbackTop = getFallbackStatusBarHeight(topBar.getContext());
            final int[] lastValidTop = new int[]{ fallbackTop };
            // Immediately apply safe status bar clearance so topBar can never flash or clip at y=0
            topBar.setPadding(origL, origT + fallbackTop, origR, origB);
            topBar.setOnApplyWindowInsetsListener((v, insets) -> {
                int topInset = 0;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    topInset = insets.getInsetsIgnoringVisibility(
                            WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout()).top;
                } else {
                    topInset = insets.getSystemWindowInsetTop();
                }
                if (topInset > 0) {
                    lastValidTop[0] = topInset;
                }
                int safeTop = Math.max(lastValidTop[0], fallbackTop);
                int targetPadT = origT + safeTop;
                if (v.getPaddingTop() != targetPadT) {
                    v.setPadding(origL, targetPadT, origR, origB);
                }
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
            int statusBg = activity.getColor(R.color.fy_card);
            int bgNav = activity.getColor(R.color.bg_nav_bar);
            window.setStatusBarColor(statusBg);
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

    /**
     * Renders a tinted vector icon tightly centered beside the label inside any TextView pill
     * (works on match_parent, weighted, and wrap_content TextViews on API 26+ without clipping
     * or pinning the icon to the far-left edge).
     */
    public static void setCenteredIconText(android.widget.TextView tv, int iconRes, int tint,
                                           String label, int iconDp, int gapDp) {
        if (tv == null) return;
        String text = label != null ? label.replace("\uFFFC", "").trim() : "";
        tv.setCompoundDrawables(null, null, null, null);
        if (iconRes == 0) {
            tv.setText(text);
            return;
        }
        try {
            android.content.Context ctx = tv.getContext();
            android.graphics.drawable.Drawable dr = ctx.getDrawable(iconRes);
            if (dr == null) {
                tv.setText(text);
                return;
            }
            dr = dr.mutate();
            int sz = dp(ctx, iconDp);
            dr.setBounds(0, 0, sz, sz);
            dr.setTint(tint);

            final int gapPx = dp(ctx, gapDp);
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
            sb.append("\uFFFC");
            sb.setSpan(new CenteredImageSpan(dr), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (!text.isEmpty()) {
                sb.append(" ");
                sb.setSpan(new android.text.style.ReplacementSpan() {
                    @Override
                    public int getSize(android.graphics.Paint paint, CharSequence t, int start, int end,
                                       android.graphics.Paint.FontMetricsInt fm) {
                        return gapPx;
                    }
                    @Override
                    public void draw(android.graphics.Canvas canvas, CharSequence t, int start, int end,
                                     float x, int top, int y, int bottom, android.graphics.Paint paint) {
                    }
                }, 1, 2, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.append(text);
            }
            tv.setText(sb);
        } catch (Throwable t) {
            tv.setText(text);
        }
    }


    /**
     * Computes WCAG 2.1 relative luminance for any ARGB color and returns crisp dark ink
     * on light/pastel backgrounds or crisp white on dark backgrounds (guaranteed high contrast).
     */
    public static int contrastColorFor(int bgColor) {
        double r = linearizeChannel(Color.red(bgColor) / 255.0);
        double g = linearizeChannel(Color.green(bgColor) / 255.0);
        double b = linearizeChannel(Color.blue(bgColor) / 255.0);
        double lum = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        return lum > 0.36 ? 0xFF0A1F1E : 0xFFFFFFFF;
    }

    private static double linearizeChannel(double c) {
        return c <= 0.03928 ? (c / 12.92) : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /**
     * Applies WCAG-safe foreground text and compound-drawable tint for a chip/pill background.
     */
    public static void applyChipContrast(android.widget.TextView tv, int bgColor) {
        if (tv == null) return;
        int fg = contrastColorFor(bgColor);
        tv.setTextColor(fg);
        tv.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(fg));
    }

    /**
     * Builds a rounded-corner Material RippleDrawable with an exact rounded mask (zero square flash).
     */
    public static android.graphics.drawable.RippleDrawable rippleRounded(Context ctx, int fillColor, float radiusDp) {
        return rippleRoundedStroke(ctx, fillColor, 0, 0f, radiusDp);
    }

    public static android.graphics.drawable.RippleDrawable rippleRoundedStroke(
            Context ctx, int fillColor, int strokeColor, float strokeDp, float radiusDp) {
        float r = dp(ctx, radiusDp);
        GradientDrawable content = new GradientDrawable();
        content.setShape(GradientDrawable.RECTANGLE);
        content.setCornerRadius(r);
        content.setColor(fillColor);
        if (strokeDp > 0f && strokeColor != 0) {
            content.setStroke(dp(ctx, strokeDp), strokeColor);
        }
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.RECTANGLE);
        mask.setCornerRadius(r);
        mask.setColor(0xFFFFFFFF);
        int rip = ctx.getColor(R.color.bg_card_ripple);
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(rip), content, mask);
    }


    /**
     * Subtle Material 3 Expressive spring pop-in for selection check badges.
     */
    public static void popInCheck(View v) {
        if (v == null || !v.isAttachedToWindow() || !v.isLaidOut()) return;
        if (MotionSpec.isReducedMotion(v.getContext())) return;
        v.animate().cancel();
        v.setScaleX(0.80f);
        v.setScaleY(0.80f);
        v.setAlpha(0.75f);
        v.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(95L)
                .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                .start();
    }

    private static final class CenteredImageSpan extends android.text.style.ImageSpan {
        CenteredImageSpan(android.graphics.drawable.Drawable d) {
            super(d, ALIGN_BOTTOM);
        }
        @Override
        public void draw(android.graphics.Canvas canvas, CharSequence text, int start, int end,
                         float x, int top, int y, int bottom, android.graphics.Paint paint) {
            android.graphics.drawable.Drawable b = getDrawable();
            if (b == null) return;
            canvas.save();
            android.graphics.Paint.FontMetricsInt fm = paint.getFontMetricsInt();
            int transY = y + ((fm.descent + fm.ascent - b.getBounds().bottom) / 2);
            canvas.translate(x, transY);
            b.draw(canvas);
            canvas.restore();
        }
    }
}
