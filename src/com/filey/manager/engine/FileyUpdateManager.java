package com.filey.manager.engine;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.data.AppPrefs;
import com.filey.manager.provider.FileyContentProvider;
import com.filey.manager.ui.SettingsPaneController;
import com.filey.manager.ui.view.AboutOpenSourceSheet;
import com.filey.manager.ui.view.KoshBottomSheet;
import com.filey.manager.ui.view.KoshDialog;
import com.filey.manager.ui.view.M3ExpressiveProgressView;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.ThemeHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-Dependency Pure-Java GitHub Releases In-App Updater for Filey:
 * - 24-hour smart cooldown auto-check (respects GitHub 60 req/hr unauthenticated limit)
 * - Stable (/releases/latest) & optional Beta (/releases) channel support
 * - Semantic version comparison (supports v1, v1.0.0, v1.1.0-beta.1)
 * - Material 3 Update Bottom Sheet with changelog, live M3ExpressiveProgressView download,
 *   optional SHA-256 verification, 1-tap FileyContentProvider APK install, Skip & Browser fallback.
 */
public final class FileyUpdateManager {

    private static final String OWNER = "kasifdeveloper";
    private static final String REPO = "Filey";
    private static final String API_LATEST = "https://api.github.com/repos/" + OWNER + "/" + REPO + "/releases/latest";
    private static final String API_RELEASES = "https://api.github.com/repos/" + OWNER + "/" + REPO + "/releases?per_page=5";
    private static final String USER_AGENT = "Filey-Android-Updater";
    private static final long COOLDOWN_MS = 24L * 60L * 60L * 1000L;
    private static final int CONNECT_TIMEOUT_MS = 12_000;
    private static final int READ_TIMEOUT_MS = 20_000;

    private static final Pattern SHA256_HEX = Pattern.compile("\\b([a-fA-F0-9]{64})\\b");

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FileyUpdater");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean CHECK_IN_FLIGHT = new AtomicBoolean(false);
    private static volatile boolean sessionAutoChecked = false;

    public static final class ReleaseInfo {
        public final String tagName;
        public final String releaseName;
        public final String changelog;
        public final String htmlUrl;
        public final String apkDownloadUrl;
        public final String apkFileName;
        public final long apkSizeBytes;
        public final String sha256AssetUrl;
        public final String inlineSha256;
        public final boolean prerelease;

        ReleaseInfo(String tagName, String releaseName, String changelog, String htmlUrl,
                    String apkDownloadUrl, String apkFileName, long apkSizeBytes,
                    String sha256AssetUrl, String inlineSha256, boolean prerelease) {
            this.tagName = tagName;
            this.releaseName = releaseName;
            this.changelog = changelog;
            this.htmlUrl = htmlUrl;
            this.apkDownloadUrl = apkDownloadUrl;
            this.apkFileName = apkFileName;
            this.apkSizeBytes = apkSizeBytes;
            this.sha256AssetUrl = sha256AssetUrl;
            this.inlineSha256 = inlineSha256;
            this.prerelease = prerelease;
        }
    }

    private FileyUpdateManager() {}

    /**
     * Quiet background check called once per launch after Home is idle.
     * Respects opt-in preference, 24h cooldown, skipped version, and silent failure when offline or repo is private.
     */
    public static void checkSilentlyIfDue(final Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (sessionAutoChecked) return;
        if (!AppPrefs.isAutoCheckUpdatesEnabled(activity)) return;
        long now = System.currentTimeMillis();
        if (now - AppPrefs.getLastUpdateCheckMs(activity) < COOLDOWN_MS) return;
        if (!isNetworkAvailable(activity)) return;

        sessionAutoChecked = true;
        if (!CHECK_IN_FLIGHT.compareAndSet(false, true)) return;

        final boolean includeBeta = AppPrefs.isBetaUpdatesEnabled(activity);
        final String currentVer = SettingsPaneController.getAppVersionName(activity);
        final String skippedVer = AppPrefs.getSkippedUpdateVersion(activity);

        IO.execute(() -> {
            try {
                ReleaseInfo info = fetchLatestRelease(includeBeta);
                AppPrefs.setLastUpdateCheckMs(activity, System.currentTimeMillis());
                if (info == null || !isNewerVersion(info.tagName, currentVer)) return;
                if (!TextUtils.isEmpty(skippedVer) && skippedVer.equalsIgnoreCase(info.tagName)) return;

                MAIN.post(() -> {
                    if (!activity.isFinishing() && !activity.isDestroyed()) {
                        showUpdateSheet(activity, info, currentVer);
                    }
                });
            } catch (Throwable ignored) {
                // Silent by design on auto-check (offline, private repo, rate limit)
            } finally {
                CHECK_IN_FLIGHT.set(false);
            }
        });
    }

