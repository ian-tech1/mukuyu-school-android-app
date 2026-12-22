package com.mukuyujuniorschool.portal.attendance;

import android.database.Cursor;
import com.mukuyujuniorschool.portal.structured.DailyAttendanceEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.sync.OutboxWriter;
import com.mukuyujuniorschool.portal.sync.SyncEntityRegistry;
import com.mukuyujuniorschool.portal.sync.SyncTime;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import org.json.JSONObject;

/**
 * Phase 2 native attendance: class/date register over the structured
 * Room database. Saving writes each changed row AND its outbox
 * operation in one Room transaction. Only supported statuses
 * (present/absent/late/excused) are accepted; future dates are
 * rejected (a register cannot be taken for tomorrow); unmarked
 * learners stay unmarked, never defaulted to absent. Reporting is
 * fraction-only via AttendanceCalculator. Inert until shell routing.
 */
public final class AttendanceRepository {
    public static final class RegisterRow {
        public String learnerId;
        public String fullName;
        public String admissionNumber;
        /** Portal register Roll column (learners.roll). */
        public String roll;
        /** Supported status or null when unmarked. */
        public String status;
        public String syncState;
    }

    public static final class SaveResult {
        public int saved;
        public int unchanged;
        public int unmarked;
    }

    private final MukuyuNativeDatabase db;
    private final String accountId;
    private final String schoolId;

    public AttendanceRepository(MukuyuNativeDatabase db, String accountId, String schoolId) {
        this.db = db;
        this.accountId = accountId;
        this.schoolId = schoolId == null ? "" : schoolId;
    }

