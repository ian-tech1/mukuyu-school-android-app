package com.mukuyujuniorschool.portal.reports;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.content.Context;
import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Renders genuine Android PdfDocument report cards (A4 landscape) from
 * ReportCalculator output: school branding, learner identity, subjects
 * with per-exam marks, subject averages, CBC levels, remarks, totals,
 * overall average/level, stream and grade positions (or an honest
 * "position unavailable offline" note), period averages over the full
 * cohort/period, teacher notes and a pending-sync disclosure.
 *
 * Writing is atomic: the PDF is written to a temporary sibling file,
 * verified (%PDF header, non-empty), then renamed over the target.
 * Any failure deletes the partial file; a truncated PDF is never left
 * where a caller might share or print it. Exam columns are chunked
 * into blocks when a period has many exams, and every block repeats
 * the full-period average, so pagination never changes a figure.
 */
public final class ReportPdfWriter {
    static final int PAGE_WIDTH = 842;
    static final int PAGE_HEIGHT = 595;
    private static final int MARGIN = 36;
    private static final int RIGHT = PAGE_WIDTH - MARGIN;
    private static final int MAX_EXAMS_PER_BLOCK = 6;

    // Bundled portal fonts for the current write() call; null
    // (tests / no context) keeps platform defaults. Generation is
    // single-threaded through ReportsModule's executor.
    private static Typeface sansRegular;
    private static Typeface sansBold;
    private static Typeface serifSemibold;

    private ReportPdfWriter() { }

    private static Typeface regular() {
        return sansRegular != null ? sansRegular : Typeface.DEFAULT;
    }

    private static Typeface bold() {
        return sansBold != null ? sansBold
                : Typeface.create("sans-serif", Typeface.BOLD);
    }

    /** Returns the number of pages written. */
    public static int write(ReportRepository.Bundle bundle, File output,
                            Bitmap logo) throws IOException {
        return write(bundle, output, logo, null);
    }

    /** As above, typeset in the bundled Source Sans/Serif fonts. */
    public static int write(ReportRepository.Bundle bundle, File output,
                            Bitmap logo, Context context) throws IOException {
        if (context != null) {
            sansRegular = PortalUi.sans(context, 400);
            sansBold = PortalUi.sans(context, 700);
            serifSemibold = PortalUi.serif(context, 600);
        }
        try {
            return writeInternal(bundle, output, logo);
        } finally {
            sansRegular = null;
            sansBold = null;
            serifSemibold = null;
        }
    }

