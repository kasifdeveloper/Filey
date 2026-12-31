package com.filey.manager.engine;

import android.app.usage.StorageStatsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import com.filey.manager.data.FileIndexDb;
import com.filey.manager.model.FileItem;
import com.filey.manager.util.FormatUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Smart Cleanup 4.0 Progressive Engine (100% Pure Java, 100% On-Device):
 * - Single-flight deduplicated scan (never runs colliding parallel scans)
 * - Stage 1 (<150ms via MediaStore SQL): Junk, Large files, Old screenshots, Downloads,
 *   WhatsApp/Telegram clutter, Old APKs, Unused apps -> instant Clean tab render
 * - Stage 2 (Non-blocking background): 3-stage Exact Duplicates + Laplacian Blurry/Dark photos
 *   appended live without blocking UI on "Checking storage..."
 */
public final class CleanEngine {
    public static final String TYPE_ALL = "all";
    public static final String TYPE_DUPLICATES = "duplicates";
    public static final String TYPE_BLURRY = "blurry";
    public static final String TYPE_SCREENSHOTS = "screenshots";
    public static final String TYPE_DOWNLOADS = "downloads";
    public static final String TYPE_UNUSED_APPS = "unused_apps";
    public static final String TYPE_WHATSAPP = "whatsapp";
    public static final String TYPE_LARGE = "large";
    public static final String TYPE_APKS = "apks";
    public static final String TYPE_JUNK = "junk";
    public static final String TYPE_EMPTY_FOLDERS = "empty_folders";
    public static final String TYPE_MEMES = "memes";

    private static final long LARGE_THRESHOLD = 10L * 1000L * 1000L;       // 10 MB (SI)
    private static final long LARGE_VIDEO_THRESHOLD = 50L * 1000L * 1000L; // 50 MB (SI)
    private static final long OLD_SCREENSHOT_MS = 30L * 86_400_000L;       // 30 days
    private static final long UNUSED_APP_MS = 30L * 86_400_000L;           // 30 days
    private static final int HEAD_TAIL_BYTES = 64 * 1024;                  // 64 KB
    private static final long FULL_HASH_MAX_BYTES = 120L * 1024L * 1024L;  // 120 MB cap for full SHA-256
    private static final int MAX_BLUR_PHOTOS = 100;
    private static final double LAPLACIAN_BLUR_THRESHOLD = 28.0;
    private static final double DARK_MEAN_THRESHOLD = 16.0;
    private static final double DARK_STD_THRESHOLD = 14.0;

    public interface ScanListener {
        void onStage1Ready(CleanReport partial);
        void onComplete(CleanReport full);
    }

    public static final class DuplicateGroup {
        public final String displayName;
        public final FileItem original;
        public final List<FileItem> copies;
        public final long recoverableBytes;

        public DuplicateGroup(FileItem original, List<FileItem> copies) {
            this.displayName = original.name;
            this.original = original;
            this.copies = copies;
            long sum = 0L;
            for (FileItem c : copies) sum += c.size;
            this.recoverableBytes = sum;
        }
    }

    public static final class UnusedAppEntry {
        public final String packageName;
        public final String appName;
        public final long sizeBytes;
        public final long lastUsedMs;

        public UnusedAppEntry(String packageName, String appName, long sizeBytes, long lastUsedMs) {
            this.packageName = packageName;
            this.appName = appName;
            this.sizeBytes = sizeBytes;
            this.lastUsedMs = lastUsedMs;
        }
    }

    public static class CleanReport {
        public final List<DuplicateGroup> duplicateGroups = new ArrayList<>();
        public final List<FileItem> duplicates = new ArrayList<>();
        public final List<FileItem> blurryPhotos = new ArrayList<>();
        public final List<FileItem> oldScreenshots = new ArrayList<>();
        public final List<FileItem> downloadedFiles = new ArrayList<>();
        public final List<UnusedAppEntry> unusedApps = new ArrayList<>();
        public final List<FileItem> whatsappClutter = new ArrayList<>();
        public final List<FileItem> largeFiles = new ArrayList<>();
        public final List<FileItem> oldApks = new ArrayList<>();
        public final List<FileItem> junkItems = new ArrayList<>();
        public final List<FileItem> emptyFolders = new ArrayList<>();
        public final List<FileItem> memesMedia = new ArrayList<>();

        public long duplicatesBytes;
        public long blurryBytes;
        public long screenshotsBytes;
        public long downloadsBytes;
        public long unusedAppsBytes;
        public long whatsappBytes;
        public long largeBytes;
        public long apksBytes;
        public long junkBytes;
        public long memesBytes;
        public long thumbCacheBytes;

        public int largeVideosCount;
        public long largeVideosBytes;
        public int installedApkCount;
        public int emptyFolderCount;
        public boolean stage2Complete;

        CleanReport copySnapshot() {
            CleanReport c = new CleanReport();
            c.duplicateGroups.addAll(duplicateGroups);
            c.duplicates.addAll(duplicates);
            c.blurryPhotos.addAll(blurryPhotos);
            c.oldScreenshots.addAll(oldScreenshots);
            c.downloadedFiles.addAll(downloadedFiles);
            c.unusedApps.addAll(unusedApps);
            c.whatsappClutter.addAll(whatsappClutter);
            c.largeFiles.addAll(largeFiles);
            c.oldApks.addAll(oldApks);
            c.junkItems.addAll(junkItems);
            c.emptyFolders.addAll(emptyFolders);
            c.memesMedia.addAll(memesMedia);
            c.duplicatesBytes = duplicatesBytes;
            c.blurryBytes = blurryBytes;
            c.screenshotsBytes = screenshotsBytes;
            c.downloadsBytes = downloadsBytes;
            c.unusedAppsBytes = unusedAppsBytes;
            c.whatsappBytes = whatsappBytes;
            c.largeBytes = largeBytes;
            c.apksBytes = apksBytes;
            c.junkBytes = junkBytes;
            c.memesBytes = memesBytes;
            c.thumbCacheBytes = thumbCacheBytes;
            c.largeVideosCount = largeVideosCount;
            c.largeVideosBytes = largeVideosBytes;
            c.installedApkCount = installedApkCount;
            c.emptyFolderCount = emptyFolderCount;
            c.stage2Complete = stage2Complete;
            return c;
        }

        public long totalJunkBytes() {
            return junkBytes + thumbCacheBytes;
        }

        public long totalRecoverableBytes() {
            Set<String> seen = new HashSet<>();
            long total = thumbCacheBytes + unusedAppsBytes;
            total += addUniqueBytes(seen, duplicates);
            total += addUniqueBytes(seen, blurryPhotos);
            total += addUniqueBytes(seen, oldScreenshots);
            total += addUniqueBytes(seen, downloadedFiles);
            total += addUniqueBytes(seen, whatsappClutter);
            total += addUniqueBytes(seen, largeFiles);
            total += addUniqueBytes(seen, oldApks);
            total += addUniqueBytes(seen, junkItems);
            total += addUniqueBytes(seen, memesMedia);
            return total;
        }

        public List<FileItem> getAllUniqueItems() {
            Set<String> seen = new HashSet<>();
            List<FileItem> all = new ArrayList<>();
            addUnique(seen, all, duplicates);
            addUnique(seen, all, whatsappClutter);
            addUnique(seen, all, oldScreenshots);
            addUnique(seen, all, blurryPhotos);
            addUnique(seen, all, downloadedFiles);
            addUnique(seen, all, oldApks);
            addUnique(seen, all, junkItems);
            addUnique(seen, all, memesMedia);
            addUnique(seen, all, largeFiles);
            Collections.sort(all, (a, b) -> Long.compare(b.size, a.size));
            return all;
        }

        private static long addUniqueBytes(Set<String> seen, List<FileItem> items) {
            long sum = 0L;
            for (FileItem fi : items) {
                if (seen.add(fi.path)) sum += fi.size;
            }
            return sum;
        }

        private static void addUnique(Set<String> seen, List<FileItem> dst, List<FileItem> src) {
            for (FileItem fi : src) {
                if (seen.add(fi.path)) dst.add(fi);
            }
        }
    }

    private static final ExecutorService CLEAN_IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FileyCleanEngine");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArrayList<ScanListener> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Object SCAN_LOCK = new Object();

    private static final String DISK_SNAPSHOT_FILE = "clean_snapshot_v1.json";
    private static final long DISK_SNAPSHOT_MAX_AGE_MS = 24L * 3600L * 1000L;
    private static final int DISK_SNAPSHOT_MAX_ITEMS = 60;
    private static final int DISK_SNAPSHOT_MAX_JUNK_ITEMS = 500;

    public interface JunkProgressCallback {
        void onProgress(int done, int total, long freedBytes, String currentName);
    }

    private static volatile CleanReport cachedReport;
    private static volatile File lastSnapshotFile;
    private static volatile boolean scanRunning = false;
    private static volatile boolean pendingForceRefresh = false;


    private CleanEngine() {}

