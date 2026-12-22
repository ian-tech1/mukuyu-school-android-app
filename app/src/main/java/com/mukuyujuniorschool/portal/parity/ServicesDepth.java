package com.mukuyujuniorschool.portal.parity;

import android.database.Cursor;
import androidx.sqlite.db.SupportSQLiteDatabase;
import com.mukuyujuniorschool.portal.structured.GradeEntity;
import com.mukuyujuniorschool.portal.structured.LearnerEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.structured.ParentMeetingRequestEntity;
import com.mukuyujuniorschool.portal.structured.QrParentFeedbackEntity;
import com.mukuyujuniorschool.portal.structured.StaffDirectoryEntity;
import com.mukuyujuniorschool.portal.structured.StreamEntity;
import com.mukuyujuniorschool.portal.structured.SyncStateEntity;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Room depth for School Services sections 05/07/08/09/10. Only
 * guardian_contacts is a synced entity among them, so 05 lists real
 * contacts; absence requests (07), the internal follow-up log (08),
 * emergency/health notes (09) and the privileged audit history (10)
 * have no sync entity and stay online-only — those sections show
 * the honest related records already on this device (staff
 * directory, open family queues, guardian-contact coverage, local
 * sync activity) instead of inventing rows. Callers run
 * {@link #load} off the main thread.
 */
public final class ServicesDepth {
    private ServicesDepth() { }

    public static final class GuardianRow {
        public String guardianName = "";
        public String relationship = "";
        public String learnerName = "";
        public String classLabel = "";
        public String kind = "";
        public String value = "";
        public String preferredChannel = "";
        public boolean primary;
    }

    public static final class StaffRow {
        public String name = "";
        public String roleLabel = "";
        public boolean active;
    }

    public static final class LearnerRow {
        public String name = "";
        public String classLabel = "";
    }

    public static final class ActivityRow {
        public String entity = "";
        public String kind = "";
        public String state = "";
        public String createdAt = "";
    }

    public static final class Data {
        // 05 guardian contacts + communication log
        public final List<GuardianRow> guardians =
                new ArrayList<GuardianRow>();
        public int guardianCount;
        // 07 staff absence requests (directory depth only)
        public final List<StaffRow> staff = new ArrayList<StaffRow>();
        public int staffCount;
        public int assignmentCount;
        // 08 internal follow-up (open family queues only)
        public int pendingMeetings;
        public int openFeedback;
        // 09 emergency readiness (contact coverage only)
        public int learnerCount;
        public int learnersWithContact;
        public final List<LearnerRow> learnersWithoutContact =
                new ArrayList<LearnerRow>();
        // 10 governance (local sync activity only)
        public int outboxPending;
        public int outboxFailed;
        public int openConflicts;
        public String lastSyncAt;
        public final List<ActivityRow> recentActivity =
                new ArrayList<ActivityRow>();
    }

    public static Data load(MukuyuNativeDatabase db, String accountId) {
        Data data = new Data();
        Map<String, String> grades = new LinkedHashMap<String, String>();
        for (GradeEntity grade : db.structureDao().grades(accountId)) {
            grades.put(grade.id, grade.name);
        }
        Map<String, String> streams = new LinkedHashMap<String, String>();
        for (StreamEntity stream : db.structureDao().streams(accountId)) {
            streams.put(stream.id, stream.name);
        }
        List<LearnerEntity> learners =
                db.learnerDao().learnersPage(accountId, 20000, 0);
        Map<String, LearnerEntity> learnerById =
                new LinkedHashMap<String, LearnerEntity>();
        for (LearnerEntity learner : learners) {
            learnerById.put(learner.id, learner);
        }
        data.learnerCount = learners.size();
        data.guardianCount =
                db.learnerDao().guardiansPage(accountId, 20000, 0).size();

        // Guardian contacts joined to guardian + learner. One raw
        // query: there is no DAO for "all contacts" and a per-learner
        // loop would be thousands of queries on a full roster.
        Set<String> contactLearnerIds = new LinkedHashSet<String>();
        SupportSQLiteDatabase sqlite =
                db.getOpenHelper().getReadableDatabase();
        Cursor cursor = sqlite.query(
                "SELECT g.full_name, g.relationship, c.learner_id,"
                        + " c.kind, c.value, c.preferred_channel,"
                        + " c.is_primary"
                        + " FROM guardian_contacts c"
                        + " JOIN guardians g ON g.id = c.guardian_id"
                        + " AND g.account_id = c.account_id"
                        + " WHERE c.account_id = ?"
                        + " AND c.is_tombstone = 0"
                        + " AND g.is_tombstone = 0"
                        + " ORDER BY g.full_name, c.kind LIMIT 2000",
                new Object[]{accountId});
        try {
            while (cursor.moveToNext()) {
                GuardianRow row = new GuardianRow();
                row.guardianName = text(cursor, 0);
                row.relationship = text(cursor, 1);
                String learnerId = text(cursor, 2);
                row.kind = text(cursor, 3);
                row.value = text(cursor, 4);
                row.preferredChannel = text(cursor, 5);
                row.primary = cursor.getInt(6) != 0;
                LearnerEntity learner = learnerById.get(learnerId);
                if (learner != null) {
                    row.learnerName = learner.fullName;
                    row.classLabel = classLabel(grades, streams, learner);
                    contactLearnerIds.add(learnerId);
                }
                data.guardians.add(row);
            }
        } finally {
            cursor.close();
        }

        // Coverage counts every contact row, even one whose guardian
        // row is outside this account's scope (join above drops it).
        Cursor contactLearners = sqlite.query(
                "SELECT DISTINCT learner_id FROM guardian_contacts"
                        + " WHERE account_id = ? AND is_tombstone = 0"
                        + " AND learner_id IS NOT NULL",
                new Object[]{accountId});
        try {
            while (contactLearners.moveToNext()) {
                String learnerId = text(contactLearners, 0);
                if (!learnerId.isEmpty()) {
                    contactLearnerIds.add(learnerId);
                }
            }
        } finally {
            contactLearners.close();
        }
        int[] coverage = coverage(learnerById.keySet(), contactLearnerIds);
        data.learnersWithContact = coverage[0];
        for (LearnerEntity learner : learners) {
            if (!contactLearnerIds.contains(learner.id)
                    && data.learnersWithoutContact.size() < 50) {
                LearnerRow row = new LearnerRow();
                row.name = learner.fullName;
                row.classLabel = classLabel(grades, streams, learner);
                data.learnersWithoutContact.add(row);
            }
        }

        for (StaffDirectoryEntity member
                : db.accountDao().staffDirectory(accountId)) {
            data.staffCount++;
            if (data.staff.size() < 200) {
                StaffRow row = new StaffRow();
                row.name = member.fullName;
                row.roleLabel = ParityAnalytics.roleLabel(member.role);
                row.active = member.isActive;
                data.staff.add(row);
            }
        }
        data.assignmentCount =
                db.accountDao().assignmentsPage(accountId, 2000, 0).size();

        for (ParentMeetingRequestEntity meeting
                : db.v2Dao().parentMeetingRequests(accountId, 500)) {
            if (isOpenStatus(meeting.status)) data.pendingMeetings++;
        }
        for (QrParentFeedbackEntity feedback
                : db.v2Dao().qrParentFeedback(accountId, 500)) {
            if (isOpenStatus(feedback.status)) data.openFeedback++;
        }

        data.outboxPending =
                db.syncDao().outboxCountByState(accountId, "pending");
        data.outboxFailed =
                db.syncDao().outboxCountByState(accountId, "failed");
        data.openConflicts =
                db.syncDao().openConflictsPage(accountId, 500, 0).size();
        SyncStateEntity syncState = db.syncDao().syncState(accountId);
        data.lastSyncAt = syncState == null
                ? null : syncState.lastSuccessfulSyncAt;
        // Local activity only: entity/kind/state/time, never payloads.
        Cursor activity = sqlite.query(
                "SELECT entity, kind, state, client_created_at"
                        + " FROM outbox_operations WHERE account_id = ?"
                        + " ORDER BY seq DESC LIMIT 15",
                new Object[]{accountId});
        try {
            while (activity.moveToNext()) {
                ActivityRow row = new ActivityRow();
                row.entity = text(activity, 0);
                row.kind = text(activity, 1);
                row.state = text(activity, 2);
                row.createdAt = text(activity, 3);
                data.recentActivity.add(row);
            }
        } finally {
            activity.close();
        }
        return data;
    }

    /**
     * Emergency-contact coverage: {learners with a guardian contact
     * on this device, learners without}. Contact ids for learners
     * outside the roster never inflate the count.
     */
    public static int[] coverage(Set<String> learnerIds,
                                 Set<String> contactLearnerIds) {
        int with = 0;
        if (learnerIds != null && contactLearnerIds != null) {
            for (String id : learnerIds) {
                if (contactLearnerIds.contains(id)) with++;
            }
        }
        int total = learnerIds == null ? 0 : learnerIds.size();
        return new int[]{with, total - with};
    }

    /** Open queue statuses for meetings/feedback; anything else is done. */
    public static boolean isOpenStatus(String status) {
        if (status == null) return true;
        String value = status.trim().toLowerCase(Locale.UK);
        return value.isEmpty() || "new".equals(value)
                || "open".equals(value) || "pending".equals(value)
                || "unread".equals(value);
    }

    private static String classLabel(Map<String, String> grades,
                                     Map<String, String> streams,
                                     LearnerEntity learner) {
        StringBuilder label = new StringBuilder();
        String grade = grades.get(learner.gradeId);
        String stream = streams.get(learner.streamId);
        if (grade != null && !grade.trim().isEmpty()) {
            label.append(grade.trim());
        }
        if (stream != null && !stream.trim().isEmpty()) {
            if (label.length() > 0) label.append(" \u00b7 ");
            label.append(stream.trim());
        }
        return label.toString();
    }

    private static String text(Cursor cursor, int index) {
        String value = cursor.isNull(index) ? null : cursor.getString(index);
        return value == null ? "" : value;
    }
}
