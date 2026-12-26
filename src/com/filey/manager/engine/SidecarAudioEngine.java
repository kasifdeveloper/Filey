package com.filey.manager.engine;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaDataSource;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.PlaybackParams;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.Process;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java Audio Engine (Google Files / ExoPlayer pipeline):
 *  - Uses pure-Java MkvAudioExtractor for .mkv/.mka/.webm (bypasses AOSP MatroskaExtractor.cpp
 *    which silently skips A_EAC3 and A_AC3 tracks in MKV files)
 *  - Uses Android MediaExtractor for .mp4/.mov/.m4v containers with compressed packet fast-skip
 *  - Decodes via device MediaCodec (ALL_CODECS + bidirectional Dolby eac3/eac3-joc/ac3 fallback)
 *  - Supports both ENCODING_PCM_16BIT and ENCODING_PCM_FLOAT decoder outputs
 *  - Performs ITU-R BS.775 5.1/7.1 -> Stereo 16-bit PCM downmix into AudioTrack
 *  - Drift sync uses forward drop catch-up + 2.5s cooldown resync (zero infinite seek-flush loop!)
 */
public final class SidecarAudioEngine {

    public interface VideoClock {
        int getPositionMs();
        boolean isPlaying();
    }

    public interface StatusListener {
        void onAudioActive(String statusSummary);
        void onAudioFailed(String reason);
    }

    public static final class AudioTrackMeta {
        public final int extractorIndex;
        public final MkvAudioExtractor.MkvAudioTrack mkvTrack;
        public final String mime;
        public final String language;
        public final int channelCount;
        public final int sampleRate;
        public final String decoderName;
        public final String effectiveMime;
        public final String displayLabel;

        AudioTrackMeta(int extractorIndex, MkvAudioExtractor.MkvAudioTrack mkvTrack,
                       String mime, String language, int channelCount, int sampleRate,
                       String decoderName, String effectiveMime, String displayLabel) {
            this.extractorIndex = extractorIndex;
            this.mkvTrack = mkvTrack;
            this.mime = mime;
            this.language = language;
            this.channelCount = channelCount;
            this.sampleRate = sampleRate;
            this.decoderName = decoderName;
            this.effectiveMime = effectiveMime;
            this.displayLabel = displayLabel;
        }

        public boolean isDecodable() {
            return decoderName != null && !decoderName.isEmpty();
        }
    }

    public static final class ProbeResult {
        public final List<AudioTrackMeta> tracks;
        public final int firstDecodableIdx;
        public final boolean needsSidecar;
        public final boolean useMkvExtractor;
        public final String unsupportedCodecLabel;

        ProbeResult(List<AudioTrackMeta> tracks, int firstDecodableIdx,
                    boolean needsSidecar, boolean useMkvExtractor, String unsupportedCodecLabel) {
            this.tracks = tracks;
            this.firstDecodableIdx = firstDecodableIdx;
            this.needsSidecar = needsSidecar;
            this.useMkvExtractor = useMkvExtractor;
            this.unsupportedCodecLabel = unsupportedCodecLabel;
        }
    }

    private final String filePath;
    private final MediaDataSource dataSource;
    private final boolean ownsDataSource;
    private final VideoClock videoClock;
    private final StatusListener statusListener;
    private final List<AudioTrackMeta> tracks;
    private final boolean useMkvExtractor;

    private final Object stateLock = new Object();
    private volatile boolean playing = false;
    private volatile boolean muted = false;
    private volatile float speed = 1.0f;
    private volatile boolean released = false;
    private volatile int activeTrackListIdx;
    private volatile long pendingSeekUs = -1L;
    private volatile int pendingTrackSwitchListIdx = -1;
    private volatile String statusSummary = "Initializing...";

    private Thread workerThread;
    private volatile AudioTrack currentAudioTrack;

    private SidecarAudioEngine(String filePath, MediaDataSource dataSource,
                               boolean ownsDataSource,
                               List<AudioTrackMeta> tracks, int initialListIdx,
                               boolean useMkvExtractor, VideoClock videoClock,
                               StatusListener statusListener) {
        this.filePath = filePath;
        this.dataSource = dataSource;
        this.ownsDataSource = ownsDataSource;
        this.tracks = tracks;
        this.activeTrackListIdx = initialListIdx;
        this.useMkvExtractor = useMkvExtractor;
        this.videoClock = videoClock;
        this.statusListener = statusListener;
    }

    public static ProbeResult probe(String path, MediaDataSource dataSource) {
        if (dataSource != null && MkvAudioExtractor.isMkvDataSource(dataSource)) {
            ProbeResult mkvRes = probeMkv(MkvAudioExtractor.open(dataSource));
            if (mkvRes != null && !mkvRes.tracks.isEmpty()) {
                return mkvRes;
            }
        } else if (dataSource == null && path != null && MkvAudioExtractor.isMkvFile(path)) {
            ProbeResult mkvRes = probeMkv(MkvAudioExtractor.open(path));
            if (mkvRes != null && !mkvRes.tracks.isEmpty()) {
                return mkvRes;
            }
        }
        return probePlatformExtractor(path, dataSource);
    }

