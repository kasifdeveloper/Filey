package com.filey.manager.ui.view;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.engine.FileyUpdateManager;
import com.filey.manager.ui.SettingsPaneController;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

/**
 * Flagship Material 3 Open-Source About & Developer Bottom Sheet for Filey.
 * Pure-Java zero-dependency UI matching Filey's rounded-card & AccentPalette aesthetic.
 */
public final class AboutOpenSourceSheet {

    public static final String DEV_NAME = "Kasif";
    public static final String DEV_HANDLE = "@kasifdeveloper";
    public static final String DEV_EMAIL = "kasifdeveloper@gmail.com";
    public static final String GITHUB_PROFILE_URL = "https://github.com/kasifdeveloper";
    public static final String GITHUB_REPO_URL = "https://github.com/kasifdeveloper/Filey";
    public static final String GITHUB_ISSUES_URL = "https://github.com/kasifdeveloper/Filey/issues/new/choose";
    public static final String LICENSE_URL = "https://www.gnu.org/licenses/gpl-3.0.html";

    private AboutOpenSourceSheet() {}

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        final boolean dark = ThemeHelper.isNightActive(activity);
        final int accent = AccentPalette.getAccentColor(activity);
        final int onAccent = AccentPalette.getOnAccentColor(activity);
        final int softBg = dark ? ThemeHelper.withAlpha(accent, 36) : AccentPalette.getSoftBg(activity);
        final int cardBg = activity.getColor(R.color.fy_card);
        final int textPrimary = activity.getColor(R.color.text_primary);
        final int textSecondary = activity.getColor(R.color.text_secondary);
        final int dividerColor = activity.getColor(R.color.surface_rim);

        final Typeface fontBold = Typeface.create(activity.getResources().getFont(R.font.exo2), Typeface.BOLD);
        final Typeface fontSemi = Typeface.create(activity.getResources().getFont(R.font.exo2_semibold), Typeface.NORMAL);
        final Typeface fontReg = Typeface.create(activity.getResources().getFont(R.font.exo2_regular), Typeface.NORMAL);

        final String verName = SettingsPaneController.getAppVersionName(activity);
        final long verCode = SettingsPaneController.getAppVersionCode(activity);

