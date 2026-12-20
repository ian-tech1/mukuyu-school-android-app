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
import androidx.room.Index;
@Entity(tableName = "grading_bands", primaryKeys = {"id"}, indices = {@Index(value = {"min_score"}), @Index(value = {"account_id", "is_tombstone"})})
public final class GradingBandEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "code") public String code = "";
    @Nullable @ColumnInfo(name = "min_score") public Double minScore;
    @Nullable @ColumnInfo(name = "max_score") public Double maxScore;
    @Nullable @ColumnInfo(name = "descriptor") public String descriptor;
    @ColumnInfo(name = "sort_order") public int sortOrder;
    // Schema v3 additions (registry v2 / report parity).
    @Nullable @ColumnInfo(name = "points") public Integer points;
    @Nullable @ColumnInfo(name = "head_remark") public String headRemark;
    @Nullable @ColumnInfo(name = "class_remark") public String classRemark;
}
