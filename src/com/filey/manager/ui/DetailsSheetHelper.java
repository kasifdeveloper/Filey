package com.filey.manager.ui;

import android.app.Activity;
import android.text.InputType;
import com.filey.manager.ui.view.KoshDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.media.ExifInterface;
import android.os.Build;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.data.TrashStore;
import com.filey.manager.engine.FileOps;
import com.filey.manager.model.FileItem;
import com.filey.manager.ui.view.KoshBottomSheet;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MimeUtils;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;

public final class DetailsSheetHelper {

    public interface Callback {
        void onChanged();
        default void onOpenRequested(File file) {}
    }

    private DetailsSheetHelper() {}

    public static void show(Activity activity, FileItem item, Runnable onChanged) {
        show(activity, item, onChanged, null);
    }

    public static void show(Activity activity, FileItem item, Runnable onChanged,
                            FileRenameHelper.RenameCallback onRenamed) {
        if (item == null || item.path == null) return;
        show(activity, new File(item.path), onChanged == null ? null : (Callback) onChanged::run, onRenamed);
    }

    public static void show(Activity activity, FileItem item) {
        if (activity == null || item == null) return;
        show(activity, new File(item.path), null, null);
    }

    public static void show(Activity activity, File file, Callback callback) {
        show(activity, file, callback, null);
    }