    private static int writeInternal(ReportRepository.Bundle bundle,
            File output, Bitmap logo) throws IOException {
        if (bundle == null || bundle.toRender.isEmpty()) {
            throw new IOException("No report data to write.");
        }
        File parent = output.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("The report folder could not be created.");
        }
        File temp = new File(parent, output.getName() + ".tmp");
        PdfDocument document = new PdfDocument();
        int pageCount = 0;
        try {
            for (ReportCalculator.LearnerReport learner : bundle.toRender) {
                pageCount = drawLearner(document, bundle, learner, logo, pageCount);
            }
            if (pageCount == 0) throw new IOException("No report pages were generated.");
            FileOutputStream stream = new FileOutputStream(temp);
            try {
                document.writeTo(stream);
                stream.flush();
            } finally {
                stream.close();
            }
        } catch (IOException e) {
            deleteQuietly(temp);
            throw e;
        } catch (RuntimeException e) {
            deleteQuietly(temp);
            throw new IOException("The report PDF could not be generated.", e);
        } finally {
            document.close();
        }
        verifyPdf(temp);
        if (output.exists() && !output.delete()) {
            deleteQuietly(temp);
            throw new IOException("The previous report file could not be replaced.");
        }
        if (!temp.renameTo(output)) {
            deleteQuietly(temp);
            throw new IOException("The report PDF could not be saved.");
        }
        return pageCount;
    }

    private static void verifyPdf(File file) throws IOException {
        if (!file.exists() || file.length() < 200) {
            deleteQuietly(file);
            throw new IOException("The generated report was empty and was discarded.");
        }
        InputStream in = new FileInputStream(file);
        try {
            byte[] header = new byte[4];
            int read = in.read(header);
            if (read < 4 || header[0] != '%' || header[1] != 'P'
                    || header[2] != 'D' || header[3] != 'F') {
                deleteQuietly(file);
                throw new IOException(
                        "The generated report was not a valid PDF and was discarded.");
            }
        } finally {
            in.close();
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            // Best effort: a leftover .tmp is never shared or printed.
            file.delete();
        }
    }

    private static final class Page {
        PdfDocument.Page pdfPage;
        Canvas canvas;
        int number;
        int y;
    }

    private static int drawLearner(PdfDocument document,
                                   ReportRepository.Bundle bundle,
                                   ReportCalculator.LearnerReport learner,
                                   Bitmap logo, int pageCount) {
        Page page = startPage(document, bundle, learner, logo, ++pageCount);
        List<ReportCalculator.Exam> exams = bundle.report.exams;
        for (int from = 0; from < exams.size(); from += MAX_EXAMS_PER_BLOCK) {
            int to = Math.min(exams.size(), from + MAX_EXAMS_PER_BLOCK);
            if (page.y > PAGE_HEIGHT - 220) {
                page = finishAndStart(document, bundle, learner, logo, page);
                pageCount = page.number;
            }
            page = drawTableBlock(document, bundle, learner, logo, page, from, to);
            pageCount = page.number;
        }
        if (page.y > PAGE_HEIGHT - 170) {
            page = finishAndStart(document, bundle, learner, logo, page);
            pageCount = page.number;
        }
        drawSummary(page.canvas, bundle, learner, page.y + 8);
        document.finishPage(page.pdfPage);
        return pageCount;
    }

    private static Page finishAndStart(PdfDocument document,
                                       ReportRepository.Bundle bundle,
                                       ReportCalculator.LearnerReport learner,
                                       Bitmap logo, Page current) {
        document.finishPage(current.pdfPage);
        return startPage(document, bundle, learner, logo, current.number + 1);
    }

    private static Page startPage(PdfDocument document,
                                  ReportRepository.Bundle bundle,
                                  ReportCalculator.LearnerReport learner,
                                  Bitmap logo, int number) {
        Page page = new Page();
        page.number = number;
        page.pdfPage = document.startPage(new PdfDocument.PageInfo.Builder(
                PAGE_WIDTH, PAGE_HEIGHT, number).create());
        page.canvas = page.pdfPage.getCanvas();
        page.canvas.drawColor(BrandTokens.CARD);
        drawHeader(page.canvas, bundle, logo);
        drawLearnerLine(page.canvas, bundle, learner);
        drawFooter(page.canvas, bundle, number);
        page.y = 168;
        return page;
    }

    private static void drawHeader(Canvas canvas, ReportRepository.Bundle bundle,
                                   Bitmap logo) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(BrandTokens.NAVY);
        canvas.drawRect(0, 0, PAGE_WIDTH, 78, paint);
        paint.setColor(BrandTokens.BRASS);
        canvas.drawRect(0, 78, PAGE_WIDTH, 82, paint);
        int textLeft = MARGIN;
        if (logo != null && !logo.isRecycled()) {
            canvas.drawBitmap(logo, null,
                    new android.graphics.RectF(MARGIN, 12, MARGIN + 54, 66), paint);
            textLeft = MARGIN + 66;
        }
        paint.setColor(BrandTokens.ON_NAVY);
        paint.setTypeface(serifSemibold != null ? serifSemibold : bold());
        paint.setTextSize(21);
        canvas.drawText(fit(bundle.branding.schoolName, paint, 470),
                textLeft, 36, paint);
        paint.setTypeface(regular());
        paint.setTextSize(10.5f);
        StringBuilder sub = new StringBuilder();
        appendPart(sub, bundle.branding.motto);
        appendPart(sub, bundle.branding.address);
        appendPart(sub, bundle.branding.phone);
        appendPart(sub, bundle.branding.email);
        if (sub.length() > 0) {
            canvas.drawText(fit(sub.toString(), paint, 470), textLeft, 56, paint);
        }
        paint.setTypeface(bold());
        paint.setTextSize(15);
        String title = "REPORT CARD";
        canvas.drawText(title, RIGHT - paint.measureText(title), 34, paint);
        paint.setTypeface(regular());
        paint.setTextSize(10.5f);
        String period = fit(bundle.periodLabel, paint, 300);
        canvas.drawText(period, RIGHT - paint.measureText(period), 54, paint);
    }

    private static void drawLearnerLine(Canvas canvas,
                                        ReportRepository.Bundle bundle,
                                        ReportCalculator.LearnerReport report) {
        ReportCalculator.Learner learner = report.learner;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(BrandTokens.INK);
        paint.setTypeface(bold());
        paint.setTextSize(16);
        canvas.drawText(fit(learner.fullName, paint, 360), MARGIN, 108, paint);
        paint.setTypeface(regular());
        paint.setTextSize(11);
        String admission = learner.admissionNumber == null
                || learner.admissionNumber.trim().isEmpty()
                ? "Admission: assigned on sync"
                : "Admission: " + learner.admissionNumber;
        StringBuilder line = new StringBuilder(admission);
        appendPart(line, learner.gender);
        appendPart(line, learner.gradeName);
        appendPart(line, learner.streamName);
        canvas.drawText(fit(line.toString(), paint, 470), MARGIN, 128, paint);
        String position = positionText(bundle, report);
        paint.setTypeface(bold());
        paint.setTextSize(11.5f);
        String fitted = fit(position, paint, 320);
        canvas.drawText(fitted, RIGHT - paint.measureText(fitted), 108, paint);
        paint.setTypeface(regular());
        paint.setTextSize(10);
        paint.setColor(BrandTokens.MUTED);
        String disclosure = "— = no mark recorded; averages exclude missing marks.";
        canvas.drawText(disclosure, MARGIN, 148, paint);
    }

    static String positionText(ReportRepository.Bundle bundle,
                               ReportCalculator.LearnerReport report) {
        if (report.avgMean == null) return "Position: no marks recorded";
        StringBuilder text = new StringBuilder();
        if (report.streamPosition != null) {
            text.append("Stream position ").append(report.streamPosition)
                    .append(" of ").append(report.streamOutOf);
        }
        if (report.gradePosition != null) {
            if (text.length() > 0) text.append("  ·  ");
            text.append("Grade position ").append(report.gradePosition)
                    .append(" of ").append(report.gradeOutOf);
        }
        if (text.length() == 0) {
            return "Position unavailable offline (full class not on this device)";
        }
        return text.toString();
    }

    private static Page drawTableBlock(PdfDocument document,
                                       ReportRepository.Bundle bundle,
                                       ReportCalculator.LearnerReport learner,
                                       Bitmap logo, Page page,
                                       int fromExam, int toExam) {
        Canvas canvas = page.canvas;
        int top = page.y;
        List<ReportCalculator.Exam> exams = bundle.report.exams;
        int examCount = toExam - fromExam;
        int subjectWidth = 196;
        int avgWidth = 64;
        int levelWidth = 52;
        int remarkWidth = 190;
        int examWidth = Math.max(56,
                (RIGHT - MARGIN - subjectWidth - avgWidth - levelWidth - remarkWidth)
                        / Math.max(1, examCount));
        // Reclaim slack into the remark column so the table spans the page.
        remarkWidth = RIGHT - MARGIN - subjectWidth - avgWidth - levelWidth
                - examWidth * examCount;

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        top = drawTableHeader(canvas, paint, exams, fromExam, toExam, top,
                subjectWidth, examWidth, avgWidth, levelWidth);
        int y = top;
        paint.setTypeface(regular());
        paint.setTextSize(10.5f);
        for (int s = 0; s < learner.subjects.size(); s++) {
            if (y + 22 > PAGE_HEIGHT - 56) {
                page = finishAndStart(document, bundle, learner, logo, page);
                canvas = page.canvas;
                y = drawTableHeader(canvas, paint, exams, fromExam, toExam,
                        page.y, subjectWidth, examWidth, avgWidth, levelWidth);
                paint.setTypeface(regular());
                paint.setTextSize(10.5f);
            }
            ReportCalculator.SubjectResult result = learner.subjects.get(s);
            if ((s & 1) == 0) {
                paint.setColor(BrandTokens.PAPER);
                canvas.drawRect(MARGIN, y, RIGHT, y + 22, paint);
            }
            paint.setColor(BrandTokens.INK);
            int x = MARGIN;
            canvas.drawText(fit(result.subject.name, paint, subjectWidth - 12),
                    x + 6, y + 15, paint);
            x += subjectWidth;
            for (int i = fromExam; i < toExam; i++) {
                Double score = result.scores.get(i);
                String cell = score == null
                        ? missingLabel(result.statuses.get(i))
                        : formatScore(score);
                canvas.drawText(cell, x + 5, y + 15, paint);
                x += examWidth;
            }
            canvas.drawText(result.average == null ? "—" : format2(result.average),
                    x + 5, y + 15, paint);
            x += avgWidth;
            paint.setTypeface(bold());
            canvas.drawText(result.level == null ? "—" : result.level,
                    x + 5, y + 15, paint);
            paint.setTypeface(regular());
            x += levelWidth;
            String remark = result.remark == null ? "" : result.remark;
            if (result.subjectPosition != null) {
                remark = (remark.isEmpty() ? "" : remark + "  ")
                        + "(" + result.subjectPosition + "/" + result.subjectOutOf + ")";
            }
            canvas.drawText(fit(remark, paint, remarkWidth - 12), x + 6, y + 15, paint);
            y += 22;
        }
        paint.setColor(BrandTokens.LINE);
        canvas.drawRect(MARGIN, y, RIGHT, y + 1, paint);
        page.y = y + 10;
        return page;
    }

    private static int drawTableHeader(Canvas canvas, Paint paint,
                                       List<ReportCalculator.Exam> exams,
                                       int fromExam, int toExam, int top,
                                       int subjectWidth, int examWidth,
                                       int avgWidth, int levelWidth) {
        paint.setColor(BrandTokens.NAVY_LIGHT);
        canvas.drawRect(MARGIN, top, RIGHT, top + 24, paint);
        paint.setColor(BrandTokens.ON_NAVY);
        paint.setTypeface(bold());
        paint.setTextSize(10);
        int x = MARGIN;
        canvas.drawText("SUBJECT", x + 6, top + 16, paint);
        x += subjectWidth;
        for (int i = fromExam; i < toExam; i++) {
            canvas.drawText(fit(exams.get(i).name, paint, examWidth - 8),
                    x + 5, top + 16, paint);
            x += examWidth;
        }
        canvas.drawText("AVG", x + 5, top + 16, paint);
        x += avgWidth;
        canvas.drawText("LEVEL", x + 5, top + 16, paint);
        x += levelWidth;
        canvas.drawText("REMARK", x + 6, top + 16, paint);
        return top + 24;
    }

    private static void drawSummary(Canvas canvas, ReportRepository.Bundle bundle,
                                    ReportCalculator.LearnerReport report, int top) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(BrandTokens.BRASS_SOFT);
        canvas.drawRect(MARGIN, top, RIGHT, top + 58, paint);
        paint.setColor(BrandTokens.INK);
        paint.setTypeface(bold());
        paint.setTextSize(12);
        StringBuilder summary = new StringBuilder();
        if (report.avgMean == null) {
            summary.append("No marks recorded for this period.");
        } else {
            summary.append("Total ").append(format2(report.avgTotal))
                    .append("   Average ").append(format2(report.avgMean))
                    .append(" / 100");
            if (report.overallLevel != null) {
                summary.append("   Overall level ").append(report.overallLevel);
            }
            if (report.overallRemark != null
                    && !report.overallRemark.trim().isEmpty()) {
                summary.append(" — ").append(report.overallRemark.trim());
            }
        }
        canvas.drawText(fit(summary.toString(), paint, RIGHT - MARGIN - 16),
                MARGIN + 8, top + 22, paint);
        paint.setTypeface(regular());
        paint.setTextSize(10.5f);
        StringBuilder second = new StringBuilder();
        second.append("Subjects with marks: ").append(report.recordedSubjectCount)
                .append(" of ").append(report.subjects.size());
        if (bundle.report.streamPeriodAverage != null) {
            second.append("   Stream average for this period: ")
                    .append(format2(bundle.report.streamPeriodAverage));
        } else if (bundle.report.gradePeriodAverage != null) {
            second.append("   Grade average for this period: ")
                    .append(format2(bundle.report.gradePeriodAverage));
        }
        canvas.drawText(fit(second.toString(), paint, RIGHT - MARGIN - 16),
                MARGIN + 8, top + 42, paint);

        int y = top + 82;
        y = drawNote(canvas, "Class teacher", report.classTeacherNote, y);
        drawNote(canvas, "Head teacher", report.headTeacherNote, y);
    }

    private static int drawNote(Canvas canvas, String label, String note, int y) {
        if (note == null || note.trim().isEmpty() || y > PAGE_HEIGHT - 64) return y;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(BrandTokens.INK);
        paint.setTextSize(10.5f);
        List<String> lines = wrap(label + ": " + note.trim(), paint,
                RIGHT - MARGIN);
        for (String line : lines) {
            if (y > PAGE_HEIGHT - 52) break;
            canvas.drawText(line, MARGIN, y, paint);
            y += 14;
        }
        return y + 4;
    }

    private static void drawFooter(Canvas canvas, ReportRepository.Bundle bundle,
                                   int pageNumber) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(BrandTokens.MUTED);
        paint.setTextSize(9);
        StringBuilder footer = new StringBuilder(
                "Generated offline from records saved on this device.");
        if (bundle.hasPendingChanges) {
            footer.append(" Includes changes still waiting to sync.");
        }
        if (bundle.generatedAtLabel != null
                && !bundle.generatedAtLabel.trim().isEmpty()) {
            footer.append(" ").append(bundle.generatedAtLabel.trim());
        }
        canvas.drawText(fit(footer.toString(), paint, 640), MARGIN,
                PAGE_HEIGHT - 24, paint);
        String page = "Page " + pageNumber;
        canvas.drawText(page, RIGHT - paint.measureText(page),
                PAGE_HEIGHT - 24, paint);
    }

    static String missingLabel(String status) {
        if (status == null || status.trim().isEmpty()
                || "recorded".equalsIgnoreCase(status.trim())) {
            return "—";
        }
        String trimmed = status.trim();
        return trimmed.length() <= 3
                ? trimmed.toUpperCase(Locale.US)
                : trimmed.substring(0, 3).toUpperCase(Locale.US);
    }

    static String formatScore(double value) {
        if (value == Math.floor(value)) {
            return String.format(Locale.US, "%d", (long) value);
        }
        return format2(value);
    }

    static String format2(double value) {
        return String.format(Locale.US, "%.2f", value);
    }

    private static void appendPart(StringBuilder builder, String part) {
        if (part == null || part.trim().isEmpty()) return;
        if (builder.length() > 0) builder.append("  ·  ");
        builder.append(part.trim());
    }

    static String fit(String value, Paint paint, float maxWidth) {
        if (value == null) return "";
        if (paint.measureText(value) <= maxWidth) return value;
        String ellipsis = "…";
        int end = value.length();
        while (end > 1
                && paint.measureText(value.substring(0, end) + ellipsis) > maxWidth) {
            end--;
        }
        return value.substring(0, end) + ellipsis;
    }

    static List<String> wrap(String value, Paint paint, float maxWidth) {
        List<String> lines = new ArrayList<String>();
        String[] words = value.split("\\s+");
        StringBuilder line = new StringBuilder();
        for (String word : words) {
            String candidate = line.length() == 0 ? word : line + " " + word;
            if (paint.measureText(candidate) > maxWidth && line.length() > 0) {
                lines.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(candidate);
            }
        }
        if (line.length() > 0) lines.add(line.toString());
        return lines;
    }
}
