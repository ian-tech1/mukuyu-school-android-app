package com.mukuyujuniorschool.portal;

import org.junit.Test;
import java.security.GeneralSecurityException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class OfflineEnrollmentDiagnosticsTest {
    @Test
    public void staleNonceGetsActionableMessageAndGenericToastIsReplaced() {
        String diagnostic = OfflineEnrollmentDiagnostics.forRejection("stale page nonce");
        assertTrue(diagnostic.contains("Reload the portal"));
        assertEquals(diagnostic, OfflineEnrollmentDiagnostics.messageForToast(
            OfflineEnrollmentDiagnostics.GENERIC_SAVE_FAILURE, diagnostic));
    }

    @Test
    public void accountSwitchWithPendingEditsExplainsHowToRecover() {
        String diagnostic = OfflineEnrollmentDiagnostics.forException(new GeneralSecurityException(
            "The signed-in account changed while offline edits are pending."));
        assertTrue(diagnostic.contains("different account"));
        assertTrue(diagnostic.contains("sync them"));
    }

    @Test
    public void postClearHandoffExplainsThatThePortalMustBeReloaded() {
        String diagnostic = OfflineEnrollmentDiagnostics.forException(new GeneralSecurityException(
            "The local cache was cleared before this Workspace handoff could be saved."));
        assertTrue(diagnostic.contains("Offline data was cleared"));
        assertTrue(diagnostic.contains("Reload the school portal"));
        assertTrue(diagnostic.contains("sign in again"));
    }

    @Test
    public void invalidatedKeyExplainsSecureRecoveryWithoutErasingLocalRecords() {
        String diagnostic = OfflineEnrollmentDiagnostics.forException(new GeneralSecurityException(
            "AndroidKeyStore key is permanently invalidated."));
        assertTrue(diagnostic.contains("invalidated"));
        assertTrue(diagnostic.contains("Existing local records were preserved"));
        assertTrue(diagnostic.contains("sign in again"));
    }

    @Test
    public void lockedRoomDatabaseExplainsRetryWithoutShowingInternalError() {
        String diagnostic = OfflineEnrollmentDiagnostics.forException(new IllegalStateException(
            "SQLiteException: database is locked"));
        assertTrue(diagnostic.contains("local offline database"));
        assertTrue(diagnostic.contains("saved records were preserved"));
        assertFalse(diagnostic.contains("SQLiteException"));
    }

    @Test
    public void databaseFailureGuidanceDoesNotIncludeCredentialDetails() {
        String token = "SECRET-TOKEN-VALUE";
        String diagnostic = OfflineEnrollmentDiagnostics.forException(new IllegalStateException(
            "Room database failure while saving " + token));
        assertTrue(diagnostic.contains("local offline database"));
        assertFalse(diagnostic.contains(token));
    }

    @Test
    public void databaseCauseCategoryIsSafeAndSpecific() {
        assertEquals("db-constraint", OfflineEnrollmentDiagnostics.categoryFor(
            new IllegalStateException("SQLiteConstraintException: UNIQUE constraint failed: offline_state.id")));
        assertEquals("db-schema", OfflineEnrollmentDiagnostics.categoryFor(
            new IllegalStateException("no such table: local_first_operations")));
        String diagnostic = OfflineEnrollmentDiagnostics.forException(new IllegalStateException(
            "SQLiteConstraintException: UNIQUE constraint failed"));
        assertTrue(diagnostic.contains("Diagnostic: db-constraint"));
    }

    @Test
    public void enrollmentTokenValidationIsStrictAndSharedWithStorageBoundary() {
        assertTrue(OfflineCacheStore.isValidOfflineSyncToken(
            "token-abcdefghijklmnopqrstuvwxyz-1234567890-ABCD"));
        assertFalse(OfflineCacheStore.isValidOfflineSyncToken(null));
        assertFalse(OfflineCacheStore.isValidOfflineSyncToken("too-short"));
        assertFalse(OfflineCacheStore.isValidOfflineSyncToken(
            "token-with-invalid space-abcdefghijklmnopqrstuvwxyz-123"));
        assertFalse(OfflineCacheStore.isValidOfflineSyncToken(
            "token-abcdefghijklmnopqrstuvwxyz-1234567890-abcdefghijklmnopqrstuvwxyz-1234567890-abcdefghijklmnopqrstuvwxyz-1234567890"));
    }

    @Test
    public void offlineSupportKeepsReadingAndEditingLocalButGatesSendingAndSync() {
        assertTrue(OfflineSupport.canRunOffline(OfflineSupport.Feature.VIEW_MAIL));
        assertTrue(OfflineSupport.canRunOffline(OfflineSupport.Feature.EDIT_MARKS));
        assertFalse(OfflineSupport.canRunOffline(OfflineSupport.Feature.SEND_MAIL));
        assertFalse(OfflineSupport.canRunOffline(OfflineSupport.Feature.SYNC));
        assertTrue(OfflineSupport.offlineMessage(OfflineSupport.Feature.SEND_MAIL).contains("internet connection"));
        assertTrue(OfflineSupport.offlineMessage(OfflineSupport.Feature.SYNC).contains("saved"));
    }

    @Test
    public void unrelatedToastIsNotReplacedByEnrollmentDetails() {
        String original = "A document could not be downloaded.";
        assertEquals(original, OfflineEnrollmentDiagnostics.messageForToast(original, "private diagnostic"));
    }

    @Test
    public void messagesNeverIncludeTokenOrAccountValues() {
        String token = "SECRET-TOKEN-VALUE";
        String account = "private-user-id";
        String diagnostic = OfflineEnrollmentDiagnostics.forRejection("invalid token format: " + token + account);
        assertFalse(diagnostic.contains(token));
        assertFalse(diagnostic.contains(account));
        assertTrue(diagnostic.contains("Reload the portal"));
    }
}
