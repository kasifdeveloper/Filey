package com.filey.manager.util;

import android.content.Context;
import android.webkit.WebView;

import com.filey.manager.R;

/**
 * Injects non-intrusive :root CSS custom-property fallbacks into local HTML pages
 * (e.g. Tailwind / shadcn-style exports like white_tiger_viewer.html) that reference
 * --background, --foreground, --card, --primary, etc. without defining them in :root.
 * Never overrides variables already defined by the page.
 */
public final class HtmlThemeInjector {
    private HtmlThemeInjector() {}

    public static void injectFallbackCssVariables(WebView view, Context ctx) {
        if (view == null || ctx == null) return;
        boolean dark = ThemeHelper.isNightActive(ctx);
        int accent = AccentPalette.getAccentColor(ctx);
        int onAccent = AccentPalette.getOnAccentColor(ctx);

        String bg = dark ? "#0F1215" : "#F6F7F8";
        String fg = dark ? "#F2F4F7" : "#11161C";
        String card = dark ? "#181C21" : "#FFFFFF";
        String border = dark ? "#2A313A" : "#DCE2E8";
        String secondary = dark ? "#222831" : "#EAEEF2";
        String secondaryFg = dark ? "#E4E8EE" : "#1E2630";
        String muted = dark ? "#1E242B" : "#EEF1F5";
        String mutedFg = dark ? "#9AA5B4" : "#5B6675";
        String primary = toHex(accent);
        String primaryFg = toHex(onAccent);

        String js = "(function(){"
                + "try{"
                + "if(document.getElementById('filey-root-fallback'))return;"
                + "var cs=getComputedStyle(document.documentElement);"
                + "var tokens={"
                + "'--background':'" + bg + "',"
                + "'--foreground':'" + fg + "',"
                + "'--card':'" + card + "',"
                + "'--card-foreground':'" + fg + "',"
                + "'--popover':'" + card + "',"
                + "'--popover-foreground':'" + fg + "',"
                + "'--border':'" + border + "',"
                + "'--input':'" + border + "',"
                + "'--ring':'" + primary + "',"
                + "'--primary':'" + primary + "',"
                + "'--primary-foreground':'" + primaryFg + "',"
                + "'--secondary':'" + secondary + "',"
                + "'--secondary-foreground':'" + secondaryFg + "',"
                + "'--muted':'" + muted + "',"
                + "'--muted-foreground':'" + mutedFg + "',"
                + "'--accent':'" + secondary + "',"
                + "'--accent-foreground':'" + secondaryFg + "'"
                + "};"
                + "var css='';"
                + "for(var k in tokens){"
                + "var cur=cs.getPropertyValue(k);"
                + "if(!cur||!cur.trim()){css+=k+':'+tokens[k]+';';}"
                + "}"
                + "if(css){"
                + "var st=document.createElement('style');"
                + "st.id='filey-root-fallback';"
                + "st.textContent=':root{'+css+'}';"
                + "(document.head||document.documentElement).appendChild(st);"
                + "}"
                + "}catch(e){}"
                + "})();";

        try {
            view.evaluateJavascript(js, null);
        } catch (Throwable ignored) {}
    }

    public static String toHex(int color) {
        return String.format("#%06X", (0xFFFFFF & color));
    }
}
