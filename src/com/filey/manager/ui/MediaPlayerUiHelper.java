package com.filey.manager.ui;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.data.FavoritesStore;
import com.filey.manager.engine.NativeMediaEngine;
import com.filey.manager.engine.ThumbnailLoader;
import com.filey.manager.model.FileItem;
import com.filey.manager.engine.FileOps;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.MotionSpec;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Exact 1:1 HTML Phase 5 UI Binder for Screens 10 (Audio Player),
 * 11 (Video Player), and 12 (Image Viewer).
 */
public final class MediaPlayerUiHelper {

    public interface OnIndexSelected {
        void onSelect(int index);
    }

    private MediaPlayerUiHelper() {}

    // ==================== SCREENS 10 & 11: AUDIO & VIDEO PLAYER ====================
    public static void applyMediaModeUi(Activity ctx, View root, boolean isAudio,
                                        String currentPath, List<String> playlist, int playlistIndex,
                                        Runnable onNextTrack, Runnable onShare) {
        applyMediaModeUi(ctx, root, isAudio, currentPath, playlist, playlistIndex, onNextTrack, onShare, null);
    }

    public static void applyMediaModeUi(Activity ctx, View root, boolean isAudio,
                                        String currentPath, List<String> playlist, int playlistIndex,
                                        Runnable onNextTrack, Runnable onShare,
                                        java.util.function.IntConsumer onSelectIndex) {
        if (ctx == null || root == null) return;

        TextView tvTopTitle = root.findViewById(R.id.tv_media_top_title);
        View bottomBar = root.findViewById(R.id.media_bottom_bar);
        View centerControls = root.findViewById(R.id.media_center_controls);
        View transportRow = root.findViewById(R.id.audio_transport_row);
        View playWrap = root.findViewById(R.id.btn_audio_play_wrap);
        View btnRepeat = root.findViewById(R.id.btn_audio_repeat);
        View btnShuffle = root.findViewById(R.id.btn_audio_shuffle);
        View btnStar = root.findViewById(R.id.btn_audio_star);
        ImageView ivStar = root.findViewById(R.id.iv_audio_star);
        View btnShareInline = root.findViewById(R.id.btn_audio_share_inline);
        View upNextCard = root.findViewById(R.id.audio_up_next_card);
        ImageView ivUpNextArt = root.findViewById(R.id.iv_up_next_art);
        TextView tvUpNextTitle = root.findViewById(R.id.tv_up_next_title);
        View btnShareTop = root.findViewById(R.id.btn_media_share);

        // Keep centerControls hidden; Screen 10 & 11 both place transport inside bottom dock
        if (centerControls != null) centerControls.setVisibility(View.GONE);
        if (transportRow != null) transportRow.setVisibility(View.VISIBLE);

        // Size expressive Play/Pause squircle (100x84dp Audio / 88x76dp Video)
        if (playWrap != null) {
            ViewGroup.LayoutParams lp = playWrap.getLayoutParams();
            if (lp != null) {
                lp.width = ThemeHelper.dp(ctx, isAudio ? 100f : 88f);
                lp.height = ThemeHelper.dp(ctx, isAudio ? 84f : 76f);
                playWrap.setLayoutParams(lp);
            }
        }

        View mediaTopBar = root.findViewById(R.id.media_top_bar);
        View btnBack = root.findViewById(R.id.btn_media_back);
        ImageView ivBack = root.findViewById(R.id.iv_media_back);
        View btnMore = root.findViewById(R.id.btn_media_more);
        View artPanel = root.findViewById(R.id.audio_art_panel);

        if (isAudio) {
            if (tvTopTitle != null) {
                tvTopTitle.setVisibility(View.VISIBLE);
                tvTopTitle.setText("Now playing");
                tvTopTitle.setTextSize(15.5f);
                tvTopTitle.setGravity(Gravity.CENTER);
            }
            if (mediaTopBar != null) mediaTopBar.setBackground(null);
            if (btnBack != null) btnBack.setBackground(null);
            if (ivBack != null) ivBack.setImageResource(R.drawable.ic_fl_down);
            if (btnMore != null) btnMore.setBackground(null);
            if (btnShareTop != null) btnShareTop.setVisibility(View.GONE);

            boolean darkAud = ThemeHelper.isNightActive(ctx);
            ThemeHelper.setSystemBarAppearance(ctx, darkAud);
            View sbAud = root.findViewById(R.id.sb_media_seek);
            if (sbAud instanceof com.filey.manager.ui.view.WavySeekBar) {
                ((com.filey.manager.ui.view.WavySeekBar) sbAud).setTheaterDark(false);
                ((com.filey.manager.ui.view.WavySeekBar) sbAud).setThumbTintList(android.content.res.ColorStateList.valueOf(AccentPalette.getAccentColor(ctx)));
            }
            int inkPri = darkAud ? ctx.getColor(R.color.fy_theater_ink) : ctx.getColor(R.color.text_primary);
            int inkSec = darkAud ? ctx.getColor(R.color.fy_theater_muted) : ctx.getColor(R.color.text_secondary);
            if (!darkAud) {
                root.setBackgroundColor(ctx.getColor(R.color.fy_canvas));
                if (tvTopTitle != null) tvTopTitle.setTextColor(inkPri);
                if (ivBack != null) ivBack.setColorFilter(inkPri);
                tintFirstIcon(btnMore, inkPri);
                tintFirstIcon(btnShareInline, inkPri);
                TextView tvAudName = root.findViewById(R.id.tv_audio_name);
                if (tvAudName != null) tvAudName.setTextColor(inkPri);
                TextView tvAudMeta = root.findViewById(R.id.tv_audio_meta);
                if (tvAudMeta != null) tvAudMeta.setTextColor(inkSec);
                TextView tvCur = root.findViewById(R.id.tv_media_pos);
                if (tvCur != null) tvCur.setTextColor(inkSec);
                TextView tvDur = root.findViewById(R.id.tv_media_dur);
                if (tvDur != null) tvDur.setTextColor(inkSec);
                TextView tvSpeed = root.findViewById(R.id.btn_media_speed);
                if (tvSpeed != null) tvSpeed.setTextColor(inkPri);
                TextView tvSeekToast = root.findViewById(R.id.tv_media_seek_toast);
                if (tvSeekToast != null) tvSeekToast.setTextColor(inkPri);
                int[] iconOrWrapIds = {
                        R.id.btn_audio_rew, R.id.btn_audio_prev, R.id.btn_audio_next, R.id.btn_audio_fwd,
                        R.id.iv_audio_repeat, R.id.iv_audio_shuffle, R.id.iv_media_mute, R.id.iv_media_fit,
                        R.id.btn_media_tracks, R.id.btn_media_lock, R.id.btn_media_rotate
                };
                for (int id : iconOrWrapIds) {
                    tintFirstIcon(root.findViewById(id), inkPri);
                }
                if (playWrap != null) {
                    playWrap.setBackground(com.filey.manager.util.FileyThemeEngine.rounded(ctx,
                            com.filey.manager.util.AccentPalette.getAccentColor(ctx), 28f));
                }
                ImageView ivPlayBtn = root.findViewById(R.id.btn_audio_play);
                if (ivPlayBtn != null) ivPlayBtn.setColorFilter(com.filey.manager.util.AccentPalette.getOnAccentColor(ctx));
                if (upNextCard != null) {
                    upNextCard.setBackgroundResource(R.drawable.bg_fy_card_24);
                    if (upNextCard instanceof ViewGroup) {
                        ViewGroup vg = (ViewGroup) upNextCard;
                        if (vg.getChildCount() > 0) {
                            View last = vg.getChildAt(vg.getChildCount() - 1);
                            if (last instanceof ImageView) ((ImageView) last).setColorFilter(inkSec);
                        }
                    }
                }
                if (tvUpNextTitle != null) tvUpNextTitle.setTextColor(inkPri);
            }

            // Prevent "Now playing" top bar from ever overlapping Album Art
            if (artPanel != null && artPanel.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                int sbH = 0;
                int resId = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
                if (resId > 0) sbH = ctx.getResources().getDimensionPixelSize(resId);
                if (sbH <= 0) sbH = ThemeHelper.dp(ctx, 28f);
                ViewGroup.MarginLayoutParams alp = (ViewGroup.MarginLayoutParams) artPanel.getLayoutParams();
                alp.topMargin = sbH + ThemeHelper.dp(ctx, 64f);
                artPanel.setLayoutParams(alp);
            }

            if (bottomBar != null) {
                bottomBar.setBackground(null);
                bottomBar.setPadding(
                        ThemeHelper.dp(ctx, 16f), ThemeHelper.dp(ctx, 6f),
                        ThemeHelper.dp(ctx, 16f), ThemeHelper.dp(ctx, 14f));
            }
            // Place generous breathing space between 4 utility pills and UP NEXT card (Screen 10 parity)
            if (upNextCard != null && upNextCard.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams ulp = (ViewGroup.MarginLayoutParams) upNextCard.getLayoutParams();
                ulp.topMargin = ThemeHelper.dp(ctx, 42f);
                upNextCard.setLayoutParams(ulp);
            }
            if (btnRepeat != null) {
                btnRepeat.setVisibility(View.VISIBLE);
                ThemeHelper.applyPressScale(btnRepeat);
                btnRepeat.setOnClickListener(v -> {
                    boolean active = !Boolean.TRUE.equals(v.getTag());
                    v.setTag(active);
                    ImageView iv = root.findViewById(R.id.iv_audio_repeat);
                    int idleInk = ThemeHelper.isNightActive(ctx) ? ctx.getColor(R.color.fy_theater_ink) : ctx.getColor(R.color.text_primary);
                    if (iv != null) iv.setColorFilter(active ? com.filey.manager.util.AccentPalette.getAccentColor(ctx) : idleInk);
                    Toast.makeText(ctx, active ? "Repeat on" : "Repeat off", Toast.LENGTH_SHORT).show();
                });
            }
            if (btnShuffle != null) {
                btnShuffle.setVisibility(View.VISIBLE);
                ThemeHelper.applyPressScale(btnShuffle);
                btnShuffle.setOnClickListener(v -> {
                    boolean active = !Boolean.TRUE.equals(v.getTag());
                    v.setTag(active);
                    ImageView iv = root.findViewById(R.id.iv_audio_shuffle);
                    int idleInk = ThemeHelper.isNightActive(ctx) ? ctx.getColor(R.color.fy_theater_ink) : ctx.getColor(R.color.text_primary);
                    if (iv != null) iv.setColorFilter(active ? com.filey.manager.util.AccentPalette.getAccentColor(ctx) : idleInk);
                    if (active && onNextTrack != null) onNextTrack.run();
                });
            }
            // Star button beside audio title
            if (btnStar != null && ivStar != null && currentPath != null) {
                boolean isFav = FavoritesStore.get(ctx).isFavorite(currentPath);
                boolean darkSt = ThemeHelper.isNightActive(ctx);
                int stOff = darkSt ? ctx.getColor(R.color.fy_theater_ink) : ctx.getColor(R.color.text_primary);
                int stOn = ctx.getColor(R.color.fy_star_gold);
                ivStar.setColorFilter(isFav ? stOn : stOff);
                ThemeHelper.applyPressScale(btnStar);
                btnStar.setOnClickListener(v -> {
                    boolean nowFav = FavoritesStore.get(ctx).toggle(currentPath);
                    ivStar.setColorFilter(nowFav ? stOn : stOff);
                });
            }
            // Inline Share button beside audio title
            if (btnShareInline != null) {
                ThemeHelper.applyPressScale(btnShareInline);
                btnShareInline.setOnClickListener(v -> {
                    if (onShare != null) onShare.run();
                });
            }
            // UP NEXT card (Screen 10 exact)
            if (upNextCard != null) {
                boolean hasNext = playlist != null && playlistIndex + 1 < playlist.size();
                if (hasNext) {
                    String nextPath = playlist.get(playlistIndex + 1);
                    File nf = new File(nextPath);
                    if (tvUpNextTitle != null) {
                        String nm = nf.getName();
                        int dot = nm.lastIndexOf('.');
                        tvUpNextTitle.setText(dot > 0 ? nm.substring(0, dot) : nm);
                    }
                    if (ivUpNextArt != null) {
                        clipRounded(ivUpNextArt, ThemeHelper.dp(ctx, 14f));
                        ivUpNextArt.setImageResource(R.drawable.ic_fl_music);
                        ivUpNextArt.setColorFilter(ctx.getColor(R.color.cat_audio));
                        NativeMediaEngine.loadAudioArtworkAsync(nextPath, bmp -> {
                            if (bmp != null && !bmp.isRecycled()) {
                                ivUpNextArt.clearColorFilter();
                                ivUpNextArt.setImageBitmap(bmp);
                            }
                        });
                    }
                    ThemeHelper.applyPressScale(upNextCard);
                    upNextCard.setOnClickListener(v -> {
                        if (onSelectIndex != null && playlist != null && !playlist.isEmpty()) {
                            showUpNextQueueSheet(ctx, playlist, playlistIndex, onSelectIndex);
                        } else if (onNextTrack != null) {
                            onNextTrack.run();
                        }
                    });
                    upNextCard.setVisibility(View.VISIBLE);
                } else {
                    upNextCard.setVisibility(View.GONE);
                }
            }
        } else {
            // Video Mode: Adaptive Light/Dark Theme
            boolean darkVid = ThemeHelper.isNightActive(ctx);
            int vidInk = darkVid ? ctx.getColor(R.color.fy_theater_ink) : ctx.getColor(R.color.text_primary);
            int vidSec = darkVid ? ctx.getColor(R.color.fy_theater_muted) : ctx.getColor(R.color.text_secondary);
            View sbVid = root.findViewById(R.id.sb_media_seek);
            if (sbVid instanceof com.filey.manager.ui.view.WavySeekBar) {
                ((com.filey.manager.ui.view.WavySeekBar) sbVid).setTheaterDark(darkVid);
                ((com.filey.manager.ui.view.WavySeekBar) sbVid).setThumbTintList(
                        android.content.res.ColorStateList.valueOf(darkVid ? ctx.getColor(R.color.fy_theater_ink) : AccentPalette.getAccentColor(ctx)));
            }
            ThemeHelper.setSystemBarAppearance(ctx, true);
            root.setBackgroundColor(ctx.getColor(R.color.fy_theater_bg));
            View vidStage = root.findViewById(R.id.video_touch_stage);
            if (vidStage != null) vidStage.setBackgroundColor(ctx.getColor(R.color.fy_theater_bg));
            if (mediaTopBar != null) {
                if (darkVid) mediaTopBar.setBackgroundResource(R.drawable.bg_media_top_scrim);
                else mediaTopBar.setBackground(null);
            }
            int topBtnRes = darkVid ? R.drawable.bg_fy_top_btn_dark_13 : R.drawable.bg_fy_top_btn_13;
            if (btnBack != null) btnBack.setBackgroundResource(topBtnRes);
            if (ivBack != null) {
                ivBack.setImageResource(R.drawable.ic_fl_back);
                ivBack.setColorFilter(vidInk);
            }
            if (btnMore != null) {
                btnMore.setBackgroundResource(topBtnRes);
                tintFirstIcon(btnMore, vidInk);
            }
            View btnPip = root.findViewById(R.id.btn_media_pip);
            if (btnPip != null) {
                btnPip.setBackgroundResource(topBtnRes);
                tintFirstIcon(btnPip, vidInk);
            }
            if (btnShareTop != null) {
                btnShareTop.setVisibility(View.VISIBLE);
                btnShareTop.setBackgroundResource(topBtnRes);
                tintFirstIcon(btnShareTop, vidInk);
            }
            if (tvTopTitle != null) {
                tvTopTitle.setText("");
                tvTopTitle.setVisibility(View.INVISIBLE);
            }
            if (bottomBar != null) {
                bottomBar.setBackgroundResource(darkVid ? R.drawable.bg_fy_dark_dock_40 : R.drawable.bg_fy_card_34);
            }
            TextView tvPosV = root.findViewById(R.id.tv_media_pos);
            if (tvPosV != null) tvPosV.setTextColor(vidSec);
            TextView tvDurV = root.findViewById(R.id.tv_media_dur);
            if (tvDurV != null) tvDurV.setTextColor(vidSec);
            int[] skipIds = {R.id.btn_audio_rew, R.id.btn_audio_fwd};
            for (int id : skipIds) tintFirstIcon(root.findViewById(id), vidInk);
            int[] circleIds = {R.id.btn_audio_prev, R.id.btn_audio_next};
            for (int id : circleIds) {
                View v = root.findViewById(id);
                if (v != null) v.setBackgroundResource(darkVid ? R.drawable.bg_fy_dark_circle_56 : R.drawable.bg_fy_circle_pill_56);
                tintFirstIcon(v, vidInk);
            }
            int[] pillIds = {
                    R.id.btn_media_fit, R.id.btn_media_speed, R.id.btn_media_tracks,
                    R.id.btn_media_mute, R.id.btn_media_lock, R.id.btn_media_rotate,
                    R.id.tv_media_seek_toast, R.id.btn_media_unlock
            };
            for (int id : pillIds) {
                View v = root.findViewById(id);
                if (v != null) {
                    if (darkVid) {
                        v.setBackgroundResource(R.drawable.bg_fy_dark_pill_18);
                    } else {
                        v.setBackgroundResource(R.drawable.bg_fy_pill_18);
                        AccentPalette.applyToTree(v);
                    }
                }
                tintFirstIcon(v, vidInk);
                if (v instanceof TextView) ((TextView) v).setTextColor(vidInk);
            }
            if (playWrap != null) {
                playWrap.setBackground(com.filey.manager.util.FileyThemeEngine.rounded(ctx,
                        com.filey.manager.util.AccentPalette.getAccentColor(ctx), 28f));
            }
            ImageView ivPlayVid = root.findViewById(R.id.btn_audio_play);
            if (ivPlayVid != null) ivPlayVid.setColorFilter(com.filey.manager.util.AccentPalette.getOnAccentColor(ctx));
            if (btnRepeat != null) btnRepeat.setVisibility(View.GONE);
            if (btnShuffle != null) btnShuffle.setVisibility(View.GONE);
            if (upNextCard != null) upNextCard.setVisibility(View.GONE);
            styleGestureHud(ctx, root);
            applyOrientationLayout(ctx, root, false, currentPath);
        }
    }

