package com.filey.manager.engine;

import android.media.MediaDataSource;
import android.media.MediaFormat;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java 64-bit Matroska / EBML Audio Extractor (exact ExoPlayer MatroskaExtractor spec).
 *
 * Bypasses AOSP MediaExtractor's hardcoded MatroskaExtractor.cpp limitation (which skips A_EAC3 / A_AC3
 * tracks in .mkv files) by parsing EBML SeekHead (including chained SeekHeads), Info, Tracks, Cues,
 * Clusters, SimpleBlocks, BlockGroups, all 4 Matroska Lacing modes (None/Xiph/Fixed/EBML),
 * MKVToolNix Header-Stripping compression, Opus 3-CSD headers, and AAC AudioSpecificConfig synthesis.
 */
public final class MkvAudioExtractor {

    // Top-level & container EBML IDs
    private static final int ID_EBML = 0x1A45DFA3;
    private static final int ID_SEGMENT = 0x18538067;
    private static final int ID_SEEK_HEAD = 0x114D9B74;
    private static final int ID_SEEK = 0x4DBB;
    private static final int ID_SEEK_ID = 0x53AB;
    private static final int ID_SEEK_POSITION = 0x53AC;

    private static final int ID_INFO = 0x1549A966;
    private static final int ID_TIMECODE_SCALE = 0x2AD7B1;

    private static final int ID_TRACKS = 0x1654AE6B;
    private static final int ID_TRACK_ENTRY = 0xAE;
    private static final int ID_TRACK_NUMBER = 0xD7;
    private static final int ID_TRACK_TYPE = 0x83;
    private static final int ID_CODEC_ID = 0x86;
    private static final int ID_CODEC_PRIVATE = 0x63A2;
    private static final int ID_CODEC_DELAY = 0x56AA;
    private static final int ID_SEEK_PRE_ROLL = 0x56BB;
    private static final int ID_LANGUAGE = 0x22B59C;
    private static final int ID_LANGUAGE_BCP47 = 0x22B59D;
    private static final int ID_NAME = 0x536E;
    private static final int ID_AUDIO = 0xE1;
    private static final int ID_SAMPLING_FREQUENCY = 0xB5;
    private static final int ID_CHANNELS = 0x9F;
    private static final int ID_CONTENT_ENCODINGS = 0x6D80;
    private static final int ID_CONTENT_ENCODING = 0x6240;
    private static final int ID_CONTENT_COMPRESSION = 0x5034;
    private static final int ID_CONTENT_COMP_ALGO = 0x4254;
    private static final int ID_CONTENT_COMP_SETTINGS = 0x4255;

    private static final int ID_CUES = 0x1C53BB6B;
    private static final int ID_CUE_POINT = 0xBB;
    private static final int ID_CUE_TIME = 0xB3;
    private static final int ID_CUE_TRACK_POSITIONS = 0xB7;
    private static final int ID_CUE_CLUSTER_POSITION = 0xF1;

    private static final int ID_CLUSTER = 0x1F43B675;
    private static final int ID_TIME_CODE = 0xE7;
    private static final int ID_SIMPLE_BLOCK = 0xA3;
    private static final int ID_BLOCK_GROUP = 0xA0;
    private static final int ID_BLOCK = 0xA1;

    private static final int TRACK_TYPE_AUDIO = 2;
    private static final int COMP_ALGO_HEADER_STRIPPING = 3;

    private static final int[] AAC_SAMPLE_RATES = {
            96000, 88200, 64000, 48000, 44100, 32000,
            24000, 22050, 16000, 12000, 11025, 8000, 7350
    };

    public static final class MkvAudioTrack {
        public final int trackNumber;
        public final String codecId;
        public final String mime;
        public final String language;
        public final String name;
        public final int sampleRate;
        public final int channelCount;
        public final byte[] codecPrivate;
        public final byte[] headerStripPrefix;
        public final long codecDelayNs;
        public final long seekPreRollNs;

        MkvAudioTrack(int trackNumber, String codecId, String mime, String language, String name,
                      int sampleRate, int channelCount, byte[] codecPrivate, byte[] headerStripPrefix,
                      long codecDelayNs, long seekPreRollNs) {
            this.trackNumber = trackNumber;
            this.codecId = codecId;
            this.mime = mime;
            this.language = language;
            this.name = name;
            this.sampleRate = sampleRate;
            this.channelCount = channelCount;
            this.codecPrivate = codecPrivate;
            this.headerStripPrefix = headerStripPrefix;
            this.codecDelayNs = codecDelayNs;
            this.seekPreRollNs = seekPreRollNs;
        }

        public MediaFormat toMediaFormat(String overrideMime) {
            String m = (overrideMime != null && !overrideMime.isEmpty()) ? overrideMime : mime;
            int sr = sampleRate > 0 ? sampleRate : 48000;
            int ch = Math.max(1, channelCount);
            MediaFormat fmt = MediaFormat.createAudioFormat(m, sr, ch);
            fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 256 * 1024);

