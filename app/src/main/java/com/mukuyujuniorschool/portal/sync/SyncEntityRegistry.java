package com.mukuyujuniorschool.portal.sync;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Client mirror of the server sync registry v2 (31 entities) (mukuyujs
 * src/lib/school/sync-registry.ts, tranche 2 S2): entity names, key
 * fields and field allow-lists used for inbound validation and row-hash
 * verification, plus the A2 structured table / primary-key columns each
 * entity lands in. Contract changes must be versioned on both sides,
 * never silent (design section 8.2). Unknown entities are never stored;
 * unknown or credential-shaped fields are rejected, never persisted.
 *
 * Known schema gaps vs A2 (documented, not hidden): term_notes
 * daysPresent/daysExpected/conduct, mark_controls detailed permission
 * flags, school_profile extras and learners roll/cohortYear have no A2
 * columns yet and are verified by hash but not column-stored.
 * role_access_policy lands in permission_snapshot.capabilities_json.
 * Every server registry entity (20) is mapped: guardian_contacts was
 * missing here and admission_number_settings had no table until
 * schema v2, so staff bootstrap rows for both were dropped and READY
 * failed with PARTIAL_SCOPE on a complete download.
 */
public final class SyncEntityRegistry {
    public static final int PROTOCOL_VERSION = 1;
    public static final int REGISTRY_VERSION = 2;

    public static final class EntityDef {
        public final String entity;
        /** A2 table name, or null when there is no structured table yet. */
        public final String table;
        public final String[] keyFields;
        public final String[] fields;
        /** A2 primary-key columns aligned with keyFields (may be empty). */
        public final String[] pkColumns;
        public final int dependencyRank;

        EntityDef(String entity, String table, String[] keyFields, String[] fields,
                  String[] pkColumns, int dependencyRank) {
            this.entity = entity;
            this.table = table;
            this.keyFields = keyFields;
            this.fields = fields;
            this.pkColumns = pkColumns;
            this.dependencyRank = dependencyRank;
        }

        public boolean isMapped() { return table != null; }

        public boolean allowsField(String field) {
            for (String allowed : fields) if (allowed.equals(field)) return true;
            return false;
        }
    }

    private static final Map<String, EntityDef> ENTITIES = build();

    private SyncEntityRegistry() { }

    public static EntityDef get(String entity) {
        return entity == null ? null : ENTITIES.get(entity);
    }

    public static Map<String, EntityDef> all() {
        return Collections.unmodifiableMap(ENTITIES);
    }

    /** Credential-shaped field names that must never be stored inbound. */
    public static boolean isSensitiveFieldName(String field) {
        if (field == null) return true;
        String lower = field.toLowerCase(java.util.Locale.US);
        // contentHash (document integrity digest) and serverHash
        // (row version hash) are not credentials.
        if (lower.equals("contenthash") || lower.equals("serverhash")) {
            return false;
        }
        return lower.contains("password") || lower.contains("token")
                || lower.contains("secret") || lower.contains("publiccode")
                || lower.contains("public_code") || lower.contains("hash");
    }