    /**
     * Styles the floating Brightness / Volume Gesture HUD using the active app theme & AccentPalette.
     */
    public static void styleGestureHud(Activity ctx, View root) {
        if (ctx == null || root == null) return;
        View hud = root.findViewById(R.id.media_gesture_hud);
        if (hud == null) return;
        boolean dark = ThemeHelper.isNightActive(ctx);
        int accent = AccentPalette.getAccentColor(ctx);
        int onAccent = AccentPalette.getOnAccentColor(ctx);
        int inkPri = dark ? ctx.getColor(R.color.fy_theater_ink) : ctx.getColor(R.color.text_primary);

        // Solid opaque Material 3 Expressive surface (zero muddy transparency)
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setShape(GradientDrawable.RECTANGLE);
        cardBg.setCornerRadius(ThemeHelper.dp(ctx, 27f));
        cardBg.setColor(dark ? 0xFF1A2322 : 0xFFF7FAFA);
        cardBg.setStroke(ThemeHelper.dp(ctx, 1.2f), ThemeHelper.withAlpha(accent, dark ? 92 : 68));
        hud.setBackground(cardBg);

        View iconWrap = root.findViewById(R.id.gesture_hud_icon_wrap);
        if (iconWrap != null) {
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setShape(GradientDrawable.OVAL);
            badgeBg.setColor(dark ? ThemeHelper.withAlpha(accent, 42) : AccentPalette.getSoftBg(ctx));
            iconWrap.setBackground(badgeBg);
        }
        ImageView ivIcon = root.findViewById(R.id.iv_gesture_hud_icon);
        if (ivIcon != null) ivIcon.setColorFilter(accent);

        TextView tvPct = root.findViewById(R.id.tv_gesture_hud_pct);
        if (tvPct != null) tvPct.setTextColor(inkPri);

        View track = root.findViewById(R.id.gesture_hud_track);
        if (track != null) {
            GradientDrawable trackBg = new GradientDrawable();
            trackBg.setShape(GradientDrawable.RECTANGLE);
            trackBg.setCornerRadius(ThemeHelper.dp(ctx, 4f));
            trackBg.setColor(dark ? 0xFF2B3635 : 0xFFDCE6E5);
            track.setBackground(trackBg);
        }
        View fill = root.findViewById(R.id.gesture_hud_fill);
        if (fill != null) {
            GradientDrawable fillBg = new GradientDrawable();
            fillBg.setShape(GradientDrawable.RECTANGLE);
            fillBg.setCornerRadius(ThemeHelper.dp(ctx, 4f));
            fillBg.setColor(accent);
            fill.setBackground(fillBg);
        }
        if (onAccent == 0) { /* keep ref */ }
    }

