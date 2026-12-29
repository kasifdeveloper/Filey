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
import com.filey.manager.util.FileyThemeEngine;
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
    private static final int BADGE_GRID_DIR = 4;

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

        final View vRowDivider;
        final GradientDrawable badgeBg;
        final GradientDrawable mediaBg;
        final GradientDrawable checkBg;
        final GradientDrawable rowCardBg;
        final GradientDrawable rowRippleMask;
        final android.graphics.drawable.RippleDrawable rowRippleBg;
        final GradientDrawable selectedCardBg;
        final GradientDrawable selectedRippleMask;
        final android.graphics.drawable.RippleDrawable selectedRippleBg;
        final android.graphics.drawable.InsetDrawable selectedInsetBg;
        final int selectedPadV;
        int lastCornerMask = -1;
        boolean lastSelected = false;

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
            this.vRowDivider = v.findViewById(R.id.v_row_divider);
            this.rowCardBg = new GradientDrawable();
            this.rowCardBg.setShape(GradientDrawable.RECTANGLE);
            this.rowRippleMask = new GradientDrawable();
            this.rowRippleMask.setShape(GradientDrawable.RECTANGLE);
            this.rowRippleMask.setColor(0xFFFFFFFF);
            boolean nightInit = ThemeHelper.isNightActive(v.getContext());
            int ripCol = nightInit ? 0x16FFFFFF : 0x10000000;
            this.rowRippleBg = new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(ripCol), this.rowCardBg, this.rowRippleMask);
            // Independent selected-pill drawable stack so InsetDrawable bounds/callback
            // can never be corrupted by swapping between unselected and selected states.
            this.selectedCardBg = new GradientDrawable();
            this.selectedCardBg.setShape(GradientDrawable.RECTANGLE);
            this.selectedRippleMask = new GradientDrawable();
            this.selectedRippleMask.setShape(GradientDrawable.RECTANGLE);
            this.selectedRippleMask.setColor(0xFFFFFFFF);
            this.selectedRippleBg = new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(ripCol), this.selectedCardBg, this.selectedRippleMask);
            this.selectedPadV = ThemeHelper.dp(v.getContext(), 3);
            this.selectedInsetBg = new android.graphics.drawable.InsetDrawable(
                    this.selectedRippleBg, 0, this.selectedPadV, 0, this.selectedPadV);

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
            this.badgeBg.setCornerRadius(Math.round(dp12 * 1.25f));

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
    private final RoundOutline outline14;
    private final RoundOutline outline16;

    // Cached preferences & palette colors (refreshed on dataset/mode updates, 0 reads during scroll)
    private boolean cachedShowExt = true;
    private boolean cachedShowHidden = false;
    private boolean cachedShowSizes = false;
    private boolean cachedIsNight = false;
    private boolean deferAsyncMeta = false;
    private final java.util.List<Runnable> deferredMetaTasks = new java.util.ArrayList<>();

    public void setDeferAsyncMeta(boolean defer) {
        this.deferAsyncMeta = defer;
        if (defer) deferredMetaTasks.clear();
    }

    public void flushDeferredMeta() {
        this.deferAsyncMeta = false;
        if (deferredMetaTasks.isEmpty()) return;
        java.util.List<Runnable> batch = new java.util.ArrayList<>(deferredMetaTasks);
        deferredMetaTasks.clear();
        for (Runnable r : batch) {
            try { r.run(); } catch (Throwable ignored) {}
        }
    }

    private void runOrDeferMeta(Runnable task) {
        if (deferAsyncMeta) {
            deferredMetaTasks.add(task);
        } else {
            task.run();
        }
    }

    private static int blendRgb(int base, int overlay, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(((base >> 16) & 0xFF) * inv + ((overlay >> 16) & 0xFF) * ratio);
        int g = Math.round(((base >> 8) & 0xFF) * inv + ((overlay >> 8) & 0xFF) * ratio);
        int b = Math.round((base & 0xFF) * inv + (overlay & 0xFF) * ratio);
        return (0xFF << 24) | (Math.min(255, Math.max(0, r)) << 16)
                | (Math.min(255, Math.max(0, g)) << 8) | Math.min(255, Math.max(0, b));
    }
    private int cachedAccent;
    private int cachedOnAccent;
    private int cachedPrimary;
    private int cachedTertiary;
    private int cachedCardBg;
    private int cachedSelectedBg;
    private int dp28;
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
        this.dp28 = ThemeHelper.dp(ctx, 28f);
        this.dp44 = ThemeHelper.dp(ctx, 44f);
        this.dp46 = ThemeHelper.dp(ctx, 46f);
        this.dp52 = ThemeHelper.dp(ctx, 52f);
        this.dp56 = ThemeHelper.dp(ctx, 56f);
        this.gridTileSize = Math.max(ThemeHelper.dp(ctx, 108f),
                (ctx.getResources().getDisplayMetrics().widthPixels - ThemeHelper.dp(ctx, 42f)) / 3);

        this.outline8 = new RoundOutline(this.dp8);
        this.outline10 = new RoundOutline(this.dp10);
        this.outline12 = new RoundOutline(this.dp12);
        this.outline14 = new RoundOutline(ThemeHelper.dp(ctx, 14f));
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
        cachedPrimary = ctx.getColor(R.color.text_primary);
        cachedTertiary = ctx.getColor(R.color.text_tertiary);
        cachedCardBg = ctx.getColor(R.color.fy_card);
        cachedSelectedBg = AccentPalette.getSoftBg(ctx);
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

    public String getFastScrollLabelAt(int position, int sortMode) {
        if (displayRows.isEmpty()) return "";
        int pos = Math.max(0, Math.min(position, displayRows.size() - 1));
        Object row = displayRows.get(pos);
        if (row instanceof DateGroupHeader) {
            String t = ((DateGroupHeader) row).label;
            return t != null ? t : "";
        }
        if (!groupByDay && row instanceof FileItem) {
            FileItem fi = (FileItem) row;
            if (sortMode == com.filey.manager.engine.StorageEngine.SORT_NAME_ASC
                    || sortMode == com.filey.manager.engine.StorageEngine.SORT_NAME_DESC) {
                String n = fi.name;
                if (n != null && !n.isEmpty()) {
                    char ch = Character.toUpperCase(n.charAt(0));
                    return Character.isLetter(ch) ? String.valueOf(ch) : "#";
                }
            } else if (sortMode == com.filey.manager.engine.StorageEngine.SORT_SIZE_DESC) {
                return fi.isDirectory ? "Folder" : FormatUtils.formatSize(fi.size);
            }
        }
        return getMonthYearLabelAt(pos);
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
        boolean prevIsFile = (position > 0) && (displayRows.get(position - 1) instanceof FileItem);
        boolean nextIsFile = (position < displayRows.size() - 1) && (displayRows.get(position + 1) instanceof FileItem);
        boolean prevSelected = prevIsFile && !selectedPaths.isEmpty()
                && selectedPaths.contains(((FileItem) displayRows.get(position - 1)).path);
        boolean nextSelected = nextIsFile && !selectedPaths.isEmpty()
                && selectedPaths.contains(((FileItem) displayRows.get(position + 1)).path);
        boolean isFirst = !prevIsFile || prevSelected;
        boolean isLast = !nextIsFile || nextSelected;
        return bindSingleItemView((FileItem) rowObj, convertView, parent, viewMode, isFirst, isLast);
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
        int prevState = h.lastSelState;
        if (h.lastSelState != selState || h.lastAccent != cachedAccent) {
            h.lastSelState = selState;
            h.lastAccent = cachedAccent;
            if (allSel) {
                h.ring.setColor(cachedAccent);
                h.ring.setStroke(dp1_5, ThemeHelper.withAlpha(cachedAccent, 90));
                if (h.ivCheck != null) {
                    h.ivCheck.setColorFilter(ThemeHelper.contrastColorFor(cachedAccent));
                    h.ivCheck.setAlpha(1f);
                }
                if (prevState == 0) {
                    ThemeHelper.popInCheck(h.circleTarget);
                }
            } else {
                h.ring.setColor(ctx.getColor(R.color.fy_ring_overlay));
                h.ring.setStroke(dp1_5, ThemeHelper.withAlpha(ctx.getColor(R.color.text_secondary), 165));
                if (h.ivCheck != null) {
                    h.ivCheck.setColorFilter(ctx.getColor(R.color.text_secondary));
                    h.ivCheck.setAlpha(0.72f);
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
                bindItemHolder(row.items[c], ih, AppPrefs.VIEW_GRID, true, true);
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

    private View bindSingleItemView(FileItem item, View convertView, ViewGroup parent, int effectiveMode,
                                    boolean isFirst, boolean isLast) {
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
        bindItemHolder(item, h, effectiveMode, isFirst, isLast);
        return v;
    }

    private void bindItemHolder(FileItem item, ItemHolder h, int effectiveMode,
                                boolean isFirst, boolean isLast) {
        boolean selected = !selectedPaths.isEmpty() && selectedPaths.contains(item.path);
        boolean sameItemListFastPath = (h.boundItem == item) && (effectiveMode != AppPrefs.VIEW_GRID);
        if ((h.boundItem != item || h.lastSelected != selected) && h.root != null) {
            h.root.setPressed(false);
            h.root.jumpDrawablesToCurrentState();
        }
        h.boundItem = item;
        h.lastSelected = selected;
        boolean fav = !favoritePaths.isEmpty() && favoritePaths.contains(item.path);

        if (!sameItemListFastPath) {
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
                            runOrDeferMeta(() -> FolderSizeCache.computeAsync(dirPath, (p, stats) -> {
                                if (dirPath.equals(metaView.getTag())) {
                                    int cNow = FolderCountCache.getCachedFast(dirPath, showHidden);
                                    String cTxt = cNow >= 0 ? (cNow + (cNow == 1 ? " item" : " items")) : baseCount;
                                    metaView.setText(cTxt + " · " + FormatUtils.formatSize(stats.totalBytes));
                                }
                            }));
                        }
                    } else {
                        metaView.setText(baseCount);
                    }

                    if (knownCount < 0) {
                        runOrDeferMeta(() -> FolderCountCache.computeAsync(dirPath, showHidden, (p, count) -> {
                            if (dirPath.equals(metaView.getTag())) {
                                String cTxt = count + (count == 1 ? " item" : " items");
                                if (showSizes) {
                                    FolderSizeCache.FolderStats st = FolderSizeCache.getCached(dirPath);
                                    metaView.setText(st != null ? (cTxt + " · " + FormatUtils.formatSize(st.totalBytes)) : cTxt);
                                } else {
                                    metaView.setText(cTxt);
                                }
                            }
                        }));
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
            int targetRadius = fullBleedGrid ? outline14.radius : dp16;
            if (h.lastGridRadius != targetRadius) {
                h.lastGridRadius = targetRadius;
                h.gridRoot.setOutlineProvider(fullBleedGrid ? outline14 : outline16);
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
                    h.mediaBg.setColor(ctx.getColor(R.color.fy_media_placeholder));
                    if (selected) {
                        h.mediaBg.setStroke(dp2_5, cachedAccent);
                    } else {
                        h.mediaBg.setStroke(0, 0);
                    }
                    h.gridRoot.setBackground(h.mediaBg);
                } else {
                    if (selected) {
                        h.gridRoot.setBackground(FileyThemeEngine.rounded(ctx, cachedSelectedBg, 28f));
                    } else {
                        h.gridRoot.setBackgroundResource(R.drawable.bg_fy_card_28);
                    }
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
                if (h.lastBadgeW != dp44) {
                    h.lastBadgeW = dp44;
                    ViewGroup.LayoutParams blp = h.badgeIcon.getLayoutParams();
                    if (blp != null && (blp.width != dp44 || blp.height != dp44)) {
                        blp.width = dp44;
                        blp.height = dp44;
                        h.badgeIcon.setLayoutParams(blp);
                    }
                }
            } else if (effectiveMode == AppPrefs.VIEW_GRID) {
                if (h.lastBadgeW != dp46) {
                    h.lastBadgeW = dp46;
                    ViewGroup.LayoutParams blp = h.badgeIcon.getLayoutParams();
                    if (blp != null && (blp.width != dp46 || blp.height != dp46)) {
                        blp.width = dp46;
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
                        : (isGridBadgeThumb && isApkFile ? BADGE_APK
                        : (effectiveMode == AppPrefs.VIEW_GRID && item.isDirectory ? BADGE_GRID_DIR : BADGE_NORMAL));
                if (h.lastBadgeMode != targetBadgeMode || h.lastBadgeTint != iconTint || h.lastBadgeNight != cachedIsNight) {
                    h.lastBadgeMode = targetBadgeMode;
                    h.lastBadgeTint = iconTint;
                    h.lastBadgeNight = cachedIsNight;
                    if (targetBadgeMode == BADGE_PDF) {
                        h.badgeIcon.setPadding(dp1, dp1, dp1, dp1);
                        h.badgeIcon.setBackgroundResource(R.drawable.bg_pdf_paper_card);
                        h.ivIcon.setColorFilter(iconTint);
                    } else if (targetBadgeMode == BADGE_APK || targetBadgeMode == BADGE_GRID_DIR) {
                        h.badgeIcon.setPadding(0, 0, 0, 0);
                        h.badgeIcon.setBackground(null);
                        h.ivIcon.setColorFilter(iconTint);
                    } else {
                        h.badgeIcon.setPadding(0, 0, 0, 0);
                        h.badgeBg.setColor(resolveFyBadgeBg(item, iconTint));
                        h.badgeBg.setStroke(0, 0);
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

        } // end !sameItemListFastPath

        if (h.ivCheck != null) {
            boolean showUnselectedRing = isSelectionMode();
            int chkVis = (selected || showUnselectedRing) ? View.VISIBLE : View.GONE;
            if (h.ivCheck.getVisibility() != chkVis) h.ivCheck.setVisibility(chkVis);
            if (selected) {
                boolean wasAttached = h.checkBgAttached;
                h.checkBgAttached = true;
                h.lastCheckAccent = cachedAccent;
                h.checkBg.setColor(cachedAccent);
                if (effectiveMode == AppPrefs.VIEW_GRID) {
                    h.checkBg.setStroke(dp1_5, 0xFFFFFFFF);
                } else {
                    h.checkBg.setStroke(0, 0);
                }
                h.ivCheck.setBackground(h.checkBg);
                h.ivCheck.setImageResource(R.drawable.ic_fl_check);
                h.ivCheck.setColorFilter(ThemeHelper.contrastColorFor(cachedAccent));
                if (!wasAttached) {
                    ThemeHelper.popInCheck(h.ivCheck);
                }
            } else if (showUnselectedRing) {
                h.checkBgAttached = false;
                if (effectiveMode == AppPrefs.VIEW_GRID) {
                    h.checkBg.setColor(0x5C000000);
                    h.checkBg.setStroke(dp1_5, 0xF0FFFFFF);
                } else {
                    h.checkBg.setColor(ctx.getColor(R.color.fy_ring_overlay));
                    h.checkBg.setStroke(dp1_5, ThemeHelper.withAlpha(ctx.getColor(R.color.text_secondary), 165));
                }
                h.ivCheck.setBackground(h.checkBg);
                h.ivCheck.setImageDrawable(null);
            }
        }

        if (h.ivStar != null) {
            int starVis = fav ? View.VISIBLE : View.GONE;
            if (h.ivStar.getVisibility() != starVis) h.ivStar.setVisibility(starVis);
        }

        if (effectiveMode != AppPrefs.VIEW_GRID) {
            boolean selMode = isSelectionMode();
            int cornerMask = (isFirst ? 1 : 0) | (isLast ? 2 : 0) | (selected ? 4 : 0) | (selMode ? 8 : 0);
            if (h.lastCornerMask != cornerMask || h.lastRootBgAccent != cachedAccent || h.lastRootBgNight != cachedIsNight) {
                h.lastCornerMask = cornerMask;
                h.lastRootBgAccent = cachedAccent;
                h.lastRootBgNight = cachedIsNight;
                if (selected) {
                    float pillR = dp16;
                    float[] radii = new float[]{pillR, pillR, pillR, pillR, pillR, pillR, pillR, pillR};
                    h.selectedCardBg.setCornerRadii(radii);
                    h.selectedRippleMask.setCornerRadii(radii);
                    int selFill = blendRgb(cachedCardBg, cachedAccent, cachedIsNight ? 0.22f : 0.14f);
                    h.selectedCardBg.setColor(selFill);
                    h.selectedCardBg.setStroke(0, 0);
                    h.root.setBackground(h.selectedInsetBg);
                    h.root.setPadding(0, h.selectedPadV, 0, h.selectedPadV);
                } else {
                    float topR = isFirst ? dp28 : 0f;
                    float botR = isLast ? dp28 : 0f;
                    float[] radii = new float[]{topR, topR, topR, topR, botR, botR, botR, botR};
                    h.rowCardBg.setCornerRadii(radii);
                    h.rowRippleMask.setCornerRadii(radii);
                    h.rowCardBg.setColor(cachedCardBg);
                    h.rowCardBg.setStroke(0, 0);
                    h.root.setBackground(h.rowRippleBg);
                    h.root.setPadding(0, 0, 0, 0);
                }
            }
            if (h.vRowDivider != null) {
                int divVis = (isLast || selected) ? View.GONE : View.VISIBLE;
                if (h.vRowDivider.getVisibility() != divVis) h.vRowDivider.setVisibility(divVis);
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

    private int classifyDirCategory(FileItem item) {
        if (!item.isDirectory || item.name == null) return 0;
        String n = item.name.toLowerCase(java.util.Locale.ROOT);
        if (n.equals("download") || n.equals("downloads")) return 1;
        if (n.equals("dcim") || n.equals("pictures") || n.equals("screenshots")
                || n.equals("camera") || n.equals("photos")) return 2;
        if (n.equals("movies") || n.equals("video") || n.equals("videos")) return 3;
        if (n.equals("music") || n.equals("audio") || n.equals("ringtones")
                || n.equals("notifications")
                || n.equals("podcasts") || n.equals("recordings")) return 4;
        if (n.equals("documents") || n.equals("docs")) return 5;
        if (n.equals("apps") || n.equals("apks")) return 6;
        return 0;
    }

    private int resolveKoshIcon(FileItem item) {
        if (item.isDirectory) {
            switch (classifyDirCategory(item)) {
                case 1: return R.drawable.ic_fl_download;
                case 2: return R.drawable.ic_fl_image;
                case 3: return R.drawable.ic_fl_video;
                case 4: return R.drawable.ic_fl_music;
                case 5: return R.drawable.ic_fl_doc;
                case 6: return R.drawable.ic_fl_apps;
                default: return R.drawable.ic_fl_folder;
            }
        }
        if (item.isImageFlag) return R.drawable.ic_fl_image;
        if (item.isVideoFlag) return R.drawable.ic_fl_video;
        if (item.isAudioFlag) return R.drawable.ic_fl_music;
        if (item.isArchive) return R.drawable.ic_fl_zip;
        if (item.isApk) return R.drawable.ic_fl_apk;
        return R.drawable.ic_fl_doc;
    }

    private int resolveKoshTint(FileItem item) {
        boolean dark = cachedIsNight;
        if (item.isDirectory) {
            switch (classifyDirCategory(item)) {
                case 1: return ctx.getColor(R.color.fy_badge_blue_fg);
                case 2: return ctx.getColor(R.color.cat_images);
                case 3: return ctx.getColor(R.color.cat_videos);
                case 4: return ctx.getColor(R.color.cat_audio);
                case 5: return ctx.getColor(R.color.cat_documents);
                case 6: return dark ? AccentPalette.getHeroSubText(ctx) : AccentPalette.getHeroContainer(ctx);
                default: return cachedAccent;
            }
        }
        if (item.isImageFlag) return ctx.getColor(R.color.cat_images);
        if (item.isVideoFlag) return ctx.getColor(R.color.cat_videos);
        if (item.isAudioFlag) return ctx.getColor(R.color.cat_audio);
        if (item.isArchive) return ctx.getColor(R.color.fy_badge_amber_fg);
        if (item.isApk) return dark ? AccentPalette.getHeroSubText(ctx) : AccentPalette.getHeroContainer(ctx);
        return ctx.getColor(R.color.cat_documents);
    }

    private int resolveFyBadgeBg(FileItem item, int iconTint) {
        boolean dark = cachedIsNight;
        if (item.isDirectory) {
            switch (classifyDirCategory(item)) {
                case 1: return ctx.getColor(R.color.cat_downloads_bg);
                case 2: return ctx.getColor(R.color.cat_images_bg);
                case 3: return ctx.getColor(R.color.cat_videos_bg);
                case 4: return ctx.getColor(R.color.cat_audio_bg);
                case 5: return ctx.getColor(R.color.cat_documents_bg);
                case 6: return dark ? AccentPalette.getHeroContainer(ctx) : AccentPalette.getSoftBg(ctx);
                default: return ThemeHelper.withAlpha(iconTint, dark ? 44 : 30);
            }
        }
        if (item.isImageFlag) return ctx.getColor(R.color.cat_images_bg);
        if (item.isVideoFlag) return ctx.getColor(R.color.cat_videos_bg);
        if (item.isAudioFlag) return ctx.getColor(R.color.cat_audio_bg);
        if (item.isArchive) return ctx.getColor(R.color.fy_badge_amber_bg);
        if (item.isApk) return dark ? AccentPalette.getHeroContainer(ctx) : AccentPalette.getSoftBg(ctx);
        return ctx.getColor(R.color.cat_documents_bg);
    }
}
