package com.mukuyujuniorschool.portal.learners;

import android.database.Cursor;
import com.mukuyujuniorschool.portal.structured.AccountProfileEntity;
import com.mukuyujuniorschool.portal.structured.AssignmentEntity;
import com.mukuyujuniorschool.portal.structured.GradeEntity;
import com.mukuyujuniorschool.portal.structured.GuardianContactEntity;
import com.mukuyujuniorschool.portal.structured.GuardianEntity;
import com.mukuyujuniorschool.portal.structured.LearnerEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.ParentLinkEntity;
import com.mukuyujuniorschool.portal.structured.StreamEntity;
import com.mukuyujuniorschool.portal.sync.OutboxWriter;
import com.mukuyujuniorschool.portal.sync.SyncEntityRegistry;
import com.mukuyujuniorschool.portal.sync.SyncTime;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/**
 * Offline learners CRUD over the structured Room database. Every write
 * commits the local row AND its outbox operation in one Room
 * transaction (OutboxWriter joins the same transaction), so a crash
 * cannot keep one without the other; the server re-checks permission,
 * admission-number uniqueness and possible duplicates on push.
 *
 * Admission numbers: a blank number on registration is omitted from
 * the payload, the server assigns one (random, uniqueness-checked)
 * and returns it for the delta to bring back; locally the learner
 * shows "assigned on sync". A manual number is upper-cased and
 * clash-checked against this device; a clash with a learner not on
 * this device surfaces as an ADMISSION_NUMBER_TAKEN conflict, never a
 * silent renumber. New learners get a provisional client id
 * (lrn_c + 32 hex) that stays permanent across sync.
 *
 * Archive is the only delete: authorised actors queue a tombstone
 * (kind=delete) and the local row is tombstoned/archived. NOTE the
 * server gap documented in docs/offline-reports-and-learners.md:
 * native-sync push currently rejects learner deletes and
 * guardian_contacts is not a sync entity yet, so LearnerFlags must
 * stay off until those server tranches land. Roll is required in the
 * payload but has no structured column yet, so the edit form must ask
 * for it; that gap is documented too. Flag-gated/inert by default.
 */
public final class LearnerRepository {
    /** Same name/class/gender as an active learner; confirm to proceed. */
    public static final class DuplicateLearnerException extends Exception {
        public final String existingLearnerId;
        public final String existingName;
        DuplicateLearnerException(String existingLearnerId, String existingName) {
            super("A learner called " + existingName + " already exists in "
                    + "this class. Confirm this is a different learner to continue.");
            this.existingLearnerId = existingLearnerId;
            this.existingName = existingName;
        }
    }

    public static final class Summary {
        public String id;
        public String fullName;
        public String admissionNumber;
        public String gender;
        public String gradeId;
        public String gradeName;
        public String streamId;
        public String streamName;
        public boolean pendingSync;
        public boolean provisionalAdmission;
        public String roll;
        public String cohortYear;
    }

    public static final class Guardian {
        public String contactId;
        public String guardianId;
        public String name;
        public String relationship;
        public String phone;
        public String email;
        public boolean pendingSync;
    }

    public static final class Detail {
        public Summary summary;
        public boolean canEdit;
        public boolean canArchive;
        /** False when guardian contacts must not be shown to this actor. */
        public boolean guardianVisible;
        public final List<Guardian> guardians = new ArrayList<Guardian>();
    }

    public static final class SaveResult {
        public String learnerId;
        public String operationId;
        public boolean admissionAssignedOnSync;
    }

    private final MukuyuNativeDatabase db;
    private final String accountId;
    private final String schoolId;
    private final LearnerFlags flags;

    public LearnerRepository(MukuyuNativeDatabase db, String accountId,
                             String schoolId, LearnerFlags flags) {
        this.db = db;
        this.accountId = accountId;
        this.schoolId = schoolId == null ? "" : schoolId;
        this.flags = flags == null ? LearnerFlags.disabled() : flags;
    }

    // ---------------------------------------------------------------- reads

    /**
     * Search active learners by name/admission number. Staff search the
     * replica; parents/students only ever see linked/self learners,
     * whatever they type.
     */
    public List<Summary> search(String query, int limit, int offset) {
        return search(query, LearnerYearFilter.ALL_YEARS, limit, offset);
    }

    /**
     * Search with the portal Year select applied in the query itself
     * (not just over the first page of results): offline Year is the
     * entry cohort year saved on the learner, because academic-year
     * placements are not synced to this device (see LearnerYearFilter).
     */
    public List<Summary> search(String query, String year, int limit,
                                int offset) {
        return search(query, year, null, null, limit, offset);
    }

