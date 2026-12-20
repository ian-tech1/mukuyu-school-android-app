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
@Entity(tableName = "notifications", primaryKeys = {"id"}, indices = {@Index(value = {"published_at"}), @Index(value = {"account_id", "is_tombstone"})})
public final class NotificationEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "title") public String title = "";
    @Nullable @ColumnInfo(name = "body") public String body;
    @Nullable @ColumnInfo(name = "audience") public String audience;
    @Nullable @ColumnInfo(name = "learner_id") public String learnerId;
    @Nullable @ColumnInfo(name = "published_at") public String publishedAt;
    @ColumnInfo(name = "is_read") public boolean isRead;
    // Schema v3 additions (registry v2 / report parity).
    @Nullable @ColumnInfo(name = "from_user") public String fromUser;
    @Nullable @ColumnInfo(name = "to_role") public String toRole;
    @Nullable @ColumnInfo(name = "to_user") public String toUser;
    @Nullable @ColumnInfo(name = "kind") public String kind;
    @Nullable @ColumnInfo(name = "scope_label") public String scopeLabel;
    @Nullable @ColumnInfo(name = "created_at") public String createdAt;
}
