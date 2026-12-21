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
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.Toast;
import android.widget.TextView;
import android.text.Editable;
import android.text.TextWatcher;

import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.NativeShellActivity;
import com.mukuyujuniorschool.portal.shell.PortalUi;
import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DateFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Encrypted offline school snapshot with local mark entry and conflict-aware pending edits. */
public final class OfflineDataActivity extends Activity {
    private static final long SNAPSHOT_STALE_AFTER_MS = 30L * 60L * 1000L;
    private static final long AUTHORIZED_WORKSPACE_MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L;
    private static final int REQUEST_CREATE_BACKUP = 4104;
    private static final int REQUEST_OPEN_BACKUP = 4105;
    private static final int REQUEST_CREATE_REPORT = 4106;
    private OfflineCacheStore store;
    private TextView databaseStatusView;
    private TextView savedAtView;
    private TextView countsView;
    private TextView setupPreview;
    private TextView learnerPreview;
    private TextView marksPreview;
    private TextView attendancePreview;
    private TextView notesPreview;
    private TextView newslettersPreview;
    private TextView servicesPreview;
    private TextView feedbackPreview;
    private TextView pendingStatusView;
    private EditText searchInput;
    private JSONObject cachedSnapshot;
    private boolean authorizedWorkspaceMode;
    private String authorizedWorkspaceRaw;
    private String authorizedWorkspaceSavedAt;
    private boolean authorizedWorkspaceLoaded;
    private int authorizedWorkspaceLoadGeneration;
    private ExecutorService backupExecutor;
    private ProgressDialog backupProgress;
    private File pendingReportFile;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_offline_data);
        PortalUi.applySystemBarInsets(findViewById(R.id.offline_root));
        PortalUi.restyleText((TextView) findViewById(R.id.offline_heading), 20, 600, BrandTokens.NAVY_HEADING, true);
        restyleTree(findViewById(R.id.offline_root));
        databaseStatusView = findViewById(R.id.offline_database_status);
        savedAtView = findViewById(R.id.offline_saved_at);
        countsView = findViewById(R.id.offline_counts);
        setupPreview = findViewById(R.id.offline_setup_preview);
        learnerPreview = findViewById(R.id.offline_learners_preview);
        marksPreview = findViewById(R.id.offline_marks_preview);
        attendancePreview = findViewById(R.id.offline_attendance_preview);
        notesPreview = findViewById(R.id.offline_notes_preview);
        newslettersPreview = findViewById(R.id.offline_newsletters_preview);
        servicesPreview = findViewById(R.id.offline_school_services_preview);
        feedbackPreview = findViewById(R.id.offline_parent_feedback_preview);
        pendingStatusView = findViewById(R.id.offline_pending_status);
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
        findViewById(R.id.offline_database_health_button).setOnClickListener(view -> runDatabaseHealthCheck());
        findViewById(R.id.offline_help_button).setOnClickListener(view -> startActivity(new android.content.Intent(this, OfflineHelpActivity.class)));
        findViewById(R.id.offline_mark_entry_button).setOnClickListener(view -> openMarkEditor());
        findViewById(R.id.offline_report_button).setOnClickListener(view -> createOfflineReport());
        findViewById(R.id.offline_pending_review_button).setOnClickListener(view -> reviewPendingOperations());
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
        loadAuthorizedWorkspaceAsync();
        renderSnapshot();
    }

    /** Portal type/buttons for every inflated control on this screen. */
    private void restyleTree(View view) {
        if (view instanceof Button) {
            Button button = (Button) view;
            boolean destructive = button.getId() == R.id.offline_clear_button;
            boolean primary = button.getId() == R.id.offline_mark_entry_button
                    || button.getId() == R.id.offline_report_button;
            PortalUi.restyleButton(button, primary);
            if (destructive) {
                button.setBackground(PortalUi.roundedState(BrandTokens.BAD, 0,
                        PortalUi.RADIUS_MD, this));
                button.setTextColor(BrandTokens.WHITE);
            }
        } else if (view instanceof EditText) {
            PortalUi.styleInput((EditText) view);
        } else if (view instanceof TextView
                && view.getId() != R.id.offline_heading) {
            TextView text = (TextView) view;
            PortalUi.restyleText(text, 14, 400,
                    text.getId() == R.id.offline_saved_at
                            ? BrandTokens.NAVY_HEADING
                            : BrandTokens.MUTED_IN_CARD,
                    text.getId() == R.id.offline_saved_at);
            if (text.getId() == R.id.offline_saved_at) text.setTextSize(20);
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                restyleTree(group.getChildAt(i));
            }
        }
    }

    private void runDatabaseHealthCheck() {
        if (store == null || backupExecutor == null || backupExecutor.isShutdown()) {
            databaseStatusView.setText("Local database is unavailable. No recovery or deletion was attempted.");
            return;
        }
        databaseStatusView.setText("Running read-only local database and storage check…");
        backupExecutor.execute(() -> {
            String result = store.checkDatabaseHealth();
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) databaseStatusView.setText(result);
            });
        });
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
            pendingStatusView.setText("Pending mark status is unavailable because the local database could not be opened. No local data was erased.");
            findViewById(R.id.offline_mark_entry_button).setEnabled(false);
            findViewById(R.id.offline_report_button).setEnabled(false);
            findViewById(R.id.offline_pending_review_button).setEnabled(false);
            return;
        }
        try {
            findViewById(R.id.offline_backup_button).setEnabled(true);
            findViewById(R.id.offline_restore_button).setEnabled(true);
            String actorId = authorizedWorkspaceRaw == null ? "" : new JSONObject(authorizedWorkspaceRaw).optString("actorId", "");
            String raw = actorId.isEmpty() ? null : store.getSnapshotForActor(actorId);
            String savedAt = actorId.isEmpty() ? null : store.getSavedAtForActor(actorId);
            authorizedWorkspaceMode = false;
            String authorizedWorkspace = authorizedWorkspaceRaw;
            if (authorizedWorkspace != null && isAuthorizedWorkspaceFresh(authorizedWorkspaceSavedAt)) {
                JSONObject payload = new JSONObject(authorizedWorkspace);
                String portalSavedAt = authorizedWorkspaceSavedAt;
                if (shouldPreferAuthorizedWorkspace(raw == null || raw.trim().isEmpty(), portalSavedAt, savedAt)) {
                    JSONObject portalSnapshot = payload.optJSONObject("offlineSnapshot");
                    if (portalSnapshot == null) throw new IllegalStateException("The supported read-only portal snapshot is missing.");
                    raw = portalSnapshot.toString();
                    savedAt = portalSavedAt;
                    authorizedWorkspaceMode = true;
                    JSONObject workspace = payload.optJSONObject("workspace");
                    JSONObject account = workspace == null ? null : workspace.optJSONObject("me");
                    String accountLabel = account == null ? "signed-in account" : account.optString("fullName", "signed-in account")
                        + " · " + account.optString("role", "account");
                    savedAtView.setText("Signed-in portal data · " + accountLabel
                        + "\nDownloaded: " + formatTimestamp(savedAt)
                        + "\nLimited read-only cache: academic record groups plus separately saved newsletter, School Services and Parent feedback responses when available. These previews do not make every portal tab or action work offline. Daily attendance and other independent live-API data may be missing. Reconnect to refresh authorization.");
                }
            }
            if (raw == null || raw.trim().isEmpty()) {
                cachedSnapshot = null;
                searchInput.setEnabled(false);
                authorizedWorkspaceMode = false;
                if (authorizedWorkspace != null && !isAuthorizedWorkspaceFresh(authorizedWorkspaceSavedAt)) {
                    savedAtView.setText("The signed-in portal cache is older than 7 days and was not opened. Its encrypted bytes were preserved; reconnect and sign in to refresh authorization.\nLast saved: "
                        + formatTimestamp(authorizedWorkspaceSavedAt));
                } else if (!authorizedWorkspaceLoaded) {
                    savedAtView.setText("Checking the encrypted signed-in portal cache…" + syncMetadataSummary());
                } else {
                    savedAtView.setText("No offline snapshot is stored on this phone yet." + syncMetadataSummary());
                }
                refreshPendingStatus();
                findViewById(R.id.offline_mark_entry_button).setEnabled(false);
                findViewById(R.id.offline_report_button).setEnabled(false);
                findViewById(R.id.offline_backup_button).setEnabled(true);
                findViewById(R.id.offline_restore_button).setEnabled(true);
                countsView.setText("Sign in online to prepare the encrypted, role-authorized portal cache. Enrolled mark editing requires the separate approved edit snapshot and server authorization.");
                setupPreview.setText("No cached academic setup records.");
                learnerPreview.setText("No cached learner records.");
                marksPreview.setText("No cached marks.");
                attendancePreview.setText("No cached attendance.");
                notesPreview.setText("No cached learner term notes.");
                clearModulePreviews("No authorized module snapshot is available on this phone.");
                return;
            }
            JSONObject snapshot = new JSONObject(raw);
            OfflineSnapshotValidator.validate(snapshot);
            cachedSnapshot = snapshot;
            searchInput.setEnabled(true);
            String localEnrollmentToken = store.getToken();
            findViewById(R.id.offline_mark_entry_button).setEnabled(!authorizedWorkspaceMode && localEnrollmentToken != null && !localEnrollmentToken.isEmpty());
            findViewById(R.id.offline_report_button).setEnabled(true);
            if (!authorizedWorkspaceMode) {
                savedAtView.setText("Last downloaded: " + formatTimestamp(savedAt)
                    + "\n" + formatSnapshotFreshness(savedAt)
                    + syncMetadataSummary());
            }
            findViewById(R.id.offline_backup_button).setEnabled(!authorizedWorkspaceMode);
            findViewById(R.id.offline_restore_button).setEnabled(!authorizedWorkspaceMode);
            String[] entities = {"grades", "streams", "subjects", "exams", "academicYears", "terms", "termDates", "gradingBands", "learners", "marks", "dailyAttendance", "learnerTermNotes"};
            StringBuilder counts = new StringBuilder(authorizedWorkspaceMode
                ? "Session-authorized read-only cached record totals\n"
                : "Paired offline snapshot record totals\n");
            for (String entity : entities) {
                JSONArray rows = snapshot.optJSONArray(entity);
                counts.append(label(entity)).append(": ").append(rows == null ? 0 : rows.length()).append('\n');
            }
            countsView.setText(counts.toString().trim());
            if (authorizedWorkspaceMode) countsView.append("\nDaily attendance is not returned by getWorkspace; zero means not cached, not no absences. Module previews cover only separately cached responses, not full tab navigation or server-only actions. Independent live-API data may be unavailable offline.");
            renderRecords(snapshot, searchInput.getText().toString());
            renderModulePreviews();
            refreshPendingStatus();
        } catch (Exception exception) {
            cachedSnapshot = null;
            authorizedWorkspaceMode = false;
            searchInput.setEnabled(false);
            savedAtView.setText("The saved offline snapshot could not be opened securely.");
            countsView.setText("Try syncing again while online. The saved data was not automatically cleared; contact the school administrator before deleting or reinstalling the app.");
            setupPreview.setText("Cached academic setup unavailable. Sync again while online.");
            learnerPreview.setText("Cached learner data unavailable.");
            marksPreview.setText("Cached marks unavailable.");
            attendancePreview.setText("Cached attendance unavailable.");
            notesPreview.setText("Cached term notes unavailable.");
            pendingStatusView.setText("Pending mark status could not be opened securely. The saved queue was not cleared.");
            findViewById(R.id.offline_mark_entry_button).setEnabled(false);
            findViewById(R.id.offline_report_button).setEnabled(false);
            findViewById(R.id.offline_backup_button).setEnabled(true);
            findViewById(R.id.offline_restore_button).setEnabled(true);
        }
    }

    private void loadAuthorizedWorkspaceAsync() {
        if (store == null || backupExecutor == null || backupExecutor.isShutdown()) {
            authorizedWorkspaceLoaded = true;
            return;
        }
        final int generation = ++authorizedWorkspaceLoadGeneration;
        backupExecutor.execute(() -> {
            String raw = null;
            String savedAt = null;
            try {
                raw = store.getAuthorizedWorkspace();
                savedAt = store.getAuthorizedWorkspaceSavedAt();
            } catch (Exception exception) {
                android.util.Log.w("MukuyuOffline", "Encrypted Workspace cache could not be opened ("
                    + exception.getClass().getSimpleName() + ").");
            }
            final String loadedRaw = raw;
            final String loadedAt = savedAt;
            runOnUiThread(() -> {
                if (generation != authorizedWorkspaceLoadGeneration || isFinishing() || isDestroyed()) return;
                authorizedWorkspaceRaw = loadedRaw;
                authorizedWorkspaceSavedAt = loadedAt;
                authorizedWorkspaceLoaded = true;
                renderSnapshot();
            });
        });
    }

    private boolean isAuthorizedWorkspaceFresh(String savedAt) {
        if (savedAt == null || savedAt.trim().isEmpty()) return false;
        try {
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            format.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            format.setLenient(false);
            Date parsed = format.parse(savedAt);
            if (parsed == null) return false;
            long age = System.currentTimeMillis() - parsed.getTime();
            return age >= -5L * 60L * 1000L && age <= AUTHORIZED_WORKSPACE_MAX_AGE_MS;
        } catch (ParseException exception) {
            return false;
        }
    }

    /** Select the account-authorized read cache without coupling it to the separate paired edit queue. */
    static boolean shouldPreferAuthorizedWorkspace(boolean pairedSnapshotMissing, String authorizedSavedAt, String pairedSavedAt) {
        if (pairedSnapshotMissing) return true;
        return authorizedSavedAt != null && !authorizedSavedAt.trim().isEmpty()
            && (pairedSavedAt == null || pairedSavedAt.trim().isEmpty() || authorizedSavedAt.compareTo(pairedSavedAt) > 0);
    }

    private String syncMetadataSummary() {
        String successfulAt = store.getLastSuccessfulSyncAt();
        String attemptAt = store.getLastSyncAttemptAt();
        String status = store.getLastSyncStatus();
        String statusText;
        if ("in_progress".equals(status)) statusText = "Most recent attempt was interrupted or is still in progress.";
        else if ("failed".equals(status)) statusText = "Most recent sync attempt failed; saved records and earlier successful-sync time were kept.";
        else if ("completed_with_pending".equals(status)) statusText = "Server response was saved, but local changes remain pending or conflicted; this is not a fully synchronized state.";
        else if ("completed".equals(status)) statusText = "Most recent sync completed with no pending local changes.";
        else statusText = "No sync attempt has been recorded.";
        return "\nLast fully successful sync: " + (successfulAt == null ? "none recorded" : formatTimestamp(successfulAt))
            + "\nLatest sync attempt: " + (attemptAt == null ? "none recorded" : formatTimestamp(attemptAt))
            + "\n" + statusText;
    }

    private void clearModulePreviews(String message) {
        if (newslettersPreview != null) newslettersPreview.setText("Newsletters\n" + message);
        if (servicesPreview != null) servicesPreview.setText("School Services\n" + message);
        if (feedbackPreview != null) feedbackPreview.setText("Parent feedback\n" + message);
    }

    private void renderModulePreviews() {
        if (store == null || !authorizedWorkspaceMode || authorizedWorkspaceRaw == null) {
            clearModulePreviews("No authorized module snapshot is available on this phone.");
            return;
        }
        try {
            String actorId = new JSONObject(authorizedWorkspaceRaw).optString("actorId", "");
            newslettersPreview.setText(formatCommunicationPreview(actorId));
            servicesPreview.setText(formatServicesPreview(actorId));
            feedbackPreview.setText(formatFeedbackPreview(actorId));
        } catch (Exception exception) {
            clearModulePreviews("The module snapshot could not be validated; stored data was preserved.");
        }
    }

    private String formatCommunicationPreview(String actorId) throws Exception {
        StringBuilder text = new StringBuilder("Newsletters · cached family inbox and sent history\n");
        appendMessages(text, store.getAuthorizedModule(actorId, "newsletters_inbox", AUTHORIZED_WORKSPACE_MAX_AGE_MS), "Family inbox");
        appendMessages(text, store.getAuthorizedModule(actorId, "newsletters_sent", AUTHORIZED_WORKSPACE_MAX_AGE_MS), "Sent by you");
        return text.toString();
    }

    private void appendMessages(StringBuilder text, String raw, String label) throws Exception {
        if (raw == null) return;
        JSONObject envelope = new JSONObject(raw);
        text.append("\n").append(label).append(" · saved ").append(formatTimestamp(envelope.optString("savedAt"))).append('\n');
        JSONArray rows = envelope.optJSONArray("data");
        for (int i = 0; rows != null && i < rows.length() && i < 100; i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            text.append("• ").append(row.optString("title", "Newsletter")).append(" · ")
                .append(row.optString("scopeLabel", "")).append(" · ").append(row.optString("createdAt", "")).append('\n')
                .append(row.optString("body", "")).append("\n\n");
        }
    }

    private String formatServicesPreview(String actorId) throws Exception {
        String raw = store.getAuthorizedModule(actorId, "school_services_latest", AUTHORIZED_WORKSPACE_MAX_AGE_MS);
        if (raw == null) return "School Services\nNo cached service data. Open School Services online once to save records visible to this account.";
        JSONObject envelope = new JSONObject(raw);
        JSONObject data = envelope.optJSONObject("data");
        if (data == null) return "School Services\nThe saved service response is unavailable.";
        StringBuilder text = new StringBuilder("School Services · saved ").append(formatTimestamp(envelope.optString("savedAt")))
            .append(" · date ").append(data.optString("date", "")).append('\n');
        appendSimpleRows(text, data.optJSONArray("events"), "Events", "title", "eventDate", "details");
        appendSimpleRows(text, data.optJSONArray("homework"), "Homework", "title", "dueDate", "instructions");
        appendSimpleRows(text, data.optJSONArray("meetings"), "Meeting requests", "topic", "status", "staffResponse");
        text.append("Attendance records: ").append(length(data.optJSONArray("attendance")))
            .append(" · role-scoped learner records: ").append(length(data.optJSONArray("learners")))
            .append("\nConfidential guardian, emergency, learner-support and audit fields remain encrypted in Room and are not rendered in this general preview.\n");
        return text.toString();
    }

    private void appendSimpleRows(StringBuilder text, JSONArray rows, String label, String title, String date, String body) {
        text.append('\n').append(label).append(" (").append(length(rows)).append(")\n");
        for (int i = 0; rows != null && i < rows.length() && i < 100; i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            text.append("• ").append(row.optString(title, "")).append(" · ").append(row.optString(date, "")).append('\n');
            String detail = row.optString(body, "");
            if (!detail.isEmpty()) text.append(detail).append('\n');
        }
    }

    private String formatFeedbackPreview(String actorId) throws Exception {
        String raw = store.getAuthorizedModule(actorId, "parent_feedback", AUTHORIZED_WORKSPACE_MAX_AGE_MS);
        if (raw == null) return "Parent feedback\nNo cached feedback. Open the inbox online once to save messages authorized for this staff account.";
        JSONObject envelope = new JSONObject(raw);
        JSONArray rows = envelope.optJSONArray("data");
        StringBuilder text = new StringBuilder("Parent feedback · saved ").append(formatTimestamp(envelope.optString("savedAt")))
            .append(" · ").append(length(rows)).append(" authorized message(s)\n");
        for (int i = 0; rows != null && i < rows.length() && i < 100; i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            text.append("• ").append(row.optString("learnerName", "Learner")).append(" · ")
                .append(row.optString("parentName", "Parent")).append(" · ").append(row.optString("status", "")).append('\n')
                .append(row.optString("message", "")).append('\n');
            String reply = row.optString("staffReply", "");
            if (!reply.isEmpty()) text.append("School reply: ").append(reply).append('\n');
            text.append('\n');
        }
        return text.toString();
    }

    private int length(JSONArray rows) { return rows == null ? 0 : rows.length(); }

    private void renderRecords(JSONObject snapshot, String searchText) {
        String query = searchText == null ? "" : searchText.trim().toLowerCase(Locale.ROOT);
        renderAcademicSetup(snapshot, query);
        renderLearners(snapshot, query);
        renderMarks(snapshot, query);
        renderAttendance(snapshot, query);
        renderNotes(snapshot, query);
    }

    private static final class RecordChoice {
        final String id;
        final String label;
        RecordChoice(String id, String label) { this.id = id; this.label = label; }
        @Override public String toString() { return label; }
    }

    private void refreshPendingStatus() {
        if (store == null || pendingStatusView == null) return;
        try {
            List<OfflineCacheStore.PendingOperation> operations = store.getPendingOperations();
            int conflicts = 0;
            for (OfflineCacheStore.PendingOperation operation : operations) {
                if (OfflineCacheStore.OP_CONFLICT.equals(operation.status)) conflicts++;
            }
            int pending = operations.size() - conflicts;
            if (operations.isEmpty()) pendingStatusView.setText("No local mark changes are pending. Tap Sync on the main screen to check for newer school records.");
            else pendingStatusView.setText("" + operations.size() + " mark change(s) are saved on this phone · " + pending
                + " awaiting server acceptance · " + conflicts + " conflict(s) need your choice. These are not yet confirmed by the school database.");
            findViewById(R.id.offline_pending_review_button).setEnabled(!operations.isEmpty());
            String token = store.getToken();
            findViewById(R.id.offline_mark_entry_button).setEnabled(!authorizedWorkspaceMode && cachedSnapshot != null && token != null && !token.isEmpty());
        } catch (Exception exception) {
            pendingStatusView.setText("Pending mark status could not be decrypted. Do not clear or reinstall the app; contact the school administrator.");
            findViewById(R.id.offline_pending_review_button).setEnabled(false);
            findViewById(R.id.offline_mark_entry_button).setEnabled(false);
        }
    }

    private List<RecordChoice> recordChoices(JSONArray rows, String idField, String labelField, boolean activeOnly) {
        List<RecordChoice> choices = new ArrayList<>();
        for (int index = 0; rows != null && index < rows.length(); index++) {
            JSONObject row = rows.optJSONObject(index);
            if (row == null || (activeOnly && !"active".equals(row.optString("status")))) continue;
            String id = row.optString(idField, "");
            String label = row.optString(labelField, id);
            if (!id.isEmpty()) choices.add(new RecordChoice(id, label));
        }
        return choices;
    }

    private Spinner addRecordSpinner(LinearLayout form, String label, List<RecordChoice> choices) {
        TextView title = PortalUi.filterLabel(this, label);
        title.setPadding(0, dp(12), 0, dp(4));
        form.addView(title);
        Spinner spinner = new Spinner(this);
        PortalUi.styleSpinner(spinner);
        spinner.setAdapter(PortalUi.spinnerAdapter(this, choices));
        form.addView(spinner);
        return spinner;
    }

    private RecordChoice selected(Spinner spinner) {
        Object choice = spinner.getSelectedItem();
        return choice instanceof RecordChoice ? (RecordChoice) choice : null;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void openMarkEditor() {
        if (authorizedWorkspaceMode) {
            Toast.makeText(this, "The signed-in portal cache is read-only. Offline mark edits require the separate approved offline snapshot.", Toast.LENGTH_LONG).show();
            return;
        }
        if (store == null || cachedSnapshot == null) {
            Toast.makeText(this, "Sync and save an approved school snapshot before entering marks.", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            String token = store.getToken();
            if (token == null || token.isEmpty()) {
                Toast.makeText(this, "This phone must be enrolled automatically after an authorized online sign-in before marks can be queued.", Toast.LENGTH_LONG).show();
                return;
            }
        } catch (Exception exception) {
            Toast.makeText(this, "Secure enrollment storage is unavailable. No local change was made.", Toast.LENGTH_LONG).show();
            return;
        }
        List<RecordChoice> learners = recordChoices(cachedSnapshot.optJSONArray("learners"), "id", "fullName", true);
        List<RecordChoice> subjects = recordChoices(cachedSnapshot.optJSONArray("subjects"), "id", "name", false);
        List<RecordChoice> exams = recordChoices(cachedSnapshot.optJSONArray("exams"), "id", "name", false);
        List<RecordChoice> years = recordChoices(cachedSnapshot.optJSONArray("academicYears"), "id", "name", false);
        List<RecordChoice> terms = recordChoices(cachedSnapshot.optJSONArray("terms"), "id", "name", false);
        if (learners.isEmpty() || subjects.isEmpty() || exams.isEmpty() || years.isEmpty() || terms.isEmpty()) {
            Toast.makeText(this, "The cached snapshot needs active learners, subjects, exams, years and terms before marks can be entered.", Toast.LENGTH_LONG).show();
            return;
        }

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(20);
        form.setPadding(padding, dp(8), padding, 0);
        Spinner learnerSpinner = addRecordSpinner(form, "Active learner", learners);
        Spinner subjectSpinner = addRecordSpinner(form, "Subject", subjects);
        Spinner examSpinner = addRecordSpinner(form, "Examination", exams);
        Spinner yearSpinner = addRecordSpinner(form, "Academic year", years);
        Spinner termSpinner = addRecordSpinner(form, "Term", terms);
        TextView help = new TextView(this);
        help.setText("Only numeric marks from 0 to 100 with status ‘recorded’ are entered here. The saved change is local and pending until the server confirms it.");
        help.setTextColor(BrandTokens.MUTED_IN_CARD);
        help.setTypeface(PortalUi.sans(this, 400));
        help.setTextSize(14);
        help.setPadding(0, dp(10), 0, dp(6));
        form.addView(help);
        EditText scoreInput = new EditText(this);
        PortalUi.styleInput(scoreInput);
        scoreInput.setSingleLine(true);
        scoreInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        scoreInput.setHint("Mark (0–100)");
        form.addView(scoreInput);
        TextView currentMarkHint = new TextView(this);
        currentMarkHint.setTextColor(0xff4d5b66);
        form.addView(currentMarkHint);

        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("Offline examination mark")
            .setMessage("This device uses account-bound automatic enrollment. Changes are attributed to the enrolled account when the server accepts them.")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save locally", null)
            .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            RecordChoice learner = selected(learnerSpinner);
            RecordChoice subject = selected(subjectSpinner);
            RecordChoice exam = selected(examSpinner);
            RecordChoice year = selected(yearSpinner);
            RecordChoice term = selected(termSpinner);
            String scoreText = scoreInput.getText().toString().trim();
            if (learner == null || subject == null || exam == null || year == null || term == null) {
                Toast.makeText(this, "Select the learner, subject, examination, year and term.", Toast.LENGTH_LONG).show();
                return;
            }
            if (!scoreText.matches("\\d{1,3}")) {
                scoreInput.setError("Enter a whole number from 0 to 100.");
                return;
            }
            try {
                JSONObject mark = OfflineMarkChange.buildRecordedMark(cachedSnapshot, learner.id, subject.id,
                    exam.id, year.id, term.id, Integer.parseInt(scoreText));
                JSONObject old = OfflineMarkChange.findByKey(cachedSnapshot.optJSONArray("marks"), OfflineMarkChange.recordKey(mark));
                if (old != null && !"recorded".equals(old.optString("status"))) {
                    Toast.makeText(this, "This mark has status ‘" + old.optString("status") + "’. Only recorded marks may be changed in this editor.", Toast.LENGTH_LONG).show();
                    return;
                }
                store.saveOfflineMark(mark);
                // Queue a sync immediately when this mark is saved while online. If the phone is
                // offline, WorkManager keeps the request until the network constraint is met.
                try {
                    OfflineSyncWorker.schedule(getApplicationContext());
                } catch (Exception schedulingError) {
                    android.util.Log.w("MukuyuOffline", "Mark was saved locally, but automatic sync could not be scheduled.", schedulingError);
                }
                dialog.dismiss();
                renderSnapshot();
                Toast.makeText(this, "Mark saved securely on this phone. It is pending until the school server confirms it; automatic sync has been requested.", Toast.LENGTH_LONG).show();
            } catch (Exception exception) {
                String message = exception.getMessage() == null ? "The mark could not be saved. No local data was erased." : exception.getMessage();
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            }
        }));
        AdapterView.OnItemSelectedListener selectionListener = new AdapterView.OnItemSelectedListener() {
            @Override public void onNothingSelected(AdapterView<?> parent) { }
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                updateSelectedMark(scoreInput, currentMarkHint, learnerSpinner, subjectSpinner, examSpinner, yearSpinner, termSpinner);
            }
        };
        learnerSpinner.setOnItemSelectedListener(selectionListener);
        subjectSpinner.setOnItemSelectedListener(selectionListener);
        examSpinner.setOnItemSelectedListener(selectionListener);
        yearSpinner.setOnItemSelectedListener(selectionListener);
        termSpinner.setOnItemSelectedListener(selectionListener);
        dialog.show();
        updateSelectedMark(scoreInput, currentMarkHint, learnerSpinner, subjectSpinner, examSpinner, yearSpinner, termSpinner);
    }

    private void createOfflineReport() {
        if (cachedSnapshot == null) {
            Toast.makeText(this, "No cached academic records are available for a report PDF.", Toast.LENGTH_LONG).show();
            return;
        }
        if (backupExecutor == null || backupExecutor.isShutdown()) return;
        findViewById(R.id.offline_report_button).setEnabled(false);
        backupExecutor.execute(() -> {
            File generated = new File(getCacheDir(), "mukuyu-cached-report-cards.pdf");
            String error = null;
            try {
                OfflineReportPdfGenerator.write(generated, cachedSnapshot);
            } catch (Exception exception) {
                error = exception.getMessage() == null ? "The cached report PDF could not be prepared." : exception.getMessage();
            }
            String finalError = error;
            runOnUiThread(() -> {
                findViewById(R.id.offline_report_button).setEnabled(true);
                if (finalError != null) {
                    Toast.makeText(this, finalError, Toast.LENGTH_LONG).show();
                    return;
                }
                pendingReportFile = generated;
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("application/pdf");
                intent.putExtra(Intent.EXTRA_TITLE, "Mukuyu-cached-report-cards.pdf");
                try {
                    startActivityForResult(intent, REQUEST_CREATE_REPORT);
                } catch (Exception exception) {
                    generated.delete();
                    pendingReportFile = null;
                    Toast.makeText(this, "No file picker is available for the report PDF.", Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void savePendingReport(Uri target) {
        File source = pendingReportFile;
        pendingReportFile = null;
        if (source == null || !source.exists()) return;
        try (FileInputStream input = new FileInputStream(source); OutputStream output = getContentResolver().openOutputStream(target, "w")) {
            if (output == null) throw new IOException("No output stream");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            output.flush();
            source.delete();
            Toast.makeText(this, "Cached report cards saved as a PDF.", Toast.LENGTH_LONG).show();
        } catch (Exception exception) {
            Toast.makeText(this, "The cached report PDF could not be saved.", Toast.LENGTH_LONG).show();
        }
    }

    private void updateSelectedMark(EditText scoreInput, TextView hint, Spinner learnerSpinner,
                                   Spinner subjectSpinner, Spinner examSpinner, Spinner yearSpinner,
                                   Spinner termSpinner) {
        RecordChoice learner = selected(learnerSpinner);
        RecordChoice subject = selected(subjectSpinner);
        RecordChoice exam = selected(examSpinner);
        RecordChoice year = selected(yearSpinner);
        RecordChoice term = selected(termSpinner);
        if (learner == null || subject == null || exam == null || year == null || term == null || cachedSnapshot == null) return;
        try {
            JSONObject keyRow = OfflineMarkChange.buildRecordedMark(cachedSnapshot, learner.id, subject.id,
                exam.id, year.id, term.id, 0);
            JSONObject existing = OfflineMarkChange.findByKey(cachedSnapshot.optJSONArray("marks"), OfflineMarkChange.recordKey(keyRow));
            if (existing == null) {
                scoreInput.setText("");
                hint.setText("No mark exists for this combination; saving creates a local pending mark.");
            } else if ("recorded".equals(existing.optString("status"))) {
                scoreInput.setText(existing.optString("score", ""));
                hint.setText("Editing the saved recorded mark. The new local value remains pending until the server accepts it.");
            } else {
                scoreInput.setText("");
                hint.setText("A mark exists with status ‘" + existing.optString("status") + "’; this editor will not change that status.");
            }
        } catch (Exception exception) {
            hint.setText("This combination cannot be edited from the saved data.");
        }
    }

    private void reviewPendingOperations() {
        if (store == null) return;
        try {
            List<OfflineCacheStore.PendingOperation> operations = store.getPendingOperations();
            if (operations.isEmpty()) {
                Toast.makeText(this, "No mark changes are pending.", Toast.LENGTH_SHORT).show();
                refreshPendingStatus();
                return;
            }
            String[] labels = new String[operations.size()];
            for (int index = 0; index < operations.size(); index++) {
                OfflineCacheStore.PendingOperation operation = operations.get(index);
                JSONObject row = operation.payload.optJSONObject("data");
                String learnerName = row == null ? "Mark" : learnerName(row.optString("learnerId"));
                labels[index] = (OfflineCacheStore.OP_CONFLICT.equals(operation.status) ? "CONFLICT · " : "PENDING · ")
                    + learnerName + " · " + (row == null ? "—" : row.optString("score")) + "/100";
            }
            new AlertDialog.Builder(this).setTitle("Queued mark changes")
                .setMessage("Pending entries are not yet confirmed. Conflicts require an explicit choice.")
                .setItems(labels, (unused, which) -> showPendingOperation(operations.get(which)))
                .setPositiveButton("Close", null).show();
        } catch (Exception exception) {
            Toast.makeText(this, "The encrypted pending queue could not be opened. It was not cleared.", Toast.LENGTH_LONG).show();
        }
    }

    private String learnerName(String learnerId) {
        JSONArray learners = cachedSnapshot == null ? null : cachedSnapshot.optJSONArray("learners");
        for (int index = 0; learners != null && index < learners.length(); index++) {
            JSONObject learner = learners.optJSONObject(index);
            if (learner != null && learnerId.equals(learner.optString("id"))) return learner.optString("fullName", learnerId);
        }
        return learnerId;
    }

    private void showPendingOperation(OfflineCacheStore.PendingOperation operation) {
        JSONObject row = operation.payload.optJSONObject("data");
        StringBuilder details = new StringBuilder("Learner: ").append(row == null ? "unknown" : learnerName(row.optString("learnerId")))
            .append("\nScore: ").append(row == null ? "unknown" : row.optString("score"))
            .append("\nStatus: ").append(OfflineCacheStore.OP_CONFLICT.equals(operation.status)
                ? "Conflict — not synchronized" : "Pending — not yet accepted by the server");
        if (OfflineCacheStore.OP_CONFLICT.equals(operation.status)) {
            Object remote = operation.payload.opt("remote");
            details.append("\nWebsite value: ").append(remote instanceof JSONObject ? ((JSONObject) remote).optString("score", "—") : "mark absent/deleted");
            new AlertDialog.Builder(this).setTitle("Resolve mark conflict").setMessage(details.toString()
                + "\n\nChoose carefully. Keeping the phone value will explicitly submit it against the latest website version; using the website value discards this queued local mark.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Keep phone value", (unused, which) -> confirmConflictChoice(operation, true))
                .setNeutralButton("Use website value", (unused, which) -> confirmConflictChoice(operation, false))
                .show();
        } else {
            new AlertDialog.Builder(this).setTitle("Pending mark change").setMessage(details.toString()
                + "\n\nTap Sync on the main screen when this phone is online. The change remains local until server acceptance.")
                .setPositiveButton("Close", null).show();
        }
    }

    private void confirmConflictChoice(OfflineCacheStore.PendingOperation operation, boolean keepPhone) {
        String choice = keepPhone ? "Keep the phone mark and submit it against the latest website version?" : "Discard this phone's queued mark and use the website value (or delete it locally if the website deleted it)?";
        new AlertDialog.Builder(this).setTitle("Confirm conflict choice").setMessage(choice + " This choice does not modify the website until a later successful sync.")
            .setNegativeButton("Go back", null)
            .setPositiveButton("Confirm choice", (unused, which) -> {
                try {
                    store.resolveMarkConflict(operation.id, keepPhone);
                    renderSnapshot();
                    Toast.makeText(this, keepPhone ? "Phone version queued against the latest server value. Sync to submit." : "Website version adopted locally.", Toast.LENGTH_LONG).show();
                } catch (Exception exception) {
                    Toast.makeText(this, "Conflict was not changed. The saved local version remains available.", Toast.LENGTH_LONG).show();
                }
            }).show();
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
        StringBuilder detail = new StringBuilder("CACHED OFFLINE DETAIL\nNot an official or published report card. Marks can be edited from the mark-entry control; sync online to check newer records.\n\n");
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
        Map<String, String> pendingStates = new HashMap<>();
        try {
            if (store != null) for (OfflineCacheStore.PendingOperation operation : store.getPendingOperations()) {
                JSONObject local = operation.payload.optJSONObject("data");
                if (local != null) pendingStates.put(OfflineMarkChange.recordKey(local),
                    OfflineCacheStore.OP_CONFLICT.equals(operation.status) ? "CONFLICT" : "PENDING");
            }
        } catch (Exception ignored) {
            pendingStates.clear();
        }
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
            String localState = "";
            try {
                String savedState = pendingStates.get(OfflineMarkChange.recordKey(row));
                localState = savedState == null ? "" : savedState;
            }
            catch (Exception ignored) { /* Invalid cached mark remains subject to snapshot validation. */ }
            if (!matchesSearch(query, learnerName, subjectName, examName, score, status, localState)) continue;
            if (count == 200) { hasMore = true; break; }
            text.append("• ").append(lookupName(learners, learnerId))
                .append(" — ").append(subjectName)
                .append(" / ").append(examName)
                .append(": ").append(score)
                .append(" (").append(status).append(")")
                .append(localState.isEmpty() ? "" : " · " + localState)
                .append('\n');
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
            .setMessage("This removes the encrypted signed-in portal cache, account-bound snapshot, Android offline authorization token, and any unsynchronized mark changes from this phone. Unsynchronized edits will be lost and cannot be recovered from the school website. This does not delete website or Neon records.")
            .setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss())
            .setPositiveButton("Delete local data", (dialog, which) -> {
                try {
                    store.forgetAll();
                    authorizedWorkspaceLoadGeneration++;
                    authorizedWorkspaceRaw = null;
                    authorizedWorkspaceSavedAt = null;
                    authorizedWorkspaceLoaded = true;
                    cachedSnapshot = null;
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
            .setMessage("The backup is encrypted and can be restored on another phone. Keep this passphrase safe; it cannot be recovered. The offline authorization token is not included.")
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
        PortalUi.styleInput(input);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint(hint);
        return input;
    }

    private void createBackupDocument() {
        if (store != null && store.hasPendingOperations()) {
            Toast.makeText(this, "Resolve or synchronize pending mark changes first. This snapshot-only backup cannot carry an unaccepted edit queue.", Toast.LENGTH_LONG).show();
            return;
        }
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
        if (store != null && store.hasPendingOperations()) {
            Toast.makeText(this, "Resolve or synchronize pending mark changes before restoring a snapshot. Your queued edits were not changed.", Toast.LENGTH_LONG).show();
            return;
        }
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
        if (requestCode == REQUEST_CREATE_REPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) savePendingReport(data.getData());
            else {
                if (pendingReportFile != null) pendingReportFile.delete();
                pendingReportFile = null;
            }
        } else if (requestCode == REQUEST_CREATE_BACKUP) {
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
                String actorId = authorizedWorkspaceRaw == null ? "" : new JSONObject(authorizedWorkspaceRaw).optString("actorId", "");
                String raw = actorId.isEmpty() ? null : store.getSnapshotForActor(actorId);
                String savedAt = actorId.isEmpty() ? null : store.getSavedAtForActor(actorId);
                String actorHash = actorId.isEmpty() ? null : store.getCurrentAuthorizedActorHash();
                if ((raw == null || raw.trim().isEmpty()) && authorizedWorkspaceRaw != null) {
                    JSONObject workspaceEnvelope = new JSONObject(authorizedWorkspaceRaw);
                    JSONObject embedded = workspaceEnvelope.optJSONObject("offlineSnapshot");
                    if (embedded != null) {
                        raw = embedded.toString();
                        savedAt = authorizedWorkspaceSavedAt;
                    }
                }
                if (raw == null || raw.trim().isEmpty()) throw new IOException("No offline snapshot is stored on this phone.");
                if (actorHash == null) throw new IOException("A verified signed-in school account is required to create an account-bound backup.");
                bytes = PortableSnapshotBackup.create(raw, savedAt, actorHash, passphrase);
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
                if (candidate.actorHash == null) {
                    Toast.makeText(this, "This older backup has no verifiable school-account binding. It was not restored and the current data is unchanged. Keep the original file; sign in under its original school account and create a new account-bound backup.", Toast.LENGTH_LONG).show();
                    return;
                }
                try {
                    String currentActorHash = store.getCurrentAuthorizedActorHash();
                    if (currentActorHash == null || !candidate.actorHash.equals(currentActorHash)) {
                        Toast.makeText(this, "This backup belongs to a different or unverified school account. The current offline snapshot was not changed.", Toast.LENGTH_LONG).show();
                        return;
                    }
                } catch (Exception exception) {
                    Toast.makeText(this, "The signed-in account could not be verified. The current offline snapshot was not changed.", Toast.LENGTH_LONG).show();
                    return;
                }
                new AlertDialog.Builder(this)
                    .setTitle("Replace this phone's offline snapshot?")
                    .setMessage("The encrypted backup and school-account binding were authenticated and its records passed validation. Replace only the saved offline snapshot from "
                        + formatTimestamp(candidate.savedAt) + "? The current offline authorization token and any school website records will not be changed.")
                    .setNegativeButton("Keep current snapshot", null)
                    .setPositiveButton("Restore snapshot", (unused, which) -> saveRestoredSnapshot(candidate))
                    .show();
            });
        });
    }

    private void saveRestoredSnapshot(PortableSnapshotBackup.RestoredSnapshot restored) {
        if (store != null && store.hasPendingOperations()) {
            Toast.makeText(this, "Restore cancelled: pending mark changes must be resolved first. Your local queue was preserved.", Toast.LENGTH_LONG).show();
            return;
        }
        showBackupProgress("Restoring backup", "Re-encrypting the validated snapshot for this phone…");
        backupExecutor.execute(() -> {
            String error = null;
            try {
                store.saveRestoredSnapshot(restored.snapshotJson, restored.savedAt, restored.actorHash);
            } catch (Exception exception) {
                error = exception.getMessage() == null ? "The restored snapshot could not be saved." : exception.getMessage();
            }
            final String result = error;
            runOnUiThread(() -> {
                dismissBackupProgress();
                if (isFinishing() || isDestroyed()) return;
                if (result == null) {
                    renderSnapshot();
                    Toast.makeText(this, "Offline snapshot restored. Sync online to refresh it; no device authorization was restored.", Toast.LENGTH_LONG).show();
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

    @Override
    protected void onResume() {
        super.onResume();
        if (store != null) renderSnapshot();
    }
}
