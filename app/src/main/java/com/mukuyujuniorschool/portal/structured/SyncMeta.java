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

/**
 * Scope + sync metadata carried by every synced table (Phase 1 design 4.2).
 * Rows are account-scoped: DAO queries always filter on account_id and
 * is_tombstone = 0 for user-visible reads. sync_state is one of
 * clean|pending|conflicted|blocked. Timestamps are ISO-8601 UTC strings.
 */
public abstract class SyncMeta {
    @NonNull @ColumnInfo(name = "school_id") public String schoolId = "";
    @NonNull @ColumnInfo(name = "account_id") public String accountId = "";
    @ColumnInfo(name = "server_version") public long serverVersion;
    @Nullable @ColumnInfo(name = "server_hash") public String serverHash;
    @Nullable @ColumnInfo(name = "base_hash") public String baseHash;
    @NonNull @ColumnInfo(name = "sync_state") public String syncState = "clean";
    @ColumnInfo(name = "is_tombstone") public boolean isTombstone;
    @Nullable @ColumnInfo(name = "server_updated_at") public String serverUpdatedAt;
    @Nullable @ColumnInfo(name = "local_updated_at") public String localUpdatedAt;
    @Nullable @ColumnInfo(name = "last_synced_at") public String lastSyncedAt;
}
