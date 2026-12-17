package com.mukuyujuniorschool.portal;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Renders a simple, readable report-card PDF from the encrypted local snapshot. */
public final class OfflineReportPdfGenerator {
    private static final int PAGE_WIDTH = 842;
    private static final int PAGE_HEIGHT = 595;
    private static final int LEFT = 36;
    private static final int RIGHT = PAGE_WIDTH - 36;

    private OfflineReportPdfGenerator() { }

    public static int write(File output, JSONObject snapshot) throws Exception {
        OfflineSnapshotValidator.validate(snapshot);
        JSONArray learners = snapshot.optJSONArray("learners");
        JSONArray subjects = snapshot.optJSONArray("subjects");
        JSONArray exams = snapshot.optJSONArray("exams");
        JSONArray marks = snapshot.optJSONArray("marks");
        if (learners == null || learners.length() == 0) throw new IOException("No cached learners are available for a report PDF.");
        if (subjects == null || subjects.length() == 0 || exams == null || exams.length() == 0) {
            throw new IOException("Cached subjects and examinations are required for a report PDF.");
        }

        Map<String, String> subjectNames = namesById(subjects, "name");
        Map<String, String> examNames = namesById(exams, "name");
        JSONObject profile = snapshot.optJSONObject("profile");
        String schoolName = profile == null ? "School" : fit(profile.optString("name", "School"), 64);
        Map<String, JSONObject> gradesById = rowsById(snapshot.optJSONArray("grades"));
        Map<String, JSONObject> streamsById = rowsById(snapshot.optJSONArray("streams"));
        Map<String, Map<String, JSONObject>> marksByLearner = new HashMap<>();
        for (int i = 0; marks != null && i < marks.length(); i++) {
            JSONObject mark = marks.optJSONObject(i);
            if (mark == null) continue;
            String learnerId = mark.optString("learnerId", "");
            String key = mark.optString("subjectId", "") + "\u0000" + mark.optString("examId", "");
            marksByLearner.computeIfAbsent(learnerId, ignored -> new HashMap<>()).put(key, mark);
        }

        PdfDocument document = new PdfDocument();
        int pageCount = 0;
        try {
            for (int learnerIndex = 0; learnerIndex < learners.length(); learnerIndex++) {
                JSONObject learner = learners.optJSONObject(learnerIndex);
                if (learner == null || !"active".equals(learner.optString("status"))) continue;
                PdfDocument.Page page = document.startPage(new PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, ++pageCount).create());
                drawPage(page.getCanvas(), learner, subjects, exams, subjectNames, examNames, schoolName,
                    gradesById.get(learner.optString("gradeId")), streamsById.get(learner.optString("streamId")),
                    marksByLearner.getOrDefault(learner.optString("id", ""), new HashMap<>()));
                document.finishPage(page);
            }
            if (pageCount == 0) throw new IOException("No active learner is available for a report PDF.");
            try (FileOutputStream stream = new FileOutputStream(output)) {
                document.writeTo(stream);
            }
            return pageCount;
        } finally {
            document.close();
        }
    }

    private static void drawPage(Canvas canvas, JSONObject learner, JSONArray subjects, JSONArray exams,
                                 Map<String, String> subjectNames, Map<String, String> examNames, String schoolName,
                                 JSONObject grade, JSONObject stream, Map<String, JSONObject> learnerMarks) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xff0e2a4a);
        paint.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
        paint.setTextSize(21);
        canvas.drawText(schoolName, LEFT, 42, paint);
        paint.setTypeface(android.graphics.Typeface.DEFAULT);
        paint.setTextSize(12);
        canvas.drawText("Offline cached report card · generated on this phone", LEFT, 63, paint);
        paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        paint.setTextSize(16);
        canvas.drawText(learner.optString("fullName", "Learner"), LEFT, 96, paint);
        paint.setTypeface(android.graphics.Typeface.DEFAULT);
        paint.setTextSize(12);
        canvas.drawText("Admission: " + learner.optString("admissionNumber", "Not assigned"), LEFT, 116, paint);
        canvas.drawText("Grade: " + (grade == null ? "—" : grade.optString("name", grade.optString("level", "—"))), 310, 116, paint);
        canvas.drawText("Stream: " + (stream == null ? "—" : stream.optString("name", "—")), 520, 116, paint);

        int tableTop = 145;
        int subjectWidth = 190;
        int examWidth = Math.max(72, (RIGHT - LEFT - subjectWidth - 70) / Math.max(1, exams.length()));
        int rowHeight = 24;
        paint.setColor(0xff1d4e89);
        canvas.drawRect(LEFT, tableTop - 19, RIGHT, tableTop + 2, paint);
        paint.setColor(android.graphics.Color.WHITE);
        paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        paint.setTextSize(10);
        canvas.drawText("SUBJECT", LEFT + 6, tableTop - 5, paint);
        for (int i = 0; i < exams.length(); i++) {
            String id = exams.optJSONObject(i) == null ? "" : exams.optJSONObject(i).optString("id", "");
            canvas.drawText(fit(examNames.getOrDefault(id, "Exam"), 11), LEFT + subjectWidth + i * examWidth + 5, tableTop - 5, paint);
        }
        canvas.drawText("AVG", RIGHT - 42, tableTop - 5, paint);
        paint.setTypeface(android.graphics.Typeface.DEFAULT);
        int y = tableTop + rowHeight;
        double total = 0;
        int totalCount = 0;
        for (int subjectIndex = 0; subjectIndex < subjects.length(); subjectIndex++) {
            JSONObject subject = subjects.optJSONObject(subjectIndex);
            if (subject == null) continue;
            if ((subjectIndex & 1) == 0) { paint.setColor(0xfff3f7fc); canvas.drawRect(LEFT, y - 18, RIGHT, y + 6, paint); }
            paint.setColor(0xff202020);
            String subjectId = subject.optString("id", "");
            canvas.drawText(fit(subjectNames.getOrDefault(subjectId, "Subject"), 30), LEFT + 6, y, paint);
            double sum = 0; int count = 0;
            for (int examIndex = 0; examIndex < exams.length(); examIndex++) {
                JSONObject exam = exams.optJSONObject(examIndex);
                String examId = exam == null ? "" : exam.optString("id", "");
                JSONObject mark = learnerMarks.get(subjectId + "\u0000" + examId);
                String score = "—";
                if (mark != null && "recorded".equals(mark.optString("status")) && mark.has("score")) {
                    double value = mark.optDouble("score", Double.NaN);
                    if (!Double.isNaN(value)) { score = formatScore(value); sum += value; count++; }
                }
                canvas.drawText(score, LEFT + subjectWidth + examIndex * examWidth + 9, y, paint);
            }
            String average = count == 0 ? "—" : formatScore(sum / count);
            if (count > 0) { total += sum / count; totalCount++; }
            canvas.drawText(average, RIGHT - 42, y, paint);
            y += rowHeight;
            if (y > PAGE_HEIGHT - 80) break;
        }
        paint.setColor(0xff0e2a4a);
        paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        paint.setTextSize(12);
        canvas.drawText("Cached average: " + (totalCount == 0 ? "—" : formatScore(total / totalCount)) + " / 100", LEFT, PAGE_HEIGHT - 48, paint);
        paint.setTypeface(android.graphics.Typeface.DEFAULT);
        paint.setTextSize(10);
        canvas.drawText("This PDF uses only records saved on this phone. Reconnect to refresh data and confirm pending edits.", LEFT, PAGE_HEIGHT - 27, paint);
    }

    private static Map<String, String> namesById(JSONArray rows, String labelField) {
        Map<String, String> result = new HashMap<>();
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null) result.put(row.optString("id", ""), row.optString(labelField, row.optString("id", "")));
        }
        return result;
    }

    private static Map<String, JSONObject> rowsById(JSONArray rows) {
        Map<String, JSONObject> result = new HashMap<>();
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null) result.put(row.optString("id", ""), row);
        }
        return result;
    }

    private static String formatScore(double value) {
        return Math.abs(value - Math.rint(value)) < 0.0001 ? String.format(Locale.US, "%.0f", value) : String.format(Locale.US, "%.1f", value);
    }

    private static String fit(String value, int maxChars) {
        if (value == null) return "";
        return value.length() <= maxChars ? value : value.substring(0, Math.max(1, maxChars - 1)) + "…";
    }
}
