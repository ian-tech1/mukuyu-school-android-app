package com.mukuyujuniorschool.portal.structured.importer;

/**
 * Tranche 2 (A3) legacy import into the structured database. INERT and
 * flag-gated: nothing in production calls this yet. Legacy cache/queue
 * rows are read only and never deleted or rewritten by the importer;
 * "marked migrated" is recorded in structured legacy_import_state and in
 * each outbox row's origin/legacy payload, because legacy tables have no
 * marker column and adding one would change the legacy schema.
 */

import com.mukuyujuniorschool.portal.LocalFirstOperationEntity;
import com.mukuyujuniorschool.portal.OfflinePendingOperationEntity;
import com.mukuyujuniorschool.portal.structured.AcademicYearEntity;
import com.mukuyujuniorschool.portal.structured.DailyAttendanceEntity;
import com.mukuyujuniorschool.portal.structured.ExamEntity;
import com.mukuyujuniorschool.portal.structured.GradeEntity;
import com.mukuyujuniorschool.portal.structured.GradingBandEntity;
import com.mukuyujuniorschool.portal.structured.LearnerEntity;
import com.mukuyujuniorschool.portal.structured.LearnerTermNoteEntity;
import com.mukuyujuniorschool.portal.structured.LegacyImportStateEntity;
import com.mukuyujuniorschool.portal.structured.MarkEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.OutboxOperationEntity;
import com.mukuyujuniorschool.portal.structured.StreamEntity;
import com.mukuyujuniorschool.portal.structured.SubjectEntity;
import com.mukuyujuniorschool.portal.structured.SyncMeta;
import com.mukuyujuniorschool.portal.structured.TermDateEntity;
import com.mukuyujuniorschool.portal.structured.TermEntity;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * One-way import: legacy snapshot JSON -> structured tables, Gen 1 queue
 * (offline_pending_operations) and Gen 2 queue (local_first_operations)
 * -> structured outbox (design 4.5).
 *
 * <p>Safety properties:
 * <ul>
 *   <li>Flag-gated: constructed disabled by default; run() is a no-op
 *       returning state "disabled" until enrolment wiring enables it.</li>
 *   <li>Actor match required: the legacy snapshot actor hash must equal
 *       SHA-256(enrolling account id) (same binding OfflineCacheStore
 *       uses), otherwise everything is quarantined and nothing imports
 *       under another account. Gen 2 rows for a different actor are
 *       quarantined individually.</li>
 *   <li>Deterministic UUIDv5 operation IDs + outbox INSERT OR IGNORE:
 *       re-run/resume is exactly-once, no duplicates.</li>
 *   <li>pending/conflict/failed/blocked states and error reasons are
 *       preserved (conflict -> conflicted); acknowledged rows are
 *       counted as skipped, never re-uploaded. in_flight rows import as
 *       pending (their lease cannot survive import) with the reason
 *       recorded.</li>
 *   <li>Legacy rows are never deleted or rewritten.</li>
 *   <li>Resumable: progress is recorded in legacy_import_state after
 *       each stage; an interrupted run leaves state "partial" and a
 *       re-run completes without duplicates.</li>
 * </ul>
 * Must run on a background thread (structured DB forbids main-thread
 * queries). Import is a one-way enrolment-time step: the legacy queues
 * must be frozen for the account once import completes, otherwise a
 * later legacy edit to an already-imported row would not be re-imported.
 */
public final class LegacyImporter {
    private final MukuyuNativeDatabase db;
    private final LegacyImportSource source;
    private final boolean enabled;

    public LegacyImporter(MukuyuNativeDatabase db, LegacyImportSource source, boolean enabled) {
        this.db = db;
        this.source = source;
        this.enabled = enabled;
    }

