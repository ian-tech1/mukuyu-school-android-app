package com.mukuyujuniorschool.portal.structured;

/**
 * Tranche 2 (A2) structured offline database. INERT: nothing in production
 * code opens this database yet; it is not wired to enrolment, sync or UI,
 * and its existence does not make the app work offline. Legacy cache/queue
 * behaviour is unchanged. See MukuyuNativeDatabase.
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
 * <p>Encryption: no SQLCipher dependency in this tranche (spike decision
 * pending, design 4.3). {@link NativeDatabaseFactory} accepts an injected
 * SupportSQLiteOpenHelper.Factory so an encrypted factory/passphrase can be
 * supplied later without changing callers. Until then, if this database
 * were populated it would be plaintext at rest inside app-private storage;
 * it is inert and unpopulated in production, which is the current
 * mitigation. Do not enrol real accounts onto it before the encryption
 * decision lands.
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
