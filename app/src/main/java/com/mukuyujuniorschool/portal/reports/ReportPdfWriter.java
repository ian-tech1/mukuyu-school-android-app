package com.mukuyujuniorschool.portal.reports;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * Executes {@link ReportCardLayout} draw ops (the op-for-op port of
 * the online jsPDF report card) on an Android PdfDocument canvas:
 * A4 landscape, one page per learner, identical geometry, colours,
 * tables, totals, positions, stamp area and footers to the online
 * card. Millimetres scale to PDF points at 72/25.4; text is set in
 * the bundled Source Sans / Source Serif families for the online
 * Helvetica/Times roles at the same point sizes, with jsPDF metrics
 * deciding every fit/wrap in the layout.
 *
 * Writing is atomic: temp sibling file, verified (%PDF header,
 * non-empty), then renamed over the target. A truncated PDF is
 * never left where a caller might share or print it.
 */
public final class ReportPdfWriter {
    static final int PAGE_WIDTH = 842;   // A4 landscape pt (297mm)
    static final int PAGE_HEIGHT = 595;  // A4 landscape pt (210mm)
    private static final double MM = 72.0 / 25.4;

    private ReportPdfWriter() { }

    /** Returns the number of pages written. */
    public static int write(ReportRepository.Bundle bundle, File output,
                            Bitmap logo) throws IOException {
        return write(bundle, output, logo, null);
    }

    public static int write(ReportRepository.Bundle bundle, File output,
                            Bitmap logo, Context context) throws IOException {
        return write(bundle, output, logo, null, context);
    }

