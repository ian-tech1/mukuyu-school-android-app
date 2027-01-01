package com.mukuyujuniorschool.portal;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Pure filename/MIME policy for every file the online portal can hand the
 * phone: server downloads (PDF/CSV/spreadsheets/images), blob: and data:
 * generated files, and the upload file-chooser accept list.
 *
 * Root causes this fixes: servers report types like
 * "text/csv; charset=utf-8" or "application/octet-stream" for a .csv, and
 * Android then stores/offers that literal type, so no app matches when the
 * user taps Open; generated blob files were guessed as ".bin" even when
 * the blob was a PDF; sanitising stripped non-ASCII learner names and
 * truncation could cut the extension off entirely.
 */
final class DownloadFilePolicy {
    static final String OCTET_STREAM = "application/octet-stream";
    private static final int MAX_FILENAME_LENGTH = 150;

    private DownloadFilePolicy() { }

    /** Strip parameters/case; fall back to the filename extension, then octet-stream. */
    static String normalizeMimeType(String raw, String fileName) {
        String mime = normalizeMimeType(raw);
        if (OCTET_STREAM.equals(mime)) {
            String fromExtension = mimeForExtension(extensionOf(fileName));
            if (fromExtension != null) return fromExtension;
        }
        return mime;
    }

    static String normalizeMimeType(String raw) {
        if (raw == null) return OCTET_STREAM;
        String value = raw.trim();
        int parameter = value.indexOf(';');
        if (parameter >= 0) value = value.substring(0, parameter).trim();
        value = value.toLowerCase(Locale.ROOT);
        return value.matches("[a-z0-9!#$&^_.+-]+/[a-z0-9!#$&^_.+-]+") ? value : OCTET_STREAM;
    }

    static boolean isPdf(String fileName, String mimeType) {
        return "application/pdf".equals(normalizeMimeType(mimeType, fileName));
    }

    static String extensionOf(String fileName) {
        if (fileName == null) return null;
        String name = fileName.trim();
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return null;
        String extension = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return extension.matches("[a-z0-9]{1,10}") ? extension : null;
    }

    static String mimeForExtension(String extension) {
        if (extension == null) return null;
        switch (extension.toLowerCase(Locale.ROOT)) {
            case "pdf": return "application/pdf";
            case "csv": return "text/csv";
            case "tsv": return "text/tab-separated-values";
            case "txt": return "text/plain";
            case "html": case "htm": return "text/html";
            case "json": return "application/json";
            case "xml": return "application/xml";
            case "png": return "image/png";
            case "jpg": case "jpeg": return "image/jpeg";
            case "gif": return "image/gif";
            case "webp": return "image/webp";
            case "svg": return "image/svg+xml";
            case "bmp": return "image/bmp";
            case "xls": return "application/vnd.ms-excel";
            case "xlsx": return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "doc": return "application/msword";
            case "docx": return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "ppt": return "application/vnd.ms-powerpoint";
            case "pptx": return "application/vnd.openxmlformats-officedocument.presentationml.presentation";
            case "odt": return "application/vnd.oasis.opendocument.text";
            case "ods": return "application/vnd.oasis.opendocument.spreadsheet";
            case "zip": return "application/zip";
            case "mp3": return "audio/mpeg";
            case "mp4": return "video/mp4";
            case "apk": return "application/vnd.android.package-archive";
            default: return null;
        }
    }

    static String extensionForMime(String mimeType) {
        switch (normalizeMimeType(mimeType)) {
            case "application/pdf": return "pdf";
            case "text/csv": return "csv";
            case "text/tab-separated-values": return "tsv";
            case "text/plain": return "txt";
            case "text/html": return "html";
            case "application/json": return "json";
            case "application/xml": case "text/xml": return "xml";
            case "image/png": return "png";
            case "image/jpeg": return "jpg";
            case "image/gif": return "gif";
            case "image/webp": return "webp";
            case "image/svg+xml": return "svg";
            case "image/bmp": return "bmp";
            case "application/vnd.ms-excel": return "xls";
            case "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet": return "xlsx";
            case "application/msword": return "doc";
            case "application/vnd.openxmlformats-officedocument.wordprocessingml.document": return "docx";
            case "application/vnd.ms-powerpoint": return "ppt";
            case "application/vnd.openxmlformats-officedocument.presentationml.presentation": return "pptx";
            case "application/vnd.oasis.opendocument.text": return "odt";
            case "application/vnd.oasis.opendocument.spreadsheet": return "ods";
            case "application/zip": return "zip";
            case "audio/mpeg": return "mp3";
            case "video/mp4": return "mp4";
            case "application/vnd.android.package-archive": return "apk";
            default: return null;
        }
    }

