package com.filey.manager.service;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import com.filey.manager.data.TrashStore;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Daily background JobScheduler service that purges Trash items older than 30 days
 * automatically while the device is idle.
 */
public class TrashPurgeJobService extends JobService {
    private static final int JOB_ID = 7030;
    private static final long PERIOD_MS = 24L * 60L * 60L * 1000L; // 24 hours

    private final ExecutorService exec = Executors.newSingleThreadExecutor();

    public static void scheduleDaily(Context ctx) {
        try {
            JobScheduler js = (JobScheduler) ctx.getApplicationContext().getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            if (js.getPendingJob(JOB_ID) != null) return;

            ComponentName cn = new ComponentName(ctx.getApplicationContext(), TrashPurgeJobService.class);
            JobInfo job = new JobInfo.Builder(JOB_ID, cn)
                    .setPeriodic(PERIOD_MS)
                    .setRequiresDeviceIdle(true)
                    .setPersisted(true)
                    .build();
            js.schedule(job);
        } catch (Throwable ignored) {}
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        exec.execute(() -> {
            try {
                TrashStore.get(getApplicationContext()).purgeExpired();
            } catch (Throwable ignored) {
            } finally {
                jobFinished(params, false);
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        exec.shutdownNow();
    }
}
