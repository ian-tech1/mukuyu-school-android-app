package com.mukuyujuniorschool.portal.structured;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class StructuredDbEncryptionGateTest {
    private StructuredDbEncryptionGate.Evidence completeEvidence() {
        StructuredDbEncryptionGate.Evidence evidence =
                new StructuredDbEncryptionGate.Evidence();
        evidence.deviceSpikePassed = true;
        evidence.migrationPreservesPendingWork = true;
        evidence.keyLossFailsClosed = true;
        evidence.backgroundSyncKeyModelProven = true;
        evidence.sizeAndPerformanceChecked = true;
        return evidence;
    }

    @Test
    public void plaintextStateNeverEnrolsRealAccounts() {
        assertFalse(StructuredDbEncryptionGate.canEnrolRealAccounts(
                StructuredDbEncryptionGate.Mode.UNDECIDED_PLAINTEXT,
                completeEvidence()));
        assertNotNull(StructuredDbEncryptionGate.blockingReason(
                StructuredDbEncryptionGate.Mode.UNDECIDED_PLAINTEXT,
                completeEvidence()));
    }

    @Test
    public void chosenModeStillNeedsAllEvidence() {
        StructuredDbEncryptionGate.Evidence evidence = completeEvidence();
        evidence.migrationPreservesPendingWork = false;
        assertFalse(StructuredDbEncryptionGate.canEnrolRealAccounts(
                StructuredDbEncryptionGate.Mode.WHOLE_DATABASE, evidence));
        assertFalse(StructuredDbEncryptionGate.canEnrolRealAccounts(
                StructuredDbEncryptionGate.Mode.FIELD_LEVEL, null));
    }

    @Test
    public void currentBuildIsWholeDatabaseWithRecordedEvidence() {
        // Pins the SQLCipher tranche decision: mode flipped only with
        // the implemented encryption and its recorded evidence. Server
        // enrolment gates still decide who may actually enrol, and the
        // Redmi 14C acceptance remains a separate device step.
        assertEquals(StructuredDbEncryptionGate.Mode.WHOLE_DATABASE,
                StructuredDbEncryptionGate.currentMode());
        assertNotNull(StructuredDbEncryptionGate.currentEvidence());
        assertTrue(StructuredDbEncryptionGate.canEnrolRealAccountsNow());
        assertNull(StructuredDbEncryptionGate.currentBlockingReason());
    }

    @Test
    public void chosenModeWithCompleteEvidenceMayEnrol() {
        assertTrue(StructuredDbEncryptionGate.canEnrolRealAccounts(
                StructuredDbEncryptionGate.Mode.WHOLE_DATABASE, completeEvidence()));
        assertTrue(StructuredDbEncryptionGate.canEnrolRealAccounts(
                StructuredDbEncryptionGate.Mode.FIELD_LEVEL, completeEvidence()));
        assertNull(StructuredDbEncryptionGate.blockingReason(
                StructuredDbEncryptionGate.Mode.WHOLE_DATABASE, completeEvidence()));
    }
}
