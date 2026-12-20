package com.mukuyujuniorschool.portal.marks;

import android.database.Cursor;
import com.mukuyujuniorschool.portal.structured.AccountProfileEntity;
import com.mukuyujuniorschool.portal.structured.AssignmentEntity;
import com.mukuyujuniorschool.portal.structured.ClassSheetRow;
import com.mukuyujuniorschool.portal.structured.GradingBandEntity;
import com.mukuyujuniorschool.portal.structured.MarkControlEntity;
import com.mukuyujuniorschool.portal.structured.MarkEntity;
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
        return db.marksDao().classSheet(accountId, selection.gradeId, selection.streamId,
                selection.subjectId, selection.examId, selection.yearId, selection.termId,
                500, 0);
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
                boolean assigned = isAssigned(selection);
                OutboxWriter writer = new OutboxWriter(db, accountId, schoolId);
                for (Map.Entry<String, Double> cell : parsed.entrySet()) {
                    String learnerId = cell.getKey();
                    Double score = cell.getValue();
                    MarkEntity existing = db.marksDao().mark(accountId, learnerId,
                            selection.subjectId, selection.examId,
                            selection.yearId, selection.termId);
                    boolean unchanged = (existing == null && score == null)
                            || (existing != null && score != null
                                    && existing.score != null
                                    && Double.compare(existing.score, score) == 0);
                    if (unchanged) {
                        result.unchanged++;
                        continue;
                    }
                    // No settings row = online default (open, no
                    // deadline), matching markControlFor online;
                    // never block an authorised save for missing
                    // settings. Known locks still enforce below.
                    MarksPolicy.Decision decision = MarksPolicy.canSave(
                            role, control != null,
                            control == null || control.entryOpen,
                            control == null || control.editOpen,
                            deadlineMs(control), nowMs, existing != null, assigned);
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
     * Merit list for a class/exam across all subjects: totals, averages
     * (missing excluded), grades and competition positions.
     */
    public List<MarksCalculator.LearnerResult> meritList(Selection selection) {
        Map<String, String> names = new LinkedHashMap<String, String>();
        Map<String, List<Double>> scores = new LinkedHashMap<String, List<Double>>();
        Cursor roster = db.getOpenHelper().getWritableDatabase().query(
                "SELECT id, full_name FROM learners WHERE account_id = ?"
                        + " AND is_tombstone = 0 AND grade_id = ? AND stream_id = ?"
                        + " ORDER BY full_name",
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

    private boolean isAssigned(Selection selection) {
        List<AssignmentEntity> assignments =
                db.accountDao().assignmentsForStaff(accountId, accountId);
        for (AssignmentEntity assignment : assignments) {
            boolean classMatches = selection.gradeId.equals(assignment.gradeId)
                    && (assignment.streamId == null
                            || selection.streamId.equals(assignment.streamId));
            boolean subjectMatches = assignment.subjectId == null
                    || selection.subjectId.equals(assignment.subjectId);
            if (classMatches && subjectMatches) return true;
        }
        return false;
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