    /**
     * Make a display filename safe for Android storage while keeping
     * learner-name characters (including non-ASCII letters) and the
     * extension intact.
     */
    static String sanitizeFilename(String name) {
        String cleaned = name == null ? "" : name;
        // Drop any path a server/JS filename tried to smuggle in.
        int slash = Math.max(cleaned.lastIndexOf('/'), cleaned.lastIndexOf('\\'));
        if (slash >= 0) cleaned = cleaned.substring(slash + 1);
        StringBuilder safe = new StringBuilder(cleaned.length());
        for (int i = 0; i < cleaned.length(); i++) {
            char c = cleaned.charAt(i);
            if (!Character.isISOControl(c) && c != '/' && c != 92 && c != ':' && c != '*'
                && c != '?' && c != '"' && c != '<' && c != '>' && c != '|') {
                safe.append(c);
            } else if (!Character.isISOControl(c)) {
                safe.append('_');
            }
        }
        cleaned = safe.toString().trim();
        while (cleaned.startsWith(".")) cleaned = cleaned.substring(1).trim();
        while (cleaned.endsWith(".")) cleaned = cleaned.substring(0, cleaned.length() - 1).trim();
        if (cleaned.isEmpty()) cleaned = "Mukuyu-download";
        if (cleaned.length() > MAX_FILENAME_LENGTH) {
            String extension = extensionOf(cleaned);
            if (extension != null) {
                int keep = MAX_FILENAME_LENGTH - extension.length() - 1;
                cleaned = cleaned.substring(0, keep).trim() + "." + extension;
            } else {
                cleaned = cleaned.substring(0, MAX_FILENAME_LENGTH).trim();
            }
        }
        return cleaned;
    }

    /**
     * Ensure the filename extension agrees with a known MIME type, so a
     * generated PDF guessed as "downloadfile.bin" still opens as a PDF.
     * Unknown/octet-stream types never rename the file.
     */
    static String ensureExtension(String fileName, String mimeType) {
        String safe = sanitizeFilename(fileName);
        String wanted = extensionForMime(mimeType);
        if (wanted == null) return safe;
        String current = extensionOf(safe);
        if (wanted.equals(current)) return safe; if (current != null && !"bin".equals(current)) return safe; // Same name as the linked website document.
        if ("jpg".equals(wanted) && "jpeg".equals(current)) return safe;
        if (current != null && mimeForExtension(current) != null) {
            // Known-but-wrong extension (.bin is unknown and handled below).
            return safe.substring(0, safe.length() - current.length()) + wanted;
        }
        if (current != null) {
            return safe.substring(0, safe.length() - current.length()) + wanted;
        }
        return safe + "." + wanted;
    }

    /** Insert a timestamp before the extension so repeat downloads never collide. */
    static String uniqueFilename(String fileName, String stamp) {
        String safe = sanitizeFilename(fileName);
        String extension = extensionOf(safe);
        if (extension == null) return safe + "-" + stamp;
        int dot = safe.length() - extension.length() - 1;
        return safe.substring(0, dot) + "-" + stamp + "." + extension;
    }

    /**
     * Translate an HTML accept list (".csv", "image/*", "application/pdf")
     * into MIME types for EXTRA_MIME_TYPES. Extension entries are the part
     * FileChooserParams.createIntent() handles inconsistently across OEMs,
     * which is why e.g. accept=".csv" could offer every file or none.
     * Returns an empty list when nothing usable was specified (any file).
     */
    static List<String> acceptTypesToMimeTypes(String[] acceptTypes) {
        LinkedHashSet<String> mimes = new LinkedHashSet<>();
        if (acceptTypes != null) {
            for (String raw : acceptTypes) {
                if (raw == null) continue;
                for (String part : raw.split(",")) {
                    String value = part.trim().toLowerCase(Locale.ROOT);
                    if (value.isEmpty() || "*/*".equals(value) || "*".equals(value)) continue;
                    if (value.startsWith(".")) {
                        String mime = mimeForExtension(value.substring(1));
                        if (mime != null) mimes.add(mime);
                    } else if (value.matches("[a-z0-9!#$&^_.+-]+/([a-z0-9!#$&^_.+-]+|\\*)")) {
                        mimes.add(value);
                    }
                }
            }
        }
        return new ArrayList<>(mimes);
    }

    static boolean acceptAllowsImages(String[] acceptTypes) {
        List<String> mimes = acceptTypesToMimeTypes(acceptTypes);
        if (mimes.isEmpty()) return true;
        for (String mime : mimes) {
            if (mime.startsWith("image/")) return true;
        }
        return false;
    }
}
