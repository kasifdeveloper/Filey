package com.filey.manager.engine;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import com.filey.manager.data.AppPrefs;
import com.filey.manager.data.FavoritesStore;
import com.filey.manager.data.FileIndexDb;
import com.filey.manager.provider.FileyContentProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.UUID;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Industrial FileOps 2.0:
 * - Zero-copy FileChannel.transferTo() in 2 MB chunks with mid-file cancel support
 * - Conflict resolution rules from AppPrefs (Keep both vs Replace)
 * - Exact byte-level progress reporting + timestamp preservation
 * - Live FileIndexDb + FolderSizeCache invalidation
 */
public final class FileOps {
    private static final long CHANNEL_CHUNK_BYTES = 2L * 1024L * 1024L; // 2 MB chunks

    public interface ByteProgressCallback {
        void onBytesCopied(String currentName, long deltaBytes);
    }

    public interface ItemProgressCallback {
        void onItemProgress(int done, int total, String currentName);
    }

    public interface SmartProgressCallback {
        void onProgress(long doneBytes, long totalBytes, int doneItems, int totalItems, String currentName);
    }

    private FileOps() {}

    public static long measureTotalBytes(List<String> paths) {
        if (paths == null || paths.isEmpty()) return 0L;
        long total = 0L;
        ArrayDeque<File> stack = new ArrayDeque<>();
        for (String p : paths) {
            if (p != null) stack.push(new File(p));
        }
        int guard = 0;
        while (!stack.isEmpty() && guard < 50000) {
            File f = stack.pop();
            guard++;
            if (!f.exists()) continue;
            if (f.isDirectory()) {
                File[] children = f.listFiles();
                if (children != null) {
                    for (File c : children) stack.push(c);
                }
            } else {
                total += Math.max(0L, f.length());
            }
        }
        return total;
    }

    public static boolean createFolder(Context ctx, String parentDir, String name) {
        if (name == null || name.trim().isEmpty()) return false;
        File target = new File(parentDir, name.trim());
        boolean ok = !target.exists() && target.mkdirs();
        if (ok) {
            FileIndexDb.get(ctx).upsertFileAsync(target);
            StorageEngine.invalidateStatsCache(null); FolderSizeCache.invalidatePath(parentDir);
            scanPaths(ctx, CollectionsSingle(target.getAbsolutePath()));
        }
        return ok;
    }

    public static final class RenameResult {
        public final boolean ok;
        public final File oldFile;
        public final File newFile;
        public final String errorMessage;

        private RenameResult(boolean ok, File oldFile, File newFile, String errorMessage) {
            this.ok = ok;
            this.oldFile = oldFile;
            this.newFile = newFile;
            this.errorMessage = errorMessage;
        }

        public static RenameResult success(File oldFile, File newFile) {
            return new RenameResult(true, oldFile, newFile, null);
        }

        public static RenameResult error(File oldFile, String errorMessage) {
            return new RenameResult(false, oldFile, null, errorMessage);
        }
    }

