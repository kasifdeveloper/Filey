package com.filey.manager.engine;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public final class FileClipboard {
    public static final int MODE_NONE = 0;
    public static final int MODE_COPY = 1;
    public static final int MODE_MOVE = 2;

    private static final List<String> paths = new ArrayList<>();
    private static int mode = MODE_NONE;

    private FileClipboard() {}

    public static synchronized void set(Collection<String> selectedPaths, int opMode) {
        paths.clear();
        paths.addAll(selectedPaths);
        mode = paths.isEmpty() ? MODE_NONE : opMode;
    }

    public static synchronized boolean hasItems() {
        return mode != MODE_NONE && !paths.isEmpty();
    }

    public static synchronized int getMode() {
        return mode;
    }

    public static synchronized List<String> getPaths() {
        return new ArrayList<>(paths);
    }

    public static synchronized void clear() {
        paths.clear();
        mode = MODE_NONE;
    }
}
