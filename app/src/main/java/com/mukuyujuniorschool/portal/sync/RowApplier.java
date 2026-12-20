package com.mukuyujuniorschool.portal.sync;

import android.database.Cursor;
import androidx.sqlite.db.SupportSQLiteDatabase;
import com.mukuyujuniorschool.portal.structured.AcademicYearEntity;
import com.mukuyujuniorschool.portal.structured.AdmissionNumberSettingsEntity;
import com.mukuyujuniorschool.portal.structured.AssignmentEntity;
import com.mukuyujuniorschool.portal.structured.ConflictEntity;
import com.mukuyujuniorschool.portal.structured.DailyAttendanceEntity;
import com.mukuyujuniorschool.portal.structured.ExamEntity;
import com.mukuyujuniorschool.portal.structured.GradeEntity;
import com.mukuyujuniorschool.portal.structured.GradingBandEntity;
import com.mukuyujuniorschool.portal.structured.GuardianContactEntity;
import com.mukuyujuniorschool.portal.structured.GuardianEntity;
import com.mukuyujuniorschool.portal.structured.LearnerEntity;
import com.mukuyujuniorschool.portal.structured.LearnerTermNoteEntity;
import com.mukuyujuniorschool.portal.structured.MarkControlEntity;
import com.mukuyujuniorschool.portal.structured.MarkEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.PermissionSnapshotEntity;
import com.mukuyujuniorschool.portal.structured.SchoolProfileEntity;
import com.mukuyujuniorschool.portal.structured.StaffDirectoryEntity;
import com.mukuyujuniorschool.portal.structured.StreamEntity;
import com.mukuyujuniorschool.portal.structured.SubjectEntity;
import com.mukuyujuniorschool.portal.structured.SubjectRemarkEntity;
import com.mukuyujuniorschool.portal.structured.SyncMeta;
import com.mukuyujuniorschool.portal.structured.TermDateEntity;
import com.mukuyujuniorschool.portal.structured.TermEntity;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Applies bootstrap rows and pull changes into the A2 structured
 * database. Rules (design section 7):
 * - inbound allow-list validation per entity; unknown entities and
 *   unknown/credential-shaped fields are never stored;
 * - row hash verified against the server canonical hash before storing;
 * - a delta touching a locally pending/conflicted/blocked row does NOT
 *   overwrite it: the server version is recorded as an open conflict;
 * - deletes are tombstone updates (never hard deletes, so foreign keys
 *   and pending work survive);
 * - callers wrap each page in one Room transaction and only advance the
 *   durable cursor after the page applies.
 */
public final class RowApplier {
    public static final class ApplyResult {
        public int applied;
        public int tombstoned;
        public int conflictsRecorded;
        public int skippedUnknownEntity;
        public int skippedUnmapped;
        public int rejectedRows;

        void add(ApplyResult other) {
            applied += other.applied;
            tombstoned += other.tombstoned;
            conflictsRecorded += other.conflictsRecorded;
            skippedUnknownEntity += other.skippedUnknownEntity;
            skippedUnmapped += other.skippedUnmapped;
            rejectedRows += other.rejectedRows;
        }
    }

    /** Integrity/validation failure: fail closed, do not advance cursor. */
    public static final class IntegrityException extends Exception {
        IntegrityException(String message) { super(message); }
    }

    private final MukuyuNativeDatabase db;
    private final String accountId;
    private final String schoolId;

    public RowApplier(MukuyuNativeDatabase db, String accountId, String schoolId) {
        this.db = db;
        this.accountId = accountId;
        this.schoolId = schoolId == null ? "" : schoolId;
    }

    public ApplyResult applyBootstrapRow(NativeSyncClient.BootstrapRow row)
            throws IntegrityException {
        return applyUpsert(row.entity, row.key, row.version, row.hash, row.data, null);
    }

    public ApplyResult applyPullChange(NativeSyncClient.PullChange change)
            throws IntegrityException {
        if ("delete".equals(change.op)) {
            return applyDelete(change.entity, change.key,
                    change.version == null ? 0 : change.version, change.changedAt);
        }
        return applyUpsert(change.entity, change.key,
                change.version == null ? 0 : change.version,
                change.hash, change.data, change.changedAt);
    }

