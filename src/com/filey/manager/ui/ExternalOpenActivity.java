package com.filey.manager.ui;

import android.app.DownloadManager;
import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.engine.ZipEngine;
import com.filey.manager.util.FileRouter;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.ImageViewerSession;
import com.filey.manager.util.MediaPlayerSession;
import com.filey.manager.util.MotionSpec;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Handles external "Open with Filey" intents (ACTION_VIEW for files & folders,
 * plus VIEW_DOWNLOADS) from WhatsApp, Telegram, Chrome, Gmail, Gallery, and system apps.
 * - Zero-copy local path resolution when backed by local storage / MediaStore / SAF ExternalStorage
 * - Fast background stream staging to app cache for private FileProvider content:// URIs
 * - Direct routing into Filey's built-in viewers with zero chooser self-loop
 */
public class ExternalOpenActivity extends BaseFileyActivity {
    private static final long CACHE_TTL_MS = 24L * 60L * 60L * 1000L;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        if (intent == null) {
            finish();
            return;
        }

        String action = intent.getAction();
        if (DownloadManager.ACTION_VIEW_DOWNLOADS.equals(action)) {
            File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            openFolderAndFinish(dl != null ? dl : Environment.getExternalStorageDirectory(), "Downloads");
            return;
        }

        Uri uri = intent.getData();
        if (uri == null && intent.getClipData() != null && intent.getClipData().getItemCount() > 0) {
            ClipData.Item item = intent.getClipData().getItemAt(0);
            if (item != null) uri = item.getUri();
        }
        if (uri == null) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }

        final Uri targetUri = uri;
        final String explicitType = intent.getType();
        io.execute(() -> resolveAndOpen(targetUri, explicitType));
    }

    private void resolveAndOpen(Uri uri, String explicitType) {
        try {
            String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.US) : "";

            // 1. Direct file:// URI
            if ("file".equals(scheme)) {
                String path = uri.getPath();
                if (path != null && !path.isEmpty()) {
                    File f = new File(path);
                    if (f.exists()) {
                        dispatchResolvedFile(f, explicitType);
                        return;
                    }
                }
            }

            // 2. Fast zero-copy local path resolution for content:// URIs
            File direct = tryResolveLocalFile(uri);
            if (direct != null && direct.exists()) {
                if (direct.isDirectory() || direct.canRead()) {
                    dispatchResolvedFile(direct, explicitType);
                    return;
                }
            }

            // 3. Directory MIME without resolvable local path -> open Internal Storage
            String resolvedMime = resolveMimeType(uri, explicitType, null);
            if ("resource/folder".equals(resolvedMime)
                    || DocumentsContract.Document.MIME_TYPE_DIR.equals(resolvedMime)
                    || "vnd.android.document/root".equals(resolvedMime)) {
                File root = Environment.getExternalStorageDirectory();
                main.post(() -> openFolderAndFinish(root, "Internal storage"));
                return;
            }

            // 4. Universal content:// stream staging fallback (WhatsApp, Telegram, Gmail, Drive, Chrome, etc.)
            File cacheDir = new File(getCacheDir(), "external_open");
            if (!cacheDir.exists()) cacheDir.mkdirs();
            pruneOldCacheFiles(cacheDir);

            String displayName = queryDisplayName(uri);
            if (displayName == null || displayName.trim().isEmpty()) {
                displayName = "file_" + System.currentTimeMillis();
            }
            displayName = displayName.replaceAll("[\\\\/:*?\"<>|]", "_");
            resolvedMime = resolveMimeType(uri, explicitType, displayName);

            if (!displayName.contains(".") && resolvedMime != null && !resolvedMime.isEmpty()) {
                String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(resolvedMime);
                if (ext != null && !ext.isEmpty()) {
                    displayName = displayName + "." + ext;
                }
            }

            File staged = new File(cacheDir, System.currentTimeMillis() + "_" + displayName);
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) {
                    failAndFinish("Cannot open file");
                    return;
                }
                try (InputStream bin = new BufferedInputStream(in);
                     OutputStream out = new BufferedOutputStream(new FileOutputStream(staged))) {
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = bin.read(buf)) != -1) {
                        out.write(buf, 0, n);
                    }
                    out.flush();
                }
            }

            dispatchResolvedFile(staged, resolvedMime);
        } catch (Throwable t) {
            failAndFinish("Could not open file");
        }
    }

    private void dispatchResolvedFile(File file, String hintMime) {
        if (file == null || !file.exists()) {
            failAndFinish("File not found");
            return;
        }
        if (file.isDirectory()) {
            main.post(() -> openFolderAndFinish(file, file.getName()));
            return;
        }

        final String path = file.getAbsolutePath();
        final String name = file.getName().toLowerCase(Locale.US);
        String mime = (hintMime != null && !hintMime.isEmpty() && !"*/*".equals(hintMime)
                && !"application/octet-stream".equals(hintMime))
                ? hintMime.toLowerCase(Locale.US)
                : FormatUtils.guessMimeType(file.getName()).toLowerCase(Locale.US);

        main.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (name.endsWith(".apk") || "application/vnd.android.package-archive".equals(mime)) {
                FileRouter.installApk(this, file);
                finish();
                return;
            }
            if (ZipEngine.isSupportedArchive(name)
                    || "application/zip".equals(mime)
                    || "application/x-zip-compressed".equals(mime)) {
                Intent z = new Intent(this, ZipViewerActivity.class);
                z.putExtra(ZipViewerActivity.EXTRA_ZIP_PATH, path);
                startActivity(z);
                applyEnterAnim();
                finish();
                return;
            }
            if (name.endsWith(".pdf") || "application/pdf".equals(mime)) {
                Intent pdf = new Intent(this, PdfViewerActivity.class);
                pdf.putExtra(PdfViewerActivity.EXTRA_PATH, path);
                startActivity(pdf);
                applyEnterAnim();
                finish();
                return;
            }
            if (name.endsWith(".html") || name.endsWith(".htm") || name.endsWith(".xhtml")
                    || name.endsWith(".svg") || "text/html".equals(mime) || "image/svg+xml".equals(mime)) {
                Intent txt = new Intent(this, TextViewerActivity.class);
                txt.putExtra(TextViewerActivity.EXTRA_PATH, path);
                startActivity(txt);
                applyEnterAnim();
                finish();
                return;
            }
            if (mime.startsWith("image/")) {
                ArrayList<String> list = new ArrayList<>(1);
                list.add(path);
                long sid = ImageViewerSession.set(list, 0);
                Intent iv = new Intent(this, ImageViewerActivity.class);
                iv.putExtra(ImageViewerActivity.EXTRA_SESSION_ID, sid);
                iv.putExtra(ImageViewerActivity.EXTRA_SINGLE_PATH, path);
                iv.putExtra(ImageViewerActivity.EXTRA_INDEX, 0);
                startActivity(iv);
                applyEnterAnim();
                finish();
                return;
            }
            if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                boolean isAudio = mime.startsWith("audio/");
                ArrayList<String> list = new ArrayList<>(1);
                list.add(path);
                MediaPlayerSession.set(list, 0, isAudio);
                Intent mp = new Intent(this, MediaPlayerActivity.class);
                mp.putExtra(MediaPlayerActivity.EXTRA_PATH, path);
                mp.putExtra(MediaPlayerActivity.EXTRA_IS_AUDIO, isAudio);
                startActivity(mp);
                applyEnterAnim();
                finish();
                return;
            }
            if (isTextLike(name, mime)) {
                Intent txt = new Intent(this, TextViewerActivity.class);
                txt.putExtra(TextViewerActivity.EXTRA_PATH, path);
                startActivity(txt);
                applyEnterAnim();
                finish();
                return;
            }

            // Fallback: open parent folder if on local storage, else inform user
            File parent = file.getParentFile();
            if (parent != null && parent.exists() && !path.startsWith(getCacheDir().getAbsolutePath())) {
                openFolderAndFinish(parent, parent.getName());
            } else {
                Toast.makeText(this, "Unsupported file format", Toast.LENGTH_SHORT).show();
                finish();
            }
        });
    }

    private void openFolderAndFinish(File dir, String title) {
        if (isFinishing() || isDestroyed()) return;
        File target = (dir != null && dir.exists()) ? dir : Environment.getExternalStorageDirectory();
        Intent i = new Intent(this, FolderActivity.class);
        i.putExtra(FolderActivity.EXTRA_PATH, target.getAbsolutePath());
        i.putExtra(FolderActivity.EXTRA_TITLE,
                (title != null && !title.isEmpty()) ? title : target.getName());
        startActivity(i);
        finish();
    }

    private void failAndFinish(String msg) {
        main.post(() -> {
            if (!isFinishing() && !isDestroyed()) {
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                finish();
            }
        });
    }

    private void applyEnterAnim() {
        if (!MotionSpec.isReducedMotion(this)) {
            overridePendingTransition(R.anim.viewer_enter, R.anim.viewer_stay);
        }
    }

    private File tryResolveLocalFile(Uri uri) {
        try {
            String auth = uri.getAuthority();
            if ("com.android.externalstorage.documents".equals(auth)) {
                String docId = null;
                if (DocumentsContract.isDocumentUri(this, uri)) {
                    docId = DocumentsContract.getDocumentId(uri);
                } else {
                    try {
                        docId = DocumentsContract.getTreeDocumentId(uri);
                    } catch (Throwable ignored) {}
                }
                if (docId != null) {
                    int colon = docId.indexOf(':');
                    if (colon > 0) {
                        String vol = docId.substring(0, colon);
                        String rel = docId.substring(colon + 1);
                        if ("primary".equalsIgnoreCase(vol)) {
                            File base = Environment.getExternalStorageDirectory();
                            return rel.isEmpty() ? base : new File(base, rel);
                        } else {
                            File extVol = new File("/storage/" + vol);
                            if (extVol.exists()) {
                                return rel.isEmpty() ? extVol : new File(extVol, rel);
                            }
                        }
                    }
                }
            }

            // MediaStore _data lookup (images, videos, audio, downloads)
            if ("media".equals(auth) || "downloads".equals(auth)) {
                try (Cursor c = getContentResolver().query(
                        uri, new String[]{MediaStore.MediaColumns.DATA}, null, null, null)) {
                    if (c != null && c.moveToFirst()) {
                        int idx = c.getColumnIndex(MediaStore.MediaColumns.DATA);
                        if (idx >= 0) {
                            String p = c.getString(idx);
                            if (p != null && !p.isEmpty()) {
                                File f = new File(p);
                                if (f.exists()) return f;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private String resolveMimeType(Uri uri, String explicitType, String fileName) {
        if (explicitType != null && !explicitType.isEmpty()
                && !"*/*".equals(explicitType) && !"application/octet-stream".equals(explicitType)) {
            return explicitType.toLowerCase(Locale.US);
        }
        try {
            String crType = getContentResolver().getType(uri);
            if (crType != null && !crType.isEmpty()
                    && !"*/*".equals(crType) && !"application/octet-stream".equals(crType)) {
                return crType.toLowerCase(Locale.US);
            }
        } catch (Throwable ignored) {}
        if (fileName != null && !fileName.isEmpty()) {
            return FormatUtils.guessMimeType(fileName).toLowerCase(Locale.US);
        }
        return explicitType != null ? explicitType.toLowerCase(Locale.US) : "";
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Throwable ignored) {}
        String seg = uri.getLastPathSegment();
        if (seg != null) {
            int colon = seg.lastIndexOf(':');
            if (colon >= 0 && colon + 1 < seg.length()) seg = seg.substring(colon + 1);
            return new File(seg).getName();
        }
        return null;
    }

    private static boolean isTextLike(String lowerName, String mime) {
        if (mime.startsWith("text/") || "application/json".equals(mime)
                || "application/javascript".equals(mime) || "application/xml".equals(mime)) {
            return true;
        }
        String[] exts = {
                ".txt", ".md", ".log", ".json", ".xml", ".csv", ".tsv", ".yaml", ".yml",
                ".ini", ".cfg", ".conf", ".properties", ".gradle", ".sh", ".bat", ".py",
                ".java", ".kt", ".c", ".cpp", ".h", ".hpp", ".js", ".ts", ".css", ".sql",
                ".srt", ".vtt", ".sub", ".ass", ".m3u", ".m3u8"
        };
        for (String e : exts) {
            if (lowerName.endsWith(e)) return true;
        }
        return false;
    }

    private static void pruneOldCacheFiles(File dir) {
        try {
            File[] files = dir.listFiles();
            if (files == null) return;
            long cutoff = System.currentTimeMillis() - CACHE_TTL_MS;
            for (File f : files) {
                if (f.isFile() && f.lastModified() < cutoff) {
                    f.delete();
                }
            }
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }
}
