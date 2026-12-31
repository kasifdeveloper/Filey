package com.filey.manager.ui;



import android.view.ViewGroup;
import java.io.File;
import android.app.Activity;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.data.FavoritesStore;
import com.filey.manager.engine.StorageEngine;
import com.filey.manager.engine.ThumbnailLoader;
import com.filey.manager.model.FileItem;
import com.filey.manager.ui.view.MiniEqualizerView;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FileRouter;
import com.filey.manager.util.FileyThemeEngine;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MediaPlayerSession;
import com.filey.manager.util.ThemeHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Exact 1:1 HTML Category Hero & Rich Media Gallery Builder.
 * Phase 3: Screen 06 (Downloads), Screen 29 (Documents), Screen 30 (Starred).
 * Phase 4: Screen 07 (Images Bento Collage), Screen 08 (Videos Continue Watching + 2-Col Grid),
 *          Screen 09 (Audio Play All / Shuffle + Grouped Card + Active Track Equalizer).
 */
public final class CategoryHeroBuilder {

    public interface OnRefreshNeeded {
        void onRefresh();
    }

    public interface MediaActionCallback {
        void onSelectItems(List<FileItem> groupItems);
        void onOpenItemMenu(FileItem item, View anchor);
    }

    private static final Map<String, String> DURATION_CACHE = new ConcurrentHashMap<>();
    private static final ExecutorService META_IO = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private CategoryHeroBuilder() {}

    public static void bind(Activity activity, View root, String category,
                            List<FileItem> items, OnRefreshNeeded onRefresh) {
        bind(activity, root, category, items, false, false, onRefresh, null);
    }

    public static void bind(Activity activity, View root, String category,
                            List<FileItem> items, boolean selectionMode, boolean searchActive,
                            OnRefreshNeeded onRefresh, MediaActionCallback mediaCb) {
        bind(activity, root, category, items, selectionMode, searchActive, onRefresh, mediaCb, false, null);
    }

    private static Typeface sExoBold;
    private static Typeface sExoSemi;

    private static Typeface getExoBold(Activity ctx) {
        if (sExoBold == null) {
            sExoBold = Typeface.create(ctx.getResources().getFont(R.font.exo2), Typeface.BOLD);
        }
        return sExoBold;
    }

    private static Typeface getExoSemi(Activity ctx) {
        if (sExoSemi == null) {
            sExoSemi = Typeface.create(ctx.getResources().getFont(R.font.exo2_semibold), Typeface.NORMAL);
        }
        return sExoSemi;
    }

    private static final class GalleryHostState {
        final LinearLayout headerSlot;
        final MediaGalleryAdapter adapter;
        String lastCategory;
        int lastItemCount = -1;
        long lastBoundaryHash = 0L;

        GalleryHostState(LinearLayout headerSlot, MediaGalleryAdapter adapter) {
            this.headerSlot = headerSlot;
            this.adapter = adapter;
        }
    }

    private static GalleryHostState ensureGalleryHost(Activity activity, ListView lvGallery) {
        if (lvGallery == null) return null;
        Object tag = lvGallery.getTag(R.id.media_gallery_state_tag);
        if (tag instanceof GalleryHostState) {
            return (GalleryHostState) tag;
        }
        LinearLayout headerSlot = new LinearLayout(activity);
        headerSlot.setId(R.id.media_gallery_header_slot);
        headerSlot.setOrientation(LinearLayout.VERTICAL);
        headerSlot.setLayoutParams(new AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        lvGallery.addHeaderView(headerSlot, null, false);

        MediaGalleryAdapter adapter = new MediaGalleryAdapter(activity);
        lvGallery.setAdapter(adapter);
        final AbsListView.OnScrollListener flingDelegate = ThumbnailLoader.createScrollFlingListener();
        lvGallery.setOnScrollListener(new AbsListView.OnScrollListener() {
            private boolean wasFlinging = false;
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {
                flingDelegate.onScrollStateChanged(view, scrollState);
                if (scrollState == SCROLL_STATE_FLING) {
                    wasFlinging = true;
                } else if (scrollState == SCROLL_STATE_IDLE && wasFlinging) {
                    wasFlinging = false;
                    adapter.probeVisibleVideoDurations(lvGallery);
                }
            }
            @Override
            public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                flingDelegate.onScroll(view, firstVisibleItem, visibleItemCount, totalItemCount);
            }
        });

        GalleryHostState state = new GalleryHostState(headerSlot, adapter);
        lvGallery.setTag(R.id.media_gallery_state_tag, state);
        return state;
    }

    private static long computeBoundaryHash(List<FileItem> items) {
        if (items == null || items.isEmpty()) return 0L;
        FileItem first = items.get(0);
        FileItem last = items.get(items.size() - 1);
        long h = items.size() * 31L;
        if (first != null && first.path != null) h = h * 31L + first.path.hashCode();
        if (last != null && last.path != null) h = h * 31L + last.path.hashCode();
        return h;
    }

    public static void resetGalleryHostState(View root) {
        if (root == null) return;
        View rawGallery = root.findViewById(R.id.sv_media_gallery);
        if (rawGallery instanceof ListView) {
            Object tag = rawGallery.getTag(R.id.media_gallery_state_tag);
            if (tag instanceof GalleryHostState) {
                GalleryHostState st = (GalleryHostState) tag;
                st.lastCategory = null;
                st.lastItemCount = -1;
                st.lastBoundaryHash = 0L;
            }
        }
    }

    public static void bind(Activity activity, View root, String category,
                            List<FileItem> items, boolean selectionMode, boolean searchActive,
                            OnRefreshNeeded onRefresh, MediaActionCallback mediaCb,
                            boolean gridMode, LinearLayout listHeaderHost) {
        bind(activity, root, category, items, selectionMode, searchActive, onRefresh, mediaCb, gridMode, listHeaderHost, null);
    }

    public static void bind(Activity activity, View root, String category,
                            List<FileItem> items, boolean selectionMode, boolean searchActive,
                            OnRefreshNeeded onRefresh, MediaActionCallback mediaCb,
                            boolean gridMode, LinearLayout listHeaderHost,
                            java.util.Set<String> selectedPaths) {
        if (activity == null || root == null) return;
        LinearLayout container = root.findViewById(R.id.category_hero_container);
        View rawGallery = root.findViewById(R.id.sv_media_gallery);
        ListView lvGallery = (rawGallery instanceof ListView) ? (ListView) rawGallery : null;
        View lvFiles = root.findViewById(R.id.lv_files);
        View gvFiles = root.findViewById(R.id.gv_files);
        TextView tvSub = root.findViewById(R.id.tv_folder_subtitle);
        if (container == null) return;

        container.removeAllViews();

        // Default: hide custom media gallery unless Phase 4 media category claims it
        boolean useCustomGallery = false;

        if (category == null || items == null) {
            container.setVisibility(View.GONE);
            if (lvGallery != null) {
                lvGallery.setVisibility(View.GONE);
                Object tag = lvGallery.getTag(R.id.media_gallery_state_tag);
                if (tag instanceof GalleryHostState) {
                    ((GalleryHostState) tag).adapter.clear();
                }
            }
            syncHeaderPlacement(activity, root, null, false, gridMode, listHeaderHost);
            return;
        }

        // Update editorial subtitle (total size or Starred subtitle)
        if (tvSub != null) {
            if (FolderActivity.CAT_FAVORITES.equals(category)) {
                tvSub.setText("");
                tvSub.setVisibility(View.GONE);
            } else {
                long total = 0L;
                for (FileItem it : items) {
                    if (it != null && !it.isDirectory && it.size > 0) total += it.size;
                }
                if (total > 0L) {
                    tvSub.setText(FormatUtils.formatSize(total));
                    tvSub.setVisibility(View.VISIBLE);
                }
            }
        }

        Typeface exoBold = getExoBold(activity);
        Typeface exoSemi = getExoSemi(activity);
        List<GalleryRow> galleryRows = null;

        if (StorageEngine.CAT_DOWNLOADS.equals(category)) {
            buildDownloadsHero(activity, container, exoBold, items);
        } else if (StorageEngine.CAT_DOCUMENTS.equals(category)) {
            buildDocumentsHero(activity, container, exoBold, items);
        } else if (FolderActivity.CAT_FAVORITES.equals(category)) {
            buildStarredHero(activity, container, exoBold, items, onRefresh);
        } else if (StorageEngine.CAT_IMAGES.equals(category)
                && gridMode && !searchActive && !items.isEmpty() && lvGallery != null) {
            container.setVisibility(View.GONE);
            galleryRows = buildImagesRows(items);
            useCustomGallery = true;
        } else if (StorageEngine.CAT_VIDEOS.equals(category)
                && gridMode && !searchActive && !items.isEmpty() && lvGallery != null) {
            container.setVisibility(View.GONE);
            galleryRows = buildVideosRows(activity, items);
            useCustomGallery = true;
        } else if (StorageEngine.CAT_AUDIO.equals(category)
                && !selectionMode && !searchActive && !items.isEmpty()) {
            buildAudioActionPills(activity, container, exoSemi, items);
            bindAudioMiniPlayer(activity, root, items, selectionMode);
            if (!gridMode && lvGallery != null) {
                galleryRows = buildAudioRows(items);
                useCustomGallery = true;
            }
        } else {
            container.setVisibility(View.GONE);
            View mp = root.findViewById(R.id.audio_mini_player_dock);
            if (mp != null) mp.setVisibility(View.GONE);
        }

        // Place tabs & hero BEFORE lvGallery.setSelection(0) so header height + paddingTop are exact on Frame 0!
        syncHeaderPlacement(activity, root, category, useCustomGallery, gridMode, listHeaderHost);

        if (lvGallery != null) {
            if (useCustomGallery && galleryRows != null) {
                GalleryHostState state = ensureGalleryHost(activity, lvGallery);
                long bHash = computeBoundaryHash(items);
                boolean sameDataset = category.equals(state.lastCategory)
                        && state.lastItemCount == items.size()
                        && state.lastBoundaryHash == bHash;

                int savedPos = 0;
                int savedTop = 0;
                if (sameDataset && lvGallery.getVisibility() == View.VISIBLE) {
                    savedPos = lvGallery.getFirstVisiblePosition();
                    View firstChild = lvGallery.getChildAt(0);
                    savedTop = (firstChild != null) ? (firstChild.getTop() - lvGallery.getPaddingTop()) : 0;
                }

                state.lastCategory = category;
                state.lastItemCount = items.size();
                state.lastBoundaryHash = bHash;
                state.adapter.update(galleryRows, items, mediaCb, selectionMode, selectedPaths);

                lvGallery.setVisibility(View.VISIBLE);
                if (lvFiles != null) lvFiles.setVisibility(View.GONE);
                if (gvFiles != null) gvFiles.setVisibility(View.GONE);
                CategoryFastScroller gfs = root.findViewById(R.id.fast_scroller);
                if (gfs != null) {
                    gfs.setMinItemsToShow(4);
                    gfs.setVisibility(View.VISIBLE);
                    final MediaGalleryAdapter galAd = state.adapter;
                    gfs.attach(lvGallery, pos -> galAd.getFastScrollLabelAt(
                            Math.max(0, pos - lvGallery.getHeaderViewsCount())));
                }

                if (sameDataset) {
                    if (savedPos > 0 || savedTop != 0) {
                        lvGallery.setSelectionFromTop(savedPos, savedTop);
                    }
                } else {
                    lvGallery.setSelection(0);
                }
            } else {
                lvGallery.setVisibility(View.GONE);
            }
        }

    }