    private ApplyResult applyUpsert(String entity, String key, long version, String hash,
                                    JSONObject data, String serverUpdatedAt)
            throws IntegrityException {
        ApplyResult result = new ApplyResult();
        SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(entity);
        if (def == null) {
            result.skippedUnknownEntity++;
            return result;
        }
        if (data == null) {
            throw new IntegrityException("Missing row data for " + entity + ".");
        }
        validateFields(def, data);
        verifyRowHash(def, hash, data);
        if (!def.isMapped()) {
            result.skippedUnmapped++;
            return result;
        }
        String[] keyParts = SyncEntityRegistry.parseEntityKey(key);
        try {
            ExistingRow existing = existingRow(def, keyParts);
            if (existing != null && isLocallyDirty(existing.syncState)
                    && hash != null && !hash.equals(existing.baseHash)
                    && !hash.equals(existing.serverHash)) {
                recordConflict(def, key, data, version, hash, null);
                result.conflictsRecorded++;
                return result;
            }
            upsertMapped(def, data, version, hash, serverUpdatedAt);
        } catch (RuntimeException failure) {
            throw asIntegrity(entity, key, failure);
        }
        result.applied++;
        return result;
    }

    private ApplyResult applyDelete(String entity, String key, long version,
                                    String serverUpdatedAt) throws IntegrityException {
        ApplyResult result = new ApplyResult();
        SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(entity);
        if (def == null) {
            result.skippedUnknownEntity++;
            return result;
        }
        if (!def.isMapped() || def.pkColumns.length == 0) {
            result.skippedUnmapped++;
            return result;
        }
        String[] keyParts = SyncEntityRegistry.parseEntityKey(key);
        if ("guardian_contacts".equals(entity)) {
            return applyGuardianDelete(key, keyParts[0], version, serverUpdatedAt);
        }
        ExistingRow existing;
        try {
            existing = existingRow(def, keyParts);
        } catch (RuntimeException failure) {
            throw asIntegrity(entity, key, failure);
        }
        if (existing == null) {
            // Already absent locally; nothing to tombstone.
            result.tombstoned++;
            return result;
        }
        if (isLocallyDirty(existing.syncState)) {
            try {
                recordConflict(def, key, null, version, null, null);
            } catch (RuntimeException failure) {
                throw asIntegrity(entity, key, failure);
            }
            result.conflictsRecorded++;
            return result;
        }
        StringBuilder sql = new StringBuilder("UPDATE ").append(def.table)
                .append(" SET is_tombstone = 1, server_version = ?, server_updated_at = ?,")
                .append(" last_synced_at = ? WHERE account_id = ?");
        List<Object> args = new ArrayList<Object>();
        args.add(version);
        args.add(serverUpdatedAt);
        args.add(SyncTime.nowIso());
        args.add(accountId);
        appendPkWhere(def, keyParts, sql, args);
        try {
            writable().execSQL(sql.toString(), args.toArray());
        } catch (RuntimeException failure) {
            throw asIntegrity(entity, key, failure);
        }
        result.tombstoned++;
        return result;
    }

    private void validateFields(SyncEntityRegistry.EntityDef def, JSONObject data)
            throws IntegrityException {
        Iterator<String> keys = data.keys();
        while (keys.hasNext()) {
            String field = keys.next();
            if (SyncEntityRegistry.isSensitiveFieldName(field) || !def.allowsField(field)) {
                throw new IntegrityException(
                        "Unexpected field '" + field + "' for entity " + def.entity + ".");
            }
        }
    }

    private void verifyRowHash(SyncEntityRegistry.EntityDef def, String hash, JSONObject data)
            throws IntegrityException {
        if (hash == null) return; // pre-capture rows may carry no hash yet
        try {
            String computed = CanonicalJson.rowHash(def.fields, data);
            if (!computed.equalsIgnoreCase(hash)) {
                throw new IntegrityException(
                        "Row hash mismatch for " + def.entity + "; refusing to store.");
            }
        } catch (JSONException e) {
            throw new IntegrityException("Unreadable row for " + def.entity + ".");
        }
    }

