package com.filey.manager.provider;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import com.filey.manager.util.FormatUtils;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;
import java.util.Locale;

/**
 * Standards-compliant ContentProvider for Filey (Zero AndroidX FileProvider):
 * - Produces clean single-slash RFC-3986 URIs: content://com.filey.manager.fileprovider/root/<segments>
 * - Eliminates double-slash and double-decode bugs that broke PackageInstaller (APK) and Chrome (HTML).
 * - Supports OpenableColumns (DISPLAY_NAME, SIZE), _data, mime_type, and full ParcelFileDescriptor modes.
 */
public class FileyContentProvider extends ContentProvider {
    public static final String AUTHORITY = "com.filey.manager.fileprovider";
    private static final String ROOT_PREFIX = "root";

    public static Uri uriForFile(File file) {
        String absPath;
        try {
            absPath = file.getCanonicalPath();
        } catch (Throwable t) {
            absPath = file.getAbsolutePath();
        }
        Uri.Builder builder = new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(ROOT_PREFIX);
        String[] segments = absPath.split("/");
        for (String seg : segments) {
            if (seg != null && !seg.isEmpty()) {
                builder.appendPath(seg);
            }
        }
        return builder.build();
    }

    private File resolveFile(Uri uri) {
        if (uri == null) return null;
        List<String> segments = uri.getPathSegments();
        if (segments != null && !segments.isEmpty()) {
            int start = ROOT_PREFIX.equals(segments.get(0)) ? 1 : 0;
            StringBuilder sb = new StringBuilder();
            for (int i = start; i < segments.size(); i++) {
                sb.append('/').append(segments.get(i));
            }
            if (sb.length() > 0) {
                return new File(sb.toString());
            }
        }
        String raw = uri.getPath();
        if (raw == null || raw.isEmpty()) return null;
        while (raw.startsWith("//")) raw = raw.substring(1);
        return new File(raw);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f = resolveFile(uri);
        if (f == null || !f.exists()) return null;
        String[] cols = (projection != null && projection.length > 0) ? projection : new String[]{
                OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE
        };
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            String col = cols[i];
            if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                row[i] = f.getName();
            } else if (OpenableColumns.SIZE.equals(col)) {
                row[i] = f.length();
            } else if (MediaStore.MediaColumns.DATA.equals(col) || "_data".equals(col)) {
                row[i] = f.getAbsolutePath();
            } else if ("mime_type".equals(col)) {
                row[i] = getType(uri);
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        File f = resolveFile(uri);
        if (f == null) return "*/*";
        String lower = f.getName().toLowerCase(Locale.US);
        if (lower.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".pdf")) return "application/pdf";
        return FormatUtils.guessMimeType(f.getName());
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = resolveFile(uri);
        if (f == null || !f.exists() || !f.isFile()) {
            throw new FileNotFoundException("Missing file: " + uri);
        }
        int flags;
        try {
            flags = ParcelFileDescriptor.parseMode(mode != null && !mode.isEmpty() ? mode : "r");
        } catch (Throwable t) {
            flags = (mode != null && mode.contains("w"))
                    ? ParcelFileDescriptor.MODE_WRITE_ONLY
                    : ParcelFileDescriptor.MODE_READ_ONLY;
        }
        return ParcelFileDescriptor.open(f, flags);
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
