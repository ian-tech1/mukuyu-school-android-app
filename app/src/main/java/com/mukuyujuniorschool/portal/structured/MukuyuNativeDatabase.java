package com.mukuyujuniorschool.portal.structured;

/**
 * Structured offline database (Room). Production opens are encrypted
 * with SQLCipher via DatabaseKeyManager; see MukuyuNativeDatabase.
 */

import androidx.room.Database;
import androidx.room.RoomDatabase;

/**
 * Structured Room database (Phase 1 design section 4.2), in its own file
 * {@code mukuyu_native.db} alongside the legacy cache database, which stays
 * byte-identical for rollback. This database does not replace any legacy
 * read or write. Version 1; schema export uses the existing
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
        DeviceEnrolmentEntity.class, LegacyImportStateEntity.class
    },
    version = 1,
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
}
