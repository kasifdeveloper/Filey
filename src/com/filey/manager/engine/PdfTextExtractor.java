package com.filey.manager.engine;

import android.graphics.pdf.PdfRenderer;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;

/**
 * Pure-Java 100% Offline PDF Text & Positioned Span Extractor + Smart Block Organizer (Zero-Gradle).
 * - Android 15+ (API 35+): native PdfRenderer.Page.getTextContents() via reflection.
 * - Android 8-15: pure-Java PDF object + FlateDecode + ToUnicode CMap + BT..ET text matrix parser
 *   yielding both clean text and normalized [0..1] bounding boxes (TextSpan) for direct on-page selection.
 */
public final class PdfTextExtractor {
    private static final int MAX_PDF_PARSE_BYTES = 16 * 1024 * 1024;

    public static final class TextSpan {
        public final String text;
        public final float nL;
        public final float nT;
        public final float nR;
        public final float nB;
        public final int lineGroup;

        public TextSpan(String text, float nL, float nT, float nR, float nB, int lineGroup) {
            this.text = text;
            this.nL = Math.max(0f, Math.min(1f, nL));
            this.nT = Math.max(0f, Math.min(1f, nT));
            this.nR = Math.max(this.nL + 0.005f, Math.min(1f, nR));
            this.nB = Math.max(this.nT + 0.005f, Math.min(1f, nB));
            this.lineGroup = lineGroup;
        }
    }

    public static final class SmartBlock {
        public static final int TYPE_HEADING = 0;
        public static final int TYPE_PARAGRAPH = 1;
        public static final int TYPE_TABLE_ROW = 2;
        /** Grouped key-value metadata pairs: columns holds [key0, val0, key1, val1, ...]. */
        public static final int TYPE_KEY_VALUE = 3;

        public final int type;
        public final String text;
        public final String[] columns;

        public SmartBlock(int type, String text, String[] columns) {
            this.type = type;
            this.text = text;
            this.columns = columns;
        }
    }

    private PdfTextExtractor() {}

    public static String extractPageText(PdfRenderer.Page openPage, File pdfFile, int pageIndex) {
        String nativeText = tryExtractNativeApi35(openPage);
        if (nativeText != null && !nativeText.trim().isEmpty()) {
            return nativeText.trim();
        }
        return extractPureJava(pdfFile, pageIndex);
    }

    /**
     * Extracts positioned words/runs on the requested 0-based PDF page in normalized [0..1]
     * top-down coordinates for direct long-press selection right on the PDF page.
     */
    public static List<TextSpan> extractPageSpans(File pdfFile, int pageIndex, float pageWidthPts, float pageHeightPts) {
        List<TextSpan> spans = new ArrayList<>();
        if (pdfFile == null || !pdfFile.exists() || pdfFile.length() <= 0L || pdfFile.length() > MAX_PDF_PARSE_BYTES) {
            return spans;
        }
        float pw = pageWidthPts > 10f ? pageWidthPts : 595f;
        float ph = pageHeightPts > 10f ? pageHeightPts : 842f;
        try {
            byte[] data = readAllBytes(pdfFile);
            String latin = new String(data, StandardCharsets.ISO_8859_1);
            Map<Integer, int[]> objBounds = indexObjects(latin);
            Map<Integer, String> cmap = buildGlobalCMap(data, latin, objBounds);

            List<Integer> pageContentObjs = findPageContentObjects(latin, objBounds, pageIndex);
            List<String> streams = new ArrayList<>();
            if (!pageContentObjs.isEmpty()) {
                for (int cObj : pageContentObjs) {
                    int[] b = objBounds.get(cObj);
                    if (b == null) continue;
                    byte[] rawStream = extractStreamBytes(data, latin, b[0], b[1]);
                    if (rawStream != null && rawStream.length > 0) {
                        streams.add(new String(rawStream, StandardCharsets.ISO_8859_1));
                    }
                }
            } else {
                int seen = 0;
                for (Map.Entry<Integer, int[]> e : objBounds.entrySet()) {
                    byte[] rawStream = extractStreamBytes(data, latin, e.getValue()[0], e.getValue()[1]);
                    if (rawStream == null || rawStream.length == 0) continue;
                    String s = new String(rawStream, StandardCharsets.ISO_8859_1);
                    if (s.contains("BT") && s.contains("ET")) {
                        if (seen == pageIndex) {
                            streams.add(s);
                            break;
                        }
                        seen++;
                    }
                }
            }

            for (String st : streams) {
                parsePositionedSpans(st, cmap, pw, ph, spans);
            }

            // Sort top-to-bottom, left-to-right and assign line groups
            Collections.sort(spans, (a, b) -> {
                if (Math.abs(a.nT - b.nT) > 0.008f) return Float.compare(a.nT, b.nT);
                return Float.compare(a.nL, b.nL);
            });
            List<TextSpan> grouped = new ArrayList<>(spans.size());
            int lineId = 0;
            float prevY = -1f;
            for (TextSpan sp : spans) {
                if (prevY >= 0f && Math.abs(sp.nT - prevY) > 0.011f) {
                    lineId++;
                }
                prevY = sp.nT;
                grouped.add(new TextSpan(sp.text, sp.nL, sp.nT, sp.nR, sp.nB, lineId));
            }
            return grouped;
        } catch (Throwable ignored) {
            return spans;
        }
    }

