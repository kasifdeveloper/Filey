package com.filey.manager.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.filey.manager.R;
import com.filey.manager.engine.FileOps;
import com.filey.manager.engine.ZipEngine;
import com.filey.manager.util.FormatUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Living FIFO Multi-Job Transfer Queue Service:
 * - Queues concurrent Copy, Move, Compress, and Extract jobs cleanly in order
 * - Computes real byte-level progress, rolling MB/s throughput, and ETA
 * - Supports cancelling either the active job or any individual waiting job
 */
public class FileTaskService extends Service {
    public static final String ACTION_COPY = "com.filey.action.COPY";
    public static final String ACTION_MOVE = "com.filey.action.MOVE";
    public static final String ACTION_COMPRESS = "com.filey.action.COMPRESS";
    public static final String ACTION_EXTRACT = "com.filey.action.EXTRACT";
    public static final String ACTION_CANCEL = "com.filey.action.CANCEL";

    public static final String EXTRA_PATHS = "extra_paths";
    public static final String EXTRA_DEST = "extra_dest";
    public static final String EXTRA_ZIP_PATH = "extra_zip_path";
    public static final String EXTRA_SELECTED_ENTRIES = "extra_selected_entries";

    private static final String CHANNEL_ID = "filey_tasks";
    private static final int NOTIF_ID = 4001;

    public interface TaskListener {
        void onTaskProgress(String label, int percent);
        void onTaskFinished(boolean success, String message);
    }

    public interface RichTaskListener {
        void onRichProgress(long jobId, String action, String title, String subtitle, String telemetry, int percent);
        void onRichFinished(long jobId, boolean success, String message);
    }

    private static final class TransferJob {
        final long id;
        final String action;
        final List<String> paths;
        final String dest;
        final String zipPath;
        final List<String> selectedEntries;
        final String title;
        final String detail;
        final AtomicBoolean cancelled = new AtomicBoolean(false);

        TransferJob(long id, String action, List<String> paths, String dest,
                    String zipPath, List<String> selectedEntries, String title, String detail) {
            this.id = id;
            this.action = action;
            this.paths = paths;
            this.dest = dest;
            this.zipPath = zipPath;
            this.selectedEntries = selectedEntries;
            this.title = title;
            this.detail = detail;
        }
    }

