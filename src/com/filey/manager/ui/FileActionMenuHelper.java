package com.filey.manager.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.data.FavoritesStore;
import com.filey.manager.data.FileIndexDb;
import com.filey.manager.data.TrashStore;
import com.filey.manager.data.VaultStore;
import com.filey.manager.engine.FileClipboard;
import com.filey.manager.engine.CleanEngine;
import com.filey.manager.engine.FileOps;
import com.filey.manager.engine.FolderSizeCache;
import com.filey.manager.engine.StorageEngine;
import com.filey.manager.model.FileItem;
import com.filey.manager.provider.FileyContentProvider;
import com.filey.manager.ui.view.KoshBottomSheet;
import com.filey.manager.ui.view.KoshDialog;
import com.filey.manager.ui.view.KoshProgressSheet;
import com.filey.manager.ui.view.KoshUndoBar;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FileRouter;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Unified 2-Column Compact Premium 3-Dot Action Menu across FolderActivity, Home Recent Cards,
 * ImageViewerActivity, and PdfViewerActivity — 100% Filey Flagship Theme with KoshDialog confirmations.
 */
public final class FileActionMenuHelper {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface ListCallbacks {
        void onSelect(FileItem item);
        void onRename(FileItem item);
        void onCompress(FileItem item);
        void onClipboardSet(int mode, FileItem item);
        void onPinShortcut(FileItem item);
        void onChanged();
    }

    public static final class ExtraAction {
        public final int iconRes;
        public final String label;
        public final Runnable onClick;

        public ExtraAction(int iconRes, String label, Runnable onClick) {
            this.iconRes = iconRes;
            this.label = label;
            this.onClick = onClick;
        }
    }

    /**
     * Reusable action descriptor for app-wide Premium 2-Column 3-Dot Bottom Sheets
     * (Apps, Trash, Safe Folder, Collections, Viewers, etc.).
     */
    public static final class SheetAction {
        public final int iconRes;
        public final String label;
        public final int iconTint;
        public final boolean danger;
        public final Runnable onClick;

        public SheetAction(int iconRes, String label, Runnable onClick) {
            this(iconRes, label, 0, false, onClick);
        }

        public SheetAction(int iconRes, String label, int iconTint, boolean danger, Runnable onClick) {
            this.iconRes = iconRes;
            this.label = label;
            this.iconTint = iconTint;
            this.danger = danger;
            this.onClick = onClick;
        }
    }

    private static final class ActionEntry {
        final int iconRes;
        final String label;
        final int iconTint;
        final int labelColor;
        final boolean dangerSurface;
        final Runnable onClick;

        ActionEntry(int iconRes, String label, int iconTint, int labelColor, boolean dangerSurface, Runnable onClick) {
            this.iconRes = iconRes;
            this.label = label;
            this.iconTint = iconTint;
            this.labelColor = labelColor;
            this.dangerSurface = dangerSurface;
            this.onClick = onClick;
        }
    }

    private FileActionMenuHelper() {}

    public static void showForQuickItem(Activity activity, FileItem item, Runnable onChanged) {
        showForQuickItem(activity, item, onChanged, null);
    }

    public static void showForQuickItem(Activity activity, FileItem item, Runnable onChanged,
                                        FileRenameHelper.RenameCallback onRenamed) {
        showForListItemInternal(activity, item, null, onChanged, onRenamed);
    }

    public static void showForListItem(Activity activity, FileItem item, ListCallbacks cb) {
        showForListItemInternal(activity, item, cb, cb != null ? cb::onChanged : null, null);
    }