    /**
     * Organizes raw extracted PDF text into clean Document Titles/Headings, grouped Key-Value
     * metadata cards, structured Table rows, and smoothly merged Paragraphs for the Smart Reader.
     */
    public static List<SmartBlock> organizeBlocks(String rawText) {
        List<SmartBlock> blocks = new ArrayList<>();
        if (rawText == null || rawText.trim().isEmpty()) return blocks;

        String[] rawLines = rawText.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        StringBuilder paraBuf = new StringBuilder();
        List<String> kvAcc = new ArrayList<>();
        boolean prevWasBlank = true;
        boolean inDocumentMasthead = true;

        for (int i = 0; i < rawLines.length; i++) {
            String raw = rawLines[i];
            String line = raw.trim();
            if (line.isEmpty()) {
                flushKeyValues(kvAcc, blocks);
                flushParagraph(paraBuf, blocks);
                prevWasBlank = true;
                continue;
            }

            // 1. Detect structured Key: Value metadata lines (including apostrophes like "Father's Name:"
            //    and inline multi-pair lines like "Father's Name: X Mother's Name: Y").
            List<String> pairs = extractKeyValuePairs(line);
            if (pairs != null && !pairs.isEmpty()) {
                flushParagraph(paraBuf, blocks);
                kvAcc.addAll(pairs);
                inDocumentMasthead = false;
                prevWasBlank = false;
                continue;
            } else {
                flushKeyValues(kvAcc, blocks);
            }

            // 2. Detect structured table / multi-column rows (tabs, pipes, multi-space, or marksheet numeric clusters).
            List<String[]> multiRows = splitMarksheetOrTableRows(raw);
            if (multiRows != null && !multiRows.isEmpty()) {
                flushParagraph(paraBuf, blocks);
                inDocumentMasthead = false;
                for (String[] cols : multiRows) {
                    blocks.add(new SmartBlock(SmartBlock.TYPE_TABLE_ROW, joinCols(cols), cols));
                }
                prevWasBlank = false;
                continue;
            }

            // 3. Document masthead / heading detection (supports clean stacked university/official headers
            //    at the top of the page as well as genuine section headings).
            String normLine = normalizeSpaces(line);
            if (isGenuineHeading(normLine, inDocumentMasthead && paraBuf.length() == 0, prevWasBlank)) {
                flushParagraph(paraBuf, blocks);
                blocks.add(new SmartBlock(SmartBlock.TYPE_HEADING, normLine, null));
                prevWasBlank = false;
                continue;
            }

            inDocumentMasthead = false;

            // 4. Merge broken PDF mid-sentence or wrapped lines into clean flowing paragraphs.
            if (paraBuf.length() > 0) {
                char prev = paraBuf.charAt(paraBuf.length() - 1);
                if (prev == '-' && paraBuf.length() >= 2 && Character.isLetter(paraBuf.charAt(paraBuf.length() - 2))) {
                    paraBuf.deleteCharAt(paraBuf.length() - 1);
                } else {
                    paraBuf.append(' ');
                }
            }
            paraBuf.append(normLine);
            if ((normLine.endsWith(".") || normLine.endsWith("!") || normLine.endsWith("?"))
                    && paraBuf.length() >= 180) {
                flushParagraph(paraBuf, blocks);
            }
            prevWasBlank = false;
        }
        flushKeyValues(kvAcc, blocks);
        flushParagraph(paraBuf, blocks);
        return blocks;
    }

