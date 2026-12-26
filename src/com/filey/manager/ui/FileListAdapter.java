package com.filey.manager.ui;

import android.content.Context;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.engine.FolderCountCache;
import com.filey.manager.engine.FolderSizeCache;
import com.filey.manager.engine.ThumbnailLoader;
import com.filey.manager.model.FileItem;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.ThemeHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class FileListAdapter extends BaseAdapter {
    public interface OnMoreClickListener {
        void onMoreClick(FileItem item);
    }

    public interface OnTileInteractionListener {
        void onTileClick(FileItem item);
        void onTileLongClick(FileItem item);
        void onSelectionChanged();
    }

    public static final class DateGroupHeader {
        public final String label;
        public final long timeMs;
        public final List<String> paths = new ArrayList<>();

        public DateGroupHeader(String label, long timeMs) {
            this.label = label;
            this.timeMs = timeMs;
        }
    }

    public static final class GridRow3 {
        public final FileItem[] items = new FileItem[3];
        public int count = 0;
        public long timeMs = 0L;
    }

    private static final class RoundOutline extends ViewOutlineProvider {
        final int radius;

        RoundOutline(int radius) {
            this.radius = radius;
        }

        @Override
        public void getOutline(View view, Outline outline) {
            outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
        }
    }

    private static final class HeaderHolder {
        final TextView tvDay;
        final View btnCheck;
        final View circleTarget;
        final ImageView ivCheck;
        final GradientDrawable ring;
        DateGroupHeader boundHeader;
        int lastSelState = -1; // 0 = unsel, 1 = sel
        int lastAccent = 0;

        HeaderHolder(View v) {
            this.tvDay = v.findViewById(R.id.tv_day_header);
            this.btnCheck = v.findViewById(R.id.btn_group_select);
            View c = v.findViewById(R.id.v_group_select_circle);
            this.circleTarget = c != null ? c : this.btnCheck;
            this.ivCheck = v.findViewById(R.id.iv_group_select);
            this.ring = new GradientDrawable();
            this.ring.setShape(GradientDrawable.OVAL);
            if (this.circleTarget != null) {
                this.circleTarget.setBackground(this.ring);
            }
        }
    }

    private static final class GridRowHolder {
        final View[] cells = new View[3];
        final ItemHolder[] holders = new ItemHolder[3];
    }

    private static final int BADGE_NONE = 0;
    private static final int BADGE_NORMAL = 1;
    private static final int BADGE_PDF = 2;
    private static final int BADGE_APK = 3;

    private static final int BG_UNSET = 0;
    private static final int BG_CARD_NORMAL = 1;
    private static final int BG_CARD_SELECTED = 2;
    private static final int BG_MEDIA_NORMAL = 3;
    private static final int BG_MEDIA_SELECTED = 4;

    private static final class ItemHolder {
        final int layoutRes;
        final View root;
        final TextView tvName;
        final TextView tvMeta;
        final View badgeIcon;
        final ImageView ivIcon;
        final ImageView ivThumb;
        final ImageView ivGridBadgeThumb;
        final ImageView ivCheck;
        final ImageView ivStar;
        final View btnMore;
        final TextView tvBadge;
        final View gridRoot;
        final View gridIconBlock;

        final GradientDrawable badgeBg;
        final GradientDrawable mediaBg;
        final GradientDrawable checkBg;

        FileItem boundItem;
        int lastGridRadius = -1;
        int lastThumbRadius = -1;
        int lastGridBadgeRadius = -1;
        int lastGridBadgeScale = 0; // 1=FIT_CENTER, 2=CENTER_CROP
        int lastBadgeMode = BADGE_NONE;
        int lastBadgeTint = 0;
        boolean lastBadgeNight = false;
        int lastBadgeW = -1;
        int lastIconRes = 0;
        int lastRootBgMode = BG_UNSET;
        int lastRootBgAccent = 0;
        boolean lastRootBgNight = false;
        int lastCheckAccent = 0;
        boolean checkBgAttached = false;

        ItemHolder(View v, int layoutRes, int dp12) {
            this.layoutRes = layoutRes;
            this.root = v;
            this.tvName = v.findViewById(R.id.tv_file_name);
            this.tvMeta = v.findViewById(R.id.tv_file_meta);
            this.badgeIcon = v.findViewById(R.id.badge_file_icon);
            this.ivIcon = v.findViewById(R.id.iv_file_icon);
            this.ivThumb = v.findViewById(R.id.iv_file_thumb);
            this.ivGridBadgeThumb = v.findViewById(R.id.iv_grid_badge_thumb);
            this.ivCheck = v.findViewById(R.id.iv_file_check);
            this.ivStar = v.findViewById(R.id.iv_file_star);
            this.btnMore = v.findViewById(R.id.btn_file_more);
            this.tvBadge = v.findViewById(R.id.tv_grid_badge);
            this.gridRoot = v.findViewById(R.id.grid_root);
            this.gridIconBlock = v.findViewById(R.id.grid_icon_block);

            View gridTopScrim = v.findViewById(R.id.v_grid_top_scrim);
            if (gridTopScrim != null) gridTopScrim.setVisibility(View.GONE);
            View tvGridSize = v.findViewById(R.id.tv_grid_size);
            if (tvGridSize != null) tvGridSize.setVisibility(View.GONE);

            if (this.gridRoot != null) {
                this.gridRoot.setClipToOutline(true);
            }
            if (this.ivThumb != null && this.gridRoot == null) {
                this.ivThumb.setClipToOutline(true);
            }
            if (this.ivGridBadgeThumb != null) {
                this.ivGridBadgeThumb.setClipToOutline(true);
            }

            this.badgeBg = new GradientDrawable();
            this.badgeBg.setShape(GradientDrawable.RECTANGLE);
            this.badgeBg.setCornerRadius(dp12);

            this.mediaBg = new GradientDrawable();
            this.mediaBg.setShape(GradientDrawable.RECTANGLE);
            this.mediaBg.setCornerRadius(dp12);

            this.checkBg = new GradientDrawable();
            this.checkBg.setShape(GradientDrawable.OVAL);
        }
    }

    private static final int TYPE_HEADER = 0;
    private static final int TYPE_ITEM = 1;
    private static final int TYPE_GRID_ROW = 2;

    private final Context ctx;
    private final LayoutInflater inflater;
    private final List<FileItem> rawItems = new ArrayList<>();
    private final List<Object> displayRows = new ArrayList<>();
    private final Set<String> selectedPaths = new HashSet<>();
    private final Set<String> favoritePaths = new HashSet<>();
    private final SimpleDateFormat dayFmt = new SimpleDateFormat("EEE, dd MMM", Locale.getDefault());
    private final SimpleDateFormat monthYearFmt = new SimpleDateFormat("MMM yyyy", Locale.getDefault());

    // Cached pixel metrics & reusable static outline providers (zero per-row allocation)
    private final int dp1;
    private final int dp1_5;
    private final int dp2_5;
    private final int dp5;
    private final int dp8;
    private final int dp10;
    private final int dp12;
    private final int dp16;
    private final int dp44;
    private final int dp46;
    private final int dp52;
    private final int dp56;
    private final int gridTileSize;
    private final RoundOutline outline8;
    private final RoundOutline outline10;
    private final RoundOutline outline12;
    private final RoundOutline outline16;

    // Cached preferences & palette colors (refreshed on dataset/mode updates, 0 reads during scroll)
    private boolean cachedShowExt = true;
    private boolean cachedShowHidden = false;
    private boolean cachedShowSizes = false;
    private boolean cachedIsNight = false;
    private int cachedAccent;
    private int cachedOnAccent;
    private int cachedTertiary;
    private int cachedKoshSlate;
    private int cachedKoshMauve;
    private int cachedKoshSage;
    private int cachedKoshBrass;
    private int cachedKoshClay;

    private int viewMode = AppPrefs.VIEW_LIST;
    private boolean groupByDay = false;
    private boolean categoryMode = false;
    private OnMoreClickListener moreListener;
    private OnTileInteractionListener tileListener;

    public FileListAdapter(Context ctx) {
        this.ctx = ctx;
        this.inflater = LayoutInflater.from(ctx);

        this.dp1 = ThemeHelper.dp(ctx, 1f);
        this.dp1_5 = ThemeHelper.dp(ctx, 1.5f);
        this.dp2_5 = ThemeHelper.dp(ctx, 2.5f);
        this.dp5 = ThemeHelper.dp(ctx, 5f);
        this.dp8 = ThemeHelper.dp(ctx, 8f);
        this.dp10 = ThemeHelper.dp(ctx, 10f);
        this.dp12 = ThemeHelper.dp(ctx, 12f);
        this.dp16 = ThemeHelper.dp(ctx, 16f);
        this.dp44 = ThemeHelper.dp(ctx, 44f);
        this.dp46 = ThemeHelper.dp(ctx, 46f);
        this.dp52 = ThemeHelper.dp(ctx, 52f);
        this.dp56 = ThemeHelper.dp(ctx, 56f);
        this.gridTileSize = Math.max(ThemeHelper.dp(ctx, 108f),
                (ctx.getResources().getDisplayMetrics().widthPixels - ThemeHelper.dp(ctx, 42f)) / 3);

        this.outline8 = new RoundOutline(this.dp8);
        this.outline10 = new RoundOutline(this.dp10);
        this.outline12 = new RoundOutline(this.dp12);
        this.outline16 = new RoundOutline(this.dp16);

        refreshConfig();
    }

    public void refreshConfig() {
        cachedShowExt = AppPrefs.showFileExtensions(ctx);
        cachedShowHidden = AppPrefs.showHiddenFiles(ctx);
        cachedShowSizes = AppPrefs.showFolderSizes(ctx);
        cachedIsNight = ThemeHelper.isNightActive(ctx);
        cachedAccent = AccentPalette.getAccentColor(ctx);
        cachedOnAccent = AccentPalette.getOnAccentColor(ctx);
        cachedTertiary = ctx.getColor(R.color.text_tertiary);
        cachedKoshSlate = ctx.getColor(R.color.kosh_slate);
        cachedKoshMauve = ctx.getColor(R.color.kosh_mauve);
        cachedKoshSage = ctx.getColor(R.color.kosh_sage);
        cachedKoshBrass = ctx.getColor(R.color.kosh_brass);
        cachedKoshClay = ctx.getColor(R.color.kosh_clay);
    }

    public void setGridMode(boolean grid) {
        setViewMode(grid ? AppPrefs.VIEW_GRID : AppPrefs.VIEW_LIST);
    }

    public void setViewMode(int mode) {
        this.viewMode = mode;
        refreshConfig();
        rebuildDisplayRows();
        notifyDataSetChanged();
    }

    public int getViewMode() {
        return viewMode;
    }

    public void setGroupByDay(boolean enable) {
        this.groupByDay = enable;
        refreshConfig();
        rebuildDisplayRows();
        notifyDataSetChanged();
    }

    public void setCategoryMode(boolean enable) {
        this.categoryMode = enable;
    }

    public void setOnMoreClickListener(OnMoreClickListener listener) {
        this.moreListener = listener;
    }

    public void setOnTileInteractionListener(OnTileInteractionListener listener) {
        this.tileListener = listener;
    }

    public void setFavoritePaths(Set<String> favs) {
        favoritePaths.clear();
        if (favs != null) favoritePaths.addAll(favs);
        notifyDataSetChanged();
    }

    public void setItems(List<FileItem> newItems) {
        ThumbnailLoader.setScrollFling(false);
        refreshConfig();
        rawItems.clear();
        if (newItems != null) rawItems.addAll(newItems);
        rebuildDisplayRows();
        notifyDataSetChanged();
    }

    public String getMonthYearLabelAt(int position) {
        if (displayRows.isEmpty()) return "";
        int pos = Math.max(0, Math.min(position, displayRows.size() - 1));
        Object row = displayRows.get(pos);
        long ts = 0L;
        if (row instanceof DateGroupHeader) {
            ts = ((DateGroupHeader) row).timeMs;
        } else if (row instanceof GridRow3) {
            ts = ((GridRow3) row).timeMs;
        } else if (row instanceof FileItem) {
            ts = ((FileItem) row).lastModified;
        }
        if (ts <= 0L) return "";
        return monthYearFmt.format(new Date(ts));
    }

    private void rebuildDisplayRows() {
        displayRows.clear();
        if (!groupByDay) {
            displayRows.addAll(rawItems);
            return;
        }

        long todayStart = startOfDay(System.currentTimeMillis());
        long yesterdayStart = todayStart - 86_400_000L;

        DateGroupHeader currentHeader = null;
        List<FileItem> bucketItems = new ArrayList<>();

        for (FileItem item : rawItems) {
            String bucket;
            if (item.isDirectory) {
                bucket = "Folders";
            } else if (item.lastModified >= todayStart) {
                bucket = "Today";
            } else if (item.lastModified >= yesterdayStart) {
                bucket = "Yesterday";
            } else {
                bucket = dayFmt.format(new Date(item.lastModified));
            }

            if (currentHeader == null || !bucket.equals(currentHeader.label)) {
                flushBucket(currentHeader, bucketItems);
                currentHeader = new DateGroupHeader(bucket, item.lastModified);
                bucketItems.clear();
            }
            currentHeader.paths.add(item.path);
            bucketItems.add(item);
        }
        flushBucket(currentHeader, bucketItems);
    }

    private void flushBucket(DateGroupHeader header, List<FileItem> items) {
        if (header == null || items.isEmpty()) return;
        displayRows.add(header);
        if (viewMode == AppPrefs.VIEW_GRID) {
            int i = 0;
            while (i < items.size()) {
                GridRow3 row = new GridRow3();
                row.timeMs = items.get(i).lastModified;
                for (int c = 0; c < 3 && i < items.size(); c++, i++) {
                    row.items[c] = items.get(i);
                    row.count++;
                }
                displayRows.add(row);
            }
        } else {
            displayRows.addAll(items);
        }
    }

    private long startOfDay(long now) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public boolean isSelectionMode() {
        return !selectedPaths.isEmpty();
    }

    public int getSelectedCount() {
        return selectedPaths.size();
    }

    public long getSelectedTotalBytes() {
        long sum = 0L;
        for (FileItem item : rawItems) {
            if (selectedPaths.contains(item.path) && !item.isDirectory) {
                sum += item.size;
            }
        }
        return sum;
    }

    public List<String> getSelectedPaths() {
        return new ArrayList<>(selectedPaths);
    }

    public void toggleSelection(String path) {
        if (selectedPaths.contains(path)) selectedPaths.remove(path);
        else selectedPaths.add(path);
        notifyDataSetChanged();
    }

    public void toggleGroupSelection(List<String> paths) {
        if (paths == null || paths.isEmpty()) return;
        boolean allSelected = true;
        for (String p : paths) {
            if (!selectedPaths.contains(p)) {
                allSelected = false;
                break;
            }
        }
        if (allSelected) {
            selectedPaths.removeAll(paths);
        } else {
            selectedPaths.addAll(paths);
        }
        notifyDataSetChanged();
        if (tileListener != null) tileListener.onSelectionChanged();
    }

    public void selectAll() {
        if (selectedPaths.size() == rawItems.size()) {
            selectedPaths.clear();
        } else {
            selectedPaths.clear();
            for (FileItem item : rawItems) selectedPaths.add(item.path);
        }
        notifyDataSetChanged();
    }

    public void clearSelection() {
        selectedPaths.clear();
        notifyDataSetChanged();
    }

    public FileItem getFileItemAt(int position) {
        if (position < 0 || position >= displayRows.size()) return null;
        Object o = displayRows.get(position);
        return (o instanceof FileItem) ? (FileItem) o : null;
    }

    @Override
    public int getCount() {
        return displayRows.size();
    }

    @Override
    public FileItem getItem(int position) {
        return getFileItemAt(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getViewTypeCount() {
        return 3;
    }

    @Override
    public int getItemViewType(int position) {
        Object o = displayRows.get(position);
        if (o instanceof DateGroupHeader) return TYPE_HEADER;
        if (o instanceof GridRow3) return TYPE_GRID_ROW;
        return TYPE_ITEM;
    }

    @Override
    public boolean isEnabled(int position) {
        return displayRows.get(position) instanceof FileItem;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        Object rowObj = displayRows.get(position);
        if (rowObj instanceof DateGroupHeader) {
            return bindHeaderView((DateGroupHeader) rowObj, convertView, parent);
        }
        if (rowObj instanceof GridRow3) {
            return bindGridRow3((GridRow3) rowObj, convertView, parent);
        }
        return bindSingleItemView((FileItem) rowObj, convertView, parent, viewMode);
    }

    private View bindHeaderView(DateGroupHeader header, View convertView, ViewGroup parent) {
        View v = convertView;
        HeaderHolder h;
        if (v != null && v.getTag() instanceof HeaderHolder) {
            h = (HeaderHolder) v.getTag();
        } else {
            v = inflater.inflate(R.layout.item_day_header, parent, false);
            h = new HeaderHolder(v);
            v.setTag(h);
            if (h.btnCheck != null) {
                final HeaderHolder holderRef = h;
                h.btnCheck.setOnClickListener(view -> {
                    if (holderRef.boundHeader != null) {
                        toggleGroupSelection(holderRef.boundHeader.paths);
                    }
                });
            }
        }

        h.boundHeader = header;
        if (h.tvDay != null) {
            h.tvDay.setText(header.label);
        }

        boolean allSel = !header.paths.isEmpty();
        if (!selectedPaths.isEmpty()) {
            for (String p : header.paths) {
                if (!selectedPaths.contains(p)) {
                    allSel = false;
                    break;
                }
            }
        } else {
            allSel = false;
        }

        int selState = allSel ? 1 : 0;
        if (h.lastSelState != selState || h.lastAccent != cachedAccent) {
            h.lastSelState = selState;
            h.lastAccent = cachedAccent;
            if (allSel) {
                h.ring.setColor(cachedAccent);
                h.ring.setStroke(0, 0);
                if (h.ivCheck != null) {
                    h.ivCheck.setColorFilter(cachedOnAccent);
                    h.ivCheck.setAlpha(1f);
                }
            } else {
                h.ring.setColor(0x00000000);
                h.ring.setStroke(dp1_5, cachedTertiary);
                if (h.ivCheck != null) {
                    h.ivCheck.setColorFilter(cachedTertiary);
                    h.ivCheck.setAlpha(0.75f);
                }
            }
        }
        return v;
    }

    private View bindGridRow3(GridRow3 row, View convertView, ViewGroup parent) {
        LinearLayout rowLayout;
        GridRowHolder rowHolder;
        if (convertView instanceof LinearLayout && convertView.getTag() instanceof GridRowHolder) {
            rowLayout = (LinearLayout) convertView;
            rowHolder = (GridRowHolder) convertView.getTag();
        } else {
            rowLayout = new LinearLayout(ctx);
            rowLayout.setOrientation(LinearLayout.HORIZONTAL);
            rowLayout.setPadding(0, 0, 0, dp5);
            rowHolder = new GridRowHolder();
            for (int c = 0; c < 3; c++) {
                View cell = inflater.inflate(R.layout.item_file_grid, rowLayout, false);
                ItemHolder ih = createItemHolder(cell, R.layout.item_file_grid);
                cell.setTag(ih);
                final ItemHolder cellHolderRef = ih;
                cell.setOnClickListener(v -> {
                    if (tileListener != null && cellHolderRef.boundItem != null) {
                        tileListener.onTileClick(cellHolderRef.boundItem);
                    }
                });
                cell.setOnLongClickListener(v -> {
                    if (tileListener != null && cellHolderRef.boundItem != null) {
                        tileListener.onTileLongClick(cellHolderRef.boundItem);
                    }
                    return true;
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, gridTileSize, 1f);
                if (c < 2) lp.rightMargin = dp5;
                rowLayout.addView(cell, lp);
                rowHolder.cells[c] = cell;
                rowHolder.holders[c] = ih;
            }
            rowLayout.setTag(rowHolder);
        }

        for (int c = 0; c < 3; c++) {
            View cell = rowHolder.cells[c];
            ItemHolder ih = rowHolder.holders[c];
            if (c < row.count && row.items[c] != null) {
                if (cell.getVisibility() != View.VISIBLE) cell.setVisibility(View.VISIBLE);
                bindItemHolder(row.items[c], ih, AppPrefs.VIEW_GRID);
            } else {
                ih.boundItem = null;
                if (cell.getVisibility() != View.INVISIBLE) cell.setVisibility(View.INVISIBLE);
            }
        }
        return rowLayout;
    }

    private ItemHolder createItemHolder(View v, int layoutRes) {
        ItemHolder h = new ItemHolder(v, layoutRes, dp12);
        if (h.btnMore != null) {
            h.btnMore.setOnClickListener(view -> {
                if (moreListener != null && h.boundItem != null) {
                    moreListener.onMoreClick(h.boundItem);
                }
            });
        }
        return h;
    }

    private View bindSingleItemView(FileItem item, View convertView, ViewGroup parent, int effectiveMode) {
        int layoutRes = effectiveMode == AppPrefs.VIEW_GRID
                ? R.layout.item_file_grid
                : (effectiveMode == AppPrefs.VIEW_COMPACT ? R.layout.item_file_compact : R.layout.item_file_row);

        View v = convertView;
        ItemHolder h = null;
        if (v != null && v.getTag() instanceof ItemHolder) {
            ItemHolder existing = (ItemHolder) v.getTag();
            if (existing.layoutRes == layoutRes) {
                h = existing;
            }
        }
        if (h == null) {
            v = inflater.inflate(layoutRes, parent, false);
            h = createItemHolder(v, layoutRes);
            v.setTag(h);
        }
        bindItemHolder(item, h, effectiveMode);
        return v;
    }

    private void bindItemHolder(FileItem item, ItemHolder h, int effectiveMode) {
        h.boundItem = item;
        boolean selected = !selectedPaths.isEmpty() && selectedPaths.contains(item.path);
        boolean fav = !favoritePaths.isEmpty() && favoritePaths.contains(item.path);

        String displayName = item.name;
        if (!item.isDirectory && !cachedShowExt && displayName != null) {
            int dot = displayName.lastIndexOf('.');
            if (dot > 0) displayName = displayName.substring(0, dot);
        }
        if (h.tvName != null) h.tvName.setText(displayName);

        boolean isVisualMedia = !item.isDirectory && (item.isImage() || item.isVideo());
        boolean hasThumb = h.ivThumb != null && ThumbnailLoader.supportsThumbnail(item);
        boolean fullBleedGrid = (effectiveMode == AppPrefs.VIEW_GRID) && isVisualMedia && hasThumb;

        if (h.tvMeta != null) {
            if (effectiveMode == AppPrefs.VIEW_GRID) {
                if (!fullBleedGrid) {
                    if (item.isDirectory) {
                        int c = item.childCount >= 0 ? item.childCount : FolderCountCache.getCachedFast(item.path, cachedShowHidden);
                        h.tvMeta.setTag(item.path);
                        h.tvMeta.setText(c >= 0 ? (c + (c == 1 ? " item" : " items")) : "Folder");
                        if (c < 0) {
                            final TextView mv = h.tvMeta;
                            final String dp = item.path;
                            FolderCountCache.computeAsync(dp, cachedShowHidden, (p, count) -> {
                                if (dp.equals(mv.getTag())) mv.setText(count + (count == 1 ? " item" : " items"));
                            });
                        }
                    } else {
                        h.tvMeta.setTag(null);
                        h.tvMeta.setText(FormatUtils.formatSize(item.size));
                    }
                }
            } else {
                h.tvMeta.setTag(item.path);
                if (item.isDirectory) {
                    final boolean showHidden = cachedShowHidden;
                    final boolean showSizes = cachedShowSizes;
                    final int knownCount = item.childCount >= 0
                            ? item.childCount
                            : FolderCountCache.getCachedFast(item.path, showHidden);
                    final String baseCount = knownCount >= 0
                            ? (knownCount + (knownCount == 1 ? " item" : " items"))
                            : "Folder";
                    final TextView metaView = h.tvMeta;
                    final String dirPath = item.path;

                    if (showSizes) {
                        FolderSizeCache.FolderStats cached = FolderSizeCache.getCached(dirPath);
                        if (cached != null) {
                            metaView.setText(baseCount + " · " + FormatUtils.formatSize(cached.totalBytes));
                        } else {
                            metaView.setText(baseCount);
                            FolderSizeCache.computeAsync(dirPath, (p, stats) -> {
                                if (dirPath.equals(metaView.getTag())) {
                                    int cNow = FolderCountCache.getCachedFast(dirPath, showHidden);
                                    String cTxt = cNow >= 0 ? (cNow + (cNow == 1 ? " item" : " items")) : baseCount;
                                    metaView.setText(cTxt + " · " + FormatUtils.formatSize(stats.totalBytes));
                                }
                            });
                        }
                    } else {
                        metaView.setText(baseCount);
                    }

                    if (knownCount < 0) {
                        FolderCountCache.computeAsync(dirPath, showHidden, (p, count) -> {
                            if (dirPath.equals(metaView.getTag())) {
                                String cTxt = count + (count == 1 ? " item" : " items");
                                if (showSizes) {
                                    FolderSizeCache.FolderStats st = FolderSizeCache.getCached(dirPath);
                                    metaView.setText(st != null ? (cTxt + " · " + FormatUtils.formatSize(st.totalBytes)) : cTxt);
                                } else {
                                    metaView.setText(cTxt);
                                }
                            }
                        });
                    }
                } else {
                    String dateStr = categoryMode
                            ? FormatUtils.formatRelativeOrShortDate(item.lastModified)
                            : FormatUtils.formatDate(item.lastModified);
                    h.tvMeta.setText(FormatUtils.formatSize(item.size) + " · " + dateStr);
                }
            }
        }

        if (h.gridRoot != null) {
            int targetRadius = fullBleedGrid ? dp12 : dp16;
            if (h.lastGridRadius != targetRadius) {
                h.lastGridRadius = targetRadius;
                h.gridRoot.setOutlineProvider(fullBleedGrid ? outline12 : outline16);
            }
            int targetBgMode = fullBleedGrid
                    ? (selected ? BG_MEDIA_SELECTED : BG_MEDIA_NORMAL)
                    : (selected ? BG_CARD_SELECTED : BG_CARD_NORMAL);
            if (h.lastRootBgMode != targetBgMode
                    || h.lastRootBgAccent != cachedAccent
                    || h.lastRootBgNight != cachedIsNight) {
                h.lastRootBgMode = targetBgMode;
                h.lastRootBgAccent = cachedAccent;
                h.lastRootBgNight = cachedIsNight;
                if (fullBleedGrid) {
                    h.mediaBg.setCornerRadius(dp12);
                    h.mediaBg.setColor(cachedIsNight ? 0xFF1E2220 : 0xFFD2DAD6);
                    if (selected) {
                        h.mediaBg.setStroke(dp2_5, cachedAccent);
                    } else {
                        h.mediaBg.setStroke(0, 0);
                    }
                    h.gridRoot.setBackground(h.mediaBg);
                } else {
                    h.gridRoot.setBackgroundResource(selected ? R.drawable.bg_selected_row : R.drawable.bg_flagship_card);
                }
            }
        }

        if (h.gridIconBlock != null) {
            int vis = fullBleedGrid ? View.GONE : View.VISIBLE;
            if (h.gridIconBlock.getVisibility() != vis) h.gridIconBlock.setVisibility(vis);
        }

        boolean isPdfFile = item.isPdf;
        boolean isApkFile = item.isApk;
        boolean isPdfCard = isPdfFile && (effectiveMode == AppPrefs.VIEW_LIST || effectiveMode == AppPrefs.VIEW_GRID);
        boolean isGridBadgeThumb = (effectiveMode == AppPrefs.VIEW_GRID) && !fullBleedGrid && hasThumb && h.ivGridBadgeThumb != null;

        if (h.badgeIcon != null) {
            if (effectiveMode == AppPrefs.VIEW_LIST) {
                int targetW = isPdfCard ? dp56 : dp44;
                if (h.lastBadgeW != targetW) {
                    h.lastBadgeW = targetW;
                    ViewGroup.LayoutParams blp = h.badgeIcon.getLayoutParams();
                    if (blp != null && (blp.width != targetW || blp.height != dp44)) {
                        blp.width = targetW;
                        blp.height = dp44;
                        h.badgeIcon.setLayoutParams(blp);
                    }
                }
            } else if (effectiveMode == AppPrefs.VIEW_GRID) {
                int targetW = isPdfCard ? dp52 : dp46;
                if (h.lastBadgeW != targetW) {
                    h.lastBadgeW = targetW;
                    ViewGroup.LayoutParams blp = h.badgeIcon.getLayoutParams();
                    if (blp != null && (blp.width != targetW || blp.height != dp46)) {
                        blp.width = targetW;
                        blp.height = dp46;
                        h.badgeIcon.setLayoutParams(blp);
                    }
                }
            }
        }

        if (h.ivIcon != null) {
            int iconRes = resolveKoshIcon(item);
            int iconTint = resolveKoshTint(item);
            if (h.lastIconRes != iconRes) {
                h.lastIconRes = iconRes;
                h.ivIcon.setImageResource(iconRes);
            }
            if (h.badgeIcon != null) {
                int targetBadgeMode = isPdfCard ? BADGE_PDF
                        : (isGridBadgeThumb && isApkFile ? BADGE_APK : BADGE_NORMAL);
                if (h.lastBadgeMode != targetBadgeMode || h.lastBadgeTint != iconTint || h.lastBadgeNight != cachedIsNight) {
                    h.lastBadgeMode = targetBadgeMode;
                    h.lastBadgeTint = iconTint;
                    h.lastBadgeNight = cachedIsNight;
                    if (targetBadgeMode == BADGE_PDF) {
                        h.badgeIcon.setPadding(dp1, dp1, dp1, dp1);
                        h.badgeIcon.setBackgroundResource(R.drawable.bg_pdf_paper_card);
                        h.ivIcon.setColorFilter(iconTint);
                    } else if (targetBadgeMode == BADGE_APK) {
                        h.badgeIcon.setPadding(0, 0, 0, 0);
                        h.badgeIcon.setBackground(null);
                        h.ivIcon.setColorFilter(iconTint);
                    } else {
                        h.badgeIcon.setPadding(0, 0, 0, 0);
                        int fillAlpha = cachedIsNight ? 38 : 28;
                        int rimAlpha = cachedIsNight ? 68 : 48;
                        h.badgeBg.setColor(ThemeHelper.withAlpha(iconTint, fillAlpha));
                        h.badgeBg.setStroke(dp1, ThemeHelper.withAlpha(iconTint, rimAlpha));
                        h.badgeIcon.setBackground(h.badgeBg);
                        h.ivIcon.setColorFilter(iconTint);
                    }
                }
                if (effectiveMode == AppPrefs.VIEW_GRID) {
                    int bVis = fullBleedGrid ? View.GONE : View.VISIBLE;
                    if (h.badgeIcon.getVisibility() != bVis) h.badgeIcon.setVisibility(bVis);
                }
            } else if (h.lastBadgeTint != iconTint) {
                h.lastBadgeTint = iconTint;
                h.ivIcon.setColorFilter(iconTint);
            }
            if (h.ivIcon.getVisibility() != View.VISIBLE) h.ivIcon.setVisibility(View.VISIBLE);
        }

        if (h.ivThumb != null) {
            if (h.gridRoot == null) {
                int targetThumbRadius = isPdfCard ? dp8 : dp10;
                if (h.lastThumbRadius != targetThumbRadius) {
                    h.lastThumbRadius = targetThumbRadius;
                    h.ivThumb.setOutlineProvider(isPdfCard ? outline8 : outline10);
                }
            }
            if (effectiveMode == AppPrefs.VIEW_GRID) {
                if (fullBleedGrid) {
                    if (h.ivThumb.getVisibility() != View.VISIBLE) h.ivThumb.setVisibility(View.VISIBLE);
                    ThumbnailLoader.load(item.path, item.mimeType, h.ivThumb, null);
                } else {
                    if (h.ivThumb.getVisibility() != View.GONE) h.ivThumb.setVisibility(View.GONE);
                    ThumbnailLoader.load(null, null, h.ivThumb, null);
                }
            } else if (hasThumb) {
                ThumbnailLoader.load(item.path, item.mimeType, h.ivThumb, h.ivIcon);
            } else {
                ThumbnailLoader.load(null, null, h.ivThumb, h.ivIcon);
            }
        }

        if (h.ivGridBadgeThumb != null) {
            if (isGridBadgeThumb) {
                int targetR = isPdfCard ? dp8 : dp10;
                if (h.lastGridBadgeRadius != targetR) {
                    h.lastGridBadgeRadius = targetR;
                    h.ivGridBadgeThumb.setOutlineProvider(isPdfCard ? outline8 : outline10);
                }
                int targetScale = isApkFile ? 1 : 2;
                if (h.lastGridBadgeScale != targetScale) {
                    h.lastGridBadgeScale = targetScale;
                    h.ivGridBadgeThumb.setScaleType(isApkFile
                            ? ImageView.ScaleType.FIT_CENTER
                            : ImageView.ScaleType.CENTER_CROP);
                }
                ThumbnailLoader.load(item.path, item.mimeType, h.ivGridBadgeThumb, h.ivIcon);
            } else {
                ThumbnailLoader.load(null, null, h.ivGridBadgeThumb, h.ivIcon);
            }
        }

        if (h.tvBadge != null) {
            if (fullBleedGrid && item.isVideo()) {
                ThumbnailLoader.loadVideoDuration(item.path, h.tvBadge);
            } else {
                h.tvBadge.setTag(null);
                if (h.tvBadge.getVisibility() != View.GONE) h.tvBadge.setVisibility(View.GONE);
            }
        }

        if (h.ivCheck != null) {
            int chkVis = selected ? View.VISIBLE : View.GONE;
            if (h.ivCheck.getVisibility() != chkVis) h.ivCheck.setVisibility(chkVis);
            if (selected && (!h.checkBgAttached || h.lastCheckAccent != cachedAccent)) {
                h.checkBgAttached = true;
                h.lastCheckAccent = cachedAccent;
                h.checkBg.setColor(cachedAccent);
                h.checkBg.setStroke(dp1_5, 0xFFFFFFFF);
                h.ivCheck.setBackground(h.checkBg);
                h.ivCheck.setColorFilter(cachedOnAccent);
            }
        }

        if (h.ivStar != null) {
            int starVis = fav ? View.VISIBLE : View.GONE;
            if (h.ivStar.getVisibility() != starVis) h.ivStar.setVisibility(starVis);
        }

        if (effectiveMode != AppPrefs.VIEW_GRID) {
            int targetBg = selected ? BG_CARD_SELECTED : BG_CARD_NORMAL;
            if (h.lastRootBgMode != targetBg) {
                h.lastRootBgMode = targetBg;
                h.root.setBackgroundResource(selected ? R.drawable.bg_selected_row : R.drawable.bg_flagship_card);
            }
        }

        if (h.btnMore != null) {
            int moreVis = isSelectionMode() ? View.GONE : View.VISIBLE;
            if (h.btnMore.getVisibility() != moreVis) h.btnMore.setVisibility(moreVis);
        }
    }

    /**
     * Scroll-ahead thumbnail pre-warmer: silently decodes the next 2 rows into L1 RAM cache
     * in the direction of travel so incoming tiles render at 0ms with zero pop-in or jank.
     */
    public void prefetchAhead(int firstVisible, int visibleCount, boolean scrollingDown) {
        if (displayRows.isEmpty() || ThumbnailLoader.isScrollFlinging()) return;
        int total = displayRows.size();
        int lookAhead = (viewMode == AppPrefs.VIEW_GRID && !groupByDay) ? 6 : 3;
        int start = scrollingDown ? (firstVisible + visibleCount) : Math.max(0, firstVisible - lookAhead);
        int end = scrollingDown ? Math.min(total, start + lookAhead) : Math.max(0, firstVisible);
        for (int i = start; i < end; i++) {
            Object row = displayRows.get(i);
            if (row instanceof GridRow3) {
                GridRow3 gr = (GridRow3) row;
                for (int c = 0; c < gr.count; c++) {
                    FileItem fi = gr.items[c];
                    if (fi != null && !fi.isDirectory && ThumbnailLoader.supportsThumbnail(fi)) {
                        ThumbnailLoader.prefetch(fi.path, fi.mimeType);
                    }
                }
            } else if (row instanceof FileItem) {
                FileItem fi = (FileItem) row;
                if (!fi.isDirectory && ThumbnailLoader.supportsThumbnail(fi)) {
                    ThumbnailLoader.prefetch(fi.path, fi.mimeType);
                }
            }
        }
    }

    private int resolveKoshIcon(FileItem item) {
        if (item.isDirectory) return R.drawable.ic_kosh_folder;
        if (item.isImageFlag) return R.drawable.ic_kosh_image;
        if (item.isVideoFlag) return R.drawable.ic_kosh_film;
        if (item.isAudioFlag) return R.drawable.ic_kosh_music;
        if (item.isArchive) return R.drawable.ic_kosh_archive;
        if (item.isApk) return R.drawable.ic_kosh_apk;
        return R.drawable.ic_kosh_file;
    }

    private int resolveKoshTint(FileItem item) {
        if (item.isDirectory) return cachedAccent;
        if (item.isImageFlag) return cachedKoshSlate;
        if (item.isVideoFlag) return cachedKoshMauve;
        if (item.isAudioFlag) return cachedKoshSage;
        if (item.isArchive) return cachedKoshBrass;
        if (item.isApk) return cachedKoshSage;
        return cachedKoshClay;
    }
}