    public LegacyImportResult run(String accountId, String schoolId, String nowIso) {
        LegacyImportResult result = new LegacyImportResult();
        if (!enabled) {
            result.state = "disabled";
            result.detail = "Legacy import flag is off; nothing imported.";
            return result;
        }
        LegacyImportStateEntity state = stateRow(accountId, nowIso);
        try {
            String legacyActorHash = source.legacyActorHash();
            state.legacyActorHash = legacyActorHash;
            if (legacyActorHash != null && !legacyActorHash.equals(actorHash(accountId))) {
                result.state = "quarantined";
                result.detail = "Legacy snapshot belongs to a different account; "
                    + "quarantined, nothing imported.";
                state.state = "quarantined";
                state.detail = result.detail;
                state.updatedAt = nowIso;
                db.syncDao().upsertLegacyImportState(state);
                return result;
            }
            state.state = "in_progress";
            state.updatedAt = nowIso;
            db.syncDao().upsertLegacyImportState(state);

            String snapshotJson = source.snapshotJson();
            if (snapshotJson != null && !snapshotJson.trim().isEmpty()) {
                result.snapshotRows = importSnapshot(
                    new JSONObject(snapshotJson), accountId, schoolId, nowIso);
            }
            state.snapshotRows = result.snapshotRows;
            state.updatedAt = nowIso;
            db.syncDao().upsertLegacyImportState(state);

            importGen1(result, accountId, schoolId, nowIso);
            state.gen1Total = result.gen1Total;
            state.gen1Imported = result.gen1Imported + result.gen1AlreadyPresent;
            state.updatedAt = nowIso;
            db.syncDao().upsertLegacyImportState(state);

            importGen2(result, accountId, schoolId, nowIso);
            state.gen2Total = result.gen2Total;
            state.gen2Imported = result.gen2Imported + result.gen2AlreadyPresent;

            result.state = "completed";
            state.state = "completed";
            state.completedAt = nowIso;
            state.updatedAt = nowIso;
            state.detail = result.reconciles() ? "Counts reconcile."
                : "WARNING: counts do not reconcile.";
            db.syncDao().upsertLegacyImportState(state);
            return result;
        } catch (Exception e) {
            result.state = "partial";
            result.detail = "Import interrupted (" + e.getClass().getSimpleName()
                + "); re-run to resume. Already-imported rows will not duplicate.";
            state.state = "partial";
            state.detail = result.detail;
            state.gen1Total = result.gen1Total;
            state.gen1Imported = result.gen1Imported + result.gen1AlreadyPresent;
            state.gen2Total = result.gen2Total;
            state.gen2Imported = result.gen2Imported + result.gen2AlreadyPresent;
            state.snapshotRows = result.snapshotRows;
            state.updatedAt = nowIso;
            try { db.syncDao().upsertLegacyImportState(state); } catch (Exception ignored) { }
            return result;
        }
    }

    // ---- snapshot -------------------------------------------------------

