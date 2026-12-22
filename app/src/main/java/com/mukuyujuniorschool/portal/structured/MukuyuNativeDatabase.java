package com.mukuyujuniorschool.portal.structured;

/**
 * Structured offline database (Room). Production opens are encrypted
 * with SQLCipher via DatabaseKeyManager; see MukuyuNativeDatabase.
 */

import androidx.room.Database;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

/**
 * Structured Room database (Phase 1 design section 4.2), in its own file
 * {@code mukuyu_native.db} alongside the legacy cache database, which stays
 * byte-identical for rollback. Version 2 adds the
 * admission_number_settings table and guardian-contact channel/notes
 * columns (see MIGRATION_1_2); schema export uses the existing
 * {@code room.schemaLocation} ({@code app/schemas}), so the exported file
 * lands in {@code app/schemas/com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase/1.json}
 * and cannot collide with the legacy OfflineRoomDatabase schemas.
 *
 * <p>Encryption: whole-database SQLCipher via {@link DatabaseKeyManager}
 * (Ian's decision 2026-12-19; docs/structured-db-encryption-decision.md).
 * The file on disk is ciphertext; a plaintext pilot file is converted on
 * first open, preserving pending outbox work. No production path opens
 * this database without the encrypted factory.
 */
@Database(
    entities = {
        GradeEntity.class, StreamEntity.class, SubjectEntity.class, ExamEntity.class,
        AcademicYearEntity.class, TermEntity.class, TermDateEntity.class,
        GradingBandEntity.class, LearnerEntity.class, GuardianEntity.class,
        GuardianContactEntity.class, StaffDirectoryEntity.class, MarkEntity.class,
        DailyAttendanceEntity.class, LearnerTermNoteEntity.class, SubjectRemarkEntity.class,
        MarkControlEntity.class, SchoolProfileEntity.class, AccountProfileEntity.class,
        PermissionSnapshotEntity.class, AssignmentEntity.class, ParentLinkEntity.class,
        NotificationEntity.class, DocumentEntity.class, SyncStateEntity.class,
        OutboxOperationEntity.class, ConflictEntity.class, OfflineAuthEntity.class,
        DeviceEnrolmentEntity.class, LegacyImportStateEntity.class,
        AdmissionNumberSettingsEntity.class,
        TimetablePeriodEntity.class, TimetableEntryEntity.class,
        HomeworkTaskEntity.class, HomeworkProgressEntity.class,
        SchoolEventEntity.class, TextbookAssignmentEntity.class,
        NotificationRecipientEntity.class, ParentMeetingRequestEntity.class,
        QrParentFeedbackEntity.class, DocumentUploadEntity.class,
        PathwayScoreEntity.class, TermAssessmentEntity.class,
        LearnerYearPlacementEntity.class
    },
    version = 5,
    exportSchema = true
)
public abstract class MukuyuNativeDatabase extends RoomDatabase {
    public static final String DATABASE_NAME = "mukuyu_native.db";

    public abstract StructureDao structureDao();
    public abstract LearnerDao learnerDao();
    public abstract MarksDao marksDao();
    public abstract AttendanceDao attendanceDao();
    public abstract AccountDao accountDao();
    public abstract SyncDao syncDao();
    public abstract V2Dao v2Dao();
    public abstract V4Dao v4Dao();