        ScrollView scroll = new ScrollView(activity);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);
        int maxH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.80f);
        scroll.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(ThemeHelper.dp(activity, 2), 0, ThemeHelper.dp(activity, 2), ThemeHelper.dp(activity, 6));
        scroll.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ── 1. App Identity Hero Card ──────────────────────────────────────────────
        LinearLayout heroCard = new LinearLayout(activity);
        heroCard.setOrientation(LinearLayout.VERTICAL);
        heroCard.setGravity(Gravity.CENTER_HORIZONTAL);
        heroCard.setBackground(roundedRect(activity, softBg, 28f));
        heroCard.setPadding(ThemeHelper.dp(activity, 18), ThemeHelper.dp(activity, 18),
                ThemeHelper.dp(activity, 18), ThemeHelper.dp(activity, 16));

        ImageView ivLogo = new ImageView(activity);
        ivLogo.setImageResource(R.mipmap.ic_launcher);
        int logoSz = ThemeHelper.dp(activity, 56);
        heroCard.addView(ivLogo, new LinearLayout.LayoutParams(logoSz, logoSz));

        TextView tvAppName = new TextView(activity);
        tvAppName.setText("Filey");
        tvAppName.setTypeface(fontBold);
        tvAppName.setTextSize(22f);
        tvAppName.setTextColor(textPrimary);
        LinearLayout.LayoutParams anLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        anLp.topMargin = ThemeHelper.dp(activity, 8);
        heroCard.addView(tvAppName, anLp);

        // Tappable Version Pill (copies diagnostic info for bug reports)
        TextView tvVerPill = new TextView(activity);
        tvVerPill.setText("v" + verName + " \u00B7 Build " + verCode);
        tvVerPill.setTypeface(fontSemi);
        tvVerPill.setTextSize(12f);
        tvVerPill.setTextColor(accent);
        tvVerPill.setBackground(ThemeHelper.rippleRounded(activity, cardBg, 16f));
        tvVerPill.setPadding(ThemeHelper.dp(activity, 12), ThemeHelper.dp(activity, 4),
                ThemeHelper.dp(activity, 12), ThemeHelper.dp(activity, 4));
        ThemeHelper.applyPressScale(tvVerPill);
        tvVerPill.setOnClickListener(v -> copyVersionInfo(activity, verName, verCode));
        LinearLayout.LayoutParams vpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vpLp.topMargin = ThemeHelper.dp(activity, 4);
        heroCard.addView(tvVerPill, vpLp);

        TextView tvTagline = new TextView(activity);
        tvTagline.setText("Fast, private, zero-bloat Material 3 file manager.");
        tvTagline.setTypeface(fontReg);
        tvTagline.setTextSize(13f);
        tvTagline.setTextColor(textSecondary);
        tvTagline.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tgLp.topMargin = ThemeHelper.dp(activity, 8);
        heroCard.addView(tvTagline, tgLp);

        // 3 compact FOSS badges
        LinearLayout badgeRow = new LinearLayout(activity);
        badgeRow.setOrientation(LinearLayout.HORIZONTAL);
        badgeRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = ThemeHelper.dp(activity, 12);
        addMiniBadge(activity, badgeRow, "Open Source", cardBg, textPrimary, fontSemi, false);
        addMiniBadge(activity, badgeRow, "Zero Trackers", cardBg, textPrimary, fontSemi, true);
        addMiniBadge(activity, badgeRow, "GPL-3.0", cardBg, accent, fontSemi, true);
        heroCard.addView(badgeRow, brLp);

        root.addView(heroCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ── 2. Developer Card ──────────────────────────────────────────────────────
        addSectionHeader(activity, root, "Developer", textSecondary, fontBold);

        LinearLayout devCard = new LinearLayout(activity);
        devCard.setOrientation(LinearLayout.VERTICAL);
        devCard.setBackground(roundedRect(activity, cardBg, 24f));
        devCard.setPadding(ThemeHelper.dp(activity, 14), ThemeHelper.dp(activity, 14),
                ThemeHelper.dp(activity, 14), ThemeHelper.dp(activity, 14));

        LinearLayout devTop = new LinearLayout(activity);
        devTop.setOrientation(LinearLayout.HORIZONTAL);
        devTop.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvAvatar = new TextView(activity);
        tvAvatar.setText("K");
        tvAvatar.setTypeface(fontBold);
        tvAvatar.setTextSize(18f);
        tvAvatar.setTextColor(onAccent);
        tvAvatar.setGravity(Gravity.CENTER);
        GradientDrawable avBg = new GradientDrawable();
        avBg.setShape(GradientDrawable.OVAL);
        avBg.setColor(accent);
        tvAvatar.setBackground(avBg);
        int avSz = ThemeHelper.dp(activity, 44);
        devTop.addView(tvAvatar, new LinearLayout.LayoutParams(avSz, avSz));

        LinearLayout devTextCol = new LinearLayout(activity);
        devTextCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams dtLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dtLp.setMarginStart(ThemeHelper.dp(activity, 12));

        TextView tvDevName = new TextView(activity);
        tvDevName.setText(DEV_NAME);
        tvDevName.setTypeface(fontBold);
        tvDevName.setTextSize(16f);
        tvDevName.setTextColor(textPrimary);
        devTextCol.addView(tvDevName);

        TextView tvDevSub = new TextView(activity);
        tvDevSub.setText("Creator & Maintainer \u00B7 " + DEV_HANDLE);
        tvDevSub.setTypeface(fontReg);
        tvDevSub.setTextSize(12.5f);
        tvDevSub.setTextColor(textSecondary);
        devTextCol.addView(tvDevSub);

        devTop.addView(devTextCol, dtLp);
        devCard.addView(devTop);

        LinearLayout devBtns = new LinearLayout(activity);
        devBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams dbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dbLp.topMargin = ThemeHelper.dp(activity, 12);

        TextView btnGitHub = makeActionPill(activity, "GitHub", accent, onAccent, fontSemi);
        btnGitHub.setOnClickListener(v -> openUrl(activity, GITHUB_PROFILE_URL));
        LinearLayout.LayoutParams ghLp = new LinearLayout.LayoutParams(0, ThemeHelper.dp(activity, 40), 1f);
        ghLp.setMarginEnd(ThemeHelper.dp(activity, 8));
        devBtns.addView(btnGitHub, ghLp);

        TextView btnEmail = makeActionPill(activity, "Email", softBg, accent, fontSemi);
        btnEmail.setOnClickListener(v -> openEmail(activity, verName, verCode));
        devBtns.addView(btnEmail, new LinearLayout.LayoutParams(0, ThemeHelper.dp(activity, 40), 1f));

        devCard.addView(devBtns, dbLp);
        root.addView(devCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ── 2.5. App Updates Card (GitHub Releases) ─────────────────────────────────
        addSectionHeader(activity, root, "Updates", textSecondary, fontBold);

        LinearLayout updatesCard = new LinearLayout(activity);
        updatesCard.setOrientation(LinearLayout.VERTICAL);
        updatesCard.setBackground(roundedRect(activity, cardBg, 24f));

        final String defaultCheckSub = "Current: v" + verName + " \u00B7 GitHub Releases";
        final TextView[] tvCheckSubHolder = new TextView[1];
        final View[] checkRowHolder = new View[1];
        addLinkRow(activity, updatesCard, R.drawable.ic_fl_download, "Check for updates",
                defaultCheckSub, accent, softBg, textPrimary, textSecondary,
                fontSemi, fontReg, true, dividerColor, tvCheckSubHolder, checkRowHolder, () -> {
                    FileyUpdateManager.checkManually(activity,
                            () -> {
                                if (tvCheckSubHolder[0] != null) tvCheckSubHolder[0].setText("Checking GitHub Releases\u2026");
                                if (checkRowHolder[0] != null) checkRowHolder[0].setEnabled(false);
                            },
                            () -> {
                                if (tvCheckSubHolder[0] != null) tvCheckSubHolder[0].setText(defaultCheckSub);
                                if (checkRowHolder[0] != null) checkRowHolder[0].setEnabled(true);
                            });
                });

        addSwitchRow(activity, updatesCard, R.drawable.ic_fl_clock, "Auto-check updates",
                "Quietly check once every 24 hours", accent, softBg, textPrimary, textSecondary,
                fontSemi, fontReg, true, dividerColor,
                AppPrefs.isAutoCheckUpdatesEnabled(activity),
                checked -> AppPrefs.setAutoCheckUpdatesEnabled(activity, checked));

        addSwitchRow(activity, updatesCard, R.drawable.ic_fl_apk, "Receive beta updates",
                "Include pre-release builds for testing", accent, softBg, textPrimary, textSecondary,
                fontSemi, fontReg, false, dividerColor,
                AppPrefs.isBetaUpdatesEnabled(activity),
                checked -> {
                    AppPrefs.setBetaUpdatesEnabled(activity, checked);
                    AppPrefs.setSkippedUpdateVersion(activity, "");
                });

        root.addView(updatesCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ── 3. Open Source & Transparency Card ─────────────────────────────────────
        addSectionHeader(activity, root, "Open Source", textSecondary, fontBold);

        LinearLayout linksCard = new LinearLayout(activity);
        linksCard.setOrientation(LinearLayout.VERTICAL);
        linksCard.setBackground(roundedRect(activity, cardBg, 24f));

        addLinkRow(activity, linksCard, R.drawable.ic_dt_code, "Source code",
                "github.com/kasifdeveloper/Filey", accent, softBg, textPrimary, textSecondary,
                fontSemi, fontReg, true, dividerColor, () -> openUrl(activity, GITHUB_REPO_URL));

        addLinkRow(activity, linksCard, R.drawable.ic_fl_info, "Report a bug or request feature",
                "Open an issue on GitHub", accent, softBg, textPrimary, textSecondary,
                fontSemi, fontReg, true, dividerColor, () -> openUrl(activity, GITHUB_ISSUES_URL));

        addLinkRow(activity, linksCard, R.drawable.ic_fl_doc, "Open-source license",
                "GNU General Public License v3.0 (GPL-3.0)", accent, softBg, textPrimary, textSecondary,
                fontSemi, fontReg, true, dividerColor, () -> showLicenseDialog(activity));

        addLinkRow(activity, linksCard, R.drawable.ic_fl_shield, "Privacy & permissions",
                "Zero trackers \u00B7 Everything stays on your device", accent, softBg, textPrimary, textSecondary,
                fontSemi, fontReg, true, dividerColor, () -> showPrivacyDialog(activity));

        addLinkRow(activity, linksCard, R.drawable.ic_dt_layers, "Credits & libraries",
                "Pure Java \u00B7 Zero external SDKs \u00B7 Lucide \u00B7 Exo 2", accent, softBg, textPrimary, textSecondary,
                fontSemi, fontReg, true, dividerColor, () -> showCreditsDialog(activity));

        addLinkRow(activity, linksCard, R.drawable.ic_dt_clock, "What's new",
                "Release highlights for v" + verName, accent, softBg, textPrimary, textSecondary,
                fontSemi, fontReg, false, dividerColor, () -> showChangelogDialog(activity, verName));

        root.addView(linksCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Bound height gracefully so small screens scroll smoothly
        scroll.post(() -> {
            if (scroll.getHeight() > maxH) {
                ViewGroup.LayoutParams lp = scroll.getLayoutParams();
                lp.height = maxH;
                scroll.setLayoutParams(lp);
            }
        });

        Dialog dialog = KoshBottomSheet.create(activity, scroll);
        dialog.show();
    }

    private static void addSectionHeader(Activity a, LinearLayout parent, String title, int color, Typeface tf) {
        TextView tv = new TextView(a);
        tv.setText(title);
        tv.setTypeface(tf);
        tv.setTextSize(13f);
        tv.setTextColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(ThemeHelper.dp(a, 10));
        lp.topMargin = ThemeHelper.dp(a, 14);
        lp.bottomMargin = ThemeHelper.dp(a, 6);
        parent.addView(tv, lp);
    }

    private static void addMiniBadge(Activity a, LinearLayout row, String label, int bgCol,
                                     int fgCol, Typeface tf, boolean marginStart) {
        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTypeface(tf);
        tv.setTextSize(11f);
        tv.setTextColor(fgCol);
        tv.setBackground(roundedRect(a, bgCol, 12f));
        tv.setPadding(ThemeHelper.dp(a, 10), ThemeHelper.dp(a, 4),
                ThemeHelper.dp(a, 10), ThemeHelper.dp(a, 4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (marginStart) lp.setMarginStart(ThemeHelper.dp(a, 6));
        row.addView(tv, lp);
    }

    private static TextView makeActionPill(Activity a, String label, int bgCol, int fgCol, Typeface tf) {
        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTypeface(tf);
        tv.setTextSize(13.5f);
        tv.setTextColor(fgCol);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(ThemeHelper.rippleRounded(a, bgCol, 20f));
        ThemeHelper.applyPressScale(tv);
        return tv;
    }

    private static void addLinkRow(Activity a, LinearLayout card, int iconRes, String title, String subtitle,
                                   int accent, int softBg, int textPrimary, int textSecondary,
                                   Typeface fontSemi, Typeface fontReg, boolean addDivider,
                                   int dividerColor, Runnable onClick) {
        addLinkRow(a, card, iconRes, title, subtitle, accent, softBg, textPrimary, textSecondary,
                fontSemi, fontReg, addDivider, dividerColor, null, null, onClick);
    }

    private static void addLinkRow(Activity a, LinearLayout card, int iconRes, String title, String subtitle,
                                   int accent, int softBg, int textPrimary, int textSecondary,
                                   Typeface fontSemi, Typeface fontReg, boolean addDivider,
                                   int dividerColor, TextView[] outSubtitle, View[] outRow, Runnable onClick) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(ThemeHelper.rippleRounded(a, 0x00000000, 16f));
        row.setPadding(ThemeHelper.dp(a, 14), ThemeHelper.dp(a, 12),
                ThemeHelper.dp(a, 14), ThemeHelper.dp(a, 12));
        row.setOnClickListener(v -> {
            if (onClick != null) onClick.run();
        });

        FrameLayout badge = new FrameLayout(a);
        badge.setBackground(roundedRect(a, softBg, 12f));
        int bSz = ThemeHelper.dp(a, 36);
        ImageView iv = new ImageView(a);
        iv.setImageResource(iconRes);
        iv.setColorFilter(accent);
        int iSz = ThemeHelper.dp(a, 18);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(iSz, iSz, Gravity.CENTER);
        badge.addView(iv, ilp);
        row.addView(badge, new LinearLayout.LayoutParams(bSz, bSz));

        LinearLayout textCol = new LinearLayout(a);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMarginStart(ThemeHelper.dp(a, 12));
        tlp.setMarginEnd(ThemeHelper.dp(a, 8));

        TextView tvT = new TextView(a);
        tvT.setText(title);
        tvT.setTypeface(fontSemi);
        tvT.setTextSize(14f);
        tvT.setTextColor(textPrimary);
        tvT.setMaxLines(1);
        tvT.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(tvT);

        TextView tvS = new TextView(a);
        tvS.setText(subtitle);
        tvS.setTypeface(fontReg);
        tvS.setTextSize(12f);
        tvS.setTextColor(textSecondary);
        tvS.setMaxLines(1);
        tvS.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(tvS);
        if (outSubtitle != null && outSubtitle.length > 0) outSubtitle[0] = tvS;
        if (outRow != null && outRow.length > 0) outRow[0] = row;

        row.addView(textCol, tlp);

        ImageView chev = new ImageView(a);
        chev.setImageResource(R.drawable.ic_fl_right);
        chev.setColorFilter(textSecondary);
        int cSz = ThemeHelper.dp(a, 16);
        row.addView(chev, new LinearLayout.LayoutParams(cSz, cSz));

        card.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (addDivider) {
            View div = new View(a);
            div.setBackgroundColor(dividerColor);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ThemeHelper.dp(a, 0.7f)));
            dlp.setMarginStart(ThemeHelper.dp(a, 62));
            dlp.setMarginEnd(ThemeHelper.dp(a, 14));
            card.addView(div, dlp);
        }
    }

    private static void addSwitchRow(Activity a, LinearLayout card, int iconRes, String title, String subtitle,
                                     int accent, int softBg, int textPrimary, int textSecondary,
                                     Typeface fontSemi, Typeface fontReg, boolean addDivider,
                                     int dividerColor, boolean initialChecked,
                                     java.util.function.Consumer<Boolean> onToggle) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(ThemeHelper.rippleRounded(a, 0x00000000, 16f));
        row.setPadding(ThemeHelper.dp(a, 14), ThemeHelper.dp(a, 12),
                ThemeHelper.dp(a, 14), ThemeHelper.dp(a, 12));

        FrameLayout badge = new FrameLayout(a);
        badge.setBackground(roundedRect(a, softBg, 12f));
        int bSz = ThemeHelper.dp(a, 36);
        ImageView iv = new ImageView(a);
        iv.setImageResource(iconRes);
        iv.setColorFilter(accent);
        int iSz = ThemeHelper.dp(a, 18);
        badge.addView(iv, new FrameLayout.LayoutParams(iSz, iSz, Gravity.CENTER));
        row.addView(badge, new LinearLayout.LayoutParams(bSz, bSz));

        LinearLayout textCol = new LinearLayout(a);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMarginStart(ThemeHelper.dp(a, 12));
        tlp.setMarginEnd(ThemeHelper.dp(a, 10));

        TextView tvT = new TextView(a);
        tvT.setText(title);
        tvT.setTypeface(fontSemi);
        tvT.setTextSize(14f);
        tvT.setTextColor(textPrimary);
        tvT.setMaxLines(1);
        tvT.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(tvT);

        TextView tvS = new TextView(a);
        tvS.setText(subtitle);
        tvS.setTypeface(fontReg);
        tvS.setTextSize(12f);
        tvS.setTextColor(textSecondary);
        tvS.setMaxLines(1);
        tvS.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(tvS);

        row.addView(textCol, tlp);

        KoshSwitch sw = new KoshSwitch(a);
        sw.setChecked(initialChecked);
        sw.setOnCheckedChangeListener((view, isChecked) -> {
            if (onToggle != null) onToggle.accept(isChecked);
        });
        row.addView(sw, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setOnClickListener(v -> sw.toggle());

        card.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (addDivider) {
            View div = new View(a);
            div.setBackgroundColor(dividerColor);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ThemeHelper.dp(a, 0.7f)));
            dlp.setMarginStart(ThemeHelper.dp(a, 62));
            dlp.setMarginEnd(ThemeHelper.dp(a, 14));
            card.addView(div, dlp);
        }
    }

    private static GradientDrawable roundedRect(Context ctx, int color, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(color);
        gd.setCornerRadius(ThemeHelper.dp(ctx, radiusDp));
        return gd;
    }

    private static void copyVersionInfo(Activity a, String verName, long verCode) {
        String info = "Filey v" + verName + " (Build " + verCode + ") \u00B7 Android "
                + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ") \u00B7 "
                + Build.MANUFACTURER + " " + Build.MODEL;
        try {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Filey Version", info));
                Toast.makeText(a, "Version info copied", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable ignored) {}
    }

    private static void openUrl(Activity a, String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(a, "No browser app found", Toast.LENGTH_SHORT).show();
        }
    }

    private static void openEmail(Activity a, String verName, long verCode) {
        try {
            String subject = Uri.encode("Filey v" + verName + " Feedback");
            String body = Uri.encode("\n\n---\nApp: Filey v" + verName + " (Build " + verCode + ")\n"
                    + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + " (Android " + Build.VERSION.RELEASE + ")");
            Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + DEV_EMAIL + "?subject=" + subject + "&body=" + body));
            a.startActivity(i);
        } catch (Throwable t) {
            try {
                ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Email", DEV_EMAIL));
                    Toast.makeText(a, "Copied " + DEV_EMAIL, Toast.LENGTH_SHORT).show();
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void showLicenseDialog(Activity a) {
        String body = "Filey \u2014 Copyright \u00A9 2026 " + DEV_NAME + "\n\n"
                + "This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.\n\n"
                + "This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.\n\n"
                + "Full license text is included in the repository's LICENSE file.";
        KoshDialog.confirm(a, R.drawable.ic_fl_doc, false, "GNU GPL v3.0", body,
                "View full text", () -> openUrl(a, LICENSE_URL), "Close", null);
    }

    private static void showPrivacyDialog(Activity a) {
        String body = "Filey is privacy-first and collects zero personal data.\n\n"
                + "\u2022 No ads, no analytics, no telemetry, and no cloud uploads.\n"
                + "\u2022 Core file management is 100% offline.\n"
                + "\u2022 Internet (optional): Used solely to check GitHub Releases for app updates (can be turned off anytime above).\n"
                + "\u2022 All files access: Used strictly to browse, organize, clean, and manage files locally on your device.\n"
                + "\u2022 Usage access (optional): Used only to calculate accurate app storage sizes and spot unused apps.\n"
                + "\u2022 Safe Folder: Files are encrypted and stored strictly on your device.";
        KoshDialog.info(a, R.drawable.ic_fl_shield, "Privacy & Permissions", body, "Got it");
    }

    private static void showCreditsDialog(Activity a) {
        String body = "Filey is built in pure Java with zero third-party SDKs, trackers, or heavy runtime dependencies.\n\n"
                + "\u2022 Icons: Lucide Icons (ISC License) & Material Symbols (Apache 2.0).\n"
                + "\u2022 Typography: Exo 2 (SIL Open Font License 1.1).\n"
                + "\u2022 Design & Motion: Inspired by Material 3 Expressive.\n"
                + "\u2022 Source: " + GITHUB_REPO_URL;
        KoshDialog.info(a, R.drawable.ic_dt_layers, "Open-Source Credits", body, "Close");
    }

    private static void showChangelogDialog(Activity a, String verName) {
        String body = "Filey v" + verName + "\n\n"
                + "\u2022 Material 3 Expressive motion & silky 280ms zero-overshoot transitions.\n"
                + "\u2022 Live GIF playback in both full-screen swipe viewer and image grids.\n"
                + "\u2022 Fast 2-phase Apps manager with lazy icon cache & instant uninstall sync.\n"
                + "\u2022 Smart Clean dashboard with authentic M3 Expressive loading animations.\n"
                + "\u2022 Built-in encrypted Safe Folder, Cinema Media player, PDF & Archive viewers.\n"
                + "\u2022 Open-sourced under GNU GPL-3.0.";
        KoshDialog.info(a, R.drawable.ic_dt_clock, "What's New", body, "Close");
    }
}
