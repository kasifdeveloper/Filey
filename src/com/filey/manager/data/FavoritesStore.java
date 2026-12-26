package com.filey.manager.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import com.filey.manager.model.FileItem;
import com.filey.manager.util.FormatUtils;
import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class FavoritesStore extends SQLiteOpenHelper {
    private static final String DB_NAME = "filey_meta.db";
    private static final int DB_VERSION = 1;
    private static final String TABLE = "favorites";
    private static FavoritesStore instance;

    public static synchronized FavoritesStore get(Context ctx) {
        if (instance == null) {
            instance = new FavoritesStore(ctx.getApplicationContext());
        }
        return instance;
    }

    private FavoritesStore(Context ctx) {
        super(ctx, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE + " ("
                + "path TEXT PRIMARY KEY, "
                + "added_at INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {}

    public synchronized boolean isFavorite(String path) {
        try (Cursor c = getReadableDatabase().query(TABLE, new String[]{"path"},
                "path=?", new String[]{path}, null, null, null)) {
            return c != null && c.moveToFirst();
        }
    }

    public synchronized Set<String> getAllPaths() {
        Set<String> set = new HashSet<>();
        try (Cursor c = getReadableDatabase().query(TABLE, new String[]{"path"},
                null, null, null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) set.add(c.getString(0));
            }
        }
        return set;
    }

    public synchronized boolean toggle(String path) {
        if (isFavorite(path)) {
            remove(path);
            return false;
        } else {
            add(path);
            return true;
        }
    }

    public synchronized void add(String path) {
        ContentValues cv = new ContentValues();
        cv.put("path", path);
        cv.put("added_at", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict(TABLE, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized void addAll(Collection<String> paths) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            long now = System.currentTimeMillis();
            for (String p : paths) {
                ContentValues cv = new ContentValues();
                cv.put("path", p);
                cv.put("added_at", now);
                db.insertWithOnConflict(TABLE, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public synchronized void remove(String path) {
        getWritableDatabase().delete(TABLE, "path=?", new String[]{path});
    }

    public synchronized void updatePath(String oldPath, String newPath) {
        if (!isFavorite(oldPath)) return;
        remove(oldPath);
        add(newPath);
    }

    public synchronized List<FileItem> loadFavoriteItems() {
        List<FileItem> list = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query(TABLE, new String[]{"path"},
                null, null, null, null, "added_at DESC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    String p = c.getString(0);
                    File f = new File(p);
                    if (f.exists()) {
                        list.add(FileItem.fromFile(f, FormatUtils.guessMimeType(f.getName())));
                    } else {
                        remove(p);
                    }
                }
            }
        }
        return list;
    }

    public synchronized int count() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + TABLE, null)) {
            return (c != null && c.moveToFirst()) ? c.getInt(0) : 0;
        }
    }
}
