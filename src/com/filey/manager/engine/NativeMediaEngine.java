package com.filey.manager.engine;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaDataSource;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.PlaybackParams;
import android.media.TimedText;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.SurfaceHolder;

import com.filey.manager.data.VaultStore;
import com.filey.manager.provider.FileyContentProvider;
import com.filey.manager.ui.view.AspectRatioSurfaceView;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;

/**
 * Clean, Rock-Solid Native Android MediaPlayer + SurfaceView Engine:
 * - Zero mid-playback setPlaybackParams(1.0f) A/V pipeline flush
 * - Exact AOSP IDLE -> setDataSource(FileDescriptor) -> setDisplay -> prepareAsync -> start
 * - Clean API 26+ SEEK_CLOSEST seeking and proper AudioFocus lifecycle
 * - Safe SidecarAudioEngine handoff: only mutes MediaPlayer once Sidecar is confirmed active,
 *   and auto-restores MediaPlayer volume if Sidecar ever fails!
 */
public final class NativeMediaEngine {

    public interface Callback {
        void onPrepared(int durationMs, int videoW, int videoH);
        default void onFirstVideoFrameRendered() {}
        void onPlaybackStateChanged(boolean playing);
        void onCompleted();
        void onError(String message);
        default void onUnsupportedAudioCodec(String codecLabel) {}
    }

    public interface LabelCallback {
        void onLabelReady(String label);
    }

    public interface ArtworkCallback {
        void onArtworkReady(Bitmap artwork);
    }

    public interface TimedTextCallback {
        void onSubtitleText(String text);
    }

    public static final class TrackItem {
        public final int index;
        public final int type;
        public final String label;
        public TrackItem(int index, int type, String label) {
            this.index = index;
            this.type = type;
            this.label = label;
        }
    }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FileyMediaMeta");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    private final Context appCtx;
    private final AudioManager audioManager;
    private final Callback callback;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private AspectRatioSurfaceView surfaceView;
    private SurfaceHolder activeHolder;
    private boolean surfaceReady = false;

    private MediaPlayer player;
    private ParcelFileDescriptor activePfd;
    private MediaDataSource activeDataSource;
    private MediaDataSource pendingDataSource;
    private AudioFocusRequest focusRequest;

    private String pendingPath;
    private boolean pendingIsAudio = false;
    private boolean prepared = false;
    private boolean released = false;
    private float currentSpeed = 1.0f;
    private boolean speedModified = false;
    private boolean muted = false;
    private int lastVideoW = 0;
    private int lastVideoH = 0;
    private static final int SIDECAR_AUDIO_INDEX_BASE = 10000;
    private volatile SidecarAudioEngine sidecarAudio;
    private volatile boolean usingSidecarAudio = false;
    private volatile boolean sidecarAudioConfirmed = false;
    private volatile String audioEngineStatus = "Native MediaPlayer";
    private TimedTextCallback timedTextCallback;
    private int openGeneration = 0;

