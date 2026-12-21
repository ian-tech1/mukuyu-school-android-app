package com.mukuyujuniorschool.portal.reports;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/**
 * Mirror of the online report-card single source of truth:
 * mukuyujs {@code src/lib/school/report-card-pdf-layout.ts}
 * (REPORT_CARD_SPEC + reportCardColumns) and the colour defaults in
 * {@code report-card-presentation.ts}. All geometry is millimetres on
 * A4 landscape, exactly as jsPDF draws it online; the offline writer
 * scales mm to PDF points. Change values here and there together.
 *
 * Pure Java (no Android imports) so the layout is JVM-unit-testable
 * and the evidence harness can render the same draw ops to a PDF.
 */
public final class ReportCardSpec {
    private ReportCardSpec() { }

    public static final double PAGE_WIDTH_MM = 297;
    public static final double PAGE_HEIGHT_MM = 210;
    public static final double CENTER_X = 148.5;

    // Colours as 0xRRGGBB (online [r,g,b] triples / hex defaults).
    public static final int PAPER = 0xFFFCF7;
    public static final int INK = 0x141414;
    public static final int NAVY = 0x0E2A4A;
    public static final int INFO = 0x1D4E89;
    public static final int BRASS = 0x9A7430;
    public static final int ROW_ALT = 0xF4F7FC;
    public static final int FOOT_RULE = 0xB4B4B4;
    /** Default metric colours (report-card-presentation.ts). */
    public static final int COLOR_MARKS = 0x1D4ED8;
    public static final int COLOR_TOTAL_MARKS = 0x0E7490;
    public static final int COLOR_POINTS = 0x7E22CE;
    public static final int COLOR_LEVELS = 0xB45309;
    public static final int COLOR_POSITIONS = 0x0E2A4A;

    /** Per-level palette; index = position of the code in the sorted
     *  set of band codes (defaultReportLevelColors online). */
    static final int[] LEVEL_PALETTE = {
        0xBE123C, 0x1D4ED8, 0x047857, 0x7E22CE, 0xC2410C,
        0x0369A1, 0x4D7C0F, 0xA21CAF, 0xB45309, 0x0F766E,
        0x4338CA, 0xBE185D, 0x15803D, 0x6D28D9, 0x9A3412,
        0x0E7490, 0x4F46E5, 0x166534, 0xC026D3, 0xA16207,
    };

    public static final double TABLE_X = 8;
    public static final double TABLE_Y = 88;
    public static final double TABLE_WIDTH = 281;
    public static final double TABLE_HEADER_HEIGHT = 6;
    public static final double TABLE_ROW_HEIGHT = 6.3;
    public static final double TEACHER_INITIALS_WIDTH = 26;

    /** Column widths + headers, mirroring reportCardColumns online. */
    public static final class Columns {
        public final double[] widths;
        public final String[] headers;
        Columns(double[] widths, String[] headers) {
            this.widths = widths;
            this.headers = headers;
        }
    }

    public static Columns columns(List<String> examNames, boolean showRank,
                                  boolean showInitials) {
        double subject = showRank ? 52 : 58;
        double avg = 14, points = 14, level = 15;
        double pos = showRank ? 12 : 0;
        double initials = showInitials ? TEACHER_INITIALS_WIDTH : 0;
        double fixed = subject + avg + points + level + pos + initials;
        double catWidth = Math.min(30, Math.max(4,
                (TABLE_WIDTH - fixed - 14) / Math.max(1, examNames.size())));
        double remarks = Math.max(14,
                TABLE_WIDTH - fixed - catWidth * examNames.size());
        // Cap the total at the table width: with many exams the
        // 4mm exam floor + 14mm remarks floor would push the table
        // past 281mm (off the sheet). Shrink the exam columns and
        // remarks proportionally so the sum is exactly TABLE_WIDTH;
        // ordinary exam counts are untouched (online geometry).
        double flexible = catWidth * examNames.size() + remarks;
        double available = TABLE_WIDTH - fixed;
        if (flexible > available && flexible > 0 && available > 0) {
            double scale = available / flexible;
            catWidth *= scale;
            remarks *= scale;
        }
        List<Double> widths = new ArrayList<Double>();
        List<String> headers = new ArrayList<String>();
        widths.add(subject); headers.add("SUBJECT");
        for (String name : examNames) { widths.add(catWidth); headers.add(name); }
        widths.add(avg); headers.add("AVG");
        widths.add(points); headers.add("POINTS");
        widths.add(level); headers.add("LEVEL");
        if (showRank) { widths.add(pos); headers.add("POS"); }
        widths.add(remarks); headers.add("REMARKS");
        if (showInitials) { widths.add(initials); headers.add("TEACHER INITIALS"); }
        double[] w = new double[widths.size()];
        for (int i = 0; i < w.length; i++) w[i] = widths.get(i);
        return new Columns(w, headers.toArray(new String[0]));
    }

