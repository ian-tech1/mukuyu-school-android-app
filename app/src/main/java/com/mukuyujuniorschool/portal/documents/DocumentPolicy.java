package com.mukuyujuniorschool.portal.documents;

import java.security.MessageDigest;
import java.util.Locale;

/**
 * Pure document format policy mirroring the server upload allow-list
 * (PDF/DOC/DOCX/XLS/XLSX/PPT/PPTX/PNG/JPG/GIF/WebP/TXT/CSV, 10 MiB,
 * magic-byte checked server-side) plus open/download MIME mapping for
 * every format the portal can hand the phone.
 */
public final class DocumentPolicy {
    public static final long MAX_UPLOAD_BYTES = 10L * 1024 * 1024;
    public static final int MAX_DOWNLOAD_BYTES = 25 * 1024 * 1024;

    private DocumentPolicy() { }

    public static String extensionOf(String filename) {
        if (filename == null) return null;
        String name = filename.trim();
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return null;
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return ext.matches("[a-z0-9]{1,10}") ? ext : null;
    }

    public static boolean isUploadAllowed(String filename) {
        String ext = extensionOf(filename);
        if (ext == null) return false;
        switch (ext) {
            case "pdf": case "doc": case "docx": case "xls": case "xlsx":
            case "ppt": case "pptx": case "png": case "jpg": case "jpeg":
            case "gif": case "webp": case "txt": case "csv":
                return true;
            default:
                return false;
        }
    }

    public static String mimeFor(String filename, String declaredMime) {
        String mime = normalizeMime(declaredMime);
        if (!"application/octet-stream".equals(mime)) return mime;
        String ext = extensionOf(filename);
        if (ext == null) return mime;
        switch (ext) {
            case "pdf": return "application/pdf";
            case "doc": return "application/msword";
            case "docx": return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "xls": return "application/vnd.ms-excel";
            case "xlsx": return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "ppt": return "application/vnd.ms-powerpoint";
            case "pptx": return "application/vnd.openxmlformats-officedocument.presentationml.presentation";
            case "odt": return "application/vnd.oasis.opendocument.text";
            case "ods": return "application/vnd.oasis.opendocument.spreadsheet";
            case "odp": return "application/vnd.oasis.opendocument.presentation";
            case "png": return "image/png";
            case "jpg": case "jpeg": return "image/jpeg";
            case "gif": return "image/gif";
            case "webp": return "image/webp";
            case "bmp": return "image/bmp";
            case "svg": return "image/svg+xml";
            case "txt": return "text/plain";
            case "csv": return "text/csv";
            case "tsv": return "text/tab-separated-values";
            case "html": case "htm": return "text/html";
            case "json": return "application/json";
            case "xml": return "application/xml";
            case "zip": return "application/zip";
            case "mp3": return "audio/mpeg";
            case "mp4": return "video/mp4";
            default: return mime;
        }
    }

    public static String normalizeMime(String raw) {
        if (raw == null) return "application/octet-stream";
        String value = raw.trim();
        int parameter = value.indexOf(';');
        if (parameter >= 0) value = value.substring(0, parameter).trim();
        value = value.toLowerCase(Locale.ROOT);
        return value.matches("[a-z0-9!#$&^_.+-]+/[a-z0-9!#$&^_.+-]+")
                ? value : "application/octet-stream";
    }

    public static boolean isPdf(String filename, String mime) {
        return "application/pdf".equals(mimeFor(filename, mime));
    }

    /** Safe display/storage filename keeping the extension. */
    public static String sanitizeFilename(String name, String fallbackTitle) {
        String cleaned = name == null ? "" : name;
        int slash = Math.max(cleaned.lastIndexOf('/'), cleaned.lastIndexOf('\\'));
        if (slash >= 0) cleaned = cleaned.substring(slash + 1);
        StringBuilder safe = new StringBuilder(cleaned.length());
        for (int i = 0; i < cleaned.length(); i++) {
            char c = cleaned.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '.' || c == '-'
                    || c == '_' || c == ' ' || c == '(' || c == ')') {
                safe.append(c);
            } else if (!Character.isISOControl(c)) {
                safe.append('_');
            }
        }
        cleaned = safe.toString().trim();
        while (cleaned.startsWith(".")) cleaned = cleaned.substring(1).trim();
        while (cleaned.endsWith(".")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1).trim();
        }
        if (cleaned.isEmpty()) {
            cleaned = fallbackTitle == null || fallbackTitle.trim().isEmpty()
                    ? "Mukuyu-document" : sanitizeFilename(fallbackTitle, null);
        }
        if (cleaned.length() > 150) {
            String ext = extensionOf(cleaned);
            cleaned = ext == null ? cleaned.substring(0, 150).trim()
                    : cleaned.substring(0, 150 - ext.length() - 1).trim()
                            + "." + ext;
        }
        return cleaned;
    }

    public static String sha256Hex(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder out = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                out.append(Character.forDigit((b >> 4) & 0xf, 16));
                out.append(Character.forDigit(b & 0xf, 16));
            }
            return out.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
    }
}