    /**
     * v1 -> v2: store the two staff-scope sync entities v1 could not.
     * admission_number_settings had no table at all and guardian
     * contacts had nowhere for preferred channel/notes, so bootstrap
     * rows were dropped and READY failed with PARTIAL_SCOPE forever.
     * Additive only: no existing row, pending outbox operation or PIN
     * record is touched, and the encrypted file migrates in place.
     */
    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override public void migrate(SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `admission_number_settings` ("
                    + "`id` TEXT NOT NULL, `prefix` TEXT NOT NULL, "
                    + "`include_year` INTEGER NOT NULL, "
                    + "`number_digits` INTEGER NOT NULL, "
                    + "`school_id` TEXT NOT NULL, `account_id` TEXT NOT NULL, "
                    + "`server_version` INTEGER NOT NULL, `server_hash` TEXT, "
                    + "`base_hash` TEXT, `sync_state` TEXT NOT NULL, "
                    + "`is_tombstone` INTEGER NOT NULL, "
                    + "`server_updated_at` TEXT, `local_updated_at` TEXT, "
                    + "`last_synced_at` TEXT, PRIMARY KEY(`id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS "
                    + "`index_admission_number_settings_account_id_is_tombstone` "
                    + "ON `admission_number_settings` (`account_id`, `is_tombstone`)");
            db.execSQL("ALTER TABLE `guardian_contacts` "
                    + "ADD COLUMN `preferred_channel` TEXT");
            db.execSQL("ALTER TABLE `guardian_contacts` "
                    + "ADD COLUMN `notes` TEXT");
        }
    };

    /**
     * v2 -> v3: registry v2 (11 entities: 9 new tables plus extended
     * notifications/documents) and report-parity columns the v1
     * registry already sent but v2 dropped (school profile flags/
     * mission/vision, grading-band points/remarks, term-note
     * attendance/conduct, term-date title, learner roll/cohort,
     * stream class-teacher label, staff deputy flag). Additive only:
     * every existing row, the PIN record and pending outbox work are
     * preserved in place in the encrypted file; no table is rebuilt.
     */
    public static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override public void migrate(SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `timetable_periods` (`id` TEXT NOT NULL, `year_id` TEXT NOT NULL, `term_id` TEXT NOT NULL, `label` TEXT NOT NULL, `start_time` TEXT NOT NULL, `end_time` TEXT NOT NULL, `sort_order` INTEGER NOT NULL, `is_break` INTEGER NOT NULL, `school_id` TEXT NOT NULL, `account_id` TEXT NOT NULL, `server_version` INTEGER NOT NULL, `server_hash` TEXT, `base_hash` TEXT, `sync_state` TEXT NOT NULL, `is_tombstone` INTEGER NOT NULL, `server_updated_at` TEXT, `local_updated_at` TEXT, `last_synced_at` TEXT, PRIMARY KEY(`id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_timetable_periods_year_id_term_id_sort_order` ON `timetable_periods` (`year_id`, `term_id`, `sort_order`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_timetable_periods_account_id_is_tombstone` ON `timetable_periods` (`account_id`, `is_tombstone`)");
            db.execSQL("CREATE TABLE IF NOT EXISTS `timetable_entries` (`id` TEXT NOT NULL, `year_id` TEXT NOT NULL, `term_id` TEXT NOT NULL, `day_of_week` INTEGER NOT NULL, `period_id` TEXT NOT NULL, `grade_id` TEXT NOT NULL, `stream_id` TEXT, `subject_id` TEXT NOT NULL, `teacher_user_id` TEXT NOT NULL, `room` TEXT, `notes` TEXT, `block_length` INTEGER NOT NULL, `locked` INTEGER NOT NULL, `school_id` TEXT NOT NULL, `account_id` TEXT NOT NULL, `server_version` INTEGER NOT NULL, `server_hash` TEXT, `base_hash` TEXT, `sync_state` TEXT NOT NULL, `is_tombstone` INTEGER NOT NULL, `server_updated_at` TEXT, `local_updated_at` TEXT, `last_synced_at` TEXT, PRIMARY KEY(`id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_timetable_entries_year_id_term_id_day_of_week` ON `timetable_entries` (`year_id`, `term_id`, `day_of_week`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_timetable_entries_grade_id_stream_id` ON `timetable_entries` (`grade_id`, `stream_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_timetable_entries_account_id_is_tombstone` ON `timetable_entries` (`account_id`, `is_tombstone`)");
            db.execSQL("CREATE TABLE IF NOT EXISTS `homework_tasks` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `instructions` TEXT, `subject_id` TEXT NOT NULL, `grade_id` TEXT NOT NULL, `stream_id` TEXT, `year_id` TEXT NOT NULL, `term_id` TEXT NOT NULL, `due_date` TEXT, `assigned_by` TEXT, `school_id` TEXT NOT NULL, `account_id` TEXT NOT NULL, `server_version` INTEGER NOT NULL, `server_hash` TEXT, `base_hash` TEXT, `sync_state` TEXT NOT NULL, `is_tombstone` INTEGER NOT NULL, `server_updated_at` TEXT, `local_updated_at` TEXT, `last_synced_at` TEXT, PRIMARY KEY(`id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_homework_tasks_due_date` ON `homework_tasks` (`due_date`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_homework_tasks_grade_id_stream_id` ON `homework_tasks` (`grade_id`, `stream_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_homework_tasks_account_id_is_tombstone` ON `homework_tasks` (`account_id`, `is_tombstone`)");
            db.execSQL("CREATE TABLE IF NOT EXISTS `homework_progress` (`task_id` TEXT NOT NULL, `learner_id` TEXT NOT NULL, `status` TEXT NOT NULL, `school_id` TEXT NOT NULL, `account_id` TEXT NOT NULL, `server_version` INTEGER NOT NULL, `server_hash` TEXT, `base_hash` TEXT, `sync_state` TEXT NOT NULL, `is_tombstone` INTEGER NOT NULL, `server_updated_at` TEXT, `local_updated_at` TEXT, `last_synced_at` TEXT, PRIMARY KEY(`task_id`, `learner_id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_homework_progress_learner_id` ON `homework_progress` (`learner_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_homework_progress_account_id_is_tombstone` ON `homework_progress` (`account_id`, `is_tombstone`)");
            db.execSQL("CREATE TABLE IF NOT EXISTS `school_events` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `event_date` TEXT, `audience` TEXT, `venue` TEXT, `details` TEXT, `school_id` TEXT NOT NULL, `account_id` TEXT NOT NULL, `server_version` INTEGER NOT NULL, `server_hash` TEXT, `base_hash` TEXT, `sync_state` TEXT NOT NULL, `is_tombstone` INTEGER NOT NULL, `server_updated_at` TEXT, `local_updated_at` TEXT, `last_synced_at` TEXT, PRIMARY KEY(`id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_school_events_event_date` ON `school_events` (`event_date`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_school_events_account_id_is_tombstone` ON `school_events` (`account_id`, `is_tombstone`)");
            db.execSQL("CREATE TABLE IF NOT EXISTS `textbook_assignments` (`id` TEXT NOT NULL, `learner_id` TEXT NOT NULL, `title` TEXT NOT NULL, `author` TEXT, `subject_id` TEXT, `due_date` TEXT, `notes` TEXT, `assigned_by` TEXT, `assignment_group_id` TEXT, `school_id` TEXT NOT NULL, `account_id` TEXT NOT NULL, `server_version` INTEGER NOT NULL, `server_hash` TEXT, `base_hash` TEXT, `sync_state` TEXT NOT NULL, `is_tombstone` INTEGER NOT NULL, `server_updated_at` TEXT, `local_updated_at` TEXT, `last_synced_at` TEXT, PRIMARY KEY(`id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_textbook_assignments_learner_id` ON `textbook_assignments` (`learner_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_textbook_assignments_due_date` ON `textbook_assignments` (`due_date`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_textbook_assignments_account_id_is_tombstone` ON `textbook_assignments` (`account_id`, `is_tombstone`)");
            db.execSQL("CREATE TABLE IF NOT EXISTS `notification_recipients` (`notification_id` TEXT NOT NULL, `user_id` TEXT NOT NULL, `read_at` TEXT, `school_id` TEXT NOT NULL, `account_id` TEXT NOT NULL, `server_version` INTEGER NOT NULL, `server_hash` TEXT, `base_hash` TEXT, `sync_state` TEXT NOT NULL, `is_tombstone` INTEGER NOT NULL, `server_updated_at` TEXT, `local_updated_at` TEXT, `last_synced_at` TEXT, PRIMARY KEY(`notification_id`, `user_id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_notification_recipients_user_id` ON `notification_recipients` (`user_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_notification_recipients_account_id_is_tombstone` ON `notification_recipients` (`account_id`, `is_tombstone`)");
            db.execSQL("CREATE TABLE IF NOT EXISTS `parent_meeting_requests` (`id` TEXT NOT NULL, `learner_id` TEXT NOT NULL, `parent_user_id` TEXT NOT NULL, `topic` TEXT, `preferred_method` TEXT, `preferred_date` TEXT, `status` TEXT NOT NULL, `staff_response` TEXT, `created_at` TEXT, `school_id` TEXT NOT NULL, `account_id` TEXT NOT NULL, `server_version` INTEGER NOT NULL, `server_hash` TEXT, `base_hash` TEXT, `sync_state` TEXT NOT NULL, `is_tombstone` INTEGER NOT NULL, `server_updated_at` TEXT, `local_updated_at` TEXT, `last_synced_at` TEXT, PRIMARY KEY(`id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_parent_meeting_requests_status_preferred_date` ON `parent_meeting_requests` (`status`, `preferred_date`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_parent_meeting_requests_learner_id` ON `parent_meeting_requests` (`learner_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_parent_meeting_requests_account_id_is_tombstone` ON `parent_meeting_requests` (`account_id`, `is_tombstone`)");
            db.execSQL("CREATE TABLE IF NOT EXISTS `qr_parent_feedback` (`id` TEXT NOT NULL, `learner_id` TEXT, `parent_name` TEXT, `teacher_user_id` TEXT, `teacher_user_ids_json` TEXT, `recipient_scope` TEXT, `message` TEXT, `status` TEXT NOT NULL, `staff_reply` TEXT, `created_at` TEXT, `school_id` TEXT NOT NULL, `account_id` TEXT NOT NULL, `server_version` INTEGER NOT NULL, `server_hash` TEXT, `base_hash` TEXT, `sync_state` TEXT NOT NULL, `is_tombstone` INTEGER NOT NULL, `server_updated_at` TEXT, `local_updated_at` TEXT, `last_synced_at` TEXT, PRIMARY KEY(`id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_qr_parent_feedback_status_created_at` ON `qr_parent_feedback` (`status`, `created_at`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_qr_parent_feedback_learner_id` ON `qr_parent_feedback` (`learner_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_qr_parent_feedback_account_id_is_tombstone` ON `qr_parent_feedback` (`account_id`, `is_tombstone`)");
            db.execSQL("CREATE TABLE IF NOT EXISTS `document_uploads` (`id` TEXT NOT NULL, `account_id` TEXT NOT NULL, `title` TEXT NOT NULL, `filename` TEXT NOT NULL, `mime_type` TEXT, `sha256` TEXT, `visibility` TEXT NOT NULL, `learner_id` TEXT, `local_path` TEXT NOT NULL, `size_bytes` INTEGER NOT NULL, `state` TEXT NOT NULL, `attempts` INTEGER NOT NULL, `next_attempt_at` TEXT, `last_error` TEXT, `created_at` TEXT, `updated_at` TEXT, PRIMARY KEY(`id`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_uploads_account_id_state` ON `document_uploads` (`account_id`, `state`)");
            db.execSQL("ALTER TABLE `notifications` ADD COLUMN `from_user` TEXT");
            db.execSQL("ALTER TABLE `notifications` ADD COLUMN `to_role` TEXT");
            db.execSQL("ALTER TABLE `notifications` ADD COLUMN `to_user` TEXT");
            db.execSQL("ALTER TABLE `notifications` ADD COLUMN `kind` TEXT");
            db.execSQL("ALTER TABLE `notifications` ADD COLUMN `scope_label` TEXT");
            db.execSQL("ALTER TABLE `notifications` ADD COLUMN `created_at` TEXT");
            db.execSQL("ALTER TABLE `documents` ADD COLUMN `filename` TEXT");
            db.execSQL("ALTER TABLE `documents` ADD COLUMN `mime_type` TEXT");
            db.execSQL("ALTER TABLE `documents` ADD COLUMN `content_hash` TEXT");
            db.execSQL("ALTER TABLE `documents` ADD COLUMN `visibility` TEXT");
            db.execSQL("ALTER TABLE `documents` ADD COLUMN `uploaded_by` TEXT");
            db.execSQL("ALTER TABLE `documents` ADD COLUMN `created_at` TEXT");
            db.execSQL("ALTER TABLE `documents` ADD COLUMN `cached_at` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `po_box` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `mission` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `vision` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `head_teacher` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `dos` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `location` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `academic_year` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `term_name` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `report_title` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `closing_date` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `resumption_date` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `cat_note` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `active_year_id` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `active_term_id` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_remarks` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_positions` INTEGER");
            db.execSQL("ALTER TABLE `grading_bands` ADD COLUMN `points` INTEGER");
            db.execSQL("ALTER TABLE `grading_bands` ADD COLUMN `head_remark` TEXT");
            db.execSQL("ALTER TABLE `grading_bands` ADD COLUMN `class_remark` TEXT");
            db.execSQL("ALTER TABLE `learner_term_notes` ADD COLUMN `days_present` INTEGER");
            db.execSQL("ALTER TABLE `learner_term_notes` ADD COLUMN `days_expected` INTEGER");
            db.execSQL("ALTER TABLE `learner_term_notes` ADD COLUMN `conduct` TEXT");
            db.execSQL("ALTER TABLE `term_dates` ADD COLUMN `report_title` TEXT");
            db.execSQL("ALTER TABLE `term_dates` ADD COLUMN `requirements` TEXT");
            db.execSQL("ALTER TABLE `learners` ADD COLUMN `roll` TEXT");
            db.execSQL("ALTER TABLE `learners` ADD COLUMN `cohort_year` TEXT");
            db.execSQL("ALTER TABLE `streams` ADD COLUMN `class_teacher_label` TEXT");
            db.execSQL("ALTER TABLE `staff_directory` ADD COLUMN `is_deputy` INTEGER");
            db.execSQL("ALTER TABLE `mark_controls` ADD COLUMN `reason` TEXT");
            db.execSQL("ALTER TABLE `mark_controls` ADD COLUMN `admins_can_enter` INTEGER");
            db.execSQL("ALTER TABLE `mark_controls` ADD COLUMN `subject_teachers_can_enter` INTEGER");
            db.execSQL("ALTER TABLE `mark_controls` ADD COLUMN `class_teachers_can_enter` INTEGER");
            db.execSQL("ALTER TABLE `mark_controls` ADD COLUMN `class_teachers_all_subjects` INTEGER");
            db.execSQL("ALTER TABLE `mark_controls` ADD COLUMN `admins_can_view_marks` INTEGER");
            db.execSQL("ALTER TABLE `mark_controls` ADD COLUMN `subject_teachers_can_view_marks` INTEGER");
            db.execSQL("ALTER TABLE `mark_controls` ADD COLUMN `class_teachers_can_view_marks` INTEGER");
            db.execSQL("ALTER TABLE `mark_controls` ADD COLUMN `admins_can_edit_locked` INTEGER");
            db.execSQL("ALTER TABLE `mark_controls` ADD COLUMN `subject_teachers_can_edit_locked` INTEGER");
            db.execSQL("ALTER TABLE `mark_controls` ADD COLUMN `class_teachers_can_edit_locked` INTEGER");
        }
    };

    /** v3 -> v4: carry the live report-card presentation settings into the
     * encrypted replica. Additive only; older installs keep the same
     * defaults until the next successful profile sync. */
    public static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override public void migrate(SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_chart` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_subject_rank` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_subject_teacher_initials` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_teacher_initials` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_mark_levels` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_mark_points` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `report_exam_count` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `report_marks_color` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `report_total_marks_color` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `report_points_color` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `report_levels_color` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `report_position_color` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `report_cat_position_color` TEXT");
        }
    };

    /** v4 -> v5: registry v3/v4 (pathway_scores, term_assessments,
     * learner_year_placements), the 21 school_profile report fields,
     * term_dates catNote/greeting, attendance year/term and the
     * exams.code / academic_years.sort drops. Additive only: no
     * existing row, pending outbox operation or PIN record is
     * touched; the encrypted file migrates in place. */
    public static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override public void migrate(SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `pathway_scores` (`learner_id` TEXT NOT NULL, `year_id` TEXT NOT NULL, `term_id` TEXT NOT NULL, `arts_sports` REAL, `social_sciences` REAL, `stem` REAL, `school_id` TEXT NOT NULL, `account_id` TEXT NOT NULL, `server_version` INTEGER NOT NULL, `server_hash` TEXT, `base_hash` TEXT, `sync_state` TEXT NOT NULL, `is_tombstone` INTEGER NOT NULL, `server_updated_at` TEXT, `local_updated_at` TEXT, `last_synced_at` TEXT, PRIMARY KEY(`learner_id`, `year_id`, `term_id`), FOREIGN KEY(`learner_id`) REFERENCES `learners`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pathway_scores_account_id_is_tombstone` ON `pathway_scores` (`account_id`, `is_tombstone`)");
            db.execSQL("CREATE TABLE IF NOT EXISTS `term_assessments` (`year_id` TEXT NOT NULL, `term_id` TEXT NOT NULL, `exam_id` TEXT NOT NULL, `active` INTEGER NOT NULL, `school_id` TEXT NOT NULL, `account_id` TEXT NOT NULL, `server_version` INTEGER NOT NULL, `server_hash` TEXT, `base_hash` TEXT, `sync_state` TEXT NOT NULL, `is_tombstone` INTEGER NOT NULL, `server_updated_at` TEXT, `local_updated_at` TEXT, `last_synced_at` TEXT, PRIMARY KEY(`year_id`, `term_id`, `exam_id`), FOREIGN KEY(`year_id`) REFERENCES `academic_years`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , FOREIGN KEY(`term_id`) REFERENCES `terms`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , FOREIGN KEY(`exam_id`) REFERENCES `exams`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_term_assessments_account_id_is_tombstone` ON `term_assessments` (`account_id`, `is_tombstone`)");
            db.execSQL("CREATE TABLE IF NOT EXISTS `learner_year_placements` (`learner_id` TEXT NOT NULL, `year_id` TEXT NOT NULL, `grade_id` TEXT NOT NULL, `stream_id` TEXT NOT NULL, `school_id` TEXT NOT NULL, `account_id` TEXT NOT NULL, `server_version` INTEGER NOT NULL, `server_hash` TEXT, `base_hash` TEXT, `sync_state` TEXT NOT NULL, `is_tombstone` INTEGER NOT NULL, `server_updated_at` TEXT, `local_updated_at` TEXT, `last_synced_at` TEXT, PRIMARY KEY(`learner_id`, `year_id`), FOREIGN KEY(`learner_id`) REFERENCES `learners`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , FOREIGN KEY(`year_id`) REFERENCES `academic_years`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learner_year_placements_year_id_grade_id_stream_id` ON `learner_year_placements` (`year_id`, `grade_id`, `stream_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learner_year_placements_account_id_is_tombstone` ON `learner_year_placements` (`account_id`, `is_tombstone`)");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `requirements` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `greeting` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `home_note` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `public_base_url` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `logo_data` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_qr` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_subject_spotlight` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_previous_term` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_attendance` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_custom_remarks` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `term1_color` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `term2_color` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `term3_color` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `underline_cat_positions` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `cat_position_line_style` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `report_level_colors` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `report_primary_domain` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `report_backup_domain` TEXT");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_report_links_on_card` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_report_primary_link` INTEGER");
            db.execSQL("ALTER TABLE `school_profile` ADD COLUMN `show_report_backup_link` INTEGER");
            db.execSQL("ALTER TABLE `term_dates` ADD COLUMN `cat_note` TEXT");
            db.execSQL("ALTER TABLE `term_dates` ADD COLUMN `greeting` TEXT");
            db.execSQL("ALTER TABLE `daily_attendance` ADD COLUMN `year_id` TEXT");
            db.execSQL("ALTER TABLE `daily_attendance` ADD COLUMN `term_id` TEXT");
            db.execSQL("ALTER TABLE `exams` ADD COLUMN `code` TEXT");
            db.execSQL("ALTER TABLE `academic_years` ADD COLUMN `sort_order` INTEGER NOT NULL DEFAULT 0");
        }
    };
}
