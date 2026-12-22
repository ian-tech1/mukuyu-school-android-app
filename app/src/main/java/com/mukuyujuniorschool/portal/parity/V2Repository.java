package com.mukuyujuniorschool.portal.parity;

import com.mukuyujuniorschool.portal.structured.*;
import com.mukuyujuniorschool.portal.sync.OutboxWriter;
import com.mukuyujuniorschool.portal.sync.SyncEntityRegistry;
import com.mukuyujuniorschool.portal.sync.SyncTime;
import java.util.*;
import org.json.JSONObject;

/**
 * Registry v2 offline reads + writes. Every write updates the local
 * row (sync_state=pending) and enqueues its outbox operation in one
 * transaction; the server re-checks permissions on push and any
 * rejection surfaces as a conflict/blocked row, never silent loss.
 * Timetable is read-only offline by design; document metadata is
 * never pushed (uploads go through DocumentStore).
 */
public final class V2Repository {
    private final MukuyuNativeDatabase db;
    private final String accountId;
    private final String schoolId;

    public V2Repository(MukuyuNativeDatabase db, String accountId, String schoolId) {
        this.db = db;
        this.accountId = accountId;
        this.schoolId = schoolId == null ? "" : schoolId;
    }

    public static final class Row {
        public String id;
        public String title = "";
        public String detail = "";
        public String value;
        public String secondaryId;
        public boolean pending;
        // Timetable grid fields (portal timetable table columns).
        public String day = "";
        public String period = "";
        public String time = "";
        public String subject = "";
        public String classLabel = "";
        public String teacher = "";
        public String room = "";
    }

    public static final class Counts {
        public int homework;
        public int events;
        public int meetings;
        public int textbooks;
        public int documents;
        public int unread;
        public int feedback;
    }