    /**
     * Validates a single filename or folder name across Android FUSE / FAT32 / exFAT / ext4 rules.
     * Returns null when valid, or a user-facing error message when invalid.
     */
    public static String validateFileName(String rawName) {
        if (rawName == null) return "Name cannot be empty";
        String trimmed = rawName.trim();
        if (trimmed.isEmpty()) return "Name cannot be empty";
        if (".".equals(trimmed) || "..".equals(trimmed)) return "Invalid filename";
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < 32 || c == '/' || c == '\\' || c == ':' || c == '*'
                    || c == '?' || c == '"' || c == '<' || c == '>' || c == '|') {
                return "Name cannot contain / \\ : * ? \" < > |";
            }
        }
        if (trimmed.getBytes(StandardCharsets.UTF_8).length > 255) {
            return "Name is too long (max 255 bytes)";
        }
        return null;
    }

    public static File rename(Context ctx, String path, String newName) {
        RenameResult r = renameDetailed(ctx, path, newName);
        return r.ok ? r.newFile : null;
    }

    public static RenameResult renameDetailed(Context ctx, String path, String newName) {
        if (path == null || path.isEmpty()) return RenameResult.error(null, "File not found");
        File src = new File(path);
        if (!src.exists()) return RenameResult.error(src, "File no longer exists");
        File parent = src.getParentFile();
        if (parent == null) return RenameResult.error(src, "Cannot rename root directory");

        String validationErr = validateFileName(newName);
        if (validationErr != null) return RenameResult.error(src, validationErr);

        String trimmed = newName.trim();
        if (src.getName().equals(trimmed)) {
            return RenameResult.success(src, src);
        }

        File dst = new File(parent, trimmed);
        boolean caseOnlyChange = src.getName().equalsIgnoreCase(trimmed);
        if (!caseOnlyChange && dst.exists()) {
            return RenameResult.error(src, "An item with this name already exists");
        }

        boolean renamedOk = false;
        if (caseOnlyChange) {
            // Android FUSE / FAT32 / exFAT treats case-only rename as same-file collision.
            // Perform a safe 2-step temp rename with rollback protection.
            File tmp = new File(parent, ".__filey_case_" + UUID.randomUUID().toString().substring(0, 8));
            if (src.renameTo(tmp)) {
                if (tmp.renameTo(dst)) {
                    renamedOk = true;
                } else {
                    tmp.renameTo(src); // rollback
                }
            }
        } else {
            renamedOk = src.renameTo(dst);
        }

        if (!renamedOk) {
            return RenameResult.error(src, "Permission denied or storage is read-only");
        }

        String oldAbs = src.getAbsolutePath();
        String newAbs = dst.getAbsolutePath();
        String parentAbs = parent.getAbsolutePath();

        if (ctx != null) {
            Context appCtx = ctx.getApplicationContext();
            FavoritesStore.get(appCtx).updatePath(oldAbs, newAbs);
            FileIndexDb.get(appCtx).renamePathAsync(oldAbs, dst);
            CleanEngine.renamePathInCache(appCtx, oldAbs, dst);
            ThumbnailLoader.renameCachedKey(oldAbs, newAbs);
            StorageEngine.invalidateStatsCache(appCtx);
            StorageEngine.invalidateDirectoryCache(parentAbs);
            FolderSizeCache.invalidatePath(parentAbs);
            syncMediaStoreRename(appCtx, src, dst);
        } else {
            ThumbnailLoader.renameCachedKey(oldAbs, newAbs);
            StorageEngine.invalidateStatsCache(null);
            StorageEngine.invalidateDirectoryCache(parentAbs);
            FolderSizeCache.invalidatePath(parentAbs);
        }
        return RenameResult.success(src, dst);
    }

    private static void syncMediaStoreRename(Context ctx, File src, File dst) {
        if (ctx == null || src == null || dst == null) return;
        // On Android 11+, update MediaStore DISPLAY_NAME so Gallery/Media apps sync cleanly
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !dst.isDirectory()) {
            try {
                ContentResolver cr = ctx.getContentResolver();
                Uri filesUri = MediaStore.Files.getContentUri("external");
                try (Cursor c = cr.query(filesUri,
                        new String[]{MediaStore.Files.FileColumns._ID},
                        MediaStore.Files.FileColumns.DATA + "=?",
                        new String[]{src.getAbsolutePath()}, null)) {
                    if (c != null && c.moveToFirst()) {
                        long id = c.getLong(0);
                        Uri itemUri = ContentUris.withAppendedId(filesUri, id);
                        ContentValues cv = new ContentValues();
                        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, dst.getName());
                        cr.update(itemUri, cv, null, null);
                    }
                }
            } catch (Throwable ignored) {}
        }
        scanPaths(ctx, twoPaths(src.getAbsolutePath(), dst.getAbsolutePath()));
    }

    public static int deleteAll(Context ctx, Collection<String> paths) {
        return deleteAllWithProgress(ctx, paths, null, null);
    }

    public static int countAllEntries(Collection<String> paths) {
        if (paths == null || paths.isEmpty()) return 0;
        int count = 0;
        ArrayDeque<File> stack = new ArrayDeque<>();
        for (String p : paths) {
            if (p != null) stack.push(new File(p));
        }
        while (!stack.isEmpty() && count < 100000) {
            File f = stack.pop();
            if (!f.exists()) continue;
            count++;
            if (f.isDirectory()) {
                File[] ch = f.listFiles();
                if (ch != null) {
                    for (File c : ch) stack.push(c);
                }
            }
        }
        return Math.max(1, count);
    }

    public static int deleteAllWithProgress(Context ctx, Collection<String> paths,
                                            AtomicBoolean cancelFlag, ItemProgressCallback cb) {
        return deleteAllSmart(ctx, paths, cancelFlag,
                cb == null ? null : (bDone, bTot, iDone, iTot, name) -> cb.onItemProgress(iDone, iTot, name));
    }

    public static int deleteAllSmart(Context ctx, Collection<String> paths,
                                     AtomicBoolean cancelFlag, SmartProgressCallback cb) {
        if (paths == null || paths.isEmpty()) return 0;
        final int totalEntries = countAllEntries(paths);
        final int[] processedEntries = new int[]{0};
        int deleted = 0;
        List<String> toScan = new ArrayList<>();
        FavoritesStore fav = FavoritesStore.get(ctx);
        for (String p : paths) {
            if (cancelFlag != null && cancelFlag.get()) break;
            File f = new File(p);
            String name = f.getName();
            if (cb != null) cb.onProgress(0L, 0L, processedEntries[0], totalEntries, name);
            if (deleteRecursiveWithProgress(f, cancelFlag, processedEntries, totalEntries, cb)) {
                deleted++;
                fav.remove(p);
                toScan.add(p);
            }
        }
        if (cb != null && (cancelFlag == null || !cancelFlag.get())) {
            cb.onProgress(0L, 0L, totalEntries, totalEntries, "Done");
        }
        if (!toScan.isEmpty()) {
            FileIndexDb.get(ctx).removePathsAsync(toScan);
            StorageEngine.invalidateStatsCache(ctx);
            for (String dp : toScan) {
                FolderSizeCache.invalidatePath(new File(dp).getParent());
            }
        }
        scanPaths(ctx, toScan);
        return deleted;
    }

    private static boolean deleteRecursiveWithProgress(File f, AtomicBoolean cancelFlag,
                                                       int[] doneCounter, int totalEntries,
                                                       SmartProgressCallback cb) {
        if (f == null || !f.exists()) return false;
        if (cancelFlag != null && cancelFlag.get()) return false;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) {
                    if (cancelFlag != null && cancelFlag.get()) return false;
                    deleteRecursiveWithProgress(c, cancelFlag, doneCounter, totalEntries, cb);
                }
            }
        }
        String name = f.getName();
        boolean ok = f.delete();
        doneCounter[0] = Math.min(totalEntries, doneCounter[0] + 1);
        if (cb != null) {
            cb.onProgress(0L, 0L, doneCounter[0], totalEntries, name);
        }
        return ok;
    }

    private static boolean deleteRecursive(File f) {
        if (f == null || !f.exists()) return false;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        return f.delete();
    }

    public static int pasteAll(Context ctx, List<String> srcPaths, String destDirPath, boolean isMove) {
        return pasteAllWithProgress(ctx, srcPaths, destDirPath, isMove, null, null);
    }

    public static int pasteAllWithProgress(Context ctx, List<String> srcPaths, String destDirPath,
                                           boolean isMove, AtomicBoolean cancelFlag,
                                           ByteProgressCallback cb) {
        File destDir = new File(destDirPath);
        if (!destDir.exists() || !destDir.isDirectory()) return 0;
        int done = 0;
        int conflictRule = AppPrefs.getConflictRule(ctx);
        List<String> toScan = new ArrayList<>();
        FavoritesStore fav = FavoritesStore.get(ctx);

        for (String sp : srcPaths) {
            if (cancelFlag != null && cancelFlag.get()) break;
            File src = new File(sp);
            if (!src.exists()) continue;
            // Prevent copying/moving a folder inside itself
            if (src.isDirectory() && (destDir.getAbsolutePath().equals(src.getAbsolutePath())
                    || destDir.getAbsolutePath().startsWith(src.getAbsolutePath() + File.separator))) {
                continue;
            }
            File dst = resolveDestination(destDir, src, conflictRule);
            if (dst == null || dst.getAbsolutePath().equals(src.getAbsolutePath())) continue;

            try {
                if (isMove && !dst.exists() && src.renameTo(dst)) {
                    long movedBytes = dst.isDirectory() ? 0L : dst.length();
                    if (cb != null && movedBytes > 0L) cb.onBytesCopied(dst.getName(), movedBytes);
                    fav.updatePath(src.getAbsolutePath(), dst.getAbsolutePath());
                    FileIndexDb.get(ctx).renamePathAsync(src.getAbsolutePath(), dst);
                    StorageEngine.invalidateStatsCache(null); FolderSizeCache.invalidatePath(src.getParent());
                    toScan.add(src.getAbsolutePath());
                    toScan.add(dst.getAbsolutePath());
                    done++;
                } else {
                    if (conflictRule == AppPrefs.CONFLICT_REPLACE && dst.exists()) {
                        deleteRecursive(dst);
                    }
                    copyRecursive(src, dst, cancelFlag, cb);
                    if (cancelFlag != null && cancelFlag.get()) {
                        deleteRecursive(dst);
                        break;
                    }
                    FileIndexDb.get(ctx).upsertFileAsync(dst);
                    toScan.add(dst.getAbsolutePath());
                    if (isMove) {
                        deleteRecursive(src);
                        fav.updatePath(src.getAbsolutePath(), dst.getAbsolutePath());
                        FileIndexDb.get(ctx).removePathsAsync(CollectionsSingle(src.getAbsolutePath()));
                        StorageEngine.invalidateStatsCache(null); FolderSizeCache.invalidatePath(src.getParent());
                        toScan.add(src.getAbsolutePath());
                    }
                    done++;
                }
            } catch (IOException ignored) {
                if (cancelFlag != null && cancelFlag.get()) {
                    deleteRecursive(dst);
                }
            }
        }
        if (done > 0) StorageEngine.invalidateStatsCache(null); FolderSizeCache.invalidatePath(destDirPath);
        scanPaths(ctx, toScan);
        return done;
    }

    private static File resolveDestination(File destDir, File src, int conflictRule) {
        String name = src.getName();
        File candidate = new File(destDir, name);
        if (!candidate.exists()) return candidate;
        if (conflictRule == AppPrefs.CONFLICT_REPLACE) {
            return candidate;
        }
        return uniqueDest(destDir, name);
    }

    private static File uniqueDest(File dir, String name) {
        File candidate = new File(dir, name);
        if (!candidate.exists()) return candidate;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        int idx = 1;
        while (candidate.exists()) {
            candidate = new File(dir, base + " (" + idx + ")" + ext);
            idx++;
        }
        return candidate;
    }

    private static void copyRecursive(File src, File dst, AtomicBoolean cancelFlag,
                                      ByteProgressCallback cb) throws IOException {
        if (cancelFlag != null && cancelFlag.get()) return;
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) throw new IOException("Cannot create dir");
            File[] children = src.listFiles();
            if (children != null) {
                for (File c : children) {
                    if (cancelFlag != null && cancelFlag.get()) return;
                    copyRecursive(c, new File(dst, c.getName()), cancelFlag, cb);
                }
            }
        } else {
            copyFileZeroCopy(src, dst, cancelFlag, cb);
        }
    }

    private static void copyFileZeroCopy(File src, File dst, AtomicBoolean cancelFlag,
                                         ByteProgressCallback cb) throws IOException {
        long size = src.length();
        String name = src.getName();
        try (FileInputStream fis = new FileInputStream(src);
             FileOutputStream fos = new FileOutputStream(dst);
             FileChannel inCh = fis.getChannel();
             FileChannel outCh = fos.getChannel()) {
            long pos = 0L;
            while (pos < size) {
                if (cancelFlag != null && cancelFlag.get()) {
                    throw new IOException("Cancelled");
                }
                long count = Math.min(CHANNEL_CHUNK_BYTES, size - pos);
                long transferred = inCh.transferTo(pos, count, outCh);
                if (transferred <= 0L) break;
                pos += transferred;
                if (cb != null) cb.onBytesCopied(name, transferred);
            }
            if (size == 0L && cb != null) {
                cb.onBytesCopied(name, 0L);
            }
        }
        if (src.lastModified() > 0L) {
            dst.setLastModified(src.lastModified());
        }
    }

    public static void shareFiles(Context ctx, List<String> paths) {
        ArrayList<Uri> uris = new ArrayList<>();
        for (String p : paths) {
            File f = new File(p);
            if (f.exists() && !f.isDirectory()) {
                uris.add(FileyContentProvider.uriForFile(f));
            }
        }
        if (uris.isEmpty()) return;
        Intent intent;
        if (uris.size() == 1) {
            intent = new Intent(Intent.ACTION_SEND);
            intent.putExtra(Intent.EXTRA_STREAM, uris.get(0));
            intent.setType("*/*");
        } else {
            intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
            intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
            intent.setType("*/*");
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ctx.startActivity(Intent.createChooser(intent, "Share"));
    }

    private static List<String> CollectionsSingle(String p) {
        List<String> l = new ArrayList<>(1);
        l.add(p);
        return l;
    }

    private static List<String> twoPaths(String a, String b) {
        List<String> l = new ArrayList<>(2);
        l.add(a);
        l.add(b);
        return l;
    }

    private static void scanPaths(Context ctx, List<String> paths) {
        if (paths == null || paths.isEmpty()) return;
        MediaScannerConnection.scanFile(ctx.getApplicationContext(),
                paths.toArray(new String[0]), null, null);
    }
}
