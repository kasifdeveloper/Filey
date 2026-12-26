package com.filey.manager.data;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import com.filey.manager.engine.StorageEngine;
import com.filey.manager.model.FileItem;
import com.filey.manager.util.MimeUtils;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * High-speed on-device SQLite FTS4 + B-Tree file index engine.
 * Supports incremental MediaStore delta sync, shallow non-MediaStore crawl,
 * instant prefix/multi-token search (< 30 ms), and live file-mutation hooks.
 */
public final class FileIndexDb extends SQLiteOpenHelper {
    private static final String DB_NAME = "filey_index.db";
    private static final int DB_VERSION = 1;

    private static final String META_LAST_MEDIA_SYNC = "last_media_sync_sec";
    private static final String META_LAST_CRAWL_MS = "last_crawl_ms";

    private static final long CRAWL_COOLDOWN_MS = 10L * 60L * 1000L; // 10 minutes
    private static final int MAX_CRAWL_DEPTH = 4;
    private static final int MAX_CRAWL_ENTRIES = 15000;

    private static volatile FileIndexDb instance;

    private final Context appCtx;
    private final ExecutorService syncExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FileyIndexSync");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    private final AtomicBoolean syncing = new AtomicBoolean(false);

    public static final class SearchResult {
        public final List<FileItem> items;
        public final long elapsedMs;
        public final int totalIndexed;
        public final boolean fromIndex;

        public SearchResult(List<FileItem> items, long elapsedMs, int totalIndexed, boolean fromIndex) {
            this.items = items;
            this.elapsedMs = elapsedMs;
            this.totalIndexed = totalIndexed;
            this.fromIndex = fromIndex;
        }
    }

