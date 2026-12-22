package com.mukuyujuniorschool.portal.structured;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;

/** Historical grade/stream per learner per year (registry v4, read-only). */
@Entity(tableName = "learner_year_placements",
        primaryKeys = {"learner_id", "year_id"},
        indices = {@Index(value = {"year_id", "grade_id", "stream_id"}),
                @Index(value = {"account_id", "is_tombstone"})},
        foreignKeys = {
            @ForeignKey(entity = LearnerEntity.class,
                    parentColumns = "id", childColumns = "learner_id",
                    onDelete = ForeignKey.RESTRICT),
            @ForeignKey(entity = AcademicYearEntity.class,
                    parentColumns = "id", childColumns = "year_id",
                    onDelete = ForeignKey.RESTRICT)})
public final class LearnerYearPlacementEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "learner_id") public String learnerId = "";
    @NonNull @ColumnInfo(name = "year_id") public String yearId = "";
    @NonNull @ColumnInfo(name = "grade_id") public String gradeId = "";
    @NonNull @ColumnInfo(name = "stream_id") public String streamId = "";
}
