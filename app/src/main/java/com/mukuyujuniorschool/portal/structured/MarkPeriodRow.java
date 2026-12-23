package com.mukuyujuniorschool.portal.structured;

import androidx.room.ColumnInfo;

/** Distinct year/term pair containing at least one recorded mark. */
public final class MarkPeriodRow {
    @ColumnInfo(name = "year_id") public String yearId;
    @ColumnInfo(name = "term_id") public String termId;
}