    /**
     * Shows or updates the MX-Player-style vertical side Brightness / Volume Gesture Pill.
     * - Brightness (left swipe) docks cleanly on the RIGHT side; Volume (right swipe) on the LEFT side.
     * - Uses GPU-only scaleY on the fill bar (zero requestLayout per frame) and never restarts
     *   its entrance animation mid-drag, eliminating all glitches/fluctuations.
     */
    public static void showGestureHud(Activity ctx, View root, boolean isBrightness, int percent) {
        if (ctx == null || root == null) return;
        View hud = root.findViewById(R.id.media_gesture_hud);
        if (hud == null) return;
        int clamped = Math.max(0, Math.min(100, percent));

        // Dock on the side opposite the user's dragging thumb (MX Player UX)
        int desiredGravity = (isBrightness ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL;
        if (hud.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) hud.getLayoutParams();
            if (lp.gravity != desiredGravity) {
                lp.gravity = desiredGravity;
                hud.setLayoutParams(lp);
            }
        }

        ImageView ivIcon = root.findViewById(R.id.iv_gesture_hud_icon);
        TextView tvPct = root.findViewById(R.id.tv_gesture_hud_pct);
        View track = root.findViewById(R.id.gesture_hud_track);
        View fill = root.findViewById(R.id.gesture_hud_fill);

        if (ivIcon != null) {
            int iconRes = isBrightness
                    ? R.drawable.ic_fl_sun
                    : (clamped == 0 ? R.drawable.ic_mp_volume_off : R.drawable.ic_mp_volume_on);
            Object prevRes = ivIcon.getTag(R.id.iv_gesture_hud_icon);
            if (!(prevRes instanceof Integer) || ((Integer) prevRes) != iconRes) {
                ivIcon.setImageResource(iconRes);
                ivIcon.setTag(R.id.iv_gesture_hud_icon, iconRes);
            }
        }
        if (tvPct != null) {
            String nextTxt = clamped + "%";
            if (!nextTxt.equals(tvPct.getText().toString())) {
                tvPct.setText(nextTxt);
            }
        }

        if (track != null && fill != null) {
            final float frac = clamped / 100f;
            int th = track.getHeight();
            if (th > 0) {
                fill.setPivotY(th);
                fill.setScaleY(frac);
            } else {
                boolean isLand = ctx.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
                int fallbackH = ThemeHelper.dp(ctx, isLand ? 96f : 124f);
                fill.setPivotY(fallbackH);
                fill.setScaleY(frac);
                track.post(() -> {
                    int hNow = track.getHeight();
                    if (hNow > 0) {
                        fill.setPivotY(hNow);
                        fill.setScaleY(frac);
                    }
                });
            }
        }

        boolean alreadyActive = hud.getVisibility() == View.VISIBLE
                && Boolean.TRUE.equals(hud.getTag(R.id.media_gesture_hud));
        if (!alreadyActive) {
            hud.setTag(R.id.media_gesture_hud, Boolean.TRUE);
            hud.animate().cancel();
            hud.setVisibility(View.VISIBLE);
            if (MotionSpec.isReducedMotion(ctx)) {
                hud.setAlpha(1f);
                hud.setScaleX(1f);
                hud.setScaleY(1f);
                hud.setTranslationX(0f);
            } else {
                float slideX = ThemeHelper.dp(ctx, isBrightness ? 12f : -12f);
                hud.setAlpha(0f);
                hud.setScaleX(0.94f);
                hud.setScaleY(0.94f);
                hud.setTranslationX(slideX);
                hud.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .translationX(0f)
                        .setDuration(130L)
                        .setInterpolator(MotionSpec.EMPHASIZED_DECEL)
                        .withLayer()
                        .setListener(null)
                        .start();
            }
        }
    }

