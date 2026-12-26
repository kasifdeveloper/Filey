package com.filey.manager.util;

import android.webkit.MimeTypeMap;
import com.filey.manager.R;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class FormatUtils {
    private static final ThreadLocal<SimpleDateFormat> DATE_FMT = ThreadLocal.withInitial(
            () -> new SimpleDateFormat("dd MMM yyyy", Locale.getDefault()));

    private FormatUtils() {}

    /**
     * Android 8+ & Google Files SI Base-1000 file size formatting (matching System Storage & Files by Google).
     */
    public static String formatSize(long bytes) {
        if (bytes < 0L) bytes = 0L;
        if (bytes < 1000L) return bytes + " B";
        double kb = bytes / 1000.0;
        if (kb < 1000.0) {
            return formatCompactUnit(kb, "KB");
        }
        double mb = kb / 1000.0;
        if (mb < 1000.0) {
            return formatCompactUnit(mb, "MB");
        }
        double gb = mb / 1000.0;
        if (gb < 1000.0) {
            return formatCompactUnit(gb, "GB");
        }
        double tb = gb / 1000.0;
        return formatCompactUnit(tb, "TB");
    }

    private static String formatCompactUnit(double val, String unit) {
        if (val >= 100.0) {
            return String.format(Locale.US, "%.0f %s", val, unit);
        }
        if (val >= 10.0) {
            String s = String.format(Locale.US, "%.1f", val);
            if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
            return s + " " + unit;
        }
        String s = String.format(Locale.US, "%.1f", val);
        if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
        return s + " " + unit;
    }

    public static String formatRelativeOrShortDate(long millis) {
        if (millis <= 0L) return "";
        long diff = System.currentTimeMillis() - millis;
        if (diff >= 0L && diff < 60_000L) return "Just now";
        if (diff >= 0L && diff < 3_600_000L) {
            long m = Math.max(1L, diff / 60_000L);
            return m + (m == 1L ? " min ago" : " mins ago");
        }
        if (diff >= 0L && diff < 86_400_000L) {
            long h = Math.max(1L, diff / 3_600_000L);
            return h + (h == 1L ? " hour ago" : " hours ago");
        }
        return new java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(new java.util.Date(millis));
    }

    public static String formatDate(long millis) {
        if (millis <= 0L) return "";
        SimpleDateFormat fmt = DATE_FMT.get();
        return fmt != null ? fmt.format(new Date(millis)) : "";
    }

    public static String guessMimeType(String name) {
        if (name == null) return "*/*";
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return "*/*";
        String ext = name.substring(dot + 1).toLowerCase(Locale.US);
        String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        if (mime != null) return mime;
        if ("apk".equals(ext)) return "application/vnd.android.package-archive";
        if ("zip".equals(ext) || "rar".equals(ext) || "7z".equals(ext)) return "application/zip";
        return "*/*";
    }

    public static int iconForMime(boolean isDir, String mime, String name) {
        if (isDir) return R.drawable.ic_kosh_folder;
        String m = mime == null ? "" : mime.toLowerCase(Locale.US);
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        if (m.startsWith("image/")) return R.drawable.ic_kosh_image;
        if (m.startsWith("video/")) return R.drawable.ic_kosh_film;
        if (m.startsWith("audio/")) return R.drawable.ic_kosh_music;
        if (n.endsWith(".apk")) return R.drawable.ic_kosh_apk;
        if (n.endsWith(".zip") || n.endsWith(".rar") || n.endsWith(".7z") || n.endsWith(".tar")) return R.drawable.ic_kosh_archive;
        if (m.contains("pdf") || m.startsWith("text/") || n.endsWith(".doc") || n.endsWith(".docx") || n.endsWith(".xls") || n.endsWith(".ppt")) {
            return R.drawable.ic_kosh_file;
        }
        return R.drawable.ic_kosh_file;
    }

    public static int tintForMime(boolean isDir, String mime, String name) {
        if (isDir) return R.color.accent_blue;
        String m = mime == null ? "" : mime.toLowerCase(Locale.US);
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        if (m.startsWith("image/")) return R.color.cat_images;
        if (m.startsWith("video/")) return R.color.cat_videos;
        if (m.startsWith("audio/")) return R.color.cat_audio;
        if (n.endsWith(".apk")) return R.color.cat_apps;
        if (m.contains("pdf") || m.startsWith("text/")) return R.color.cat_documents;
        return R.color.text_secondary;
    }
}
