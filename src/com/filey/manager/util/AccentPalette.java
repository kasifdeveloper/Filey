package com.filey.manager.util;

import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ScaleDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.filey.manager.data.AppPrefs;
import com.filey.manager.ui.view.WavySeekBar;

/**
 * Filey Material 3 Expressive Accent Engine:
 * - 7 curated static accents (Teal, Sand, Sage, Blue, Lilac, Clay, Rose)
 * - Adaptive Wallpaper Theme (Android 12+ Material You Monet tonal palette +
 *   Android 8.1-11 WallpaperManager HSV tonal synthesis), fully tuned for both
 *   Light and Dark modes with O(1) cached reads.
 */
public final class AccentPalette {
    public static final int TEAL = 0;
    public static final int SAND = 1;
    public static final int SAGE = 2;
    public static final int BLUE = 3;
    public static final int LILAC = 4;
    public static final int CLAY = 5;
    public static final int ROSE = 6;

    // Legacy aliases (zero breakage across older screens during phased rollout)
    public static final int BRASS = SAND;
    public static final int SLATE = BLUE;
    public static final int MAUVE = LILAC;
    public static final int BRICK = ROSE;

    public static final String TAG_KEEP_PALETTE = "fy_keep_palette";

    public static final String[] NAMES = {
            "Teal", "Sand", "Sage", "Blue", "Lilac", "Clay", "Rose"
    };

    // Exact swatch hexes from Filey UI dark.html (Screen 20)
    private static final String[] DARK_HEX = {
            "#81D5D0", "#C9A878", "#8FAE90", "#8EA6C4", "#B094B4", "#C08A68", "#C2776B"
    };

    private static final String[] LIGHT_HEX = {
            "#006A66", "#8B6A2E", "#4C7050", "#466487", "#75577C", "#8F5838", "#98463B"
    };

    // Hero container tones (Storage card, Clean hero, Mini player, Selection dock)
    private static final String[] DARK_HERO_HEX = {
            "#00504E", "#4D3B1D", "#234427", "#233C59", "#462E4E", "#4E2E1D", "#522520"
    };

    private static final String[] LIGHT_HERO_HEX = {
            "#006A66", "#7D5E26", "#3E6142", "#3A5778", "#65496C", "#7F4D30", "#8A3D33"
    };

    // Soft active-pill / tonal container tones
    private static final String[] DARK_SOFT_HEX = {
            "#324B4A", "#3D3324", "#273829", "#263342", "#382B3D", "#3E2D24", "#402724"
    };

    private static final String[] LIGHT_SOFT_HEX = {
            "#D0ECE9", "#EFE6D5", "#DCEBDD", "#DCE6F2", "#EBE0EE", "#F2E2D8", "#F4DEDC"
    };

    private static final String[] DARK_HERO_SUB_HEX = {
            "#9DF1EC", "#F0D6A8", "#B7DFB8", "#BAD3F2", "#DFC2E5", "#F0BE9E", "#FFB4AB"
    };

    private static final String[] DARK_ON_ACCENT_HEX = {
            "#003735", "#2B1F09", "#112714", "#102033", "#26142B", "#2C1609", "#31110D"
    };

    // Static Teal XML color constants remapped dynamically by applyToTree()
    private static final int STATIC_LIGHT_HERO = 0xFF006A66;
    private static final int STATIC_DARK_HERO = 0xFF00504E;
    private static final int STATIC_DARK_ACCENT = 0xFF81D5D0;
    private static final int STATIC_LIGHT_BRIGHT = 0xFF00827D;
    private static final int STATIC_DARK_BRIGHT = 0xFF9DF1EC;
    private static final int STATIC_LIGHT_HERO_SUB = 0xFFCCF5F1;
    private static final int STATIC_LIGHT_SUB_PILL = 0xFF005754;
    private static final int STATIC_DARK_SUB_PILL = 0xFF0A3B39;
    private static final int STATIC_LIGHT_ACTIVE_PILL = 0xFFD0ECE9;
    private static final int STATIC_DARK_ACTIVE_PILL = 0xFF324B4A;
    private static final int STATIC_HERO_TRACK = 0xFF2F7471;

    private static final class DynamicPalette {
        final int lightAccent;
        final int lightHero;
        final int lightSoftBg;
        final int lightHeroSub;
        final int lightOnAccent;

