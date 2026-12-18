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
import androidx.room.ForeignKey;
import androidx.room.Index;
@Entity(tableName = "parent_links", primaryKeys = {"account_id", "learner_id"}, indices = {@Index(value = {"learner_id"}), @Index(value = {"account_id", "is_tombstone"})}, foreignKeys = {@ForeignKey(entity = LearnerEntity.class, parentColumns = "id", childColumns = "learner_id", onDelete = ForeignKey.RESTRICT)})
public final class ParentLinkEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "learner_id") public String learnerId = "";
    @NonNull @ColumnInfo(name = "relationship") public String relationship = "";
}
