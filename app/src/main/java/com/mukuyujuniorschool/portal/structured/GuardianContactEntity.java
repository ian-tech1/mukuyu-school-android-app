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
@Entity(tableName = "guardian_contacts", primaryKeys = {"id"}, indices = {@Index(value = {"guardian_id"}), @Index(value = {"learner_id"}), @Index(value = {"account_id", "is_tombstone"})}, foreignKeys = {@ForeignKey(entity = GuardianEntity.class, parentColumns = "id", childColumns = "guardian_id", onDelete = ForeignKey.RESTRICT)})
public final class GuardianContactEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "guardian_id") public String guardianId = "";
    @Nullable @ColumnInfo(name = "learner_id") public String learnerId;
    @NonNull @ColumnInfo(name = "kind") public String kind = "";
    @NonNull @ColumnInfo(name = "value") public String value = "";
    @ColumnInfo(name = "is_primary") public boolean isPrimary;
    /** Server contact fields with no split-row equivalent (schema v2). */
    @Nullable @ColumnInfo(name = "preferred_channel") public String preferredChannel;
    @Nullable @ColumnInfo(name = "notes") public String notes;
}