    private int importSnapshot(JSONObject snapshot, String accountId, String schoolId, String nowIso)
            throws Exception {
        int rows = 0;
        List<GradeEntity> grades = new ArrayList<>();
        JSONArray array = snapshot.optJSONArray("grades");
        for (int i = 0; array != null && i < array.length(); i++) {
            JSONObject row = array.getJSONObject(i);
            GradeEntity e = new GradeEntity();
            e.id = row.getString("id"); e.name = row.optString("name", "");
            e.reportTitle = optNullable(row, "reportTitle");
            if (row.has("level") && !row.isNull("level")) e.level = row.getInt("level");
            grades.add(scoped(e, accountId, schoolId, nowIso));
        }
        db.structureDao().upsertGrades(grades); rows += grades.size();

        List<StreamEntity> streams = new ArrayList<>();
        array = snapshot.optJSONArray("streams");
        for (int i = 0; array != null && i < array.length(); i++) {
            JSONObject row = array.getJSONObject(i);
            StreamEntity e = new StreamEntity();
            e.id = row.getString("id"); e.gradeId = row.getString("gradeId");
            e.name = row.optString("name", ""); e.sortOrder = row.optInt("sort", 0);
            streams.add(scoped(e, accountId, schoolId, nowIso));
        }
        db.structureDao().upsertStreams(streams); rows += streams.size();

        List<SubjectEntity> subjects = new ArrayList<>();
        array = snapshot.optJSONArray("subjects");
        for (int i = 0; array != null && i < array.length(); i++) {
            JSONObject row = array.getJSONObject(i);
            SubjectEntity e = new SubjectEntity();
            e.id = row.getString("id"); e.name = row.optString("name", "");
            e.code = optNullable(row, "shortName"); e.sortOrder = row.optInt("sort", 0);
            e.isActive = true;
            subjects.add(scoped(e, accountId, schoolId, nowIso));
        }
        db.structureDao().upsertSubjects(subjects); rows += subjects.size();

        List<ExamEntity> exams = new ArrayList<>();
        array = snapshot.optJSONArray("exams");
        for (int i = 0; array != null && i < array.length(); i++) {
            JSONObject row = array.getJSONObject(i);
            ExamEntity e = new ExamEntity();
            e.id = row.getString("id"); e.name = row.optString("name", "");
            e.sortOrder = row.optInt("sort", 0); e.isActive = true;
            exams.add(scoped(e, accountId, schoolId, nowIso));
        }
        db.structureDao().upsertExams(exams); rows += exams.size();

        List<AcademicYearEntity> years = new ArrayList<>();
        array = snapshot.optJSONArray("academicYears");
        for (int i = 0; array != null && i < array.length(); i++) {
            JSONObject row = array.getJSONObject(i);
            AcademicYearEntity e = new AcademicYearEntity();
            e.id = row.getString("id"); e.name = row.optString("name", e.id);
            years.add(scoped(e, accountId, schoolId, nowIso));
        }
        db.structureDao().upsertYears(years); rows += years.size();

        List<TermEntity> terms = new ArrayList<>();
        array = snapshot.optJSONArray("terms");
        for (int i = 0; array != null && i < array.length(); i++) {
            JSONObject row = array.getJSONObject(i);
            TermEntity e = new TermEntity();
            e.id = row.getString("id"); e.name = row.optString("name", e.id);
            e.sortOrder = row.optInt("sort", 0);
            terms.add(scoped(e, accountId, schoolId, nowIso));
        }
        db.structureDao().upsertTerms(terms); rows += terms.size();

        List<TermDateEntity> termDates = new ArrayList<>();
        array = snapshot.optJSONArray("termDates");
        for (int i = 0; array != null && i < array.length(); i++) {
            JSONObject row = array.getJSONObject(i);
            TermDateEntity e = new TermDateEntity();
            e.yearId = row.getString("yearId"); e.termId = row.getString("termId");
            e.startsOn = optNullable(row, "openingDate");
            e.endsOn = optNullable(row, "closingDate");
            termDates.add(scoped(e, accountId, schoolId, nowIso));
        }
        db.structureDao().upsertTermDates(termDates); rows += termDates.size();

        List<GradingBandEntity> bands = new ArrayList<>();
        array = snapshot.optJSONArray("gradingBands");
        for (int i = 0; array != null && i < array.length(); i++) {
            JSONObject row = array.getJSONObject(i);
            GradingBandEntity e = new GradingBandEntity();
            // Legacy bands are keyed by minScore with no id; mint a stable one.
            e.id = "legacy_band_" + row.optString("minScore", "0") + "_" + row.optString("code", "");
            e.code = row.optString("code", "");
            if (row.has("minScore") && !row.isNull("minScore")) e.minScore = row.getDouble("minScore");
            e.descriptor = optNullable(row, "subjectRemark");
            bands.add(scoped(e, accountId, schoolId, nowIso));
        }
        db.structureDao().upsertGradingBands(bands); rows += bands.size();

        List<LearnerEntity> learners = new ArrayList<>();
        array = snapshot.optJSONArray("learners");
        for (int i = 0; array != null && i < array.length(); i++) {
            JSONObject row = array.getJSONObject(i);
            LearnerEntity e = new LearnerEntity();
            e.id = row.getString("id"); e.fullName = row.optString("fullName", "");
            e.admissionNumber = optNullable(row, "admissionNumber");
            e.gender = optNullable(row, "gender");
            e.gradeId = row.getString("gradeId"); e.streamId = row.getString("streamId");
            e.status = row.optString("status", "active");
            // publicCode deliberately NOT imported: it is a report-access
            // credential (design 3.1), excluded until field encryption lands.
            learners.add(scoped(e, accountId, schoolId, nowIso));
        }
        db.learnerDao().upsertLearners(learners); rows += learners.size();

        List<MarkEntity> marks = new ArrayList<>();
        array = snapshot.optJSONArray("marks");
        for (int i = 0; array != null && i < array.length(); i++) {
            marks.add(markFromJson(array.getJSONObject(i), accountId, schoolId, nowIso, "clean"));
        }
        db.marksDao().upsertMarks(marks); rows += marks.size();

        List<DailyAttendanceEntity> attendance = new ArrayList<>();
        array = snapshot.optJSONArray("dailyAttendance");
        for (int i = 0; array != null && i < array.length(); i++) {
            JSONObject row = array.getJSONObject(i);
            DailyAttendanceEntity e = new DailyAttendanceEntity();
            e.learnerId = row.getString("learnerId");
            e.attendanceDate = row.getString("attendanceDate");
            e.status = row.optString("status", "present");
            e.gradeId = optNullable(row, "gradeId"); e.streamId = optNullable(row, "streamId");
            attendance.add(scoped(e, accountId, schoolId, nowIso));
        }
        db.attendanceDao().upsertAttendance(attendance); rows += attendance.size();

        List<LearnerTermNoteEntity> notes = new ArrayList<>();
        array = snapshot.optJSONArray("learnerTermNotes");
        for (int i = 0; array != null && i < array.length(); i++) {
            JSONObject row = array.getJSONObject(i);
            LearnerTermNoteEntity e = new LearnerTermNoteEntity();
            e.learnerId = row.getString("learnerId");
            e.yearId = row.getString("yearId"); e.termId = row.getString("termId");
            // Legacy daysPresent/daysExpected/conduct have no structured
            // columns yet; comment is preserved, the rest stays in the
            // legacy snapshot until legacy retirement.
            e.classTeacherNote = optNullable(row, "comment");
            notes.add(scoped(e, accountId, schoolId, nowIso));
        }
        db.marksDao().upsertNotes(notes); rows += notes.size();
        return rows;
    }

