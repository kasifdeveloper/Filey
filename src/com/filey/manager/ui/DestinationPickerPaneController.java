package com.filey.manager.ui;

import com.filey.manager.util.FileyThemeEngine;
import android.content.res.ColorStateList;
import android.app.Activity;
import android.os.Environment;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.engine.FileOps;
import com.filey.manager.service.FileTaskService;
import com.filey.manager.ui.view.KoshDialog;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * In-window Single-Activity Move/Copy Destination Picker hosted inside MainActivity's in_window_host.
 */
public class DestinationPickerPaneController {
    /** Implemented by MainActivity so DetailsSheetHelper & menus launch the picker in-window at 0ms. */
    public interface InWindowDestinationHost {
        void openDestinationPickerInWindow(ArrayList<String> paths, boolean isMove, long totalBytes);
    }

    private final Activity activity;
    private final View rootView;
    private final Runnable onClose;
    private Runnable onDataMutated;

    private ArrayList<String> sourcePaths = new ArrayList<>();
    private boolean isMove = true;
    private File rootDir;
    private File currentDir;

    private final TextView tvTitle, tvSub, tvBreadcrumb, tvDestName, btnTopAction, btnConfirm, btnUp;
    private final LinearLayout foldersContainer, recentsContainer;

    public DestinationPickerPaneController(Activity activity, ViewGroup parent, Runnable onClose) {
        this.activity = activity;
        this.onClose = onClose;
        this.rootView = LayoutInflater.from(activity).inflate(R.layout.activity_destination_picker, parent, false);
        AccentPalette.applyToTree(this.rootView);

        tvTitle = rootView.findViewById(R.id.tv_dp_title);
        tvSub = rootView.findViewById(R.id.tv_dp_sub);
        tvBreadcrumb = rootView.findViewById(R.id.tv_dp_breadcrumb);
        tvDestName = rootView.findViewById(R.id.tv_dp_dest_name);
        btnTopAction = rootView.findViewById(R.id.btn_dp_top_action);
        btnConfirm = rootView.findViewById(R.id.btn_dp_confirm);
        btnUp = rootView.findViewById(R.id.btn_dp_up);
        foldersContainer = rootView.findViewById(R.id.container_dp_folders);
        recentsContainer = rootView.findViewById(R.id.container_dp_recents);

        int accent = AccentPalette.getAccentColor(activity);
        int onAccent = AccentPalette.getOnAccentColor(activity);
        ThemeHelper.tintAccentPill(btnTopAction, accent, activity);
        btnTopAction.setTextColor(accent);
        btnTopAction.setCompoundDrawableTintList(ColorStateList.valueOf(accent));
        ThemeHelper.tintAccentPill(btnUp, accent, activity);
        btnUp.setTextColor(accent);
        btnUp.setCompoundDrawableTintList(ColorStateList.valueOf(accent));
        if (btnConfirm.getBackground() != null) {
            btnConfirm.getBackground().mutate().setTint(accent);
        }
        btnConfirm.setTextColor(onAccent);
                View dockBottom = rootView.findViewById(R.id.dock_dp_bottom);
        if (dockBottom != null) {
            dockBottom.setBackground(FileyThemeEngine.rounded(activity, AccentPalette.getHeroContainer(activity), 36f));
        }

        View badgeNew = rootView.findViewById(R.id.badge_dp_new_folder);
        ImageView ivNew = rootView.findViewById(R.id.iv_dp_new_folder);
        ThemeHelper.tintBadge(badgeNew, ivNew, accent, activity);

        View btnClose = rootView.findViewById(R.id.btn_dp_close);
        View rowNew = rootView.findViewById(R.id.row_dp_new_folder);
        ThemeHelper.applyPressScale(btnClose);
        ThemeHelper.applyPressScale(btnTopAction);
        ThemeHelper.applyPressScale(btnConfirm);
        ThemeHelper.applyPressScale(btnUp);

        btnClose.setOnClickListener(v -> { if (this.onClose != null) this.onClose.run(); });
        btnTopAction.setOnClickListener(v -> executeTransfer());
        btnConfirm.setOnClickListener(v -> executeTransfer());
        btnUp.setOnClickListener(v -> navigateUp());
        rowNew.setOnClickListener(v -> promptNewFolder());
    }

