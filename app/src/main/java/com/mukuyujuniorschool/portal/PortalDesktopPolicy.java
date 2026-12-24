package com.mukuyujuniorschool.portal;

/**
 * Pure desktop-presentation policy for the portal WebView: the app
 * always renders the real desktop portal canvas (1080 CSS px,
 * above the 1024 lg breakpoint) fitted to the phone by overview mode, with a desktop
 * user agent. There is no narrow/phone redesign. Kept Android-free so
 * the UA, viewport and fit geometry at phone widths are unit-tested.
 */
public final class PortalDesktopPolicy {
    // 1080 physical px, not 1080*density: forced geometry sizes
    // the WebView at the canvas width in PHYSICAL pixels and
    // height container/scale. Multiplying by density made a
    // ~2160x4200px raster on a 720px phone; Overview tiles stayed
    // grey/unpainted while scrolling on the Redmi and the renderer
    // starved (video 2026-12-23). 1080 is still above the portal's
    // 1024 desktop breakpoint, at a quarter of that raster area.
    public static final int DESKTOP_CANVAS_WIDTH_PX = 1080;
    public static final String DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 "
                    + "MukuyuAndroidNative/1";
    // Client Hints must agree with DESKTOP_USER_AGENT. Overriding only
    // the UA string leaves Chromium's metadata at the handset defaults
    // (Sec-CH-UA-Mobile: ?1, platform Android, phone model), so a
    // portal/CDN that keys responsive behaviour off Client Hints can
    // still serve or render the mobile variant. These values describe
    // the same Linux desktop Chrome identity as the UA string.
    public static final boolean DESKTOP_UA_MOBILE = false;
    public static final String DESKTOP_UA_PLATFORM = "Linux";
    public static final String DESKTOP_UA_PLATFORM_VERSION = "";
    public static final String DESKTOP_UA_ARCHITECTURE = "x86";
    public static final int DESKTOP_UA_BITNESS = 64;
    public static final String DESKTOP_UA_MODEL = "";
    public static final String DESKTOP_UA_BRAND = "Google Chrome";
    public static final String DESKTOP_UA_MAJOR_VERSION = "131";
    public static final String DESKTOP_UA_FULL_VERSION = "131.0.0.0";
    public static final String VIEWPORT_CONTENT =
            "width=1080, minimum-scale=0.1, maximum-scale=5, "
                    + "user-scalable=yes";

    /**
     * Viewport for a concrete screen width, including the fit
     * initial-scale. Without initial-scale Chromium WebView lays the
     * 1080 canvas out but keeps a phone-width visual viewport (the
     * page looks zoomed/mobile and must be panned); pinning
     * initial-scale to width/1080 shows the whole desktop canvas.
     */
    public static String viewportContentForWidthDp(int widthDp) {
        if (widthDp <= 0) return VIEWPORT_CONTENT;
        return "width=" + DESKTOP_CANVAS_WIDTH_PX
                + ", initial-scale=" + formatScale(fitScaleForWidthDp(widthDp))
                + ", minimum-scale=0.1, maximum-scale=5, user-scalable=yes";
    }

    /**
     * Width whose fit scale the viewport meta may pin. Normally the
     * container/view width (meta initial-scale is the fit). When
     * the forced 1080px layout width is active, the View's own
     * scaleX/scaleY is the one scale authority, so the meta must
     * describe the 1080 canvas itself (initial-scale 1) -- pinning
     * container/1080 in the meta as well double-scales/conflicts.
     */
    public static int viewportWidthDpFor(boolean forcedLayout,
                                         int containerWidthDp) {
        // ONE scale authority in every mode: the viewport meta
        // (width=1080, initial-scale=containerDp/1080). The old
        // forced mode sized the View at 1080 PHYSICAL px (=540dp
        // at density 2) with meta width=1080/initial-scale=1 plus
        // a View transform: Chromium's visual viewport stayed
        // ~540x740 CSS px, so media queries chose the mobile
        // single column and 100dvh ended at ~2/3 of the taller
        // canvas -- the bottom ~30% cream blank in Ian's
        // 2026-12-23 19:11 screenshot (720x1640). Meta-only fit
        // makes layout AND visual viewport 1080 CSS px wide and
        // containerDpH/fitScale tall, so dvh fills the container.
        return containerWidthDp;
    }

    /** Overview mode re-scales independently of the meta fit;
     *  stacking it on the meta was a second scale authority. */
    public static boolean desktopLoadWithOverviewMode() {
        return false;
    }

    /** 0 = let the viewport meta's initial-scale rule; a
     *  setInitialScale percent on top double-scales/conflicts. */
    public static int desktopInitialScalePercent() {
        return 0;
    }

    /**
     * CSS viewport height under the meta fit: container height
     * in dp divided by the fit scale. Redmi 720x1480px container
     * at density 2: 360x740dp, fit 1/3, CSS viewport 1080x2220,
     * and 2220 * 1/3 * density 2 = 1480 physical px -- exactly
     * the container height, no cream strip. The old forced
     * canvas gave dvh=740 CSS px inside a 1110 CSS px tall
     * canvas: a 370 CSS px (~30%) blank below the app shell.
     */
    public static int desktopCssViewportHeightPx(
            int containerWidthDp, int containerHeightDp) {
        double fit = fitScaleForWidthDp(containerWidthDp);
        if (fit <= 0 || containerHeightDp <= 0) return 0;
        return (int) Math.ceil(containerHeightDp / fit);
    }

    /** Physical px the CSS viewport height paints to. */
    public static int desktopVisualHeightPx(int containerWidthDp,
            int containerHeightDp, float density) {
        double fit = fitScaleForWidthDp(containerWidthDp);
        if (fit <= 0 || density <= 0) return 0;
        return (int) Math.round(desktopCssViewportHeightPx(
                containerWidthDp, containerHeightDp) * fit * density);
    }