    public static CleanReport getCachedReport() {
        return cachedReport;
    }

    public static boolean isScanRunning() {
        return scanRunning;
    }

    public static void invalidateCache() {
        cachedReport = null;
        File snap = lastSnapshotFile;
        if (snap != null && snap.exists()) {
            try { snap.delete(); } catch (Throwable ignored) {}
        }
    }

    /**
     * Instant (<1ms) in-memory + disk-snapshot pruning when an app is uninstalled,
     * keeping Clean tab accurate immediately without wiping the full cache.
     */
    public static void removePackageFromCache(Context ctx, String packageName) {
        if (packageName == null || packageName.isEmpty()) return;
        CleanReport rep = cachedReport;
        if (rep == null && ctx != null) {
            rep = loadDiskSnapshotIfFresh(ctx);
        }
        if (rep == null) return;
        boolean changed = false;
        long bytes = 0L;
        List<UnusedAppEntry> surviving = new ArrayList<>(rep.unusedApps.size());
        for (UnusedAppEntry e : rep.unusedApps) {
            if (e == null) continue;
            if (packageName.equals(e.packageName)) {
                changed = true;
                continue;
            }
            surviving.add(e);
            bytes += Math.max(0L, e.sizeBytes);
        }
        if (changed) {
            rep.unusedApps.clear();
            rep.unusedApps.addAll(surviving);
            rep.unusedAppsBytes = bytes;
            if (ctx != null) {
                final Context appCtx = ctx.getApplicationContext();
                final CleanReport snap = rep.copySnapshot();
                CLEAN_IO.execute(() -> saveDiskSnapshot(appCtx, snap));
            }
        }
    }

    /**
     * Instant (<2ms) in-memory pruning of deleted/trashed paths from cachedReport + disk snapshot.
     * Prevents CleanReview delete/trash from blocking on a full synchronous rescan.
     */
    public static void removePathsFromCache(Context ctx, Collection<String> removedPaths) {
        CleanReport rep = cachedReport;
        if (rep == null || removedPaths == null || removedPaths.isEmpty()) return;
        Set<String> removed = new HashSet<>(removedPaths);

        // Rebuild duplicateGroups & duplicates cleanly
        if (!rep.duplicateGroups.isEmpty()) {
            List<DuplicateGroup> survivingGroups = new ArrayList<>();
            List<FileItem> survivingDups = new ArrayList<>();
            long dupBytes = 0L;
            for (DuplicateGroup g : rep.duplicateGroups) {
                if (g == null) continue;
                List<FileItem> alive = new ArrayList<>();
                if (g.original != null && g.original.path != null && !removed.contains(g.original.path)) {
                    alive.add(g.original);
                }
                if (g.copies != null) {
                    for (FileItem c : g.copies) {
                        if (c != null && c.path != null && !removed.contains(c.path)) {
                            alive.add(c);
                        }
                    }
                }
                if (alive.size() >= 2) {
                    FileItem orig = alive.get(0);
                    List<FileItem> copies = new ArrayList<>(alive.subList(1, alive.size()));
                    survivingGroups.add(new DuplicateGroup(orig, copies));
                    for (FileItem c : copies) {
                        survivingDups.add(c);
                        dupBytes += Math.max(0L, c.size);
                    }
                }
            }
            rep.duplicateGroups.clear();
            rep.duplicateGroups.addAll(survivingGroups);
            rep.duplicates.clear();
            rep.duplicates.addAll(survivingDups);
            rep.duplicatesBytes = dupBytes;
        } else if (!rep.duplicates.isEmpty()) {
            rep.duplicatesBytes = pruneItemList(rep.duplicates, removed);
        }

        rep.blurryBytes = pruneItemList(rep.blurryPhotos, removed);
        rep.screenshotsBytes = pruneItemList(rep.oldScreenshots, removed);
        rep.downloadsBytes = pruneItemList(rep.downloadedFiles, removed);
        rep.whatsappBytes = pruneItemList(rep.whatsappClutter, removed);
        rep.largeBytes = pruneItemList(rep.largeFiles, removed);
        rep.apksBytes = pruneItemList(rep.oldApks, removed);
        rep.junkBytes = pruneItemList(rep.junkItems, removed);
        rep.memesBytes = pruneItemList(rep.memesMedia, removed);
        pruneItemList(rep.emptyFolders, removed);

        if (ctx != null) {
            saveDiskSnapshot(ctx.getApplicationContext(), rep);
        }
    }

    /**
     * Instant (<2ms) in-memory path/name update in cachedReport + disk snapshot on file rename.
     */
    public static void renamePathInCache(Context ctx, String oldPath, File newFile) {
        CleanReport rep = cachedReport;
        if (rep == null || oldPath == null || newFile == null) return;
        String newPath = newFile.getAbsolutePath();
        String newName = newFile.getName();
        boolean isDir = newFile.isDirectory();
        String newMime = isDir ? "inode/directory" : FormatUtils.guessMimeType(newName);
        boolean changed = false;

        if (!rep.duplicateGroups.isEmpty()) {
            for (int i = 0; i < rep.duplicateGroups.size(); i++) {
                DuplicateGroup g = rep.duplicateGroups.get(i);
                if (g == null) continue;
                boolean groupDirty = false;
                FileItem orig = g.original;
                if (orig != null && oldPath.equals(orig.path)) {
                    orig = new FileItem(newName, newPath, orig.size, newFile.lastModified(), isDir, newMime, orig.childCount);
                    groupDirty = true;
                }
                List<FileItem> copies = g.copies;
                if (copies != null) {
                    for (int j = 0; j < copies.size(); j++) {
                        FileItem c = copies.get(j);
                        if (c != null && oldPath.equals(c.path)) {
                            copies.set(j, new FileItem(newName, newPath, c.size, newFile.lastModified(), isDir, newMime, c.childCount));
                            groupDirty = true;
                        }
                    }
                }
                if (groupDirty) {
                    rep.duplicateGroups.set(i, new DuplicateGroup(orig, copies));
                    changed = true;
                }
            }
        }

        changed |= renameInList(rep.duplicates, oldPath, newName, newPath, newFile.lastModified(), isDir, newMime);
        changed |= renameInList(rep.blurryPhotos, oldPath, newName, newPath, newFile.lastModified(), isDir, newMime);
        changed |= renameInList(rep.oldScreenshots, oldPath, newName, newPath, newFile.lastModified(), isDir, newMime);
        changed |= renameInList(rep.downloadedFiles, oldPath, newName, newPath, newFile.lastModified(), isDir, newMime);
        changed |= renameInList(rep.whatsappClutter, oldPath, newName, newPath, newFile.lastModified(), isDir, newMime);
        changed |= renameInList(rep.largeFiles, oldPath, newName, newPath, newFile.lastModified(), isDir, newMime);
        changed |= renameInList(rep.oldApks, oldPath, newName, newPath, newFile.lastModified(), isDir, newMime);
        changed |= renameInList(rep.junkItems, oldPath, newName, newPath, newFile.lastModified(), isDir, newMime);
        changed |= renameInList(rep.memesMedia, oldPath, newName, newPath, newFile.lastModified(), isDir, newMime);
        changed |= renameInList(rep.emptyFolders, oldPath, newName, newPath, newFile.lastModified(), isDir, newMime);

        if (changed && ctx != null) {
            saveDiskSnapshot(ctx.getApplicationContext(), rep);
        }
    }

    private static boolean renameInList(List<FileItem> list, String oldPath, String newName, String newPath,
                                        long newMod, boolean isDir, String newMime) {
        if (list == null || list.isEmpty()) return false;
        boolean changed = false;
        for (int i = 0; i < list.size(); i++) {
            FileItem fi = list.get(i);
            if (fi != null && oldPath.equals(fi.path)) {
                list.set(i, new FileItem(newName, newPath, fi.size, newMod, isDir, newMime, fi.childCount));
                changed = true;
            }
        }
        return changed;
    }

    private static long pruneItemList(List<FileItem> list, Set<String> removed) {
        if (list == null || list.isEmpty()) return 0L;
        long bytes = 0L;
        for (int i = list.size() - 1; i >= 0; i--) {
            FileItem fi = list.get(i);
            if (fi == null || fi.path == null || removed.contains(fi.path)) {
                list.remove(i);
            } else if (!fi.isDirectory) {
                bytes += Math.max(0L, fi.size);
            }
        }
        return bytes;
    }

