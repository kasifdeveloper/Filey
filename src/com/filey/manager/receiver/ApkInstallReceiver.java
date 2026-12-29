package com.filey.manager.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Receives PackageInstaller.Session.commit() status callbacks for Filey's in-app APK installer.
 * Uses an explicit component Intent so PendingIntent.FLAG_MUTABLE is 100% compliant on Android 14/15.
 */
public class ApkInstallReceiver extends BroadcastReceiver {

    public static final String EXTRA_PKG_NAME = "filey_apk_pkg";
    public static final String EXTRA_APP_LABEL = "filey_apk_label";

    public interface SessionListener {
        void onWaitingUserConfirm();
        void onInstallSuccess(String packageName);
        void onInstallFailed(int status, String message);
    }

    private static final Map<Integer, SessionListener> LISTENERS = new ConcurrentHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static void registerListener(int sessionId, SessionListener listener) {
        if (listener != null) LISTENERS.put(sessionId, listener);
    }

    public static void unregisterListener(int sessionId) {
        LISTENERS.remove(sessionId);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        int sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String pkgName = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME);
        if (pkgName == null || pkgName.isEmpty()) {
            pkgName = intent.getStringExtra(EXTRA_PKG_NAME);
        }
        String label = intent.getStringExtra(EXTRA_APP_LABEL);
        String rawMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);

        SessionListener listener = sessionId >= 0 ? LISTENERS.get(sessionId) : null;

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                try {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(confirm);
                    if (listener != null) {
                        MAIN.post(listener::onWaitingUserConfirm);
                    }
                    return;
                } catch (Throwable t) {
                    LISTENERS.remove(sessionId);
                    String err = "Could not launch system confirmation";
                    if (listener != null) {
                        MAIN.post(() -> listener.onInstallFailed(status, err));
                    } else {
                        Toast.makeText(context, err, Toast.LENGTH_LONG).show();
                    }
                    return;
                }
            }
        }

        LISTENERS.remove(sessionId);

        if (status == PackageInstaller.STATUS_SUCCESS) {
            final String resolvedPkg = pkgName;
            if (listener != null) {
                MAIN.post(() -> listener.onInstallSuccess(resolvedPkg));
            } else {
                String msg = (label != null && !label.isEmpty())
                        ? (label + " installed")
                        : "App installed";
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
            }
            return;
        }

        final String friendly = mapFailureMessage(status, rawMsg);
        if (listener != null) {
            MAIN.post(() -> listener.onInstallFailed(status, friendly));
        } else if (status != PackageInstaller.STATUS_FAILURE_ABORTED) {
            Toast.makeText(context, friendly, Toast.LENGTH_LONG).show();
        }
    }

    private static String mapFailureMessage(int status, String rawMsg) {
        switch (status) {
            case PackageInstaller.STATUS_FAILURE_ABORTED:
                return "Installation cancelled";
            case PackageInstaller.STATUS_FAILURE_CONFLICT:
                return "Conflict with existing app (signature mismatch or downgrade)";
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE:
                return "Incompatible with this device or Android version";
            case PackageInstaller.STATUS_FAILURE_INVALID:
                return "Invalid or corrupted APK file";
            case PackageInstaller.STATUS_FAILURE_STORAGE:
                return "Not enough storage space to install";
            case PackageInstaller.STATUS_FAILURE_BLOCKED:
                return "Installation blocked by system security policy";
            default:
                if (rawMsg != null && !rawMsg.trim().isEmpty()) {
                    return "Install failed: " + rawMsg.trim();
                }
                return "Installation failed";
        }
    }
}
