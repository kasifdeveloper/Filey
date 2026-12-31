package com.filey.manager.data;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class AppPrefs {
    public static final int THEME_SYSTEM = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_DARK = 2;

    public static final int VIEW_LIST = 0;
    public static final int VIEW_GRID = 1;
    public static final int VIEW_COMPACT = 2;

    public static final int TEXT_SMALL = 0;
    public static final int TEXT_DEFAULT = 1;
    public static final int TEXT_LARGE = 2;

    public static final int CONFLICT_KEEP_BOTH = 0;
    public static final int CONFLICT_REPLACE = 1;

    private static final String PREFS = "filey_app_prefs";
    private static final String KEY_SHOW_HIDDEN = "show_hidden_files";
    private static final String KEY_SHOW_FOLDER_SIZES = "show_folder_sizes";
    private static final String KEY_SHOW_EXTENSIONS = "show_file_extensions";
    private static final String KEY_THEME_MODE = "theme_mode";
    private static final String KEY_ACCENT_INDEX = "accent_index";
    private static final String KEY_WALLPAPER_THEME = "wallpaper_theme_enabled";
    private static final String KEY_DEFAULT_GRID = "default_grid_view";
    private static final String KEY_DEFAULT_VIEW_MODE = "default_view_mode";
    private static final String KEY_TEXT_SCALE = "text_scale";
    private static final String KEY_VAULT_TIMEOUT_MIN = "vault_timeout_min";
    private static final String KEY_CONFLICT_RULE = "conflict_rule";
    private static final String KEY_RECENT_FOLDERS = "recent_folders";
    private static final String KEY_PINNED_FOLDERS = "pinned_folders";
    private static final String KEY_RECENT_SEARCHES = "recent_searches";
    private static final String KEY_LAST_DEST = "last_move_dest";

    private static final String SEP = "\u001F";

    private AppPrefs() {}

    private static SharedPreferences sp(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean showHiddenFiles(Context ctx) {
        return sp(ctx).getBoolean(KEY_SHOW_HIDDEN, false);
    }

    public static void setShowHiddenFiles(Context ctx, boolean show) {
        sp(ctx).edit().putBoolean(KEY_SHOW_HIDDEN, show).apply();
    }

    public static boolean showFolderSizes(Context ctx) {
        return sp(ctx).getBoolean(KEY_SHOW_FOLDER_SIZES, true);
    }

    public static void setShowFolderSizes(Context ctx, boolean show) {
        sp(ctx).edit().putBoolean(KEY_SHOW_FOLDER_SIZES, show).apply();
    }

    public static boolean showFileExtensions(Context ctx) {
        return sp(ctx).getBoolean(KEY_SHOW_EXTENSIONS, true);
    }

    public static void setShowFileExtensions(Context ctx, boolean show) {
        sp(ctx).edit().putBoolean(KEY_SHOW_EXTENSIONS, show).apply();
    }

    public static int getThemeMode(Context ctx) {
        return sp(ctx).getInt(KEY_THEME_MODE, THEME_SYSTEM);
    }

    public static void setThemeMode(Context ctx, int mode) {
        sp(ctx).edit().putInt(KEY_THEME_MODE, mode).apply();
        com.filey.manager.util.ThemeHelper.syncApplicationNightMode(ctx);
    }

    public static int getAccentIndex(Context ctx) {
        return sp(ctx).getInt(KEY_ACCENT_INDEX, 0);
    }

    public static void setAccentIndex(Context ctx, int index) {
        sp(ctx).edit().putInt(KEY_ACCENT_INDEX, index).apply();
    }

    public static boolean isWallpaperThemeEnabled(Context ctx) {
        return sp(ctx).getBoolean(KEY_WALLPAPER_THEME, false);
    }

    public static void setWallpaperThemeEnabled(Context ctx, boolean enabled) {
        sp(ctx).edit().putBoolean(KEY_WALLPAPER_THEME, enabled).apply();
    }

    public static int getDefaultViewMode(Context ctx) {
        return sp(ctx).getInt(KEY_DEFAULT_VIEW_MODE,
                sp(ctx).getBoolean(KEY_DEFAULT_GRID, false) ? VIEW_GRID : VIEW_LIST);
    }

    public static void setDefaultViewMode(Context ctx, int mode) {
        sp(ctx).edit()
                .putInt(KEY_DEFAULT_VIEW_MODE, mode)
                .putBoolean(KEY_DEFAULT_GRID, mode == VIEW_GRID)
                .apply();
    }

    public static boolean isDefaultGridView(Context ctx) {
        return getDefaultViewMode(ctx) == VIEW_GRID;
    }

    public static void setDefaultGridView(Context ctx, boolean grid) {
        setDefaultViewMode(ctx, grid ? VIEW_GRID : VIEW_LIST);
    }

    public static int getTextScaleIndex(Context ctx) {
        return sp(ctx).getInt(KEY_TEXT_SCALE, TEXT_DEFAULT);
    }

    public static void setTextScaleIndex(Context ctx, int index) {
        sp(ctx).edit().putInt(KEY_TEXT_SCALE, index).apply();
    }

    public static float getFontScaleMultiplier(Context ctx) {
        int idx = getTextScaleIndex(ctx);
        if (idx == TEXT_SMALL) return 0.92f;
        if (idx == TEXT_LARGE) return 1.10f;
        return 1.0f;
    }

    public static int getVaultTimeoutMinutes(Context ctx) {
        return sp(ctx).getInt(KEY_VAULT_TIMEOUT_MIN, 5);
    }

    public static void setVaultTimeoutMinutes(Context ctx, int minutes) {
        sp(ctx).edit().putInt(KEY_VAULT_TIMEOUT_MIN, minutes).apply();
    }

    public static int getConflictRule(Context ctx) {
        return sp(ctx).getInt(KEY_CONFLICT_RULE, CONFLICT_KEEP_BOTH);
    }

    public static void setConflictRule(Context ctx, int rule) {
        sp(ctx).edit().putInt(KEY_CONFLICT_RULE, rule).apply();
    }

    public static String getLastDestination(Context ctx) {
        return sp(ctx).getString(KEY_LAST_DEST, null);
    }

    public static void setLastDestination(Context ctx, String path) {
        sp(ctx).edit().putString(KEY_LAST_DEST, path).apply();
    }

    public static List<String> getRecentFolders(Context ctx) {
        return readList(ctx, KEY_RECENT_FOLDERS);
    }

    public static void pushRecentFolder(Context ctx, String path) {
        if (path == null || path.isEmpty()) return;
        List<String> list = readList(ctx, KEY_RECENT_FOLDERS);
        list.remove(path);
        list.add(0, path);
        if (list.size() > 6) list = list.subList(0, 6);
        writeList(ctx, KEY_RECENT_FOLDERS, list);
    }

    public static List<String> getPinnedFolders(Context ctx) {
        return readList(ctx, KEY_PINNED_FOLDERS);
    }

    public static void togglePinnedFolder(Context ctx, String path) {
        if (path == null || path.isEmpty()) return;
        List<String> list = readList(ctx, KEY_PINNED_FOLDERS);
        if (list.contains(path)) {
            list.remove(path);
        } else {
            list.add(0, path);
        }
        writeList(ctx, KEY_PINNED_FOLDERS, list);
    }

    public static List<String> getRecentSearches(Context ctx) {
        return readList(ctx, KEY_RECENT_SEARCHES);
    }

    public static void pushRecentSearch(Context ctx, String query) {
        if (query == null) return;
        String q = query.trim();
        if (q.isEmpty()) return;
        List<String> list = readList(ctx, KEY_RECENT_SEARCHES);
        list.remove(q);
        list.add(0, q);
        if (list.size() > 8) list = list.subList(0, 8);
        writeList(ctx, KEY_RECENT_SEARCHES, list);
    }

    public static void removeRecentSearch(Context ctx, String query) {
        if (query == null) return;
        List<String> list = readList(ctx, KEY_RECENT_SEARCHES);
        list.remove(query);
        writeList(ctx, KEY_RECENT_SEARCHES, list);
    }

    public static void clearRecentSearches(Context ctx) {
        sp(ctx).edit().remove(KEY_RECENT_SEARCHES).apply();
    }

    public static List<String> getCachedCategoryTabs(Context ctx, String category) {
        if (ctx == null || category == null || category.isEmpty()) return new ArrayList<>();
        return readList(ctx, "cat_tabs_" + category);
    }

    public static void setCachedCategoryTabs(Context ctx, String category, List<String> tabs) {
        if (ctx == null || category == null || category.isEmpty() || tabs == null || tabs.isEmpty()) return;
        writeList(ctx, "cat_tabs_" + category, tabs);
    }

    private static List<String> readList(Context ctx, String key) {
        String raw = sp(ctx).getString(key, "");
        if (raw == null || raw.isEmpty()) return new ArrayList<>();
        return new ArrayList<>(Arrays.asList(raw.split(SEP)));
    }

    private static void writeList(Context ctx, String key, List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(SEP);
            sb.append(items.get(i));
        }
        sp(ctx).edit().putString(key, sb.toString()).apply();
    }

    public static boolean isSafeFolderHidden(Context ctx) {
        return sp(ctx).getBoolean("safe_folder_hidden", false);
    }

    public static void setSafeFolderHidden(Context ctx, boolean hidden) {
        sp(ctx).edit().putBoolean("safe_folder_hidden", hidden).apply();
    }

    private static final String KEY_PDF_HORIZONTAL = "pdf_horizontal_mode";

    public static boolean isPdfHorizontalMode(Context ctx) {
        return sp(ctx).getBoolean(KEY_PDF_HORIZONTAL, false);
    }

    public static void setPdfHorizontalMode(Context ctx, boolean horizontal) {
        sp(ctx).edit().putBoolean(KEY_PDF_HORIZONTAL, horizontal).apply();
    }

    public static boolean isVaultBiometricEnabled(Context ctx) {
        return sp(ctx).getBoolean("vault_bio_enabled", true);
    }

    public static void setVaultBiometricEnabled(Context ctx, boolean enabled) {
        sp(ctx).edit().putBoolean("vault_bio_enabled", enabled).apply();
    }

    public static boolean isVaultBiometricAutoPrompt(Context ctx) {
        return sp(ctx).getBoolean("vault_bio_auto", false);
    }

    public static void setVaultBiometricAutoPrompt(Context ctx, boolean auto) {
        sp(ctx).edit().putBoolean("vault_bio_auto", auto).apply();
    }

    public static boolean isVaultPrivacyShieldEnabled(Context ctx) {
        return sp(ctx).getBoolean("vault_privacy_shield", true);
    }

    public static void setVaultPrivacyShieldEnabled(Context ctx, boolean enabled) {
        sp(ctx).edit().putBoolean("vault_privacy_shield", enabled).apply();
    }

    public static boolean isVaultListMode(Context ctx) {
        return sp(ctx).getBoolean("vault_list_mode", false);
    }

    public static void setVaultListMode(Context ctx, boolean listMode) {
        sp(ctx).edit().putBoolean("vault_list_mode", listMode).apply();
    }

    public static int getVaultSortMode(Context ctx) {
        return sp(ctx).getInt("vault_sort_mode", 0);
    }

    public static void setVaultSortMode(Context ctx, int sortMode) {
        sp(ctx).edit().putInt("vault_sort_mode", sortMode).apply();
    }


    private static final String KEY_AUTO_CHECK_UPDATES = "auto_check_updates";
    private static final String KEY_BETA_UPDATES = "beta_updates_enabled";
    private static final String KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms";
    private static final String KEY_SKIPPED_UPDATE_VER = "skipped_update_version";

    public static boolean isAutoCheckUpdatesEnabled(Context ctx) {
        return sp(ctx).getBoolean(KEY_AUTO_CHECK_UPDATES, true);
    }

    public static void setAutoCheckUpdatesEnabled(Context ctx, boolean enabled) {
        sp(ctx).edit().putBoolean(KEY_AUTO_CHECK_UPDATES, enabled).apply();
    }

    public static boolean isBetaUpdatesEnabled(Context ctx) {
        return sp(ctx).getBoolean(KEY_BETA_UPDATES, false);
    }

    public static void setBetaUpdatesEnabled(Context ctx, boolean enabled) {
        sp(ctx).edit().putBoolean(KEY_BETA_UPDATES, enabled).apply();
    }

    public static long getLastUpdateCheckMs(Context ctx) {
        return sp(ctx).getLong(KEY_LAST_UPDATE_CHECK_MS, 0L);
    }

    public static void setLastUpdateCheckMs(Context ctx, long timeMs) {
        sp(ctx).edit().putLong(KEY_LAST_UPDATE_CHECK_MS, timeMs).apply();
    }

    public static String getSkippedUpdateVersion(Context ctx) {
        return sp(ctx).getString(KEY_SKIPPED_UPDATE_VER, "");
    }

    public static void setSkippedUpdateVersion(Context ctx, String versionTag) {
        sp(ctx).edit().putString(KEY_SKIPPED_UPDATE_VER, versionTag == null ? "" : versionTag).apply();
    }

}