    /**
     * Cold-launch Frame-0 hydration: loads the last saved Clean snapshot from app cacheDir
     * if it is under 24h old. Marks stage2Complete=false so CleanPaneController renders
     * instantly AND still runs a quiet live background refresh.
     */
    public static CleanReport loadDiskSnapshotIfFresh(Context ctx) {
        if (cachedReport != null) return cachedReport;
        if (ctx == null) return null;
        try {
            File snapFile = new File(ctx.getApplicationContext().getCacheDir(), DISK_SNAPSHOT_FILE);
            lastSnapshotFile = snapFile;
            if (!snapFile.exists() || snapFile.length() <= 2L || snapFile.length() > 512L * 1024L) {
                return null;
            }
            byte[] buf = new byte[(int) snapFile.length()];
            try (FileInputStream fis = new FileInputStream(snapFile)) {
                int off = 0;
                while (off < buf.length) {
                    int r = fis.read(buf, off, buf.length - off);
                    if (r <= 0) break;
                    off += r;
                }
            }
            JSONObject obj = new JSONObject(new String(buf, StandardCharsets.UTF_8));
            long savedAt = obj.optLong("savedAtMs", 0L);
            if (savedAt <= 0L || (System.currentTimeMillis() - savedAt) > DISK_SNAPSHOT_MAX_AGE_MS) {
                return null;
            }
            CleanReport r = new CleanReport();
            r.duplicatesBytes = obj.optLong("duplicatesBytes", 0L);
            r.blurryBytes = obj.optLong("blurryBytes", 0L);
            r.screenshotsBytes = obj.optLong("screenshotsBytes", 0L);
            r.downloadsBytes = obj.optLong("downloadsBytes", 0L);
            r.unusedAppsBytes = obj.optLong("unusedAppsBytes", 0L);
            r.whatsappBytes = obj.optLong("whatsappBytes", 0L);
            r.largeBytes = obj.optLong("largeBytes", 0L);
            r.apksBytes = obj.optLong("apksBytes", 0L);
            r.junkBytes = obj.optLong("junkBytes", 0L);
            r.memesBytes = obj.optLong("memesBytes", 0L);
            r.thumbCacheBytes = obj.optLong("thumbCacheBytes", 0L);
            r.largeVideosCount = obj.optInt("largeVideosCount", 0);
            r.largeVideosBytes = obj.optLong("largeVideosBytes", 0L);
            r.installedApkCount = obj.optInt("installedApkCount", 0);
            r.emptyFolderCount = obj.optInt("emptyFolderCount", 0);
            r.stage2Complete = false;

            readItemsFromJson(obj.optJSONArray("duplicates"), r.duplicates);
            readDuplicateGroupsFromJson(obj.optJSONArray("duplicateGroups"), r.duplicateGroups);
            readItemsFromJson(obj.optJSONArray("blurryPhotos"), r.blurryPhotos);
            readItemsFromJson(obj.optJSONArray("oldScreenshots"), r.oldScreenshots);
            readItemsFromJson(obj.optJSONArray("downloadedFiles"), r.downloadedFiles);
            readItemsFromJson(obj.optJSONArray("whatsappClutter"), r.whatsappClutter);
            readItemsFromJson(obj.optJSONArray("largeFiles"), r.largeFiles);
            readItemsFromJson(obj.optJSONArray("oldApks"), r.oldApks);
            readItemsFromJson(obj.optJSONArray("junkItems"), r.junkItems);
            readItemsFromJson(obj.optJSONArray("emptyFolders"), r.emptyFolders);
            readItemsFromJson(obj.optJSONArray("memesMedia"), r.memesMedia);

            JSONArray ua = obj.optJSONArray("unusedApps");
            if (ua != null) {
                for (int i = 0; i < ua.length(); i++) {
                    JSONObject u = ua.optJSONObject(i);
                    if (u == null) continue;
                    String pkg = u.optString("pkg", "");
                    String name = u.optString("name", pkg);
                    if (!pkg.isEmpty()) {
                        r.unusedApps.add(new UnusedAppEntry(pkg, name, u.optLong("size", 0L), u.optLong("lastUsed", 0L)));
                    }
                }
            }
            if (cachedReport == null) {
                cachedReport = r;
            }
            return r;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void saveDiskSnapshot(Context appCtx, CleanReport r) {
        if (appCtx == null || r == null) return;
        try {
            File snapFile = new File(appCtx.getCacheDir(), DISK_SNAPSHOT_FILE);
            lastSnapshotFile = snapFile;
            JSONObject obj = new JSONObject();
            obj.put("savedAtMs", System.currentTimeMillis());
            obj.put("duplicatesBytes", r.duplicatesBytes);
            obj.put("blurryBytes", r.blurryBytes);
            obj.put("screenshotsBytes", r.screenshotsBytes);
            obj.put("downloadsBytes", r.downloadsBytes);
            obj.put("unusedAppsBytes", r.unusedAppsBytes);
            obj.put("whatsappBytes", r.whatsappBytes);
            obj.put("largeBytes", r.largeBytes);
            obj.put("apksBytes", r.apksBytes);
            long persistedJunkBytes = 0L;
            int jLimit = Math.min(DISK_SNAPSHOT_MAX_JUNK_ITEMS, r.junkItems.size());
            for (int ji = 0; ji < jLimit; ji++) {
                FileItem jfi = r.junkItems.get(ji);
                if (jfi != null && !jfi.isDirectory) persistedJunkBytes += Math.max(0L, jfi.size);
            }
            obj.put("junkBytes", persistedJunkBytes);
            obj.put("memesBytes", r.memesBytes);
            obj.put("thumbCacheBytes", r.thumbCacheBytes);
            obj.put("largeVideosCount", r.largeVideosCount);
            obj.put("largeVideosBytes", r.largeVideosBytes);
            obj.put("installedApkCount", r.installedApkCount);
            obj.put("emptyFolderCount", r.emptyFolderCount);

            obj.put("duplicates", writeItemsToJson(r.duplicates));
            obj.put("duplicateGroups", writeDuplicateGroupsToJson(r.duplicateGroups));
            obj.put("blurryPhotos", writeItemsToJson(r.blurryPhotos));
            obj.put("oldScreenshots", writeItemsToJson(r.oldScreenshots));
            obj.put("downloadedFiles", writeItemsToJson(r.downloadedFiles));
            obj.put("whatsappClutter", writeItemsToJson(r.whatsappClutter));
            obj.put("largeFiles", writeItemsToJson(r.largeFiles));
            obj.put("oldApks", writeItemsToJson(r.oldApks));
            obj.put("junkItems", writeItemsToJson(r.junkItems, DISK_SNAPSHOT_MAX_JUNK_ITEMS));
            obj.put("emptyFolders", writeItemsToJson(r.emptyFolders));
            obj.put("memesMedia", writeItemsToJson(r.memesMedia));

            JSONArray ua = new JSONArray();
            int uLimit = Math.min(DISK_SNAPSHOT_MAX_ITEMS, r.unusedApps.size());
            for (int i = 0; i < uLimit; i++) {
                UnusedAppEntry e = r.unusedApps.get(i);
                JSONObject u = new JSONObject();
                u.put("pkg", e.packageName);
                u.put("name", e.appName);
                u.put("size", e.sizeBytes);
                u.put("lastUsed", e.lastUsedMs);
                ua.put(u);
            }
            obj.put("unusedApps", ua);

            byte[] data = obj.toString().getBytes(StandardCharsets.UTF_8);
            File tmp = new File(appCtx.getCacheDir(), DISK_SNAPSHOT_FILE + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(data);
            }
            if (!tmp.renameTo(snapFile)) {
                try (FileOutputStream fos = new FileOutputStream(snapFile)) {
                    fos.write(data);
                }
                tmp.delete();
            }
        } catch (Throwable ignored) {}
    }

    private static JSONArray writeItemsToJson(List<FileItem> list) throws Exception {
        return writeItemsToJson(list, DISK_SNAPSHOT_MAX_ITEMS);
    }

    private static JSONArray writeItemsToJson(List<FileItem> list, int maxItems) throws Exception {
        JSONArray arr = new JSONArray();
        if (list == null) return arr;
        int limit = Math.min(maxItems, list.size());
        for (int i = 0; i < limit; i++) {
            FileItem fi = list.get(i);
            if (fi == null || fi.path == null) continue;
            JSONObject o = new JSONObject();
            o.put("p", fi.path);
            o.put("n", fi.name != null ? fi.name : "");
            o.put("s", fi.size);
            o.put("m", fi.lastModified);
            o.put("t", fi.mimeType != null ? fi.mimeType : "*/*");
            arr.put(o);
        }
        return arr;
    }

    private static void readItemsFromJson(JSONArray arr, List<FileItem> dst) {
        if (arr == null || dst == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String p = o.optString("p", "");
            if (p.isEmpty()) continue;
            dst.add(new FileItem(
                    o.optString("n", ""),
                    p,
                    o.optLong("s", 0L),
                    o.optLong("m", 0L),
                    false,
                    o.optString("t", "*/*"),
                    0
            ));
        }
    }

    private static JSONObject writeSingleItemJson(FileItem fi) throws Exception {
        JSONObject o = new JSONObject();
        o.put("p", fi.path);
        o.put("n", fi.name != null ? fi.name : "");
        o.put("s", fi.size);
        o.put("m", fi.lastModified);
        o.put("t", fi.mimeType != null ? fi.mimeType : "*/*");
        return o;
    }

    private static FileItem readSingleItemJson(JSONObject o) {
        if (o == null) return null;
        String p = o.optString("p", "");
        if (p.isEmpty()) return null;
        return new FileItem(
                o.optString("n", ""),
                p,
                o.optLong("s", 0L),
                o.optLong("m", 0L),
                false,
                o.optString("t", "*/*"),
                0
        );
    }

    private static JSONArray writeDuplicateGroupsToJson(List<DuplicateGroup> groups) throws Exception {
        JSONArray arr = new JSONArray();
        if (groups == null) return arr;
        int limit = Math.min(DISK_SNAPSHOT_MAX_ITEMS, groups.size());
        for (int i = 0; i < limit; i++) {
            DuplicateGroup g = groups.get(i);
            if (g == null || g.original == null || g.copies == null || g.copies.isEmpty()) continue;
            JSONObject go = new JSONObject();
            go.put("orig", writeSingleItemJson(g.original));
            go.put("copies", writeItemsToJson(g.copies));
            arr.put(go);
        }
        return arr;
    }

    private static void readDuplicateGroupsFromJson(JSONArray arr, List<DuplicateGroup> dst) {
        if (arr == null || dst == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject go = arr.optJSONObject(i);
            if (go == null) continue;
            FileItem orig = readSingleItemJson(go.optJSONObject("orig"));
            if (orig == null) continue;
            List<FileItem> copies = new ArrayList<>();
            readItemsFromJson(go.optJSONArray("copies"), copies);
            if (!copies.isEmpty()) {
                dst.add(new DuplicateGroup(orig, copies));
            }
        }
    }

    private static void carryForwardStage2(CleanReport prev, CleanReport stage1Snap) {
        if (prev == null || stage1Snap == null) return;
        // Carry forward still-existing duplicate groups so Delete duplicates card never vanishes during Stage 1
        if (stage1Snap.duplicateGroups.isEmpty() && !prev.duplicateGroups.isEmpty()) {
            long dupBytes = 0L;
            for (DuplicateGroup g : prev.duplicateGroups) {
                if (g == null) continue;
                List<FileItem> alive = new ArrayList<>();
                if (g.original != null && g.original.path != null && new File(g.original.path).exists()) {
                    alive.add(g.original);
                }
                if (g.copies != null) {
                    for (FileItem c : g.copies) {
                        if (c != null && c.path != null && new File(c.path).exists()) alive.add(c);
                    }
                }
                if (alive.size() >= 2) {
                    FileItem orig = alive.get(0);
                    List<FileItem> copies = new ArrayList<>(alive.subList(1, alive.size()));
                    stage1Snap.duplicateGroups.add(new DuplicateGroup(orig, copies));
                    for (FileItem c : copies) {
                        stage1Snap.duplicates.add(c);
                        dupBytes += c.size;
                    }
                }
            }
            stage1Snap.duplicatesBytes = dupBytes;
        }
        // Carry forward still-existing blurry photos so Blurry photos card never vanishes during Stage 1
        if (stage1Snap.blurryPhotos.isEmpty() && !prev.blurryPhotos.isEmpty()) {
            long bBytes = 0L;
            for (FileItem fi : prev.blurryPhotos) {
                if (fi != null && fi.path != null && new File(fi.path).exists()) {
                    stage1Snap.blurryPhotos.add(fi);
                    bBytes += fi.size;
                }
            }
            stage1Snap.blurryBytes = bBytes;
        }
    }

    public static void removeListener(ScanListener listener) {
        if (listener != null) LISTENERS.remove(listener);
    }

    /** Silent single-flight background pre-warm (called from MainActivity). */
    public static void prewarm(Context ctx) {
        if (ctx == null || cachedReport != null || scanRunning) return;
        scanAsync(ctx.getApplicationContext(), false, null);
    }

    /**
     * Progressive single-flight async scan:
     * - Delivers cached report immediately if available and !force
     * - If a scan is already running, attaches listener to receive live Stage 1 & Stage 2 results
     * - Stage 1 finishes in ~80-150ms (MediaStore SQL) and renders all fast cards immediately
     * - Stage 2 finishes in background and appends Duplicates + Blurry photos live
     */
    public static void scanAsync(Context ctx, boolean force, ScanListener listener) {
        if (listener != null) {
            LISTENERS.addIfAbsent(listener);
        }
        CleanReport existing = cachedReport;
        if (!force && existing != null) {
            if (listener != null) {
                final CleanReport snap = existing;
                MAIN.post(() -> {
                    listener.onStage1Ready(snap);
                    if (snap.stage2Complete) listener.onComplete(snap);
                });
            }
            if (existing.stage2Complete) return;
        }

        synchronized (SCAN_LOCK) {
            if (scanRunning) {
                if (force) pendingForceRefresh = true;
                return;
            }
            scanRunning = true;
        }

        final Context appCtx = ctx != null ? ctx.getApplicationContext() : null;
        CLEAN_IO.execute(() -> {
            try {
                do {
                    pendingForceRefresh = false;
                    runProgressiveScan(appCtx);
                } while (pendingForceRefresh);
            } finally {
                synchronized (SCAN_LOCK) {
                    scanRunning = false;
                    pendingForceRefresh = false;
                }
            }
        });
    }

    public static CleanReport scan() {
        return scan(null);
    }

    public static CleanReport scan(Context ctx) {
        Context appCtx = ctx != null ? ctx.getApplicationContext() : null;
        return runProgressiveScan(appCtx);
    }

    private static CleanReport runProgressiveScan(Context appCtx) {
        CleanReport prevReport = cachedReport;
        if (prevReport == null && appCtx != null) {
            prevReport = loadDiskSnapshotIfFresh(appCtx);
        }
        CleanReport report = new CleanReport();
        report.thumbCacheBytes = ThumbnailLoader.getDiskCacheSizeBytes();

        File root = Environment.getExternalStorageDirectory();
        if (root == null || !root.exists()) {
            report.stage2Complete = true;
            cachedReport = report;
            dispatchStage1(report);
            dispatchComplete(report);
            return report;
        }

        long screenshotCutoff = System.currentTimeMillis() - OLD_SCREENSHOT_MS;
        Map<Long, List<File>> bySize = new HashMap<>();
        List<File> cameraCandidates = new ArrayList<>();

        // STAGE 0: Instant junk cache scan (~15ms) so Junk files row appears immediately on open
        scanRealJunkCaches(appCtx, root, report);
        // Only publish Stage-0 quick junk update when we have a valid previous snapshot to merge with;
        // on a cold/post-delete fresh scan (prevReport == null), wait for Stage-1 (~200ms) so the
        // Clean banner never flashes a misleading tiny ~81 MB junk-only total.
        if (prevReport != null && (report.totalJunkBytes() > 0L || !report.junkItems.isEmpty())) {
            CleanReport quickJunkSnap = report.copySnapshot();
            {
                quickJunkSnap.oldScreenshots.addAll(prevReport.oldScreenshots);
                quickJunkSnap.screenshotsBytes = prevReport.screenshotsBytes;
                quickJunkSnap.largeFiles.addAll(prevReport.largeFiles);
                quickJunkSnap.largeBytes = prevReport.largeBytes;
                quickJunkSnap.downloadedFiles.addAll(prevReport.downloadedFiles);
                quickJunkSnap.downloadsBytes = prevReport.downloadsBytes;
                quickJunkSnap.whatsappClutter.addAll(prevReport.whatsappClutter);
                quickJunkSnap.whatsappBytes = prevReport.whatsappBytes;
                quickJunkSnap.memesMedia.addAll(prevReport.memesMedia);
                quickJunkSnap.memesBytes = prevReport.memesBytes;
                quickJunkSnap.emptyFolders.addAll(prevReport.emptyFolders);
                quickJunkSnap.unusedApps.addAll(prevReport.unusedApps);
                quickJunkSnap.unusedAppsBytes = prevReport.unusedAppsBytes;
                quickJunkSnap.duplicateGroups.addAll(prevReport.duplicateGroups);
                quickJunkSnap.duplicates.addAll(prevReport.duplicates);
                quickJunkSnap.duplicatesBytes = prevReport.duplicatesBytes;
                quickJunkSnap.blurryPhotos.addAll(prevReport.blurryPhotos);
                quickJunkSnap.blurryBytes = prevReport.blurryBytes;
            }
            cachedReport = quickJunkSnap;
            dispatchStage1(quickJunkSnap);
        }

        // STAGE 1: Ultra-fast MediaStore SQL query (zero recursive filesystem walk!)
        boolean usedMediaStore = (appCtx != null) && scanStage1ViaMediaStore(
                appCtx, report, bySize, cameraCandidates, screenshotCutoff);
        if (!usedMediaStore) {
            walkFallback(root, report, bySize, cameraCandidates, screenshotCutoff, 0);
        }

        scanDownloadedFiles(root, report);
        scanMessengerClutter(root, report);
        if (appCtx != null) {
            scanUnusedApps(appCtx, report);
            scanEmptyFoldersSafe(root, report);
            scanMemesAndForwarded(root, report);
        }

        Collections.sort(report.oldScreenshots, (a, b) -> Long.compare(b.lastModified, a.lastModified));
        Collections.sort(report.downloadedFiles, (a, b) -> Long.compare(b.lastModified, a.lastModified));
        Collections.sort(report.unusedApps, (a, b) -> Long.compare(b.sizeBytes, a.sizeBytes));
        Collections.sort(report.whatsappClutter, (a, b) -> Long.compare(b.size, a.size));
        Collections.sort(report.junkItems, (a, b) -> Long.compare(b.size, a.size));
        Collections.sort(report.largeFiles, (a, b) -> Long.compare(b.size, a.size));
        Collections.sort(report.oldApks, (a, b) -> Long.compare(b.size, a.size));
        Collections.sort(report.memesMedia, (a, b) -> Long.compare(b.lastModified, a.lastModified));
        Collections.sort(report.emptyFolders, (a, b) -> a.name.compareToIgnoreCase(b.name));

        // Publish Stage-1 snapshot immediately (<150ms), carrying forward valid Stage-2 cards so nothing flickers/vanishes
        CleanReport stage1Snap = report.copySnapshot();
        carryForwardStage2(prevReport, stage1Snap);
        cachedReport = stage1Snap;
        dispatchStage1(stage1Snap);

        // STAGE 2A: Deep Exact Duplicates — publish immediately so Duplicates card appears without waiting for blur decode
        detectExactDuplicates(bySize, report);
        Collections.sort(report.duplicateGroups, (a, b) -> Long.compare(b.recoverableBytes, a.recoverableBytes));
        Collections.sort(report.duplicates, (a, b) -> Long.compare(b.size, a.size));
        if (!report.duplicates.isEmpty()) {
            CleanReport dupSnap = report.copySnapshot();
            if (prevReport != null && dupSnap.blurryPhotos.isEmpty() && !prevReport.blurryPhotos.isEmpty()) {
                dupSnap.blurryPhotos.addAll(prevReport.blurryPhotos);
                dupSnap.blurryBytes = prevReport.blurryBytes;
            }
            cachedReport = dupSnap;
            dispatchStage1(dupSnap);
        }

        // STAGE 2B: Blurry/Dark Photos + Installed APK check
        detectBlurryAndDarkPhotos(cameraCandidates, report);
        if (appCtx != null && !report.oldApks.isEmpty()) {
            report.installedApkCount = countInstalledApks(appCtx, report.oldApks);
        }
        Collections.sort(report.blurryPhotos, (a, b) -> Long.compare(b.lastModified, a.lastModified));

        report.stage2Complete = true;
        CleanReport finalSnap = report.copySnapshot();
        cachedReport = finalSnap;
        saveDiskSnapshot(appCtx, finalSnap);
        dispatchComplete(finalSnap);
        return finalSnap;
    }

    private static void dispatchStage1(final CleanReport snap) {
        if (LISTENERS.isEmpty()) return;
        MAIN.post(() -> {
            for (ScanListener l : LISTENERS) {
                try { l.onStage1Ready(snap); } catch (Throwable ignored) {}
            }
        });
    }

    private static void dispatchComplete(final CleanReport snap) {
        if (LISTENERS.isEmpty()) return;
        MAIN.post(() -> {
            for (ScanListener l : LISTENERS) {
                try { l.onComplete(snap); } catch (Throwable ignored) {}
            }
        });
    }

    private static boolean scanStage1ViaMediaStore(Context ctx, CleanReport report,
                                                   Map<Long, List<File>> bySize,
                                                   List<File> cameraCandidates,
                                                   long screenshotCutoff) {
        ContentResolver cr = ctx.getContentResolver();
        Uri uri = MediaStore.Files.getContentUri("external");
        String[] proj = {
                MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.MIME_TYPE
        };
        int rows = 0;
        try (Cursor c = cr.query(uri, proj, null, null, null)) {
            if (c == null) return false;
            int colData = c.getColumnIndex(MediaStore.Files.FileColumns.DATA);
            int colName = c.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME);
            int colSize = c.getColumnIndex(MediaStore.Files.FileColumns.SIZE);
            int colMod = c.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED);
            int colMime = c.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE);
            if (colData < 0) return false;

            while (c.moveToNext()) {
                String path = c.getString(colData);
                if (path == null || path.isEmpty()) continue;
                if (path.contains("/Android/data/") || path.contains("/Android/obb/") || path.contains("/.")) continue;

                long len = colSize >= 0 ? Math.max(0L, c.getLong(colSize)) : 0L;
                long modMs = colMod >= 0 ? c.getLong(colMod) * 1000L : 0L;
                String fn = colName >= 0 ? c.getString(colName) : null;
                if (fn == null || fn.isEmpty()) {
                    int sl = path.lastIndexOf('/');
                    fn = sl >= 0 ? path.substring(sl + 1) : path;
                }
                if (fn.startsWith(".")) continue;
                rows++;

                String lower = fn.toLowerCase(Locale.US);
                String pathLower = path.toLowerCase(Locale.US);
                String mime = (colMime >= 0) ? c.getString(colMime) : null;
                if (mime == null || mime.isEmpty()) mime = FormatUtils.guessMimeType(fn);

                if (path.contains("/Android/media/")) {
                    if (len > 4096L) {
                        List<File> bucket = bySize.get(len);
                        if (bucket == null) {
                            bucket = new ArrayList<>(2);
                            bySize.put(len, bucket);
                        }
                        bucket.add(new File(path));
                    }
                    continue;
                }
                boolean isLarge = len >= LARGE_THRESHOLD;
                boolean isApk = lower.endsWith(".apk");
                boolean isJunk = isJunkExtension(lower);
                boolean inScreenshotDir = pathLower.contains("/screenshots/");
                boolean isOldShot = (inScreenshotDir || lower.startsWith("screenshot_") || lower.startsWith("screen_"))
                        && mime.startsWith("image/") && modMs > 0L && modMs < screenshotCutoff;
                boolean inCameraDir = !inScreenshotDir
                        && (pathLower.contains("/dcim/camera/") || pathLower.contains("/pictures/"));
                boolean isBlurCandidate = inCameraDir && len > 50L * 1024L && len < 25L * 1024L * 1024L
                        && (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png"));

                if (isLarge || isApk || isJunk || isOldShot) {
                    File f = new File(path);
                    if (!f.exists() || f.isDirectory()) continue;
                    FileItem fi = new FileItem(fn, path, len, modMs, false, mime, 0);
                    if (isLarge) {
                        report.largeFiles.add(fi);
                        report.largeBytes += len;
                        if (mime.startsWith("video/") && len >= LARGE_VIDEO_THRESHOLD) {
                            report.largeVideosCount++;
                            report.largeVideosBytes += len;
                        }
                    }
                    if (isApk) {
                        report.oldApks.add(fi);
                        report.apksBytes += len;
                    }
                    if (isJunk && isSafeDeletableJunkFile(f)) {
                        report.junkItems.add(fi);
                        report.junkBytes += len;
                    }
                    if (isOldShot) {
                        report.oldScreenshots.add(fi);
                        report.screenshotsBytes += len;
                    }
                }

                if (isBlurCandidate) {
                    cameraCandidates.add(new File(path));
                }

                if (len > 4096L) {
                    List<File> bucket = bySize.get(len);
                    if (bucket == null) {
                        bucket = new ArrayList<>(2);
                        bySize.put(len, bucket);
                    }
                    bucket.add(new File(path));
                }
            }
        } catch (Throwable ignored) {
            return false;
        }
        return rows > 0;
    }

