package com.mukuyujuniorschool.portal.structured;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;

/** Registry v2 entity (schema v3). No FK: scoped rows may reference records outside this account's scope. */
@Entity(tableName = "qr_parent_feedback", primaryKeys = {"id"}, indices = {@Index(value = {"status", "created_at"}), @Index(value = {"learner_id"}), @Index(value = {"account_id", "is_tombstone"})})
public final class QrParentFeedbackEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @Nullable @ColumnInfo(name = "learner_id") public String learnerId;
    @Nullable @ColumnInfo(name = "parent_name") public String parentName;
    @Nullable @ColumnInfo(name = "teacher_user_id") public String teacherUserId;
    @Nullable @ColumnInfo(name = "teacher_user_ids_json") public String teacherUserIdsJson;
    @Nullable @ColumnInfo(name = "recipient_scope") public String recipientScope;
    @Nullable @ColumnInfo(name = "message") public String message;
    @NonNull @ColumnInfo(name = "status") public String status = "";
    @Nullable @ColumnInfo(name = "staff_reply") public String staffReply;
    @Nullable @ColumnInfo(name = "created_at") public String createdAt;
}