    private static void showForListItemInternal(Activity activity, FileItem item, ListCallbacks cb,
                                                Runnable onChanged, FileRenameHelper.RenameCallback onRenamed) {
        if (activity == null || item == null) return;
        boolean isFav = FavoritesStore.get(activity).isFavorite(item.path);
        int accent = AccentPalette.getAccentColor(activity);
        int neutral = activity.getColor(R.color.text_secondary);
        int textPrimary = activity.getColor(R.color.text_primary);
        int brass = activity.getColor(R.color.kosh_brass);
        int danger = AccentPalette.getAccentColor(activity);

        LinearLayout content = buildHeader(activity, item);
        ScrollView scroll = new ScrollView(activity);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout actionsBox = new LinearLayout(activity);
        actionsBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(actionsBox);
        content.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        Dialog sheet = KoshBottomSheet.create(activity, content);

        List<ActionEntry> primary = new ArrayList<>();
        if (cb != null) {
            primary.add(new ActionEntry(R.drawable.ic_fl_check, "Select", accent, textPrimary, false, () -> {
                sheet.dismiss();
                cb.onSelect(item);
            }));
        }
        primary.add(new ActionEntry(R.drawable.ic_fl_share, activity.getString(R.string.action_share), neutral, textPrimary, false, () -> {
            sheet.dismiss();
            FileOps.shareFiles(activity, Collections.singletonList(item.path));
        }));
        if (!item.isDirectory) {
            primary.add(new ActionEntry(R.drawable.ic_lu_external_link, "Open with", neutral, textPrimary, false, () -> {
                sheet.dismiss();
                openWithExternal(activity, item);
            }));
        }
        primary.add(new ActionEntry(R.drawable.ic_fl_edit, activity.getString(R.string.action_rename), neutral, textPrimary, false, () -> {
            sheet.dismiss();
            if (cb != null) {
                cb.onRename(item);
            } else {
                FileRenameHelper.showRenameDialog(activity, item, (oldFile, newFile) -> {
                    if (onRenamed != null) onRenamed.onRenamed(oldFile, newFile);
                    else if (onChanged != null) onChanged.run();
                });
            }
        }));
        primary.add(new ActionEntry(R.drawable.ic_fl_move, "Move", neutral, textPrimary, false, () -> {
            sheet.dismiss();
            FileClipboard.set(Collections.singletonList(item.path), FileClipboard.MODE_MOVE);
            if (cb != null) cb.onClipboardSet(FileClipboard.MODE_MOVE, item);
            else Toast.makeText(activity, "Ready to move — open destination folder", Toast.LENGTH_SHORT).show();
        }));
        primary.add(new ActionEntry(R.drawable.ic_fl_copy, "Copy", neutral, textPrimary, false, () -> {
            sheet.dismiss();
            FileClipboard.set(Collections.singletonList(item.path), FileClipboard.MODE_COPY);
            if (cb != null) cb.onClipboardSet(FileClipboard.MODE_COPY, item);
            else Toast.makeText(activity, "Copied to clipboard — open destination folder", Toast.LENGTH_SHORT).show();
        }));
        primary.add(new ActionEntry(R.drawable.ic_fl_star,
                isFav ? "Unstar" : "Star", brass, textPrimary, false, () -> {
                    sheet.dismiss();
                    IO.execute(() -> {
                        FavoritesStore.get(activity).toggle(item.path);
                        MAIN.post(() -> {
                            Toast.makeText(activity, isFav ? "Removed from Starred" : "Added to Starred", Toast.LENGTH_SHORT).show();
                            if (onChanged != null) onChanged.run();
                        });
                    });
                }));
        if (cb != null && item.isDirectory) {
            primary.add(new ActionEntry(R.drawable.ic_fl_zip, activity.getString(R.string.action_compress), neutral, textPrimary, false, () -> {
                sheet.dismiss();
                cb.onCompress(item);
            }));
        }
        if (item.isDirectory && cb != null) {
            primary.add(new ActionEntry(R.drawable.ic_fl_star, "Shortcut", accent, textPrimary, false, () -> {
                sheet.dismiss();
                cb.onPinShortcut(item);
            }));
        }
        if (!item.isDirectory) {
            primary.add(new ActionEntry(R.drawable.ic_fl_shield, "Safe folder", accent, textPrimary, false, () -> {
                sheet.dismiss();
                moveToSafeFolder(activity, item, onChanged);
            }));
        }
        primary.add(new ActionEntry(R.drawable.ic_fl_info, "Info", neutral, textPrimary, false, () -> {
            sheet.dismiss();
            DetailsSheetHelper.show(activity, item, onChanged, onRenamed);
        }));

        renderTwoColumnGrid(activity, actionsBox, primary);
        addDivider(activity, actionsBox);

        List<ActionEntry> dangerRow = new ArrayList<>();
        dangerRow.add(new ActionEntry(R.drawable.ic_fl_trash, "Trash", danger, danger, true, () -> {
            sheet.dismiss();
            confirmMoveToTrash(activity, item, onChanged);
        }));
        dangerRow.add(new ActionEntry(R.drawable.ic_fl_trash, "Delete", danger, danger, true, () -> {
            sheet.dismiss();
            confirmDeleteForever(activity, item, onChanged);
        }));
        renderTwoColumnGrid(activity, actionsBox, dangerRow);

        sheet.show();
    }

    public static void showForViewer(Activity activity, FileItem item, boolean isImage, Runnable onRemovedOrChanged) {
        showForViewer(activity, item, isImage, (List<ExtraAction>) null, onRemovedOrChanged, null);
    }

