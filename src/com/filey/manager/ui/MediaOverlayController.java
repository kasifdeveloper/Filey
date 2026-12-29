package com.filey.manager.ui;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Insets;
import android.graphics.Outline;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Rational;
import android.view.GestureDetector;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.SeekBar;
import com.filey.manager.ui.view.WavySeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.engine.FileOps;
import com.filey.manager.engine.NativeMediaEngine;
import com.filey.manager.model.FileItem;
import com.filey.manager.provider.FileyContentProvider;
import com.filey.manager.service.AudioPlaybackService;
import com.filey.manager.ui.view.AspectRatioSurfaceView;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.FormatUtils;
import com.filey.manager.util.MediaPlayerSession;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;

/**
 * In-window Flagship Cinema Video & Audio Player Overlay (v4.5 Phase 2).
 * Features:
 * - Zero-stutter NativeMediaEngine + AspectRatioSurfaceView (Fit / Fill)
 * - Playlist Next/Prev navigation + auto-advance for Audio
 * - Left-half Brightness & Right-half Volume vertical swipe gestures + double-tap +/-10s seek
 * - Auto-save & resume playback position
 * - Real embedded Audio album art + Background Audio Foreground Service with Media Notification
 * - Audio/Subtitle track switcher + external .srt overlay
 * - Picture-in-Picture (PiP) mode + full 3-dot action menu
 */
public class MediaOverlayController implements AudioPlaybackService.PlaybackBridge {

    public interface MiniPlayerListener {
        void onMiniPlayerStateChanged(boolean active, String title, String subtitle, Bitmap artwork,
                                      boolean playing, boolean hasNext, int posMs, int durMs);
    }

    public static final String EXTRA_PATH = "extra_path";
    public static final String EXTRA_IS_AUDIO = "extra_is_audio";

    private static final float[] SPEEDS = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
    private static final long AUTO_HIDE_DELAY_MS = 3000L;

    private final Activity activity;
    private final View rootView;
    private final Runnable onClose;
    private Runnable onDataMutated;
    private MiniPlayerListener miniPlayerListener;
    private boolean minimized = false;

    private final AspectRatioSurfaceView videoSurface;
    private final View videoStage;
    private View videoShutter;
    private final View chromeRoot, topBar, centerControls, bottomBar;
    private final PathInterpolator chromeEase = new PathInterpolator(0.2f, 0f, 0f, 1f);
    private View btnUnlock;
    private final View btnPrev;
    private final View btnNext;
    private final View btnPip;
    private final View btnTracks;
    private final SeekBar seekBar;
    private final TextView tvPos;
    private final TextView tvDur;
    private final View btnFit;
    private final TextView btnSpeed;
    private TextView tvSeekToast;
    private final TextView tvSubtitle;
    private final ImageView btnPlay;
    private final ImageView ivMute;
    private final View audioBackdrop;
    private final View artPanel;
    private final View artBox;
    private final ImageView ivAudioArt;
    private final TextView tvAudioName;
    private final TextView tvAudioMeta;
    private final View audioTransportRow;
    private final View btnAudioPrev;
    private final View btnAudioNext;
    private final ImageView btnAudioPlay;

    private final AudioManager audioManager;
    private final int touchSlop;

    private NativeMediaEngine engine;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean userSeeking = false;
    private boolean showing = false;
    private boolean isAudioMode = false;
    private boolean chromeVisible = true;
    private boolean locked = false;
    private boolean inPipMode = false;
    private boolean resumeApplied = false;
    private int speedIdx = 2;

    private String currentPath;
    private String currentAudioLabel = "Audio";
    private String currentAudioTitle = "Audio";
    private String currentAudioArtist = "";
    private Bitmap currentAudioArt = null;
    private ArrayList<String> playlist = new ArrayList<>();
    private int playlistIndex = 0;

    // Vertical swipe gesture state (brightness / volume)
    private static final int DRAG_NONE = 0;
    private static final int DRAG_BRIGHTNESS = 1;
    private static final int DRAG_VOLUME = 2;
    private int dragMode = DRAG_NONE;
    private float dragStartX = 0f;
    private float dragStartY = 0f;
    private float startBrightness = 0.5f;
    private float startVolumeNorm = 0.5f;
    private int lastAppliedVolume = -1;
    private int maxVolume = 15;

    private final Runnable autoHideChrome = () -> {
        if (showing && !isAudioMode && chromeVisible && !userSeeking && !locked && !inPipMode
                && engine != null && engine.isPlaying()) {
            setChromeVisible(false, true);
        }
    };

    private final Runnable autoHideUnlock = () -> {
        if (locked && btnUnlock != null && btnUnlock.getVisibility() == View.VISIBLE) {
            btnUnlock.animate().cancel();
            btnUnlock.animate().alpha(0f).setDuration(240L).withEndAction(() -> {
                if (btnUnlock != null) btnUnlock.setVisibility(View.GONE);
            }).start();
        }
    };

    private final Runnable fallbackRevealShutter = () -> {
        if (videoShutter != null) videoShutter.setVisibility(View.GONE);
    };

    private final Runnable hideSeekToast = () -> {
        if (tvSeekToast != null) {
            tvSeekToast.animate().alpha(0f).setDuration(180L).withEndAction(() -> {
                if (tvSeekToast != null) tvSeekToast.setVisibility(View.GONE);
            }).start();
        }
    };

    private final Runnable hideGestureHudRunnable = this::dismissGestureHud;

