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
@Entity(tableName = "term_dates", primaryKeys = {"year_id", "term_id"}, indices = {@Index(value = {"account_id", "is_tombstone"})}, foreignKeys = {@ForeignKey(entity = AcademicYearEntity.class, parentColumns = "id", childColumns = "year_id", onDelete = ForeignKey.RESTRICT), @ForeignKey(entity = TermEntity.class, parentColumns = "id", childColumns = "term_id", onDelete = ForeignKey.RESTRICT)})
public final class TermDateEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "year_id") public String yearId = "";
    @NonNull @ColumnInfo(name = "term_id") public String termId = "";
    @Nullable @ColumnInfo(name = "starts_on") public String startsOn;
    @Nullable @ColumnInfo(name = "ends_on") public String endsOn;
    @Nullable @ColumnInfo(name = "reporting_on") public String reportingOn;
    // Schema v3 additions (registry v2 / report parity).
    @Nullable @ColumnInfo(name = "report_title") public String reportTitle;
    @Nullable @ColumnInfo(name = "requirements") public String requirements;
    // Schema v5 (registry v3 term-date fields).
    @Nullable @ColumnInfo(name = "cat_note") public String catNote;
    @Nullable @ColumnInfo(name = "greeting") public String greeting;
}
