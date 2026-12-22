package com.mukuyujuniorschool.portal.reports;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Offline mark-list / students-progress downloads, matching the
 * portal buttons ("Download PDF mark list", "Download Excel
 * workbook (.xlsx)", progress CSV/PDF). Data is a plain string
 * matrix built by the caller from Room; blank cells stay blank
 * (missing is never written as zero). The PDF is paginated A4 in
 * the chosen orientation; the .xlsx is a real Office Open XML
 * workbook with inline-string cells, written with java.util.zip
 * only (minSdk 23 safe, no new dependency).
 */
public final class MarkListFileWriter {
    private MarkListFileWriter() { }

    /** Title block + header row + body rows for one download. */
    public static final class Sheet {
        public String schoolName = "Mukuyu Junior School";
        public String title = "";
        public String subtitle = "";
        public String[] headers = new String[0];
        public List<String[]> rows;
        /** Extra blank ruled rows appended after the roster (portal). */
        public int blankRows;
        public boolean landscape = true;
        /** Workbook sheet name (.xlsx); PDF/CSV ignore it. */
        public String sheetName = "Mark list";
        /**
         * Summary lines after the table (Analysis analytics,
         * timetable validation): drawn under the PDF table,
         * appended as rows in .xlsx/CSV. Never invented here.
         */
        public List<String> footerLines;
    }

    // ---------------------------------------------------------------- PDF

    public static File writePdf(Context context, Sheet sheet, String fileName)
            throws IOException {
        File file = ReportFileActions.reportFile(context, fileName);
        OutputStream out = new FileOutputStream(file);
        try {
            writePdf(sheet, out);
        } finally {
            out.close();
        }
        return file;
    }

    static void writePdf(Sheet sheet, OutputStream out) throws IOException {
        int pageWidth = sheet.landscape ? 842 : 595;   // A4 pt
        int pageHeight = sheet.landscape ? 595 : 842;
        int margin = 36;
        int columns = Math.max(1, sheet.headers.length);
        float[] widths = columnWidths(sheet, pageWidth - margin * 2);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        PdfDocument document = new PdfDocument();
        try {
            int rowIndex = 0;
            int totalRows = (sheet.rows == null ? 0 : sheet.rows.size())
                    + Math.max(0, sheet.blankRows);
            int footerIndex = 0;
            int footerTotal = sheet.footerLines == null ? 0
                    : sheet.footerLines.size();
            int pageNumber = 0;
            while (rowIndex < totalRows || footerIndex < footerTotal
                    || pageNumber == 0) {
                pageNumber++;
                PdfDocument.Page page = document.startPage(
                        new PdfDocument.PageInfo.Builder(
                                pageWidth, pageHeight, pageNumber).create());
                Canvas canvas = page.getCanvas();
                float y = margin;
                paint.setColor(0xFF0E2A4A);
                paint.setTextSize(16);
                paint.setFakeBoldText(true);
                canvas.drawText(text(sheet.schoolName), margin, y, paint);
                y += 20;
                paint.setTextSize(12);
                canvas.drawText(text(sheet.title), margin, y, paint);
                y += 15;
                paint.setFakeBoldText(false);
                paint.setTextSize(9);
                paint.setColor(0xFF6B6258);
                if (!text(sheet.subtitle).isEmpty()) {
                    canvas.drawText(sheet.subtitle, margin, y, paint);
                    y += 13;
                }
                // Header row on paper tint, as in the portal table.
                float headerTop = y;
                paint.setColor(0xFFF4F0E6);
                canvas.drawRect(margin, headerTop,
                        pageWidth - margin, headerTop + 20, paint);
                paint.setColor(0xFF0E2A4A);
                paint.setFakeBoldText(true);
                paint.setTextSize(8);
                float x = margin;
                for (int i = 0; i < columns; i++) {
                    drawCell(canvas, paint, cell(sheet.headers, i), x,
                            headerTop + 14, widths[i]);
                    x += widths[i];
                }
                paint.setFakeBoldText(false);
                y = headerTop + 20;
                paint.setColor(0xFF1C1915);
                paint.setTextSize(9);
                while (rowIndex < totalRows) {
                    String[] row = sheet.rows != null
                            && rowIndex < sheet.rows.size()
                            ? sheet.rows.get(rowIndex) : null;
                    // Multi-line cells (timetable grid) grow the row;
                    // single-line rows keep the original 18pt pitch.
                    int lines = 1;
                    if (row != null) {
                        for (int i = 0; i < columns; i++) {
                            lines = Math.max(lines,
                                    cell(row, i).split("\n", -1).length);
                        }
                    }
                    float rowHeight = Math.max(18, lines * 11 + 7);
                    if (y + rowHeight > pageHeight - margin
                            && y > headerTop + 20) {
                        break;
                    }
                    paint.setColor(0xFFE3DAC8);
                    canvas.drawLine(margin, y, pageWidth - margin, y, paint);
                    paint.setColor(0xFF1C1915);
                    x = margin;
                    for (int i = 0; i < columns; i++) {
                        String[] cellLines = (row == null ? ""
                                : cell(row, i)).split("\n", -1);
                        for (int line = 0; line < cellLines.length;
                                line++) {
                            drawCell(canvas, paint, cellLines[line], x,
                                    y + 13 + line * 11, widths[i]);
                        }
                        x += widths[i];
                    }
                    y += rowHeight;
                    rowIndex++;
                }
                paint.setColor(0xFFE3DAC8);
                canvas.drawLine(margin, y, pageWidth - margin, y, paint);
                // Footer summary lines under the finished table,
                // continuing on a fresh page when they do not fit.
                if (rowIndex >= totalRows && footerIndex < footerTotal) {
                    y += 22;
                    paint.setColor(0xFF1C1915);
                    paint.setTextSize(9);
                    while (footerIndex < footerTotal
                            && y + 14 <= pageHeight - margin) {
                        String line = text(sheet.footerLines
                                .get(footerIndex));
                        paint.setFakeBoldText(footerIndex == 0);
                        drawCell(canvas, paint, line, margin, y,
                                pageWidth - margin * 2);
                        paint.setFakeBoldText(false);
                        y += 14;
                        footerIndex++;
                    }
                }
                paint.setColor(0xFF6B6258);
                paint.setTextSize(8);
                canvas.drawText("Page " + pageNumber, margin,
                        pageHeight - margin + 16, paint);
                document.finishPage(page);
                if (totalRows == 0 && footerIndex >= footerTotal) break;
            }
            document.writeTo(out);
        } finally {
            document.close();
        }
    }

    /**
     * First columns (roll/admission/name) keep readable widths; the
     * remaining score columns share what is left, so a whole-subject
     * mark list still fits one page width in landscape.
     */
    private static float[] columnWidths(Sheet sheet, float available) {
        int columns = Math.max(1, sheet.headers.length);
        float[] widths = new float[columns];
        float fixed = 0;
        for (int i = 0; i < columns; i++) {
            String header = cell(sheet.headers, i).toLowerCase(
                    java.util.Locale.US);
            if (header.contains("name") || header.contains("student")
                    || header.contains("learner")) {
                // Wide tables (Analysis, timetable) trade name width
                // so subject/period cells are not truncated away.
                widths[i] = columns > 10 ? 104 : 150;
            } else if (header.contains("admission")) {
                widths[i] = columns > 10 ? 62 : 92;
            } else if (header.equals("roll") || header.equals("no.")) {
                widths[i] = 36;
            } else if (header.contains("gender")) {
                widths[i] = 52;
            } else if (header.contains("grade")) {
                widths[i] = 110;
            } else {
                widths[i] = 0; // flexible score column
            }
            fixed += widths[i];
        }
        int flexible = 0;
        for (float width : widths) if (width == 0) flexible++;
        float share = flexible == 0 ? 0
                : Math.max(34, (available - fixed) / flexible);
        float total = 0;
        for (int i = 0; i < columns; i++) {
            if (widths[i] == 0) widths[i] = share;
            total += widths[i];
        }
        if (total > available && total > 0) {
            float scale = available / total;
            for (int i = 0; i < columns; i++) widths[i] *= scale;
        }
        return widths;
    }

    private static void drawCell(Canvas canvas, Paint paint, String value,
                                 float x, float baseline, float width) {
        String shown = text(value);
        while (!shown.isEmpty()
                && paint.measureText(shown) > width - 6) {
            shown = shown.substring(0, shown.length() - 1);
        }
        canvas.drawText(shown, x + 3, baseline, paint);
    }

    // --------------------------------------------------------------- XLSX

    /** Real .xlsx bytes: one sheet, inline strings, portal title rows. */
    public static byte[] xlsxBytes(Sheet sheet) throws IOException {
        StringBuilder rowsXml = new StringBuilder();
        int rowNumber = 1;
        rowNumber = appendRow(rowsXml, rowNumber,
                new String[]{sheet.schoolName});
        rowNumber = appendRow(rowsXml, rowNumber,
                new String[]{sheet.title});
        if (!text(sheet.subtitle).isEmpty()) {
            rowNumber = appendRow(rowsXml, rowNumber,
                    new String[]{sheet.subtitle});
        }
        rowNumber = appendRow(rowsXml, rowNumber, new String[0]);
        rowNumber = appendRow(rowsXml, rowNumber, sheet.headers);
        if (sheet.rows != null) {
            for (String[] row : sheet.rows) {
                rowNumber = appendRow(rowsXml, rowNumber, row);
            }
        }
        for (int i = 0; i < Math.max(0, sheet.blankRows); i++) {
            rowNumber = appendRow(rowsXml, rowNumber,
                    new String[sheet.headers.length]);
        }
        if (sheet.footerLines != null && !sheet.footerLines.isEmpty()) {
            rowNumber = appendRow(rowsXml, rowNumber, new String[0]);
            for (String line : sheet.footerLines) {
                rowNumber = appendRow(rowsXml, rowNumber,
                        new String[]{line});
            }
        }
        String sheetXml = "<?xml version=\"1.0\" encoding=\"UTF-8\" "
                + "standalone=\"yes\"?>\n"
                + "<worksheet xmlns=\"http://schemas.openxmlformats.org/"
                + "spreadsheetml/2006/main\"><sheetData>"
                + rowsXml + "</sheetData></worksheet>";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        try {
            addEntry(zip, "[Content_Types].xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" "
                    + "standalone=\"yes\"?>\n<Types xmlns=\"http://schemas."
                    + "openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/"
                    + "vnd.openxmlformats-package.relationships+xml\"/>"
                    + "<Default Extension=\"xml\" ContentType=\"application/"
                    + "xml\"/><Override PartName=\"/xl/workbook.xml\" "
                    + "ContentType=\"application/vnd.openxmlformats-officedoc"
                    + "ument.spreadsheetml.sheet.main+xml\"/>"
                    + "<Override PartName=\"/xl/worksheets/sheet1.xml\" "
                    + "ContentType=\"application/vnd.openxmlformats-officedoc"
                    + "ument.spreadsheetml.worksheet+xml\"/></Types>");
            addEntry(zip, "_rels/.rels",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" "
                    + "standalone=\"yes\"?>\n<Relationships xmlns=\"http://"
                    + "schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas."
                    + "openxmlformats.org/officeDocument/2006/relationships/"
                    + "officeDocument\" Target=\"xl/workbook.xml\"/>"
                    + "</Relationships>");
            addEntry(zip, "xl/workbook.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" "
                    + "standalone=\"yes\"?>\n<workbook xmlns=\"http://schemas."
                    + "openxmlformats.org/spreadsheetml/2006/main\" "
                    + "xmlns:r=\"http://schemas.openxmlformats.org/"
                    + "officeDocument/2006/relationships\"><sheets>"
                    + "<sheet name=\"" + escapeXml(sheetName(sheet))
                    + "\" sheetId=\"1\" r:id=\"rId1\"/>"
                    + "</sheets></workbook>");
            addEntry(zip, "xl/_rels/workbook.xml.rels",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" "
                    + "standalone=\"yes\"?>\n<Relationships xmlns=\"http://"
                    + "schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas."
                    + "openxmlformats.org/officeDocument/2006/relationships/"
                    + "worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                    + "</Relationships>");
            addEntry(zip, "xl/worksheets/sheet1.xml", sheetXml);
        } finally {
            zip.close();
        }
        return bytes.toByteArray();
    }

    private static int appendRow(StringBuilder out, int rowNumber,
                                 String[] cells) {
        out.append("<row r=\"").append(rowNumber).append("\">");
        if (cells != null) {
            for (int i = 0; i < cells.length; i++) {
                String value = text(cells[i]);
                if (value.isEmpty()) continue;
                out.append("<c r=\"").append(columnName(i))
                        .append(rowNumber)
                        .append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                        .append(escapeXml(value))
                        .append("</t></is></c>");
            }
        }
        out.append("</row>");
        return rowNumber + 1;
    }

    private static String columnName(int index) {
        StringBuilder name = new StringBuilder();
        int value = index + 1;
        while (value > 0) {
            int remainder = (value - 1) % 26;
            name.insert(0, (char) ('A' + remainder));
            value = (value - 1) / 26;
        }
        return name.toString();
    }

    private static void addEntry(ZipOutputStream zip, String name,
                                 String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(Charset.forName("UTF-8")));
        zip.closeEntry();
    }

    private static String escapeXml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    // ---------------------------------------------------------------- CSV

    /** CSV with the portal spreadsheet formula-injection guard. */
    public static String csv(Sheet sheet) {
        StringBuilder out = new StringBuilder();
        appendCsvRow(out, sheet.headers);
        if (sheet.rows != null) {
            for (String[] row : sheet.rows) appendCsvRow(out, row);
        }
        if (sheet.footerLines != null && !sheet.footerLines.isEmpty()) {
            appendCsvRow(out, new String[0]);
            for (String line : sheet.footerLines) {
                appendCsvRow(out, new String[]{line});
            }
        }
        return out.toString();
    }

    /** Excel sheet names: max 31 chars, no []:*?/\\ characters. */
    private static String sheetName(Sheet sheet) {
        String name = text(sheet.sheetName)
                .replaceAll("[\\[\\]:*?/\\\\]", " ").trim();
        if (name.isEmpty()) name = "Mark list";
        return name.length() > 31 ? name.substring(0, 31).trim() : name;
    }

    private static void appendCsvRow(StringBuilder out, String[] cells) {
        if (cells == null) return;
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) out.append(',');
            out.append(csvCell(cells[i]));
        }
        out.append('\n');
    }

    private static String csvCell(String value) {
        String cell = text(value);
        if (!cell.isEmpty() && "=+-@".indexOf(cell.charAt(0)) >= 0) {
            cell = "'" + cell;
        }
        if (cell.contains(",") || cell.contains("\"")
                || cell.contains("\n")) {
            cell = "\"" + cell.replace("\"", "\"\"") + "\"";
        }
        return cell;
    }

    private static String cell(String[] cells, int index) {
        return cells == null || index >= cells.length
                ? "" : text(cells[index]);
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }
}
