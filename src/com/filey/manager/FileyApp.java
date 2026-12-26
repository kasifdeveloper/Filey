package com.filey.manager;

import android.app.Application;
import com.filey.manager.data.FileIndexDb;
import com.filey.manager.engine.FolderSizeCache;
import com.filey.manager.engine.StorageEngine;
import com.filey.manager.engine.ThumbnailLoader;
import com.filey.manager.service.TrashPurgeJobService;

public class FileyApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        try { StorageEngine.init(this); } catch (Throwable ignored) {}
        try { FolderSizeCache.init(this); } catch (Throwable ignored) {}
        try { ThumbnailLoader.init(this); } catch (Throwable ignored) {}
        try {
            FileIndexDb.get(this).syncAsync();
            TrashPurgeJobService.scheduleDaily(this);
        } catch (Throwable ignored) {}
    }
}