    public static void showForViewer(Activity activity, FileItem item, boolean isImage,
                                     Runnable onRemovedOrChanged, FileRenameHelper.RenameCallback onRenamed) {
        showForViewer(activity, item, isImage, (List<ExtraAction>) null, onRemovedOrChanged, onRenamed);
    }

    public static void showForViewer(Activity activity, FileItem item, boolean isImage,
                                     ExtraAction extraAction, Runnable onRemovedOrChanged) {
        showForViewer(activity, item, isImage, extraAction, onRemovedOrChanged, null);
    }

    public static void showForViewer(Activity activity, FileItem item, boolean isImage,
                                     ExtraAction extraAction, Runnable onRemovedOrChanged,
                                     FileRenameHelper.RenameCallback onRenamed) {
        List<ExtraAction> list = extraAction != null ? Collections.singletonList(extraAction) : null;
        showForViewer(activity, item, isImage, list, onRemovedOrChanged, onRenamed);
    }

    public static void showForViewer(Activity activity, FileItem item, boolean isImage,
                                     List<ExtraAction> extraActions, Runnable onRemovedOrChanged) {
        showForViewer(activity, item, isImage, extraActions, onRemovedOrChanged, null);
    }

    public static void showForViewer(Activity activity, FileItem item, boolean isImage,
                                     List<ExtraAction> extraActions, Runnable onRemovedOrChanged,
                                     FileRenameHelper.RenameCallback onRenamed) {
        if (activity == null || item == null) return;
        int accent = AccentPalette.getAccentColor(activity);
        int neutral = activity.getColor(R.color.text_secondary);
        int textPrimary = activity.getColor(R.color.text_primary);
        int danger = AccentPalette.getAccentColor(activity);

        LinearLayout content = buildHeader(activity, item);
        ScrollView scroll = new ScrollView(activity);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout actionsBox = new LinearLayout(activity);
        actionsBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(actionsBox);
        content.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        Dialog sheet = KoshBottomSheet.create(activity, content);

        List<ActionEntry> primary = new ArrayList<>();
        if (extraActions != null) {
            for (final ExtraAction ea : extraActions) {
                if (ea == null) continue;
                primary.add(new ActionEntry(ea.iconRes, ea.label, accent, textPrimary, false, () -> {
                    sheet.dismiss();
                    if (ea.onClick != null) ea.onClick.run();
                }));
            }
        }
        if (isImage) {
            primary.add(new ActionEntry(R.drawable.ic_fl_image, "Use as", accent, textPrimary, false, () -> {
                sheet.dismiss();
                useImageAs(activity, item);
            }));
        }
        primary.add(new ActionEntry(R.drawable.ic_lu_external_link, "Open with", neutral, textPrimary, false, () -> {
            sheet.dismiss();
            openWithExternal(activity, item);
        }));
        primary.add(new ActionEntry(R.drawable.ic_fl_edit, activity.getString(R.string.action_rename), neutral, textPrimary, false, () -> {
            sheet.dismiss();
            FileRenameHelper.showRenameDialog(activity, item, (oldFile, newFile) -> {
                if (onRenamed != null) onRenamed.onRenamed(oldFile, newFile);
                else if (onRemovedOrChanged != null) onRemovedOrChanged.run();
            });
        }));
        primary.add(new ActionEntry(R.drawable.ic_fl_move, "Move", neutral, textPrimary, false, () -> {
            sheet.dismiss();
            FileClipboard.set(Collections.singletonList(item.path), FileClipboard.MODE_MOVE);
            Toast.makeText(activity, "Ready to move — open destination folder and tap Move here", Toast.LENGTH_SHORT).show();
        }));
        primary.add(new ActionEntry(R.drawable.ic_fl_copy, "Copy", neutral, textPrimary, false, () -> {
            sheet.dismiss();
            FileClipboard.set(Collections.singletonList(item.path), FileClipboard.MODE_COPY);
            Toast.makeText(activity, "Copied to clipboard — open destination folder and tap Copy here", Toast.LENGTH_SHORT).show();
        }));
        primary.add(new ActionEntry(R.drawable.ic_fl_shield, "Safe folder", accent, textPrimary, false, () -> {
            sheet.dismiss();
            moveToSafeFolder(activity, item, onRemovedOrChanged);
        }));
        primary.add(new ActionEntry(R.drawable.ic_fl_info, "Info", neutral, textPrimary, false, () -> {
            sheet.dismiss();
            DetailsSheetHelper.show(activity, item, onRemovedOrChanged, onRenamed);
        }));
        if (!isImage && item.path != null && item.path.toLowerCase().endsWith(".pdf")) {
            primary.add(new ActionEntry(R.drawable.ic_fl_doc, "Print", neutral, textPrimary, false, () -> {
                sheet.dismiss();
                printPdfFile(activity, item);
            }));
        }

        renderTwoColumnGrid(activity, actionsBox, primary);
        addDivider(activity, actionsBox);

        List<ActionEntry> dangerRow = new ArrayList<>();
        dangerRow.add(new ActionEntry(R.drawable.ic_fl_trash, "Trash", danger, danger, true, () -> {
            sheet.dismiss();
            confirmMoveToTrash(activity, item, onRemovedOrChanged);
        }));
        dangerRow.add(new ActionEntry(R.drawable.ic_fl_trash, "Delete", danger, danger, true, () -> {
            sheet.dismiss();
            confirmDeleteForever(activity, item, onRemovedOrChanged);
        }));
        renderTwoColumnGrid(activity, actionsBox, dangerRow);

        sheet.show();
    }

