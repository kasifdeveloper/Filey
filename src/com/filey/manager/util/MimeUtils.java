package com.filey.manager.util;

import android.webkit.MimeTypeMap;

import java.util.Locale;

public final class MimeUtils {
    private MimeUtils() {}

    public static String guessMime(String name) {
        if (name == null) return "*/*";
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot >= name.length() - 1) return "*/*";
        String ext = name.substring(dot + 1).toLowerCase(Locale.US);
        switch (ext) {
            case "heic":
            case "heif":
                return "image/heic";
            case "webp":
                return "image/webp";
            case "jpg":
            case "jpeg":
                return "image/jpeg";
            case "png":
                return "image/png";
            case "gif":
                return "image/gif";
            case "mp4":
            case "m4v":
                return "video/mp4";
            case "mkv":
                return "video/x-matroska";
            case "mov":
                return "video/quicktime";
            case "mp3":
                return "audio/mpeg";
            case "m4a":
            case "aac":
                return "audio/mp4";
            case "flac":
                return "audio/flac";
            case "wav":
                return "audio/wav";
            case "pdf":
                return "application/pdf";
            case "zip":
                return "application/zip";
            case "apk":
                return "application/vnd.android.package-archive";
            case "txt":
            case "md":
            case "log":
            case "json":
            case "xml":
            case "csv":
                return "text/plain";
            default:
                String mapped = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                return mapped != null ? mapped : "*/*";
        }
    }
}
