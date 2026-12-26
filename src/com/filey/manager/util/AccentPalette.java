package com.filey.manager.util;

import android.content.Context;
import android.graphics.Color;

import com.filey.manager.data.AppPrefs;

public final class AccentPalette {
    public static final int BRASS = 0;
    public static final int SAGE = 1;
    public static final int SLATE = 2;
    public static final int MAUVE = 3;
    public static final int CLAY = 4;
    public static final int BRICK = 5;

    public static final String[] NAMES = {
            "Brass", "Sage", "Slate", "Mauve", "Clay", "Brick"
    };

    private static final String[] DARK_HEX = {
            "#C7A97B", "#8CA891", "#8FA6C0", "#AC93B3", "#BF8C6A", "#B06B5E"
    };

    private static final String[] LIGHT_HEX = {
            "#8B6A2E", "#5E7A63", "#5C7590", "#7C6285", "#9A6543", "#9C4B3D"
    };

    private static final String[] DARK_SOFT_HEX = {
            "#2A241A", "#1E2620", "#1E242B", "#262028", "#2A211B", "#291E1C"
    };

    private static final String[] LIGHT_SOFT_HEX = {
            "#EFE6D5", "#E4ECE6", "#E3E9F0", "#ECE5EF", "#F1E5DC", "#F2E2DF"
    };

    private AccentPalette() {}

    public static int getAccentColor(Context ctx) {
        int idx = clamp(AppPrefs.getAccentIndex(ctx));
        return Color.parseColor(ThemeHelper.isNightActive(ctx) ? DARK_HEX[idx] : LIGHT_HEX[idx]);
    }

    public static int getAccentColor(int index, boolean dark) {
        int idx = clamp(index);
        return Color.parseColor(dark ? DARK_HEX[idx] : LIGHT_HEX[idx]);
    }

    public static int getSoftBg(Context ctx) {
        int idx = clamp(AppPrefs.getAccentIndex(ctx));
        return Color.parseColor(ThemeHelper.isNightActive(ctx) ? DARK_SOFT_HEX[idx] : LIGHT_SOFT_HEX[idx]);
    }

    public static int getOnAccentColor(Context ctx) {
        return Color.parseColor(ThemeHelper.isNightActive(ctx) ? "#17130C" : "#FFFCF4");
    }

    public static String getAccentName(int index) {
        return NAMES[clamp(index)];
    }

    private static int clamp(int index) {
        if (index < 0 || index >= NAMES.length) return 0;
        return index;
    }
}
