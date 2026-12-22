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
        return "(function(){var c='" + VIEWPORT_CONTENT + "';"
                + "function apply(){var m=document.querySelector("
                + "'meta[name=\"viewport\"]');"
                + "if(!m){m=document.createElement('meta');"
                + "m.name='viewport';"
                + "(document.head||document.documentElement)"
                + ".appendChild(m);}"
                + "if(m.content!==c){m.content=c;"
                + "window.dispatchEvent(new Event('resize'));}}"
                + "apply();"
                + "if(window.MutationObserver"
                + "&&!window.__mukuyuViewportGuard){"
                + "window.__mukuyuViewportGuard=true;"
                + "new MutationObserver(apply).observe("
                + "document.documentElement,"
                + "{childList:true,subtree:true,attributes:true,"
                + "attributeFilter:['content','name']});}})();";
    }
}
