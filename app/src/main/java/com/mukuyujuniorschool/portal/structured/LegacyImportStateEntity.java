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
@Entity(tableName = "legacy_import_state", primaryKeys = {"id"})
public final class LegacyImportStateEntity {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "account_id") public String accountId = "";
    @Nullable @ColumnInfo(name = "legacy_actor_hash") public String legacyActorHash;
    @NonNull @ColumnInfo(name = "state") public String state = "";
    @Nullable @ColumnInfo(name = "detail") public String detail;
    @ColumnInfo(name = "gen1_total") public int gen1Total;
    @ColumnInfo(name = "gen1_imported") public int gen1Imported;
    @ColumnInfo(name = "gen2_total") public int gen2Total;
    @ColumnInfo(name = "gen2_imported") public int gen2Imported;
    @ColumnInfo(name = "snapshot_rows") public int snapshotRows;
    @Nullable @ColumnInfo(name = "started_at") public String startedAt;
    @Nullable @ColumnInfo(name = "updated_at") public String updatedAt;
    @Nullable @ColumnInfo(name = "completed_at") public String completedAt;
}