    /**
     * Places hsv_folder_tabs (filter chips) and category_hero_container in the exact handoff order
     * inside the active scrollable container (sv_media_gallery ListView header or ListView header),
     * or pinned fallback in Grid/Storage mode.
     * - 06-Downloads & 09-Audio: Hero FIRST -> Filter Chips SECOND
     * - 07-Images, 08-Videos, 29-Documents, 30-Starred: Filter Chips FIRST -> Hero SECOND
     */
    public static void syncHeaderPlacement(Activity activity, View root, String category,
                                           boolean useCustomGallery, boolean gridMode,
                                           LinearLayout listHeaderHost) {
        if (activity == null || root == null) return;
        View tabs = root.findViewById(R.id.hsv_folder_tabs);
        View hero = root.findViewById(R.id.category_hero_container);
        LinearLayout pinnedHost = root.findViewById(R.id.folder_pinned_header_slot);
        View rawGallery = root.findViewById(R.id.sv_media_gallery);
        LinearLayout galleryHeaderHost = null;
        boolean isMediaGridGallery = useCustomGallery
                && (StorageEngine.CAT_IMAGES.equals(category) || StorageEngine.CAT_VIDEOS.equals(category));
        if (rawGallery instanceof ListView) {
            int gPadH = ThemeHelper.dp(activity, 8f);
            // Images & Videos: keep ListView top padding 0 and place full 12dp on tabs so cold-open setSelection(0) never clips/jumps
            int gPadTop = isMediaGridGallery ? 0 : ThemeHelper.dp(activity, 10f);
            if (rawGallery.getPaddingLeft() != gPadH || rawGallery.getPaddingRight() != gPadH || rawGallery.getPaddingTop() != gPadTop) {
                rawGallery.setPadding(gPadH, gPadTop, gPadH, rawGallery.getPaddingBottom());
            }
            GalleryHostState st = ensureGalleryHost(activity, (ListView) rawGallery);
            if (st != null) galleryHeaderHost = st.headerSlot;
        }
        if (galleryHeaderHost == null) {
            galleryHeaderHost = root.findViewById(R.id.media_gallery_header_slot);
        }
        if (tabs == null || hero == null || pinnedHost == null) return;

        LinearLayout targetHost;
        boolean insidePaddedScroll;
        if (useCustomGallery && galleryHeaderHost != null) {
            targetHost = galleryHeaderHost;
            insidePaddedScroll = true;
        } else if (category != null && listHeaderHost != null) {
            // All categories (List AND date-grouped Grid) render inside lvFiles -> keep header/chips unified & scrollable!
            targetHost = listHeaderHost;
            insidePaddedScroll = true;
        } else {
            targetHost = pinnedHost;
            insidePaddedScroll = false;
        }

        int padH = insidePaddedScroll ? 0 : ThemeHelper.dp(activity, 8f);
        boolean isDownloadsCat = StorageEngine.CAT_DOWNLOADS.equals(category);
        int tabsPadTop = (!insidePaddedScroll || isMediaGridGallery || isDownloadsCat)
                ? ThemeHelper.dp(activity, 12f)
                : ThemeHelper.dp(activity, 2f);
        tabs.setPadding(padH, tabsPadTop, padH, ThemeHelper.dp(activity, 8f));
        hero.setPadding(padH, hero.getPaddingTop(), padH, hero.getPaddingBottom());

        boolean heroFirst = StorageEngine.CAT_DOWNLOADS.equals(category)
                || StorageEngine.CAT_AUDIO.equals(category);
        View expectedFirst = heroFirst ? hero : tabs;
        View expectedSecond = heroFirst ? tabs : hero;
        boolean alreadyOrdered = tabs.getParent() == targetHost
                && hero.getParent() == targetHost
                && targetHost.indexOfChild(expectedFirst) < targetHost.indexOfChild(expectedSecond);
        if (!alreadyOrdered) {
            detachFromParent(tabs);
            detachFromParent(hero);

            LinearLayout.LayoutParams tabsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (heroFirst) {
                targetHost.addView(hero, heroLp);
                targetHost.addView(tabs, tabsLp);
            } else {
                targetHost.addView(tabs, tabsLp);
                targetHost.addView(hero, heroLp);
            }
        }
    }


    /** Exact handoff filter chip labels for each category screen (06, 07, 08, 09, 29, 30). */
    public static List<String> buildCategoryChipLabels(String activeCat, List<FileItem> items) {
        List<String> out = new ArrayList<>();
        out.add("All");
        // Never flash hardcoded placeholder chips before real items arrive
        if (items == null || items.isEmpty()) {
            return out;
        }
        if (StorageEngine.CAT_RECENT.equals(activeCat)) {
            for (String cand : new String[]{"Images", "Videos", "Audio", "Docs", "APKs"}) {
                for (FileItem it : items) {
                    if (matchesCategoryChip(activeCat, cand, it)) {
                        out.add(cand);
                        break;
                    }
                }
            }
            return out;
        }
        if (StorageEngine.CAT_DOWNLOADS.equals(activeCat)) {
            for (String cand : new String[]{"Folders", "APK", "ZIP", "PDF"}) {
                for (FileItem it : items) {
                    if (matchesCategoryChip(activeCat, cand, it)) {
                        out.add(cand);
                        break;
                    }
                }
            }
            return out;
        }
        if (StorageEngine.CAT_DOCUMENTS.equals(activeCat)) {
            for (String cand : new String[]{"PDF", "Word", "Sheets", "Text"}) {
                for (FileItem it : items) {
                    if (matchesCategoryChip(activeCat, cand, it)) {
                        out.add(cand);
                        break;
                    }
                }
            }
            return out;
        }
        if (FolderActivity.CAT_FAVORITES.equals(activeCat)) {
            for (String cand : new String[]{"Folders", "Images", "Docs"}) {
                for (FileItem it : items) {
                    if (matchesCategoryChip(activeCat, cand, it)) {
                        out.add(cand);
                        break;
                    }
                }
            }
            return out;
        }
        // Folder-based categories (Images, Videos, Audio): only include presets that actually have items + real folders
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        String[] presets = null;
        if (StorageEngine.CAT_IMAGES.equals(activeCat)) {
            presets = new String[]{"Camera", "Screenshots"};
        } else if (StorageEngine.CAT_VIDEOS.equals(activeCat)) {
            presets = new String[]{"Camera", "Download", "Quick Share"};
        } else if (StorageEngine.CAT_AUDIO.equals(activeCat)) {
            presets = new String[]{"WhatsApp", "Ringtones", "Downloads"};
        }
        if (presets != null) {
            for (String p : presets) {
                for (FileItem it : items) {
                    if (matchesCategoryChip(activeCat, p, it)) {
                        set.add(p);
                        break;
                    }
                }
            }
        }
        if (items != null) {
            java.util.Set<String> extra = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            for (FileItem item : items) {
                if (item == null || item.path == null) continue;
                int lastSlash = item.path.lastIndexOf('/');
                if (lastSlash > 0) {
                    int prevSlash = item.path.lastIndexOf('/', lastSlash - 1);
                    if (prevSlash >= 0 && prevSlash + 1 < lastSlash) {
                        String folder = item.path.substring(prevSlash + 1, lastSlash);
                        boolean dup = false;
                        for (String existing : set) {
                            if (existing.equalsIgnoreCase(folder)) { dup = true; break; }
                        }
                        if (!dup) extra.add(folder);
                    }
                }
            }
            int added = 0;
            for (String f : extra) {
                set.add(f);
                if (++added >= 5) break;
            }
        }
        out.addAll(set);
        return out;
    }

    /** Real working filter matcher for exact handoff category chips. */
    public static boolean matchesCategoryChip(String activeCat, String chipLabel, FileItem item) {
        if (item == null || item.path == null) return false;
        if (chipLabel == null || "All".equals(chipLabel)) return true;
        String nameLow = item.name != null ? item.name.toLowerCase(Locale.ROOT) : "";
        String pathLow = item.path.toLowerCase(Locale.ROOT);

        if (StorageEngine.CAT_RECENT.equals(activeCat)) {
            if ("Images".equals(chipLabel)) return item.isImage();
            if ("Videos".equals(chipLabel)) return item.isVideo();
            if ("Audio".equals(chipLabel)) return item.isAudio();
            if ("APKs".equals(chipLabel)) return nameLow.endsWith(".apk") || nameLow.endsWith(".apks") || nameLow.endsWith(".xapk");
            if ("Docs".equals(chipLabel)) return nameLow.endsWith(".pdf") || nameLow.endsWith(".doc") || nameLow.endsWith(".docx") || nameLow.endsWith(".xls") || nameLow.endsWith(".xlsx") || nameLow.endsWith(".ppt") || nameLow.endsWith(".pptx") || nameLow.endsWith(".txt") || nameLow.endsWith(".csv");
            return true;
        }
        if (StorageEngine.CAT_DOWNLOADS.equals(activeCat)) {
            if (chipLabel.startsWith("Folders")) return item.isDirectory;
            if ("APK".equals(chipLabel)) {
                return nameLow.endsWith(".apk") || nameLow.endsWith(".apks")
                        || nameLow.endsWith(".xapk") || nameLow.endsWith(".aab");
            }
            if ("ZIP".equals(chipLabel)) {
                return nameLow.endsWith(".zip") || nameLow.endsWith(".rar")
                        || nameLow.endsWith(".7z") || nameLow.endsWith(".tar") || nameLow.endsWith(".gz");
            }
            if ("PDF".equals(chipLabel)) return nameLow.endsWith(".pdf");
        } else if (StorageEngine.CAT_DOCUMENTS.equals(activeCat)) {
            if ("PDF".equals(chipLabel)) return nameLow.endsWith(".pdf");
            if ("Word".equals(chipLabel) || "DOCX".equals(chipLabel)) {
                return nameLow.endsWith(".docx") || nameLow.endsWith(".doc")
                        || nameLow.endsWith(".odt") || nameLow.endsWith(".rtf");
            }
            if ("Sheets".equals(chipLabel) || "XLSX".equals(chipLabel)) {
                return nameLow.endsWith(".xlsx") || nameLow.endsWith(".xls")
                        || nameLow.endsWith(".csv") || nameLow.endsWith(".ods");
            }
            if ("Text".equals(chipLabel) || "PPTX".equals(chipLabel)) {
                return nameLow.endsWith(".txt") || nameLow.endsWith(".md")
                        || nameLow.endsWith(".log") || nameLow.endsWith(".json")
                        || nameLow.endsWith(".xml") || nameLow.endsWith(".pptx")
                        || nameLow.endsWith(".ppt") || nameLow.endsWith(".odp");
            }
        } else if (FolderActivity.CAT_FAVORITES.equals(activeCat)) {
            if ("Folders".equals(chipLabel)) return item.isDirectory;
            if ("Images".equals(chipLabel)) {
                return !item.isDirectory && (nameLow.endsWith(".jpg") || nameLow.endsWith(".jpeg")
                        || nameLow.endsWith(".png") || nameLow.endsWith(".webp")
                        || nameLow.endsWith(".gif") || nameLow.endsWith(".heic") || nameLow.endsWith(".bmp"));
            }
            if ("Docs".equals(chipLabel)) {
                return !item.isDirectory && (nameLow.endsWith(".pdf") || nameLow.endsWith(".doc")
                        || nameLow.endsWith(".docx") || nameLow.endsWith(".xls") || nameLow.endsWith(".xlsx")
                        || nameLow.endsWith(".ppt") || nameLow.endsWith(".pptx") || nameLow.endsWith(".txt")
                        || nameLow.endsWith(".csv"));
            }
        }

        // Folder-name / preset folder matching (Images, Videos, Audio)
        File parent = new File(item.path).getParentFile();
        String pName = parent != null ? parent.getName() : "";
        if (chipLabel.equalsIgnoreCase(pName)) return true;
        String chipLow = chipLabel.toLowerCase(Locale.ROOT);
        if ("camera".equals(chipLow)) return pathLow.contains("/camera/") || pathLow.contains("/dcim/");
        if ("screenshots".equals(chipLow)) return pathLow.contains("screenshot");
        if ("download".equals(chipLow) || "downloads".equals(chipLow)) return pathLow.contains("/download");
        if ("quick share".equals(chipLow)) return pathLow.contains("quick share") || pathLow.contains("nearby");
        if ("whatsapp".equals(chipLow)) return pathLow.contains("whatsapp");
        if ("ringtones".equals(chipLow)) return pathLow.contains("ringtone") || pathLow.contains("notification");
        return false;
    }

