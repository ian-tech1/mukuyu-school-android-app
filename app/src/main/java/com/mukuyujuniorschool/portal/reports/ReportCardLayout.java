package com.mukuyujuniorschool.portal.reports;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Op-for-op port of the online report card drawing
 * (mukuyujs src/lib/school/pdf.ts drawReport + helpers) to a list of
 * draw operations in millimetres. ReportPdfWriter executes the ops
 * on an Android Canvas; the evidence harness executes the same ops
 * into a base-14 PDF, so what is tested is what the phone draws.
 *
 * Text measurement uses the jsPDF standard-font metrics (Helvetica /
 * Times widths extracted from jsPDF itself), so shrink-to-fit,
 * wrapping and truncation decisions match the online card even
 * though the phone substitutes its sans/serif typefaces.
 */
public final class ReportCardLayout {
    private ReportCardLayout() { }

    // ------------------------------------------------------------ ops
    public abstract static class Op { }
    public static final class Rect extends Op {
        public final double x, y, w, h, lineWidth, radius;
        public final int fill, stroke; // 0xRRGGBB, -1 = none
        Rect(double x, double y, double w, double h, int fill, int stroke,
             double lineWidth, double radius) {
            this.x = x; this.y = y; this.w = w; this.h = h;
            this.fill = fill; this.stroke = stroke;
            this.lineWidth = lineWidth; this.radius = radius;
        }
    }
    public static final class Line extends Op {
        public final double x1, y1, x2, y2, lineWidth;
        public final int color;
        Line(double x1, double y1, double x2, double y2, int color,
             double lineWidth) {
            this.x1 = x1; this.y1 = y1; this.x2 = x2; this.y2 = y2;
            this.color = color; this.lineWidth = lineWidth;
        }
    }
    public static final class Text extends Op {
        public final double x, y, sizePt, charSpaceMm;
        public final String text, font, style, align; // align left|center|right
        public final int color;
        Text(double x, double y, String text, String font, String style,
             double sizePt, int color, String align, double charSpaceMm) {
            this.x = x; this.y = y; this.text = text; this.font = font;
            this.style = style; this.sizePt = sizePt; this.color = color;
            this.align = align; this.charSpaceMm = charSpaceMm;
        }
    }
    /** Logo/QR image fitted into the box (aspect preserved, centred). */
    public static final class Image extends Op {
        public final double x, y, w, h;
        public final String kind; // "logo" | "qr"
        Image(double x, double y, double w, double h, String kind) {
            this.x = x; this.y = y; this.w = w; this.h = h; this.kind = kind;
        }
    }

    // ------------------------------------------------------------ input
    /** Everything drawReport reads online, supplied by the repository.
     *  Defaults are the seeded online profile defaults (migrations
     *  0003/0008/0015); live profile flags/colours are not synced to
     *  the device yet, so a school that changed them online will see
     *  the defaults offline until the sync registry carries them. */
    public static final class Card {
        public String schoolName = "";
        public String poBox = "";
        public String vision = "";
        public String mission = "";
        public String motto = "";
        public String title = "";
        public String periodLabel = "";
        public String closingDate = "";
        public String openingDate = "";
        public boolean showDates = true;
        public String catNote = "";
        public String requirements = "";
        public String greeting = "";
        public String homeNote = "";
        /** Band code -> 0xRRGGBB overrides (reportLevelColors). */
        public java.util.Map<String, Integer> levelColors =
                new java.util.HashMap<String, Integer>();
        public String gradeLevel = "";
        public String streamName = "";
        public String classTeacherLabel = "";
        public String classTeacherInitials = "";
        public boolean hasLogo;
        public boolean showQr;
        public boolean hasQr;
        public List<String> reportLinks = new ArrayList<String>();
        public boolean showChart = true;
        public boolean showPositions = true;
        public boolean showSubjectRank;
        public boolean showSubjectTeacherInitials;
        public boolean showTeacherInitials;
        public boolean showRemarks = true;
        public boolean showCustomRemarks;
        public boolean showMarkLevels = true;
        public boolean showMarkPoints;
        /** Zero means all selected exams; otherwise mirrors profile.reportExamCount. */
        public int maxExamCount;
        public boolean underlineCatPositions = true;
        public String catPositionLineStyle = "solid";
        public int termColor = ReportCardSpec.INFO;
        public int colorMarks = ReportCardSpec.COLOR_MARKS;
        public int colorTotalMarks = ReportCardSpec.COLOR_TOTAL_MARKS;
        public int colorPoints = ReportCardSpec.COLOR_POINTS;
        public int colorLevels = ReportCardSpec.COLOR_LEVELS;
        public int colorPositions = ReportCardSpec.COLOR_POSITIONS;
        public int colorCatPositions = ReportCardSpec.COLOR_POSITIONS;
        /** Per-subject teacher initials aligned with subjects ("" ok). */
        public List<String> subjectInitials = new ArrayList<String>();
        /** Subject short names aligned with subjects (chart labels). */
        public List<String> subjectShortNames = new ArrayList<String>();
        public String footnote = "";
        /** "21 Dec 2026, 19:26" style label; appended to the
         *  footnote line as "Generated ..." when present. */
        public String generatedAtLabel = "";
        public Pathway pathway; // null = no pathway box
        public List<String> bandCodes = new ArrayList<String>();
        public List<ReportCalculator.Band> bands = new ArrayList<ReportCalculator.Band>();
        public ReportCalculator.ClassReport classReport;
        public ReportCalculator.LearnerReport report;
    }

    public static final class Pathway {
        public boolean estimate;
        public Double artsSports, socialSciences, stem;
        public String coverage = "";
        public List<String> ranking = new ArrayList<String>(); // keys
        public String calculatedAt = "";
    }

    // ------------------------------------------------------------ metrics
    // jsPDF base-14 widths (per 1000em), ASCII 32..126 then extras.
    private static final int[] EXTRA_CHARS = {
        183, 8211, 8212, 8216, 8217, 8220, 8221, 8230, 215, 247, 176,
        163, 8364, 8594, 8805, 8804, 8730, 945 };
    private static final int[] HELV = {
        280,280,350,550,550,890,660,190,330,330,390,580,280,330,280,280,550,550,550,550,550,550,550,550,550,550,280,280,580,580,580,550,1010,660,660,720,720,660,610,780,720,280,500,660,550,830,720,780,660,780,720,660,610,720,660,940,660,660,610,280,280,280,470,550,330,550,550,500,550,550,280,550,550,220,220,500,220,830,550,550,550,550,330,500,280,550,500,720,500,500,500,330,260,330,580,280,550,1000,220,220,330,330,1000,530,580,400,550,530,530,530,530,530,530 };
    private static final int[] HELV_BOLD = {
        280,330,470,550,550,890,720,240,330,330,390,580,280,330,280,280,550,550,550,550,550,550,550,550,550,550,330,330,580,580,580,610,970,720,720,720,720,660,610,780,720,280,550,720,610,830,720,780,660,780,720,660,610,720,660,940,660,660,610,330,280,330,580,550,330,550,610,550,610,550,330,610,610,280,280,550,280,890,610,610,610,610,390,550,330,610,550,780,550,550,500,390,280,390,580,280,550,1000,280,280,500,500,1000,560,580,400,550,560,560,560,560,560,560 };
    private static final int[] TIMES_BOLD = {
        250,330,550,500,500,1000,830,280,330,330,500,570,250,330,250,280,500,500,500,500,500,500,500,500,500,500,330,330,570,570,570,500,930,720,660,720,720,660,610,780,780,390,500,780,660,940,720,780,610,780,720,550,660,720,720,1000,720,720,660,330,280,330,580,500,330,500,550,440,550,440,330,500,550,280,330,550,280,830,550,500,550,550,440,390,330,550,500,720,500,500,440,390,220,390,520,250,500,1000,330,330,500,500,1000,540,570,400,500,540,540,540,540,540,540 };