    private static boolean isJunkExtension(String lower) {
        return lower.endsWith(".tmp") || lower.endsWith(".temp")
                || lower.endsWith(".bak") || lower.endsWith(".log")
                || lower.endsWith(".cache") || lower.endsWith(".exo")
                || lower.endsWith(".part") || lower.endsWith(".crdownload")
                || "thumbs.db".equals(lower);
    }

    private static boolean isSafeDeletableJunkFile(File f) {
        if (f == null || !f.exists() || !f.isFile()) return false;
        String name = f.getName();
        if (".nomedia".equalsIgnoreCase(name) || DISK_SNAPSHOT_FILE.equals(name)) return false;
        if (f.canWrite()) return true;
        File parent = f.getParentFile();
        return parent != null && parent.canWrite();
    }

    /**
     * Scans real Android junk caches (shared thumbnail caches, messenger temp/trash caches,
     * accessible Android/media caches, and Filey external cache) — strictly verified deletable.
     */
    private static void scanRealJunkCaches(Context ctx, File root, CleanReport report) {
        if (root == null || report == null) return;
        Set<String> seen = new HashSet<>();
        for (FileItem fi : report.junkItems) {
            if (fi != null && fi.path != null) seen.add(fi.path);
        }

        String[] knownCacheDirs = {
                "DCIM/.thumbnails",
                "Pictures/.thumbnails",
                "Movies/.thumbnails",
                "Music/.thumbnails",
                "WhatsApp/.Shared",
                "WhatsApp/.Trash",
                "Android/media/com.whatsapp/WhatsApp/.Shared",
                "Android/media/com.whatsapp/WhatsApp/.Trash",
                "Android/media/com.whatsapp.w4b/WhatsApp Business/.Shared",
                "Android/media/com.whatsapp.w4b/WhatsApp Business/.Trash",
                "MIUI/debug_log",
                "Download/.temp",
                "Download/.tmp"
        };

        int[] budget = { 1500 };
        for (String rel : knownCacheDirs) {
            if (budget[0] <= 0) break;
            File dir = new File(root, rel);
            if (dir.exists() && dir.isDirectory()) {
                collectCacheDirFiles(dir, report, seen, 0, 2, budget);
            }
        }

        // Scan accessible Android/media/*/cache folders
        File androidMedia = new File(root, "Android/media");
        if (budget[0] > 0 && androidMedia.exists() && androidMedia.isDirectory()) {
            File[] pkgDirs = androidMedia.listFiles();
            if (pkgDirs != null) {
                for (File pkgDir : pkgDirs) {
                    if (budget[0] <= 0) break;
                    if (pkgDir == null || !pkgDir.isDirectory()) continue;
                    File cacheSub = new File(pkgDir, "cache");
                    if (cacheSub.exists() && cacheSub.isDirectory()) {
                        collectCacheDirFiles(cacheSub, report, seen, 0, 2, budget);
                    }
                }
            }
        }

        // Include Filey's own external cache dir (if any)
        if (ctx != null && budget[0] > 0) {
            File extCache = ctx.getExternalCacheDir();
            if (extCache != null && extCache.exists() && extCache.isDirectory()) {
                collectCacheDirFiles(extCache, report, seen, 0, 2, budget);
            }
        }
    }