    /**
     * Search with Year/Grade/Stream all applied in the query, so a
     * page is a page of the filtered roster (filtering only the
     * first 50 loaded rows hid every learner beyond it). Pair with
     * {@link #countSearch} for an honest total / has-more.
     */
    public List<Summary> search(String query, String year,
                                String gradeId, String streamId,
                                int limit, int offset) {
        LearnerPolicy.Actor actor = actor();
        String needle = query == null ? "" : query.trim();
        List<LearnerEntity> rows = new ArrayList<LearnerEntity>();
        if (actor.isStaff()) {
            String pattern = "%" + escapeLike(needle) + "%";
            String yearClause = "";
            List<Object> args = new ArrayList<Object>();
            args.add(accountId);
            args.add(pattern);
            args.add(pattern);
            if (LearnerYearFilter.NO_COHORT_YEAR.equals(year)) {
                yearClause = " AND (cohort_year IS NULL"
                        + " OR TRIM(cohort_year) = '')";
            } else if (year != null
                    && !LearnerYearFilter.ALL_YEARS.equals(year)) {
                yearClause = " AND TRIM(cohort_year) = ?";
                args.add(year.trim());
            }
            if (gradeId != null && !gradeId.trim().isEmpty()) {
                yearClause += " AND grade_id = ?";
                args.add(gradeId.trim());
            }
            if (streamId != null && !streamId.trim().isEmpty()) {
                yearClause += " AND stream_id = ?";
                args.add(streamId.trim());
            }
            args.add(Math.max(1, limit));
            args.add(Math.max(0, offset));
            Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                    "SELECT * FROM learners WHERE account_id = ? AND is_tombstone = 0"
                            + " AND (status = 'active' OR status = '')"
                            + " AND (full_name LIKE ? ESCAPE '\\'"
                            + " OR admission_number LIKE ? ESCAPE '\\')"
                            + yearClause
                            + " ORDER BY full_name LIMIT ? OFFSET ?",
                    args.toArray());
            try {
                while (cursor.moveToNext()) rows.add(learnerFrom(cursor));
            } finally {
                cursor.close();
            }
        } else {
            List<String> ids = new ArrayList<String>();
            if ("parent".equals(actor.role)) ids.addAll(actor.linkedLearnerIds);
            else if ("student".equals(actor.role) && actor.learnerId != null) {
                ids.add(actor.learnerId);
            }
            String lower = needle.toLowerCase(java.util.Locale.US);
            for (String id : ids) {
                LearnerEntity row = db.learnerDao().learner(accountId, id);
                if (row == null || !isActive(row)) continue;
                if (!LearnerYearFilter.matchesCohort(row.cohortYear, year)) {
                    continue;
                }
                if (gradeId != null && !gradeId.trim().isEmpty()
                        && !gradeId.trim().equals(row.gradeId)) continue;
                if (streamId != null && !streamId.trim().isEmpty()
                        && !streamId.trim().equals(row.streamId)) continue;
                if (lower.isEmpty()
                        || row.fullName.toLowerCase(java.util.Locale.US).contains(lower)
                        || (row.admissionNumber != null && row.admissionNumber
                                .toLowerCase(java.util.Locale.US).contains(lower))) {
                    rows.add(row);
                }
            }
        }
        if (!actor.isStaff()) {
            // Linked/self list is small, but limit/offset must still
            // mean the same as for staff or load-more repeats rows.
            int from = Math.min(Math.max(0, offset), rows.size());
            int to = Math.min(from + Math.max(1, limit), rows.size());
            rows = new ArrayList<LearnerEntity>(rows.subList(from, to));
        }
        java.util.Map<String, String> gradeNames = gradeNames();
        java.util.Map<String, String> streamNames = streamNames();
        List<Summary> summaries = new ArrayList<Summary>();
        for (LearnerEntity row : rows) {
            summaries.add(summary(row, gradeNames, streamNames));
        }
        return summaries;
    }

    /** Total matching {@link #search} filters, for "X of Y shown". */
    public int countSearch(String query, String year, String gradeId,
                           String streamId) {
        LearnerPolicy.Actor actor = actor();
        String needle = query == null ? "" : query.trim();
        if (!actor.isStaff()) {
            return search(query, year, gradeId, streamId,
                    Integer.MAX_VALUE, 0).size();
        }
        String pattern = "%" + escapeLike(needle) + "%";
        String clause = "";
        List<Object> args = new ArrayList<Object>();
        args.add(accountId); args.add(pattern); args.add(pattern);
        if (LearnerYearFilter.NO_COHORT_YEAR.equals(year)) {
            clause += " AND (cohort_year IS NULL"
                    + " OR TRIM(cohort_year) = '')";
        } else if (year != null
                && !LearnerYearFilter.ALL_YEARS.equals(year)) {
            clause += " AND TRIM(cohort_year) = ?";
            args.add(year.trim());
        }
        if (gradeId != null && !gradeId.trim().isEmpty()) {
            clause += " AND grade_id = ?"; args.add(gradeId.trim());
        }
        if (streamId != null && !streamId.trim().isEmpty()) {
            clause += " AND stream_id = ?"; args.add(streamId.trim());
        }
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT COUNT(*) FROM learners WHERE account_id = ?"
                        + " AND is_tombstone = 0"
                        + " AND (status = 'active' OR status = '')"
                        + " AND (full_name LIKE ? ESCAPE '\\'"
                        + " OR admission_number LIKE ? ESCAPE '\\')"
                        + clause,
                args.toArray());
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally { cursor.close(); }
    }

    /**
     * Year select entries for every active learner this actor can
     * see (not just the first search page), derived from cohort_year
     * values saved on this device. See LearnerYearFilter.
     */
    public List<String> cohortYearOptions() {
        LearnerPolicy.Actor actor = actor();
        List<Summary> probes = new ArrayList<Summary>();
        if (actor.isStaff()) {
            Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                    "SELECT DISTINCT cohort_year FROM learners"
                            + " WHERE account_id = ? AND is_tombstone = 0"
                            + " AND (status = 'active' OR status = '')",
                    new Object[]{accountId});
            try {
                while (cursor.moveToNext()) {
                    Summary probe = new Summary();
                    probe.cohortYear = cursor.isNull(0)
                            ? null : cursor.getString(0);
                    probes.add(probe);
                }
            } finally {
                cursor.close();
            }
        } else {
            List<String> ids = new ArrayList<String>();
            if ("parent".equals(actor.role)) ids.addAll(actor.linkedLearnerIds);
            else if ("student".equals(actor.role) && actor.learnerId != null) {
                ids.add(actor.learnerId);
            }
            for (String id : ids) {
                LearnerEntity row = db.learnerDao().learner(accountId, id);
                if (row == null || !isActive(row)) continue;
                Summary probe = new Summary();
                probe.cohortYear = row.cohortYear;
                probes.add(probe);
            }
        }
        return LearnerYearFilter.options(probes);
    }

    /**
     * Learners placed in an academic year (learner_year_placements,
     * registry v4), shown in their placement grade/stream for that
     * year. Staff only; empty when placements have not synced.
     */
    public List<Summary> searchByPlacementYear(String yearId, int limit) {
        LearnerPolicy.Actor actor = actor();
        List<Summary> out = new ArrayList<Summary>();
        if (!actor.isStaff() || yearId == null) return out;
        java.util.Map<String, String> gradeNames = gradeNames();
        java.util.Map<String, String> streamNames = streamNames();
        try {
            for (com.mukuyujuniorschool.portal.structured
                    .LearnerYearPlacementEntity placement
                    : db.v4Dao().placementsForYear(accountId, yearId)) {
                if (out.size() >= Math.max(1, limit)) break;
                LearnerEntity row = db.learnerDao().learner(
                        accountId, placement.learnerId);
                if (row == null || !isActive(row)) continue;
                Summary summary = summary(row, gradeNames, streamNames);
                summary.gradeId = placement.gradeId;
                summary.gradeName = gradeNames.get(placement.gradeId);
                summary.streamId = placement.streamId;
                summary.streamName = streamNames.get(placement.streamId);
                out.add(summary);
            }
        } catch (Exception ignored) { }
        return out;
    }

    public Detail detail(String learnerId) {
        LearnerPolicy.Actor actor = actor();
        LearnerEntity row = requireLearner(learnerId);
        if (!LearnerPolicy.canView(actor, row.id)) {
            throw new SecurityException("You cannot view this learner.");
        }
        Detail detail = new Detail();
        detail.summary = summary(row);
        detail.canEdit = LearnerPolicy.canEdit(actor, row.streamId, row.streamId);
        detail.canArchive = LearnerPolicy.canArchive(actor, row.streamId);
        detail.guardianVisible =
                LearnerPolicy.canAccessGuardian(actor, row.streamId);
        if (detail.guardianVisible) {
            detail.guardians.addAll(guardiansFor(row.id));
        }
        return detail;
    }

    // --------------------------------------------------------------- writes

    public SaveResult register(LearnerInput input, GuardianInput guardian,
                               boolean confirmNotDuplicate)
            throws DuplicateLearnerException {
        requireEnabled();
        final LearnerInput valid = LearnerValidation.validateLearner(input);
        final GuardianInput validGuardian = guardian == null
                ? null : LearnerValidation.validateGuardian(guardian);
        final SaveResult result = new SaveResult();
        result.learnerId = LearnerValidation.newClientId("lrn");
        result.admissionAssignedOnSync = valid.admissionNumber == null;
        try {
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                LearnerPolicy.Actor actor = actor();
                if (!LearnerPolicy.canCreate(actor, valid.streamId)) {
                    throw new SecurityException(
                            "Only an admin or the class teacher can add learners.");
                }
                requireGradeStream(valid.gradeId, valid.streamId);
                requireAdmissionFree(valid.admissionNumber, result.learnerId);
                if (!confirmNotDuplicate) {
                    LearnerEntity duplicate = possibleDuplicate(valid, result.learnerId);
                    if (duplicate != null) {
                        throw new DuplicateSignal(duplicate);
                    }
                }
                final LearnerEntity row = new LearnerEntity();
                row.id = result.learnerId;
                applyInput(row, valid);
                row.status = "active";
                row.schoolId = schoolId;
                row.accountId = accountId;
                row.syncState = "pending";
                row.localUpdatedAt = SyncTime.nowIso();
                OutboxWriter writer = new OutboxWriter(db, accountId, schoolId);
                OutboxWriter.EnqueueResult enqueued = writer.enqueue(
                        "learners", OutboxWriter.KIND_UPSERT,
                        SyncEntityRegistry.entityKey(new String[]{row.id}),
                        learnerPayload(row, valid), null, null, null,
                        new Runnable() {
                            @Override public void run() {
                                db.learnerDao().upsertLearner(row);
                            }
                        });
                result.operationId = enqueued.operationId;
                if (validGuardian != null) {
                    enqueueGuardian(writer, row.id, validGuardian,
                            enqueued.operationId);
                }
            }
        });
        } catch (DuplicateSignal signal) {
            // Transaction rolled back: nothing was queued.
            throw new DuplicateLearnerException(
                    signal.existing.id, signal.existing.fullName);
        }
        return result;
    }

    public SaveResult edit(final String learnerId, LearnerInput input,
                           GuardianInput guardian) {
        requireEnabled();
        final LearnerInput valid = LearnerValidation.validateLearner(input);
        final GuardianInput validGuardian = guardian == null
                ? null : LearnerValidation.validateGuardian(guardian);
        final SaveResult result = new SaveResult();
        result.learnerId = learnerId;
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                LearnerEntity existing = requireLearner(learnerId);
                LearnerPolicy.Actor actor = actor();
                if (!LearnerPolicy.canEdit(actor, existing.streamId, valid.streamId)) {
                    throw new SecurityException(
                            "Class teachers can only edit learners in their stream.");
                }
                requireGradeStream(valid.gradeId, valid.streamId);
                requireAdmissionFree(valid.admissionNumber, learnerId);
                final LearnerEntity row = existing;
                String keptAdmission = row.admissionNumber;
                applyInput(row, valid);
                if (valid.admissionNumber == null) {
                    // Blank keeps the existing number, as on the web.
                    row.admissionNumber = keptAdmission;
                }
                result.admissionAssignedOnSync = row.admissionNumber == null;
                row.syncState = "pending";
                row.localUpdatedAt = SyncTime.nowIso();
                Long baseVersion = row.serverVersion == 0 ? null : row.serverVersion;
                OutboxWriter writer = new OutboxWriter(db, accountId, schoolId);
                OutboxWriter.EnqueueResult enqueued = writer.enqueue(
                        "learners", OutboxWriter.KIND_UPSERT,
                        SyncEntityRegistry.entityKey(new String[]{row.id}),
                        learnerPayload(row, valid), baseVersion, row.baseHash, null,
                        new Runnable() {
                            @Override public void run() {
                                db.learnerDao().upsertLearner(row);
                            }
                        });
                result.operationId = enqueued.operationId;
                if (validGuardian != null) {
                    if (!LearnerPolicy.canAccessGuardian(actor, row.streamId)) {
                        throw new SecurityException(
                                "Only school admins and the assigned class teacher "
                                        + "can access this learner's contact information.");
                    }
                    enqueueGuardian(writer, row.id, validGuardian,
                            pendingLearnerOperation(row.id));
                }
            }
        });
        return result;
    }

    public static final class ImportResult {
        public int imported;
        /** Learners whose admission number the server assigns on sync. */
        public int admissionAssignedOnSync;
        public String gradeName;
        public String streamName;
    }

    public static final class MoveResult {
        public String learnerId;
        public String gradeName;
        public String streamName;
    }

    /**
     * Paste-import a whole class into one grade/stream (portal import,
     * offline edition). The parser has already validated and deduped
     * the paste itself; this re-checks permission, grade/stream,
     * admission clashes and possible duplicates against the device,
     * then writes EVERY learner row and its outbox operation in ONE
     * Room transaction — one bad line imports nothing. A blank roll
     * is assigned the next roll after the class's current highest
     * (rolls are ordering only; the server requires one per upsert),
     * and a blank admission number is server-assigned on sync, as in
     * single registration. Logins are never created by import.
     */
    public ImportResult importLearners(final String gradeId,
                                       final String streamId,
                                       final LearnerImportParser.Result parsed) {
        requireEnabled();
        if (parsed == null || !parsed.errors.isEmpty()) {
            throw new IllegalArgumentException(parsed == null
                    || parsed.errors.isEmpty()
                    ? "Nothing to import."
                    : joinErrors(parsed.errors));
        }
        if (parsed.rows.isEmpty()) {
            throw new IllegalArgumentException("Nothing to import.");
        }
        final ImportResult result = new ImportResult();
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                LearnerPolicy.Actor actor = actor();
                if (!LearnerPolicy.canCreate(actor, streamId)) {
                    throw new SecurityException(
                            "Only an admin or the class teacher can add "
                                    + "learners to this stream.");
                }
                requireGradeStream(gradeId, streamId);
                // Validate the whole batch against the device BEFORE
                // queueing anything, so errors name the paste line.
                for (LearnerImportParser.Row row : parsed.rows) {
                    LearnerInput probe = new LearnerInput(row.fullName,
                            row.roll == null ? Integer.valueOf(1) : row.roll,
                            row.gender, gradeId, streamId,
                            row.admissionNumber);
                    LearnerInput valid = LearnerValidation.validateLearner(probe);
                    try {
                        requireAdmissionFree(valid.admissionNumber, "");
                    } catch (IllegalArgumentException e) {
                        throw new IllegalArgumentException(
                                "Line " + row.line + ": " + e.getMessage()
                                        + " Nothing was imported.");
                    }
                    LearnerEntity duplicate = possibleDuplicate(valid, "");
                    if (duplicate != null) {
                        throw new IllegalArgumentException(
                                "Line " + row.line + ": a learner called "
                                        + duplicate.fullName + " already "
                                        + "exists in this class. Import "
                                        + "stopped; nothing was imported. "
                                        + "Register that learner separately "
                                        + "if they are a different person.");
                    }
                }
                int nextRoll = nextRollInClass(gradeId, streamId);
                java.util.Set<Integer> usedRolls =
                        new java.util.HashSet<Integer>();
                for (LearnerImportParser.Row row : parsed.rows) {
                    if (row.roll != null) usedRolls.add(row.roll);
                }
                OutboxWriter writer = new OutboxWriter(db, accountId, schoolId);
                for (LearnerImportParser.Row row : parsed.rows) {
                    Integer roll = row.roll;
                    if (roll == null) {
                        while (usedRolls.contains(Integer.valueOf(nextRoll))) {
                            nextRoll++;
                        }
                        roll = Integer.valueOf(nextRoll++);
                        usedRolls.add(roll);
                    }
                    LearnerInput valid = LearnerValidation.validateLearner(
                            new LearnerInput(row.fullName, roll, row.gender,
                                    gradeId, streamId, row.admissionNumber));
                    final LearnerEntity entity = new LearnerEntity();
                    entity.id = LearnerValidation.newClientId("lrn");
                    applyInput(entity, valid);
                    entity.status = "active";
                    entity.roll = String.valueOf(roll.intValue());
                    entity.schoolId = schoolId;
                    entity.accountId = accountId;
                    entity.syncState = "pending";
                    entity.localUpdatedAt = SyncTime.nowIso();
                    writer.enqueue("learners", OutboxWriter.KIND_UPSERT,
                            SyncEntityRegistry.entityKey(
                                    new String[]{entity.id}),
                            learnerPayload(entity, valid), null, null, null,
                            new Runnable() {
                                @Override public void run() {
                                    db.learnerDao().upsertLearner(entity);
                                }
                            });
                    result.imported++;
                    if (valid.admissionNumber == null) {
                        result.admissionAssignedOnSync++;
                    }
                }
                result.gradeName = gradeNames().get(gradeId);
                result.streamName = streamNames().get(streamId);
            }
        });
        return result;
    }

    /**
     * Portal roster Move up / Move back: an ordinary learner upsert
     * with the adjacent grade and the same-named stream, queued in
     * the outbox in one transaction. Permission is the edit rule for
     * BOTH the current and target streams. The payload needs the
     * roll; when this device does not know it yet the move fails
     * closed and tells the teacher to open the learner and save with
     * a roll first, rather than inventing one.
     */
    public MoveResult moveLearner(final String learnerId,
                                  final int direction) {
        requireEnabled();
        final MoveResult result = new MoveResult();
        result.learnerId = learnerId;
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                final LearnerEntity row = requireLearner(learnerId);
                List<LearnerMovePolicy.GradeOption> grades =
                        new ArrayList<LearnerMovePolicy.GradeOption>();
                for (GradeEntity grade : db.structureDao().grades(accountId)) {
                    grades.add(new LearnerMovePolicy.GradeOption(
                            grade.id, grade.name, grade.level,
                            grade.sortOrder));
                }
                List<LearnerMovePolicy.StreamOption> streams =
                        new ArrayList<LearnerMovePolicy.StreamOption>();
                Cursor cursor = db.getOpenHelper().getWritableDatabase()
                        .query("SELECT id, grade_id, name FROM streams"
                                + " WHERE account_id = ?"
                                + " AND is_tombstone = 0",
                                new Object[]{accountId});
                try {
                    while (cursor.moveToNext()) {
                        streams.add(new LearnerMovePolicy.StreamOption(
                                cursor.getString(0), cursor.getString(1),
                                cursor.getString(2)));
                    }
                } finally {
                    cursor.close();
                }
                LearnerMovePolicy.Decision decision =
                        LearnerMovePolicy.target(grades, streams,
                                row.gradeId, streamNames().get(row.streamId),
                                direction);
                if (!decision.allowed()) {
                    throw new IllegalStateException(decision.reason);
                }
                LearnerPolicy.Actor actor = actor();
                if (!LearnerPolicy.canEdit(actor, row.streamId,
                        decision.target.streamId)) {
                    throw new SecurityException(
                            "Only an admin, or the class teacher of both "
                                    + "streams, can move this learner.");
                }
                Integer roll = parseRoll(row.roll);
                if (roll == null) {
                    throw new IllegalStateException(
                            "This learner's roll number is not saved on "
                                    + "this device yet. Open the learner, "
                                    + "enter the roll number and save, then "
                                    + "move them.");
                }
                LearnerInput valid = LearnerValidation.validateLearner(
                        new LearnerInput(row.fullName, roll, row.gender,
                                decision.target.gradeId,
                                decision.target.streamId,
                                row.admissionNumber));
                String keptAdmission = row.admissionNumber;
                applyInput(row, valid);
                if (valid.admissionNumber == null) {
                    row.admissionNumber = keptAdmission;
                }
                row.syncState = "pending";
                row.localUpdatedAt = SyncTime.nowIso();
                Long baseVersion = row.serverVersion == 0
                        ? null : row.serverVersion;
                OutboxWriter writer = new OutboxWriter(db, accountId, schoolId);
                writer.enqueue("learners", OutboxWriter.KIND_UPSERT,
                        SyncEntityRegistry.entityKey(new String[]{row.id}),
                        learnerPayload(row, valid), baseVersion, row.baseHash,
                        null, new Runnable() {
                            @Override public void run() {
                                db.learnerDao().upsertLearner(row);
                            }
                        });
                result.gradeName = decision.target.gradeName;
                result.streamName = decision.target.streamName;
            }
        });
        return result;
    }

    private int nextRollInClass(String gradeId, String streamId) {
        int highest = 0;
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT roll FROM learners WHERE account_id = ?"
                        + " AND is_tombstone = 0 AND grade_id = ?"
                        + " AND stream_id = ?",
                new Object[]{accountId, gradeId, streamId});
        try {
            while (cursor.moveToNext()) {
                Integer roll = cursor.isNull(0)
                        ? null : parseRoll(cursor.getString(0));
                if (roll != null && roll.intValue() > highest) {
                    highest = roll.intValue();
                }
            }
        } finally {
            cursor.close();
        }
        return highest + 1;
    }

    private static Integer parseRoll(String roll) {
        if (roll == null) return null;
        try {
            double value = Double.parseDouble(roll.trim());
            if (value != Math.floor(value) || value < 1) return null;
            return Integer.valueOf((int) value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String joinErrors(List<String> errors) {
        StringBuilder joined = new StringBuilder();
        for (String error : errors) {
            if (joined.length() > 0) joined.append("\n");
            joined.append(error);
        }
        return joined.toString();
    }

    /** Save/edit one guardian contact for an existing learner. */
    public String saveGuardian(final String learnerId, GuardianInput guardian) {
        requireEnabled();
        final GuardianInput valid = LearnerValidation.validateGuardian(guardian);
        final String[] operationId = new String[1];
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                LearnerEntity learner = requireLearner(learnerId);
                LearnerPolicy.Actor actor = actor();
                if (!LearnerPolicy.canAccessGuardian(actor, learner.streamId)) {
                    throw new SecurityException(
                            "Only school admins and the assigned class teacher "
                                    + "can access this learner's contact information.");
                }
                OutboxWriter writer = new OutboxWriter(db, accountId, schoolId);
                operationId[0] = enqueueGuardian(writer, learnerId, valid,
                        pendingLearnerOperation(learnerId));
            }
        });
        return operationId[0];
    }

    /**
     * Archive a learner: local tombstone plus a kind=delete outbox
     * operation, only where authorised. A learner created offline and
     * archived before first sync coalesces to no operation at all
     * (OutboxWriter create+delete cancellation).
     */
    public void archive(final String learnerId) {
        requireEnabled();
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                archiveInTransaction(learnerId, false);
            }
        });
    }

    /** Archive one learner inside the caller's Room transaction. */
    private void archiveInTransaction(String learnerId,
                                      boolean superAdminOnly) {
        final LearnerEntity row = requireLearner(learnerId);
        LearnerPolicy.Actor actor = actor();
        if (superAdminOnly && !"super_admin".equals(actor.role)) {
            throw new SecurityException(
                    "Archiving selected learners is for the Super Admin.");
        }
        if (!LearnerPolicy.canArchive(actor, row.streamId)) {
            throw new SecurityException("You cannot remove this learner.");
        }
        Long baseVersion = row.serverVersion == 0 ? null : row.serverVersion;
        String baseHash = row.baseHash;
        OutboxWriter writer = new OutboxWriter(db, accountId, schoolId);
        writer.enqueue("learners", OutboxWriter.KIND_DELETE,
                SyncEntityRegistry.entityKey(new String[]{row.id}),
                null, baseVersion, baseHash, null,
                new Runnable() {
                    @Override public void run() {
                        row.status = "archived";
                        row.isTombstone = true;
                        row.syncState = "pending";
                        row.localUpdatedAt = SyncTime.nowIso();
                        db.learnerDao().upsertLearner(row);
                    }
                });
    }

    /**
     * Portal bulk card, offline: archive every selected learner in
     * ONE transaction (Super Admin, as online). Any refusal rolls
     * the whole batch back; historical marks are retained.
     */
    public int bulkArchive(final List<String> learnerIds) {
        requireEnabled();
        final List<String> ids = cleanIds(learnerIds);
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                for (String id : ids) archiveInTransaction(id, true);
            }
        });
        return ids.size();
    }

    /**
     * Portal bulk move, offline edition: move every selected
     * learner to the destination grade/stream as ordinary learner
     * upserts in ONE transaction. The portal destination academic
     * year (a separate year placement) has no offline entity, so
     * this changes the current placement only; the view says so.
     * Every learner must have a roll on this device and the actor
     * must be able to edit both streams, or nothing moves.
     */
    public int bulkMove(final List<String> learnerIds,
                        final String gradeId, final String streamId) {
        requireEnabled();
        final List<String> ids = cleanIds(learnerIds);
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                requireGradeStream(gradeId, streamId);
                LearnerPolicy.Actor actor = actor();
                // Validate the whole batch before queueing anything.
                List<LearnerEntity> rows = new ArrayList<LearnerEntity>();
                for (String id : ids) {
                    LearnerEntity row = requireLearner(id);
                    if (!LearnerPolicy.canEdit(actor, row.streamId,
                            streamId)) {
                        throw new SecurityException(
                                "Only an admin, or the class teacher of "
                                        + "both streams, can move these "
                                        + "learners. Nothing was moved.");
                    }
                    if (parseRoll(row.roll) == null) {
                        throw new IllegalStateException(
                                "A selected learner's roll number is not "
                                        + "saved on this device yet. Open "
                                        + "that learner, enter the roll "
                                        + "number and save, then move "
                                        + "them. Nothing was moved.");
                    }
                    rows.add(row);
                }
                OutboxWriter writer = new OutboxWriter(db, accountId,
                        schoolId);
                for (final LearnerEntity row : rows) {
                    LearnerInput valid = LearnerValidation.validateLearner(
                            new LearnerInput(row.fullName,
                                    parseRoll(row.roll), row.gender,
                                    gradeId, streamId,
                                    row.admissionNumber));
                    String keptAdmission = row.admissionNumber;
                    applyInput(row, valid);
                    if (valid.admissionNumber == null) {
                        row.admissionNumber = keptAdmission;
                    }
                    row.syncState = "pending";
                    row.localUpdatedAt = SyncTime.nowIso();
                    Long baseVersion = row.serverVersion == 0
                            ? null : Long.valueOf(row.serverVersion);
                    writer.enqueue("learners", OutboxWriter.KIND_UPSERT,
                            SyncEntityRegistry.entityKey(
                                    new String[]{row.id}),
                            learnerPayload(row, valid), baseVersion,
                            row.baseHash, null, new Runnable() {
                                @Override public void run() {
                                    db.learnerDao().upsertLearner(row);
                                }
                            });
                }
            }
        });
        return ids.size();
    }

    private static List<String> cleanIds(List<String> learnerIds) {
        List<String> ids = new ArrayList<String>();
        if (learnerIds != null) {
            for (String id : learnerIds) {
                if (id != null && !id.trim().isEmpty()
                        && !ids.contains(id.trim())) {
                    ids.add(id.trim());
                }
            }
        }
        if (ids.isEmpty()) {
            throw new IllegalArgumentException(
                    "Select one or more learners first.");
        }
        return ids;
    }

    /**
     * Archived learners saved on this device (Super Admin, as
     * online), newest name order. Includes learners archived on
     * this device whose archive has not synced yet.
     */
    public List<Summary> archivedLearners(String query) {
        return archivedLearners(query, 50, 0);
    }

    /** One page of archived learners; pair with countArchived. */
    public List<Summary> archivedLearners(String query, int limit,
                                          int offset) {
        LearnerPolicy.Actor actor = actor();
        if (!"super_admin".equals(actor.role)) {
            throw new SecurityException(
                    "Archived learners are for the Super Admin.");
        }
        String needle = query == null ? "" : query.trim();
        String pattern = "%" + escapeLike(needle) + "%";
        List<Summary> out = new ArrayList<Summary>();
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT * FROM learners WHERE account_id = ?"
                        + " AND status = 'archived'"
                        + " AND (full_name LIKE ? ESCAPE '\\'"
                        + " OR admission_number LIKE ? ESCAPE '\\')"
                        + " ORDER BY full_name LIMIT ? OFFSET ?",
                new Object[]{accountId, pattern, pattern,
                        Math.max(1, limit), Math.max(0, offset)});
        try {
            java.util.Map<String, String> gradeNames = gradeNames();
            java.util.Map<String, String> streamNames = streamNames();
            while (cursor.moveToNext()) {
                out.add(summary(learnerFrom(cursor), gradeNames,
                        streamNames));
            }
        } finally {
            cursor.close();
        }
        return out;
    }

    /** Total archived matching query, for "X of Y archived". */
    public int countArchived(String query) {
        LearnerPolicy.Actor actor = actor();
        if (!"super_admin".equals(actor.role)) {
            throw new SecurityException(
                    "Archived learners are for the Super Admin.");
        }
        String needle = query == null ? "" : query.trim();
        String pattern = "%" + escapeLike(needle) + "%";
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT COUNT(*) FROM learners WHERE account_id = ?"
                        + " AND status = 'archived'"
                        + " AND (full_name LIKE ? ESCAPE '\\'"
                        + " OR admission_number LIKE ? ESCAPE '\\')",
                new Object[]{accountId, pattern, pattern});
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally { cursor.close(); }
    }

    /**
     * Restore an archived learner where the entity permits it
     * offline: only while the archive is still a pending/failed
     * outbox delete on this device, which is cancelled and the row
     * reactivated in the same transaction. Once the archive has
     * synced, status cannot change in a learner upsert (the server
     * rejects it), so restoring is honestly online-only.
     */
    public void restoreArchived(final String learnerId) {
        requireEnabled();
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                LearnerPolicy.Actor actor = actor();
                if (!"super_admin".equals(actor.role)) {
                    throw new SecurityException(
                            "Restoring archived learners is for the "
                                    + "Super Admin.");
                }
                if (learnerId == null || learnerId.trim().isEmpty()) {
                    throw new IllegalArgumentException("Choose a learner.");
                }
                LearnerEntity row = db.learnerDao().learner(accountId,
                        learnerId.trim());
                if (row == null || !"archived".equals(row.status)) {
                    throw new IllegalArgumentException(
                            "That archived learner is not saved on this "
                                    + "device.");
                }
                String entityKey = SyncEntityRegistry.entityKey(
                        new String[]{row.id});
                String deleteOperationId = null;
                Cursor cursor = db.getOpenHelper().getWritableDatabase()
                        .query("SELECT operation_id FROM outbox_operations"
                                + " WHERE account_id = ?"
                                + " AND entity = 'learners'"
                                + " AND entity_key = ? AND kind = 'delete'"
                                + " AND state IN ('pending', 'failed')"
                                + " ORDER BY seq LIMIT 1",
                                new Object[]{accountId, entityKey});
                try {
                    if (cursor.moveToFirst()) {
                        deleteOperationId = cursor.getString(0);
                    }
                } finally {
                    cursor.close();
                }
                if (deleteOperationId == null) {
                    throw new IllegalStateException(
                            "This learner's archive has already synced, "
                                    + "so restoring them is done in the "
                                    + "online school portal. Nothing was "
                                    + "changed on this device.");
                }
                db.syncDao().deleteOutbox(accountId, deleteOperationId);
                row.status = "active";
                row.isTombstone = false;
                row.syncState = pendingLearnerOperation(row.id) == null
                        ? "clean" : "pending";
                row.localUpdatedAt = SyncTime.nowIso();
                db.learnerDao().upsertLearner(row);
            }
        });
    }

    // -------------------------------------------------------------- helpers

    /** Carries the checked duplicate out of the transaction runnable. */
    private static final class DuplicateSignal extends RuntimeException {
        final LearnerEntity existing;
        DuplicateSignal(LearnerEntity existing) { this.existing = existing; }
    }

    private String enqueueGuardian(OutboxWriter writer, String learnerId,
                                   GuardianInput valid, String dependsOn) {
        final String contactId = valid.id == null
                ? LearnerValidation.newClientId("gct") : valid.id;
        final GuardianEntity guardian = new GuardianEntity();
        guardian.id = existingGuardianId(contactId, learnerId);
        if (guardian.id == null) guardian.id = LearnerValidation.newClientId("grd");
        guardian.fullName = valid.name;
        guardian.relationship = valid.relationship.isEmpty()
                ? null : valid.relationship;
        guardian.schoolId = schoolId;
        guardian.accountId = accountId;
        guardian.syncState = "pending";
        guardian.localUpdatedAt = SyncTime.nowIso();

        final List<GuardianContactEntity> contacts =
                new ArrayList<GuardianContactEntity>();
        if (!valid.phone.isEmpty()) {
            contacts.add(contact(contactId, guardian.id, learnerId,
                    "phone", valid.phone, true));
        }
        if (!valid.email.isEmpty()) {
            contacts.add(contact(contactId + "-email", guardian.id, learnerId,
                    "email", valid.email, valid.phone.isEmpty()));
        }
        JSONObject data = new JSONObject();
        try {
            data.put("id", contactId);
            data.put("learnerId", learnerId);
            data.put("name", valid.name);
            data.put("relationship", valid.relationship);
            data.put("phone", valid.phone);
            data.put("email", valid.email);
            data.put("preferredChannel", valid.preferredChannel);
            data.put("notes", valid.notes);
        } catch (Exception e) {
            throw new IllegalStateException("Could not queue this guardian contact.", e);
        }
        OutboxWriter.EnqueueResult enqueued = writer.enqueue(
                "guardian_contacts", OutboxWriter.KIND_UPSERT,
                SyncEntityRegistry.entityKey(new String[]{contactId}),
                data, null, null, dependsOn,
                new Runnable() {
                    @Override public void run() {
                        db.learnerDao().upsertGuardians(single(guardian));
                        // Replace this guardian's previous contact rows so
                        // a removed phone/email does not linger locally.
                        for (GuardianContactEntity old
                                : db.learnerDao().contactsForLearner(accountId, learnerId)) {
                            if (guardian.id.equals(old.guardianId)) {
                                old.isTombstone = true;
                                old.syncState = "pending";
                                old.localUpdatedAt = SyncTime.nowIso();
                                db.learnerDao().upsertGuardianContacts(single(old));
                            }
                        }
                        db.learnerDao().upsertGuardianContacts(contacts);
                    }
                });
        return enqueued.operationId;
    }

    private GuardianContactEntity contact(String id, String guardianId,
                                          String learnerId, String kind,
                                          String value, boolean primary) {
        GuardianContactEntity row = new GuardianContactEntity();
        row.id = id;
        row.guardianId = guardianId;
        row.learnerId = learnerId;
        row.kind = kind;
        row.value = value;
        row.isPrimary = primary;
        row.schoolId = schoolId;
        row.accountId = accountId;
        row.syncState = "pending";
        row.localUpdatedAt = SyncTime.nowIso();
        return row;
    }

    private String existingGuardianId(String contactId, String learnerId) {
        for (GuardianContactEntity row
                : db.learnerDao().contactsForLearner(accountId, learnerId)) {
            if (contactId.equals(row.id)
                    || (contactId + "-email").equals(row.id)) {
                return row.guardianId;
            }
        }
        return null;
    }

    private List<Guardian> guardiansFor(String learnerId) {
        List<Guardian> guardians = new ArrayList<Guardian>();
        java.util.Map<String, Guardian> byGuardian =
                new java.util.LinkedHashMap<String, Guardian>();
        for (GuardianContactEntity contact
                : db.learnerDao().contactsForLearner(accountId, learnerId)) {
            Guardian guardian = byGuardian.get(contact.guardianId);
            if (guardian == null) {
                guardian = new Guardian();
                guardian.guardianId = contact.guardianId;
                guardian.contactId = contact.id.endsWith("-email")
                        ? contact.id.substring(0, contact.id.length() - 6)
                        : contact.id;
                guardian.pendingSync = "pending".equals(contact.syncState);
                Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                        "SELECT full_name, relationship FROM guardians"
                                + " WHERE account_id = ? AND id = ?"
                                + " AND is_tombstone = 0 LIMIT 1",
                        new Object[]{accountId, contact.guardianId});
                try {
                    if (cursor.moveToFirst()) {
                        guardian.name = cursor.getString(0);
                        guardian.relationship = cursor.getString(1);
                    }
                } finally {
                    cursor.close();
                }
                byGuardian.put(contact.guardianId, guardian);
                guardians.add(guardian);
            }
            if ("phone".equals(contact.kind)) guardian.phone = contact.value;
            else if ("email".equals(contact.kind)) guardian.email = contact.value;
            if ("pending".equals(contact.syncState)) guardian.pendingSync = true;
        }
        return guardians;
    }

    private JSONObject learnerPayload(LearnerEntity row, LearnerInput valid) {
        JSONObject data = new JSONObject();
        try {
            data.put("id", row.id);
            data.put("roll", valid.roll.intValue());
            data.put("fullName", valid.fullName);
            data.put("gender", valid.gender);
            data.put("gradeId", valid.gradeId);
            data.put("streamId", valid.streamId);
            // status/cohortYear omitted: server keeps/defaults them and
            // rejects status changes in an upsert. admissionNumber
            // omitted when blank: server assigns on create, keeps on edit.
            if (valid.admissionNumber != null) {
                data.put("admissionNumber", valid.admissionNumber);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Could not queue this learner.", e);
        }
        return data;
    }

    private void applyInput(LearnerEntity row, LearnerInput valid) {
        row.fullName = valid.fullName;
        row.gender = valid.gender;
        row.gradeId = valid.gradeId;
        row.streamId = valid.streamId;
        row.admissionNumber = valid.admissionNumber;
        // Keep the roll the teacher just entered on the device too, so
        // the roster No. column and Move up/back work before sync.
        row.roll = valid.roll == null
                ? row.roll : String.valueOf(valid.roll.intValue());
        row.isTombstone = false;
    }

    private LearnerEntity possibleDuplicate(LearnerInput valid, String selfId) {
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT * FROM learners WHERE account_id = ? AND is_tombstone = 0"
                        + " AND (status = 'active' OR status = '')"
                        + " AND grade_id = ? AND stream_id = ? AND gender = ?"
                        + " AND id <> ?",
                new Object[]{accountId, valid.gradeId, valid.streamId,
                        valid.gender, selfId});
        try {
            String wanted = LearnerValidation.normalisedName(valid.fullName);
            while (cursor.moveToNext()) {
                LearnerEntity row = learnerFrom(cursor);
                if (wanted.equals(LearnerValidation.normalisedName(row.fullName))) {
                    return row;
                }
            }
            return null;
        } finally {
            cursor.close();
        }
    }

    private void requireAdmissionFree(String admissionNumber, String selfId) {
        if (admissionNumber == null) return;
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT id FROM learners WHERE account_id = ?"
                        + " AND upper(admission_number) = ? AND id <> ? LIMIT 1",
                new Object[]{accountId, admissionNumber, selfId});
        try {
            if (cursor.moveToFirst()) {
                throw new IllegalArgumentException(
                        "Admission number already used by another learner.");
            }
        } finally {
            cursor.close();
        }
    }

    private void requireGradeStream(String gradeId, String streamId) {
        boolean gradeFound = false;
        for (GradeEntity grade : db.structureDao().grades(accountId)) {
            if (gradeId.equals(grade.id)) gradeFound = true;
        }
        if (!gradeFound) {
            throw new IllegalStateException(
                    "The selected grade is not saved on this device yet. Sync first.");
        }
        for (StreamEntity stream : db.structureDao().streamsForGrade(accountId, gradeId)) {
            if (streamId.equals(stream.id)) return;
        }
        throw new IllegalStateException(
                "The selected stream does not belong to the grade, or is not "
                        + "saved on this device yet. Sync first.");
    }

    /** Pending learner operation a guardian operation must wait for. */
    private String pendingLearnerOperation(String learnerId) {
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT operation_id FROM outbox_operations WHERE account_id = ?"
                        + " AND entity = 'learners' AND entity_key = ?"
                        + " AND state IN ('pending', 'failed', 'in_flight')"
                        + " ORDER BY seq LIMIT 1",
                new Object[]{accountId,
                        SyncEntityRegistry.entityKey(new String[]{learnerId})});
        try {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        } finally {
            cursor.close();
        }
    }

    private LearnerPolicy.Actor actor() {
        AccountProfileEntity profile = db.accountDao().accountProfile(accountId);
        if (profile == null || profile.role == null) {
            throw new IllegalStateException(
                    "This device is not enrolled for offline learners yet. "
                            + "Sign in and sync first.");
        }
        LearnerPolicy.Actor actor = new LearnerPolicy.Actor();
        actor.role = profile.role;
        actor.learnerId = profile.learnerId;
        for (AssignmentEntity assignment
                : db.accountDao().assignmentsForStaff(accountId, accountId)) {
            actor.assignments.add(new LearnerPolicy.Assignment(
                    assignment.kind, assignment.streamId));
        }
        for (ParentLinkEntity link : db.learnerDao().parentLinks(accountId)) {
            actor.linkedLearnerIds.add(link.learnerId);
        }
        return actor;
    }

    private LearnerEntity requireLearner(String learnerId) {
        if (learnerId == null || learnerId.trim().isEmpty()) {
            throw new IllegalArgumentException("Choose a learner.");
        }
        LearnerEntity row = db.learnerDao().learner(accountId, learnerId.trim());
        if (row == null || !isActive(row)) {
            throw new IllegalArgumentException(
                    "That learner is not saved on this device.");
        }
        return row;
    }

    private Summary summary(LearnerEntity row) {
        return summary(row, gradeNames(), streamNames());
    }

    private java.util.Map<String, String> gradeNames() {
        java.util.Map<String, String> names =
                new java.util.HashMap<String, String>();
        for (GradeEntity grade : db.structureDao().grades(accountId)) {
            names.put(grade.id, grade.name);
        }
        return names;
    }

    private java.util.Map<String, String> streamNames() {
        java.util.Map<String, String> names =
                new java.util.HashMap<String, String>();
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT id, name FROM streams WHERE account_id = ?"
                        + " AND is_tombstone = 0",
                new Object[]{accountId});
        try {
            while (cursor.moveToNext()) {
                names.put(cursor.getString(0), cursor.getString(1));
            }
        } finally {
            cursor.close();
        }
        return names;
    }

    private Summary summary(LearnerEntity row,
                            java.util.Map<String, String> gradeNames,
                            java.util.Map<String, String> streamNames) {
        Summary summary = new Summary();
        summary.id = row.id;
        summary.fullName = row.fullName;
        summary.admissionNumber = row.admissionNumber;
        summary.gender = row.gender;
        summary.gradeId = row.gradeId;
        summary.streamId = row.streamId;
        summary.pendingSync = "pending".equals(row.syncState);
        summary.provisionalAdmission = row.admissionNumber == null
                || row.admissionNumber.trim().isEmpty();
        summary.roll = row.roll;
        summary.cohortYear = row.cohortYear;
        summary.gradeName = gradeNames.get(row.gradeId);
        summary.streamName = streamNames.get(row.streamId);
        return summary;
    }

    private LearnerEntity learnerFrom(Cursor cursor) {
        LearnerEntity row = new LearnerEntity();
        row.id = text(cursor, "id");
        row.fullName = text(cursor, "full_name");
        row.admissionNumber = text(cursor, "admission_number");
        row.gender = text(cursor, "gender");
        row.dateOfBirth = text(cursor, "date_of_birth");
        row.gradeId = text(cursor, "grade_id");
        row.streamId = text(cursor, "stream_id");
        row.status = text(cursor, "status");
        row.roll = text(cursor, "roll");
        row.cohortYear = text(cursor, "cohort_year");
        row.schoolId = text(cursor, "school_id");
        row.accountId = accountId;
        row.serverVersion = cursor.getLong(
                cursor.getColumnIndexOrThrow("server_version"));
        row.serverHash = text(cursor, "server_hash");
        row.baseHash = text(cursor, "base_hash");
        row.syncState = text(cursor, "sync_state");
        row.isTombstone = cursor.getInt(
                cursor.getColumnIndexOrThrow("is_tombstone")) != 0;
        return row;
    }

    private static String text(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        return index < 0 || cursor.isNull(index) ? null : cursor.getString(index);
    }

    private static boolean isActive(LearnerEntity row) {
        return row.status == null || row.status.isEmpty()
                || "active".equals(row.status);
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private void requireEnabled() {
        if (!flags.learnersCrudEnabled()) {
            throw new IllegalStateException(
                    "Native learner editing is not enabled on this device yet.");
        }
    }

    private static <T> List<T> single(T row) {
        List<T> list = new ArrayList<T>();
        list.add(row);
        return list;
    }
}