    public static void hideGestureHud(Activity ctx, View root) {
        if (root == null) return;
        View hud = root.findViewById(R.id.media_gesture_hud);
        if (hud == null || hud.getVisibility() != View.VISIBLE) return;
        hud.setTag(R.id.media_gesture_hud, Boolean.FALSE);
        hud.animate().cancel();
        if (ctx != null && MotionSpec.isReducedMotion(ctx)) {
            hud.setVisibility(View.GONE);
            hud.setAlpha(1f);
            return;
        }
        hud.animate()
                .alpha(0f)
                .scaleX(0.94f)
                .scaleY(0.94f)
                .setDuration(160L)
                .setInterpolator(MotionSpec.EMPHASIZED_ACCEL)
                .withLayer()
                .withEndAction(() -> {
                    if (!Boolean.TRUE.equals(hud.getTag(R.id.media_gesture_hud))) {
                        hud.setVisibility(View.GONE);
                        hud.setAlpha(1f);
                        hud.setScaleX(1f);
                        hud.setScaleY(1f);
                        hud.setTranslationX(0f);
                    }
                })
                .start();
    }

    /**
     * Applies stable window & display-cutout insets cleanly:
     * - Audio mode: pads chromeRoot directly so album-art & controls stay safely inset.
     * - Video mode: keeps chromeRoot edge-to-edge (zero padding) so the top gradient scrim flows
     *   seamlessly behind the status bar & camera cutout with zero hard seam, while padding
     *   media_top_bar and symmetrically centering media_bottom_bar clear of cutouts & nav bars.
     */
    public static void applyChromeInsets(Activity ctx, View root, boolean isAudio,
                                         int l, int t, int r, int b) {
        if (ctx == null || root == null) return;
        View chromeRoot = root.findViewById(R.id.media_chrome_root);
        if (chromeRoot == null) return;

        int[] cached = new int[]{l, t, r, b};
        chromeRoot.setTag(R.id.media_chrome_root, cached);

        if (isAudio) {
            if (chromeRoot.getPaddingLeft() != l || chromeRoot.getPaddingTop() != t
                    || chromeRoot.getPaddingRight() != r || chromeRoot.getPaddingBottom() != b) {
                chromeRoot.setPadding(l, t, r, b);
            }
            return;
        }

        // Video mode: edge-to-edge chromeRoot so top scrim never shows a status-bar/cutout seam
        if (chromeRoot.getPaddingLeft() != 0 || chromeRoot.getPaddingTop() != 0
                || chromeRoot.getPaddingRight() != 0 || chromeRoot.getPaddingBottom() != 0) {
            chromeRoot.setPadding(0, 0, 0, 0);
        }

        applyVideoInsetGeometry(ctx, root, l, t, r, b);
    }

