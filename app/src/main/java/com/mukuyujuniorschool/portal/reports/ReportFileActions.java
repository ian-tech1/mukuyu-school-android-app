package com.mukuyujuniorschool.portal.reports;

import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.provider.MediaStore;
import androidx.core.content.FileProvider;
import com.mukuyujuniorschool.portal.PdfViewerActivity;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * File handling for generated report PDFs, API 23-35.
 *
 * Generated files live in cache/reports/ and are shared only through
 * the app FileProvider (res/xml/file_paths.xml declares that path);
 * no world-readable storage is used for the working copy. Saving to
 * Downloads uses MediaStore on API 29+ (no permission), the legacy
 * public Downloads folder on API 23-28 (WRITE_EXTERNAL_STORAGE,
 * already declared with maxSdkVersion 28; the host Activity requests
 * it at runtime), or SAF (ACTION_CREATE_DOCUMENT) on any API when the
 * user picks the destination. All copy methods are synchronous: call
 * them off the main thread.
 */
public final class ReportFileActions {
    public static final String MIME_PDF = "application/pdf";
    public static final String DOWNLOADS_SUBFOLDER = "Mukuyu Junior School";
    /** Working copies hold learner data: sweep after a day. */
    public static final long REPORT_CACHE_TTL_MS = 24L * 60L * 60L * 1000L;

    private ReportFileActions() { }

    /**
     * Unique opaque working file under cache/reports/. The requested
     * name contributes only its extension: learner/class names never
     * appear in the cache path, and concurrent/sequential generations
     * can never overwrite a file another action is sharing/printing.
     * Callers keep the descriptive name separately for Downloads.
     * Expired working copies are swept first (see TTL above); call
     * off the main thread, as with the other copy methods.
     */
    public static File reportFile(Context context, String fileName) throws IOException {
        File dir = reportCacheDir(context);
        sweepDirectory(dir, System.currentTimeMillis() - REPORT_CACHE_TTL_MS);
        String ext = extensionFor(null, fileName);
        File file;
        do {
            file = new File(dir, opaqueWorkingName(ext,
                    java.util.UUID.randomUUID().toString()));
        } while (file.exists());
        return file;
    }

    static String opaqueWorkingName(String extension, String token) {
        String ext = extension == null ? ".pdf" : extension;
        if (!ext.startsWith(".")) ext = "." + ext;
        String safe = token == null ? ""
                : token.replaceAll("[^A-Za-z0-9-]+", "");
        if (safe.isEmpty()) safe = String.valueOf(System.nanoTime());
        return "report-" + safe + ext.toLowerCase(java.util.Locale.US);
    }

