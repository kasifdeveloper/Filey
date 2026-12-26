package com.filey.manager.engine;

import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.File;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight, non-blocking subfolder item-count cache keyed by directory path + dirMtime.
 * Prevents listDirectory() from executing slow synchronous f.list() syscalls on every child
 * directory before showing the parent folder list.
 */
public final class FolderCountCache {
    public interface Callback {
        void onCountReady(String path, int count);
    }

    private static final class Entry {
        final int count;
        final long dirMtime;

        Entry(int count, long dirMtime) {
            this.count = count;
            this.dirMtime = dirMtime;
        }
    }

    private static final LruCache<String, Entry> CACHE = new LruCache<>(512);
    private static final Set<String> IN_FLIGHT = Collections.synchronizedSet(new HashSet<>());
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "FileyCountPool");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private FolderCountCache() {}

    private static String key(String path, boolean showHidden) {
        return showHidden ? (path + "|H") : path;
    }

    /** Zero-syscall UI-thread lookup. Returns -1 if not yet cached. */
    public static int getCachedFast(String path, boolean showHidden) {
        if (path == null) return -1;
        Entry e = CACHE.get(key(path, showHidden));
        return e != null ? e.count : -1;
    }

    public static void put(String path, boolean showHidden, int count, long dirMtime) {
        if (path == null) return;
        CACHE.put(key(path, showHidden), new Entry(count, dirMtime));
    }

    public static void invalidate(String path) {
        if (path == null) return;
        CACHE.remove(path);
        CACHE.remove(path + "|H");
    }

    public static void clear() {
        CACHE.evictAll();
    }

    public static void computeAsync(final String path, final boolean showHidden, final Callback cb) {
        if (path == null) return;
        final String k = key(path, showHidden);
        if (!IN_FLIGHT.add(k)) return;
        POOL.execute(() -> {
            try {
                File dir = new File(path);
                long mtime = dir.lastModified();
                Entry existing = CACHE.get(k);
                if (existing != null && existing.dirMtime == mtime) {
                    final int c = existing.count;
                    if (cb != null) MAIN.post(() -> cb.onCountReady(path, c));
                    return;
                }
                String[] names = dir.list();
                int count = 0;
                if (names != null) {
                    if (showHidden) {
                        count = names.length;
                    } else {
                        for (String n : names) {
                            if (n != null && !n.startsWith(".")) count++;
                        }
                    }
                }
                CACHE.put(k, new Entry(count, mtime));
                final int finalCount = count;
                if (cb != null) MAIN.post(() -> cb.onCountReady(path, finalCount));
            } catch (Throwable ignored) {
            } finally {
                IN_FLIGHT.remove(k);
            }
        });
    }
}
