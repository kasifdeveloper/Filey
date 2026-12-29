package com.filey.manager.ui;

import android.app.Activity;
import android.app.Dialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import com.filey.manager.ui.view.M3ExpressiveProgressView;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.receiver.ApkInstallReceiver;
import com.filey.manager.ui.view.KoshBottomSheet;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Filey's M3 Expressive APK Inspector & PackageInstaller Session Sheet:
 * - Background APK manifest/icon/version/signature/permission inspection (0ms UI jank)
 * - Smart Install / Update / Reinstall / Downgrade / Signature mismatch status badge
 * - Live PackageInstaller.Session streaming with progress bar + BroadcastReceiver result
 * - One-tap "Open App" on success and "System" fallback anytime
 */
public final class ApkInstallerSheet {

    private static final ExecutorService IO = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ConcurrentHashMap<String, ApkInfo> INFO_CACHE = new ConcurrentHashMap<>();
    private static final long SHEET_OPEN_ANIM_MS = 210L;

    private static final class ApkInfo {
        String label;
        String packageName;
        String versionName;
        long versionCode;
        long fileSize;
        Drawable icon;
        boolean installed;
        String installedVersionName;
        long installedVersionCode;
        boolean signatureMismatch;
        Set<String> readablePermissions = new LinkedHashSet<>();
        boolean parseFailed;
    }

    private ApkInstallerSheet() {}

    public static void show(Activity activity, File apkFile) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (apkFile == null || !apkFile.exists()) {
            Toast.makeText(activity, "APK file not found", Toast.LENGTH_SHORT).show();
            return;
        }

        View view = LayoutInflater.from(activity).inflate(R.layout.sheet_apk_installer, null);
        AccentPalette.applyToTree(view);

        ImageView ivIcon = view.findViewById(R.id.iv_apk_icon);
        TextView tvName = view.findViewById(R.id.tv_apk_name);
        TextView tvPkg = view.findViewById(R.id.tv_apk_pkg);
        TextView tvMeta = view.findViewById(R.id.tv_apk_meta);

        View boxStatus = view.findViewById(R.id.box_apk_status);
        ImageView ivStatus = view.findViewById(R.id.iv_apk_status);
        TextView tvStatus = view.findViewById(R.id.tv_apk_status);

        View cardPerms = view.findViewById(R.id.card_apk_perms);
        View rowPermsHeader = view.findViewById(R.id.row_apk_perms_header);
        TextView tvPermsTitle = view.findViewById(R.id.tv_apk_perms_title);
        ImageView ivPermsChevron = view.findViewById(R.id.iv_apk_perms_chevron);
        View scrollPerms = view.findViewById(R.id.scroll_apk_perms);
        TextView tvPermsList = view.findViewById(R.id.tv_apk_perms_list);

        View boxProgress = view.findViewById(R.id.box_apk_progress);
        View dotProgress = view.findViewById(R.id.dot_apk_progress);
        TextView tvProgressLabel = view.findViewById(R.id.tv_apk_progress_label);
        TextView tvProgressPct = view.findViewById(R.id.tv_apk_progress_pct);
        M3ExpressiveProgressView pbInstall = view.findViewById(R.id.pb_apk_install);

        TextView btnPrimary = view.findViewById(R.id.btn_apk_primary);

        int accent = AccentPalette.getAccentColor(activity);
        int onAccent = AccentPalette.getOnAccentColor(activity);
        boolean dark = ThemeHelper.isNightActive(activity);

        stylePrimaryPill(activity, btnPrimary, accent, onAccent);
        styleProgressCard(activity, boxProgress, dotProgress, tvProgressPct, accent, dark);
        pbInstall.refreshTheme(activity);
        ThemeHelper.applyPressScale(btnPrimary);

        tvName.setText(apkFile.getName());
        tvMeta.setText(FormatUtils.formatSize(apkFile.length()));
        btnPrimary.setEnabled(false);
        btnPrimary.setAlpha(0.55f);

        final Dialog dialog = KoshBottomSheet.create(activity, view);
        final int[] activeSessionId = {-1};
        final boolean[] installing = {false};
        final boolean[] installSucceeded = {false};
        final ApkInfo[] parsedRef = {null};