    private void dismissGestureHud() {
        MediaPlayerUiHelper.hideGestureHud(activity, rootView);
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!showing && !minimized) return;
            if (engine != null) {
                int pos = engine.getCurrentPosition();
                int dur = engine.getDuration();
                if (showing && !userSeeking) {
                    if (dur > 0 && seekBar.getMax() != dur) {
                        seekBar.setMax(dur);
                        tvDur.setText(formatMs(dur));
                    }
                    seekBar.setProgress(pos);
                    tvPos.setText(formatMs(pos));
                } else if (minimized && isAudioMode) {
                    notifyMiniPlayer();
                }
            }
            handler.postDelayed(this, minimized ? 500L : 200L);
        }
    };

    public MediaOverlayController(Activity activity, ViewGroup parent, Runnable onClose) {
        this.activity = activity;
        this.onClose = onClose;
        this.audioManager = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
        this.touchSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
        this.rootView = LayoutInflater.from(activity).inflate(R.layout.activity_media_player, parent, false);

        this.videoSurface = rootView.findViewById(R.id.video_surface);
        this.videoStage = rootView.findViewById(R.id.video_touch_stage);
        this.videoShutter = rootView.findViewById(R.id.video_shutter);
        this.chromeRoot = rootView.findViewById(R.id.media_chrome_root);
        this.topBar = rootView.findViewById(R.id.media_top_bar);
        this.centerControls = rootView.findViewById(R.id.media_center_controls);
        this.bottomBar = rootView.findViewById(R.id.media_bottom_bar);
        setupStableChromeInsets();
        this.btnUnlock = rootView.findViewById(R.id.btn_media_unlock);
        this.btnPrev = rootView.findViewById(R.id.btn_media_prev);
        this.btnNext = rootView.findViewById(R.id.btn_media_next);
        this.btnPip = rootView.findViewById(R.id.btn_media_pip);
        this.btnTracks = rootView.findViewById(R.id.btn_media_tracks);
        this.seekBar = rootView.findViewById(R.id.sb_media_seek);
        this.tvPos = rootView.findViewById(R.id.tv_media_pos);
        this.tvDur = rootView.findViewById(R.id.tv_media_dur);
        this.btnFit = rootView.findViewById(R.id.btn_media_fit);
        this.btnSpeed = rootView.findViewById(R.id.btn_media_speed);
        this.tvSeekToast = rootView.findViewById(R.id.tv_media_seek_toast);
        this.tvSubtitle = rootView.findViewById(R.id.tv_media_subtitle);
        this.btnPlay = rootView.findViewById(R.id.btn_media_play);
        this.ivMute = rootView.findViewById(R.id.iv_media_mute);
        this.audioBackdrop = rootView.findViewById(R.id.audio_backdrop);
        this.artPanel = rootView.findViewById(R.id.audio_art_panel);
        this.artBox = rootView.findViewById(R.id.audio_art_box);
        this.ivAudioArt = rootView.findViewById(R.id.iv_audio_art);
        this.tvAudioName = rootView.findViewById(R.id.tv_audio_name);
        this.tvAudioMeta = rootView.findViewById(R.id.tv_audio_meta);
        this.audioTransportRow = rootView.findViewById(R.id.audio_transport_row);
        this.btnAudioPrev = rootView.findViewById(R.id.btn_audio_prev);
        this.btnAudioNext = rootView.findViewById(R.id.btn_audio_next);
        this.btnAudioPlay = rootView.findViewById(R.id.btn_audio_play);

        if (artBox != null) {
            final int artRadius = ThemeHelper.dp(activity, 56f);
            artBox.setClipToOutline(true);
            artBox.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline outline) {
                    outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), artRadius);
                }
            });
        }

        int accent = AccentPalette.getAccentColor(activity);
        seekBar.setProgressTintList(ColorStateList.valueOf(accent));
        seekBar.setThumbTintList(ColorStateList.valueOf(accent));
        AccentPalette.applyToTree(rootView);

        View btnBack = rootView.findViewById(R.id.btn_media_back);
        View btnShare = rootView.findViewById(R.id.btn_media_share);
        View btnMore = rootView.findViewById(R.id.btn_media_more);
        View btnPlayWrap = rootView.findViewById(R.id.btn_media_play_wrap);
        View btnRew = rootView.findViewById(R.id.btn_media_rew);
        View btnFwd = rootView.findViewById(R.id.btn_media_fwd);
        View btnMute = rootView.findViewById(R.id.btn_media_mute);
        View btnLock = rootView.findViewById(R.id.btn_media_lock);
        View btnRotate = rootView.findViewById(R.id.btn_media_rotate);

        if (btnPlayWrap.getBackground() != null) btnPlayWrap.getBackground().mutate().setTint(accent);
        View btnAudioPlayWrap = rootView.findViewById(R.id.btn_audio_play_wrap);
        View btnAudioRew = rootView.findViewById(R.id.btn_audio_rew);
        View btnAudioFwd = rootView.findViewById(R.id.btn_audio_fwd);
        if (btnAudioPlayWrap != null && btnAudioPlayWrap.getBackground() != null) {
            btnAudioPlayWrap.getBackground().mutate().setTint(accent);
        }
        ThemeHelper.applyPressScale(btnAudioPrev);
        ThemeHelper.applyPressScale(btnAudioNext);
        ThemeHelper.applyPressScale(btnAudioPlayWrap);
        ThemeHelper.applyPressScale(btnAudioRew);
        ThemeHelper.applyPressScale(btnAudioFwd);
        if (btnAudioPrev != null) btnAudioPrev.setOnClickListener(v -> {
            switchTrack(-1);
            scheduleAutoHide();
        });
        if (btnAudioNext != null) btnAudioNext.setOnClickListener(v -> {
            switchTrack(1);
            scheduleAutoHide();
        });
        if (btnAudioPlayWrap != null) btnAudioPlayWrap.setOnClickListener(v -> {
            if (engine != null) engine.togglePlayPause();
            scheduleAutoHide();
        });
        if (btnAudioRew != null) btnAudioRew.setOnClickListener(v -> {
            seekBy(-10_000);
            showHudPill("-10s");
            scheduleAutoHide();
        });
        if (btnAudioFwd != null) btnAudioFwd.setOnClickListener(v -> {
            seekBy(10_000);
            showHudPill("+10s");
            scheduleAutoHide();
        });
        ThemeHelper.applyPressScale(btnBack);
        ThemeHelper.applyPressScale(btnPip);
        ThemeHelper.applyPressScale(btnShare);
        ThemeHelper.applyPressScale(btnMore);
        ThemeHelper.applyPressScale(btnPrev);
        ThemeHelper.applyPressScale(btnNext);
        ThemeHelper.applyPressScale(btnPlayWrap);
        ThemeHelper.applyPressScale(btnRew);
        ThemeHelper.applyPressScale(btnFwd);
        ThemeHelper.applyPressScale(btnFit);
        ThemeHelper.applyPressScale(btnSpeed);
        ThemeHelper.applyPressScale(btnTracks);
        ThemeHelper.applyPressScale(btnMute);
        ThemeHelper.applyPressScale(btnLock);
        ThemeHelper.applyPressScale(btnRotate);
        ThemeHelper.applyPressScale(btnUnlock);

        btnBack.setOnClickListener(v -> handleBack());
        btnPip.setOnClickListener(v -> enterPipMode());
        btnShare.setOnClickListener(v -> shareCurrent());
        btnMore.setOnClickListener(v -> showMoreMenu());
        btnPrev.setOnClickListener(v -> switchTrack(-1));
        btnNext.setOnClickListener(v -> switchTrack(1));

        btnPlayWrap.setOnClickListener(v -> {
            if (engine != null) engine.togglePlayPause();
            scheduleAutoHide();
        });

        btnRew.setOnClickListener(v -> {
            seekBy(-10_000);
            showHudPill("-10s");
            scheduleAutoHide();
        });

        btnFwd.setOnClickListener(v -> {
            seekBy(10_000);
            showHudPill("+10s");
            scheduleAutoHide();
        });

        btnFit.setOnClickListener(v -> {
            boolean nextFill = !videoSurface.isFillMode();
            videoSurface.setFillMode(nextFill);
            showHudPill(nextFill ? "Fill Screen" : "Fit Screen");
            scheduleAutoHide();
        });

        btnSpeed.setOnClickListener(v -> {
            speedIdx = (speedIdx + 1) % SPEEDS.length;
            float spd = SPEEDS[speedIdx];
            if (engine != null) engine.setSpeed(spd);
            int spdInk = !ThemeHelper.isNightActive(activity) ? activity.getColor(R.color.text_primary) : activity.getColor(R.color.fy_theater_ink);
            ThemeHelper.setCenteredIconText(btnSpeed, R.drawable.ic_mp_speed, spdInk, formatSpeed(spd), 12, 2);
            scheduleAutoHide();
        });

        btnTracks.setOnClickListener(v -> {
            if (engine != null) {
                MediaTracksSheetHelper.show(activity, engine, currentPath, () -> {
                    if (tvSubtitle != null) {
                        tvSubtitle.setText("");
                        tvSubtitle.setVisibility(View.GONE);
                    }
                });
            }
            scheduleAutoHide();
        });

        btnMute.setOnClickListener(v -> {
            if (engine == null) return;
            boolean nextMuted = !engine.isMuted();
            engine.setMuted(nextMuted);
            ivMute.setImageResource(nextMuted ? R.drawable.ic_mp_volume_off : R.drawable.ic_mp_volume_on);
            showHudPill(nextMuted ? "Muted" : "Sound On");
            scheduleAutoHide();
        });

        btnLock.setOnClickListener(v -> {
            locked = true;
            setChromeVisible(false, true);
            btnUnlock.setVisibility(View.VISIBLE);
            btnUnlock.setAlpha(0f);
            btnUnlock.animate().alpha(1f).setDuration(220L).start();
            handler.removeCallbacks(autoHideUnlock);
            handler.postDelayed(autoHideUnlock, 2400L);
        });

        btnUnlock.setOnClickListener(v -> {
            locked = false;
            btnUnlock.setVisibility(View.GONE);
            setChromeVisible(true, true);
            scheduleAutoHide();
        });

        btnRotate.setOnClickListener(v -> {
            int orient = activity.getResources().getConfiguration().orientation;
            if (orient == Configuration.ORIENTATION_LANDSCAPE) {
                activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
            } else {
                activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            }
            scheduleAutoHide();
        });

        // Combined tap + double-tap ±10s + left-brightness / right-volume vertical swipe
        final GestureDetector gestureDetector = new GestureDetector(activity,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onDown(MotionEvent e) { return true; }

                    @Override
                    public boolean onSingleTapConfirmed(MotionEvent e) {
                        if (isAudioMode || inPipMode) return true;
                        if (locked) {
                            btnUnlock.setVisibility(View.VISIBLE);
                            btnUnlock.animate().alpha(1f).setDuration(200L).start();
                            handler.removeCallbacks(autoHideUnlock);
                            handler.postDelayed(autoHideUnlock, 2400L);
                            return true;
                        }
                        setChromeVisible(!chromeVisible, true);
                        if (chromeVisible) scheduleAutoHide();
                        return true;
                    }

                    @Override
                    public boolean onDoubleTap(MotionEvent e) {
                        if (isAudioMode || locked || inPipMode) return true;
                        int w = videoStage.getWidth();
                        if (w > 0 && e.getX() < w * 0.45f) {
                            seekBy(-10_000);
                            showHudPill("-10s");
                        } else if (w > 0 && e.getX() > w * 0.55f) {
                            seekBy(10_000);
                            showHudPill("+10s");
                        } else if (engine != null) {
                            engine.togglePlayPause();
                        }
                        return true;
                    }
                });

        videoStage.setOnTouchListener((v, ev) -> {
            gestureDetector.onTouchEvent(ev);
            if (isAudioMode || locked || inPipMode) return true;

            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                dragMode = DRAG_NONE;
                dragStartX = ev.getRawX();
                dragStartY = ev.getRawY();
                WindowManager.LayoutParams lp = activity.getWindow().getAttributes();
                if (lp.screenBrightness >= 0f) {
                    startBrightness = lp.screenBrightness;
                } else {
                    try {
                        int sysB = android.provider.Settings.System.getInt(
                                activity.getContentResolver(),
                                android.provider.Settings.System.SCREEN_BRIGHTNESS, 128);
                        startBrightness = Math.max(0.02f, Math.min(1f, sysB / 255f));
                    } catch (Throwable ignored) {
                        startBrightness = 0.5f;
                    }
                }
                if (audioManager != null) {
                    maxVolume = Math.max(1, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                    int curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
                    startVolumeNorm = Math.max(0f, Math.min(1f, curVol / (float) maxVolume));
                    lastAppliedVolume = curVol;
                }
            } else if (action == MotionEvent.ACTION_MOVE) {
                float dx = ev.getRawX() - dragStartX;
                float dy = dragStartY - ev.getRawY(); // up = positive (rawY immune to system bar shifts)
                if (dragMode == DRAG_NONE && Math.abs(dy) > touchSlop * 1.4f && Math.abs(dy) > Math.abs(dx) * 1.25f) {
                    int w = Math.max(1, activity.getResources().getDisplayMetrics().widthPixels);
                    dragMode = (dragStartX < w * 0.5f) ? DRAG_BRIGHTNESS : DRAG_VOLUME;
                    // Re-anchor dragStartY so the gesture begins at 0% delta with zero jump
                    dragStartY = ev.getRawY();
                    dy = 0f;
                    handler.removeCallbacks(autoHideChrome);
                    handler.removeCallbacks(hideGestureHudRunnable);
                }
                if (dragMode == DRAG_BRIGHTNESS) {
                    float h = Math.max(240f, videoStage.getHeight() * 0.62f);
                    float nextB = Math.max(0.01f, Math.min(1.0f, startBrightness + (dy / h)));
                    WindowManager.LayoutParams lp = activity.getWindow().getAttributes();
                    lp.screenBrightness = nextB;
                    activity.getWindow().setAttributes(lp);
                    showPremiumGestureHud(true, Math.round(nextB * 100f));
                } else if (dragMode == DRAG_VOLUME && audioManager != null) {
                    float h = Math.max(240f, videoStage.getHeight() * 0.62f);
                    float nextNorm = Math.max(0f, Math.min(1f, startVolumeNorm + (dy / h)));
                    int targetStep = Math.max(0, Math.min(maxVolume, Math.round(nextNorm * maxVolume)));
                    if (targetStep != lastAppliedVolume) {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0);
                        lastAppliedVolume = targetStep;
                    }
                    showPremiumGestureHud(false, Math.round(nextNorm * 100f));
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (dragMode != DRAG_NONE) {
                    dragMode = DRAG_NONE;
                    handler.removeCallbacks(hideGestureHudRunnable);
                    handler.postDelayed(hideGestureHudRunnable, 750L);
                    scheduleAutoHide();
                }
            }
            return true;
        });

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) tvPos.setText(formatMs(p));
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {
                userSeeking = true;
                handler.removeCallbacks(autoHideChrome);
            }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                userSeeking = false;
                if (engine != null) engine.seekTo(sb.getProgress());
                scheduleAutoHide();
            }
        });
    }

    public View getView() { return rootView; }
    public boolean isShowing() { return showing; }
    public boolean isMinimized() { return minimized; }
    public boolean isAudioPlaying() { return (showing || minimized) && isAudioMode && engine != null && engine.isPlaying(); }
    public void setOnDataMutated(Runnable r) { this.onDataMutated = r; }
    public void setMiniPlayerListener(MiniPlayerListener l) { this.miniPlayerListener = l; }

    public void handleBack() {
        if (isAudioMode && engine != null && (engine.isPlaying() || engine.getCurrentPosition() > 0)) {
            minimize();
        } else {
            close();
        }
    }

    public void minimize() {
        if (!showing || !isAudioMode) {
            close();
            return;
        }
        showing = false;
        minimized = true;
        handler.removeCallbacks(autoHideChrome);
        handler.removeCallbacks(autoHideUnlock);
        handler.removeCallbacks(hideSeekToast);
        handler.removeCallbacks(hideGestureHudRunnable);
        MediaPlayerUiHelper.hideGestureHud(activity, rootView);
        restoreHostSystemBars();
        if (onClose != null) onClose.run();
        notifyMiniPlayer();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    public void expandFromMiniPlayer() {
        if (!minimized) return;
        minimized = false;
        showing = true;
        if (miniPlayerListener != null) {
            miniPlayerListener.onMiniPlayerStateChanged(false, currentAudioTitle, "", currentAudioArt,
                    engine != null && engine.isPlaying(), playlistIndex < playlist.size() - 1, 0, 0);
        }
        if (engine != null) {
            updatePlayPauseIcons(engine.isPlaying());
        }
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    public void togglePlayPauseFromMini() {
        if (minimized && engine != null) engine.togglePlayPause();
    }

    public void nextTrackFromMini() {
        if (minimized) switchTrack(1);
    }

    public void stopFromMiniPlayer() {
        close();
    }

    private void notifyMiniPlayer() {
        if (miniPlayerListener == null) return;
        boolean active = minimized && isAudioMode && engine != null;
        boolean playing = active && engine.isPlaying();
        boolean hasNext = playlist != null && playlistIndex < playlist.size() - 1;
        int pos = active ? engine.getCurrentPosition() : 0;
        int dur = active ? engine.getDuration() : 0;
        String sub;
        if (dur > 0) {
            String timeStr = formatMs(pos) + " / " + formatMs(dur);
            sub = (currentAudioArtist != null && !currentAudioArtist.isEmpty())
                    ? (currentAudioArtist + " · " + timeStr)
                    : timeStr;
        } else {
            sub = (currentAudioArtist != null && !currentAudioArtist.isEmpty())
                    ? currentAudioArtist
                    : (playing ? "Playing" : "Paused");
        }
        miniPlayerListener.onMiniPlayerStateChanged(
                active, currentAudioTitle, sub, currentAudioArt, playing, hasNext, pos, dur);
    }

    public void show(String path, boolean isAudio) {
        this.minimized = false;
        this.showing = true;
        if (miniPlayerListener != null) {
            miniPlayerListener.onMiniPlayerStateChanged(false, null, null, null, false, false, 0, 0);
        }
        this.playlist = MediaPlayerSession.getPlaylistFor(path, isAudio);
        this.playlistIndex = MediaPlayerSession.getIndexFor(playlist, path);
        openMediaAtIndex(playlistIndex, isAudio);
    }

    private void openMediaAtIndex(int idx, boolean isAudio) {
        if (playlist == null || playlist.isEmpty()) return;
        if (idx < 0 || idx >= playlist.size()) return;

        // Save resume position of previous item before switching
        saveCurrentResumePosition();

        this.playlistIndex = idx;
        MediaPlayerSession.set(playlist, idx, isAudio);
        final String path = playlist.get(idx);
        this.currentPath = path;
        this.isAudioMode = isAudio;
        if (!minimized) this.showing = true;
        this.locked = false;
        this.resumeApplied = false;
        this.speedIdx = 2;
        this.currentAudioArt = null;

        File f = new File(path);
        this.currentAudioLabel = f.getName();

        btnUnlock.setVisibility(View.GONE);
        if (tvSubtitle != null) {
            tvSubtitle.setText("");
            tvSubtitle.setVisibility(View.GONE);
        }
        setChromeVisible(true, false);
        int spdInk0 = !ThemeHelper.isNightActive(activity) ? activity.getColor(R.color.text_primary) : activity.getColor(R.color.fy_theater_ink);
        ThemeHelper.setCenteredIconText(btnSpeed, R.drawable.ic_mp_speed, spdInk0, "1x", 12, 2);
        // Fit icon stays crisp
        videoSurface.setFillMode(false);
        ivMute.setImageResource(R.drawable.ic_mp_volume_on);

        boolean hasPlaylist = playlist.size() > 1;
        btnPrev.setVisibility(hasPlaylist ? View.VISIBLE : View.GONE);
        btnNext.setVisibility(hasPlaylist ? View.VISIBLE : View.GONE);
        btnPrev.setAlpha(playlistIndex > 0 ? 1f : 0.35f);
        btnNext.setAlpha(playlistIndex < playlist.size() - 1 ? 1f : 0.35f);
        if (btnAudioPrev != null) {
            btnAudioPrev.setVisibility(hasPlaylist ? View.VISIBLE : View.GONE);
            btnAudioPrev.setAlpha(playlistIndex > 0 ? 1f : 0.35f);
        }
        if (btnAudioNext != null) {
            btnAudioNext.setVisibility(hasPlaylist ? View.VISIBLE : View.GONE);
            btnAudioNext.setAlpha(playlistIndex < playlist.size() - 1 ? 1f : 0.35f);
        }

        int accent = AccentPalette.getAccentColor(activity);
        if (isAudio) {
            videoSurface.setVisibility(View.GONE);
            handler.removeCallbacks(fallbackRevealShutter);
            if (videoShutter != null) videoShutter.setVisibility(View.GONE);
            if (centerControls != null) centerControls.setVisibility(View.GONE);
            if (audioBackdrop != null) audioBackdrop.setVisibility(View.VISIBLE);
            if (audioTransportRow != null) audioTransportRow.setVisibility(View.VISIBLE);
            if (topBar != null) topBar.setBackground(null);
            if (bottomBar != null) bottomBar.setBackground(null);
            artPanel.setVisibility(View.VISIBLE);
            btnFit.setVisibility(View.GONE);
            btnPip.setVisibility(View.GONE);
            btnTracks.setVisibility(View.GONE);
            rootView.findViewById(R.id.btn_media_lock).setVisibility(View.GONE);
            rootView.findViewById(R.id.btn_media_rotate).setVisibility(View.GONE);

            resetAudioArtIcon(accent);
            String cleanBase = stripAudioExt(f.getName());
            currentAudioTitle = cleanBase;
            currentAudioArtist = "";
            tvAudioName.setText(cleanBase);
            String extMeta = buildAudioFileMeta(f);
            if (tvAudioMeta != null) {
                tvAudioMeta.setText(extMeta);
                tvAudioMeta.setVisibility(extMeta.isEmpty() ? View.GONE : View.VISIBLE);
            }
            AudioPlaybackService.attachBridge(this);

            final String reqPath = path;
            final String fileMeta = extMeta;
            NativeMediaEngine.loadAudioLabelAsync(path, f.getName(), label -> {
                if ((showing || minimized) && reqPath.equals(currentPath)) {
                    currentAudioLabel = label;
                    applyAudioLabelText(label, fileMeta);
                    updateAudioNotification(engine != null && engine.isPlaying());
                    if (minimized) notifyMiniPlayer();
                }
            });
            NativeMediaEngine.loadAudioArtworkAsync(path, bmp -> {
                if ((showing || minimized) && reqPath.equals(currentPath) && bmp != null && !bmp.isRecycled()) {
                    currentAudioArt = bmp;
                    applyAudioArtworkBitmap(bmp);
                    updateAudioNotification(engine != null && engine.isPlaying());
                    if (minimized) notifyMiniPlayer();
                }
            });
        } else {
            AudioPlaybackService.detachBridge(this);
            AudioPlaybackService.stop(activity);
            if (audioBackdrop != null) audioBackdrop.setVisibility(View.GONE);
            if (audioTransportRow != null) audioTransportRow.setVisibility(View.GONE);
            if (centerControls != null) centerControls.setVisibility(View.VISIBLE);
            if (topBar != null) topBar.setBackgroundResource(R.drawable.bg_media_top_scrim);
            if (bottomBar != null) bottomBar.setBackgroundResource(R.drawable.bg_media_bottom_scrim);
            artPanel.setVisibility(View.GONE);
            handler.removeCallbacks(fallbackRevealShutter);
            if (videoShutter != null) videoShutter.setVisibility(View.VISIBLE);
            videoSurface.setVisibility(View.VISIBLE);
            btnFit.setVisibility(View.VISIBLE);
            btnPip.setVisibility(Build.VERSION.SDK_INT >= 26 ? View.VISIBLE : View.GONE);
            btnTracks.setVisibility(View.VISIBLE);
            rootView.findViewById(R.id.btn_media_lock).setVisibility(View.VISIBLE);
            rootView.findViewById(R.id.btn_media_rotate).setVisibility(View.VISIBLE);
        }

        MediaPlayerUiHelper.applyMediaModeUi(activity, rootView, isAudio, currentPath, playlist, playlistIndex,
                () -> switchTrack(1),
                () -> { if (currentPath != null) FileOps.shareFiles(activity, Collections.singletonList(currentPath)); },
                pickIdx -> openMediaAtIndex(pickIdx, isAudio));
        tvPos.setText("00:00");
        tvDur.setText("00:00");
        seekBar.setProgress(0);
        updatePlayPauseIcons(true);

        if (engine != null) {
            engine.release();
            engine = null;
        }
        engine = new NativeMediaEngine(activity, new NativeMediaEngine.Callback() {
            @Override
            public void onPrepared(int durationMs, int videoW, int videoH) {
                if (!showing && !minimized) return;
                if (!isAudioMode && videoW > 0 && videoH > 0) videoSurface.setVideoSize(videoW, videoH);
                if (!showing) return;
                if (durationMs > 0) {
                    seekBar.setMax(durationMs);
                    tvDur.setText(formatMs(durationMs));
                }
                if (!resumeApplied) {
                    resumeApplied = true;
                    int saved = MediaPlayerSession.getResumePosition(activity, currentPath, durationMs);
                    if (saved > 0 && engine != null) {
                        engine.seekTo(saved);
                        seekBar.setProgress(saved);
                        tvPos.setText(formatMs(saved));
                        showHudPill("Resumed " + formatMs(saved));
                    }
                }
                updatePlayPauseIcons(true);
                if (isAudioMode) {
                    updateAudioNotification(true);
                    if (minimized) notifyMiniPlayer();
                } else {
                    handler.removeCallbacks(fallbackRevealShutter);
                    handler.postDelayed(fallbackRevealShutter, 280L);
                    forceScheduleAutoHideOnStart();
                }
            }

            @Override
            public void onFirstVideoFrameRendered() {
                if (!showing || isAudioMode) return;
                handler.removeCallbacks(fallbackRevealShutter);
                if (videoSurface != null) {
                    videoSurface.post(() -> {
                        if (videoShutter != null) videoShutter.setVisibility(View.GONE);
                    });
                } else if (videoShutter != null) {
                    videoShutter.setVisibility(View.GONE);
                }
            }

            @Override
            public void onPlaybackStateChanged(boolean playing) {
                if (!showing && !minimized) return;
                updatePlayPauseIcons(playing);
                if (!playing) saveCurrentResumePosition();
                if (isAudioMode) {
                    updateAudioNotification(playing);
                    if (minimized) notifyMiniPlayer();
                } else if (playing) {
                    scheduleAutoHide();
                } else {
                    handler.removeCallbacks(autoHideChrome);
                }
            }

            @Override
            public void onCompleted() {
                if (!showing && !minimized) return;
                MediaPlayerSession.clearResumePosition(activity, currentPath);
                if (isAudioMode && playlistIndex < playlist.size() - 1) {
                    switchTrack(1);
                    return;
                }
                updatePlayPauseIcons(false);
                if (isAudioMode) { updateAudioNotification(false); if (minimized) notifyMiniPlayer(); }
                if (!isAudioMode && !inPipMode) {
                    locked = false;
                    btnUnlock.setVisibility(View.GONE);
                    setChromeVisible(true, true);
                }
            }

            @Override
            public void onError(String message) {
                if (!showing) return;
                handler.removeCallbacks(fallbackRevealShutter);
                if (videoShutter != null) videoShutter.setVisibility(View.GONE);
                Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onUnsupportedAudioCodec(String codecLabel) {
                if (showing && !activity.isFinishing()) {
                    Toast.makeText(activity,
                            codecLabel + " audio not supported by device · try Tracks or ⋮ → Open with",
                            Toast.LENGTH_LONG).show();
                }
            }
        });
        engine.setTimedTextCallback(text -> {
            if (!showing || tvSubtitle == null) return;
            if (text == null || text.isEmpty()) {
                tvSubtitle.setVisibility(View.GONE);
            } else {
                tvSubtitle.setText(text);
                tvSubtitle.setVisibility(View.VISIBLE);
            }
        });
        engine.attachSurfaceView(videoSurface);
        engine.open(path, isAudio);

        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    private void updatePlayPauseIcons(boolean playing) {
        int res = playing ? R.drawable.ic_fl_pause : R.drawable.ic_fl_play;
        if (seekBar instanceof WavySeekBar) ((WavySeekBar) seekBar).setPlaying(playing);
        if (btnPlay != null) btnPlay.setImageResource(res);
        if (btnAudioPlay != null) btnAudioPlay.setImageResource(res);
    }

    private static String stripAudioExt(String name) {
        if (name == null) return "Audio";
        int dot = name.lastIndexOf('.');
        return (dot > 0) ? name.substring(0, dot) : name;
    }

    private static String buildAudioFileMeta(File f) {
        if (f == null) return "";
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        String ext = (dot > 0 && dot < n.length() - 1) ? n.substring(dot + 1).toUpperCase(Locale.US) : "";
        String sz = FormatUtils.formatSize(f.length());
        if (!ext.isEmpty() && !sz.isEmpty()) return ext + " · " + sz;
        return !ext.isEmpty() ? ext : sz;
    }

    private void applyAudioLabelText(String label, String fileMeta) {
        if (label == null || label.trim().isEmpty()) return;
        String title = label.trim();
        String artist = "";
        int sep = title.indexOf(" · ");
        if (sep > 0) {
            artist = title.substring(sep + 3).trim();
            title = title.substring(0, sep).trim();
        }
        currentAudioTitle = title;
        currentAudioArtist = artist;
        if (tvAudioName != null) tvAudioName.setText(title);
        if (tvAudioMeta != null) {
            String meta = !artist.isEmpty()
                    ? (!fileMeta.isEmpty() ? (artist + " · " + fileMeta) : artist)
                    : fileMeta;
            tvAudioMeta.setText(meta);
            tvAudioMeta.setVisibility(meta.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private void applyAmbientBackdrop(int topColor) {
        if (audioBackdrop == null) return;
        boolean darkAmb = ThemeHelper.isNightActive(activity);
        if (!darkAmb) {
            audioBackdrop.setBackgroundColor(activity.getColor(R.color.fy_canvas));
            return;
        }
        int midCol = darkAmb ? activity.getColor(R.color.fy_theater_surface) : activity.getColor(R.color.fy_canvas);
        int botCol = darkAmb ? activity.getColor(R.color.fy_theater_bg) : activity.getColor(R.color.fy_canvas);
        int effTop = darkAmb ? topColor : (0xFF000000
                | (Math.min(255, (Color.red(topColor) + 234 * 2) / 3) << 16)
                | (Math.min(255, (Color.green(topColor) + 241 * 2) / 3) << 8)
                | Math.min(255, (Color.blue(topColor) + 239 * 2) / 3));
        GradientDrawable gd = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ effTop, midCol, botCol });
        audioBackdrop.setBackground(gd);
    }

    private int sampleAmbientTopColor(Bitmap bmp) {
        try {
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            if (w <= 0 || h <= 0) return activity.getColor(R.color.fy_media_placeholder);
            long rSum = 0, gSum = 0, bSum = 0;
            int count = 0;
            int stepX = Math.max(1, w / 8);
            int stepY = Math.max(1, h / 8);
            for (int y = stepY / 2; y < h; y += stepY) {
                for (int x = stepX / 2; x < w; x += stepX) {
                    int px = bmp.getPixel(x, y);
                    rSum += Color.red(px);
                    gSum += Color.green(px);
                    bSum += Color.blue(px);
                    count++;
                }
            }
            if (count == 0) return activity.getColor(R.color.fy_media_placeholder);
            int r = (int) (rSum / count);
            int g = (int) (gSum / count);
            int b = (int) (bSum / count);
            // Blend 34% album color over #141615 dark obsidian so white text always pops cleanly
            int br = (int) (r * 0.34f + 20 * 0.66f);
            int bg = (int) (g * 0.34f + 22 * 0.66f);
            int bb = (int) (b * 0.34f + 21 * 0.66f);
            return Color.rgb(Math.min(110, br), Math.min(110, bg), Math.min(110, bb));
        } catch (Throwable ignored) {
            return activity.getColor(R.color.fy_media_placeholder);
        }
    }

    private void resetAudioArtIcon(int accent) {
        if (ivAudioArt == null || artBox == null) return;
        ViewGroup.LayoutParams lp = ivAudioArt.getLayoutParams();
        int sz = ThemeHelper.dp(activity, 76f);
        if (lp != null) {
            lp.width = sz;
            lp.height = sz;
            ivAudioArt.setLayoutParams(lp);
        }
        ivAudioArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ivAudioArt.setImageResource(R.drawable.ic_fl_music);
        ivAudioArt.setImageTintList(ColorStateList.valueOf(accent));
        ThemeHelper.tintBadge(artBox, ivAudioArt, accent, activity);
        applyAmbientBackdrop(activity.getColor(R.color.fy_media_placeholder));
    }

    private void applyAudioArtworkBitmap(Bitmap bmp) {
        if (ivAudioArt == null) return;
        ViewGroup.LayoutParams lp = ivAudioArt.getLayoutParams();
        if (lp != null) {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            ivAudioArt.setLayoutParams(lp);
        }
        ivAudioArt.setImageTintList(null);
        ivAudioArt.clearColorFilter();
        ivAudioArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivAudioArt.setImageBitmap(bmp);
        applyAmbientBackdrop(sampleAmbientTopColor(bmp));
    }

    private void switchTrack(int delta) {
        if (playlist == null || playlist.size() <= 1) return;
        int next = playlistIndex + delta;
        if (next < 0 || next >= playlist.size()) {
            showHudPill(delta < 0 ? "First item" : "Last item");
            return;
        }
        openMediaAtIndex(next, isAudioMode);
    }

    private void saveCurrentResumePosition() {
        if (engine != null && currentPath != null) {
            MediaPlayerSession.saveResumePosition(
                    activity, currentPath, engine.getCurrentPosition(), engine.getDuration());
        }
    }

    private void updateAudioNotification(boolean playing) {
        if (!isAudioMode || (!showing && !minimized)) return;
        AudioPlaybackService.startOrUpdate(
                activity,
                currentAudioLabel,
                currentAudioArt,
                playing,
                playlistIndex > 0,
                playlistIndex < playlist.size() - 1
        );
    }

    private void enterPipMode() {
        if (Build.VERSION.SDK_INT < 26 || isAudioMode) return;
        try {
            int vw = engine != null ? engine.getVideoWidth() : 16;
            int vh = engine != null ? engine.getVideoHeight() : 9;
            if (vw <= 0 || vh <= 0) { vw = 16; vh = 9; }
            // Android PiP requires ratio between 1:2.39 and 2.39:1
            float ratio = (float) vw / (float) vh;
            if (ratio < 0.45f) { vw = 9; vh = 20; }
            else if (ratio > 2.35f) { vw = 21; vh = 9; }
            PictureInPictureParams params = new PictureInPictureParams.Builder()
                    .setAspectRatio(new Rational(vw, vh))
                    .build();
            setChromeVisible(false, false);
            btnUnlock.setVisibility(View.GONE);
            activity.enterPictureInPictureMode(params);
        } catch (Throwable ignored) {
            Toast.makeText(activity, "PiP not supported on this device", Toast.LENGTH_SHORT).show();
        }
    }

    public void onPictureInPictureModeChanged(boolean isInPip) {
        this.inPipMode = isInPip;
        if (!showing) return;
        if (isInPip) {
            handler.removeCallbacks(autoHideChrome);
            setChromeVisible(false, false);
            btnUnlock.setVisibility(View.GONE);
        } else if (!locked) {
            setChromeVisible(true, true);
            scheduleAutoHide();
        }
    }

    // AudioPlaybackService.PlaybackBridge
    @Override
    public void onTogglePlayPause() {
        handler.post(() -> {
            if ((showing || minimized) && engine != null) engine.togglePlayPause();
        });
    }

    @Override
    public void onPrevTrack() {
        handler.post(() -> {
            if (showing || minimized) switchTrack(-1);
        });
    }

    @Override
    public void onNextTrack() {
        handler.post(() -> {
            if (showing || minimized) switchTrack(1);
        });
    }

    @Override
    public void onStopAndClose() {
        handler.post(() -> {
            if (showing || minimized) close();
        });
    }

    private void seekBy(int deltaMs) {
        if (engine == null) return;
        int cur = engine.getCurrentPosition();
        int dur = engine.getDuration();
        int next = cur + deltaMs;
        if (next < 0) next = 0;
        if (dur > 0 && next > dur) next = dur;
        engine.seekTo(next);
        seekBar.setProgress(next);
        tvPos.setText(formatMs(next));
    }

    private void showHudPill(String text) {
        if (tvSeekToast == null) return;
        handler.removeCallbacks(hideSeekToast);
        handler.removeCallbacks(hideGestureHudRunnable);
        MediaPlayerUiHelper.hideGestureHud(activity, rootView);
        handler.removeCallbacks(fallbackRevealShutter);
        tvSeekToast.animate().cancel();
        tvSeekToast.setText(text);
        tvSeekToast.setVisibility(View.VISIBLE);
        tvSeekToast.setAlpha(1f);
        handler.postDelayed(hideSeekToast, 750L);
    }

    @SuppressWarnings("deprecation")
    private void setupStableChromeInsets() {
        if (chromeRoot == null) return;
        final int[] cached = new int[4]; // left, top, right, bottom
        chromeRoot.setOnApplyWindowInsetsListener((v, insets) -> {
            int l, t, r, b;
            if (Build.VERSION.SDK_INT >= 30) {
                Insets bars = insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                l = bars.left;
                t = bars.top;
                r = bars.right;
                b = bars.bottom;
            } else {
                l = insets.getSystemWindowInsetLeft();
                t = insets.getSystemWindowInsetTop();
                r = insets.getSystemWindowInsetRight();
                b = insets.getSystemWindowInsetBottom();
                if (t > 0) cached[1] = t; else t = cached[1];
                if (b > 0) cached[3] = b; else b = cached[3];
                if (l > 0) cached[0] = l; else l = cached[0];
                if (r > 0) cached[2] = r; else r = cached[2];
            }
            MediaPlayerUiHelper.applyChromeInsets(activity, rootView, isAudioMode, l, t, r, b);
            return insets;
        });
    }

    private void applyVideoImmersiveBars(boolean hideBars) {
        boolean shouldHide = hideBars && !isAudioMode && !inPipMode;
        ThemeHelper.setImmersiveFullscreen(activity, shouldHide);
    }

    private void restoreHostSystemBars() {
        ThemeHelper.setImmersiveFullscreen(activity, false);
        ThemeHelper.applySystemBars(activity);
    }

    private void showPremiumGestureHud(boolean isBrightness, int percent) {
        handler.removeCallbacks(hideGestureHudRunnable);
        MediaPlayerUiHelper.showGestureHud(activity, rootView, isBrightness, percent);
    }

    public void onConfigurationChanged(Configuration newConfig) {
        if (!showing || isAudioMode) return;
        MediaPlayerUiHelper.applyOrientationLayout(activity, rootView, false, currentPath);
        MediaPlayerUiHelper.updateSubtitlePosition(activity, rootView, chromeVisible, false);
        if (chromeRoot != null) chromeRoot.requestApplyInsets();
    }

    private void setChromeVisible(boolean visible, boolean animate) {
        this.chromeVisible = visible;
        if (chromeRoot == null) return;
        chromeRoot.animate().cancel();
        if (topBar != null) topBar.animate().cancel();
        if (bottomBar != null) bottomBar.animate().cancel();
        if (centerControls != null) centerControls.animate().cancel();

        float topOffset = -ThemeHelper.dp(activity, 20f);
        float botOffset = ThemeHelper.dp(activity, 26f);
        boolean doAnim = animate && !MotionSpec.isReducedMotion(activity);

        if (visible) {
            ThemeHelper.setImmersiveFullscreen(activity, false);
            if (isAudioMode) {
                ThemeHelper.applySystemBars(activity);
            } else {
                ThemeHelper.setSystemBarAppearance(activity, true);
            }
            chromeRoot.setVisibility(View.VISIBLE);
            if (doAnim) {
                if (chromeRoot.getAlpha() < 0.05f) {
                    if (topBar != null) topBar.setTranslationY(topOffset);
                    if (bottomBar != null) {
                        bottomBar.setTranslationY(botOffset);
                        bottomBar.setScaleX(0.97f);
                        bottomBar.setScaleY(0.97f);
                    }
                    if (centerControls != null) {
                        centerControls.setScaleX(0.92f);
                        centerControls.setScaleY(0.92f);
                    }
                }
                chromeRoot.animate().alpha(1f).setDuration(220L).setInterpolator(MotionSpec.EMPHASIZED_DECEL).withLayer().start();
                if (topBar != null) topBar.animate().translationY(0f).setDuration(230L).setInterpolator(MotionSpec.EMPHASIZED_DECEL).withLayer().start();
                if (bottomBar != null) bottomBar.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(240L).setInterpolator(MotionSpec.EMPHASIZED_DECEL).withLayer().start();
                if (centerControls != null) centerControls.animate().scaleX(1f).scaleY(1f).setDuration(220L).setInterpolator(MotionSpec.EMPHASIZED_DECEL).withLayer().start();
            } else {
                chromeRoot.setAlpha(1f);
                if (topBar != null) topBar.setTranslationY(0f);
                if (bottomBar != null) {
                    bottomBar.setTranslationY(0f);
                    bottomBar.setScaleX(1f);
                    bottomBar.setScaleY(1f);
                }
                if (centerControls != null) {
                    centerControls.setScaleX(1f);
                    centerControls.setScaleY(1f);
                }
            }
        } else {
            applyVideoImmersiveBars(true);
            if (doAnim) {
                chromeRoot.animate().alpha(0f).setDuration(240L).setInterpolator(MotionSpec.EMPHASIZED_ACCEL).withLayer().withEndAction(() -> {
                    if (!chromeVisible && chromeRoot != null) chromeRoot.setVisibility(View.GONE);
                }).start();
                if (topBar != null) topBar.animate().translationY(topOffset).setDuration(240L).setInterpolator(MotionSpec.EMPHASIZED_ACCEL).withLayer().start();
                if (bottomBar != null) bottomBar.animate().translationY(botOffset).scaleX(0.97f).scaleY(0.97f).setDuration(240L).setInterpolator(MotionSpec.EMPHASIZED_ACCEL).withLayer().start();
                if (centerControls != null) centerControls.animate().scaleX(0.92f).scaleY(0.92f).setDuration(220L).setInterpolator(MotionSpec.EMPHASIZED_ACCEL).withLayer().start();
            } else {
                chromeRoot.setAlpha(0f);
                chromeRoot.setVisibility(View.GONE);
            }
        }
        if (!isAudioMode) {
            MediaPlayerUiHelper.updateSubtitlePosition(activity, rootView, visible, doAnim);
        }
    }

    private void scheduleAutoHide() {
        handler.removeCallbacks(autoHideChrome);
        if (showing && !isAudioMode && chromeVisible && !userSeeking && !locked && !inPipMode) {
            if (engine == null || engine.isPlaying()) {
                handler.postDelayed(autoHideChrome, AUTO_HIDE_DELAY_MS);
            }
        }
    }

    private void forceScheduleAutoHideOnStart() {
        handler.removeCallbacks(autoHideChrome);
        if (showing && !isAudioMode && chromeVisible && !userSeeking && !locked && !inPipMode) {
            handler.postDelayed(autoHideChrome, AUTO_HIDE_DELAY_MS);
        }
    }

    private void showMoreMenu() {
        if (currentPath == null) return;
        File f = new File(currentPath);
        if (!f.exists()) return;
        handler.removeCallbacks(autoHideChrome);
        String mime = FormatUtils.guessMimeType(f.getName());
        FileItem item = new FileItem(f.getName(), f.getAbsolutePath(), f.length(),
                f.lastModified(), false, mime, 0);
        FileActionMenuHelper.showForViewer(activity, item, false, () -> {
            if (onDataMutated != null) onDataMutated.run();
            if (currentPath == null || !new File(currentPath).exists()) close();
        }, (oldFile, newFile) -> {
            String oldP = oldFile.getAbsolutePath();
            String newP = newFile.getAbsolutePath();
            currentPath = newP;
            if (playlist != null) {
                for (int i = 0; i < playlist.size(); i++) {
                    if (oldP.equals(playlist.get(i))) playlist.set(i, newP);
                }
            }
            if (isAudioMode && tvAudioName != null) {
                tvAudioName.setText(newFile.getName());
            }
            if (onDataMutated != null) onDataMutated.run();
        });
    }

    private void openWithExternalApp() {
        if (currentPath == null) return;
        try {
            File f = new File(currentPath);
            Uri u = FileyContentProvider.uriForFile(f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(u, FormatUtils.guessMimeType(f.getName()));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(i, "Open with"));
        } catch (Throwable ignored) {
            Toast.makeText(activity, "No app available to open this file", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareCurrent() {
        if (currentPath == null) return;
        try {
            File f = new File(currentPath);
            Uri u = FileyContentProvider.uriForFile(f);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType(isAudioMode ? "audio/*" : "video/*");
            share.putExtra(Intent.EXTRA_STREAM, u);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(share, "Share"));
        } catch (Throwable ignored) {}
    }

    public void onHostPause() {
        saveCurrentResumePosition();
        // Keep audio playing in background via AudioPlaybackService; only pause video when not in PiP
        if (showing && !isAudioMode && !inPipMode && engine != null && engine.isPlaying()) {
            engine.pause();
        }
    }

    public void close() {
        if (!showing && !minimized) return;
        boolean wasShowing = showing;
        saveCurrentResumePosition();
        showing = false;
        minimized = false;
        locked = false;
        inPipMode = false;
        handler.removeCallbacks(ticker);
        handler.removeCallbacks(autoHideChrome);
        handler.removeCallbacks(autoHideUnlock);
        handler.removeCallbacks(hideSeekToast);
        handler.removeCallbacks(hideGestureHudRunnable);
        MediaPlayerUiHelper.hideGestureHud(activity, rootView);
        restoreHostSystemBars();
        AudioPlaybackService.detachBridge(this);
        AudioPlaybackService.stop(activity);
        if (engine != null) {
            engine.release();
            engine = null;
        }
        try {
            WindowManager.LayoutParams lp = activity.getWindow().getAttributes();
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            activity.getWindow().setAttributes(lp);
            activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        } catch (Throwable ignored) {}
        if (isAudioMode) MediaPlayerSession.set(java.util.Collections.emptyList(), -1, false);
        if (miniPlayerListener != null) miniPlayerListener.onMiniPlayerStateChanged(false, null, null, null, false, false, 0, 0);
        if (wasShowing && onClose != null) onClose.run();
    }

    public void destroy() {
        close();
    }

    private static String formatSpeed(float s) {
        if (s == (int) s) return ((int) s) + "x";
        return String.format(Locale.US, "%.2gx", s);
    }

    private static String formatMs(int ms) {
        if (ms < 0) ms = 0;
        int sec = ms / 1000;
        int h = sec / 3600;
        int m = (sec % 3600) / 60;
        int s = sec % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%02d:%02d", m, s);
    }
}