    private static void applyVideoInsetGeometry(Activity ctx, View root, int l, int t, int r, int b) {
        boolean isLand = ctx.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int side = Math.max(l, r);

        View topBar = root.findViewById(R.id.media_top_bar);
        if (topBar != null) {
            int pH = side + ThemeHelper.dp(ctx, 16f);
            int pTop = t + ThemeHelper.dp(ctx, isLand ? 8f : 12f);
            int pBot = ThemeHelper.dp(ctx, isLand ? 10f : 12f);
            if (topBar.getPaddingLeft() != pH || topBar.getPaddingTop() != pTop
                    || topBar.getPaddingRight() != pH || topBar.getPaddingBottom() != pBot) {
                topBar.setPadding(pH, pTop, pH, pBot);
            }
        }

        View bottomBar = root.findViewById(R.id.media_bottom_bar);
        if (bottomBar != null && bottomBar.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams blp = (ViewGroup.MarginLayoutParams) bottomBar.getLayoutParams();
            int hm = side + ThemeHelper.dp(ctx, isLand ? 24f : 16f);
            int bm = b + ThemeHelper.dp(ctx, isLand ? 8f : 22f);
            if (blp.getMarginStart() != hm || blp.getMarginEnd() != hm || blp.bottomMargin != bm) {
                blp.setMarginStart(hm);
                blp.setMarginEnd(hm);
                blp.bottomMargin = bm;
                bottomBar.setLayoutParams(blp);
            }
        }

        View btnUnlock = root.findViewById(R.id.btn_media_unlock);
        if (btnUnlock != null && btnUnlock.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams ulp = (ViewGroup.MarginLayoutParams) btnUnlock.getLayoutParams();
            int bm = b + ThemeHelper.dp(ctx, 28f);
            if (ulp.bottomMargin != bm) {
                ulp.bottomMargin = bm;
                btnUnlock.setLayoutParams(ulp);
            }
        }

        View subtitle = root.findViewById(R.id.tv_media_subtitle);
        if (subtitle != null && subtitle.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams slp = (ViewGroup.MarginLayoutParams) subtitle.getLayoutParams();
            int sbm = b + ThemeHelper.dp(ctx, isLand ? 142f : 250f);
            if (slp.bottomMargin != sbm) {
                slp.bottomMargin = sbm;
                subtitle.setLayoutParams(slp);
            }
        }
    }

