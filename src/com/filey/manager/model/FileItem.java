package com.filey.manager.model;

import java.io.File;
import java.util.Locale;

public class FileItem {
    public final String name;
    public final String path;
    public final long size;
    public final long lastModified;
    public final boolean isDirectory;
    public final String mimeType;
    public final int childCount;

    // Pre-computed once at construction for zero-allocation O(1) checks during 120fps grid scroll
    public final boolean isImageFlag;
    public final boolean isVideoFlag;
    public final boolean isAudioFlag;
    public final boolean isPdf;
    public final boolean isApk;
    public final boolean isArchive;

    public FileItem(String name, String path, long size, long lastModified,
                    boolean isDirectory, String mimeType, int childCount) {
        this.name = name;
        this.path = path;
        this.size = size;
        this.lastModified = lastModified;
        this.isDirectory = isDirectory;
        this.mimeType = mimeType == null ? "*/*" : mimeType;
        this.childCount = childCount;

        if (isDirectory) {
            this.isImageFlag = false;
            this.isVideoFlag = false;
            this.isAudioFlag = false;
            this.isPdf = false;
            this.isApk = false;
            this.isArchive = false;
        } else {
            String m = this.mimeType;
            this.isImageFlag = m.startsWith("image/");
            this.isVideoFlag = m.startsWith("video/");
            this.isAudioFlag = m.startsWith("audio/");
            String lower = name != null ? name.toLowerCase(Locale.US) : "";
            this.isPdf = "application/pdf".equals(m) || lower.endsWith(".pdf");
            this.isApk = "application/vnd.android.package-archive".equals(m) || lower.endsWith(".apk");
            this.isArchive = lower.endsWith(".zip") || lower.endsWith(".rar") || lower.endsWith(".7z")
                    || lower.endsWith(".tar") || lower.endsWith(".tgz") || lower.endsWith(".gz");
        }
    }

    /**
     * Zero-syscall-overhead factory for fast directory listing (never calls f.list() on subfolders).
     * Pass cachedChildCount >= 0 if already known in FolderCountCache, or -1 for lazy background count.
     */
    public static FileItem fromFileFast(File f, String mime, int cachedChildCount) {
        boolean dir = f.isDirectory();
        return new FileItem(
                f.getName(),
                f.getAbsolutePath(),
                dir ? 0L : f.length(),
                f.lastModified(),
                dir,
                dir ? "inode/directory" : mime,
                dir ? cachedChildCount : 0
        );
    }

    public static FileItem fromFile(File f, String mime) {
        boolean dir = f.isDirectory();
        int count = 0;
        if (dir) {
            String[] list = f.list();
            count = list != null ? list.length : 0;
        }
        return new FileItem(
                f.getName(),
                f.getAbsolutePath(),
                dir ? 0L : f.length(),
                f.lastModified(),
                dir,
                dir ? "inode/directory" : mime,
                count
        );
    }

    public boolean isImage() {
        return isImageFlag;
    }

    public boolean isVideo() {
        return isVideoFlag;
    }

    public boolean isAudio() {
        return isAudioFlag;
    }
}
