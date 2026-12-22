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
@Entity(tableName = "school_profile", primaryKeys = {"id"}, indices = {@Index(value = {"account_id", "is_tombstone"})})
public final class SchoolProfileEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "name") public String name = "";
    @Nullable @ColumnInfo(name = "motto") public String motto;
    @Nullable @ColumnInfo(name = "address") public String address;
    @Nullable @ColumnInfo(name = "phone") public String phone;
    @Nullable @ColumnInfo(name = "email") public String email;
    @Nullable @ColumnInfo(name = "logo_ref") public String logoRef;
    // Schema v3 additions (registry v2 / report parity).
    @Nullable @ColumnInfo(name = "po_box") public String poBox;
    @Nullable @ColumnInfo(name = "mission") public String mission;
    @Nullable @ColumnInfo(name = "vision") public String vision;
    @Nullable @ColumnInfo(name = "head_teacher") public String headTeacher;
    @Nullable @ColumnInfo(name = "dos") public String dos;
    @Nullable @ColumnInfo(name = "location") public String location;
    @Nullable @ColumnInfo(name = "academic_year") public String academicYear;
    @Nullable @ColumnInfo(name = "term_name") public String termName;
    @Nullable @ColumnInfo(name = "report_title") public String reportTitle;
    @Nullable @ColumnInfo(name = "closing_date") public String closingDate;
    @Nullable @ColumnInfo(name = "resumption_date") public String resumptionDate;
    @Nullable @ColumnInfo(name = "cat_note") public String catNote;
    @Nullable @ColumnInfo(name = "active_year_id") public String activeYearId;
    @Nullable @ColumnInfo(name = "active_term_id") public String activeTermId;
    @Nullable @ColumnInfo(name = "show_remarks") public Boolean showRemarks;
    @Nullable @ColumnInfo(name = "show_positions") public Boolean showPositions;
    @Nullable @ColumnInfo(name = "show_chart") public Boolean showChart;
    @Nullable @ColumnInfo(name = "show_subject_rank") public Boolean showSubjectRank;
    @Nullable @ColumnInfo(name = "show_subject_teacher_initials") public Boolean showSubjectTeacherInitials;
    @Nullable @ColumnInfo(name = "show_teacher_initials") public Boolean showTeacherInitials;
    @Nullable @ColumnInfo(name = "show_mark_levels") public Boolean showMarkLevels;
    @Nullable @ColumnInfo(name = "show_mark_points") public Boolean showMarkPoints;
    @Nullable @ColumnInfo(name = "report_exam_count") public Integer reportExamCount;
    @Nullable @ColumnInfo(name = "report_marks_color") public String reportMarksColor;
    @Nullable @ColumnInfo(name = "report_total_marks_color") public String reportTotalMarksColor;
    @Nullable @ColumnInfo(name = "report_points_color") public String reportPointsColor;
    @Nullable @ColumnInfo(name = "report_levels_color") public String reportLevelsColor;
    @Nullable @ColumnInfo(name = "report_position_color") public String reportPositionColor;
    @Nullable @ColumnInfo(name = "report_cat_position_color") public String reportCatPositionColor;
}
