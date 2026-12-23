package com.mukuyujuniorschool.portal.marks;

import android.database.Cursor;
import com.mukuyujuniorschool.portal.structured.AccountProfileEntity;
import com.mukuyujuniorschool.portal.structured.AssignmentEntity;
import com.mukuyujuniorschool.portal.structured.ClassSheetRow;
import com.mukuyujuniorschool.portal.structured.GradingBandEntity;
import com.mukuyujuniorschool.portal.structured.MarkControlEntity;
import com.mukuyujuniorschool.portal.structured.MarkEntity;
import com.mukuyujuniorschool.portal.structured.SubjectRemarkEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.sync.OutboxWriter;
import com.mukuyujuniorschool.portal.sync.SyncEntityRegistry;
import com.mukuyujuniorschool.portal.sync.SyncTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/**
 * Phase 2 native marks: class/subject/exam sheet over the structured
 * Room database. Saving writes every changed mark AND its outbox
 * operation in ONE Room transaction (OutboxWriter joins the same
 * transaction), so a crash cannot keep one without the other. Blank
 * means missing: clearing an existing mark queues a delete and
 * tombstones the local row; missing marks are never stored as zero.
 * Locks/deadline/assignment are enforced offline via MarksPolicy before
 * anything is queued; the server re-checks on push (S7).
 * Flag-gated/inert until the shell routes here after provisioning.
 */
public final class MarksRepository {
    public static final class Selection {
        public String gradeId;
        public String streamId;
        public String subjectId;
        public String examId;
        public String yearId;
        public String termId;
    }

    public static final class Entry {
        public String learnerId;
        /** Raw cell text; blank = missing. */
        public String scoreText;
        public Entry(String learnerId, String scoreText) {
            this.learnerId = learnerId;
            this.scoreText = scoreText;
        }
    }

    public static final class SaveResult {
        public int saved;
        public int cleared;
        public int unchanged;
    }

    private final MukuyuNativeDatabase db;
    private final String accountId;
    private final String schoolId;

    public MarksRepository(MukuyuNativeDatabase db, String accountId, String schoolId) {
        this.db = db;
        this.accountId = accountId;
        this.schoolId = schoolId == null ? "" : schoolId;
    }

    public List<ClassSheetRow> sheet(Selection selection) {
        if (!canViewSheet(selection)) {
            return new ArrayList<ClassSheetRow>();
        }
        java.util.List<ClassSheetRow> all = new java.util.ArrayList<ClassSheetRow>();
        for (int offset = 0; ; offset += 500) {
            java.util.List<ClassSheetRow> page = db.marksDao().classSheet(accountId, selection.gradeId, selection.streamId,
                selection.subjectId, selection.examId, selection.yearId, selection.termId, 500, offset);
            all.addAll(page);
            if (page.size() < 500) break;
        }
        return all;
    }

    /** Mark-control view flags: hide marks this actor may not view. */
    public boolean canViewSheet(Selection selection) {
        AccountProfileEntity profile = db.accountDao().accountProfile(accountId);
        if (profile == null) return false;
        MarkControlEntity control = db.structureDao().markControl(
                accountId, selection.yearId, selection.termId, selection.examId);
        boolean[] kinds = assignmentKinds(selection);
        return MarksPolicy.canView(profile.role, profile.isDeputy,
                kinds[0], kinds[1], kinds[2], flagsOf(control));
    }

    static MarksPolicy.Flags flagsOf(MarkControlEntity control) {
        if (control == null) return null;
        MarksPolicy.Flags flags = new MarksPolicy.Flags();
        flags.adminsCanEnter = control.adminsCanEnter;
        flags.subjectTeachersCanEnter = control.subjectTeachersCanEnter;
        flags.classTeachersCanEnter = control.classTeachersCanEnter;
        flags.classTeachersAllSubjects = control.classTeachersAllSubjects;
        flags.adminsCanViewMarks = control.adminsCanViewMarks;
        flags.subjectTeachersCanViewMarks = control.subjectTeachersCanViewMarks;
        flags.classTeachersCanViewMarks = control.classTeachersCanViewMarks;
        flags.adminsCanEditLocked = control.adminsCanEditLocked;
        flags.subjectTeachersCanEditLocked = control.subjectTeachersCanEditLocked;
        flags.classTeachersCanEditLocked = control.classTeachersCanEditLocked;
        return flags;
    }

