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
@Entity(tableName = "documents", primaryKeys = {"id"}, indices = {@Index(value = {"learner_id", "kind"}), @Index(value = {"account_id", "is_tombstone"})})
public final class DocumentEntity extends SyncMeta {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "kind") public String kind = "";
    @NonNull @ColumnInfo(name = "title") public String title = "";
    @Nullable @ColumnInfo(name = "learner_id") public String learnerId;
    @Nullable @ColumnInfo(name = "local_path") public String localPath;
    @ColumnInfo(name = "size_bytes") public long sizeBytes;
    @Nullable @ColumnInfo(name = "sha256") public String sha256;
    @Nullable @ColumnInfo(name = "generated_at") public String generatedAt;
}