    // ---- queues ---------------------------------------------------------

    private void importGen1(LegacyImportResult result, String accountId, String schoolId,
                            String nowIso) throws Exception {
        List<OfflinePendingOperationEntity> operations = source.gen1Operations();
        result.gen1Total = operations.size();
        for (OfflinePendingOperationEntity legacy : operations) {
            if ("acknowledged".equals(legacy.status)) { result.gen1Skipped++; continue; }
            JSONObject payload = new JSONObject(source.decryptor().decrypt(legacy.payloadCipher));
            JSONObject data = payload.optJSONObject("data");
            if (data == null) data = payload;
            String entity = mapEntity(payload.optString("entity", "marks"));
            String key = entityKey(entity, data);
            String baseHash = optNullable(payload, "baseHash");
            String operationId = DeterministicIds.legacyOperationId(
                "gen1:" + legacy.id + ":" + entity + ":" + key + ":" + baseHash);
            OutboxOperationEntity op = outbox(operationId, accountId, schoolId, entity, key,
                baseHash, data, legacy.status, null, 0, "legacy_gen1",
                String.valueOf(legacy.id), legacy.updatedAt, nowIso);
            if (db.syncDao().insertOutbox(op) == -1) result.gen1AlreadyPresent++;
            else result.gen1Imported++;
            overlayLocalRow(entity, data, accountId, schoolId, nowIso, op.state);
        }
    }

