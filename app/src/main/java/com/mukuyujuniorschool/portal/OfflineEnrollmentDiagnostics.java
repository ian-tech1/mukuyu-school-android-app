package com.mukuyujuniorschool.portal;

import java.security.GeneralSecurityException;

/** Converts internal enrollment failure categories into credential-safe UI guidance. */
final class OfflineEnrollmentDiagnostics {
    static final String GENERIC_SAVE_FAILURE = "The phone could not save its encrypted offline authorization.";

    private OfflineEnrollmentDiagnostics() { }

    static String forRejection(String reason) {
        if ("untrusted page".equals(reason)) {
            return "Open the official school portal inside the Mukuyu app, then try again.";
        }
        if ("stale page nonce".equals(reason)) {
            return "The secure portal link expired. Reload the portal in the app and try again.";
        }
        if ("missing account identifier".equals(reason)) {
            return "Your signed-in account was not available. Sign in again, reload the portal, and retry.";
        }
        if ("invalid token format".equals(reason)) {
            return "The server returned an invalid offline authorization. Check your connection and retry.";
        }
        if ("encrypted store unavailable".equals(reason)) {
            return "Encrypted offline storage is not ready. Restart the app and try again.";
        }
        return "Offline authorization could not be saved. Reload the portal in the app and retry.";
    }

    static String forException(Exception exception) {
        // Inspect the full cause chain so wrapped Keystore failures still get a clear toast.
        Throwable current = exception;
        while (current != null) {
            String msg = current.getMessage() == null ? "" : current.getMessage().toLowerCase(java.util.Locale.ROOT);
            String type = current.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
            if (type.contains("invalidkey") || type.contains("invalidalgorithm")
                || type.contains("illegalblocksize") || type.contains("badpadding")
                || type.contains("cipher") || msg.contains("invalid key")
                || msg.contains("no such algorithm")) {
                return "Android rejected the secure encryption key on this phone. Unlock the phone, restart it, then reopen the app and sign in again; existing local records were preserved.";
            }
            if (msg.contains("local cache was cleared")) {
                return "Offline data was cleared on this phone. Reload the school portal and sign in again before saving offline records.";
            }
            if (msg.contains("offline edits are pending") || msg.contains("paired edits are pending")) {
                return "Offline changes for a different account are still pending. Sign in to that account and sync them before switching users.";
            }
            if (msg.contains("key generation failed") || msg.contains("generation returned no key")) {
                return "Android could not initialize its secure storage key. Unlock the phone, restart the app, and retry; existing local records were preserved.";
            }
            if (msg.contains("key could not be opened") || msg.contains("key is unavailable")
                || msg.contains("secure-storage key") || type.contains("keystoreexception")) {
                return "Android could not open its secure storage key. Unlock the phone, force-stop the app, reopen it while online, and sign in again. Existing local records were preserved.";
            }
            if (msg.contains("permanently invalidated") || msg.contains("key is invalid")) {
                return "The phone's secure storage key changed or was invalidated by a device-security change. Existing local records were preserved; reconnect and sign in again to recover securely.";
            }
            if (msg.contains("user not authenticated")) {
                return "Unlock the phone, reopen the app, and sign in again so Android can use secure offline storage.";
            }
            if (msg.contains("database is locked") || msg.contains("database table is locked") || msg.contains("database busy")) {
                return "The local offline database is busy finishing another operation. Keep the app open, then retry; saved records were preserved.";
            }
            if (msg.contains("disk full") || msg.contains("no space") || msg.contains("database or disk is full")) {
                return "The phone has insufficient storage for encrypted offline authorization. Free some space and retry; saved records were preserved.";
            }
            if (msg.contains("database") || msg.contains("sqlite") || msg.contains("room")) {
                return "The local offline database could not save the authorization. Restart the app and retry; saved records and pending edits were preserved. Diagnostic: " + categoryFor(exception) + ".";
            }
            if (type.contains("sqlite") || type.contains("room") || type.contains("database")) {
                return "The local offline database could not save the authorization. Restart the app and retry; saved records and pending edits were preserved. Diagnostic: " + categoryFor(exception) + ".";
            }
            if (msg.contains("encrypted offline cache is invalid") || msg.contains("encrypted offline cache is incomplete")) {
                return "Existing encrypted offline data could not be verified. It was preserved; reconnect and sign in again without clearing the app data.";
            }
            if (msg.contains("portal workspace")) {
                return "The authorized offline data was rejected by local validation. Refresh the school portal and try the automatic save again.";
            }
            current = current.getCause();
        }
        if (exception instanceof GeneralSecurityException) {
            return "Android encrypted storage rejected the authorization. Unlock the phone, restart the app, and try again; existing local records were preserved.";
        }
        String diagnosticType = exception.getClass().getSimpleName();
        Throwable cause = exception.getCause();
        while (cause != null && cause.getClass().getSimpleName() != null) {
            diagnosticType = cause.getClass().getSimpleName();
            cause = cause.getCause();
        }
        return "Android could not write the encrypted authorization. Restart the phone, reopen the app while online, and retry; existing local records were preserved. Diagnostic: " + diagnosticType + ".";
    }

    /** Credential-safe cause category for logs/toast suffix; never includes messages or values. */
    static String categoryFor(Throwable exception) {
        Throwable current = exception;
        while (current != null) {
            String type = current.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
            String msg = current.getMessage() == null ? "" : current.getMessage().toLowerCase(java.util.Locale.ROOT);
            if (type.contains("constraint") || msg.contains("unique constraint")) return "db-constraint";
            if (type.contains("locked") || type.contains("busy") || msg.contains("database is locked")) return "db-locked";
            if (msg.contains("no such table") || msg.contains("no such column")) return "db-schema";
            if (msg.contains("disk full") || msg.contains("no space")) return "storage-full";
            if (type.contains("readonly") || msg.contains("readonly")) return "db-readonly";
            if (type.contains("corrupt") || msg.contains("malformed")) return "db-corrupt";
            if (type.contains("blobtoobig") || msg.contains("cursorwindow")) return "db-blob-too-big";
            if (type.contains("sqlite") || msg.contains("sqlite")) return "db-sqlite";
            if (type.contains("keystore") || msg.contains("keystore")) return "keystore";
            current = current.getCause();
        }
        return exception == null ? "unknown" : exception.getClass().getSimpleName();
    }

    static String messageForToast(String originalMessage, String diagnosticMessage) {
        if (GENERIC_SAVE_FAILURE.equals(originalMessage) && diagnosticMessage != null && !diagnosticMessage.isEmpty()) {
            return diagnosticMessage;
        }
        return originalMessage;
    }
}
