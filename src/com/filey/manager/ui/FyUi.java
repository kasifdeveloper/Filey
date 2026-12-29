package com.filey.manager.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FileyThemeEngine;
import com.filey.manager.util.ThemeHelper;

/**
 * Filey v8.0.0 Unified Expressive UI Primitives (Zero AndroidX).
 * Exact 1:1 pure-Java builder layer from Filey-AI-handoff-java/Ui.java,
 * upgraded to be fully Dark/Light + 7-AccentPalette dynamic.
 */
public final class FyUi {
    public static final int BG = 0xFF0B1211;
    public static final int SURFACE_LOW = 0xFF131C1B;
    public static final int SURFACE = 0xFF151E1D;
    public static final int SURFACE_MID = 0xFF1C2423;
    public static final int HIGH = 0xFF1F2928;
    public static final int SHEET = 0xFF18211F;
    public static final int PRIMARY = 0xFF81D5D0;
    public static final int ON_PRIMARY = 0xFF003735;
    public static final int ON_PRIMARY_DEEP = 0xFF00201F;
    public static final int CONTAINER = 0xFF00504E;
    public static final int CONTAINER_ALT = 0xFF0A3B39;
    public static final int ON_CONTAINER = 0xFF9DF1EC;
    public static final int ON_HERO = 0xFFEAFFFD;
    public static final int TEXT = 0xFFDDE4E2;
    public static final int MUTED = 0xFFBEC9C7;
    public static final int MUTED_DIM = 0xFF6F7977;
    public static final int TRACK = 0xFF324B4A;
    public static final int TRACK_ALT = 0xFF3B5654;
    public static final int RING_TRACK = 0xFF2F7471;
    public static final int ERROR = 0xFFFFB4AB;
    public static final int ERROR_CONTAINER = 0xFF4A1F1C;
    public static final int WARN = 0xFFFFDEA6;
    public static final int WARN_CONTAINER = 0xFF4A3200;
    public static final int INFO_BLUE = 0xFFA8C8FF;
    public static final int SUCCESS_GREEN = 0xFFA0D6A4;

    // Exact Category Tones from design-tokens.txt
    public static final int TONE_DOWNLOADS = 0xFF284777;
    public static final int TONE_IMAGES = 0xFF73342D;
    public static final int TONE_VIDEOS = 0xFF693C00;
    public static final int TONE_AUDIO = 0xFF4F378B;
    public static final int TONE_DOCUMENTS = 0xFF27502F;
    public static final int TONE_APPS = 0xFF00504E;

    public static final int[] TONES = {
            TONE_DOWNLOADS, TONE_IMAGES, TONE_VIDEOS, TONE_AUDIO, TONE_DOCUMENTS, TONE_APPS
    };

    private FyUi() {}

    // ---- Theme-aware dynamic color getters ----

    public static boolean isDark(Context c) {
        return ThemeHelper.isNightActive(c);
    }

    public static int bg(Context c) {
        return c.getColor(R.color.bg_primary);
    }

    public static int surface(Context c) {
        return c.getColor(R.color.fy_card);
    }

    public static int surfaceHigh(Context c) {
        return c.getColor(R.color.fy_pill);
    }

    public static int sheetBg(Context c) {
        return c.getColor(R.color.fy_sheet);
    }

    public static int textPrimary(Context c) {
        return c.getColor(R.color.text_primary);
    }

    public static int textMuted(Context c) {
        return c.getColor(R.color.text_secondary);
    }

    public static int accent(Context c) {
        return AccentPalette.getAccentColor(c);
    }

    public static int onAccent(Context c) {
        return c.getColor(R.color.fy_on_accent_deep);
    }

    public static int heroBg(Context c) {
        return AccentPalette.getHeroContainer(c);
    }

    public static int onHeroBg(Context c) {
        return AccentPalette.getHeroSubText(c);
    }

    public static int softBg(Context c) {
        return AccentPalette.getSoftBg(c);
    }

    public static int track(Context c) {
        return c.getColor(R.color.fy_wave_track);
    }

    public static int errorColor(Context c) {
        return c.getColor(R.color.fy_danger_fg);
    }

    public static int errorContainer(Context c) {
        return c.getColor(R.color.fy_danger_bg);
    }

    public static int rippleColor(Context c) {
        return c.getColor(R.color.fy_ripple);
    }

    // ---- Units & Typography ----

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static Typeface font(Context c, boolean isBold) {
        return FileyThemeEngine.getExo2(c, isBold ? 700 : 400);
    }

    // ---- Drawables ----

    public static Drawable shape(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return new RippleDrawable(ColorStateList.valueOf(rippleColor(c)), g, null);
    }

