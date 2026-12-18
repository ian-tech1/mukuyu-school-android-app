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
@Entity(tableName = "sync_state", primaryKeys = {"id"})
public final class SyncStateEntity {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "account_id") public String accountId = "";
    @NonNull @ColumnInfo(name = "school_id") public String schoolId = "";
    @Nullable @ColumnInfo(name = "epoch") public String epoch;
    @ColumnInfo(name = "cursor_seq") public long cursorSeq;
    @Nullable @ColumnInfo(name = "bootstrap_cursor") public String bootstrapCursor;
    @ColumnInfo(name = "bootstrap_complete") public boolean bootstrapComplete;
    @Nullable @ColumnInfo(name = "data_scope_version") public String dataScopeVersion;
    @Nullable @ColumnInfo(name = "last_successful_sync_at") public String lastSuccessfulSyncAt;
    @Nullable @ColumnInfo(name = "last_attempt_at") public String lastAttemptAt;
    @Nullable @ColumnInfo(name = "last_error_code") public String lastErrorCode;
    @Nullable @ColumnInfo(name = "last_error_message") public String lastErrorMessage;
}
