package com.mukuyujuniorschool.portal.structured;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;

/** Per-period CAT/exam selection (registry v4, read-only on device). */
@Entity(tableName = "term_assessments",
        primaryKeys = {"year_id", "term_id", "exam_id"},
        indices = {@Index(value = {"account_id", "is_tombstone"})},
        foreignKeys = {
            @ForeignKey(entity = AcademicYearEntity.class,
                    parentColumns = "id", childColumns = "year_id",
                    onDelete = ForeignKey.RESTRICT),
            @ForeignKey(entity = TermEntity.class,
                    parentColumns = "id", childColumns = "term_id",
                    onDelete = ForeignKey.RESTRICT),
            @ForeignKey(entity = ExamEntity.class,
                    parentColumns = "id", childColumns = "exam_id",
                    onDelete = ForeignKey.RESTRICT)})
public final class TermAssessmentEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "year_id") public String yearId = "";
    @NonNull @ColumnInfo(name = "term_id") public String termId = "";
    @NonNull @ColumnInfo(name = "exam_id") public String examId = "";
    @ColumnInfo(name = "active") public boolean active;
}