    /**
     * Viewport meta for the forced canvas itself: width is the
     * canvas width (1080, or the wider container width when the
     * container is wider than 1080 -- see desktopLayoutWidthPx)
     * at initial-scale 1. The View transform is the one fit
     * authority; a meta still describing 1080 inside a widened
     * canvas would leave the page laid out narrower than the
     * view (blank strip / overview rescale), and pinning
     * container/canvas here as well would double-scale.
     */
    public static String viewportContentForForcedCanvasPx(
            int canvasWidthPx) {
        return "width=" + Math.max(DESKTOP_CANVAS_WIDTH_PX,
                canvasWidthPx)
                + ", initial-scale=1.0000, minimum-scale=0.1, "
                + "maximum-scale=5, user-scalable=yes";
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
     *
     * <p>A small quote-aware tag scanner rather than a regex: it skips
     * comments (a commented-out meta/head must not be rewritten or
     * used as the insertion point), the doctype (inserting a meta
     * before it would trigger quirks mode), and raw-text element
     * content (a "&lt;meta&gt;" string inside a script is not a tag).
     * Attribute values may be double-quoted, single-quoted (an
     * apostrophe inside a double-quoted value, or a "&gt;", must not
     * end the value/tag early) or unquoted. The first viewport meta
     * is rewritten in place; any duplicate viewport metas are
     * removed so the browser cannot pick a later phone-width one.
     * Everything else is preserved byte for byte.
     */
    public static String rewriteHtmlViewport(String html, int widthDp) {
        return rewriteHtmlViewportWithContent(html,
                viewportContentForWidthDp(widthDp));
    }

    /** Forced-canvas variant: meta describes the canvas width. */
    public static String rewriteHtmlViewportForForcedCanvasPx(
            String html, int canvasWidthPx) {
        return rewriteHtmlViewportWithContent(html,
                viewportContentForForcedCanvasPx(canvasWidthPx));
    }

    private static String rewriteHtmlViewportWithContent(
            String html, String content) {
        if (html == null) return null;
        int n = html.length();
        // Edits as {start, end} spans plus replacement text, applied
        // left to right at the end; spans never overlap.
        java.util.List<int[]> spans = new java.util.ArrayList<>();
        java.util.List<String> replacements = new java.util.ArrayList<>();
        boolean viewportDone = false;
        int headEnd = -1;
        int htmlEnd = -1;
        int doctypeEnd = -1;
        int i = 0;
        while (i < n) {
            int lt = html.indexOf('<', i);
            if (lt < 0 || lt + 1 >= n) break;
            char next = html.charAt(lt + 1);
            if (next == '!') {
                if (html.startsWith("<!--", lt)) {
                    int close = html.indexOf("-->", lt + 4);
                    if (close < 0) break; // unterminated comment: rest is comment
                    i = close + 3;
                    continue;
                }
                if (html.regionMatches(true, lt, "<![CDATA[", 0, 9)) {
                    int close = html.indexOf("]]>", lt + 9);
                    if (close < 0) break;
                    i = close + 3;
                    continue;
                }
                boolean doctype = html.regionMatches(true, lt, "<!doctype", 0, 9)
                        && (lt + 9 >= n || isHtmlSpace(html.charAt(lt + 9))
                                || html.charAt(lt + 9) == '>');
                int end = scanDeclarationEnd(html, lt);
                if (end < 0) break;
                if (doctype && doctypeEnd < 0) doctypeEnd = end;
                i = end;
                continue;
            }
            if (next == '?' || next == '/') {
                int end = scanTagEnd(html, lt);
                if (end < 0) break;
                i = end;
                continue;
            }
            if (!isAsciiLetter(next)) {
                i = lt + 1; // a literal '<' in text
                continue;
            }
            Tag tag = parseTag(html, lt);
            if (tag == null) break; // unterminated tag: rest is not markup
            if (tag.name.equals("head") && headEnd < 0) headEnd = tag.end;
            if (tag.name.equals("html") && htmlEnd < 0) htmlEnd = tag.end;
            if (tag.name.equals("meta") && isViewportMeta(tag)) {
                if (viewportDone) {
                    // Duplicate viewport meta: drop the whole tag.
                    spans.add(new int[] {tag.start, tag.end});
                    replacements.add("");
                } else {
                    viewportDone = true;
                    Attr contentAttr = tag.firstAttr("content");
                    if (contentAttr != null) {
                        spans.add(new int[] {contentAttr.start, contentAttr.end});
                        replacements.add("content=\"" + content + "\"");
                    } else {
                        spans.add(new int[] {tag.insertPos, tag.insertPos});
                        replacements.add(" content=\"" + content + "\"");
                    }
                }
            }
            i = tag.end;
            if (!tag.selfClosing && isRawTextElement(tag.name)) {
                int close = indexOfCloseTag(html, tag.name, i);
                if (close < 0) break; // rest is raw text
                i = close; // the </name> tag itself is scanned next
            }
        }
        if (!viewportDone) {
            int insertPos = headEnd >= 0 ? headEnd
                    : htmlEnd >= 0 ? htmlEnd
                    : doctypeEnd >= 0 ? doctypeEnd : 0;
            spans.add(new int[] {insertPos, insertPos});
            replacements.add("<meta name=\"viewport\" content=\""
                    + content + "\">");
        }
        // Sort edits by start (insertion point may precede a removal).
        Integer[] order = new Integer[spans.size()];
        for (int k = 0; k < order.length; k++) order[k] = k;
        java.util.Arrays.sort(order,
                (a, b) -> Integer.compare(spans.get(a)[0], spans.get(b)[0]));
        StringBuilder out = new StringBuilder(n + content.length() + 32);
        int pos = 0;
        for (int k : order) {
            int[] span = spans.get(k);
            if (span[0] < pos) continue; // defensive: never overlap
            out.append(html, pos, span[0]);
            out.append(replacements.get(k));
            pos = span[1];
        }
        out.append(html, pos, n);
        return out.toString();
    }

    private static boolean isViewportMeta(Tag tag) {
        Attr name = tag.firstAttr("name");
        return name != null && name.value != null
                && name.value.trim().equalsIgnoreCase("viewport");
    }

    private static boolean isRawTextElement(String name) {
        return name.equals("script") || name.equals("style")
                || name.equals("textarea") || name.equals("title");
    }

    private static boolean isHtmlSpace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\f' || c == '\r';
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    /** End (exclusive) of a {@code <!...>} declaration, quote- and
     * bracket-aware so a doctype internal subset cannot end it early;
     * -1 if unterminated. */
    private static int scanDeclarationEnd(String html, int lt) {
        int n = html.length();
        int brackets = 0;
        char quote = 0;
        for (int i = lt + 2; i < n; i++) {
            char c = html.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '[') {
                brackets++;
            } else if (c == ']') {
                if (brackets > 0) brackets--;
            } else if (c == '>' && brackets == 0) {
                return i + 1;
            }
        }
        return -1;
    }