    public void setOnDataMutated(Runnable r) {
        this.onDataMutated = r;
    }

    public View getView() {
        return rootView;
    }

    public void open(ArrayList<String> paths, boolean move, long totalBytes) {
        if (paths == null || paths.isEmpty()) {
            if (onClose != null) onClose.run();
            return;
        }
        this.sourcePaths = new ArrayList<>(paths);
        this.isMove = move;
        this.rootDir = Environment.getExternalStorageDirectory();
        this.currentDir = rootDir;

        int count = sourcePaths.size();
        String verb = isMove ? "Move" : "Copy";
        tvTitle.setText(verb + " to");
        tvSub.setText(count + (count == 1 ? " item" : " items")
                + (totalBytes > 0 ? " \u00B7 " + FormatUtils.formatSize(totalBytes) : ""));
        btnTopAction.setText(verb + " here");
        ThemeHelper.setCenteredIconText(btnConfirm, R.drawable.ic_fl_check, AccentPalette.getOnAccentColor(activity), verb + " " + count + (count == 1 ? " item" : " items"), 18, 8);

        renderRecents();
        renderDir();
    }

    public boolean handleBack() {
        if (currentDir != null && rootDir != null
                && !currentDir.getAbsolutePath().equals(rootDir.getAbsolutePath())) {
            navigateUp();
            return true;
        }
        if (onClose != null) onClose.run();
        return true;
    }