    private static void detachFromParent(View v) {
        if (v != null && v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
    }

    // ==================== RECYCLED MEDIA GALLERY ENGINE (SCREENS 07, 08, 09) ====================
    private static final int ROW_SECTION_HEADER = 0;
    private static final int ROW_IMAGE_BENTO_HERO = 1;
    private static final int ROW_IMAGE_3 = 2;
    private static final int ROW_VIDEO_HERO = 3;
    private static final int ROW_VIDEO_2 = 4;
    private static final int ROW_AUDIO_ITEM = 5;
    private static final int ROW_TYPE_COUNT = 6;

    private static final class GalleryRow {
        final int type;
        String title;
        List<FileItem> groupItems;
        boolean selectable;
        FileItem item0;
        FileItem item1;
        FileItem item2;
        boolean isFirstInGroup;
        boolean isLastInGroup;
        boolean matchedLastVideo;
        int lastPosMs;
        int lastDurMs;

        GalleryRow(int type) {
            this.type = type;
        }
    }

    /** Hardware-accelerated selective top/bottom corner clipper with zero per-bind allocations. */
    private static final class EdgeRoundOutlineProvider extends ViewOutlineProvider {
        private int topRadiusPx;
        private int bottomRadiusPx;

        void setRadii(int topPx, int bottomPx) {
            this.topRadiusPx = topPx;
            this.bottomRadiusPx = bottomPx;
        }

        boolean matches(int topPx, int bottomPx) {
            return this.topRadiusPx == topPx && this.bottomRadiusPx == bottomPx;
        }

        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w <= 0 || h <= 0) return;
            if (topRadiusPx > 0 && bottomRadiusPx > 0) {
                outline.setRoundRect(0, 0, w, h, topRadiusPx);
            } else if (topRadiusPx > 0) {
                outline.setRoundRect(0, 0, w, h + topRadiusPx, topRadiusPx);
            } else if (bottomRadiusPx > 0) {
                outline.setRoundRect(0, -bottomRadiusPx, w, h, bottomRadiusPx);
            } else {
                outline.setRect(0, 0, w, h);
            }
        }
    }

    // ==================== SCREEN 07: IMAGES — UNLIMITED RECYCLED BENTO COLLAGE ====================
    private static List<GalleryRow> buildImagesRows(List<FileItem> items) {
        List<GalleryRow> rows = new ArrayList<>();
        Map<String, List<FileItem>> groups = groupByDay(items);
        int groupIndex = 0;

        for (Map.Entry<String, List<FileItem>> entry : groups.entrySet()) {
            List<FileItem> dayItems = entry.getValue();
            if (dayItems.isEmpty()) continue;

            GalleryRow hdr = new GalleryRow(ROW_SECTION_HEADER);
            hdr.title = entry.getKey();
            hdr.groupItems = dayItems;
            hdr.selectable = true;
            rows.add(hdr);

            int idx = 0;
            boolean emittedFirst = false;

            if (groupIndex == 0 && dayItems.size() >= 3) {
                GalleryRow bento = new GalleryRow(ROW_IMAGE_BENTO_HERO);
                bento.item0 = dayItems.get(0);
                bento.item1 = dayItems.get(1);
                bento.item2 = dayItems.get(2);
                bento.isFirstInGroup = true;
                bento.isLastInGroup = (dayItems.size() == 3);
                rows.add(bento);
                idx = 3;
                emittedFirst = true;
            }

            while (idx < dayItems.size()) {
                GalleryRow r3 = new GalleryRow(ROW_IMAGE_3);
                r3.item0 = dayItems.get(idx++);
                if (idx < dayItems.size()) r3.item1 = dayItems.get(idx++);
                if (idx < dayItems.size()) r3.item2 = dayItems.get(idx++);
                r3.isFirstInGroup = !emittedFirst;
                r3.isLastInGroup = (idx >= dayItems.size());
                rows.add(r3);
                emittedFirst = true;
            }
            groupIndex++;
        }
        return rows;
    }

    // ==================== SCREEN 08: VIDEOS — CONTINUE WATCHING HERO + RECYCLED 2-COL GRID ====================
    private static List<GalleryRow> buildVideosRows(Activity ctx, List<FileItem> items) {
        List<GalleryRow> rows = new ArrayList<>();
        String lastPath = MediaPlayerSession.getLastPlayedVideoPath(ctx);
        int lastPosMs = MediaPlayerSession.getLastPlayedVideoPos(ctx);
        int lastDurMs = MediaPlayerSession.getLastPlayedVideoDur(ctx);
        FileItem heroItem = items.get(0);
        boolean matchedLast = false;
        if (lastPath != null) {
            for (FileItem it : items) {
                if (it != null && lastPath.equals(it.path)) {
                    heroItem = it;
                    matchedLast = true;
                    break;
                }
            }
        }

        GalleryRow cwHdr = new GalleryRow(ROW_SECTION_HEADER);
        cwHdr.title = "Continue watching";
        cwHdr.selectable = false;
        rows.add(cwHdr);

        GalleryRow hero = new GalleryRow(ROW_VIDEO_HERO);
        hero.item0 = heroItem;
        hero.matchedLastVideo = matchedLast;
        hero.lastPosMs = lastPosMs;
        hero.lastDurMs = lastDurMs;
        rows.add(hero);

        Map<String, List<FileItem>> months = groupByMonth(items);
        for (Map.Entry<String, List<FileItem>> entry : months.entrySet()) {
            List<FileItem> mItems = entry.getValue();
            if (mItems.isEmpty()) continue;

            GalleryRow mh = new GalleryRow(ROW_SECTION_HEADER);
            mh.title = entry.getKey();
            mh.groupItems = mItems;
            mh.selectable = true;
            rows.add(mh);

            int idx = 0;
            while (idx < mItems.size()) {
                GalleryRow r2 = new GalleryRow(ROW_VIDEO_2);
                r2.item0 = mItems.get(idx++);
                if (idx < mItems.size()) r2.item1 = mItems.get(idx++);
                rows.add(r2);
            }
        }
        return rows;
    }

    // ==================== SCREEN 09: AUDIO — RECYCLED GROUPED CARD ROWS ====================
    private static List<GalleryRow> buildAudioRows(List<FileItem> items) {
        List<GalleryRow> rows = new ArrayList<>(items.size());
        int total = 0;
        for (FileItem it : items) {
            if (it != null) total++;
        }
        int seen = 0;
        for (FileItem it : items) {
            if (it == null) continue;
            GalleryRow r = new GalleryRow(ROW_AUDIO_ITEM);
            r.item0 = it;
            r.isFirstInGroup = (seen == 0);
            r.isLastInGroup = (seen == total - 1);
            rows.add(r);
            seen++;
        }
        return rows;
    }

    private static final class MediaGalleryAdapter extends BaseAdapter {
        private final Activity ctx;
        private final Typeface exoBold;
        private final SimpleDateFormat audioDateFmt = new SimpleDateFormat("d MMM", Locale.US);
        private final int dp2, dp3, dp4, dp6, dp8, dp10, dp11, dp12, dp14, dp16, dp18, dp22, dp24, dp26, dp28, dp30, dp40, dp46, dp50, dp62, dp112, dp116, dp192, dp210;

        private final List<GalleryRow> rows = new ArrayList<>();
        private List<FileItem> allItems = Collections.emptyList();
        private MediaActionCallback mediaCb;
        private boolean selectionMode = false;
        private java.util.Set<String> selectedPaths = java.util.Collections.emptySet();
        private String activeAudioPath;

        MediaGalleryAdapter(Activity ctx) {
            this.ctx = ctx;
            this.exoBold = getExoBold(ctx);
            this.dp2 = ThemeHelper.dp(ctx, 2f);
            this.dp3 = ThemeHelper.dp(ctx, 3f);
            this.dp4 = ThemeHelper.dp(ctx, 4f);
            this.dp6 = ThemeHelper.dp(ctx, 6f);
            this.dp8 = ThemeHelper.dp(ctx, 8f);
            this.dp10 = ThemeHelper.dp(ctx, 10f);
            this.dp11 = ThemeHelper.dp(ctx, 11f);
            this.dp12 = ThemeHelper.dp(ctx, 12f);
            this.dp14 = ThemeHelper.dp(ctx, 14f);
            this.dp16 = ThemeHelper.dp(ctx, 16f);
            this.dp18 = ThemeHelper.dp(ctx, 18f);
            this.dp22 = ThemeHelper.dp(ctx, 22f);
            this.dp24 = ThemeHelper.dp(ctx, 24f);
            this.dp26 = ThemeHelper.dp(ctx, 26f);
            this.dp28 = ThemeHelper.dp(ctx, 28f);
            this.dp30 = ThemeHelper.dp(ctx, 30f);
            this.dp40 = ThemeHelper.dp(ctx, 40f);
            this.dp46 = ThemeHelper.dp(ctx, 46f);
            this.dp50 = ThemeHelper.dp(ctx, 50f);
            this.dp62 = ThemeHelper.dp(ctx, 62f);
            this.dp112 = ThemeHelper.dp(ctx, 112f);
            this.dp116 = ThemeHelper.dp(ctx, 116f);
            this.dp192 = ThemeHelper.dp(ctx, 192f);
            this.dp210 = ThemeHelper.dp(ctx, 210f);
        }

        void update(List<GalleryRow> newRows, List<FileItem> allItems, MediaActionCallback mediaCb,
                    boolean selMode, java.util.Set<String> selPaths) {
            ThumbnailLoader.setScrollFling(false);
            this.rows.clear();
            if (newRows != null) this.rows.addAll(newRows);
            this.allItems = allItems != null ? allItems : Collections.emptyList();
            this.mediaCb = mediaCb;
            this.selectionMode = selMode;
            this.selectedPaths = (selPaths != null) ? selPaths : java.util.Collections.emptySet();
            this.activeAudioPath = MediaPlayerSession.isActiveAudio() ? MediaPlayerSession.getActivePath() : null;
            notifyDataSetChanged();
        }

        String getFastScrollLabelAt(int position) {
            if (rows.isEmpty()) return "";
            int pos = Math.max(0, Math.min(position, rows.size() - 1));
            for (int i = pos; i >= 0; i--) {
                GalleryRow r = rows.get(i);
                if (r.title != null && !r.title.isEmpty()) {
                    return r.title;
                }
            }
            GalleryRow cur = rows.get(pos);
            if (cur.item0 != null && cur.item0.lastModified > 0L) {
                return audioDateFmt.format(new Date(cur.item0.lastModified));
            }
            return "";
        }

        private ImageView ensureTileCheckBadge(FrameLayout tile) {
            Object tag = tile.getTag(0x7F0A9901);
            if (tag instanceof ImageView) return (ImageView) tag;
            int sz = ThemeHelper.dp(ctx, 24f);
            int pad = ThemeHelper.dp(ctx, 5f);
            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            iv.setPadding(pad, pad, pad, pad);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            iv.setBackground(bg);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(sz, sz, Gravity.TOP | Gravity.END);
            int m = ThemeHelper.dp(ctx, 7f);
            lp.topMargin = m;
            lp.setMarginEnd(m);
            tile.addView(iv, lp);
            tile.setTag(0x7F0A9901, iv);
            return iv;
        }

        private View ensureTileSelectionFrame(FrameLayout tile) {
            Object existing = tile.getTag(0x7F0A9902);
            if (existing instanceof View) return (View) existing;
            View frame = new View(ctx);
            GradientDrawable fg = new GradientDrawable();
            fg.setShape(GradientDrawable.RECTANGLE);
            fg.setCornerRadius(dp14);
            frame.setBackground(fg);
            frame.setVisibility(View.GONE);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            tile.addView(frame, lp);
            tile.setTag(0x7F0A9902, frame);
            return frame;
        }

        private void applyTileSelectionVisual(FrameLayout tile, ImageView contentIv, FileItem item) {
            View selFrame = ensureTileSelectionFrame(tile);
            ImageView badge = ensureTileCheckBadge(tile);
            badge.bringToFront();
            if (contentIv != null) {
                contentIv.setScaleX(1f);
                contentIv.setScaleY(1f);
            }
            boolean sel = item != null && item.path != null && selectedPaths.contains(item.path);
            if (!selectionMode && !sel) {
                if (badge.getVisibility() != View.GONE) badge.setVisibility(View.GONE);
                if (selFrame.getVisibility() != View.GONE) selFrame.setVisibility(View.GONE);
                return;
            }
            if (badge.getVisibility() != View.VISIBLE) badge.setVisibility(View.VISIBLE);
            GradientDrawable bg = (GradientDrawable) badge.getBackground();
            int accent = AccentPalette.getAccentColor(ctx);
            if (sel) {
                bg.setColor(accent);
                bg.setStroke(ThemeHelper.dp(ctx, 1.5f), 0xFFFFFFFF);
                badge.setImageResource(R.drawable.ic_fl_check);
                badge.setColorFilter(ThemeHelper.contrastColorFor(accent));
                GradientDrawable fg = (GradientDrawable) selFrame.getBackground();
                fg.setColor(ThemeHelper.withAlpha(accent, 34));
                fg.setStroke(ThemeHelper.dp(ctx, 2.5f), accent);
                if (selFrame.getVisibility() != View.VISIBLE) selFrame.setVisibility(View.VISIBLE);
            } else {
                bg.setColor(0x5C000000);
                bg.setStroke(ThemeHelper.dp(ctx, 1.5f), 0xF0FFFFFF);
                badge.setImageDrawable(null);
                if (selFrame.getVisibility() != View.GONE) selFrame.setVisibility(View.GONE);
            }
        }

        void clear() {
            if (!rows.isEmpty()) {
                rows.clear();
                allItems = Collections.emptyList();
                notifyDataSetChanged();
            }
        }

        @Override public int getCount() { return rows.size(); }
        @Override public GalleryRow getItem(int position) { return rows.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return ROW_TYPE_COUNT; }
        @Override public int getItemViewType(int position) { return rows.get(position).type; }
        @Override public boolean isEnabled(int position) { return false; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            GalleryRow row = rows.get(position);
            switch (row.type) {
                case ROW_SECTION_HEADER:
                    return bindSectionHeader(row, convertView);
                case ROW_IMAGE_BENTO_HERO:
                    return bindImageBentoHero(row, convertView);
                case ROW_IMAGE_3:
                    return bindImageRow3(row, convertView);
                case ROW_VIDEO_HERO:
                    return bindVideoHero(row, convertView);
                case ROW_VIDEO_2:
                    return bindVideoRow2(row, convertView);
                case ROW_AUDIO_ITEM:
                default:
                    return bindAudioRow(row, convertView);
            }
        }

        // --- 0. Section Header ---
        private static final class HeaderHolder {
            TextView tvTitle;
            View btnSel;
            GradientDrawable ringBg;
            ImageView ivChk;
            List<FileItem> boundGroup;
        }

        private View bindSectionHeader(GalleryRow r, View cv) {
            HeaderHolder h;
            if (cv != null && cv.getTag() instanceof HeaderHolder) {
                h = (HeaderHolder) cv.getTag();
            } else {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp40));

                TextView tv = new TextView(ctx);
                tv.setTextSize(18f);
                tv.setTypeface(exoBold);
                tv.setTextColor(ctx.getColor(R.color.text_primary));
                tv.setPadding(dp4, 0, 0, 0);
                row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                FrameLayout btnSel = new FrameLayout(ctx);
                btnSel.setBackgroundResource(R.drawable.bg_circle_ripple);
                int cSz = ThemeHelper.dp(ctx, 24f);
                FrameLayout badge = new FrameLayout(ctx);
                GradientDrawable ringBg = new GradientDrawable();
                ringBg.setShape(GradientDrawable.OVAL);
                boolean dark = ThemeHelper.isNightActive(ctx);
                ringBg.setColor(dark ? 0x1AFFFFFF : 0x10000000);
                ringBg.setStroke(ThemeHelper.dp(ctx, 1.5f), ThemeHelper.withAlpha(ctx.getColor(R.color.text_secondary), 165));
                badge.setBackground(ringBg);
                ImageView ivChk = new ImageView(ctx);
                ivChk.setImageResource(R.drawable.ic_fl_check);
                ivChk.setColorFilter(ctx.getColor(R.color.text_secondary));
                ivChk.setAlpha(0.78f);
                int iSz = ThemeHelper.dp(ctx, 13.5f);
                badge.addView(ivChk, new FrameLayout.LayoutParams(iSz, iSz, Gravity.CENTER));
                btnSel.addView(badge, new FrameLayout.LayoutParams(cSz, cSz, Gravity.CENTER));
                ThemeHelper.applyPressScale(btnSel);
                row.addView(btnSel, new LinearLayout.LayoutParams(dp40, dp40));

                h = new HeaderHolder();
                h.tvTitle = tv;
                h.btnSel = btnSel;
                h.ringBg = ringBg;
                h.ivChk = ivChk;
                final HeaderHolder href = h;
                btnSel.setOnClickListener(v -> {
                    if (mediaCb != null && href.boundGroup != null) {
                        mediaCb.onSelectItems(href.boundGroup);
                    }
                });
                row.setTag(h);
                cv = row;
            }
            h.tvTitle.setText(r.title);
            h.boundGroup = r.groupItems;
            if (r.selectable && h.ringBg != null && h.ivChk != null) {
                boolean allSel = r.groupItems != null && !r.groupItems.isEmpty();
                if (allSel) {
                    for (FileItem gi : r.groupItems) {
                        if (gi == null || gi.path == null || !selectedPaths.contains(gi.path)) {
                            allSel = false;
                            break;
                        }
                    }
                }
                int accent = AccentPalette.getAccentColor(ctx);
                boolean dark = ThemeHelper.isNightActive(ctx);
                if (allSel) {
                    h.ringBg.setColor(accent);
                    h.ringBg.setStroke(0, 0);
                    h.ivChk.setColorFilter(ThemeHelper.contrastColorFor(accent));
                    h.ivChk.setAlpha(1f);
                } else {
                    h.ringBg.setColor(dark ? 0x1AFFFFFF : 0x10000000);
                    h.ringBg.setStroke(ThemeHelper.dp(ctx, 1.5f), ThemeHelper.withAlpha(ctx.getColor(R.color.text_secondary), 165));
                    h.ivChk.setColorFilter(ctx.getColor(R.color.text_secondary));
                    h.ivChk.setAlpha(0.78f);
                }
            }
            int vis = r.selectable ? View.VISIBLE : View.GONE;
            if (h.btnSel.getVisibility() != vis) h.btnSel.setVisibility(vis);
            return cv;
        }

        // --- 1. Image Bento Hero (2fr left 227dp + 1fr right 2x112dp) ---
        private static final class BentoHeroHolder {
            LinearLayout clipWrap;
            EdgeRoundOutlineProvider clipper;
            FrameLayout[] tiles = new FrameLayout[3];
            ImageView[] ivs = new ImageView[3];
            FileItem[] items = new FileItem[3];
        }

        private View bindImageBentoHero(GalleryRow r, View cv) {
            BentoHeroHolder h;
            if (cv != null && cv.getTag() instanceof BentoHeroHolder) {
                h = (BentoHeroHolder) cv.getTag();
            } else {
                int heroH = dp112 * 2 + dp4;
                FrameLayout outer = new FrameLayout(ctx);
                outer.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                LinearLayout topRow = new LinearLayout(ctx);
                topRow.setOrientation(LinearLayout.HORIZONTAL);
                EdgeRoundOutlineProvider clipper = new EdgeRoundOutlineProvider();

                h = new BentoHeroHolder();
                h.clipWrap = topRow;
                h.clipper = clipper;

                h.tiles[0] = createPhotoSlot(h.ivs, h.items, 0);
                topRow.addView(h.tiles[0], new LinearLayout.LayoutParams(0, heroH, 2f));

                LinearLayout rightCol = new LinearLayout(ctx);
                rightCol.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams rColLp = new LinearLayout.LayoutParams(0, heroH, 1f);
                rColLp.setMarginStart(dp4);

                h.tiles[1] = createPhotoSlot(h.ivs, h.items, 1);
                rightCol.addView(h.tiles[1], new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp112));

                h.tiles[2] = createPhotoSlot(h.ivs, h.items, 2);
                LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp112);
                r2Lp.topMargin = dp4;
                rightCol.addView(h.tiles[2], r2Lp);

                topRow.addView(rightCol, rColLp);
                outer.addView(topRow, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, heroH));
                outer.setTag(h);
                cv = outer;
            }
            int padBot = r.isLastInGroup ? dp8 : 0;
            if (cv.getPaddingBottom() != padBot) cv.setPadding(0, 0, 0, padBot);

            bindPhotoSlot(h.tiles[0], h.ivs[0], h.items, 0, r.item0);
            bindPhotoSlot(h.tiles[1], h.ivs[1], h.items, 1, r.item1);
            bindPhotoSlot(h.tiles[2], h.ivs[2], h.items, 2, r.item2);
            return cv;
        }

        // --- 2. Image 3-Column Row ---
        private static final class ImageRow3Holder {
            LinearLayout clipWrap;
            EdgeRoundOutlineProvider clipper;
            FrameLayout[] tiles = new FrameLayout[3];
            ImageView[] ivs = new ImageView[3];
            FileItem[] items = new FileItem[3];
        }

        private View bindImageRow3(GalleryRow r, View cv) {
            ImageRow3Holder h;
            if (cv != null && cv.getTag() instanceof ImageRow3Holder) {
                h = (ImageRow3Holder) cv.getTag();
            } else {
                FrameLayout outer = new FrameLayout(ctx);
                outer.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                EdgeRoundOutlineProvider clipper = new EdgeRoundOutlineProvider();

                h = new ImageRow3Holder();
                h.clipWrap = row;
                h.clipper = clipper;

                for (int c = 0; c < 3; c++) {
                    h.tiles[c] = createPhotoSlot(h.ivs, h.items, c);
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp112, 1f);
                    if (c > 0) clp.setMarginStart(dp4);
                    row.addView(h.tiles[c], clp);
                }

                outer.addView(row, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp112));
                outer.setTag(h);
                cv = outer;
            }
            int padTop = r.isFirstInGroup ? 0 : dp4;
            int padBot = r.isLastInGroup ? dp8 : 0;
            if (cv.getPaddingTop() != padTop || cv.getPaddingBottom() != padBot) {
                cv.setPadding(0, padTop, 0, padBot);
            }

            bindPhotoSlot(h.tiles[0], h.ivs[0], h.items, 0, r.item0);
            bindPhotoSlot(h.tiles[1], h.ivs[1], h.items, 1, r.item1);
            bindPhotoSlot(h.tiles[2], h.ivs[2], h.items, 2, r.item2);
            return cv;
        }

        private FrameLayout createPhotoSlot(ImageView[] ivs, FileItem[] boundItems, final int slotIdx) {
            FrameLayout tile = new FrameLayout(ctx);
            tile.setBackgroundColor(ctx.getColor(R.color.fy_card));
            clipRounded(tile, dp14);
            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ivs[slotIdx] = iv;
            tile.setOnClickListener(v -> {
                FileItem it = boundItems[slotIdx];
                if (it == null) return;
                if (selectionMode && mediaCb != null) {
                    List<FileItem> one = new ArrayList<>(1);
                    one.add(it);
                    mediaCb.onSelectItems(one);
                } else {
                    FileRouter.open(ctx, it, allItems);
                }
            });
            tile.setOnLongClickListener(v -> {
                FileItem it = boundItems[slotIdx];
                if (it != null && mediaCb != null) {
                    List<FileItem> one = new ArrayList<>(1);
                    one.add(it);
                    mediaCb.onSelectItems(one);
                    return true;
                }
                return false;
            });
            return tile;
        }

        private void bindPhotoSlot(FrameLayout tile, ImageView iv, FileItem[] boundItems, int slotIdx, FileItem item) {
            boundItems[slotIdx] = item;
            if (item != null) {
                if (tile.getVisibility() != View.VISIBLE) tile.setVisibility(View.VISIBLE);
                tile.setBackgroundColor(ctx.getColor(R.color.fy_card));
                tile.setClickable(true);
                tile.setLongClickable(true);
                if (iv.getVisibility() != View.VISIBLE) iv.setVisibility(View.VISIBLE);
                ThumbnailLoader.load(ctx, item, iv, R.drawable.ic_fl_image);
                applyTileSelectionVisual(tile, iv, item);
            } else {
                applyTileSelectionVisual(tile, iv, null);
                tile.setClickable(false);
                tile.setLongClickable(false);
                ThumbnailLoader.load((String) null, (String) null, iv, (ImageView) null);
                iv.setImageDrawable(null);
                if (iv.getVisibility() != View.INVISIBLE) iv.setVisibility(View.INVISIBLE);
                tile.setBackground(null);
                if (tile.getVisibility() != View.INVISIBLE) tile.setVisibility(View.INVISIBLE);
            }
        }

        // --- 3. Video Continue Watching Hero ---
        private static final class VideoHeroHolder {
            ImageView ivThumb;
            TextView tvBadge;
            View playedSeg;
            View remSeg;
            FileItem boundItem;
        }

        private View bindVideoHero(GalleryRow r, View cv) {
            VideoHeroHolder h;
            if (cv != null && cv.getTag() instanceof VideoHeroHolder) {
                h = (VideoHeroHolder) cv.getTag();
            } else {
                FrameLayout outer = new FrameLayout(ctx);
                outer.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                outer.setPadding(0, 0, 0, dp8);

                FrameLayout hero = new FrameLayout(ctx);
                hero.setBackgroundColor(ctx.getColor(R.color.fy_card));
                clipRounded(hero, dp24);
                ThemeHelper.applyPressScale(hero);

                ImageView heroThumb = new ImageView(ctx);
                heroThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                hero.addView(heroThumb, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                View scrim = new View(ctx);
                scrim.setBackgroundColor(0x33000000);
                hero.addView(scrim, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                TextView tvBadge = new TextView(ctx);
                tvBadge.setTextSize(12f);
                tvBadge.setTypeface(exoBold);
                tvBadge.setTextColor(0xFFFFFFFF);
                tvBadge.setSingleLine(true);
                tvBadge.setEllipsize(TextUtils.TruncateAt.END);
                tvBadge.setMaxWidth(dp210);
                tvBadge.setBackground(FileyThemeEngine.rounded(ctx, 0xCC000000, 14f));
                tvBadge.setPadding(dp12, dp6, dp12, dp6);
                FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                blp.gravity = Gravity.BOTTOM | Gravity.START;
                blp.setMarginStart(dp14);
                blp.bottomMargin = dp22;
                hero.addView(tvBadge, blp);

                FrameLayout playBtn = new FrameLayout(ctx);
                playBtn.setBackground(FileyThemeEngine.rounded(ctx, AccentPalette.getAccentColor(ctx), 16f));
                ImageView playIv = new ImageView(ctx);
                playIv.setImageResource(R.drawable.ic_fl_play);
                playIv.setColorFilter(AccentPalette.getOnAccentColor(ctx));
                FrameLayout.LayoutParams pilp = new FrameLayout.LayoutParams(dp26, dp26);
                pilp.gravity = Gravity.CENTER;
                playBtn.addView(playIv, pilp);
                FrameLayout.LayoutParams pblp = new FrameLayout.LayoutParams(dp50, dp50);
                pblp.gravity = Gravity.BOTTOM | Gravity.END;
                pblp.setMarginEnd(dp16);
                pblp.bottomMargin = dp22;
                hero.addView(playBtn, pblp);

                LinearLayout progRow = new LinearLayout(ctx);
                progRow.setOrientation(LinearLayout.HORIZONTAL);
                View playedSeg = new View(ctx);
                playedSeg.setBackground(FileyThemeEngine.rounded(ctx, AccentPalette.getAccentColor(ctx), 8f));
                progRow.addView(playedSeg, new LinearLayout.LayoutParams(0, dp6, 0.35f));
                View remSeg = new View(ctx);
                remSeg.setBackground(FileyThemeEngine.rounded(ctx, AccentPalette.getSoftBg(ctx), 8f));
                LinearLayout.LayoutParams rslp = new LinearLayout.LayoutParams(0, dp6, 0.65f);
                rslp.setMarginStart(dp4);
                progRow.addView(remSeg, rslp);
                FrameLayout.LayoutParams prlp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp6);
                prlp.gravity = Gravity.BOTTOM;
                hero.addView(progRow, prlp);

                outer.addView(hero, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp192));

                h = new VideoHeroHolder();
                h.ivThumb = heroThumb;
                h.tvBadge = tvBadge;
                h.playedSeg = playedSeg;
                h.remSeg = remSeg;
                final VideoHeroHolder href = h;
                hero.setOnClickListener(v -> {
                    if (href.boundItem != null) FileRouter.open(ctx, href.boundItem, allItems);
                });
                outer.setTag(h);
                cv = outer;
            }

            FileItem item = r.item0;
            h.boundItem = item;
            if (item != null) {
                ThumbnailLoader.load(ctx, item, h.ivThumb, R.drawable.ic_fl_video);
                String posLabel = r.matchedLastVideo && r.lastPosMs > 0
                        ? "Last played · " + formatDuration(r.lastPosMs)
                        : (item.name != null ? item.name : "Latest video");
                h.tvBadge.setText(posLabel);
                float frac = (r.matchedLastVideo && r.lastDurMs > 0)
                        ? Math.max(0.08f, Math.min(0.95f, (float) r.lastPosMs / (float) r.lastDurMs))
                        : 0.35f;
                LinearLayout.LayoutParams plp = (LinearLayout.LayoutParams) h.playedSeg.getLayoutParams();
                LinearLayout.LayoutParams rlp = (LinearLayout.LayoutParams) h.remSeg.getLayoutParams();
                if (Math.abs(plp.weight - frac) > 0.01f) {
                    plp.weight = frac;
                    rlp.weight = 1f - frac;
                    h.playedSeg.setLayoutParams(plp);
                    h.remSeg.setLayoutParams(rlp);
                }
            }
            return cv;
        }

        // --- 4. Video 2-Column Row ---
        private static final class VideoRow2Holder {
            FrameLayout[] cards = new FrameLayout[2];
            ImageView[] ivs = new ImageView[2];
            TextView[] tvDurs = new TextView[2];
            FileItem[] items = new FileItem[2];
        }

        private View bindVideoRow2(GalleryRow r, View cv) {
            VideoRow2Holder h;
            if (cv != null && cv.getTag() instanceof VideoRow2Holder) {
                h = (VideoRow2Holder) cv.getTag();
            } else {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                row.setPadding(0, 0, 0, dp6);

                h = new VideoRow2Holder();
                for (int c = 0; c < 2; c++) {
                    final int idx = c;
                    FrameLayout card = new FrameLayout(ctx);
                    card.setBackgroundColor(ctx.getColor(R.color.fy_card));
                    clipRounded(card, dp18);
                    ThemeHelper.applyPressScale(card);

                    ImageView iv = new ImageView(ctx);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    card.addView(iv, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                    TextView tvDur = new TextView(ctx);
                    tvDur.setTextSize(12f);
                    tvDur.setTypeface(exoBold);
                    tvDur.setTextColor(0xFFFFFFFF);
                    tvDur.setBackground(FileyThemeEngine.rounded(ctx, 0xCC000000, 12f));
                    tvDur.setPadding(ThemeHelper.dp(ctx, 9f), dp3, ThemeHelper.dp(ctx, 9f), dp3);
                    FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    dlp.gravity = Gravity.BOTTOM | Gravity.START;
                    dlp.setMarginStart(dp8);
                    dlp.bottomMargin = dp8;
                    card.addView(tvDur, dlp);

                    final VideoRow2Holder href = h;
                    card.setOnClickListener(v -> {
                        FileItem it = href.items[idx];
                        if (it == null) return;
                        if (selectionMode && mediaCb != null) {
                            List<FileItem> one = new ArrayList<>(1);
                            one.add(it);
                            mediaCb.onSelectItems(one);
                        } else {
                            FileRouter.open(ctx, it, allItems);
                        }
                    });
                    card.setOnLongClickListener(v -> {
                        FileItem it = href.items[idx];
                        if (it != null && mediaCb != null) {
                            List<FileItem> one = new ArrayList<>(1);
                            one.add(it);
                            mediaCb.onSelectItems(one);
                            return true;
                        }
                        return false;
                    });

                    h.cards[c] = card;
                    h.ivs[c] = iv;
                    h.tvDurs[c] = tvDur;

                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp116, 1f);
                    if (c > 0) clp.setMarginStart(dp6);
                    row.addView(card, clp);
                }
                row.setTag(h);
                cv = row;
            }

            bindVideoSlot(h, 0, r.item0);
            bindVideoSlot(h, 1, r.item1);
            return cv;
        }

        private void bindVideoSlot(VideoRow2Holder h, int slotIdx, FileItem item) {
            h.items[slotIdx] = item;
            FrameLayout card = h.cards[slotIdx];
            ImageView iv = h.ivs[slotIdx];
            TextView tvDur = h.tvDurs[slotIdx];
            if (item == null) {
                if (card.getVisibility() != View.INVISIBLE) card.setVisibility(View.INVISIBLE);
                card.setClickable(false);
                card.setLongClickable(false);
                ThumbnailLoader.load((String) null, (String) null, iv, (ImageView) null);
                tvDur.setTag(null);
                return;
            }
            if (card.getVisibility() != View.VISIBLE) card.setVisibility(View.VISIBLE);
            card.setClickable(true);
            card.setLongClickable(true);
            ThumbnailLoader.load(ctx, item, iv, R.drawable.ic_fl_video);
            applyTileSelectionVisual(card, iv, item);

            String p = item.path;
            tvDur.setTag(p);
            String cached = p != null ? DURATION_CACHE.get(p) : null;
            if (cached == null && p != null) {
                String preDur = ThumbnailLoader.getCachedDurationString(p);
                if (preDur != null && !preDur.isEmpty()) {
                    cached = preDur;
                    DURATION_CACHE.put(p, cached);
                }
            }
            if (cached != null) {
                tvDur.setText(cached);
                tvDur.setVisibility(View.VISIBLE);
            } else {
                tvDur.setText("");
                tvDur.setVisibility(View.INVISIBLE);
                if (p != null && !ThumbnailLoader.isScrollFlinging()) {
                    META_IO.execute(() -> {
                        String durStr = probeDuration(p);
                        if (durStr != null) {
                            DURATION_CACHE.put(p, durStr);
                            MAIN.post(() -> {
                                if (p.equals(tvDur.getTag())) {
                                    tvDur.setText(durStr);
                                    tvDur.setVisibility(View.VISIBLE);
                                }
                            });
                        }
                    });
                }
            }
        }

        void probeVisibleVideoDurations(ListView lv) {
            if (lv == null) return;
            int count = lv.getChildCount();
            for (int i = 0; i < count; i++) {
                View child = lv.getChildAt(i);
                if (child != null && child.getTag() instanceof VideoRow2Holder) {
                    VideoRow2Holder h = (VideoRow2Holder) child.getTag();
                    for (int c = 0; c < 2; c++) {
                        FileItem item = h.items[c];
                        final TextView tvDur = h.tvDurs[c];
                        if (item != null && item.path != null && tvDur != null) {
                            final String p = item.path;
                            String cached = DURATION_CACHE.get(p);
                            if (cached == null) {
                                String preDur = ThumbnailLoader.getCachedDurationString(p);
                                if (preDur != null && !preDur.isEmpty()) {
                                    cached = preDur;
                                    DURATION_CACHE.put(p, cached);
                                }
                            }
                            if (cached != null) {
                                if (p.equals(tvDur.getTag())) {
                                    tvDur.setText(cached);
                                    tvDur.setVisibility(View.VISIBLE);
                                }
                            } else {
                                META_IO.execute(() -> {
                                    String durStr = probeDuration(p);
                                    if (durStr != null) {
                                        DURATION_CACHE.put(p, durStr);
                                        MAIN.post(() -> {
                                            if (p.equals(tvDur.getTag())) {
                                                tvDur.setText(durStr);
                                                tvDur.setVisibility(View.VISIBLE);
                                            }
                                        });
                                    }
                                });
                            }
                        }
                    }
                }
            }
        }

        // --- 5. Audio Grouped Card Row ---
        private static final class AudioRowHolder {
            FrameLayout cardSlice;
            GradientDrawable sliceBg;
            LinearLayout row;
            GradientDrawable activePillBg;
            ImageView ivArt;
            TextView tvTitle;
            TextView tvMeta;
            MiniEqualizerView eq;
            ImageView btnMore;
            FileItem boundItem;
            int lastCornerMask = -1;
            int lastPlayingState = -1;
        }

        private View bindAudioRow(GalleryRow r, View cv) {
            AudioRowHolder h;
            if (cv != null && cv.getTag() instanceof AudioRowHolder) {
                h = (AudioRowHolder) cv.getTag();
            } else {
                FrameLayout outer = new FrameLayout(ctx);
                outer.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                GradientDrawable sliceBg = new GradientDrawable();
                sliceBg.setColor(ctx.getColor(R.color.fy_card));
                outer.setBackground(sliceBg);

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp10, 0, dp4, 0);
                ThemeHelper.applyPressScale(row);

                GradientDrawable activePillBg = new GradientDrawable();
                activePillBg.setColor(ctx.getColor(R.color.fy_pill));
                activePillBg.setCornerRadius(dp22);

                FrameLayout artWrap = new FrameLayout(ctx);
                artWrap.setBackground(FileyThemeEngine.rounded(ctx, FileyThemeEngine.getCategoryBg(ctx, FileyThemeEngine.CAT_AUDIO), 14f));
                clipRounded(artWrap, dp14);
                ImageView ivArt = new ImageView(ctx);
                ivArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
                artWrap.addView(ivArt, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                row.addView(artWrap, new LinearLayout.LayoutParams(dp46, dp46));

                LinearLayout meta = new LinearLayout(ctx);
                meta.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                mlp.setMarginStart(dp12);

                TextView tvTitle = new TextView(ctx);
                tvTitle.setTextSize(14f);
                tvTitle.setTypeface(exoBold);
                tvTitle.setSingleLine(true);
                tvTitle.setEllipsize(TextUtils.TruncateAt.END);
                meta.addView(tvTitle);

                TextView tvMeta = new TextView(ctx);
                tvMeta.setTextSize(12f);
                tvMeta.setTextColor(ctx.getColor(R.color.text_secondary));
                tvMeta.setSingleLine(true);
                meta.addView(tvMeta);
                row.addView(meta, mlp);

                MiniEqualizerView eq = new MiniEqualizerView(ctx);
                eq.setBarColor(AccentPalette.getAccentColor(ctx));
                eq.setPlaying(false);
                eq.setVisibility(View.GONE);
                row.addView(eq, new LinearLayout.LayoutParams(dp40, dp18));

                ImageView btnMore = new ImageView(ctx);
                btnMore.setImageResource(R.drawable.ic_fl_more);
                btnMore.setColorFilter(ctx.getColor(R.color.text_secondary));
                btnMore.setBackgroundResource(R.drawable.bg_circle_ripple);
                btnMore.setPadding(dp11, dp11, dp11, dp11);
                row.addView(btnMore, new LinearLayout.LayoutParams(dp40, dp40));

                outer.addView(row, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp62));

                h = new AudioRowHolder();
                h.cardSlice = outer;
                h.sliceBg = sliceBg;
                h.row = row;
                h.activePillBg = activePillBg;
                h.ivArt = ivArt;
                h.tvTitle = tvTitle;
                h.tvMeta = tvMeta;
                h.eq = eq;
                h.btnMore = btnMore;

                final AudioRowHolder href = h;
                row.setOnClickListener(v -> {
                    if (href.boundItem != null) FileRouter.open(ctx, href.boundItem, allItems);
                });
                row.setOnLongClickListener(v -> {
                    if (href.boundItem != null && mediaCb != null) {
                        List<FileItem> one = new ArrayList<>(1);
                        one.add(href.boundItem);
                        mediaCb.onSelectItems(one);
                        return true;
                    }
                    return false;
                });
                btnMore.setOnClickListener(v -> {
                    if (href.boundItem != null && mediaCb != null) {
                        mediaCb.onOpenItemMenu(href.boundItem, v);
                    }
                });
                outer.setTag(h);
                cv = outer;
            }

            FileItem it = r.item0;
            h.boundItem = it;
            int cornerMask = (r.isFirstInGroup ? 1 : 0) | (r.isLastInGroup ? 2 : 0);
            if (h.lastCornerMask != cornerMask) {
                h.lastCornerMask = cornerMask;
                float tr = r.isFirstInGroup ? dp30 : 0f;
                float br = r.isLastInGroup ? dp30 : 0f;
                h.sliceBg.setCornerRadii(new float[]{tr, tr, tr, tr, br, br, br, br});
                h.cardSlice.setPadding(dp6, r.isFirstInGroup ? dp6 : dp2, dp6, r.isLastInGroup ? dp6 : 0);
            }

            boolean isPlayingRow = activeAudioPath != null && it != null && activeAudioPath.equals(it.path);
            int pState = isPlayingRow ? 1 : 0;
            if (h.lastPlayingState != pState) {
                h.lastPlayingState = pState;
                h.row.setBackground(isPlayingRow ? h.activePillBg : null);
                h.tvTitle.setTextColor(isPlayingRow ? AccentPalette.getAccentColor(ctx) : ctx.getColor(R.color.text_primary));
                h.eq.setVisibility(isPlayingRow ? View.VISIBLE : View.GONE);
                h.eq.setPlaying(isPlayingRow);
                h.btnMore.setVisibility(isPlayingRow ? View.GONE : View.VISIBLE);
            }

            if (it != null) {
                ThumbnailLoader.load(ctx, it, h.ivArt, R.drawable.ic_fl_music);
                h.tvTitle.setText(it.name);
                String dt = it.lastModified > 0 ? " · " + audioDateFmt.format(new Date(it.lastModified)) : "";
                h.tvMeta.setText(FormatUtils.formatSize(it.size) + dt);
            }
            return cv;
        }
    }

    // ==================== SCREEN 09: AUDIO — PLAY ALL / SHUFFLE + GROUPED CARD + EQUALIZER ====================
    private static void buildAudioActionPills(Activity ctx, LinearLayout container,
                                              Typeface exoSemi, final List<FileItem> items) {
        container.setVisibility(View.VISIBLE);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int gap = ThemeHelper.dp(ctx, 8f);

        // Play all (#81D5D0 bg, #003735 text/icon, 56dp tall, 26dp radius)
        LinearLayout btnPlayAll = makeAudioCtaPill(
                ctx, exoSemi, "Play all", R.drawable.ic_fl_play,
                AccentPalette.getAccentColor(ctx), AccentPalette.getOnAccentColor(ctx));
        btnPlayAll.setOnClickListener(v -> {
            if (!items.isEmpty()) FileRouter.open(ctx, items.get(0), items);
        });
        row.addView(btnPlayAll, new LinearLayout.LayoutParams(0, ThemeHelper.dp(ctx, 46f), 1f));

        // Shuffle (secondary tonal pill: dark hero container in Dark Mode, soft pastel accent in Light Mode)
        boolean darkAudio = ThemeHelper.isNightActive(ctx);
        LinearLayout btnShuffle = makeAudioCtaPill(
                ctx, exoSemi, "Shuffle", R.drawable.ic_fl_shuffle,
                darkAudio ? AccentPalette.getHeroContainer(ctx) : AccentPalette.getSoftBg(ctx),
                darkAudio ? AccentPalette.getHeroSubText(ctx) : AccentPalette.getAccentColor(ctx));
        btnShuffle.setOnClickListener(v -> {
            if (!items.isEmpty()) {
                List<FileItem> shuffled = new ArrayList<>(items);
                Collections.shuffle(shuffled);
                FileRouter.open(ctx, shuffled.get(0), shuffled);
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ThemeHelper.dp(ctx, 46f), 1f);
        slp.setMarginStart(gap);
        row.addView(btnShuffle, slp);

        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = ThemeHelper.dp(ctx, 4f);
        rlp.bottomMargin = ThemeHelper.dp(ctx, 4f);
        container.addView(row, rlp);
    }

    private static LinearLayout makeAudioCtaPill(Activity ctx, Typeface tf, String label,
                                                 int iconRes, int bgColor, int fgColor) {
        LinearLayout pill = new LinearLayout(ctx);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER);
        pill.setBackground(FileyThemeEngine.rounded(ctx, bgColor, 26f));
        ThemeHelper.applyPressScale(pill);

        ImageView iv = new ImageView(ctx);
        iv.setImageResource(iconRes);
        iv.setColorFilter(fgColor);
        pill.addView(iv, new LinearLayout.LayoutParams(ThemeHelper.dp(ctx, 18f), ThemeHelper.dp(ctx, 18f)));

        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(13f);
        tv.setTypeface(tf);
        tv.setTextColor(fgColor);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.setMarginStart(ThemeHelper.dp(ctx, 8f));
        pill.addView(tv, tlp);
        return pill;
    }

    // ==================== SCREEN 06: DOWNLOADS — LATEST APPS 3-CARD ROW ====================
    private static void buildDownloadsHero(Activity ctx, LinearLayout container,
                                           Typeface exoBold, List<FileItem> items) {
        List<FileItem> recent = new ArrayList<>();
        for (FileItem it : items) {
            if (it != null && !it.isDirectory && it.name != null && !it.name.isEmpty()) {
                recent.add(it);
                if (recent.size() >= 3) break;
            }
        }
        if (recent.isEmpty()) {
            container.setVisibility(View.GONE);
            return;
        }
        container.setVisibility(View.VISIBLE);
        container.addView(makeSectionHeader(ctx, exoBold, "Recent downloads"));

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int gap = ThemeHelper.dp(ctx, 8f);
        int isz = ThemeHelper.dp(ctx, 46f);
        int innerIconSz = ThemeHelper.dp(ctx, 24f);
        int badgeRad = ThemeHelper.dp(ctx, 14f);

        for (int i = 0; i < recent.size(); i++) {
            final FileItem fi = recent.get(i);
            String lower = fi.name.toLowerCase(Locale.US);
            boolean isApk = fi.isApk || lower.endsWith(".apk");
            boolean isZip = lower.endsWith(".zip") || lower.endsWith(".rar")
                    || lower.endsWith(".7z") || lower.endsWith(".tar") || lower.endsWith(".gz");
            boolean isPdf = fi.isPdf || lower.endsWith(".pdf");

            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setBackgroundResource(R.drawable.bg_fy_card_30);
            card.setPadding(ThemeHelper.dp(ctx, 8f), ThemeHelper.dp(ctx, 14f),
                    ThemeHelper.dp(ctx, 8f), ThemeHelper.dp(ctx, 10f));
            ThemeHelper.applyPressScale(card);
            card.setOnClickListener(v -> FileRouter.open(ctx, fi, items));

            int fallbackRes;
            int tintColor;
            int badgeBgColor;
            if (isApk) {
                fallbackRes = R.drawable.ic_fl_apk;
                tintColor = AccentPalette.getAccentColor(ctx);
                badgeBgColor = AccentPalette.getSoftBg(ctx);
            } else if (isZip) {
                fallbackRes = R.drawable.ic_fl_zip;
                tintColor = ctx.getColor(R.color.fy_badge_amber_fg);
                badgeBgColor = ctx.getColor(R.color.fy_badge_amber_bg);
            } else if (fi.isImage()) {
                fallbackRes = R.drawable.ic_fl_image;
                tintColor = ctx.getColor(R.color.cat_images);
                badgeBgColor = ctx.getColor(R.color.cat_images_bg);
            } else if (fi.isVideo()) {
                fallbackRes = R.drawable.ic_fl_video;
                tintColor = ctx.getColor(R.color.cat_videos);
                badgeBgColor = ctx.getColor(R.color.cat_videos_bg);
            } else if (fi.isAudio()) {
                fallbackRes = R.drawable.ic_fl_music;
                tintColor = ctx.getColor(R.color.cat_audio);
                badgeBgColor = ctx.getColor(R.color.cat_audio_bg);
            } else {
                fallbackRes = R.drawable.ic_fl_doc;
                tintColor = ctx.getColor(isPdf ? R.color.fy_badge_red_fg : R.color.fy_badge_green_fg);
                badgeBgColor = ctx.getColor(isPdf ? R.color.fy_badge_red_bg : R.color.fy_badge_green_bg);
            }

            if (ThumbnailLoader.supportsThumbnail(fi)) {
                ImageView iv = new ImageView(ctx);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                clipRounded(iv, ThemeHelper.dp(ctx, 14f));
                ThumbnailLoader.load(ctx, fi, iv, fallbackRes);
                card.addView(iv, new LinearLayout.LayoutParams(isz, isz));
            } else {
                FrameLayout badge = new FrameLayout(ctx);
                badge.setBackground(FyUi.solid(ctx, badgeBgColor, 14f));
                ImageView iv = new ImageView(ctx);
                iv.setImageResource(fallbackRes);
                iv.setColorFilter(tintColor);
                FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(innerIconSz, innerIconSz, Gravity.CENTER);
                badge.addView(iv, ilp);
                card.addView(badge, new LinearLayout.LayoutParams(isz, isz));
            }

            TextView tvName = new TextView(ctx);
            String displayName = fi.name;
            int dot = displayName.lastIndexOf('.');
            if (dot > 0) displayName = displayName.substring(0, dot);
            tvName.setText(displayName);
            tvName.setTextSize(13f);
            tvName.setTypeface(exoBold);
            tvName.setTextColor(ctx.getColor(R.color.text_primary));
            tvName.setSingleLine(true);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            tvName.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = ThemeHelper.dp(ctx, 6f);
            card.addView(tvName, nlp);

            TextView tvSz = new TextView(ctx);
            tvSz.setText(FormatUtils.formatSize(fi.size));
            tvSz.setTextSize(12f);
            tvSz.setTextColor(ctx.getColor(R.color.text_secondary));
            tvSz.setGravity(Gravity.CENTER);
            card.addView(tvSz);

            TextView btnAction = new TextView(ctx);
            btnAction.setTextSize(12f);
            btnAction.setTypeface(exoBold);
            boolean darkDl = ThemeHelper.isNightActive(ctx);
            int actBg = darkDl ? AccentPalette.getHeroContainer(ctx) : AccentPalette.getSoftBg(ctx);
            int actFg = darkDl ? AccentPalette.getHeroSubText(ctx) : AccentPalette.getAccentColor(ctx);
            btnAction.setTextColor(actFg);
            btnAction.setGravity(Gravity.CENTER);
            if (isApk) {
                ThemeHelper.setCenteredIconText(btnAction, R.drawable.ic_fl_download, actFg, "Install", 15, 5);
            } else {
                int actIcon = (fi.isVideo() || fi.isAudio()) ? R.drawable.ic_fl_play : R.drawable.ic_fl_right;
                ThemeHelper.setCenteredIconText(btnAction, actIcon, actFg, "Open", 15, 5);
            }
            btnAction.setBackground(FileyThemeEngine.rounded(ctx, actBg, 22f));
            ThemeHelper.applyPressScale(btnAction);
            btnAction.setOnClickListener(v -> FileRouter.open(ctx, fi, items));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, ThemeHelper.dp(ctx, 40f));
            blp.topMargin = ThemeHelper.dp(ctx, 8f);
            card.addView(btnAction, blp);

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) clp.setMarginStart(gap);
            row.addView(card, clp);
        }
        container.addView(row);
    }

    // ==================== SCREEN 29: DOCUMENTS — RECENT 2-CARD PAPER PREVIEWS ====================
    private static void buildDocumentsHero(Activity ctx, LinearLayout container,
                                           Typeface exoBold, List<FileItem> items) {
        List<FileItem> docs = new ArrayList<>();
        for (FileItem it : items) {
            if (it != null && !it.isDirectory) {
                docs.add(it);
                if (docs.size() >= 2) break;
            }
        }
        if (docs.isEmpty()) {
            container.setVisibility(View.GONE);
            return;
        }
        container.setVisibility(View.VISIBLE);
        container.addView(makeSectionHeader(ctx, exoBold, "Recent"));

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int gap = ThemeHelper.dp(ctx, 8f);
        SimpleDateFormat sdf = new SimpleDateFormat("d MMM", Locale.US);

        for (int i = 0; i < docs.size(); i++) {
            final FileItem doc = docs.get(i);
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_fy_card_30);
            int p = ThemeHelper.dp(ctx, 10f);
            card.setPadding(p, p, p, p);
            ThemeHelper.applyPressScale(card);
            card.setOnClickListener(v -> FileRouter.open(ctx, doc, items));

            LinearLayout paper = new LinearLayout(ctx);
            paper.setOrientation(LinearLayout.VERTICAL);
            paper.setBackground(FileyThemeEngine.rounded(ctx, ctx.getColor(R.color.fy_doc_paper_bg), 20f));
            int pp = ThemeHelper.dp(ctx, 14f);
            paper.setPadding(pp, pp, pp, pp);

            String ext = "DOC";
            int badgeColor = 0xFF284777;
            if (doc.name != null) {
                String lo = doc.name.toLowerCase(Locale.US);
                if (lo.endsWith(".pdf")) { ext = "PDF"; badgeColor = 0xFFB3261E; }
                else if (lo.endsWith(".xls") || lo.endsWith(".xlsx") || lo.endsWith(".csv")) { ext = "XLS"; badgeColor = 0xFF27502F; }
                else if (lo.endsWith(".txt") || lo.endsWith(".md")) { ext = "TXT"; badgeColor = 0xFF693C00; }
            }
            TextView tag = new TextView(ctx);
            tag.setText(ext);
            tag.setTextSize(11.5f);
            tag.setTypeface(exoBold);
            tag.setTextColor(0xFFFFFFFF);
            tag.setGravity(Gravity.CENTER);
            tag.setBackground(FileyThemeEngine.rounded(ctx, badgeColor, 6f));
            paper.addView(tag, new LinearLayout.LayoutParams(ThemeHelper.dp(ctx, 40f), ThemeHelper.dp(ctx, 18f)));

            float[] widths = {1.0f, 0.86f, 0.94f, 0.70f, 0.90f};
            for (float wf : widths) {
                LinearLayout lineWrap = new LinearLayout(ctx);
                lineWrap.setOrientation(LinearLayout.HORIZONTAL);
                View bar = new View(ctx);
                bar.setBackground(FileyThemeEngine.rounded(ctx, ctx.getColor(R.color.fy_doc_paper_bar), 3f));
                lineWrap.addView(bar, new LinearLayout.LayoutParams(0, ThemeHelper.dp(ctx, 6f), wf));
                if (wf < 1.0f) {
                    lineWrap.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1.0f - wf));
                }
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                llp.topMargin = ThemeHelper.dp(ctx, 9f);
                paper.addView(lineWrap, llp);
            }
            FrameLayout previewHost = new FrameLayout(ctx);
            clipRounded(previewHost, ThemeHelper.dp(ctx, 18f));
            previewHost.addView(paper, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            ImageView ivDocThumb = new ImageView(ctx);
            ivDocThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ivDocThumb.setVisibility(View.GONE);
            previewHost.addView(ivDocThumb, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            ThumbnailLoader.load(doc.path, doc.mimeType, ivDocThumb, null);
            card.addView(previewHost, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, ThemeHelper.dp(ctx, 130f)));

            TextView tvName = new TextView(ctx);
            tvName.setText(doc.name);
            tvName.setTextSize(13f);
            tvName.setTypeface(exoBold);
            tvName.setTextColor(ctx.getColor(R.color.text_primary));
            tvName.setSingleLine(true);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = ThemeHelper.dp(ctx, 8f);
            nlp.setMarginStart(ThemeHelper.dp(ctx, 4f));
            card.addView(tvName, nlp);

            TextView tvMeta = new TextView(ctx);
            String dt = doc.lastModified > 0 ? " \u00B7 " + sdf.format(new Date(doc.lastModified)) : "";
            tvMeta.setText(FormatUtils.formatSize(doc.size) + dt);
            tvMeta.setTextSize(12f);
            tvMeta.setTextColor(ctx.getColor(R.color.text_secondary));
            tvMeta.setSingleLine(true);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            mlp.setMarginStart(ThemeHelper.dp(ctx, 4f));
            card.addView(tvMeta, mlp);

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) clp.setMarginStart(gap);
            row.addView(card, clp);
        }
        container.addView(row);
        container.addView(makeSectionHeader(ctx, exoBold, "All documents"));
    }

    // ==================== SCREEN 30: STARRED — TOP 2-COLUMN VISUAL MEDIA CARDS ====================
    private static void buildStarredHero(Activity ctx, LinearLayout container,
                                         Typeface exoBold, List<FileItem> items,
                                         OnRefreshNeeded onRefresh) {
        List<FileItem> visual = new ArrayList<>();
        for (FileItem it : items) {
            if (it != null && !it.isDirectory && it.mimeType != null
                    && (it.mimeType.startsWith("image/") || it.mimeType.startsWith("video/")
                        || it.mimeType.startsWith("audio/"))) {
                visual.add(it);
                if (visual.size() >= 2) break;
            }
        }
        if (visual.isEmpty()) {
            container.setVisibility(View.GONE);
            return;
        }
        container.setVisibility(View.VISIBLE);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int gap = ThemeHelper.dp(ctx, 8f);

        for (int i = 0; i < visual.size(); i++) {
            final FileItem it = visual.get(i);
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_fy_card_30);
            clipRounded(card, ThemeHelper.dp(ctx, 30f));
            ThemeHelper.applyPressScale(card);
            card.setOnClickListener(v -> FileRouter.open(ctx, it, items));

            FrameLayout mediaBox = new FrameLayout(ctx);
            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ThumbnailLoader.load(ctx, it, iv, R.drawable.ic_fl_image);
            mediaBox.addView(iv, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

            FrameLayout starBtn = new FrameLayout(ctx);
            starBtn.setBackground(FileyThemeEngine.rounded(ctx, 0xCC000000, 16f));
            ImageView starIv = new ImageView(ctx);
            starIv.setImageResource(R.drawable.ic_fl_star);
            starIv.setColorFilter(0xFFFFD08A);
            FrameLayout.LayoutParams silp = new FrameLayout.LayoutParams(
                    ThemeHelper.dp(ctx, 22f), ThemeHelper.dp(ctx, 22f));
            silp.gravity = Gravity.CENTER;
            starBtn.addView(starIv, silp);
            starBtn.setOnClickListener(v -> {
                FavoritesStore.get(ctx).remove(it.path);
                if (onRefresh != null) onRefresh.onRefresh();
            });
            FrameLayout.LayoutParams sblp = new FrameLayout.LayoutParams(
                    ThemeHelper.dp(ctx, 40f), ThemeHelper.dp(ctx, 40f));
            sblp.gravity = Gravity.TOP | Gravity.END;
            sblp.topMargin = ThemeHelper.dp(ctx, 8f);
            sblp.setMarginEnd(ThemeHelper.dp(ctx, 8f));
            mediaBox.addView(starBtn, sblp);

            card.addView(mediaBox, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, ThemeHelper.dp(ctx, 168f)));

            LinearLayout meta = new LinearLayout(ctx);
            meta.setOrientation(LinearLayout.VERTICAL);
            meta.setPadding(ThemeHelper.dp(ctx, 14f), ThemeHelper.dp(ctx, 10f),
                    ThemeHelper.dp(ctx, 14f), ThemeHelper.dp(ctx, 12f));

            TextView tvTitle = new TextView(ctx);
            tvTitle.setText(it.name);
            tvTitle.setTextSize(13f);
            tvTitle.setTypeface(exoBold);
            tvTitle.setTextColor(ctx.getColor(R.color.text_primary));
            tvTitle.setSingleLine(true);
            tvTitle.setEllipsize(TextUtils.TruncateAt.END);
            meta.addView(tvTitle);

            TextView tvSz = new TextView(ctx);
            tvSz.setText(FormatUtils.formatSize(it.size));
            tvSz.setTextSize(12f);
            tvSz.setTextColor(ctx.getColor(R.color.text_secondary));
            meta.addView(tvSz);

            card.addView(meta);

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) clp.setMarginStart(gap);
            row.addView(card, clp);
        }
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = ThemeHelper.dp(ctx, 8f);
        container.addView(row, rlp);
    }

    // ==================== HELPERS ====================
    private static TextView makeSectionHeader(Activity ctx, Typeface exoBold, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(18f);
        tv.setTypeface(exoBold);
        tv.setTextColor(ctx.getColor(R.color.text_primary));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setPadding(ThemeHelper.dp(ctx, 4f), 0, 0, 0);
        tv.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ThemeHelper.dp(ctx, 40f)));
        return tv;
    }

    private static View makeSelectableSectionHeader(Activity ctx, Typeface exoBold, String label,
                                                    final List<FileItem> groupItems,
                                                    final MediaActionCallback mediaCb) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ThemeHelper.dp(ctx, 40f)));

        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(18f);
        tv.setTypeface(exoBold);
        tv.setTextColor(ctx.getColor(R.color.text_primary));
        tv.setPadding(ThemeHelper.dp(ctx, 4f), 0, 0, 0);
        row.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout btnSel = new FrameLayout(ctx);
        btnSel.setBackgroundResource(R.drawable.bg_circle_ripple);
        int cSz = ThemeHelper.dp(ctx, 24f);
        FrameLayout badge = new FrameLayout(ctx);
        GradientDrawable ringBg = new GradientDrawable();
        ringBg.setShape(GradientDrawable.OVAL);
        boolean dark = ThemeHelper.isNightActive(ctx);
        ringBg.setColor(dark ? 0x1AFFFFFF : 0x10000000);
        ringBg.setStroke(ThemeHelper.dp(ctx, 1.5f), ThemeHelper.withAlpha(ctx.getColor(R.color.text_secondary), 165));
        badge.setBackground(ringBg);
        ImageView ivChk = new ImageView(ctx);
        ivChk.setImageResource(R.drawable.ic_fl_check);
        ivChk.setColorFilter(ctx.getColor(R.color.text_secondary));
        ivChk.setAlpha(0.78f);
        int iSz = ThemeHelper.dp(ctx, 13.5f);
        badge.addView(ivChk, new FrameLayout.LayoutParams(iSz, iSz, Gravity.CENTER));
        btnSel.addView(badge, new FrameLayout.LayoutParams(cSz, cSz, Gravity.CENTER));
        ThemeHelper.applyPressScale(btnSel);
        btnSel.setOnClickListener(v -> {
            if (mediaCb != null) mediaCb.onSelectItems(groupItems);
        });
        row.addView(btnSel, new LinearLayout.LayoutParams(
                ThemeHelper.dp(ctx, 40f), ThemeHelper.dp(ctx, 40f)));
        return row;
    }

    private static Map<String, List<FileItem>> groupByDay(List<FileItem> items) {
        Map<String, List<FileItem>> map = new LinkedHashMap<>();
        Calendar now = Calendar.getInstance();
        int curY = now.get(Calendar.YEAR);
        int curD = now.get(Calendar.DAY_OF_YEAR);
        Calendar cal = Calendar.getInstance();
        SimpleDateFormat sdf = new SimpleDateFormat("EEE, d MMM", Locale.US);

        for (FileItem it : items) {
            if (it == null || it.isDirectory) continue;
            cal.setTimeInMillis(it.lastModified > 0 ? it.lastModified : System.currentTimeMillis());
            int y = cal.get(Calendar.YEAR);
            int d = cal.get(Calendar.DAY_OF_YEAR);
            String key;
            if (y == curY && d == curD) key = "Today";
            else if (y == curY && d == curD - 1) key = "Yesterday";
            else key = sdf.format(cal.getTime());
            List<FileItem> bucket = map.get(key);
            if (bucket == null) {
                bucket = new ArrayList<>();
                map.put(key, bucket);
            }
            bucket.add(it);
        }
        return map;
    }

    private static Map<String, List<FileItem>> groupByMonth(List<FileItem> items) {
        Map<String, List<FileItem>> map = new LinkedHashMap<>();
        SimpleDateFormat sdf = new SimpleDateFormat("MMMM", Locale.US);
        for (FileItem it : items) {
            if (it == null || it.isDirectory) continue;
            String key = sdf.format(new Date(it.lastModified > 0 ? it.lastModified : System.currentTimeMillis()));
            List<FileItem> bucket = map.get(key);
            if (bucket == null) {
                bucket = new ArrayList<>();
                map.put(key, bucket);
            }
            bucket.add(it);
        }
        return map;
    }

    private static String probeDuration(String path) {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(path);
            String d = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) {
                long ms = Long.parseLong(d);
                return formatDuration((int) ms);
            }
        } catch (Throwable ignored) {
        } finally {
            try { mmr.release(); } catch (Throwable ignored) {}
        }
        return null;
    }

    private static String formatDuration(int ms) {
        int sec = Math.max(0, ms / 1000);
        int h = sec / 3600;
        int m = (sec % 3600) / 60;
        int s = sec % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%d:%02d", m, s);
    }

    private static void clipRounded(View v, final int radiusPx) {
        v.setClipToOutline(true);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
    }

    private static void bindAudioMiniPlayer(Activity ctx, View root, List<FileItem> items, boolean selectionMode) {
        if (root == null) return;
        View host = root.findViewById(R.id.audio_mini_player_dock);
        if (host == null) return;
        String activePath = MediaPlayerSession.getActivePath();
        View svGal = root.findViewById(R.id.sv_media_gallery);
        int padH = ThemeHelper.dp(ctx, 8f);
        int padTop = ThemeHelper.dp(ctx, 10f);
        boolean activeAudio = !selectionMode && MediaPlayerSession.isActiveAudio()
                && activePath != null && !activePath.isEmpty() && new File(activePath).exists();
        if (svGal != null && svGal.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) svGal.getLayoutParams();
            int targetBottom = activeAudio ? ThemeHelper.dp(ctx, 108f) : 0;
            if (mlp.bottomMargin != targetBottom) {
                mlp.bottomMargin = targetBottom;
                svGal.setLayoutParams(mlp);
            }
        }
        if (ctx instanceof MainActivity) {
            // MainActivity hosts the live wavy mini-player; avoid duplicate dock
            host.setVisibility(View.GONE);
            if (svGal != null) svGal.setPadding(padH, padTop, padH, ThemeHelper.dp(ctx, 24f));
            return;
        }
        if (!activeAudio) {
            host.setVisibility(View.GONE);
            if (svGal != null) svGal.setPadding(padH, padTop, padH, ThemeHelper.dp(ctx, 48f));
            return;
        }
        File activeFile = new File(activePath);
        if (!activeFile.exists()) {
            host.setVisibility(View.GONE);
            if (svGal != null) svGal.setPadding(padH, padTop, padH, ThemeHelper.dp(ctx, 48f));
            return;
        }
        FileItem matched = null;
        if (items != null) {
            for (FileItem fi : items) {
                if (fi != null && activePath.equals(fi.path)) { matched = fi; break; }
            }
        }
        final FileItem targetItem = matched;
        final String displayName = activeFile.getName();
        int dot = displayName.lastIndexOf('.');
        String cleanTitle = dot > 0 ? displayName.substring(0, dot) : displayName;

        host.setVisibility(View.VISIBLE);
        if (svGal != null) svGal.setPadding(padH, padTop, padH, ThemeHelper.dp(ctx, 136f));
        host.setBackground(FyUi.shape(ctx, AccentPalette.getHeroContainer(ctx), 32f));

        TextView tvTitle = host.findViewById(R.id.tv_mini_audio_title);
        TextView tvSub = host.findViewById(R.id.tv_mini_audio_sub);
        ImageView ivArt = host.findViewById(R.id.iv_mini_audio_art);
        ImageView btnPlay = host.findViewById(R.id.btn_mini_audio_play);
        ImageView btnNext = host.findViewById(R.id.btn_mini_audio_next);
        ImageView btnClose = host.findViewById(R.id.btn_mini_audio_close);
        com.filey.manager.ui.view.WavySeekBar seek = host.findViewById(R.id.seek_mini_audio);

        int onHero = FyUi.ON_HERO;
        int onCont = AccentPalette.getHeroSubText(ctx);
        if (tvTitle != null) { tvTitle.setText(cleanTitle); tvTitle.setTextColor(onHero); }
        if (tvSub != null) {
            String dur = probeDuration(activePath);
            tvSub.setText(dur != null && !dur.isEmpty() ? ("Now playing \u00B7 " + dur) : "Tap to open player");
            tvSub.setTextColor(onCont);
        }
        boolean darkMini = ThemeHelper.isNightActive(ctx);
        if (ivArt != null) {
            ivArt.setBackground(FyUi.solid(ctx, darkMini ? 0xFF1A2A29 : 0x29FFFFFF, 18f));
            ivArt.setImageResource(R.drawable.ic_fl_music);
            ivArt.setColorFilter(onCont);
        }
        if (seek != null) {
            seek.setMax(100);
            seek.setProgress(28);
            seek.setEnabled(false);
        }
        if (btnPlay != null) {
            btnPlay.setBackground(FyUi.shape(ctx, darkMini ? onCont : AccentPalette.getHeroActionBg(ctx), 26f));
            btnPlay.setColorFilter(darkMini ? FyUi.ON_PRIMARY_DEEP : AccentPalette.getHeroActionFg(ctx));
            ThemeHelper.applyPressScale(btnPlay);
            btnPlay.setOnClickListener(v -> {
                if (targetItem != null) FileRouter.open(ctx, targetItem, items);
            });
        }
        if (btnNext != null) {
            btnNext.setColorFilter(onHero);
            ThemeHelper.applyPressScale(btnNext);
            btnNext.setOnClickListener(v -> {
                if (items != null && !items.isEmpty()) {
                    int idx = 0;
                    for (int i = 0; i < items.size(); i++) {
                        if (items.get(i) != null && activePath.equals(items.get(i).path)) {
                            idx = (i + 1) % items.size();
                            break;
                        }
                    }
                    FileRouter.open(ctx, items.get(idx), items);
                }
            });
        }
        if (btnClose != null) {
            btnClose.setColorFilter(onHero);
            ThemeHelper.applyPressScale(btnClose);
            btnClose.setOnClickListener(v -> {
                MediaPlayerSession.set(java.util.Collections.emptyList(), -1, false);
                host.setVisibility(View.GONE);
                if (svGal != null) svGal.setPadding(padH, padTop, padH, ThemeHelper.dp(ctx, 48f));
            });
        }
        ThemeHelper.applyPressScale(host);
        host.setOnClickListener(v -> {
            if (targetItem != null) FileRouter.open(ctx, targetItem, items);
        });
    }

}
