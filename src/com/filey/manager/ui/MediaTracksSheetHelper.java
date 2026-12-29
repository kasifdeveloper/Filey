package com.filey.manager.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.filey.manager.R;
import com.filey.manager.engine.NativeMediaEngine;
import com.filey.manager.ui.view.KoshBottomSheet;
import com.filey.manager.util.AccentPalette;
import com.filey.manager.util.ThemeHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * HTML M3 Expressive KoshBottomSheet for switching Audio Tracks, Embedded Subtitles,
 * and auto-detected sibling .srt subtitle files on NativeMediaEngine.
 */
public final class MediaTracksSheetHelper {

    public interface OnSubtitleCleared {
        void onCleared();
    }

    private MediaTracksSheetHelper() {}

    public static void show(Activity activity, NativeMediaEngine engine, String mediaPath, OnSubtitleCleared onCleared) {
        if (activity == null || engine == null) return;

        int accent = AccentPalette.getAccentColor(activity);
        int textPrimary = activity.getColor(R.color.text_primary);
        int textSecondary = activity.getColor(R.color.text_secondary);

        ScrollView scroll = new ScrollView(activity);
        scroll.setOverScrollMode(ScrollView.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, ThemeHelper.dp(activity, 2f), 0, ThemeHelper.dp(activity, 8f));
        scroll.addView(root);

        // Expressive tonal header card with Dual-Tone audio icon
        LinearLayout headerCard = new LinearLayout(activity);
        headerCard.setOrientation(LinearLayout.HORIZONTAL);
        headerCard.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable hBg = new GradientDrawable();
        hBg.setColor(activity.getColor(R.color.fy_pill));
        hBg.setCornerRadius(ThemeHelper.dp(activity, 24f));
        headerCard.setBackground(hBg);
        headerCard.setPadding(ThemeHelper.dp(activity, 14f), ThemeHelper.dp(activity, 12f),
                ThemeHelper.dp(activity, 14f), ThemeHelper.dp(activity, 12f));

        FrameLayout badge = new FrameLayout(activity);
        GradientDrawable bBg = new GradientDrawable();
        bBg.setColor(com.filey.manager.util.AccentPalette.getHeroContainer(activity));
        bBg.setCornerRadius(ThemeHelper.dp(activity, 16f));
        badge.setBackground(bBg);
        ImageView ivHead = new ImageView(activity);
        ivHead.setImageResource(R.drawable.ic_fl_music);
        badge.addView(ivHead, new FrameLayout.LayoutParams(
                ThemeHelper.dp(activity, 24f), ThemeHelper.dp(activity, 24f), Gravity.CENTER));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ThemeHelper.dp(activity, 46f), ThemeHelper.dp(activity, 46f));
        blp.rightMargin = ThemeHelper.dp(activity, 14f);
        headerCard.addView(badge, blp);

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView header = new TextView(activity);
        header.setText("Audio & Subtitles");
        header.setTextColor(textPrimary);
        header.setTextSize(17f);
        header.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleCol.addView(header);

        TextView sub = new TextView(activity);
        sub.setText("Switch audio language or captions");
        sub.setTextColor(textSecondary);
        sub.setTextSize(12.5f);
        sub.setPadding(0, ThemeHelper.dp(activity, 2f), 0, 0);
        titleCol.addView(sub);
        headerCard.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = ThemeHelper.dp(activity, 12f);
        root.addView(headerCard, hlp);

        final Dialog sheet = KoshBottomSheet.create(activity, scroll);

        // --- Audio Tracks Section ---
        List<NativeMediaEngine.TrackItem> audioTracks = engine.getAudioTracks();
        int selectedAudio = engine.getSelectedTrack(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO);
        addSectionTitle(activity, root, "AUDIO TRACKS", textSecondary);

        if (audioTracks.isEmpty()) {
            addOptionRow(activity, root, R.drawable.ic_fl_vol, "Default audio track", true, accent, textPrimary, sheet::dismiss);
        } else {
            for (NativeMediaEngine.TrackItem t : audioTracks) {
                boolean active = (t.index == selectedAudio);
                addOptionRow(activity, root, R.drawable.ic_fl_vol, t.label, active, accent, textPrimary, () -> {
                    if (engine.selectTrack(t.index)) {
                        Toast.makeText(activity, t.label, Toast.LENGTH_SHORT).show();
                    }
                    sheet.dismiss();
                });
            }
        }

        // --- Subtitles Section ---
        List<NativeMediaEngine.TrackItem> subTracks = engine.getSubtitleTracks();
        int selectedSub = engine.getSelectedTrack(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_SUBTITLE);
        if (selectedSub < 0) selectedSub = engine.getSelectedTrack(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT);
        final int activeSubIdx = selectedSub;

