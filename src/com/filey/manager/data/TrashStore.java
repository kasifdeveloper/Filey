package com.filey.manager.data;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;

import com.filey.manager.engine.FileOps;
import com.filey.manager.util.FormatUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Unified Trash Store (Google Files Parity):
 * - Merges Android 11+ System MediaStore Trash (IS_TRASHED=1 — Google Gallery, Google Photos, System Bin)
 *   with Filey's local .filey_trash SQLite store (folders & non-media files)
 * - Supports Restore, Delete forever, and Empty Trash seamlessly across BOTH System Trash & Filey Trash
 */
public class TrashStore extends SQLiteOpenHelper {
    public static class TrashItem {
        public final long id;
        public final String originalPath;
        public final String trashPath;
        public final String name;
        public final long size;
        public final boolean isDirectory;
        public final String mimeType;
        public final long deletedAt;
        public final boolean isSystemTrash;
        public final long mediaStoreId;
        public final long expiresAtMs;

        public TrashItem(long id, String originalPath, String trashPath, String name,
                         long size, boolean isDirectory, String mimeType, long deletedAt) {
            this(id, originalPath, trashPath, name, size, isDirectory, mimeType,
                    deletedAt, false, -1L, deletedAt + THIRTY_DAYS_MS);
        }

        public TrashItem(long id, String originalPath, String trashPath, String name,
                         long size, boolean isDirectory, String mimeType, long deletedAt,
                         boolean isSystemTrash, long mediaStoreId, long expiresAtMs) {
            this.id = id;
            this.originalPath = originalPath;
            this.trashPath = trashPath;
            this.name = name;
            this.size = size;
            this.isDirectory = isDirectory;
            this.mimeType = mimeType;
            this.deletedAt = deletedAt;
            this.isSystemTrash = isSystemTrash;
            this.mediaStoreId = mediaStoreId;
            this.expiresAtMs = expiresAtMs;
        }

        public int daysLeft() {
            long rem = expiresAtMs - System.currentTimeMillis();
            if (rem <= 0L) return 1;
            return (int) Math.max(1L, (rem + (24L * 60L * 60L * 1000L) - 1L) / (24L * 60L * 60L * 1000L));
        }
    }

    private static final String DB_NAME = "filey_trash.db";
    private static final int DB_VERSION = 1;
    private static final String TABLE = "trash_items";
    private static final long THIRTY_DAYS_MS = 30L * 24L * 60L * 60L * 1000L;
    private static TrashStore instance;

    private final Context appCtx;

    public static synchronized TrashStore get(Context ctx) {
        if (instance == null) instance = new TrashStore(ctx.getApplicationContext());
        return instance;
    }

