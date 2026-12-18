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
@Entity(tableName = "marks", primaryKeys = {"learner_id", "subject_id", "exam_id", "year_id", "term_id"}, indices = {@Index(value = {"grade_id", "stream_id", "subject_id", "exam_id", "year_id", "term_id"}), @Index(value = {"learner_id", "year_id", "term_id"}), @Index(value = {"account_id", "is_tombstone"})}, foreignKeys = {@ForeignKey(entity = LearnerEntity.class, parentColumns = "id", childColumns = "learner_id", onDelete = ForeignKey.RESTRICT), @ForeignKey(entity = SubjectEntity.class, parentColumns = "id", childColumns = "subject_id", onDelete = ForeignKey.RESTRICT), @ForeignKey(entity = ExamEntity.class, parentColumns = "id", childColumns = "exam_id", onDelete = ForeignKey.RESTRICT), @ForeignKey(entity = AcademicYearEntity.class, parentColumns = "id", childColumns = "year_id", onDelete = ForeignKey.RESTRICT), @ForeignKey(entity = TermEntity.class, parentColumns = "id", childColumns = "term_id", onDelete = ForeignKey.RESTRICT)})
public final class MarkEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "learner_id") public String learnerId = "";
    @NonNull @ColumnInfo(name = "subject_id") public String subjectId = "";
    @NonNull @ColumnInfo(name = "exam_id") public String examId = "";
    @NonNull @ColumnInfo(name = "year_id") public String yearId = "";
    @NonNull @ColumnInfo(name = "term_id") public String termId = "";
    @Nullable @ColumnInfo(name = "score") public Double score;
    @NonNull @ColumnInfo(name = "status") public String status = "";
    @Nullable @ColumnInfo(name = "grade_id") public String gradeId;
    @Nullable @ColumnInfo(name = "stream_id") public String streamId;
}
