package com.filey.manager.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.engine.StorageEngine;
import com.filey.manager.ui.view.KoshBottomSheet;
import com.filey.manager.ui.view.KoshCheckCircle;
import com.filey.manager.ui.view.KoshSwitch;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

public final class ViewSortSheetHelper {
    public interface Callback {
        void onApplied(int viewMode, int sortMode);
    }

    private ViewSortSheetHelper() {}

    public static void show(Activity activity, int currentViewMode, int currentSortMode, Callback cb) {
        show(activity, currentViewMode, currentSortMode, false, cb);
    }

    public static void show(Activity activity, int currentViewMode, int currentSortMode,
                            boolean isCategoryMode, Callback cb) {
        final int[] viewState = { currentViewMode == AppPrefs.VIEW_GRID ? AppPrefs.VIEW_GRID : AppPrefs.VIEW_LIST };
        final int[] sortKey = { keyFromSortMode(currentSortMode) }; // 0=Name, 1=Date, 2=Size
        final boolean[] descending = { isDescending(currentSortMode) };

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);

        // VIEW LABEL
        root.addView(makeLabel(activity, "View", 0, 8));

        // Compact 44dp Horizontal Segmented Pills (List · Grid) — zero harsh borders
        LinearLayout viewRow = new LinearLayout(activity);
        viewRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout cardList = makeViewPill(activity, R.drawable.ic_lu_list, "List");
        LinearLayout cardGrid = makeViewPill(activity, R.drawable.ic_lu_layout_grid, "Grid");

        int pillH = ThemeHelper.dp(activity, 52);
        LinearLayout.LayoutParams vlp1 = new LinearLayout.LayoutParams(0, pillH, 1f);
        vlp1.rightMargin = ThemeHelper.dp(activity, 8);
        LinearLayout.LayoutParams vlp2 = new LinearLayout.LayoutParams(0, pillH, 1f);
        viewRow.addView(cardList, vlp1);
        viewRow.addView(cardGrid, vlp2);
        root.addView(viewRow);

        // SORT BY LABEL
        root.addView(makeLabel(activity, "Sort by", 12, 8));

        // Sort rows inside borderless M3 Expressive tonal card
        LinearLayout sortGroup = makeGroupCard(activity);
        KoshCheckCircle ckName = new KoshCheckCircle(activity);
        KoshCheckCircle ckDate = new KoshCheckCircle(activity);
        KoshCheckCircle ckSize = new KoshCheckCircle(activity);
        sortGroup.addView(makeSortRow(activity, "Name", ckName, () -> sortKey[0] = 0));
        sortGroup.addView(makeDivider(activity));
        sortGroup.addView(makeSortRow(activity, "Date modified", ckDate, () -> sortKey[0] = 1));
        sortGroup.addView(makeDivider(activity));
        sortGroup.addView(makeSortRow(activity, "Size", ckSize, () -> sortKey[0] = 2));
        root.addView(sortGroup);

        // ORDER PILLS (40dp sleek pills: A->Z / Z->A or Newest / Oldest)
        LinearLayout orderRow = new LinearLayout(activity);
        orderRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        olp.topMargin = ThemeHelper.dp(activity, 10);

