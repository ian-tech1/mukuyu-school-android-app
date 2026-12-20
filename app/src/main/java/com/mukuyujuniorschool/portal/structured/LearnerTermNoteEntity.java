package com.mukuyujuniorschool.portal.structured;

/**
 * Tranche 2 (A2) structured offline database. INERT: nothing in production
 * code opens this database yet; it is not wired to enrolment, sync or UI,
 * and its existence does not make the app work offline. Legacy cache/queue
 * behaviour is unchanged. See MukuyuNativeDatabase.
 */

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
@Entity(tableName = "learner_term_notes", primaryKeys = {"learner_id", "year_id", "term_id"}, indices = {@Index(value = {"account_id", "is_tombstone"})}, foreignKeys = {@ForeignKey(entity = LearnerEntity.class, parentColumns = "id", childColumns = "learner_id", onDelete = ForeignKey.RESTRICT), @ForeignKey(entity = AcademicYearEntity.class, parentColumns = "id", childColumns = "year_id", onDelete = ForeignKey.RESTRICT), @ForeignKey(entity = TermEntity.class, parentColumns = "id", childColumns = "term_id", onDelete = ForeignKey.RESTRICT)})
public final class LearnerTermNoteEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "learner_id") public String learnerId = "";
    @NonNull @ColumnInfo(name = "year_id") public String yearId = "";
    @NonNull @ColumnInfo(name = "term_id") public String termId = "";
    @Nullable @ColumnInfo(name = "class_teacher_note") public String classTeacherNote;
    @Nullable @ColumnInfo(name = "head_teacher_note") public String headTeacherNote;
    // Schema v3 additions (registry v2 / report parity).
    @Nullable @ColumnInfo(name = "days_present") public Integer daysPresent;
    @Nullable @ColumnInfo(name = "days_expected") public Integer daysExpected;
    @Nullable @ColumnInfo(name = "conduct") public String conduct;
}
