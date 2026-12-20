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
        AdmissionNumberSettingsEntity.class
    },
    version = 2,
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
}