    private TrashStore(Context ctx) {
        super(ctx, DB_NAME, null, DB_VERSION);
        this.appCtx = ctx;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "original_path TEXT NOT NULL, "
                + "trash_path TEXT NOT NULL, "
                + "name TEXT NOT NULL, "
                + "size INTEGER NOT NULL, "
                + "is_dir INTEGER NOT NULL, "
                + "mime TEXT, "
                + "deleted_at INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {}

    private File getTrashDir() {
        File ext = Environment.getExternalStorageDirectory();
        File hidden = new File(ext, ".filey_trash");
        if (hidden.exists() || hidden.mkdirs()) return hidden;
        File fallback = appCtx.getExternalFilesDir("trash");
        if (fallback != null && !fallback.exists()) fallback.mkdirs();
        return fallback;
    }

    public interface TrashProgressCallback {
        void onProgress(int done, int total, String currentName);
    }

    public synchronized int moveToTrash(Collection<String> paths) {
        return moveToTrashReturningItems(paths).size();
    }

    public synchronized List<TrashItem> moveToTrashReturningItems(Collection<String> paths) {
        return moveToTrashWithProgress(paths, null, null);
    }

    public synchronized List<TrashItem> moveToTrashWithProgress(Collection<String> paths,
                                                                AtomicBoolean cancelFlag,
                                                                TrashProgressCallback cb) {
        return moveToTrashSmart(paths, cancelFlag,
                cb == null ? null : (bDone, bTot, iDone, iTot, name) -> cb.onProgress(iDone, iTot, name));
    }

    public synchronized List<TrashItem> moveToTrashSmart(Collection<String> paths,
                                                         AtomicBoolean cancelFlag,
                                                         FileOps.SmartProgressCallback cb) {
        List<TrashItem> created = new ArrayList<>();
        if (paths == null || paths.isEmpty()) return created;
        File trashDir = getTrashDir();
        if (trashDir == null) return created;
        FavoritesStore fav = FavoritesStore.get(appCtx);
        List<String> toScan = new ArrayList<>();
        int total = paths.size();
        long totalBytes = 0L;
        for (String p : paths) {
            if (p != null) {
                File f = new File(p);
                if (f.exists()) totalBytes += Math.max(0L, calcSize(f));
            }
        }
        final long finalTotalBytes = totalBytes;
        final long[] doneBytes = new long[]{0L};
        int processed = 0;

        for (String p : paths) {
            if (cancelFlag != null && cancelFlag.get()) break;
            File src = new File(p);
            final String name = src.getName();
            final int curProcessed = processed;
            if (cb != null) cb.onProgress(doneBytes[0], finalTotalBytes, curProcessed, total, name);
            if (!src.exists()) {
                processed++;
                if (cb != null) cb.onProgress(doneBytes[0], finalTotalBytes, processed, total, name);
                continue;
            }
            long size = Math.max(0L, calcSize(src));
            long bytesBefore = doneBytes[0];
            boolean isDir = src.isDirectory();
            String mime = isDir ? "inode/directory" : FormatUtils.guessMimeType(name);

            TrashItem sysItem = (!isDir && isMediaMime(mime))
                    ? tryMoveToSystemTrash(src, name, size, mime)
                    : null;
            if (sysItem != null) {
                fav.remove(src.getAbsolutePath());
                toScan.add(src.getAbsolutePath());
                created.add(sysItem);
                doneBytes[0] = bytesBefore + size;
                processed++;
                if (cb != null) cb.onProgress(doneBytes[0], finalTotalBytes, processed, total, name);
                continue;
            }

            File dst = new File(trashDir, UUID.randomUUID().toString() + "_" + name);
            boolean ok = src.renameTo(dst);
            if (!ok) {
                try {
                    copyRecWithProgress(src, dst, cancelFlag, delta -> {
                        doneBytes[0] += delta;
                        if (cb != null) cb.onProgress(doneBytes[0], finalTotalBytes, curProcessed, total, name);
                    });
                    if (cancelFlag != null && cancelFlag.get()) {
                        deleteRec(dst);
                        break;
                    }
                    deleteRec(src);
                    ok = true;
                } catch (IOException ignored) {
                    if (dst.exists()) deleteRec(dst);
                    ok = false;
                }
            }
            doneBytes[0] = bytesBefore + size;
            if (ok) {
                long now = System.currentTimeMillis();
                ContentValues cv = new ContentValues();
                cv.put("original_path", src.getAbsolutePath());
                cv.put("trash_path", dst.getAbsolutePath());
                cv.put("name", name);
                cv.put("size", size);
                cv.put("is_dir", isDir ? 1 : 0);
                cv.put("mime", mime);
                cv.put("deleted_at", now);
                long rowId = getWritableDatabase().insert(TABLE, null, cv);
                fav.remove(src.getAbsolutePath());
                toScan.add(src.getAbsolutePath());
                created.add(new TrashItem(rowId, src.getAbsolutePath(), dst.getAbsolutePath(),
                        name, size, isDir, mime, now));
            }
            processed++;
            if (cb != null) cb.onProgress(doneBytes[0], finalTotalBytes, processed, total, name);
        }
        if (!toScan.isEmpty()) {
            FileIndexDb.get(appCtx).removePathsAsync(toScan);
            MediaScannerConnection.scanFile(appCtx, toScan.toArray(new String[0]), null, null);
        }
        return created;
    }

    public synchronized List<TrashItem> listAll() {
        return listAllAndPurgeExpired();
    }

    public synchronized List<TrashItem> listAllAndPurgeExpired() {
        purgeExpired();
        List<TrashItem> items = new ArrayList<>();
        Set<String> seenTrashPaths = new HashSet<>();

        // 1. Filey local SQLite trash
        try (Cursor c = getReadableDatabase().query(TABLE, null, null, null, null, null, "deleted_at DESC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    String orig = c.getString(1);
                    String tp = c.getString(2);
                    if (!new File(tp).exists()) {
                        getWritableDatabase().delete(TABLE, "id=?", new String[]{String.valueOf(id)});
                        continue;
                    }
                    seenTrashPaths.add(tp);
                    items.add(new TrashItem(id, orig, tp, c.getString(3),
                            c.getLong(4), c.getInt(5) == 1, c.getString(6), c.getLong(7)));
                }
            }
        }

        // 2. Android 11+ System MediaStore Trash (Google Gallery, Google Photos, System Bin)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            List<TrashItem> sysItems = querySystemMediaStoreTrash(seenTrashPaths);
            items.addAll(sysItems);
        }