        addSectionTitle(activity, root, "SUBTITLES", textSecondary);
        addOptionRow(activity, root, R.drawable.ic_fl_close, "Off", activeSubIdx < 0, accent, textPrimary, () -> {
            if (activeSubIdx >= 0) engine.deselectTrack(activeSubIdx);
            if (onCleared != null) onCleared.onCleared();
            Toast.makeText(activity, "Subtitles off", Toast.LENGTH_SHORT).show();
            sheet.dismiss();
        });

        for (NativeMediaEngine.TrackItem st : subTracks) {
            boolean active = (st.index == activeSubIdx);
            addOptionRow(activity, root, R.drawable.ic_fl_cc, st.label, active, accent, textPrimary, () -> {
                if (engine.selectTrack(st.index)) {
                    Toast.makeText(activity, st.label, Toast.LENGTH_SHORT).show();
                }
                sheet.dismiss();
            });
        }

        // --- Auto-detect sibling .srt files in the same folder ---
        List<File> srtFiles = findSiblingSrtFiles(mediaPath);
        if (!srtFiles.isEmpty()) {
            addSectionTitle(activity, root, "EXTERNAL SUBTITLES", textSecondary);
            for (File srt : srtFiles) {
                addOptionRow(activity, root, R.drawable.ic_fl_cc, srt.getName(), false, accent, textPrimary, () -> {
                    if (engine.addExternalSrt(srt.getAbsolutePath())) {
                        Toast.makeText(activity, "Loaded: " + srt.getName(), Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(activity, "Could not load subtitle", Toast.LENGTH_SHORT).show();
                    }
                    sheet.dismiss();
                });
            }
        }

        sheet.show();
    }

    private static List<File> findSiblingSrtFiles(String mediaPath) {
        List<File> out = new ArrayList<>();
        if (mediaPath == null) return out;
        try {
            File parent = new File(mediaPath).getParentFile();
            if (parent == null || !parent.isDirectory()) return out;
            File[] files = parent.listFiles();
            if (files == null) return out;
            for (File f : files) {
                if (f != null && f.isFile() && f.getName().toLowerCase(Locale.US).endsWith(".srt")) {
                    out.add(f);
                    if (out.size() >= 8) break;
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static void addSectionTitle(Activity a, LinearLayout root, String label, int color) {
        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTextColor(color);
        tv.setTextSize(11f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setLetterSpacing(0.08f);
        tv.setPadding(ThemeHelper.dp(a, 4f), ThemeHelper.dp(a, 10f), 0, ThemeHelper.dp(a, 6f));
        root.addView(tv);
    }

    private static void addOptionRow(Activity a, LinearLayout root, int iconRes, String label, boolean selected,
                                     int accent, int textPrimary, Runnable onClick) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(ThemeHelper.dp(a, 12f), 0, ThemeHelper.dp(a, 14f), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(a, 54f));
        lp.bottomMargin = ThemeHelper.dp(a, 8f);
        row.setLayoutParams(lp);

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(ThemeHelper.dp(a, 20f));
        bg.setColor(selected ? com.filey.manager.util.AccentPalette.getHeroContainer(a) : a.getColor(R.color.fy_pill));
        row.setBackground(bg);

        int fg = selected ? a.getColor(R.color.fy_hero_text) : textPrimary;

        FrameLayout iw = new FrameLayout(a);
        GradientDrawable iwBg = new GradientDrawable();
        iwBg.setCornerRadius(ThemeHelper.dp(a, 12f));
        iwBg.setColor((fg & 0x00FFFFFF) | 0x1A000000);
        iw.setBackground(iwBg);
        ImageView iv = new ImageView(a);
        iv.setImageResource(iconRes);
        iv.setColorFilter(fg);
        iw.addView(iv, new FrameLayout.LayoutParams(
                ThemeHelper.dp(a, 18f), ThemeHelper.dp(a, 18f), Gravity.CENTER));
        row.addView(iw, new LinearLayout.LayoutParams(ThemeHelper.dp(a, 34f), ThemeHelper.dp(a, 34f)));

        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTextColor(fg);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.create("sans-serif-medium", selected ? Typeface.BOLD : Typeface.NORMAL));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = ThemeHelper.dp(a, 12f);
        row.addView(tv, tlp);

        if (selected) {
            ImageView chk = new ImageView(a);
            chk.setImageResource(R.drawable.ic_fl_check);
            chk.setColorFilter(fg);
            row.addView(chk, new LinearLayout.LayoutParams(ThemeHelper.dp(a, 18f), ThemeHelper.dp(a, 18f)));
        }

        ThemeHelper.applyPressScale(row);
        row.setOnClickListener(v -> onClick.run());
        root.addView(row);
    }
}
