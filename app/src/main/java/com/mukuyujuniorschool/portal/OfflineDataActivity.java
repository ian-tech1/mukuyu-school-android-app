package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;
import android.widget.TextView;
import android.text.Editable;
import android.text.TextWatcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DateFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Read-only view of the most recently synchronized, encrypted school-data snapshot. */
public final class OfflineDataActivity extends Activity {
    private static final long SNAPSHOT_STALE_AFTER_MS = 30L * 60L * 1000L;
    private static final int REQUEST_CREATE_BACKUP = 4104;
    private static final int REQUEST_OPEN_BACKUP = 4105;
    private OfflineCacheStore store;
    private TextView databaseStatusView;
    private TextView savedAtView;
    private TextView countsView;
    private TextView setupPreview;
    private TextView learnerPreview;
    private TextView marksPreview;
    private TextView attendancePreview;
    private TextView notesPreview;
    private EditText searchInput;
    private JSONObject cachedSnapshot;
    private ExecutorService backupExecutor;
    private ProgressDialog backupProgress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_offline_data);
        databaseStatusView = findViewById(R.id.offline_database_status);
        savedAtView = findViewById(R.id.offline_saved_at);
        countsView = findViewById(R.id.offline_counts);
        setupPreview = findViewById(R.id.offline_setup_preview);
        learnerPreview = findViewById(R.id.offline_learners_preview);
        marksPreview = findViewById(R.id.offline_marks_preview);
        attendancePreview = findViewById(R.id.offline_attendance_preview);
        notesPreview = findViewById(R.id.offline_notes_preview);
        searchInput = findViewById(R.id.offline_search);
        try {
            store = new OfflineCacheStore(this);
            databaseStatusView.setText(store.getDatabaseStatus());
        } catch (Exception exception) {
            store = null;
            databaseStatusView.setText("Local Room/SQLite database unavailable. Existing local data was not erased; offline records cannot be opened.");
        }
        backupExecutor = Executors.newSingleThreadExecutor();
        findViewById(R.id.offline_close_button).setOnClickListener(view -> finish());
        findViewById(R.id.offline_help_button).setOnClickListener(view -> startActivity(new android.content.Intent(this, OfflineHelpActivity.class)));
        findViewById(R.id.offline_backup_button).setOnClickListener(view -> createBackupDocument());
        findViewById(R.id.offline_restore_button).setOnClickListener(view -> openBackupPicker());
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
        if (store == null) {
            cachedSnapshot = null;
            searchInput.setEnabled(false);
            savedAtView.setText("Offline records could not be opened.");
            countsView.setText("No local database changes were made. If the problem persists, contact the school administrator before clearing or reinstalling the app.");
            setupPreview.setText("Cached academic setup unavailable.");
            learnerPreview.setText("Cached learner data unavailable.");
            marksPreview.setText("Cached marks unavailable.");
            attendancePreview.setText("Cached attendance unavailable.");
            notesPreview.setText("Cached term notes unavailable.");
            return;
        }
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
            countsView.setText("Try syncing again while online. The saved data was not automatically cleared; contact the school administrator before deleting or reinstalling the app.");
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
        SpannableStringBuilder text = new SpannableStringBuilder(sectionHeading("Learners — tap a learner name for cached details", query));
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
            text.append("• ");
            int nameStart = text.length();
            text.append(fullName);
            int nameEnd = text.length();
            text.setSpan(new ClickableSpan() {
                @Override public void onClick(View widget) { showLearnerDetail(row); }
                @Override public void updateDrawState(TextPaint drawState) {
                    super.updateDrawState(drawState);
                    drawState.setColor(0xff174b78);
                    drawState.setUnderlineText(true);
                }
            }, nameStart, nameEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.append(" — ").append(gradeName);
            String streamId = row.optString("streamId", "");
            if (!streamId.isEmpty()) text.append(" / ").append(streamName);
            if ("archived".equals(row.optString("status"))) text.append(" (archived)");
            text.append('\n');
            count++;
        }
        if (count == 0) text.append("No learner rows in the cached snapshot.");
        else if (hasMore) text.append("… additional matching learners are saved; refine your search to narrow the list.");
        learnerPreview.setMovementMethod(LinkMovementMethod.getInstance());
        learnerPreview.setLinksClickable(true);
        learnerPreview.setText(text);
    }

    private void showLearnerDetail(JSONObject learner) {
        if (cachedSnapshot == null) return;
        String learnerId = learner.optString("id", "");
        Map<String, String> grades = nameMap(cachedSnapshot.optJSONArray("grades"));
        Map<String, String> streams = nameMap(cachedSnapshot.optJSONArray("streams"));
        Map<String, String> subjects = nameMap(cachedSnapshot.optJSONArray("subjects"));
        Map<String, String> exams = nameMap(cachedSnapshot.optJSONArray("exams"));
        Map<String, String> years = nameMap(cachedSnapshot.optJSONArray("academicYears"));
        Map<String, String> terms = nameMap(cachedSnapshot.optJSONArray("terms"));
        StringBuilder detail = new StringBuilder("CACHED OFFLINE DETAIL · READ ONLY\nNot an official or published report card. Sync online to check for newer records.\n\n");
        detail.append("Grade: ").append(lookupName(grades, learner.optString("gradeId")))
            .append("\nStream: ").append(lookupName(streams, learner.optString("streamId")))
            .append("\nStatus: ").append(learner.optString("status", "unknown"));
        String admissionNumber = learner.optString("admissionNumber", "");
        if (!admissionNumber.isEmpty() && !"null".equals(admissionNumber)) detail.append("\nAdmission number: ").append(admissionNumber);

        appendDetailSection(detail, "Marks", cachedSnapshot.optJSONArray("marks"), learnerId, row ->
            lookupName(subjects, row.optString("subjectId")) + " · "
                + lookupName(exams, row.optString("examId")) + " · "
                + lookupName(years, row.optString("yearId")) + " / "
                + lookupName(terms, row.optString("termId")) + " · "
                + row.optString("score", "—") + " (" + row.optString("status", "unknown") + ")");
        appendDetailSection(detail, "Attendance", cachedSnapshot.optJSONArray("dailyAttendance"), learnerId, row ->
            row.optString("attendanceDate", "") + " · " + row.optString("status", "unknown"));
        appendDetailSection(detail, "Term notes", cachedSnapshot.optJSONArray("learnerTermNotes"), learnerId, row ->
            lookupName(years, row.optString("yearId")) + " / " + lookupName(terms, row.optString("termId"))
                + " · " + row.optString("daysPresent", "—") + "/" + row.optString("daysExpected", "—") + " days present"
                + (row.optString("conduct", "").isEmpty() ? "" : "\n  Conduct: " + row.optString("conduct"))
                + (row.optString("comment", "").isEmpty() ? "" : "\n  Comment: " + row.optString("comment")));
        new AlertDialog.Builder(this)
            .setTitle(learner.optString("fullName", "Learner") + " · offline detail")
            .setMessage(detail.toString())
            .setPositiveButton("Close", (dialog, which) -> dialog.dismiss())
            .show();
    }

    private interface DetailFormatter { String format(JSONObject row); }

    private void appendDetailSection(StringBuilder output, String title, JSONArray rows, String learnerId, DetailFormatter formatter) {
        output.append("\n\n").append(title).append('\n');
        int count = 0;
        for (int index = 0; rows != null && index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null || !learnerId.equals(row.optString("learnerId"))) continue;
            if (count == 100) {
                output.append("… more saved records are available in the full offline list.");
                break;
            }
            output.append("• ").append(formatter.format(row)).append('\n');
            count++;
        }
        if (count == 0) output.append("No matching cached records.\n");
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

    private void promptExportPassphrase(Uri destination) {
        if (cachedSnapshot == null) {
            Toast.makeText(this, "There is no valid offline snapshot to back up.", Toast.LENGTH_LONG).show();
            return;
        }
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (20 * getResources().getDisplayMetrics().density);
        form.setPadding(padding, padding, padding, 0);
        EditText first = passwordField("Create a backup passphrase (12+ characters)");
        EditText confirm = passwordField("Confirm the passphrase");
        form.addView(first);
        form.addView(confirm);
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("Protect offline backup")
            .setMessage("The backup is encrypted and can be restored on another phone. Keep this passphrase safe; it cannot be recovered. The pairing token is not included.")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue", null)
            .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String firstValue = first.getText().toString();
            String confirmValue = confirm.getText().toString();
            if (firstValue.length() < PortableSnapshotBackup.MIN_PASSPHRASE_CHARS || firstValue.length() > 256) {
                first.setError("Use 12 to 256 characters.");
                return;
            }
            if (!firstValue.equals(confirmValue)) {
                confirm.setError("Passphrases do not match.");
                return;
            }
            char[] passphrase = firstValue.toCharArray();
            first.setText("");
            confirm.setText("");
            dialog.dismiss();
            writeBackup(destination, passphrase);
        }));
        dialog.show();
    }

    private EditText passwordField(String hint) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint(hint);
        return input;
    }

    private void createBackupDocument() {
        if (cachedSnapshot == null) {
            Toast.makeText(this, "There is no valid offline snapshot to back up.", Toast.LENGTH_LONG).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");
        intent.putExtra(Intent.EXTRA_TITLE, "Mukuyu-Junior-School-offline-backup.mksbackup");
        try {
            startActivityForResult(intent, REQUEST_CREATE_BACKUP);
        } catch (Exception exception) {
            Toast.makeText(this, "No compatible file picker is available.", Toast.LENGTH_LONG).show();
        }
    }

    private void openBackupPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");
        try {
            startActivityForResult(intent, REQUEST_OPEN_BACKUP);
        } catch (Exception exception) {
            Toast.makeText(this, "No compatible file picker is available.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CREATE_BACKUP) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) promptExportPassphrase(data.getData());
        } else if (requestCode == REQUEST_OPEN_BACKUP && resultCode == RESULT_OK && data != null && data.getData() != null) {
            promptRestorePassphrase(data.getData());
        }
    }

    private void writeBackup(Uri destination, char[] passphrase) {
        showBackupProgress("Creating backup", "Encrypting the offline snapshot…");
        backupExecutor.execute(() -> {
            String error = null;
            byte[] bytes = null;
            try {
                String raw = store.getSnapshot();
                String savedAt = store.getSavedAt();
                if (raw == null || raw.trim().isEmpty()) throw new IOException("No offline snapshot is stored on this phone.");
                bytes = PortableSnapshotBackup.create(raw, savedAt, passphrase);
                OutputStream output = getContentResolver().openOutputStream(destination, "w");
                if (output == null) throw new IOException("The selected destination could not be opened.");
                try (OutputStream stream = output) {
                    stream.write(bytes);
                    stream.flush();
                }
            } catch (Exception exception) {
                error = exception.getMessage() == null ? "The encrypted backup could not be created." : exception.getMessage();
            } finally {
                if (bytes != null) Arrays.fill(bytes, (byte) 0);
                Arrays.fill(passphrase, '\0');
            }
            final String result = error;
            runOnUiThread(() -> {
                dismissBackupProgress();
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(this, result == null ? "Encrypted offline backup saved." : result, Toast.LENGTH_LONG).show();
            });
        });
    }

    private void promptRestorePassphrase(Uri source) {
        EditText input = passwordField("Backup passphrase");
        int padding = (int) (20 * getResources().getDisplayMetrics().density);
        input.setPadding(padding, padding, padding, padding);
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("Unlock backup")
            .setMessage("The backup is validated before use. The existing phone snapshot stays unchanged unless you confirm replacement.")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Unlock", null)
            .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String value = input.getText().toString();
            if (value.length() < PortableSnapshotBackup.MIN_PASSPHRASE_CHARS || value.length() > 256) {
                input.setError("Use the 12+ character passphrase used when creating the backup.");
                return;
            }
            char[] passphrase = value.toCharArray();
            input.setText("");
            dialog.dismiss();
            readAndValidateBackup(source, passphrase);
        }));
        dialog.show();
    }

    private void readAndValidateBackup(Uri source, char[] passphrase) {
        showBackupProgress("Checking backup", "Authenticating and validating the saved data…");
        backupExecutor.execute(() -> {
            PortableSnapshotBackup.RestoredSnapshot restored = null;
            String error = null;
            try (InputStream input = getContentResolver().openInputStream(source)) {
                if (input == null) throw new IOException("The selected backup file could not be opened.");
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int total = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > PortableSnapshotBackup.MAX_BACKUP_BYTES) throw new IOException("The selected backup is larger than the supported safety limit.");
                    output.write(buffer, 0, count);
                }
                restored = PortableSnapshotBackup.restore(output.toByteArray(), passphrase);
            } catch (Exception exception) {
                error = exception.getMessage() == null ? "The backup could not be opened or validated." : exception.getMessage();
            } finally {
                Arrays.fill(passphrase, '\0');
            }
            final PortableSnapshotBackup.RestoredSnapshot candidate = restored;
            final String result = error;
            runOnUiThread(() -> {
                dismissBackupProgress();
                if (isFinishing() || isDestroyed()) return;
                if (candidate == null) {
                    Toast.makeText(this, result, Toast.LENGTH_LONG).show();
                    return;
                }
                new AlertDialog.Builder(this)
                    .setTitle("Replace this phone's offline snapshot?")
                    .setMessage("The encrypted backup was authenticated and its records passed validation. Replace only the saved offline snapshot from "
                        + formatTimestamp(candidate.savedAt) + "? The current pairing token and any school website records will not be changed.")
                    .setNegativeButton("Keep current snapshot", null)
                    .setPositiveButton("Restore snapshot", (unused, which) -> saveRestoredSnapshot(candidate))
                    .show();
            });
        });
    }

    private void saveRestoredSnapshot(PortableSnapshotBackup.RestoredSnapshot restored) {
        showBackupProgress("Restoring backup", "Re-encrypting the validated snapshot for this phone…");
        backupExecutor.execute(() -> {
            String error = null;
            try {
                store.saveSnapshot(restored.snapshotJson, restored.savedAt);
            } catch (Exception exception) {
                error = exception.getMessage() == null ? "The restored snapshot could not be saved." : exception.getMessage();
            }
            final String result = error;
            runOnUiThread(() -> {
                dismissBackupProgress();
                if (isFinishing() || isDestroyed()) return;
                if (result == null) {
                    renderSnapshot();
                    Toast.makeText(this, "Offline snapshot restored. Sync online to refresh it; no pairing credential was restored.", Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, result, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void showBackupProgress(String title, String message) {
        dismissBackupProgress();
        backupProgress = ProgressDialog.show(this, title, message, true, false);
    }

    private void dismissBackupProgress() {
        if (backupProgress != null) {
            if (backupProgress.isShowing()) backupProgress.dismiss();
            backupProgress = null;
        }
    }

    @Override
    protected void onDestroy() {
        dismissBackupProgress();
        if (backupExecutor != null) {
            if (store != null) backupExecutor.execute(() -> store.close());
            backupExecutor.shutdown();
        } else if (store != null) {
            store.close();
        }
        super.onDestroy();
    }
}
