package com.filey.manager.model;

public class ZipEntryItem {
    public final String entryName;
    public final String displayName;
    public final long size;
    public final long compressedSize;
    public final long time;
    public final boolean isDirectory;

    public ZipEntryItem(String entryName, long size, long compressedSize, long time, boolean isDirectory) {
        this.entryName = entryName;
        String clean = entryName.endsWith("/") ? entryName.substring(0, entryName.length() - 1) : entryName;
        int slash = clean.lastIndexOf('/');
        this.displayName = slash >= 0 ? clean.substring(slash + 1) : clean;
        this.size = Math.max(0L, size);
        this.compressedSize = Math.max(0L, compressedSize);
        this.time = time;
        this.isDirectory = isDirectory;
    }
}