    private static void collectCacheDirFiles(File dir, CleanReport report, Set<String> seen,
                                             int depth, int maxDepth, int[] budget) {
        if (dir == null || depth > maxDepth || budget[0] <= 0) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        boolean dirWritable = dir.canWrite();
        for (File f : children) {
            if (budget[0] <= 0) break;
            if (f == null) continue;
            if (f.isDirectory()) {
                collectCacheDirFiles(f, report, seen, depth + 1, maxDepth, budget);
                continue;
            }
            String name = f.getName();
            if (".nomedia".equalsIgnoreCase(name) || DISK_SNAPSHOT_FILE.equals(name)) continue;
            if (!dirWritable && !f.canWrite()) continue;
            String path = f.getAbsolutePath();
            if (seen.add(path)) {
                long len = Math.max(0L, f.length());
                if (len <= 0L) continue;
                report.junkItems.add(new FileItem(name, path, len, 0L, false, FormatUtils.guessMimeType(name), 0));
                report.junkBytes += len;
                budget[0]--;
            }
        }
    }

    private static boolean deleteJunkFile(Context ctx, File f) {
        if (f == null) return false;
        if (!f.exists()) return true;
        if (f.delete()) return true;
        if (ctx != null) {
            try {
                ctx.getContentResolver().delete(
                        MediaStore.Files.getContentUri("external"),
                        MediaStore.MediaColumns.DATA + "=?",
                        new String[]{ f.getAbsolutePath() }
                );
            } catch (Throwable ignored) {}
        }
        return !f.exists();
    }