    private static ProbeResult probeMkv(MkvAudioExtractor mkv) {
        if (mkv == null) return null;
        try {
            List<MkvAudioExtractor.MkvAudioTrack> raw = mkv.getAudioTracks();
            List<AudioTrackMeta> out = new ArrayList<>(raw.size());
            int firstDecodable = -1;
            String unsupportedLabel = null;
            int num = 1;

            for (MkvAudioExtractor.MkvAudioTrack t : raw) {
                String lowerMime = t.mime != null ? t.mime.toLowerCase(Locale.US) : "";
                String[] resolved = resolveDecoder(lowerMime);
                String decoderName = resolved[0];
                String effectiveMime = resolved[1];

                String langLabel = formatLanguageLabel(t.language, t.name, num);
                String codecTag = friendlyCodec(lowerMime);
                String chTag = t.channelCount >= 6 ? " 5.1" : (t.channelCount == 1 ? " Mono" : "");
                String suffix = codecTag.isEmpty() ? "" : (" \u00B7 " + codecTag + chTag);
                if (decoderName == null) {
                    suffix += " (Unsupported)";
                    if (unsupportedLabel == null) {
                        unsupportedLabel = codecTag.isEmpty() ? lowerMime : codecTag;
                    }
                }
                String label = "Audio " + num + " \u00B7 " + langLabel + suffix;

                if (decoderName != null && firstDecodable < 0) {
                    firstDecodable = out.size();
                }
                out.add(new AudioTrackMeta(t.trackNumber, t, lowerMime, t.language,
                        t.channelCount, t.sampleRate, decoderName, effectiveMime, label));
                num++;
            }

            boolean needsSidecar = firstDecodable >= 0;
            return new ProbeResult(out, firstDecodable, needsSidecar, true, unsupportedLabel);
        } catch (Throwable ignored) {
            return null;
        } finally {
            mkv.release();
        }
    }

    private static ProbeResult probePlatformExtractor(String path, MediaDataSource dataSource) {
        List<AudioTrackMeta> out = new ArrayList<>();
        MediaExtractor ex = new MediaExtractor();
        ParcelFileDescriptor pfd = null;
        try {
            if (dataSource != null) {
                ex.setDataSource(dataSource);
            } else if (path != null) {
                File f = new File(path);
                if (!f.exists() || !f.canRead()) {
                    return new ProbeResult(out, -1, false, false, null);
                }
                try {
                    pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                    ex.setDataSource(pfd.getFileDescriptor());
                } catch (Throwable fdErr) {
                    if (pfd != null) {
                        try { pfd.close(); } catch (Throwable ignored) {}
                        pfd = null;
                    }
                    ex.setDataSource(path);
                }
            } else {
                return new ProbeResult(out, -1, false, false, null);
            }

            int count = ex.getTrackCount();
            int num = 1;
            int firstDecodable = -1;
            String unsupportedLabel = null;
            boolean complexAudio = false;

            for (int i = 0; i < count; i++) {
                MediaFormat fmt = ex.getTrackFormat(i);
                if (fmt == null) continue;
                String mime = fmt.containsKey(MediaFormat.KEY_MIME)
                        ? fmt.getString(MediaFormat.KEY_MIME) : null;
                if (mime == null || !mime.toLowerCase(Locale.US).startsWith("audio/")) continue;
                String lowerMime = mime.toLowerCase(Locale.US);

                String lang = fmt.containsKey(MediaFormat.KEY_LANGUAGE)
                        ? fmt.getString(MediaFormat.KEY_LANGUAGE) : null;
                int ch = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                        ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
                int sr = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                        ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 48000;

                String[] resolved = resolveDecoder(lowerMime);
                String decoderName = resolved[0];
                String effectiveMime = resolved[1];

                String langLabel = formatLanguageLabel(lang, null, num);
                String codecTag = friendlyCodec(lowerMime);
                String chTag = ch >= 6 ? " 5.1" : (ch == 1 ? " Mono" : "");
                String suffix = codecTag.isEmpty() ? "" : (" \u00B7 " + codecTag + chTag);
                if (decoderName == null) {
                    suffix += " (Unsupported)";
                    if (unsupportedLabel == null) {
                        unsupportedLabel = codecTag.isEmpty() ? lowerMime : codecTag;
                    }
                }
                String label = "Audio " + num + " \u00B7 " + langLabel + suffix;

                if (decoderName != null && firstDecodable < 0) {
                    firstDecodable = out.size();
                }
                if (ch > 2 || lowerMime.contains("eac3") || lowerMime.contains("ec-3")
                        || lowerMime.contains("ac3") || lowerMime.contains("ac-3")
                        || lowerMime.contains("dts") || lowerMime.contains("opus")
                        || lowerMime.contains("true-hd") || lowerMime.contains("flac")) {
                    complexAudio = true;
                }

                out.add(new AudioTrackMeta(i, null, lowerMime, lang, ch, sr, decoderName, effectiveMime, label));
                num++;
            }

            if (out.size() > 1) complexAudio = true;
            boolean needsSidecar = complexAudio && firstDecodable >= 0;
            return new ProbeResult(out, firstDecodable, needsSidecar, false, unsupportedLabel);
        } catch (Throwable ignored) {
            return new ProbeResult(out, -1, false, false, null);
        } finally {
            try { ex.release(); } catch (Throwable ignored) {}
            if (pfd != null) {
                try { pfd.close(); } catch (Throwable ignored) {}
            }
            // dataSource caller ki hai (NativeMediaEngine use khud close karta hai)
        }
    }