    // jsPDF AFM kerning pairs (extracted from jsPDF getTextWidth):
    // key = (prev<<16)|(char<<8) for ASCII pairs, value per 1000em.
    private static final int[] KERN_HELV_KEYS = {2119936,4281344,4282624,4479232,4598784,4599296,4604160,5002240,5002752,5003520,5254144,5254656,5259520,5516288,5516544,5516800,5521664,5529856,5530880,5533440,5534208,5534976,5535488,5536000,5647360,5647616,5647872,5652736,5661952,5664512,5712896,5713408,5843968,5844224,5844480,5849344,5852928,5857536,5858560,5861120,5862656,7744512,7745024,7941120,7941632};
    private static final int[] KERN_HELV_VALS = {-90,-120,-100,-90,-150,-150,-80,-110,-110,-140,-180,-180,-120,-120,-140,-120,-120,-120,-120,-120,-120,-120,-120,-120,-130,-80,-130,-80,-80,-80,-80,-80,-140,-140,-140,-110,-90,-140,-140,-140,-110,-80,-80,-100,-100};
    private static final int[] KERN_HELV_BOLD_KEYS = {2118656,2119168,2119424,2119936,4281344,4281856,4282624,4598784,4599296,4604160,5002240,5002752,5003008,5003520,5254144,5254656,5259520,5516288,5516544,5516800,5521664,5529856,5533440,5534208,5534976,5647360,5647616,5647872,5652736,5664512,5712896,5713408,5843968,5844480,5849344,5857536,5858560,5861120,5862656,7744512,7745024,7941120,7941632};
    private static final int[] KERN_HELV_BOLD_VALS = {-100,-80,-80,-120,-90,-80,-110,-100,-100,-80,-90,-110,-80,-120,-120,-120,-100,-80,-120,-80,-90,-80,-80,-80,-90,-120,-80,-120,-80,-90,-80,-80,-100,-100,-110,-90,-80,-100,-100,-80,-80,-80,-80};
    private static final int[] KERN_TIMES_BOLD_KEYS = {4281344,4281856,4282112,4282624,4290048,4290304,4290816,4598784,4599296,4604160,5002240,5002752,5003008,5003520,5254144,5254656,5259520,5516288,5516544,5516800,5519872,5520128,5521664,5529856,5530880,5533440,5534208,5534976,5535488,5647360,5647616,5647872,5650944,5651200,5652736,5660928,5661952,5664512,5666048,5712896,5713408,5718272,5730048,5843968,5844224,5844480,5847552,5847808,5849344,5857536,5858560,5861120,5862656,7482368,7482880};
    private static final int[] KERN_TIMES_BOLD_VALS = {-100,-150,-130,-100,-100,-90,-80,-100,-110,-90,-100,-100,-100,-100,-100,-110,-80,-80,-100,-90,-80,-80,-90,-100,-100,-100,-80,-100,-80,-130,-80,-150,-100,-100,-140,-100,-100,-100,-100,-100,-100,-120,-80,-100,-100,-100,-100,-100,-110,-90,-120,-120,-100,-100,-100};

    /** Kerning adjustment (per 1000em) between two chars, 0 if none. */
    public static int kern(String font, String style, char prev, char ch) {
        int[] keys = "times".equals(font) ? KERN_TIMES_BOLD_KEYS
                : "bold".equals(style) ? KERN_HELV_BOLD_KEYS : KERN_HELV_KEYS;
        int[] vals = "times".equals(font) ? KERN_TIMES_BOLD_VALS
                : "bold".equals(style) ? KERN_HELV_BOLD_VALS : KERN_HELV_VALS;
        int key = (prev << 16) | (ch << 8);
        for (int i = 0; i < keys.length; i++) {
            if (keys[i] == key) return vals[i];
        }
        return 0;
    }

    private static int[] widthsFor(String font, String style) {
        if ("times".equals(font)) return TIMES_BOLD;
        return "bold".equals(style) ? HELV_BOLD : HELV; // italic = normal metrics in jsPDF
    }

    /** jsPDF getTextWidth in mm at the given size (kerning applied).
     *  Note jsPDF text() centre/right alignment uses the unkerned
     *  width; executors use textWidthUnkerned for alignment offsets
     *  so centred lines land exactly where the online card puts them. */
    public static double textWidth(String text, String font, String style,
                                   double sizePt) {
        return width(text, font, style, sizePt, true);
    }

    public static double textWidthUnkerned(String text, String font,
                                           String style, double sizePt) {
        return width(text, font, style, sizePt, false);
    }