    private static String joinCols(String[] cols) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cols.length; i++) {
            if (i > 0) sb.append("  ");
            sb.append(cols[i]);
        }
        return sb.toString();
    }

    private static void flushKeyValues(List<String> kvAcc, List<SmartBlock> out) {
        if (kvAcc.isEmpty()) return;
        StringBuilder summary = new StringBuilder();
        for (int i = 0; i + 1 < kvAcc.size(); i += 2) {
            if (summary.length() > 0) summary.append('\n');
            summary.append(kvAcc.get(i)).append(": ").append(kvAcc.get(i + 1));
        }
        out.add(new SmartBlock(SmartBlock.TYPE_KEY_VALUE, summary.toString(), kvAcc.toArray(new String[0])));
        kvAcc.clear();
    }

    private static List<String> extractKeyValuePairs(String line) {
        if (line == null || !line.contains(":")) return null;
        if (line.length() > 260) return null;

        // 1. Comma- or semicolon-separated multi-pair lines ("State: BIHAR , District: SITAMARHI")
        String[] segments = line.split("\\s*[,;]\\s*");
        List<String> pairs = new ArrayList<>();
        if (segments.length >= 2) {
            int matched = 0;
            for (String seg : segments) {
                String[] kv = parseSingleKeyValue(seg.trim());
                if (kv != null) {
                    pairs.add(kv[0]);
                    pairs.add(kv[1]);
                    matched++;
                }
            }
            if (matched == segments.length && matched >= 2) {
                return pairs;
            }
            pairs.clear();
        }

        // 2. Space-separated inline multi-pair lines ("Father's Name: MUSTAFA ANSARI Mother's Name: SAFINA KHATOON")
        List<String> inlineMulti = splitInlineKeyValuePairs(line);
        if (inlineMulti != null && inlineMulti.size() >= 4) {
            return inlineMulti;
        }

        // 3. Single Key: Value line
        String[] single = parseSingleKeyValue(line);
        if (single != null) {
            pairs.add(single[0]);
            pairs.add(single[1]);
            return pairs;
        }
        return null;
    }

    private static List<String> splitInlineKeyValuePairs(String line) {
        List<Integer> colons = new ArrayList<>();
        for (int i = 1; i < line.length() - 1; i++) {
            if (line.charAt(i) != ':') continue;
            if (i + 2 < line.length() && line.charAt(i + 1) == '/' && line.charAt(i + 2) == '/') continue;
            if (Character.isDigit(line.charAt(i - 1)) && Character.isDigit(line.charAt(i + 1))) continue;
            colons.add(i);
        }
        if (colons.size() < 2) return null;

        int[] keyStarts = new int[colons.size()];
        keyStarts[0] = 0;
        for (int k = 1; k < colons.size(); k++) {
            int prevColon = colons.get(k - 1);
            int curColon = colons.get(k);
            String between = line.substring(prevColon + 1, curColon);
            int keyOffsetInBetween = findNextKeyStartOffset(between);
            if (keyOffsetInBetween <= 0) return null;
            keyStarts[k] = prevColon + 1 + keyOffsetInBetween;
        }

        List<String> pairs = new ArrayList<>();
        for (int k = 0; k < colons.size(); k++) {
            int start = keyStarts[k];
            int end = (k + 1 < colons.size()) ? keyStarts[k + 1] : line.length();
            String seg = line.substring(start, end).trim();
            String[] kv = parseSingleKeyValue(seg);
            if (kv == null) return null;
            pairs.add(kv[0]);
            pairs.add(kv[1]);
        }
        return pairs.size() >= 4 ? pairs : null;
    }

    private static int findNextKeyStartOffset(String between) {
        int end = between.length();
        while (end > 0 && Character.isWhitespace(between.charAt(end - 1))) end--;
        if (end <= 1) return -1;

        List<int[]> wordSpans = new ArrayList<>();
        int i = 0;
        while (i < end) {
            while (i < end && Character.isWhitespace(between.charAt(i))) i++;
            if (i >= end) break;
            int s = i;
            while (i < end && !Character.isWhitespace(between.charAt(i))) i++;
            wordSpans.add(new int[]{s, i});
        }
        if (wordSpans.size() < 2) return -1;

        int take = 0;
        for (int w = wordSpans.size() - 1; w >= 1 && take < 3; w--) {
            String word = between.substring(wordSpans.get(w)[0], wordSpans.get(w)[1]);
            if (isLikelyKeyWord(word, take == 0)) {
                take++;
            } else {
                break;
            }
        }
        if (take == 0) return -1;
        return wordSpans.get(wordSpans.size() - take)[0];
    }

    private static boolean isLikelyKeyWord(String word, boolean isLastKeyWord) {
        if (word.isEmpty() || word.length() > 18) return false;
        boolean hasLower = false;
        boolean hasUpper = false;
        boolean hasDigit = false;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (Character.isLowerCase(c)) hasLower = true;
            else if (Character.isUpperCase(c)) hasUpper = true;
            else if (Character.isDigit(c)) hasDigit = true;
            else if (c != '\'' && c != '\u2019' && c != '.' && c != '/' && c != '-' && c != '&') {
                return false;
            }
        }
        if (hasDigit) return false;
        // Title-case word (e.g., "Mother's", "Name", "Roll", "No.") or connector ("of")
        if (Character.isUpperCase(word.charAt(0)) && hasLower) return true;
        if (!isLastKeyWord && ("of".equalsIgnoreCase(word) || "and".equalsIgnoreCase(word) || "&".equals(word))) {
            return true;
        }
        // Short uppercase abbreviations as final key word (e.g., "ID", "DOB", "PIN")
        return isLastKeyWord && hasUpper && !hasLower && word.length() <= 4;
    }

    private static String[] parseSingleKeyValue(String seg) {
        if (seg == null || seg.length() < 4) return null;
        int colon = seg.indexOf(':');
        if (colon <= 0 || colon >= seg.length() - 1) return null;
        // Skip URLs (http://, https://) and timestamps (12:30)
        if (colon + 2 < seg.length() && seg.charAt(colon + 1) == '/' && seg.charAt(colon + 2) == '/') return null;
        if (Character.isDigit(seg.charAt(colon - 1)) && Character.isDigit(seg.charAt(colon + 1))) return null;

        String key = seg.substring(0, colon).trim();
        String val = seg.substring(colon + 1).trim();
        if (key.isEmpty() || val.isEmpty()) return null;
        if (key.length() > 38 || val.length() > 140) return null;
        // Key should be 1..5 words, mostly letters/digits/spaces/apostrophes
        String[] keyWords = key.split("\\s+");
        if (keyWords.length > 5) return null;
        boolean hasLetter = false;
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (Character.isLetter(c)) hasLetter = true;
            else if (!Character.isDigit(c) && c != ' ' && c != '/' && c != '-' && c != '.'
                    && c != '#' && c != '(' && c != ')' && c != '\'' && c != '\u2019' && c != '&') {
                return null;
            }
        }
        if (!hasLetter) return null;
        return new String[] { normalizeSpaces(key), normalizeSpaces(val) };
    }

    private static boolean isGenuineHeading(String line, boolean isMastheadPosition, boolean prevWasBlank) {
        int len = line.length();
        if (len < 4 || len > 92) return false;
        if (line.endsWith(",") || line.endsWith(";")) return false;
        String[] words = line.split("\\s+");

        // Document masthead lines at top of page (stacked university / official titles & subtitles)
        if (isMastheadPosition && words.length >= 2 && words.length <= 14 && !line.endsWith(".")) {
            return true;
        }
        if (!prevWasBlank) return false;
        if (words.length < 2 || words.length > 10 || line.endsWith(".")) return false;

        // Numbered section heading: "1. Introduction", "2.3 Overview"
        if (Character.isDigit(line.charAt(0)) && (line.contains(". ") || line.contains(") "))) {
            return true;
        }
        // ALL-CAPS heading with at least 4 letters
        int letters = 0;
        int uppers = 0;
        for (int i = 0; i < len; i++) {
            char c = line.charAt(i);
            if (Character.isLetter(c)) {
                letters++;
                if (Character.isUpperCase(c)) uppers++;
            }
        }
        if (letters >= 4 && uppers == letters) return true;

        // Title-Case multi-word heading (>= 65% of words start with uppercase)
        int titleWords = 0;
        for (String w : words) {
            if (!w.isEmpty() && Character.isUpperCase(w.charAt(0))) titleWords++;
        }
        return words.length >= 3 && (titleWords * 100 / words.length) >= 65;
    }

    private static String normalizeSpaces(String s) {
        return s.replaceAll("\\s+", " ").trim();
    }

    private static void flushParagraph(StringBuilder buf, List<SmartBlock> out) {
        if (buf.length() == 0) return;
        String text = buf.toString().trim();
        if (!text.isEmpty()) {
            out.add(new SmartBlock(SmartBlock.TYPE_PARAGRAPH, text, null));
        }
        buf.setLength(0);
    }

    private static List<String[]> splitMarksheetOrTableRows(String rawLine) {
        String[] basic = splitTableColumns(rawLine);
        if (basic != null) {
            List<String[]> one = new ArrayList<>(1);
            one.add(basic);
            return one;
        }
        if (rawLine == null) return null;
        String norm = normalizeSpaces(rawLine);
        if (norm.length() < 12) return null;

        // Split concatenated single-line marksheet rows where a grade + grade-point ends a row
        // (uses Matcher instead of variable-length lookbehind for 100% Android API 26+ regex safety)
        List<String> subRows = new ArrayList<>();
        Matcher rowEnd = Pattern.compile("\\b(?:[A-F][+\\-]?|O|P)\\s+\\d{1,2}\\s+(?=[A-Za-z])").matcher(norm);
        int lastStart = 0;
        while (rowEnd.find()) {
            String piece = norm.substring(lastStart, rowEnd.end()).trim();
            if (!piece.isEmpty()) subRows.add(piece);
            lastStart = rowEnd.end();
        }
        String tail = norm.substring(lastStart).trim();
        if (!tail.isEmpty()) subRows.add(tail);

        List<String[]> parsed = new ArrayList<>();
        for (String sr : subRows) {
            String[] cols = parseNumericClusterRow(sr);
            if (cols != null) {
                parsed.add(cols);
            }
        }
        if (!parsed.isEmpty() && parsed.size() == subRows.size()) {
            return parsed;
        }
        return null;
    }

    /**
     * Detects a tabular row composed of a text label followed by >= 3 compact numeric/grade cells
     * (common in university marksheets, scorecards, and invoices where PDF flattens column gaps to 1 space).
     */
    private static String[] parseNumericClusterRow(String row) {
        String[] tokens = row.split("\\s+");
        if (tokens.length < 5) return null;
        int numStart = tokens.length;
        int clusterCount = 0;
        for (int i = tokens.length - 1; i >= 1; i--) {
            if (isCompactTableCell(tokens[i])) {
                numStart = i;
                clusterCount++;
            } else {
                break;
            }
        }
        if (clusterCount < 3 || numStart < 1) return null;
        StringBuilder label = new StringBuilder();
        for (int i = 0; i < numStart; i++) {
            if (i > 0) label.append(' ');
            label.append(tokens[i]);
        }
        String labelStr = label.toString().trim();
        if (labelStr.length() < 2) return null;
        // Reject prose lines that happen to end with a date/numbers
        if (labelStr.endsWith(".") || labelStr.endsWith(":")) return null;

        String[] cols = new String[1 + clusterCount];
        cols[0] = labelStr;
        for (int i = 0; i < clusterCount; i++) {
            cols[1 + i] = tokens[numStart + i];
        }
        return cols;
    }

    private static boolean isCompactTableCell(String tok) {
        if (tok.isEmpty() || tok.length() > 7) return false;
        if (tok.matches("\\d{1,4}(?:\\.\\d{1,2})?%?")) return true;
        if (tok.matches("[A-F][+\\-]?|O|AB|PASS|FAIL|-")) return true;
        return false;
    }

    private static String[] splitTableColumns(String rawLine) {
        if (rawLine == null) return null;
        String trimmed = rawLine.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.contains("\t")) {
            return cleanCols(trimmed.split("\t+"), 2);
        }
        if (trimmed.contains("|")) {
            return cleanCols(trimmed.split("\\s*\\|\\s*"), 2);
        }
        if (trimmed.contains("   ")) {
            return cleanCols(trimmed.split("\\s{3,}"), 2);
        }
        if (trimmed.contains("  ")) {
            // 2+ spaces qualifies as a table row only when it yields 3+ distinct columns
            return cleanCols(trimmed.split("\\s{2,}"), 3);
        }
        return null;
    }

    private static String[] cleanCols(String[] parts, int minCols) {
        List<String> list = new ArrayList<>();
        for (String p : parts) {
            String t = p.trim();
            if (!t.isEmpty()) list.add(t);
        }
        return list.size() >= minCols ? list.toArray(new String[0]) : null;
    }

    @SuppressWarnings("unchecked")
    private static String tryExtractNativeApi35(PdfRenderer.Page page) {
        if (page == null || Build.VERSION.SDK_INT < 35) return null;
        try {
            Method mGetTexts = page.getClass().getMethod("getTextContents");
            Object res = mGetTexts.invoke(page);
            if (!(res instanceof List<?>)) return null;
            List<?> items = (List<?>) res;
            StringBuilder sb = new StringBuilder();
            for (Object item : items) {
                if (item == null) continue;
                Method mText = item.getClass().getMethod("getText");
                Object t = mText.invoke(item);
                if (t instanceof CharSequence) {
                    String s = t.toString();
                    if (!s.isEmpty()) {
                        if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append('\n');
                        sb.append(s);
                    }
                }
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static String extractPureJava(File pdfFile, int pageIndex) {
        if (pdfFile == null || !pdfFile.exists() || pdfFile.length() <= 0L) return "";
        if (pdfFile.length() > MAX_PDF_PARSE_BYTES) return "";
        try {
            byte[] data = readAllBytes(pdfFile);
            String latin = new String(data, StandardCharsets.ISO_8859_1);
            Map<Integer, int[]> objBounds = indexObjects(latin);
            Map<Integer, String> cmap = buildGlobalCMap(data, latin, objBounds);

            List<Integer> pageContentObjs = findPageContentObjects(latin, objBounds, pageIndex);
            StringBuilder out = new StringBuilder();

            if (!pageContentObjs.isEmpty()) {
                for (int cObj : pageContentObjs) {
                    int[] b = objBounds.get(cObj);
                    if (b == null) continue;
                    byte[] stream = extractStreamBytes(data, latin, b[0], b[1]);
                    if (stream != null && stream.length > 0) {
                        String parsed = parseContentStreamText(new String(stream, StandardCharsets.ISO_8859_1), cmap);
                        if (!parsed.isEmpty()) {
                            if (out.length() > 0) out.append('\n');
                            out.append(parsed);
                        }
                    }
                }
            } else {
                int foundStreams = 0;
                for (Map.Entry<Integer, int[]> e : objBounds.entrySet()) {
                    byte[] stream = extractStreamBytes(data, latin, e.getValue()[0], e.getValue()[1]);
                    if (stream == null || stream.length == 0) continue;
                    String s = new String(stream, StandardCharsets.ISO_8859_1);
                    if (s.contains("BT") && s.contains("ET")) {
                        if (foundStreams == pageIndex) {
                            String parsed = parseContentStreamText(s, cmap);
                            if (!parsed.isEmpty()) out.append(parsed);
                            break;
                        }
                        foundStreams++;
                    }
                }
            }

            return cleanExtractedText(out.toString());
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static Map<Integer, int[]> indexObjects(String latin) {
        Map<Integer, int[]> objBounds = new HashMap<>();
        Pattern objPat = Pattern.compile("(\\d+)\\s+\\d+\\s+obj\\b");
        Matcher om = objPat.matcher(latin);
        while (om.find()) {
            int objNum = Integer.parseInt(om.group(1));
            int bodyStart = om.end();
            int endObj = latin.indexOf("endobj", bodyStart);
            if (endObj > bodyStart) {
                objBounds.put(objNum, new int[]{bodyStart, endObj});
            }
        }
        return objBounds;
    }

    private static Map<Integer, String> buildGlobalCMap(byte[] data, String latin, Map<Integer, int[]> objBounds) {
        Map<Integer, String> cmap = new HashMap<>();
        for (Map.Entry<Integer, int[]> e : objBounds.entrySet()) {
            byte[] stream = extractStreamBytes(data, latin, e.getValue()[0], e.getValue()[1]);
            if (stream != null && stream.length > 0) {
                String s = new String(stream, StandardCharsets.ISO_8859_1);
                if (s.contains("beginbfchar") || s.contains("beginbfrange")) {
                    parseToUnicodeCMap(s, cmap);
                }
            }
        }
        return cmap;
    }

    private static void parsePositionedSpans(String stream, Map<Integer, String> cmap, float pw, float ph, List<TextSpan> out) {
        int idx = 0;
        int len = stream.length();
        while (idx < len) {
            int bt = stream.indexOf("BT", idx);
            if (bt < 0) break;
            int et = stream.indexOf("ET", bt + 2);
            if (et < 0) break;
            String block = stream.substring(bt + 2, et);
            extractPositionedFromBlock(block, cmap, pw, ph, out);
            idx = et + 2;
        }
    }

    private static void extractPositionedFromBlock(String block, Map<Integer, String> cmap, float pw, float ph, List<TextSpan> out) {
        float tx = 0f;
        float ty = 0f;
        float fontSize = 11f;
        float leading = 13f;
        float scaleX = 1f;
        List<Float> numStack = new ArrayList<>(8);

        int i = 0;
        int n = block.length();
        while (i < n) {
            char c = block.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == '(') {
                int[] next = new int[1];
                String lit = readLiteralString(block, i, next);
                emitWordSpans(lit, tx, ty, fontSize * scaleX, pw, ph, out);
                tx += lit.length() * fontSize * 0.48f * scaleX;
                numStack.clear();
                i = next[0];
            } else if (c == '<' && i + 1 < n && block.charAt(i + 1) != '<') {
                int end = block.indexOf('>', i + 1);
                if (end < 0) break;
                String hex = block.substring(i + 1, end).replaceAll("\\s+", "");
                String decoded = decodePdfHexString(hex, cmap);
                emitWordSpans(decoded, tx, ty, fontSize * scaleX, pw, ph, out);
                tx += decoded.length() * fontSize * 0.48f * scaleX;
                numStack.clear();
                i = end + 1;
            } else if (c == '[') {
                int end = findArrayEnd(block, i);
                if (end < 0) {
                    i++;
                } else {
                    StringBuilder sb = new StringBuilder();
                    parseTJArray(block.substring(i + 1, end), cmap, sb);
                    String txt = sb.toString();
                    emitWordSpans(txt, tx, ty, fontSize * scaleX, pw, ph, out);
                    tx += txt.length() * fontSize * 0.48f * scaleX;
                    numStack.clear();
                    i = end + 1;
                }
            } else if (c == '-' || c == '+' || c == '.' || Character.isDigit(c)) {
                int s = i;
                i++;
                while (i < n && (Character.isDigit(block.charAt(i)) || block.charAt(i) == '.')) i++;
                try {
                    numStack.add(Float.parseFloat(block.substring(s, i)));
                } catch (Throwable ignored) {}
            } else if (c == '/') {
                i++;
                while (i < n && !Character.isWhitespace(block.charAt(i)) && block.charAt(i) != '/' && block.charAt(i) != '(' && block.charAt(i) != '[') i++;
            } else {
                int s = i;
                while (i < n && !Character.isWhitespace(block.charAt(i)) && block.charAt(i) != '(' && block.charAt(i) != '<' && block.charAt(i) != '[') i++;
                String op = block.substring(s, i);
                if ("Tm".equals(op) && numStack.size() >= 6) {
                    int base = numStack.size() - 6;
                    float a = Math.abs(numStack.get(base));
                    scaleX = a > 0.05f ? a : 1f;
                    tx = numStack.get(base + 4);
                    ty = numStack.get(base + 5);
                } else if (("Td".equals(op) || "TD".equals(op)) && numStack.size() >= 2) {
                    float dx = numStack.get(numStack.size() - 2);
                    float dy = numStack.get(numStack.size() - 1);
                    tx += dx;
                    ty += dy;
                    if ("TD".equals(op)) leading = -dy;
                } else if ("T*".equals(op)) {
                    ty -= leading;
                } else if ("TL".equals(op) && !numStack.isEmpty()) {
                    leading = numStack.get(numStack.size() - 1);
                } else if ("Tf".equals(op) && !numStack.isEmpty()) {
                    float fs = Math.abs(numStack.get(numStack.size() - 1));
                    if (fs >= 3f && fs <= 120f) fontSize = fs;
                }
                numStack.clear();
            }
        }
    }

    private static void emitWordSpans(String text, float tx, float ty, float effectiveSize, float pw, float ph, List<TextSpan> out) {
        if (text == null || text.trim().isEmpty()) return;
        float charW = Math.max(2.5f, effectiveSize * 0.48f);
        float h = Math.max(6f, effectiveSize * 1.15f);
        float topY = ph - ty - h * 0.85f;
        float botY = topY + h;

        int len = text.length();
        int i = 0;
        while (i < len) {
            while (i < len && Character.isWhitespace(text.charAt(i))) i++;
            if (i >= len) break;
            int start = i;
            while (i < len && !Character.isWhitespace(text.charAt(i))) i++;
            String word = text.substring(start, i);
            float wLeft = tx + start * charW;
            float wRight = tx + i * charW;
            float nL = wLeft / pw;
            float nR = wRight / pw;
            float nT = topY / ph;
            float nB = botY / ph;
            if (nR > 0f && nL < 1f && nB > 0f && nT < 1f) {
                out.add(new TextSpan(word, nL, nT, nR, nB, 0));
            }
        }
    }

    private static List<Integer> findPageContentObjects(String latin, Map<Integer, int[]> objBounds, int pageIndex) {
        List<Integer> pageObjs = new ArrayList<>();
        Pattern typePage = Pattern.compile("/Type\\s*/Page\\b(?!s)");
        for (Map.Entry<Integer, int[]> e : objBounds.entrySet()) {
            String body = latin.substring(e.getValue()[0], Math.min(e.getValue()[1], e.getValue()[0] + 2048));
            if (typePage.matcher(body).find()) {
                pageObjs.add(e.getKey());
            }
        }
        Collections.sort(pageObjs);
        List<Integer> contentIds = new ArrayList<>();
        if (pageIndex < 0 || pageIndex >= pageObjs.size()) return contentIds;

        int[] bounds = objBounds.get(pageObjs.get(pageIndex));
        if (bounds == null) return contentIds;
        String pageDict = latin.substring(bounds[0], bounds[1]);

        Matcher single = Pattern.compile("/Contents\\s+(\\d+)\\s+\\d+\\s+R").matcher(pageDict);
        if (single.find()) {
            contentIds.add(Integer.parseInt(single.group(1)));
            return contentIds;
        }
        Matcher arr = Pattern.compile("/Contents\\s*\\[([^\\]]+)\\]").matcher(pageDict);
        if (arr.find()) {
            Matcher ref = Pattern.compile("(\\d+)\\s+\\d+\\s+R").matcher(arr.group(1));
            while (ref.find()) {
                contentIds.add(Integer.parseInt(ref.group(1)));
            }
        }
        return contentIds;
    }

    private static byte[] extractStreamBytes(byte[] raw, String latin, int start, int end) {
        int sIdx = latin.indexOf("stream", start);
        if (sIdx < 0 || sIdx >= end) return null;
        int eIdx = latin.indexOf("endstream", sIdx + 6);
        if (eIdx < 0 || eIdx > end) return null;

        int dataStart = sIdx + 6;
        if (dataStart < eIdx && raw[dataStart] == '\r') dataStart++;
        if (dataStart < eIdx && raw[dataStart] == '\n') dataStart++;
        int dataEnd = eIdx;
        while (dataEnd > dataStart && (raw[dataEnd - 1] == '\n' || raw[dataEnd - 1] == '\r')) {
            dataEnd--;
        }
        int len = dataEnd - dataStart;
        if (len <= 0) return null;

        String header = latin.substring(start, sIdx);
        if (header.contains("/FlateDecode")) {
            return inflateZlib(raw, dataStart, len);
        }
        if (header.contains("/DCTDecode") || header.contains("/JPXDecode") || header.contains("/CCITTFaxDecode")) {
            return null;
        }
        byte[] plain = new byte[len];
        System.arraycopy(raw, dataStart, plain, 0, len);
        return plain;
    }

    private static byte[] inflateZlib(byte[] src, int offset, int len) {
        Inflater inf = new Inflater();
        try {
            inf.setInput(src, offset, len);
            ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.min(len * 4, 262144));
            byte[] buf = new byte[8192];
            int total = 0;
            while (!inf.finished() && total < 4 * 1024 * 1024) {
                int n = inf.inflate(buf);
                if (n <= 0) {
                    if (inf.needsInput() || inf.needsDictionary()) break;
                } else {
                    baos.write(buf, 0, n);
                    total += n;
                }
            }
            return baos.toByteArray();
        } catch (Throwable ignored) {
            return null;
        } finally {
            inf.end();
        }
    }

    private static void parseToUnicodeCMap(String s, Map<Integer, String> cmap) {
        Matcher bfChar = Pattern.compile("beginbfchar(.*?)endbfchar", Pattern.DOTALL).matcher(s);
        while (bfChar.find()) {
            Matcher pair = Pattern.compile("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").matcher(bfChar.group(1));
            while (pair.find()) {
                try {
                    int code = Integer.parseInt(pair.group(1), 16);
                    cmap.put(code, decodeUtf16Hex(pair.group(2)));
                } catch (Throwable ignored) {}
            }
        }
        Matcher bfRange = Pattern.compile("beginbfrange(.*?)endbfrange", Pattern.DOTALL).matcher(s);
        while (bfRange.find()) {
            Matcher rng = Pattern.compile("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").matcher(bfRange.group(1));
            while (rng.find()) {
                try {
                    int lo = Integer.parseInt(rng.group(1), 16);
                    int hi = Integer.parseInt(rng.group(2), 16);
                    int dst = Integer.parseInt(rng.group(3), 16);
                    int cap = Math.min(hi, lo + 256);
                    for (int c = lo; c <= cap; c++) {
                        cmap.put(c, new String(Character.toChars(dst + (c - lo))));
                    }
                } catch (Throwable ignored) {}
            }
        }
    }

    private static String decodeUtf16Hex(String hex) {
        if (hex.length() % 2 != 0) hex = hex + "0";
        byte[] b = new byte[hex.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return b.length >= 2 ? new String(b, StandardCharsets.UTF_16BE) : new String(b, StandardCharsets.ISO_8859_1);
    }

    private static String parseContentStreamText(String stream, Map<Integer, String> cmap) {
        StringBuilder sb = new StringBuilder();
        int idx = 0;
        int len = stream.length();
        while (idx < len) {
            int bt = stream.indexOf("BT", idx);
            if (bt < 0) break;
            int et = stream.indexOf("ET", bt + 2);
            if (et < 0) break;
            String block = stream.substring(bt + 2, et);
            extractFromTextBlock(block, cmap, sb);
            if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append('\n');
            idx = et + 2;
        }
        return sb.toString();
    }

    private static void extractFromTextBlock(String block, Map<Integer, String> cmap, StringBuilder out) {
        int i = 0;
        int n = block.length();
        while (i < n) {
            char c = block.charAt(i);
            if (c == '(') {
                int[] next = new int[1];
                out.append(readLiteralString(block, i, next));
                i = next[0];
            } else if (c == '<' && i + 1 < n && block.charAt(i + 1) != '<') {
                int end = block.indexOf('>', i + 1);
                if (end < 0) break;
                String hex = block.substring(i + 1, end).replaceAll("\\s+", "");
                out.append(decodePdfHexString(hex, cmap));
                i = end + 1;
            } else if (c == '[') {
                int end = findArrayEnd(block, i);
                if (end < 0) i++;
                else {
                    parseTJArray(block.substring(i + 1, end), cmap, out);
                    i = end + 1;
                }
            } else if (c == 'T' && i + 1 < n) {
                char c2 = block.charAt(i + 1);
                if (c2 == '*' || c2 == 'd' || c2 == 'D') {
                    if (out.length() > 0 && out.charAt(out.length() - 1) != '\n' && out.charAt(out.length() - 1) != ' ') {
                        out.append(c2 == '*' ? '\n' : ' ');
                    }
                    i += 2;
                } else i++;
            } else i++;
        }
    }

    private static void parseTJArray(String arr, Map<Integer, String> cmap, StringBuilder out) {
        int i = 0;
        int n = arr.length();
        while (i < n) {
            char c = arr.charAt(i);
            if (c == '(') {
                int[] next = new int[1];
                out.append(readLiteralString(arr, i, next));
                i = next[0];
            } else if (c == '<') {
                int end = arr.indexOf('>', i + 1);
                if (end < 0) break;
                String hex = arr.substring(i + 1, end).replaceAll("\\s+", "");
                out.append(decodePdfHexString(hex, cmap));
                i = end + 1;
            } else if (c == '-' || Character.isDigit(c)) {
                int start = i;
                while (i < n && (arr.charAt(i) == '-' || arr.charAt(i) == '.' || Character.isDigit(arr.charAt(i)))) i++;
                try {
                    float kern = Float.parseFloat(arr.substring(start, i));
                    if (kern < -180f && out.length() > 0 && out.charAt(out.length() - 1) != ' ') {
                        out.append(' ');
                    }
                } catch (Throwable ignored) {}
            } else i++;
        }
    }

    private static String readLiteralString(String s, int start, int[] outNext) {
        StringBuilder sb = new StringBuilder();
        int i = start + 1;
        int n = s.length();
        int depth = 1;
        while (i < n && depth > 0) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < n) {
                char esc = s.charAt(i + 1);
                if (esc == 'n') { sb.append('\n'); i += 2; }
                else if (esc == 'r') { sb.append('\r'); i += 2; }
                else if (esc == 't') { sb.append('\t'); i += 2; }
                else if (esc == '(' || esc == ')' || esc == '\\') { sb.append(esc); i += 2; }
                else if (esc >= '0' && esc <= '7') {
                    int end = Math.min(n, i + 4);
                    int j = i + 1;
                    while (j < end && s.charAt(j) >= '0' && s.charAt(j) <= '7') j++;
                    try { sb.append((char) Integer.parseInt(s.substring(i + 1, j), 8)); } catch (Throwable ignored) {}
                    i = j;
                } else { sb.append(esc); i += 2; }
            } else if (c == '(') { depth++; sb.append(c); i++; }
            else if (c == ')') { depth--; if (depth > 0) sb.append(c); i++; }
            else { sb.append(c); i++; }
        }
        outNext[0] = i;
        return sb.toString();
    }

    private static int findArrayEnd(String s, int start) {
        int i = start + 1;
        int n = s.length();
        boolean inLit = false;
        while (i < n) {
            char c = s.charAt(i);
            if (inLit) {
                if (c == '\\') i += 2;
                else { if (c == ')') inLit = false; i++; }
            } else {
                if (c == '(') inLit = true;
                else if (c == ']') return i;
                i++;
            }
        }
        return -1;
    }

    private static String decodePdfHexString(String hex, Map<Integer, String> cmap) {
        if (hex.isEmpty()) return "";
        if (hex.length() % 2 != 0) hex = hex + "0";
        StringBuilder sb = new StringBuilder();
        if (!cmap.isEmpty() && hex.length() % 4 == 0) {
            boolean allMapped = true;
            StringBuilder mapped = new StringBuilder();
            for (int i = 0; i < hex.length(); i += 4) {
                int code = Integer.parseInt(hex.substring(i, i + 4), 16);
                String ch = cmap.get(code);
                if (ch != null) mapped.append(ch);
                else { allMapped = false; break; }
            }
            if (allMapped && mapped.length() > 0) return mapped.toString();
        }
        for (int i = 0; i < hex.length(); i += 2) {
            int b = Integer.parseInt(hex.substring(i, i + 2), 16);
            String ch = cmap.get(b);
            if (ch != null) sb.append(ch);
            else if (b >= 32 && b < 127) sb.append((char) b);
        }
        return sb.toString();
    }

    private static String cleanExtractedText(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String s = raw.replace("\r\n", "\n").replace('\r', '\n');
        s = s.replaceAll("[ \\t]+", " ");
        s = s.replaceAll("\\n{3,}", "\n\n");
        return s.trim();
    }

    private static byte[] readAllBytes(File file) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream((int) Math.min(file.length(), 1024 * 1024));
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = fis.read(buf)) > 0) baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }
}
