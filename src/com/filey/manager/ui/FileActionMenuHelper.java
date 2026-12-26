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
        int danger = activity.getColor(R.color.kosh_brick);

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
            primary.add(new ActionEntry(R.drawable.ic_kosh_check, "Select", accent, textPrimary, false, () -> {
                sheet.dismiss();
                cb.onSelect(item);
            }));
        }
        primary.add(new ActionEntry(R.drawable.ic_kosh_share, activity.getString(R.string.action_share), neutral, textPrimary, false, () -> {
            sheet.dismiss();
            FileOps.shareFiles(activity, Collections.singletonList(item.path));
        }));
        if (!item.isDirectory) {
            primary.add(new ActionEntry(R.drawable.ic_kosh_external, "Open with", neutral, textPrimary, false, () -> {
                sheet.dismiss();
                openWithExternal(activity, item);
            }));
        }
        primary.add(new ActionEntry(R.drawable.ic_kosh_rename, activity.getString(R.string.action_rename), neutral, textPrimary, false, () -> {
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
        primary.add(new ActionEntry(R.drawable.ic_kosh_move, "Move to", neutral, textPrimary, false, () -> {
            sheet.dismiss();
            FileClipboard.set(Collections.singletonList(item.path), FileClipboard.MODE_MOVE);
            if (cb != null) cb.onClipboardSet(FileClipboard.MODE_MOVE, item);
            else Toast.makeText(activity, "Ready to move — open destination folder", Toast.LENGTH_SHORT).show();
        }));
        primary.add(new ActionEntry(R.drawable.ic_kosh_copy, "Copy to", neutral, textPrimary, false, () -> {
            sheet.dismiss();
            FileClipboard.set(Collections.singletonList(item.path), FileClipboard.MODE_COPY);
            if (cb != null) cb.onClipboardSet(FileClipboard.MODE_COPY, item);
            else Toast.makeText(activity, "Copied to clipboard — open destination folder", Toast.LENGTH_SHORT).show();
        }));
        primary.add(new ActionEntry(R.drawable.ic_kosh_star,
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
        if (cb != null) {
            primary.add(new ActionEntry(R.drawable.ic_kosh_archive, activity.getString(R.string.action_compress), neutral, textPrimary, false, () -> {
                sheet.dismiss();
                cb.onCompress(item);
            }));
        }
        if (item.isDirectory && cb != null) {
            primary.add(new ActionEntry(R.drawable.ic_kosh_pin, "Pin shortcut", accent, textPrimary, false, () -> {
                sheet.dismiss();
                cb.onPinShortcut(item);
            }));
        }
        if (!item.isDirectory) {
            primary.add(new ActionEntry(R.drawable.ic_kosh_shield, "Safe folder", accent, textPrimary, false, () -> {
                sheet.dismiss();
                moveToSafeFolder(activity, item, onChanged);
            }));
        }
        primary.add(new ActionEntry(R.drawable.ic_kosh_info, "File info", neutral, textPrimary, false, () -> {
            sheet.dismiss();
            DetailsSheetHelper.show(activity, item, onChanged, onRenamed);
        }));

        renderTwoColumnGrid(activity, actionsBox, primary);
        addDivider(activity, actionsBox);

        List<ActionEntry> dangerRow = new ArrayList<>();
        dangerRow.add(new ActionEntry(R.drawable.ic_kosh_trash, "Move to Trash", danger, danger, true, () -> {
            sheet.dismiss();
            confirmMoveToTrash(activity, item, onChanged);
        }));
        dangerRow.add(new ActionEntry(R.drawable.ic_kosh_x, "Delete forever", danger, danger, true, () -> {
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
        int danger = activity.getColor(R.color.kosh_brick);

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
            primary.add(new ActionEntry(R.drawable.ic_kosh_image, "Use as", accent, textPrimary, false, () -> {
                sheet.dismiss();
                useImageAs(activity, item);
            }));
        }
        primary.add(new ActionEntry(R.drawable.ic_kosh_external, "Open with", neutral, textPrimary, false, () -> {
            sheet.dismiss();
            openWithExternal(activity, item);
        }));
        primary.add(new ActionEntry(R.drawable.ic_kosh_rename, activity.getString(R.string.action_rename), neutral, textPrimary, false, () -> {
            sheet.dismiss();
            FileRenameHelper.showRenameDialog(activity, item, (oldFile, newFile) -> {
                if (onRenamed != null) onRenamed.onRenamed(oldFile, newFile);
                else if (onRemovedOrChanged != null) onRemovedOrChanged.run();
            });
        }));
        primary.add(new ActionEntry(R.drawable.ic_kosh_move, "Move to", neutral, textPrimary, false, () -> {
            sheet.dismiss();
            FileClipboard.set(Collections.singletonList(item.path), FileClipboard.MODE_MOVE);
            Toast.makeText(activity, "Ready to move — open destination folder and tap Move here", Toast.LENGTH_SHORT).show();
        }));
        primary.add(new ActionEntry(R.drawable.ic_kosh_copy, "Copy to", neutral, textPrimary, false, () -> {
            sheet.dismiss();
            FileClipboard.set(Collections.singletonList(item.path), FileClipboard.MODE_COPY);
            Toast.makeText(activity, "Copied to clipboard — open destination folder and tap Copy here", Toast.LENGTH_SHORT).show();
        }));
        primary.add(new ActionEntry(R.drawable.ic_kosh_shield, "Safe folder", accent, textPrimary, false, () -> {
            sheet.dismiss();
            moveToSafeFolder(activity, item, onRemovedOrChanged);
        }));
        primary.add(new ActionEntry(R.drawable.ic_kosh_info, "File info", neutral, textPrimary, false, () -> {
            sheet.dismiss();
            DetailsSheetHelper.show(activity, item, onRemovedOrChanged, onRenamed);
        }));
        if (!isImage && item.path != null && item.path.toLowerCase().endsWith(".pdf")) {
            primary.add(new ActionEntry(R.drawable.ic_kosh_file, "Print", neutral, textPrimary, false, () -> {
                sheet.dismiss();
                printPdfFile(activity, item);
            }));
        }

        renderTwoColumnGrid(activity, actionsBox, primary);
        addDivider(activity, actionsBox);

        List<ActionEntry> dangerRow = new ArrayList<>();
        dangerRow.add(new ActionEntry(R.drawable.ic_kosh_trash, "Move to Trash", danger, danger, true, () -> {
            sheet.dismiss();
            confirmMoveToTrash(activity, item, onRemovedOrChanged);
        }));
        dangerRow.add(new ActionEntry(R.drawable.ic_kosh_x, "Delete forever", danger, danger, true, () -> {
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
        int dangerColor = activity.getColor(R.color.kosh_brick);
        int accent = AccentPalette.getAccentColor(activity);

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);

        // Compact header with optional icon/badge + title + subtitle
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(ThemeHelper.dp(activity, 4), 0, ThemeHelper.dp(activity, 4), ThemeHelper.dp(activity, 10));

        if (customIcon != null) {
            ImageView iv = new ImageView(activity);
            iv.setImageDrawable(customIcon);
            final int radius = ThemeHelper.dp(activity, 11);
            iv.setClipToOutline(true);
            iv.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                }
            });
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ThemeHelper.dp(activity, 38), ThemeHelper.dp(activity, 38));
            ilp.rightMargin = ThemeHelper.dp(activity, 11);
            header.addView(iv, ilp);
        } else if (iconRes != 0) {
            FrameLayout badge = new FrameLayout(activity);
            badge.setBackgroundResource(R.drawable.bg_flagship_icon_badge);
            ImageView iv = new ImageView(activity);
            iv.setImageResource(iconRes);
            int badgeTint = iconTint != 0 ? iconTint : accent;
            ThemeHelper.tintBadge(badge, iv, badgeTint, activity);
            badge.addView(iv, new FrameLayout.LayoutParams(
                    ThemeHelper.dp(activity, 18), ThemeHelper.dp(activity, 18), Gravity.CENTER));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ThemeHelper.dp(activity, 36), ThemeHelper.dp(activity, 36));
            blp.rightMargin = ThemeHelper.dp(activity, 11);
            header.addView(badge, blp);
        }

        LinearLayout titles = new LinearLayout(activity);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView tvTitle = new TextView(activity);
        tvTitle.setText(title != null ? title : "");
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(15f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        titles.addView(tvTitle);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(activity);
            tvSub.setText(subtitle);
            tvSub.setTextColor(neutral);
            tvSub.setTextSize(11.5f);
            tvSub.setMaxLines(1);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            tvSub.setPadding(0, ThemeHelper.dp(activity, 2), 0, 0);
            titles.addView(tvSub);
        }
        header.addView(titles, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        content.addView(header);
        addDivider(activity, content);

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
                int tint = sa.iconTint != 0 ? sa.iconTint : (sa.danger ? dangerColor : neutral);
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

    private static LinearLayout buildHeader(Activity activity, FileItem item) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(ThemeHelper.dp(activity, 4), 0, ThemeHelper.dp(activity, 4), ThemeHelper.dp(activity, 10));

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(item.name);
        tvTitle.setTextColor(activity.getColor(R.color.text_primary));
        tvTitle.setTextSize(15f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        header.addView(tvTitle);

        TextView tvSub = new TextView(activity);
        String meta;
        if (item.isDirectory) {
            if (item.childCount >= 0) {
                meta = item.childCount + (item.childCount == 1 ? " item" : " items");
            } else {
                meta = "Folder";
            }
        } else {
            meta = FormatUtils.formatSize(item.size) + " \u00B7 " + FormatUtils.formatRelativeOrShortDate(item.lastModified);
        }
        tvSub.setText(meta);
        tvSub.setTextColor(activity.getColor(R.color.text_secondary));
        tvSub.setTextSize(11.5f);
        tvSub.setPadding(0, ThemeHelper.dp(activity, 2), 0, 0);
        header.addView(tvSub);

        root.addView(header);
        addDivider(activity, root);
        return root;
    }

    private static void addDivider(Activity activity, LinearLayout parent) {
        View d = new View(activity);
        d.setBackgroundColor(activity.getColor(R.color.divider));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ThemeHelper.dp(activity, 1));
        lp.topMargin = ThemeHelper.dp(activity, 4);
        lp.bottomMargin = ThemeHelper.dp(activity, 10);
        parent.addView(d, lp);
    }

    private static void renderTwoColumnGrid(Activity activity, LinearLayout parent, List<ActionEntry> entries) {
        int gap = ThemeHelper.dp(activity, 8);
        for (int i = 0; i < entries.size(); i += 2) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = gap;

            View left = buildCompactTile(activity, entries.get(i));
            if (i + 1 < entries.size()) {
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, ThemeHelper.dp(activity, 44), 1f);
                llp.rightMargin = gap;
                row.addView(left, llp);

                View right = buildCompactTile(activity, entries.get(i + 1));
                LinearLayout.LayoutParams rrlp = new LinearLayout.LayoutParams(0, ThemeHelper.dp(activity, 44), 1f);
                row.addView(right, rrlp);
            } else {
                row.addView(left, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, ThemeHelper.dp(activity, 44)));
            }
            parent.addView(row, rlp);
        }
    }

    private static View buildCompactTile(Activity activity, ActionEntry e) {
        LinearLayout tile = new LinearLayout(activity);
        tile.setOrientation(LinearLayout.HORIZONTAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        int padH = ThemeHelper.dp(activity, 12);
        tile.setPadding(padH, 0, padH, 0);

        if (e.dangerSurface) {
            int brick = activity.getColor(R.color.kosh_brick);
            GradientDrawable gd = new GradientDrawable();
            gd.setColor((brick & 0x00FFFFFF) | 0x16000000);
            gd.setCornerRadius(ThemeHelper.dp(activity, 14));
            gd.setStroke(ThemeHelper.dp(activity, 1), (brick & 0x00FFFFFF) | 0x3A000000);
            tile.setBackground(gd);
        } else {
            tile.setBackgroundResource(R.drawable.bg_flagship_card);
        }

        ImageView iv = new ImageView(activity);
        iv.setImageResource(e.iconRes);
        iv.setColorFilter(e.iconTint);
        tile.addView(iv, new LinearLayout.LayoutParams(ThemeHelper.dp(activity, 17), ThemeHelper.dp(activity, 17)));

        TextView tv = new TextView(activity);
        tv.setText(e.label);
        tv.setTextColor(e.labelColor);
        tv.setTextSize(13f);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = ThemeHelper.dp(activity, 10);
        tile.addView(tv, tlp);

        ThemeHelper.applyPressScale(tile);
        tile.setOnClickListener(v -> e.onClick.run());
        return tile;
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
        final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_kosh_lock, false,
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
        KoshDialog.confirm(activity, R.drawable.ic_kosh_trash, false,
                "Move to Trash?",
                "\"" + item.name + "\" will be kept in Trash for 30 days before permanent deletion.",
                "Move to Trash",
                () -> {
                    final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_kosh_trash, false,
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
        KoshDialog.confirm(activity, R.drawable.ic_kosh_x, true,
                "Delete permanently?",
                "Delete \"" + item.name + "\" permanently? This cannot be undone.",
                "Delete forever",
                () -> {
                    final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_kosh_x, true,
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
