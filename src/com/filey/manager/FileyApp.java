package com.filey.manager;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import com.filey.manager.util.AppIconManager;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.data.FileIndexDb;
import com.filey.manager.engine.FolderCountCache;
import com.filey.manager.engine.FolderSizeCache;
import com.filey.manager.engine.StorageEngine;
import com.filey.manager.engine.ThumbnailLoader;
import com.filey.manager.service.TrashPurgeJobService;

import java.io.File;

public class FileyApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        try { com.filey.manager.util.ThemeHelper.syncApplicationNightMode(this); } catch (Throwable ignored) {}
        try { StorageEngine.init(this); } catch (Throwable ignored) {}
        try { FolderSizeCache.init(this); } catch (Throwable ignored) {}
        try { ThumbnailLoader.init(this); } catch (Throwable ignored) {}
        try {
            if (com.filey.manager.util.PermissionHelper.hasFullStorageAccess(this)) {
                FileIndexDb.get(this).syncAsync();
            }
            TrashPurgeJobService.scheduleDaily(this);
        } catch (Throwable ignored) {}

        // Sync themed launcher icon & native splash cleanly when Filey moves to background
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            private int started = 0;
            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivityStarted(Activity a) { started++; }
            @Override public void onActivityResumed(Activity a) {}
            @Override public void onActivityPaused(Activity a) {}
            @Override public void onActivityStopped(Activity a) {
                started = Math.max(0, started - 1);
                if (started == 0 && !a.isChangingConfigurations()) {
                    AppIconManager.syncOnBackground(FileyApp.this);
                }
            }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            @Override public void onActivityDestroyed(Activity a) {}
        });

        // Gently pre-warm Internal Storage + top folders after cold start renders so first tap is 0ms smooth
        new Handler(Looper.getMainLooper()).postDelayed(this::prewarmTopFoldersAsync, 250L);
    }

    private void prewarmTopFoldersAsync() {
        if (!com.filey.manager.util.PermissionHelper.hasFullStorageAccess(this)) return;
        Thread t = new Thread(() -> {
            try {
                if (!com.filey.manager.util.PermissionHelper.hasFullStorageAccess(this)) return;
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                File root = Environment.getExternalStorageDirectory();
                if (root == null || !root.exists() || !root.canRead()) return;
                boolean showHidden = AppPrefs.showHiddenFiles(this);
                StorageEngine.listDirectory(root.getAbsolutePath(), StorageEngine.SORT_NAME_ASC, showHidden);
                String[] common = {"Download", "DCIM", "Documents", "Pictures", "Movies", "Music", "Android"};
                for (String name : common) {
                    File sub = new File(root, name);
                    if (sub.exists() && sub.isDirectory() && sub.canRead()) {
                        String sp = sub.getAbsolutePath();
                        StorageEngine.listDirectory(sp, StorageEngine.SORT_NAME_ASC, showHidden);
                        FolderCountCache.computeAsync(sp, showHidden, null);
                    }
                }
                // Silently pre-warm all 5 Home category caches so first tap after cold start is 0ms (zero blank flash)
                String[] cats = {
                        StorageEngine.CAT_RECENT,
                        StorageEngine.CAT_DOWNLOADS,
                        StorageEngine.CAT_IMAGES,
                        StorageEngine.CAT_VIDEOS,
                        StorageEngine.CAT_DOCUMENTS,
                        StorageEngine.CAT_AUDIO
                };
                for (String c : cats) {
                    try {
                        if (StorageEngine.getCachedCategory(c, StorageEngine.SORT_DATE_DESC) == null) {
                            StorageEngine.listCategory(this, c, StorageEngine.SORT_DATE_DESC);
                        }
                    } catch (Throwable ignored) {}
                }
            } catch (Throwable ignored) {}
        }, "filey-prewarm");
        t.setDaemon(true);
        t.start();
    }
}
