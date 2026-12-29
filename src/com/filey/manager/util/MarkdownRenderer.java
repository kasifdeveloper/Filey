package com.filey.manager.util;

import android.content.Context;

import com.filey.manager.R;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java GitHub-Flavored Markdown to styled HTML5 renderer for Filey.
 * Adapts automatically to Filey's Light/Dark theme and active AccentPalette.
 */
public final class MarkdownRenderer {

    private static final Pattern P_HEADING = Pattern.compile("^(#{1,6})\\s+(.*?)(?:\\s+#+)?\\s*$");
    private static final Pattern P_HR = Pattern.compile("^\\s*(?:[-*_]\\s*){3,}$");
    private static final Pattern P_TASK = Pattern.compile("^\\s*[-*+]\\s+\\[([ xX])]\\s+(.*)$");
    private static final Pattern P_UL = Pattern.compile("^\\s*[-*+]\\s+(.*)$");
    private static final Pattern P_OL = Pattern.compile("^\\s*\\d+\\.\\s+(.*)$");
    private static final Pattern P_TABLE_SEP = Pattern.compile("^\\s*\\|?\\s*:?-{3,}:?\\s*(?:\\|\\s*:?-{3,}:?\\s*)*\\|?\\s*$");

    private static final Pattern P_IMG = Pattern.compile("!\\[([^\\]]*)]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)");
    private static final Pattern P_LINK = Pattern.compile("\\[([^\\]]+)]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)");
    private static final Pattern P_BOLD_ITALIC = Pattern.compile("\\*\\*\\*(.+?)\\*\\*\\*");
    private static final Pattern P_BOLD = Pattern.compile("\\*\\*(.+?)\\*\\*|__(.+?)__");
    private static final Pattern P_STRIKE = Pattern.compile("~~(.+?)~~");
    private static final Pattern P_ITALIC = Pattern.compile("(?<!\\*)\\*(?!\\*)(.+?)(?<!\\*)\\*(?!\\*)|(?<!_)_(?!_)(.+?)(?<!_)_(?!_)");

    private MarkdownRenderer() {}

