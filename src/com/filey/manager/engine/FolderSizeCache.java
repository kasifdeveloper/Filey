package com.filey.manager.engine;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Thread-safe, mtime-aware persistent disk + RAM cache for recursive folder sizes.
 * Hydrates from disk on app launch so unchanged folders never recompute across restarts.
 */
public final class FolderSizeCache {
    private static final String PREFS_NAME = "filey_folder_sizes_v1";
    private static final int MAX_ENTRIES = 500;
    private static final int MAX_DEPTH = 12;
    private static final int MAX_FILES_PER_WALK = 25000;

    public static final class FolderStats {
        public final long totalBytes;
        public final int fileCount;
        public final int folderCount;
        public final long dirMtime;
        public final long computedAtMs;

        public FolderStats(long totalBytes, int fileCount, int folderCount, long dirMtime, long computedAtMs) {
            this.totalBytes = totalBytes;
            this.fileCount = fileCount;
            this.folderCount = folderCount;
            this.dirMtime = dirMtime;
            this.computedAtMs = computedAtMs;
        }
    }

    public interface Callback {
        void onFolderStats(String dirPath, FolderStats stats);
    }

    private static final ConcurrentHashMap<String, FolderStats> CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, List<Callback>> IN_FLIGHT = new ConcurrentHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService EXEC = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "FileyFolderSize");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    private static volatile SharedPreferences diskPrefs;

    private FolderSizeCache() {}

    /**
     * Hydrates persisted folder sizes from disk once on startup.
     */
    public static void init(Context ctx) {
        if (ctx == null) return;
        diskPrefs = ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        try {
            Map<String, ?> all = diskPrefs.getAll();
            if (all == null || all.isEmpty()) return;
            for (Map.Entry<String, ?> e : all.entrySet()) {
                if (!(e.getValue() instanceof String)) continue;
                FolderStats parsed = decode((String) e.getValue());
                if (parsed != null) {
                    CACHE.put(e.getKey(), parsed);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static String encode(FolderStats s) {
        return s.totalBytes + "|" + s.fileCount + "|" + s.folderCount + "|" + s.dirMtime + "|" + s.computedAtMs;
    }

    private static FolderStats decode(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        try {
            String[] p = raw.split("\\|");
            if (p.length < 5) return null;
            return new FolderStats(
                    Long.parseLong(p[0]),
                    Integer.parseInt(p[1]),
                    Integer.parseInt(p[2]),
                    Long.parseLong(p[3]),
                    Long.parseLong(p[4])
            );
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static FolderStats getCached(String dirPath) {
        if (dirPath == null || dirPath.isEmpty()) return null;
        FolderStats stats = CACHE.get(dirPath);
        if (stats == null) return null;
        File dir = new File(dirPath);
        if (!dir.exists() || dir.lastModified() != stats.dirMtime) {
            CACHE.remove(dirPath);
            removeFromDisk(dirPath);
            return null;
        }
        return stats;
    }

    public static void computeAsync(final String dirPath, final Callback cb) {
        if (dirPath == null || dirPath.isEmpty() || cb == null) return;
        FolderStats cached = getCached(dirPath);
        if (cached != null) {
            cb.onFolderStats(dirPath, cached);
            return;
        }

        boolean shouldStart = false;
        synchronized (IN_FLIGHT) {
            List<Callback> waiters = IN_FLIGHT.get(dirPath);
            if (waiters != null) {
                waiters.add(cb);
            } else {
                waiters = new ArrayList<>(2);
                waiters.add(cb);
                IN_FLIGHT.put(dirPath, waiters);
                shouldStart = true;
            }
        }

        if (!shouldStart) return;

        EXEC.execute(() -> {
            FolderStats result = computeBlocking(dirPath);
            if (CACHE.size() >= MAX_ENTRIES) {
                evictOldest();
            }
            CACHE.put(dirPath, result);
            saveToDisk(dirPath, result);

            List<Callback> callbacks;
            synchronized (IN_FLIGHT) {
                callbacks = IN_FLIGHT.remove(dirPath);
            }
            if (callbacks != null && !callbacks.isEmpty()) {
                MAIN.post(() -> {
                    for (Callback c : callbacks) {
                        try {
                            c.onFolderStats(dirPath, result);
                        } catch (Throwable ignored) {}
                    }
                });
            }
        });
    }

    public static FolderStats computeBlocking(String dirPath) {
        File root = new File(dirPath);
        long rootMtime = root.exists() ? root.lastModified() : 0L;
        if (!root.exists() || !root.isDirectory()) {
            return new FolderStats(0L, 0, 0, rootMtime, System.currentTimeMillis());
        }

        long totalBytes = 0L;
        int fileCount = 0;
        int folderCount = 0;
        int visited = 0;

        ArrayDeque<File> stack = new ArrayDeque<>();
        ArrayDeque<Integer> depths = new ArrayDeque<>();
        stack.push(root);
        depths.push(0);

        while (!stack.isEmpty() && visited < MAX_FILES_PER_WALK) {
            File cur = stack.pop();
            int depth = depths.pop();
            File[] children = cur.listFiles();
            if (children == null) continue;

            for (File child : children) {
                visited++;
                if (visited >= MAX_FILES_PER_WALK) break;
                if (child.isDirectory()) {
                    folderCount++;
                    if (depth < MAX_DEPTH) {
                        stack.push(child);
                        depths.push(depth + 1);
                    }
                } else {
                    fileCount++;
                    totalBytes += Math.max(0L, child.length());
                }
            }
        }

        return new FolderStats(totalBytes, fileCount, folderCount, rootMtime, System.currentTimeMillis());
    }

    /**
     * Invalidates the given path and all of its ancestor folders so cached
     * recursive totals stay accurate immediately after any file operation.
     */
    public static void invalidatePath(String path) {
        if (path == null || path.isEmpty()) return;
        File cur = new File(path);
        int guard = 0;
        SharedPreferences sp = diskPrefs;
        SharedPreferences.Editor ed = sp != null ? sp.edit() : null;
        while (cur != null && guard < 16) {
            String abs = cur.getAbsolutePath();
            CACHE.remove(abs);
            if (ed != null) ed.remove(abs);
            cur = cur.getParentFile();
            guard++;
        }
        if (ed != null) {
            try { ed.apply(); } catch (Throwable ignored) {}
        }
    }

    public static void clearAll() {
        CACHE.clear();
        SharedPreferences sp = diskPrefs;
        if (sp != null) {
            try { sp.edit().clear().apply(); } catch (Throwable ignored) {}
        }
    }

    private static void saveToDisk(String dirPath, FolderStats stats) {
        SharedPreferences sp = diskPrefs;
        if (sp == null || dirPath == null || stats == null) return;
        try {
            sp.edit().putString(dirPath, encode(stats)).apply();
        } catch (Throwable ignored) {}
    }

    private static void removeFromDisk(String dirPath) {
        SharedPreferences sp = diskPrefs;
        if (sp == null || dirPath == null) return;
        try {
            sp.edit().remove(dirPath).apply();
        } catch (Throwable ignored) {}
    }

    private static void evictOldest() {
        String oldestKey = null;
        long oldestTs = Long.MAX_VALUE;
        Iterator<Map.Entry<String, FolderStats>> it = CACHE.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, FolderStats> e = it.next();
            if (e.getValue().computedAtMs < oldestTs) {
                oldestTs = e.getValue().computedAtMs;
                oldestKey = e.getKey();
            }
        }
        if (oldestKey != null) {
            CACHE.remove(oldestKey);
            removeFromDisk(oldestKey);
        }
    }
}
