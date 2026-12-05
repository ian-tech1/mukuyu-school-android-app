package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DateFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Read-only view of the most recently synchronized, encrypted school-data snapshot. */
public final class OfflineDataActivity extends Activity {
    private OfflineCacheStore store;
    private TextView savedAtView;
    private TextView countsView;
    private TextView learnerPreview;
    private TextView marksPreview;
    private TextView attendancePreview;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_offline_data);
        savedAtView = findViewById(R.id.offline_saved_at);
        countsView = findViewById(R.id.offline_counts);
        learnerPreview = findViewById(R.id.offline_learners_preview);
        marksPreview = findViewById(R.id.offline_marks_preview);
        attendancePreview = findViewById(R.id.offline_attendance_preview);
        store = new OfflineCacheStore(this);
        findViewById(R.id.offline_close_button).setOnClickListener(view -> finish());
        findViewById(R.id.offline_help_button).setOnClickListener(view -> startActivity(new android.content.Intent(this, OfflineHelpActivity.class)));
        Button clear = findViewById(R.id.offline_clear_button);
        clear.setOnClickListener(view -> confirmClear());
        renderSnapshot();
    }

    private void renderSnapshot() {
        try {
            String raw = store.getSnapshot();
            if (raw == null || raw.trim().isEmpty()) {
                savedAtView.setText("No offline snapshot is stored on this phone yet.");
                countsView.setText("Connect to the internet, pair this phone using a Super Admin one-use code, then tap Sync.");
                learnerPreview.setText("No cached learner records.");
                marksPreview.setText("No cached marks.");
                attendancePreview.setText("No cached attendance.");
                return;
            }
            JSONObject snapshot = new JSONObject(raw);
            savedAtView.setText("Last downloaded: " + formatTimestamp(store.getSavedAt())
                + "\nThis is the phone's saved copy and may be out of date. Connect to the internet and tap Sync before relying on current records.");
            String[] entities = {"grades", "streams", "subjects", "exams", "academicYears", "terms", "termDates", "gradingBands", "learners", "marks", "dailyAttendance", "learnerTermNotes"};
            StringBuilder counts = new StringBuilder("Cached record totals\n");
            for (String entity : entities) {
                JSONArray rows = snapshot.optJSONArray(entity);
                counts.append(label(entity)).append(": ").append(rows == null ? 0 : rows.length()).append('\n');
            }
            countsView.setText(counts.toString().trim());
            renderLearners(snapshot);
            renderMarks(snapshot);
            renderAttendance(snapshot);
        } catch (Exception exception) {
            savedAtView.setText("The saved offline snapshot could not be opened securely.");
            countsView.setText("Try syncing again while online. If the issue continues, clear the damaged local cache and pair the phone again.");
            learnerPreview.setText("Cached learner data unavailable.");
            marksPreview.setText("Cached marks unavailable.");
            attendancePreview.setText("Cached attendance unavailable.");
        }
    }

    private void renderLearners(JSONObject snapshot) {
        JSONArray rows = snapshot.optJSONArray("learners");
        Map<String, String> grades = nameMap(snapshot.optJSONArray("grades"));
        Map<String, String> streams = nameMap(snapshot.optJSONArray("streams"));
        StringBuilder text = new StringBuilder("Learners (first 200)\n");
        int count = 0;
        for (int index = 0; rows != null && index < rows.length() && count < 200; index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) continue;
            String fullName = row.optString("fullName", "").trim();
            if (fullName.isEmpty()) continue;
            text.append("• ").append(fullName)
                .append(" — ").append(lookupName(grades, row.optString("gradeId")));
            String streamId = row.optString("streamId", "");
            if (!streamId.isEmpty()) text.append(" / ").append(lookupName(streams, streamId));
            if ("archived".equals(row.optString("status"))) text.append(" (archived)");
            text.append('\n');
            count++;
        }
        if (count == 0) text.append("No learner rows in the cached snapshot.");
        else if (rows != null && rows.length() > count) text.append("… more learners are saved in the encrypted database.");
        learnerPreview.setText(text.toString().trim());
    }

    private void renderMarks(JSONObject snapshot) {
        JSONArray rows = snapshot.optJSONArray("marks");
        Map<String, String> learners = new HashMap<>();
        Map<String, String> subjects = nameMap(snapshot.optJSONArray("subjects"));
        Map<String, String> exams = new HashMap<>();
        JSONArray learnerRows = snapshot.optJSONArray("learners");
        for (int index = 0; learnerRows != null && index < learnerRows.length(); index++) {
            JSONObject row = learnerRows.optJSONObject(index);
            if (row != null) learners.put(row.optString("id"), row.optString("fullName", row.optString("id")));
        }
        JSONArray examRows = snapshot.optJSONArray("exams");
        for (int index = 0; examRows != null && index < examRows.length(); index++) {
            JSONObject row = examRows.optJSONObject(index);
            if (row != null) exams.put(row.optString("code"), row.optString("name", row.optString("code")));
        }
        StringBuilder text = new StringBuilder("Marks (first 200)\n");
        int count = 0;
        for (int index = 0; rows != null && index < rows.length() && count < 200; index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) continue;
            String learnerId = row.optString("learnerId");
            String subjectId = row.optString("subjectId");
            String examId = row.optString("examId");
            text.append("• ").append(lookupName(learners, learnerId))
                .append(" — ").append(lookupName(subjects, subjectId))
                .append(" / ").append(lookupName(exams, examId))
                .append(": ").append(row.has("score") ? row.optString("score") : "—")
                .append(" (").append(row.optString("status", "unknown")).append(")\n");
            count++;
        }
        if (count == 0) text.append("No mark rows in the cached snapshot.");
        else if (rows != null && rows.length() > count) text.append("… more marks are saved in the encrypted database.");
        marksPreview.setText(text.toString().trim());
    }

    private void renderAttendance(JSONObject snapshot) {
        JSONArray rows = snapshot.optJSONArray("dailyAttendance");
        Map<String, String> learners = new HashMap<>();
        JSONArray learnerRows = snapshot.optJSONArray("learners");
        for (int index = 0; learnerRows != null && index < learnerRows.length(); index++) {
            JSONObject row = learnerRows.optJSONObject(index);
            if (row != null) learners.put(row.optString("id"), row.optString("fullName", row.optString("id")));
        }
        StringBuilder text = new StringBuilder("Attendance (first 200)\n");
        int count = 0;
        for (int index = 0; rows != null && index < rows.length() && count < 200; index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) continue;
            String learnerId = row.optString("learnerId");
            text.append("• ").append(row.optString("attendanceDate", ""))
                .append(" — ").append(lookupName(learners, learnerId))
                .append(": ").append(row.optString("status", "unknown")).append('\n');
            count++;
        }
        if (count == 0) text.append("No attendance rows in the cached snapshot.");
        else if (rows != null && rows.length() > count) text.append("… more attendance rows are saved in the encrypted database.");
        attendancePreview.setText(text.toString().trim());
    }

    private Map<String, String> nameMap(JSONArray rows) {
        Map<String, String> names = new HashMap<>();
        for (int index = 0; rows != null && index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) continue;
            String id = row.optString("id", "");
            String name = row.optString("name", id);
            if (!id.isEmpty()) names.put(id, name);
        }
        return names;
    }

    private String lookupName(Map<String, String> names, String id) {
        String value = names.get(id);
        return value == null || value.isEmpty() ? id : value;
    }

    private String label(String entity) {
        switch (entity) {
            case "academicYears": return "Academic years";
            case "termDates": return "Term dates";
            case "gradingBands": return "Grading bands";
            case "dailyAttendance": return "Daily attendance";
            case "learnerTermNotes": return "Learner term notes";
            default: return entity.substring(0, 1).toUpperCase(Locale.ROOT) + entity.substring(1);
        }
    }

    private String formatTimestamp(String value) {
        if (value == null || value.trim().isEmpty()) return "unknown";
        DateFormat input = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        input.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        try {
            Date date = input.parse(value);
            return date == null ? value : DateFormat.getDateTimeInstance().format(date);
        } catch (ParseException exception) {
            return value;
        }
    }

    private void confirmClear() {
        new AlertDialog.Builder(this)
            .setTitle("Delete offline school data?")
            .setMessage("This removes the encrypted snapshot and Android pairing token from this phone. It does not delete anything from the school website or Neon.")
            .setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss())
            .setPositiveButton("Delete local data", (dialog, which) -> {
                try {
                    store.forgetAll();
                    renderSnapshot();
                } catch (Exception exception) {
                    savedAtView.setText("Local data could not be cleared securely. Contact the school administrator before sharing this phone.");
                }
            })
            .show();
    }

    @Override
    protected void onDestroy() {
        if (store != null) store.close();
        super.onDestroy();
    }
}
