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
    // Schema v3 additions (registry v2 / report parity).
    @Nullable @ColumnInfo(name = "filename") public String filename;
    @Nullable @ColumnInfo(name = "mime_type") public String mimeType;
    @Nullable @ColumnInfo(name = "content_hash") public String contentHash;
    @Nullable @ColumnInfo(name = "visibility") public String visibility;
    @Nullable @ColumnInfo(name = "uploaded_by") public String uploadedBy;
    @Nullable @ColumnInfo(name = "created_at") public String createdAt;
    @Nullable @ColumnInfo(name = "cached_at") public String cachedAt;
}
