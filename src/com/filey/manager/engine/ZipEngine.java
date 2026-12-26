package com.filey.manager.engine;

import android.content.Context;
import android.media.MediaScannerConnection;

import com.filey.manager.data.FileIndexDb;
import com.filey.manager.model.ZipEntryItem;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Streaming Archive Engine (100% Pure Java):
 * - Supports .zip, .tar, .tar.gz / .tgz, and .gz listing & extraction
 * - Strict canonical Zip-Slip path traversal protection across all formats
 * - Live FileIndexDb & FolderSizeCache sync after extract/compress
 */
public final class ZipEngine {
    public interface ProgressCallback {
        void onProgress(int percent, String currentName);
    }

    private static final int BUF_SIZE = 64 * 1024;
    private static final int TAR_BLOCK = 512;

    private ZipEngine() {}

    public static boolean isSupportedArchive(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.US);
        return lower.endsWith(".zip")
                || lower.endsWith(".tar")
                || lower.endsWith(".tar.gz")
                || lower.endsWith(".tgz")
                || lower.endsWith(".gz");
    }

    public static List<ZipEntryItem> listEntries(String archivePath) throws IOException {
        String lower = archivePath.toLowerCase(Locale.US);
        if (lower.endsWith(".tar") || lower.endsWith(".tar.gz") || lower.endsWith(".tgz")) {
            return listTarEntries(archivePath, lower.endsWith(".gz") || lower.endsWith(".tgz"));
        }
        if (lower.endsWith(".gz")) {
            File f = new File(archivePath);
            String inner = stripExtension(f.getName(), ".gz");
            List<ZipEntryItem> single = new ArrayList<>(1);
            single.add(new ZipEntryItem(inner, f.length(), f.length(), f.lastModified(), false));
            return single;
        }
        List<ZipEntryItem> list = new ArrayList<>();
        try (ZipFile zf = new ZipFile(archivePath)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                list.add(new ZipEntryItem(
                        e.getName(),
                        e.getSize(),
                        e.getCompressedSize(),
                        e.getTime(),
                        e.isDirectory()
                ));
            }
        }
        sortEntries(list);
        return list;
    }

    public static File extract(Context ctx, String archivePath, Set<String> selectedEntries,
                               AtomicBoolean cancelled, ProgressCallback cb) throws IOException {
        String lower = archivePath.toLowerCase(Locale.US);
        if (lower.endsWith(".tar") || lower.endsWith(".tar.gz") || lower.endsWith(".tgz")) {
            return extractTar(ctx, archivePath, lower.endsWith(".gz") || lower.endsWith(".tgz"),
                    selectedEntries, cancelled, cb);
        }
        if (lower.endsWith(".gz")) {
            return extractGzipSingle(ctx, archivePath, cancelled, cb);
        }
        return extractZip(ctx, archivePath, selectedEntries, cancelled, cb);
    }

    private static File extractZip(Context ctx, String zipPath, Set<String> selectedEntries,
                                   AtomicBoolean cancelled, ProgressCallback cb) throws IOException {
        File zipFile = new File(zipPath);
        File parent = zipFile.getParentFile();
        String baseName = stripExtension(zipFile.getName(), ".zip");
        File destDir = uniqueDir(parent, baseName);
        if (!destDir.exists() && !destDir.mkdirs()) {
            throw new IOException("Cannot create extraction directory");
        }
        String canonicalDest = destDir.getCanonicalPath() + File.separator;

        List<String> extractedPaths = new ArrayList<>();
        try (ZipFile zf = new ZipFile(zipFile)) {
            List<ZipEntry> targets = new ArrayList<>();
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (selectedEntries == null || selectedEntries.isEmpty() || selectedEntries.contains(e.getName())) {
                    targets.add(e);
                }
            }

            int total = Math.max(1, targets.size());
            byte[] buf = new byte[BUF_SIZE];
            for (int i = 0; i < targets.size(); i++) {
                if (cancelled != null && cancelled.get()) break;
                ZipEntry entry = targets.get(i);
                File outFile = new File(destDir, entry.getName());
                if (!outFile.getCanonicalPath().startsWith(canonicalDest)) {
                    continue; // Strict Zip-Slip guard
                }
                if (entry.isDirectory()) {
                    outFile.mkdirs();
                } else {
                    File p = outFile.getParentFile();
                    if (p != null && !p.exists()) p.mkdirs();
                    try (InputStream in = zf.getInputStream(entry);
                         BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), BUF_SIZE)) {
                        int len;
                        while ((len = in.read(buf)) > 0) {
                            if (cancelled != null && cancelled.get()) break;
                            out.write(buf, 0, len);
                        }
                    }
                    extractedPaths.add(outFile.getAbsolutePath());
                }
                if (cb != null) {
                    int pct = ((i + 1) * 100) / total;
                    cb.onProgress(pct, outFile.getName());
                }
            }
        }

        notifyExtracted(ctx, destDir, parent, extractedPaths);
        return destDir;
    }

    private static List<ZipEntryItem> listTarEntries(String path, boolean gzipped) throws IOException {
        List<ZipEntryItem> list = new ArrayList<>();
        try (InputStream raw = new BufferedInputStream(new FileInputStream(path), BUF_SIZE);
             InputStream in = gzipped ? new GZIPInputStream(raw, BUF_SIZE) : raw) {
            byte[] header = new byte[TAR_BLOCK];
            while (readFully(in, header, TAR_BLOCK) == TAR_BLOCK) {
                if (isAllZero(header)) break;
                String name = readTarName(header);
                long size = parseOctal(header, 124, 12);
                long mtime = parseOctal(header, 136, 12) * 1000L;
                byte typeFlag = header[156];
                boolean isDir = (typeFlag == '5') || name.endsWith("/");
                if (!name.isEmpty()) {
                    list.add(new ZipEntryItem(name, size, size, mtime, isDir));
                }
                long skipBytes = ((size + TAR_BLOCK - 1) / TAR_BLOCK) * TAR_BLOCK;
                skipFully(in, skipBytes);
            }
        }
        sortEntries(list);
        return list;
    }

    private static File extractTar(Context ctx, String archivePath, boolean gzipped,
                                   Set<String> selectedEntries, AtomicBoolean cancelled,
                                   ProgressCallback cb) throws IOException {
        File arc = new File(archivePath);
        File parent = arc.getParentFile();
        String baseName = arc.getName();
        if (baseName.toLowerCase(Locale.US).endsWith(".tar.gz")) baseName = baseName.substring(0, baseName.length() - 7);
        else if (baseName.toLowerCase(Locale.US).endsWith(".tgz")) baseName = baseName.substring(0, baseName.length() - 4);
        else baseName = stripExtension(baseName, ".tar");

        File destDir = uniqueDir(parent, baseName);
        if (!destDir.exists() && !destDir.mkdirs()) {
            throw new IOException("Cannot create extraction directory");
        }
        String canonicalDest = destDir.getCanonicalPath() + File.separator;
        List<String> extractedPaths = new ArrayList<>();
        long fileLen = Math.max(1L, arc.length());
        long approxProcessed = 0L;

        try (InputStream raw = new BufferedInputStream(new FileInputStream(arc), BUF_SIZE);
             InputStream in = gzipped ? new GZIPInputStream(raw, BUF_SIZE) : raw) {
            byte[] header = new byte[TAR_BLOCK];
            byte[] buf = new byte[BUF_SIZE];
            while (readFully(in, header, TAR_BLOCK) == TAR_BLOCK) {
                if (cancelled != null && cancelled.get()) break;
                if (isAllZero(header)) break;
                String name = readTarName(header);
                long size = parseOctal(header, 124, 12);
                byte typeFlag = header[156];
                boolean isDir = (typeFlag == '5') || name.endsWith("/");
                boolean wanted = !name.isEmpty()
                        && (selectedEntries == null || selectedEntries.isEmpty() || selectedEntries.contains(name));

                File outFile = new File(destDir, name);
                boolean safe = outFile.getCanonicalPath().startsWith(canonicalDest);

                if (wanted && safe && isDir) {
                    outFile.mkdirs();
                } else if (wanted && safe && !isDir) {
                    File p = outFile.getParentFile();
                    if (p != null && !p.exists()) p.mkdirs();
                    long remaining = size;
                    try (BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), BUF_SIZE)) {
                        while (remaining > 0L) {
                            if (cancelled != null && cancelled.get()) break;
                            int toRead = (int) Math.min(buf.length, remaining);
                            int n = in.read(buf, 0, toRead);
                            if (n <= 0) break;
                            out.write(buf, 0, n);
                            remaining -= n;
                        }
                    }
                    extractedPaths.add(outFile.getAbsolutePath());
                    long pad = (TAR_BLOCK - (size % TAR_BLOCK)) % TAR_BLOCK;
                    if (pad > 0) skipFully(in, pad);
                } else {
                    long skipBytes = ((size + TAR_BLOCK - 1) / TAR_BLOCK) * TAR_BLOCK;
                    skipFully(in, skipBytes);
                }

                approxProcessed += TAR_BLOCK + size;
                if (cb != null) {
                    int pct = (int) Math.min(99L, (approxProcessed * 100L) / fileLen);
                    cb.onProgress(pct, outFile.getName());
                }
            }
        }
        if (cb != null) cb.onProgress(100, destDir.getName());
        notifyExtracted(ctx, destDir, parent, extractedPaths);
        return destDir;
    }

    private static File extractGzipSingle(Context ctx, String gzPath,
                                          AtomicBoolean cancelled, ProgressCallback cb) throws IOException {
        File gz = new File(gzPath);
        File parent = gz.getParentFile();
        String outName = stripExtension(gz.getName(), ".gz");
        File outFile = new File(parent, outName);
        if (outFile.exists()) {
            outFile = new File(parent, "extracted_" + outName);
        }
        byte[] buf = new byte[BUF_SIZE];
        try (GZIPInputStream in = new GZIPInputStream(new BufferedInputStream(new FileInputStream(gz), BUF_SIZE));
             BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), BUF_SIZE)) {
            int len;
            while ((len = in.read(buf)) > 0) {
                if (cancelled != null && cancelled.get()) break;
                out.write(buf, 0, len);
            }
        }
        if (cb != null) cb.onProgress(100, outFile.getName());
        List<String> paths = Collections.singletonList(outFile.getAbsolutePath());
        notifyExtracted(ctx, outFile, parent, paths);
        return outFile;
    }

    public static File extractSingleEntry(String archivePath, String entryName, File destFile) throws IOException {
        if (archivePath == null || entryName == null || destFile == null) {
            throw new IOException("Invalid arguments");
        }
        File parent = destFile.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (ZipFile zf = new ZipFile(new File(archivePath))) {
            ZipEntry ze = zf.getEntry(entryName);
            if (ze == null) throw new IOException("Entry not found: " + entryName);
            try (InputStream in = zf.getInputStream(ze);
                 FileOutputStream out = new FileOutputStream(destFile)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }
        }
        return destFile;
    }

    public static File compress(Context ctx, List<String> srcPaths, File destZip,
                                AtomicBoolean cancelled, ProgressCallback cb) throws IOException {
        List<File> allFiles = new ArrayList<>();
        List<String> relNames = new ArrayList<>();
        for (String p : srcPaths) {
            File f = new File(p);
            if (!f.exists()) continue;
            collectFiles(f, f.getName(), allFiles, relNames);
        }
        int total = Math.max(1, allFiles.size());
        byte[] buf = new byte[BUF_SIZE];

        try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(destZip), BUF_SIZE))) {
            for (int i = 0; i < allFiles.size(); i++) {
                if (cancelled != null && cancelled.get()) {
                    destZip.delete();
                    return null;
                }
                File f = allFiles.get(i);
                String entryName = relNames.get(i);
                if (f.isDirectory()) {
                    zos.putNextEntry(new ZipEntry(entryName.endsWith("/") ? entryName : entryName + "/"));
                    zos.closeEntry();
                } else {
                    zos.putNextEntry(new ZipEntry(entryName));
                    try (BufferedInputStream in = new BufferedInputStream(new FileInputStream(f), BUF_SIZE)) {
                        int len;
                        while ((len = in.read(buf)) > 0) {
                            if (cancelled != null && cancelled.get()) break;
                            zos.write(buf, 0, len);
                        }
                    }
                    zos.closeEntry();
                }
                if (cb != null) {
                    int pct = ((i + 1) * 100) / total;
                    cb.onProgress(pct, f.getName());
                }
            }
        }

        FileIndexDb.get(ctx).upsertFileAsync(destZip);
        if (destZip.getParent() != null) FolderSizeCache.invalidatePath(destZip.getParent());
        MediaScannerConnection.scanFile(ctx.getApplicationContext(),
                new String[]{destZip.getAbsolutePath()}, null, null);
        return destZip;
    }

    private static void notifyExtracted(Context ctx, File dest, File parent, List<String> extractedPaths) {
        FileIndexDb.get(ctx).upsertFileAsync(dest);
        if (parent != null) FolderSizeCache.invalidatePath(parent.getAbsolutePath());
        if (!extractedPaths.isEmpty()) {
            MediaScannerConnection.scanFile(ctx.getApplicationContext(),
                    extractedPaths.toArray(new String[0]), null, null);
        }
    }

    private static void sortEntries(List<ZipEntryItem> list) {
        Collections.sort(list, (a, b) -> {
            if (a.isDirectory != b.isDirectory) return a.isDirectory ? -1 : 1;
            return a.entryName.compareToIgnoreCase(b.entryName);
        });
    }

    private static int readFully(InputStream in, byte[] buf, int len) throws IOException {
        int total = 0;
        while (total < len) {
            int n = in.read(buf, total, len - total);
            if (n < 0) break;
            total += n;
        }
        return total;
    }

    private static void skipFully(InputStream in, long bytes) throws IOException {
        long rem = bytes;
        byte[] discard = new byte[4096];
        while (rem > 0L) {
            long skipped = in.skip(rem);
            if (skipped > 0L) {
                rem -= skipped;
            } else {
                int r = in.read(discard, 0, (int) Math.min(discard.length, rem));
                if (r < 0) break;
                rem -= r;
            }
        }
    }

    private static boolean isAllZero(byte[] block) {
        for (byte b : block) {
            if (b != 0) return false;
        }
        return true;
    }

    private static String readTarName(byte[] header) {
        String name = readNullTerminated(header, 0, 100);
        String prefix = readNullTerminated(header, 345, 155);
        return prefix.isEmpty() ? name : (prefix + "/" + name);
    }

    private static String readNullTerminated(byte[] buf, int off, int maxLen) {
        int end = off;
        int limit = off + maxLen;
        while (end < limit && buf[end] != 0) end++;
        return new String(buf, off, end - off, StandardCharsets.UTF_8).trim();
    }

    private static long parseOctal(byte[] buf, int off, int len) {
        long val = 0L;
        int end = off + len;
        for (int i = off; i < end; i++) {
            byte b = buf[i];
            if (b == 0 || b == ' ') {
                if (val > 0L) break;
                continue;
            }
            if (b >= '0' && b <= '7') {
                val = (val << 3) + (b - '0');
            }
        }
        return val;
    }

    private static String stripExtension(String name, String ext) {
        if (name.toLowerCase(Locale.US).endsWith(ext) && name.length() > ext.length()) {
            return name.substring(0, name.length() - ext.length());
        }
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static void collectFiles(File file, String basePath, List<File> outFiles, List<String> outNames) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null || children.length == 0) {
                outFiles.add(file);
                outNames.add(basePath + "/");
            } else {
                for (File c : children) {
                    collectFiles(c, basePath + "/" + c.getName(), outFiles, outNames);
                }
            }
        } else {
            outFiles.add(file);
            outNames.add(basePath);
        }
    }

    private static File uniqueDir(File parent, String baseName) {
        File candidate = new File(parent, baseName);
        int idx = 1;
        while (candidate.exists()) {
            candidate = new File(parent, baseName + " (" + idx + ")");
            idx++;
        }
        return candidate;
    }
}
