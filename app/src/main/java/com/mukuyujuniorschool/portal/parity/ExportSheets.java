package com.mukuyujuniorschool.portal.parity;

import com.mukuyujuniorschool.portal.reports.MarkListFileWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Offline Analysis / Timetable export sheets, built from the same
 * matrices the screens preview and written by
 * {@link MarkListFileWriter} (paginated A4 PDF, real .xlsx). The
 * portal format ids map to real files on device: every *-pdf
 * format downloads a PDF, merit-excel a real Excel workbook, and
 * merit-csv keeps its existing CSV path.
 */
public final class ExportSheets {
    private ExportSheets() { }

    public static final String MIME_PDF = "application/pdf";
    public static final String MIME_XLSX =
            "application/vnd.openxmlformats-officedocument"
                    + ".spreadsheetml.sheet";
    public static final String MIME_CSV = "text/csv";

    /** File extension for a portal Analysis format id, or null. */
    public static String extensionFor(String format) {
        if (format == null) return null;
        if (format.endsWith("-pdf")) return "pdf";
        if ("merit-excel".equals(format)) return "xlsx";
        if ("merit-csv".equals(format)) return "csv";
        return null;
    }

    public static String mimeFor(String format) {
        String extension = extensionFor(format);
        if ("pdf".equals(extension)) return MIME_PDF;
        if ("xlsx".equals(extension)) return MIME_XLSX;
        if ("csv".equals(extension)) return MIME_CSV;
        return null;
    }

    /** True when this format downloads a generated file on device. */
    public static boolean downloadsOnDevice(String format) {
        String extension = extensionFor(format);
        return "pdf".equals(extension) || "xlsx".equals(extension);
    }

    public static MarkListFileWriter.Sheet sheet(String schoolName,
                                                 String title,
                                                 String subtitle,
                                                 String sheetName,
                                                 boolean landscape,
                                                 List<String> headers,
                                                 List<String[]> rows,
                                                 List<String> footerLines) {
        MarkListFileWriter.Sheet sheet = new MarkListFileWriter.Sheet();
        if (schoolName != null && !schoolName.trim().isEmpty()) {
            sheet.schoolName = schoolName.trim();
        }
        sheet.title = title == null ? "" : title;
        sheet.subtitle = subtitle == null ? "" : subtitle;
        sheet.sheetName = sheetName == null || sheetName.trim().isEmpty()
                ? "Sheet" : sheetName.trim();
        sheet.landscape = landscape;
        sheet.headers = headers == null ? new String[0]
                : headers.toArray(new String[headers.size()]);
        sheet.rows = rows == null ? new ArrayList<String[]>() : rows;
        sheet.footerLines = footerLines == null
                ? new ArrayList<String>() : footerLines;
        return sheet;
    }

    /**
     * Analytics footer lines for the Analysis download (the portal
     * "include analytics" option): KPI tiles, then subject and
     * stream means in short lines that fit the page width. Missing
     * means stay "no marks", never zero.
     */
    public static List<String> analyticsLines(
            List<String> kpiLines,
            List<ParityAnalytics.GroupMean> subjectMeans,
            List<ParityAnalytics.GroupMean> streamMeans) {
        List<String> lines = new ArrayList<String>();
        lines.add("Advanced analytics");
        if (kpiLines != null) {
            for (String line : kpiLines) {
                if (line != null && !line.trim().isEmpty()) {
                    lines.add(line.trim());
                }
            }
        }
        appendMeans(lines, "Subject means", subjectMeans);
        appendMeans(lines, "Stream means", streamMeans);
        return lines;
    }

    private static void appendMeans(
            List<String> lines, String heading,
            List<ParityAnalytics.GroupMean> means) {
        if (means == null || means.isEmpty()) return;
        lines.add(heading + ":");
        StringBuilder chunk = new StringBuilder();
        int inChunk = 0;
        for (ParityAnalytics.GroupMean mean : means) {
            if (inChunk == 3) {
                lines.add(chunk.toString());
                chunk.setLength(0);
                inChunk = 0;
            }
            if (inChunk > 0) chunk.append("   ");
            chunk.append(mean.label == null ? "" : mean.label)
                    .append(' ')
                    .append(mean.mean == null ? "no marks"
                            : String.format(Locale.US, "%.1f", mean.mean));
            inChunk++;
        }
        if (inChunk > 0) lines.add(chunk.toString());
    }

    /** File-name slug, as the existing Analysis CSV download uses. */
    public static String slug(String value) {
        if (value == null) return "";
        return value.toLowerCase(Locale.US)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }
}
