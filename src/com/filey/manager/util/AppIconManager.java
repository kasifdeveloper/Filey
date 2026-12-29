package com.filey.manager.util;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import com.filey.manager.data.AppPrefs;

/**
 * Syncs Filey's active launcher activity component to match the user's selected
 * AccentPalette (7 curated presets + Adaptive Wallpaper / Material You).
 *
 * Switching the launcher component updates BOTH:
 * 1. The Home screen / App drawer launcher icon (full color, not just monochrome)
 * 2. The Android 12+ Native Splash Screen animated logo color
 *
 * Called cleanly when Filey moves to background so the user never experiences
 * a mid-session restart while picking themes in Appearance.
 */
public final class AppIconManager {

    private static final String PREFIX = "com.filey.manager.ui.launcher.";
    private static final String[] LAUNCHER_CLASSES = {
            PREFIX + "LaunchTealActivity",       // 0 = TEAL
            PREFIX + "LaunchSandActivity",       // 1 = SAND
            PREFIX + "LaunchSageActivity",       // 2 = SAGE
            PREFIX + "LaunchBlueActivity",       // 3 = BLUE
            PREFIX + "LaunchLilacActivity",      // 4 = LILAC
            PREFIX + "LaunchClayActivity",       // 5 = CLAY
            PREFIX + "LaunchRoseActivity",       // 6 = ROSE
            PREFIX + "LaunchWallpaperActivity"   // 7 = WALLPAPER (Material You)
    };

    private static final int INDEX_WALLPAPER = 7;

    private AppIconManager() {}

    public static void syncOnBackground(Context ctx) {
        if (ctx == null) return;
        try {
            Context appCtx = ctx.getApplicationContext();
            PackageManager pm = appCtx.getPackageManager();
            String pkg = appCtx.getPackageName();

            int targetIdx = AppPrefs.isWallpaperThemeEnabled(appCtx)
                    ? INDEX_WALLPAPER
                    : clampAccent(AppPrefs.getAccentIndex(appCtx));

            // Quick O(1) check: if target is already enabled and all others disabled, skip
            boolean needsUpdate = false;
            for (int i = 0; i < LAUNCHER_CLASSES.length; i++) {
                ComponentName cn = new ComponentName(pkg, LAUNCHER_CLASSES[i]);
                int state = pm.getComponentEnabledSetting(cn);
                boolean isEnabled = (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
                        || (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && i == 0);
                if ((i == targetIdx) != isEnabled) {
                    needsUpdate = true;
                    break;
                }
            }
            if (!needsUpdate) return;

            // Enable target FIRST so there is never a moment without a launcher icon
            ComponentName targetCn = new ComponentName(pkg, LAUNCHER_CLASSES[targetIdx]);
            pm.setComponentEnabledSetting(
                    targetCn,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);

            // Disable all other launcher components
            for (int i = 0; i < LAUNCHER_CLASSES.length; i++) {
                if (i == targetIdx) continue;
                ComponentName otherCn = new ComponentName(pkg, LAUNCHER_CLASSES[i]);
                pm.setComponentEnabledSetting(
                        otherCn,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP);
            }
        } catch (Throwable ignored) {}
    }

    private static int clampAccent(int idx) {
        return (idx >= 0 && idx < INDEX_WALLPAPER) ? idx : 0;
    }
}