    /**
     * Real 1-tap Junk Cleaner: removes verified temp/log/bak/cache/.thumbnails/empty folders,
     * and Filey's disk thumbnail cache synchronously, returning exact bytes freed.
     */
    public static long cleanJunk(Context ctx) {
        return cleanJunkWithProgress(ctx, null);
    }

    public static long cleanJunkWithProgress(Context ctx, JunkProgressCallback cb) {
        Context appCtx = ctx != null ? ctx.getApplicationContext() : null;
        CleanReport rep = cachedReport;
        if (rep == null && appCtx != null) {
            rep = loadDiskSnapshotIfFresh(appCtx);
        }

        // If junk list is empty, do a fast real-cache sweep so 1-tap clean never misses fresh caches
        List<FileItem> snapshot = new ArrayList<>();
        if (rep != null && !rep.junkItems.isEmpty()) {
            snapshot.addAll(rep.junkItems);
        } else {
            File root = Environment.getExternalStorageDirectory();
            CleanReport quick = new CleanReport();
            if (root != null && root.exists()) {
                scanRealJunkCaches(appCtx, root, quick);
            }
            snapshot.addAll(quick.junkItems);
        }

        int totalSteps = snapshot.size() + 1; // +1 for thumbnail cache wipe
        int doneSteps = 0;
        long freed = 0L;

        if (cb != null) cb.onProgress(0, totalSteps, 0L, "Thumbnail cache");

        // 1. Synchronously clear Filey disk thumbnail cache (returns exact freed bytes)
        long thumbFreed = ThumbnailLoader.clearCacheSync();
        freed += thumbFreed;
        doneSteps++;
        if (cb != null) cb.onProgress(doneSteps, totalSteps, freed, "Thumbnail cache");

        // 2. Delete verified junk files & empty directories with MediaStore fallback
        List<String> deletedPaths = new ArrayList<>();
        List<FileItem> remainingItems = new ArrayList<>();
        long remainingBytes = 0L;

        for (FileItem fi : snapshot) {
            if (fi == null || fi.path == null) {
                doneSteps++;
                continue;
            }
            if (fi.isDirectory) {
                File d = new File(fi.path);
                if (d.exists() && d.isDirectory()) {
                    String[] ch = d.list();
                    if (ch == null || ch.length == 0) {
                        if (d.delete()) {
                            deletedPaths.add(fi.path);
                        } else {
                            remainingItems.add(fi);
                        }
                    }
                }
                doneSteps++;
                if (cb != null) cb.onProgress(doneSteps, totalSteps, freed, fi.name != null ? fi.name : "Empty folder");
                continue;
            }

            File f = new File(fi.path);
            if (f.exists() && f.isFile()) {
                long len = Math.max(0L, f.length());
                if (deleteJunkFile(appCtx, f)) {
                    freed += len;
                    deletedPaths.add(fi.path);
                } else {
                    remainingItems.add(fi);
                    remainingBytes += len;
                }
            }
            doneSteps++;
            if (cb != null) cb.onProgress(doneSteps, totalSteps, freed, formatJunkProgressLabel(fi.path, fi.name != null ? fi.name : f.getName()));
        }

        // 3. Sync MediaStore & FileIndexDb so deleted junk never reappears on next scan
        if (appCtx != null && !deletedPaths.isEmpty()) {
            try {
                FileIndexDb.get(appCtx).removePathsAsync(deletedPaths);
            } catch (Throwable ignored) {}
            try {
                int scanLimit = Math.min(deletedPaths.size(), 150);
                String[] arr = deletedPaths.subList(0, scanLimit).toArray(new String[0]);
                MediaScannerConnection.scanFile(appCtx, arr, null, null);
            } catch (Throwable ignored) {}
        }

        // 4. Update cached report & persist updated disk snapshot immediately
        if (rep != null) {
            rep.junkItems.clear();
            rep.junkItems.addAll(remainingItems);
            rep.junkBytes = remainingBytes;
            long postThumbBytes = ThumbnailLoader.getDiskCacheSizeBytes();
            rep.thumbCacheBytes = postThumbBytes >= 128L * 1024L ? postThumbBytes : 0L;
            int remDirs = 0;
            for (FileItem rfi : remainingItems) {
                if (rfi.isDirectory) remDirs++;
            }
            rep.emptyFolderCount = remDirs;
            saveDiskSnapshot(appCtx, rep);
        }

        FolderSizeCache.clearAll();
        if (appCtx != null) {
            StorageEngine.invalidateStatsCache(appCtx);
        }
        return freed;
    }

    private static String formatJunkProgressLabel(String path, String name) {
        String safeName = (name != null && !name.isEmpty()) ? name : "Cache file";
        if (path == null) return safeName;
        String pl = path.toLowerCase(Locale.US);
        if (pl.contains("/.thumbnails/") || pl.contains("/thumbnails/")) {
            return "Thumbnail cache \u00B7 " + safeName;
        }
        if (pl.contains("/cache/") || pl.endsWith(".cache")) {
            return "App cache \u00B7 " + safeName;
        }
        if (pl.endsWith(".tmp") || pl.endsWith(".temp") || pl.endsWith(".log") || pl.endsWith(".bak")) {
            return "Temp file \u00B7 " + safeName;
        }
        return safeName;
    }

