package com.mukuyujuniorschool.portal.structured;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;

/**
 * Local-only queued document upload (schema v3). Bytes live in the
 * app-private documents cache at {@code local_path}; the row survives
 * process death/offline periods and is uploaded idempotently by its
 * client-generated id when connectivity returns. Never pushed through
 * sync push (server rejects document metadata there).
 */
@Entity(tableName = "document_uploads", primaryKeys = {"id"},
        indices = {@Index(value = {"account_id", "state"})})
public final class DocumentUploadEntity {
    @NonNull @ColumnInfo(name = "id") public String id = "";
    @NonNull @ColumnInfo(name = "account_id") public String accountId = "";
    @NonNull @ColumnInfo(name = "title") public String title = "";
    @NonNull @ColumnInfo(name = "filename") public String filename = "";
    @Nullable @ColumnInfo(name = "mime_type") public String mimeType;
    @ColumnInfo(name = "size_bytes") public long sizeBytes;
    @Nullable @ColumnInfo(name = "sha256") public String sha256;
    @NonNull @ColumnInfo(name = "visibility") public String visibility = "staff";
    @Nullable @ColumnInfo(name = "learner_id") public String learnerId;
    @NonNull @ColumnInfo(name = "local_path") public String localPath = "";
    /** queued | uploading | failed | done */
    @NonNull @ColumnInfo(name = "state") public String state = "queued";
    @ColumnInfo(name = "attempts") public int attempts;
    @Nullable @ColumnInfo(name = "next_attempt_at") public String nextAttemptAt;
    @Nullable @ColumnInfo(name = "last_error") public String lastError;
    @Nullable @ColumnInfo(name = "created_at") public String createdAt;
    @Nullable @ColumnInfo(name = "updated_at") public String updatedAt;
}
