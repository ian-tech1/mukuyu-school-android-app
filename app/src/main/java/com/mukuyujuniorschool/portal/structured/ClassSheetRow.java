package com.mukuyujuniorschool.portal.structured;

/**
 * Tranche 2 (A2) structured offline database. INERT: nothing in production
 * code opens this database yet; it is not wired to enrolment, sync or UI,
 * and its existence does not make the app work offline. Legacy cache/queue
 * behaviour is unchanged. See MukuyuNativeDatabase.
 */


import androidx.room.ColumnInfo;

/** One roster row of a class marks sheet: learner plus their mark if any. */
public final class ClassSheetRow {
    @ColumnInfo(name = "learner_id") public String learnerId;
    @ColumnInfo(name = "full_name") public String fullName;
    @ColumnInfo(name = "admission_number") public String admissionNumber;
    @ColumnInfo(name = "score") public Double score;
    @ColumnInfo(name = "mark_status") public String markStatus;
    @ColumnInfo(name = "mark_sync_state") public String markSyncState;
}
