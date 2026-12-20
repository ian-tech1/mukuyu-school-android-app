package com.mukuyujuniorschool.portal.structured;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;

/** Registry v2 entity (schema v3). No FK: scoped rows may reference records outside this account's scope. */
@Entity(tableName = "parent_meeting_requests", primaryKeys = {"id"}, indices = {@Index(value = {"status", "preferred_date"}), @Index(value = {"learner_id"}), @Index(value = {"account_id", "is_tombstone"})})
public final class ParentMeetingRequestEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "learner_id") public String learnerId = "";
    @NonNull @ColumnInfo(name = "parent_user_id") public String parentUserId = "";
    @Nullable @ColumnInfo(name = "topic") public String topic;
    @Nullable @ColumnInfo(name = "preferred_method") public String preferredMethod;
    @Nullable @ColumnInfo(name = "preferred_date") public String preferredDate;
    @NonNull @ColumnInfo(name = "status") public String status = "";
    @Nullable @ColumnInfo(name = "staff_response") public String staffResponse;
    @Nullable @ColumnInfo(name = "created_at") public String createdAt;
}
