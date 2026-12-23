package com.mukuyujuniorschool.portal.documents;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Base64;
import androidx.core.content.FileProvider;
import com.mukuyujuniorschool.portal.PdfViewerActivity;
import com.mukuyujuniorschool.portal.structured.DocumentEntity;
import com.mukuyujuniorschool.portal.structured.DocumentUploadEntity;
import com.mukuyujuniorschool.portal.structured.MukuyuNativeDatabase;
import com.mukuyujuniorschool.portal.sync.NativeSyncClient;
import com.mukuyujuniorschool.portal.sync.SyncTime;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.UUID;

/**
 * On-device document bytes: synced metadata lives in Room; content is
 * fetched on demand, SHA-256-verified against the synced
 * {@code contentHash}, and cached in app-private storage so it opens
 * offline. Offline uploads are queued durably (file + row) and posted
 * idempotently by client-generated id when connectivity returns;
 * metadata is never pushed through sync push.
 *
 * All methods block: background thread only.
 */
public final class DocumentStore {
    private final Context context;
    private final MukuyuNativeDatabase db;
    private final String accountId;

    public DocumentStore(Context context, MukuyuNativeDatabase db, String accountId) {
        this.context = context.getApplicationContext();
        this.db = db;
        this.accountId = accountId;
    }

    public static final class UploadOutcome {
        public int uploaded;
        public int failed;
        public String lastError;
    }