    /**
     * @param qr report-link QR bitmap when the server has supplied a
     *           link code for the learner; null (the current sync
     *           contract never sends publicCode) omits the QR box
     *           rather than inventing a link.
     */
    public static int write(ReportRepository.Bundle bundle, File output,
                            Bitmap logo, Bitmap qr, Context context)
            throws IOException {
        if (logo == null && bundle != null) {
            logo = decodeLogoData(bundle.branding.logoData);
        }
        if (logo == null && context != null) {
            // Bundled school branding fallback.
            try {
                logo = android.graphics.BitmapFactory.decodeResource(
                        context.getResources(),
                        com.mukuyujuniorschool.portal.R.drawable
                                .mukuyu_school_brand);
            } catch (Exception ignored) {
                logo = null;
            }
        }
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
                pageCount++;
                PdfDocument.Page page = document.startPage(
                        new PdfDocument.PageInfo.Builder(
                                PAGE_WIDTH, PAGE_HEIGHT, pageCount).create());
                try {
                    ReportCardLayout.Card card = cardFor(bundle, learner,
                            logo != null && !logo.isRecycled());
                    // QR/links deferred (no publicCode sync): flags
                    // are stored but never rendered, even if a QR
                    // bitmap is passed in.
                    card.hasQr = false;
                    card.showQr = false;
                    card.reportLinks.clear();
                    drawOps(page.getCanvas(),
                            ReportCardLayout.build(card), logo, null,
                            (float) MM, context);
                } finally {
                    document.finishPage(page);
                }
            }
            if (pageCount == 0) {
                throw new IOException("No report pages were generated.");
            }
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
        // Atomic-ish replace preserving last valid report on failure:
        // rename old aside, rename temp in, restore on failure.
        java.io.File backup = output.exists()
            ? new java.io.File(output.getParentFile(), output.getName() + ".bak") : null;
        if (backup != null) { deleteQuietly(backup); if (!output.renameTo(backup)) { deleteQuietly(temp); throw new IOException("The previous report file could not be replaced."); } }
        if (!temp.renameTo(output)) {
            if (backup != null) backup.renameTo(output);
            deleteQuietly(temp);
            throw new IOException("The report PDF could not be saved.");
        }
        if (backup != null) deleteQuietly(backup);
        return pageCount;
    }

    /** Assemble the layout input from the repository bundle.
     *  Vision/mission, profile flags, pathway estimate, class-teacher
     *  label and subject initials come from synced data when present.
     *  QR/report links need a server-supplied link code (publicCode
     *  never syncs), so they stay empty until that contract exists. */
    static ReportCardLayout.Card cardFor(ReportRepository.Bundle bundle,
                                         ReportCalculator.LearnerReport learner,
                                         boolean hasLogo) {
        ReportCardLayout.Card card = new ReportCardLayout.Card();
        card.schoolName = bundle.branding.schoolName;
        card.poBox = bundle.branding.poBox == null ? "" : bundle.branding.poBox;
        card.vision = bundle.branding.vision == null ? "" : bundle.branding.vision;
        card.mission = bundle.branding.mission == null
                ? "" : bundle.branding.mission;
        card.motto = bundle.branding.motto == null ? "" : bundle.branding.motto;
        card.title = bundle.reportTitle == null ? "" : bundle.reportTitle;
        card.periodLabel = bundle.periodLabel;
        card.closingDate = bundle.closingDate;
        card.openingDate = bundle.openingDate;
        card.gradeLevel = bundle.gradeLevel;
        card.streamName = learner.learner.streamName == null
                ? "" : learner.learner.streamName;
        card.hasLogo = hasLogo;
        card.catNote = bundle.branding.catNote == null
                ? "" : bundle.branding.catNote;
        card.classTeacherLabel = bundle.branding.classTeacherLabel == null
                ? "" : bundle.branding.classTeacherLabel;
        card.classTeacherInitials =
                bundle.branding.classTeacherInitials == null
                        || bundle.branding.classTeacherInitials.isEmpty()
                        ? ReportCardLayout.initialsFromName(
                                card.classTeacherLabel)
                        : bundle.branding.classTeacherInitials;
        card.showRemarks = bundle.branding.showRemarks;
        // Custom remarks only when the synced flag is on
        // (website remarkBody); otherwise the band remark shows.
        card.showCustomRemarks = bundle.branding.showCustomRemarks;
        card.requirements = bundle.branding.requirements == null
                ? "" : bundle.branding.requirements;
        card.greeting = bundle.branding.greeting == null
                ? "" : bundle.branding.greeting;
        card.homeNote = bundle.branding.homeNote == null
                ? "" : bundle.branding.homeNote;
        card.underlineCatPositions = bundle.branding.underlineCatPositions;
        card.catPositionLineStyle = bundle.branding.catPositionLineStyle;
        card.termColor = color(termColorHex(bundle.branding),
                ReportCardSpec.INFO);
        card.levelColors = parseLevelColors(
                bundle.branding.reportLevelColors);
        // Website reportFootnote: spotlight / previous term /
        // attendance, each gated on its synced flag (null -> off).
        StringBuilder footnote = new StringBuilder();
        if (bundle.branding.showSubjectSpotlight) {
            String line = ReportCardLayout.spotlightLine(learner.subjects);
            if (!line.isEmpty()) footnote.append(line);
        }
        Double previousMean = bundle.branding.previousMeanByLearner
                .get(learner.learner.id);
        if (bundle.branding.showPreviousTerm && previousMean != null
                && learner.avgMean != null) {
            if (footnote.length() > 0) footnote.append(" · ");
            double delta = learner.avgMean - previousMean;
            footnote.append("Previous term mean ")
                    .append(String.format(java.util.Locale.US, "%.2f",
                            previousMean))
                    .append(" (").append(delta >= 0 ? "+" : "")
                    .append(String.format(java.util.Locale.US, "%.2f",
                            delta)).append(")");
        }
        if (bundle.branding.showAttendance) {
            String attendance = ReportCardLayout.attendanceFootnote(
                    learner.daysPresent, learner.daysExpected,
                    learner.conduct, learner.classTeacherNote);
            if (!attendance.isEmpty()) {
                if (footnote.length() > 0) footnote.append(" · ");
                footnote.append(attendance);
            }
        }
        // Pending disclosure travels with the sheet itself (preview,
        // PDF, print, share): a card built from records still
        // waiting to sync must say so on the page, not only in the
        // app message that produced it. Family downloads/prints
        // rely on this too.
        card.footnote = footnoteWithPending(footnote.toString(),
                bundle.hasPendingChanges);
        card.generatedAtLabel = bundle.generatedAtLabel == null
                ? "" : bundle.generatedAtLabel;
        card.showPositions = bundle.branding.showPositions
                && (bundle.report.streamPositionsAvailable
                        || bundle.report.gradePositionsAvailable);
        card.showSubjectRank = bundle.branding.showSubjectRank
                && card.showPositions;
        card.showChart = bundle.branding.showChart;
        card.showMarkLevels = bundle.branding.showMarkLevels;
        card.showMarkPoints = bundle.branding.showMarkPoints;
        card.maxExamCount = bundle.branding.reportExamCount;
        PathwayCalculator.Estimate estimate =
                bundle.branding.pathwayByLearner.get(learner.learner.id);
        if (estimate != null) {
            ReportCardLayout.Pathway pathway = new ReportCardLayout.Pathway();
            pathway.estimate = estimate.estimate;
            pathway.artsSports = estimate.artsSports;
            pathway.socialSciences = estimate.socialSciences;
            pathway.stem = estimate.stem;
            pathway.coverage = estimate.coverage;
            pathway.ranking = estimate.ranking;
            pathway.calculatedAt = estimate.calculatedAt;
            card.pathway = pathway;
        }
        card.bands = bundle.bands;
        for (ReportCalculator.Band band : bundle.bands) {
            card.bandCodes.add(band.code);
        }
        boolean anyInitials = false;
        for (ReportCalculator.SubjectResult subject : learner.subjects) {
            String initials = subject.subject.initials == null
                    ? "" : subject.subject.initials;
            if (!initials.isEmpty()) anyInitials = true;
            card.subjectInitials.add(initials);
            card.subjectShortNames.add(subject.subject.shortName == null
                    || subject.subject.shortName.isEmpty()
                    ? subject.subject.name : subject.subject.shortName);
        }
        card.showSubjectTeacherInitials = bundle.branding.showSubjectTeacherInitials
                && anyInitials;
        card.showTeacherInitials = bundle.branding.showTeacherInitials
                && (anyInitials || !card.classTeacherInitials.isEmpty());
        card.colorMarks = color(bundle.branding.reportMarksColor,
                ReportCardSpec.COLOR_MARKS);
        card.colorTotalMarks = color(bundle.branding.reportTotalMarksColor,
                ReportCardSpec.COLOR_TOTAL_MARKS);
        card.colorPoints = color(bundle.branding.reportPointsColor,
                ReportCardSpec.COLOR_POINTS);
        card.colorLevels = color(bundle.branding.reportLevelsColor,
                ReportCardSpec.COLOR_LEVELS);
        card.colorPositions = color(bundle.branding.reportPositionColor,
                ReportCardSpec.COLOR_POSITIONS);
        card.colorCatPositions = color(bundle.branding.reportCatPositionColor,
                card.colorPositions);
        card.classReport = bundle.report;
        card.report = learner;
        return card;
    }

    /** Disclosure appended to the sheet footnote when pending. */
    static final String PENDING_DISCLOSURE =
            "Some records on this card are still waiting to sync, "
                    + "so figures may change after syncing.";

    static String footnoteWithPending(String footnote,
                                      boolean hasPendingChanges) {
        String base = footnote == null ? "" : footnote;
        if (!hasPendingChanges) return base;
        return base.isEmpty() ? PENDING_DISCLOSURE
                : base + " \u00b7 " + PENDING_DISCLOSURE;
    }

    /**
     * Portal normalizeReportCardColor verbatim: only an exact
     * "#RRGGBB" (six hex digits, no surrounding space) is accepted;
     * anything else — null, missing '#', short/long, signed or
     * non-hex — falls back, so the sheet preview and the PDF (both
     * built from cardFor + drawOps) always show the same colour the
     * online card shows. Returns 0xRRGGBB with NO alpha byte by
     * design: ReportCardLayout ops use -1 as the "none" sentinel
     * and drawOps ORs in 0xFF000000 when painting; returning an
     * ARGB int here would read as negative and be skipped as none.
     */
    /** Term colour by selected term (website pdf.ts: t1/t2/else t3,
     *  by term sort when the id is not t1/t2/t3). */
    static String termColorHex(ReportRepository.Branding branding) {
        if ("t1".equals(branding.termId) || branding.termSort == 1) {
            return branding.term1Color;
        }
        if ("t2".equals(branding.termId) || branding.termSort == 2) {
            return branding.term2Color;
        }
        return branding.term3Color;
    }

    /** reportLevelColors JSON -> band code -> 0xRRGGBB (valid only). */
    static java.util.Map<String, Integer> parseLevelColors(String json) {
        java.util.Map<String, Integer> out =
                new java.util.HashMap<String, Integer>();
        if (json == null || json.trim().isEmpty()) return out;
        try {
            org.json.JSONObject object = new org.json.JSONObject(json);
            java.util.Iterator<String> keys = object.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                String code = key.trim().toUpperCase(java.util.Locale.US);
                if (!code.matches("[A-Z0-9_-]{1,12}")) continue;
                Object value = object.opt(key);
                if (!(value instanceof String)) continue;
                int parsed = color((String) value, -1);
                if (parsed >= 0) out.put(code, parsed);
            }
        } catch (Exception ignored) { }
        return out;
    }

    /**
     * Decode synced logoData (data URL, ~1 MB cap online) with a
     * hard size cap; anything unusable returns null so the bundled
     * brand drawable is used instead.
     */
    public static Bitmap decodeLogoData(String logoData) {
        if (logoData == null) return null;
        String value = logoData.trim();
        int comma = value.indexOf(',');
        if (!value.startsWith("data:image/") || comma < 0
                || value.length() > 1500000) {
            return null;
        }
        try {
            byte[] bytes = android.util.Base64.decode(
                    value.substring(comma + 1), android.util.Base64.DEFAULT);
            if (bytes.length == 0 || bytes.length > 1100000) return null;
            android.graphics.BitmapFactory.Options bounds =
                    new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(
                    bytes, 0, bytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0
                    || bounds.outWidth > 4096 || bounds.outHeight > 4096) {
                return null;
            }
            return android.graphics.BitmapFactory.decodeByteArray(
                    bytes, 0, bytes.length);
        } catch (Exception e) {
            return null;
        }
    }

    static int color(String raw, int fallback) {
        if (raw == null || raw.length() != 7 || raw.charAt(0) != '#') {
            return fallback;
        }
        for (int i = 1; i < 7; i++) {
            char c = raw.charAt(i);
            boolean hex = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!hex) return fallback;
        }
        return Integer.parseInt(raw.substring(1), 16);
    }

    /**
     * Shared by the PDF writer (unit = PDF points per mm) and the
     * in-app sheet preview (unit = screen px per mm), so the preview
     * is the same sheet that downloads, not a lookalike.
     */
    static void drawOps(Canvas canvas, List<ReportCardLayout.Op> ops,
                        Bitmap logo, Bitmap qr, float unitPx) {
        drawOps(canvas, ops, logo, qr, unitPx, null);
    }

    static void drawOps(Canvas canvas, List<ReportCardLayout.Op> ops,
                        Bitmap logo, Bitmap qr, float unitPx,
                        Context context) {
        final double MM = unitPx;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        java.util.Map<String, Typeface> typefaces =
                new java.util.HashMap<String, Typeface>();
        for (ReportCardLayout.Op op : ops) {
            if (op instanceof ReportCardLayout.Rect) {
                ReportCardLayout.Rect rect = (ReportCardLayout.Rect) op;
                RectF box = new RectF((float) (rect.x * MM),
                        (float) (rect.y * MM),
                        (float) ((rect.x + rect.w) * MM),
                        (float) ((rect.y + rect.h) * MM));
                if (rect.fill >= 0) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(0xFF000000 | rect.fill);
                    if (rect.radius > 0) {
                        canvas.drawRoundRect(box, (float) (rect.radius * MM),
                                (float) (rect.radius * MM), paint);
                    } else {
                        canvas.drawRect(box, paint);
                    }
                }
                if (rect.stroke >= 0) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth((float) (rect.lineWidth * MM));
                    paint.setColor(0xFF000000 | rect.stroke);
                    if (rect.radius > 0) {
                        canvas.drawRoundRect(box, (float) (rect.radius * MM),
                                (float) (rect.radius * MM), paint);
                    } else {
                        canvas.drawRect(box, paint);
                    }
                }
            } else if (op instanceof ReportCardLayout.Line) {
                ReportCardLayout.Line line = (ReportCardLayout.Line) op;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth((float) (line.lineWidth * MM));
                paint.setColor(0xFF000000 | line.color);
                canvas.drawLine((float) (line.x1 * MM), (float) (line.y1 * MM),
                        (float) (line.x2 * MM), (float) (line.y2 * MM), paint);
            } else if (op instanceof ReportCardLayout.Text) {
                ReportCardLayout.Text text = (ReportCardLayout.Text) op;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF000000 | text.color);
                paint.setTextSize((float) (text.sizePt * unitPx
                        / (72.0 / 25.4)));
                String fontKey = text.font + "|" + text.style;
                Typeface typeface = typefaces.get(fontKey);
                if (typeface == null) {
                    typeface = typeface(context, text.font, text.style);
                    typefaces.put(fontKey, typeface);
                }
                paint.setTypeface(typeface);
                // jsPDF charSpace is mm between characters; Android
                // letterSpacing is in ems.
                paint.setLetterSpacing(text.charSpaceMm == 0 ? 0f
                        : (float) (text.charSpaceMm * unitPx
                                / paint.getTextSize()));
                float width = paint.measureText(text.text);
                float x = (float) (text.x * MM);
                if ("center".equals(text.align)) x -= width / 2;
                else if ("right".equals(text.align)) x -= width;
                canvas.drawText(text.text, x, (float) (text.y * MM), paint);
                paint.setLetterSpacing(0f);
            } else if (op instanceof ReportCardLayout.Image) {
                ReportCardLayout.Image image = (ReportCardLayout.Image) op;
                Bitmap bitmap = "qr".equals(image.kind) ? qr : logo;
                if (bitmap != null && !bitmap.isRecycled()) {
                    Bitmap logo2 = bitmap;
                    // paintPdfLogo online: fit, aspect preserved, centred.
                    double scale = Math.min(image.w / logo2.getWidth(),
                            image.h / logo2.getHeight());
                    double w = logo2.getWidth() * scale;
                    double h = logo2.getHeight() * scale;
                    double x = image.x + (image.w - w) / 2;
                    double y = image.y + (image.h - h) / 2;
                    canvas.drawBitmap(logo2, null, new RectF(
                            (float) (x * MM), (float) (y * MM),
                            (float) ((x + w) * MM), (float) ((y + h) * MM)),
                            paint);
                }
            }
        }
    }

    /**
     * Bundled portal fonts for the online font roles: Source Serif
     * for "times", Source Sans for "helvetica" (loaded by PortalUi
     * from the base64 assets), closer to the online preview than
     * the platform serif/sans. Layout metrics stay jsPDF's, so
     * fit/wrap decisions are unchanged. No bundled italic exists:
     * italic roles get a synthesised slant over the regular weight.
     * Falls back to platform families without a context.
     */
    private static Typeface typeface(Context context, String font,
                                     String style) {
        boolean bold = "bold".equals(style);
        boolean italic = "italic".equals(style);
        if (context != null) {
            try {
                Typeface base = "times".equals(font)
                        ? com.mukuyujuniorschool.portal.shell.PortalUi
                                .serif(context, bold ? 700 : 600)
                        : com.mukuyujuniorschool.portal.shell.PortalUi
                                .sans(context, bold ? 700 : 400);
                if (base != null) {
                    return italic ? Typeface.create(base, Typeface.ITALIC)
                            : base;
                }
            } catch (Exception ignored) {
                // Fall through to platform families.
            }
        }
        int androidStyle = bold ? Typeface.BOLD
                : italic ? Typeface.ITALIC : Typeface.NORMAL;
        return Typeface.create("times".equals(font) ? "serif" : "sans-serif",
                androidStyle);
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
        if (file != null && file.exists()) file.delete();
    }
}
