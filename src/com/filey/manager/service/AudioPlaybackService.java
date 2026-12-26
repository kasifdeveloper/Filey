package com.filey.manager.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;

import com.filey.manager.R;
import com.filey.manager.ui.MainActivity;

/**
 * Pure-Java Android Foreground Service for background audio playback with
 * Lock Screen & Notification Shade MediaStyle controls (Prev, Play/Pause, Next, Close).
 */
public class AudioPlaybackService extends Service {

    public interface PlaybackBridge {
        void onTogglePlayPause();
        void onPrevTrack();
        void onNextTrack();
        void onStopAndClose();
    }

    private static final String CHANNEL_ID = "filey_audio_playback_v1";
    private static final int NOTIF_ID = 4502;

    private static final String ACTION_UPDATE = "com.filey.manager.audio.UPDATE";
    private static final String ACTION_TOGGLE = "com.filey.manager.audio.TOGGLE";
    private static final String ACTION_PREV = "com.filey.manager.audio.PREV";
    private static final String ACTION_NEXT = "com.filey.manager.audio.NEXT";
    private static final String ACTION_CLOSE = "com.filey.manager.audio.CLOSE";

    private static volatile PlaybackBridge activeBridge;
    private static volatile String currentTitle = "Audio";
    private static volatile Bitmap currentArt = null;
    private static volatile boolean currentPlaying = false;
    private static volatile boolean currentHasPrev = false;
    private static volatile boolean currentHasNext = false;
    private static volatile boolean serviceRunning = false;

    private MediaSession mediaSession;

    public static void attachBridge(PlaybackBridge bridge) {
        activeBridge = bridge;
    }

    public static void detachBridge(PlaybackBridge bridge) {
        if (activeBridge == bridge) {
            activeBridge = null;
        }
    }

    public static void startOrUpdate(Context ctx, String title, Bitmap art,
                                     boolean playing, boolean hasPrev, boolean hasNext) {
        if (ctx == null) return;
        currentTitle = (title != null && !title.isEmpty()) ? title : "Audio";
        currentArt = art;
        currentPlaying = playing;
        currentHasPrev = hasPrev;
        currentHasNext = hasNext;
        try {
            Intent i = new Intent(ctx.getApplicationContext(), AudioPlaybackService.class);
            i.setAction(ACTION_UPDATE);
            if (Build.VERSION.SDK_INT >= 26 && !serviceRunning) {
                ctx.getApplicationContext().startForegroundService(i);
            } else {
                ctx.getApplicationContext().startService(i);
            }
        } catch (Throwable ignored) {}
    }