    /**
     * A database constraint failure (foreign key, NOT NULL, unique)
     * while storing a server row is an integrity failure naming the
     * entity and key, so the page rolls back whole and the cursor is
     * not advanced past a row that could not be stored. Other runtime
     * failures propagate unchanged.
     */
    static IntegrityException asIntegrity(String entity, String key,
                                          RuntimeException failure) {
        String type = failure.getClass().getName();
        String message = failure.getMessage() == null ? "" : failure.getMessage();
        boolean constraint = type.contains("SQLiteConstraint")
                || message.contains("FOREIGN KEY constraint")
                || message.contains("NOT NULL constraint")
                || message.contains("UNIQUE constraint");
        if (!constraint) throw failure;
        return new IntegrityException("Could not store " + entity + " row " + key
                + " (" + message + "); the download page was not saved and"
                + " will be retried whole.");
    }

    private static boolean isLocallyDirty(String syncState) {
        return "pending".equals(syncState) || "conflicted".equals(syncState)
                || "blocked".equals(syncState);
    }

    private void recordConflict(SyncEntityRegistry.EntityDef def, String key, JSONObject serverData,
                                long serverVersion, String serverHash, String changedBy) {
        ConflictEntity conflict = new ConflictEntity();
        conflict.id = "pull:" + def.entity + ":" + key;
        conflict.accountId = accountId;
        conflict.operationId = "";
        conflict.entity = def.entity;
        conflict.entityKey = key;
        conflict.localJson = null;
        conflict.serverJson = serverData == null ? null : serverData.toString();
        conflict.serverVersion = serverVersion;
        conflict.serverHash = serverHash;
        conflict.serverChangedBy = changedBy;
        conflict.state = "open";
        conflict.createdAt = SyncTime.nowIso();
        db.syncDao().upsertConflict(conflict);
    }

    private static final class ExistingRow {
        String syncState;
        String serverHash;
        String baseHash;
    }

    private ExistingRow existingRow(SyncEntityRegistry.EntityDef def, String[] keyParts) {
        if (def.pkColumns.length == 0 || keyParts.length < def.pkColumns.length) return null;
        StringBuilder sql = new StringBuilder(
                "SELECT sync_state, server_hash, base_hash FROM ").append(def.table)
                .append(" WHERE account_id = ?");
        List<Object> args = new ArrayList<Object>();
        args.add(accountId);
        appendPkWhere(def, keyParts, sql, args);
        Cursor cursor = writable().query(sql.toString(), args.toArray());
        try {
            if (!cursor.moveToFirst()) {
                // A guardian contact with no phone is stored only as
                // its "-email" split row; the dirty check must still
                // see it instead of overwriting pending local work.
                if ("guardian_contacts".equals(def.entity)
                        && keyParts.length > 0
                        && !keyParts[0].endsWith("-email")) {
                    return existingRow(def, new String[]{keyParts[0] + "-email"});
                }
                return null;
            }
            ExistingRow row = new ExistingRow();
            row.syncState = cursor.getString(0);
            row.serverHash = cursor.getString(1);
            row.baseHash = cursor.getString(2);
            return row;
        } finally {
            cursor.close();
        }
    }

    /** Tombstone both split rows (phone + email) of one guardian contact. */
    private ApplyResult applyGuardianDelete(String key, String contactId,
                                            long version, String serverUpdatedAt)
            throws IntegrityException {
        ApplyResult result = new ApplyResult();
        SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get("guardian_contacts");
        ExistingRow existing;
        try {
            existing = existingRow(def, new String[]{contactId});
        } catch (RuntimeException failure) {
            throw asIntegrity("guardian_contacts", key, failure);
        }
        if (existing == null) {
            result.tombstoned++;
            return result;
        }
        if (isLocallyDirty(existing.syncState)) {
            try {
                recordConflict(def, key, null, version, null, null);
            } catch (RuntimeException failure) {
                throw asIntegrity("guardian_contacts", key, failure);
            }
            result.conflictsRecorded++;
            return result;
        }
        try {
            writable().execSQL(
                    "UPDATE guardian_contacts SET is_tombstone = 1,"
                            + " server_version = ?, server_updated_at = ?,"
                            + " last_synced_at = ? WHERE account_id = ?"
                            + " AND id IN (?, ?)",
                    new Object[]{version, serverUpdatedAt, SyncTime.nowIso(),
                            accountId, contactId, contactId + "-email"});
        } catch (RuntimeException failure) {
            throw asIntegrity("guardian_contacts", key, failure);
        }
        result.tombstoned++;
        return result;
    }