    private static String formatLanguageLabel(String lang, String trackName, int num) {
        if (lang != null && !lang.isEmpty() && !"und".equalsIgnoreCase(lang)) {
            String display = new Locale(lang).getDisplayLanguage(Locale.ENGLISH);
            if (display != null && !display.isEmpty() && !display.equalsIgnoreCase("und")) {
                return display;
            }
        }
        if (trackName != null && !trackName.trim().isEmpty()) {
            String clean = trackName.trim();
            return clean.length() > 24 ? clean.substring(0, 24) : clean;
        }
        return "Track " + num;
    }

    public static SidecarAudioEngine create(String path, MediaDataSource dataSource,
                                            ProbeResult probe, VideoClock clock,
                                            StatusListener listener) {
        return create(path, dataSource, false, probe, clock, listener);
    }

    public static SidecarAudioEngine create(String path, MediaDataSource dataSource,
                                            boolean ownsDataSource,
                                            ProbeResult probe, VideoClock clock,
                                            StatusListener listener) {
        if (probe == null || probe.firstDecodableIdx < 0 || probe.tracks.isEmpty()) return null;
        return new SidecarAudioEngine(path, dataSource, ownsDataSource, probe.tracks,
                probe.firstDecodableIdx, probe.useMkvExtractor, clock, listener);
    }

    public String getStatusSummary() {
        return statusSummary;
    }

    public void start() {
        synchronized (stateLock) {
            if (released) return;
            playing = true;
            if (workerThread == null) {
                workerThread = new Thread(this::runLoop, "FileySidecarAudio");
                workerThread.start();
            } else {
                AudioTrack at = currentAudioTrack;
                if (at != null) {
                    try {
                        if (at.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) at.play();
                    } catch (Throwable ignored) {}
                }
                stateLock.notifyAll();
            }
        }
    }

    public void pause() {
        synchronized (stateLock) {
            playing = false;
            AudioTrack at = currentAudioTrack;
            if (at != null) {
                try {
                    if (at.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) at.pause();
                } catch (Throwable ignored) {}
            }
            stateLock.notifyAll();
        }
    }

    public void seekToMs(int targetMs) {
        synchronized (stateLock) {
            pendingSeekUs = Math.max(0L, targetMs * 1000L);
            AudioTrack at = currentAudioTrack;
            if (at != null) {
                try {
                    at.pause();
                    at.flush();
                } catch (Throwable ignored) {}
            }
            stateLock.notifyAll();
        }
    }

    public void setMuted(boolean mute) {
        this.muted = mute;
        AudioTrack at = currentAudioTrack;
        if (at != null) {
            try { at.setVolume(mute ? 0f : 1f); } catch (Throwable ignored) {}
        }
    }