    private static void walkFallback(File dir, CleanReport report, Map<Long, List<File>> bySize,
                                     List<File> cameraCandidates, long screenshotCutoff, int depth) {
        if (depth > 6 || dir == null) return;
        String name = dir.getName();
        if (depth > 0 && (name.startsWith(".") || "Android".equals(name))) return;

        File[] children = dir.listFiles();
        if (children == null) return;
        if (depth > 0 && children.length == 0) {
            report.junkItems.add(FileItem.fromFile(dir, "inode/directory"));
            report.emptyFolderCount++;
            return;
        }

        String dirPathLower = dir.getAbsolutePath().toLowerCase(Locale.US);
        boolean inScreenshotDir = dirPathLower.contains("/screenshots");
        boolean inCameraDir = dirPathLower.contains("/dcim/camera") || dirPathLower.contains("/pictures/");

        for (File f : children) {
            String fn = f.getName();
            if (fn.startsWith(".")) continue;
            if (f.isDirectory()) {
                walkFallback(f, report, bySize, cameraCandidates, screenshotCutoff, depth + 1);
            } else {
                long len = f.length();
                String lower = fn.toLowerCase(Locale.US);
                String mime = FormatUtils.guessMimeType(fn);

                if (len >= LARGE_THRESHOLD) {
                    report.largeFiles.add(FileItem.fromFile(f, mime));
                    report.largeBytes += len;
                    if (mime.startsWith("video/") && len >= LARGE_VIDEO_THRESHOLD) {
                        report.largeVideosCount++;
                        report.largeVideosBytes += len;
                    }
                }
                if (lower.endsWith(".apk")) {
                    report.oldApks.add(FileItem.fromFile(f, mime));
                    report.apksBytes += len;
                }
                if ((isJunkExtension(lower) || len == 0L) && isSafeDeletableJunkFile(f)) {
                    report.junkItems.add(FileItem.fromFile(f, mime));
                    report.junkBytes += len;
                }
                if ((inScreenshotDir || lower.startsWith("screenshot_") || lower.startsWith("screen_"))
                        && mime.startsWith("image/") && f.lastModified() > 0L && f.lastModified() < screenshotCutoff) {
                    report.oldScreenshots.add(FileItem.fromFile(f, mime));
                    report.screenshotsBytes += len;
                }
                if (inCameraDir && !inScreenshotDir && len > 50L * 1024L && len < 25L * 1024L * 1024L
                        && (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png"))) {
                    cameraCandidates.add(f);
                }
                if (len > 4096L) {
                    List<File> list = bySize.get(len);
                    if (list == null) {
                        list = new ArrayList<>();
                        bySize.put(len, list);
                    }
                    list.add(f);
                }
            }
        }
    }

    private static void scanDownloadedFiles(File root, CleanReport report) {
        File dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (dlDir == null || !dlDir.exists()) {
            dlDir = new File(root, "Download");
        }
        if (!dlDir.exists() || !dlDir.isDirectory()) return;
        walkDownloads(dlDir, report, 0);
    }

    private static void walkDownloads(File dir, CleanReport report, int depth) {
        if (depth > 4 || dir == null) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            String fn = f.getName();
            if (fn.startsWith(".")) continue;
            if (f.isDirectory()) {
                walkDownloads(f, report, depth + 1);
            } else if (f.isFile()) {
                long len = f.length();
                if (len <= 0L) continue;
                report.downloadedFiles.add(FileItem.fromFile(f, FormatUtils.guessMimeType(fn)));
                report.downloadsBytes += len;
            }
        }
    }

    public static boolean isSystemHelperPackage(String pkg) {
        if (pkg == null) return true;
        String p = pkg.toLowerCase(Locale.ROOT);
        return p.equals("com.google.android.safetycore")
                || p.equals("com.google.android.contactkeys")
                || p.equals("com.android.devverifier")
                || p.equals("com.google.android.verifier")
                || p.startsWith("com.android.providers.")
                || p.startsWith("com.google.android.overlay.");
    }