    /** End (exclusive) of a tag starting at {@code lt}, respecting
     * quoted attribute values; -1 if unterminated. */
    private static int scanTagEnd(String html, int lt) {
        int n = html.length();
        char quote = 0;
        for (int i = lt + 1; i < n; i++) {
            char c = html.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                return i + 1;
            }
        }
        return -1;
    }

    private static int indexOfCloseTag(String html, String name, int from) {
        String needle = "</" + name;
        int n = html.length();
        for (int i = html.indexOf('<', from); i >= 0 && i + needle.length() <= n;
                i = html.indexOf('<', i + 1)) {
            if (html.regionMatches(true, i, needle, 0, needle.length())) {
                int after = i + needle.length();
                if (after >= n || isHtmlSpace(html.charAt(after))
                        || html.charAt(after) == '>'
                        || html.charAt(after) == '/') {
                    return i;
                }
            }
        }
        return -1;
    }

    private static final class Attr {
        final String name;   // lower-cased
        final String value;  // null when the attribute has no value
        final int start;     // span of the whole attribute
        final int end;

        Attr(String name, String value, int start, int end) {
            this.name = name;
            this.value = value;
            this.start = start;
            this.end = end;
        }
    }

    private static final class Tag {
        final String name;   // lower-cased
        final int start;
        final int end;       // exclusive, just past '>'
        final int insertPos; // where a new attribute can be inserted
        final boolean selfClosing;
        final java.util.List<Attr> attrs = new java.util.ArrayList<>();

        Tag(String name, int start, int end, int insertPos,
                boolean selfClosing) {
            this.name = name;
            this.start = start;
            this.end = end;
            this.insertPos = insertPos;
            this.selfClosing = selfClosing;
        }

        Attr firstAttr(String attrName) {
            for (Attr attr : attrs) {
                if (attr.name.equals(attrName)) return attr;
            }
            return null;
        }
    }

    /** Parse the start tag at {@code lt}; null if unterminated. */
    private static Tag parseTag(String html, int lt) {
        int n = html.length();
        int i = lt + 1;
        int nameStart = i;
        while (i < n && !isHtmlSpace(html.charAt(i))
                && html.charAt(i) != '/' && html.charAt(i) != '>') {
            i++;
        }
        String name = html.substring(nameStart, i)
                .toLowerCase(java.util.Locale.ROOT);
        java.util.List<Attr> attrs = new java.util.ArrayList<>();
        boolean selfClosing = false;
        int insertPos = -1;
        while (true) {
            while (i < n && isHtmlSpace(html.charAt(i))) i++;
            if (i >= n) return null;
            char c = html.charAt(i);
            if (c == '>') {
                insertPos = i;
                i++;
                break;
            }
            if (c == '/') {
                if (i + 1 < n && html.charAt(i + 1) == '>') {
                    selfClosing = true;
                    insertPos = i;
                    i += 2;
                    break;
                }
                i++; // stray slash between attributes
                continue;
            }
            int attrStart = i;
            while (i < n && !isHtmlSpace(html.charAt(i))
                    && html.charAt(i) != '=' && html.charAt(i) != '/'
                    && html.charAt(i) != '>') {
                i++;
            }
            if (i == attrStart) { // e.g. a stray '='; skip one char
                i++;
                continue;
            }
            String attrName = html.substring(attrStart, i)
                    .toLowerCase(java.util.Locale.ROOT);
            int attrEnd = i;
            String value = null;
            int j = i;
            while (j < n && isHtmlSpace(html.charAt(j))) j++;
            if (j < n && html.charAt(j) == '=') {
                j++;
                while (j < n && isHtmlSpace(html.charAt(j))) j++;
                if (j >= n) return null;
                char q = html.charAt(j);
                if (q == '"' || q == '\'') {
                    int valueStart = j + 1;
                    int valueEnd = html.indexOf(q, valueStart);
                    if (valueEnd < 0) return null;
                    value = html.substring(valueStart, valueEnd);
                    attrEnd = valueEnd + 1;
                } else if (q == '>') {
                    value = ""; // attr=> : empty value, tag ends here
                    attrEnd = j;
                } else {
                    int valueStart = j;
                    while (j < n && !isHtmlSpace(html.charAt(j))
                            && html.charAt(j) != '>') {
                        j++;
                    }
                    value = html.substring(valueStart, j);
                    attrEnd = j;
                }
                i = attrEnd;
            }
            attrs.add(new Attr(attrName, value, attrStart, attrEnd));
        }
        Tag tag = new Tag(name, lt, i, insertPos, selfClosing);
        tag.attrs.addAll(attrs);
        return tag;
    }

    /**
     * Whether the HTML intercept must bail out (return null and let
     * the WebView load normally) instead of decoding/rewriting the
     * body itself: a content-encoding it cannot decode (brotli
     * "br", deflate, zstd, stacked encodings -- only identity/gzip
     * are handled) or a declared non-UTF-8 charset (decoding as
     * UTF-8 and re-serving as UTF-8 would corrupt the text).
     */
    public static boolean shouldBailDesktopIntercept(
            String contentEncoding, String contentType) {
        if (contentEncoding != null) {
            String encoding = contentEncoding.trim()
                    .toLowerCase(java.util.Locale.ROOT);
            if (!encoding.isEmpty() && !encoding.equals("identity")
                    && !encoding.equals("gzip")
                    && !encoding.equals("x-gzip")) {
                return true;
            }
        }
        String charset = charsetOfContentType(contentType);
        return charset != null && !isUtf8(charset);
    }

    private static String charsetOfContentType(String contentType) {
        if (contentType == null) return null;
        for (String part : contentType.split(";")) {
            String trimmed = part.trim();
            if (trimmed.regionMatches(true, 0, "charset", 0, 7)) {
                int eq = trimmed.indexOf('=');
                if (eq < 0) return null;
                String value = trimmed.substring(eq + 1).trim();
                if (value.length() >= 2
                        && ((value.startsWith("\"") && value.endsWith("\""))
                                || (value.startsWith("'")
                                        && value.endsWith("'")))) {
                    value = value.substring(1, value.length() - 1).trim();
                }
                return value.isEmpty() ? null : value;
            }
        }
        return null;
    }

    private static boolean isUtf8(String charset) {
        String normalized = charset.trim().toLowerCase(java.util.Locale.ROOT)
                .replace("_", "-");
        return normalized.equals("utf-8") || normalized.equals("utf8");
    }

    /**
     * Whether the HTML bytes themselves declare an encoding the
     * intercept cannot safely treat as UTF-8: a UTF-16/32 BOM, or a
     * {@code <meta charset=...>} / http-equiv charset in the first
     * bytes naming a non-UTF-8 charset. Conservative by design --
     * a false positive (e.g. the pattern inside a comment) only
     * costs the rewrite; the WebView then loads the page normally
     * and the JS viewport pin still applies.
     */
    public static boolean htmlBytesDeclareUnsupportedCharset(
            byte[] bytes, int length) {
        if (bytes == null || length <= 0) return false;
        int len = Math.min(length, bytes.length);
        // UTF-16/32 BOMs (FF FE.., FE FF, 00 00 FE FF).
        if (len >= 2) {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;
            if ((b0 == 0xFF && b1 == 0xFE) || (b0 == 0xFE && b1 == 0xFF)) {
                return true;
            }
            if (len >= 4 && b0 == 0 && b1 == 0
                    && (bytes[2] & 0xFF) == 0xFE
                    && (bytes[3] & 0xFF) == 0xFF) {
                return true;
            }
        }
        // ISO-8859-1 decoding is byte-preserving, so ASCII markup in
        // the prefix stays readable whatever the real charset is.
        String prefix = new String(bytes, 0, Math.min(len, 2048),
                java.nio.charset.StandardCharsets.ISO_8859_1);
        java.util.regex.Matcher meta = java.util.regex.Pattern.compile(
                "(?is)<meta\\b[^>]*?\\bcharset\\s*=\\s*[\"']?\\s*"
                        + "([a-zA-Z0-9._-]+)").matcher(prefix);
        while (meta.find()) {
            if (!isUtf8(meta.group(1))) return true;
        }
        return false;
    }

    private PortalDesktopPolicy() { }

    /** Overview fit scale for a screen width in dp (360/390/412 phones). */
    public static double fitScaleForWidthDp(int widthDp) {
        if (widthDp <= 0) return 0d;
        return Math.min(1d, widthDp / (double) DESKTOP_CANVAS_WIDTH_PX);
    }

    /**
     * JavaScript that pins the desktop viewport meta and keeps it
     * pinned. Re-running the script (page commit, rotation refit)
     * updates the pinned content for the new width: the content
     * lives on {@code window.__mukuyuViewportContent} and every
     * apply -- including the one captured by the long-lived
     * MutationObserver -- reads it fresh, so a stale closure from
     * before rotation can never revert the meta to the old width.
     * Duplicate viewport metas are removed, keeping the first.
     *
     * <p>Observer scope: {@code <head>} only, childList + attributes
     * (filtered to content/name) + subtree. Subtree is required
     * here because the meta is a child of head -- with
     * {@code subtree:false} an in-place {@code meta.content}
     * mutation by the SPA would be invisible -- but head's subtree
     * is tiny and bounded, unlike the whole document whose constant
     * mutations saturated the renderer (ANR). Applies are debounced
     * and idempotent: our own meta write re-triggers the observer
     * once, then apply() finds the content already correct and
     * stops. A replaced {@code <head>} is re-observed on the next
     * script run instead of leaving the observer on a detached node.
     */
    /** Desktop is proven by layout width, not by settings alone. */
    public static boolean isDesktopInnerWidth(int innerWidth) {
        return innerWidth >= 1024;
    }
    public static boolean shouldReloadForDesktop(int innerWidth,
            boolean alreadyReloaded, boolean mainFrameLoading) {
        return !alreadyReloaded && !mainFrameLoading
                && innerWidth > 0 && !isDesktopInnerWidth(innerWidth);
    }
    public static String innerWidthScript() {
        return "(function(){return window.innerWidth||0;})()";
    }

    // --- Forced desktop layout width (escalation) ---
    // Repeated device evidence: meta rewrite + document-start pin +
    // SW intercept can all be bypassed (SW already active before the
    // client was installed, intercept fetch timeout on slow data,
    // SPA head replacement), leaving innerWidth at phone width.
    // The one signal Chromium cannot ignore is the WebView's own
    // laid-out width: size the view at the desktop canvas
    // (1080 physical px, widened to a wider container) and scale
    // it to the container with ONE uniform View scaleX==scaleY
    // (touch mapping follows the view transform). CSS breakpoints
    // then evaluate at the canvas width regardless of served
    // meta. Applied
    // only after innerWidth verification proves the meta path
    // failed, so the larger raster surface is never paid when the
    // normal desktop viewport already works.
    /** Physical-pixel canvas width: never multiplied by density. */
    public static int desktopLayoutWidthPx() {
        return DESKTOP_CANVAS_WIDTH_PX;
    }
    /**
     * Canvas width for a concrete container: 1080, widened to the
     * container itself when the container is wider (landscape /
     * tablet). A fixed 1080 canvas in a wider container could
     * only fill it by stretching scaleX past scaleY (the old
     * measured-fill did exactly that); widening the canvas keeps
     * one uniform scale and gives CSS the real wider desktop
     * width instead of a distorted 1080.
     */
    public static int desktopLayoutWidthPx(int containerWidthPx) {
        return Math.max(DESKTOP_CANVAS_WIDTH_PX, containerWidthPx);
    }
    /**
     * The ONE forced-geometry scale, applied identically to
     * scaleX and scaleY: containerW / canvasW. Derived only
     * from the current container width and the target canvas --
     * never from the view's measured size, which is stale
     * between a container resize (keyboard/rotation) and the
     * next layout pass and differs per axis, so measured-derived
     * scaleX/scaleY stretched the page anisotropically and then
     * left a cream blank / crop when the real layout landed.
     * With targetH = ceil(containerH / scale), the scaled canvas
     * covers the container exactly in width and to within one
     * scaled pixel in height, at any container size.
     */
    public static float desktopUniformScale(int containerWidthPx) {
        if (containerWidthPx <= 0) return 1f;
        return containerWidthPx
                / (float) desktopLayoutWidthPx(containerWidthPx);
    }
    public static float desktopViewScale(int containerWidthPx) {
        return desktopUniformScale(containerWidthPx);
    }
    /**
     * Persist forced layout only once a meaningful page has
     * actually painted in it. Persisting on apply trapped devices
     * whose forced canvas only ever rendered grey: every cold
     * start re-entered the blank layout before any proof.
     */
    public static boolean shouldPersistForcedDesktopLayout(
            boolean forcedLayout, boolean meaningfulVisualPaint) {
        return forcedLayout && meaningfulVisualPaint;
    }
    /** Raster pixels the forced canvas asks Chromium to paint. */
    public static long desktopRasterAreaPx(int containerWidthPx,
            int containerHeightPx) {
        if (containerWidthPx <= 0 || containerHeightPx <= 0) return 0L;
        float scale = desktopUniformScale(containerWidthPx);
        return (long) desktopLayoutWidthPx(containerWidthPx)
                * desktopLayoutHeightPx(containerHeightPx, scale);
    }
    /**
     * Roll back persisted forced layout when the blank watchdog
     * expires without meaningful paint: a grey-only canvas must
     * not trap every cold start. A meaningful paint never rolls
     * back, and a still-running watchdog changes nothing.
     */
    public static boolean shouldRollbackForcedDesktopLayout(
            boolean watchdogExpired, boolean meaningfulVisualPaint) {
        return watchdogExpired && !meaningfulVisualPaint;
    }
    public static int desktopLayoutHeightPx(int containerHeightPx,
            float scale) {
        if (containerHeightPx <= 0 || scale <= 0) return containerHeightPx;
        // Ceil, never round down: a short canvas left a cream
        // strip (or worse, half-height page) below the portal.
        return (int) Math.ceil(containerHeightPx / scale);
    }
    /** Refit forced geometry whenever the container itself resizes
     *  (insets/keyboard/rotation/top-bar): geometry computed for a
     *  shorter container left a ~25% cream blank below the page. */
    public static boolean shouldRefitForContainerChange(
            int oldW, int oldH, int newW, int newH) {
        return newW > 0 && newH > 0 && (newW != oldW || newH != oldH);
    }
    /** Scaled visual height must cover the whole container. */
    public static int scaledVisualHeightPx(int containerHeightPx,
            float scale) {
        return (int) Math.ceil(
                desktopLayoutHeightPx(containerHeightPx, scale) * scale);
    }
    // NOTE: no measured-size fill scale. Deriving scaleX/scaleY
    // independently from the measured view size (228176d) filled
    // the container only by stretching each axis by a different
    // factor, and the measured size it read was stale across
    // keyboard/rotation resizes, so the fill became a cream
    // blank or crop once layout landed. Geometry is target +
    // uniform scale only (desktopUniformScale); measured size is
    // logged against target for diagnosis, never fed back.
    /** Visual size after transform, rounded to nearest px. */
    public static int visualSizePx(int measuredPx, float scale) {
        return Math.round(measuredPx * scale);
    }
    /**
     * Bottom gap (container px) below the scaled canvas, pivot
     * and translation pinned at 0: containerH - (top +
     * targetH*scale). Must be <= 0 (canvas covers the bottom
     * edge). A stale scale even 0.0005 low leaves a visible
     * blank strip over a ~2100px canvas, so the transform is
     * pinned exactly, never within a tolerance.
     */
    public static float bottomGapPx(int containerHeightPx,
            int viewTopPx, int targetHeightPx, float scale) {
        return containerHeightPx
                - (viewTopPx + targetHeightPx * scale);
    }
    /** Offline drawer mirrors website: at most 320dp, never more
     *  than 88% of the screen (360dp filled a 360dp phone). */
    public static int offlineDrawerWidthDp(int screenWidthDp) {
        if (screenWidthDp <= 0) return 320;
        return Math.min(320, (int) Math.floor(screenWidthDp * 0.88f));
    }

    /** Foreground idle time before auto offline setup may open. */
    public static final long OFFLINE_SETUP_IDLE_MS = 45_000L;

    /**
     * Remaining deferral before offline setup may interrupt:
     * 0 once the portal has been untouched for the idle window.
     */
    public static long offlineSetupDeferDelayMs(long idleMs) {
        if (idleMs >= OFFLINE_SETUP_IDLE_MS) return 0L;
        return OFFLINE_SETUP_IDLE_MS - Math.max(0L, idleMs);
    }
    /** Recovery stages: 0 verify, 1 SW-purge reload done,
     *  2 forced layout width applied. */
    public static int nextDesktopRecoveryStage(int innerWidth,
            int stage, boolean mainFrameLoading) {
        if (mainFrameLoading || innerWidth <= 0
                || isDesktopInnerWidth(innerWidth)) return stage;
        return Math.min(2, stage + 1);
    }

    /** Sanitised layout diagnostics (no URL, no page content). */
    public static String desktopDiagnosticsScript() {
        return "(function(){try{var m=document.querySelector("
            + "'meta[name=viewport]');var vv=window.visualViewport;"
            + "return JSON.stringify({innerWidth:window.innerWidth,"
            + "innerHeight:window.innerHeight,"
            + "clientWidth:document.documentElement.clientWidth,"
            + "visualWidth:vv?Math.round(vv.width):0,"
            + "visualHeight:vv?Math.round(vv.height):0,"
            + "visualScale:vv?vv.scale:0,"
            + "screenWidth:window.screen?screen.width:0,"
            + "dpr:window.devicePixelRatio,"
            + "min1024:matchMedia('(min-width:1024px)').matches,"
            + "max640:matchMedia('(max-width:640px)').matches,"
            + "coarse:matchMedia('(pointer:coarse)').matches,"
            + "hoverNone:matchMedia('(hover:none)').matches,"
            + "uaMobile:(navigator.userAgentData?"
            + "navigator.userAgentData.mobile:null),"
            + "swController:!!(navigator.serviceWorker&&"
            + "navigator.serviceWorker.controller),"
            + "meta:m?m.content:null});}catch(e){return '{}';}})()";
    }

    /**
     * Document-start desktop identity for JS that keys off screen /
     * Client Hints instead of layout width. CSS media queries are
     * NOT affected by this (only the layout width fixes those);
     * the portal itself uses width breakpoints only, so this is a
     * belt-and-braces signal for libraries, kept guarded so a
     * non-configurable property can never break page scripts.
     */
    public static String desktopIdentityScript() {
        return "(function(){try{"
            + "var d=function(o,k,v){try{Object.defineProperty(o,k,"
            + "{get:function(){return v;},configurable:true});}"
            + "catch(e){}};"
            + "if(window.screen){d(screen,'width',1080);"
            + "d(screen,'availWidth',1080);d(screen,'height',800);"
            + "d(screen,'availHeight',800);}"
            + "if(navigator.userAgentData)"
            + "d(navigator.userAgentData,'mobile',false);"
            + "}catch(e){}})();";
    }

    /**
     * Whether a request is a portal document whose HTML viewport
     * must be rewritten to the desktop canvas.
     *
     * <p>The portal service worker handles every navigation with
     * {@code fetch(request)} (network-first, offline.html fallback).
     * That fetch is made BY the service worker, so it reaches
     * {@code ServiceWorkerClient.shouldInterceptRequest} -- not the
     * WebViewClient -- and {@code isForMainFrame()} is not a
     * reliable signal there. Requiring main-frame (the old check)
     * returned null for the SW navigation fetch, the served
     * {@code width=device-width, initial-scale=1} HTML reached the
     * parser untouched, and the portal laid out at phone width
     * (single column, icon-only header) despite the desktop UA,
     * wide viewport and initial scale. The document-start JS pin
     * cannot undo that: Chromium WebView fixes the layout viewport
     * from the meta at parse time.
     *
     * <p>For SW requests, classify by path + fetch metadata instead:
     * document routes (/, /portal, extensionless app routes,
     * offline.html) with navigate/document/html accept metadata.
     * API/auth/server and static-asset paths are never rewritten.
     */
    public static boolean isDesktopDocumentRequest(String path,
            String accept, String secFetchMode, String secFetchDest,
            boolean mainFrame, boolean fromServiceWorker) {
        String a = accept == null ? ""
                : accept.toLowerCase(java.util.Locale.ROOT);
        if (mainFrame) {
            return a.isEmpty() || a.contains("text/html");
        }
        if (!fromServiceWorker) return false;
        String p = path == null || path.isEmpty() ? "/" : path;
        String lower = p.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("/api/") || lower.equals("/api")
                || lower.startsWith("/auth/") || lower.equals("/auth")
                || lower.startsWith("/_server/") || lower.equals("/_server")
                || lower.startsWith("/assets/")
                || lower.startsWith("/icons/")) {
            return false;
        }
        String last = lower.substring(lower.lastIndexOf('/') + 1);
        boolean documentPath = last.isEmpty()
                || last.equals("portal") || last.equals("offline.html")
                || last.equals("index.html")
                || last.indexOf('.') < 0;
        if (!documentPath) return false;
        String mode = secFetchMode == null ? ""
                : secFetchMode.trim().toLowerCase(java.util.Locale.ROOT);
        String dest = secFetchDest == null ? ""
                : secFetchDest.trim().toLowerCase(java.util.Locale.ROOT);
        return mode.equals("navigate") || dest.equals("document")
                || a.contains("text/html") || a.contains("*/*")
                || a.isEmpty();
    }

    /**
     * One-shot recovery when the laid-out page is still phone-width:
     * WebView.clearCache() does NOT clear Cache Storage or the
     * service-worker registration, so a plain reload can be served
     * the same mobile HTML again. Delete caches, unregister the SW
     * (it re-registers on the next load, whose navigation fetch is
     * then rewritten by the SW intercept), and reload. Guarded by
     * the caller to run at most once per activity.
     */
    public static String desktopRecoveryScript() {
        return "(function(){if(window.__mukuyuDesktopRecovery)return;"
                + "window.__mukuyuDesktopRecovery=1;"
                + "var jobs=[];"
                + "try{if(window.caches&&caches.keys)jobs.push("
                + "caches.keys().then(function(ks){return Promise.all("
                + "ks.map(function(k){return caches.delete(k);}));}));}"
                + "catch(e){}"
                + "try{if(navigator.serviceWorker&&"
                + "navigator.serviceWorker.getRegistrations)jobs.push("
                + "navigator.serviceWorker.getRegistrations().then("
                + "function(rs){return Promise.all(rs.map("
                + "function(r){return r.unregister();}));}));}"
                + "catch(e){}"
                + "Promise.all(jobs).then(function(){location.reload();},"
                + "function(){location.reload();});})()";
    }
    /**
     * Native login card width for the CURRENT window width: website
     * max-w-lg (512dp) centred, never wider than the window minus
     * the 16dp page padding each side. Must be recomputed on every
     * size change: the hosting activities handle rotation in place
     * (manifest configChanges), so a width frozen at construction
     * clips the card after landscape -> portrait rotation.
     */
    public static int loginCardWidthDp(int windowWidthDp) {
        if (windowWidthDp <= 32) return Math.max(0, windowWidthDp);
        return Math.min(512, windowWidthDp - 32);
    }

    /**
     * Client-side login email sanity check only. The server is the
     * authority on whether an account exists, so this must never
     * reject an address the server could accept (the old check
     * required a dot anywhere, rejecting e.g. a dotless school
     * domain before the request was even sent).
     */
    public static boolean isPlausibleLoginEmail(String email) {
        if (email == null) return false;
        String trimmed = email.trim();
        int at = trimmed.indexOf('@');
        return at > 0 && at < trimmed.length() - 1
                && trimmed.indexOf('@', at + 1) < 0
                && trimmed.indexOf(' ') < 0;
    }

    /** Renderer deaths closer than this count as one streak. */
    public static final long RENDER_PROCESS_GONE_WINDOW_MS =
            120_000L;
    /** Auto-recreations allowed inside one streak window. */
    public static final int RENDER_PROCESS_GONE_MAX_RECREATE = 3;

    /**
     * Streak of renderer deaths: a death after a quiet window
     * starts a new streak at 1; deaths inside the window add up.
     * Pure so the recovery bound is unit-testable without a
     * WebView.
     */
    public static int renderProcessGoneStreak(int previousStreak,
            long msSincePrevious) {
        if (previousStreak <= 0
                || msSincePrevious > RENDER_PROCESS_GONE_WINDOW_MS) {
            return 1;
        }
        return previousStreak + 1;
    }

    /**
     * Recreate-and-reload only for the first few deaths in a
     * streak. Beyond that the page is killing its renderer:
     * stop auto-reloading (flashing loop) and let the user retry
     * manually from the panel.
     */
    public static boolean shouldRecreateAfterRenderProcessGone(
            int streak) {
        return streak >= 1
                && streak <= RENDER_PROCESS_GONE_MAX_RECREATE;
    }

    /**
     * Full-screen loading overlay only when there is no committed
     * page to keep on screen (first load, renderer replacement) or
     * the user is coming back from the offline panel. Re-showing it
     * on every onPageStarted -- each redirect in a sign-in bounce,
     * each navigation -- covered the visible portal with the navy
     * splash and dropped it again at commit-visible: the reported
     * screen flashing on and off. Later navigations keep the
     * current page visible under the thin progress bar instead.
     */
    public static boolean shouldShowLoadingOverlay(
            boolean pageCommittedVisible,
            boolean offlinePanelVisible) {
        return !pageCommittedVisible || offlinePanelVisible;
    }

    /**
     * Overlay may drop only after Chromium reports a visual state
     * ready to draw AND the DOM has meaningful content. Commit-
     * visible alone can be the portal's grey background before
     * hydration/raster: dropping the splash then strands a grey
     * blank screen with no spinner and no error.
     */
    public static boolean shouldHideLoadingOverlay(
            boolean visualStateReady, int meaningfulTextLength,
            int elementCount) {
        return visualStateReady
                && (meaningfulTextLength >= 20 && elementCount >= 20);
    }

    /** Bounded blank-page watchdog: poll, then honest panel. */
    public static boolean blankPageWatchdogExpired(int attempts) {
        return attempts >= 40;
    }

    /**
     * Meaningful DOM but the visual-state callback never landed
     * (lost across a renderer/config change): the old watchdog
     * re-polled every 1.5s forever, splash stuck over a painted
     * page and JS evaluated indefinitely. Once the bounded
     * watchdog expires, meaningful content alone may drop the
     * overlay; a still-blank page keeps the honest panel path.
     */
    public static boolean shouldForceHideLoadingOverlay(
            int attempts, int meaningfulTextLength,
            int elementCount) {
        return blankPageWatchdogExpired(attempts)
                && shouldHideLoadingOverlay(true,
                        meaningfulTextLength, elementCount);
    }

    /**
     * Bottom padding for the portal container: the larger of the
     * navigation-bar inset and the keyboard (IME) inset. With
     * decorFitsSystemWindows=false + adjustResize on API 30+ the
     * window is NOT resized for the keyboard, so ignoring the IME
     * inset left the login password/sign-in button (and marks
     * inputs) hidden behind the keyboard at the bottom.
     */
    public static int bottomInsetPx(int systemBarBottomPx,
            int imeBottomPx) {
        return Math.max(Math.max(0, systemBarBottomPx),
                Math.max(0, imeBottomPx));
    }

    public static String meaningfulContentScript() {
        // Count only elements actually laid out in the viewport:
        // total DOM count passes on the grey Overview frame (tabs
        // + Music painted, header/cards still grey tiles) because
        // the full DOM exists before raster. Visible-rect count
        // is capped scan for low-end cost.
        // No body.innerText: it forces a full-page layout/text
        // pass over the long Overview on every 750ms poll (ANR
        // cost on the Redmi). Text is summed from visible leaf
        // elements inside the same capped scan instead.
        return "(function(){try{var b=document.body;"
                + "var els=b?b.querySelectorAll('*'):[];var vis=0,t=0;"
                + "var vh=window.innerHeight||0,vw=window.innerWidth||0;"
                + "for(var i=0;i<els.length&&i<400;i++){"
                + "var r=els[i].getBoundingClientRect();"
                + "if(r.width>2&&r.height>2&&r.bottom>0&&r.right>0"
                + "&&r.top<vh&&r.left<vw){vis++;"
                + "if(!els[i].children.length&&t<200)"
                + "t+=(els[i].textContent||'').trim().length;}}"
                + "return JSON.stringify({text:t,elements:vis});}"
                + "catch(e){return '{\"text\":0,\"elements\":0}';}})()";
    }

    /** Website login card can sit below fold; centre password form once. */
    /** Inline-video fix: grey/blank <video> in WebView is usually
     *  missing playsinline (renderer waits for fullscreen surface)
     *  or preload=none with no poster. Force inline + metadata. */
    public static String videoInlineScript() {
        // Observer inspects only added nodes: the old callback ran
        // querySelectorAll('video') over the whole document on
        // every SPA mutation batch (Overview mutates constantly),
        // a steady renderer tax behind the ANR/flashing reports.
        // Attribute/style writes are guarded so fixing an already
        // fixed video cannot invalidate style/layout again.
        return "(function(){function fixOne(v){"
            + "if(!v.hasAttribute('playsinline'))"
            + "v.setAttribute('playsinline','');"
            + "if(!v.hasAttribute('webkit-playsinline'))"
            + "v.setAttribute('webkit-playsinline','');"
            + "if(!v.getAttribute('preload'))"
            + "v.setAttribute('preload','metadata');"
            + "if(v.style.background!=='black')"
            + "v.style.background='#000';}"
            + "function fixIn(root){"
            + "if(root.tagName==='VIDEO')fixOne(root);"
            + "if(root.querySelectorAll)"
            + "root.querySelectorAll('video').forEach(fixOne);}"
            + "fixIn(document);"
            + "if(window.__mukuyuVideoFix||!window.MutationObserver)"
            + "return;"
            + "window.__mukuyuVideoFix=1;"
            + "new MutationObserver(function(records){"
            + "for(var i=0;i<records.length;i++){"
            + "var added=records[i].addedNodes;"
            + "for(var j=0;j<added.length;j++)"
            + "if(added[j].nodeType===1)fixIn(added[j]);}})"
            + ".observe(document.documentElement,"
            + "{childList:true,subtree:true});})()";
    }

    /**
     * Online drawer fallback tab (Ian 2026-12-23): clone the
     * portal drawer's Settings row as "Download / update app"
     * directly under the dashboard tabs, opening the native
     * UpdatesActivity (manual check/download/install) if
     * automatic update does not run. Capability is the existing
     * per-document bridge capability, JSON-quoted by the caller;
     * the native side revalidates it and the trusted page.
     * Throttled observer re-adds the row after SPA re-renders.
     */
    public static String updatesDrawerTabScript(String quotedCapability) {
        return "(function(){"
            + "if(window.__mukuyuUpdatesTab){window.__mukuyuUpdatesTab();return;}"
            + "var capability=" + quotedCapability + ";"
            + "function txt(e){return (e.textContent||'').trim()"
            + ".replace(/\\s+/g,' ');}"
            + "function add(){"
            + "if(document.getElementById('mukuyu-download-update-tab'))return;"
            + "var nodes=document.querySelectorAll('button,a,[role=button]');"
            + "var settings=null;"
            + "for(var i=0;i<nodes.length&&!settings;i++){"
            + "if(txt(nodes[i])!=='Settings')continue;"
            + "var p=nodes[i];"
            + "for(var d=0;d<8&&p;d++,p=p.parentElement){"
            + "var t=p.textContent||'';"
            + "if(/(Overview|My results)/.test(t)"
            + "&&/(Sign out|Settings)/.test(t)){settings=nodes[i];break;}}}"
            + "if(!settings||!settings.parentNode)return;"
            + "var row=settings.cloneNode(true);"
            + "row.id='mukuyu-download-update-tab';"
            + "row.removeAttribute('aria-current');"
            + "row.removeAttribute('href');"
            + "if(row.className&&typeof row.className==='string')"
            + "row.className=row.className.split(/\\s+/).filter("
            + "function(c){return !/(active|selected|current)/i.test(c);})"
            + ".join(' ');"
            + "var walker=document.createTreeWalker(row,NodeFilter.SHOW_TEXT);"
            + "var replaced=false,node;"
            + "while((node=walker.nextNode())){"
            + "if(!replaced&&/Settings/.test(node.nodeValue)){"
            + "node.nodeValue=node.nodeValue.replace('Settings',"
            + "'Download / update app');replaced=true;}"
            + "else if(/^\\s*\\d+\\s*$/.test(node.nodeValue))"
            + "node.nodeValue='';}"
            + "if(!replaced)row.textContent='Download / update app';"
            + "row.setAttribute('aria-label','Download / update app');"
            + "row.addEventListener('click',function(e){"
            + "e.preventDefault();e.stopPropagation();"
            + "if(window.MukuyuDownloads&&window.MukuyuDownloads.openUpdates)"
            + "window.MukuyuDownloads.openUpdates(capability);},true);"
            + "settings.parentNode.insertBefore(row,settings.nextSibling);}"
            + "window.__mukuyuUpdatesTab=add;add();"
            // Gate on the added nodes: while the drawer is closed
            // (Settings row unmounted) the old observer re-ran the
            // full button/ancestor scan every 800ms for as long as
            // the SPA kept mutating -- a permanent renderer tax.
            // Only a mutation that actually brings a Settings row
            // can make add() succeed, so only that schedules it.
            + "if(window.MutationObserver){var pending=false;"
            + "new MutationObserver(function(records){"
            + "if(pending||document.getElementById("
            + "'mukuyu-download-update-tab'))return;"
            + "var relevant=false;"
            + "for(var i=0;i<records.length&&!relevant;i++){"
            + "var added=records[i].addedNodes;"
            + "for(var j=0;j<added.length;j++){"
            + "var n=added[j];"
            + "var t=n.nodeType===3?n.nodeValue:"
            + "(n.nodeType===1?n.textContent:'');"
            + "if(t&&t.indexOf('Settings')>=0){relevant=true;break;}}}"
            + "if(!relevant)return;"
            + "pending=true;setTimeout(function(){pending=false;add();},300);"
            + "}).observe(document.documentElement,"
            + "{childList:true,subtree:true});}})()";
    }

    public static String loginFormVisibilityScript() {
        // SPA login renders after onPageFinished and re-renders on
        // logout without a full load: the old one-shot script
        // either ran before the password field existed (never
        // retried, card below the fold) or its permanent flag
        // blocked centering the next sign-in. Centre once per
        // form element; the observer only reacts to mutations
        // that bring a password field, never scans per mutation.
        return "(function(){function centre(){"
            + "var p=document.querySelector('input[type=password]');"
            + "if(!p)return false;"
            + "var f=p.closest('form')||p;"
            + "if(f.dataset&&f.dataset.mukuyuCentered)return true;"
            + "if(f.dataset)f.dataset.mukuyuCentered='1';"
            + "setTimeout(function(){try{"
            + "f.scrollIntoView({block:'center'});}"
            + "catch(e){f.scrollIntoView();}},350);return true;}"
            + "centre();"
            + "if(window.__mukuyuLoginWatch||!window.MutationObserver)"
            + "return;"
            + "window.__mukuyuLoginWatch=1;var pending=false;"
            + "new MutationObserver(function(records){"
            + "if(pending)return;"
            + "var relevant=false;"
            + "for(var i=0;i<records.length&&!relevant;i++){"
            + "var added=records[i].addedNodes;"
            + "for(var j=0;j<added.length;j++){var n=added[j];"
            + "if(n.nodeType===1&&(n.tagName==='INPUT'"
            + "||(n.querySelector&&n.querySelector("
            + "'input[type=password]')))){relevant=true;break;}}}"
            + "if(!relevant)return;"
            + "pending=true;setTimeout(function(){pending=false;"
            + "centre();},300);})"
            + ".observe(document.documentElement,"
            + "{childList:true,subtree:true});})()";
    }

    public static String viewportScript() {
        return viewportScript(0);
    }

    public static String viewportScript(int widthDp) {
        return viewportScriptWithContent(
                viewportContentForWidthDp(widthDp));
    }

    /** Forced-canvas variant: meta describes the canvas width. */
    public static String viewportScriptForForcedCanvasPx(
            int canvasWidthPx) {
        return viewportScriptWithContent(
                viewportContentForForcedCanvasPx(canvasWidthPx));
    }

    private static String viewportScriptWithContent(String content) {
        return desktopIdentityScript()
                + "(function(){var c='" + content + "';"
                + "window.__mukuyuViewportContent=c;"
                + "function apply(){var c=window.__mukuyuViewportContent;"
                + "var ms=document.getElementsByTagName('meta');"
                + "var m=null;var dups=[];"
                + "for(var i=0;i<ms.length;i++){"
                + "if((ms[i].name||'').toLowerCase()==='viewport'){"
                + "if(m)dups.push(ms[i]);else m=ms[i];}}"
                + "for(var i=0;i<dups.length;i++){"
                + "if(dups[i].parentNode)"
                + "dups[i].parentNode.removeChild(dups[i]);}"
                + "if(!m){m=document.createElement('meta');"
                + "m.name='viewport';}"
                + "if(document.head&&m.parentNode!==document.head)"
                + "document.head.appendChild(m);"
                + "else if(!m.parentNode)"
                + "(document.head||document.documentElement).appendChild(m);"
                + "if(m.content!==c)m.content=c;}"
                + "function schedule(){"
                + "if(window.__mukuyuViewportPending)return;"
                + "window.__mukuyuViewportPending=true;"
                + "setTimeout(function(){"
                + "window.__mukuyuViewportPending=false;apply();},250);}"
                // Document-start runs before <head> exists: the old
                // script appended the meta to <html> and installed NO
                // observer, so the served device-width meta won and
                // the portal stayed mobile. Wait (childList only,
                // disconnects once head appears) then pin + observe.
                + "function install(){apply();"
                + "if(!window.MutationObserver)return;"
                + "if(!document.head){"
                + "if(window.__mukuyuViewportHeadWait)return;"
                + "window.__mukuyuViewportHeadWait=new MutationObserver("
                + "function(){if(document.head){"
                + "window.__mukuyuViewportHeadWait.disconnect();"
                + "window.__mukuyuViewportHeadWait=null;install();}});"
                + "window.__mukuyuViewportHeadWait.observe("
                + "document.documentElement,{childList:true});return;}"
                + "if(window.__mukuyuViewportHead!==document.head){"
                + "if(window.__mukuyuViewportObserver)"
                + "window.__mukuyuViewportObserver.disconnect();"
                + "window.__mukuyuViewportHead=document.head;"
                + "window.__mukuyuViewportObserver="
                + "new MutationObserver(schedule);"
                + "window.__mukuyuViewportObserver.observe(document.head,"
                + "{childList:true,subtree:true,attributes:true,"
                + "attributeFilter:['content','name']});}}"
                + "install();"
                + "document.addEventListener('DOMContentLoaded',install);"
                + "})();";
    }
}
