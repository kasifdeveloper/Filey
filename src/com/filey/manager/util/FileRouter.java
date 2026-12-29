package com.filey.manager.util;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.engine.ZipEngine;
import com.filey.manager.model.FileItem;
import com.filey.manager.provider.FileyContentProvider;
import com.filey.manager.ui.ApkInstallerSheet;
import com.filey.manager.ui.ImageViewerActivity;
import com.filey.manager.ui.MediaPlayerActivity;
import com.filey.manager.ui.PdfViewerActivity;
import com.filey.manager.ui.TextViewerActivity;
import com.filey.manager.ui.ZipViewerActivity;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class FileRouter {
    /** Implemented by MainActivity to open images in-window at 0ms without Activity transitions. */
    public interface InWindowImageHost {
        void openImageOverlay(ArrayList<String> imagePaths, int startIndex);
    }

    /** Implemented by MainActivity to open PDF, Text/Code/SVG/HTML, ZIP, and Media viewers in-window. */
    public interface InWindowViewerHost {
        void openPdfOverlay(String path);
        void openTextOverlay(String path);
        void openZipOverlay(String path);
        void openMediaOverlay(String path, boolean isAudio);
    }

    private FileRouter() {}

    public static void open(Context ctx, FileItem item, List<FileItem> siblings) {
        String name = item.name == null ? "" : item.name.toLowerCase(Locale.US);
        String mime = item.mimeType == null ? "" : item.mimeType.toLowerCase(Locale.US);

        if (name.endsWith(".apk") || "application/vnd.android.package-archive".equals(mime)) {
            installApk(ctx, new File(item.path));
            return;
        }

        if (ZipEngine.isSupportedArchive(name)) {
            if (ctx instanceof InWindowViewerHost) {
                ((InWindowViewerHost) ctx).openZipOverlay(item.path);
                return;
            }
            Intent z = new Intent(ctx, ZipViewerActivity.class);
            z.putExtra(ZipViewerActivity.EXTRA_ZIP_PATH, item.path);
            ctx.startActivity(z);
            return;
        }

        if (name.endsWith(".html") || name.endsWith(".htm") || name.endsWith(".xhtml")
                || name.endsWith(".svg") || "text/html".equals(mime) || "image/svg+xml".equals(mime)) {
            if (ctx instanceof InWindowViewerHost) {
                ((InWindowViewerHost) ctx).openTextOverlay(item.path);
                return;
            }
            Intent txt = new Intent(ctx, TextViewerActivity.class);
            txt.putExtra(TextViewerActivity.EXTRA_PATH, item.path);
            ctx.startActivity(txt);
            applyViewerEnterAnim(ctx);
            return;
        }

        if (mime.startsWith("image/") && !name.endsWith(".svg") && !"image/svg+xml".equals(mime)) {
            ArrayList<String> imgPaths = new ArrayList<>();
            int idx = 0;
            if (siblings != null) {
                for (FileItem s : siblings) {
                    if (!s.isDirectory && s.mimeType != null && s.mimeType.startsWith("image/")
                            && !s.name.toLowerCase(Locale.US).endsWith(".svg")) {
                        if (s.path.equals(item.path)) idx = imgPaths.size();
                        imgPaths.add(s.path);
                    }
                }
            }
            if (imgPaths.isEmpty()) {
                imgPaths.add(item.path);
                idx = 0;
            }
            if (ctx instanceof InWindowImageHost) {
                ((InWindowImageHost) ctx).openImageOverlay(imgPaths, idx);
                return;
            }
            long sessionId = ImageViewerSession.set(imgPaths, idx);
            Intent iv = new Intent(ctx, ImageViewerActivity.class);
            iv.putExtra(ImageViewerActivity.EXTRA_SESSION_ID, sessionId);
            iv.putExtra(ImageViewerActivity.EXTRA_SINGLE_PATH, item.path);
            iv.putExtra(ImageViewerActivity.EXTRA_INDEX, idx);
            ctx.startActivity(iv);
            applyViewerEnterAnim(ctx);
            return;
        }

        if (mime.startsWith("video/") || mime.startsWith("audio/")) {
            final boolean isAudio = mime.startsWith("audio/");
            ArrayList<String> mediaPaths = new ArrayList<>();
            int idx = 0;
            if (siblings != null) {
                for (FileItem s : siblings) {
                    if (s == null || s.isDirectory || s.path == null) continue;
                    String sm = s.mimeType != null ? s.mimeType : FormatUtils.guessMimeType(s.name);
                    if (isAudio ? sm.startsWith("audio/") : sm.startsWith("video/")) {
                        if (s.path.equals(item.path)) idx = mediaPaths.size();
                        mediaPaths.add(s.path);
                    }
                }
            }
            if (mediaPaths.isEmpty()) {
                mediaPaths.add(item.path);
                idx = 0;
            }
            MediaPlayerSession.set(mediaPaths, idx, isAudio);
            if (ctx instanceof InWindowViewerHost) {
                ((InWindowViewerHost) ctx).openMediaOverlay(item.path, isAudio);
                return;
            }
            Intent mp = new Intent(ctx, MediaPlayerActivity.class);
            mp.putExtra(MediaPlayerActivity.EXTRA_PATH, item.path);
            mp.putExtra(MediaPlayerActivity.EXTRA_IS_AUDIO, isAudio);
            ctx.startActivity(mp);
            applyViewerEnterAnim(ctx);
            return;
        }

        if (name.endsWith(".pdf") || "application/pdf".equals(mime)) {
            if (ctx instanceof InWindowViewerHost) {
                ((InWindowViewerHost) ctx).openPdfOverlay(item.path);
                return;
            }
            Intent pdf = new Intent(ctx, PdfViewerActivity.class);
            pdf.putExtra(PdfViewerActivity.EXTRA_PATH, item.path);
            ctx.startActivity(pdf);
            applyViewerEnterAnim(ctx);
            return;
        }

        if (isTextFile(name, mime)) {
            if (ctx instanceof InWindowViewerHost) {
                ((InWindowViewerHost) ctx).openTextOverlay(item.path);
                return;
            }
            Intent txt = new Intent(ctx, TextViewerActivity.class);
            txt.putExtra(TextViewerActivity.EXTRA_PATH, item.path);
            ctx.startActivity(txt);
            applyViewerEnterAnim(ctx);
            return;
        }

        openWithExternal(ctx, new File(item.path), item.mimeType);
    }

    /**
     * Proper Android 8-15 APK installer flow:
     * - Checks canRequestPackageInstalls() and guides to Install Unknown Apps if needed
     * - Grants clean single-slash content:// URI directly to PackageInstaller (no chooser wrapper)
     */
    public static void installApk(Context ctx, File apkFile) {
        if (ctx == null || apkFile == null || !apkFile.exists()) {
            if (ctx != null) Toast.makeText(ctx, "APK file not found", Toast.LENGTH_SHORT).show();
            return;
        }
        if (ctx instanceof Activity) {
            Activity act = (Activity) ctx;
            if (!act.isFinishing() && !act.isDestroyed()) {
                ApkInstallerSheet.show(act, apkFile);
                return;
            }
        }
        installApkViaSystem(ctx, apkFile);
    }

    public static void installApkViaSystem(Context ctx, File apkFile) {
        if (ctx == null || apkFile == null || !apkFile.exists()) {
            if (ctx != null) Toast.makeText(ctx, "APK file not found", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    && !ctx.getPackageManager().canRequestPackageInstalls()) {
                Toast.makeText(ctx, "Allow Filey to install apps, then tap the APK again", Toast.LENGTH_LONG).show();
                Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + ctx.getPackageName()));
                perm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(perm);
                return;
            }
            Uri uri = FileyContentProvider.uriForFile(apkFile);
            Intent install = new Intent(Intent.ACTION_VIEW);
            install.setDataAndType(uri, "application/vnd.android.package-archive");
            install.setClipData(ClipData.newRawUri(apkFile.getName(), uri));
            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            grantReadUriToHandlers(ctx, install, uri);
            ctx.startActivity(install);
        } catch (Throwable t) {
            try {
                Uri uri = FileyContentProvider.uriForFile(apkFile);
                Intent fallback = new Intent(Intent.ACTION_INSTALL_PACKAGE);
                fallback.setData(uri);
                fallback.setClipData(ClipData.newRawUri(apkFile.getName(), uri));
                fallback.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                grantReadUriToHandlers(ctx, fallback, uri);
                ctx.startActivity(fallback);
            } catch (Throwable t2) {
                Toast.makeText(ctx, "Could not open package installer", Toast.LENGTH_SHORT).show();
            }
        }
    }

    /**
     * Opens any file in an external app (e.g. Chrome for HTML, Office for DOCX) with
     * proper ClipData + explicit URI read permissions for Android 10-15 choosers.
     */
    public static void openWithExternal(Context ctx, File file, String mimeType) {
        if (ctx == null || file == null || !file.exists()) {
            if (ctx != null) Toast.makeText(ctx, "File not found", Toast.LENGTH_SHORT).show();
            return;
        }
        String lower = file.getName().toLowerCase(Locale.US);
        if (lower.endsWith(".apk")) {
            installApk(ctx, file);
            return;
        }
        try {
            Uri uri = FileyContentProvider.uriForFile(file);
            String resolvedMime = (mimeType != null && !mimeType.isEmpty() && !"*/*".equals(mimeType))
                    ? mimeType
                    : FormatUtils.guessMimeType(file.getName());
            if (lower.endsWith(".html") || lower.endsWith(".htm")) {
                resolvedMime = "text/html";
            }

            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, resolvedMime);
            view.setClipData(ClipData.newRawUri(file.getName(), uri));
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (!(ctx instanceof Activity)) {
                view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            grantReadUriToHandlers(ctx, view, uri);

            Intent chooser = Intent.createChooser(view, "Open with");
            chooser.setClipData(ClipData.newRawUri(file.getName(), uri));
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (!(ctx instanceof Activity)) {
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            ctx.startActivity(chooser);
        } catch (Throwable e) {
            Toast.makeText(ctx, "No app found to open this file", Toast.LENGTH_SHORT).show();
        }
    }

    private static void grantReadUriToHandlers(Context ctx, Intent intent, Uri uri) {
        try {
            PackageManager pm = ctx.getPackageManager();
            List<ResolveInfo> list = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY);
            if (list != null) {
                for (ResolveInfo ri : list) {
                    if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                        ctx.grantUriPermission(ri.activityInfo.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void applyViewerEnterAnim(Context ctx) {
        if (ctx instanceof Activity) {
            ((Activity) ctx).overridePendingTransition(R.anim.viewer_enter, R.anim.viewer_stay);
        }
    }

    private static boolean isTextFile(String name, String mime) {
        return mime.startsWith("text/")
                || name.endsWith(".txt") || name.endsWith(".json") || name.endsWith(".xml")
                || name.endsWith(".md") || name.endsWith(".markdown") || name.endsWith(".mdown") || name.endsWith(".mkd") || name.endsWith(".csv") || name.endsWith(".tsv")
                || name.endsWith(".log") || name.endsWith(".java") || name.endsWith(".kt")
                || name.endsWith(".kts") || name.endsWith(".py") || name.endsWith(".js")
                || name.endsWith(".jsx") || name.endsWith(".ts") || name.endsWith(".tsx")
                || name.endsWith(".css") || name.endsWith(".scss") || name.endsWith(".svg")
                || name.endsWith(".html") || name.endsWith(".htm") || name.endsWith(".xhtml")
                || name.endsWith(".sh") || name.endsWith(".bat") || name.endsWith(".ps1")
                || name.endsWith(".yml") || name.endsWith(".yaml") || name.endsWith(".toml")
                || name.endsWith(".ini") || name.endsWith(".cfg") || name.endsWith(".conf")
                || name.endsWith(".properties") || name.endsWith(".gradle") || name.endsWith(".sql")
                || name.endsWith(".c") || name.endsWith(".cpp") || name.endsWith(".h")
                || name.endsWith(".go") || name.endsWith(".rs") || name.endsWith(".dart")
                || name.endsWith(".php") || name.endsWith(".rb") || name.endsWith(".swift")
                || name.endsWith(".env") || name.endsWith(".gitignore");
    }
}
