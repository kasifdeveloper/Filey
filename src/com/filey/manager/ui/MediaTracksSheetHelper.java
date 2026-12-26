package com.filey.manager.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.view.Gravity;
import android.view.ViewGroup;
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
 * Flagship KoshBottomSheet for switching Audio Tracks, Embedded Subtitles,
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
        int padH = ThemeHelper.dp(activity, 20f);
        int padV = ThemeHelper.dp(activity, 12f);

        ScrollView scroll = new ScrollView(activity);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(padH, ThemeHelper.dp(activity, 8f), padH, ThemeHelper.dp(activity, 20f));
        scroll.addView(root);

        TextView header = new TextView(activity);
        header.setText("Audio & Subtitles");
        header.setTextColor(textPrimary);
        header.setTextSize(17f);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setPadding(0, ThemeHelper.dp(activity, 4f), 0, ThemeHelper.dp(activity, 10f));
        root.addView(header);

        final Dialog sheet = KoshBottomSheet.create(activity, scroll);

        // --- Audio Tracks Section ---
        List<NativeMediaEngine.TrackItem> audioTracks = engine.getAudioTracks();
        int selectedAudio = engine.getSelectedTrack(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO);
        addSectionTitle(activity, root, "Audio", textSecondary);

        if (audioTracks.isEmpty()) {
            addEmptyRow(activity, root, "Default audio track", textSecondary);
        } else {
            for (NativeMediaEngine.TrackItem t : audioTracks) {
                boolean active = (t.index == selectedAudio);
                addOptionRow(activity, root, t.label, active, accent, textPrimary, padV, () -> {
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

        addSectionTitle(activity, root, "Subtitles", textSecondary);
        addOptionRow(activity, root, "Off", activeSubIdx < 0, accent, textPrimary, padV, () -> {
            if (activeSubIdx >= 0) engine.deselectTrack(activeSubIdx);
            if (onCleared != null) onCleared.onCleared();
            Toast.makeText(activity, "Subtitles off", Toast.LENGTH_SHORT).show();
            sheet.dismiss();
        });

        for (NativeMediaEngine.TrackItem st : subTracks) {
            boolean active = (st.index == activeSubIdx);
            addOptionRow(activity, root, st.label, active, accent, textPrimary, padV, () -> {
                if (engine.selectTrack(st.index)) {
                    Toast.makeText(activity, st.label, Toast.LENGTH_SHORT).show();
                }
                sheet.dismiss();
            });
        }

        // --- Auto-detect sibling .srt files in the same folder ---
        List<File> srtFiles = findSiblingSrtFiles(mediaPath);
        if (!srtFiles.isEmpty()) {
            addSectionTitle(activity, root, "External", textSecondary);
            for (File srt : srtFiles) {
                addOptionRow(activity, root, srt.getName(), false, accent, textPrimary, padV, () -> {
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
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setLetterSpacing(0.08f);
        tv.setPadding(0, ThemeHelper.dp(a, 10f), 0, ThemeHelper.dp(a, 4f));
        root.addView(tv);
    }

    private static void addEmptyRow(Activity a, LinearLayout root, String label, int color) {
        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTextColor(color);
        tv.setTextSize(13.5f);
        tv.setPadding(0, ThemeHelper.dp(a, 8f), 0, ThemeHelper.dp(a, 8f));
        root.addView(tv);
    }

    private static void addOptionRow(Activity a, LinearLayout root, String label, boolean selected,
                                     int accent, int textPrimary, int padV, Runnable onClick) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(ThemeHelper.dp(a, 12f), padV, ThemeHelper.dp(a, 12f), padV);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ThemeHelper.dp(a, 4f);
        row.setLayoutParams(lp);
        if (selected) {
            row.setBackgroundResource(R.drawable.bg_selected_row);
        }

        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTextColor(selected ? accent : textPrimary);
        tv.setTextSize(14.5f);
        tv.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tv);

        if (selected) {
            TextView badge = new TextView(a);
            badge.setText("Active");
            badge.setTextColor(accent);
            badge.setTextSize(12f);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(badge);
        }

        row.setOnClickListener(v -> onClick.run());
        root.addView(row);
    }
}