    private File cacheDir() {
        File dir = new File(context.getFilesDir(), "documents");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private File uploadDir() {
        File dir = new File(context.getFilesDir(), "document-uploads");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public File cachedFile(DocumentEntity doc) {
        if (doc == null || doc.localPath == null) return null;
        File file = new File(doc.localPath);
        return file.isFile() && file.length() > 0 ? file : null;
    }

    public boolean isCached(DocumentEntity doc) {
        return cachedFile(doc) != null;
    }

    /**
     * Return the cached file, downloading + verifying first when
     * online credentials are supplied. Hash mismatch discards the
     * download and fails honestly; nothing unverified is cached.
     */
    public File ensureCached(DocumentEntity doc, NativeSyncClient client,
                             String deviceToken) throws IOException,
            NativeSyncClient.ApiException {
        File cached = cachedFile(doc);
        if (cached != null) {
            if (doc.contentHash == null
                    || doc.contentHash.equalsIgnoreCase(
                            DocumentPolicy.sha256Hex(readAll(cached)))) {
                return cached;
            }
            cached.delete();
        }
        if (client == null || deviceToken == null) {
            throw new IOException("This document is not downloaded yet. "
                    + "Connect to the internet to download it once, then "
                    + "it opens offline.");
        }
        NativeSyncClient.DocumentContent content = client.downloadDocument(
                deviceToken, doc.id, DocumentPolicy.MAX_DOWNLOAD_BYTES);
        if (doc.contentHash != null && !doc.contentHash.equalsIgnoreCase(
                DocumentPolicy.sha256Hex(content.bytes))) {
            throw new IOException("The downloaded document did not match "
                    + "its school record, so it was discarded. Try again.");
        }
        String filename = DocumentPolicy.sanitizeFilename(
                doc.filename, doc.title);
        File target = new File(cacheDir(), doc.id + "-" + filename);
        writeAtomically(target, content.bytes);
        doc.localPath = target.getAbsolutePath();
        doc.cachedAt = SyncTime.nowIso();
        doc.sha256 = DocumentPolicy.sha256Hex(content.bytes);
        if (doc.contentHash == null) doc.contentHash = doc.sha256;
        db.accountDao().upsertDocuments(
                java.util.Collections.singletonList(doc));
        return target;
    }

    /** Queue an offline upload durably; returns the queue row. */
    public DocumentUploadEntity queueUpload(String title, String filename,
                                            String mimeType, String visibility,
                                            String learnerId, InputStream in)
            throws IOException {
        String safeName = DocumentPolicy.sanitizeFilename(filename, title);
        if (!DocumentPolicy.isUploadAllowed(safeName)) {
            throw new IOException("That file type cannot be uploaded. "
                    + "Use PDF, Word, Excel, PowerPoint, image, text or CSV.");
        }
        byte[] bytes = readBounded(in, DocumentPolicy.MAX_UPLOAD_BYTES);
        if (bytes.length == 0) throw new IOException("That file is empty.");
        String id = "doc-" + UUID.randomUUID().toString();
        File target = new File(uploadDir(), id + "-" + safeName);
        writeAtomically(target, bytes);
        DocumentUploadEntity row = new DocumentUploadEntity();
        row.id = id;
        row.accountId = accountId;
        row.title = title == null || title.trim().isEmpty()
                ? safeName : title.trim();
        row.filename = safeName;
        row.mimeType = DocumentPolicy.mimeFor(safeName, mimeType);
        row.sizeBytes = bytes.length;
        row.sha256 = DocumentPolicy.sha256Hex(bytes);
        row.visibility = visibility == null ? "staff" : visibility;
        row.learnerId = learnerId;
        row.localPath = target.getAbsolutePath();
        row.state = "queued";
        row.createdAt = SyncTime.nowIso();
        row.updatedAt = row.createdAt;
        db.v2Dao().upsertDocumentUpload(row);
        return row;
    }

    /** Post every due queued upload; failures stay queued with backoff. */
    public UploadOutcome processUploads(NativeSyncClient client,
                                        String deviceToken) {
        UploadOutcome outcome = new UploadOutcome();
        List<DocumentUploadEntity> due = db.v2Dao().dueDocumentUploads(
                accountId, SyncTime.nowIso(), 20);
        for (DocumentUploadEntity row : due) {
            try {
                File file = new File(row.localPath);
                if (!file.isFile()) {
                    throw new IOException("The queued file is missing on "
                            + "this phone and cannot be uploaded.");
                }
                byte[] bytes = readAll(file);
                if (row.sha256 != null && !row.sha256.equalsIgnoreCase(
                        DocumentPolicy.sha256Hex(bytes))) {
                    throw new IOException("The queued file changed on this "
                            + "phone, so it was not uploaded.");
                }
                client.uploadDocument(deviceToken, row.id, row.title,
                        row.filename, row.visibility, row.learnerId,
                        Base64.encodeToString(bytes, Base64.NO_WRAP));
                // Metadata returns via pull; keep bytes as the cache
                // for the synced row when it arrives.
                db.v2Dao().deleteDocumentUpload(accountId, row.id);
                outcome.uploaded++;
            } catch (Exception failure) {
                row.attempts++;
                row.state = "failed";
                row.lastError = failure.getMessage();
                long backoffMinutes = Math.min(60L, 1L << Math.min(6, row.attempts));
                row.nextAttemptAt = SyncTime.isoAfterMinutes(backoffMinutes);
                row.updatedAt = SyncTime.nowIso();
                db.v2Dao().upsertDocumentUpload(row);
                outcome.failed++;
                outcome.lastError = failure.getMessage();
            }
        }
        return outcome;
    }

    /** Open intent for any cached/queued file (PDF in-app, rest chooser). */
    public Intent openIntent(File file, String filename, String mimeType) {
        Uri uri = FileProvider.getUriForFile(context,
                context.getPackageName() + ".fileprovider", file);
        String mime = DocumentPolicy.mimeFor(filename, mimeType);
        if (DocumentPolicy.isPdf(filename, mime)) {
            return new Intent(context, PdfViewerActivity.class)
                    .setDataAndType(uri, "application/pdf")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        Intent intent = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_ACTIVITY_NEW_TASK);
        return Intent.createChooser(intent, "Open with")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    public Intent shareIntent(File file, String filename, String mimeType,
                              String title) {
        Uri uri = FileProvider.getUriForFile(context,
                context.getPackageName() + ".fileprovider", file);
        Intent intent = new Intent(Intent.ACTION_SEND)
                .setType(DocumentPolicy.mimeFor(filename, mimeType))
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, title)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.setClipData(ClipData.newRawUri("", uri));
        return Intent.createChooser(intent, "Share document")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    static byte[] readAll(File file) throws IOException {
        FileInputStream in = new FileInputStream(file);
        try {
            return readBounded(in, DocumentPolicy.MAX_DOWNLOAD_BYTES);
        } finally {
            in.close();
        }
    }

    static byte[] readBounded(InputStream in, long maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new IOException("Documents must be 10 MB or smaller.");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static void writeAtomically(File target, byte[] bytes)
            throws IOException {
        File parent = target.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File temp = new File(parent, target.getName() + ".tmp");
        FileOutputStream out = new FileOutputStream(temp);
        try {
            out.write(bytes);
            out.flush();
        } finally {
            out.close();
        }
        if (target.exists() && !target.delete()) {
            temp.delete();
            throw new IOException("The document could not be saved on this phone.");
        }
        if (!temp.renameTo(target)) {
            temp.delete();
            throw new IOException("The document could not be saved on this phone.");
        }
    }
}