    /**
     * One-page fit for the subject table + footer. The online sheet
     * uses 6.3mm rows, which fits up to ~9 subjects; beyond that
     * (or with many exams, whose totals/position lines lengthen the
     * footer) the footer, stamp box, summary box and parent-sign
     * line would run off the A4 page. Row height (and its font)
     * shrink first; only when rows would go below ~4mm does the
     * footer spacing itself compress. When the online geometry
     * already fits, this returns it unchanged, so ordinary cards
     * stay op-for-op identical to the online sheet.
     */
    public static final class TableFit {
        public final double rowHeight;
        public final double rowFontSize;
        /** 1 = online footer spacing; <1 compresses footer offsets. */
        public final double footerScale;
        TableFit(double rowHeight, double footerScale) {
            this.rowHeight = rowHeight;
            this.rowFontSize = Math.max(4.0,
                    6.5 * rowHeight / TABLE_ROW_HEIGHT);
            this.footerScale = footerScale;
        }
    }

    /** Lowest footer baseline/box bottom allowed (parent sign: 200). */
    static final double FOOTER_BOTTOM_MM = 198;

    public static TableFit tableFit(int subjectCount, int examCount,
                                    boolean hasFootnote) {
        int subjects = Math.max(1, subjectCount);
        int exams = Math.max(0, examCount);
        double extra = hasFootnote ? 5 : 0;
        // Footer depth below the foot rule at scale 1: stamp box
        // (3+31), summary box (4+27), teacher-initials line
        // (5 + exams*4 + 31), left position lines (4 + (2*exams-1)*3.4).
        double footerDepth = Math.max(34, Math.max(31,
                Math.max(36 + exams * 4,
                        exams == 0 ? 0 : 4 + (2 * exams - 1) * 3.4)));
        double[] scales = {1.0, 0.9, 0.8, 0.7, 0.62};
        for (double scale : scales) {
            double room = FOOTER_BOTTOM_MM - TABLE_Y
                    - TABLE_HEADER_HEIGHT - 2 - extra
                    - footerDepth * scale;
            double rowHeight = Math.min(TABLE_ROW_HEIGHT, room / subjects);
            if (rowHeight >= 4.0 || scale == scales[scales.length - 1]) {
                return new TableFit(Math.max(3.4, rowHeight), scale);
            }
        }
        return new TableFit(TABLE_ROW_HEIGHT, 1.0);
    }

    /** Default colour for a level code given all band codes on the card
     *  (saved profile overrides are not synced to the device yet). */
    public static int levelColor(String code, List<String> bandCodes) {
        if (code == null) return COLOR_LEVELS;
        TreeSet<String> sorted = new TreeSet<String>();
        if (bandCodes != null) {
            for (String c : bandCodes) {
                if (c != null && c.trim().matches("[A-Za-z0-9_-]{1,12}")) {
                    sorted.add(c.trim().toUpperCase(java.util.Locale.US));
                }
            }
        }
        String normalized = code.trim().toUpperCase(java.util.Locale.US);
        sorted.add(normalized);
        int index = new ArrayList<String>(sorted).indexOf(normalized);
        if (index < 0) return COLOR_LEVELS;
        return LEVEL_PALETTE[index % LEVEL_PALETTE.length];
    }

    /** blendToWhite online: channel + (255-channel)*ratio, rounded. */
    public static int blendToWhite(int rgb, double whiteRatio) {
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        r = (int) Math.round(r + (255 - r) * whiteRatio);
        g = (int) Math.round(g + (255 - g) * whiteRatio);
        b = (int) Math.round(b + (255 - b) * whiteRatio);
        return (r << 16) | (g << 8) | b;
    }

    /** Parse #rrggbb like hexRgb online; fallback when invalid. */
    public static int hexRgb(String hex, int fallback) {
        if (hex == null) return fallback;
        String value = hex.replaceFirst("^#", "");
        if (!value.matches("[0-9a-fA-F]{6}")) return fallback;
        return Integer.parseInt(value, 16);
    }

    static List<String> sortedCodes(List<String> codes) {
        TreeSet<String> sorted = new TreeSet<String>();
        if (codes != null) sorted.addAll(codes);
        return Collections.unmodifiableList(new ArrayList<String>(sorted));
    }
}