    private void appendPkWhere(SyncEntityRegistry.EntityDef def, String[] keyParts,
                               StringBuilder sql, List<Object> args) {
        for (int i = 0; i < def.pkColumns.length; i++) {
            sql.append(" AND ").append(def.pkColumns[i]).append(" = ?");
            args.add(pkValue(def, i, keyParts[i]));
        }
    }

    /** grading_bands A2 id is derived deterministically from minScore. */
    static String gradingBandId(String minScoreText) {
        return "band-" + minScoreText;
    }

    private String pkValue(SyncEntityRegistry.EntityDef def, int index, String keyPart) {
        if ("grading_bands".equals(def.entity) && index == 0) return gradingBandId(keyPart);
        return keyPart;
    }

    private SupportSQLiteDatabase writable() {
        return db.getOpenHelper().getWritableDatabase();
    }

    /**
     * Stored row count for manifest verification (account-scoped,
     * tombstones included). A row delivered by bootstrap and later
     * tombstoned by a delta delete or a pending local archive was
     * still downloaded, so excluding tombstones made a complete
     * download look partial. role_access_policy shares the
     * permission_snapshot table with the login snapshot row, so only
     * policy rows count toward its manifest entry.
     */
    public int localCount(String entity) {
        SyncEntityRegistry.EntityDef def = SyncEntityRegistry.get(entity);
        if (def == null || !def.isMapped()) return -1;
        String sql = "SELECT COUNT(*) FROM " + def.table
                + " WHERE account_id = ?";
        if ("role_access_policy".equals(entity)) {
            sql += " AND id LIKE 'role_access_policy:%'";
        }
        Cursor cursor = writable().query(sql, new Object[]{accountId});
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    private void meta(SyncMeta row, long version, String hash, String serverUpdatedAt) {
        row.schoolId = schoolId;
        row.accountId = accountId;
        row.serverVersion = version;
        row.serverHash = hash;
        row.baseHash = hash;
        row.syncState = "clean";
        row.isTombstone = false;
        row.serverUpdatedAt = serverUpdatedAt;
        row.lastSyncedAt = SyncTime.nowIso();
    }

    private void upsertMapped(SyncEntityRegistry.EntityDef def, JSONObject d, long version,
                              String hash, String serverUpdatedAt) throws IntegrityException {
        String entity = def.entity;
        if ("grades".equals(entity)) {
            GradeEntity row = new GradeEntity();
            row.id = req(d, "id"); row.name = req(d, "name");
            row.level = optInt(d, "level"); row.reportTitle = opt(d, "reportTitle");
            meta(row, version, hash, serverUpdatedAt);
            db.structureDao().upsertGrades(single(row));
        } else if ("streams".equals(entity)) {
            StreamEntity row = new StreamEntity();
            row.id = req(d, "id"); row.gradeId = req(d, "gradeId"); row.name = req(d, "name");
            row.sortOrder = optIntOr(d, "sort", 0);
            meta(row, version, hash, serverUpdatedAt);
            db.structureDao().upsertStreams(single(row));
        } else if ("subjects".equals(entity)) {
            SubjectEntity row = new SubjectEntity();
            row.id = req(d, "id"); row.name = req(d, "name");
            row.code = opt(d, "shortName"); row.sortOrder = optIntOr(d, "sort", 0);
            row.isActive = true;
            meta(row, version, hash, serverUpdatedAt);
            db.structureDao().upsertSubjects(single(row));
        } else if ("exams".equals(entity)) {
            ExamEntity row = new ExamEntity();
            row.id = req(d, "id"); row.name = req(d, "name");
            row.sortOrder = optIntOr(d, "sort", 0); row.isActive = true;
            meta(row, version, hash, serverUpdatedAt);
            db.structureDao().upsertExams(single(row));
        } else if ("academic_years".equals(entity)) {
            AcademicYearEntity row = new AcademicYearEntity();
            row.id = req(d, "id"); row.name = req(d, "name");
            meta(row, version, hash, serverUpdatedAt);
            db.structureDao().upsertYears(single(row));
        } else if ("terms".equals(entity)) {
            TermEntity row = new TermEntity();
            row.id = req(d, "id"); row.name = req(d, "name");
            row.sortOrder = optIntOr(d, "sort", 0);
            meta(row, version, hash, serverUpdatedAt);
            db.structureDao().upsertTerms(single(row));
        } else if ("term_dates".equals(entity)) {
            TermDateEntity row = new TermDateEntity();
            row.yearId = req(d, "yearId"); row.termId = req(d, "termId");
            row.endsOn = opt(d, "closingDate"); row.startsOn = opt(d, "openingDate");
            meta(row, version, hash, serverUpdatedAt);
            db.structureDao().upsertTermDates(single(row));
        } else if ("grading_bands".equals(entity)) {
            GradingBandEntity row = new GradingBandEntity();
            row.minScore = optDouble(d, "minScore");
            row.id = gradingBandId(numberText(d, "minScore"));
            row.code = req(d, "code");
            row.descriptor = opt(d, "subjectRemark");
            meta(row, version, hash, serverUpdatedAt);
            db.structureDao().upsertGradingBands(single(row));
        } else if ("learners".equals(entity)) {
            LearnerEntity row = new LearnerEntity();
            row.id = req(d, "id"); row.fullName = req(d, "fullName");
            row.admissionNumber = opt(d, "admissionNumber");
            row.gender = opt(d, "gender");
            row.gradeId = req(d, "gradeId"); row.streamId = req(d, "streamId");
            row.status = optOr(d, "status", "");
            meta(row, version, hash, serverUpdatedAt);
            db.learnerDao().upsertLearner(row);
        } else if ("marks".equals(entity)) {
            MarkEntity row = new MarkEntity();
            row.learnerId = req(d, "learnerId"); row.subjectId = req(d, "subjectId");
            row.examId = req(d, "examId"); row.yearId = req(d, "yearId");
            row.termId = req(d, "termId"); row.score = optDouble(d, "score");
            row.status = optOr(d, "status", "");
            row.gradeId = opt(d, "gradeId"); row.streamId = opt(d, "streamId");
            meta(row, version, hash, serverUpdatedAt);
            db.marksDao().upsertMark(row);
        } else if ("daily_attendance".equals(entity)) {
            DailyAttendanceEntity row = new DailyAttendanceEntity();
            row.learnerId = req(d, "learnerId");
            row.attendanceDate = req(d, "attendanceDate");
            row.status = optOr(d, "status", "");
            row.note = opt(d, "note");
            row.gradeId = opt(d, "gradeId"); row.streamId = opt(d, "streamId");
            meta(row, version, hash, serverUpdatedAt);
            db.attendanceDao().upsertAttendanceRow(row);
        } else if ("term_notes".equals(entity)) {
            LearnerTermNoteEntity row = new LearnerTermNoteEntity();
            row.learnerId = req(d, "learnerId"); row.yearId = req(d, "yearId");
            row.termId = req(d, "termId");
            row.classTeacherNote = opt(d, "comment");
            meta(row, version, hash, serverUpdatedAt);
            db.marksDao().upsertNotes(single(row));
        } else if ("subject_remarks".equals(entity)) {
            SubjectRemarkEntity row = new SubjectRemarkEntity();
            row.learnerId = req(d, "learnerId"); row.subjectId = req(d, "subjectId");
            row.yearId = req(d, "yearId"); row.termId = req(d, "termId");
            row.remark = opt(d, "remark");
            meta(row, version, hash, serverUpdatedAt);
            db.marksDao().upsertRemarks(single(row));
        } else if ("mark_controls".equals(entity)) {
            MarkControlEntity row = new MarkControlEntity();
            row.yearId = req(d, "yearId"); row.termId = req(d, "termId");
            row.examId = req(d, "examId");
            row.entryOpen = d.optBoolean("entryAllowed", false);
            row.editOpen = d.optBoolean("editAllowed", false);
            row.deadlineAt = opt(d, "deadlineAt");
            meta(row, version, hash, serverUpdatedAt);
            db.structureDao().upsertMarkControls(single(row));
        } else if ("school_profile".equals(entity)) {
            SchoolProfileEntity row = new SchoolProfileEntity();
            row.id = numberText(d, "id"); row.name = optOr(d, "name", "");
            row.motto = opt(d, "motto"); row.address = opt(d, "poBox");
            row.phone = opt(d, "contact"); row.email = opt(d, "email");
            meta(row, version, hash, serverUpdatedAt);
            db.structureDao().upsertSchoolProfile(row);
        } else if ("role_access_policy".equals(entity)) {
            PermissionSnapshotEntity row = new PermissionSnapshotEntity();
            row.id = "role_access_policy:" + numberText(d, "id");
            Object policy = d.opt("policy");
            row.capabilitiesJson = policy == null ? "{}" : policy.toString();
            row.dataScopeVersion = "";
            row.capabilityVersion = Long.toString(version);
            row.capturedAt = SyncTime.nowIso();
            meta(row, version, hash, serverUpdatedAt);
            db.accountDao().upsertPermissionSnapshot(row);
        } else if ("staff_directory".equals(entity)) {
            StaffDirectoryEntity row = new StaffDirectoryEntity();
            row.id = req(d, "id"); row.fullName = req(d, "fullName");
            row.role = optOr(d, "role", "");
            row.title = opt(d, "initials");
            row.isActive = d.optBoolean("active", true);
            meta(row, version, hash, serverUpdatedAt);
            db.accountDao().upsertStaff(single(row));
        } else if ("assignments".equals(entity)) {
            AssignmentEntity row = new AssignmentEntity();
            row.id = req(d, "id"); row.staffId = req(d, "userId");
            row.gradeId = opt(d, "gradeId"); row.streamId = opt(d, "streamId");
            row.subjectId = opt(d, "subjectId"); row.kind = optOr(d, "kind", "");
            meta(row, version, hash, serverUpdatedAt);
            db.accountDao().upsertAssignments(single(row));
        } else if ("admission_number_settings".equals(entity)) {
            AdmissionNumberSettingsEntity row = new AdmissionNumberSettingsEntity();
            row.id = numberText(d, "id");
            row.prefix = optOr(d, "prefix", "");
            row.includeYear = d.optBoolean("includeYear", false);
            row.numberDigits = optIntOr(d, "numberDigits", 0);
            meta(row, version, hash, serverUpdatedAt);
            db.structureDao().upsertAdmissionNumberSettings(row);
        } else if ("guardian_contacts".equals(entity)) {
            upsertGuardianContact(d, version, hash, serverUpdatedAt);
        } else {
            throw new IntegrityException("No structured mapping for entity " + entity + ".");
        }
    }

    /**
     * Store one server guardian contact as a guardians row plus
     * phone/email split rows (the shape LearnerRepository reads and
     * edits). Reuses the guardian id of an existing split row so a
     * locally created guardian is not duplicated on sync; split rows
     * the server no longer sends (phone/email removed) are tombstoned
     * instead of lingering.
     */
    private void upsertGuardianContact(JSONObject d, long version, String hash,
                                       String serverUpdatedAt)
            throws IntegrityException {
        String contactId = req(d, "id");
        String learnerId = req(d, "learnerId");
        String phone = opt(d, "phone");
        String email = opt(d, "email");
        String guardianId = null;
        Cursor cursor = writable().query(
                "SELECT guardian_id FROM guardian_contacts"
                        + " WHERE account_id = ? AND id IN (?, ?) LIMIT 1",
                new Object[]{accountId, contactId, contactId + "-email"});
        try {
            if (cursor.moveToFirst()) guardianId = cursor.getString(0);
        } finally {
            cursor.close();
        }
        if (guardianId == null) guardianId = "grd-" + contactId;
        GuardianEntity guardian = new GuardianEntity();
        guardian.id = guardianId;
        guardian.fullName = optOr(d, "name", "");
        guardian.relationship = opt(d, "relationship");
        meta(guardian, version, hash, serverUpdatedAt);
        db.learnerDao().upsertGuardians(single(guardian));

        List<GuardianContactEntity> rows = new ArrayList<GuardianContactEntity>();
        if (phone != null) {
            rows.add(guardianRow(contactId, guardianId, learnerId, "phone",
                    phone, true, d, version, hash, serverUpdatedAt));
        }
        if (email != null) {
            rows.add(guardianRow(contactId + "-email", guardianId, learnerId,
                    "email", email, phone == null, d, version, hash,
                    serverUpdatedAt));
        }
        if (rows.isEmpty()) {
            // Neither phone nor email: keep one contact row so the
            // guardian (and the manifest count) is not lost.
            rows.add(guardianRow(contactId, guardianId, learnerId, "contact",
                    optOr(d, "notes", ""), true, d, version, hash,
                    serverUpdatedAt));
        }
        db.learnerDao().upsertGuardianContacts(rows);
        // Tombstone split rows this delivery no longer contains.
        StringBuilder keep = new StringBuilder();
        List<Object> args = new ArrayList<Object>();
        args.add(SyncTime.nowIso());
        args.add(accountId);
        args.add(contactId);
        args.add(contactId + "-email");
        for (GuardianContactEntity row : rows) {
            keep.append(keep.length() == 0 ? " AND id NOT IN (" : ", ");
            keep.append("?");
            args.add(row.id);
        }
        keep.append(")");
        writable().execSQL(
                "UPDATE guardian_contacts SET is_tombstone = 1,"
                        + " last_synced_at = ? WHERE account_id = ?"
                        + " AND id IN (?, ?) AND is_tombstone = 0" + keep,
                args.toArray());
    }

    private GuardianContactEntity guardianRow(String id, String guardianId,
                                              String learnerId, String kind,
                                              String value, boolean primary,
                                              JSONObject d, long version,
                                              String hash, String serverUpdatedAt) {
        GuardianContactEntity row = new GuardianContactEntity();
        row.id = id;
        row.guardianId = guardianId;
        row.learnerId = learnerId;
        row.kind = kind;
        row.value = value;
        row.isPrimary = primary;
        row.preferredChannel = opt(d, "preferredChannel");
        row.notes = opt(d, "notes");
        meta(row, version, hash, serverUpdatedAt);
        return row;
    }

    private static <T> List<T> single(T row) {
        List<T> list = new ArrayList<T>(1);
        list.add(row);
        return list;
    }

    private static String req(JSONObject data, String field) throws IntegrityException {
        String value = opt(data, field);
        if (value == null) {
            throw new IntegrityException("Missing required field '" + field + "'.");
        }
        return value;
    }

    private static String opt(JSONObject data, String field) {
        if (data.isNull(field)) return null;
        Object value = data.opt(field);
        if (value == null) return null;
        String text = String.valueOf(value);
        return text.isEmpty() ? null : text;
    }

    private static String optOr(JSONObject data, String field, String fallback) {
        String value = opt(data, field);
        return value == null ? fallback : value;
    }

    private static Integer optInt(JSONObject data, String field) {
        if (data.isNull(field)) return null;
        Object value = data.opt(field);
        if (value instanceof Number) return ((Number) value).intValue();
        try {
            return value == null ? null : Integer.valueOf(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int optIntOr(JSONObject data, String field, int fallback) {
        Integer value = optInt(data, field);
        return value == null ? fallback : value;
    }

    private static Double optDouble(JSONObject data, String field) {
        if (data.isNull(field)) return null;
        Object value = data.opt(field);
        if (value instanceof Number) return ((Number) value).doubleValue();
        try {
            return value == null ? null : Double.valueOf(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String numberText(JSONObject data, String field) throws IntegrityException {
        Object value = data.opt(field);
        if (value == null || value == JSONObject.NULL) {
            throw new IntegrityException("Missing required field '" + field + "'.");
        }
        if (value instanceof Number) {
            return CanonicalJson.formatNumber(((Number) value).doubleValue());
        }
        return String.valueOf(value);
    }
}