    public static void stop(Context ctx) {
        serviceRunning = false;
        currentArt = null;
        if (ctx == null) return;
        try {
            ctx.getApplicationContext().stopService(new Intent(ctx.getApplicationContext(), AudioPlaybackService.class));
        } catch (Throwable ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel();
        mediaSession = new MediaSession(this, "FileyAudioSession");
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() {
                PlaybackBridge b = activeBridge;
                if (b != null) b.onTogglePlayPause();
            }
            @Override public void onPause() {
                PlaybackBridge b = activeBridge;
                if (b != null) b.onTogglePlayPause();
            }
            @Override public void onSkipToNext() {
                PlaybackBridge b = activeBridge;
                if (b != null) b.onNextTrack();
            }
            @Override public void onSkipToPrevious() {
                PlaybackBridge b = activeBridge;
                if (b != null) b.onPrevTrack();
            }
            @Override public void onStop() {
                PlaybackBridge b = activeBridge;
                if (b != null) b.onStopAndClose();
                stopSelf();
            }
        });
        mediaSession.setActive(true);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_UPDATE;
        if (ACTION_TOGGLE.equals(action)) {
            PlaybackBridge b = activeBridge;
            if (b != null) b.onTogglePlayPause();
            return START_NOT_STICKY;
        }
        if (ACTION_PREV.equals(action)) {
            PlaybackBridge b = activeBridge;
            if (b != null) b.onPrevTrack();
            return START_NOT_STICKY;
        }
        if (ACTION_NEXT.equals(action)) {
            PlaybackBridge b = activeBridge;
            if (b != null) b.onNextTrack();
            return START_NOT_STICKY;
        }
        if (ACTION_CLOSE.equals(action)) {
            PlaybackBridge b = activeBridge;
            if (b != null) b.onStopAndClose();
            serviceRunning = false;
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        updateSessionMetadata();
        Notification notif = buildNotification();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, notif);
            }
            serviceRunning = true;
        } catch (Throwable ignored) {}
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        serviceRunning = false;
        if (mediaSession != null) {
            try { mediaSession.setActive(false); mediaSession.release(); } catch (Throwable ignored) {}
            mediaSession = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID, "Audio Playback", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("Background audio playback controls");
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
        }
    }

    private void updateSessionMetadata() {
        if (mediaSession == null) return;
        try {
            MediaMetadata.Builder mb = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, currentTitle);
            if (currentArt != null && !currentArt.isRecycled()) {
                mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, currentArt);
            }
            mediaSession.setMetadata(mb.build());

            long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP;
            if (currentHasPrev) actions |= PlaybackState.ACTION_SKIP_TO_PREVIOUS;
            if (currentHasNext) actions |= PlaybackState.ACTION_SKIP_TO_NEXT;
            PlaybackState state = new PlaybackState.Builder()
                    .setActions(actions)
                    .setState(currentPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                            PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1.0f)
                    .build();
            mediaSession.setPlaybackState(state);
        } catch (Throwable ignored) {}
    }

    private PendingIntent actionPendingIntent(String action, int reqCode) {
        Intent i = new Intent(this, AudioPlaybackService.class);
        i.setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getService(this, reqCode, i, flags);
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent contentPi = PendingIntent.getActivity(this, 10, openIntent, piFlags);

        Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        nb.setSmallIcon(R.drawable.ic_kosh_music)
                .setContentTitle(currentTitle)
                .setContentText(currentPlaying ? "Playing in Filey" : "Paused")
                .setContentIntent(contentPi)
                .setOngoing(currentPlaying)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC);

        if (currentArt != null && !currentArt.isRecycled()) {
            nb.setLargeIcon(currentArt);
        }

        int actionIdx = 0;
        int compactCount = 0;
        int[] compactIndices = new int[3];

        if (currentHasPrev) {
            nb.addAction(new Notification.Action.Builder(
                    R.drawable.ic_kosh_prev, "Previous", actionPendingIntent(ACTION_PREV, 11)).build());
            compactIndices[compactCount++] = actionIdx++;
        }

        nb.addAction(new Notification.Action.Builder(
                currentPlaying ? R.drawable.ic_kosh_pause : R.drawable.ic_kosh_play,
                currentPlaying ? "Pause" : "Play",
                actionPendingIntent(ACTION_TOGGLE, 12)).build());
        compactIndices[compactCount++] = actionIdx++;

        if (currentHasNext) {
            nb.addAction(new Notification.Action.Builder(
                    R.drawable.ic_kosh_next, "Next", actionPendingIntent(ACTION_NEXT, 13)).build());
            if (compactCount < 3) compactIndices[compactCount++] = actionIdx++;
        }

        nb.addAction(new Notification.Action.Builder(
                R.drawable.ic_kosh_close, "Close", actionPendingIntent(ACTION_CLOSE, 14)).build());

        Notification.MediaStyle style = new Notification.MediaStyle();
        if (mediaSession != null) style.setMediaSession(mediaSession.getSessionToken());
        int[] trimmed = new int[compactCount];
        System.arraycopy(compactIndices, 0, trimmed, 0, compactCount);
        style.setShowActionsInCompactView(trimmed);
        nb.setStyle(style);

        return nb.build();
    }
}
