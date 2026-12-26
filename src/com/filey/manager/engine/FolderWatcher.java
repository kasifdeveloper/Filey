package com.filey.manager.engine;

import android.os.Build;
import android.os.FileObserver;
import android.os.Handler;
import android.os.Looper;

import java.io.File;

/**
 * Live directory watcher wrapping android.os.FileObserver with API 29+ compatibility
 * and 250ms main-thread debouncing so external downloads, screenshots, or deletions
 * refresh FolderActivity instantly without UI thrashing.
 */
public final class FolderWatcher {
    private static final int EVENTS = FileObserver.CREATE
            | FileObserver.DELETE
            | FileObserver.MOVED_FROM
            | FileObserver.MOVED_TO
            | FileObserver.CLOSE_WRITE;
    private static final long DEBOUNCE_MS = 250L;

    public interface OnChangeListener {
        void onDirectoryChanged(String dirPath);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private FileObserver observer;
    private String watchedPath;
    private OnChangeListener listener;

    private final Runnable notifyTask = () -> {
        OnChangeListener l = listener;
        String p = watchedPath;
        if (l != null && p != null) {
            l.onDirectoryChanged(p);
        }
    };

    public void watch(String dirPath, OnChangeListener changeListener) {
        if (dirPath == null || dirPath.isEmpty()) {
            stop();
            return;
        }
        if (dirPath.equals(watchedPath) && observer != null) {
            this.listener = changeListener;
            return;
        }
        stop();
        File dir = new File(dirPath);
        if (!dir.exists() || !dir.isDirectory()) return;

        this.watchedPath = dirPath;
        this.listener = changeListener;
        this.observer = createObserver(dir);
        try {
            this.observer.startWatching();
        } catch (Throwable ignored) {
            this.observer = null;
        }
    }

    public void stop() {
        main.removeCallbacks(notifyTask);
        if (observer != null) {
            try {
                observer.stopWatching();
            } catch (Throwable ignored) {}
            observer = null;
        }
        watchedPath = null;
        listener = null;
    }

    private void scheduleNotify() {
        main.removeCallbacks(notifyTask);
        main.postDelayed(notifyTask, DEBOUNCE_MS);
    }

    @SuppressWarnings("deprecation")
    private FileObserver createObserver(File dir) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return new FileObserver(dir, EVENTS) {
                @Override
                public void onEvent(int event, String path) {
                    if (path != null) scheduleNotify();
                }
            };
        }
        return new FileObserver(dir.getAbsolutePath(), EVENTS) {
            @Override
            public void onEvent(int event, String path) {
                if (path != null) scheduleNotify();
            }
        };
    }
}