    /**
     * Unified Premium 2-Column Bottom Sheet for custom menus (Apps, Trash, Safe Folder,
     * Collections, etc.) with optional custom Drawable icon (e.g. App icon) or vector badge.
     */
    public static void showCustomTwoColumnMenu(Activity activity,
                                               Drawable customIcon,
                                               int iconRes,
                                               int iconTint,
                                               String title,
                                               String subtitle,
                                               List<SheetAction> primaryActions,
                                               List<SheetAction> dangerActions) {
        if (activity == null) return;
        int neutral = activity.getColor(R.color.text_secondary);
        int textPrimary = activity.getColor(R.color.text_primary);
        int dangerColor = AccentPalette.getAccentColor(activity);
        int accent = AccentPalette.getAccentColor(activity);

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);

        // HTML M3 Expressive tonal header card (24dp radius, #1F2928)
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable headerBg = new GradientDrawable();
        headerBg.setColor(activity.getColor(R.color.fy_pill));
        headerBg.setCornerRadius(ThemeHelper.dp(activity, 24));
        header.setBackground(headerBg);
        int hPadH = ThemeHelper.dp(activity, 14);
        int hPadV = ThemeHelper.dp(activity, 12);
        header.setPadding(hPadH, hPadV, hPadH, hPadV);