        Collections.sort(items, (a, b) -> Long.compare(b.deletedAt, a.deletedAt));
        return items;
    }

    public synchronized void purgeExpired() {
        long cutoff = System.currentTimeMillis() - THIRTY_DAYS_MS;
        try (Cursor c = getReadableDatabase().query(TABLE, new String[]{"id", "trash_path"},
                "deleted_at < ?", new String[]{String.valueOf(cutoff)}, null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    deleteRec(new File(c.getString(1)));
                    getWritableDatabase().delete(TABLE, "id=?", new String[]{String.valueOf(c.getLong(0))});
                }
            }
        }
    }

    public synchronized int restore(List<TrashItem> items) {
        return restoreWithProgress(items, null, null);
    }

    public synchronized int restoreWithProgress(List<TrashItem> items, AtomicBoolean cancelFlag,
                                                TrashProgressCallback cb) {
        if (items == null || items.isEmpty()) return 0;
        int total = items.size();
        int processed = 0;
        int restored = 0;
        List<String> toScan = new ArrayList<>();
        for (TrashItem item : items) {
            if (cancelFlag != null && cancelFlag.get()) break;
            if (cb != null) cb.onProgress(processed, total, item.name);

            if (item.isSystemTrash) {
                if (restoreSystemTrashItem(item, toScan)) {
                    restored++;
                }
                processed++;
                if (cb != null) cb.onProgress(processed, total, item.name);
                continue;
            }

            File src = new File(item.trashPath);
            if (!src.exists()) {
                getWritableDatabase().delete(TABLE, "id=?", new String[]{String.valueOf(item.id)});
                processed++;
                if (cb != null) cb.onProgress(processed, total, item.name);
                continue;
            }
            File dst = new File(item.originalPath);
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            if (dst.exists()) {
                dst = new File(parent, "Restored_" + dst.getName());
            }
            boolean ok = src.renameTo(dst);
            if (!ok) {
                try {
                    copyRec(src, dst);
                    deleteRec(src);
                    ok = true;
                } catch (IOException ignored) {
                    ok = false;
                }
            }
            if (ok) {
                getWritableDatabase().delete(TABLE, "id=?", new String[]{String.valueOf(item.id)});
                FileIndexDb.get(appCtx).upsertFileAsync(dst);
                toScan.add(dst.getAbsolutePath());
                restored++;
            }
            processed++;
            if (cb != null) cb.onProgress(processed, total, item.name);
        }
        if (!toScan.isEmpty()) {
            MediaScannerConnection.scanFile(appCtx, toScan.toArray(new String[0]), null, null);
        }
        return restored;
    }

    public synchronized int deleteForever(List<TrashItem> items) {
        return deleteForeverWithProgress(items, null, null);
    }

    public synchronized int deleteForeverWithProgress(List<TrashItem> items, AtomicBoolean cancelFlag,
                                                      TrashProgressCallback cb) {
        if (items == null || items.isEmpty()) return 0;
        int total = items.size();
        int processed = 0;
        int deleted = 0;
        List<String> toScan = new ArrayList<>();
        for (TrashItem item : items) {
            if (cancelFlag != null && cancelFlag.get()) break;
            if (cb != null) cb.onProgress(processed, total, item.name);
            if (item.isSystemTrash) {
                if (deleteSystemTrashItem(item, toScan)) {
                    deleted++;
                }
            } else {
                deleteRec(new File(item.trashPath));
                getWritableDatabase().delete(TABLE, "id=?", new String[]{String.valueOf(item.id)});
                deleted++;
            }
            processed++;
            if (cb != null) cb.onProgress(processed, total, item.name);
        }
        if (!toScan.isEmpty()) {
            MediaScannerConnection.scanFile(appCtx, toScan.toArray(new String[0]), null, null);
        }
        return deleted;
    }

    public synchronized void emptyTrash() {
        emptyTrashWithProgress(null, null);
    }

    public synchronized int emptyTrashWithProgress(AtomicBoolean cancelFlag, TrashProgressCallback cb) {
        List<TrashItem> all = listAllAndPurgeExpired();
        return deleteForeverWithProgress(all, cancelFlag, cb);
    }

    // -------------------------------------------------------------------------
    // Android 11+ System MediaStore Trash (IS_TRASHED = 1) Integration
    // -------------------------------------------------------------------------

    private List<TrashItem> querySystemMediaStoreTrash(Set<String> seenTrashPaths) {
        List<TrashItem> out = new ArrayList<>();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return out;

        ContentResolver cr = appCtx.getContentResolver();
        Uri uri = MediaStore.Files.getContentUri("external");
        String[] proj = {
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.MIME_TYPE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.DATE_EXPIRES
        };
        Bundle args = new Bundle();
        args.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY);

        try (Cursor c = cr.query(uri, proj, args, null)) {
            if (c == null) return out;
            int colId = c.getColumnIndex(MediaStore.Files.FileColumns._ID);
            int colData = c.getColumnIndex(MediaStore.Files.FileColumns.DATA);
            int colName = c.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME);
            int colSize = c.getColumnIndex(MediaStore.Files.FileColumns.SIZE);
            int colMime = c.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE);
            int colMod = c.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED);
            int colExp = c.getColumnIndex(MediaStore.Files.FileColumns.DATE_EXPIRES);
            if (colId < 0 || colData < 0) return out;

            long now = System.currentTimeMillis();
            while (c.moveToNext()) {
                long msId = c.getLong(colId);
                String dataPath = c.getString(colData);
                if (dataPath == null || dataPath.isEmpty()) continue;
                if (seenTrashPaths.contains(dataPath)) continue;

                File diskFile = new File(dataPath);
                if (!diskFile.exists() || diskFile.isDirectory()) continue;

                String rawName = (colName >= 0) ? c.getString(colName) : null;
                if (rawName == null || rawName.isEmpty()) rawName = diskFile.getName();
                String cleanName = stripTrashedPrefix(rawName);

                File parent = diskFile.getParentFile();
                String origPath = (parent != null)
                        ? new File(parent, cleanName).getAbsolutePath()
                        : dataPath;

                long size = colSize >= 0 ? Math.max(0L, c.getLong(colSize)) : 0L;
                if (size <= 0L) size = diskFile.length();

                String mime = (colMime >= 0) ? c.getString(colMime) : null;
                if (mime == null || mime.isEmpty()) mime = FormatUtils.guessMimeType(cleanName);

                long expSec = (colExp >= 0) ? c.getLong(colExp) : 0L;
                long expMs = expSec > 0L ? (expSec * 1000L) : (now + THIRTY_DAYS_MS);
                long modSec = (colMod >= 0) ? c.getLong(colMod) : 0L;
                long deletedAt = (expSec > 0L)
                        ? Math.max(0L, expMs - THIRTY_DAYS_MS)
                        : (modSec > 0L ? modSec * 1000L : now);

                seenTrashPaths.add(dataPath);
                out.add(new TrashItem(
                        -msId,
                        origPath,
                        dataPath,
                        cleanName,
                        size,
                        false,
                        mime,
                        deletedAt,
                        true,
                        msId,
                        expMs
                ));
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private TrashItem tryMoveToSystemTrash(File src, String name, long size, String mime) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || src == null) return null;
        ContentResolver cr = appCtx.getContentResolver();
        Uri filesUri = MediaStore.Files.getContentUri("external");
        long msId = -1L;
        try (Cursor c = cr.query(
                filesUri,
                new String[]{MediaStore.Files.FileColumns._ID},
                MediaStore.Files.FileColumns.DATA + "=?",
                new String[]{src.getAbsolutePath()},
                null)) {
            if (c != null && c.moveToFirst()) {
                msId = c.getLong(0);
            }
        } catch (Throwable ignored) {
            return null;
        }
        if (msId <= 0L) return null;

        try {
            Uri itemUri = ContentUris.withAppendedId(filesUri, msId);
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.IS_TRASHED, 1);
            int updated = cr.update(itemUri, cv, null, null);
            if (updated > 0) {
                // Re-query the new .trashed-* disk path & expiry assigned by MediaStore
                String trashedPath = src.getAbsolutePath();
                long now = System.currentTimeMillis();
                long expMs = now + THIRTY_DAYS_MS;
                Bundle args = new Bundle();
                args.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE);
                args.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, MediaStore.Files.FileColumns._ID + "=?");
                args.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, new String[]{String.valueOf(msId)});
                try (Cursor c2 = cr.query(filesUri,
                        new String[]{MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.DATE_EXPIRES},
                        args, null)) {
                    if (c2 != null && c2.moveToFirst()) {
                        String tp = c2.getString(0);
                        if (tp != null && !tp.isEmpty()) trashedPath = tp;
                        long expSec = c2.getLong(1);
                        if (expSec > 0L) expMs = expSec * 1000L;
                    }
                } catch (Throwable ignored) {}
                return new TrashItem(-msId, src.getAbsolutePath(), trashedPath, name,
                        size, false, mime, now, true, msId, expMs);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private boolean restoreSystemTrashItem(TrashItem item, List<String> toScan) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && item.mediaStoreId > 0L) {
            try {
                Uri itemUri = ContentUris.withAppendedId(
                        MediaStore.Files.getContentUri("external"), item.mediaStoreId);
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.IS_TRASHED, 0);
                int updated = appCtx.getContentResolver().update(itemUri, cv, null, null);
                if (updated > 0) {
                    File restoredFile = new File(item.originalPath);
                    if (restoredFile.exists()) {
                        FileIndexDb.get(appCtx).upsertFileAsync(restoredFile);
                    }
                    toScan.add(item.originalPath);
                    return true;
                }
            } catch (Throwable ignored) {}
        }

        // Fallback via MANAGE_EXTERNAL_STORAGE (e.g. restoring items trashed by Google Gallery)
        File src = new File(item.trashPath);
        if (!src.exists()) return false;
        File dst = new File(item.originalPath);
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        if (dst.exists()) {
            dst = new File(parent, "Restored_" + dst.getName());
        }
        boolean ok = src.renameTo(dst);
        if (!ok) {
            try {
                copyRec(src, dst);
                deleteRec(src);
                ok = true;
            } catch (IOException ignored) {
                ok = false;
            }
        }
        if (ok) {
            if (item.mediaStoreId > 0L) {
                try {
                    Uri itemUri = ContentUris.withAppendedId(
                            MediaStore.Files.getContentUri("external"), item.mediaStoreId);
                    appCtx.getContentResolver().delete(itemUri, null, null);
                } catch (Throwable ignored) {}
            }
            FileIndexDb.get(appCtx).upsertFileAsync(dst);
            toScan.add(item.trashPath);
            toScan.add(dst.getAbsolutePath());
        }
        return ok;
    }

    private boolean deleteSystemTrashItem(TrashItem item, List<String> toScan) {
        boolean removed = false;
        if (item.mediaStoreId > 0L) {
            try {
                Uri itemUri = ContentUris.withAppendedId(
                        MediaStore.Files.getContentUri("external"), item.mediaStoreId);
                int rows = appCtx.getContentResolver().delete(itemUri, null, null);
                if (rows > 0) removed = true;
            } catch (Throwable ignored) {}
        }
        File f = new File(item.trashPath);
        if (f.exists()) {
            deleteRec(f);
            if (!f.exists()) removed = true;
        } else {
            removed = true;
        }
        toScan.add(item.trashPath);
        return removed;
    }

    private static boolean isMediaMime(String mime) {
        if (mime == null) return false;
        return mime.startsWith("image/") || mime.startsWith("video/") || mime.startsWith("audio/");
    }

    /** Strips Android MediaStore's ".trashed-<epoch>-" prefix from a trashed filename. */
    private static String stripTrashedPrefix(String name) {
        if (name == null) return "";
        if (name.startsWith(".trashed-")) {
            int dash2 = name.indexOf('-', ".trashed-".length());
            if (dash2 > 0 && dash2 + 1 < name.length()) {
                return name.substring(dash2 + 1);
            }
        }
        return name;
    }

    private static long calcSize(File f) {
        if (!f.isDirectory()) return f.length();
        long sum = 0L;
        File[] ch = f.listFiles();
        if (ch != null) {
            for (File c : ch) sum += calcSize(c);
        }
        return sum;
    }

    private interface ByteDeltaCallback {
        void onDelta(long deltaBytes);
    }

    private static void copyRec(File src, File dst) throws IOException {
        copyRecWithProgress(src, dst, null, null);
    }

    private static void copyRecWithProgress(File src, File dst, AtomicBoolean cancelFlag,
                                            ByteDeltaCallback cb) throws IOException {
        if (cancelFlag != null && cancelFlag.get()) throw new IOException("Cancelled");
        if (src.isDirectory()) {
            dst.mkdirs();
            File[] ch = src.listFiles();
            if (ch != null) {
                for (File c : ch) copyRecWithProgress(c, new File(dst, c.getName()), cancelFlag, cb);
            }
        } else {
            byte[] buf = new byte[256 * 1024];
            try (FileInputStream in = new FileInputStream(src);
                 FileOutputStream out = new FileOutputStream(dst)) {
                int len;
                while ((len = in.read(buf)) > 0) {
                    if (cancelFlag != null && cancelFlag.get()) throw new IOException("Cancelled");
                    out.write(buf, 0, len);
                    if (cb != null) cb.onDelta(len);
                }
            }
        }
    }

    private static void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] ch = f.listFiles();
            if (ch != null) {
                for (File c : ch) deleteRec(c);
            }
        }
        f.delete();
    }
}