        final int darkAccent;
        final int darkHero;
        final int darkSoftBg;
        final int darkHeroSub;
        final int darkOnAccent;

        final int seedSignature;

        DynamicPalette(int lightAccent, int lightHero, int lightSoftBg, int lightHeroSub, int lightOnAccent,
                       int darkAccent, int darkHero, int darkSoftBg, int darkHeroSub, int darkOnAccent,
                       int seedSignature) {
            this.lightAccent = lightAccent;
            this.lightHero = lightHero;
            this.lightSoftBg = lightSoftBg;
            this.lightHeroSub = lightHeroSub;
            this.lightOnAccent = lightOnAccent;
            this.darkAccent = darkAccent;
            this.darkHero = darkHero;
            this.darkSoftBg = darkSoftBg;
            this.darkHeroSub = darkHeroSub;
            this.darkOnAccent = darkOnAccent;
            this.seedSignature = seedSignature;
        }
    }

    private static volatile DynamicPalette sWallpaperCache;

    private AccentPalette() {}

    /** Clears cached wallpaper palette so next read re-extracts fresh colors. */
    public static void invalidateWallpaperCache() {
        sWallpaperCache = null;
    }

    /**
     * Checks whether the system wallpaper color has changed since last cache build.
     * Safe and fast to call from Activity.onResume().
     */
    public static boolean refreshWallpaperIfChanged(Context ctx) {
        if (ctx == null) return false;
        DynamicPalette prev = sWallpaperCache;
        DynamicPalette fresh = extractWallpaperPalette(ctx);
        sWallpaperCache = fresh;
        return prev != null && fresh != null && prev.seedSignature != fresh.seedSignature;
    }

