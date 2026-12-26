package com.filey.manager.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.engine.FileOps;
import com.filey.manager.model.FileItem;
import com.filey.manager.ui.view.KoshDialog;
import com.filey.manager.ui.view.KoshProgressSheet;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Flagship Google-Files-grade Smart Rename Helper:
 * - Single Rename: smart base-name selection (preserves .ext & compound .tar.gz),
 *   live inline validation (illegal chars, 255-byte limit, same-folder collision),
 *   extension-change safety guard, background execution via FileOps.renameDetailed().
 * - Batch Rename (2+ items): prefix + zero-padded sequence with live before/after preview
 *   and KoshProgressSheet progress + cancel support.
 */
public final class FileRenameHelper {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final String[] COMPOUND_EXTS = {
            ".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst", ".tar.lz4"
    };

    public interface RenameCallback {
        void onRenamed(File oldFile, File newFile);
    }

    public interface BatchRenameCallback {
        void onBatchRenamed(Map<String, File> renamedMap);
    }

    private FileRenameHelper() {}

    public static void showRenameDialog(Activity activity, FileItem item, RenameCallback cb) {
        if (activity == null || item == null || item.path == null) return;
        showRenameDialog(activity, new File(item.path), cb);
    }

    public static void showRenameDialog(Activity activity, File target, RenameCallback cb) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || target == null) return;
        if (!target.exists()) {
            Toast.makeText(activity, "File no longer exists", Toast.LENGTH_SHORT).show();
            return;
        }
        final boolean isDir = target.isDirectory();
        final String originalName = target.getName();
        final File parentDir = target.getParentFile();
        final String originalExt = isDir ? "" : extractExtension(originalName);

        final int accent = AccentPalette.getAccentColor(activity);
        final int onAccent = AccentPalette.getOnAccentColor(activity);
        final int danger = activity.getColor(R.color.kosh_brick);
        final int rim = activity.getColor(R.color.surface_rim);
        final int inputFill = activity.getColor(R.color.bg_card_elevated);
        final int textPrimary = activity.getColor(R.color.text_primary);
        final int textSecondary = activity.getColor(R.color.text_secondary);
        final int textTertiary = activity.getColor(R.color.text_tertiary);

        Dialog dialog = createDialogShell(activity);
        LinearLayout card = buildDialogCard(activity);

        // Header
        String sub = parentDir != null ? parentDir.getName() : null;
        addDialogHeader(activity, card, isDir ? "Rename folder" : "Rename", sub, accent);

        // Input field
        final EditText et = new EditText(activity);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        et.setImeOptions(EditorInfo.IME_ACTION_DONE);
        et.setHint(isDir ? "Folder name" : "File name");
        et.setTextColor(textPrimary);
        et.setHintTextColor(textTertiary);
        et.setTextSize(14.5f);
        int padH = ThemeHelper.dp(activity, 14);
        int padV = ThemeHelper.dp(activity, 12);
        et.setPadding(padH, padV, padH, padV);

        final GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(inputFill);
        inputBg.setCornerRadius(ThemeHelper.dp(activity, 14));
        inputBg.setStroke(ThemeHelper.dp(activity, 1.5f), accent);
        et.setBackground(inputBg);

        et.setText(originalName);
        int[] selRange = computeSmartSelection(originalName, isDir);
        et.setSelection(selRange[0], selRange[1]);

        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = ThemeHelper.dp(activity, 14);
        card.addView(et, ilp);

        // Live inline validation message
        final TextView tvError = new TextView(activity);
        tvError.setTextColor(danger);
        tvError.setTextSize(12f);
        tvError.setVisibility(View.GONE);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = ThemeHelper.dp(activity, 6);
        elp.leftMargin = ThemeHelper.dp(activity, 4);
        card.addView(tvError, elp);

        // Buttons row
        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brp.topMargin = ThemeHelper.dp(activity, 18);

        TextView btnCancel = makeTonalPill(activity, "Cancel", textPrimary);
        btnCancel.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ThemeHelper.dp(activity, 44), 1f);
        nlp.rightMargin = ThemeHelper.dp(activity, 10);
        btnRow.addView(btnCancel, nlp);

        final TextView btnRename = makeFilledPill(activity, "Rename", accent, onAccent);
        btnRename.setEnabled(false);
        btnRename.setAlpha(0.45f);
        btnRow.addView(btnRename, new LinearLayout.LayoutParams(0, ThemeHelper.dp(activity, 44), 1f));
        card.addView(btnRow, brp);

        final Runnable updateValidation = () -> {
            String raw = et.getText() != null ? et.getText().toString() : "";
            String trimmed = raw.trim();
            if (trimmed.equals(originalName)) {
                tvError.setVisibility(View.GONE);
                inputBg.setStroke(ThemeHelper.dp(activity, 1.5f), rim);
                btnRename.setEnabled(false);
                btnRename.setAlpha(0.45f);
                return;
            }
            String err = FileOps.validateFileName(trimmed);
            if (err == null && parentDir != null) {
                boolean caseOnly = originalName.equalsIgnoreCase(trimmed);
                if (!caseOnly && new File(parentDir, trimmed).exists()) {
                    err = "An item with this name already exists";
                }
            }
            if (err != null) {
                tvError.setText(err);
                tvError.setVisibility(View.VISIBLE);
                inputBg.setStroke(ThemeHelper.dp(activity, 1.5f), danger);
                btnRename.setEnabled(false);
                btnRename.setAlpha(0.45f);
            } else {
                tvError.setVisibility(View.GONE);
                inputBg.setStroke(ThemeHelper.dp(activity, 1.5f), accent);
                btnRename.setEnabled(true);
                btnRename.setAlpha(1f);
            }
        };

        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { updateValidation.run(); }
        });

        final Runnable submitAction = () -> {
            if (!btnRename.isEnabled()) return;
            final String newName = et.getText() != null ? et.getText().toString().trim() : "";
            if (newName.isEmpty() || newName.equals(originalName)) {
                dialog.dismiss();
                return;
            }
            dialog.dismiss();

            // Extension-change safety guard for regular files
            if (!isDir && !originalExt.isEmpty()) {
                String newExt = extractExtension(newName);
                if (!originalExt.equalsIgnoreCase(newExt)) {
                    String msg = newExt.isEmpty()
                            ? ("Removing the \"" + originalExt + "\" extension may prevent apps from opening this file. Rename anyway?")
                            : ("Changing \"" + originalExt + "\" to \"" + newExt + "\" may make this file unreadable in some apps. Rename anyway?");
                    KoshDialog.confirm(activity, R.drawable.ic_kosh_rename, true,
                            "Change file extension?", msg, "Rename anyway",
                            () -> executeSingleRename(activity, target, newName, cb));
                    return;
                }
            }
            executeSingleRename(activity, target, newName, cb);
        };

        btnRename.setOnClickListener(v -> submitAction.run());
        et.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitAction.run();
                return true;
            }
            return false;
        });

        showDialogWithKeyboard(activity, dialog, card, et);
    }

    private static void executeSingleRename(Activity activity, File target, String newName, RenameCallback cb) {
        final String oldPath = target.getAbsolutePath();
        IO.execute(() -> {
            final FileOps.RenameResult res = FileOps.renameDetailed(activity, oldPath, newName);
            MAIN.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (res.ok && res.newFile != null) {
                    Toast.makeText(activity, "Renamed", Toast.LENGTH_SHORT).show();
                    if (cb != null) cb.onRenamed(res.oldFile, res.newFile);
                } else {
                    String msg = res.errorMessage != null ? res.errorMessage : "Could not rename";
                    Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    /**
     * Batch rename dialog for 2+ selected files: prefix + zero-padded numbering (e.g. Trip_001.jpg)
     * preserving each file's original extension, with live preview & KoshProgressSheet.
     */
    public static void showBatchRenameDialog(Activity activity, List<String> paths, BatchRenameCallback cb) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || paths == null || paths.isEmpty()) return;
        if (paths.size() == 1) {
            showRenameDialog(activity, new File(paths.get(0)), (oldF, newF) -> {
                if (cb != null) {
                    Map<String, File> map = new LinkedHashMap<>();
                    map.put(oldF.getAbsolutePath(), newF);
                    cb.onBatchRenamed(map);
                }
            });
            return;
        }

        final List<File> targets = new ArrayList<>();
        for (String p : paths) {
            if (p == null) continue;
            File f = new File(p);
            if (f.exists()) targets.add(f);
        }
        if (targets.isEmpty()) return;

        final int accent = AccentPalette.getAccentColor(activity);
        final int onAccent = AccentPalette.getOnAccentColor(activity);
        final int danger = activity.getColor(R.color.kosh_brick);
        final int inputFill = activity.getColor(R.color.bg_card_elevated);
        final int rim = activity.getColor(R.color.surface_rim);
        final int textPrimary = activity.getColor(R.color.text_primary);
        final int textSecondary = activity.getColor(R.color.text_secondary);
        final int textTertiary = activity.getColor(R.color.text_tertiary);

        String defaultPrefix = "File";
        File firstParent = targets.get(0).getParentFile();
        if (firstParent != null && firstParent.getName() != null && !firstParent.getName().isEmpty()
                && !"0".equals(firstParent.getName())) {
            defaultPrefix = firstParent.getName();
        }

        Dialog dialog = createDialogShell(activity);
        LinearLayout card = buildDialogCard(activity);
        addDialogHeader(activity, card, "Rename " + targets.size() + " items",
                null, accent);

        final EditText et = new EditText(activity);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        et.setImeOptions(EditorInfo.IME_ACTION_DONE);
        et.setHint("Name");
        et.setTextColor(textPrimary);
        et.setHintTextColor(textTertiary);
        et.setTextSize(14.5f);
        int padH = ThemeHelper.dp(activity, 14);
        int padV = ThemeHelper.dp(activity, 12);
        et.setPadding(padH, padV, padH, padV);

        final GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(inputFill);
        inputBg.setCornerRadius(ThemeHelper.dp(activity, 14));
        inputBg.setStroke(ThemeHelper.dp(activity, 1.5f), accent);
        et.setBackground(inputBg);
        et.setText(defaultPrefix);
        et.setSelection(0, defaultPrefix.length());

        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = ThemeHelper.dp(activity, 14);
        card.addView(et, ilp);

        final TextView tvError = new TextView(activity);
        tvError.setTextColor(danger);
        tvError.setTextSize(12f);
        tvError.setVisibility(View.GONE);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = ThemeHelper.dp(activity, 6);
        elp.leftMargin = ThemeHelper.dp(activity, 4);
        card.addView(tvError, elp);

        // Live before -> after preview box
        final TextView tvPreview = new TextView(activity);
        tvPreview.setTextColor(textSecondary);
        tvPreview.setTextSize(12f);
        tvPreview.setLineSpacing(ThemeHelper.dp(activity, 3), 1f);
        int pPad = ThemeHelper.dp(activity, 12);
        tvPreview.setPadding(pPad, ThemeHelper.dp(activity, 10), pPad, ThemeHelper.dp(activity, 10));
        GradientDrawable prevBg = new GradientDrawable();
        prevBg.setColor(inputFill);
        prevBg.setCornerRadius(ThemeHelper.dp(activity, 12));
        prevBg.setStroke(ThemeHelper.dp(activity, 1), rim);
        tvPreview.setBackground(prevBg);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = ThemeHelper.dp(activity, 10);
        card.addView(tvPreview, plp);

        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brp.topMargin = ThemeHelper.dp(activity, 18);

        TextView btnCancel = makeTonalPill(activity, "Cancel", textPrimary);
        btnCancel.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ThemeHelper.dp(activity, 44), 1f);
        nlp.rightMargin = ThemeHelper.dp(activity, 10);
        btnRow.addView(btnCancel, nlp);

        final TextView btnRename = makeFilledPill(activity, "Rename all", accent, onAccent);
        btnRow.addView(btnRename, new LinearLayout.LayoutParams(0, ThemeHelper.dp(activity, 44), 1f));
        card.addView(btnRow, brp);

        final int digits = Math.max(2, String.valueOf(targets.size()).length());
        final Runnable refreshPreview = () -> {
            String prefix = et.getText() != null ? et.getText().toString().trim() : "";
            String err = FileOps.validateFileName(prefix);
            if (err != null) {
                tvError.setText(err);
                tvError.setVisibility(View.VISIBLE);
                inputBg.setStroke(ThemeHelper.dp(activity, 1.5f), danger);
                btnRename.setEnabled(false);
                btnRename.setAlpha(0.45f);
                return;
            }
            tvError.setVisibility(View.GONE);
            inputBg.setStroke(ThemeHelper.dp(activity, 1.5f), accent);
            btnRename.setEnabled(true);
            btnRename.setAlpha(1f);

            StringBuilder sb = new StringBuilder();
            int show = Math.min(3, targets.size());
            for (int i = 0; i < show; i++) {
                File f = targets.get(i);
                String ext = f.isDirectory() ? "" : extractExtension(f.getName());
                String num = formatSeq(i + 1, digits);
                if (i > 0) sb.append('\n');
                sb.append(truncateMiddle(f.getName(), 20)).append("  \u2192  ").append(prefix).append('_').append(num).append(ext);
            }
            if (targets.size() > show) {
                sb.append("\n+ ").append(targets.size() - show).append(" more");
            }
            tvPreview.setText(sb.toString());
        };
        refreshPreview.run();

        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { refreshPreview.run(); }
        });

        final Runnable submitBatch = () -> {
            if (!btnRename.isEnabled()) return;
            final String prefix = et.getText() != null ? et.getText().toString().trim() : "";
            if (FileOps.validateFileName(prefix) != null) return;
            dialog.dismiss();

            final AtomicBoolean cancel = new AtomicBoolean(false);
            final KoshProgressSheet sheet = KoshProgressSheet.show(activity, R.drawable.ic_kosh_rename, false,
                    "Renaming " + targets.size() + " items\u2026", false, () -> cancel.set(true));

            IO.execute(() -> {
                final Map<String, File> renamedMap = new LinkedHashMap<>();
                int total = targets.size();
                int seq = 1;
                for (int i = 0; i < total; i++) {
                    if (cancel.get()) break;
                    File src = targets.get(i);
                    if (sheet != null) sheet.updateItemProgress(i, total, src.getName());
                    File parent = src.getParentFile();
                    if (!src.exists() || parent == null) continue;
                    String ext = src.isDirectory() ? "" : extractExtension(src.getName());
                    String candidate;
                    do {
                        candidate = prefix + "_" + formatSeq(seq++, digits) + ext;
                    } while (!candidate.equalsIgnoreCase(src.getName()) && new File(parent, candidate).exists());

                    FileOps.RenameResult res = FileOps.renameDetailed(activity, src.getAbsolutePath(), candidate);
                    if (res.ok && res.newFile != null) {
                        renamedMap.put(src.getAbsolutePath(), res.newFile);
                    }
                    if (sheet != null) sheet.updateItemProgress(i + 1, total, candidate);
                }
                MAIN.post(() -> {
                    if (sheet != null) sheet.dismissSafely();
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    int count = renamedMap.size();
                    Toast.makeText(activity,
                            cancel.get() ? ("Cancelled (" + count + " renamed)") : ("Renamed " + count + " item(s)"),
                            Toast.LENGTH_SHORT).show();
                    if (cb != null) cb.onBatchRenamed(renamedMap);
                });
            });
        };

        btnRename.setOnClickListener(v -> submitBatch.run());
        et.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitBatch.run();
                return true;
            }
            return false;
        });

        showDialogWithKeyboard(activity, dialog, card, et);
    }

    /**
     * Computes [start, end] selection indices so typing replaces only the base name,
     * keeping extensions (including .tar.gz) and leading dots on hidden files safe.
     */
    public static int[] computeSmartSelection(String name, boolean isDir) {
        if (name == null || name.isEmpty()) return new int[]{0, 0};
        if (isDir) return new int[]{0, name.length()};
        String ext = extractExtension(name);
        if (!ext.isEmpty()) {
            int end = name.length() - ext.length();
            if (end > 0) return new int[]{0, end};
        }
        if (name.startsWith(".") && name.length() > 1) {
            return new int[]{1, name.length()};
        }
        return new int[]{0, name.length()};
    }

    /**
     * Returns the extension including leading dot (e.g. ".jpg", ".tar.gz"), or "" if none.
     */
    public static String extractExtension(String name) {
        if (name == null || name.isEmpty()) return "";
        String lower = name.toLowerCase(Locale.ROOT);
        for (String ce : COMPOUND_EXTS) {
            if (lower.endsWith(ce) && name.length() > ce.length()) {
                return name.substring(name.length() - ce.length());
            }
        }
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return "";
        return name.substring(dot);
    }

    private static String formatSeq(int n, int digits) {
        String s = String.valueOf(n);
        if (s.length() >= digits) return s;
        StringBuilder sb = new StringBuilder(digits);
        for (int i = s.length(); i < digits; i++) sb.append('0');
        sb.append(s);
        return sb.toString();
    }

    private static String truncateMiddle(String s, int max) {
        if (s == null || s.length() <= max) return s != null ? s : "";
        int keep = (max - 1) / 2;
        return s.substring(0, keep) + "\u2026" + s.substring(s.length() - keep);
    }

    private static Dialog createDialogShell(Activity a) {
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (d.getWindow() != null) d.getWindow().setWindowAnimations(0);
        d.setCancelable(true);
        d.setCanceledOnTouchOutside(true);
        return d;
    }

    private static LinearLayout buildDialogCard(Activity a) {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(a.getColor(R.color.bg_card));
        bg.setCornerRadius(ThemeHelper.dp(a, 24));
        bg.setStroke(ThemeHelper.dp(a, 1), a.getColor(R.color.surface_rim));
        card.setBackground(bg);
        int pad = ThemeHelper.dp(a, 22);
        card.setPadding(pad, pad, pad, ThemeHelper.dp(a, 20));
        return card;
    }

    private static void addDialogHeader(Activity a, LinearLayout card, String title, String subtitle, int accent) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badge = new FrameLayout(a);
        badge.setBackgroundResource(R.drawable.bg_flagship_icon_badge);
        ImageView iv = new ImageView(a);
        iv.setImageResource(R.drawable.ic_kosh_rename);
        ThemeHelper.tintBadge(badge, iv, accent, a);
        badge.addView(iv, new FrameLayout.LayoutParams(
                ThemeHelper.dp(a, 18), ThemeHelper.dp(a, 18), Gravity.CENTER));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ThemeHelper.dp(a, 38), ThemeHelper.dp(a, 38));
        blp.rightMargin = ThemeHelper.dp(a, 12);
        row.addView(badge, blp);

        LinearLayout titles = new LinearLayout(a);
        titles.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(a);
        tvTitle.setText(title);
        tvTitle.setTextColor(a.getColor(R.color.text_primary));
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(tvTitle);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(a);
            tvSub.setText(subtitle);
            tvSub.setTextColor(a.getColor(R.color.text_secondary));
            tvSub.setTextSize(12f);
            tvSub.setSingleLine(true);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = ThemeHelper.dp(a, 2);
            titles.addView(tvSub, slp);
        }

        row.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row);
    }

    private static TextView makeTonalPill(Activity a, String label, int textColor) {
        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTextColor(textColor);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setBackgroundResource(R.drawable.bg_flagship_btn_tonal);
        ThemeHelper.applyPressScale(tv);
        return tv;
    }

    private static TextView makeFilledPill(Activity a, String label, int bgColor, int textColor) {
        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTextColor(textColor);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(ThemeHelper.dp(a, 22));
        tv.setBackground(bg);
        ThemeHelper.applyPressScale(tv);
        return tv;
    }

    private static void showDialogWithKeyboard(Activity a, Dialog d, LinearLayout card, EditText et) {
        FrameLayout wrapper = new FrameLayout(a);
        int side = ThemeHelper.dp(a, 22);
        wrapper.setPadding(side, side, side, side);
        wrapper.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        d.setContentView(wrapper);

        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        d.show();
        et.requestFocus();
    }
}