    private void importGen2(LegacyImportResult result, String accountId, String schoolId,
                            String nowIso) throws Exception {
        List<LocalFirstOperationEntity> operations = source.gen2Operations();
        result.gen2Total = operations.size();
        for (LocalFirstOperationEntity legacy : operations) {
            if (!accountId.equals(legacy.actorId)) { result.gen2Quarantined++; continue; }
            if ("acknowledged".equals(legacy.status)) { result.gen2Skipped++; continue; }
            JSONObject payload = new JSONObject(source.decryptor().decrypt(legacy.payloadCipher));
            JSONObject data = payload.optJSONObject("data");
            if (data == null) data = payload;
            String entity = mapEntity(legacy.entityType);
            String key = entityKey(entity, data);
            String operationId = DeterministicIds.legacyOperationId("gen2:" + legacy.operationId);
            OutboxOperationEntity op = outbox(operationId, accountId, schoolId, entity, key,
                legacy.baseHash, data, legacy.status, legacy.lastError, legacy.attempts,
                "legacy_gen2", legacy.operationId, legacy.createdAt, nowIso);
            op.baseVersion = legacy.baseRevision;
            if (db.syncDao().insertOutbox(op) == -1) result.gen2AlreadyPresent++;
            else result.gen2Imported++;
            overlayLocalRow(entity, data, accountId, schoolId, nowIso, op.state);
        }
    }

    /**
     * Reflect a queued local change on its structured row, if mappable.
     * Only pending/conflicted changes overlay: a blocked or failed legacy
     * operation was not accepted as the current local value (e.g. mark
     * entry locked), so it must not overwrite a pending local row for the
     * same key. Its outbox row above still preserves it with its reason.
     */
    private void overlayLocalRow(String entity, JSONObject data, String accountId, String schoolId,
                                 String nowIso, String outboxState) {
        if ("blocked".equals(outboxState) || "failed".equals(outboxState)) return;
        try {
            String syncState = "conflicted".equals(outboxState) ? "conflicted"
                : "blocked".equals(outboxState) ? "blocked" : "pending";
            if ("marks".equals(entity)) {
                db.marksDao().upsertMark(markFromJson(data, accountId, schoolId, nowIso, syncState));
            } else if ("daily_attendance".equals(entity)) {
                DailyAttendanceEntity e = new DailyAttendanceEntity();
                e.learnerId = data.getString("learnerId");
                e.attendanceDate = data.getString("attendanceDate");
                e.status = data.optString("status", "present");
                e.gradeId = optNullable(data, "gradeId");
                e.streamId = optNullable(data, "streamId");
                scoped(e, accountId, schoolId, nowIso).syncState = syncState;
                db.attendanceDao().upsertAttendanceRow(e);
            }
            // Other entities: outbox row alone carries the change until
            // their structured overlay lands; nothing is dropped.
        } catch (Exception ignored) {
            // FK/reference gaps must not lose the queued operation itself;
            // the outbox row above is the durable record.
        }
    }

    private OutboxOperationEntity outbox(String operationId, String accountId, String schoolId,
            String entity, String key, String baseHash, JSONObject data, String legacyStatus,
            String legacyError, int attempts, String origin, String legacyId,
            String clientCreatedAt, String nowIso) throws Exception {
        OutboxOperationEntity op = new OutboxOperationEntity();
        op.operationId = operationId;
        op.accountId = accountId;
        op.schoolId = schoolId;
        op.seq = db.syncDao().maxOutboxSeq(accountId) + 1;
        op.entity = entity;
        op.kind = "upsert";
        op.entityKey = key;
        op.baseHash = baseHash;
        op.state = mapState(legacyStatus);
        op.attempts = attempts;
        op.origin = origin;
        op.clientCreatedAt = clientCreatedAt == null ? nowIso : clientCreatedAt;
        op.updatedAt = nowIso;
        if ("in_flight".equals(legacyStatus)) {
            op.lastErrorMessage = "Imported while in flight in legacy queue; lease reset.";
        } else if (legacyError != null) {
            op.lastErrorMessage = legacyError;
        }
        JSONObject payload = new JSONObject();
        payload.put("operationId", operationId);
        payload.put("entity", entity);
        payload.put("kind", "upsert");
        payload.put("key", key);
        payload.put("baseVersion", JSONObject.NULL);
        payload.put("baseHash", baseHash == null ? JSONObject.NULL : baseHash);
        payload.put("data", new JSONObject(data.toString()));
        payload.put("dependsOn", new JSONArray());
        payload.put("clientCreatedAt", op.clientCreatedAt);
        JSONObject legacy = new JSONObject();
        legacy.put("origin", origin);
        legacy.put("legacyId", legacyId);
        legacy.put("legacyStatus", legacyStatus);
        payload.put("legacy", legacy);
        op.payloadJson = payload.toString();
        return op;
    }