    private void renderRecents() {
        recentsContainer.removeAllViews();
        List<File> chips = new ArrayList<>();
        String last = AppPrefs.getLastDestination(activity);
        if (last != null) {
            File f = new File(last);
            if (f.exists() && f.isDirectory()) chips.add(f);
        }
        if (rootDir != null) {
            for (String sub : new String[]{"Download", "Documents", "Pictures"}) {
                File f = new File(rootDir, sub);
                if (f.exists() && f.isDirectory() && !chips.contains(f)) chips.add(f);
            }
        }
        int accent = AccentPalette.getAccentColor(activity);
        for (File dir : chips) {
            LinearLayout chip = new LinearLayout(activity);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackgroundResource(R.drawable.bg_fy_pill_28);
            chip.setPadding(ThemeHelper.dp(activity, 13), 0, ThemeHelper.dp(activity, 13), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, ThemeHelper.dp(activity, 34));
            lp.rightMargin = ThemeHelper.dp(activity, 8);

            ImageView iv = new ImageView(activity);
            iv.setImageResource(R.drawable.ic_fl_folder);
            iv.setColorFilter(accent);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ThemeHelper.dp(activity, 14), ThemeHelper.dp(activity, 14));
            ilp.rightMargin = ThemeHelper.dp(activity, 6);
            chip.addView(iv, ilp);

            TextView tv = new TextView(activity);
            tv.setText(dir.getName());
            tv.setTextColor(activity.getColor(R.color.text_primary));
            tv.setTextSize(12.5f);
            chip.addView(tv);

            chip.setOnClickListener(v -> {
                currentDir = dir;
                renderDir();
            });
            recentsContainer.addView(chip, lp);
        }
    }

    private void renderDir() {
        renderDir(0);
    }

    private void renderDir(int navDir) {
        if (currentDir == null) return;
        boolean atRoot = rootDir != null && currentDir.getAbsolutePath().equals(rootDir.getAbsolutePath());
        btnUp.setVisibility(atRoot ? View.GONE : View.VISIBLE);

        String rel = atRoot ? "Internal storage"
                : "Internal storage \u203A " + currentDir.getAbsolutePath()
                        .replace(rootDir.getAbsolutePath() + "/", "")
                        .replace("/", " \u203A ");
        tvBreadcrumb.setText(rel);
        tvDestName.setText(atRoot ? "Internal storage" : currentDir.getName());

        foldersContainer.removeAllViews();
        File[] children = currentDir.listFiles();
        List<File> dirs = new ArrayList<>();
        if (children != null) {
            for (File c : children) {
                if (c.isDirectory() && (!c.getName().startsWith(".") || AppPrefs.showHiddenFiles(activity))) {
                    dirs.add(c);
                }
            }
        }
        dirs.sort(Comparator.comparing(f -> f.getName().toLowerCase()));

        int accent = AccentPalette.getAccentColor(activity);
        int pad = ThemeHelper.dp(activity, 12);
        int gap = ThemeHelper.dp(activity, 8);
        for (File d : dirs) {
            LinearLayout row = new LinearLayout(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBackgroundResource(R.drawable.bg_fy_card_28);
            row.setPadding(pad, ThemeHelper.dp(activity, 10), pad, ThemeHelper.dp(activity, 10));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = gap;
            row.setOnClickListener(v -> {
                currentDir = d;
                renderDir(1);
            });

            FrameLayout tile = new FrameLayout(activity);
            tile.setBackgroundResource(R.drawable.bg_fy_icon_badge_14);
            ImageView iv = new ImageView(activity);
            iv.setImageResource(R.drawable.ic_fl_folder);
            ThemeHelper.tintBadge(tile, iv, accent, activity);
            tile.addView(iv, new FrameLayout.LayoutParams(
                    ThemeHelper.dp(activity, 18), ThemeHelper.dp(activity, 18), Gravity.CENTER));
            row.addView(tile, new LinearLayout.LayoutParams(ThemeHelper.dp(activity, 38), ThemeHelper.dp(activity, 38)));

            LinearLayout texts = new LinearLayout(activity);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(ThemeHelper.dp(activity, 12), 0, ThemeHelper.dp(activity, 8), 0);

            TextView nm = new TextView(activity);
            nm.setText(d.getName());
            nm.setTextColor(activity.getColor(R.color.text_primary));
            nm.setTextSize(14.5f);
            texts.addView(nm);

            String[] list = d.list();
            int cnt = list != null ? list.length : 0;
            TextView mt = new TextView(activity);
            mt.setText(cnt + (cnt == 1 ? " item" : " items"));
            mt.setTextColor(activity.getColor(R.color.text_tertiary));
            mt.setTextSize(11.5f);
            mt.setFontFeatureSettings("tnum");
            texts.addView(mt);
            row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            ImageView chev = new ImageView(activity);
            chev.setImageResource(R.drawable.ic_fl_right);
            chev.setColorFilter(activity.getColor(R.color.text_tertiary));
            row.addView(chev, new LinearLayout.LayoutParams(ThemeHelper.dp(activity, 16), ThemeHelper.dp(activity, 16)));

            foldersContainer.addView(row, rlp);
        }
        if (navDir != 0 && !MotionSpec.isReducedMotion(activity)) {
            foldersContainer.animate().cancel();
            float dx = ThemeHelper.dp(activity, 36f) * navDir;
            foldersContainer.setAlpha(1f);
            foldersContainer.setTranslationX(dx);
            foldersContainer.animate()
                    .translationX(0f)
                    .setDuration(165L)
                    .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                    .withLayer()
                    .start();
        }
    }

    private void navigateUp() {
        if (currentDir == null || rootDir == null) return;
        if (currentDir.getAbsolutePath().equals(rootDir.getAbsolutePath())) return;
        File parent = currentDir.getParentFile();
        if (parent != null) {
            currentDir = parent;
            renderDir(-1);
        }
    }

    private void promptNewFolder() {
        KoshDialog.input(activity, R.drawable.ic_fl_folder, "New folder",
                "Folder name", "", InputType.TYPE_CLASS_TEXT, "Create", name -> {
                    if (!name.isEmpty() && FileOps.createFolder(activity, currentDir.getAbsolutePath(), name)) {
                        currentDir = new File(currentDir, name);
                        renderDir();
                    }
                });
    }

    private void executeTransfer() {
        if (currentDir == null) return;
        AppPrefs.setLastDestination(activity, currentDir.getAbsolutePath());
        FileTaskService.startCopyOrMove(activity, sourcePaths, currentDir.getAbsolutePath(), isMove);
        Toast.makeText(activity, (isMove ? "Moving" : "Copying") + " to " + currentDir.getName(), Toast.LENGTH_SHORT).show();
        if (onDataMutated != null) onDataMutated.run();
        if (onClose != null) onClose.run();
    }
}