    /**
     * {subjectAssigned, classAssigned, dosAssigned} mirroring the
     * website assignmentMatches: grade/stream must match when set;
     * class teachers must match the stream; subject teachers/HODs
     * must match the subject.
     */
    private boolean[] assignmentKinds(Selection selection) {
        boolean[] kinds = new boolean[3];
        for (AssignmentEntity assignment
                : db.accountDao().assignmentsForStaff(accountId, accountId)) {
            if (assignment.gradeId != null
                    && !selection.gradeId.equals(assignment.gradeId)) continue;
            if (assignment.streamId != null
                    && !selection.streamId.equals(assignment.streamId)) continue;
            if ("subject_teacher".equals(assignment.kind)
                    || "hod".equals(assignment.kind)) {
                if (selection.subjectId.equals(assignment.subjectId)) {
                    kinds[0] = true;
                }
            } else if ("class_teacher".equals(assignment.kind)) {
                if (selection.streamId.equals(assignment.streamId)) {
                    kinds[1] = true;
                }
            } else if ("dos".equals(assignment.kind)) {
                kinds[2] = true;
            }
        }
        return kinds;
    }

    public List<MarksCalculator.Band> bands() {
        List<GradingBandEntity> rows = db.structureDao().gradingBands(accountId);
        if (rows.isEmpty()) return MarksCalculator.SEEDED_BANDS;
        List<MarksCalculator.Band> bands = new ArrayList<MarksCalculator.Band>();
        for (GradingBandEntity row : rows) {
            if (row.minScore != null) bands.add(new MarksCalculator.Band(row.code, row.minScore));
        }
        return bands.isEmpty() ? MarksCalculator.SEEDED_BANDS : bands;
    }

