package com.mukuyujuniorschool.portal.structured;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;

/** Official KJSEA pathway scores (registry v3, read-only on device). */
@Entity(tableName = "pathway_scores",
        primaryKeys = {"learner_id", "year_id", "term_id"},
        indices = {@Index(value = {"account_id", "is_tombstone"})},
        foreignKeys = {@ForeignKey(entity = LearnerEntity.class,
                parentColumns = "id", childColumns = "learner_id",
                onDelete = ForeignKey.RESTRICT)})
public final class PathwayScoreEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "learner_id") public String learnerId = "";
    @NonNull @ColumnInfo(name = "year_id") public String yearId = "";
    @NonNull @ColumnInfo(name = "term_id") public String termId = "";
    @Nullable @ColumnInfo(name = "arts_sports") public Double artsSports;
    @Nullable @ColumnInfo(name = "social_sciences") public Double socialSciences;
    @Nullable @ColumnInfo(name = "stem") public Double stem;
}
