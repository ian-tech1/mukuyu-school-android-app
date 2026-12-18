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
@Entity(tableName = "device_enrolment", primaryKeys = {"id"})
public final class DeviceEnrolmentEntity {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "account_id") public String accountId = "";
    @NonNull @ColumnInfo(name = "school_id") public String schoolId = "";
    @Nullable @ColumnInfo(name = "device_id") public String deviceId;
    @Nullable @ColumnInfo(name = "installation_id_hash") public String installationIdHash;
    @Nullable @ColumnInfo(name = "token_cipher") public String tokenCipher;
    @Nullable @ColumnInfo(name = "token_expires_at") public String tokenExpiresAt;
    @Nullable @ColumnInfo(name = "grant_id") public String grantId;
    @Nullable @ColumnInfo(name = "grant_valid_until") public String grantValidUntil;
    @Nullable @ColumnInfo(name = "enrolled_at") public String enrolledAt;
    @Nullable @ColumnInfo(name = "revoked_at") public String revokedAt;
}