    // ---- reference labels -------------------------------------------------
    private Map<String, String> gradeNames() {
        Map<String, String> map = new LinkedHashMap<String, String>();
        for (GradeEntity r : db.structureDao().grades(accountId)) map.put(r.id, r.name);
        return map;
    }
    private Map<String, String> streamNames() {
        Map<String, String> map = new LinkedHashMap<String, String>();
        for (StreamEntity r : db.structureDao().streams(accountId)) map.put(r.id, r.name);
        return map;
    }
    private Map<String, String> subjectNames() {
        Map<String, String> map = new LinkedHashMap<String, String>();
        for (SubjectEntity r : db.structureDao().subjectsPage(accountId, 500, 0)) map.put(r.id, r.name);
        return map;
    }
    private Map<String, String> learnerNames() {
        Map<String, String> map = new LinkedHashMap<String, String>();
        for (LearnerEntity r : db.learnerDao().learnersPage(accountId, 20000, 0)) map.put(r.id, r.fullName);
        return map;
    }
    private Map<String, String> staffNames() {
        Map<String, String> map = new LinkedHashMap<String, String>();
        for (StaffDirectoryEntity r : db.accountDao().searchStaff(accountId, "%", 2000, 0)) map.put(r.id, r.fullName);
        return map;
    }
    private static String name(Map<String, String> map, String id, String fallback) {
        String v = id == null ? null : map.get(id);
        return v == null || v.trim().isEmpty() ? fallback : v;
    }
    private static String join(String... parts) {
        StringBuilder out = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.trim().isEmpty()) continue;
            if (out.length() > 0) out.append(" · ");
            out.append(p.trim());
        }
        return out.toString();
    }
    public static String dayName(int dayOfWeek) {
        switch (dayOfWeek) {
            case 1: return "Monday";
            case 2: return "Tuesday";
            case 3: return "Wednesday";
            case 4: return "Thursday";
            case 5: return "Friday";
            case 6: return "Saturday";
            case 7: case 0: return "Sunday";
            default: return "Day " + dayOfWeek;
        }
    }

    // ---- reads ------------------------------------------------------------
    public List<Row> timetable() {
        Map<String, TimetablePeriodEntity> periods = new LinkedHashMap<String, TimetablePeriodEntity>();
        for (TimetablePeriodEntity p : db.v2Dao().timetablePeriods(accountId, 500)) periods.put(p.id, p);
        Map<String, String> grades = gradeNames(), streams = streamNames(),
                subjects = subjectNames(), staff = staffNames();
        List<TimetableEntryEntity> entries = db.v2Dao().timetableEntries(accountId, 2000);
        Collections.sort(entries, new Comparator<TimetableEntryEntity>() {
            @Override public int compare(TimetableEntryEntity a, TimetableEntryEntity b) {
                int d = a.dayOfWeek - b.dayOfWeek;
                if (d != 0) return d;
                TimetablePeriodEntity pa = periods.get(a.periodId);
                TimetablePeriodEntity pb = periods.get(b.periodId);
                int sa = pa == null ? 999 : pa.sortOrder;
                int sb = pb == null ? 999 : pb.sortOrder;
                return sa - sb;
            }
        });
        List<Row> out = new ArrayList<Row>();
        for (TimetableEntryEntity e : entries) {
            TimetablePeriodEntity p = periods.get(e.periodId);
            Row row = new Row();
            row.id = e.id;
            row.title = join(dayName(e.dayOfWeek),
                    p == null ? null : p.label,
                    p == null ? null : join(p.startTime, p.endTime).replace(" · ", "–"));
            row.detail = join(name(subjects, e.subjectId, "Subject"),
                    join(name(grades, e.gradeId, null), name(streams, e.streamId, null)),
                    name(staff, e.teacherUserId, null),
                    e.room == null || e.room.isEmpty() ? null : "Room " + e.room,
                    e.notes);
            row.value = e.blockLength > 1 ? e.blockLength + " periods" : null;
            row.day = dayName(e.dayOfWeek);
            row.period = p == null || p.label == null ? "" : p.label;
            row.time = p == null ? "" : join(p.startTime, p.endTime).replace(" \u00b7 ", "\u2013");
            row.subject = name(subjects, e.subjectId, "Subject");
            row.classLabel = join(name(grades, e.gradeId, null), name(streams, e.streamId, null));
            row.teacher = name(staff, e.teacherUserId, "");
            row.room = e.room == null ? "" : e.room;
            out.add(row);
        }
        // Breaks/period times with no lesson still show the bell schedule.
        if (out.isEmpty()) {
            for (TimetablePeriodEntity p : periods.values()) {
                Row row = new Row();
                row.id = p.id;
                row.title = join(p.label, join(p.startTime, p.endTime).replace(" · ", "–"));
                row.detail = p.isBreak ? "Break" : "Lesson period";
                out.add(row);
            }
        }
        return out;
    }

    public List<Row> homework() {
        Map<String, String> subjects = subjectNames(), grades = gradeNames(), streams = streamNames();
        List<Row> out = new ArrayList<Row>();
        for (HomeworkTaskEntity t : db.v2Dao().homeworkTasks(accountId, 500)) {
            int done = 0, total = 0;
            for (HomeworkProgressEntity p : db.v2Dao().homeworkProgressForTask(accountId, t.id, 2000)) {
                total++;
                if ("done".equals(p.status) || "completed".equals(p.status)
                        || "submitted".equals(p.status)) done++;
            }
            Row row = new Row();
            row.id = t.id;
            row.title = t.title;
            row.detail = join(name(subjects, t.subjectId, null),
                    join(name(grades, t.gradeId, null), name(streams, t.streamId, null)),
                    t.dueDate == null ? null : "Due " + t.dueDate, t.instructions);
            row.value = total == 0 ? null : done + "/" + total + " done";
            row.pending = "pending".equals(t.syncState);
            out.add(row);
        }
        return out;
    }

    public List<Row> homeworkProgress(String taskId) {
        Map<String, String> learners = learnerNames();
        List<Row> out = new ArrayList<Row>();
        for (HomeworkProgressEntity p : db.v2Dao().homeworkProgressForTask(accountId, taskId, 2000)) {
            Row row = new Row();
            row.id = p.taskId;
            row.secondaryId = p.learnerId;
            row.title = name(learners, p.learnerId, p.learnerId);
            row.detail = p.status;
            row.value = "done".equals(p.status) ? "Done" : "Mark done";
            row.pending = "pending".equals(p.syncState);
            out.add(row);
        }
        return out;
    }

    public List<Row> events() {
        List<Row> out = new ArrayList<Row>();
        for (SchoolEventEntity e : db.v2Dao().schoolEvents(accountId, 500)) {
            Row row = new Row();
            row.id = e.id; row.title = e.title;
            row.detail = join(e.eventDate, e.venue, e.audience, e.details);
            row.pending = "pending".equals(e.syncState);
            out.add(row);
        }
        return out;
    }

    public List<Row> textbooks() {
        Map<String, String> learners = learnerNames(), subjects = subjectNames();
        List<Row> out = new ArrayList<Row>();
        for (TextbookAssignmentEntity t : db.v2Dao().textbookAssignments(accountId, 1000)) {
            Row row = new Row();
            row.id = t.id; row.title = t.title;
            row.detail = join(name(learners, t.learnerId, null), t.author,
                    name(subjects, t.subjectId, null),
                    t.dueDate == null ? null : "Return by " + t.dueDate, t.notes);
            row.pending = "pending".equals(t.syncState);
            out.add(row);
        }
        return out;
    }

    public List<Row> meetings() {
        Map<String, String> learners = learnerNames();
        List<Row> out = new ArrayList<Row>();
        for (ParentMeetingRequestEntity m : db.v2Dao().parentMeetingRequests(accountId, 500)) {
            Row row = new Row();
            row.id = m.id;
            row.title = join(name(learners, m.learnerId, "Learner"), m.topic);
            row.detail = join(m.preferredMethod, m.preferredDate,
                    m.staffResponse == null || m.staffResponse.isEmpty()
                            ? null : "Staff: " + m.staffResponse);
            row.value = m.status;
            row.pending = "pending".equals(m.syncState);
            out.add(row);
        }
        return out;
    }

    public List<Row> feedback() {
        Map<String, String> learners = learnerNames();
        List<Row> out = new ArrayList<Row>();
        for (QrParentFeedbackEntity f : db.v2Dao().qrParentFeedback(accountId, 500)) {
            Row row = new Row();
            row.id = f.id;
            row.title = join(f.parentName, name(learners, f.learnerId, null));
            row.detail = join(f.message,
                    f.staffReply == null || f.staffReply.isEmpty()
                            ? null : "Reply: " + f.staffReply);
            row.value = f.status;
            row.pending = "pending".equals(f.syncState);
            out.add(row);
        }
        return out;
    }

    public List<DocumentEntity> documents() {
        return db.v2Dao().documents(accountId, 500);
    }

    public Counts counts() {
        Counts c = new Counts();
        c.homework = db.v2Dao().homeworkTasks(accountId, 500).size();
        c.events = db.v2Dao().schoolEvents(accountId, 500).size();
        c.meetings = db.v2Dao().parentMeetingRequests(accountId, 500).size();
        c.textbooks = db.v2Dao().textbookAssignments(accountId, 1000).size();
        c.documents = db.v2Dao().documents(accountId, 500).size();
        c.feedback = db.v2Dao().qrParentFeedback(accountId, 500).size();
        for (NotificationRecipientEntity r
                : db.v2Dao().notificationRecipientsForUser(accountId, accountId, 1000)) {
            if (r.readAt == null) c.unread++;
        }
        return c;
    }

    // ---- writes -----------------------------------------------------------
    private OutboxWriter writer() { return new OutboxWriter(db, accountId, schoolId); }

    private void meta(SyncMeta row) {
        row.schoolId = schoolId;
        row.accountId = accountId;
        row.syncState = "pending";
        row.isTombstone = false;
        row.localUpdatedAt = SyncTime.nowIso();
    }

    private static JSONObject json(Object... pairs) {
        JSONObject out = new JSONObject();
        try {
            for (int i = 0; i + 1 < pairs.length; i += 2) {
                out.put((String) pairs[i],
                        pairs[i + 1] == null ? JSONObject.NULL : pairs[i + 1]);
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return out;
    }

    private static Long baseVersion(SyncMeta row) {
        return row == null || row.serverVersion == 0 ? null : row.serverVersion;
    }

    public void markNotificationRead(final String notificationId) {
        final NotificationRecipientEntity existing =
                db.v2Dao().notificationRecipient(accountId, notificationId, accountId);
        if (existing == null || existing.readAt != null) return;
        final NotificationRecipientEntity row = existing;
        row.readAt = SyncTime.nowIso();
        meta(row);
        String key = SyncEntityRegistry.entityKey(
                new String[]{notificationId, accountId});
        writer().enqueue("notification_recipients", OutboxWriter.KIND_UPSERT, key,
                json("notificationId", notificationId, "userId", accountId,
                        "readAt", row.readAt),
                baseVersion(existing), existing.baseHash, null, new Runnable() {
                    @Override public void run() {
                        db.v2Dao().upsertNotificationRecipient(row);
                        db.getOpenHelper().getWritableDatabase().execSQL(
                                "UPDATE notifications SET is_read = 1"
                                        + " WHERE account_id = ? AND id = ?",
                                new Object[]{accountId, notificationId});
                    }
                });
    }

    /** Compose within server limits; class-targeted stays online-only. */
    public String composeNotification(String title, String body, String kind,
                                      String toRole, String toUser,
                                      String scopeLabel) {
        final String id = "ntf-" + UUID.randomUUID().toString();
        final NotificationEntity row = new NotificationEntity();
        row.id = id; row.title = title; row.body = body; row.kind = kind;
        row.fromUser = accountId; row.toRole = toRole; row.toUser = toUser;
        row.scopeLabel = scopeLabel; row.audience = scopeLabel;
        row.createdAt = SyncTime.nowIso(); row.publishedAt = row.createdAt;
        row.isRead = true;
        meta(row);
        writer().enqueue("notifications", OutboxWriter.KIND_UPSERT, id,
                json("id", id, "fromUser", accountId, "toRole", toRole,
                        "toUser", toUser, "title", title, "body", body,
                        "kind", kind, "scopeLabel", scopeLabel,
                        "createdAt", row.createdAt),
                null, null, null, new Runnable() {
                    @Override public void run() {
                        db.accountDao().upsertNotifications(
                                Collections.singletonList(row));
                    }
                });
        return id;
    }

    public void setHomeworkProgress(final String taskId, final String learnerId,
                                    final String status) {
        HomeworkProgressEntity existing = null;
        for (HomeworkProgressEntity p : db.v2Dao().homeworkProgressForTask(accountId, taskId, 2000)) {
            if (learnerId.equals(p.learnerId)) existing = p;
        }
        final HomeworkProgressEntity row = existing == null
                ? new HomeworkProgressEntity() : existing;
        row.taskId = taskId; row.learnerId = learnerId; row.status = status;
        meta(row);
        String key = SyncEntityRegistry.entityKey(new String[]{taskId, learnerId});
        writer().enqueue("homework_progress", OutboxWriter.KIND_UPSERT, key,
                json("taskId", taskId, "learnerId", learnerId, "status", status),
                baseVersion(existing), existing == null ? null : existing.baseHash,
                null, new Runnable() {
                    @Override public void run() { db.v2Dao().upsertHomeworkProgress(row); }
                });
    }

    public String createHomeworkTask(String title, String instructions,
                                     String subjectId, String gradeId,
                                     String streamId, String yearId,
                                     String termId, String dueDate) {
        final String id = "hw-" + UUID.randomUUID().toString();
        final HomeworkTaskEntity row = new HomeworkTaskEntity();
        row.id = id; row.title = title; row.instructions = instructions;
        row.subjectId = subjectId; row.gradeId = gradeId; row.streamId = streamId;
        row.yearId = yearId; row.termId = termId; row.dueDate = dueDate;
        row.assignedBy = accountId;
        meta(row);
        // Progress rows are seeded server-side and arrive via pull;
        // the creating device must not invent them.
        writer().enqueue("homework_tasks", OutboxWriter.KIND_UPSERT, id,
                json("id", id, "title", title, "instructions", instructions,
                        "subjectId", subjectId, "gradeId", gradeId,
                        "streamId", streamId, "yearId", yearId, "termId", termId,
                        "dueDate", dueDate, "assignedBy", accountId),
                null, null, null, new Runnable() {
                    @Override public void run() { db.v2Dao().upsertHomeworkTask(row); }
                });
        return id;
    }

    public void deleteHomeworkTask(String id) {
        final HomeworkTaskEntity row = db.v2Dao().homeworkTask(accountId, id);
        if (row == null) return;
        writer().enqueue("homework_tasks", OutboxWriter.KIND_DELETE, id, null,
                baseVersion(row), row.baseHash, null, new Runnable() {
                    @Override public void run() {
                        row.isTombstone = true; row.syncState = "pending";
                        db.v2Dao().upsertHomeworkTask(row);
                    }
                });
    }

    public String saveEvent(String id, String title, String eventDate,
                            String audience, String venue, String details) {
        final SchoolEventEntity existing = id == null ? null
                : db.v2Dao().schoolEvent(accountId, id);
        final SchoolEventEntity row = existing == null
                ? new SchoolEventEntity() : existing;
        if (existing == null) row.id = "evt-" + UUID.randomUUID().toString();
        row.title = title; row.eventDate = eventDate;
        // Audience is immutable offline once created.
        if (existing == null) row.audience = audience;
        row.venue = venue; row.details = details;
        meta(row);
        writer().enqueue("school_events", OutboxWriter.KIND_UPSERT, row.id,
                json("id", row.id, "title", title, "eventDate", eventDate,
                        "audience", row.audience, "venue", venue,
                        "details", details),
                baseVersion(existing), existing == null ? null : existing.baseHash,
                null, new Runnable() {
                    @Override public void run() { db.v2Dao().upsertSchoolEvent(row); }
                });
        return row.id;
    }

    public void deleteEvent(String id) {
        final SchoolEventEntity row = db.v2Dao().schoolEvent(accountId, id);
        if (row == null) return;
        writer().enqueue("school_events", OutboxWriter.KIND_DELETE, id, null,
                baseVersion(row), row.baseHash, null, new Runnable() {
                    @Override public void run() {
                        row.isTombstone = true; row.syncState = "pending";
                        db.v2Dao().upsertSchoolEvent(row);
                    }
                });
    }

    public String createTextbook(String learnerId, String title, String author,
                                 String subjectId, String dueDate, String notes) {
        return createTextbookRow(learnerId, title, author, subjectId,
                dueDate, notes, null);
    }

    /**
     * Share one textbook with several learners (portal multi-select):
     * one private assignment row per learner, each queued through the
     * same outbox path as a single assignment, linked by a shared
     * assignmentGroupId so the list shows "Shared with N learners"
     * exactly like a portal share. Duplicate/blank ids are dropped;
     * a single learner stays an individual copy (no group), matching
     * the portal. Returns how many assignments were queued.
     */
    public int createTextbooks(List<String> learnerIds, String title,
                               String author, String subjectId,
                               String dueDate, String notes) {
        List<String> unique = new ArrayList<String>();
        if (learnerIds != null) {
            for (String learnerId : learnerIds) {
                if (learnerId != null && !learnerId.trim().isEmpty()
                        && !unique.contains(learnerId)) {
                    unique.add(learnerId);
                }
            }
        }
        String groupId = unique.size() > 1
                ? "tbg-" + UUID.randomUUID().toString() : null;
        for (String learnerId : unique) {
            createTextbookRow(learnerId, title, author, subjectId,
                    dueDate, notes, groupId);
        }
        return unique.size();
    }

    private String createTextbookRow(String learnerId, String title,
                                     String author, String subjectId,
                                     String dueDate, String notes,
                                     String assignmentGroupId) {
        final String id = "tb-" + UUID.randomUUID().toString();
        final TextbookAssignmentEntity row = new TextbookAssignmentEntity();
        row.id = id; row.learnerId = learnerId; row.title = title;
        row.author = author; row.subjectId = subjectId; row.dueDate = dueDate;
        row.notes = notes; row.assignedBy = accountId;
        row.assignmentGroupId = assignmentGroupId;
        meta(row);
        writer().enqueue("textbook_assignments", OutboxWriter.KIND_UPSERT, id,
                json("id", id, "learnerId", learnerId, "title", title,
                        "author", author, "subjectId", subjectId,
                        "dueDate", dueDate, "notes", notes,
                        "assignedBy", accountId,
                        "assignmentGroupId", assignmentGroupId),
                null, null, null, new Runnable() {
                    @Override public void run() { db.v2Dao().upsertTextbookAssignment(row); }
                });
        return id;
    }

    public void deleteTextbook(String id) {
        final TextbookAssignmentEntity row = db.v2Dao().textbookAssignment(accountId, id);
        if (row == null) return;
        writer().enqueue("textbook_assignments", OutboxWriter.KIND_DELETE, id, null,
                baseVersion(row), row.baseHash, null, new Runnable() {
                    @Override public void run() {
                        row.isTombstone = true; row.syncState = "pending";
                        db.v2Dao().upsertTextbookAssignment(row);
                    }
                });
    }

    public String createMeeting(String learnerId, String topic, String method,
                                String preferredDate) {
        final String id = "mtg-" + UUID.randomUUID().toString();
        final ParentMeetingRequestEntity row = new ParentMeetingRequestEntity();
        row.id = id; row.learnerId = learnerId; row.parentUserId = accountId;
        row.topic = topic; row.preferredMethod = method;
        row.preferredDate = preferredDate; row.status = "pending";
        row.staffResponse = ""; row.createdAt = SyncTime.nowIso();
        meta(row);
        writer().enqueue("parent_meeting_requests", OutboxWriter.KIND_UPSERT, id,
                json("id", id, "learnerId", learnerId,
                        "parentUserId", accountId, "topic", topic,
                        "preferredMethod", method, "preferredDate", preferredDate,
                        "status", "pending", "staffResponse", "",
                        "createdAt", row.createdAt),
                null, null, null, new Runnable() {
                    @Override public void run() { db.v2Dao().upsertParentMeetingRequest(row); }
                });
        return id;
    }

    public void respondMeeting(String id, String status, String staffResponse) {
        final ParentMeetingRequestEntity row = db.v2Dao().parentMeetingRequest(accountId, id);
        if (row == null) return;
        Long base = baseVersion(row);
        String baseHash = row.baseHash;
        row.status = status; row.staffResponse = staffResponse;
        meta(row);
        writer().enqueue("parent_meeting_requests", OutboxWriter.KIND_UPSERT, id,
                json("id", row.id, "learnerId", row.learnerId,
                        "parentUserId", row.parentUserId, "topic", row.topic,
                        "preferredMethod", row.preferredMethod,
                        "preferredDate", row.preferredDate, "status", status,
                        "staffResponse", staffResponse,
                        "createdAt", row.createdAt),
                base, baseHash, null, new Runnable() {
                    @Override public void run() { db.v2Dao().upsertParentMeetingRequest(row); }
                });
    }

    /** Staff reply/status only. Offline replies do not email the parent. */
    public void replyFeedback(String id, String status, String staffReply) {
        final QrParentFeedbackEntity row = db.v2Dao().qrParentFeedbackRow(accountId, id);
        if (row == null) return;
        Long base = baseVersion(row);
        String baseHash = row.baseHash;
        row.status = status; row.staffReply = staffReply;
        meta(row);
        Object teacherIds = null;
        try {
            teacherIds = row.teacherUserIdsJson == null
                    ? new org.json.JSONArray()
                    : new org.json.JSONArray(row.teacherUserIdsJson);
        } catch (Exception ignored) {
            teacherIds = new org.json.JSONArray();
        }
        writer().enqueue("qr_parent_feedback", OutboxWriter.KIND_UPSERT, id,
                json("id", row.id, "learnerId", row.learnerId,
                        "parentName", row.parentName,
                        "teacherUserId", row.teacherUserId,
                        "teacherUserIds", teacherIds,
                        "recipientScope", row.recipientScope,
                        "message", row.message, "status", status,
                        "staffReply", staffReply, "createdAt", row.createdAt),
                base, baseHash, null, new Runnable() {
                    @Override public void run() { db.v2Dao().upsertQrParentFeedback(row); }
                });
    }

    public void deleteDocument(String id) {
        final DocumentEntity row = db.v2Dao().document(accountId, id);
        if (row == null) return;
        writer().enqueue("documents", OutboxWriter.KIND_DELETE, id, null,
                baseVersion(row), row.baseHash, null, new Runnable() {
                    @Override public void run() {
                        row.isTombstone = true; row.syncState = "pending";
                        db.accountDao().upsertDocuments(
                                Collections.singletonList(row));
                    }
                });
    }
}
