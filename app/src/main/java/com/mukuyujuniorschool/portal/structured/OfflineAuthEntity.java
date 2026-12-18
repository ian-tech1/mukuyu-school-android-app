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
@Entity(tableName = "offline_auth", primaryKeys = {"id"})
public final class OfflineAuthEntity {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "account_id") public String accountId = "";
    @Nullable @ColumnInfo(name = "verifier_salt") public String verifierSalt;
    @Nullable @ColumnInfo(name = "verifier_params_json") public String verifierParamsJson;
    @Nullable @ColumnInfo(name = "wrapped_key") public String wrappedKey;
    @ColumnInfo(name = "failed_attempts") public int failedAttempts;
    @Nullable @ColumnInfo(name = "locked_until") public String lockedUntil;
    @Nullable @ColumnInfo(name = "grant_valid_until") public String grantValidUntil;
    @Nullable @ColumnInfo(name = "enrolled_at") public String enrolledAt;
}
