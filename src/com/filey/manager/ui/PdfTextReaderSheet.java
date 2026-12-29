package com.filey.manager.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.engine.PdfTextExtractor;
import com.filey.manager.ui.view.KoshBottomSheet;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Flagship Editorial PDF Text Reader Sheet (launched via top-bar 'T' icon or selection pill):
 * - Clean Smart / Plain segmented view toggle
 * - Smart Mode: Editorial document canvas (Title + grouped Key:Value metadata card +
 *   horizontally scrollable structured Table cards + unobstructed flowing selectable prose)
 * - Plain Mode: Continuous single-TextView raw page text for seamless cross-page drag selection
 * - Collapsible live search bar with match counter & accent highlights, A-/A+ typography stepper,
 *   Copy All, tap-to-copy metadata/table rows, and Share.
 */
public final class PdfTextReaderSheet {
    private PdfTextReaderSheet() {}

    public static void show(Activity activity, int pageNumber, String rawText) {
        if (activity == null || rawText == null || rawText.trim().isEmpty()) return;

        final String cleanRaw = rawText.trim();
        final List<PdfTextExtractor.SmartBlock> blocks = PdfTextExtractor.organizeBlocks(cleanRaw);
        final float[] fontSp = { 14.5f };
        final String[] query = { "" };
        final boolean[] smartMode = { true };

        final int accent = AccentPalette.getAccentColor(activity);
        final int textPrimary = activity.getColor(R.color.text_primary);
        final int textSecondary = activity.getColor(R.color.text_secondary);
        final int textTertiary = activity.getColor(R.color.text_tertiary);
        final int cardBg = activity.getColor(R.color.bg_card);
        final int cardElevated = activity.getColor(R.color.bg_card_elevated);
        final int surfaceRim = activity.getColor(R.color.surface_rim);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, ThemeHelper.dp(activity, 2f), 0, ThemeHelper.dp(activity, 8f));