    /**
     * User-initiated manual check from Settings -> About Filey.
     */
    public static void checkManually(final Activity activity, final Runnable onStart, final Runnable onFinish) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (!isNetworkAvailable(activity)) {
            Toast.makeText(activity, "No internet connection", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!CHECK_IN_FLIGHT.compareAndSet(false, true)) {
            Toast.makeText(activity, "Already checking for updates\u2026", Toast.LENGTH_SHORT).show();
            return;
        }
        if (onStart != null) onStart.run();

        final boolean includeBeta = AppPrefs.isBetaUpdatesEnabled(activity);
        final String currentVer = SettingsPaneController.getAppVersionName(activity);

        IO.execute(() -> {
            ReleaseInfo info = null;
            int httpCode = 0;
            try {
                FetchResult res = fetchLatestReleaseDetailed(includeBeta);
                info = res.info;
                httpCode = res.httpCode;
                if (httpCode >= 200 && httpCode < 300) {
                    AppPrefs.setLastUpdateCheckMs(activity, System.currentTimeMillis());
                }
            } catch (Throwable ignored) {
            } finally {
                CHECK_IN_FLIGHT.set(false);
            }

            final ReleaseInfo finalInfo = info;
            final int finalCode = httpCode;
            MAIN.post(() -> {
                if (onFinish != null) onFinish.run();
                if (activity.isFinishing() || activity.isDestroyed()) return;

                if (finalInfo == null) {
                    if (finalCode == 404) {
                        Toast.makeText(activity, "No public releases available yet", Toast.LENGTH_SHORT).show();
                    } else if (finalCode == 403) {
                        Toast.makeText(activity, "GitHub rate limit reached. Try again later.", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(activity, "Couldn't check for updates right now", Toast.LENGTH_SHORT).show();
                    }
                    return;
                }

                if (isNewerVersion(finalInfo.tagName, currentVer)) {
                    showUpdateSheet(activity, finalInfo, currentVer);
                } else {
                    Toast.makeText(activity, "You're on the latest version (v" + currentVer + ")", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private static final class FetchResult {
        final ReleaseInfo info;
        final int httpCode;
        FetchResult(ReleaseInfo info, int httpCode) {
            this.info = info;
            this.httpCode = httpCode;
        }
    }

    private static ReleaseInfo fetchLatestRelease(boolean includeBeta) {
        return fetchLatestReleaseDetailed(includeBeta).info;
    }

    private static FetchResult fetchLatestReleaseDetailed(boolean includeBeta) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(includeBeta ? API_RELEASES : API_LATEST);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setInstanceFollowRedirects(true);

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                return new FetchResult(null, code);
            }
            String body = readStreamUtf8(conn.getInputStream());
            JSONObject releaseObj = null;
            if (includeBeta) {
                JSONArray arr = new JSONArray(body);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject cand = arr.optJSONObject(i);
                    if (cand != null && !cand.optBoolean("draft", false)) {
                        releaseObj = cand;
                        break;
                    }
                }
            } else {
                releaseObj = new JSONObject(body);
            }
            if (releaseObj == null) return new FetchResult(null, 404);
            return new FetchResult(parseRelease(releaseObj), code);
        } catch (Throwable t) {
            return new FetchResult(null, 0);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static ReleaseInfo parseRelease(JSONObject obj) {
        String tag = obj.optString("tag_name", "").trim();
        if (tag.isEmpty()) return null;
        String name = obj.optString("name", tag).trim();
        if (name.isEmpty()) name = tag;
        String notes = obj.optString("body", "").trim();
        String htmlUrl = obj.optString("html_url", AboutOpenSourceSheet.GITHUB_REPO_URL + "/releases");
        boolean pre = obj.optBoolean("prerelease", false);

        String apkUrl = null;
        String apkName = "Filey-" + tag + ".apk";
        long apkSize = 0L;
        String shaAssetUrl = null;

        JSONArray assets = obj.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.optJSONObject(i);
                if (a == null) continue;
                String aname = a.optString("name", "");
                String low = aname.toLowerCase(Locale.US);
                String dl = a.optString("browser_download_url", "");
                if (dl.isEmpty()) continue;
                if (low.endsWith(".apk") && apkUrl == null) {
                    apkUrl = dl;
                    apkName = aname;
                    apkSize = a.optLong("size", 0L);
                } else if ((low.endsWith(".sha256") || low.endsWith(".sha256.txt")) && shaAssetUrl == null) {
                    shaAssetUrl = dl;
                }
            }
        }

        String inlineSha = extractSha256FromText(notes);
        return new ReleaseInfo(tag, name, notes, htmlUrl, apkUrl, apkName, apkSize, shaAssetUrl, inlineSha, pre);
    }

    private static String extractSha256FromText(String text) {
        if (text == null || text.isEmpty()) return null;
        Matcher m = SHA256_HEX.matcher(text);
        if (m.find()) {
            return m.group(1).toLowerCase(Locale.US);
        }
        return null;
    }

    /**
     * Semantic version comparator: handles "v1.2.0" vs "1", "1.1.0-beta.1" vs "1.1.0", etc.
     */
    public static boolean isNewerVersion(String remoteTag, String localVer) {
        if (remoteTag == null || remoteTag.trim().isEmpty()) return false;
        String r = stripVersionPrefix(remoteTag);
        String l = stripVersionPrefix(localVer != null ? localVer : "0");

        String rBase = r.contains("-") ? r.substring(0, r.indexOf('-')) : r;
        String lBase = l.contains("-") ? l.substring(0, l.indexOf('-')) : l;
        boolean rPre = r.contains("-");
        boolean lPre = l.contains("-");

        int[] rNums = parseVersionInts(rBase);
        int[] lNums = parseVersionInts(lBase);
        int maxLen = Math.max(rNums.length, lNums.length);
        for (int i = 0; i < maxLen; i++) {
            int rv = i < rNums.length ? rNums[i] : 0;
            int lv = i < lNums.length ? lNums[i] : 0;
            if (rv != lv) return rv > lv;
        }
        // Same numeric base: stable > prerelease
        if (lPre && !rPre) return true;
        if (!lPre && rPre) return false;
        if (lPre && rPre) return r.compareToIgnoreCase(l) > 0;
        return false;
    }

    private static String stripVersionPrefix(String v) {
        String s = v.trim();
        while (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1).trim();
        }
        return s;
    }

    private static int[] parseVersionInts(String base) {
        String[] parts = base.split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String digits = parts[i].replaceAll("[^0-9]", "");
            try {
                out[i] = digits.isEmpty() ? 0 : Integer.parseInt(digits);
            } catch (Throwable ignored) {
                out[i] = 0;
            }
        }
        return out;
    }

    private static boolean isNetworkAvailable(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable ignored) {
            return true;
        }
    }

    // ── Material 3 Update Bottom Sheet ─────────────────────────────────────────

    private static void showUpdateSheet(final Activity activity, final ReleaseInfo info, final String currentVer) {
        final boolean dark = ThemeHelper.isNightActive(activity);
        final int accent = AccentPalette.getAccentColor(activity);
        final int onAccent = AccentPalette.getOnAccentColor(activity);
        final int softBg = dark ? ThemeHelper.withAlpha(accent, 36) : AccentPalette.getSoftBg(activity);
        final int cardBg = activity.getColor(R.color.fy_card);
        final int textPrimary = activity.getColor(R.color.text_primary);
        final int textSecondary = activity.getColor(R.color.text_secondary);

        final Typeface fontBold = Typeface.create(activity.getResources().getFont(R.font.exo2), Typeface.BOLD);
        final Typeface fontSemi = Typeface.create(activity.getResources().getFont(R.font.exo2_semibold), Typeface.NORMAL);
        final Typeface fontReg = Typeface.create(activity.getResources().getFont(R.font.exo2_regular), Typeface.NORMAL);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(ThemeHelper.dp(activity, 4), 0, ThemeHelper.dp(activity, 4), ThemeHelper.dp(activity, 4));

        // Top badge row
        LinearLayout headerRow = new LinearLayout(activity);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvBadge = new TextView(activity);
        tvBadge.setText(info.prerelease ? "BETA UPDATE" : "UPDATE AVAILABLE");
        tvBadge.setTypeface(fontBold);
        tvBadge.setTextSize(11f);
        tvBadge.setTextColor(accent);
        tvBadge.setBackground(roundedRect(activity, softBg, 12f));
        tvBadge.setPadding(ThemeHelper.dp(activity, 10), ThemeHelper.dp(activity, 4),
                ThemeHelper.dp(activity, 10), ThemeHelper.dp(activity, 4));
        headerRow.addView(tvBadge);

        TextView tvVerDiff = new TextView(activity);
        tvVerDiff.setText("v" + currentVer + " \u2192 " + info.tagName);
        tvVerDiff.setTypeface(fontSemi);
        tvVerDiff.setTextSize(12.5f);
        tvVerDiff.setTextColor(textSecondary);
        LinearLayout.LayoutParams vdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vdLp.setMarginStart(ThemeHelper.dp(activity, 10));
        headerRow.addView(tvVerDiff, vdLp);
        root.addView(headerRow);

        // Release title
        TextView tvTitle = new TextView(activity);
        tvTitle.setText("Filey " + info.tagName + " is ready");
        tvTitle.setTypeface(fontBold);
        tvTitle.setTextSize(20f);
        tvTitle.setTextColor(textPrimary);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = ThemeHelper.dp(activity, 10);
        root.addView(tvTitle, tLp);

        if (info.apkSizeBytes > 0L) {
            TextView tvSize = new TextView(activity);
            tvSize.setText("Download size: " + FormatUtils.formatSize(info.apkSizeBytes));
            tvSize.setTypeface(fontReg);
            tvSize.setTextSize(12.5f);
            tvSize.setTextColor(textSecondary);
            LinearLayout.LayoutParams szLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            szLp.topMargin = ThemeHelper.dp(activity, 2);
            root.addView(tvSize, szLp);
        }

        // Scrollable changelog card
        ScrollView notesScroll = new ScrollView(activity);
        notesScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        notesScroll.setBackground(roundedRect(activity, cardBg, 20f));
        notesScroll.setPadding(ThemeHelper.dp(activity, 14), ThemeHelper.dp(activity, 12),
                ThemeHelper.dp(activity, 14), ThemeHelper.dp(activity, 12));

        TextView tvNotes = new TextView(activity);
        String cleanNotes = info.changelog != null && !info.changelog.isEmpty()
                ? info.changelog
                : "Performance improvements, bug fixes, and Material 3 polish.";
        tvNotes.setText(cleanNotes);
        tvNotes.setTypeface(fontReg);
        tvNotes.setTextSize(13f);
        tvNotes.setLineSpacing(0f, 1.25f);
        tvNotes.setTextColor(textPrimary);
        notesScroll.addView(tvNotes, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int maxNotesH = ThemeHelper.dp(activity, 180);
        LinearLayout.LayoutParams nsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nsLp.topMargin = ThemeHelper.dp(activity, 12);
        root.addView(notesScroll, nsLp);
        notesScroll.post(() -> {
            if (notesScroll.getHeight() > maxNotesH) {
                ViewGroup.LayoutParams lp = notesScroll.getLayoutParams();
                lp.height = maxNotesH;
                notesScroll.setLayoutParams(lp);
            }
        });

        // Live download progress area (hidden until Update Now tapped)
        LinearLayout progressArea = new LinearLayout(activity);
        progressArea.setOrientation(LinearLayout.VERTICAL);
        progressArea.setVisibility(View.GONE);
        LinearLayout.LayoutParams paLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        paLp.topMargin = ThemeHelper.dp(activity, 14);

        TextView tvProgressStatus = new TextView(activity);
        tvProgressStatus.setText("Preparing download\u2026");
        tvProgressStatus.setTypeface(fontSemi);
        tvProgressStatus.setTextSize(12.5f);
        tvProgressStatus.setTextColor(textSecondary);
        progressArea.addView(tvProgressStatus);

        M3ExpressiveProgressView progressBar = new M3ExpressiveProgressView(activity);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(activity, 14));
        pbLp.topMargin = ThemeHelper.dp(activity, 6);
        progressArea.addView(progressBar, pbLp);
        root.addView(progressArea, paLp);

        // Primary CTA: Update Now (or Open GitHub Release if no APK asset)
        TextView btnUpdate = new TextView(activity);
        btnUpdate.setText(info.apkDownloadUrl != null ? "Update now" : "Open GitHub Release");
        btnUpdate.setTypeface(fontBold);
        btnUpdate.setTextSize(14.5f);
        btnUpdate.setTextColor(onAccent);
        btnUpdate.setGravity(Gravity.CENTER);
        btnUpdate.setBackground(ThemeHelper.rippleRounded(activity, accent, 24f));
        ThemeHelper.applyPressScale(btnUpdate);
        LinearLayout.LayoutParams buLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(activity, 48));
        buLp.topMargin = ThemeHelper.dp(activity, 16);
        root.addView(btnUpdate, buLp);

        // Secondary row: Skip this version + Later
        LinearLayout secRow = new LinearLayout(activity);
        secRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = ThemeHelper.dp(activity, 8);

        TextView btnSkip = new TextView(activity);
        btnSkip.setText("Skip this version");
        btnSkip.setTypeface(fontSemi);
        btnSkip.setTextSize(13f);
        btnSkip.setTextColor(textSecondary);
        btnSkip.setGravity(Gravity.CENTER);
        btnSkip.setBackground(ThemeHelper.rippleRounded(activity, cardBg, 20f));
        ThemeHelper.applyPressScale(btnSkip);
        LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(0, ThemeHelper.dp(activity, 42), 1f);
        skLp.setMarginEnd(ThemeHelper.dp(activity, 8));
        secRow.addView(btnSkip, skLp);

        TextView btnLater = new TextView(activity);
        btnLater.setText("Later");
        btnLater.setTypeface(fontSemi);
        btnLater.setTextSize(13f);
        btnLater.setTextColor(textPrimary);
        btnLater.setGravity(Gravity.CENTER);
        btnLater.setBackground(ThemeHelper.rippleRounded(activity, softBg, 20f));
        ThemeHelper.applyPressScale(btnLater);
        secRow.addView(btnLater, new LinearLayout.LayoutParams(0, ThemeHelper.dp(activity, 42), 1f));
        root.addView(secRow, srLp);

        final Dialog dialog = KoshBottomSheet.create(activity, root);
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final AtomicBoolean downloading = new AtomicBoolean(false);

        btnLater.setOnClickListener(v -> {
            cancelled.set(true);
            dialog.dismiss();
        });
        btnSkip.setOnClickListener(v -> {
            cancelled.set(true);
            AppPrefs.setSkippedUpdateVersion(activity, info.tagName);
            Toast.makeText(activity, "Skipped " + info.tagName, Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });
        dialog.setOnCancelListener(d -> cancelled.set(true));

        btnUpdate.setOnClickListener(v -> {
            if (info.apkDownloadUrl == null) {
                openUrl(activity, info.htmlUrl);
                dialog.dismiss();
                return;
            }
            if (!downloading.compareAndSet(false, true)) return;

            btnUpdate.setEnabled(false);
            btnUpdate.setAlpha(0.65f);
            btnUpdate.setText("Downloading\u2026");
            btnSkip.setVisibility(View.GONE);
            btnLater.setText("Cancel");
            progressArea.setVisibility(View.VISIBLE);
            progressBar.refreshTheme(activity);
            progressBar.setIndeterminate(true);

            downloadAndInstallApk(activity, info, cancelled,
                    (downloaded, total) -> MAIN.post(() -> {
                        if (cancelled.get() || activity.isFinishing()) return;
                        if (total > 0L) {
                            int pct = (int) Math.min(100L, (downloaded * 100L) / total);
                            progressBar.setIndeterminate(false);
                            progressBar.setProgress(pct);
                            tvProgressStatus.setText(FormatUtils.formatSize(downloaded) + " / "
                                    + FormatUtils.formatSize(total) + " (" + pct + "%)");
                        } else {
                            tvProgressStatus.setText("Downloaded " + FormatUtils.formatSize(downloaded));
                        }
                    }),
                    statusText -> MAIN.post(() -> {
                        if (!cancelled.get() && !activity.isFinishing()) {
                            tvProgressStatus.setText(statusText);
                        }
                    }),
                    apkFile -> MAIN.post(() -> {
                        downloading.set(false);
                        if (cancelled.get() || activity.isFinishing() || activity.isDestroyed()) return;
                        dialog.dismiss();
                        launchApkInstaller(activity, apkFile, info.htmlUrl);
                    }),
                    errorMsg -> MAIN.post(() -> {
                        downloading.set(false);
                        if (cancelled.get() || activity.isFinishing() || activity.isDestroyed()) return;
                        progressBar.setIndeterminate(false);
                        tvProgressStatus.setText(errorMsg);
                        btnUpdate.setEnabled(true);
                        btnUpdate.setAlpha(1f);
                        btnUpdate.setText("Open in browser");
                        btnUpdate.setOnClickListener(v2 -> {
                            openUrl(activity, info.htmlUrl);
                            dialog.dismiss();
                        });
                    }));
        });

        dialog.show();
    }

    private interface ProgressCb {
        void onProgress(long downloaded, long total);
    }

    private interface StringCb {
        void onMessage(String msg);
    }

    private interface FileCb {
        void onReady(File file);
    }

    private static void downloadAndInstallApk(final Activity activity, final ReleaseInfo info,
                                              final AtomicBoolean cancelled,
                                              final ProgressCb progressCb,
                                              final StringCb statusCb,
                                              final FileCb onReady,
                                              final StringCb onError) {
        IO.execute(() -> {
            HttpURLConnection conn = null;
            File outFile = null;
            try {
                File baseCache = activity.getExternalCacheDir();
                if (baseCache == null) baseCache = activity.getCacheDir();
                File dir = new File(baseCache, "updates");
                if (!dir.exists()) dir.mkdirs();
                // Clean stale cached update APKs
                File[] oldFiles = dir.listFiles();
                if (oldFiles != null) {
                    for (File f : oldFiles) {
                        if (f != null && f.isFile() && f.getName().endsWith(".apk")) {
                            try { f.delete(); } catch (Throwable ignored) {}
                        }
                    }
                }
                String safeName = info.apkFileName.replaceAll("[^a-zA-Z0-9._-]", "_");
                if (!safeName.toLowerCase(Locale.US).endsWith(".apk")) safeName += ".apk";
                outFile = new File(dir, safeName);

                conn = openFollowingRedirects(info.apkDownloadUrl);
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    onError.onMessage("Download failed (HTTP " + code + ")");
                    return;
                }
                long total = conn.getContentLengthLong();
                if (total <= 0L) total = info.apkSizeBytes;

                long downloaded = 0L;
                long lastUiUpdate = 0L;
                byte[] buf = new byte[16 * 1024];
                try (InputStream in = new BufferedInputStream(conn.getInputStream());
                     FileOutputStream fos = new FileOutputStream(outFile)) {
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        if (cancelled.get()) {
                            try { outFile.delete(); } catch (Throwable ignored) {}
                            return;
                        }
                        fos.write(buf, 0, n);
                        downloaded += n;
                        long now = System.currentTimeMillis();
                        if (now - lastUiUpdate >= 100L || (total > 0L && downloaded >= total)) {
                            lastUiUpdate = now;
                            progressCb.onProgress(downloaded, total);
                        }
                    }
                    fos.flush();
                }

                // Optional SHA-256 verification if release provides .sha256 asset or inline hash
                String expectedSha = info.inlineSha256;
                if (expectedSha == null && info.sha256AssetUrl != null) {
                    statusCb.onMessage("Verifying SHA-256 checksum\u2026");
                    expectedSha = fetchSha256Asset(info.sha256AssetUrl);
                }
                if (expectedSha != null) {
                    statusCb.onMessage("Verifying integrity\u2026");
                    String actualSha = computeFileSha256(outFile);
                    if (actualSha == null || !expectedSha.equalsIgnoreCase(actualSha)) {
                        try { outFile.delete(); } catch (Throwable ignored) {}
                        onError.onMessage("Checksum verification failed. Please download from GitHub.");
                        return;
                    }
                }

                onReady.onReady(outFile);
            } catch (Throwable t) {
                if (outFile != null && outFile.exists()) {
                    try { outFile.delete(); } catch (Throwable ignored) {}
                }
                onError.onMessage("Download interrupted. Try opening GitHub Release.");
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private static HttpURLConnection openFollowingRedirects(String rawUrl) throws Exception {
        String current = rawUrl;
        for (int hops = 0; hops < 6; hops++) {
            HttpURLConnection c = (HttpURLConnection) new URL(current).openConnection();
            c.setRequestMethod("GET");
            c.setConnectTimeout(CONNECT_TIMEOUT_MS);
            c.setReadTimeout(READ_TIMEOUT_MS);
            c.setRequestProperty("User-Agent", USER_AGENT);
            c.setInstanceFollowRedirects(false);
            int code = c.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.isEmpty()) throw new IllegalStateException("Empty redirect");
                current = loc;
            } else {
                return c;
            }
        }
        throw new IllegalStateException("Too many redirects");
    }

    private static String fetchSha256Asset(String url) {
        HttpURLConnection c = null;
        try {
            c = openFollowingRedirects(url);
            if (c.getResponseCode() >= 200 && c.getResponseCode() < 300) {
                return extractSha256FromText(readStreamUtf8(c.getInputStream()));
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.disconnect();
        }
        return null;
    }

    private static String computeFileSha256(File file) {
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                md.update(buf, 0, n);
            }
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest) {
                sb.append(String.format(Locale.US, "%02x", b & 0xFF));
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void launchApkInstaller(Activity activity, File apkFile, String fallbackUrl) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            KoshDialog.confirm(
                    activity,
                    R.drawable.ic_fl_apk,
                    false,
                    "Allow app installs",
                    "To install the downloaded Filey update directly, allow Filey to install unknown apps, or open the release in your browser.",
                    "Allow installs",
                    () -> {
                        try {
                            Intent s = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName()));
                            activity.startActivity(s);
                        } catch (Throwable t) {
                            openUrl(activity, fallbackUrl);
                        }
                    },
                    "Open in browser",
                    () -> openUrl(activity, fallbackUrl)
            );
            return;
        }
        try {
            Uri apkUri = FileyContentProvider.uriForFile(apkFile);
            Intent install = new Intent(Intent.ACTION_VIEW);
            install.setDataAndType(apkUri, "application/vnd.android.package-archive");
            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(install);
        } catch (Throwable t) {
            Toast.makeText(activity, "Opening GitHub Release in browser\u2026", Toast.LENGTH_SHORT).show();
            openUrl(activity, fallbackUrl);
        }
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

    private static String readStreamUtf8(InputStream in) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            baos.write(buf, 0, n);
        }
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static GradientDrawable roundedRect(Context ctx, int color, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(color);
        gd.setCornerRadius(ThemeHelper.dp(ctx, radiusDp));
        return gd;
    }
}