        dialog.setOnDismissListener(d -> {
            if (activeSessionId[0] >= 0) {
                ApkInstallReceiver.unregisterListener(activeSessionId[0]);
            }
        });

        rowPermsHeader.setOnClickListener(v -> {
            boolean expanding = scrollPerms.getVisibility() != View.VISIBLE;
            scrollPerms.setVisibility(expanding ? View.VISIBLE : View.GONE);
            ivPermsChevron.animate().rotation(expanding ? 180f : 0f).setDuration(160L).start();
        });

        btnPrimary.setOnClickListener(v -> {
            ApkInfo info = parsedRef[0];
            if (installSucceeded[0]) {
                dialog.dismiss();
                if (info != null && info.packageName != null) {
                    try {
                        Intent launch = activity.getPackageManager().getLaunchIntentForPackage(info.packageName);
                        if (launch != null) {
                            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            activity.startActivity(launch);
                        } else {
                            Toast.makeText(activity, "App has no launcher icon", Toast.LENGTH_SHORT).show();
                        }
                    } catch (Throwable ignored) {}
                }
                return;
            }
            if (installing[0]) return;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    && !activity.getPackageManager().canRequestPackageInstalls()) {
                Toast.makeText(activity, "Allow Filey to install apps, then tap Install again", Toast.LENGTH_LONG).show();
                try {
                    Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + activity.getPackageName()));
                    activity.startActivity(perm);
                } catch (Throwable ignored) {}
                return;
            }

            installing[0] = true;
            btnPrimary.setEnabled(false);
            btnPrimary.setAlpha(0.6f);
            btnPrimary.setText("Installing…");
            boxProgress.setVisibility(View.VISIBLE);
            pbInstall.setIndeterminate(false);
            pbInstall.setProgress(0);
            tvProgressLabel.setText("Preparing package…");
            tvProgressPct.setVisibility(View.VISIBLE);
            tvProgressPct.setText("0%");

            startPackageInstallerSession(activity, apkFile, info, activeSessionId, new SessionUiCallback() {
                @Override
                public void onCopyProgress(int percent) {
                    if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
                    pbInstall.setIndeterminate(false);
                    pbInstall.setProgress(percent);
                    tvProgressLabel.setText("Preparing package…");
                    tvProgressPct.setVisibility(View.VISIBLE);
                    tvProgressPct.setText(percent + "%");
                }

                @Override
                public void onWaitingUserConfirm() {
                    if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
                    pbInstall.setIndeterminate(true);
                    tvProgressLabel.setText("Waiting for confirmation…");
                    tvProgressPct.setVisibility(View.GONE);
                    btnPrimary.setText("Confirming…");
                }

                @Override
                public void onSuccess(String pkg) {
                    installing[0] = false;
                    installSucceeded[0] = true;
                    if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
                    boxProgress.setVisibility(View.GONE);
                    int okColor = dark ? 0xFF56D39A : 0xFF13734B;
                    tintStatusCard(activity, boxStatus, ivStatus, tvStatus, okColor, R.drawable.ic_fl_check,
                            "Installed successfully");
                    btnPrimary.setEnabled(true);
                    btnPrimary.setAlpha(1f);
                    Intent launch = pkg != null ? activity.getPackageManager().getLaunchIntentForPackage(pkg) : null;
                    if (launch != null) {
                        btnPrimary.setText("Open app");
                    } else {
                        btnPrimary.setText("Done");
                        btnPrimary.setOnClickListener(vv -> dialog.dismiss());
                    }
                }

                @Override
                public void onFailed(int status, String message) {
                    installing[0] = false;
                    if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
                    boxProgress.setVisibility(View.GONE);
                    boolean cancelled = (status == PackageInstaller.STATUS_FAILURE_ABORTED);
                    int color = cancelled
                            ? activity.getColor(R.color.text_secondary)
                            : (dark ? 0xFFFF8A80 : 0xFFC62828);
                    tintStatusCard(activity, boxStatus, ivStatus, tvStatus, color, R.drawable.ic_fl_info, message);
                    btnPrimary.setEnabled(true);
                    btnPrimary.setAlpha(1f);
                    btnPrimary.setText(info != null && info.installed ? "Retry update" : "Retry install");
                }
            });
        });

        final String cacheKey = apkFile.getAbsolutePath() + ":" + apkFile.lastModified() + ":" + apkFile.length();
        final ApkInfo cachedInfo = INFO_CACHE.get(cacheKey);

        final java.util.function.Consumer<ApkInfo> bindInfoToUi = (info) -> {
            parsedRef[0] = info;
            if (info.parseFailed) {
                tvName.setText(apkFile.getName());
                tvPkg.setText("Package metadata unavailable");
                tvMeta.setText(FormatUtils.formatSize(apkFile.length()));
                int warnColor = dark ? 0xFFFFB74D : 0xFFB26A00;
                tintStatusCard(activity, boxStatus, ivStatus, tvStatus, warnColor, R.drawable.ic_fl_info,
                        "Could not parse APK metadata");
                btnPrimary.setEnabled(true);
                btnPrimary.setAlpha(1f);
                btnPrimary.setText("Install");
                return;
            }

            if (info.icon != null) {
                ivIcon.setImageDrawable(info.icon);
            }
            tvName.setText(info.label != null && !info.label.isEmpty() ? info.label : apkFile.getName());
            tvPkg.setText(info.packageName != null ? info.packageName : "");
            String verStr = (info.versionName != null && !info.versionName.isEmpty())
                    ? ("v" + info.versionName + " (" + info.versionCode + ")")
                    : ("Build " + info.versionCode);
            tvMeta.setText(verStr + " \u00B7 " + FormatUtils.formatSize(info.fileSize));

            if (info.signatureMismatch) {
                int errColor = dark ? 0xFFFF8A80 : 0xFFC62828;
                tintStatusCard(activity, boxStatus, ivStatus, tvStatus, errColor, R.drawable.ic_fl_info,
                        "Signature mismatch — uninstall existing app first");
                btnPrimary.setText("Install anyway");
            } else if (!info.installed) {
                tintStatusCard(activity, boxStatus, ivStatus, tvStatus, accent, R.drawable.ic_fl_apps,
                        "New app install");
                btnPrimary.setText("Install");
            } else if (info.versionCode > info.installedVersionCode) {
                String oldV = info.installedVersionName != null ? ("v" + info.installedVersionName) : ("#" + info.installedVersionCode);
                String newV = info.versionName != null ? ("v" + info.versionName) : ("#" + info.versionCode);
                tintStatusCard(activity, boxStatus, ivStatus, tvStatus, accent, R.drawable.ic_fl_check,
                        "Update available \u00B7 " + oldV + " \u2192 " + newV);
                btnPrimary.setText("Update");
            } else if (info.versionCode == info.installedVersionCode) {
                int neutral = activity.getColor(R.color.text_secondary);
                tintStatusCard(activity, boxStatus, ivStatus, tvStatus, neutral, R.drawable.ic_fl_info,
                        "Same version already installed");
                btnPrimary.setText("Reinstall");
            } else {
                int warnColor = dark ? 0xFFFFB74D : 0xFFB26A00;
                String oldV = info.installedVersionName != null ? ("v" + info.installedVersionName) : ("#" + info.installedVersionCode);
                tintStatusCard(activity, boxStatus, ivStatus, tvStatus, warnColor, R.drawable.ic_fl_info,
                        "Older than installed (" + oldV + ") — downgrade may fail");
                btnPrimary.setText("Install");
            }

            if (!info.readablePermissions.isEmpty()) {
                cardPerms.setVisibility(View.VISIBLE);
                int count = info.readablePermissions.size();
                tvPermsTitle.setText(count + (count == 1 ? " permission requested" : " permissions requested"));
                StringBuilder psb = new StringBuilder();
                for (String p : info.readablePermissions) {
                    if (psb.length() > 0) psb.append('\n');
                    psb.append("\u2022  ").append(p);
                }
                tvPermsList.setText(psb.toString());
            } else {
                cardPerms.setVisibility(View.GONE);
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    && !activity.getPackageManager().canRequestPackageInstalls()) {
                btnPrimary.setText("Allow & Install");
            }
            btnPrimary.setEnabled(true);
            btnPrimary.setAlpha(1f);
        };

        // If cached, populate BEFORE dialog.show() for 0ms instant open with zero layout jump
        if (cachedInfo != null) {
            bindInfoToUi.accept(cachedInfo);
            dialog.show();
            return;
        }

        final long showStartMs = SystemClock.uptimeMillis();
        dialog.show();

        // Stage 1: Fast background parse (skip heavy ZIP signature hashing)
        IO.execute(() -> {
            ApkInfo info = inspectApkFast(activity, apkFile);
            if (!info.parseFailed) {
                if (INFO_CACHE.size() >= 24) INFO_CACHE.clear();
                INFO_CACHE.put(cacheKey, info);
            }
            long elapsed = SystemClock.uptimeMillis() - showStartMs;
            long delay = Math.max(0L, SHEET_OPEN_ANIM_MS - elapsed);
            MAIN.postDelayed(() -> {
                if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
                if (view instanceof ViewGroup && !MotionSpec.isReducedMotion(activity)) {
                    AutoTransition tr = new AutoTransition();
                    tr.setDuration(150L);
                    tr.setInterpolator(MotionSpec.EMPHASIZED_DECEL);
                    TransitionManager.beginDelayedTransition((ViewGroup) view, tr);
                }
                bindInfoToUi.accept(info);
            }, delay);

            // Stage 2: Only verify APK signing certificates if package is already installed
            if (!info.parseFailed && info.installed && info.packageName != null) {
                IO.execute(() -> {
                    boolean mismatch = checkSignatureMismatchAsync(activity, apkFile, info.packageName);
                    if (mismatch) {
                        info.signatureMismatch = true;
                        MAIN.post(() -> {
                            if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
                            int errColor = dark ? 0xFFFF8A80 : 0xFFC62828;
                            tintStatusCard(activity, boxStatus, ivStatus, tvStatus, errColor, R.drawable.ic_fl_info,
                                    "Signature mismatch — uninstall existing app first");
                            if (!installing[0] && !installSucceeded[0]) {
                                btnPrimary.setText("Install anyway");
                            }
                        });
                    }
                });
            }
        });
    }

    private interface SessionUiCallback {
        void onCopyProgress(int percent);
        void onWaitingUserConfirm();
        void onSuccess(String pkg);
        void onFailed(int status, String message);
    }

    private static void startPackageInstallerSession(Activity activity, File apkFile, ApkInfo info,
                                                     int[] activeSessionId, SessionUiCallback cb) {
        IO.execute(() -> {
            PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
            PackageInstaller.Session session = null;
            int sessionId = -1;
            try {
                PackageInstaller.SessionParams params =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                if (info != null && info.packageName != null && !info.packageName.isEmpty()) {
                    params.setAppPackageName(info.packageName);
                }
                params.setSize(apkFile.length());
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                }

                sessionId = installer.createSession(params);
                activeSessionId[0] = sessionId;

                ApkInstallReceiver.registerListener(sessionId, new ApkInstallReceiver.SessionListener() {
                    @Override public void onWaitingUserConfirm() { cb.onWaitingUserConfirm(); }
                    @Override public void onInstallSuccess(String packageName) { cb.onSuccess(packageName); }
                    @Override public void onInstallFailed(int status, String message) { cb.onFailed(status, message); }
                });

                session = installer.openSession(sessionId);
                long total = Math.max(1L, apkFile.length());
                long copied = 0L;
                int lastPct = -1;
                byte[] buf = new byte[65536];

                try (InputStream in = new FileInputStream(apkFile);
                     OutputStream out = session.openWrite("base.apk", 0, apkFile.length())) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        copied += n;
                        int pct = (int) Math.min(100L, (copied * 100L) / total);
                        if (pct != lastPct) {
                            lastPct = pct;
                            final int p = pct;
                            MAIN.post(() -> cb.onCopyProgress(p));
                        }
                    }
                    session.fsync(out);
                }

                Intent callbackIntent = new Intent(activity, ApkInstallReceiver.class);
                if (info != null) {
                    if (info.packageName != null) callbackIntent.putExtra(ApkInstallReceiver.EXTRA_PKG_NAME, info.packageName);
                    if (info.label != null) callbackIntent.putExtra(ApkInstallReceiver.EXTRA_APP_LABEL, info.label);
                }
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    flags |= PendingIntent.FLAG_MUTABLE;
                }
                PendingIntent pi = PendingIntent.getBroadcast(activity, sessionId, callbackIntent, flags);
                session.commit(pi.getIntentSender());
                session.close();
                session = null;
            } catch (Throwable t) {
                if (session != null) {
                    try { session.abandon(); } catch (Throwable ignored) {}
                    try { session.close(); } catch (Throwable ignored) {}
                } else if (sessionId >= 0) {
                    try { installer.abandonSession(sessionId); } catch (Throwable ignored) {}
                }
                if (sessionId >= 0) {
                    ApkInstallReceiver.unregisterListener(sessionId);
                }
                String msg = t.getMessage() != null && !t.getMessage().isEmpty()
                        ? ("Install error: " + t.getMessage())
                        : "Could not start package installer session";
                MAIN.post(() -> cb.onFailed(PackageInstaller.STATUS_FAILURE, msg));
            }
        });
    }

    @SuppressWarnings("deprecation")
    private static ApkInfo inspectApkFast(Activity activity, File apkFile) {
        ApkInfo info = new ApkInfo();
        info.fileSize = apkFile.length();
        try {
            PackageManager pm = activity.getPackageManager();
            // Fast Stage-1 parse without heavy ZIP signature verification
            PackageInfo pkgInfo = pm.getPackageArchiveInfo(apkFile.getAbsolutePath(), PackageManager.GET_PERMISSIONS);
            if (pkgInfo == null) {
                info.parseFailed = true;
                return info;
            }
            info.packageName = pkgInfo.packageName;
            info.versionName = pkgInfo.versionName;
            info.versionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? pkgInfo.getLongVersionCode()
                    : pkgInfo.versionCode;

            ApplicationInfo appInfo = pkgInfo.applicationInfo;
            if (appInfo != null) {
                appInfo.sourceDir = apkFile.getAbsolutePath();
                appInfo.publicSourceDir = apkFile.getAbsolutePath();
                CharSequence lbl = appInfo.loadLabel(pm);
                info.label = lbl != null ? lbl.toString() : apkFile.getName();
                try {
                    info.icon = appInfo.loadIcon(pm);
                } catch (Throwable ignored) {}
            }

            if (pkgInfo.requestedPermissions != null) {
                for (String perm : pkgInfo.requestedPermissions) {
                    String nice = formatPermission(perm);
                    if (nice != null) info.readablePermissions.add(nice);
                }
            }

            if (info.packageName != null) {
                try {
                    PackageInfo installed = pm.getPackageInfo(info.packageName, 0);
                    if (installed != null) {
                        info.installed = true;
                        info.installedVersionName = installed.versionName;
                        info.installedVersionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                                ? installed.getLongVersionCode()
                                : installed.versionCode;
                    }
                } catch (PackageManager.NameNotFoundException ignored) {
                    info.installed = false;
                }
            }
        } catch (Throwable t) {
            info.parseFailed = true;
        }
        return info;
    }

    @SuppressWarnings("deprecation")
    private static boolean checkSignatureMismatchAsync(Activity activity, File apkFile, String packageName) {
        try {
            PackageManager pm = activity.getPackageManager();
            int sigFlag = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? PackageManager.GET_SIGNING_CERTIFICATES
                    : PackageManager.GET_SIGNATURES;
            PackageInfo apkPkg = pm.getPackageArchiveInfo(apkFile.getAbsolutePath(), sigFlag);
            PackageInfo instPkg = pm.getPackageInfo(packageName, sigFlag);
            return hasSignatureMismatch(apkPkg, instPkg);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean hasSignatureMismatch(PackageInfo apkPkg, PackageInfo installedPkg) {
        try {
            Signature[] apkSigs = extractSignatures(apkPkg);
            Signature[] instSigs = extractSignatures(installedPkg);
            if (apkSigs == null || apkSigs.length == 0 || instSigs == null || instSigs.length == 0) {
                return false;
            }
            for (Signature a : apkSigs) {
                for (Signature b : instSigs) {
                    if (a != null && b != null && Arrays.equals(a.toByteArray(), b.toByteArray())) {
                        return false;
                    }
                }
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static Signature[] extractSignatures(PackageInfo pkg) {
        if (pkg == null) return null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && pkg.signingInfo != null) {
            SigningInfo si = pkg.signingInfo;
            return si.hasMultipleSigners() ? si.getApkContentsSigners() : si.getSigningCertificateHistory();
        }
        return pkg.signatures;
    }

    private static String formatPermission(String perm) {
        if (perm == null || perm.isEmpty()) return null;
        switch (perm) {
            case "android.permission.INTERNET": return "Full network access";
            case "android.permission.ACCESS_NETWORK_STATE": return "View network connections";
            case "android.permission.CAMERA": return "Camera access";
            case "android.permission.RECORD_AUDIO": return "Microphone / record audio";
            case "android.permission.ACCESS_FINE_LOCATION":
            case "android.permission.ACCESS_COARSE_LOCATION": return "Location access";
            case "android.permission.READ_CONTACTS":
            case "android.permission.WRITE_CONTACTS": return "Contacts access";
            case "android.permission.READ_EXTERNAL_STORAGE":
            case "android.permission.WRITE_EXTERNAL_STORAGE":
            case "android.permission.MANAGE_EXTERNAL_STORAGE": return "All files & storage access";
            case "android.permission.READ_MEDIA_IMAGES": return "Photos & images access";
            case "android.permission.READ_MEDIA_VIDEO": return "Videos access";
            case "android.permission.READ_MEDIA_AUDIO": return "Music & audio access";
            case "android.permission.POST_NOTIFICATIONS": return "Show notifications";
            case "android.permission.REQUEST_INSTALL_PACKAGES": return "Install other apps";
            case "android.permission.REQUEST_DELETE_PACKAGES": return "Request app uninstall";
            case "android.permission.USE_BIOMETRIC":
            case "android.permission.USE_FINGERPRINT": return "Biometric authentication";
            case "android.permission.QUERY_ALL_PACKAGES": return "View installed apps";
            case "android.permission.RECEIVE_BOOT_COMPLETED": return "Run at startup";
            case "android.permission.FOREGROUND_SERVICE": return "Run foreground service";
            default:
                int dot = perm.lastIndexOf('.');
                String tail = dot >= 0 ? perm.substring(dot + 1) : perm;
                if (tail.startsWith("FOREGROUND_SERVICE_")) return null;
                return tail.replace('_', ' ').toLowerCase(java.util.Locale.US);
        }
    }

    private static void styleProgressCard(Activity activity, View card, View dot, TextView pct,
                                          int accent, boolean dark) {
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(ThemeHelper.dp(activity, 24f));
        bg.setColor(ThemeHelper.withAlpha(accent, dark ? 28 : 18));
        bg.setStroke(ThemeHelper.dp(activity, 1f), ThemeHelper.withAlpha(accent, dark ? 56 : 36));
        card.setBackground(bg);

        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(accent);
        dot.setBackground(dotBg);

        pct.setTextColor(accent);
    }

    private static void stylePrimaryPill(Activity activity, TextView btn, int bgColor, int fgColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setCornerRadius(ThemeHelper.dp(activity, 24f));
        gd.setColor(bgColor);
        btn.setBackground(gd);
        btn.setTextColor(fgColor);
    }

    private static void tintStatusCard(Activity activity, View box, ImageView icon, TextView tv,
                                       int tintColor, int iconRes, String text) {
        boolean dark = ThemeHelper.isNightActive(activity);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setCornerRadius(ThemeHelper.dp(activity, 20f));
        gd.setColor(ThemeHelper.withAlpha(tintColor, dark ? 34 : 22));
        box.setBackground(gd);
        icon.setImageResource(iconRes);
        icon.setColorFilter(tintColor);
        tv.setTextColor(tintColor);
        tv.setText(text);
    }
}