    public static String renderToHtml(Context ctx, String markdown) {
        boolean dark = ctx != null && ThemeHelper.isNightActive(ctx);
        int accentColor = ctx != null ? AccentPalette.getAccentColor(ctx) : 0xFF0E7C7B;
        int canvasColor = ctx != null ? ctx.getColor(R.color.fy_canvas) : (dark ? 0xFF0F1215 : 0xFFF7F7F5);
        int cardColor = ctx != null ? ctx.getColor(R.color.fy_card) : (dark ? 0xFF181C21 : 0xFFFFFFFF);
        int textPrimary = ctx != null ? ctx.getColor(R.color.text_primary) : (dark ? 0xFFF2F4F7 : 0xFF14181F);
        int textSecondary = ctx != null ? ctx.getColor(R.color.text_secondary) : (dark ? 0xFF9AA5B4 : 0xFF5A6572);

        String bg = HtmlThemeInjector.toHex(cardColor);
        String surface = HtmlThemeInjector.toHex(canvasColor);
        String fg = HtmlThemeInjector.toHex(textPrimary);
        String muted = HtmlThemeInjector.toHex(textSecondary);
        String accent = HtmlThemeInjector.toHex(accentColor);
        String border = dark ? "#2A313A" : "#E1E5EA";
        String codeBg = dark ? "#141920" : "#F1F4F8";
        String quoteBg = dark ? "rgba(255,255,255,0.03)" : "rgba(0,0,0,0.025)";
        String zebra = dark ? "rgba(255,255,255,0.025)" : "rgba(0,0,0,0.02)";

        String body = convertBody(markdown == null ? "" : markdown);

        StringBuilder sb = new StringBuilder(body.length() + 2600);
        sb.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"/>")
          .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1.0,maximum-scale=5.0,user-scalable=yes\"/>")
          .append("<style>")
          .append("*{box-sizing:border-box;}")
          .append("html,body{margin:0;padding:0;background:").append(bg).append(";color:").append(fg)
          .append(";font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;font-size:14px;line-height:1.58;-webkit-font-smoothing:antialiased;word-wrap:break-word;overflow-x:hidden;}")
          .append(".md-wrap{width:100%;max-width:100%;margin:0;padding:12px 12px 44px 12px;}")
          .append("h1,h2,h3,h4,h5,h6{margin:1.35em 0 0.55em 0;font-weight:700;line-height:1.28;color:").append(fg).append(";}")
          .append("h1{font-size:1.72em;padding-bottom:0.3em;border-bottom:1.5px solid ").append(border).append(";margin-top:0.2em;}")
          .append("h2{font-size:1.38em;padding-bottom:0.24em;border-bottom:1px solid ").append(border).append(";}")
          .append("h3{font-size:1.16em;}h4{font-size:1.03em;}h5,h6{font-size:0.94em;color:").append(muted).append(";}")
          .append("p{margin:0.65em 0;}")
          .append("a{color:").append(accent).append(";text-decoration:none;border-bottom:1px solid ").append(accent).append("44;}")
          .append("strong{font-weight:700;}del{opacity:0.65;}")
          .append("hr{border:none;height:1.5px;background:").append(border).append(";margin:1.5em 0;border-radius:2px;}")
          .append("blockquote{margin:0.9em 0;padding:10px 14px;border-left:3.5px solid ").append(accent)
          .append(";background:").append(quoteBg).append(";border-radius:0 12px 12px 0;color:").append(muted).append(";}")
          .append("blockquote p{margin:0.25em 0;}")
          .append("code{font-family:'JetBrains Mono',ui-monospace,SFMono-Regular,Menlo,monospace;font-size:0.87em;background:")
          .append(codeBg).append(";padding:2px 6px;border-radius:6px;border:1px solid ").append(border).append(";}")
          .append(".code-card{margin:1em 0;border-radius:14px;overflow:hidden;border:1px solid ").append(border).append(";background:").append(codeBg).append(";}")
          .append(".code-lang{font-size:11px;font-weight:600;letter-spacing:0.04em;text-transform:uppercase;color:").append(muted)
          .append(";padding:6px 12px;border-bottom:1px solid ").append(border).append(";background:").append(surface).append(";}")
          .append("pre{margin:0;padding:10px 12px;overflow-x:auto;-webkit-overflow-scrolling:touch;}")
          .append("pre code{background:none;border:none;padding:0;font-size:13px;line-height:1.55;white-space:pre;}")
          .append("ul,ol{margin:0.6em 0;padding-left:1.5em;}li{margin:0.28em 0;}")
          .append("ul.task-list{list-style:none;padding-left:0.2em;}")
          .append("li.task-item{display:flex;align-items:flex-start;gap:9px;margin:0.35em 0;}")
          .append(".chk{display:inline-flex;align-items:center;justify-content:center;width:18px;height:18px;min-width:18px;margin-top:3px;border-radius:5px;border:1.5px solid ")
          .append(border).append(";font-size:12px;font-weight:700;}")
          .append(".chk.done{background:").append(accent).append(";border-color:").append(accent).append(";color:#FFFFFF;}")
          .append(".tbl-wrap{margin:0.85em 0;width:100%;overflow-x:auto;-webkit-overflow-scrolling:touch;border-radius:12px;border:1px solid ").append(border).append(";background:").append(surface).append(";}")
          .append("table{width:100%;border-collapse:collapse;table-layout:auto;font-size:12.5px;line-height:1.42;}")
          .append("th,td{padding:7px 8px;vertical-align:top;word-break:break-word;overflow-wrap:anywhere;border-bottom:1px solid ").append(border).append(";text-align:left;}")
          .append("th{font-weight:700;background:").append(codeBg).append(";}")
          .append("tr:last-child td{border-bottom:none;}")
          .append("tbody tr:nth-child(even){background:").append(zebra).append(";}")
          .append("img{max-width:100%;height:auto;border-radius:12px;margin:0.6em 0;display:block;}")
          .append("</style></head><body><div class=\"md-wrap\">")
          .append(body)
          .append("</div></body></html>");
        return sb.toString();
    }

    private static String convertBody(String md) {
        String normalized = md.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);
        StringBuilder out = new StringBuilder(normalized.length() + 512);

        int i = 0;
        int n = lines.length;
        while (i < n) {
            String line = lines[i];
            String trimmed = line.trim();

            if (trimmed.isEmpty()) {
                i++;
                continue;
            }

            // Fenced code block
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                String fence = trimmed.startsWith("```") ? "```" : "~~~";
                String lang = trimmed.substring(3).trim();
                StringBuilder code = new StringBuilder();
                i++;
                while (i < n && !lines[i].trim().startsWith(fence)) {
                    if (code.length() > 0) code.append('\n');
                    code.append(lines[i]);
                    i++;
                }
                if (i < n) i++; // skip closing fence
                out.append("<div class=\"code-card\">");
                if (!lang.isEmpty()) {
                    out.append("<div class=\"code-lang\">").append(escapeHtml(lang)).append("</div>");
                }
                out.append("<pre><code>").append(escapeHtml(code.toString())).append("</code></pre></div>");
                continue;
            }

            // Heading
            Matcher mh = P_HEADING.matcher(line);
            if (mh.matches()) {
                int level = mh.group(1).length();
                out.append("<h").append(level).append(">")
                   .append(formatInline(mh.group(2)))
                   .append("</h").append(level).append(">");
                i++;
                continue;
            }

            // Horizontal rule
            if (P_HR.matcher(line).matches()) {
                out.append("<hr/>");
                i++;
                continue;
            }

            // Table (header + separator row)
            if (i + 1 < n && line.contains("|") && P_TABLE_SEP.matcher(lines[i + 1]).matches()) {
                List<String> headers = splitTableRow(line);
                List<String> aligns = parseAlignments(lines[i + 1]);
                i += 2;
                out.append("<div class=\"tbl-wrap\"><table><thead><tr>");
                for (int c = 0; c < headers.size(); c++) {
                    String align = c < aligns.size() ? aligns.get(c) : "";
                    out.append("<th").append(align).append(">").append(formatInline(headers.get(c))).append("</th>");
                }
                out.append("</tr></thead><tbody>");
                while (i < n && lines[i].contains("|") && !lines[i].trim().isEmpty()) {
                    List<String> cells = splitTableRow(lines[i]);
                    out.append("<tr>");
                    int cols = Math.max(headers.size(), cells.size());
                    for (int c = 0; c < cols; c++) {
                        String align = c < aligns.size() ? aligns.get(c) : "";
                        String val = c < cells.size() ? cells.get(c) : "";
                        out.append("<td").append(align).append(">").append(formatInline(val)).append("</td>");
                    }
                    out.append("</tr>");
                    i++;
                }
                out.append("</tbody></table></div>");
                continue;
            }

            // Blockquote
            if (trimmed.startsWith(">")) {
                StringBuilder q = new StringBuilder();
                while (i < n && lines[i].trim().startsWith(">")) {
                    String ql = lines[i].trim().substring(1);
                    if (ql.startsWith(" ")) ql = ql.substring(1);
                    if (q.length() > 0) q.append('\n');
                    q.append(ql);
                    i++;
                }
                out.append("<blockquote>").append(convertBody(q.toString())).append("</blockquote>");
                continue;
            }

            // Task list
            if (P_TASK.matcher(line).matches()) {
                out.append("<ul class=\"task-list\">");
                while (i < n) {
                    Matcher mt = P_TASK.matcher(lines[i]);
                    if (!mt.matches()) break;
                    boolean done = !" ".equals(mt.group(1));
                    out.append("<li class=\"task-item\"><span class=\"chk")
                       .append(done ? " done\">&#10003;" : "\">")
                       .append("</span><span>").append(formatInline(mt.group(2))).append("</span></li>");
                    i++;
                }
                out.append("</ul>");
                continue;
            }

            // Unordered list
            if (P_UL.matcher(line).matches()) {
                out.append("<ul>");
                while (i < n) {
                    Matcher mu = P_UL.matcher(lines[i]);
                    if (!mu.matches() || P_TASK.matcher(lines[i]).matches()) break;
                    out.append("<li>").append(formatInline(mu.group(1))).append("</li>");
                    i++;
                }
                out.append("</ul>");
                continue;
            }

            // Ordered list
            if (P_OL.matcher(line).matches()) {
                out.append("<ol>");
                while (i < n) {
                    Matcher mo = P_OL.matcher(lines[i]);
                    if (!mo.matches()) break;
                    out.append("<li>").append(formatInline(mo.group(1))).append("</li>");
                    i++;
                }
                out.append("</ol>");
                continue;
            }

            // Paragraph (collect consecutive plain lines)
            StringBuilder para = new StringBuilder();
            while (i < n) {
                String pl = lines[i];
                String pt = pl.trim();
                if (pt.isEmpty()
                        || pt.startsWith("```") || pt.startsWith("~~~")
                        || pt.startsWith(">")
                        || P_HEADING.matcher(pl).matches()
                        || P_HR.matcher(pl).matches()
                        || P_TASK.matcher(pl).matches()
                        || P_UL.matcher(pl).matches()
                        || P_OL.matcher(pl).matches()
                        || (i + 1 < n && pl.contains("|") && P_TABLE_SEP.matcher(lines[i + 1]).matches())) {
                    break;
                }
                if (para.length() > 0) para.append("<br/>");
                para.append(formatInline(pl));
                i++;
            }
            out.append("<p>").append(para).append("</p>");
        }
        return out.toString();
    }

    private static List<String> splitTableRow(String row) {
        String s = row.trim();
        if (s.startsWith("|")) s = s.substring(1);
        if (s.endsWith("|")) s = s.substring(0, s.length() - 1);
        String[] parts = s.split("\\|", -1);
        List<String> res = new ArrayList<>(parts.length);
        for (String p : parts) res.add(p.trim());
        return res;
    }

    private static List<String> parseAlignments(String sepRow) {
        List<String> cols = splitTableRow(sepRow);
        List<String> aligns = new ArrayList<>(cols.size());
        for (String c : cols) {
            boolean left = c.startsWith(":");
            boolean right = c.endsWith(":");
            if (left && right) aligns.add(" style=\"text-align:center\"");
            else if (right) aligns.add(" style=\"text-align:right\"");
            else aligns.add("");
        }
        return aligns;
    }

    private static String formatInline(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        // Protect inline code spans first
        List<String> codeTokens = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        int idx = 0;
        while (idx < raw.length()) {
            int tick = raw.indexOf('`', idx);
            if (tick < 0) {
                sb.append(escapeHtml(raw.substring(idx)));
                break;
            }
            int end = raw.indexOf('`', tick + 1);
            if (end < 0) {
                sb.append(escapeHtml(raw.substring(idx)));
                break;
            }
            sb.append(escapeHtml(raw.substring(idx, tick)));
            int tokenId = codeTokens.size();
            codeTokens.add("<code>" + escapeHtml(raw.substring(tick + 1, end)) + "</code>");
            sb.append("\u0001CODE").append(tokenId).append("\u0002");
            idx = end + 1;
        }
        String s = sb.toString();

        // Images ![alt](src)
        Matcher mi = P_IMG.matcher(s);
        StringBuffer bImg = new StringBuffer();
        while (mi.find()) {
            String alt = mi.group(1);
            String src = sanitizeUrl(mi.group(2));
            mi.appendReplacement(bImg, Matcher.quoteReplacement("<img src=\"" + src + "\" alt=\"" + alt + "\"/>"));
        }
        mi.appendTail(bImg);
        s = bImg.toString();

        // Links [label](url)
        Matcher ml = P_LINK.matcher(s);
        StringBuffer bLink = new StringBuffer();
        while (ml.find()) {
            String label = ml.group(1);
            String href = sanitizeUrl(ml.group(2));
            ml.appendReplacement(bLink, Matcher.quoteReplacement("<a href=\"" + href + "\">" + label + "</a>"));
        }
        ml.appendTail(bLink);
        s = bLink.toString();

        // Bold + Italic, Bold, Strikethrough, Italic
        s = P_BOLD_ITALIC.matcher(s).replaceAll("<strong><em>$1</em></strong>");
        Matcher mb = P_BOLD.matcher(s);
        StringBuffer bBold = new StringBuffer();
        while (mb.find()) {
            String g = mb.group(1) != null ? mb.group(1) : mb.group(2);
            mb.appendReplacement(bBold, Matcher.quoteReplacement("<strong>" + g + "</strong>"));
        }
        mb.appendTail(bBold);
        s = bBold.toString();

        s = P_STRIKE.matcher(s).replaceAll("<del>$1</del>");

        Matcher mit = P_ITALIC.matcher(s);
        StringBuffer bIt = new StringBuffer();
        while (mit.find()) {
            String g = mit.group(1) != null ? mit.group(1) : mit.group(2);
            mit.appendReplacement(bIt, Matcher.quoteReplacement("<em>" + g + "</em>"));
        }
        mit.appendTail(bIt);
        s = bIt.toString();

        // Restore inline code spans
        for (int c = 0; c < codeTokens.size(); c++) {
            s = s.replace("\u0001CODE" + c + "\u0002", codeTokens.get(c));
        }
        return s;
    }

    private static String sanitizeUrl(String url) {
        if (url == null) return "";
        String u = url.trim();
        String lower = u.toLowerCase(java.util.Locale.US);
        if (lower.startsWith("javascript:") || lower.startsWith("vbscript:")) {
            return "#";
        }
        return u.replace("\"", "&quot;");
    }

    private static String escapeHtml(String text) {
        if (text == null || text.isEmpty()) return "";
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                default: out.append(c); break;
            }
        }
        return out.toString();
    }
}