    public static void show(Activity activity, File file, Callback callback,
                            FileRenameHelper.RenameCallback onRenamed) {
        if (activity == null || file == null || !file.exists()) return;

        View view = LayoutInflater.from(activity).inflate(R.layout.sheet_file_details, null);
        AccentPalette.applyToTree(view);
        Dialog dialog = new Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar);
        dialog.setContentView(view);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT);
            dialog.getWindow().setStatusBarColor(activity.getColor(R.color.fy_canvas));
            dialog.getWindow().setNavigationBarColor(activity.getColor(R.color.fy_canvas));
        }
        View btnBack = view.findViewById(R.id.btn_det_back);
        if (btnBack != null) btnBack.setOnClickListener(v -> dialog.dismiss());
        View btnSharePill = view.findViewById(R.id.btn_det_share_pill);
        if (btnSharePill != null) {
            ThemeHelper.applyPressScale(btnSharePill);
            btnSharePill.setOnClickListener(v -> {
                try {
                    android.net.Uri uri = com.filey.manager.provider.FileyContentProvider.uriForFile(file);
                    Intent sh = new Intent(Intent.ACTION_SEND);
                    sh.setType(MimeUtils.guessMime(file.getName()));
                    sh.putExtra(Intent.EXTRA_STREAM, uri);
                    sh.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    activity.startActivity(Intent.createChooser(sh, "Share"));
                } catch (Exception ignored) {}
            });
        }

        View badgeIcon = view.findViewById(R.id.badge_det_icon);
        ImageView ivIcon = view.findViewById(R.id.iv_det_icon);
        TextView tvName = view.findViewById(R.id.tv_det_name);
        TextView tvSub = view.findViewById(R.id.tv_det_sub);
        TextView btnOpenPill = view.findViewById(R.id.btn_det_open_pill);

        TextView tvSize = view.findViewById(R.id.tv_det_size);
        TextView tvFact2Lbl = view.findViewById(R.id.tv_det_fact2_lbl);
        TextView tvFact2Val = view.findViewById(R.id.tv_det_fact2_val);
        TextView tvModified = view.findViewById(R.id.tv_det_modified);
        TextView tvCreated = view.findViewById(R.id.tv_det_created);
        TextView tvLocation = view.findViewById(R.id.tv_det_location);
        TextView tvPerms = view.findViewById(R.id.tv_det_perms);

        boolean isDir = file.isDirectory();
        String name = file.getName();
        String ext = getExtension(name);
        String mime = isDir ? "inode/directory" : MimeUtils.guessMime(name);
        int accent = AccentPalette.getAccentColor(activity);

        // Screen 28 Exact: rich solid colored 112dp squircle hero badge (no grey stroke)
        boolean isNight = ThemeHelper.isNightActive(activity);
        int iconRes;
        int heroFill;
        int heroIconTint;
        String opensInLabel = "Open";
        if (isDir) {
            iconRes = R.drawable.ic_fl_folder;
            heroFill = AccentPalette.getSoftBg(activity);
            heroIconTint = accent;
        } else if (mime.startsWith("image/")) {
            iconRes = R.drawable.ic_fl_image;
            heroFill = activity.getColor(R.color.fy_badge_blue_bg);
            heroIconTint = activity.getColor(R.color.fy_badge_blue_fg);
        } else if (mime.startsWith("video/")) {
            iconRes = R.drawable.ic_fl_video;
            heroFill = activity.getColor(R.color.fy_badge_purple_bg);
            heroIconTint = activity.getColor(R.color.fy_badge_purple_fg);
        } else if (mime.startsWith("audio/")) {
            iconRes = R.drawable.ic_fl_music;
            heroFill = activity.getColor(R.color.fy_badge_green_bg);
            heroIconTint = activity.getColor(R.color.fy_badge_green_fg);
        } else if ("pdf".equals(ext)) {
            iconRes = R.drawable.ic_fl_doc;
            heroFill = activity.getColor(R.color.fy_badge_red_bg);
            heroIconTint = activity.getColor(R.color.fy_badge_red_fg);
        } else if ("zip".equals(ext) || "rar".equals(ext) || "7z".equals(ext) || "tar".equals(ext) || "gz".equals(ext)) {
            iconRes = R.drawable.ic_fl_zip;
            heroFill = activity.getColor(R.color.fy_badge_amber_bg);
            heroIconTint = activity.getColor(R.color.fy_badge_amber_fg);
        } else {
            iconRes = R.drawable.ic_fl_doc;
            heroFill = activity.getColor(R.color.fy_badge_blue_bg);
            heroIconTint = activity.getColor(R.color.fy_badge_blue_fg);
        }
        ivIcon.setImageResource(iconRes);
        ivIcon.setColorFilter(heroIconTint);
        android.graphics.drawable.GradientDrawable heroBg = new android.graphics.drawable.GradientDrawable();
        heroBg.setColor(heroFill);
        heroBg.setCornerRadius(ThemeHelper.dp(activity, 32f));
        badgeIcon.setBackground(heroBg);

        tvName.setText(name);

        // Screen 28 Exact Twin Bottom Pills: deep teal Share + bright mint Open, both tightly centered
        int onAcc = AccentPalette.getOnAccentColor(activity);
        if (btnSharePill instanceof TextView) {
            TextView tvShare = (TextView) btnSharePill;
            android.graphics.drawable.GradientDrawable shBg = new android.graphics.drawable.GradientDrawable();
            shBg.setColor(AccentPalette.getHeroContainer(activity));
            shBg.setCornerRadius(ThemeHelper.dp(activity, 28f));
            tvShare.setBackground(shBg);
            int shareFg = activity.getColor(R.color.fy_hero_text);
            tvShare.setTextColor(shareFg);
            ThemeHelper.setCenteredIconText(tvShare, R.drawable.ic_fl_share, shareFg, "Share", 18, 8);
        }
        android.graphics.drawable.GradientDrawable openBg = new android.graphics.drawable.GradientDrawable();
        openBg.setColor(accent);
        openBg.setCornerRadius(ThemeHelper.dp(activity, 28f));
        btnOpenPill.setBackground(openBg);
        btnOpenPill.setTextColor(onAcc);
        ThemeHelper.setCenteredIconText(btnOpenPill, R.drawable.ic_lu_external_link, onAcc, opensInLabel, 18, 8);
        ThemeHelper.applyPressScale(btnOpenPill);

        // Fact 1: Size with exact byte count
        long len = isDir ? 0L : file.length();
        String friendlySize = FormatUtils.formatSize(len);
        String exactBytes = NumberFormat.getNumberInstance(Locale.US).format(len);
        if (isDir) {
            String[] children = file.list();
            int count = children != null ? children.length : 0;
            tvSub.setText("Folder · " + count + (count == 1 ? " item" : " items"));
            tvSize.setText(count + (count == 1 ? " item" : " items"));
        } else {
            String typeLabel = ext.isEmpty() ? "File" : ext.toUpperCase(Locale.US) + (mime.startsWith("image/") ? " image" : " file");
            tvSub.setText(typeLabel + " · " + friendlySize);
            tvSize.setText(friendlySize + " (" + exactBytes + " bytes)");
        }

        // Fact 2: Dimensions (images) / Items (folders) / MIME Type (other)
        if (isDir) {
            tvFact2Lbl.setText("Type");
            tvFact2Val.setText("Directory");
        } else if (mime.startsWith("image/")) {
            tvFact2Lbl.setText("Dimensions");
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), o);
            String dimText = (o.outWidth > 0 && o.outHeight > 0)
                    ? (o.outWidth + " × " + o.outHeight)
                    : (ext.isEmpty() ? "Image" : ext.toUpperCase(Locale.US));
            String exifSummary = readExifSummary(file.getAbsolutePath());
            tvFact2Val.setText(exifSummary.isEmpty() ? dimText : (dimText + " · " + exifSummary));
        } else {
            tvFact2Lbl.setText("Type");
            String prettyType;
            if ("pdf".equals(ext)) prettyType = "PDF document";
            else if ("zip".equals(ext) || "rar".equals(ext) || "7z".equals(ext)) prettyType = ext.toUpperCase(Locale.US) + " archive";
            else if ("doc".equals(ext) || "docx".equals(ext)) prettyType = "Word document";
            else if ("xls".equals(ext) || "xlsx".equals(ext) || "csv".equals(ext)) prettyType = "Spreadsheet";
            else if ("ppt".equals(ext) || "pptx".equals(ext)) prettyType = "Presentation";
            else if ("apk".equals(ext)) prettyType = "Android package (APK)";
            else if ("txt".equals(ext) || "md".equals(ext)) prettyType = "Text file";
            else if (mime.startsWith("video/")) prettyType = (ext.isEmpty() ? "Video" : ext.toUpperCase(Locale.US) + " video");
            else if (mime.startsWith("audio/")) prettyType = (ext.isEmpty() ? "Audio" : ext.toUpperCase(Locale.US) + " audio");
            else prettyType = mime;
            tvFact2Val.setText(prettyType);
        }

        // Fact 3 & 4: Modified & Created
        SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US);
        long modTime = file.lastModified();
        tvModified.setText(sdf.format(new Date(modTime)));
        long createdTime = modTime;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                BasicFileAttributes attrs = Files.readAttributes(file.toPath(), BasicFileAttributes.class);
                if (attrs.creationTime() != null && attrs.creationTime().toMillis() > 0) {
                    createdTime = attrs.creationTime().toMillis();
                }
            } catch (Throwable ignored) {}
        }
        tvCreated.setText(sdf.format(new Date(createdTime)));

        // Fact 5: Human-readable parent location (tappable to copy full path)
        String parent = file.getParent() != null ? file.getParent() : "/";
        String prettyLoc = parent;
        if (prettyLoc.equals("/storage/emulated/0")) {
            prettyLoc = "Internal storage";
        } else if (prettyLoc.startsWith("/storage/emulated/0/")) {
            prettyLoc = "Internal storage › " + prettyLoc.substring("/storage/emulated/0/".length()).replace("/", " › ");
        }
        tvLocation.setText(prettyLoc);
        view.findViewById(R.id.row_det_location).setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Path", file.getAbsolutePath()));
                Toast.makeText(activity, "Path copied", Toast.LENGTH_SHORT).show();
            }
        });

        // Fact 6: POSIX Permissions
        tvPerms.setText(formatPosixPermissions(file));

        // Open pill click
        btnOpenPill.setOnClickListener(v -> {
            dialog.dismiss();
            if (callback != null) {
                callback.onOpenRequested(file);
            }
        });

        View btnRename = view.findViewById(R.id.btn_det_rename);
        View btnMove = view.findViewById(R.id.btn_det_move);
        View btnCopy = view.findViewById(R.id.btn_det_copy);
        View btnDelete = view.findViewById(R.id.btn_det_delete);
        ThemeHelper.applyPressScale(btnRename);
        ThemeHelper.applyPressScale(btnMove);
        ThemeHelper.applyPressScale(btnCopy);
        ThemeHelper.applyPressScale(btnDelete);

        // Verb 1: Rename
        btnRename.setOnClickListener(v -> {
            dialog.dismiss();
            FileRenameHelper.showRenameDialog(activity, file, (oldFile, newFile) -> {
                if (onRenamed != null) {
                    onRenamed.onRenamed(oldFile, newFile);
                } else if (callback != null) {
                    callback.onChanged();
                }
            });
        });

        // Verb 2: Move
        btnMove.setOnClickListener(v -> {
            dialog.dismiss();
            ArrayList<String> list = new ArrayList<>();
            list.add(file.getAbsolutePath());
            if (activity instanceof DestinationPickerPaneController.InWindowDestinationHost) {
                ((DestinationPickerPaneController.InWindowDestinationHost) activity)
                        .openDestinationPickerInWindow(list, true, len);
                return;
            }
            Intent intent = new Intent(activity, DestinationPickerActivity.class);
            intent.putStringArrayListExtra(DestinationPickerActivity.EXTRA_PATHS, list);
            intent.putExtra(DestinationPickerActivity.EXTRA_IS_MOVE, true);
            intent.putExtra(DestinationPickerActivity.EXTRA_TOTAL_BYTES, len);
            activity.startActivity(intent);
        });

        // Verb 3: Copy
        btnCopy.setOnClickListener(v -> {
            dialog.dismiss();
            ArrayList<String> list = new ArrayList<>();
            list.add(file.getAbsolutePath());
            if (activity instanceof DestinationPickerPaneController.InWindowDestinationHost) {
                ((DestinationPickerPaneController.InWindowDestinationHost) activity)
                        .openDestinationPickerInWindow(list, false, len);
                return;
            }
            Intent intent = new Intent(activity, DestinationPickerActivity.class);
            intent.putStringArrayListExtra(DestinationPickerActivity.EXTRA_PATHS, list);
            intent.putExtra(DestinationPickerActivity.EXTRA_IS_MOVE, false);
            intent.putExtra(DestinationPickerActivity.EXTRA_TOTAL_BYTES, len);
            activity.startActivity(intent);
        });

        // Verb 4: Delete (Move to Trash)
        btnDelete.setOnClickListener(v -> {
            dialog.dismiss();
            KoshDialog.confirm(activity, R.drawable.ic_fl_trash, false,
                    "Move to Trash?",
                    file.getName() + " will be kept in Trash for 30 days.",
                    "Move to Trash", () -> {
                        int moved = TrashStore.get(activity).moveToTrash(Collections.singletonList(file.getAbsolutePath()));
                        if (moved > 0) {
                            Toast.makeText(activity, "Moved to Trash", Toast.LENGTH_SHORT).show();
                            if (callback != null) callback.onChanged();
                        } else {
                            int del = FileOps.deleteAll(activity, Collections.singletonList(file.getAbsolutePath()));
                            if (del > 0 && callback != null) callback.onChanged();
                        }
                    });
        });

        dialog.show();
    }

    private static String getExtension(String name) {
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) {
            return name.substring(dot + 1).toLowerCase(Locale.US);
        }
        return "";
    }

    private static String formatPosixPermissions(File f) {
        char d = f.isDirectory() ? 'd' : '-';
        char r = f.canRead() ? 'r' : '-';
        char w = f.canWrite() ? 'w' : '-';
        char x = f.canExecute() ? 'x' : '-';
        return "" + d + r + w + x + r + "-" + x + r + "-" + x;
    }

    @SuppressWarnings("deprecation")
    private static String readExifSummary(String path) {
        try {
            ExifInterface exif = new ExifInterface(path);
            StringBuilder sb = new StringBuilder();
            String model = exif.getAttribute(ExifInterface.TAG_MODEL);
            if (model != null && !model.trim().isEmpty()) {
                sb.append(model.trim());
            }
            String fnum = exif.getAttribute(ExifInterface.TAG_F_NUMBER);
            if (fnum != null && !fnum.trim().isEmpty()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append("f/").append(fnum.trim());
            }
            String focal = exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH);
            if (focal != null && !focal.trim().isEmpty()) {
                String mm = formatRational(focal.trim());
                if (!mm.isEmpty()) {
                    if (sb.length() > 0) sb.append(" · ");
                    sb.append(mm).append("mm");
                }
            }
            String iso = exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS);
            if (iso != null && !iso.trim().isEmpty()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append("ISO ").append(iso.trim());
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String formatRational(String raw) {
        try {
            int slash = raw.indexOf('/');
            if (slash > 0) {
                double num = Double.parseDouble(raw.substring(0, slash));
                double den = Double.parseDouble(raw.substring(slash + 1));
                if (den > 0.0) {
                    double val = num / den;
                    return String.format(Locale.US, "%.1f", val);
                }
            }
            return String.format(Locale.US, "%.1f", Double.parseDouble(raw));
        } catch (Throwable ignored) {
            return "";
        }
    }
}