    /** Entity key: parts joined by | with % escaping, as on the server. */
    public static String entityKey(String[] parts) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) out.append('|');
            out.append(parts[i].replace("%", "%25").replace("|", "%7C"));
        }
        return out.toString();
    }

    public static String[] parseEntityKey(String key) {
        if (key == null) return new String[0];
        String[] raw = key.split("\\|", -1);
        for (int i = 0; i < raw.length; i++) {
            raw[i] = raw[i].replace("%7C", "|").replace("%7c", "|")
                    .replace("%25", "%");
        }
        return raw;
    }

    private static Map<String, EntityDef> build() {
        Map<String, EntityDef> map = new LinkedHashMap<String, EntityDef>();
        add(map, "grades", "grades", new String[]{"id"},
                new String[]{"id", "name", "level", "reportTitle"},
                new String[]{"id"}, 10);
        add(map, "subjects", "subjects", new String[]{"id"},
                new String[]{"id", "name", "shortName", "sort"},
                new String[]{"id"}, 10);
        add(map, "exams", "exams", new String[]{"id"},
                new String[]{"id", "name", "code", "sort"},
                new String[]{"id"}, 10);
        add(map, "academic_years", "academic_years", new String[]{"id"},
                new String[]{"id", "name", "sort"},
                new String[]{"id"}, 10);
        add(map, "terms", "terms", new String[]{"id"},
                new String[]{"id", "name", "sort"},
                new String[]{"id"}, 10);
        add(map, "streams", "streams", new String[]{"id"},
                new String[]{"id", "gradeId", "name", "classTeacherLabel", "sort"},
                new String[]{"id"}, 11);
        add(map, "term_dates", "term_dates", new String[]{"yearId", "termId"},
                new String[]{"yearId", "termId", "closingDate", "openingDate",
                        "reportTitle", "requirements"},
                new String[]{"year_id", "term_id"}, 12);
        add(map, "grading_bands", "grading_bands", new String[]{"minScore"},
                new String[]{"minScore", "code", "points", "subjectRemark",
                        "headRemark", "classRemark"},
                new String[]{"id"}, 12);
        add(map, "learners", "learners", new String[]{"id"},
                new String[]{"id", "roll", "fullName", "gender", "gradeId",
                        "streamId", "status", "admissionNumber", "cohortYear"},
                new String[]{"id"}, 20);
        add(map, "marks", "marks",
                new String[]{"learnerId", "subjectId", "examId", "yearId", "termId"},
                new String[]{"learnerId", "subjectId", "examId", "score", "yearId",
                        "termId", "gradeId", "streamId", "status"},
                new String[]{"learner_id", "subject_id", "exam_id", "year_id", "term_id"}, 30);
        add(map, "daily_attendance", "daily_attendance",
                new String[]{"learnerId", "attendanceDate"},
                new String[]{"learnerId", "attendanceDate", "yearId", "termId",
                        "gradeId", "streamId", "status", "note"},
                new String[]{"learner_id", "attendance_date"}, 30);
        add(map, "term_notes", "learner_term_notes",
                new String[]{"learnerId", "yearId", "termId"},
                new String[]{"learnerId", "yearId", "termId", "daysPresent",
                        "daysExpected", "conduct", "comment"},
                new String[]{"learner_id", "year_id", "term_id"}, 31);
        add(map, "subject_remarks", "subject_remarks",
                new String[]{"learnerId", "subjectId", "yearId", "termId"},
                new String[]{"learnerId", "subjectId", "yearId", "termId", "remark"},
                new String[]{"learner_id", "subject_id", "year_id", "term_id"}, 31);
        add(map, "mark_controls", "mark_controls",
                new String[]{"yearId", "termId", "examId"},
                new String[]{"yearId", "termId", "examId", "entryAllowed",
                        "editAllowed", "reason", "deadlineAt", "adminsCanEnter",
                        "subjectTeachersCanEnter", "classTeachersCanEnter",
                        "classTeachersAllSubjects", "adminsCanViewMarks",
                        "subjectTeachersCanViewMarks", "classTeachersCanViewMarks",
                        "adminsCanEditLocked", "subjectTeachersCanEditLocked",
                        "classTeachersCanEditLocked"},
                new String[]{"year_id", "term_id", "exam_id"}, 15);
        add(map, "school_profile", "school_profile", new String[]{"id"},
                new String[]{"id", "name", "poBox", "mission", "vision", "motto",
                        "headTeacher", "dos", "location", "contact", "email",
                        "academicYear", "termName", "reportTitle", "closingDate",
                        "resumptionDate", "catNote", "activeYearId", "activeTermId",
                        "showRemarks", "showPositions", "showChart",
                        "showSubjectRank", "showSubjectTeacherInitials",
                        "showTeacherInitials", "showMarkLevels",
                        "showMarkPoints", "reportExamCount",
                        "reportMarksColor", "reportTotalMarksColor",
                        "reportPointsColor", "reportLevelsColor",
                        "reportPositionColor", "reportCatPositionColor"},
                new String[]{"id"}, 10);
        add(map, "role_access_policy", "permission_snapshot", new String[]{"id"},
                new String[]{"id", "policy"},
                new String[]{"id"}, 10);
        add(map, "admission_number_settings", "admission_number_settings",
                new String[]{"id"},
                new String[]{"id", "prefix", "includeYear", "numberDigits"},
                new String[]{"id"}, 10);
        add(map, "staff_directory", "staff_directory", new String[]{"id"},
                new String[]{"id", "fullName", "role", "initials", "active", "isDeputy"},
                new String[]{"id"}, 15);
        add(map, "assignments", "assignments", new String[]{"id"},
                new String[]{"id", "userId", "kind", "gradeId", "streamId", "subjectId"},
                new String[]{"id"}, 16);
        // Staff-only on the server (never parent/student). Stored as a
        // guardians row plus phone/email contact rows, mirroring
        // LearnerRepository's local split; rank after learners (FK).
        add(map, "guardian_contacts", "guardian_contacts", new String[]{"id"},
                new String[]{"id", "learnerId", "name", "relationship", "phone",
                        "email", "preferredChannel", "notes"},
                new String[]{"id"}, 21);

        // --- Registry v2 (31 entities total). Declared only now that
        // every v2 entity has a Room table + RowApplier mapping; the
        // server withholds v2 rows from v1-declaring clients. ---
        add(map, "timetable_periods", "timetable_periods", new String[]{"id"},
                new String[]{"id", "yearId", "termId", "label", "startTime",
                        "endTime", "sort", "isBreak"},
                new String[]{"id"}, 14);
        add(map, "timetable_entries", "timetable_entries", new String[]{"id"},
                new String[]{"id", "yearId", "termId", "dayOfWeek", "periodId",
                        "gradeId", "streamId", "subjectId", "teacherUserId",
                        "room", "notes", "blockLength", "locked"},
                new String[]{"id"}, 15);
        add(map, "school_events", "school_events", new String[]{"id"},
                new String[]{"id", "title", "eventDate", "audience", "venue",
                        "details"},
                new String[]{"id"}, 17);
        add(map, "homework_tasks", "homework_tasks", new String[]{"id"},
                new String[]{"id", "title", "instructions", "subjectId",
                        "gradeId", "streamId", "yearId", "termId", "dueDate",
                        "assignedBy"},
                new String[]{"id"}, 32);
        add(map, "homework_progress", "homework_progress",
                new String[]{"taskId", "learnerId"},
                new String[]{"taskId", "learnerId", "status"},
                new String[]{"task_id", "learner_id"}, 33);
        add(map, "textbook_assignments", "textbook_assignments",
                new String[]{"id"},
                new String[]{"id", "learnerId", "title", "author", "subjectId",
                        "dueDate", "notes", "assignedBy", "assignmentGroupId"},
                new String[]{"id"}, 34);
        add(map, "notifications", "notifications", new String[]{"id"},
                new String[]{"id", "fromUser", "toRole", "toUser", "title",
                        "body", "kind", "scopeLabel", "createdAt"},
                new String[]{"id"}, 35);
        add(map, "notification_recipients", "notification_recipients",
                new String[]{"notificationId", "userId"},
                new String[]{"notificationId", "userId", "readAt"},
                new String[]{"notification_id", "user_id"}, 36);
        add(map, "parent_meeting_requests", "parent_meeting_requests",
                new String[]{"id"},
                new String[]{"id", "learnerId", "parentUserId", "topic",
                        "preferredMethod", "preferredDate", "status",
                        "staffResponse", "createdAt"},
                new String[]{"id"}, 37);
        add(map, "qr_parent_feedback", "qr_parent_feedback", new String[]{"id"},
                new String[]{"id", "learnerId", "parentName", "teacherUserId",
                        "teacherUserIds", "recipientScope", "message",
                        "status", "staffReply", "createdAt"},
                new String[]{"id"}, 38);
        add(map, "documents", "documents", new String[]{"id"},
                new String[]{"id", "title", "filename", "kind", "mimeType",
                        "sizeBytes", "contentHash", "visibility", "learnerId",
                        "uploadedBy", "createdAt"},
                new String[]{"id"}, 39);
        return map;
    }

    private static void add(Map<String, EntityDef> map, String entity, String table,
                            String[] keyFields, String[] fields, String[] pkColumns, int rank) {
        map.put(entity, new EntityDef(entity, table, keyFields, fields, pkColumns, rank));
    }
}