    /**
     * Adapts Video Player top bar, floating bottom dock, transport controls, utility pills,
     * gesture HUD margin, and subtitle placement cleanly for Landscape vs Portrait.
     */
    public static void applyOrientationLayout(Activity ctx, View root, boolean isAudio, String currentPath) {
        if (ctx == null || root == null || isAudio) return;
        boolean isLand = ctx.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        boolean darkVid = ThemeHelper.isNightActive(ctx);
        int vidInk = darkVid ? ctx.getColor(R.color.fy_theater_ink) : ctx.getColor(R.color.text_primary);

        View chromeRoot = root.findViewById(R.id.media_chrome_root);
        int[] cachedInsets = (chromeRoot != null && chromeRoot.getTag(R.id.media_chrome_root) instanceof int[])
                ? (int[]) chromeRoot.getTag(R.id.media_chrome_root)
                : new int[]{0, 0, 0, 0};

        TextView tvTopTitle = root.findViewById(R.id.tv_media_top_title);
        View bottomBar = root.findViewById(R.id.media_bottom_bar);
        View seekBar = root.findViewById(R.id.sb_media_seek);
        View transportRow = root.findViewById(R.id.audio_transport_row);
        View playWrap = root.findViewById(R.id.btn_audio_play_wrap);
        ImageView ivPlay = root.findViewById(R.id.btn_audio_play);
        View btnPrev = root.findViewById(R.id.btn_audio_prev);
        View btnNext = root.findViewById(R.id.btn_audio_next);
        View btnRew = root.findViewById(R.id.btn_audio_rew);
        View btnFwd = root.findViewById(R.id.btn_audio_fwd);
        View ivRew = root.findViewById(R.id.iv_audio_rew);
        View ivFwd = root.findViewById(R.id.iv_audio_fwd);
        ViewGroup utilRow = root.findViewById(R.id.media_utility_row);

        applyVideoInsetGeometry(ctx, root, cachedInsets[0], cachedInsets[1], cachedInsets[2], cachedInsets[3]);

        int topBtnSize = ThemeHelper.dp(ctx, isLand ? 40f : 44f);
        int[] topBtnIds = {R.id.btn_media_back, R.id.btn_media_pip, R.id.btn_media_share, R.id.btn_media_more};
        for (int id : topBtnIds) {
            View b = root.findViewById(id);
            if (b != null && b.getLayoutParams() != null) {
                b.getLayoutParams().width = topBtnSize;
                b.getLayoutParams().height = topBtnSize;
                b.requestLayout();
            }
        }

        if (tvTopTitle != null) {
            if (isLand && currentPath != null) {
                String nm = new File(currentPath).getName();
                int dot = nm.lastIndexOf('.');
                tvTopTitle.setText(dot > 0 ? nm.substring(0, dot) : nm);
                tvTopTitle.setTextColor(vidInk);
                tvTopTitle.setTextSize(14f);
                tvTopTitle.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                tvTopTitle.setVisibility(View.VISIBLE);
            } else {
                tvTopTitle.setText("");
                tvTopTitle.setVisibility(View.INVISIBLE);
            }
        }

        if (bottomBar != null) {
            bottomBar.setPadding(
                    ThemeHelper.dp(ctx, isLand ? 14f : 16f),
                    ThemeHelper.dp(ctx, isLand ? 8f : 18f),
                    ThemeHelper.dp(ctx, isLand ? 14f : 16f),
                    ThemeHelper.dp(ctx, isLand ? 8f : 16f));
        }

        if (seekBar != null && seekBar.getLayoutParams() != null) {
            seekBar.getLayoutParams().height = ThemeHelper.dp(ctx, isLand ? 20f : 28f);
            seekBar.requestLayout();
        }

        if (transportRow != null && transportRow.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams tlp = (ViewGroup.MarginLayoutParams) transportRow.getLayoutParams();
            tlp.topMargin = ThemeHelper.dp(ctx, isLand ? 4f : 14f);
            transportRow.setLayoutParams(tlp);
        }

        if (playWrap != null && playWrap.getLayoutParams() != null) {
            playWrap.getLayoutParams().width = ThemeHelper.dp(ctx, isLand ? 58f : 88f);
            playWrap.getLayoutParams().height = ThemeHelper.dp(ctx, isLand ? 40f : 76f);
            playWrap.requestLayout();
        }
        if (ivPlay != null && ivPlay.getLayoutParams() != null) {
            int pIcon = ThemeHelper.dp(ctx, isLand ? 24f : 36f);
            ivPlay.getLayoutParams().width = pIcon;
            ivPlay.getLayoutParams().height = pIcon;
            ivPlay.requestLayout();
        }
        int navSz = ThemeHelper.dp(ctx, isLand ? 38f : 56f);
        if (btnPrev != null && btnPrev.getLayoutParams() != null) {
            btnPrev.getLayoutParams().width = navSz;
            btnPrev.getLayoutParams().height = navSz;
            btnPrev.requestLayout();
        }
        if (btnNext != null && btnNext.getLayoutParams() != null) {
            btnNext.getLayoutParams().width = navSz;
            btnNext.getLayoutParams().height = navSz;
            btnNext.requestLayout();
        }
        int skipSz = ThemeHelper.dp(ctx, isLand ? 36f : 52f);
        if (btnRew != null && btnRew.getLayoutParams() != null) {
            btnRew.getLayoutParams().width = skipSz;
            btnRew.getLayoutParams().height = skipSz;
            btnRew.requestLayout();
        }
        if (btnFwd != null && btnFwd.getLayoutParams() != null) {
            btnFwd.getLayoutParams().width = skipSz;
            btnFwd.getLayoutParams().height = skipSz;
            btnFwd.requestLayout();
        }
        int skipIconSz = ThemeHelper.dp(ctx, isLand ? 24f : 27f);
        if (ivRew != null && ivRew.getLayoutParams() != null) {
            ivRew.getLayoutParams().width = skipIconSz;
            ivRew.getLayoutParams().height = skipIconSz;
            ivRew.requestLayout();
        }
        if (ivFwd != null && ivFwd.getLayoutParams() != null) {
            ivFwd.getLayoutParams().width = skipIconSz;
            ivFwd.getLayoutParams().height = skipIconSz;
            ivFwd.requestLayout();
        }

        if (utilRow != null) {
            int uH = ThemeHelper.dp(ctx, isLand ? 36f : 52f);
            if (utilRow.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams ulp = (ViewGroup.MarginLayoutParams) utilRow.getLayoutParams();
                ulp.height = uH;
                ulp.topMargin = ThemeHelper.dp(ctx, isLand ? 6f : 16f);
                utilRow.setLayoutParams(ulp);
            }
            for (int i = 0; i < utilRow.getChildCount(); i++) {
                View ch = utilRow.getChildAt(i);
                if (ch.getLayoutParams() != null) {
                    ch.getLayoutParams().height = uH;
                    ch.requestLayout();
                }
            }
        }

        View gestureTrack = root.findViewById(R.id.gesture_hud_track);
        if (gestureTrack != null && gestureTrack.getLayoutParams() != null) {
            int trackH = ThemeHelper.dp(ctx, isLand ? 96f : 124f);
            if (gestureTrack.getLayoutParams().height != trackH) {
                gestureTrack.getLayoutParams().height = trackH;
                gestureTrack.requestLayout();
            }
        }
    }