    private final AudioManager.OnAudioFocusChangeListener focusListener = focusChange -> {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            pause();
        }
    };

    private final SurfaceHolder.Callback holderCallback = new SurfaceHolder.Callback() {
        @Override
        public void surfaceCreated(SurfaceHolder holder) {
            activeHolder = holder;
            surfaceReady = true;
            if (player != null && !pendingIsAudio) {
                try {
                    player.setDisplay(holder);
                } catch (Throwable ignored) {}
            } else if ((pendingPath != null || pendingDataSource != null) && !pendingIsAudio && !released) {
                startPrepareInternal(pendingPath, pendingDataSource, false, openGeneration);
            }
        }

        @Override
        public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            activeHolder = holder;
        }

        @Override
        public void surfaceDestroyed(SurfaceHolder holder) {
            surfaceReady = false;
            if (player != null) {
                try { player.setDisplay(null); } catch (Throwable ignored) {}
            }
            activeHolder = null;
        }
    };

    public NativeMediaEngine(Context ctx, Callback callback) {
        this.appCtx = ctx.getApplicationContext();
        this.audioManager = (AudioManager) this.appCtx.getSystemService(Context.AUDIO_SERVICE);
        this.callback = callback;
    }

    public void attachSurfaceView(AspectRatioSurfaceView view) {
        if (this.surfaceView == view) return;
        if (this.surfaceView != null) {
            try { this.surfaceView.getHolder().removeCallback(holderCallback); } catch (Throwable ignored) {}
        }
        this.surfaceView = view;
        if (view != null) {
            SurfaceHolder holder = view.getHolder();
            holder.addCallback(holderCallback);
            if (holder.getSurface() != null && holder.getSurface().isValid()) {
                this.activeHolder = holder;
                this.surfaceReady = true;
            }
        }
    }

    public void open(String path, boolean isAudio) {
        stopAndReleaseInternal();
        this.released = false;
        this.pendingPath = path;
        this.pendingDataSource = null;
        this.pendingIsAudio = isAudio;
        this.prepared = false;
        this.currentSpeed = 1.0f;
        this.speedModified = false;
        this.muted = false;
        this.audioEngineStatus = "Native MediaPlayer";
        final int gen = ++openGeneration;

        if (isAudio || surfaceReady) {
            startPrepareInternal(path, null, isAudio, gen);
        }
    }

    public void openVaultStream(MediaDataSource dataSource, boolean isAudio) {
        stopAndReleaseInternal();
        this.released = false;
        this.pendingPath = null;
        this.pendingDataSource = dataSource;
        this.pendingIsAudio = isAudio;
        this.prepared = false;
        this.currentSpeed = 1.0f;
        this.speedModified = false;
        this.muted = false;
        this.audioEngineStatus = "Native MediaPlayer";
        final int gen = ++openGeneration;

        if (isAudio || surfaceReady) {
            startPrepareInternal(null, dataSource, isAudio, gen);
        }
    }

    private void startPrepareInternal(final String path, final MediaDataSource dataSource,
                                      final boolean isAudio, final int gen) {
        if (released || gen != openGeneration || (path == null && dataSource == null)) return;
        try {
            File f = null;
            if (dataSource == null) {
                f = new File(path);
                if (!f.exists() || !f.canRead()) {
                    if (callback != null) callback.onError("File cannot be read");
                    return;
                }
            }

            MediaPlayer mp = new MediaPlayer();
            player = mp;

            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(isAudio ? AudioAttributes.CONTENT_TYPE_MUSIC : AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build();
            mp.setAudioAttributes(attrs);

            mp.setOnTimedTextListener((m, text) -> {
                if (released || m != player) return;
                final String s = (text != null && text.getText() != null) ? text.getText().trim() : "";
                mainHandler.post(() -> {
                    if (timedTextCallback != null) timedTextCallback.onSubtitleText(s);
                });
            });

            mp.setOnVideoSizeChangedListener((m, w, h) -> {
                if (gen != openGeneration || released) return;
                if (!isAudio && w > 0 && h > 0) {
                    lastVideoW = w;
                    lastVideoH = h;
                    if (surfaceView != null) surfaceView.setVideoSize(w, h);
                }
            });

            mp.setOnInfoListener((m, what, extra) -> {
                if (gen != openGeneration || released || m != player) return false;
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    if (callback != null) callback.onFirstVideoFrameRendered();
                }
                return false;
            });

            mp.setOnPreparedListener(m -> {
                if (gen != openGeneration || released || m != player) return;
                prepared = true;
                int dur = Math.max(0, m.getDuration());
                int vw = m.getVideoWidth();
                int vh = m.getVideoHeight();
                if (!isAudio && vw > 0 && vh > 0) {
                    lastVideoW = vw;
                    lastVideoH = vh;
                    if (surfaceView != null) surfaceView.setVideoSize(vw, vh);
                }
                if (usingSidecarAudio && sidecarAudioConfirmed) {
                    try { m.setVolume(0f, 0f); } catch (Throwable ignored) {}
                } else {
                    ensurePlayableAudioTrack(m);
                }
                if (callback != null) callback.onPrepared(dur, vw, vh);
                play();
            });

            mp.setOnCompletionListener(m -> {
                if (gen != openGeneration || released) return;
                if (sidecarAudio != null) sidecarAudio.pause();
                abandonAudioFocus();
                if (callback != null) {
                    callback.onPlaybackStateChanged(false);
                    callback.onCompleted();
                }
            });

            mp.setOnErrorListener((m, what, extra) -> {
                if (gen != openGeneration || released) return true;
                prepared = false;
                abandonAudioFocus();
                if (callback != null) callback.onError("Cannot play media");
                return true;
            });

            if (dataSource != null) {
                activeDataSource = dataSource;
                mp.setDataSource(dataSource);
            } else {
                boolean sourceSet = false;
                try {
                    ParcelFileDescriptor pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                    activePfd = pfd;
                    mp.setDataSource(pfd.getFileDescriptor());
                    sourceSet = true;
                } catch (Throwable fdErr) {
                    if (activePfd != null) {
                        try { activePfd.close(); } catch (Throwable ignored) {}
                        activePfd = null;
                    }
                }
                if (!sourceSet) {
                    mp.setDataSource(appCtx, FileyContentProvider.uriForFile(f));
                }
            }

            if (!isAudio && activeHolder != null && surfaceReady) {
                mp.setDisplay(activeHolder);
                mp.setScreenOnWhilePlaying(true);
                mp.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT);
            }

            mp.prepareAsync();
            if (!isAudio) {
                if (dataSource != null) {
                    probeAndAttachSidecarVaultAsync(dataSource, gen);
                } else if (path != null) {
                    probeAndAttachSidecarAsync(path, gen);
                }
            }
        } catch (Throwable t) {
            stopAndReleaseInternal();
            if (callback != null) callback.onError("Cannot play media");
        }
    }

    public void play() {
        if (player == null || !prepared || released) return;
        requestAudioFocus();
        try {
            if (!player.isPlaying()) {
                player.start();
            }
            if (usingSidecarAudio && sidecarAudio != null) {
                if (sidecarAudioConfirmed) {
                    player.setVolume(0f, 0f);
                }
                sidecarAudio.setMuted(muted);
                if (speedModified) sidecarAudio.setSpeed(currentSpeed);
                sidecarAudio.start();
            } else {
                float v = muted ? 0f : 1f;
                player.setVolume(v, v);
            }
            if (speedModified) {
                applyPlaybackSpeedInternal(currentSpeed);
            }
            if (callback != null) callback.onPlaybackStateChanged(true);
        } catch (Throwable ignored) {}
    }

    public void pause() {
        if (player == null || !prepared) return;
        try {
            if (player.isPlaying()) {
                player.pause();
            }
            if (sidecarAudio != null) {
                sidecarAudio.pause();
            }
            abandonAudioFocus();
            if (callback != null) callback.onPlaybackStateChanged(false);
        } catch (Throwable ignored) {}
    }

    public void togglePlayPause() {
        if (isPlaying()) pause();
        else play();
    }

    public boolean isPlaying() {
        if (player == null || !prepared) return false;
        try { return player.isPlaying(); } catch (Throwable ignored) { return false; }
    }

    public int getCurrentPosition() {
        if (player == null || !prepared) return 0;
        try { return Math.max(0, player.getCurrentPosition()); } catch (Throwable ignored) { return 0; }
    }

    public int getDuration() {
        if (player == null || !prepared) return 0;
        try { return Math.max(0, player.getDuration()); } catch (Throwable ignored) { return 0; }
    }

    public void seekTo(int targetMs) {
        if (player == null || !prepared) return;
        int dur = getDuration();
        int clamped = Math.max(0, dur > 0 ? Math.min(dur, targetMs) : targetMs);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                player.seekTo(clamped, MediaPlayer.SEEK_CLOSEST);
            } else {
                player.seekTo(clamped);
            }
            if (sidecarAudio != null) {
                sidecarAudio.seekToMs(clamped);
            }
        } catch (Throwable ignored) {}
    }

    public void setMuted(boolean mute) {
        this.muted = mute;
        if (usingSidecarAudio && sidecarAudio != null && sidecarAudioConfirmed) {
            sidecarAudio.setMuted(mute);
            if (player != null && prepared) {
                try { player.setVolume(0f, 0f); } catch (Throwable ignored) {}
            }
        } else if (player != null && prepared) {
            try {
                float v = mute ? 0f : 1f;
                player.setVolume(v, v);
            } catch (Throwable ignored) {}
        }
    }

    public boolean isMuted() {
        return muted;
    }

    public void setSpeed(float speed) {
        this.currentSpeed = speed;
        this.speedModified = true;
        applyPlaybackSpeedInternal(speed);
    }

    private void applyPlaybackSpeedInternal(float speed) {
        if (player == null || !prepared || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        try {
            boolean wasPlaying = player.isPlaying();
            PlaybackParams pp = player.getPlaybackParams();
            pp.setSpeed(speed);
            player.setPlaybackParams(pp);
            if (!wasPlaying && player.isPlaying()) {
                player.pause();
            }
            if (sidecarAudio != null) {
                sidecarAudio.setSpeed(speed);
            }
        } catch (Throwable ignored) {}
    }

    public void release() {
        released = true;
        openGeneration++;
        pendingPath = null;
        pendingDataSource = null;
        stopAndReleaseInternal();
    }

    private void stopAndReleaseInternal() {
        prepared = false;
        usingSidecarAudio = false;
        sidecarAudioConfirmed = false;
        audioEngineStatus = "Native MediaPlayer";
        if (sidecarAudio != null) {
            try { sidecarAudio.release(); } catch (Throwable ignored) {}
            sidecarAudio = null;
        }
        abandonAudioFocus();
        if (player != null) {
            MediaPlayer old = player;
            player = null;
            try { old.setOnPreparedListener(null); } catch (Throwable ignored) {}
            try { old.setOnCompletionListener(null); } catch (Throwable ignored) {}
            try { old.setOnErrorListener(null); } catch (Throwable ignored) {}
            try { old.setOnVideoSizeChangedListener(null); } catch (Throwable ignored) {}
            try { old.setOnInfoListener(null); } catch (Throwable ignored) {}
            try { if (old.isPlaying()) old.stop(); } catch (Throwable ignored) {}
            try { old.setDisplay(null); } catch (Throwable ignored) {}
            try { old.reset(); } catch (Throwable ignored) {}
            try { old.release(); } catch (Throwable ignored) {}
        }
        if (activePfd != null) {
            try { activePfd.close(); } catch (Throwable ignored) {}
            activePfd = null;
        }
        if (activeDataSource != null) {
            try { activeDataSource.close(); } catch (Throwable ignored) {}
            activeDataSource = null;
        }
    }

    private void requestAudioFocus() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                if (focusRequest == null) {
                    AudioAttributes attrs = new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(pendingIsAudio ? AudioAttributes.CONTENT_TYPE_MUSIC : AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build();
                    focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(attrs)
                            .setOnAudioFocusChangeListener(focusListener)
                            .build();
                }
                audioManager.requestAudioFocus(focusRequest);
            } else {
                audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
            }
        } catch (Throwable ignored) {}
    }

    private void abandonAudioFocus() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 26 && focusRequest != null) {
                audioManager.abandonAudioFocusRequest(focusRequest);
            } else {
                audioManager.abandonAudioFocus(focusListener);
            }
        } catch (Throwable ignored) {}
    }

    public int getVideoWidth() { return lastVideoW; }
    public int getVideoHeight() { return lastVideoH; }

    public String getAudioEngineStatus() {
        return audioEngineStatus;
    }

    public void setTimedTextCallback(TimedTextCallback cb) {
        this.timedTextCallback = cb;
    }

    private void probeAndAttachSidecarVaultAsync(final MediaDataSource primaryDs, final int gen) {
        if (!(primaryDs instanceof VaultStore.VaultMediaDataSource)) return;
        IO.execute(() -> {
            VaultStore.VaultMediaDataSource dupDs = null;
            try {
                dupDs = ((VaultStore.VaultMediaDataSource) primaryDs).duplicate();
            } catch (Throwable ignored) {
                return;
            }
            final VaultStore.VaultMediaDataSource sidecarDs = dupDs;
            final SidecarAudioEngine.ProbeResult probe = SidecarAudioEngine.probe(null, sidecarDs);
            if (probe == null || probe.tracks.isEmpty()) {
                try { sidecarDs.close(); } catch (Throwable ignored) {}
                return;
            }
            mainHandler.post(() -> {
                if (released || gen != openGeneration) {
                    try { sidecarDs.close(); } catch (Throwable ignored) {}
                    return;
                }
                if (probe.needsSidecar) {
                    SidecarAudioEngine sc = SidecarAudioEngine.create(null, sidecarDs, true, probe,
                            new SidecarAudioEngine.VideoClock() {
                                @Override public int getPositionMs() { return NativeMediaEngine.this.getCurrentPosition(); }
                                @Override public boolean isPlaying() { return NativeMediaEngine.this.isPlaying(); }
                            },
                            new SidecarAudioEngine.StatusListener() {
                                @Override
                                public void onAudioActive(String summary) {
                                    mainHandler.post(() -> {
                                        if (released || gen != openGeneration) return;
                                        sidecarAudioConfirmed = true;
                                        audioEngineStatus = summary;
                                        if (player != null) {
                                            try { player.setVolume(0f, 0f); } catch (Throwable ignored) {}
                                        }
                                    });
                                }

                                @Override
                                public void onAudioFailed(String reason) {
                                    mainHandler.post(() -> {
                                        if (released || gen != openGeneration) return;
                                        usingSidecarAudio = false;
                                        sidecarAudioConfirmed = false;
                                        audioEngineStatus = "Native MediaPlayer (Fallback: " + reason + ")";
                                        if (player != null && prepared) {
                                            try {
                                                float v = muted ? 0f : 1f;
                                                player.setVolume(v, v);
                                            } catch (Throwable ignored) {}
                                            ensurePlayableAudioTrack(player);
                                        }
                                    });
                                }
                            });
                    if (sc != null) {
                        sidecarAudio = sc;
                        usingSidecarAudio = true;
                        audioEngineStatus = "Starting Safe Folder Audio...";
                        sc.setMuted(muted);
                        if (speedModified) sc.setSpeed(currentSpeed);
                        if (prepared && isPlaying()) {
                            sc.start();
                        }
                    } else {
                        try { sidecarDs.close(); } catch (Throwable ignored) {}
                    }
                } else {
                    try { sidecarDs.close(); } catch (Throwable ignored) {}
                    if (probe.firstDecodableIdx < 0 && callback != null) {
                        String label = (probe.unsupportedCodecLabel != null && !probe.unsupportedCodecLabel.isEmpty())
                                ? probe.unsupportedCodecLabel : "Dolby/DTS";
                        audioEngineStatus = "Unsupported codec (" + label + ")";
                        callback.onUnsupportedAudioCodec(label);
                    }
                }
            });
        });
    }

    private void probeAndAttachSidecarAsync(final String path, final int gen) {
        IO.execute(() -> {
            final SidecarAudioEngine.ProbeResult probe = SidecarAudioEngine.probe(path, null);
            if (probe == null || probe.tracks.isEmpty()) return;
            mainHandler.post(() -> {
                if (released || gen != openGeneration) return;
                if (probe.needsSidecar) {
                    SidecarAudioEngine sc = SidecarAudioEngine.create(path, null, probe,
                            new SidecarAudioEngine.VideoClock() {
                                @Override public int getPositionMs() { return NativeMediaEngine.this.getCurrentPosition(); }
                                @Override public boolean isPlaying() { return NativeMediaEngine.this.isPlaying(); }
                            },
                            new SidecarAudioEngine.StatusListener() {
                                @Override
                                public void onAudioActive(String summary) {
                                    mainHandler.post(() -> {
                                        if (released || gen != openGeneration) return;
                                        sidecarAudioConfirmed = true;
                                        audioEngineStatus = summary;
                                        if (player != null) {
                                            try { player.setVolume(0f, 0f); } catch (Throwable ignored) {}
                                        }
                                    });
                                }

                                @Override
                                public void onAudioFailed(String reason) {
                                    mainHandler.post(() -> {
                                        if (released || gen != openGeneration) return;
                                        usingSidecarAudio = false;
                                        sidecarAudioConfirmed = false;
                                        audioEngineStatus = "Native MediaPlayer (Fallback: " + reason + ")";
                                        if (player != null && prepared) {
                                            try {
                                                float v = muted ? 0f : 1f;
                                                player.setVolume(v, v);
                                            } catch (Throwable ignored) {}
                                            ensurePlayableAudioTrack(player);
                                        }
                                    });
                                }
                            });
                    if (sc != null) {
                        sidecarAudio = sc;
                        usingSidecarAudio = true;
                        audioEngineStatus = "Starting Sidecar Audio...";
                        sc.setMuted(muted);
                        if (speedModified) sc.setSpeed(currentSpeed);
                        if (prepared && isPlaying()) {
                            sc.start();
                        }
                    }
                } else if (probe.firstDecodableIdx < 0 && callback != null) {
                    String label = (probe.unsupportedCodecLabel != null && !probe.unsupportedCodecLabel.isEmpty())
                            ? probe.unsupportedCodecLabel : "Dolby/DTS";
                    audioEngineStatus = "Unsupported codec (" + label + ")";
                    callback.onUnsupportedAudioCodec(label);
                }
            });
        });
    }

    public List<TrackItem> getAudioTracks() {
        if (usingSidecarAudio && sidecarAudio != null) {
            List<SidecarAudioEngine.AudioTrackMeta> list = sidecarAudio.getTracks();
            List<TrackItem> out = new ArrayList<>(list.size());
            for (int i = 0; i < list.size(); i++) {
                out.add(new TrackItem(SIDECAR_AUDIO_INDEX_BASE + i,
                        MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO, list.get(i).displayLabel));
            }
            return out;
        }
        return getTracksByType(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO);
    }

    public List<TrackItem> getSubtitleTracks() {
        List<TrackItem> out = new ArrayList<>();
        out.addAll(getTracksByType(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_SUBTITLE));
        out.addAll(getTracksByType(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT));
        return out;
    }

    private List<TrackItem> getTracksByType(int targetType) {
        List<TrackItem> out = new ArrayList<>();
        if (player == null || !prepared) return out;
        try {
            MediaPlayer.TrackInfo[] infos = player.getTrackInfo();
            if (infos == null) return out;
            int num = 1;
            for (int i = 0; i < infos.length; i++) {
                if (infos[i] != null && infos[i].getTrackType() == targetType) {
                    String lang = infos[i].getLanguage();
                    String langLabel = (lang != null && !lang.isEmpty() && !"und".equalsIgnoreCase(lang))
                            ? new Locale(lang).getDisplayLanguage(Locale.ENGLISH)
                            : ("Track " + num);
                    String codecTag = "";
                    if (targetType == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) {
                        String mime = extractTrackMime(infos[i]);
                        String shortCodec = friendlyAudioCodec(mime);
                        if (!shortCodec.isEmpty()) codecTag = " \u00B7 " + shortCodec;
                    }
                    String prefix = (targetType == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) ? "Audio " : "Subtitle ";
                    out.add(new TrackItem(i, targetType, prefix + num + " \u00B7 " + langLabel + codecTag));
                    num++;
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private void ensurePlayableAudioTrack(MediaPlayer mp) {
        if (mp == null) return;
        try {
            MediaPlayer.TrackInfo[] infos = mp.getTrackInfo();
            if (infos == null || infos.length == 0) return;

            int selected = -1;
            try { selected = mp.getSelectedTrack(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO); } catch (Throwable ignored) {}

            int firstPlayable = -1;
            int audioTrackCount = 0;
            String unsupportedCodec = null;
            boolean selectedIsPlayable = false;

            for (int i = 0; i < infos.length; i++) {
                if (infos[i] == null || infos[i].getTrackType() != MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) continue;
                audioTrackCount++;
                String mime = extractTrackMime(infos[i]);
                boolean playable = isAudioMimeSupported(mime);
                if (playable && firstPlayable < 0) firstPlayable = i;
                if (i == selected) selectedIsPlayable = playable;
                if (!playable && unsupportedCodec == null) {
                    unsupportedCodec = friendlyAudioCodec(mime);
                }
            }

            if (audioTrackCount == 0) return;
            if (!selectedIsPlayable && firstPlayable >= 0) {
                try { mp.selectTrack(firstPlayable); } catch (Throwable ignored) {}
            } else if (!selectedIsPlayable && firstPlayable < 0 && callback != null) {
                final String label = (unsupportedCodec != null && !unsupportedCodec.isEmpty()) ? unsupportedCodec : "Dolby/DTS";
                mainHandler.post(() -> {
                    if (!released && callback != null) callback.onUnsupportedAudioCodec(label);
                });
            }
        } catch (Throwable ignored) {}
    }

    private static String extractTrackMime(MediaPlayer.TrackInfo info) {
        if (info == null) return "";
        try {
            MediaFormat fmt = info.getFormat();
            if (fmt != null) {
                String mime = fmt.getString(MediaFormat.KEY_MIME);
                if (mime != null) return mime.toLowerCase(Locale.US);
            }
        } catch (Throwable ignored) {}
        return "";
    }

    private static boolean isAudioMimeSupported(String mime) {
        if (mime == null || mime.isEmpty()) return true;
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (info.isEncoder()) continue;
                for (String t : info.getSupportedTypes()) {
                    if (t.equalsIgnoreCase(mime)) return true;
                }
            }
            return false;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static String friendlyAudioCodec(String mime) {
        if (mime == null || mime.isEmpty()) return "";
        if (mime.contains("eac3") || mime.contains("ec-3")) return "E-AC3";
        if (mime.contains("ac3") || mime.contains("ac-3")) return "AC3";
        if (mime.contains("dts")) return "DTS";
        if (mime.contains("true-hd") || mime.contains("truehd")) return "TrueHD";
        if (mime.contains("mp4a") || mime.contains("aac")) return "AAC";
        if (mime.contains("opus")) return "Opus";
        if (mime.contains("vorbis")) return "Vorbis";
        if (mime.contains("flac")) return "FLAC";
        if (mime.contains("mpeg")) return "MP3";
        return "";
    }

    public int getSelectedTrack(int trackType) {
        if (trackType == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO
                && usingSidecarAudio && sidecarAudio != null) {
            return SIDECAR_AUDIO_INDEX_BASE + sidecarAudio.getActiveTrackListIndex();
        }
        if (player == null || !prepared) return -1;
        try { return player.getSelectedTrack(trackType); } catch (Throwable ignored) { return -1; }
    }

    public boolean selectTrack(int index) {
        if (index >= SIDECAR_AUDIO_INDEX_BASE && usingSidecarAudio && sidecarAudio != null) {
            return sidecarAudio.selectTrackByListIndex(index - SIDECAR_AUDIO_INDEX_BASE);
        }
        if (player == null || !prepared || index < 0) return false;
        try { player.selectTrack(index); return true; } catch (Throwable ignored) { return false; }
    }

    public void deselectTrack(int index) {
        if (player == null || !prepared || index < 0) return;
        try { player.deselectTrack(index); } catch (Throwable ignored) {}
    }

    public boolean addExternalSrt(String srtPath) {
        if (player == null || !prepared || srtPath == null) return false;
        try {
            player.addTimedTextSource(srtPath, MediaPlayer.MEDIA_MIMETYPE_TEXT_SUBRIP);
            MediaPlayer.TrackInfo[] infos = player.getTrackInfo();
            if (infos != null) {
                for (int i = infos.length - 1; i >= 0; i--) {
                    if (infos[i] != null && infos[i].getTrackType() == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT) {
                        player.selectTrack(i);
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static void loadAudioArtworkAsync(final String filePath, final ArtworkCallback cb) {
        if (cb == null) return;
        IO.execute(() -> {
            Bitmap bmp = null;
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            try {
                mmr.setDataSource(filePath);
                byte[] art = mmr.getEmbeddedPicture();
                if (art != null && art.length > 0) {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(art, 0, art.length, opts);
                    int sample = 1;
                    while (opts.outWidth / sample > 512 || opts.outHeight / sample > 512) {
                        sample *= 2;
                    }
                    opts.inJustDecodeBounds = false;
                    opts.inSampleSize = sample;
                    bmp = BitmapFactory.decodeByteArray(art, 0, art.length, opts);
                }
            } catch (Throwable ignored) {
            } finally {
                try { mmr.release(); } catch (Throwable ignored) {}
            }
            final Bitmap finalBmp = bmp;
            new Handler(Looper.getMainLooper()).post(() -> cb.onArtworkReady(finalBmp));
        });
    }

    public static void loadAudioLabelAsync(final String filePath, final String fallback, final LabelCallback cb) {
        if (cb == null) return;
        IO.execute(() -> {
            String result = fallback;
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            try {
                mmr.setDataSource(filePath);
                String title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
                String artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
                if (title != null && !title.trim().isEmpty()) {
                    result = (artist != null && !artist.trim().isEmpty())
                            ? (title.trim() + " \u00B7 " + artist.trim())
                            : title.trim();
                }
            } catch (Throwable ignored) {
            } finally {
                try { mmr.release(); } catch (Throwable ignored) {}
            }
            final String finalLabel = result;
            new Handler(Looper.getMainLooper()).post(() -> cb.onLabelReady(finalLabel));
        });
    }
}
