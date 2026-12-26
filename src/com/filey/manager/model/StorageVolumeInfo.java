package com.filey.manager.model;

public class StorageVolumeInfo {
    public final String name;
    public final String rootPath;
    public final long totalBytes;
    public final long freeBytes;
    public final long usedBytes;
    public final boolean isRemovable;

    public StorageVolumeInfo(String name, String rootPath, long totalBytes, long freeBytes, boolean isRemovable) {
        this.name = name;
        this.rootPath = rootPath;
        this.totalBytes = totalBytes;
        this.freeBytes = freeBytes;
        this.usedBytes = Math.max(0L, totalBytes - freeBytes);
        this.isRemovable = isRemovable;
    }

    public long getUsedBytes() {
        return Math.max(0L, totalBytes - freeBytes);
    }

    public int getUsedPercent() {
        if (totalBytes <= 0L) return 0;
        return (int) Math.min(100L, Math.max(0L, (getUsedBytes() * 100L) / totalBytes));
    }
}