        // 1. Clean Top Header Row (Title + Word Count | Search, Share, Copy all)
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(activity);
        tvTitle.setText("Page " + pageNumber);
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(18.5f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleCol.addView(tvTitle);

        int wordCount = cleanRaw.split("\\s+").length;
        TextView tvSub = new TextView(activity);
        tvSub.setText(wordCount + (wordCount == 1 ? " word" : " words"));
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(12f);
        titleCol.addView(tvSub);

        header.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Collapsible search bar references (wired below)
        final LinearLayout searchRow = new LinearLayout(activity);
        final EditText etSearch = new EditText(activity);
        final TextView tvMatchCount = new TextView(activity);

        ImageView btnSearchToggle = makeIconBtn(activity, R.drawable.ic_fl_search, textSecondary, () -> {
            if (searchRow.getVisibility() == View.VISIBLE) {
                etSearch.setText("");
                searchRow.setVisibility(View.GONE);
                hideKeyboard(activity, etSearch);
            } else {
                searchRow.setVisibility(View.VISIBLE);
                etSearch.requestFocus();
                showKeyboard(activity, etSearch);
            }
        });
        header.addView(btnSearchToggle);

        ImageView btnShare = makeIconBtn(activity, R.drawable.ic_fl_share, textSecondary, () -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, cleanRaw);
            activity.startActivity(Intent.createChooser(send, "Share text"));
        });
        header.addView(btnShare);

        // HTML M3 Expressive tonal Copy all pill with Lucide copy icon
        LinearLayout btnCopyAll = new LinearLayout(activity);
        btnCopyAll.setOrientation(LinearLayout.HORIZONTAL);
        btnCopyAll.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable copyBg = new GradientDrawable();
        copyBg.setColor(com.filey.manager.util.AccentPalette.getHeroContainer(activity));
        copyBg.setCornerRadius(ThemeHelper.dp(activity, 20f));
        btnCopyAll.setBackground(copyBg);
        btnCopyAll.setPadding(ThemeHelper.dp(activity, 12f), ThemeHelper.dp(activity, 8f),
                ThemeHelper.dp(activity, 14f), ThemeHelper.dp(activity, 8f));
        int onHero = activity.getColor(R.color.fy_hero_text);
        ImageView ivCopy = new ImageView(activity);
        ivCopy.setImageResource(R.drawable.ic_fl_copy);
        ivCopy.setColorFilter(onHero);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(
                ThemeHelper.dp(activity, 17f), ThemeHelper.dp(activity, 17f));
        icLp.rightMargin = ThemeHelper.dp(activity, 6f);
        btnCopyAll.addView(ivCopy, icLp);
        TextView tvCopy = new TextView(activity);
        tvCopy.setText("Copy all");
        tvCopy.setTextColor(onHero);
        tvCopy.setTextSize(12.5f);
        tvCopy.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnCopyAll.addView(tvCopy);
        LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ThemeHelper.dp(activity, 38f));
        copyLp.leftMargin = ThemeHelper.dp(activity, 6f);
        ThemeHelper.applyPressScale(btnCopyAll);
        btnCopyAll.setOnClickListener(v -> copyText(activity, "PDF Page " + pageNumber, cleanRaw,
                "Copied page " + pageNumber + " text"));
        header.addView(btnCopyAll, copyLp);

        root.addView(header);

        // 2. Utility Row: Smart / Plain Segmented Toggle (left) + A-/A+ Font Stepper (right)
        LinearLayout utilityRow = new LinearLayout(activity);
        utilityRow.setOrientation(LinearLayout.HORIZONTAL);
        utilityRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams utilLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        utilLp.topMargin = ThemeHelper.dp(activity, 12f);
        utilLp.bottomMargin = ThemeHelper.dp(activity, 10f);

        // Segmented pill container
        LinearLayout segWrap = new LinearLayout(activity);
        segWrap.setOrientation(LinearLayout.HORIZONTAL);
        segWrap.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable segTrack = new GradientDrawable();
        segTrack.setColor(cardBg);
        segTrack.setCornerRadius(ThemeHelper.dp(activity, 18f));
        segTrack.setStroke(ThemeHelper.dp(activity, 1f), surfaceRim);
        segWrap.setBackground(segTrack);
        int segPad = ThemeHelper.dp(activity, 3f);
        segWrap.setPadding(segPad, segPad, segPad, segPad);

        final TextView tabSmart = makeSegmentTab(activity, "Smart");
        final TextView tabPlain = makeSegmentTab(activity, "Plain");
        segWrap.addView(tabSmart);
        segWrap.addView(tabPlain);
        utilityRow.addView(segWrap);

        View spacer = new View(activity);
        utilityRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        // Compact A- / A+ stepper pill
        LinearLayout fontWrap = new LinearLayout(activity);
        fontWrap.setOrientation(LinearLayout.HORIZONTAL);
        fontWrap.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable fontTrack = new GradientDrawable();
        fontTrack.setColor(cardBg);
        fontTrack.setCornerRadius(ThemeHelper.dp(activity, 18f));
        fontTrack.setStroke(ThemeHelper.dp(activity, 1f), surfaceRim);
        fontWrap.setBackground(fontTrack);

        final LinearLayout contentCanvas = new LinearLayout(activity);
        contentCanvas.setOrientation(LinearLayout.VERTICAL);

        final Runnable updateTabs = () -> {
            styleSegmentTab(activity, tabSmart, smartMode[0], accent, textSecondary);
            styleSegmentTab(activity, tabPlain, !smartMode[0], accent, textSecondary);
        };

        final Runnable rebuild = () -> {
            int matches = renderContent(activity, contentCanvas, blocks, cleanRaw, smartMode[0],
                    query[0], fontSp[0], accent, textPrimary, textSecondary, textTertiary,
                    cardBg, cardElevated, surfaceRim);
            if (query[0].isEmpty()) {
                tvMatchCount.setVisibility(View.GONE);
            } else {
                tvMatchCount.setVisibility(View.VISIBLE);
                tvMatchCount.setText(matches + (matches == 1 ? " match" : " matches"));
            }
        };

        tabSmart.setOnClickListener(v -> {
            if (!smartMode[0]) {
                smartMode[0] = true;
                updateTabs.run();
                rebuild.run();
            }
        });
        tabPlain.setOnClickListener(v -> {
            if (smartMode[0]) {
                smartMode[0] = false;
                updateTabs.run();
                rebuild.run();
            }
        });
        updateTabs.run();

        TextView btnFontDown = makeStepperBtn(activity, "A-", textPrimary, () -> {
            fontSp[0] = Math.max(11.5f, fontSp[0] - 1.5f);
            rebuild.run();
        });
        View fontDivider = new View(activity);
        fontDivider.setBackgroundColor(surfaceRim);
        TextView btnFontUp = makeStepperBtn(activity, "A+", textPrimary, () -> {
            fontSp[0] = Math.min(22f, fontSp[0] + 1.5f);
            rebuild.run();
        });
        fontWrap.addView(btnFontDown);
        fontWrap.addView(fontDivider, new LinearLayout.LayoutParams(ThemeHelper.dp(activity, 1f), ThemeHelper.dp(activity, 16f)));
        fontWrap.addView(btnFontUp);
        utilityRow.addView(fontWrap);

        root.addView(utilityRow, utilLp);

        // 3. Collapsible Live Search Bar (hidden until Search icon tapped)
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setVisibility(View.GONE);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(activity, 40f));
        srLp.bottomMargin = ThemeHelper.dp(activity, 10f);

        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(cardBg);
        searchBg.setCornerRadius(ThemeHelper.dp(activity, 12f));
        searchBg.setStroke(ThemeHelper.dp(activity, 1f), surfaceRim);
        searchRow.setBackground(searchBg);
        searchRow.setPadding(ThemeHelper.dp(activity, 12f), 0, ThemeHelper.dp(activity, 6f), 0);

        ImageView ivSearchIcon = new ImageView(activity);
        ivSearchIcon.setImageResource(R.drawable.ic_fl_search);
        ivSearchIcon.setColorFilter(textSecondary);
        searchRow.addView(ivSearchIcon, new LinearLayout.LayoutParams(ThemeHelper.dp(activity, 15f), ThemeHelper.dp(activity, 15f)));

        etSearch.setBackground(null);
        etSearch.setHint("Find on page...");
        etSearch.setHintTextColor(textTertiary);
        etSearch.setTextColor(textPrimary);
        etSearch.setTextSize(13.5f);
        etSearch.setSingleLine(true);
        etSearch.setPadding(ThemeHelper.dp(activity, 8f), 0, ThemeHelper.dp(activity, 6f), 0);
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                query[0] = s == null ? "" : s.toString().trim();
                rebuild.run();
            }
        });
        searchRow.addView(etSearch, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        tvMatchCount.setTextColor(accent);
        tvMatchCount.setTextSize(11.5f);
        tvMatchCount.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvMatchCount.setPadding(ThemeHelper.dp(activity, 4f), 0, ThemeHelper.dp(activity, 4f), 0);
        tvMatchCount.setVisibility(View.GONE);
        searchRow.addView(tvMatchCount);

        ImageView ivClearSearch = new ImageView(activity);
        ivClearSearch.setImageResource(R.drawable.ic_fl_close);
        ivClearSearch.setColorFilter(textSecondary);
        int cp = ThemeHelper.dp(activity, 6f);
        ivClearSearch.setPadding(cp, cp, cp, cp);
        ivClearSearch.setOnClickListener(v -> {
            if (etSearch.getText().length() > 0) {
                etSearch.setText("");
            } else {
                searchRow.setVisibility(View.GONE);
                hideKeyboard(activity, etSearch);
            }
        });
        searchRow.addView(ivClearSearch, new LinearLayout.LayoutParams(ThemeHelper.dp(activity, 28f), ThemeHelper.dp(activity, 28f)));
        root.addView(searchRow, srLp);

        // Subtle top divider separating controls from reading canvas
        View topRule = new View(activity);
        topRule.setBackgroundColor(surfaceRim);
        LinearLayout.LayoutParams ruleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(activity, 1f));
        ruleLp.bottomMargin = ThemeHelper.dp(activity, 12f);
        root.addView(topRule, ruleLp);

        // 4. Scrollable Editorial Document Canvas (66% viewport height)
        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        ScrollView sv = new ScrollView(activity);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        contentCanvas.setPadding(0, ThemeHelper.dp(activity, 2f), 0, ThemeHelper.dp(activity, 14f));
        sv.addView(contentCanvas, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(screenH * 0.72f)));

        rebuild.run();

        Dialog dlg = KoshBottomSheet.create(activity, root);
        dlg.show();
    }

    private static int renderContent(Activity activity, LinearLayout container,
                                     List<PdfTextExtractor.SmartBlock> blocks, String cleanRaw,
                                     boolean isSmartMode, String query, float fontSp,
                                     int accent, int textPrimary, int textSecondary, int textTertiary,
                                     int cardBg, int cardElevated, int surfaceRim) {
        container.removeAllViews();
        String qLower = query == null ? "" : query.toLowerCase(Locale.US);

        if (!isSmartMode) {
            // Plain Mode: single continuous selectable canvas for uninterrupted drag-selection
            int matches = countMatches(cleanRaw, qLower);
            LinearLayout plainCard = new LinearLayout(activity);
            plainCard.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(cardBg);
            bg.setCornerRadius(ThemeHelper.dp(activity, 14f));
            bg.setStroke(ThemeHelper.dp(activity, 1f), surfaceRim);
            plainCard.setBackground(bg);
            int pad = ThemeHelper.dp(activity, 16f);
            plainCard.setPadding(pad, pad, pad, pad);

            TextView tvPlain = new TextView(activity);
            tvPlain.setText(highlightQuery(cleanRaw, qLower, accent));
            tvPlain.setTextIsSelectable(true);
            tvPlain.setTextColor(textPrimary);
            tvPlain.setTextSize(fontSp);
            tvPlain.setLineSpacing(ThemeHelper.dp(activity, 5f), 1.0f);
            plainCard.addView(tvPlain, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            container.addView(plainCard, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return matches;
        }

        // Smart Mode: Editorial Document Canvas
        int totalMatches = 0;
        int renderedCount = 0;
        boolean renderedFirstHeading = false;
        boolean inMasthead = true;

        int i = 0;
        while (i < blocks.size()) {
            PdfTextExtractor.SmartBlock b = blocks.get(i);

            // Group consecutive TYPE_TABLE_ROW blocks into one horizontally scrollable Table Card
            if (b.type == PdfTextExtractor.SmartBlock.TYPE_TABLE_ROW && b.columns != null && b.columns.length >= 2) {
                List<PdfTextExtractor.SmartBlock> tableRows = new ArrayList<>();
                while (i < blocks.size()
                        && blocks.get(i).type == PdfTextExtractor.SmartBlock.TYPE_TABLE_ROW
                        && blocks.get(i).columns != null
                        && blocks.get(i).columns.length >= 2) {
                    tableRows.add(blocks.get(i));
                    i++;
                }
                int tableMatches = 0;
                if (!qLower.isEmpty()) {
                    for (PdfTextExtractor.SmartBlock tr : tableRows) {
                        tableMatches += countMatches(tr.text, qLower);
                    }
                    if (tableMatches == 0) continue;
                }
                totalMatches += tableMatches;
                inMasthead = false;
                renderedCount++;
                container.addView(buildTableCard(activity, tableRows, qLower, fontSp,
                        accent, textPrimary, textSecondary, cardBg, surfaceRim));
                continue;
            }

            i++;
            int blockMatches = qLower.isEmpty() ? 0 : countMatches(b.text, qLower);
            if (!qLower.isEmpty() && blockMatches == 0) {
                continue;
            }
            totalMatches += blockMatches;
            renderedCount++;

            if (b.type == PdfTextExtractor.SmartBlock.TYPE_HEADING) {
                boolean isDocTitle = !renderedFirstHeading;
                boolean isMastheadSub = renderedFirstHeading && inMasthead;
                boolean nextIsHeading = (i < blocks.size() && blocks.get(i).type == PdfTextExtractor.SmartBlock.TYPE_HEADING);
                boolean showAccentRule = inMasthead && !nextIsHeading;
                renderedFirstHeading = true;
                container.addView(buildHeadingView(activity, b.text, isDocTitle, isMastheadSub, showAccentRule,
                        qLower, fontSp, accent, textPrimary, textSecondary));
            } else if (b.type == PdfTextExtractor.SmartBlock.TYPE_KEY_VALUE && b.columns != null && b.columns.length >= 2) {
                inMasthead = false;
                container.addView(buildKeyValueCard(activity, b, qLower, fontSp,
                        accent, textPrimary, textSecondary, cardBg, surfaceRim));
            } else {
                inMasthead = false;
                container.addView(buildParagraphView(activity, b.text, qLower, fontSp,
                        accent, textPrimary));
            }
        }

        if (renderedCount == 0) {
            TextView tvEmpty = new TextView(activity);
            tvEmpty.setText("No matching text on this page");
            tvEmpty.setTextColor(textSecondary);
            tvEmpty.setTextSize(14f);
            tvEmpty.setGravity(Gravity.CENTER);
            tvEmpty.setPadding(0, ThemeHelper.dp(activity, 40f), 0, ThemeHelper.dp(activity, 40f));
            container.addView(tvEmpty);
        }
        return totalMatches;
    }

    private static View buildHeadingView(Activity activity, String text, boolean isDocTitle,
                                         boolean isMastheadSub, boolean showAccentRule, String qLower,
                                         float fontSp, int accent, int textPrimary, int textSecondary) {
        LinearLayout wrap = new LinearLayout(activity);
        wrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ThemeHelper.dp(activity, isDocTitle ? 2f : (isMastheadSub ? 2f : 14f));
        lp.bottomMargin = ThemeHelper.dp(activity, showAccentRule ? 12f : (isMastheadSub ? 2f : 6f));
        wrap.setLayoutParams(lp);

        TextView tv = new TextView(activity);
        tv.setText(highlightQuery(text, qLower, accent));
        tv.setTextIsSelectable(true);
        tv.setTextColor(isMastheadSub ? textSecondary : textPrimary);
        tv.setTextSize(isDocTitle ? fontSp + 3f : (isMastheadSub ? Math.max(12.5f, fontSp - 0.5f) : fontSp + 1.5f));
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setLineSpacing(ThemeHelper.dp(activity, 2.5f), 1.0f);
        wrap.addView(tv);

        if (showAccentRule) {
            View accentRule = new View(activity);
            GradientDrawable ruleBg = new GradientDrawable();
            ruleBg.setColor(accent);
            ruleBg.setCornerRadius(ThemeHelper.dp(activity, 2f));
            accentRule.setBackground(ruleBg);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ThemeHelper.dp(activity, 28f), ThemeHelper.dp(activity, 2.5f));
            rlp.topMargin = ThemeHelper.dp(activity, 7f);
            wrap.addView(accentRule, rlp);
        }
        return wrap;
    }

    private static View buildKeyValueCard(Activity activity, PdfTextExtractor.SmartBlock block,
                                          String qLower, float fontSp, int accent,
                                          int textPrimary, int textSecondary,
                                          int cardBg, int surfaceRim) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cardBg);
        bg.setCornerRadius(ThemeHelper.dp(activity, 14f));
        bg.setStroke(ThemeHelper.dp(activity, 1f), surfaceRim);
        card.setBackground(bg);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = ThemeHelper.dp(activity, 2f);
        clp.bottomMargin = ThemeHelper.dp(activity, 14f);
        card.setLayoutParams(clp);

        int padH = ThemeHelper.dp(activity, 12f);
        int padV = ThemeHelper.dp(activity, 10f);

        String[] kv = block.columns;
        int pairCount = kv.length / 2;
        for (int p = 0; p < pairCount; p++) {
            final String key = kv[p * 2];
            final String val = kv[p * 2 + 1];

            if (p > 0) {
                View div = new View(activity);
                div.setBackgroundColor(surfaceRim);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(activity, 1f));
                dlp.leftMargin = padH;
                dlp.rightMargin = padH;
                card.addView(div, dlp);
            }

            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(padH, padV, padH, padV);

            TextView tvKey = new TextView(activity);
            tvKey.setText(highlightQuery(key, qLower, accent));
            tvKey.setTextColor(textSecondary);
            tvKey.setTextSize(Math.max(11.5f, fontSp - 2f));
            LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.40f);
            klp.rightMargin = ThemeHelper.dp(activity, 10f);
            row.addView(tvKey, klp);

            TextView tvVal = new TextView(activity);
            tvVal.setText(highlightQuery(val, qLower, accent));
            tvVal.setTextIsSelectable(true);
            tvVal.setTextColor(textPrimary);
            tvVal.setTextSize(Math.max(12.5f, fontSp - 0.5f));
            tvVal.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tvVal.setGravity(Gravity.END);
            row.addView(tvVal, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.60f));

            row.setOnClickListener(v -> copyText(activity, key, key + ": " + val, "Copied " + key));
            card.addView(row);
        }
        return card;
    }

    private static View buildTableCard(Activity activity, List<PdfTextExtractor.SmartBlock> rows,
                                       String qLower, float fontSp, int accent,
                                       int textPrimary, int textSecondary,
                                       int cardBg, int surfaceRim) {
        LinearLayout outerCard = new LinearLayout(activity);
        outerCard.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cardBg);
        bg.setCornerRadius(ThemeHelper.dp(activity, 14f));
        bg.setStroke(ThemeHelper.dp(activity, 1f), surfaceRim);
        outerCard.setBackground(bg);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = ThemeHelper.dp(activity, 4f);
        clp.bottomMargin = ThemeHelper.dp(activity, 14f);
        outerCard.setLayoutParams(clp);

        HorizontalScrollView hsv = new HorizontalScrollView(activity);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout tableCol = new LinearLayout(activity);
        tableCol.setOrientation(LinearLayout.VERTICAL);

        int maxCols = 0;
        for (PdfTextExtractor.SmartBlock r : rows) {
            if (r.columns != null && r.columns.length > maxCols) maxCols = r.columns.length;
        }
        int cellMinW = ThemeHelper.dp(activity, maxCols <= 3 ? 96f : 62f);
        int cellPadH = ThemeHelper.dp(activity, 10f);
        int cellPadV = ThemeHelper.dp(activity, 9f);
        int headerTint = (accent & 0x00FFFFFF) | 0x1A000000;
        int zebraTint = (surfaceRim & 0x00FFFFFF) | 0x26000000;

        for (int rIdx = 0; rIdx < rows.size(); rIdx++) {
            final PdfTextExtractor.SmartBlock rowBlock = rows.get(rIdx);
            if (rIdx > 0) {
                View div = new View(activity);
                div.setBackgroundColor(surfaceRim);
                tableCol.addView(div, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(activity, 1f)));
            }

            LinearLayout rowView = new LinearLayout(activity);
            rowView.setOrientation(LinearLayout.HORIZONTAL);
            rowView.setGravity(Gravity.CENTER_VERTICAL);
            if (rIdx == 0 && rows.size() > 1) {
                rowView.setBackgroundColor(headerTint);
            } else if (rIdx % 2 == 0) {
                rowView.setBackgroundColor(zebraTint);
            }

            String[] cols = rowBlock.columns;
            for (int c = 0; c < maxCols; c++) {
                String cellText = c < cols.length ? cols[c] : "";
                TextView tvCell = new TextView(activity);
                tvCell.setText(highlightQuery(cellText, qLower, accent));
                tvCell.setTextIsSelectable(true);
                tvCell.setMinWidth(cellMinW);
                tvCell.setPadding(cellPadH, cellPadV, cellPadH, cellPadV);
                tvCell.setTextSize(Math.max(11.5f, fontSp - 1.5f));
                tvCell.setFontFeatureSettings("tnum");
                if (rIdx == 0 && rows.size() > 1) {
                    tvCell.setTextColor(textPrimary);
                    tvCell.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                } else {
                    tvCell.setTextColor(c == 0 ? textPrimary : textSecondary);
                }
                rowView.addView(tvCell, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            final String copyRowText = String.join("\t", cols);
            rowView.setOnClickListener(v -> copyText(activity, "Table Row", copyRowText, "Copied row"));
            tableCol.addView(rowView);
        }

        hsv.addView(tableCol, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        outerCard.addView(hsv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return outerCard;
    }

    private static View buildParagraphView(Activity activity, String text, String qLower,
                                           float fontSp, int accent, int textPrimary) {
        TextView tv = new TextView(activity);
        tv.setText(highlightQuery(text, qLower, accent));
        tv.setTextIsSelectable(true);
        tv.setTextColor(textPrimary);
        tv.setTextSize(fontSp);
        tv.setLineSpacing(ThemeHelper.dp(activity, 5.5f), 1.0f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ThemeHelper.dp(activity, 12f);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static TextView makeSegmentTab(Activity activity, String label) {
        TextView tv = new TextView(activity);
        tv.setText(label);
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setPadding(ThemeHelper.dp(activity, 14f), ThemeHelper.dp(activity, 5f),
                ThemeHelper.dp(activity, 14f), ThemeHelper.dp(activity, 5f));
        return tv;
    }

    private static void styleSegmentTab(Activity activity, TextView tv, boolean selected,
                                        int accent, int textSecondary) {
        if (selected) {
            GradientDrawable activeBg = new GradientDrawable();
            activeBg.setColor((accent & 0x00FFFFFF) | 0x22000000);
            activeBg.setCornerRadius(ThemeHelper.dp(activity, 15f));
            tv.setBackground(activeBg);
            tv.setTextColor(accent);
        } else {
            tv.setBackground(null);
            tv.setTextColor(textSecondary);
        }
    }

    private static TextView makeStepperBtn(Activity activity, String label, int textColor, Runnable onClick) {
        TextView tv = new TextView(activity);
        tv.setText(label);
        tv.setTextColor(textColor);
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setPadding(ThemeHelper.dp(activity, 12f), ThemeHelper.dp(activity, 6f),
                ThemeHelper.dp(activity, 12f), ThemeHelper.dp(activity, 6f));
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private static ImageView makeIconBtn(Activity activity, int drawableRes, int tint, Runnable onClick) {
        ImageView iv = new ImageView(activity);
        iv.setImageResource(drawableRes);
        iv.setColorFilter(tint);
        iv.setBackgroundResource(R.drawable.bg_circle_ripple);
        int pad = ThemeHelper.dp(activity, 8f);
        iv.setPadding(pad, pad, pad, pad);
        int size = ThemeHelper.dp(activity, 36f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.leftMargin = ThemeHelper.dp(activity, 2f);
        iv.setLayoutParams(lp);
        iv.setOnClickListener(v -> onClick.run());
        return iv;
    }

    private static int countMatches(String text, String qLower) {
        if (text == null || qLower == null || qLower.isEmpty()) return 0;
        String lower = text.toLowerCase(Locale.US);
        int count = 0;
        int idx = 0;
        while ((idx = lower.indexOf(qLower, idx)) >= 0) {
            count++;
            idx += qLower.length();
        }
        return count;
    }

    private static CharSequence highlightQuery(String text, String qLower, int accent) {
        if (text == null) return "";
        if (qLower == null || qLower.isEmpty()) return text;
        SpannableStringBuilder ssb = new SpannableStringBuilder(text);
        String lower = text.toLowerCase(Locale.US);
        int highlight = (accent & 0x00FFFFFF) | 0x55000000;
        int idx = 0;
        while ((idx = lower.indexOf(qLower, idx)) >= 0) {
            ssb.setSpan(new BackgroundColorSpan(highlight), idx, idx + qLower.length(),
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            idx += qLower.length();
        }
        return ssb;
    }

    private static void copyText(Activity activity, String label, String text, String toastMsg) {
        ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            Toast.makeText(activity, toastMsg, Toast.LENGTH_SHORT).show();
        }
    }

    private static void showKeyboard(Activity activity, View view) {
        InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private static void hideKeyboard(Activity activity, View view) {
        InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }
}
