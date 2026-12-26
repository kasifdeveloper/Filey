package com.filey.manager.ui;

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
import com.filey.manager.engine.FileOps;
import com.filey.manager.service.FileTaskService;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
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
    private File rootDir;
    private File currentDir;

    private TextView tvBreadcrumb, tvDestName, btnTopAction, btnConfirm, btnUp;
    private LinearLayout foldersContainer, recentsContainer;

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

        rootDir = Environment.getExternalStorageDirectory();
        currentDir = rootDir;

        TextView tvTitle = findViewById(R.id.tv_dp_title);
        TextView tvSub = findViewById(R.id.tv_dp_sub);
        tvBreadcrumb = findViewById(R.id.tv_dp_breadcrumb);
        tvDestName = findViewById(R.id.tv_dp_dest_name);
        btnTopAction = findViewById(R.id.btn_dp_top_action);
        btnConfirm = findViewById(R.id.btn_dp_confirm);
        btnUp = findViewById(R.id.btn_dp_up);
        foldersContainer = findViewById(R.id.container_dp_folders);
        recentsContainer = findViewById(R.id.container_dp_recents);

        int count = sourcePaths.size();
        String verb = isMove ? "Move" : "Copy";
        tvTitle.setText(verb + " to");
        tvSub.setText(count + (count == 1 ? " item" : " items")
                + (totalBytes > 0 ? " · " + FormatUtils.formatSize(totalBytes) : ""));
        btnTopAction.setText(verb + " here");
        btnConfirm.setText(verb + " " + count + (count == 1 ? " item" : " items"));

        int accent = AccentPalette.getAccentColor(this);
        ThemeHelper.tintAccentPill(btnTopAction, accent, this);
        btnTopAction.setTextColor(accent);
        ThemeHelper.tintAccentPill(btnUp, accent, this);
        btnUp.setTextColor(accent);
        if (btnConfirm.getBackground() != null) {
            btnConfirm.getBackground().mutate().setTint(accent);
        }
        btnConfirm.setTextColor(AccentPalette.getOnAccentColor(this));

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

        renderRecents();
        renderDir();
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
            chip.setBackgroundResource(R.drawable.bg_flagship_btn_tonal);
            chip.setPadding(ThemeHelper.dp(this, 13), 0, ThemeHelper.dp(this, 13), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, ThemeHelper.dp(this, 34));
            lp.rightMargin = ThemeHelper.dp(this, 8);

            ImageView iv = new ImageView(this);
            iv.setImageResource(R.drawable.ic_kosh_folder);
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
                currentDir = dir;
                renderDir();
            });
            recentsContainer.addView(chip, lp);
        }
    }

    private void renderDir() {
        if (currentDir == null) return;
        boolean atRoot = rootDir != null && currentDir.getAbsolutePath().equals(rootDir.getAbsolutePath());
        btnUp.setVisibility(atRoot ? View.GONE : View.VISIBLE);

        String rel = atRoot ? "Internal storage"
                : "Internal storage › " + currentDir.getAbsolutePath()
                        .replace(rootDir.getAbsolutePath() + "/", "")
                        .replace("/", " › ");
        tvBreadcrumb.setText(rel);
        tvDestName.setText(atRoot ? "Internal storage" : currentDir.getName());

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
            row.setBackgroundResource(R.drawable.bg_flagship_card);
            row.setPadding(pad, ThemeHelper.dp(this, 10), pad, ThemeHelper.dp(this, 10));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = gap;
            row.setOnClickListener(v -> {
                currentDir = d;
                renderDir();
            });

            FrameLayout tile = new FrameLayout(this);
            tile.setBackgroundResource(R.drawable.bg_flagship_icon_badge);
            ImageView iv = new ImageView(this);
            iv.setImageResource(R.drawable.ic_kosh_folder);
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
            chev.setImageResource(R.drawable.ic_kosh_chev_r);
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
        KoshDialog.input(this, R.drawable.ic_kosh_folder, "New folder",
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