        TextView pillFirst = makeOrderPill(activity);
        TextView pillSecond = makeOrderPill(activity);
        int orderH = ThemeHelper.dp(activity, 52);
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, orderH, 1f);
        p1.rightMargin = ThemeHelper.dp(activity, 8);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, orderH, 1f);
        orderRow.addView(pillFirst, p1);
        orderRow.addView(pillSecond, p2);
        root.addView(orderRow, olp);

        Runnable refreshUI = () -> {
            styleViewPill(activity, cardList, viewState[0] != AppPrefs.VIEW_GRID);
            styleViewPill(activity, cardGrid, viewState[0] == AppPrefs.VIEW_GRID);

            ckName.setChecked(sortKey[0] == 0);
            ckDate.setChecked(sortKey[0] == 1);
            ckSize.setChecked(sortKey[0] == 2);

            if (sortKey[0] == 1) {
                pillFirst.setText("Newest first");
                pillSecond.setText("Oldest first");
                styleOrderPill(activity, pillFirst, descending[0]);
                styleOrderPill(activity, pillSecond, !descending[0]);
            } else if (sortKey[0] == 2) {
                pillFirst.setText("Largest first");
                pillSecond.setText("Smallest first");
                styleOrderPill(activity, pillFirst, descending[0]);
                styleOrderPill(activity, pillSecond, !descending[0]);
            } else {
                pillFirst.setText("A → Z");
                pillSecond.setText("Z → A");
                styleOrderPill(activity, pillFirst, !descending[0]);
                styleOrderPill(activity, pillSecond, descending[0]);
            }
        };

        Runnable emit = () -> {
            refreshUI.run();
            if (cb != null) cb.onApplied(viewState[0], toSortMode(sortKey[0], descending[0]));
        };

        if (!isCategoryMode) {
            KoshSwitch swHidden = new KoshSwitch(activity);
            swHidden.setChecked(AppPrefs.showHiddenFiles(activity));
            KoshSwitch swSizes = new KoshSwitch(activity);
            swSizes.setChecked(AppPrefs.showFolderSizes(activity));
            KoshSwitch swExts = new KoshSwitch(activity);
            swExts.setChecked(AppPrefs.showFileExtensions(activity));

            LinearLayout switchGroup = makeGroupCard(activity);
            LinearLayout.LayoutParams sglp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            sglp.topMargin = ThemeHelper.dp(activity, 10);
            switchGroup.addView(makeSwitchRow(activity, "Show hidden files", swHidden));
            switchGroup.addView(makeDivider(activity));
            switchGroup.addView(makeSwitchRow(activity, "Show folder sizes", swSizes));
            switchGroup.addView(makeDivider(activity));
            switchGroup.addView(makeSwitchRow(activity, "Show file extensions", swExts));
            root.addView(switchGroup, sglp);

            swHidden.setOnCheckedChangeListener((sw, checked) -> {
                AppPrefs.setShowHiddenFiles(activity, checked);
                emit.run();
            });
            swSizes.setOnCheckedChangeListener((sw, checked) -> {
                AppPrefs.setShowFolderSizes(activity, checked);
                emit.run();
            });
            swExts.setOnCheckedChangeListener((sw, checked) -> {
                AppPrefs.setShowFileExtensions(activity, checked);
                emit.run();
            });
        }

        cardList.setOnClickListener(v -> { viewState[0] = AppPrefs.VIEW_LIST; emit.run(); });
        cardGrid.setOnClickListener(v -> { viewState[0] = AppPrefs.VIEW_GRID; emit.run(); });

        ((View) ckName.getParent()).setOnClickListener(v -> { sortKey[0] = 0; descending[0] = false; emit.run(); });
        ((View) ckDate.getParent()).setOnClickListener(v -> { sortKey[0] = 1; descending[0] = true; emit.run(); });
        ((View) ckSize.getParent()).setOnClickListener(v -> { sortKey[0] = 2; descending[0] = true; emit.run(); });

        pillFirst.setOnClickListener(v -> {
            descending[0] = (sortKey[0] != 0);
            emit.run();
        });
        pillSecond.setOnClickListener(v -> {
            descending[0] = (sortKey[0] == 0);
            emit.run();
        });

        refreshUI.run();
        Dialog dialog = KoshBottomSheet.create(activity, root);
        dialog.show();
    }

    private static int keyFromSortMode(int mode) {
        if (mode == StorageEngine.SORT_DATE_DESC) return 1;
        if (mode == StorageEngine.SORT_SIZE_DESC) return 2;
        return 0;
    }

    private static boolean isDescending(int mode) {
        return mode == StorageEngine.SORT_NAME_DESC
                || mode == StorageEngine.SORT_DATE_DESC
                || mode == StorageEngine.SORT_SIZE_DESC;
    }

    private static int toSortMode(int key, boolean desc) {
        if (key == 1) return StorageEngine.SORT_DATE_DESC;
        if (key == 2) return StorageEngine.SORT_SIZE_DESC;
        return desc ? StorageEngine.SORT_NAME_DESC : StorageEngine.SORT_NAME_ASC;
    }

    private static GradientDrawable tonalSurface(Activity a, int color, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(ThemeHelper.dp(a, radiusDp));
        return gd;
    }

    private static LinearLayout makeGroupCard(Activity a) {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(tonalSurface(a, a.getColor(R.color.fy_card), 28f));
        int padH = ThemeHelper.dp(a, 14);
        int padV = ThemeHelper.dp(a, 2);
        card.setPadding(padH, padV, padH, padV);
        return card;
    }

    private static TextView makeLabel(Activity a, String text, int topDp, int botDp) {
        TextView tv = new TextView(a);
        tv.setText(text);
        tv.setTextColor(AccentPalette.getAccentColor(a));
        tv.setTextSize(13f);
        tv.setTypeface(FyUi.font(a, true));
        tv.setPadding(ThemeHelper.dp(a, 6), 0, 0, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ThemeHelper.dp(a, topDp);
        lp.bottomMargin = ThemeHelper.dp(a, botDp);
        lp.leftMargin = ThemeHelper.dp(a, 4);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static LinearLayout makeViewPill(Activity a, int iconRes, String label) {
        LinearLayout pill = new LinearLayout(a);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER);
        ThemeHelper.applyPressScale(pill);

        ImageView iv = new ImageView(a);
        iv.setImageResource(iconRes);
        pill.addView(iv, new LinearLayout.LayoutParams(ThemeHelper.dp(a, 18), ThemeHelper.dp(a, 18)));

        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTextSize(13.5f);
        tv.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = ThemeHelper.dp(a, 8);
        pill.addView(tv, tlp);
        return pill;
    }

    private static void styleViewPill(Activity a, LinearLayout pill, boolean active) {
        int accent = AccentPalette.getAccentColor(a);
        int onAccent = AccentPalette.getOnAccentColor(a);
        pill.setBackground(tonalSurface(a, active ? accent : a.getColor(R.color.fy_card), 22f));
        ImageView iv = (ImageView) pill.getChildAt(0);
        TextView tv = (TextView) pill.getChildAt(1);
        int fg = active ? onAccent : a.getColor(R.color.text_secondary);
        iv.setColorFilter(fg);
        tv.setTextColor(fg);
    }

    private static LinearLayout makeSortRow(Activity a, String label, KoshCheckCircle ck, Runnable onClick) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, ThemeHelper.dp(a, 10), 0, ThemeHelper.dp(a, 10));
        row.setOnClickListener(v -> onClick.run());

        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTextColor(a.getColor(R.color.text_primary));
        tv.setTextSize(13.5f);
        row.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(ck);
        return row;
    }

    private static TextView makeOrderPill(Activity a) {
        TextView tv = new TextView(a);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(13f);
        tv.setTypeface(null, Typeface.BOLD);
        ThemeHelper.applyPressScale(tv);
        return tv;
    }

    private static void styleOrderPill(Activity a, TextView tv, boolean active) {
        int accent = AccentPalette.getAccentColor(a);
        int onAccent = AccentPalette.getOnAccentColor(a);
        tv.setBackground(tonalSurface(a, active ? accent : a.getColor(R.color.fy_card), 20f));
        tv.setTextColor(active ? onAccent : a.getColor(R.color.text_secondary));
    }

    private static LinearLayout makeSwitchRow(Activity a, String label, KoshSwitch sw) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, ThemeHelper.dp(a, 10), 0, ThemeHelper.dp(a, 10));
        int badgeIcon = R.drawable.ic_fl_doc;
        int catTone = com.filey.manager.util.FileyThemeEngine.CAT_DOWNLOADS;
        if (label.toLowerCase().contains("folder")) {
            badgeIcon = R.drawable.ic_fl_folder;
            catTone = com.filey.manager.util.FileyThemeEngine.CAT_DOCUMENTS;
        } else if (label.toLowerCase().contains("extension")) {
            badgeIcon = R.drawable.ic_fl_info;
            catTone = com.filey.manager.util.FileyThemeEngine.CAT_AUDIO;
        }
        int badgeBg = com.filey.manager.util.FileyThemeEngine.getCategoryBg(a, catTone);
        int badgeFg = ThemeHelper.isNightActive(a)
                ? android.graphics.Color.WHITE
                : com.filey.manager.util.FileyThemeEngine.getCategoryFg(a, catTone);
        ImageView badge = FyUi.iconBadge(a, badgeIcon, badgeFg, badgeBg, 38, 12f, 20);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ThemeHelper.dp(a, 38), ThemeHelper.dp(a, 38));
        blp.rightMargin = ThemeHelper.dp(a, 12);
        row.addView(badge, blp);

        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTextColor(a.getColor(R.color.text_primary));
        tv.setTextSize(15f);
        tv.setTypeface(FyUi.font(a, true));
        row.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(sw);
        row.setOnClickListener(v -> sw.toggle());
        return row;
    }

    private static View makeDivider(Activity a) {
        View d = new View(a);
        d.setBackgroundColor(a.getColor(R.color.divider));
        d.setAlpha(0.45f);
        d.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1));
        return d;
    }
}
