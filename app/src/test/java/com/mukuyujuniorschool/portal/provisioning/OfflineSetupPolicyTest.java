package com.mukuyujuniorschool.portal.provisioning;

import com.mukuyujuniorschool.portal.sync.NativeSyncClient;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Offline-setup gating: server capabilities and the encryption gate
 * must both allow enrolment; flags enable only after verified READY.
 * Fake capability values only; no credentials anywhere in this test.
 */
public final class OfflineSetupPolicyTest {
    private NativeSyncClient.Capabilities capabilities(boolean nativeAuth,
                                                       Boolean teacherOpen) {
        NativeSyncClient.Capabilities capabilities = new NativeSyncClient.Capabilities();
        capabilities.featureNativeAuth = nativeAuth;
        if (teacherOpen != null) capabilities.enrolment.put("teacher", teacherOpen);
        return capabilities;
    }

    @Test
    public void serverGateClosedWhenNativeAuthOff() {
        assertEquals(OfflineSetupPolicy.Decision.SERVER_GATE_CLOSED,
                OfflineSetupPolicy.decide(capabilities(false, true), true));
    }

    @Test
    public void serverGateClosedWhenNoRoleOpen() {
        assertEquals(OfflineSetupPolicy.Decision.SERVER_GATE_CLOSED,
                OfflineSetupPolicy.decide(capabilities(true, false), true));
        assertEquals(OfflineSetupPolicy.Decision.SERVER_GATE_CLOSED,
                OfflineSetupPolicy.decide(capabilities(true, null), true));
        assertEquals(OfflineSetupPolicy.Decision.SERVER_GATE_CLOSED,
                OfflineSetupPolicy.decide(null, true));
    }

    @Test
    public void encryptionGateBlocksEvenWhenServerOpen() {
        assertEquals(OfflineSetupPolicy.Decision.ENCRYPTION_GATE_BLOCKED,
                OfflineSetupPolicy.decide(capabilities(true, true), false));
    }

    @Test
    public void readyToEnrolOnlyWhenBothGatesAllow() {
        assertEquals(OfflineSetupPolicy.Decision.READY_TO_ENROL,
                OfflineSetupPolicy.decide(capabilities(true, true), true));
    }

    @Test
    public void flagsEnableOnlyAfterVerifiedReady() {
        assertFalse(OfflineSetupPolicy.enableFlagsAfterEnrolment(false));
        assertTrue(OfflineSetupPolicy.enableFlagsAfterEnrolment(true));
    }

    @Test
    public void closedGateStatusIsPlainAndNamesWhatIsNeeded() {
        String title = OfflineSetupPolicy.titleFor(
                OfflineSetupPolicy.Decision.SERVER_GATE_CLOSED);
        String message = OfflineSetupPolicy.messageFor(
                OfflineSetupPolicy.Decision.SERVER_GATE_CLOSED, null);
        assertTrue(title.contains("not enabled by school admin yet"));
        assertTrue(message.contains("not enabled by school admin yet"));
        assertTrue(message.contains("school admin"));
        assertFalse(message.contains("READY"));
    }

    @Test
    public void encryptionBlockedStatusSurfacesReasonHonestly() {
        String message = OfflineSetupPolicy.messageFor(
                OfflineSetupPolicy.Decision.ENCRYPTION_GATE_BLOCKED,
                "Structured database encryption is undecided.");
        assertTrue(message.contains("cannot enrol real accounts yet"));
        assertTrue(message.contains("encryption is undecided"));
        assertTrue(message.contains("No records have been downloaded"));
    }
}