    public SaveResult saveSheet(final Selection selection, final List<Entry> entries,
                                final long nowMs) {
        // Validate every cell first: one bad mark saves nothing.
        final Map<String, Double> parsed = new LinkedHashMap<String, Double>();
        for (Entry entry : entries) {
            // Duplicate learner rows must never silently coalesce
            // last-wins: refuse the whole sheet, save nothing.
            if (parsed.containsKey(entry.learnerId)) {
                throw new IllegalArgumentException(
                        learnerName(entry.learnerId)
                        + ": this learner appears twice on the sheet. Nothing was saved.");
            }
            try {
                parsed.put(entry.learnerId, MarksCalculator.parseScore(entry.scoreText));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        learnerName(entry.learnerId) + ": " + e.getMessage());
            }
        }
        final SaveResult result = new SaveResult();
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                AccountProfileEntity profile = db.accountDao().accountProfile(accountId);
                String role = profile == null ? null : profile.role;
                MarkControlEntity control = db.structureDao().markControl(
                        accountId, selection.yearId, selection.termId, selection.examId);
                final boolean[] kinds = assignmentKinds(selection);
                OutboxWriter writer = new OutboxWriter(db, accountId, schoolId);
                for (Map.Entry<String, Double> cell : parsed.entrySet()) {
                    String learnerId = cell.getKey();
                    Double score = cell.getValue();
                    // Including tombstones: mark() hides a cleared
                    // row, which would lose its server version/base
                    // and queue a second op beside the pending delete.
                    MarkEntity existing = db.marksDao().markIncludingTombstone(
                            accountId, learnerId,
                            selection.subjectId, selection.examId,
                            selection.yearId, selection.termId);
                    // A tombstoned row is a pending delete: re-entering
                    // the same score must queue an upsert that cancels
                    // the delete, not read as "unchanged" while the
                    // delete still syncs. Clearing an already-tombstoned
                    // row is the true no-op.
                    boolean unchanged = (existing == null && score == null)
                            || (existing != null && existing.isTombstone
                                    && score == null)
                            || (existing != null && !existing.isTombstone
                                    && score != null
                                    && existing.score != null
                                    && Double.compare(existing.score, score) == 0);
                    if (unchanged) {
                        // As with remarks: an unchanged mark writes
                        // nothing, so it must never block the sheet
                        // on a learner who has since left the class.
                        result.unchanged++;
                        continue;
                    }
                    // Fail closed: a sheet/import entry may only write
                    // for an active learner in the selected grade and
                    // stream on this device, never an arbitrary id.
                    requireLearnerInClass(selection, learnerId);
                    // No settings row = online default (open, no
                    // deadline), matching markControlFor online;
                    // never block an authorised save for missing
                    // settings. Known locks still enforce below.
                    MarksPolicy.Decision decision = MarksPolicy.canSave(
                            role, profile != null && profile.isDeputy,
                            control != null,
                            control == null || control.entryOpen,
                            control == null || control.editOpen,
                            deadlineMs(control), nowMs,
                            countsAsEdit(existing),
                            kinds[0], kinds[1], kinds[2], flagsOf(control));
                    if (!decision.allowed) {
                        throw new IllegalStateException(decision.reason);
                    }
                    String key = SyncEntityRegistry.entityKey(new String[]{
                            learnerId, selection.subjectId, selection.examId,
                            selection.yearId, selection.termId});
                    Long baseVersion = existing == null || existing.serverVersion == 0
                            ? null : existing.serverVersion;
                    String baseHash = existing == null ? null : existing.baseHash;
                    if (score == null) {
                        // Cleared: queue delete, tombstone locally.
                        final MarkEntity tombstone = existing;
                        writer.enqueue("marks", OutboxWriter.KIND_DELETE, key, null,
                                baseVersion, baseHash, null, new Runnable() {
                                    @Override public void run() {
                                        tombstone.isTombstone = true;
                                        tombstone.syncState = "pending";
                                        tombstone.localUpdatedAt = SyncTime.nowIso();
                                        db.marksDao().upsertMark(tombstone);
                                    }
                                });
                        result.cleared++;
                    } else {
                        final MarkEntity row = existing == null ? new MarkEntity() : existing;
                        row.learnerId = learnerId;
                        row.subjectId = selection.subjectId;
                        row.examId = selection.examId;
                        row.yearId = selection.yearId;
                        row.termId = selection.termId;
                        row.score = score;
                        row.status = "recorded";
                        row.gradeId = selection.gradeId;
                        row.streamId = selection.streamId;
                        row.schoolId = schoolId;
                        row.accountId = accountId;
                        row.isTombstone = false;
                        row.syncState = "pending";
                        row.localUpdatedAt = SyncTime.nowIso();
                        JSONObject data = new JSONObject();
                        try {
                            data.put("learnerId", learnerId);
                            data.put("subjectId", selection.subjectId);
                            data.put("examId", selection.examId);
                            data.put("score", score.doubleValue());
                            data.put("yearId", selection.yearId);
                            data.put("termId", selection.termId);
                            data.put("gradeId", selection.gradeId);
                            data.put("streamId", selection.streamId);
                            data.put("status", "recorded");
                        } catch (Exception e) {
                            throw new IllegalStateException("Could not queue this mark.", e);
                        }
                        writer.enqueue("marks", OutboxWriter.KIND_UPSERT, key, data,
                                baseVersion, baseHash, null, new Runnable() {
                                    @Override public void run() {
                                        db.marksDao().upsertMark(row);
                                    }
                                });
                        result.saved++;
                    }
                }
            }
        });
        return result;
    }

    /**
     * Spreadsheet marks import: the parser has matched and validated
     * every line against this class; saving goes through the exact
     * same atomic transaction as typing the sheet (membership, locks,
     * deadline and assignment re-checked per mark, missing excluded,
     * one bad mark saves nothing). Import never clears a mark: blank
     * lines were skipped by the parser, not queued as deletes.
     */
    public SaveResult importSheet(Selection selection,
                                  MarksImportParser.Result parsed,
                                  long nowMs) {
        if (parsed == null || !parsed.errors.isEmpty()
                || parsed.entries.isEmpty()) {
            throw new IllegalArgumentException(parsed == null
                    || parsed.errors.isEmpty()
                    ? "Nothing to import."
                    : joinErrors(parsed.errors));
        }
        return saveSheet(selection, parsed.entries, nowMs);
    }

    /** Current subject remarks for the sheet, by learner id. */
    public Map<String, String> remarksForSheet(Selection selection) {
        Map<String, String> remarks = new LinkedHashMap<String, String>();
        if (!canViewSheet(selection)) return remarks;
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT learner_id, remark FROM subject_remarks"
                        + " WHERE account_id = ? AND is_tombstone = 0"
                        + " AND subject_id = ? AND year_id = ? AND term_id = ?",
                new Object[]{accountId, selection.subjectId,
                        selection.yearId, selection.termId});
        try {
            while (cursor.moveToNext()) {
                remarks.put(cursor.getString(0),
                        cursor.isNull(1) ? "" : cursor.getString(1));
            }
        } finally {
            cursor.close();
        }
        return remarks;
    }

    public static final class RemarkResult {
        public int saved;
        public int cleared;
        public int unchanged;
    }

    /** Remark text cap; longer text is refused, never truncated. */
    public static final int MAX_REMARK_LENGTH = 500;

    /**
     * Save subject remarks for the sheet (portal Subject remarks
     * card). subject_remarks is a synced entity (learnerId,
     * subjectId, yearId, termId, remark), so each changed remark
     * commits its local row AND outbox operation in one transaction;
     * clearing a remark queues a delete and tombstones locally.
     * Permission mirrors mark entry (role, assignment, known locks
     * and deadline via MarksPolicy) and membership in the selected
     * class is re-checked per learner — fail-closed throughout.
     */
    public RemarkResult saveRemarks(final Selection selection,
                                    final Map<String, String> remarks,
                                    final long nowMs) {
        final Map<String, String> cleaned =
                new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> entry : remarks.entrySet()) {
            String text = entry.getValue() == null
                    ? "" : entry.getValue().trim();
            if (text.length() > MAX_REMARK_LENGTH) {
                throw new IllegalArgumentException(
                        learnerName(entry.getKey()) + ": keep the remark "
                                + "under " + MAX_REMARK_LENGTH
                                + " characters.");
            }
            cleaned.put(entry.getKey(), text);
        }
        final RemarkResult result = new RemarkResult();
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                AccountProfileEntity profile =
                        db.accountDao().accountProfile(accountId);
                String role = profile == null ? null : profile.role;
                MarkControlEntity control = db.structureDao().markControl(
                        accountId, selection.yearId, selection.termId,
                        selection.examId);
                final boolean[] kinds = assignmentKinds(selection);
                OutboxWriter writer = new OutboxWriter(db, accountId, schoolId);
                for (Map.Entry<String, String> entry : cleaned.entrySet()) {
                    final String learnerId = entry.getKey();
                    final String text = entry.getValue();
                    final SubjectRemarkEntity existing =
                            remarkRow(selection, learnerId);
                    String existingText = existing == null
                            || existing.remark == null
                            ? "" : existing.remark.trim();
                    // Same tombstone rule as marks: re-typing a cleared
                    // remark must cancel the pending delete.
                    boolean remarkUnchanged = existing == null
                            ? text.isEmpty()
                            : existing.isTombstone
                                    ? text.isEmpty()
                                    : existingText.equals(text);
                    if (remarkUnchanged) {
                        // Unchanged remarks never block on a learner
                        // who has since left the class.
                        result.unchanged++;
                        continue;
                    }
                    requireLearnerInClass(selection, learnerId);
                    MarksPolicy.Decision decision = MarksPolicy.canSave(
                            role, profile != null && profile.isDeputy,
                            control != null,
                            control == null || control.entryOpen,
                            control == null || control.editOpen,
                            deadlineMs(control), nowMs,
                            countsAsEdit(existing),
                            kinds[0], kinds[1], kinds[2], flagsOf(control));
                    if (!decision.allowed) {
                        throw new IllegalStateException(decision.reason);
                    }
                    String key = SyncEntityRegistry.entityKey(new String[]{
                            learnerId, selection.subjectId,
                            selection.yearId, selection.termId});
                    Long baseVersion = existing == null
                            || existing.serverVersion == 0
                            ? null : existing.serverVersion;
                    String baseHash = existing == null
                            ? null : existing.baseHash;
                    if (text.isEmpty()) {
                        writer.enqueue("subject_remarks",
                                OutboxWriter.KIND_DELETE, key, null,
                                baseVersion, baseHash, null, new Runnable() {
                                    @Override public void run() {
                                        existing.isTombstone = true;
                                        existing.syncState = "pending";
                                        existing.localUpdatedAt =
                                                SyncTime.nowIso();
                                        db.marksDao().upsertRemarks(
                                                singleRemark(existing));
                                    }
                                });
                        result.cleared++;
                    } else {
                        final SubjectRemarkEntity row = existing == null
                                ? new SubjectRemarkEntity()
                                : existing;
                        row.learnerId = learnerId;
                        row.subjectId = selection.subjectId;
                        row.yearId = selection.yearId;
                        row.termId = selection.termId;
                        row.remark = text;
                        row.schoolId = schoolId;
                        row.accountId = accountId;
                        row.isTombstone = false;
                        row.syncState = "pending";
                        row.localUpdatedAt = SyncTime.nowIso();
                        JSONObject data = new JSONObject();
                        try {
                            data.put("learnerId", learnerId);
                            data.put("subjectId", selection.subjectId);
                            data.put("yearId", selection.yearId);
                            data.put("termId", selection.termId);
                            data.put("remark", text);
                        } catch (Exception e) {
                            throw new IllegalStateException(
                                    "Could not queue this remark.", e);
                        }
                        writer.enqueue("subject_remarks",
                                OutboxWriter.KIND_UPSERT, key, data,
                                baseVersion, baseHash, null, new Runnable() {
                                    @Override public void run() {
                                        db.marksDao().upsertRemarks(
                                                singleRemark(row));
                                    }
                                });
                        result.saved++;
                    }
                }
            }
        });
        return result;
    }

    private SubjectRemarkEntity
            remarkRow(Selection selection, String learnerId) {
        for (SubjectRemarkEntity row
                : db.marksDao().remarksIncludingTombstone(accountId, learnerId,
                        selection.yearId, selection.termId)) {
            if (selection.subjectId.equals(row.subjectId)) return row;
        }
        return null;
    }

    private static List<SubjectRemarkEntity> singleRemark(
            SubjectRemarkEntity row) {
        List<SubjectRemarkEntity>
                list = new ArrayList<SubjectRemarkEntity>();
        list.add(row);
        return list;
    }

    private void requireLearnerInClass(Selection selection,
                                       String learnerId) {
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT full_name FROM learners WHERE account_id = ?"
                        + " AND is_tombstone = 0 AND id = ?"
                        + " AND grade_id = ? AND stream_id = ?"
                        + " AND (status = 'active' OR status = ''"
                        + " OR status IS NULL) LIMIT 1",
                new Object[]{accountId, learnerId, selection.gradeId,
                        selection.streamId});
        try {
            if (!cursor.moveToFirst()) {
                throw new IllegalStateException(
                        "A learner on this sheet is no longer in the "
                                + "selected class on this device. Nothing "
                                + "was saved; reload the sheet and try again.");
            }
        } finally {
            cursor.close();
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

    /**
     * Merit list for a class/exam across all subjects: totals, averages
     * (missing excluded), grades and competition positions.
     */
    public List<MarksCalculator.LearnerResult> meritList(Selection selection) {
        if (!canViewSheet(selection)) {
            return new ArrayList<MarksCalculator.LearnerResult>();
        }
        Map<String, String> names = new LinkedHashMap<String, String>();
        Map<String, List<Double>> scores = new LinkedHashMap<String, List<Double>>();
        Cursor roster = db.getOpenHelper().getWritableDatabase().query(
                "SELECT id, full_name FROM learners WHERE account_id = ?"
                        + " AND is_tombstone = 0 AND grade_id = ? AND stream_id = ?"
                        + " AND (status = 'active' OR status = ''"
                        + " OR status IS NULL) ORDER BY full_name",
                new Object[]{accountId, selection.gradeId, selection.streamId});
        try {
            while (roster.moveToNext()) {
                names.put(roster.getString(0), roster.getString(1));
                scores.put(roster.getString(0), new ArrayList<Double>());
            }
        } finally {
            roster.close();
        }
        Cursor marks = db.getOpenHelper().getWritableDatabase().query(
                "SELECT learner_id, score FROM marks WHERE account_id = ?"
                        + " AND is_tombstone = 0 AND exam_id = ? AND year_id = ?"
                        + " AND term_id = ? AND grade_id = ? AND stream_id = ?",
                new Object[]{accountId, selection.examId, selection.yearId,
                        selection.termId, selection.gradeId, selection.streamId});
        try {
            while (marks.moveToNext()) {
                List<Double> list = scores.get(marks.getString(0));
                if (list != null) {
                    list.add(marks.isNull(1) ? null : marks.getDouble(1));
                }
            }
        } finally {
            marks.close();
        }
        List<MarksCalculator.Band> bands = bands();
        List<MarksCalculator.LearnerResult> results =
                new ArrayList<MarksCalculator.LearnerResult>();
        for (Map.Entry<String, List<Double>> entry : scores.entrySet()) {
            results.add(MarksCalculator.result(entry.getKey(),
                    names.get(entry.getKey()), entry.getValue(), bands));
        }
        return MarksCalculator.rank(results);
    }


    /**
     * Whether writing over {@code existing} is an edit of a mark
     * the server still holds, for the entry/edit locks. A live row
     * is an edit. A tombstone is an edit only while its delete is
     * still pending against a server-known row (the server mark
     * still exists until that delete syncs); a tombstone the
     * server never knew (created and cleared offline) or whose
     * delete already synced is a fresh entry, so entry-open /
     * edit-closed must not block re-entering it and entry-closed /
     * edit-open must not let it in as a supposed edit.
     */
    static boolean countsAsEdit(MarkEntity existing) {
        return existing != null && (!existing.isTombstone
                || (existing.serverVersion != 0
                        && "pending".equals(existing.syncState)));
    }

    /** Same rule for subject remarks; see {@link #countsAsEdit(MarkEntity)}. */
    static boolean countsAsEdit(SubjectRemarkEntity existing) {
        return existing != null && (!existing.isTombstone
                || (existing.serverVersion != 0
                        && "pending".equals(existing.syncState)));
    }

    private Long deadlineMs(MarkControlEntity control) {
        if (control == null || control.deadlineAt == null) return null;
        long parsed = SyncTime.parseIso(control.deadlineAt);
        return parsed < 0 ? null : parsed;
    }

    private String learnerName(String learnerId) {
        com.mukuyujuniorschool.portal.structured.LearnerEntity learner =
                db.learnerDao().learner(accountId, learnerId);
        return learner == null ? learnerId : learner.fullName;
    }
}