    public static FileIndexDb get(Context ctx) {
        if (instance == null) {
            synchronized (FileIndexDb.class) {
                if (instance == null) {
                    instance = new FileIndexDb(ctx.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private FileIndexDb(Context ctx) {
        super(ctx, DB_NAME, null, DB_VERSION);
        this.appCtx = ctx;
        try {
            setWriteAheadLoggingEnabled(true);
        } catch (Throwable ignored) {}
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS files ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "path TEXT UNIQUE NOT NULL,"
                + "name TEXT NOT NULL,"
                + "name_lower TEXT NOT NULL,"
                + "parent TEXT NOT NULL,"
                + "ext TEXT NOT NULL,"
                + "mime TEXT NOT NULL,"
                + "category TEXT NOT NULL,"
                + "size INTEGER NOT NULL DEFAULT 0,"
                + "mtime INTEGER NOT NULL DEFAULT 0,"
                + "is_dir INTEGER NOT NULL DEFAULT 0,"
                + "child_count INTEGER NOT NULL DEFAULT 0"
                + ")");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_files_parent ON files(parent)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_files_cat_mtime ON files(category, mtime DESC)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_files_mtime ON files(mtime DESC)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_files_size ON files(size DESC)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_files_name_lower ON files(name_lower)");
        db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS files_fts USING fts4(name, path, ext)");
        db.execSQL("CREATE TABLE IF NOT EXISTS meta (k TEXT PRIMARY KEY, v TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS files_fts");
        db.execSQL("DROP TABLE IF EXISTS files");
        db.execSQL("DROP TABLE IF EXISTS meta");
        onCreate(db);
    }

    public int getIndexedCount() {
        try {
            SQLiteDatabase db = getReadableDatabase();
            try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM files", null)) {
                if (c != null && c.moveToFirst()) return c.getInt(0);
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    public void syncAsync() {
        if (!syncing.compareAndSet(false, true)) return;
        syncExec.execute(() -> {
            try {
                syncMediaStoreDelta();
                long lastCrawl = getMetaLong(META_LAST_CRAWL_MS, 0L);
                long now = System.currentTimeMillis();
                if (now - lastCrawl >= CRAWL_COOLDOWN_MS) {
                    crawlPriorityFolders();
                    setMetaLong(META_LAST_CRAWL_MS, now);
                }
            } catch (Throwable ignored) {
            } finally {
                syncing.set(false);
            }
        });
    }

    private void syncMediaStoreDelta() {
        long lastSec = getMetaLong(META_LAST_MEDIA_SYNC, 0L);
        long querySince = lastSec > 2L ? (lastSec - 2L) : 0L;
        long maxSeenSec = lastSec;

        ContentResolver cr = appCtx.getContentResolver();
        Uri uri = MediaStore.Files.getContentUri("external");
        String[] proj = {
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.MIME_TYPE
        };
        String sel = querySince > 0L ? (MediaStore.Files.FileColumns.DATE_MODIFIED + " >= ?") : null;
        String[] args = querySince > 0L ? new String[]{String.valueOf(querySince)} : null;

        SQLiteDatabase db = getWritableDatabase();
        SQLiteStatement upsertFile = db.compileStatement(
                "INSERT OR REPLACE INTO files "
                        + "(id, path, name, name_lower, parent, ext, mime, category, size, mtime, is_dir, child_count) "
                        + "VALUES ((SELECT id FROM files WHERE path = ?), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
        SQLiteStatement delFts = db.compileStatement("DELETE FROM files_fts WHERE docid = ?");
        SQLiteStatement insFts = db.compileStatement(
                "INSERT INTO files_fts(docid, name, path, ext) VALUES (?, ?, ?, ?)");
        SQLiteStatement getIdStmt = db.compileStatement("SELECT id FROM files WHERE path = ?");

        int batch = 0;
        boolean inTx = false;
        try (Cursor c = cr.query(uri, proj, sel, args, null)) {
            if (c != null) {
                db.beginTransactionNonExclusive();
                inTx = true;
                while (c.moveToNext()) {
                    String path = c.getString(1);
                    if (path == null || path.isEmpty() || isIgnoredPath(path)) continue;
                    String name = c.getString(0);
                    int slash = path.lastIndexOf('/');
                    if (name == null || name.isEmpty()) {
                        name = slash >= 0 ? path.substring(slash + 1) : path;
                    }
                    if (name.startsWith(".")) continue;
                    String parent = slash > 0 ? path.substring(0, slash) : "/";
                    long size = Math.max(0L, c.getLong(2));
                    long dateSec = Math.max(0L, c.getLong(3));
                    if (dateSec > maxSeenSec) maxSeenSec = dateSec;
                    long mtime = dateSec * 1000L;
                    String mime = c.getString(4);
                    if (mime == null || mime.isEmpty()) mime = MimeUtils.guessMime(name);
                    String ext = extractExt(name);
                    String cat = classifyCategory(path, mime, ext);

                    bindAndUpsert(upsertFile, getIdStmt, delFts, insFts,
                            path, name, parent, ext, mime, cat, size, mtime, 0, 0);
                    batch++;
                    if (batch >= 800) {
                        db.setTransactionSuccessful();
                        db.endTransaction();
                        inTx = false;
                        batch = 0;
                        db.beginTransactionNonExclusive();
                        inTx = true;
                    }
                }
                if (inTx) {
                    db.setTransactionSuccessful();
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (inTx) {
                try { db.endTransaction(); } catch (Throwable ignored) {}
            }
            upsertFile.close();
            delFts.close();
            insFts.close();
            getIdStmt.close();
        }
        if (maxSeenSec > lastSec) {
            setMetaLong(META_LAST_MEDIA_SYNC, maxSeenSec);
        }
    }

    private void crawlPriorityFolders() {
        File extRoot = Environment.getExternalStorageDirectory();
        if (extRoot == null || !extRoot.exists() || !extRoot.canRead()) return;

        List<File> seeds = new ArrayList<>();
        seeds.add(new File(extRoot, "Download"));
        seeds.add(new File(extRoot, "Documents"));
        seeds.add(new File(extRoot, "DCIM"));
        seeds.add(new File(extRoot, "Pictures"));
        seeds.add(new File(extRoot, "Movies"));
        seeds.add(new File(extRoot, "Music"));
        File waMedia = new File(extRoot, "Android/media/com.whatsapp/WhatsApp/Media");
        if (waMedia.exists()) seeds.add(waMedia);

        SQLiteDatabase db = getWritableDatabase();
        SQLiteStatement upsertFile = db.compileStatement(
                "INSERT OR REPLACE INTO files "
                        + "(id, path, name, name_lower, parent, ext, mime, category, size, mtime, is_dir, child_count) "
                        + "VALUES ((SELECT id FROM files WHERE path = ?), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
        SQLiteStatement delFts = db.compileStatement("DELETE FROM files_fts WHERE docid = ?");
        SQLiteStatement insFts = db.compileStatement(
                "INSERT INTO files_fts(docid, name, path, ext) VALUES (?, ?, ?, ?)");
        SQLiteStatement getIdStmt = db.compileStatement("SELECT id FROM files WHERE path = ?");

        int indexed = 0;
        int batch = 0;
        boolean inTx = false;
        try {
            db.beginTransactionNonExclusive();
            inTx = true;

            ArrayDeque<File> queue = new ArrayDeque<>();
            ArrayDeque<Integer> depths = new ArrayDeque<>();
            for (File s : seeds) {
                if (s.exists() && s.isDirectory()) {
                    queue.add(s);
                    depths.add(0);
                }
            }

            while (!queue.isEmpty() && indexed < MAX_CRAWL_ENTRIES) {
                File dir = queue.poll();
                int depth = depths.poll();
                if (dir == null) continue;
                File[] children = dir.listFiles();
                if (children == null) continue;

                for (File f : children) {
                    if (indexed >= MAX_CRAWL_ENTRIES) break;
                    String name = f.getName();
                    if (name == null || name.isEmpty() || name.startsWith(".")) continue;
                    String path = f.getAbsolutePath();
                    if (isIgnoredPath(path)) continue;

                    boolean isDir = f.isDirectory();
                    int childCount = 0;
                    if (isDir) {
                        String[] sub = f.list();
                        childCount = sub != null ? sub.length : 0;
                        if (depth < MAX_CRAWL_DEPTH) {
                            queue.add(f);
                            depths.add(depth + 1);
                        }
                    }

                    String parent = dir.getAbsolutePath();
                    String ext = isDir ? "" : extractExt(name);
                    String mime = isDir ? "inode/directory" : MimeUtils.guessMime(name);
                    String cat = isDir ? "folder" : classifyCategory(path, mime, ext);
                    long size = isDir ? 0L : f.length();
                    long mtime = f.lastModified();

                    bindAndUpsert(upsertFile, getIdStmt, delFts, insFts,
                            path, name, parent, ext, mime, cat, size, mtime, isDir ? 1 : 0, childCount);
                    indexed++;
                    batch++;
                    if (batch >= 600) {
                        db.setTransactionSuccessful();
                        db.endTransaction();
                        inTx = false;
                        batch = 0;
                        db.beginTransactionNonExclusive();
                        inTx = true;
                    }
                }
            }
            if (inTx) db.setTransactionSuccessful();
        } catch (Throwable ignored) {
        } finally {
            if (inTx) {
                try { db.endTransaction(); } catch (Throwable ignored) {}
            }
            upsertFile.close();
            delFts.close();
            insFts.close();
            getIdStmt.close();
        }
    }

    private static void bindAndUpsert(SQLiteStatement upsertFile,
                                      SQLiteStatement getIdStmt,
                                      SQLiteStatement delFts,
                                      SQLiteStatement insFts,
                                      String path, String name, String parent,
                                      String ext, String mime, String cat,
                                      long size, long mtime, int isDir, int childCount) {
        upsertFile.clearBindings();
        upsertFile.bindString(1, path);
        upsertFile.bindString(2, path);
        upsertFile.bindString(3, name);
        upsertFile.bindString(4, name.toLowerCase(Locale.US));
        upsertFile.bindString(5, parent);
        upsertFile.bindString(6, ext);
        upsertFile.bindString(7, mime);
        upsertFile.bindString(8, cat);
        upsertFile.bindLong(9, size);
        upsertFile.bindLong(10, mtime);
        upsertFile.bindLong(11, isDir);
        upsertFile.bindLong(12, childCount);
        long rowId = upsertFile.executeInsert();
        if (rowId <= 0L) {
            getIdStmt.clearBindings();
            getIdStmt.bindString(1, path);
            try {
                rowId = getIdStmt.simpleQueryForLong();
            } catch (Throwable ignored) {
                return;
            }
        }
        delFts.clearBindings();
        delFts.bindLong(1, rowId);
        delFts.executeUpdateDelete();

        insFts.clearBindings();
        insFts.bindLong(1, rowId);
        insFts.bindString(2, name);
        insFts.bindString(3, parent);
        insFts.bindString(4, ext);
        insFts.executeInsert();
    }

    public SearchResult search(String rawQuery, String categoryFilter, int limit) {
        long t0 = System.nanoTime();
        List<FileItem> results = new ArrayList<>();
        int totalIndexed = getIndexedCount();
        if (rawQuery == null || rawQuery.trim().isEmpty() || totalIndexed == 0) {
            long ms = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);
            return new SearchResult(results, ms, totalIndexed, totalIndexed > 0);
        }

        String trimmed = rawQuery.trim();
        String lowerPrefix = trimmed.toLowerCase(Locale.US) + "%";
        String ftsQuery = buildFtsPrefixQuery(trimmed);
        Set<String> seen = new HashSet<>();
        List<String> stalePaths = new ArrayList<>();

        SQLiteDatabase db = getReadableDatabase();

        // 1. Ultra-fast FTS4 prefix + multi-token search
        if (!ftsQuery.isEmpty()) {
            StringBuilder sql = new StringBuilder();
            List<String> args = new ArrayList<>();
            sql.append("SELECT f.name, f.path, f.size, f.mtime, f.is_dir, f.mime, f.child_count ")
               .append("FROM files_fts fts JOIN files f ON f.id = fts.docid ")
               .append("WHERE files_fts MATCH ? ");
            args.add(ftsQuery);
            if (categoryFilter != null && !categoryFilter.isEmpty()) {
                sql.append("AND f.category = ? ");
                args.add(categoryFilter);
            }
            sql.append("ORDER BY CASE WHEN f.name_lower LIKE ? THEN 0 ELSE 1 END, f.mtime DESC LIMIT ?");
            args.add(lowerPrefix);
            args.add(String.valueOf(limit));

            try (Cursor c = db.rawQuery(sql.toString(), args.toArray(new String[0]))) {
                collectCursor(c, results, seen, stalePaths, limit);
            } catch (Throwable ignored) {}
        }

        // 2. Substring fallback (e.g. searching "2026" inside "IMG_20261222.jpg")
        if (results.size() < limit) {
            int rem = limit - results.size();
            String likeArg = "%" + trimmed.toLowerCase(Locale.US) + "%";
            StringBuilder sql = new StringBuilder();
            List<String> args = new ArrayList<>();
            sql.append("SELECT name, path, size, mtime, is_dir, mime, child_count FROM files ")
               .append("WHERE name_lower LIKE ? ");
            args.add(likeArg);
            if (categoryFilter != null && !categoryFilter.isEmpty()) {
                sql.append("AND category = ? ");
                args.add(categoryFilter);
            }
            sql.append("ORDER BY CASE WHEN name_lower LIKE ? THEN 0 ELSE 1 END, mtime DESC LIMIT ?");
            args.add(lowerPrefix);
            args.add(String.valueOf(rem + 20));

            try (Cursor c = db.rawQuery(sql.toString(), args.toArray(new String[0]))) {
                collectCursor(c, results, seen, stalePaths, limit);
            } catch (Throwable ignored) {}
        }

        if (!stalePaths.isEmpty()) {
            removePathsAsync(stalePaths);
        }

        long elapsedMs = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);
        return new SearchResult(results, elapsedMs, totalIndexed, true);
    }

    private static void collectCursor(Cursor c, List<FileItem> out, Set<String> seen,
                                      List<String> stalePaths, int limit) {
        if (c == null) return;
        while (c.moveToNext() && out.size() < limit) {
            String path = c.getString(1);
            if (path == null || seen.contains(path)) continue;
            File f = new File(path);
            if (!f.exists()) {
                stalePaths.add(path);
                continue;
            }
            seen.add(path);
            String name = c.getString(0);
            long size = c.getLong(2);
            long mtime = c.getLong(3);
            boolean isDir = c.getInt(4) == 1;
            String mime = c.getString(5);
            int childCount = c.getInt(6);
            out.add(new FileItem(name, path, size, mtime, isDir, mime, childCount));
        }
    }

    public void upsertFileAsync(File f) {
        if (f == null) return;
        syncExec.execute(() -> upsertFileSync(f));
    }

    private void upsertFileSync(File f) {
        if (f == null || !f.exists()) return;
        String path = f.getAbsolutePath();
        String name = f.getName();
        if (name == null || name.isEmpty() || isIgnoredPath(path)) return;
        File parentFile = f.getParentFile();
        String parent = parentFile != null ? parentFile.getAbsolutePath() : "/";
        boolean isDir = f.isDirectory();
        int childCount = 0;
        if (isDir) {
            String[] list = f.list();
            childCount = list != null ? list.length : 0;
        }
        String ext = isDir ? "" : extractExt(name);
        String mime = isDir ? "inode/directory" : MimeUtils.guessMime(name);
        String cat = isDir ? "folder" : classifyCategory(path, mime, ext);

        SQLiteDatabase db = getWritableDatabase();
        SQLiteStatement upsertFile = db.compileStatement(
                "INSERT OR REPLACE INTO files "
                        + "(id, path, name, name_lower, parent, ext, mime, category, size, mtime, is_dir, child_count) "
                        + "VALUES ((SELECT id FROM files WHERE path = ?), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
        SQLiteStatement delFts = db.compileStatement("DELETE FROM files_fts WHERE docid = ?");
        SQLiteStatement insFts = db.compileStatement(
                "INSERT INTO files_fts(docid, name, path, ext) VALUES (?, ?, ?, ?)");
        SQLiteStatement getIdStmt = db.compileStatement("SELECT id FROM files WHERE path = ?");
        try {
            db.beginTransactionNonExclusive();
            bindAndUpsert(upsertFile, getIdStmt, delFts, insFts,
                    path, name, parent, ext, mime, cat,
                    isDir ? 0L : f.length(), f.lastModified(), isDir ? 1 : 0, childCount);
            db.setTransactionSuccessful();
        } catch (Throwable ignored) {
        } finally {
            try { db.endTransaction(); } catch (Throwable ignored) {}
            upsertFile.close();
            delFts.close();
            insFts.close();
            getIdStmt.close();
        }
    }

    public void removePathsAsync(Collection<String> paths) {
        if (paths == null || paths.isEmpty()) return;
        final List<String> copy = new ArrayList<>(paths);
        syncExec.execute(() -> {
            SQLiteDatabase db = getWritableDatabase();
            try {
                db.beginTransactionNonExclusive();
                for (String p : copy) {
                    if (p == null || p.isEmpty()) continue;
                    String prefix = p.endsWith("/") ? (p + "%") : (p + "/%");
                    db.execSQL("DELETE FROM files_fts WHERE docid IN (SELECT id FROM files WHERE path = ? OR path LIKE ?)",
                            new Object[]{p, prefix});
                    db.execSQL("DELETE FROM files WHERE path = ? OR path LIKE ?",
                            new Object[]{p, prefix});
                }
                db.setTransactionSuccessful();
            } catch (Throwable ignored) {
            } finally {
                try { db.endTransaction(); } catch (Throwable ignored) {}
            }
        });
    }

    public void renamePathAsync(String oldPath, File newFile) {
        if (oldPath == null || newFile == null) return;
        syncExec.execute(() -> {
            List<String> rem = new ArrayList<>(1);
            rem.add(oldPath);
            SQLiteDatabase db = getWritableDatabase();
            try {
                db.beginTransactionNonExclusive();
                String prefix = oldPath.endsWith("/") ? (oldPath + "%") : (oldPath + "/%");
                db.execSQL("DELETE FROM files_fts WHERE docid IN (SELECT id FROM files WHERE path = ? OR path LIKE ?)",
                        new Object[]{oldPath, prefix});
                db.execSQL("DELETE FROM files WHERE path = ? OR path LIKE ?",
                        new Object[]{oldPath, prefix});
                db.setTransactionSuccessful();
            } catch (Throwable ignored) {
            } finally {
                try { db.endTransaction(); } catch (Throwable ignored) {}
            }
            upsertFileSync(newFile);
        });
    }

    private long getMetaLong(String key, long def) {
        try {
            SQLiteDatabase db = getReadableDatabase();
            try (Cursor c = db.rawQuery("SELECT v FROM meta WHERE k = ?", new String[]{key})) {
                if (c != null && c.moveToFirst()) {
                    return Long.parseLong(c.getString(0));
                }
            }
        } catch (Throwable ignored) {}
        return def;
    }

    private void setMetaLong(String key, long value) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.execSQL("INSERT OR REPLACE INTO meta(k, v) VALUES(?, ?)",
                    new Object[]{key, String.valueOf(value)});
        } catch (Throwable ignored) {}
    }

    private static String buildFtsPrefixQuery(String raw) {
        StringBuilder sb = new StringBuilder();
        String[] parts = raw.split("\\s+");
        for (String p : parts) {
            StringBuilder clean = new StringBuilder();
            for (int i = 0; i < p.length(); i++) {
                char ch = p.charAt(i);
                if (Character.isLetterOrDigit(ch) || ch == '_') {
                    clean.append(ch);
                }
            }
            if (clean.length() > 0) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(clean).append('*');
            }
        }
        return sb.toString();
    }

    private static String extractExt(String name) {
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot >= name.length() - 1) return "";
        return name.substring(dot + 1).toLowerCase(Locale.US);
    }

    private static String classifyCategory(String path, String mime, String ext) {
        String m = mime != null ? mime.toLowerCase(Locale.US) : "";
        if (m.startsWith("image/")) return StorageEngine.CAT_IMAGES;
        if (m.startsWith("video/")) return StorageEngine.CAT_VIDEOS;
        if (m.startsWith("audio/")) return StorageEngine.CAT_AUDIO;
        if ("apk".equals(ext)) return StorageEngine.CAT_APPS;
        if (m.contains("pdf") || m.startsWith("text/") || "doc".equals(ext) || "docx".equals(ext)
                || "xls".equals(ext) || "xlsx".equals(ext) || "ppt".equals(ext)
                || "pptx".equals(ext) || "csv".equals(ext)) {
            return StorageEngine.CAT_DOCUMENTS;
        }
        if (path != null && path.contains("/Download/")) return StorageEngine.CAT_DOWNLOADS;
        return "other";
    }

    private static boolean isIgnoredPath(String path) {
        return path.contains("/.thumbnails/")
                || path.contains("/.filey_trash/")
                || path.contains("/.filey_vault/")
                || path.contains("/Android/data/")
                || path.contains("/Android/obb/");
    }
}