    public static GradientDrawable box(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static GradientDrawable solid(Context c, int color, float radiusDp) {
        return box(c, color, radiusDp);
    }

    public static GradientDrawable outlined(Context c, int fill, int stroke, float strokeDp, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setStroke(dp(c, strokeDp), stroke);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static Drawable outlined(Context c, int fill, int stroke, float strokeDp, float radiusDp, boolean ripple) {
        GradientDrawable g = outlined(c, fill, stroke, strokeDp, radiusDp);
        return ripple ? new RippleDrawable(ColorStateList.valueOf(rippleColor(c)), g, null) : g;
    }

    public static GradientDrawable topRounded(Context c, int color, float topRadiusDp) {
        float r = dp(c, topRadiusDp);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadii(new float[]{r, r, r, r, 0f, 0f, 0f, 0f});
        return g;
    }

    public static GradientDrawable rightRounded(Context c, int color, float radiusDp) {
        float r = dp(c, radiusDp);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadii(new float[]{0f, 0f, r, r, r, r, 0f, 0f});
        return g;
    }

    public static Drawable accentPill(Context c, boolean active, float radiusDp) {
        int bg = active ? AccentPalette.getAccentColor(c) : c.getColor(R.color.fy_card);
        return shape(c, bg, radiusDp);
    }

    // ---- Primitive Views ----

    public static TextView text(Context c, String s, float sp, int color, boolean isBold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(font(c, isBold));
        t.setIncludeFontPadding(false);
        return t;
    }

    public static TextView singleLine(Context c, String s, float sp, int color, boolean isBold) {
        TextView t = text(c, s, sp, color, isBold);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    public static ImageView icon(Context c, int res, int color) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        if (color != 0) v.setImageTintList(ColorStateList.valueOf(color));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return v;
    }

    public static ImageView iconBadge(Context c, int res, int fg, int bg, int boxDp, float radiusDp, int iconDp) {
        ImageView v = icon(c, res, fg);
        if (bg != Color.TRANSPARENT) {
            v.setBackground(shape(c, bg, radiusDp));
        }
        int pad = dp(c, (boxDp - iconDp) / 2f);
        v.setPadding(pad, pad, pad, pad);
        return v;
    }

    public static ImageView iconButton(Context c, int res, int fg, int bg, int sizeDp, float radiusDp,
                                       String desc, View.OnClickListener click) {
        int s = Math.max(44, sizeDp);
        ImageView v = iconBadge(c, res, fg, bg, s, radiusDp, 22);
        return tap(v, desc, click);
    }

    // ---- Layout Containers & Params ----

    public static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static HorizontalScrollView hScroll(Context c, View content) {
        HorizontalScrollView hsv = new HorizontalScrollView(c);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipChildren(false);
        hsv.setClipToPadding(false);
        hsv.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        return hsv;
    }

    public static LinearLayout.LayoutParams lp(Context c, int wDp, int hDp, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                wDp < 0 ? wDp : dp(c, wDp),
                hDp < 0 ? hDp : dp(c, hDp));
        p.topMargin = dp(c, topDp);
        return p;
    }

    public static LinearLayout.LayoutParams lp(Context c, int wDp, int hDp, int leftDp, int topDp, int rightDp, int bottomDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                wDp < 0 ? wDp : dp(c, wDp),
                hDp < 0 ? hDp : dp(c, hDp));
        p.setMargins(dp(c, leftDp), dp(c, topDp), dp(c, rightDp), dp(c, bottomDp));
        return p;
    }

    public static LinearLayout.LayoutParams weight(Context c, int hDp, float w, int leftDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, hDp < 0 ? hDp : dp(c, hDp), w);
        p.leftMargin = dp(c, leftDp);
        return p;
    }

    public static <T extends View> T tap(T v, String desc, View.OnClickListener click) {
        if (desc != null) v.setContentDescription(desc);
        if (click != null) v.setOnClickListener(click);
        return v;
    }

    // ---- Shared Composite Components ----

    public static LinearLayout pill(Context c, int iconRes, String label, int bg, int fg, int heightDp,
                                    View.OnClickListener click) {
        LinearLayout p = row(c);
        p.setGravity(Gravity.CENTER);
        p.setBackground(shape(c, bg, heightDp / 2f));
        p.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        if (iconRes != 0) {
            p.addView(icon(c, iconRes, fg), lp(c, 18, 18, 0));
        }
        TextView t = singleLine(c, label, 13.5f, fg, true);
        if (iconRes != 0) t.setPadding(dp(c, 8), 0, 0, 0);
        p.addView(t);
        return tap(p, label, click);
    }

    /** Compact unclipped filter chip (32dp sleek height, 12dp radius, AccentPalette-synced). */
    public static LinearLayout chip(Context c, String label, boolean selected, int trailingIcon,
                                    View.OnClickListener click) {
        LinearLayout ch = row(c);
        ch.setGravity(Gravity.CENTER);
        int bg = selected ? softBg(c) : surface(c);
        int fg = selected ? onHeroBg(c) : textPrimary(c);
        if (!isDark(c) && selected) fg = accent(c);
        ch.setBackground(selected
                ? shape(c, bg, 12)
                : outlined(c, bg, track(c), 1, 12, true));
        ch.setPadding(dp(c, 13), 0, dp(c, trailingIcon != 0 ? 10 : 13), 0);
        ch.addView(singleLine(c, label, 12.5f, fg, selected));
        if (trailingIcon != 0) {
            ch.addView(icon(c, trailingIcon, fg), lp(c, 15, 15, 4, 0, 0, 0));
        }
        ch.setMinimumHeight(dp(c, 32));
        return tap(ch, label, click);
    }

    public static View sheetHandle(Context c) {
        View h = new View(c);
        h.setBackground(solid(c, isDark(c) ? MUTED_DIM : 0xFFAAB5B3, 2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, 36), dp(c, 4));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = dp(c, 14);
        h.setLayoutParams(lp);
        return h;
    }

    public static void clipRounded(View v, float radiusDp) {
        final float r = dp(v.getContext(), radiusDp);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    public static View divider(Context c) {
        View d = new View(c);
        d.setBackgroundColor(c.getColor(R.color.divider));
        d.setAlpha(0.45f);
        d.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1));
        return d;
    }
}