    /**
     * Smoothly glides subtitles down when video controls auto-hide and back up when controls appear.
     */
    public static void updateSubtitlePosition(Activity ctx, View root, boolean chromeVisible, boolean animate) {
        if (ctx == null || root == null) return;
        View subtitle = root.findViewById(R.id.tv_media_subtitle);
        if (subtitle == null) return;
        boolean isLand = ctx.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        float downShift = chromeVisible ? 0f : ThemeHelper.dp(ctx, isLand ? 112f : 196f);
        subtitle.animate().cancel();
        if (animate && !MotionSpec.isReducedMotion(ctx)) {
            subtitle.animate()
                    .translationY(downShift)
                    .setDuration(chromeVisible ? 220L : 240L)
                    .setInterpolator(chromeVisible ? MotionSpec.EMPHASIZED_DECEL : MotionSpec.EMPHASIZED_ACCEL)
                    .start();
        } else {
            subtitle.setTranslationY(downShift);
        }
    }

    // ==================== SCREEN 12: IMAGE VIEWER CHROME & FILMSTRIP ====================
    public static void bindImageViewerChrome(Activity ctx, View root, List<String> paths, int index,
                                             OnIndexSelected onThumbSelected,
                                             Runnable onVault, Runnable onDelete) {
        if (ctx == null || root == null || paths == null || index < 0 || index >= paths.size()) return;
        // img_top_bar inset is already handled cleanly by ThemeHelper.applyOverlayBarInsets (zero double-padding)

        String curPath = paths.get(index);
        File f = new File(curPath);

        TextView tvTitle = root.findViewById(R.id.tv_img_title);
        TextView tvSub = root.findViewById(R.id.tv_img_subtitle);
        if (tvTitle != null) {
            tvTitle.setText("");
            tvTitle.setVisibility(View.GONE);
        }
        if (tvSub != null) {
            tvSub.setText("");
            tvSub.setVisibility(View.GONE);
        }

        // Wire Safe folder & Delete in 5-action dock
        View btnVault = root.findViewById(R.id.btn_img_vault);
        if (btnVault != null) {
            ThemeHelper.applyPressScale(btnVault);
            btnVault.setOnClickListener(v -> {
                if (onVault != null) onVault.run();
            });
        }
        View btnDelete = root.findViewById(R.id.btn_img_delete);
        if (btnDelete != null) {
            ThemeHelper.applyPressScale(btnDelete);
            btnDelete.setOnClickListener(v -> {
                if (onDelete != null) onDelete.run();
            });
        }

        // Populate bottom thumbnail filmstrip (up to 15 items centered around active index)
        LinearLayout strip = root.findViewById(R.id.img_filmstrip_container);
        HorizontalScrollView hsv = root.findViewById(R.id.hsv_img_filmstrip);
        if (strip == null) return;
        strip.removeAllViews();

        if (paths.size() <= 1) {
            if (hsv != null) hsv.setVisibility(View.GONE);
            return;
        }
        if (hsv != null) hsv.setVisibility(View.VISIBLE);

        int half = 7;
        int start = Math.max(0, index - half);
        int end = Math.min(paths.size() - 1, index + half);
        int gap = ThemeHelper.dp(ctx, 5f);
        int rad = ThemeHelper.dp(ctx, 14f);

        View activeThumbView = null;
        for (int i = start; i <= end; i++) {
            final int targetIdx = i;
            final boolean active = (i == index);
            String p = paths.get(i);
            File tf = new File(p);

            FrameLayout box = new FrameLayout(ctx);
            int w = ThemeHelper.dp(ctx, active ? 56f : 42f);
            int h = ThemeHelper.dp(ctx, active ? 60f : 52f);
            box.setBackgroundColor(ctx.getColor(R.color.fy_media_placeholder));
            box.setAlpha(active ? 1f : 0.65f);
            clipRounded(box, rad);

            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            FileItem fi = new FileItem(tf.getName(), p, tf.length(), tf.lastModified(), false, "image/*", 0);
            ThumbnailLoader.load(ctx, fi, iv, R.drawable.ic_fl_image);
            box.addView(iv, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

            if (active) {
                activeThumbView = box;
                View border = new View(ctx);
                border.setBackgroundResource(R.drawable.bg_fy_thumb_active_14);
                box.addView(border, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            }

            box.setOnClickListener(v -> {
                if (onThumbSelected != null && targetIdx != index) onThumbSelected.onSelect(targetIdx);
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
            if (i > start) lp.setMarginStart(gap);
            strip.addView(box, lp);
        }
        if (hsv != null && activeThumbView != null) {
            final View targetView = activeThumbView;
            hsv.post(() -> {
                int centerOffset = targetView.getLeft() - (hsv.getWidth() - targetView.getWidth()) / 2;
                hsv.scrollTo(Math.max(0, centerOffset), 0);
            });
        }
    }

    private static String formatRelativeDay(long ts) {
        if (ts <= 0L) return "Today";
        Calendar now = Calendar.getInstance();
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(ts);
        if (now.get(Calendar.YEAR) == cal.get(Calendar.YEAR)
                && now.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR)) {
            return "Today";
        }
        if (now.get(Calendar.YEAR) == cal.get(Calendar.YEAR)
                && now.get(Calendar.DAY_OF_YEAR) - 1 == cal.get(Calendar.DAY_OF_YEAR)) {
            return "Yesterday";
        }
        return new SimpleDateFormat("d MMM", Locale.US).format(cal.getTime());
    }

    private static void tintFirstIcon(View v, int color) {
        if (v == null) return;
        if (v instanceof ImageView) {
            ((ImageView) v).setColorFilter(color);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View ch = vg.getChildAt(i);
                if (ch instanceof ImageView) {
                    ((ImageView) ch).setColorFilter(color);
                    return;
                }
            }
        }
    }

    private static void clipRounded(View v, final int radiusPx) {
        v.setClipToOutline(true);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
    }

    private static void showUpNextQueueSheet(Activity ctx, List<String> playlist, int currentIndex,
                                             java.util.function.IntConsumer onSelectIndex) {
        if (ctx == null || playlist == null || playlist.isEmpty()) return;
        final android.app.Dialog[] sheetRef = new android.app.Dialog[1];
        int dp12 = ThemeHelper.dp(ctx, 12f);
        int dp10 = ThemeHelper.dp(ctx, 10f);
        int dp8 = ThemeHelper.dp(ctx, 8f);
        int dp42 = ThemeHelper.dp(ctx, 42f);
        int accent = AccentPalette.getAccentColor(ctx);
        int softBg = AccentPalette.getSoftBg(ctx);
        int textPri = ctx.getColor(R.color.text_primary);
        int textSec = ctx.getColor(R.color.text_secondary);
        int catAudio = ctx.getColor(R.color.cat_audio);
        int catAudioBg = ctx.getColor(R.color.cat_audio_bg);

        android.graphics.Typeface exoBold = android.graphics.Typeface.create(
                ctx.getResources().getFont(R.font.exo2_bold), android.graphics.Typeface.NORMAL);
        android.graphics.Typeface exoSemi = android.graphics.Typeface.create(
                ctx.getResources().getFont(R.font.exo2_semibold), android.graphics.Typeface.NORMAL);
        android.graphics.Typeface exoReg = android.graphics.Typeface.create(
                ctx.getResources().getFont(R.font.exo2), android.graphics.Typeface.NORMAL);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        // KoshBottomSheet already provides 16dp horizontal & 20dp bottom padding
        root.setPadding(0, ThemeHelper.dp(ctx, 2f), 0, 0);

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        header.setPadding(ThemeHelper.dp(ctx, 4f), 0, ThemeHelper.dp(ctx, 4f), dp12);

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText("Up next");
        tvTitle.setTextColor(textPri);
        tvTitle.setTextSize(17.5f);
        tvTitle.setTypeface(exoBold);
        header.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvCount = new TextView(ctx);
        tvCount.setText(playlist.size() + (playlist.size() == 1 ? " track" : " tracks"));
        tvCount.setTextColor(accent);
        tvCount.setTextSize(12f);
        tvCount.setTypeface(exoSemi);
        tvCount.setBackground(com.filey.manager.util.FileyThemeEngine.rounded(ctx, softBg, 14f));
        tvCount.setPadding(dp10, ThemeHelper.dp(ctx, 4f), dp10, ThemeHelper.dp(ctx, 4f));
        header.addView(tvCount);
        root.addView(header);

        android.widget.ScrollView sv = new android.widget.ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        sv.setHorizontalScrollBarEnabled(false);

        LinearLayout listCol = new LinearLayout(ctx);
        listCol.setOrientation(LinearLayout.VERTICAL);
        listCol.setPadding(0, ThemeHelper.dp(ctx, 2f), 0, ThemeHelper.dp(ctx, 4f));

        final View[] currentRowRef = new View[1];
        for (int i = 0; i < playlist.size(); i++) {
            final int idx = i;
            String p = playlist.get(i);
            File f = new File(p);
            String nm = f.getName();
            int dot = nm.lastIndexOf('.');
            String cleanName = dot > 0 ? nm.substring(0, dot) : nm;
            String ext = (dot > 0 && dot + 1 < nm.length())
                    ? nm.substring(dot + 1).toUpperCase(Locale.US) : "";
            boolean isCur = (i == currentIndex);

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(dp10, ThemeHelper.dp(ctx, 8f), dp10, ThemeHelper.dp(ctx, 8f));
            if (isCur) {
                row.setBackground(com.filey.manager.util.FileyThemeEngine.rounded(ctx, softBg, 18f));
                currentRowRef[0] = row;
            }

            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            int pad = ThemeHelper.dp(ctx, 10f);
            iv.setPadding(pad, pad, pad, pad);
            iv.setBackground(com.filey.manager.util.FileyThemeEngine.rounded(ctx, catAudioBg, 12f));
            clipRounded(iv, ThemeHelper.dp(ctx, 12f));
            iv.setImageResource(R.drawable.ic_fl_music);
            iv.setColorFilter(catAudio);
            NativeMediaEngine.loadAudioArtworkAsync(p, bmp -> {
                if (bmp != null && !bmp.isRecycled()) {
                    iv.setPadding(0, 0, 0, 0);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    iv.clearColorFilter();
                    iv.setImageBitmap(bmp);
                }
            });
            row.addView(iv, new LinearLayout.LayoutParams(dp42, dp42));

            LinearLayout textCol = new LinearLayout(ctx);
            textCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.setMarginStart(dp12);
            tlp.setMarginEnd(dp8);

            TextView tvName = new TextView(ctx);
            tvName.setText(cleanName);
            tvName.setTextColor(isCur ? accent : textPri);
            tvName.setTextSize(14f);
            tvName.setTypeface(isCur ? exoBold : exoSemi);
            tvName.setSingleLine(true);
            tvName.setEllipsize(android.text.TextUtils.TruncateAt.END);
            textCol.addView(tvName);

            TextView tvSub = new TextView(ctx);
            tvSub.setText(isCur ? "Now playing" : (ext.isEmpty() ? com.filey.manager.util.FormatUtils.formatSize(f.length()) : ext + " · " + com.filey.manager.util.FormatUtils.formatSize(f.length())));
            tvSub.setTextColor(isCur ? accent : textSec);
            tvSub.setTextSize(11.5f);
            tvSub.setTypeface(isCur ? exoSemi : exoReg);
            tvSub.setSingleLine(true);
            textCol.addView(tvSub);
            row.addView(textCol, tlp);

            if (isCur) {
                ImageView ivPlaying = new ImageView(ctx);
                ivPlaying.setImageResource(R.drawable.ic_fl_music);
                ivPlaying.setColorFilter(accent);
                row.addView(ivPlaying, new LinearLayout.LayoutParams(
                        ThemeHelper.dp(ctx, 18f), ThemeHelper.dp(ctx, 18f)));
            }

            ThemeHelper.applyPressScale(row);
            row.setOnClickListener(v -> {
                if (sheetRef[0] != null) sheetRef[0].dismiss();
                onSelectIndex.accept(idx);
            });
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rowLp.topMargin = ThemeHelper.dp(ctx, 2f);
            listCol.addView(row, rowLp);
        }
        sv.addView(listCol);
        int maxH = Math.round(ctx.getResources().getDisplayMetrics().heightPixels * 0.56f);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));
        if (currentRowRef[0] != null) {
            sv.post(() -> {
                int y = Math.max(0, currentRowRef[0].getTop() - ThemeHelper.dp(ctx, 96f));
                sv.scrollTo(0, y);
            });
        }
        sheetRef[0] = com.filey.manager.ui.view.KoshBottomSheet.create(ctx, root);
        sheetRef[0].show();
    }
}
