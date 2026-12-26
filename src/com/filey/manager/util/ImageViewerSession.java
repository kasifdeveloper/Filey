package com.filey.manager.util;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Lightweight in-memory session holder for ImageViewerActivity so opening a photo
 * from a category with thousands of images never overflows Android's 1MB Binder IPC limit.
 */
public final class ImageViewerSession {
    private static final AtomicLong SEQ = new AtomicLong(1L);
    private static long activeSessionId = 0L;
    private static ArrayList<String> activePaths;
    private static int activeIndex = 0;

    private ImageViewerSession() {}

    public static synchronized long set(List<String> paths, int index) {
        long id = SEQ.incrementAndGet();
        activeSessionId = id;
        activePaths = paths != null ? new ArrayList<>(paths) : new ArrayList<>();
        activeIndex = Math.max(0, Math.min(index, Math.max(0, activePaths.size() - 1)));
        return id;
    }

    public static synchronized ArrayList<String> getPaths(long sessionId) {
        if (sessionId != 0L && sessionId == activeSessionId && activePaths != null) {
            return new ArrayList<>(activePaths);
        }
        return null;
    }

    public static synchronized int getIndex(long sessionId, int fallback) {
        if (sessionId != 0L && sessionId == activeSessionId) {
            return activeIndex;
        }
        return fallback;
    }
}