    public void setSpeed(float newSpeed) {
        float clamped = Math.max(0.25f, Math.min(4.0f, newSpeed));
        this.speed = clamped;
        AudioTrack at = currentAudioTrack;
        if (at != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                PlaybackParams pp = at.getPlaybackParams();
                pp.setSpeed(clamped);
                at.setPlaybackParams(pp);
            } catch (Throwable ignored) {}
        }
    }

    public List<AudioTrackMeta> getTracks() {
        return tracks;
    }

    public int getActiveTrackListIndex() {
        return activeTrackListIdx;
    }

    public boolean selectTrackByListIndex(int listIdx) {
        if (listIdx < 0 || listIdx >= tracks.size()) return false;
        if (!tracks.get(listIdx).isDecodable()) return false;
        synchronized (stateLock) {
            activeTrackListIdx = listIdx;
            pendingTrackSwitchListIdx = listIdx;
            AudioTrack at = currentAudioTrack;
            if (at != null) {
                try {
                    at.pause();
                    at.flush();
                } catch (Throwable ignored) {}
            }
            stateLock.notifyAll();
        }
        return true;
    }

    public void release() {
        Thread t;
        synchronized (stateLock) {
            released = true;
            playing = false;
            t = workerThread;
            workerThread = null;
            AudioTrack at = currentAudioTrack;
            if (at != null) {
                try { at.pause(); } catch (Throwable ignored) {}
                try { at.flush(); } catch (Throwable ignored) {}
            }
            stateLock.notifyAll();
        }
        if (t != null && t != Thread.currentThread()) {
            try { t.interrupt(); } catch (Throwable ignored) {}
        }
    }

    private static void seekPlatformExtractorExact(MediaExtractor ex, long targetUs) {
        long clamped = Math.max(0L, targetUs);
        ex.seekTo(clamped, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
        if (clamped > 80_000L) {
            long floorUs = clamped - 60_000L;
            int skipped = 0;
            while (skipped < 4000) {
                long st = ex.getSampleTime();
                if (st < 0L || st >= floorUs) break;
                if (!ex.advance()) break;
                skipped++;
            }
        }
    }

    private static String buildActiveStatus(AudioTrackMeta meta, boolean mkvMode) {
        String codecTag = friendlyCodec(meta.mime);
        if (codecTag.isEmpty()) codecTag = meta.mime;
        String ch = meta.channelCount >= 6 ? " 5.1\u21922.0" : (meta.channelCount == 1 ? " Mono" : " Stereo");
        String src = mkvMode ? "MKV" : "MP4";
        return "Sidecar (" + src + ") \u00B7 " + codecTag + ch + " \u00B7 " + meta.decoderName;
    }

    private void notifyActive(String summary) {
        statusSummary = summary;
        if (!released && statusListener != null) {
            statusListener.onAudioActive(summary);
        }
    }

    private void notifyFailed(String reason) {
        statusSummary = "Failed: " + reason;
        if (!released && statusListener != null) {
            statusListener.onAudioFailed(reason);
        }
    }

    private void runLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        MkvAudioExtractor mkvExtractor = null;
        MediaExtractor platformExtractor = null;
        ParcelFileDescriptor pfd = null;
        MediaCodec codec = null;
        AudioTrack audioTrack = null;
        boolean notifiedActive = false;

        try {
            if (useMkvExtractor) {
                mkvExtractor = (dataSource != null)
                        ? MkvAudioExtractor.open(dataSource)
                        : MkvAudioExtractor.open(filePath);
                if (mkvExtractor == null) {
                    notifyFailed("MKV header parse failed");
                    return;
                }
            } else {
                platformExtractor = new MediaExtractor();
                if (dataSource != null) {
                    platformExtractor.setDataSource(dataSource);
                } else if (filePath != null) {
                    File f = new File(filePath);
                    try {
                        pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                        platformExtractor.setDataSource(pfd.getFileDescriptor());
                    } catch (Throwable fdErr) {
                        if (pfd != null) {
                            try { pfd.close(); } catch (Throwable ignored) {}
                            pfd = null;
                        }
                        platformExtractor.setDataSource(filePath);
                    }
                } else {
                    notifyFailed("No audio source");
                    return;
                }
            }

            int currentListIdx = activeTrackListIdx;
            AudioTrackMeta meta = tracks.get(currentListIdx);
            int initPosMs = videoClock != null ? Math.max(0, videoClock.getPositionMs()) : 0;

            if (useMkvExtractor) {
                mkvExtractor.selectTrack(meta.mkvTrack);
                if (initPosMs > 120) mkvExtractor.seekToUs(initPosMs * 1000L);
                codec = openCodecForMkvTrack(meta);
            } else {
                platformExtractor.selectTrack(meta.extractorIndex);
                if (initPosMs > 120) {
                    seekPlatformExtractorExact(platformExtractor, initPosMs * 1000L);
                }
                codec = openCodecForPlatformTrack(platformExtractor, meta);
            }
            if (codec == null) {
                notifyFailed("Decoder configure failed (" + meta.decoderName + ")");
                return;
            }

            int outSampleRate = meta.sampleRate > 0 ? meta.sampleRate : 48000;
            int outChannels = Math.max(1, meta.channelCount);
            int outPcmEncoding = AudioFormat.ENCODING_PCM_16BIT;

            audioTrack = createStereoAudioTrack(outSampleRate);
            if (audioTrack == null) {
                notifyFailed("AudioTrack init failed");
                return;
            }
            currentAudioTrack = audioTrack;
            applyAudioTrackParams(audioTrack);
            if (playing) audioTrack.play();

            notifyActive(buildActiveStatus(meta, useMkvExtractor));
            notifiedActive = true;

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            byte[] pcmScratch = new byte[0];
            byte[] stereoScratch = new byte[0];
            boolean inputEos = false;
            long lastAutoResyncMs = System.currentTimeMillis();

            while (!released) {
                int switchIdx = -1;
                long seekTargetUs = -1L;
                synchronized (stateLock) {
                    if (released) break;
                    if (pendingTrackSwitchListIdx >= 0) {
                        switchIdx = pendingTrackSwitchListIdx;
                        pendingTrackSwitchListIdx = -1;
                        pendingSeekUs = -1L;
                    } else if (pendingSeekUs >= 0L) {
                        seekTargetUs = pendingSeekUs;
                        pendingSeekUs = -1L;
                    }
                }

                if (switchIdx >= 0 && switchIdx < tracks.size()) {
                    AudioTrackMeta nextMeta = tracks.get(switchIdx);
                    if (nextMeta.isDecodable()) {
                        releaseCodecQuietly(codec);
                        codec = null;

                        long curUs = videoClock != null ? Math.max(0L, videoClock.getPositionMs() * 1000L) : 0L;
                        if (useMkvExtractor) {
                            meta = nextMeta;
                            currentListIdx = switchIdx;
                            mkvExtractor.selectTrack(meta.mkvTrack);
                            mkvExtractor.seekToUs(curUs);
                            codec = openCodecForMkvTrack(meta);
                        } else {
                            try { platformExtractor.unselectTrack(meta.extractorIndex); } catch (Throwable ignored) {}
                            meta = nextMeta;
                            currentListIdx = switchIdx;
                            platformExtractor.selectTrack(meta.extractorIndex);
                            seekPlatformExtractorExact(platformExtractor, curUs);
                            codec = openCodecForPlatformTrack(platformExtractor, meta);
                        }
                        if (codec == null) {
                            notifyFailed("Track switch decoder failed");
                            break;
                        }

                        outSampleRate = meta.sampleRate > 0 ? meta.sampleRate : 48000;
                        outChannels = Math.max(1, meta.channelCount);
                        outPcmEncoding = AudioFormat.ENCODING_PCM_16BIT;
                        releaseAudioTrackQuietly(audioTrack);
                        audioTrack = createStereoAudioTrack(outSampleRate);
                        currentAudioTrack = audioTrack;
                        if (audioTrack == null) break;
                        applyAudioTrackParams(audioTrack);
                        if (playing) audioTrack.play();
                        notifyActive(buildActiveStatus(meta, useMkvExtractor));
                        inputEos = false;
                        lastAutoResyncMs = System.currentTimeMillis();
                        continue;
                    }
                }

                if (seekTargetUs >= 0L) {
                    try {
                        if (useMkvExtractor) {
                            mkvExtractor.seekToUs(seekTargetUs);
                        } else {
                            seekPlatformExtractorExact(platformExtractor, seekTargetUs);
                        }
                        codec.flush();
                        audioTrack.pause();
                        audioTrack.flush();
                        if (playing) audioTrack.play();
                        inputEos = false;
                        lastAutoResyncMs = System.currentTimeMillis();
                    } catch (Throwable ignored) {}
                    continue;
                }

                if (!playing) {
                    synchronized (stateLock) {
                        while (!playing && !released && pendingSeekUs < 0L && pendingTrackSwitchListIdx < 0) {
                            try { stateLock.wait(100L); } catch (InterruptedException ie) { break; }
                        }
                    }
                    if (released) break;
                    if (playing && audioTrack.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) {
                        try { audioTrack.play(); } catch (Throwable ignored) {}
                    }
                    continue;
                }

                // Feed up to 2 compressed frames per loop so buffering decoders (Dolby E-AC3/AC3) stay full
                for (int feed = 0; feed < 2 && !inputEos && !released; feed++) {
                    int inIdx = codec.dequeueInputBuffer(feed == 0 ? 4_000L : 0L);
                    if (inIdx < 0) break;
                    ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                    if (inBuf != null) {
                        int sampleSize;
                        long ptsUs;
                        if (useMkvExtractor) {
                            sampleSize = mkvExtractor.readSampleData(inBuf);
                            ptsUs = mkvExtractor.getSampleTimeUs();
                        } else {
                            sampleSize = platformExtractor.readSampleData(inBuf, 0);
                            ptsUs = platformExtractor.getSampleTime();
                            if (sampleSize >= 0) platformExtractor.advance();
                        }
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputEos = true;
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, Math.max(0L, ptsUs), 0);
                        }
                    }
                }

                // Drain all ready decoded PCM output buffers (up to 8 per loop)
                boolean resynced = false;
                for (int drain = 0; drain < 8 && !released && playing; drain++) {
                    int outIdx = codec.dequeueOutputBuffer(info, drain == 0 ? 6_000L : 0L);
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        break;
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat outFmt = codec.getOutputFormat();
                        int newSr = outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                                ? outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : outSampleRate;
                        int newCh = outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                                ? outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : outChannels;
                        if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            outPcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING);
                        }
                        outChannels = Math.max(1, newCh);
                        if (newSr > 0 && newSr != outSampleRate) {
                            outSampleRate = newSr;
                            releaseAudioTrackQuietly(audioTrack);
                            audioTrack = createStereoAudioTrack(outSampleRate);
                            currentAudioTrack = audioTrack;
                            if (audioTrack == null) {
                                released = true;
                                break;
                            }
                            applyAudioTrackParams(audioTrack);
                            if (playing) audioTrack.play();
                        }
                    } else if (outIdx >= 0) {
                        boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        if (info.size > 0 && playing && !released) {
                            long videoPosUs = videoClock != null
                                    ? Math.max(0L, videoClock.getPositionMs() * 1000L) : info.presentationTimeUs;
                            long driftUs = info.presentationTimeUs - videoPosUs;
                            boolean vidPlaying = videoClock != null && videoClock.isPlaying();

                            // Hard auto-resync ONLY when drastically out of sync (>1.5s ahead or >12s behind)
                            // AND with a 2.5s cooldown so an infinite seek-flush loop is impossible!
                            long nowMs = System.currentTimeMillis();
                            if (vidPlaying && (driftUs > 1_500_000L || driftUs < -12_000_000L)
                                    && (nowMs - lastAutoResyncMs > 2500L)) {
                                codec.releaseOutputBuffer(outIdx, false);
                                lastAutoResyncMs = nowMs;
                                try {
                                    if (useMkvExtractor) {
                                        mkvExtractor.seekToUs(videoPosUs);
                                    } else {
                                        seekPlatformExtractorExact(platformExtractor, videoPosUs);
                                    }
                                    codec.flush();
                                    audioTrack.pause();
                                    audioTrack.flush();
                                    if (playing) audioTrack.play();
                                    inputEos = false;
                                } catch (Throwable ignored) {}
                                resynced = true;
                                break;
                            }

                            // Audio behind video by 120ms..12s -> drop decoded frame to catch up forward!
                            if (vidPlaying && driftUs < -120_000L) {
                                codec.releaseOutputBuffer(outIdx, false);
                                continue;
                            }

                            // Audio slightly ahead of video -> pace cleanly
                            if (vidPlaying && driftUs > 45_000L) {
                                long sleepMs = Math.min(25L, driftUs / 1000L);
                                try { Thread.sleep(sleepMs); } catch (InterruptedException ignored) {}
                            }

                            ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                            if (outBuf != null) {
                                outBuf.position(info.offset);
                                outBuf.limit(info.offset + info.size);
                                if (pcmScratch.length < info.size) {
                                    pcmScratch = new byte[info.size];
                                }
                                outBuf.get(pcmScratch, 0, info.size);

                                if (outPcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                    int frames = info.size / (outChannels * 4);
                                    int needed = frames * 4;
                                    if (stereoScratch.length < needed) stereoScratch = new byte[needed];
                                    int outBytes = floatPcmToStereo16(pcmScratch, info.size, outChannels, stereoScratch);
                                    if (outBytes > 0) audioTrack.write(stereoScratch, 0, outBytes);
                                } else if (outChannels == 2) {
                                    audioTrack.write(pcmScratch, 0, info.size);
                                } else if (outChannels == 1) {
                                    int needed = info.size * 2;
                                    if (stereoScratch.length < needed) stereoScratch = new byte[needed];
                                    int outBytes = monoToStereo(pcmScratch, info.size, stereoScratch);
                                    if (outBytes > 0) audioTrack.write(stereoScratch, 0, outBytes);
                                } else {
                                    int frames = info.size / (outChannels * 2);
                                    int needed = frames * 4;
                                    if (stereoScratch.length < needed) stereoScratch = new byte[needed];
                                    int outBytes = downmixMultichannelToStereo(pcmScratch, info.size, outChannels, stereoScratch);
                                    if (outBytes > 0) audioTrack.write(stereoScratch, 0, outBytes);
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false);
                        if (eos) {
                            synchronized (stateLock) {
                                while (!released && pendingSeekUs < 0L && pendingTrackSwitchListIdx < 0) {
                                    try { stateLock.wait(120L); } catch (InterruptedException ie) { break; }
                                }
                            }
                            break;
                        }
                    }
                }
                if (resynced) continue;
            }
        } catch (Throwable t) {
            if (!notifiedActive) {
                String msg = t.getClass().getSimpleName();
                if (t.getMessage() != null && !t.getMessage().isEmpty()) {
                    msg += ": " + t.getMessage();
                }
                notifyFailed(msg);
            }
        } finally {
            currentAudioTrack = null;
            releaseAudioTrackQuietly(audioTrack);
            releaseCodecQuietly(codec);
            if (mkvExtractor != null) {
                try { mkvExtractor.release(); } catch (Throwable ignored) {}
            }
            if (platformExtractor != null) {
                try { platformExtractor.release(); } catch (Throwable ignored) {}
            }
            if (pfd != null) {
                try { pfd.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private MediaCodec openCodecForMkvTrack(AudioTrackMeta meta) {
        if (meta == null || meta.mkvTrack == null || meta.decoderName == null) return null;
        // Attempt 1: exact named decoder + API 32 max-output-channel-count hint
        try {
            MediaFormat fmt = meta.mkvTrack.toMediaFormat(meta.effectiveMime);
            if (Build.VERSION.SDK_INT >= 32 && meta.channelCount > 2) {
                try { fmt.setInteger("max-output-channel-count", 2); } catch (Throwable ignored) {}
            }
            MediaCodec codec = MediaCodec.createByCodecName(meta.decoderName);
            codec.configure(fmt, null, null, 0);
            codec.start();
            return codec;
        } catch (Throwable ignored1) {}

        // Attempt 2: exact named decoder WITHOUT max-output-channel-count (vendor Dolby/QTI compat)
        try {
            MediaFormat fmt = meta.mkvTrack.toMediaFormat(meta.effectiveMime);
            MediaCodec codec = MediaCodec.createByCodecName(meta.decoderName);
            codec.configure(fmt, null, null, 0);
            codec.start();
            return codec;
        } catch (Throwable ignored2) {}

        // Attempt 3: system default createDecoderByType
        try {
            String fallbackMime = meta.effectiveMime != null ? meta.effectiveMime : meta.mime;
            MediaFormat fmt = meta.mkvTrack.toMediaFormat(fallbackMime);
            MediaCodec codec = MediaCodec.createDecoderByType(fallbackMime);
            codec.configure(fmt, null, null, 0);
            codec.start();
            return codec;
        } catch (Throwable ignored3) {
            return null;
        }
    }

    private MediaCodec openCodecForPlatformTrack(MediaExtractor extractor, AudioTrackMeta meta) {
        if (meta == null || meta.decoderName == null) return null;
        // Attempt 1: exact named decoder + max-output-channel-count
        try {
            MediaFormat fmt = extractor.getTrackFormat(meta.extractorIndex);
            if (meta.effectiveMime != null && !meta.effectiveMime.equalsIgnoreCase(meta.mime)) {
                fmt.setString(MediaFormat.KEY_MIME, meta.effectiveMime);
            }
            if (Build.VERSION.SDK_INT >= 32 && meta.channelCount > 2) {
                try { fmt.setInteger("max-output-channel-count", 2); } catch (Throwable ignored) {}
            }
            MediaCodec codec = MediaCodec.createByCodecName(meta.decoderName);
            codec.configure(fmt, null, null, 0);
            codec.start();
            return codec;
        } catch (Throwable ignored1) {}

        // Attempt 2: exact named decoder without max-output-channel-count
        try {
            MediaFormat fmt = extractor.getTrackFormat(meta.extractorIndex);
            if (meta.effectiveMime != null && !meta.effectiveMime.equalsIgnoreCase(meta.mime)) {
                fmt.setString(MediaFormat.KEY_MIME, meta.effectiveMime);
            }
            MediaCodec codec = MediaCodec.createByCodecName(meta.decoderName);
            codec.configure(fmt, null, null, 0);
            codec.start();
            return codec;
        } catch (Throwable ignored2) {}

        // Attempt 3: system default createDecoderByType
        try {
            MediaFormat fmt = extractor.getTrackFormat(meta.extractorIndex);
            String fallbackMime = meta.effectiveMime != null ? meta.effectiveMime : meta.mime;
            fmt.setString(MediaFormat.KEY_MIME, fallbackMime);
            MediaCodec codec = MediaCodec.createDecoderByType(fallbackMime);
            codec.configure(fmt, null, null, 0);
            codec.start();
            return codec;
        } catch (Throwable ignored3) {
            return null;
        }
    }

    private AudioTrack createStereoAudioTrack(int sampleRate) {
        int sr = sampleRate > 0 ? sampleRate : 48000;
        int minBuf = AudioTrack.getMinBufferSize(
                sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) minBuf = 16384;
        int bufSize = Math.max(minBuf * 3, 24576);
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build();
            AudioFormat af = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build();
            return new AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(af)
                    .setBufferSizeInBytes(bufSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void applyAudioTrackParams(AudioTrack at) {
        if (at == null) return;
        try { at.setVolume(muted ? 0f : 1f); } catch (Throwable ignored) {}
        if (Math.abs(speed - 1.0f) > 0.01f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                PlaybackParams pp = at.getPlaybackParams();
                pp.setSpeed(speed);
                at.setPlaybackParams(pp);
            } catch (Throwable ignored) {}
        }
    }

    private static int monoToStereo(byte[] in, int inLen, byte[] out) {
        int samples = inLen / 2;
        int outPos = 0;
        for (int i = 0; i < samples; i++) {
            byte lo = in[i * 2];
            byte hi = in[i * 2 + 1];
            out[outPos++] = lo;
            out[outPos++] = hi;
            out[outPos++] = lo;
            out[outPos++] = hi;
        }
        return outPos;
    }

    private static int downmixMultichannelToStereo(byte[] in, int inLen, int ch, byte[] out) {
        int frameBytes = ch * 2;
        int frames = inLen / frameBytes;
        int outPos = 0;
        for (int f = 0; f < frames; f++) {
            int base = f * frameBytes;
            int fl = readLe16(in, base);
            int fr = readLe16(in, base + 2);
            int fc = ch >= 3 ? readLe16(in, base + 4) : 0;
            int sl = ch >= 5 ? readLe16(in, base + 8) : 0;
            int sr = ch >= 6 ? readLe16(in, base + 10) : 0;
            int bl = ch >= 7 ? readLe16(in, base + 12) : 0;
            int br = ch >= 8 ? readLe16(in, base + 14) : 0;

            float left = (fl + 0.7071f * fc + 0.7071f * sl + 0.5f * bl) * 0.78f;
            float right = (fr + 0.7071f * fc + 0.7071f * sr + 0.5f * br) * 0.78f;

            int li = Math.max(-32768, Math.min(32767, Math.round(left)));
            int ri = Math.max(-32768, Math.min(32767, Math.round(right)));
            out[outPos++] = (byte) (li & 0xFF);
            out[outPos++] = (byte) ((li >> 8) & 0xFF);
            out[outPos++] = (byte) (ri & 0xFF);
            out[outPos++] = (byte) ((ri >> 8) & 0xFF);
        }
        return outPos;
    }

    private static int floatPcmToStereo16(byte[] in, int inLen, int ch, byte[] out) {
        int frameBytes = ch * 4;
        int frames = inLen / frameBytes;
        int outPos = 0;
        for (int f = 0; f < frames; f++) {
            int base = f * frameBytes;
            float left, right;
            if (ch == 1) {
                left = right = readLeFloat(in, base);
            } else if (ch == 2) {
                left = readLeFloat(in, base);
                right = readLeFloat(in, base + 4);
            } else {
                float fl = readLeFloat(in, base);
                float fr = readLeFloat(in, base + 4);
                float fc = ch >= 3 ? readLeFloat(in, base + 8) : 0f;
                float sl = ch >= 5 ? readLeFloat(in, base + 16) : 0f;
                float sr = ch >= 6 ? readLeFloat(in, base + 20) : 0f;
                float bl = ch >= 7 ? readLeFloat(in, base + 24) : 0f;
                float br = ch >= 8 ? readLeFloat(in, base + 28) : 0f;
                left = (fl + 0.7071f * fc + 0.7071f * sl + 0.5f * bl) * 0.78f;
                right = (fr + 0.7071f * fc + 0.7071f * sr + 0.5f * br) * 0.78f;
            }
            int li = Math.max(-32768, Math.min(32767, Math.round(left * 32767f)));
            int ri = Math.max(-32768, Math.min(32767, Math.round(right * 32767f)));
            out[outPos++] = (byte) (li & 0xFF);
            out[outPos++] = (byte) ((li >> 8) & 0xFF);
            out[outPos++] = (byte) (ri & 0xFF);
            out[outPos++] = (byte) ((ri >> 8) & 0xFF);
        }
        return outPos;
    }

    private static int readLe16(byte[] buf, int off) {
        return (short) ((buf[off] & 0xFF) | ((buf[off + 1] & 0xFF) << 8));
    }

    private static float readLeFloat(byte[] buf, int off) {
        int bits = (buf[off] & 0xFF)
                | ((buf[off + 1] & 0xFF) << 8)
                | ((buf[off + 2] & 0xFF) << 16)
                | ((buf[off + 3] & 0xFF) << 24);
        return Float.intBitsToFloat(bits);
    }

    private static String[] resolveDecoder(String lowerMime) {
        String name = findDecoderByMime(lowerMime);
        if (name != null) return new String[]{name, lowerMime};

        if ("audio/eac3-joc".equals(lowerMime)) {
            name = findDecoderByMime("audio/eac3");
            if (name != null) return new String[]{name, "audio/eac3"};
        } else if ("audio/eac3".equals(lowerMime)) {
            name = findDecoderByMime("audio/eac3-joc");
            if (name != null) return new String[]{name, "audio/eac3-joc"};
        } else if ("audio/ac3".equals(lowerMime)) {
            name = findDecoderByMime("audio/eac3");
            if (name != null) return new String[]{name, "audio/eac3"};
        }
        return new String[]{null, lowerMime};
    }

    private static String findDecoderByMime(String targetMime) {
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.ALL_CODECS);
            String fallback = null;
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (info.isEncoder()) continue;
                for (String t : info.getSupportedTypes()) {
                    if (t.equalsIgnoreCase(targetMime)) {
                        String n = info.getName();
                        if (!n.toLowerCase(Locale.US).contains(".secure")) {
                            return n;
                        }
                        if (fallback == null) fallback = n;
                    }
                }
            }
            return fallback;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static String friendlyCodec(String mime) {
        if (mime == null || mime.isEmpty()) return "";
        if (mime.contains("eac3-joc")) return "E-AC3 Atmos";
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

    private static void releaseCodecQuietly(MediaCodec codec) {
        if (codec == null) return;
        try { codec.stop(); } catch (Throwable ignored) {}
        try { codec.release(); } catch (Throwable ignored) {}
    }

    private static void releaseAudioTrackQuietly(AudioTrack at) {
        if (at == null) return;
        try { at.pause(); } catch (Throwable ignored) {}
        try { at.flush(); } catch (Throwable ignored) {}
        try { at.release(); } catch (Throwable ignored) {}
    }
}