    /** Returns true if Adaptive Wallpaper Theme is supported on this Android version (API 27+). */
    public static boolean isWallpaperThemeSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1;
    }

    /** Returns the live wallpaper accent color for UI preview badges (even when toggle is OFF). */
    public static int getWallpaperPreviewColor(Context ctx, boolean dark) {
        DynamicPalette dp = getOrResolveWallpaper(ctx);
        if (dp != null) {
            return dark ? dp.darkAccent : dp.lightAccent;
        }
        return Color.parseColor(dark ? DARK_HEX[TEAL] : LIGHT_HEX[TEAL]);
    }

    /** Returns the live wallpaper soft container color for UI preview badges. */
    public static int getWallpaperPreviewSoftBg(Context ctx, boolean dark) {
        DynamicPalette dp = getOrResolveWallpaper(ctx);
        if (dp != null) {
            return dark ? dp.darkSoftBg : dp.lightSoftBg;
        }
        return Color.parseColor(dark ? DARK_SOFT_HEX[TEAL] : LIGHT_SOFT_HEX[TEAL]);
    }

    /** Returns the live wallpaper on-accent color for UI preview badges. */
    public static int getWallpaperPreviewOnAccent(Context ctx, boolean dark) {
        DynamicPalette dp = getOrResolveWallpaper(ctx);
        if (dp != null) {
            return dark ? dp.darkOnAccent : dp.lightOnAccent;
        }
        return dark ? Color.parseColor(DARK_ON_ACCENT_HEX[TEAL]) : 0xFFFFFFFF;
    }

    private static DynamicPalette getOrResolveWallpaper(Context ctx) {
        DynamicPalette cached = sWallpaperCache;
        if (cached != null) return cached;
        if (ctx == null) return null;
        DynamicPalette built = extractWallpaperPalette(ctx);
        sWallpaperCache = built;
        return built;
    }

    private static DynamicPalette extractWallpaperPalette(Context ctx) {
        if (ctx == null) return null;
        Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;

        // 1. Android 12+ (API 31+): Native Material You / Monet system tonal palette (zero permissions, instant)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                int a100 = appCtx.getColor(android.R.color.system_accent1_100);
                int a200 = appCtx.getColor(android.R.color.system_accent1_200);
                int a600 = appCtx.getColor(android.R.color.system_accent1_600);
                int a700 = appCtx.getColor(android.R.color.system_accent1_700);
                int a800 = appCtx.getColor(android.R.color.system_accent1_800);
                int a900 = appCtx.getColor(android.R.color.system_accent1_900);

                // Ensure crisp contrast on Light hero container (white text over hero)
                int lightHero = ensureDarkEnoughForWhiteText(a700);
                int lightAccent = ensureDarkEnoughForLightSurface(a600);
                int lightSoftBg = ensureLightSoftSurface(a100);

                // Ensure velvety dark tonal container & luminous dark accent
                int darkAccent = ensureLuminousForDarkSurface(a200);
                int darkHero = ensureRichDarkHero(a800);
                int darkSoftBg = blend(darkHero, 0xFF1E2226, 0.34f);
                int darkHeroSub = a100;
                int darkOnAccent = ensureDeepOnAccent(a900);

                int sig = a600 ^ (a200 << 1) ^ (a800 << 2);
                return new DynamicPalette(
                        lightAccent, lightHero, lightSoftBg, 0xE6FFFFFF, 0xFFFFFFFF,
                        darkAccent, darkHero, darkSoftBg, darkHeroSub, darkOnAccent,
                        sig);
            } catch (Throwable ignored) {}
        }

        // 2. Android 8.1 - 11 (API 27-30): WallpaperManager.getWallpaperColors (zero permissions)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            try {
                WallpaperManager wm = WallpaperManager.getInstance(appCtx);
                if (wm != null) {
                    WallpaperColors wc = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
                    if (wc != null && wc.getPrimaryColor() != null) {
                        int seed = wc.getPrimaryColor().toArgb();
                        float[] hsv = new float[3];
                        Color.colorToHSV(seed, hsv);
                        // If primary is nearly gray, prefer a more colorful secondary if available
                        if (hsv[1] < 0.14f && wc.getSecondaryColor() != null) {
                            int sec = wc.getSecondaryColor().toArgb();
                            float[] shsv = new float[3];
                            Color.colorToHSV(sec, shsv);
                            if (shsv[1] > hsv[1] + 0.08f) {
                                seed = sec;
                                hsv = shsv;
                            }
                        }
                        return buildFromSeedHsv(hsv[0], hsv[1], seed);
                    }
                }
            } catch (Throwable ignored) {}
        }

        // 3. Fallback to Teal if device provides no wallpaper colors
        return new DynamicPalette(
                Color.parseColor(LIGHT_HEX[TEAL]),
                Color.parseColor(LIGHT_HERO_HEX[TEAL]),
                Color.parseColor(LIGHT_SOFT_HEX[TEAL]),
                0xE6FFFFFF,
                0xFFFFFFFF,
                Color.parseColor(DARK_HEX[TEAL]),
                Color.parseColor(DARK_HERO_HEX[TEAL]),
                Color.parseColor(DARK_SOFT_HEX[TEAL]),
                Color.parseColor(DARK_HERO_SUB_HEX[TEAL]),
                Color.parseColor(DARK_ON_ACCENT_HEX[TEAL]),
                0x006A66);
    }

    private static DynamicPalette buildFromSeedHsv(float hue, float rawSat, int seed) {
        // Keep neutral wallpapers tasteful (slate-tinted) and vivid wallpapers well-balanced
        float sat = rawSat < 0.08f ? 0.16f : Math.min(0.74f, Math.max(0.28f, rawSat));

        int lightAccent = Color.HSVToColor(new float[]{hue, Math.min(0.72f, Math.max(0.36f, sat)), 0.48f});
        int lightHero = Color.HSVToColor(new float[]{hue, Math.min(0.74f, Math.max(0.38f, sat)), 0.42f});
        int lightSoftBg = Color.HSVToColor(new float[]{hue, Math.min(0.20f, Math.max(0.08f, sat * 0.28f)), 0.94f});

        int darkAccent = Color.HSVToColor(new float[]{hue, Math.min(0.42f, Math.max(0.22f, sat * 0.62f)), 0.84f});
        int darkHero = Color.HSVToColor(new float[]{hue, Math.min(0.56f, Math.max(0.28f, sat * 0.74f)), 0.34f});
        int darkSoftBg = Color.HSVToColor(new float[]{hue, Math.min(0.34f, Math.max(0.18f, sat * 0.46f)), 0.27f});
        int darkHeroSub = Color.HSVToColor(new float[]{hue, Math.min(0.34f, Math.max(0.18f, sat * 0.46f)), 0.94f});
        int darkOnAccent = Color.HSVToColor(new float[]{hue, Math.min(0.62f, Math.max(0.32f, sat * 0.78f)), 0.20f});

        return new DynamicPalette(
                lightAccent, lightHero, lightSoftBg, 0xE6FFFFFF, 0xFFFFFFFF,
                darkAccent, darkHero, darkSoftBg, darkHeroSub, darkOnAccent,
                seed);
    }

    private static float relativeLuminance(int color) {
        return (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f;
    }

    private static int ensureDarkEnoughForWhiteText(int color) {
        if (relativeLuminance(color) > 0.44f) {
            return blend(color, 0xFF000000, 0.28f);
        }
        return color;
    }

    private static int ensureDarkEnoughForLightSurface(int color) {
        if (relativeLuminance(color) > 0.50f) {
            return blend(color, 0xFF000000, 0.22f);
        }
        return color;
    }

    private static int ensureLightSoftSurface(int color) {
        if (relativeLuminance(color) < 0.84f) {
            return blend(color, 0xFFFFFFFF, 0.35f);
        }
        return color;
    }

    private static int ensureLuminousForDarkSurface(int color) {
        if (relativeLuminance(color) < 0.62f) {
            return blend(color, 0xFFFFFFFF, 0.28f);
        }
        return color;
    }

    private static int ensureRichDarkHero(int color) {
        float lum = relativeLuminance(color);
        if (lum > 0.34f) return blend(color, 0xFF000000, 0.32f);
        if (lum < 0.12f) return blend(color, 0xFFFFFFFF, 0.12f);
        return color;
    }

    private static int ensureDeepOnAccent(int color) {
        if (relativeLuminance(color) > 0.24f) {
            return blend(color, 0xFF000000, 0.40f);
        }
        return color;
    }

    private static boolean useWallpaper(Context ctx) {
        return ctx != null && AppPrefs.isWallpaperThemeEnabled(ctx);
    }

    public static int getAccentColor(Context ctx) {
        boolean dark = ThemeHelper.isNightActive(ctx);
        if (useWallpaper(ctx)) {
            DynamicPalette dp = getOrResolveWallpaper(ctx);
            if (dp != null) return dark ? dp.darkAccent : dp.lightAccent;
        }
        int idx = clamp(AppPrefs.getAccentIndex(ctx));
        return Color.parseColor(dark ? DARK_HEX[idx] : LIGHT_HEX[idx]);
    }

    public static int getAccentColor(int index, boolean dark) {
        int idx = clamp(index);
        return Color.parseColor(dark ? DARK_HEX[idx] : LIGHT_HEX[idx]);
    }

    public static int getHeroContainer(Context ctx) {
        boolean dark = ThemeHelper.isNightActive(ctx);
        if (useWallpaper(ctx)) {
            DynamicPalette dp = getOrResolveWallpaper(ctx);
            if (dp != null) return dark ? dp.darkHero : dp.lightHero;
        }
        int idx = clamp(AppPrefs.getAccentIndex(ctx));
        return Color.parseColor(dark ? DARK_HERO_HEX[idx] : LIGHT_HERO_HEX[idx]);
    }

    public static int getHeroContainer(int index, boolean dark) {
        int idx = clamp(index);
        return Color.parseColor(dark ? DARK_HERO_HEX[idx] : LIGHT_HERO_HEX[idx]);
    }

    public static int getHeroSubText(Context ctx) {
        boolean dark = ThemeHelper.isNightActive(ctx);
        if (useWallpaper(ctx)) {
            DynamicPalette dp = getOrResolveWallpaper(ctx);
            if (dp != null) return dark ? dp.darkHeroSub : dp.lightHeroSub;
        }
        int idx = clamp(AppPrefs.getAccentIndex(ctx));
        return dark
                ? Color.parseColor(DARK_HERO_SUB_HEX[idx])
                : Color.parseColor("#E6FFFFFF");
    }

    public static int getSoftBg(Context ctx) {
        boolean dark = ThemeHelper.isNightActive(ctx);
        if (useWallpaper(ctx)) {
            DynamicPalette dp = getOrResolveWallpaper(ctx);
            if (dp != null) return dark ? dp.darkSoftBg : dp.lightSoftBg;
        }
        int idx = clamp(AppPrefs.getAccentIndex(ctx));
        return Color.parseColor(dark ? DARK_SOFT_HEX[idx] : LIGHT_SOFT_HEX[idx]);
    }

    public static int getOnAccentColor(Context ctx) {
        boolean dark = ThemeHelper.isNightActive(ctx);
        if (useWallpaper(ctx)) {
            DynamicPalette dp = getOrResolveWallpaper(ctx);
            if (dp != null) return dark ? dp.darkOnAccent : dp.lightOnAccent;
        }
        int idx = clamp(AppPrefs.getAccentIndex(ctx));
        return dark
                ? Color.parseColor(DARK_ON_ACCENT_HEX[idx])
                : 0xFFFFFFFF;
    }

    /** High-contrast primary CTA pill fill placed INSIDE a colored hero banner. */
    public static int getHeroActionBg(Context ctx) {
        return ThemeHelper.isNightActive(ctx) ? getAccentColor(ctx) : 0xFFFFFFFF;
    }

    /** High-contrast icon/label tint inside a hero CTA pill. */
    public static int getHeroActionFg(Context ctx) {
        return ThemeHelper.isNightActive(ctx) ? getOnAccentColor(ctx) : getHeroContainer(ctx);
    }

    /** High-contrast gauge/progress-bar fill drawn INSIDE a colored hero banner. */
    public static int getHeroGaugeAccent(Context ctx) {
        return ThemeHelper.isNightActive(ctx) ? getAccentColor(ctx) : 0xFFFFFFFF;
    }

    /** Harmonious translucent progress/ring track drawn INSIDE a colored hero banner. */
    public static int getHeroTrack(Context ctx) {
        return ThemeHelper.isNightActive(ctx)
                ? blend(getHeroContainer(ctx), 0xFFFFFFFF, 0.24f)
                : 0x45FFFFFF;
    }

    /** Bright elevated squircle/button tone placed INSIDE a colored hero banner. */
    public static int getHeroBright(Context ctx) {
        return ThemeHelper.isNightActive(ctx)
                ? getAccentColor(ctx)
                : blend(getHeroContainer(ctx), 0xFFFFFFFF, 0.16f);
    }

    /** Recessed secondary pill tone placed INSIDE a colored hero banner. */
    public static int getHeroSubPill(Context ctx) {
        return blend(getHeroContainer(ctx), 0xFF000000, 0.18f);
    }

    public static String getAccentName(int index) {
        return NAMES[clamp(index)];
    }

    /** Returns "Wallpaper" when Adaptive Wallpaper Theme is enabled, else the manual accent name. */
    public static String getActiveAccentName(Context ctx) {
        if (useWallpaper(ctx)) return "Wallpaper";
        return getAccentName(AppPrefs.getAccentIndex(ctx));
    }

    /**
     * Dynamically remaps static Teal XML colors/drawables across a view hierarchy
     * to the active AccentPalette (including Adaptive Wallpaper Theme) so every screen,
     * dock, button, and badge adapts immediately with zero XML duplication.
     */
    public static void applyToTree(View root) {
        if (root == null) return;
        Context ctx = root.getContext();
        if (ctx == null) return;
        if (!useWallpaper(ctx) && clamp(AppPrefs.getAccentIndex(ctx)) == TEAL) return;

        int accent = getAccentColor(ctx);
        int heroBg = getHeroContainer(ctx);
        int heroSub = getHeroSubText(ctx);
        int heroBright = getHeroBright(ctx);
        int heroSubPill = getHeroSubPill(ctx);
        int softBg = getSoftBg(ctx);
        int heroTrack = getHeroTrack(ctx);

        recolorView(root, accent, heroBg, heroSub, heroBright, heroSubPill, softBg, heroTrack);
    }

    private static void recolorView(View v, int accent, int heroBg, int heroSub,
                                    int heroBright, int heroSubPill, int softBg, int heroTrack) {
        if (v == null) return;
        Object tag = v.getTag();
        if (TAG_KEEP_PALETTE.equals(tag)) return;

        Drawable bg = v.getBackground();
        if (bg != null) {
            recolorDrawable(bg, accent, heroBg, heroSub, heroBright, heroSubPill, softBg, heroTrack);
        }

        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            int tc = tv.getCurrentTextColor();
            if (tc == STATIC_LIGHT_HERO || tc == STATIC_DARK_ACCENT) {
                tv.setTextColor(accent);
            } else if (tc == STATIC_LIGHT_HERO_SUB || tc == STATIC_DARK_BRIGHT) {
                tv.setTextColor(heroSub);
            }
        }

        if (v instanceof ImageView) {
            ImageView iv = (ImageView) v;
            ColorStateList tint = iv.getImageTintList();
            if (tint != null) {
                int c = tint.getDefaultColor();
                if (c == STATIC_LIGHT_HERO || c == STATIC_DARK_ACCENT) {
                    iv.setImageTintList(ColorStateList.valueOf(accent));
                } else if (c == STATIC_LIGHT_HERO_SUB || c == STATIC_DARK_BRIGHT) {
                    iv.setImageTintList(ColorStateList.valueOf(heroSub));
                }
            }
        }

        if (v instanceof SeekBar && !(v instanceof WavySeekBar)) {
            SeekBar sb = (SeekBar) v;
            if (sb.getProgressDrawable() != null) {
                recolorDrawable(sb.getProgressDrawable(), accent, heroBg, heroSub, heroBright, heroSubPill, softBg, heroTrack);
            }
            sb.setThumbTintList(ColorStateList.valueOf(accent));
        }

        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0, n = vg.getChildCount(); i < n; i++) {
                recolorView(vg.getChildAt(i), accent, heroBg, heroSub, heroBright, heroSubPill, softBg, heroTrack);
            }
        }
    }

    private static void recolorDrawable(Drawable d, int accent, int heroBg, int heroSub,
                                        int heroBright, int heroSubPill, int softBg, int heroTrack) {
        if (d == null) return;
        if (d instanceof GradientDrawable) {
            GradientDrawable gd = (GradientDrawable) d;
            ColorStateList csl = gd.getColor();
            if (csl != null) {
                int c = csl.getDefaultColor();
                int mapped = mapStaticTealColor(c, accent, heroBg, heroSub, heroBright, heroSubPill, softBg, heroTrack);
                if (mapped != c) {
                    gd.mutate();
                    gd.setColor(mapped);
                }
            }
        } else if (d instanceof RippleDrawable) {
            RippleDrawable rd = (RippleDrawable) d.mutate();
            for (int i = 0, n = rd.getNumberOfLayers(); i < n; i++) {
                recolorDrawable(rd.getDrawable(i), accent, heroBg, heroSub, heroBright, heroSubPill, softBg, heroTrack);
            }
        } else if (d instanceof LayerDrawable) {
            LayerDrawable ld = (LayerDrawable) d.mutate();
            for (int i = 0, n = ld.getNumberOfLayers(); i < n; i++) {
                recolorDrawable(ld.getDrawable(i), accent, heroBg, heroSub, heroBright, heroSubPill, softBg, heroTrack);
            }
        } else if (d instanceof InsetDrawable) {
            recolorDrawable(((InsetDrawable) d).getDrawable(), accent, heroBg, heroSub, heroBright, heroSubPill, softBg, heroTrack);
        } else if (d instanceof ClipDrawable) {
            recolorDrawable(((ClipDrawable) d).getDrawable(), accent, heroBg, heroSub, heroBright, heroSubPill, softBg, heroTrack);
        } else if (d instanceof ScaleDrawable) {
            recolorDrawable(((ScaleDrawable) d).getDrawable(), accent, heroBg, heroSub, heroBright, heroSubPill, softBg, heroTrack);
        }
    }

    private static int mapStaticTealColor(int c, int accent, int heroBg, int heroSub,
                                          int heroBright, int heroSubPill, int softBg, int heroTrack) {
        if (c == STATIC_LIGHT_HERO || c == STATIC_DARK_HERO) return heroBg;
        if (c == STATIC_DARK_ACCENT) return accent;
        if (c == STATIC_LIGHT_BRIGHT) return heroBright;
        if (c == STATIC_DARK_BRIGHT) return heroSub;
        if (c == STATIC_LIGHT_SUB_PILL || c == STATIC_DARK_SUB_PILL) return heroSubPill;
        if (c == STATIC_LIGHT_ACTIVE_PILL || c == STATIC_DARK_ACTIVE_PILL) return softBg;
        if (c == STATIC_HERO_TRACK) return heroTrack;
        return c;
    }

    private static int blend(int c1, int c2, float ratio) {
        float inv = 1f - ratio;
        int a = Math.round(Color.alpha(c1) * inv + Color.alpha(c2) * ratio);
        int r = Math.round(Color.red(c1) * inv + Color.red(c2) * ratio);
        int g = Math.round(Color.green(c1) * inv + Color.green(c2) * ratio);
        int b = Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio);
        return Color.argb(a, r, g, b);
    }

    private static int clamp(int index) {
        if (index < 0 || index >= NAMES.length) return 0;
        return index;
    }
}