    private static double width(String text, String font, String style,
                                double sizePt, boolean kerned) {
        if (text == null) return 0;
        int[] table = widthsFor(font, style);
        double sum = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            int w;
            if (c >= 32 && c <= 126) {
                w = table[c - 32];
            } else {
                w = 556;
                for (int j = 0; j < EXTRA_CHARS.length; j++) {
                    if (EXTRA_CHARS[j] == c) { w = table[95 + j]; break; }
                }
            }
            sum += w;
            if (kerned && i > 0) {
                sum += kern(font, style, text.charAt(i - 1), c);
            }
        }
        return sum / 1000.0 * sizePt * 25.4 / 72.0;
    }

    /** jsPDF splitTextToSize (word wrap; over-long words hard-split). */
    static List<String> splitText(String text, String font, String style,
                                  double sizePt, double maxWidthMm) {
        List<String> lines = new ArrayList<String>();
        if (text == null) { lines.add(""); return lines; }
        for (String paragraph : text.split("\n", -1)) {
            String[] words = paragraph.split(" ", -1);
            String line = "";
            for (String word : words) {
                String candidate = line.isEmpty() ? word : line + " " + word;
                if (textWidth(candidate, font, style, sizePt) <= maxWidthMm
                        || line.isEmpty()) {
                    // Hard-split a single word wider than the box.
                    while (textWidth(candidate, font, style, sizePt) > maxWidthMm
                            && candidate.length() > 1) {
                        int cut = candidate.length() - 1;
                        while (cut > 1 && textWidth(candidate.substring(0, cut),
                                font, style, sizePt) > maxWidthMm) cut--;
                        lines.add(candidate.substring(0, cut));
                        candidate = candidate.substring(cut);
                    }
                    line = candidate;
                } else {
                    lines.add(line);
                    line = word;
                }
            }
            lines.add(line);
        }
        return lines;
    }

    private static double lineStep(double sizePt) {
        return sizePt * 1.15 * 25.4 / 72.0; // jsPDF lineHeightFactor
    }

    // ------------------------------------------------------------ helpers
    private static final class Pen {
        final List<Op> ops = new ArrayList<Op>();
        String font = "helvetica";
        String style = "normal";
        double size = 12;
        int color = ReportCardSpec.INK;
        int fill = 0;
        int stroke = 0;
        double lineWidth = 0.2; // jsPDF default ~0.567pt

        void rect(double x, double y, double w, double h, boolean filled,
                  boolean stroked) {
            ops.add(new Rect(x, y, w, h, filled ? fill : -1,
                    stroked ? stroke : -1, lineWidth, 0));
        }
        void roundedRect(double x, double y, double w, double h, double r,
                         boolean filled, boolean stroked) {
            ops.add(new Rect(x, y, w, h, filled ? fill : -1,
                    stroked ? stroke : -1, lineWidth, r));
        }
        void line(double x1, double y1, double x2, double y2) {
            ops.add(new Line(x1, y1, x2, y2, stroke, lineWidth));
        }
        double width(String text) {
            return textWidth(text, font, style, size);
        }
        void text(String text, double x, double y) {
            text(text, x, y, "left", 0, 0);
        }
        void text(String text, double x, double y, String align) {
            text(text, x, y, align, 0, 0);
        }
        /** maxWidth > 0 wraps like jsPDF; charSpace in mm. */
        void text(String text, double x, double y, String align,
                   double maxWidth, double charSpace) {
            if (text == null) text = "";
            if (maxWidth > 0 && charSpace == 0
                    && width(text) > maxWidth) {
                List<String> lines = splitText(text, font, style, size, maxWidth);
                for (int i = 0; i < lines.size(); i++) {
                    ops.add(new Text(x, y + i * lineStep(size), lines.get(i),
                            font, style, size, color, align, 0));
                }
                return;
            }
            ops.add(new Text(x, y, text, font, style, size, color, align,
                    charSpace));
        }
        void textLines(List<String> lines, double x, double y, String align) {
            for (int i = 0; i < lines.size(); i++) {
                ops.add(new Text(x, y + i * lineStep(size), lines.get(i),
                        font, style, size, color, align, 0));
            }
        }
    }

    static String fmt(Double n) {
        if (n == null || n.isNaN()) return "—";
        return String.format(Locale.US, "%.2f", n);
    }

    /** JS Number toString for the values printed raw online. */
    static String jsNumber(double value) {
        if (value == Math.floor(value) && !Double.isInfinite(value)
                && Math.abs(value) < 1e15) {
            return Long.toString((long) value);
        }
        String s = Double.toString(value);
        return s;
    }

    /** formatReportMark online. */
    static String formatReportMark(Double score, String level, Integer points,
                                   boolean showLevel, boolean showPoints) {
        if (score == null) return "—";
        List<String> details = new ArrayList<String>();
        if (showLevel && level != null) details.add(level);
        if (showPoints && points != null) details.add(points + " pts");
        if (details.isEmpty()) return jsNumber(score);
        StringBuilder out = new StringBuilder(jsNumber(score)).append(" (");
        for (int i = 0; i < details.size(); i++) {
            if (i > 0) out.append(" · ");
            out.append(details.get(i));
        }
        return out.append(")").toString();
    }

    private static void drawFitted(Pen pen, String text, double x, double y,
                                   double maxWidth, double maxSize,
                                   double minSize, String style) {
        double size = maxSize;
        pen.font = "helvetica"; pen.style = style; pen.size = size;
        while (size > minSize && pen.width(text) > maxWidth) {
            size -= 0.25; pen.size = size;
        }
        double textWidth = pen.width(text);
        double charSpace = text.length() > 1 && textWidth > maxWidth
                ? (maxWidth - textWidth) / (text.length() - 1) : 0;
        pen.text(text, x, y, "left", 0, charSpace);
    }

    private static final Pattern NUMERIC = Pattern.compile("\\d+(?:\\.\\d+)?");

    private static void underlineNumeric(Pen pen, String text, double x,
                                         double y, boolean underline,
                                         String lineStyle, Integer lineColor,
                                         boolean positionOnly) {
        if (!underline) return;
        int savedStroke = pen.stroke;
        double savedWidth = pen.lineWidth;
        pen.stroke = lineColor != null ? lineColor : 0xA5AFB9;
        pen.lineWidth = 0.35;
        Matcher m = NUMERIC.matcher(text);
        double cursor = x;
        int lastIndex = 0;
        while (m.find()) {
            String prefix = text.substring(0, m.start()).toUpperCase(Locale.US);
            boolean isPosition = prefix.matches("(?s).*POSITION:\\s*[^\\d]*$")
                    || prefix.matches("(?s).*POSITION:\\s*[\\d./ ]*$");
            if (positionOnly && !isPosition) {
                cursor += pen.width(text.substring(lastIndex, m.start()));
                cursor += pen.width(m.group());
                lastIndex = m.end();
                continue;
            }
            cursor += pen.width(text.substring(lastIndex, m.start()));
            double w = pen.width(m.group());
            String style = lineStyle == null ? "solid" : lineStyle;
            double[] ys = "double".equals(style)
                    ? new double[]{y + 1.1, y + 1.6} : new double[]{y + 1.1};
            for (double lineY : ys) {
                if ("solid".equals(style) || "double".equals(style)) {
                    pen.line(cursor, lineY, cursor + w, lineY);
                } else {
                    double step = "dotted".equals(style) ? 0.8 : 2;
                    double segment = "dotted".equals(style) ? 0.15 : 1.1;
                    for (double pos = cursor; pos < cursor + w; pos += step) {
                        pen.line(pos, lineY,
                                Math.min(cursor + w, pos + segment), lineY);
                    }
                }
            }
            cursor += w;
            lastIndex = m.end();
        }
        pen.stroke = savedStroke;
        pen.lineWidth = savedWidth;
    }

    private static void drawEmphasized(Pen pen, String text, double x, double y,
                                       double fontSize, int color,
                                       int positionColor, boolean underline,
                                       String lineStyle, Integer lineColor,
                                       boolean positionOnly) {
        pen.font = "helvetica"; pen.style = "bold"; pen.size = fontSize;
        Matcher m = NUMERIC.matcher(text);
        double cursor = x;
        int lastIndex = 0;
        while (m.find()) {
            String label = text.substring(lastIndex, m.start());
            if (!label.isEmpty()) {
                pen.color = ReportCardSpec.INK;
                pen.text(label, cursor, y);
                cursor += pen.width(label);
            }
            String prefix = text.substring(0, m.start()).toUpperCase(Locale.US);
            pen.color = prefix.matches("(?s).*POSITION:\\s*[\\d./ ]*$")
                    ? positionColor : color;
            pen.text(m.group(), cursor, y);
            cursor += pen.width(m.group());
            lastIndex = m.end();
        }
        String tail = text.substring(lastIndex);
        if (!tail.isEmpty()) {
            pen.color = ReportCardSpec.INK;
            pen.text(tail, cursor, y);
        }
        underlineNumeric(pen, text, x, y, underline, lineStyle, lineColor,
                positionOnly);
    }

    private static void drawMetricNumber(Pen pen, String text, double x,
                                         double y, double maxWidth,
                                         double fontSize, int color) {
        pen.font = "helvetica"; pen.style = "bold";
        double size = fontSize;
        pen.size = size;
        while (size > 2.8 && pen.width(text) > maxWidth) {
            size -= 0.2; pen.size = size;
        }
        Matcher m = NUMERIC.matcher(text);
        double cursor = x;
        int lastIndex = 0;
        while (m.find()) {
            String label = text.substring(lastIndex, m.start());
            if (!label.isEmpty()) {
                pen.color = ReportCardSpec.INK;
                pen.text(label, cursor, y);
                cursor += pen.width(label);
            }
            pen.color = color;
            pen.text(m.group(), cursor, y);
            cursor += pen.width(m.group());
            lastIndex = m.end();
        }
        String tail = text.substring(lastIndex);
        if (!tail.isEmpty()) {
            pen.color = ReportCardSpec.INK;
            pen.text(tail, cursor, y);
        }
    }

    /** drawReportMarkSegments online: semantic colours per segment. */
    private static void drawMarkSegments(Pen pen, Card card, String value,
                                         double x, double y, double width,
                                         double fontSize) {
        // reportMarkSegments: "82 (ME1 · 4 pts)" -> mark/neutral/level/points
        List<String[]> parts = new ArrayList<String[]>(); // text, kind, levelCode
        Matcher m = Pattern.compile("^([^()]+?)(?:\\s+\\((.*)\\))?$")
                .matcher(value.trim());
        if (!m.matches()) {
            parts.add(new String[]{value, "marks", null});
        } else {
            String mark = m.group(1).trim();
            String details = m.group(2);
            if (details == null) {
                parts.add(new String[]{mark, "marks", null});
            } else {
                parts.add(new String[]{mark, "marks", null});
                parts.add(new String[]{" (", "neutral", null});
                String[] split = details.split(" · ", -1);
                for (int i = 0; i < split.length; i++) {
                    if (i > 0) parts.add(new String[]{" · ", "neutral", null});
                    String kind = Pattern.compile("\\bpts?\\b",
                            Pattern.CASE_INSENSITIVE).matcher(split[i]).find()
                            ? "points" : "levels";
                    String code = null;
                    if ("levels".equals(kind)) {
                        Matcher cm = Pattern.compile("^([A-Z0-9_-]{1,12})$",
                                Pattern.CASE_INSENSITIVE)
                                .matcher(split[i].trim());
                        if (cm.matches()) {
                            code = cm.group(1).toUpperCase(Locale.US);
                        }
                    }
                    parts.add(new String[]{split[i], kind, code});
                }
                parts.add(new String[]{")", "neutral", null});
            }
        }
        double size = fontSize;
        pen.font = "helvetica"; pen.style = "normal"; pen.size = size;
        while (size > 3.8) {
            double total = 0;
            for (String[] part : parts) total += pen.width(part[0]);
            if (total <= width) break;
            size -= 0.2; pen.size = size;
        }
        double cursor = x + 1.2;
        for (String[] part : parts) {
            pen.color = "marks".equals(part[1]) ? card.colorMarks
                    : "points".equals(part[1]) ? card.colorPoints
                    : "levels".equals(part[1])
                        ? (part[2] != null
                            ? levelColorFor(card, part[2])
                            : card.colorLevels)
                    : 0x555555;
            pen.text(part[0], cursor, y, "left",
                    Math.max(1, x + width - cursor - 0.5), 0);
            cursor += pen.width(part[0]);
        }
        pen.color = ReportCardSpec.INK;
    }

    private static String pathwayScope(String coverage) {
        Matcher m = Pattern.compile("Grades\\s+(\\d+)\\s*[–-]\\s*(\\d+)",
                Pattern.CASE_INSENSITIVE).matcher(coverage == null ? "" : coverage);
        if (!m.find()) return "RESULTS USED: SCOPE UNAVAILABLE";
        int first = Integer.parseInt(m.group(1));
        int last = Integer.parseInt(m.group(2));
        if (first == last) return "RESULTS USED: GRADE " + first + " ONLY";
        if (last == first + 1) {
            return "RESULTS USED: GRADES " + first + " & " + last;
        }
        return "RESULTS USED: GRADES " + first + "–" + last;
    }

    private static String pathwayName(String key) {
        return "artsSports".equals(key) ? "Arts & Sports"
                : "socialSciences".equals(key) ? "Social Sciences" : "STEM";
    }

    private static void drawPathway(Pen pen, Card card) {
        Pathway pathway = card.pathway;
        if (pathway == null) return;
        double x = 88, y = 62.4, width = 96;
        double height = pathway.estimate ? 25 : 18.5;
        String[] labels = {"ARTS & SPORTS", "SOCIAL SCIENCES", "STEM"};
        Double[] values = {pathway.artsSports, pathway.socialSciences,
                pathway.stem};
        pen.stroke = 0xAAB9CA;
        pen.fill = 0xF8FBFF;
        pen.roundedRect(x, y, width, height, 1.5, true, true);
        pen.fill = ReportCardSpec.NAVY;
        pen.roundedRect(x + 0.8, y + 0.8, width - 1.6, 4.6, 1, true, false);
        pen.font = "helvetica"; pen.style = "bold"; pen.size = 6.2;
        pen.color = 0xFFFFFF;
        pen.text(pathway.estimate ? "KJSEA PATHWAY ESTIMATES"
                : "KJSEA PATHWAY RESULTS", x + width / 2, y + 3.9, "center");
        if (pathway.estimate) {
            pen.style = "normal"; pen.size = 4.6;
            pen.color = ReportCardSpec.BRASS;
            pen.text("SCHOOL-BASED · NOT OFFICIAL KNEC", x + 2, y + 7.3);
            pen.style = "bold";
            pen.color = ReportCardSpec.NAVY;
            drawFitted(pen, pathwayScope(pathway.coverage), x + 2, y + 9.4,
                    width - 4, 4.4, 3.8, "normal");
        }
        double columnWidth = width / 3;
        for (int i = 0; i < 3; i++) {
            double columnX = x + i * columnWidth;
            if (i > 0) {
                pen.stroke = 0xDCE4ED;
                pen.line(columnX, y + (pathway.estimate ? 10 : 5.5),
                        columnX, y + height - 1.2);
            }
            pen.font = "helvetica"; pen.style = "bold"; pen.size = 6.1;
            pen.color = ReportCardSpec.NAVY;
            pen.text(labels[i], columnX + columnWidth / 2,
                    y + (pathway.estimate ? 12.8 : 9.1), "center");
            pen.size = pathway.estimate ? 7.1 : 8.2;
            pen.text(values[i] == null ? "— / 75"
                    : String.format(Locale.US, "%.2f / 75", values[i]),
                    columnX + columnWidth / 2,
                    y + (pathway.estimate ? 17.5 : 15.5), "center");
        }
        if (pathway.estimate) {
            String[] ranks = {"Strongest", "Second", "Third"};
            StringBuilder ranking = new StringBuilder();
            for (int i = 0; i < 3; i++) {
                if (i > 0) ranking.append(" · ");
                ranking.append(ranks[i]).append(": ").append(
                        i < pathway.ranking.size()
                                ? pathwayName(pathway.ranking.get(i)) : "—");
            }
            pen.color = ReportCardSpec.NAVY;
            drawFitted(pen, ranking.toString(), x + 2, y + 21.4, width - 4,
                    4.3, 3.6, "normal");
            pen.color = 0x46505C;
            String date = "—";
            if (pathway.calculatedAt != null
                    && pathway.calculatedAt.length() >= 10) {
                String d = pathway.calculatedAt.substring(0, 10);
                if (d.matches("\\d{4}-\\d{2}-\\d{2}")) {
                    date = d.substring(8) + "/" + d.substring(5, 7) + "/"
                            + d.substring(0, 4);
                }
            }
            drawFitted(pen, "Coverage: " + pathway.coverage
                    + " · Calculated: " + date, x + 2, y + 23.1, width - 4,
                    4.1, 3.4, "normal");
        }
    }

    private static void drawStampArea(Pen pen, double foot) {
        drawStampArea(pen, foot, 1.0);
    }

    private static void drawStampArea(Pen pen, double foot, double scale) {
        double x = 164, y = foot + 3 * scale, width = 60,
                height = 31 * scale;
        pen.stroke = 0xD7DCE1;
        pen.lineWidth = 0.18;
        pen.fill = 0xFFFFFF;
        pen.rect(x, y, width, height, true, true);
        pen.font = "helvetica"; pen.style = "bold"; pen.size = 2.8;
        pen.color = 0xE1E4E8;
        pen.text("OFFICIAL SCHOOL STAMP", x + width / 2, y + 4.5, "center");
        pen.stroke = 0xEBEEF1;
        pen.lineWidth = 0.12;
        pen.line(x + 3, y + 6.5, x + width - 3, y + 6.5);
        pen.lineWidth = 0.2;
    }

    private static void drawChart(Pen pen, Card card, double x, double y,
                                  double w, double h) {
        ReportCalculator.LearnerReport row = card.report;
        List<ReportCalculator.SubjectResult> subjects = row.subjects;
        int examCount = card.classReport.exams.size();
        pen.stroke = 0xD2D2D2;
        pen.fill = 0xFFFFFF;
        pen.rect(x, y, w, h, true, true);
        double gap = w / Math.max(1, subjects.size());
        int[] colors = {0x1D4E89, 0xC47A2C, 0x78828C};
        for (int index = 0; index < subjects.size(); index++) {
            ReportCalculator.SubjectResult cell = subjects.get(index);
            Double[] scores = {
                examCount > 0 ? cell.scores.get(0) : null,
                examCount > 1 ? cell.scores.get(1) : null,
                cell.average };
            pen.font = "helvetica"; pen.style = "bold"; pen.size = 4;
            pen.color = 0x192330;
            for (int series = 0; series < 3; series++) {
                Double score = scores[series];
                double height = Math.max(0, Math.min(100,
                        score == null ? 0 : score)) / 100.0 * (h - 10);
                pen.fill = colors[series];
                double bx = x + index * gap + 1.2 + series * 2.3;
                double barTop = y + h - 5 - height;
                pen.rect(bx, barTop, 2.1, height, true, false);
                if (score != null) {
                    String label = score == Math.floor(score)
                            ? Long.toString(score.longValue())
                            : jsNumber(Math.round(score * 10) / 10.0);
                    pen.text(label, bx + 1.05, barTop - 0.8, "center",
                            gap / 3, 0);
                }
            }
            pen.fill = 0xFFFFFF;
            pen.rect(x + index * gap, y + h - 5.2, gap, 5.2, true, false);
            pen.size = subjects.size() > 7 ? 3.8 : 4.5;
            pen.color = 0x282828;
            String shortName = index < card.subjectShortNames.size()
                    && card.subjectShortNames.get(index) != null
                    && !card.subjectShortNames.get(index).isEmpty()
                    ? card.subjectShortNames.get(index) : cell.subject.name;
            pen.text(shortName, x + index * gap + gap / 2, y + h - 1.5,
                    "center", Math.max(4, gap - 0.5), 0);
        }
    }

    /** Build the draw ops for one learner's card (online drawReport). */
    public static List<Op> build(Card card) {
        Pen pen = new Pen();
        ReportCalculator.LearnerReport row = card.report;
        List<ReportCalculator.Exam> exams = card.classReport.exams;
        if (card.maxExamCount > 0 && card.maxExamCount < exams.size()) {
            exams = new ArrayList<ReportCalculator.Exam>(
                    exams.subList(0, card.maxExamCount));
        }
        int navy = ReportCardSpec.NAVY;
        int info = ReportCardSpec.INFO;
        int brass = ReportCardSpec.BRASS;

        pen.fill = ReportCardSpec.PAPER;
        pen.rect(0, 0, 297, 210, true, false);
        pen.stroke = ReportCardSpec.INK;
        pen.lineWidth = 0.5;
        pen.rect(4, 4, 289, 202, false, true);
        pen.fill = ReportCardSpec.PAPER;
        pen.rect(5, 5, 287, 36, true, false);
        pen.stroke = brass;
        pen.rect(5, 5, 287, 36, false, true);
        if (card.hasLogo) {
            pen.ops.add(new Image(8, 7.5, 38, 28.5, "logo"));
            pen.ops.add(new Image(251, 7.5, 38, 28.5, "logo"));
        }
        pen.color = navy;
        pen.font = "times"; pen.style = "bold"; pen.size = 16;
        // Shrink a long school name to fit between the two crests
        // (logo boxes end at x=46 and start at x=251) instead of
        // drawing over them; ordinary names stay at 16pt.
        double nameMaxWidth = card.hasLogo ? 198 : 272;
        while (pen.size > 9 && pen.width(nullToEmpty(card.schoolName))
                > nameMaxWidth) {
            pen.size -= 0.5;
        }
        double nameWidth = pen.width(nullToEmpty(card.schoolName));
        double nameCharSpace = card.schoolName != null
                && card.schoolName.length() > 1 && nameWidth > nameMaxWidth
                ? (nameMaxWidth - nameWidth)
                        / (card.schoolName.length() - 1) : 0;
        pen.text(nullToEmpty(card.schoolName), 148.5, 12, "center", 0,
                nameCharSpace);
        pen.font = "helvetica"; pen.style = "normal"; pen.size = 8.5;
        // Suppress empty letterhead lines rather than printing a
        // bare "P.O. BOX" / "VISION:" / "MOTTO:" label.
        if (card.poBox != null && !card.poBox.trim().isEmpty()) {
            String poBox = card.poBox.trim();
            pen.text(poBox.toUpperCase(Locale.US).startsWith("P.O")
                    ? poBox : "P.O. BOX " + poBox, 148.5, 17, "center");
        }
        pen.size = 6.3;
        if (card.vision != null && !card.vision.trim().isEmpty()) {
            pen.textLines(splitText("VISION: " + card.vision.trim(),
                    pen.font, pen.style, pen.size, 170), 148.5, 21,
                    "center");
        }
        if (card.mission != null && !card.mission.trim().isEmpty()) {
            pen.textLines(splitText("MISSION: " + card.mission.trim(),
                    pen.font, pen.style, pen.size, 170), 148.5, 27.2,
                    "center");
        }
        if (card.motto != null && !card.motto.trim().isEmpty()) {
            pen.font = "times"; pen.style = "bold"; pen.size = 8.5;
            pen.color = brass;
            pen.text("MOTTO: " + card.motto.trim(), 148.5, 37.5, "center");
        }

        pen.stroke = info;
        pen.fill = ReportCardSpec.PAPER;
        pen.rect(88, 43, 121, 7, true, true);
        pen.color = navy;
        pen.font = "helvetica"; pen.style = "bold"; pen.size = 8;
        while (pen.size > 5 && pen.width(nullToEmpty(card.title)) > 117) {
            pen.size -= 0.25;
        }
        pen.text(nullToEmpty(card.title), 148.5, 47.6, "center");
        if (card.periodLabel != null && !card.periodLabel.isEmpty()) {
            pen.size = 6.8;
            pen.text(card.periodLabel, 148.5, 52.2, "center");
        }

        pen.style = "normal"; pen.size = 8;
        pen.color = ReportCardSpec.INK;
        pen.text("NAME:", 8, 56);
        String admission = row.learner.admissionNumber == null
                || row.learner.admissionNumber.isEmpty()
                ? "Not assigned" : row.learner.admissionNumber;
        // Fitted on one line: a long name shrinks instead of
        // wrapping down over the gender/grade/stream line.
        pen.color = ReportCardSpec.INK;
        drawFitted(pen, nullToEmpty(row.learner.fullName)
                + "  |  ADMISSION NO: " + admission, 22, 56, 262, 8, 4.5,
                "bold");
        pen.color = ReportCardSpec.INK;
        drawFitted(pen, "GENDER:  " + nullToEmpty(row.learner.gender),
                108, 62, 56, 8, 4.5, "normal");
        pen.color = ReportCardSpec.INK;
        drawFitted(pen, "GRADE:  " + nullToEmpty(card.gradeLevel),
                168, 62, 38, 8, 4.5, "normal");
        pen.color = ReportCardSpec.INK;
        drawFitted(pen, "STREAM:  " + nullToEmpty(card.streamName),
                210, 62, 78, 8, 4.5, "normal");

        if (card.showQr && card.hasQr) {
            pen.ops.add(new Image(8, 61, 22, 22, "qr"));
        }
        if (!card.reportLinks.isEmpty()) {
            pen.style = "normal"; pen.size = 4.8;
            pen.color = info;
            for (int i = 0; i < card.reportLinks.size(); i++) {
                pen.text(card.reportLinks.get(i), 34, 84 + i * 2, "left",
                        150, 0);
            }
            pen.color = ReportCardSpec.INK;
        }
        pen.size = 7.5;
        if (card.showDates) {
            pen.text("CLOSING DATE:   " + emptyDash(card.closingDate), 34, 70);
            pen.text("OPENING DATE:   " + emptyDash(card.openingDate), 34, 76);
        }
        if (card.catNote != null && !card.catNote.trim().isEmpty()) {
            pen.style = "italic"; pen.size = 7;
            pen.text(card.catNote, 34, 82);
        }

        if (card.showChart) drawChart(pen, card, 188, 63, 96, 23);
        drawPathway(pen, card);

        double tableY = ReportCardSpec.TABLE_Y;
        double tableWidth = ReportCardSpec.TABLE_WIDTH;
        List<String> examNames = new ArrayList<String>();
        for (ReportCalculator.Exam exam : exams) examNames.add(exam.name);
        ReportCardSpec.Columns columns = ReportCardSpec.columns(examNames,
                card.showSubjectRank, card.showSubjectTeacherInitials);
        double[] widths = columns.widths;
        String[] headers = columns.headers;
        double[] starts = new double[widths.length + 1];
        starts[0] = 8;
        for (int i = 0; i < widths.length; i++) {
            starts[i + 1] = starts[i] + widths[i];
        }
        // metric kind per column: marks|totalMarks|points|levels|positions
        String[] kinds = new String[headers.length];
        for (int i = 0; i < headers.length; i++) {
            if (i >= 1 && i <= exams.size()) kinds[i] = "marks";
            else if ("AVG".equals(headers[i])) kinds[i] = "totalMarks";
            else if ("POINTS".equals(headers[i])) kinds[i] = "points";
            else if ("LEVEL".equals(headers[i])) kinds[i] = "levels";
            else if ("POS".equals(headers[i])) kinds[i] = "positions";
        }
        pen.fill = card.termColor;
        pen.rect(8, tableY, tableWidth, 6, true, false);
        for (int i = 0; i < headers.length; i++) {
            if (kinds[i] == null) continue;
            pen.fill = metricColor(card, kinds[i]);
            pen.rect(starts[i], tableY, widths[i], 6, true, false);
        }
        pen.color = ReportCardSpec.PAPER;
        pen.font = "helvetica"; pen.style = "bold";
        pen.size = exams.size() > 8 ? 4.8 : exams.size() > 4 ? 5.6 : 6.5;
        for (int i = 0; i < headers.length; i++) {
            double maxWidth = widths[i] - 2.2;
            String text = headers[i].length() > 24
                    ? headers[i].substring(0, 24) : headers[i];
            while (text.length() > 3 && pen.width(text) > maxWidth) {
                text = text.substring(0, text.length() - 1);
            }
            pen.text(text, starts[i] + 1.2, tableY + 4.1);
        }

        // One-page fit: rows shrink when >9 subjects (or many
        // exams) would push the footer off the sheet; unchanged
        // online geometry when it already fits.
        String footnote = footnoteText(card);
        ReportCardSpec.TableFit fit = ReportCardSpec.tableFit(
                row.subjects.size(), exams.size(), !footnote.isEmpty());
        double rowHeight = fit.rowHeight;
        double rowFont = fit.rowFontSize;
        double rowBaseline = rowHeight * (4.2 / 6.3);
        double fs = fit.footerScale;

        pen.style = "normal";
        pen.color = ReportCardSpec.INK;
        for (int index = 0; index < row.subjects.size(); index++) {
            double y = tableY + 6 + index * rowHeight;
            if (index % 2 == 0) {
                pen.fill = ReportCardSpec.ROW_ALT;
                pen.rect(8, y, tableWidth, rowHeight, true, false);
            }
            ReportCalculator.SubjectResult cell = row.subjects.get(index);
            String initials = card.showSubjectTeacherInitials
                    && index < card.subjectInitials.size()
                    ? nullToEmpty(card.subjectInitials.get(index)) : "";
            List<String> values = new ArrayList<String>();
            values.add(cell.subject.name);
            for (int e = 0; e < exams.size(); e++) {
                Double score = cell.scores.get(e);
                if (score == null) {
                    values.add("");
                } else {
                    ReportCalculator.Band band =
                            ReportCalculator.bandFor(score, card.bands);
                    values.add(formatReportMark(score,
                            band == null ? null : band.code,
                            band == null ? null : band.points,
                            card.showMarkLevels, card.showMarkPoints));
                }
            }
            values.add(cell.average == null ? "" : fmt(cell.average));
            values.add(cell.points == null ? "" : String.valueOf(cell.points));
            values.add(cell.level == null ? "" : cell.level);
            if (card.showSubjectRank) {
                values.add(cell.subjectPosition == null ? ""
                        : cell.subjectPosition + "/" + cell.subjectOutOf);
            }
            values.add(remarkBody(card, cell));
            if (card.showSubjectTeacherInitials) values.add(initials);

            for (int i = 0; i < values.size(); i++) {
                pen.font = "helvetica"; pen.style = "normal"; pen.size = rowFont;
                if (kinds[i] != null) {
                    pen.fill = ReportCardSpec.blendToWhite(
                            metricColor(card, kinds[i]), 0.91);
                    pen.rect(starts[i], y, widths[i], rowHeight, true, false);
                }
                int color = "LEVEL".equals(headers[i])
                        && !values.get(i).isEmpty()
                        ? levelColorFor(card, values.get(i))
                        : kinds[i] != null ? metricColor(card, kinds[i])
                        : ReportCardSpec.INK;
                pen.color = color;
                if ("marks".equals(kinds[i])) {
                    drawMarkSegments(pen, card, values.get(i), starts[i],
                            y + rowBaseline, widths[i] - 1.2, rowFont);
                    continue;
                }
                if ("REMARKS".equals(headers[i]) && !initials.isEmpty()
                        && !card.showSubjectTeacherInitials) {
                    pen.style = "bold";
                    String sig = initials.length() > 18
                            ? initials.substring(0, 18) : initials;
                    double sigWidth = pen.width(sig);
                    pen.text(sig, starts[i] + widths[i] - 1.2, y + rowBaseline,
                            "right");
                    pen.style = "normal";
                    double room = Math.max(8,
                            widths[i] - 2.4 - sigWidth - 1.4);
                    drawFitted(pen, values.get(i), starts[i] + 1.2, y + rowBaseline,
                            room, rowFont, 2.6, "normal");
                    continue;
                }
                pen.style = "normal";
                double maxWidth = widths[i] - 2.2;
                if ("REMARKS".equals(headers[i])) {
                    drawFitted(pen, values.get(i), starts[i] + 1.2, y + rowBaseline,
                            maxWidth, rowFont, 2.6, "normal");
                } else if (i == 0) {
                    // Long subject names shrink to the column
                    // instead of truncating to a first wrapped line.
                    drawFitted(pen, values.get(i), starts[i] + 1.2,
                            y + rowBaseline, maxWidth, rowFont, 2.6,
                            "normal");
                } else {
                    List<String> lines = splitText(values.get(i), pen.font,
                            pen.style, pen.size, maxWidth);
                    pen.text(lines.isEmpty() ? "" : lines.get(0),
                            starts[i] + 1.2, y + rowBaseline);
                }
            }
        }

        double extraHeight = footnote.isEmpty() ? 0 : 5;
        if (!footnote.isEmpty()) {
            pen.color = ReportCardSpec.INK;
            // Fitted on one line so attendance/conduct/generated
            // text is never truncated to a first wrapped line.
            // Minimum 5pt: pending/attendance disclosure must stay
            // legible even when spotlight+previous+attendance stack.
            drawFitted(pen, footnote, 8,
                    tableY + 6 + row.subjects.size() * rowHeight + 3.2,
                    tableWidth, 6.5, 5.0, "italic");
        }
        double foot = tableY + 6 + row.subjects.size() * rowHeight
                + 2 + extraHeight;
        pen.stroke = ReportCardSpec.FOOT_RULE;
        pen.line(8, foot, 289, foot);
        drawStampArea(pen, foot, fs);

        pen.color = ReportCardSpec.INK;
        double ff = Math.sqrt(fs); // footer font factor
        // Teacher/head custom notes preferred over band remarks.
        String headRemark = firstNonEmpty(row.headTeacherNote,
                row.headRemark);
        String classRemark = firstNonEmpty(row.classTeacherNote,
                row.classRemark);
        pen.size = 6.4 * ff;
        double line = foot + 4 * fs;
        if (card.showPositions) {
            for (int e = 0; e < exams.size(); e++) {
                Integer streamPos = e < row.streamExamPositions.size()
                        ? row.streamExamPositions.get(e) : null;
                if (row.streamExamOutOf > 0 || streamPos != null) {
                    drawEmphasized(pen, dash(streamPos) + " out of "
                            + row.streamExamOutOf + " " + card.streamName
                            + " " + exams.get(e).name, 8, line, 7.2 * ff,
                            card.colorCatPositions, card.colorCatPositions,
                            card.underlineCatPositions,
                            card.catPositionLineStyle,
                            card.colorCatPositions, false);
                }
                line += 3.4 * fs;
                Integer genderPos = e < row.genderExamPositions.size()
                        ? row.genderExamPositions.get(e) : null;
                if (row.genderExamOutOf > 0 || genderPos != null) {
                    drawEmphasized(pen, dash(genderPos) + " out of "
                            + row.genderExamOutOf + " "
                            + genderWord(row.learner.gender) + " "
                            + exams.get(e).name, 8, line, 7.2 * ff,
                            card.colorCatPositions, card.colorCatPositions,
                            card.underlineCatPositions,
                            card.catPositionLineStyle,
                            card.colorCatPositions, false);
                }
                line += 3.4 * fs;
            }
        }

        pen.font = "helvetica"; pen.style = "bold"; pen.size = 7 * ff;
        for (int e = 0; e < exams.size(); e++) {
            Integer position = e < row.examPositions.size()
                    ? row.examPositions.get(e) : null;
            int outOf = row.examOutOf > 0 ? row.examOutOf : row.gradeOutOf;
            // Online totals[exam] is 0 (not blank) with no recorded marks.
            double total = row.examTotals.get(e) == null
                    ? 0 : row.examTotals.get(e);
            drawEmphasized(pen, exams.get(e).name + " TOTAL: "
                    + jsNumber(total) + "   POSITION: " + dash(position)
                    + " / " + outOf, 78, foot + (5 + e * 4) * fs, 7.2 * ff,
                    card.colorTotalMarks, card.colorCatPositions,
                    card.underlineCatPositions, card.catPositionLineStyle,
                    card.colorCatPositions, true);
        }
        double summaryY = foot + (5 + exams.size() * 4) * fs;
        drawEmphasized(pen, "AVERAGE TOTAL: "
                + (row.recordedSubjectCount == 0 ? "—" : fmt(row.avgTotal))
                + "   MEAN: " + fmt(row.avgMean), 78, summaryY, 7.5 * ff,
                card.colorTotalMarks, card.colorTotalMarks, true, "solid",
                null, false);
        String pointsLabel = "OVERALL POSITION: " + dash(row.gradePosition)
                + " / " + row.gradeOutOf + "   TOTAL POINTS: ";
        pen.font = "helvetica"; pen.style = "bold"; pen.size = 7.5 * ff;
        drawEmphasized(pen, pointsLabel, 78, summaryY + 5 * fs, 7.5 * ff,
                card.colorPositions, card.colorPositions, true, "solid",
                null, false);
        pen.color = card.colorPoints;
        String pointsValue = row.totalPoints == null ? "—"
                : String.valueOf(row.totalPoints);
        double pointsX = 78 + pen.width(pointsLabel);
        pen.text(pointsValue, pointsX, summaryY + 5 * fs);
        underlineNumeric(pen, pointsValue, pointsX, summaryY + 5 * fs, true,
                "solid", null, false);

        pen.color = ReportCardSpec.INK;
        pen.style = "bold"; pen.size = 7 * ff;
        pen.text("HEADTEACHER /", 78, summaryY + 11 * fs);
        pen.text("DEPUTY HEADTEACHER", 78, summaryY + 15 * fs);
        pen.style = "italic"; pen.size = 7.5 * ff;
        drawFitted(pen, headRemark, 120, summaryY + 13 * fs, 40,
                7.5 * ff, 2.6, "italic");
        pen.style = "bold"; pen.size = 7 * ff;
        pen.color = ReportCardSpec.INK;
        pen.text("CLASS TEACHER'S NAME", 78, summaryY + 21 * fs);
        pen.style = "normal";
        drawFitted(pen, card.classTeacherLabel.isEmpty() ? "—"
                : card.classTeacherLabel, 120, summaryY + 21 * fs, 40,
                7 * ff, 2.6, "normal");
        pen.style = "bold";
        pen.color = ReportCardSpec.INK;
        pen.text("REMARKS", 78, summaryY + 26 * fs);
        pen.style = "italic";
        drawFitted(pen, classRemark, 120, summaryY + 26 * fs, 40,
                7 * ff, 2.6, "italic");
        if (card.showTeacherInitials) {
            pen.style = "bold";
            pen.color = ReportCardSpec.INK;
            pen.text("TEACHER INITIALS", 78, summaryY + 31 * fs);
            pen.style = "normal";
            pen.text(card.classTeacherInitials.isEmpty() ? "Not recorded"
                    : card.classTeacherInitials, 120, summaryY + 31 * fs);
        }
        pen.style = "normal";
        pen.color = ReportCardSpec.INK;
        // Requirements / greeting / home note (term + profile),
        // fitted above the parent signature line.
        pen.font = "helvetica"; pen.style = "normal"; pen.size = 6.5;
        pen.color = ReportCardSpec.INK;
        double noteY = 188;
        if (card.requirements != null
                && !card.requirements.trim().isEmpty()) {
            drawFitted(pen, card.requirements.trim(), 8, noteY, 210,
                    6.5, 3.2, "normal");
            noteY += 4;
        }
        if (card.greeting != null && !card.greeting.trim().isEmpty()) {
            drawFitted(pen, card.greeting.trim(), 8, noteY, 210,
                    6.5, 3.2, "normal");
            noteY += 4;
        }
        if (card.homeNote != null && !card.homeNote.trim().isEmpty()) {
            drawFitted(pen, card.homeNote.trim(), 8, noteY, 210,
                    6.5, 3.2, "italic");
        }
        pen.text("PARENT'S SIGN  ______________________________", 8, 200);

        pen.stroke = navy;
        pen.rect(226, foot + 4 * fs, 62, 27 * fs, false, true);
        String[][] summary = {
            {"POSITION", dash(row.gradePosition)},
            {"TOTAL POINTS", row.totalPoints == null ? "—"
                    : String.valueOf(row.totalPoints)},
            {"LEVEL", row.overallLevel == null ? "—" : row.overallLevel},
            {"REMARKS", headRemark.isEmpty() ? "—" : headRemark},
        };
        for (int i = 0; i < summary.length; i++) {
            double y = foot + (8 + i * 6) * fs;
            String label = summary[i][0];
            String value = summary[i][1];
            int metricColor = "POSITION".equals(label) ? card.colorPositions
                    : "TOTAL POINTS".equals(label) ? card.colorPoints
                    : "LEVEL".equals(label)
                        ? levelColorFor(card, value)
                        : ReportCardSpec.INK;
            pen.font = "helvetica"; pen.style = "bold";
            pen.size = ("POSITION".equals(label)
                    || "TOTAL POINTS".equals(label) ? 7.5 : 7) * ff;
            pen.color = ReportCardSpec.INK;
            pen.text(label, 229, y);
            if ("REMARKS".equals(label)) {
                pen.style = "normal";
                pen.color = ReportCardSpec.INK;
                drawFitted(pen, value, 248, y, 36, 7 * ff, 2.6, "normal");
            } else if ("LEVEL".equals(label)) {
                pen.style = "bold"; pen.size = 7 * ff;
                pen.color = metricColor;
                pen.text(value, 248, y, "left", 36, 0);
            } else {
                drawMetricNumber(pen, value, 248, y, 36,
                        ("POSITION".equals(label)
                                || "TOTAL POINTS".equals(label)
                                ? 7.5 : 7) * ff,
                        metricColor);
            }
        }
        return pen.ops;
    }

    static int levelColorFor(Card card, String code) {
        if (code != null && card.levelColors != null) {
            Integer override = card.levelColors.get(
                    code.trim().toUpperCase(Locale.US));
            if (override != null) return override.intValue();
        }
        return ReportCardSpec.levelColor(code, card.bandCodes);
    }

    private static int metricColor(Card card, String kind) {
        if ("marks".equals(kind)) return card.colorMarks;
        if ("totalMarks".equals(kind)) return card.colorTotalMarks;
        if ("points".equals(kind)) return card.colorPoints;
        if ("levels".equals(kind)) return card.colorLevels;
        return card.colorPositions;
    }

    /**
     * Attendance/conduct footnote in the online format:
     * "Attendance 18/20, Conduct Good". Attendance is a fraction,
     * never a percentage; each part appears only when recorded.
     */
    public static String attendanceFootnote(Integer daysPresent,
                                            Integer daysExpected,
                                            String conduct) {
        StringBuilder out = new StringBuilder();
        if (daysPresent != null && daysExpected != null) {
            out.append("Attendance ").append(daysPresent)
                    .append("/").append(daysExpected);
        }
        if (conduct != null && !conduct.trim().isEmpty()) {
            if (out.length() > 0) out.append(", ");
            out.append("Conduct ").append(conduct.trim());
        }
        return out.toString();
    }

    /** Website reportFootnote attendance part, incl. comment. */
    public static String attendanceFootnote(Integer daysPresent,
                                            Integer daysExpected,
                                            String conduct, String comment) {
        boolean hasContent = daysPresent != null || daysExpected != null
                || (conduct != null && !conduct.trim().isEmpty())
                || (comment != null && !comment.trim().isEmpty());
        if (!hasContent) return "";
        StringBuilder out = new StringBuilder("Attendance ")
                .append(daysPresent == null ? "—" : daysPresent)
                .append("/")
                .append(daysExpected == null ? "—" : daysExpected);
        if (conduct != null && !conduct.trim().isEmpty()) {
            out.append(", Conduct ").append(conduct.trim());
        }
        if (comment != null && !comment.trim().isEmpty()) {
            out.append(", ").append(comment.trim());
        }
        return out.toString();
    }

    /** Website spotlightLine over subject averages. */
    public static String spotlightLine(
            List<ReportCalculator.SubjectResult> subjects) {
        String bestName = null, weakName = null;
        double best = 0, weak = 0;
        for (ReportCalculator.SubjectResult cell : subjects) {
            if (cell.average == null) continue;
            String name = cell.subject.name == null
                    ? "Subject" : cell.subject.name;
            if (bestName == null || cell.average > best
                    || (cell.average == best
                            && name.compareTo(bestName) < 0)) {
                best = cell.average; bestName = name;
            }
            if (weakName == null || cell.average < weak
                    || (cell.average == weak
                            && name.compareTo(weakName) < 0)) {
                weak = cell.average; weakName = name;
            }
        }
        if (bestName == null) return "";
        if (bestName.equals(weakName)) {
            return "Best subject: " + bestName + " ("
                    + Math.round(best) + ")";
        }
        return "Best subject: " + bestName + " (" + Math.round(best)
                + ") · Needs attention: " + weakName + " ("
                + Math.round(weak) + ")";
    }

    /**
     * Initials for a teacher label/name: "Jane Mary Doe" -> "JMD",
     * honorifics stripped, an already-short initials label ("J.D.",
     * "JD") kept as recorded. Empty when nothing usable.
     */
    public static String initialsFromName(String label) {
        if (label == null) return "";
        String value = label.trim();
        if (value.isEmpty()) return "";
        if (value.length() <= 5
                && value.matches("[A-Za-z](\\.?[A-Za-z]){0,3}\\.?")) {
            return value.toUpperCase(Locale.US);
        }
        StringBuilder out = new StringBuilder();
        for (String part : value.split("\\s+")) {
            String word = part.replaceAll("^[^A-Za-z]+|[^A-Za-z]+$", "");
            if (word.isEmpty()) continue;
            String lower = word.toLowerCase(Locale.US);
            if (lower.equals("mr") || lower.equals("mrs")
                    || lower.equals("miss") || lower.equals("ms")
                    || lower.equals("dr") || lower.equals("tr")
                    || lower.equals("teacher")) {
                continue;
            }
            if (out.length() < 4) {
                out.append(Character.toUpperCase(word.charAt(0)));
            }
        }
        return out.toString();
    }

    /** Footnote line actually drawn: card footnote + generated-at. */
    static String footnoteText(Card card) {
        String base = card.footnote == null ? "" : card.footnote.trim();
        String generated = card.generatedAtLabel == null
                ? "" : card.generatedAtLabel.trim();
        if (generated.isEmpty()) return base;
        String label = "Generated " + generated;
        return base.isEmpty() ? label : base + " · " + label;
    }

    private static String firstNonEmpty(String preferred, String fallback) {
        return preferred != null && !preferred.trim().isEmpty()
                ? preferred.trim() : nullToEmpty(fallback);
    }

    private static String remarkBody(Card card,
                                     ReportCalculator.SubjectResult cell) {
        if (card.showCustomRemarks && cell.customRemark != null
                && !cell.customRemark.trim().isEmpty()) {
            return cell.customRemark.trim();
        }
        if (card.showRemarks) {
            return cell.autoRemark == null ? "" : cell.autoRemark;
        }
        return "";
    }

    private static String genderWord(String gender) {
        return "FEMALE".equals(gender) ? "GIRLS" : "BOYS";
    }

    private static String dash(Integer value) {
        return value == null ? "—" : String.valueOf(value);
    }

    private static String emptyDash(String value) {
        return value == null || value.isEmpty() ? "—" : value;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
