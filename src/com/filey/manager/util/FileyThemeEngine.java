package com.filey.manager.util;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.ImageView;

import com.filey.manager.R;

/**
 * Centralized Material 3 Expressive surface, typography, and Dual-Tone icon badge engine.
 */
public final class FileyThemeEngine {
    public static final int CAT_DOWNLOADS = 0;
    public static final int CAT_IMAGES = 1;
    public static final int CAT_VIDEOS = 2;
    public static final int CAT_AUDIO = 3;
    public static final int CAT_DOCUMENTS = 4;
    public static final int CAT_APPS = 5;
    public static final int CAT_STARRED = 6;
    public static final int CAT_SAFE = 7;
    public static final int CAT_TRASH = 8;

    private static Typeface sExoRegular;
    private static Typeface sExoMedium;
    private static Typeface sExoSemiBold;
    private static Typeface sExoBold;

    private FileyThemeEngine() {}

    public static Typeface getExo2(Context ctx, int weight) {
        if (ctx == null) return Typeface.DEFAULT;
        try {
            if (weight >= 700) {
                if (sExoBold == null) sExoBold = ctx.getResources().getFont(R.font.exo2_bold);
                return sExoBold;
            } else if (weight >= 600) {
                if (sExoSemiBold == null) sExoSemiBold = ctx.getResources().getFont(R.font.exo2_semibold);
                return sExoSemiBold;
            } else if (weight >= 500) {
                if (sExoMedium == null) sExoMedium = ctx.getResources().getFont(R.font.exo2_medium);
                return sExoMedium;
            } else {
                if (sExoRegular == null) sExoRegular = ctx.getResources().getFont(R.font.exo2_regular);
                return sExoRegular;
            }
        } catch (Throwable ignored) {
            return weight >= 600 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
        }
    }

    public static GradientDrawable rounded(Context ctx, int fillColor, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fillColor);
        gd.setCornerRadius(ThemeHelper.dp(ctx, radiusDp));
        return gd;
    }

    public static GradientDrawable roundedTop(Context ctx, int fillColor, float topRadiusDp) {
        float r = ThemeHelper.dp(ctx, topRadiusDp);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fillColor);
        gd.setCornerRadii(new float[]{r, r, r, r, 0f, 0f, 0f, 0f});
        return gd;
    }

    public static GradientDrawable roundedRight(Context ctx, int fillColor, float rightRadiusDp) {
        float r = ThemeHelper.dp(ctx, rightRadiusDp);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fillColor);
        gd.setCornerRadii(new float[]{0f, 0f, r, r, r, r, 0f, 0f});
        return gd;
    }

    public static GradientDrawable outlinedPill(Context ctx, int fillColor, int strokeColor, float strokeDp, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fillColor);
        gd.setStroke(ThemeHelper.dp(ctx, strokeDp), strokeColor);
        gd.setCornerRadius(ThemeHelper.dp(ctx, radiusDp));
        return gd;
    }

    public static int getCategoryBg(Context ctx, int cat) {
        boolean dark = ThemeHelper.isNightActive(ctx);
        switch (cat) {
            case CAT_DOWNLOADS: return Color.parseColor(dark ? "#284777" : "#DCE6F7");
            case CAT_IMAGES:    return Color.parseColor(dark ? "#73342D" : "#FBE0DD");
            case CAT_VIDEOS:    return Color.parseColor(dark ? "#693C00" : "#FBEAD2");
            case CAT_AUDIO:     return Color.parseColor(dark ? "#4F378B" : "#EAE1FA");
            case CAT_DOCUMENTS: return Color.parseColor(dark ? "#27502F" : "#DCF0DF");
            case CAT_APPS:      return dark ? AccentPalette.getHeroContainer(ctx) : AccentPalette.getSoftBg(ctx);
            case CAT_STARRED:   return Color.parseColor(dark ? "#5C3D00" : "#F9E9C8");
            case CAT_TRASH:     return Color.parseColor(dark ? "#4A1F1C" : "#FDE8E6");
            case CAT_SAFE:
            default:            return dark ? AccentPalette.getHeroContainer(ctx) : AccentPalette.getSoftBg(ctx);
        }
    }

    public static int getCategoryFg(Context ctx, int cat) {
        boolean dark = ThemeHelper.isNightActive(ctx);
        switch (cat) {
            case CAT_DOWNLOADS: return Color.parseColor(dark ? "#B8D0F5" : "#284777");
            case CAT_IMAGES:    return Color.parseColor(dark ? "#FFB4AB" : "#983830");
            case CAT_VIDEOS:    return Color.parseColor(dark ? "#FFD08A" : "#8A5000");
            case CAT_AUDIO:     return Color.parseColor(dark ? "#D6BEFF" : "#5A3B99");
            case CAT_DOCUMENTS: return Color.parseColor(dark ? "#A8DFB0" : "#275D31");
            case CAT_STARRED:   return Color.parseColor(dark ? "#FFD08A" : "#8B6A2E");
            case CAT_TRASH:     return Color.parseColor(dark ? "#FFB4AB" : "#B3261E");
            case CAT_APPS:
            case CAT_SAFE:
            default:            return dark ? AccentPalette.getHeroSubText(ctx) : AccentPalette.getAccentColor(ctx);
        }
    }

    public static void styleDualToneBadge(View badgeContainer, ImageView icon, int bgColor, int fgColor, float radiusDp, Context ctx) {
        if (ctx == null) return;
        if (badgeContainer != null) {
            badgeContainer.setBackground(rounded(ctx, bgColor, radiusDp));
        }
        if (icon != null) {
            icon.setColorFilter(fgColor);
        }
    }
}