    // ---- helpers --------------------------------------------------------

    private LegacyImportStateEntity stateRow(String accountId, String nowIso) {
        LegacyImportStateEntity existing = db.syncDao().legacyImportState(accountId);
        if (existing != null) return existing;
        LegacyImportStateEntity state = new LegacyImportStateEntity();
        state.id = "legacy_import:" + accountId;
        state.accountId = accountId;
        state.state = "not_started";
        state.startedAt = nowIso;
        state.updatedAt = nowIso;
        return state;
    }

    private MarkEntity markFromJson(JSONObject row, String accountId, String schoolId,
                                    String nowIso, String syncState) throws Exception {
        MarkEntity e = new MarkEntity();
        e.learnerId = row.getString("learnerId");
        e.subjectId = row.getString("subjectId");
        e.examId = row.getString("examId");
        e.yearId = row.getString("yearId");
        e.termId = row.getString("termId");
        if (row.has("score") && !row.isNull("score")) e.score = row.getDouble("score");
        e.status = row.optString("status", "recorded");
        e.gradeId = optNullable(row, "gradeId");
        e.streamId = optNullable(row, "streamId");
        scoped(e, accountId, schoolId, nowIso).syncState = syncState;
        return e;
    }

    private static <T extends SyncMeta> T scoped(T row, String accountId, String schoolId,
                                                 String nowIso) {
        row.schoolId = schoolId;
        row.accountId = accountId;
        row.syncState = "clean";
        row.localUpdatedAt = nowIso;
        return row;
    }

    static String mapEntity(String legacyEntity) {
        if ("dailyAttendance".equals(legacyEntity)) return "daily_attendance";
        if ("learnerTermNotes".equals(legacyEntity)) return "learner_term_notes";
        return legacyEntity;
    }

    static String mapState(String legacyStatus) {
        if ("conflict".equals(legacyStatus)) return "conflicted";
        if ("blocked".equals(legacyStatus)) return "blocked";
        if ("failed".equals(legacyStatus)) return "failed";
        return "pending"; // pending and in_flight (lease reset, reason recorded)
    }

    static String entityKey(String entity, JSONObject data) throws Exception {
        if ("marks".equals(entity)) {
            return join(data, "learnerId", "subjectId", "examId", "yearId", "termId");
        }
        if ("daily_attendance".equals(entity)) return join(data, "learnerId", "attendanceDate");
        if ("learner_term_notes".equals(entity)) return join(data, "learnerId", "yearId", "termId");
        return data.optString("id", "");
    }

    private static String join(JSONObject data, String... fields) throws Exception {
        StringBuilder key = new StringBuilder();
        for (String field : fields) {
            if (key.length() > 0) key.append('|');
            key.append(data.getString(field));
        }
        return key.toString();
    }

    private static String optNullable(JSONObject row, String field) {
        if (!row.has(field) || row.isNull(field)) return null;
        String value = row.optString(field, "");
        return value.isEmpty() ? null : value;
    }

    /** Same actor binding OfflineCacheStore uses: SHA-256 hex of account id. */
    static String actorHash(String accountId) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
            .digest(accountId.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte value : digest) hex.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return hex.toString();
    }
}