            if ("audio/opus".equals(m)) {
                if (codecPrivate != null && codecPrivate.length > 0) {
                    fmt.setByteBuffer("csd-0", ByteBuffer.wrap(codecPrivate));
                }
                ByteBuffer csd1 = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
                csd1.putLong(Math.max(0L, codecDelayNs));
                csd1.flip();
                fmt.setByteBuffer("csd-1", csd1);

                long preRoll = seekPreRollNs > 0L ? seekPreRollNs : 80_000_000L;
                ByteBuffer csd2 = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
                csd2.putLong(preRoll);
                csd2.flip();
                fmt.setByteBuffer("csd-2", csd2);
            } else if (codecPrivate != null && codecPrivate.length > 0) {
                fmt.setByteBuffer("csd-0", ByteBuffer.wrap(codecPrivate));
            } else if ("audio/mp4a-latm".equals(m)) {
                byte[] asc = synthesizeAacAudioSpecificConfig(codecId, sr, ch);
                if (asc != null) {
                    fmt.setByteBuffer("csd-0", ByteBuffer.wrap(asc));
                }
            }
            return fmt;
        }

        private static byte[] synthesizeAacAudioSpecificConfig(String codecId, int sampleRate, int channels) {
            int profile = 2; // AAC-LC default
            if (codecId != null) {
                if (codecId.contains("MAIN")) profile = 1;
                else if (codecId.contains("SSR")) profile = 3;
                else if (codecId.contains("LTP")) profile = 4;
                else if (codecId.contains("SBR")) profile = 5;
            }
            int srIdx = 3; // 48000 Hz default
            for (int i = 0; i < AAC_SAMPLE_RATES.length; i++) {
                if (AAC_SAMPLE_RATES[i] == sampleRate) {
                    srIdx = i;
                    break;
                }
            }
            int chCfg = Math.max(1, Math.min(7, channels));
            int b0 = ((profile & 0x1F) << 3) | ((srIdx >> 1) & 0x07);
            int b1 = ((srIdx & 0x01) << 7) | ((chCfg & 0x0F) << 3);
            return new byte[]{(byte) b0, (byte) b1};
        }
    }

    private static final class QueuedFrame {
        final byte[] data;
        final long ptsUs;
        QueuedFrame(byte[] data, long ptsUs) {
            this.data = data;
            this.ptsUs = ptsUs;
        }
    }

    private final BufferedRaf raf;
    private long segmentDataStart = -1L;
    private long segmentDataEnd = -1L;
    private long firstClusterOffset = -1L;
    private long timecodeScaleNs = 1_000_000L; // default 1ms per tick

    private final List<MkvAudioTrack> audioTracks = new ArrayList<>();
    private long[] cueTimesUs = new long[0];
    private long[] cueOffsets = new long[0];

    private MkvAudioTrack selectedTrack;
    private long currentClusterEnd = -1L;
    private long currentClusterTimecode = 0L;
    private final ArrayDeque<QueuedFrame> frameQueue = new ArrayDeque<>(16);
    private long lastSamplePtsUs = 0L;

    private MkvAudioExtractor(BufferedRaf raf) {
        this.raf = raf;
    }

    public static boolean isMkvFile(String path) {
        if (path == null) return false;
        String lower = path.toLowerCase(Locale.US);
        if (lower.endsWith(".mkv") || lower.endsWith(".mka") || lower.endsWith(".webm")) return true;
        File f = new File(path);
        if (!f.exists() || !f.canRead() || f.length() < 16L) return false;
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            return r.readInt() == ID_EBML;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isMkvDataSource(MediaDataSource ds) {
        if (ds == null) return false;
        try {
            if (ds.getSize() < 16L) return false;
            byte[] hdr = new byte[4];
            int n = ds.readAt(0L, hdr, 0, 4);
            if (n < 4) return false;
            int magic = ((hdr[0] & 0xFF) << 24)
                    | ((hdr[1] & 0xFF) << 16)
                    | ((hdr[2] & 0xFF) << 8)
                    | (hdr[3] & 0xFF);
            return magic == ID_EBML;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static MkvAudioExtractor open(String path) {
        if (path == null) return null;
        File f = new File(path);
        if (!f.exists() || !f.canRead() || f.length() < 16L) return null;
        BufferedRaf braf = null;
        try {
            braf = new BufferedRaf(f);
            MkvAudioExtractor ex = new MkvAudioExtractor(braf);
            if (!ex.parseHeaders()) {
                braf.close();
                return null;
            }
            return ex;
        } catch (Throwable ignored) {
            if (braf != null) {
                try { braf.close(); } catch (Throwable ignored2) {}
            }
            return null;
        }
    }

    public static MkvAudioExtractor open(MediaDataSource ds) {
        if (ds == null) return null;
        BufferedRaf braf = null;
        try {
            if (ds.getSize() < 16L) return null;
            braf = new BufferedRaf(ds);
            MkvAudioExtractor ex = new MkvAudioExtractor(braf);
            if (!ex.parseHeaders()) {
                braf.close();
                return null;
            }
            return ex;
        } catch (Throwable ignored) {
            if (braf != null) {
                try { braf.close(); } catch (Throwable ignored2) {}
            }
            return null;
        }
    }

    public List<MkvAudioTrack> getAudioTracks() {
        return audioTracks;
    }

    public void selectTrack(MkvAudioTrack track) {
        this.selectedTrack = track;
        this.frameQueue.clear();
    }

    /**
     * Seeks to the nearest Cue cluster <= targetUs, then fast-skips compressed audio blocks
     * without decoding until the first audio frame is within ~60ms of targetUs.
     * Prevents audio from landing 2-10s behind video on large GOP keyframes.
     */
    public void seekToUs(long targetUs) throws IOException {
        frameQueue.clear();
        currentClusterEnd = -1L;
        long clamped = Math.max(0L, targetUs);

        if (clamped == 0L || cueTimesUs.length == 0) {
            if (firstClusterOffset >= 0L) {
                raf.seek(firstClusterOffset);
            }
        } else {
            int lo = 0;
            int hi = cueTimesUs.length - 1;
            int best = 0;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (cueTimesUs[mid] <= clamped) {
                    best = mid;
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            long targetOffset = cueOffsets[best];
            if (targetOffset >= segmentDataStart && targetOffset < raf.length()) {
                raf.seek(targetOffset);
            } else if (firstClusterOffset >= 0L) {
                raf.seek(firstClusterOffset);
            }
        }

        // Fast-skip compressed audio frames between Cue keyframe and exact targetUs
        if (selectedTrack != null && clamped > 80_000L) {
            long skipFloorUs = clamped - 60_000L;
            int skippedBlocks = 0;
            final int maxSkipBlocks = 6000;
            while (skippedBlocks < maxSkipBlocks) {
                while (!frameQueue.isEmpty() && frameQueue.peekFirst().ptsUs < skipFloorUs) {
                    frameQueue.pollFirst();
                }
                if (!frameQueue.isEmpty()) {
                    break;
                }
                try {
                    if (!pumpNextBlock()) break;
                } catch (EOFException eof) {
                    break;
                }
                skippedBlocks++;
            }
        }
    }

    /**
     * Reads the next compressed audio frame for the selected track into dst.
     * Returns byte count (>= 0) or -1 on EOF. Call getSampleTimeUs() for its PTS.
     */
    public int readSampleData(ByteBuffer dst) throws IOException {
        if (selectedTrack == null || dst == null) return -1;

        while (frameQueue.isEmpty()) {
            try {
                if (!pumpNextBlock()) return -1;
            } catch (EOFException eof) {
                return -1;
            }
        }

        QueuedFrame frame = frameQueue.pollFirst();
        if (frame == null) return -1;
        lastSamplePtsUs = frame.ptsUs;
        int len = frame.data.length;
        dst.clear();
        if (len > dst.remaining()) {
            len = dst.remaining();
        }
        dst.put(frame.data, 0, len);
        return len;
    }

    public long getSampleTimeUs() {
        return lastSamplePtsUs;
    }

    public void release() {
        frameQueue.clear();
        try { raf.close(); } catch (Throwable ignored) {}
    }

    // ==================== HEADER & METADATA PARSING ====================

    private boolean parseHeaders() throws IOException {
        raf.seek(0L);
        int ebmlId = readElementId();
        if (ebmlId != ID_EBML) return false;
        long ebmlSize = readVintValue();
        if (ebmlSize < 0L) return false;
        raf.skip(ebmlSize);

        // Locate Segment element
        while (raf.position() < raf.length()) {
            int id = readElementId();
            long size = readVintValue();
            if (id == ID_SEGMENT) {
                segmentDataStart = raf.position();
                segmentDataEnd = (size >= 0L) ? Math.min(raf.length(), segmentDataStart + size) : raf.length();
                break;
            }
            if (size < 0L) return false;
            raf.skip(size);
        }
        if (segmentDataStart < 0L) return false;

        long seekInfoPos = -1L;
        long seekTracksPos = -1L;
        long seekCuesPos = -1L;
        long seekSecondHeadPos = -1L;
        boolean parsedInfo = false;
        boolean parsedTracks = false;
        boolean parsedCues = false;

        // Scan top-level Segment elements until first Cluster
        while (raf.position() < segmentDataEnd) {
            long elemStart = raf.position();
            int id = readElementId();
            long size = readVintValue();
            long contentStart = raf.position();

            if (id == ID_CLUSTER) {
                firstClusterOffset = elemStart;
                break;
            }
            if (size < 0L) break;
            long contentEnd = Math.min(segmentDataEnd, contentStart + size);

            if (id == ID_SEEK_HEAD) {
                long[] found = parseSeekHead(contentEnd);
                if (found[0] >= 0L && seekInfoPos < 0L) seekInfoPos = found[0];
                if (found[1] >= 0L && seekTracksPos < 0L) seekTracksPos = found[1];
                if (found[2] >= 0L && seekCuesPos < 0L) seekCuesPos = found[2];
                if (found[3] >= 0L && seekSecondHeadPos < 0L) seekSecondHeadPos = found[3];
            } else if (id == ID_INFO) {
                parseInfo(contentEnd);
                parsedInfo = true;
            } else if (id == ID_TRACKS) {
                parseTracks(contentEnd);
                parsedTracks = true;
            } else if (id == ID_CUES) {
                parseCues(contentEnd);
                parsedCues = true;
            }
            raf.seek(contentEnd);
        }

        // Follow secondary chained SeekHead if present (common in MKVToolNix muxed 3+ GB files)
        if ((!parsedCues && seekCuesPos < 0L || !parsedTracks && seekTracksPos < 0L) && seekSecondHeadPos >= 0L) {
            long abs = segmentDataStart + seekSecondHeadPos;
            if (abs < segmentDataEnd) {
                raf.seek(abs);
                if (readElementId() == ID_SEEK_HEAD) {
                    long sz = readVintValue();
                    if (sz > 0L) {
                        long[] found = parseSeekHead(Math.min(segmentDataEnd, raf.position() + sz));
                        if (found[0] >= 0L && seekInfoPos < 0L) seekInfoPos = found[0];
                        if (found[1] >= 0L && seekTracksPos < 0L) seekTracksPos = found[1];
                        if (found[2] >= 0L && seekCuesPos < 0L) seekCuesPos = found[2];
                    }
                }
            }
        }

        // Jump via SeekHead for any section located after the first Cluster (e.g. Cues at end of 3.7 GB MKV!)
        if (!parsedInfo && seekInfoPos >= 0L) {
            long abs = segmentDataStart + seekInfoPos;
            if (abs < segmentDataEnd) {
                raf.seek(abs);
                if (readElementId() == ID_INFO) {
                    long sz = readVintValue();
                    if (sz > 0L) parseInfo(Math.min(segmentDataEnd, raf.position() + sz));
                }
            }
        }
        if (!parsedTracks && seekTracksPos >= 0L) {
            long abs = segmentDataStart + seekTracksPos;
            if (abs < segmentDataEnd) {
                raf.seek(abs);
                if (readElementId() == ID_TRACKS) {
                    long sz = readVintValue();
                    if (sz > 0L) parseTracks(Math.min(segmentDataEnd, raf.position() + sz));
                }
            }
        }
        if (!parsedCues && seekCuesPos >= 0L) {
            long abs = segmentDataStart + seekCuesPos;
            if (abs < segmentDataEnd) {
                raf.seek(abs);
                if (readElementId() == ID_CUES) {
                    long sz = readVintValue();
                    if (sz > 0L) parseCues(Math.min(segmentDataEnd, raf.position() + sz));
                }
            }
        }

        if (firstClusterOffset >= 0L) {
            raf.seek(firstClusterOffset);
        }
        return !audioTracks.isEmpty() && firstClusterOffset >= 0L;
    }

    private long[] parseSeekHead(long end) throws IOException {
        long[] res = new long[]{-1L, -1L, -1L, -1L}; // info, tracks, cues, chained SeekHead
        while (raf.position() < end) {
            int id = readElementId();
            long sz = readVintValue();
            if (sz < 0L) break;
            long elemEnd = Math.min(end, raf.position() + sz);
            if (id == ID_SEEK) {
                int targetId = -1;
                long targetPos = -1L;
                while (raf.position() < elemEnd) {
                    int sid = readElementId();
                    long ssz = readVintValue();
                    if (ssz < 0L) break;
                    long sEnd = Math.min(elemEnd, raf.position() + ssz);
                    if (sid == ID_SEEK_ID && ssz >= 1 && ssz <= 4) {
                        targetId = (int) readUnsignedInt((int) ssz);
                    } else if (sid == ID_SEEK_POSITION && ssz >= 1 && ssz <= 8) {
                        targetPos = readUnsignedInt((int) ssz);
                    }
                    raf.seek(sEnd);
                }
                if (targetId == ID_INFO && targetPos >= 0L) res[0] = targetPos;
                else if (targetId == ID_TRACKS && targetPos >= 0L) res[1] = targetPos;
                else if (targetId == ID_CUES && targetPos >= 0L) res[2] = targetPos;
                else if (targetId == ID_SEEK_HEAD && targetPos >= 0L) res[3] = targetPos;
            }
            raf.seek(elemEnd);
        }
        return res;
    }

    private void parseInfo(long end) throws IOException {
        while (raf.position() < end) {
            int id = readElementId();
            long sz = readVintValue();
            if (sz < 0L) break;
            long elemEnd = Math.min(end, raf.position() + sz);
            if (id == ID_TIMECODE_SCALE && sz >= 1 && sz <= 8) {
                long v = readUnsignedInt((int) sz);
                if (v > 0L) timecodeScaleNs = v;
            }
            raf.seek(elemEnd);
        }
    }

    private void parseTracks(long end) throws IOException {
        while (raf.position() < end) {
            int id = readElementId();
            long sz = readVintValue();
            if (sz < 0L) break;
            long elemEnd = Math.min(end, raf.position() + sz);
            if (id == ID_TRACK_ENTRY) {
                MkvAudioTrack t = parseTrackEntry(elemEnd);
                if (t != null) audioTracks.add(t);
            }
            raf.seek(elemEnd);
        }
    }

    private MkvAudioTrack parseTrackEntry(long end) throws IOException {
        int trackNum = -1;
        int trackType = -1;
        String codecId = null;
        String language = null;
        String name = null;
        int sampleRate = 48000;
        int channels = 2;
        byte[] codecPrivate = null;
        byte[] headerStripPrefix = null;
        long codecDelayNs = 0L;
        long seekPreRollNs = 0L;

        while (raf.position() < end) {
            int id = readElementId();
            long sz = readVintValue();
            if (sz < 0L) break;
            long elemEnd = Math.min(end, raf.position() + sz);

            if (id == ID_TRACK_NUMBER && sz >= 1 && sz <= 4) {
                trackNum = (int) readUnsignedInt((int) sz);
            } else if (id == ID_TRACK_TYPE && sz >= 1 && sz <= 4) {
                trackType = (int) readUnsignedInt((int) sz);
            } else if (id == ID_CODEC_ID && sz > 0 && sz <= 128) {
                codecId = readUtf8((int) sz);
            } else if (id == ID_LANGUAGE && sz > 0 && sz <= 64) {
                if (language == null) language = readUtf8((int) sz);
            } else if (id == ID_LANGUAGE_BCP47 && sz > 0 && sz <= 64) {
                language = readUtf8((int) sz);
            } else if (id == ID_NAME && sz > 0 && sz <= 256) {
                name = readUtf8((int) sz);
            } else if (id == ID_CODEC_PRIVATE && sz > 0 && sz <= 256 * 1024) {
                codecPrivate = new byte[(int) sz];
                raf.readFully(codecPrivate, 0, (int) sz);
            } else if (id == ID_CODEC_DELAY && sz >= 1 && sz <= 8) {
                codecDelayNs = readUnsignedInt((int) sz);
            } else if (id == ID_SEEK_PRE_ROLL && sz >= 1 && sz <= 8) {
                seekPreRollNs = readUnsignedInt((int) sz);
            } else if (id == ID_AUDIO) {
                while (raf.position() < elemEnd) {
                    int aid = readElementId();
                    long asz = readVintValue();
                    if (asz < 0L) break;
                    long aEnd = Math.min(elemEnd, raf.position() + asz);
                    if (aid == ID_SAMPLING_FREQUENCY && (asz == 4 || asz == 8)) {
                        double sr = readFloat((int) asz);
                        if (sr > 1000.0) sampleRate = (int) Math.round(sr);
                    } else if (aid == ID_CHANNELS && asz >= 1 && asz <= 4) {
                        int ch = (int) readUnsignedInt((int) asz);
                        if (ch > 0) channels = ch;
                    }
                    raf.seek(aEnd);
                }
            } else if (id == ID_CONTENT_ENCODINGS) {
                headerStripPrefix = parseHeaderStripPrefix(elemEnd);
            }
            raf.seek(elemEnd);
        }

        if (trackType != TRACK_TYPE_AUDIO || trackNum < 0 || codecId == null) return null;
        String mime = mapCodecIdToMime(codecId);
        if (mime == null) return null;
        return new MkvAudioTrack(trackNum, codecId, mime, language, name,
                sampleRate, channels, codecPrivate, headerStripPrefix, codecDelayNs, seekPreRollNs);
    }

    private byte[] parseHeaderStripPrefix(long end) throws IOException {
        byte[] prefix = null;
        while (raf.position() < end) {
            int id = readElementId();
            long sz = readVintValue();
            if (sz < 0L) break;
            long elemEnd = Math.min(end, raf.position() + sz);
            if (id == ID_CONTENT_ENCODING) {
                while (raf.position() < elemEnd) {
                    int eid = readElementId();
                    long esz = readVintValue();
                    if (esz < 0L) break;
                    long eEnd = Math.min(elemEnd, raf.position() + esz);
                    if (eid == ID_CONTENT_COMPRESSION) {
                        int algo = 0;
                        byte[] settings = null;
                        while (raf.position() < eEnd) {
                            int cid = readElementId();
                            long csz = readVintValue();
                            if (csz < 0L) break;
                            long cEnd = Math.min(eEnd, raf.position() + csz);
                            if (cid == ID_CONTENT_COMP_ALGO && csz >= 1 && csz <= 4) {
                                algo = (int) readUnsignedInt((int) csz);
                            } else if (cid == ID_CONTENT_COMP_SETTINGS && csz > 0 && csz <= 64) {
                                settings = new byte[(int) csz];
                                raf.readFully(settings, 0, (int) csz);
                            }
                            raf.seek(cEnd);
                        }
                        if (algo == COMP_ALGO_HEADER_STRIPPING && settings != null) {
                            prefix = settings;
                        }
                    }
                    raf.seek(eEnd);
                }
            }
            raf.seek(elemEnd);
        }
        return prefix;
    }

    private void parseCues(long end) throws IOException {
        long[] times = new long[512];
        long[] offsets = new long[512];
        int count = 0;

        while (raf.position() < end) {
            int id = readElementId();
            long sz = readVintValue();
            if (sz < 0L) break;
            long elemEnd = Math.min(end, raf.position() + sz);
            if (id == ID_CUE_POINT) {
                long cueTime = -1L;
                long clusterPos = -1L;
                while (raf.position() < elemEnd) {
                    int cid = readElementId();
                    long csz = readVintValue();
                    if (csz < 0L) break;
                    long cEnd = Math.min(elemEnd, raf.position() + csz);
                    if (cid == ID_CUE_TIME && csz >= 1 && csz <= 8) {
                        cueTime = readUnsignedInt((int) csz);
                    } else if (cid == ID_CUE_TRACK_POSITIONS) {
                        while (raf.position() < cEnd) {
                            int pid = readElementId();
                            long psz = readVintValue();
                            if (psz < 0L) break;
                            long pEnd = Math.min(cEnd, raf.position() + psz);
                            if (pid == ID_CUE_CLUSTER_POSITION && psz >= 1 && psz <= 8 && clusterPos < 0L) {
                                clusterPos = readUnsignedInt((int) psz);
                            }
                            raf.seek(pEnd);
                        }
                    }
                    raf.seek(cEnd);
                }
                if (cueTime >= 0L && clusterPos >= 0L) {
                    if (count == times.length) {
                        times = Arrays.copyOf(times, times.length * 2);
                        offsets = Arrays.copyOf(offsets, offsets.length * 2);
                    }
                    times[count] = ticksToUs(cueTime);
                    offsets[count] = segmentDataStart + clusterPos;
                    count++;
                }
            }
            raf.seek(elemEnd);
        }

        if (count > 0) {
            cueTimesUs = Arrays.copyOf(times, count);
            cueOffsets = Arrays.copyOf(offsets, count);
        }
    }

    // ==================== CLUSTER & BLOCK DEMUXING ====================

    private boolean pumpNextBlock() throws IOException {
        while (raf.position() < segmentDataEnd) {
            if (currentClusterEnd > 0L && raf.position() >= currentClusterEnd) {
                currentClusterEnd = -1L;
            }

            if (currentClusterEnd < 0L) {
                int id = readElementId();
                long sz = readVintValue();
                if (id == ID_CLUSTER) {
                    currentClusterEnd = (sz >= 0L) ? Math.min(segmentDataEnd, raf.position() + sz) : segmentDataEnd;
                    currentClusterTimecode = 0L;
                    continue;
                }
                if (sz < 0L) return false;
                raf.skip(sz);
                continue;
            }

            int id = readElementId();
            long sz = readVintValue();
            if (id == ID_CLUSTER) {
                currentClusterEnd = (sz >= 0L) ? Math.min(segmentDataEnd, raf.position() + sz) : segmentDataEnd;
                currentClusterTimecode = 0L;
                continue;
            }
            if (sz < 0L) {
                currentClusterEnd = -1L;
                return false;
            }
            long elemEnd = Math.min(segmentDataEnd, raf.position() + sz);

            if (id == ID_TIME_CODE && sz >= 1 && sz <= 8) {
                currentClusterTimecode = readUnsignedInt((int) sz);
            } else if (id == ID_SIMPLE_BLOCK) {
                parseBlockPayload(elemEnd);
                raf.seek(elemEnd);
                if (!frameQueue.isEmpty()) return true;
                continue;
            } else if (id == ID_BLOCK_GROUP) {
                while (raf.position() < elemEnd) {
                    int bid = readElementId();
                    long bsz = readVintValue();
                    if (bsz < 0L) break;
                    long bEnd = Math.min(elemEnd, raf.position() + bsz);
                    if (bid == ID_BLOCK) {
                        parseBlockPayload(bEnd);
                    }
                    raf.seek(bEnd);
                }
                raf.seek(elemEnd);
                if (!frameQueue.isEmpty()) return true;
                continue;
            }
            raf.seek(elemEnd);
        }
        return false;
    }

    private void parseBlockPayload(long blockEnd) throws IOException {
        if (selectedTrack == null || raf.position() >= blockEnd) return;
        long trackNum = readVintValue();
        if (trackNum != selectedTrack.trackNumber) return;
        if (raf.position() + 3 > blockEnd) return;

        int relHi = raf.readByte() & 0xFF;
        int relLo = raf.readByte() & 0xFF;
        short relTimecode = (short) ((relHi << 8) | relLo);
        int flags = raf.readByte() & 0xFF;
        int lacing = (flags >> 1) & 0x03;

        long ptsUs = Math.max(0L, ticksToUs(currentClusterTimecode + relTimecode));
        byte[] prefix = selectedTrack.headerStripPrefix;

        if (lacing == 0) {
            int rem = (int) (blockEnd - raf.position());
            if (rem > 0) {
                enqueueFrame(rem, ptsUs, prefix);
            }
            return;
        }

        if (raf.position() >= blockEnd) return;
        int frameCount = (raf.readByte() & 0xFF) + 1;
        int[] sizes = new int[frameCount];

        if (lacing == 1) { // Xiph lacing
            int sum = 0;
            for (int i = 0; i < frameCount - 1; i++) {
                int s = 0;
                int b;
                do {
                    if (raf.position() >= blockEnd) return;
                    b = raf.readByte() & 0xFF;
                    s += b;
                } while (b == 255);
                sizes[i] = s;
                sum += s;
            }
            sizes[frameCount - 1] = Math.max(0, (int) (blockEnd - raf.position()) - sum);
        } else if (lacing == 2) { // Fixed-size lacing
            int rem = (int) (blockEnd - raf.position());
            int each = rem / frameCount;
            Arrays.fill(sizes, each);
        } else { // EBML lacing (lacing == 3)
            int sum = 0;
            long prevSize = readVintValue();
            if (prevSize < 0L) return;
            sizes[0] = (int) prevSize;
            sum += sizes[0];
            for (int i = 1; i < frameCount - 1; i++) {
                long delta = readSignedVintValue();
                prevSize += delta;
                if (prevSize < 0L) return;
                sizes[i] = (int) prevSize;
                sum += sizes[i];
            }
            sizes[frameCount - 1] = Math.max(0, (int) (blockEnd - raf.position()) - sum);
        }

        long stepUs = (selectedTrack.mime.contains("ac3")) ? 32_000L : 21_333L;
        for (int i = 0; i < frameCount; i++) {
            int sz = sizes[i];
            if (sz > 0 && raf.position() + sz <= blockEnd) {
                enqueueFrame(sz, ptsUs + i * stepUs, prefix);
            }
        }
    }

    private void enqueueFrame(int payloadLen, long ptsUs, byte[] prefix) throws IOException {
        int pLen = (prefix != null) ? prefix.length : 0;
        byte[] out = new byte[pLen + payloadLen];
        if (pLen > 0) System.arraycopy(prefix, 0, out, 0, pLen);
        raf.readFully(out, pLen, payloadLen);
        frameQueue.addLast(new QueuedFrame(out, ptsUs));
    }

    // ==================== EBML PRIMITIVES ====================

    private long ticksToUs(long ticks) {
        return (ticks * timecodeScaleNs) / 1000L;
    }

    private int readElementId() throws IOException {
        int first = raf.readByte() & 0xFF;
        if (first == 0) throw new IOException("Invalid EBML ID");
        int len = 1;
        int mask = 0x80;
        while (len <= 4 && (first & mask) == 0) {
            mask >>= 1;
            len++;
        }
        if (len > 4) throw new IOException("EBML ID > 4 bytes");
        int value = first;
        for (int i = 1; i < len; i++) {
            value = (value << 8) | (raf.readByte() & 0xFF);
        }
        return value;
    }

    private long readVintValue() throws IOException {
        int first = raf.readByte() & 0xFF;
        if (first == 0) throw new IOException("Invalid EBML VINT");
        int len = 1;
        int mask = 0x80;
        while (len <= 8 && (first & mask) == 0) {
            mask >>= 1;
            len++;
        }
        if (len > 8) throw new IOException("EBML VINT > 8 bytes");
        long value = first & ~mask;
        long allOnes = mask - 1;
        for (int i = 1; i < len; i++) {
            int b = raf.readByte() & 0xFF;
            value = (value << 8) | b;
            allOnes = (allOnes << 8) | 0xFFL;
        }
        return (value == allOnes) ? -1L : value;
    }

    private long readSignedVintValue() throws IOException {
        int first = raf.readByte() & 0xFF;
        int len = 1;
        int mask = 0x80;
        while (len <= 8 && (first & mask) == 0) {
            mask >>= 1;
            len++;
        }
        long value = first & ~mask;
        for (int i = 1; i < len; i++) {
            value = (value << 8) | (raf.readByte() & 0xFF);
        }
        long bias = (1L << (7 * len - 1)) - 1L;
        return value - bias;
    }

    private long readUnsignedInt(int byteLen) throws IOException {
        long v = 0L;
        for (int i = 0; i < byteLen; i++) {
            v = (v << 8) | (raf.readByte() & 0xFF);
        }
        return v;
    }

    private double readFloat(int byteLen) throws IOException {
        long bits = readUnsignedInt(byteLen);
        return (byteLen == 4) ? Float.intBitsToFloat((int) bits) : Double.longBitsToDouble(bits);
    }

    private String readUtf8(int byteLen) throws IOException {
        byte[] buf = new byte[byteLen];
        raf.readFully(buf, 0, byteLen);
        int end = byteLen;
        while (end > 0 && buf[end - 1] == 0) end--;
        return new String(buf, 0, end, StandardCharsets.UTF_8);
    }

    private static String mapCodecIdToMime(String codecId) {
        if (codecId == null) return null;
        if ("A_EAC3".equals(codecId)) return "audio/eac3";
        if ("A_AC3".equals(codecId)) return "audio/ac3";
        if (codecId.startsWith("A_AAC")) return "audio/mp4a-latm";
        if ("A_OPUS".equals(codecId)) return "audio/opus";
        if ("A_VORBIS".equals(codecId)) return "audio/vorbis";
        if ("A_MPEG/L3".equals(codecId)) return "audio/mpeg";
        if ("A_MPEG/L2".equals(codecId)) return "audio/mpeg-L2";
        if ("A_FLAC".equals(codecId)) return "audio/flac";
        if (codecId.startsWith("A_DTS")) return "audio/vnd.dts";
        if ("A_TRUEHD".equals(codecId)) return "audio/true-hd";
        return null;
    }

    /**
     * 64-bit 256 KB buffered RandomAccessFile wrapper for fast sequential & Cue-seeked MKV I/O.
     */
    private static final class BufferedRaf {
        private static final int BUF_SIZE = 256 * 1024;
        private final RandomAccessFile raf;
        private final MediaDataSource dataSource;
        private final long fileLen;
        private final byte[] buf = new byte[BUF_SIZE];
        private long bufFileOffset = 0L;
        private int bufPos = 0;
        private int bufLimit = 0;

        BufferedRaf(File file) throws IOException {
            this.raf = new RandomAccessFile(file, "r");
            this.dataSource = null;
            this.fileLen = this.raf.length();
        }

        BufferedRaf(MediaDataSource ds) throws IOException {
            this.raf = null;
            this.dataSource = ds;
            this.fileLen = ds.getSize();
        }

        long length() { return fileLen; }

        long position() { return bufFileOffset + bufPos; }

        void seek(long pos) throws IOException {
            if (pos >= bufFileOffset && pos < bufFileOffset + bufLimit) {
                bufPos = (int) (pos - bufFileOffset);
                return;
            }
            if (raf != null) {
                raf.seek(pos);
            }
            bufFileOffset = pos;
            bufPos = 0;
            bufLimit = 0;
        }

        void skip(long n) throws IOException {
            seek(position() + n);
        }

        byte readByte() throws IOException {
            if (bufPos >= bufLimit) refill();
            return buf[bufPos++];
        }

        void readFully(byte[] dst, int off, int len) throws IOException {
            int copied = 0;
            while (copied < len) {
                if (bufPos >= bufLimit) refill();
                int avail = bufLimit - bufPos;
                int chunk = Math.min(avail, len - copied);
                System.arraycopy(buf, bufPos, dst, off + copied, chunk);
                bufPos += chunk;
                copied += chunk;
            }
        }

        private void refill() throws IOException {
            bufFileOffset = bufFileOffset + bufPos;
            bufPos = 0;
            int n;
            if (raf != null) {
                raf.seek(bufFileOffset);
                n = raf.read(buf, 0, BUF_SIZE);
            } else {
                if (bufFileOffset >= fileLen) {
                    n = -1;
                } else {
                    int want = (int) Math.min(BUF_SIZE, fileLen - bufFileOffset);
                    n = dataSource.readAt(bufFileOffset, buf, 0, want);
                }
            }
            if (n <= 0) {
                bufLimit = 0;
                throw new EOFException("Unexpected EOF in MKV");
            }
            bufLimit = n;
        }

        void close() throws IOException {
            if (raf != null) {
                raf.close();
            }
        }
    }
}
