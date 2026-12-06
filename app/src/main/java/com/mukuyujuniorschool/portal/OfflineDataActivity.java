package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.text.Editable;
import android.text.TextWatcher;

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
    private static final long SNAPSHOT_STALE_AFTER_MS = 30L * 60L * 1000L;
    private OfflineCacheStore store;
    private TextView savedAtView;
    private TextView countsView;
    private TextView setupPreview;
    private TextView learnerPreview;
    private TextView marksPreview;
    private TextView attendancePreview;
    private TextView notesPreview;
    private EditText searchInput;
    private JSONObject cachedSnapshot;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_offline_data);
        savedAtView = findViewById(R.id.offline_saved_at);
        countsView = findViewById(R.id.offline_counts);
        setupPreview = findViewById(R.id.offline_setup_preview);
        learnerPreview = findViewById(R.id.offline_learners_preview);
        marksPreview = findViewById(R.id.offline_marks_preview);
        attendancePreview = findViewById(R.id.offline_attendance_preview);
        notesPreview = findViewById(R.id.offline_notes_preview);
        searchInput = findViewById(R.id.offline_search);
        store = new OfflineCacheStore(this);
        findViewById(R.id.offline_close_button).setOnClickListener(view -> finish());
        findViewById(R.id.offline_help_button).setOnClickListener(view -> startActivity(new android.content.Intent(this, OfflineHelpActivity.class)));
        Button clear = findViewById(R.id.offline_clear_button);
        clear.setOnClickListener(view -> confirmClear());
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable text) {
                if (cachedSnapshot != null) renderRecords(cachedSnapshot, text.toString());
            }
        });
        renderSnapshot();
    }

    private void renderSnapshot() {
        try {
            String raw = store.getSnapshot();
            if (raw == null || raw.trim().isEmpty()) {
                cachedSnapshot = null;
                searchInput.setEnabled(false);
                savedAtView.setText("No offline snapshot is stored on this phone yet.");
                countsView.setText("Connect to the internet, pair this phone using a Super Admin one-use code, then tap Sync.");
                setupPreview.setText("No cached academic setup records.");
                learnerPreview.setText("No cached learner records.");
                marksPreview.setText("No cached marks.");
                attendancePreview.setText("No cached attendance.");
                notesPreview.setText("No cached learner term notes.");
                return;
            }
            JSONObject snapshot = new JSONObject(raw);
            OfflineSnapshotValidator.validate(snapshot);
            cachedSnapshot = snapshot;
            searchInput.setEnabled(true);
            String savedAt = store.getSavedAt();
            savedAtView.setText("Last downloaded: " + formatTimestamp(savedAt)
                + "\n" + formatSnapshotFreshness(savedAt));
            String[] entities = {"grades", "streams", "subjects", "exams", "academicYears", "terms", "termDates", "gradingBands", "learners", "marks", "dailyAttendance", "learnerTermNotes"};
            StringBuilder counts = new StringBuilder("Cached record totals\n");
            for (String entity : entities) {
                JSONArray rows = snapshot.optJSONArray(entity);
                counts.append(label(entity)).append(": ").append(rows == null ? 0 : rows.length()).append('\n');
            }
            countsView.setText(counts.toString().trim());
            renderRecords(snapshot, searchInput.getText().toString());
        } catch (Exception exception) {
            cachedSnapshot = null;
            searchInput.setEnabled(false);
            savedAtView.setText("The saved offline snapshot could not be opened securely.");
            countsView.setText("Try syncing again while online. If the issue continues, clear the damaged local cache and pair the phone again.");
            setupPreview.setText("Cached academic setup unavailable. Sync again while online.");
            learnerPreview.setText("Cached learner data unavailable.");
            marksPreview.setText("Cached marks unavailable.");
            attendancePreview.setText("Cached attendance unavailable.");
            notesPreview.setText("Cached term notes unavailable.");
        }
    }

    private void renderRecords(JSONObject snapshot, String searchText) {
        String query = searchText == null ? "" : searchText.trim().toLowerCase(Locale.ROOT);
        renderAcademicSetup(snapshot, query);
        renderLearners(snapshot, query);
        renderMarks(snapshot, query);
        renderAttendance(snapshot, query);
        renderNotes(snapshot, query);
    }

    private void renderAcademicSetup(JSONObject snapshot, String query) {
        StringBuilder text = new StringBuilder("Academic setup (read-only)\n");
        Map<String, String> grades = nameMap(snapshot.optJSONArray("grades"));
        appendSetupRows(text, "Grades", snapshot.optJSONArray("grades"), query, row ->
            row.optString("name") + " (level " + row.optString("level") + ") — " + row.optString("reportTitle"));
        appendSetupRows(text, "Streams", snapshot.optJSONArray("streams"), query, row ->
            row.optString("name") + " — " + lookupName(grades, row.optString("gradeId")) + " — " + row.optString("classTeacherLabel"));
        appendSetupRows(text, "Subjects", snapshot.optJSONArray("subjects"), query, row ->
            row.optString("name") + " (" + row.optString("shortName") + ")");
        appendSetupRows(text, "Exams", snapshot.optJSONArray("exams"), query, row ->
            row.optString("name") + " — " + row.optString("code"));
        appendSetupRows(text, "Academic years", snapshot.optJSONArray("academicYears"), query, row -> row.optString("name"));
        appendSetupRows(text, "Terms", snapshot.optJSONArray("terms"), query, row -> row.optString("name"));
        appendSetupRows(text, "Term dates", snapshot.optJSONArray("termDates"), query, row ->
            row.optString("yearId") + " / " + row.optString("termId") + " — " + row.optString("openingDate") + " to " + row.optString("closingDate") + " — " + row.optString("reportTitle"));
        appendSetupRows(text, "Grading bands", snapshot.optJSONArray("gradingBands"), query, row ->
            row.optString("minScore") + "% — " + row.optString("code") + " (" + row.optString("points") + " points): " + row.optString("subjectRemark"));
        setupPreview.setText(text.toString().trim());
    }

    private interface SetupFormatter { String format(JSONObject row); }

    private void appendSetupRows(StringBuilder output, String label, JSONArray rows, String query, SetupFormatter formatter) {
        output.append("\n").append(label).append("\n");
        int count = 0;
        boolean hasMore = false;
        for (int index = 0; rows != null && index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) continue;
            String summary = formatter.format(row);
            StringBuilder searchable = new StringBuilder(summary);
            java.util.Iterator<String> keys = row.keys();
            while (keys.hasNext()) searchable.append(' ').append(row.optString(keys.next(), ""));
            if (!matchesSearch(query, searchable.toString())) continue;
            if (count == 100) { hasMore = true; break; }
            output.append("• ").append(summary).append('\n');
            count++;
        }
        if (count == 0) output.append("No matching records.\n");
        else if (hasMore) output.append("… more saved records; refine the search.\n");
    }

    private boolean matchesSearch(String query, String... values) {
        if (query.isEmpty()) return true;
        for (String value : values) {
            if (value != null && value.toLowerCase(Locale.ROOT).contains(query)) return true;
        }
        return false;
    }

    private String sectionHeading(String name, String query) {
        return query.isEmpty() ? name + " (first 200)\n" : name + " matching \"" + query + "\" (up to 200)\n";
    }

    private void renderLearners(JSONObject snapshot, String query) {
        JSONArray rows = snapshot.optJSONArray("learners");
        Map<String, String> grades = nameMap(snapshot.optJSONArray("grades"));
        Map<String, String> streams = nameMap(snapshot.optJSONArray("streams"));
        StringBuilder text = new StringBuilder(sectionHeading("Learners", query));
        int count = 0;
        boolean hasMore = false;
        for (int index = 0; rows != null && index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) continue;
            String fullName = row.optString("fullName", "").trim();
            if (fullName.isEmpty()) continue;
            String gradeName = lookupName(grades, row.optString("gradeId"));
            String streamName = lookupName(streams, row.optString("streamId"));
            if (!matchesSearch(query, fullName, gradeName, streamName, row.optString("status"))) continue;
            if (count == 200) { hasMore = true; break; }
            text.append("• ").append(fullName)
                .append(" — ").append(gradeName);
            String streamId = row.optString("streamId", "");
            if (!streamId.isEmpty()) text.append(" / ").append(streamName);
            if ("archived".equals(row.optString("status"))) text.append(" (archived)");
            text.append('\n');
            count++;
        }
        if (count == 0) text.append("No learner rows in the cached snapshot.");
        else if (hasMore) text.append("… additional matching learners are saved; refine your search to narrow the list.");
        learnerPreview.setText(text.toString().trim());
    }

    private void renderMarks(JSONObject snapshot, String query) {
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
            if (row != null) {
                String name = row.optString("name", row.optString("code"));
                String id = row.optString("id", "");
                String code = row.optString("code", "");
                if (!id.isEmpty()) exams.put(id, name);
                if (!code.isEmpty()) exams.put(code, name);
            }
        }
        StringBuilder text = new StringBuilder(sectionHeading("Marks", query));
        int count = 0;
        boolean hasMore = false;
        for (int index = 0; rows != null && index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) continue;
            String learnerId = row.optString("learnerId");
            String subjectId = row.optString("subjectId");
            String examId = row.optString("examId");
            String learnerName = lookupName(learners, learnerId);
            String subjectName = lookupName(subjects, subjectId);
            String examName = lookupName(exams, examId);
            String score = row.has("score") ? row.optString("score") : "—";
            String status = row.optString("status", "unknown");
            if (!matchesSearch(query, learnerName, subjectName, examName, score, status)) continue;
            if (count == 200) { hasMore = true; break; }
            text.append("• ").append(lookupName(learners, learnerId))
                .append(" — ").append(subjectName)
                .append(" / ").append(examName)
                .append(": ").append(score)
                .append(" (").append(status).append(")\n");
            count++;
        }
        if (count == 0) text.append("No mark rows in the cached snapshot.");
        else if (hasMore) text.append("… additional matching marks are saved; refine your search to narrow the list.");
        marksPreview.setText(text.toString().trim());
    }

    private void renderAttendance(JSONObject snapshot, String query) {
        JSONArray rows = snapshot.optJSONArray("dailyAttendance");
        Map<String, String> learners = new HashMap<>();
        JSONArray learnerRows = snapshot.optJSONArray("learners");
        for (int index = 0; learnerRows != null && index < learnerRows.length(); index++) {
            JSONObject row = learnerRows.optJSONObject(index);
            if (row != null) learners.put(row.optString("id"), row.optString("fullName", row.optString("id")));
        }
        StringBuilder text = new StringBuilder(sectionHeading("Attendance", query));
        int count = 0;
        boolean hasMore = false;
        for (int index = 0; rows != null && index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) continue;
            String learnerId = row.optString("learnerId");
            String learnerName = lookupName(learners, learnerId);
            String date = row.optString("attendanceDate", "");
            String status = row.optString("status", "unknown");
            if (!matchesSearch(query, date, learnerName, status)) continue;
            if (count == 200) { hasMore = true; break; }
            text.append("• ").append(row.optString("attendanceDate", ""))
                .append(" — ").append(learnerName)
                .append(": ").append(status).append('\n');
            count++;
        }
        if (count == 0) text.append("No attendance rows in the cached snapshot.");
        else if (hasMore) text.append("… additional matching attendance records are saved; refine your search to narrow the list.");
        attendancePreview.setText(text.toString().trim());
    }

    private void renderNotes(JSONObject snapshot, String query) {
        JSONArray rows = snapshot.optJSONArray("learnerTermNotes");
        Map<String, String> learners = new HashMap<>();
        JSONArray learnerRows = snapshot.optJSONArray("learners");
        for (int index = 0; learnerRows != null && index < learnerRows.length(); index++) {
            JSONObject row = learnerRows.optJSONObject(index);
            if (row != null) learners.put(row.optString("id"), row.optString("fullName", row.optString("id")));
        }
        Map<String, String> years = nameMap(snapshot.optJSONArray("academicYears"));
        Map<String, String> terms = nameMap(snapshot.optJSONArray("terms"));
        StringBuilder text = new StringBuilder(sectionHeading("Learner term notes", query));
        int count = 0;
        boolean hasMore = false;
        for (int index = 0; rows != null && index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null) continue;
            String learner = lookupName(learners, row.optString("learnerId"));
            String year = lookupName(years, row.optString("yearId"));
            String term = lookupName(terms, row.optString("termId"));
            String conduct = row.optString("conduct", "");
            String comment = row.optString("comment", "");
            String days = row.optString("daysPresent", "—") + "/" + row.optString("daysExpected", "—") + " days present";
            if (!matchesSearch(query, learner, year, term, conduct, comment, days)) continue;
            if (count == 200) { hasMore = true; break; }
            text.append("• ").append(learner).append(" — ").append(year).append(" / ").append(term)
                .append("\n  ").append(days);
            if (!conduct.isEmpty()) text.append("\n  Conduct: ").append(conduct);
            if (!comment.isEmpty()) text.append("\n  Comment: ").append(comment);
            text.append('\n');
            count++;
        }
        if (count == 0) text.append("No learner term notes in the cached snapshot.");
        else if (hasMore) text.append("… additional matching notes are saved; refine your search to narrow the list.");
        notesPreview.setText(text.toString().trim());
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

    private String formatSnapshotFreshness(String value) {
        if (value == null || value.trim().isEmpty()) {
            return "Freshness unknown. Connect to the internet and tap Sync before relying on current records.";
        }
        SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        parser.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        parser.setLenient(false);
        try {
            Date saved = parser.parse(value);
            if (saved == null) return "Freshness unknown. Sync online before relying on current records.";
            long ageMs = System.currentTimeMillis() - saved.getTime();
            if (ageMs < -5L * 60L * 1000L) {
                return "The saved time is ahead of this phone's clock. Check the device time and sync online.";
            }
            ageMs = Math.max(0L, ageMs);
            String age;
            if (ageMs < 60_000L) age = "less than a minute";
            else if (ageMs < 60L * 60L * 1000L) age = (ageMs / 60_000L) + " minutes";
            else if (ageMs < 24L * 60L * 60L * 1000L) age = (ageMs / (60L * 60L * 1000L)) + " hours";
            else age = (ageMs / (24L * 60L * 60L * 1000L)) + " days";
            if (ageMs >= SNAPSHOT_STALE_AFTER_MS) {
                return "Needs refresh — downloaded " + age + " ago. Connect to the internet and tap Sync before relying on current records.";
            }
            return "Downloaded " + age + " ago. This saved copy may not include changes made since then; sync online before relying on current records.";
        } catch (ParseException exception) {
            return "Freshness unknown. Connect to the internet and tap Sync before relying on current records.";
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
