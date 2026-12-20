package com.mukuyujuniorschool.portal.structured;

import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Upsert;
import java.util.List;

/** Registry v2 tables (schema v3): timetable, homework, events,
 * textbooks, notification recipients, meetings, QR feedback, and the
 * local document-upload queue. All reads account-scoped, tombstones out. */
@Dao
public interface V2Dao {
    @Upsert void upsertTimetablePeriod(TimetablePeriodEntity row);
    @Upsert void upsertTimetableEntry(TimetableEntryEntity row);
    @Upsert void upsertHomeworkTask(HomeworkTaskEntity row);
    @Upsert void upsertHomeworkProgress(HomeworkProgressEntity row);
    @Upsert void upsertSchoolEvent(SchoolEventEntity row);
    @Upsert void upsertTextbookAssignment(TextbookAssignmentEntity row);
    @Upsert void upsertNotificationRecipient(NotificationRecipientEntity row);
    @Upsert void upsertParentMeetingRequest(ParentMeetingRequestEntity row);
    @Upsert void upsertQrParentFeedback(QrParentFeedbackEntity row);
    @Upsert void upsertDocumentUpload(DocumentUploadEntity row);

    @Query("SELECT * FROM timetable_periods WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY year_id, term_id, sort_order, start_time LIMIT :limit")
    List<TimetablePeriodEntity> timetablePeriods(String accountId, int limit);
    @Query("SELECT * FROM timetable_entries WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY day_of_week, period_id, grade_id LIMIT :limit")
    List<TimetableEntryEntity> timetableEntries(String accountId, int limit);
    @Query("SELECT * FROM homework_tasks WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY due_date DESC, title LIMIT :limit")
    List<HomeworkTaskEntity> homeworkTasks(String accountId, int limit);
    @Query("SELECT * FROM homework_tasks WHERE account_id = :accountId AND id = :id AND is_tombstone = 0 LIMIT 1")
    HomeworkTaskEntity homeworkTask(String accountId, String id);
    @Query("SELECT * FROM homework_progress WHERE account_id = :accountId AND task_id = :taskId AND is_tombstone = 0 ORDER BY learner_id LIMIT :limit")
    List<HomeworkProgressEntity> homeworkProgressForTask(String accountId, String taskId, int limit);
    @Query("SELECT * FROM homework_progress WHERE account_id = :accountId AND learner_id = :learnerId AND is_tombstone = 0 LIMIT :limit")
    List<HomeworkProgressEntity> homeworkProgressForLearner(String accountId, String learnerId, int limit);
    @Query("SELECT * FROM school_events WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY event_date DESC, title LIMIT :limit")
    List<SchoolEventEntity> schoolEvents(String accountId, int limit);
    @Query("SELECT * FROM school_events WHERE account_id = :accountId AND id = :id AND is_tombstone = 0 LIMIT 1")
    SchoolEventEntity schoolEvent(String accountId, String id);
    @Query("SELECT * FROM textbook_assignments WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY due_date, title LIMIT :limit")
    List<TextbookAssignmentEntity> textbookAssignments(String accountId, int limit);
    @Query("SELECT * FROM textbook_assignments WHERE account_id = :accountId AND id = :id AND is_tombstone = 0 LIMIT 1")
    TextbookAssignmentEntity textbookAssignment(String accountId, String id);
    @Query("SELECT * FROM notification_recipients WHERE account_id = :accountId AND user_id = :userId AND is_tombstone = 0 LIMIT :limit")
    List<NotificationRecipientEntity> notificationRecipientsForUser(String accountId, String userId, int limit);
    @Query("SELECT * FROM notification_recipients WHERE account_id = :accountId AND notification_id = :notificationId AND user_id = :userId LIMIT 1")
    NotificationRecipientEntity notificationRecipient(String accountId, String notificationId, String userId);
    @Query("SELECT * FROM parent_meeting_requests WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY created_at DESC LIMIT :limit")
    List<ParentMeetingRequestEntity> parentMeetingRequests(String accountId, int limit);
    @Query("SELECT * FROM parent_meeting_requests WHERE account_id = :accountId AND id = :id AND is_tombstone = 0 LIMIT 1")
    ParentMeetingRequestEntity parentMeetingRequest(String accountId, String id);
    @Query("SELECT * FROM qr_parent_feedback WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY created_at DESC LIMIT :limit")
    List<QrParentFeedbackEntity> qrParentFeedback(String accountId, int limit);
    @Query("SELECT * FROM qr_parent_feedback WHERE account_id = :accountId AND id = :id AND is_tombstone = 0 LIMIT 1")
    QrParentFeedbackEntity qrParentFeedbackRow(String accountId, String id);
    @Query("SELECT * FROM documents WHERE account_id = :accountId AND is_tombstone = 0 ORDER BY created_at DESC, generated_at DESC, title LIMIT :limit")
    List<DocumentEntity> documents(String accountId, int limit);
    @Query("SELECT * FROM documents WHERE account_id = :accountId AND id = :id LIMIT 1")
    DocumentEntity document(String accountId, String id);
    @Query("SELECT * FROM notifications WHERE account_id = :accountId AND id = :id LIMIT 1")
    NotificationEntity notification(String accountId, String id);
    @Query("SELECT * FROM document_uploads WHERE account_id = :accountId AND state IN ('queued','failed') AND (next_attempt_at IS NULL OR next_attempt_at <= :now) ORDER BY created_at LIMIT :limit")
    List<DocumentUploadEntity> dueDocumentUploads(String accountId, String now, int limit);
    @Query("SELECT * FROM document_uploads WHERE account_id = :accountId ORDER BY created_at DESC LIMIT :limit")
    List<DocumentUploadEntity> documentUploads(String accountId, int limit);
    @Query("SELECT * FROM document_uploads WHERE account_id = :accountId AND id = :id LIMIT 1")
    DocumentUploadEntity documentUpload(String accountId, String id);
    @Query("DELETE FROM document_uploads WHERE account_id = :accountId AND id = :id")
    int deleteDocumentUpload(String accountId, String id);
    @Query("SELECT COUNT(*) FROM document_uploads WHERE account_id = :accountId AND state IN ('queued','failed','uploading')")
    int pendingDocumentUploadCount(String accountId);
}