    private static File reportCacheDir(Context context) throws IOException {
        File dir = new File(context.getCacheDir(), "reports");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("The report folder could not be created.");
        }
        return dir;
    }

    /** Delete every working copy in cache/reports/. Off-main only. */
    public static int purgeReportCache(Context context) {
        try {
            return sweepDirectory(reportCacheDir(context), Long.MAX_VALUE);
        } catch (IOException e) {
            return 0;
        }
    }

    /**
     * Delete regular files in {@code dir} last modified at or before
     * {@code cutoffMs}; subdirectories are left alone. Pure file
     * logic, unit-tested. Returns how many files were deleted.
     */
    static int sweepDirectory(File dir, long cutoffMs) {
        if (dir == null) return 0;
        File[] files = dir.listFiles();
        if (files == null) return 0;
        int deleted = 0;
        for (File file : files) {
            if (file.isFile() && file.lastModified() <= cutoffMs
                    && file.delete()) {
                deleted++;
            }
        }
        return deleted;
    }

    /**
     * A shareable content:// Uri for a downloaded file.
     * DownloadManager.getUriForDownloadedFile and the legacy
     * Downloads path can both yield file:// Uris, which throw
     * FileUriExposedException when sent to another app on API 24+;
     * those are re-issued through the FileProvider (file_paths.xml
     * declares Download/Mukuyu Junior School/). content:// Uris
     * pass through. Returns null for anything else / a file outside
     * the declared paths, so callers show an honest message instead
     * of crashing.
     */
    public static Uri contentUriForDownload(Context context, Uri uri) {
        if (uri == null) return null;
        if ("content".equals(uri.getScheme())) return uri;
        if (!"file".equals(uri.getScheme()) || uri.getPath() == null) {
            return null;
        }
        try {
            return uriFor(context, new File(uri.getPath()));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static String sanitiseFileName(String fileName) {
        return sanitiseFileName(fileName, MIME_PDF);
    }

    /** Extension follows the real type: CSV/XLSX never become .pdf. */
    public static String sanitiseFileName(String fileName, String mimeType) {
        String ext = extensionFor(mimeType, fileName);
        String name = fileName == null ? "" : fileName.trim();
        name = name.replaceAll("[^A-Za-z0-9._-]+", "-");
        name = name.replaceAll("^-+|-+$", "");
        String lower = name.toLowerCase(java.util.Locale.US);
        for (String known : new String[]{".pdf", ".csv", ".xlsx", ".xls"}) {
            if (lower.endsWith(known) && !known.equals(ext)) {
                name = name.substring(0, name.length() - known.length());
                break;
            }
        }
        if (name.isEmpty() || ext.equalsIgnoreCase(name)) {
            name = "mukuyu-report" + ext;
        }
        if (!name.toLowerCase(java.util.Locale.US).endsWith(ext)) {
            name = name + ext;
        }
        if (name.length() > 120) {
            name = name.substring(0, 120 - ext.length()) + ext;
        }
        return name;
    }

    static String extensionFor(String mimeType, String fileName) {
        String mime = mimeType == null ? "" : mimeType.toLowerCase(java.util.Locale.US);
        if (mime.contains("csv")) return ".csv";
        if (mime.contains("spreadsheetml")) return ".xlsx";
        // application/vnd.ms-excel is the legacy .xls type (see
        // DownloadFilePolicy), not .xlsx.
        if (mime.contains("excel")) return ".xls";
        String lower = fileName == null ? "" : fileName.toLowerCase(java.util.Locale.US);
        if (lower.endsWith(".csv")) return ".csv";
        if (lower.endsWith(".xlsx")) return ".xlsx";
        if (lower.endsWith(".xls")) return ".xls";
        return ".pdf";
    }

    /** MIME from the actual file extension, never assume PDF. */
    public static String mimeForFile(File file) {
        String name = file == null ? "" : file.getName()
                .toLowerCase(java.util.Locale.US);
        if (name.endsWith(".csv")) return "text/csv";
        if (name.endsWith(".xlsx")) return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        if (name.endsWith(".xls")) return "application/vnd.ms-excel";
        if (name.endsWith(".pdf")) return MIME_PDF;
        // Unknown type is not a PDF: receivers must not be told so.
        return "application/octet-stream";
    }

    public static Uri uriFor(Context context, File file) {
        return FileProvider.getUriForFile(
                context, context.getPackageName() + ".fileprovider", file);
    }

    /** In-app preview (PdfViewerActivity, PdfRenderer). */
    public static Intent previewIntent(Context context, File file) {
        Intent intent = new Intent(context, PdfViewerActivity.class);
        intent.setDataAndType(uriFor(context, file), MIME_PDF);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return intent;
    }

    /** Open in an external PDF viewer; caller catches ActivityNotFound. */
    public static Intent openIntent(Context context, File file) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uriFor(context, file), mimeForFile(file));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri("", uriFor(context, file)));
        Intent chooser = Intent.createChooser(intent, "Open report card");
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        chooser.setClipData(intent.getClipData());
        return chooser;
    }

    public static Intent shareIntent(Context context, File file, String title) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(mimeForFile(file));
        android.net.Uri uri = uriFor(context, file);
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.setClipData(ClipData.newRawUri("", uri));
        if (title != null && !title.trim().isEmpty()) {
            intent.putExtra(Intent.EXTRA_SUBJECT, title.trim());
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(intent, "Share report card");
        // Some receivers honour only the chooser's grant/ClipData.
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        chooser.setClipData(intent.getClipData());
        return chooser;
    }

    /** SAF destination picker; the host copies via copyToUri on result. */
    public static Intent createDocumentIntent(String fileName) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        String name = sanitiseFileName(fileName);
        intent.setType(mimeForFile(new File(name)));
        intent.putExtra(Intent.EXTRA_TITLE, name);
        return intent;
    }

    public static void copyToUri(Context context, File source, Uri destination)
            throws IOException {
        OutputStream out = context.getContentResolver().openOutputStream(destination, "wt");
        if (out == null) throw new IOException("The chosen location could not be opened.");
        try {
            copy(source, out);
        } finally {
            out.close();
        }
    }

    /**
     * Save into Downloads/Mukuyu Junior School. Always returns a
     * content Uri (MediaStore on API 29+, FileProvider on legacy),
     * never a file:// Uri. On API 23-28 throws
     * SecurityException when WRITE_EXTERNAL_STORAGE is not granted, so
     * the host can request it and retry; nothing is written elsewhere
     * as a silent fallback.
     */
    public static Uri saveToDownloads(Context context, File source, String fileName)
            throws IOException {
        return saveToDownloads(context, source, fileName, MIME_PDF);
    }

    public static Uri saveToDownloads(Context context, File source,
            String fileName, String mimeType) throws IOException {
        String effectiveMime = mimeType;
        String sourceMime = mimeForFile(source);
        if (effectiveMime == null || MIME_PDF.equals(effectiveMime)) {
            effectiveMime = sourceMime;
        }
        String name = sanitiseFileName(fileName, effectiveMime);
        mimeType = effectiveMime;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return saveViaMediaStore(context, source, name, mimeType);
        }
        if (context.checkSelfPermission(
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException(
                    "Storage permission is needed to save to Downloads on "
                            + "this Android version, or use Save as to choose "
                            + "a location.");
        }
        File downloads = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS);
        File dir = new File(downloads, DOWNLOADS_SUBFOLDER);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("The Downloads folder could not be created.");
        }
        File target = uniqueFile(dir, name);
        OutputStream out = new FileOutputStream(target);
        try {
            copy(source, out);
        } catch (IOException e) {
            // Never leave a partial PDF in Downloads.
            target.delete();
            throw e;
        } finally {
            out.close();
        }
        return uriFor(context, target);
    }

    private static Uri saveViaMediaStore(Context context, File source,
            String name, String mimeType) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/" + DOWNLOADS_SUBFOLDER);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            throw new IOException("Downloads could not be opened for saving.");
        }
        try {
            OutputStream out = resolver.openOutputStream(uri, "wt");
            if (out == null) throw new IOException("Downloads could not be opened.");
            try {
                copy(source, out);
            } finally {
                out.close();
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, done, null, null);
            return uri;
        } catch (IOException e) {
            // Remove the pending row so no partial PDF appears.
            resolver.delete(uri, null, null);
            throw e;
        }
    }

    private static File uniqueFile(File dir, String name) {
        File target = new File(dir, name);
        if (!target.exists()) return target;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; i < 1000; i++) {
            target = new File(dir, base + " (" + i + ")" + ext);
            if (!target.exists()) return target;
        }
        return new File(dir, base + "-" + System.currentTimeMillis() + ext);
    }

    private static void copy(File source, OutputStream out) throws IOException {
        InputStream in = new FileInputStream(source);
        try {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            out.flush();
        } finally {
            in.close();
        }
    }

    /**
     * Expand print page ranges (0-based inclusive [start,end]
     * pairs) to the sorted unique page indices within
     * [0,pageCount). Pure, for unit tests. Empty/invalid ranges
     * yield no pages; callers fall back to the whole document.
     */
    static java.util.List<Integer> selectedPages(int[][] ranges,
                                                 int pageCount) {
        java.util.TreeSet<Integer> pages =
                new java.util.TreeSet<Integer>();
        if (ranges != null && pageCount > 0) {
            for (int[] range : ranges) {
                if (range == null || range.length < 2) continue;
                int start = Math.max(0, range[0]);
                int end = Math.min(pageCount - 1, range[1]);
                for (int page = start; page <= end; page++) {
                    pages.add(page);
                }
            }
        }
        return new java.util.ArrayList<Integer>(pages);
    }

    /**
     * Write only the selected pages of a PDF to {@code out} by
     * rendering them (200dpi A4 landscape) into a new document.
     * Used when the user picks a page range in the print dialog:
     * previously onWrite ignored the range and printed every
     * page while claiming ALL_PAGES. Rendering is the only
     * dependency-free way to subset a PDF on API 23; the source
     * file itself is unchanged.
     */
    private static void writeSelectedPages(File file,
            java.util.List<Integer> pages, OutputStream out,
            CancellationSignal cancellationSignal) throws IOException {
        ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(
                file, ParcelFileDescriptor.MODE_READ_ONLY);
        android.graphics.pdf.PdfRenderer renderer = null;
        android.graphics.pdf.PdfDocument document =
                new android.graphics.pdf.PdfDocument();
        try {
            renderer = new android.graphics.pdf.PdfRenderer(descriptor);
            // A4 landscape at 200dpi.
            final int width = 2339;
            final int height = 1654;
            for (int index : pages) {
                if (cancellationSignal.isCanceled()) {
                    throw new IOException("cancelled");
                }
                android.graphics.pdf.PdfRenderer.Page page =
                        renderer.openPage(index);
                try {
                    android.graphics.Bitmap bitmap =
                            android.graphics.Bitmap.createBitmap(
                                    width, height,
                                    android.graphics.Bitmap.Config
                                            .ARGB_8888);
                    try {
                        bitmap.eraseColor(0xFFFFFFFF);
                        page.render(bitmap, null, null,
                                android.graphics.pdf.PdfRenderer.Page
                                        .RENDER_MODE_FOR_PRINT);
                        android.graphics.pdf.PdfDocument.PageInfo info =
                                new android.graphics.pdf.PdfDocument
                                        .PageInfo.Builder(842, 595,
                                                index + 1).create();
                        android.graphics.pdf.PdfDocument.Page target =
                                document.startPage(info);
                        target.getCanvas().drawBitmap(bitmap, null,
                                new android.graphics.RectF(0, 0, 842,
                                        595), null);
                        document.finishPage(target);
                    } finally {
                        bitmap.recycle();
                    }
                } finally {
                    page.close();
                }
            }
            document.writeTo(out);
            out.flush();
        } finally {
            document.close();
            if (renderer != null) renderer.close();
            descriptor.close();
        }
    }

    /** Print via the Android print framework (API 19+, minSdk is 23). */
    public static void print(Context context, final File file, String jobName)
            throws IOException {
        PrintManager manager =
                (PrintManager) context.getSystemService(Context.PRINT_SERVICE);
        if (manager == null) {
            throw new IOException("Printing is not available on this device.");
        }
        final int pageCount = pageCount(context, file);
        PrintDocumentAdapter adapter = new PrintDocumentAdapter() {
            @Override
            public void onLayout(PrintAttributes oldAttributes,
                                 PrintAttributes newAttributes,
                                 CancellationSignal cancellationSignal,
                                 LayoutResultCallback callback, Bundle extras) {
                if (cancellationSignal.isCanceled()) {
                    callback.onLayoutCancelled();
                    return;
                }
                PrintDocumentInfo info = new PrintDocumentInfo.Builder(file.getName())
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(pageCount)
                        .build();
                callback.onLayoutFinished(info, true);
            }

            @Override
            public void onWrite(PageRange[] pages,
                                ParcelFileDescriptor destination,
                                CancellationSignal cancellationSignal,
                                WriteResultCallback callback) {
                InputStream in = null;
                OutputStream out = null;
                try {
                    out = new FileOutputStream(destination.getFileDescriptor());
                    int[][] ranges = new int[pages == null ? 0
                            : pages.length][2];
                    for (int i = 0; i < ranges.length; i++) {
                        ranges[i][0] = pages[i].getStart();
                        ranges[i][1] = pages[i].getEnd();
                    }
                    java.util.List<Integer> selected =
                            selectedPages(ranges, pageCount);
                    if (selected.isEmpty()
                            || selected.size() == pageCount) {
                        in = new FileInputStream(file);
                        byte[] buffer = new byte[8192];
                        int read;
                        while ((read = in.read(buffer)) != -1) {
                            if (cancellationSignal.isCanceled()) {
                                callback.onWriteCancelled();
                                return;
                            }
                            out.write(buffer, 0, read);
                        }
                        out.flush();
                        callback.onWriteFinished(
                                new PageRange[]{PageRange.ALL_PAGES});
                    } else {
                        writeSelectedPages(file, selected, out,
                                cancellationSignal);
                        callback.onWriteFinished(pages);
                    }
                } catch (IOException e) {
                    if (cancellationSignal.isCanceled()) {
                        callback.onWriteCancelled();
                    } else {
                        callback.onWriteFailed(
                                "The report could not be sent to the printer.");
                    }
                } finally {
                    closeQuietly(in);
                    closeQuietly(out);
                }
            }
        };
        PrintAttributes attributes = new PrintAttributes.Builder()
                .setMediaSize(PrintAttributes.MediaSize.ISO_A4.asLandscape())
                .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                .build();
        manager.print(jobName == null || jobName.trim().isEmpty()
                ? "Mukuyu report card" : jobName.trim(), adapter, attributes);
    }

    private static int pageCount(Context context, File file) throws IOException {
        ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(
                file, ParcelFileDescriptor.MODE_READ_ONLY);
        android.graphics.pdf.PdfRenderer renderer = null;
        try {
            renderer = new android.graphics.pdf.PdfRenderer(descriptor);
            return Math.max(1, renderer.getPageCount());
        } finally {
            if (renderer != null) renderer.close();
            descriptor.close();
        }
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (IOException ignored) {
                // Nothing useful to do while finishing a print job.
            }
        }
    }
}
