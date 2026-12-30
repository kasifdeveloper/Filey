package com.filey.manager.ui;

import com.filey.manager.util.FileyThemeEngine;
import android.content.res.ColorStateList;
import android.text.InputType;
import com.filey.manager.ui.view.KoshDialog;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;
import android.graphics.Typeface;
import com.filey.manager.engine.FileOps;
import com.filey.manager.engine.StorageEngine;
import com.filey.manager.model.StorageVolumeInfo;
import com.filey.manager.service.FileTaskService;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class DestinationPickerActivity extends BaseFileyActivity {
    public static final String EXTRA_PATHS = "extra_paths";
    public static final String EXTRA_IS_MOVE = "extra_is_move";
    public static final String EXTRA_TOTAL_BYTES = "extra_total_bytes";

    private ArrayList<String> sourcePaths;
    private boolean isMove;
    private List<StorageVolumeInfo> volumes = new ArrayList<>();
    private StorageVolumeInfo activeVolume;
    private File rootDir;
    private File currentDir;

    private TextView tvBreadcrumb, tvDestName, btnTopAction, btnConfirm, btnUp;
    private ImageView ivVolIcon;
    private View hsvVolumes;
    private LinearLayout volumesContainer, foldersContainer, recentsContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_destination_picker);

        sourcePaths = getIntent().getStringArrayListExtra(EXTRA_PATHS);
        if (sourcePaths == null || sourcePaths.isEmpty()) {
            finish();
            return;
        }
        isMove = getIntent().getBooleanExtra(EXTRA_IS_MOVE, true);
        long totalBytes = getIntent().getLongExtra(EXTRA_TOTAL_BYTES, 0L);

        volumes = StorageEngine.getStorageVolumes(this);
        if (volumes != null && !volumes.isEmpty()) {
            activeVolume = volumes.get(0);
            rootDir = new File(activeVolume.rootPath);
        } else {
            rootDir = Environment.getExternalStorageDirectory();
        }
        currentDir = rootDir;

        TextView tvTitle = findViewById(R.id.tv_dp_title);
        TextView tvSub = findViewById(R.id.tv_dp_sub);
        tvBreadcrumb = findViewById(R.id.tv_dp_breadcrumb);
        tvDestName = findViewById(R.id.tv_dp_dest_name);
        btnTopAction = findViewById(R.id.btn_dp_top_action);
        btnConfirm = findViewById(R.id.btn_dp_confirm);
        btnUp = findViewById(R.id.btn_dp_up);
        ivVolIcon = findViewById(R.id.iv_dp_vol_icon);
        hsvVolumes = findViewById(R.id.hsv_dp_volumes);
        volumesContainer = findViewById(R.id.container_dp_volumes);
        foldersContainer = findViewById(R.id.container_dp_folders);
        recentsContainer = findViewById(R.id.container_dp_recents);

        int count = sourcePaths.size();
        String verb = isMove ? "Move" : "Copy";
        tvTitle.setText(verb + " to");
        tvSub.setText(count + (count == 1 ? " item" : " items")
                + (totalBytes > 0 ? " · " + FormatUtils.formatSize(totalBytes) : ""));
        btnTopAction.setText(verb + " here");
        ThemeHelper.setCenteredIconText(btnConfirm, R.drawable.ic_fl_check, AccentPalette.getOnAccentColor(this), verb + " " + count + (count == 1 ? " item" : " items"), 18, 8);

        int accent = AccentPalette.getAccentColor(this);
        int onAccent = AccentPalette.getOnAccentColor(this);
        ThemeHelper.tintAccentPill(btnTopAction, accent, this);
        btnTopAction.setTextColor(accent);
        btnTopAction.setCompoundDrawableTintList(ColorStateList.valueOf(accent));
        ThemeHelper.tintAccentPill(btnUp, accent, this);
        btnUp.setTextColor(accent);
        btnUp.setCompoundDrawableTintList(ColorStateList.valueOf(accent));
        if (btnConfirm.getBackground() != null) {
            btnConfirm.getBackground().mutate().setTint(accent);
        }
        btnConfirm.setTextColor(onAccent);
                View dockBottom = findViewById(R.id.dock_dp_bottom);
        if (dockBottom != null) {
            dockBottom.setBackground(FileyThemeEngine.rounded(this, AccentPalette.getHeroContainer(this), 36f));
        }

        View badgeNew = findViewById(R.id.badge_dp_new_folder);
        ImageView ivNew = findViewById(R.id.iv_dp_new_folder);
        ThemeHelper.tintBadge(badgeNew, ivNew, accent, this);

        View btnClose = findViewById(R.id.btn_dp_close);
        View rowNew = findViewById(R.id.row_dp_new_folder);
        ThemeHelper.applyPressScale(btnClose);
        ThemeHelper.applyPressScale(btnTopAction);
        ThemeHelper.applyPressScale(btnConfirm);
        ThemeHelper.applyPressScale(btnUp);

        btnClose.setOnClickListener(v -> finish());
        btnTopAction.setOnClickListener(v -> executeTransfer());
        btnConfirm.setOnClickListener(v -> executeTransfer());
        btnUp.setOnClickListener(v -> navigateUp());
        rowNew.setOnClickListener(v -> promptNewFolder());

        renderVolumes();
        renderRecents();
        renderDir();
    }

    private void renderVolumes() {
        if (hsvVolumes == null || volumesContainer == null) return;
        volumesContainer.removeAllViews();
        if (volumes == null || volumes.size() <= 1) {
            hsvVolumes.setVisibility(View.GONE);
            return;
        }
        hsvVolumes.setVisibility(View.VISIBLE);
        int accent = AccentPalette.getAccentColor(this);
        int onAccent = AccentPalette.getOnAccentColor(this);
        for (int i = 0; i < volumes.size(); i++) {
            final StorageVolumeInfo vol = volumes.get(i);
            boolean selected = activeVolume != null && activeVolume.rootPath.equals(vol.rootPath);

            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(ThemeHelper.dp(this, 14), 0, ThemeHelper.dp(this, 14), 0);
            if (selected) {
                chip.setBackground(FileyThemeEngine.rounded(this, accent, 20f));
            } else {
                chip.setBackgroundResource(R.drawable.bg_fy_pill_28);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, ThemeHelper.dp(this, 38));
            lp.rightMargin = ThemeHelper.dp(this, 8);

            ImageView iv = new ImageView(this);
            iv.setImageResource(vol.isRemovable ? R.drawable.ic_fl_folder : R.drawable.ic_fl_phone);
            iv.setColorFilter(selected ? onAccent : accent);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ThemeHelper.dp(this, 15), ThemeHelper.dp(this, 15));
            ilp.rightMargin = ThemeHelper.dp(this, 6);
            chip.addView(iv, ilp);

            String label = vol.name + (vol.freeBytes > 0L ? (" · " + FormatUtils.formatSize(vol.freeBytes)) : "");
            TextView tv = new TextView(this);
            tv.setText(label);
            tv.setTextColor(selected ? onAccent : getColor(R.color.text_primary));
            tv.setTextSize(12.5f);
            tv.setTypeface(getResources().getFont(R.font.exo2), selected ? Typeface.BOLD : Typeface.NORMAL);
            chip.addView(tv);

            ThemeHelper.applyPressScale(chip);
            chip.setOnClickListener(v -> {
                if (activeVolume != null && activeVolume.rootPath.equals(vol.rootPath)) return;
                activeVolume = vol;
                rootDir = new File(vol.rootPath);
                currentDir = rootDir;
                renderVolumes();
                renderRecents();
                renderDir();
            });
            volumesContainer.addView(chip, lp);
        }
    }

    private void syncActiveVolumeForDir(File dir) {
        if (dir == null || volumes == null || volumes.isEmpty()) return;
        String path = dir.getAbsolutePath();
        for (StorageVolumeInfo vol : volumes) {
            if (path.equals(vol.rootPath) || path.startsWith(vol.rootPath + "/")) {
                activeVolume = vol;
                rootDir = new File(vol.rootPath);
                return;
            }
        }
    }

    private void renderRecents() {
        recentsContainer.removeAllViews();
        List<File> chips = new ArrayList<>();
        String last = AppPrefs.getLastDestination(this);
        if (last != null) {
            File f = new File(last);
            if (f.exists() && f.isDirectory()) chips.add(f);
        }
        if (rootDir != null) {
            for (String sub : new String[] { "Download", "Documents", "Pictures" }) {
                File f = new File(rootDir, sub);
                if (f.exists() && f.isDirectory() && !chips.contains(f)) chips.add(f);
            }
        }
        int accent = AccentPalette.getAccentColor(this);
        for (File dir : chips) {
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackgroundResource(R.drawable.bg_fy_pill_28);
            chip.setPadding(ThemeHelper.dp(this, 13), 0, ThemeHelper.dp(this, 13), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, ThemeHelper.dp(this, 34));
            lp.rightMargin = ThemeHelper.dp(this, 8);

            ImageView iv = new ImageView(this);
            iv.setImageResource(R.drawable.ic_fl_folder);
            iv.setColorFilter(accent);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ThemeHelper.dp(this, 14), ThemeHelper.dp(this, 14));
            ilp.rightMargin = ThemeHelper.dp(this, 6);
            chip.addView(iv, ilp);

            TextView tv = new TextView(this);
            tv.setText(dir.getName());
            tv.setTextColor(getColor(R.color.text_primary));
            tv.setTextSize(12.5f);
            chip.addView(tv);

            chip.setOnClickListener(v -> {
                syncActiveVolumeForDir(dir);
                currentDir = dir;
                renderVolumes();
                renderDir();
            });
            recentsContainer.addView(chip, lp);
        }
    }

    private void renderDir() {
        if (currentDir == null) return;
        boolean atRoot = rootDir != null && currentDir.getAbsolutePath().equals(rootDir.getAbsolutePath());
        btnUp.setVisibility(atRoot ? View.GONE : View.VISIBLE);

        String volName = (activeVolume != null && activeVolume.name != null && !activeVolume.name.isEmpty())
                ? activeVolume.name : "Internal storage";
        if (ivVolIcon != null) {
            ivVolIcon.setImageResource(activeVolume != null && activeVolume.isRemovable
                    ? R.drawable.ic_fl_folder : R.drawable.ic_fl_phone);
            ivVolIcon.setColorFilter(AccentPalette.getAccentColor(this));
        }
        String rel = atRoot ? volName
                : volName + " › " + currentDir.getAbsolutePath()
                        .replace(rootDir.getAbsolutePath() + "/", "")
                        .replace("/", " › ");
        tvBreadcrumb.setText(rel);
        tvDestName.setText(atRoot ? volName : currentDir.getName());

        foldersContainer.removeAllViews();
        File[] children = currentDir.listFiles();
        List<File> dirs = new ArrayList<>();
        if (children != null) {
            for (File c : children) {
                if (c.isDirectory() && (!c.getName().startsWith(".") || AppPrefs.showHiddenFiles(this))) {
                    dirs.add(c);
                }
            }
        }
        dirs.sort(Comparator.comparing(f -> f.getName().toLowerCase()));

        int accent = AccentPalette.getAccentColor(this);
        int pad = ThemeHelper.dp(this, 12);
        int gap = ThemeHelper.dp(this, 8);
        for (File d : dirs) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBackgroundResource(R.drawable.bg_fy_card_28);
            row.setPadding(pad, ThemeHelper.dp(this, 10), pad, ThemeHelper.dp(this, 10));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = gap;
            row.setOnClickListener(v -> {
                currentDir = d;
                renderDir();
            });

            FrameLayout tile = new FrameLayout(this);
            tile.setBackgroundResource(R.drawable.bg_fy_icon_badge_14);
            ImageView iv = new ImageView(this);
            iv.setImageResource(R.drawable.ic_fl_folder);
            ThemeHelper.tintBadge(tile, iv, accent, this);
            tile.addView(iv, new FrameLayout.LayoutParams(
                    ThemeHelper.dp(this, 18), ThemeHelper.dp(this, 18), Gravity.CENTER));
            row.addView(tile, new LinearLayout.LayoutParams(ThemeHelper.dp(this, 38), ThemeHelper.dp(this, 38)));

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(ThemeHelper.dp(this, 12), 0, ThemeHelper.dp(this, 8), 0);

            TextView nm = new TextView(this);
            nm.setText(d.getName());
            nm.setTextColor(getColor(R.color.text_primary));
            nm.setTextSize(14.5f);
            texts.addView(nm);

            String[] list = d.list();
            int cnt = list != null ? list.length : 0;
            TextView mt = new TextView(this);
            mt.setText(cnt + (cnt == 1 ? " item" : " items"));
            mt.setTextColor(getColor(R.color.text_tertiary));
            mt.setTextSize(11.5f);
            mt.setFontFeatureSettings("tnum");
            texts.addView(mt);
            row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            ImageView chev = new ImageView(this);
            chev.setImageResource(R.drawable.ic_fl_right);
            chev.setColorFilter(getColor(R.color.text_tertiary));
            row.addView(chev, new LinearLayout.LayoutParams(ThemeHelper.dp(this, 16), ThemeHelper.dp(this, 16)));

            foldersContainer.addView(row, rlp);
        }
    }

    private void navigateUp() {
        if (currentDir == null || rootDir == null) return;
        if (currentDir.getAbsolutePath().equals(rootDir.getAbsolutePath())) return;
        File parent = currentDir.getParentFile();
        if (parent != null) {
            currentDir = parent;
            renderDir();
        }
    }

    private void promptNewFolder() {
        KoshDialog.input(this, R.drawable.ic_fl_folder, "New folder",
                "Folder name", "", InputType.TYPE_CLASS_TEXT, "Create", name -> {
                    if (!name.isEmpty() && FileOps.createFolder(this, currentDir.getAbsolutePath(), name)) {
                        currentDir = new File(currentDir, name);
                        renderDir();
                    }
                });
    }

    private void executeTransfer() {
        if (currentDir == null) return;
        AppPrefs.setLastDestination(this, currentDir.getAbsolutePath());
        FileTaskService.startCopyOrMove(this, sourcePaths, currentDir.getAbsolutePath(), isMove);
        Toast.makeText(this, (isMove ? "Moving" : "Copying") + " to " + currentDir.getName(), Toast.LENGTH_SHORT).show();
        setResult(RESULT_OK);
        finish();
    }

    @Override
    public void onBackPressed() {
        if (currentDir != null && rootDir != null
                && !currentDir.getAbsolutePath().equals(rootDir.getAbsolutePath())) {
            navigateUp();
            return;
        }
        super.onBackPressed();
    }
}
