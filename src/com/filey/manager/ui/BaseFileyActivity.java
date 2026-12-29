package com.filey.manager.ui;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.service.FileTaskService;
import com.filey.manager.ui.view.KoshProgressSheet;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

public abstract class BaseFileyActivity extends Activity {
    private int appliedThemeMode = AppPrefs.THEME_SYSTEM;
    private boolean appliedNightActive = false;
    private int appliedAccent = 0;
    private boolean appliedWallpaperTheme = false;
    private int appliedResolvedAccent = 0;
    private int appliedTextScale = AppPrefs.TEXT_DEFAULT;

    private KoshProgressSheet globalTaskSheet;
    private long activeTaskJobId = -1L;
    private long hiddenTaskJobId = -1L;

    private final FileTaskService.RichTaskListener globalTaskListener = new FileTaskService.RichTaskListener() {
        @Override
        public void onRichProgress(long jobId, String action, String title,
                                   String subtitle, String telemetry, int percent) {
            if (isFinishing() || isDestroyed()) return;
            if (jobId == hiddenTaskJobId) return;
            if (activeTaskJobId == jobId && globalTaskSheet != null && !globalTaskSheet.isShowing()) {
                hiddenTaskJobId = jobId;
                return;
            }
            if (globalTaskSheet == null || activeTaskJobId != jobId) {
                if (globalTaskSheet != null) globalTaskSheet.dismissSafely();
                activeTaskJobId = jobId;
                int icon = iconForTaskAction(action);
                globalTaskSheet = KoshProgressSheet.show(
                        BaseFileyActivity.this,
                        icon,
                        false,
                        title,
                        true,
                        () -> FileTaskService.cancelCurrent(BaseFileyActivity.this));
            }
            if (globalTaskSheet != null && globalTaskSheet.isShowing()) {
                globalTaskSheet.updatePercent(percent, title, subtitle, telemetry);
            }
        }

        @Override
        public void onRichFinished(long jobId, boolean success, String message) {
            if (activeTaskJobId == jobId || globalTaskSheet != null) {
                if (globalTaskSheet != null) {
                    if (success) {
                        globalTaskSheet.updatePercent(100, null, message, "Done");
                        globalTaskSheet.dismissSafely();
                    } else {
                        globalTaskSheet.dismissImmediately();
                    }
                    globalTaskSheet = null;
                }
                activeTaskJobId = -1L;
                if (hiddenTaskJobId == jobId) hiddenTaskJobId = -1L;
            }
        }
    };

    private static int iconForTaskAction(String action) {
        if (FileTaskService.ACTION_MOVE.equals(action)) return R.drawable.ic_fl_move;
        if (FileTaskService.ACTION_COMPRESS.equals(action) || FileTaskService.ACTION_EXTRACT.equals(action)) {
            return R.drawable.ic_fl_zip;
        }
        return R.drawable.ic_fl_copy;
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(ThemeHelper.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        appliedThemeMode = AppPrefs.getThemeMode(this);
        appliedNightActive = ThemeHelper.isNightActive(this);
        appliedAccent = AppPrefs.getAccentIndex(this);
        appliedWallpaperTheme = AppPrefs.isWallpaperThemeEnabled(this);
        appliedResolvedAccent = AccentPalette.getAccentColor(this);
        appliedTextScale = AppPrefs.getTextScaleIndex(this);
        super.onCreate(savedInstanceState);
    }

    protected boolean shouldApplyDefaultSystemBars() {
        return true;
    }

    @Override
    protected void onPostCreate(Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        if (shouldApplyDefaultSystemBars()) {
            ThemeHelper.applySystemBars(this);
        }
        if (getWindow() != null && getWindow().getDecorView() != null) {
            AccentPalette.applyToTree(getWindow().getDecorView());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (appliedWallpaperTheme || AppPrefs.isWallpaperThemeEnabled(this)) {
            AccentPalette.refreshWallpaperIfChanged(this);
        }
        int curThemeMode = AppPrefs.getThemeMode(this);
        boolean expectedNight = (curThemeMode == AppPrefs.THEME_SYSTEM)
                ? ThemeHelper.isSystemNightNow(this)
                : ThemeHelper.isNightActive(this);
        if (appliedThemeMode != curThemeMode
                || appliedNightActive != expectedNight
                || appliedAccent != AppPrefs.getAccentIndex(this)
                || appliedWallpaperTheme != AppPrefs.isWallpaperThemeEnabled(this)
                || appliedResolvedAccent != AccentPalette.getAccentColor(this)
                || appliedTextScale != AppPrefs.getTextScaleIndex(this)) {
            recreate();
            return;
        }
        FileTaskService.addRichListener(globalTaskListener);
    }

    @Override
    protected void onPause() {
        FileTaskService.removeRichListener(globalTaskListener);
        if (globalTaskSheet != null) {
            globalTaskSheet.dismissImmediately();
            globalTaskSheet = null;
        }
        super.onPause();
    }
}