    private static final List<TaskListener> listeners = new ArrayList<>();
    private static final List<RichTaskListener> richListeners = new ArrayList<>();
    private static final ConcurrentLinkedQueue<TransferJob> JOB_QUEUE = new ConcurrentLinkedQueue<>();
    private static final AtomicLong NEXT_JOB_ID = new AtomicLong(1L);
    private static volatile TransferJob activeJob = null;
    private static volatile boolean running = false;
    private static volatile long lastJobId = 0L;
    private static volatile String lastAction = "";
    private static volatile String lastTitle = "";
    private static volatile String lastSubtitle = "";
    private static volatile String lastTelemetry = "";
    private static volatile int lastPercent = 0;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FileyTransferWorker");
        t.setPriority(Thread.NORM_PRIORITY);
        return t;
    });
    private final AtomicBoolean workerLoopActive = new AtomicBoolean(false);
    private final Handler main = new Handler(Looper.getMainLooper());
    private NotificationManager nm;

    public static void addListener(TaskListener l) {
        synchronized (listeners) {
            if (!listeners.contains(l)) listeners.add(l);
        }
    }

    public static void removeListener(TaskListener l) {
        synchronized (listeners) {
            listeners.remove(l);
        }
    }

    public static void addRichListener(RichTaskListener l) {
        if (l == null) return;
        synchronized (richListeners) {
            if (!richListeners.contains(l)) richListeners.add(l);
        }
        if (running && lastJobId > 0L) {
            l.onRichProgress(lastJobId, lastAction, lastTitle, lastSubtitle, lastTelemetry, lastPercent);
        }
    }

    public static void removeRichListener(RichTaskListener l) {
        synchronized (richListeners) {
            richListeners.remove(l);
        }
    }

    public static boolean isRunning() {
        return running;
    }

    public static void cancelCurrent(Context ctx) {
        TransferJob cur = activeJob;
        if (cur != null) cur.cancelled.set(true);
        Intent i = new Intent(ctx, FileTaskService.class);
        i.setAction(ACTION_CANCEL);
        try {
            ctx.startService(i);
        } catch (Throwable ignored) {}
    }

    public static boolean cancelQueuedJob(long jobId) {
        for (TransferJob job : JOB_QUEUE) {
            if (job.id == jobId) {
                job.cancelled.set(true);
                JOB_QUEUE.remove(job);
                return true;
            }
        }
        return false;
    }

    public static void startCopyOrMove(Context ctx, List<String> paths, String destDir, boolean isMove) {
        Intent i = new Intent(ctx, FileTaskService.class);
        i.setAction(isMove ? ACTION_MOVE : ACTION_COPY);
        i.putStringArrayListExtra(EXTRA_PATHS, new ArrayList<>(paths));
        i.putExtra(EXTRA_DEST, destDir);
        startCompat(ctx, i);
    }

    public static void startCompress(Context ctx, List<String> paths, String destZipPath) {
        Intent i = new Intent(ctx, FileTaskService.class);
        i.setAction(ACTION_COMPRESS);
        i.putStringArrayListExtra(EXTRA_PATHS, new ArrayList<>(paths));
        i.putExtra(EXTRA_DEST, destZipPath);
        startCompat(ctx, i);
    }

    public static void startExtract(Context ctx, String zipPath, List<String> selectedEntries) {
        Intent i = new Intent(ctx, FileTaskService.class);
        i.setAction(ACTION_EXTRACT);
        i.putExtra(EXTRA_ZIP_PATH, zipPath);
        if (selectedEntries != null && !selectedEntries.isEmpty()) {
            i.putStringArrayListExtra(EXTRA_SELECTED_ENTRIES, new ArrayList<>(selectedEntries));
        }
        startCompat(ctx, i);
    }

    private static void startCompat(Context ctx, Intent i) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(i);
        } else {
            ctx.startService(i);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "File operations", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            if (!running && JOB_QUEUE.isEmpty()) stopSelf(startId);
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_CANCEL.equals(action)) {
            TransferJob cur = activeJob;
            if (cur != null) cur.cancelled.set(true);
            return START_NOT_STICKY;
        }

        TransferJob job = buildJob(action, intent);
        JOB_QUEUE.add(job);

        if (!running) {
            running = true;
            startForegroundCompat(buildNotification(job.title, 0));
        }
        kickWorker();
        return START_NOT_STICKY;
    }

    private TransferJob buildJob(String action, Intent intent) {
        long id = NEXT_JOB_ID.getAndIncrement();
        List<String> paths = intent.getStringArrayListExtra(EXTRA_PATHS);
        String dest = intent.getStringExtra(EXTRA_DEST);
        String zipPath = intent.getStringExtra(EXTRA_ZIP_PATH);
        List<String> sel = intent.getStringArrayListExtra(EXTRA_SELECTED_ENTRIES);
        int count = paths != null ? paths.size() : 1;
        String destName = dest != null ? new File(dest).getName() : "";

        String title;
        String detail;
        if (ACTION_MOVE.equals(action)) {
            title = "Moving " + count + (count == 1 ? " item" : " items");
            detail = "To " + destName;
        } else if (ACTION_COPY.equals(action)) {
            title = "Copying " + count + (count == 1 ? " item" : " items");
            detail = "To " + destName;
        } else if (ACTION_COMPRESS.equals(action)) {
            title = "Compressing " + destName;
            detail = count + (count == 1 ? " item" : " items");
        } else {
            String zn = zipPath != null ? new File(zipPath).getName() : "archive";
            title = "Extracting " + zn;
            detail = sel != null ? (sel.size() + " selected") : "All files";
        }
        return new TransferJob(id, action, paths, dest, zipPath, sel, title, detail);
    }

    private void kickWorker() {
        if (!workerLoopActive.compareAndSet(false, true)) return;
        executor.execute(() -> {
            try {
                while (true) {
                    TransferJob job = JOB_QUEUE.poll();
                    if (job == null) break;
                    if (job.cancelled.get()) continue;
                    activeJob = job;
                    executeJob(job);
                    activeJob = null;
                }
            } finally {
                activeJob = null;
                running = false;
                workerLoopActive.set(false);
                if (!JOB_QUEUE.isEmpty()) {
                    running = true;
                    kickWorker();
                } else {
                    stopForeground(STOP_FOREGROUND_REMOVE);
                    stopSelf();
                }
            }
        });
    }

    private void executeJob(TransferJob job) {
        try {
            if (ACTION_COPY.equals(job.action) || ACTION_MOVE.equals(job.action)) {
                boolean isMove = ACTION_MOVE.equals(job.action);
                String verb = isMove ? "Moving" : "Copying";
                final int totalItems = job.paths != null ? Math.max(1, job.paths.size()) : 1;
                final long totalBytes = FileOps.measureTotalBytes(job.paths);
                final long startMs = System.currentTimeMillis();
                final AtomicLong copiedBytes = new AtomicLong(0L);
                final AtomicLong lastEmitMs = new AtomicLong(0L);
                final String[] lastSeenName = new String[]{null};
                final int[] seenItems = new int[]{0};

                String initTel = (totalItems > 1 ? ("1 / " + totalItems + " · ") : "")
                        + (totalBytes > 0L ? ("0 B / " + FormatUtils.formatSize(totalBytes)) : "Starting…");
                publishProgress(job.title, 0, initTel);

                int done = FileOps.pasteAllWithProgress(
                        this, job.paths, job.dest, isMove, job.cancelled,
                        (fileName, delta) -> {
                            if (fileName != null && !fileName.equals(lastSeenName[0])) {
                                lastSeenName[0] = fileName;
                                seenItems[0] = Math.min(totalItems, seenItems[0] + 1);
                            }
                            long nowCopied = copiedBytes.addAndGet(delta);
                            long now = System.currentTimeMillis();
                            if (now - lastEmitMs.get() >= 90L || nowCopied >= totalBytes) {
                                lastEmitMs.set(now);
                                int pct = totalBytes > 0L
                                        ? (int) Math.min(100L, (nowCopied * 100L) / totalBytes)
                                        : (int) Math.min(100L, (seenItems[0] * 100L) / totalItems);
                                String telemetry = buildSmartTelemetry(
                                        nowCopied, totalBytes, seenItems[0], totalItems, startMs, now);
                                publishProgress(verb + " " + fileName, pct, telemetry);
                            }
                        });

                boolean ok = !job.cancelled.get();
                String summary = !ok
                        ? "Cancelled"
                        : ((isMove ? "Moved " : "Copied ") + done + " item(s)"
                        + (totalBytes > 0L ? " · " + FormatUtils.formatSize(totalBytes) : ""));
                if (ok) {
                    String finalTel = totalBytes > 0L
                            ? (FormatUtils.formatSize(totalBytes) + " / " + FormatUtils.formatSize(totalBytes))
                            : (done + " of " + Math.max(1, job.paths != null ? job.paths.size() : done));
                    publishProgress(summary, 100, finalTel);
                }
                publishFinished(ok, summary);
            } else if (ACTION_COMPRESS.equals(job.action)) {
                File out = ZipEngine.compress(this, job.paths, new File(job.dest), job.cancelled,
                        (pct, name) -> publishProgress("Compressing " + name, pct, pct + "% complete"));
                boolean ok = out != null && !job.cancelled.get();
                String summary = job.cancelled.get() ? "Cancelled" : ("Created " + new File(job.dest).getName());
                publishFinished(ok, summary);
            } else if (ACTION_EXTRACT.equals(job.action)) {
                Set<String> selSet = job.selectedEntries != null ? new HashSet<>(job.selectedEntries) : null;
                File outDir = ZipEngine.extract(this, job.zipPath, selSet, job.cancelled,
                        (pct, name) -> publishProgress("Extracting " + name, pct, pct + "% complete"));
                boolean ok = !job.cancelled.get();
                String summary = job.cancelled.get() ? "Cancelled" : ("Extracted to " + outDir.getName());
                publishFinished(ok, summary);
            }
        } catch (Exception e) {
            publishFinished(false, "Operation failed");
        }
    }

    private static String buildSmartTelemetry(long doneBytes, long totalBytes,
                                              int curItem, int totalItems,
                                              long startMs, long nowMs) {
        long clamped = totalBytes > 0L ? Math.max(0L, Math.min(doneBytes, totalBytes)) : 0L;
        StringBuilder sb = new StringBuilder();
        if (totalItems > 1) {
            sb.append(Math.max(1, Math.min(curItem, totalItems)))
                    .append(" / ").append(totalItems).append(" · ");
        }
        if (totalBytes > 0L) {
            sb.append(FormatUtils.formatSize(clamped))
                    .append(" / ").append(FormatUtils.formatSize(totalBytes));
            long elapsedMs = nowMs - startMs;
            if (elapsedMs >= 450L && clamped > 64L * 1024L && clamped < totalBytes) {
                double bytesPerSec = (clamped * 1000.0) / elapsedMs;
                if (bytesPerSec > 1024.0) {
                    sb.append(" · ").append(FormatUtils.formatSize((long) bytesPerSec)).append("/s");
                    long remSec = Math.max(1L, Math.round((totalBytes - clamped) / bytesPerSec));
                    if (totalItems <= 1 && remSec < 36000L) {
                        if (remSec < 60L) sb.append(" · ").append(remSec).append("s left");
                        else sb.append(String.format(Locale.US, " · %dm %ds left", remSec / 60L, remSec % 60L));
                    }
                }
            }
        }
        return sb.toString();
    }

    private void publishProgress(String label, int percent, String telemetry) {
        TransferJob job = activeJob;
        final long jid = job != null ? job.id : lastJobId;
        final String act = job != null ? job.action : lastAction;
        final String title = job != null ? job.title : label;
        final String sub = (label != null && !label.equals(title)) ? label : (job != null ? job.detail : "");
        final String tel = telemetry != null ? telemetry : "";
        lastJobId = jid;
        lastAction = act;
        lastTitle = title;
        lastSubtitle = sub;
        lastTelemetry = tel;
        lastPercent = percent;

        if (nm != null) {
            String notifText = !tel.isEmpty() ? (label + " (" + tel + ")") : label;
            nm.notify(NOTIF_ID, buildNotification(notifText, percent));
        }
        main.post(() -> {
            synchronized (listeners) {
                for (TaskListener l : listeners) l.onTaskProgress(label, percent);
            }
            synchronized (richListeners) {
                for (RichTaskListener rl : richListeners) {
                    rl.onRichProgress(jid, act, title, sub, tel, percent);
                }
            }
        });
    }

    private void publishFinished(boolean ok, String msg) {
        TransferJob job = activeJob;
        final long jid = job != null ? job.id : lastJobId;
        lastPercent = ok ? 100 : lastPercent;
        main.post(() -> {
            synchronized (listeners) {
                for (TaskListener l : listeners) l.onTaskFinished(ok, msg);
            }
            synchronized (richListeners) {
                for (RichTaskListener rl : richListeners) {
                    rl.onRichFinished(jid, ok, msg);
                }
            }
        });
    }

    private void startForegroundCompat(Notification n) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    @SuppressWarnings("deprecation")
    private Notification buildNotification(String text, int percent) {
        Notification.Builder b = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return b.setSmallIcon(R.drawable.ic_kosh_archive)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(text)
                .setProgress(100, percent, percent == 0)
                .setOngoing(true)
                .build();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
