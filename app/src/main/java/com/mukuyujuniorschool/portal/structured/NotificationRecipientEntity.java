package com.mukuyujuniorschool.portal.structured;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;

/** Registry v2 entity (schema v3). No FK: scoped rows may reference records outside this account's scope. */
@Entity(tableName = "notification_recipients", primaryKeys = {"notification_id", "user_id"}, indices = {@Index(value = {"user_id"}), @Index(value = {"account_id", "is_tombstone"})})
public final class NotificationRecipientEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "notification_id") public String notificationId = "";
    @NonNull @ColumnInfo(name = "user_id") public String userId = "";
    @Nullable @ColumnInfo(name = "read_at") public String readAt;
}
