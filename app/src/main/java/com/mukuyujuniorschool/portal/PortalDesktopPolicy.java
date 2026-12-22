package com.mukuyujuniorschool.portal;

/**
 * Pure desktop-presentation policy for the portal WebView: the app
 * always renders the real desktop portal canvas (1280 CSS px, the xl
 * breakpoint) fitted to the phone by overview mode, with a desktop
 * user agent. There is no narrow/phone redesign. Kept Android-free so
 * the UA, viewport and fit geometry at phone widths are unit-tested.
 */
public final class PortalDesktopPolicy {
    public static final int DESKTOP_CANVAS_WIDTH_PX = 1280;
    public static final String DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 "
                    + "MukuyuAndroidNative/1";
    public static final String VIEWPORT_CONTENT =
            "width=1280, minimum-scale=0.1, maximum-scale=5, "
                    + "user-scalable=yes";

    /**
     * Viewport for a concrete screen width, including the fit
     * initial-scale. Without initial-scale Chromium WebView lays the
     * 1280 canvas out but keeps a phone-width visual viewport (the
     * page looks zoomed/mobile and must be panned); pinning
     * initial-scale to width/1280 shows the whole desktop canvas.
     */
    public static String viewportContentForWidthDp(int widthDp) {
        if (widthDp <= 0) return VIEWPORT_CONTENT;
        return "width=" + DESKTOP_CANVAS_WIDTH_PX
                + ", initial-scale=" + formatScale(fitScaleForWidthDp(widthDp))
                + ", minimum-scale=0.1, maximum-scale=5, user-scalable=yes";
    }

    public static int initialScalePercentForWidthDp(int widthDp) {
        return Math.max(1, (int) Math.round(fitScaleForWidthDp(widthDp) * 100d));
    }

    private static String formatScale(double scale) {
        return String.format(java.util.Locale.US, "%.4f", scale);
    }

    /**
     * Rewrite the served HTML viewport meta BEFORE the parser/layout
     * ever sees the phone viewport. Mutating the meta from JS after
     * load (the old approach) is too late on Chromium WebView: the
     * layout viewport and overview scale are already fixed at
     * device-width, so the portal stays in its mobile breakpoints.
     * Pure string work, unit-tested.
     */
    public static String rewriteHtmlViewport(String html, int widthDp) {
        if (html == null) return null;
        String content = viewportContentForWidthDp(widthDp);
        java.util.regex.Matcher meta = java.util.regex.Pattern.compile(
                "(?is)<meta\\b[^>]*\\bname\\s*=\\s*[\"']viewport[\"'][^>]*>")
                .matcher(html);
        if (meta.find()) {
            String tag = meta.group();
            String replaced;
            java.util.regex.Matcher contentAttr = java.util.regex.Pattern.compile(
                    "(?is)\\bcontent\\s*=\\s*([\"'])[^\"']*\\1").matcher(tag);
            if (contentAttr.find()) {
                replaced = contentAttr.replaceFirst(
                        java.util.regex.Matcher.quoteReplacement(
                                "content=\"" + content + "\""));
            } else {
                replaced = tag.replaceFirst("(?i)\\s*/?>$",
                        " content=\"" + content + "\">");
            }
            return html.substring(0, meta.start()) + replaced
                    + html.substring(meta.end());
        }
        java.util.regex.Matcher head = java.util.regex.Pattern.compile(
                "(?is)<head\\b[^>]*>").matcher(html);
        String insert = "<meta name=\"viewport\" content=\""
                + content + "\">";
        if (head.find()) {
            return html.substring(0, head.end()) + insert
                    + html.substring(head.end());
        }
        return insert + html;
    }

    private PortalDesktopPolicy() { }

    /** Overview fit scale for a screen width in dp (360/390/412 phones). */
    public static double fitScaleForWidthDp(int widthDp) {
        if (widthDp <= 0) return 0d;
        return Math.min(1d, widthDp / (double) DESKTOP_CANVAS_WIDTH_PX);
    }

    /**
     * JavaScript that pins the desktop viewport meta and keeps it
     * pinned: the observer watches the whole document subtree (so a
     * replaced {@code <head>} or a mutated meta is seen, not just
     * direct head children) and re-applies idempotently. Re-running
     * the script (page commit, rotation refit) re-applies immediately
     * and never stacks a second observer.
     */
    public static String viewportScript() {
        return viewportScript(0);
    }

    public static String viewportScript(int widthDp) {
        // ANR: never observe the whole subtree/attributes. The portal
        // mutates DOM constantly; apply() per mutation (querySelector
        // + possible resize -> rerender -> more mutations) saturated
        // the renderer/main thread on the Redmi. Watch only <head>
        // children, debounce, and never dispatch resize ourselves:
        // changing meta content already relayouts.
        return "(function(){var c='" + viewportContentForWidthDp(widthDp) + "';"
                + "var pending=false;"
                + "function apply(){pending=false;var m=document.querySelector("
                + "'meta[name=\"viewport\"]');"
                + "if(!m){m=document.createElement('meta');"
                + "m.name='viewport';"
                + "(document.head||document.documentElement)"
                + ".appendChild(m);}"
                + "if(m.content!==c)m.content=c;}"
                + "function schedule(){if(pending)return;pending=true;"
                + "setTimeout(apply,250);}"
                + "apply();"
                + "if(window.MutationObserver&&document.head"
                + "&&!window.__mukuyuViewportGuard){"
                + "window.__mukuyuViewportGuard=true;"
                + "new MutationObserver(schedule).observe("
                + "document.head,{childList:true});}})();";
    }
}
