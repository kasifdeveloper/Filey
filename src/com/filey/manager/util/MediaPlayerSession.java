package com.filey.manager.util;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * In-memory media playlist session (for Next/Prev navigation across folders & categories
 * without hitting Android's 1MB Intent Binder limit) + lightweight playback resume store.
 */
public final class MediaPlayerSession {
    private static final String PREFS_RESUME = "filey_media_resume_v1";
    private static final int MAX_RESUME_ENTRIES = 160;
    private static final int MIN_DURATION_FOR_RESUME_MS = 30_000;
    private static final int MIN_POS_FOR_RESUME_MS = 3_000;
    private static final int NEAR_END_MARGIN_MS = 5_000;

    private static ArrayList<String> activePaths = new ArrayList<>();
    private static int activeIndex = 0;
    private static boolean activeIsAudio = false;

    private MediaPlayerSession() {}

    public static synchronized void set(List<String> paths, int index, boolean isAudio) {
        activePaths = paths != null ? new ArrayList<>(paths) : new ArrayList<>();
        activeIndex = Math.max(0, Math.min(index, Math.max(0, activePaths.size() - 1)));
        activeIsAudio = isAudio;
    }

    public static synchronized ArrayList<String> getPlaylistFor(String path, boolean isAudio) {
        if (path != null && activeIsAudio == isAudio && activePaths != null && activePaths.contains(path)) {
            return new ArrayList<>(activePaths);
        }
        ArrayList<String> single = new ArrayList<>(1);
        if (path != null) single.add(path);
        return single;
    }

    public static synchronized int getIndexFor(ArrayList<String> playlist, String path) {
        if (playlist == null || path == null) return 0;
        int idx = playlist.indexOf(path);
        return idx >= 0 ? idx : 0;
    }

    public static void saveResumePosition(Context ctx, String path, int posMs, int durMs) {
        if (ctx == null || path == null || path.isEmpty()) return;
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS_RESUME, Context.MODE_PRIVATE);
            String key = Integer.toHexString(path.hashCode()) + "_" + path.length();
            if (durMs < MIN_DURATION_FOR_RESUME_MS || posMs < MIN_POS_FOR_RESUME_MS || posMs >= durMs - NEAR_END_MARGIN_MS) {
                if (sp.contains(key)) sp.edit().remove(key).apply();
                return;
            }
            Map<String, ?> all = sp.getAll();
            SharedPreferences.Editor ed = sp.edit();
            if (all.size() >= MAX_RESUME_ENTRIES && !all.containsKey(key)) {
                int removed = 0;
                for (String k : all.keySet()) {
                    ed.remove(k);
                    if (++removed >= 24) break;
                }
            }
            ed.putInt(key, posMs).putString("__last_video_path__", path).putInt("__last_video_pos__", posMs).putInt("__last_video_dur__", durMs).apply();
        } catch (Throwable ignored) {}
    }

    public static int getResumePosition(Context ctx, String path, int durMs) {
        if (ctx == null || path == null || path.isEmpty() || durMs < MIN_DURATION_FOR_RESUME_MS) return 0;
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS_RESUME, Context.MODE_PRIVATE);
            String key = Integer.toHexString(path.hashCode()) + "_" + path.length();
            int pos = sp.getInt(key, 0);
            if (pos >= MIN_POS_FOR_RESUME_MS && pos < durMs - NEAR_END_MARGIN_MS) {
                return pos;
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    public static void clearResumePosition(Context ctx, String path) {
        if (ctx == null || path == null || path.isEmpty()) return;
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS_RESUME, Context.MODE_PRIVATE);
            String key = Integer.toHexString(path.hashCode()) + "_" + path.length();
            if (sp.contains(key)) sp.edit().remove(key).apply();
        } catch (Throwable ignored) {}
    }

    public static synchronized String getActivePath() {
        if (activePaths != null && activeIndex >= 0 && activeIndex < activePaths.size()) {
            return activePaths.get(activeIndex);
        }
        return null;
    }

    public static synchronized boolean isActiveAudio() {
        return activeIsAudio && activePaths != null && !activePaths.isEmpty();
    }

    public static String getLastPlayedVideoPath(Context ctx) {
        if (ctx == null) return null;
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS_RESUME, Context.MODE_PRIVATE);
            return sp.getString("__last_video_path__", null);
        } catch (Throwable ignored) { return null; }
    }

    public static int getLastPlayedVideoPos(Context ctx) {
        if (ctx == null) return 0;
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS_RESUME, Context.MODE_PRIVATE);
            return sp.getInt("__last_video_pos__", 0);
        } catch (Throwable ignored) { return 0; }
    }

    public static int getLastPlayedVideoDur(Context ctx) {
        if (ctx == null) return 0;
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS_RESUME, Context.MODE_PRIVATE);
            return sp.getInt("__last_video_dur__", 0);
        } catch (Throwable ignored) { return 0; }
    }
}