    private static void scanUnusedApps(Context ctx, CleanReport report) {
        try {
            PackageManager pm = ctx.getPackageManager();
            String selfPkg = ctx.getPackageName();
            long now = System.currentTimeMillis();
            long cutoff = now - UNUSED_APP_MS;
            boolean hasUsage = StorageEngine.hasUsageStatsPermission(ctx);
            StorageStatsManager ssm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? (StorageStatsManager) ctx.getSystemService(Context.STORAGE_STATS_SERVICE)
                    : null;

            Map<String, Long> usageMap = new HashMap<>();
            if (hasUsage) {
                try {
                    UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
                    if (usm != null) {
                        List<UsageStats> stats = usm.queryUsageStats(
                                UsageStatsManager.INTERVAL_YEARLY, now - 365L * 86_400_000L, now);
                        if (stats != null) {
                            for (UsageStats u : stats) {
                                if (u == null || u.getPackageName() == null) continue;
                                long t = u.getLastTimeUsed();
                                Long prev = usageMap.get(u.getPackageName());
                                if (prev == null || t > prev) usageMap.put(u.getPackageName(), t);
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }

            List<PackageInfo> pkgs = pm.getInstalledPackages(0);
            if (pkgs == null) return;
            for (PackageInfo pi : pkgs) {
                if (pi == null || pi.applicationInfo == null) continue;
                ApplicationInfo ai = pi.applicationInfo;
                if (selfPkg.equals(pi.packageName)) continue;
                if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                if ((ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) continue;
                if (isSystemHelperPackage(pi.packageName)) continue;
                if (pm.getLaunchIntentForPackage(pi.packageName) == null) continue;

                long lastUsed;
                Long tracked = usageMap.get(pi.packageName);
                if (tracked != null && tracked > 0L) {
                    lastUsed = tracked;
                } else if (hasUsage && pi.firstInstallTime > 0L) {
                    lastUsed = pi.firstInstallTime;
                } else {
                    lastUsed = Math.max(pi.lastUpdateTime, pi.firstInstallTime);
                }

                if (lastUsed > 0L && lastUsed < cutoff) {
                    long appBytes = StorageEngine.computeAppTotalBytes(ctx, ai, ssm, hasUsage);
                    CharSequence lbl = ai.loadLabel(pm);
                    String name = (lbl != null && lbl.length() > 0) ? lbl.toString() : pi.packageName;
                    report.unusedApps.add(new UnusedAppEntry(pi.packageName, name, appBytes, lastUsed));
                    report.unusedAppsBytes += appBytes;
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void scanMessengerClutter(File root, CleanReport report) {
        String[] relDirs = {
                "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/Sent",
                "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/Sent",
                "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents/Sent",
                "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio/Sent",
                "WhatsApp/Media/WhatsApp Images/Sent",
                "WhatsApp/Media/WhatsApp Video/Sent",
                "WhatsApp/Media/WhatsApp Documents/Sent",
                "Telegram/Telegram Images",
                "Telegram/Telegram Video"
        };
        Set<String> added = new HashSet<>();
        for (String rel : relDirs) {
            File dir = new File(root, rel);
            if (!dir.exists() || !dir.isDirectory()) continue;
            File[] files = dir.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (!f.isFile() || f.getName().startsWith(".")) continue;
                if (!added.add(f.getAbsolutePath())) continue;
                long len = f.length();
                if (len <= 0L) continue;
                String mime = FormatUtils.guessMimeType(f.getName());
                report.whatsappClutter.add(FileItem.fromFile(f, mime));
                report.whatsappBytes += len;
            }
        }
    }


    private static final Set<String> PROTECTED_TOP_DIRS = new HashSet<>(java.util.Arrays.asList(
            "android", "dcim", "pictures", "movies", "music", "documents",
            "download", "downloads", "ringtones", "notifications", "alarms",
            "podcasts", "audiobooks", "recordings", "lost.dir"));

    private static void scanEmptyFoldersSafe(File root, CleanReport report) {
        if (root == null || !root.isDirectory()) return;
        Set<String> seen = new HashSet<>();
        walkEmptyFolders(root, 0, seen, report);
        report.emptyFolderCount = report.emptyFolders.size();
    }

    private static void walkEmptyFolders(File dir, int depth, Set<String> seen, CleanReport report) {
        if (dir == null || depth > 5 || report.emptyFolders.size() >= 150) return;
        String name = dir.getName();
        if (depth > 0) {
            if (name == null || name.isEmpty() || name.startsWith(".")) return;
            String lower = name.toLowerCase(Locale.US);
            if ("android".equals(lower)) return;
        }
        File[] children = dir.listFiles();
        if (children == null) return;
        if (children.length == 0) {
            if (depth > 0) {
                String lower = name.toLowerCase(Locale.US);
                if (depth == 1 && PROTECTED_TOP_DIRS.contains(lower)) return;
                String p = dir.getAbsolutePath();
                if (seen.add(p)) {
                    report.emptyFolders.add(FileItem.fromFile(dir, "inode/directory"));
                }
            }
            return;
        }
        for (File c : children) {
            if (c != null && c.isDirectory()) {
                walkEmptyFolders(c, depth + 1, seen, report);
            }
        }
    }

    private static void scanMemesAndForwarded(File root, CleanReport report) {
        if (root == null || !root.isDirectory()) return;
        String[] relDirs = {
                "WhatsApp/Media/WhatsApp Images",
                "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images",
                "Telegram/Telegram Images",
                "Pictures/ShareChat",
                "Pictures/Instagram",
                "Pictures/Reddit",
                "Pictures/Twitter",
                "Pictures/Pinterest",
                "Pictures/Facebook",
                "Pictures/Memes",
                "Download"
        };
        Set<String> seen = new HashSet<>();
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;

        for (String rel : relDirs) {
            File dir = new File(root, rel);
            if (!dir.isDirectory()) continue;
            File[] files = dir.listFiles();
            if (files == null) continue;
            String relLower = rel.toLowerCase(Locale.US);
            boolean socialDir = !relLower.equals("download");
            for (File f : files) {
                if (report.memesMedia.size() >= 200) return;
                if (f == null || !f.isFile()) continue;
                String fn = f.getName();
                if (fn.startsWith(".")) continue;
                String lower = fn.toLowerCase(Locale.US);
                if (!(lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                        || lower.endsWith(".png") || lower.endsWith(".webp"))) continue;
                long len = f.length();
                if (len < 10_000L || len > 700_000L) continue;
                if (!seen.add(f.getAbsolutePath())) continue;

                boolean nameHint = lower.contains("-wa") || lower.contains("meme")
                        || lower.contains("funny") || lower.contains("sharechat")
                        || lower.contains("fb_img") || lower.contains("status")
                        || lower.contains("pin_") || lower.contains("reddit")
                        || lower.contains("sticker");
                if (!nameHint && !socialDir) continue;

                // Fast bounds-only check (zero pixel decode): exclude high-res camera/DSLR shots
                opts.outWidth = 0;
                opts.outHeight = 0;
                try {
                    BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
                } catch (Throwable ignored) {}
                int maxDim = Math.max(opts.outWidth, opts.outHeight);
                if (maxDim > 0 && maxDim > 1600 && !nameHint) continue;

                String mime = FormatUtils.guessMimeType(fn);
                report.memesMedia.add(FileItem.fromFile(f, mime));
                report.memesBytes += len;
            }
        }
    }

    private static void detectExactDuplicates(Map<Long, List<File>> bySize, CleanReport report) {
        for (Map.Entry<Long, List<File>> entry : bySize.entrySet()) {
            List<File> group = entry.getValue();
            if (group.size() < 2) continue;

            // Stage 2A: Fast 64KB Head + Mid + Tail SHA-256
            Map<String, List<File>> byPartial = new HashMap<>();
            for (File f : group) {
                if (!f.exists() || !f.isFile()) continue;
                String partialHash = sha256HeadMidTail(f);
                if (partialHash == null) continue;
                List<File> b = byPartial.get(partialHash);
                if (b == null) {
                    b = new ArrayList<>();
                    byPartial.put(partialHash, b);
                }
                b.add(f);
            }

            // Stage 2B: Full Streaming SHA-256 for remaining collisions (capped at 120MB)
            for (List<File> partialMatch : byPartial.values()) {
                if (partialMatch.size() < 2) continue;
                Map<String, List<File>> byFull = new HashMap<>();
                for (File f : partialMatch) {
                    long len = f.length();
                    String fullHash = (len <= HEAD_TAIL_BYTES * 3L || len > FULL_HASH_MAX_BYTES)
                            ? "partial_ok"
                            : sha256Full(f);
                    if (fullHash == null) continue;
                    List<File> b = byFull.get(fullHash);
                    if (b == null) {
                        b = new ArrayList<>();
                        byFull.put(fullHash, b);
                    }
                    b.add(f);
                }
                for (List<File> dupes : byFull.values()) {
                    if (dupes.size() < 2) continue;
                    Collections.sort(dupes, (a, b) -> {
                        int c = Long.compare(a.lastModified(), b.lastModified());
                        return c != 0 ? c : Integer.compare(a.getAbsolutePath().length(), b.getAbsolutePath().length());
                    });
                    File origFile = dupes.get(0);
                    FileItem origItem = FileItem.fromFile(origFile, FormatUtils.guessMimeType(origFile.getName()));
                    List<FileItem> copies = new ArrayList<>();
                    for (int i = 1; i < dupes.size(); i++) {
                        File d = dupes.get(i);
                        FileItem copyItem = FileItem.fromFile(d, FormatUtils.guessMimeType(d.getName()));
                        copies.add(copyItem);
                        report.duplicates.add(copyItem);
                        report.duplicatesBytes += d.length();
                    }
                    report.duplicateGroups.add(new DuplicateGroup(origItem, copies));
                }
            }
        }
    }

    private static void detectBlurryAndDarkPhotos(List<File> candidates, CleanReport report) {
        if (candidates.isEmpty()) return;
        Collections.sort(candidates, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        int limit = Math.min(candidates.size(), MAX_BLUR_PHOTOS);
        for (int i = 0; i < limit; i++) {
            File f = candidates.get(i);
            if (!f.exists() || !f.isFile()) continue;
            if (isBlurryOrDark(f)) {
                report.blurryPhotos.add(FileItem.fromFile(f, FormatUtils.guessMimeType(f.getName())));
                report.blurryBytes += f.length();
            }
        }
    }

    private static boolean isBlurryOrDark(File file) {
        Bitmap bmp = null;
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            if (opts.outWidth < 160 || opts.outHeight < 160) return false;

            int maxDim = Math.max(opts.outWidth, opts.outHeight);
            int sample = 1;
            while (maxDim / (sample * 2) >= 128) sample *= 2;
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            bmp = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            if (bmp == null) return false;

            int w = bmp.getWidth();
            int h = bmp.getHeight();
            if (w < 32 || h < 32) return false;

            int[] pixels = new int[w * h];
            bmp.getPixels(pixels, 0, w, 0, 0, w, h);

            int[] gray = new int[w * h];
            double sumL = 0.0;
            double sumL2 = 0.0;
            for (int i = 0; i < pixels.length; i++) {
                int p = pixels[i];
                int r = (p >> 16) & 0xFF;
                int g = (p >> 8) & 0xFF;
                int b = p & 0xFF;
                int lum = (r * 77 + g * 150 + b * 29) >> 8;
                gray[i] = lum;
                sumL += lum;
                sumL2 += (double) lum * lum;
            }
            double n = pixels.length;
            double meanL = sumL / n;
            double stdL = Math.sqrt(Math.max(0.0, (sumL2 / n) - (meanL * meanL)));
            if (meanL < DARK_MEAN_THRESHOLD && stdL < DARK_STD_THRESHOLD) {
                return true;
            }

            double lapSum = 0.0;
            double lapSum2 = 0.0;
            int lapCount = 0;
            for (int y = 1; y < h - 1; y++) {
                int row = y * w;
                for (int x = 1; x < w - 1; x++) {
                    int idx = row + x;
                    int lap = (gray[idx] << 2) - gray[idx - 1] - gray[idx + 1] - gray[idx - w] - gray[idx + w];
                    lapSum += lap;
                    lapSum2 += (double) lap * lap;
                    lapCount++;
                }
            }
            if (lapCount == 0) return false;
            double lapMean = lapSum / lapCount;
            double lapVar = (lapSum2 / lapCount) - (lapMean * lapMean);
            return lapVar < LAPLACIAN_BLUR_THRESHOLD;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (bmp != null) bmp.recycle();
        }
    }

    @SuppressWarnings("deprecation")
    private static int countInstalledApks(Context ctx, List<FileItem> apks) {
        int installed = 0;
        PackageManager pm = ctx.getPackageManager();
        for (FileItem item : apks) {
            try {
                PackageInfo archive = pm.getPackageArchiveInfo(item.path, 0);
                if (archive == null || archive.packageName == null) continue;
                PackageInfo existing = pm.getPackageInfo(archive.packageName, 0);
                if (existing != null && existing.versionCode >= archive.versionCode) {
                    installed++;
                }
            } catch (Throwable ignored) {}
        }
        return installed;
    }

    private static String sha256HeadMidTail(File f) {
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long len = raf.length();
            byte[] buf = new byte[HEAD_TAIL_BYTES];
            int headRead = raf.read(buf, 0, (int) Math.min(len, HEAD_TAIL_BYTES));
            if (headRead > 0) md.update(buf, 0, headRead);
            if (len > HEAD_TAIL_BYTES * 3L) {
                long midStart = (len / 2L) - (HEAD_TAIL_BYTES / 2L);
                raf.seek(midStart);
                int midRead = raf.read(buf, 0, HEAD_TAIL_BYTES);
                if (midRead > 0) md.update(buf, 0, midRead);
            }
            if (len > HEAD_TAIL_BYTES) {
                long tailStart = Math.max(HEAD_TAIL_BYTES, len - HEAD_TAIL_BYTES);
                raf.seek(tailStart);
                int tailRead = raf.read(buf, 0, (int) Math.min(HEAD_TAIL_BYTES, len - tailStart));
                if (tailRead > 0) md.update(buf, 0, tailRead);
            }
            return toHex(md.digest());
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String sha256Full(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
            return toHex(md.digest());
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String toHex(byte[] digest) {
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
