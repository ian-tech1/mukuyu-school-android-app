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
@Entity(tableName = "account_profile", primaryKeys = {"id"}, indices = {@Index(value = {"account_id", "is_tombstone"})})
public final class AccountProfileEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "full_name") public String fullName = "";
    @NonNull @ColumnInfo(name = "role") public String role = "";
    @Nullable @ColumnInfo(name = "email") public String email;
    @Nullable @ColumnInfo(name = "learner_id") public String learnerId;
    @ColumnInfo(name = "is_deputy") public boolean isDeputy;
}
