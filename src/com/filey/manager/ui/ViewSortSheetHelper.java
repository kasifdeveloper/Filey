package com.filey.manager.ui;

import android.app.Activity;
import android.app.Dialog;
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
        root.addView(makeLabel(activity, "VIEW", 0, 10));

        // 2 Clean View Mode Cards (List · Grid) — redundant Columns removed
        LinearLayout viewRow = new LinearLayout(activity);
        viewRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout cardList = makeViewCard(activity, R.drawable.ic_kosh_list, "List");
        LinearLayout cardGrid = makeViewCard(activity, R.drawable.ic_kosh_grid, "Grid");

        LinearLayout.LayoutParams vlp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        vlp1.rightMargin = ThemeHelper.dp(activity, 8);
        LinearLayout.LayoutParams vlp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        viewRow.addView(cardList, vlp1);
        viewRow.addView(cardGrid, vlp2);
        root.addView(viewRow);

        // SORT BY LABEL
        root.addView(makeLabel(activity, "SORT BY", 18, 8));

        // Sort rows inside a flagship grouped card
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

        // ORDER PILLS (Newest/Oldest or A-Z/Z-A)
        LinearLayout orderRow = new LinearLayout(activity);
        orderRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        olp.topMargin = ThemeHelper.dp(activity, 12);

        TextView pillFirst = makeOrderPill(activity);
        TextView pillSecond = makeOrderPill(activity);
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, ThemeHelper.dp(activity, 38), 1f);
        p1.rightMargin = ThemeHelper.dp(activity, 8);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, ThemeHelper.dp(activity, 38), 1f);
        orderRow.addView(pillFirst, p1);
        orderRow.addView(pillSecond, p2);
        root.addView(orderRow, olp);

        Runnable refreshUI = () -> {
            styleViewCard(activity, cardList, viewState[0] != AppPrefs.VIEW_GRID);
            styleViewCard(activity, cardGrid, viewState[0] == AppPrefs.VIEW_GRID);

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
                pillFirst.setText("A \u2192 Z");
                pillSecond.setText("Z \u2192 A");
                styleOrderPill(activity, pillFirst, !descending[0]);
                styleOrderPill(activity, pillSecond, descending[0]);
            }
        };

        Runnable emit = () -> {
            refreshUI.run();
            if (cb != null) cb.onApplied(viewState[0], toSortMode(sortKey[0], descending[0]));
        };

        // Context-aware folder switches: ONLY shown in Internal Storage / Folder browsing,
        // hidden in Media / Category / Favorites views where folder switches don't apply.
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
            sglp.topMargin = ThemeHelper.dp(activity, 14);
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

        // Re-wire sort rows to emit live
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

    private static LinearLayout makeGroupCard(Activity a) {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_flagship_card);
        int padH = ThemeHelper.dp(a, 14);
        int padV = ThemeHelper.dp(a, 2);
        card.setPadding(padH, padV, padH, padV);
        return card;
    }

    private static TextView makeLabel(Activity a, String text, int topDp, int botDp) {
        TextView tv = new TextView(a);
        tv.setText(text);
        tv.setTextColor(a.getColor(R.color.text_tertiary));
        tv.setTextSize(10.5f);
        tv.setLetterSpacing(0.14f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ThemeHelper.dp(a, topDp);
        lp.bottomMargin = ThemeHelper.dp(a, botDp);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static LinearLayout makeViewCard(Activity a, int iconRes, String label) {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setPadding(0, ThemeHelper.dp(a, 13), 0, ThemeHelper.dp(a, 13));
        ThemeHelper.applyPressScale(card);

        ImageView iv = new ImageView(a);
        iv.setImageResource(iconRes);
        card.addView(iv, new LinearLayout.LayoutParams(ThemeHelper.dp(a, 20), ThemeHelper.dp(a, 20)));

        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTextSize(12f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = ThemeHelper.dp(a, 7);
        card.addView(tv, tlp);
        return card;
    }

    private static void styleViewCard(Activity a, LinearLayout card, boolean active) {
        int accent = AccentPalette.getAccentColor(a);
        if (active) {
            ThemeHelper.tintAccentPill(card, accent, a);
        } else {
            card.setBackgroundResource(R.drawable.bg_flagship_card);
        }
        ImageView iv = (ImageView) card.getChildAt(0);
        TextView tv = (TextView) card.getChildAt(1);
        iv.setColorFilter(active ? accent : a.getColor(R.color.text_secondary));
        tv.setTextColor(active ? accent : a.getColor(R.color.text_secondary));
    }

    private static LinearLayout makeSortRow(Activity a, String label, KoshCheckCircle ck, Runnable onClick) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, ThemeHelper.dp(a, 11), 0, ThemeHelper.dp(a, 11));
        row.setOnClickListener(v -> onClick.run());

        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTextColor(a.getColor(R.color.text_primary));
        tv.setTextSize(14f);
        row.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(ck);
        return row;
    }

    private static TextView makeOrderPill(Activity a) {
        TextView tv = new TextView(a);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(12.5f);
        ThemeHelper.applyPressScale(tv);
        return tv;
    }

    private static void styleOrderPill(Activity a, TextView tv, boolean active) {
        int accent = AccentPalette.getAccentColor(a);
        if (active) {
            ThemeHelper.tintAccentPill(tv, accent, a);
            tv.setTextColor(accent);
        } else {
            tv.setBackgroundResource(R.drawable.bg_flagship_btn_tonal);
            tv.setTextColor(a.getColor(R.color.text_secondary));
        }
    }

    private static LinearLayout makeSwitchRow(Activity a, String label, KoshSwitch sw) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, ThemeHelper.dp(a, 11), 0, ThemeHelper.dp(a, 11));
        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTextColor(a.getColor(R.color.text_primary));
        tv.setTextSize(14f);
        row.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(sw);
        row.setOnClickListener(v -> sw.toggle());
        return row;
    }

    private static View makeDivider(Activity a) {
        View d = new View(a);
        d.setBackgroundColor(a.getColor(R.color.divider));
        d.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ThemeHelper.dp(a, 1)));
        return d;
    }
}