        if (customIcon != null) {
            ImageView iv = new ImageView(activity);
            iv.setImageDrawable(customIcon);
            final int radius = ThemeHelper.dp(activity, 14);
            iv.setClipToOutline(true);
            iv.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                }
            });
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ThemeHelper.dp(activity, 46), ThemeHelper.dp(activity, 46));
            ilp.rightMargin = ThemeHelper.dp(activity, 14);
            header.addView(iv, ilp);
        } else if (iconRes != 0) {
            FrameLayout badge = new FrameLayout(activity);
            GradientDrawable bBg = new GradientDrawable();
            bBg.setColor(AccentPalette.getHeroContainer(activity));
            bBg.setCornerRadius(ThemeHelper.dp(activity, 16));
            badge.setBackground(bBg);
            ImageView iv = new ImageView(activity);
            iv.setImageResource(iconRes);
            iv.setColorFilter(activity.getColor(R.color.fy_hero_text));
            badge.addView(iv, new FrameLayout.LayoutParams(
                    ThemeHelper.dp(activity, 22), ThemeHelper.dp(activity, 22), Gravity.CENTER));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ThemeHelper.dp(activity, 46), ThemeHelper.dp(activity, 46));
            blp.rightMargin = ThemeHelper.dp(activity, 14);
            header.addView(badge, blp);
        }

        LinearLayout titles = new LinearLayout(activity);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView tvTitle = new TextView(activity);
        tvTitle.setText(title != null ? title : "");
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(16f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        titles.addView(tvTitle);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(activity);
            tvSub.setText(subtitle);
            tvSub.setTextColor(neutral);
            tvSub.setTextSize(12.5f);
            tvSub.setMaxLines(1);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            tvSub.setPadding(0, ThemeHelper.dp(activity, 3), 0, 0);
            titles.addView(tvSub);
        }
        header.addView(titles, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = ThemeHelper.dp(activity, 14);
        content.addView(header, hlp);

        ScrollView scroll = new ScrollView(activity);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout actionsBox = new LinearLayout(activity);
        actionsBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(actionsBox);
        content.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        Dialog sheet = KoshBottomSheet.create(activity, content);

        if (primaryActions != null && !primaryActions.isEmpty()) {
            List<ActionEntry> entries = new ArrayList<>();
            for (SheetAction sa : primaryActions) {
                if (sa == null) continue;
                int tint = sa.iconTint != 0 ? sa.iconTint : (sa.danger ? dangerColor : accent);
                int labelColor = sa.danger ? dangerColor : textPrimary;
                entries.add(new ActionEntry(sa.iconRes, sa.label, tint, labelColor, sa.danger, () -> {
                    sheet.dismiss();
                    if (sa.onClick != null) sa.onClick.run();
                }));
            }
            renderTwoColumnGrid(activity, actionsBox, entries);
        }

        if (dangerActions != null && !dangerActions.isEmpty()) {
            if (primaryActions != null && !primaryActions.isEmpty()) {
                addDivider(activity, actionsBox);
            }
            List<ActionEntry> dEntries = new ArrayList<>();
            for (SheetAction sa : dangerActions) {
                if (sa == null) continue;
                int tint = sa.iconTint != 0 ? sa.iconTint : dangerColor;
                dEntries.add(new ActionEntry(sa.iconRes, sa.label, tint, dangerColor, true, () -> {
                    sheet.dismiss();
                    if (sa.onClick != null) sa.onClick.run();
                }));
            }
            renderTwoColumnGrid(activity, actionsBox, dEntries);
        }

        sheet.show();
    }

    private static boolean isDualToneIcon(int resId) {
        return resId == R.drawable.ic_fl_folder
                || resId == R.drawable.ic_fl_image
                || resId == R.drawable.ic_fl_video
                || resId == R.drawable.ic_fl_music
                || resId == R.drawable.ic_fl_doc
                || resId == R.drawable.ic_fl_download
                || resId == R.drawable.ic_fl_apps
                || resId == R.drawable.ic_fl_clean
                || resId == R.drawable.ic_fl_phone
                || resId == R.drawable.ic_fl_trash
                || resId == R.drawable.ic_fl_shield
                || resId == R.drawable.ic_fl_lock
                || resId == R.drawable.ic_fl_gear
                || resId == R.drawable.ic_fl_palette
                || resId == R.drawable.ic_fl_home;
    }

    private static int pickItemHeaderIcon(FileItem item) {
        if (item == null) return R.drawable.ic_fl_doc;
        if (item.isDirectory) return R.drawable.ic_fl_folder;
        String mime = item.mimeType != null ? item.mimeType.toLowerCase() : "";
        String name = item.name != null ? item.name.toLowerCase() : "";
        if (mime.startsWith("image/") || name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") || name.endsWith(".webp")) {
            return R.drawable.ic_fl_image;
        }
        if (mime.startsWith("video/") || name.endsWith(".mp4") || name.endsWith(".mkv") || name.endsWith(".webm")) {
            return R.drawable.ic_fl_video;
        }
        if (mime.startsWith("audio/") || name.endsWith(".mp3") || name.endsWith(".flac") || name.endsWith(".wav") || name.endsWith(".m4a")) {
            return R.drawable.ic_fl_music;
        }
        if (name.endsWith(".apk") || name.endsWith(".apks") || name.endsWith(".xapk")) {
            return R.drawable.ic_fl_apps;
        }
        if (name.endsWith(".zip") || name.endsWith(".rar") || name.endsWith(".7z") || name.endsWith(".tar") || name.endsWith(".gz")) {
            return R.drawable.ic_fl_zip;
        }
        return R.drawable.ic_fl_doc;
    }

    private static LinearLayout buildHeader(Activity activity, FileItem item) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable headerBg = new GradientDrawable();
        headerBg.setColor(activity.getColor(R.color.fy_pill));
        headerBg.setCornerRadius(ThemeHelper.dp(activity, 24));
        header.setBackground(headerBg);
        int padH = ThemeHelper.dp(activity, 14);
        int padV = ThemeHelper.dp(activity, 12);
        header.setPadding(padH, padV, padH, padV);

        int headerIconRes = pickItemHeaderIcon(item);
        FrameLayout badge = new FrameLayout(activity);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(AccentPalette.getHeroContainer(activity));
        badgeBg.setCornerRadius(ThemeHelper.dp(activity, 16));
        badge.setBackground(badgeBg);
        ImageView iv = new ImageView(activity);
        iv.setImageResource(headerIconRes);
        iv.setColorFilter(activity.getColor(R.color.fy_hero_text));
        badge.addView(iv, new FrameLayout.LayoutParams(
                ThemeHelper.dp(activity, 24), ThemeHelper.dp(activity, 24), Gravity.CENTER));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ThemeHelper.dp(activity, 48), ThemeHelper.dp(activity, 48));
        blp.rightMargin = ThemeHelper.dp(activity, 14);
        header.addView(badge, blp);

        LinearLayout textCol = new LinearLayout(activity);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(item.name);
        tvTitle.setTextColor(activity.getColor(R.color.text_primary));
        tvTitle.setTextSize(16f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        textCol.addView(tvTitle);

        TextView tvSub = new TextView(activity);
        String meta;
        if (item.isDirectory) {
            if (item.childCount >= 0) {
                meta = item.childCount + (item.childCount == 1 ? " item" : " items");
            } else {
                meta = "Folder";
            }
        } else {
            meta = FormatUtils.formatSize(item.size) + " · " + FormatUtils.formatRelativeOrShortDate(item.lastModified);
        }
        tvSub.setText(meta);
        tvSub.setTextColor(activity.getColor(R.color.text_secondary));
        tvSub.setTextSize(12.5f);
        tvSub.setPadding(0, ThemeHelper.dp(activity, 3), 0, 0);
        textCol.addView(tvSub);

        header.addView(textCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = ThemeHelper.dp(activity, 14);
        root.addView(header, hlp);
        return root;
    }

    private static void addDivider(Activity activity, LinearLayout parent) {
        View d = new View(activity);
        d.setBackgroundColor(activity.getColor(R.color.divider));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ThemeHelper.dp(activity, 1));
        lp.topMargin = ThemeHelper.dp(activity, 4);
        lp.bottomMargin = ThemeHelper.dp(activity, 12);
        parent.addView(d, lp);
    }

    private static void renderTwoColumnGrid(Activity activity, LinearLayout parent, List<ActionEntry> entries) {
        if (entries == null || entries.isEmpty()) return;

        // Check if this batch is destructive actions (Move to Trash / Delete forever) -> Screen 27 bottom 2-button pill row
        boolean allDanger = true;
        for (ActionEntry e : entries) {
            if (!e.dangerSurface) { allDanger = false; break; }
        }
        if (allDanger) {
            LinearLayout bottomRow = FyUi.row(activity);
            int tonalBg = AccentPalette.getHeroContainer(activity);
            int tonalFg = activity.getColor(R.color.fy_hero_text);
            int neutralFg = activity.getColor(R.color.text_primary);
            int neutralStroke = ThemeHelper.withAlpha(activity.getColor(R.color.text_secondary), 96);
            for (int i = 0; i < entries.size(); i++) {
                final ActionEntry e = entries.get(i);
                LinearLayout btn;
                if (i == 0) {
                    btn = FyUi.pill(activity, e.iconRes, e.label, tonalBg, tonalFg, 52, v -> e.onClick.run());
                } else {
                    btn = FyUi.row(activity);
                    btn.setGravity(Gravity.CENTER);
                    btn.setBackground(FyUi.outlined(activity, android.graphics.Color.TRANSPARENT, neutralStroke, 1f, 26f, true));
                    int pH = FyUi.dp(activity, 14);
                    btn.setPadding(pH, 0, pH, 0);
                    btn.addView(FyUi.singleLine(activity, e.label, 13f, neutralFg, true));
                    btn.setOnClickListener(v -> e.onClick.run());
                }
                ThemeHelper.applyPressScale(btn);
                bottomRow.addView(btn, FyUi.weight(activity, 52, 1f, i == 0 ? 0 : 8));
            }
            parent.addView(bottomRow, FyUi.lp(activity, -1, -2, 6));
            return;
        }

        // Primary actions -> Screen 27: prioritize Share, Copy to, Move to, Star into top 4 quick-action tiles
        List<ActionEntry> ordered = new ArrayList<>(entries.size());
        if (entries.size() > 4) {
            int[] quickIcons = { R.drawable.ic_fl_share, R.drawable.ic_fl_copy, R.drawable.ic_fl_move, R.drawable.ic_fl_star };
            boolean[] used = new boolean[entries.size()];
            for (int qi : quickIcons) {
                for (int k = 0; k < entries.size(); k++) {
                    if (!used[k] && entries.get(k).iconRes == qi) {
                        ordered.add(entries.get(k));
                        used[k] = true;
                        break;
                    }
                }
            }
            for (int k = 0; k < entries.size(); k++) {
                if (!used[k]) ordered.add(entries.get(k));
            }
        } else {
            ordered.addAll(entries);
        }
        entries = ordered;
        int quickCount = Math.min(4, entries.size());
        LinearLayout quickRow = FyUi.row(activity);
        int tileBg = FyUi.surface(activity);
        int textCol = FyUi.textPrimary(activity);
        int accentCol = FyUi.accent(activity);
        for (int i = 0; i < quickCount; i++) {
            final ActionEntry e = entries.get(i);
            LinearLayout tile = FyUi.col(activity);
            tile.setGravity(Gravity.CENTER);
            tile.setBackground(FyUi.shape(activity, tileBg, 24f));
            int padH = FyUi.dp(activity, 6);
            tile.setPadding(padH, 0, padH, 0);
            boolean isUnstar = e.iconRes == R.drawable.ic_fl_star && "Unstar".equals(e.label);
            int iconColor = isUnstar ? activity.getColor(R.color.fy_star_gold) : textCol;
            int labelColor = isUnstar ? activity.getColor(R.color.fy_star_gold) : textCol;
            tile.addView(FyUi.icon(activity, e.iconRes, iconColor), FyUi.lp(activity, 22, 22, 0));
            tile.addView(FyUi.singleLine(activity, e.label, 12f, labelColor, true), FyUi.lp(activity, -2, -2, 6));
            ThemeHelper.applyPressScale(tile);
            tile.setOnClickListener(v -> e.onClick.run());
            quickRow.addView(tile, FyUi.weight(activity, 72, 1f, i == 0 ? 0 : 8));
        }
        parent.addView(quickRow, FyUi.lp(activity, -1, -2, 2));

        // Remaining actions inside 28dp rounded grouped card with inset 1dp dividers
        if (entries.size() > quickCount) {
            LinearLayout group = FyUi.col(activity);
            group.setBackground(FyUi.solid(activity, tileBg, 28f));
            int padV = FyUi.dp(activity, 4);
            group.setPadding(0, padV, 0, padV);

            for (int i = quickCount; i < entries.size(); i++) {
                final ActionEntry e = entries.get(i);
                LinearLayout row = FyUi.row(activity);
                row.setBackground(FyUi.shape(activity, android.graphics.Color.TRANSPARENT, 20f));
                int padH = FyUi.dp(activity, 16);
                row.setPadding(padH, 0, padH, 0);

                int iconColor = e.iconTint != 0 ? e.iconTint : accentCol;
                row.addView(FyUi.icon(activity, e.iconRes, iconColor), FyUi.lp(activity, 22, 22, 0));
                TextView lbl = FyUi.singleLine(activity, e.label, 15f, textCol, true);
                row.addView(lbl, FyUi.weight(activity, -2, 1f, 14));
                ThemeHelper.applyPressScale(row);
                row.setOnClickListener(v -> e.onClick.run());

                group.addView(row, FyUi.lp(activity, -1, 48, 0));
                if (i < entries.size() - 1) {
                    group.addView(FyUi.divider(activity), FyUi.lp(activity, -1, 1, 52, 0, 16, 0));
                }
            }
            parent.addView(group, FyUi.lp(activity, -1, -2, 12));
        }
    }

    public static void openWithExternal(Context ctx, FileItem item) {
        if (item == null || item.path == null) return;
        FileRouter.openWithExternal(ctx, new File(item.path), item.mimeType);
    }

    private static void useImageAs(Context ctx, FileItem item) {
        try {
            Uri uri = FileyContentProvider.uriForFile(new File(item.path));
            Intent i = new Intent(Intent.ACTION_ATTACH_DATA);
            i.setDataAndType(uri, item.mimeType != null ? item.mimeType : "image/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            ctx.startActivity(Intent.createChooser(i, "Use image as"));
        } catch (Throwable e) {
            Toast.makeText(ctx, "No app available for Use as", Toast.LENGTH_SHORT).show();
        }
    }

    private static void moveToSafeFolder(Activity activity, FileItem item, Runnable onDone) {
        if (!VaultStore.get(activity).hasPin()) {
            activity.startActivity(new Intent(activity, VaultActivity.class));
            return;
        }
        final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_fl_lock, false,
                "Moving to Safe folder…", false, null);
        if (sheet != null) sheet.setIndeterminate("Moving to Safe folder…", item.name);
        IO.execute(() -> {
            int n = VaultStore.get(activity).lockFilesSmart(Collections.singletonList(item.path), null,
                    (bd, bt, d, t, name) -> { if (sheet != null) sheet.updateSmartProgress(bd, bt, d, t, name); });
            FileIndexDb.get(activity).removePathsAsync(Collections.singletonList(item.path));
            File parent = new File(item.path).getParentFile();
            if (parent != null) FolderSizeCache.invalidatePath(parent.getAbsolutePath());
            StorageEngine.invalidateStatsCache(activity);
            MAIN.post(() -> {
                if (sheet != null) sheet.dismissSafely();
                Toast.makeText(activity, "Moved " + n + " file to Safe folder", Toast.LENGTH_SHORT).show();
                if (onDone != null) onDone.run();
            });
        });
    }

    private static void confirmMoveToTrash(Activity activity, FileItem item, Runnable onDone) {
        KoshDialog.confirm(activity, R.drawable.ic_fl_trash, false,
                "Move to Trash?",
                "\"" + item.name + "\" will be kept in Trash for 30 days before permanent deletion.",
                "Move to Trash",
                () -> {
                    final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_fl_trash, false,
                            "Moving to Trash…", false, null);
                    IO.execute(() -> {
                        final List<TrashStore.TrashItem> trashed = TrashStore.get(activity)
                                .moveToTrashSmart(Collections.singletonList(item.path), null,
                                        (bd, bt, d, t, name) -> { if (sheet != null) sheet.updateSmartProgress(bd, bt, d, t, name); });
                        File parent = new File(item.path).getParentFile();
                        if (parent != null) FolderSizeCache.invalidatePath(parent.getAbsolutePath());
                        StorageEngine.invalidateStatsCache(activity);
                        CleanEngine.removePathsFromCache(activity, Collections.singletonList(item.path));
                        MAIN.post(() -> {
                            if (sheet != null) sheet.dismissSafely();
                            if (onDone != null) onDone.run();
                        if (!trashed.isEmpty()) {
                            KoshUndoBar.show(activity, "Moved to Trash", "UNDO", () -> IO.execute(() -> {
                                TrashStore.get(activity).restore(trashed);
                                if (parent != null) FolderSizeCache.invalidatePath(parent.getAbsolutePath());
                                StorageEngine.invalidateStatsCache(activity);
                                MAIN.post(() -> {
                                    Toast.makeText(activity, "Restored", Toast.LENGTH_SHORT).show();
                                    if (onDone != null) onDone.run();
                                });
                            }));
                        }
                        });
                    });
                });
    }

    private static void confirmDeleteForever(Activity activity, FileItem item, Runnable onDone) {
        KoshDialog.confirm(activity, R.drawable.ic_fl_trash, true,
                "Delete permanently?",
                "Delete \"" + item.name + "\" permanently? This cannot be undone.",
                "Delete forever",
                () -> {
                    final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_fl_trash, true,
                            "Deleting…", false, null);
                    IO.execute(() -> {
                        int n = FileOps.deleteAllSmart(activity, Collections.singletonList(item.path), null,
                                (bd, bt, d, t, name) -> { if (sheet != null) sheet.updateSmartProgress(bd, bt, d, t, name); });
                        CleanEngine.removePathsFromCache(activity, Collections.singletonList(item.path));
                        MAIN.post(() -> {
                            if (sheet != null) sheet.dismissSafely();
                            Toast.makeText(activity, "Deleted " + n + " item", Toast.LENGTH_SHORT).show();
                            if (onDone != null) onDone.run();
                        });
                    });
                });
    }

    private static void printPdfFile(Activity activity, FileItem item) {
        try {
            PrintManager pm = (PrintManager) activity.getSystemService(Context.PRINT_SERVICE);
            if (pm == null) return;
            final File pdf = new File(item.path);
            PrintDocumentAdapter adapter = new PrintDocumentAdapter() {
                @Override
                public void onLayout(PrintAttributes oldAttrs, PrintAttributes newAttrs,
                                     CancellationSignal cancel, LayoutResultCallback callback, android.os.Bundle extras) {
                    if (cancel.isCanceled()) {
                        callback.onLayoutCancelled();
                        return;
                    }
                    PrintDocumentInfo info = new PrintDocumentInfo.Builder(item.name)
                            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                            .build();
                    callback.onLayoutFinished(info, true);
                }

                @Override
                public void onWrite(PageRange[] pages, ParcelFileDescriptor dest,
                                    CancellationSignal cancel, WriteResultCallback callback) {
                    try (FileInputStream in = new FileInputStream(pdf);
                         FileOutputStream out = new FileOutputStream(dest.getFileDescriptor())) {
                        byte[] buf = new byte[16 * 1024];
                        int len;
                        while ((len = in.read(buf)) > 0) {
                            if (cancel.isCanceled()) {
                                callback.onWriteCancelled();
                                return;
                            }
                            out.write(buf, 0, len);
                        }
                        callback.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
                    } catch (Throwable e) {
                        callback.onWriteFailed(e.getMessage());
                    }
                }
            };
            pm.print(item.name, adapter, null);
        } catch (Throwable e) {
            Toast.makeText(activity, "Print service unavailable", Toast.LENGTH_SHORT).show();
        }
    }
}