    /** Roster for a class with that date's marks, one query. */
    public List<RegisterRow> register(String gradeId, String streamId, String date) {
        List<RegisterRow> rows = new ArrayList<RegisterRow>();
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT l.id, l.full_name, l.admission_number, a.status, a.sync_state, l.roll"
                        + " FROM learners l LEFT JOIN daily_attendance a"
                        + " ON a.learner_id = l.id AND a.attendance_date = ?"
                        + " AND a.account_id = ? AND a.is_tombstone = 0"
                        + " WHERE l.account_id = ? AND l.is_tombstone = 0"
                        + " AND l.grade_id = ? AND l.stream_id = ?"
                        + " ORDER BY CAST(l.roll AS INTEGER), l.full_name",
                new Object[]{date, accountId, accountId, gradeId, streamId});
        try {
            while (cursor.moveToNext()) {
                RegisterRow row = new RegisterRow();
                row.learnerId = cursor.getString(0);
                row.fullName = cursor.getString(1);
                row.admissionNumber = cursor.getString(2);
                row.status = cursor.getString(3);
                row.syncState = cursor.getString(4);
                row.roll = cursor.getString(5);
                rows.add(row);
            }
        } finally {
            cursor.close();
        }
        return rows;
    }

    /**
     * Save a register. entries maps learnerId -> status (null/blank =
     * leave unmarked). All statuses validated before anything saves.
     */
    public SaveResult saveRegister(String gradeId, String streamId,
                                   String date,
                                   Map<String, String> entries,
                                   String today) {
        // Legacy callers without a period: fall back to the synced
        // active period so the payload still carries year/term.
        com.mukuyujuniorschool.portal.structured.SchoolProfileEntity profile =
                db.structureDao().schoolProfile(accountId);
        return saveRegister(gradeId, streamId, date, entries, today,
                profile == null ? null : profile.activeYearId,
                profile == null ? null : profile.activeTermId);
    }

    /**
     * Save with the selected period. yearId/termId are required by
     * the server push contract; a register without them was queued
     * locally and rejected on every sync, so saving without a
     * period now fails here with a clear message instead.
     */
    public SaveResult saveRegister(final String gradeId, final String streamId,
                                   final String date,
                                   final Map<String, String> entries,
                                   final String today,
                                   final String yearId, final String termId) {
        if (yearId == null || yearId.trim().isEmpty()
                || termId == null || termId.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Choose the academic year and term for this register "
                            + "before saving.");
        }
        validateDate(date, today);
        for (Map.Entry<String, String> entry : entries.entrySet()) {
            String status = entry.getValue();
            if (status != null && !status.trim().isEmpty()
                    && !AttendanceCalculator.isSupported(status.trim())) {
                throw new IllegalArgumentException(
                        "Attendance status \"" + status + "\" is not supported. "
                                + "Use present, absent, late or excused.");
            }
        }
        final SaveResult result = new SaveResult();
        db.runInTransaction(new Runnable() {
            @Override public void run() {
                OutboxWriter writer = new OutboxWriter(db, accountId, schoolId);
                for (Map.Entry<String, String> entry : entries.entrySet()) {
                    String learnerId = entry.getKey();
                    String status = entry.getValue() == null
                            ? null : entry.getValue().trim();
                    if (status != null && status.isEmpty()) status = null;
                    DailyAttendanceEntity existing = existing(learnerId, date);
                    if (status == null) {
                        result.unmarked++;
                        continue;
                    }
                    if (existing != null && status.equals(existing.status)
                            && yearId.equals(existing.yearId)
                            && termId.equals(existing.termId)) {
                        result.unchanged++;
                        continue;
                    }
                    final DailyAttendanceEntity row =
                            existing == null ? new DailyAttendanceEntity() : existing;
                    row.learnerId = learnerId;
                    row.attendanceDate = date;
                    row.status = status;
                    row.gradeId = gradeId;
                    row.streamId = streamId;
                    row.yearId = yearId;
                    row.termId = termId;
                    row.schoolId = schoolId;
                    row.accountId = accountId;
                    row.isTombstone = false;
                    row.syncState = "pending";
                    row.localUpdatedAt = SyncTime.nowIso();
                    Long baseVersion = existing == null || existing.serverVersion == 0
                            ? null : existing.serverVersion;
                    String baseHash = existing == null ? null : existing.baseHash;
                    JSONObject data = new JSONObject();
                    try {
                        data.put("learnerId", learnerId);
                        data.put("attendanceDate", date);
                        data.put("yearId", yearId);
                        data.put("termId", termId);
                        data.put("gradeId", gradeId);
                        data.put("streamId", streamId);
                        data.put("status", status);
                        if (row.note != null) data.put("note", row.note);
                    } catch (Exception e) {
                        throw new IllegalStateException(
                                "Could not queue this attendance row.", e);
                    }
                    String key = SyncEntityRegistry.entityKey(
                            new String[]{learnerId, date});
                    writer.enqueue("daily_attendance", OutboxWriter.KIND_UPSERT, key,
                            data, baseVersion, baseHash, null, new Runnable() {
                                @Override public void run() {
                                    db.attendanceDao().upsertAttendanceRow(row);
                                }
                            });
                    result.saved++;
                }
            }
        });
        return result;
    }

    /** Daily summary for a class/date (fraction reporting). */
    public AttendanceCalculator.Summary dailySummary(
            String gradeId, String streamId, String date) {
        List<String> statuses = new ArrayList<String>();
        for (RegisterRow row : register(gradeId, streamId, date)) {
            if (row.status != null) statuses.add(row.status);
        }
        return AttendanceCalculator.summarise(statuses);
    }

    /** Historical rows for one learner in a date range, oldest first. */
    public List<DailyAttendanceEntity> learnerHistory(
            String learnerId, String fromDate, String toDate) {
        return db.attendanceDao().forLearnerRange(accountId, learnerId, fromDate, toDate);
    }

    public AttendanceCalculator.Summary learnerSummary(
            String learnerId, String fromDate, String toDate) {
        List<String> statuses = new ArrayList<String>();
        for (DailyAttendanceEntity row : learnerHistory(learnerId, fromDate, toDate)) {
            statuses.add(row.status);
        }
        return AttendanceCalculator.summarise(statuses);
    }

    private DailyAttendanceEntity existing(String learnerId, String date) {
        Cursor cursor = db.getOpenHelper().getWritableDatabase().query(
                "SELECT * FROM daily_attendance WHERE account_id = ?"
                        + " AND learner_id = ? AND attendance_date = ? LIMIT 1",
                new Object[]{accountId, learnerId, date});
        try {
            if (!cursor.moveToFirst()) return null;
            DailyAttendanceEntity row = new DailyAttendanceEntity();
            row.learnerId = learnerId;
            row.attendanceDate = date;
            row.status = text(cursor, "status");
            row.note = text(cursor, "note");
            row.gradeId = text(cursor, "grade_id");
            row.streamId = text(cursor, "stream_id");
            row.yearId = text(cursor, "year_id");
            row.termId = text(cursor, "term_id");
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
        } finally {
            cursor.close();
        }
    }

    private static String text(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        return index < 0 || cursor.isNull(index) ? null : cursor.getString(index);
    }

    static void validateDate(String date, String today) {
        if (date == null || !date.matches("\\d{4}-\\d{2}-\\d{2}")) {
            throw new IllegalArgumentException("Use a date like 2026-12-18.");
        }
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        format.setLenient(false);
        try {
            Date parsed = format.parse(date);
            if (parsed == null || !date.equals(format.format(parsed))) {
                throw new IllegalArgumentException("That date does not exist.");
            }
        } catch (java.text.ParseException e) {
            throw new IllegalArgumentException("That date does not exist.");
        }
        if (today != null && date.compareTo(today) > 0) {
            throw new IllegalArgumentException(
                    "Attendance cannot be taken for a future date.");
        }
    }

    /** Today in Africa/Nairobi (school timezone), yyyy-MM-dd. */
    public static String todayNairobi() {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("Africa/Nairobi"));
        return format.format(new Date());
    }

    public static Map<String, String> entriesOf(List<RegisterRow> rows) {
        Map<String, String> entries = new LinkedHashMap<String, String>();
        for (RegisterRow row : rows) entries.put(row.learnerId, row.status);
        return entries;
    }
}
