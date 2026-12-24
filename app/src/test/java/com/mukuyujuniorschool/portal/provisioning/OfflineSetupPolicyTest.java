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
    public void testAccountsOnlyBannerWarnsBeforeSignIn() {
        NativeSyncClient.Capabilities caps = capabilities(true, true);
        caps.enrolmentTestAccountsOnly = true;
        String banner = OfflineSetupPolicy.signInBanner(caps);
        assertTrue(banner.contains("Test accounts only"));
        assertTrue(banner.contains("only designated test accounts can enrol"));
        assertTrue(banner.contains("untick 'Test accounts only'"));
        assertTrue(banner.contains("Settings"));
        assertTrue(banner.contains("Offline sync"));
        // Not a credential error.
        assertFalse(banner.contains("password is not correct"));
    }

    @Test
    public void normalBannerHasNoTestOnlyWarning() {
        String banner = OfflineSetupPolicy.signInBanner(capabilities(true, true));
        assertFalse(banner.contains("Test accounts only"));
        assertTrue(banner.contains("opened offline enrolment"));
        assertFalse(OfflineSetupPolicy.signInBanner(null)
                .contains("Test accounts only"));
    }

    @Test
    public void invalidCredentialsMessageHintsPortalPassword() {
        String message = OfflineSetupPolicy.failureMessageForCode(
                "INVALID_CREDENTIALS", "Email or password is not correct.", 0);
        assertTrue(message.contains("same email and password as the portal"));
        assertTrue(message.contains("caps lock"));
        assertTrue(message.contains("autocorrect"));
        assertTrue(message.contains("password was changed"));
        assertTrue(message.contains("new password"));
    }

    @Test
    public void testAccountsOnlyRefusalIsNotAWrongPassword() {
        String message = OfflineSetupPolicy.failureMessageForCode(
                "ENROLMENT_TEST_ACCOUNTS_ONLY",
                "Email or password is not correct.", 0);
        assertTrue(message.contains("test accounts only"));
        assertTrue(message.contains("only designated test accounts"));
        assertTrue(message.contains("not a wrong password"));
        assertTrue(message.contains("untick 'Test accounts only'"));
        assertTrue(message.contains("Settings"));
    }

    @Test
    public void eachFailureCodeHasDistinctHonestMessage() {
        assertTrue(OfflineSetupPolicy.failureMessageForCode(
                "ENROLMENT_CLOSED_FOR_ROLE", null, 0).contains("for your role"));
        assertTrue(OfflineSetupPolicy.failureMessageForCode(
                "PASSWORD_CHANGE_REQUIRED", null, 0)
                .contains("password must be changed"));
        assertTrue(OfflineSetupPolicy.failureMessageForCode(
                "SYNC_DISABLED", null, 0).contains("not enabled"));
        assertTrue(OfflineSetupPolicy.failureMessageForCode(
                "UPGRADE_REQUIRED", null, 0).contains("too old"));
        assertTrue(OfflineSetupPolicy.failureMessageForCode(
                "NETWORK", null, 0).contains("VPN"));
        String[] codes = {"INVALID_CREDENTIALS",
                "ENROLMENT_TEST_ACCOUNTS_ONLY", "ENROLMENT_CLOSED_FOR_ROLE",
                "RATE_LIMITED", "PASSWORD_CHANGE_REQUIRED", "SYNC_DISABLED",
                "UPGRADE_REQUIRED", "NETWORK"};
        java.util.Set<String> messages = new java.util.HashSet<String>();
        for (String code : codes) {
            assertTrue(code, OfflineSetupPolicy.hasDistinctFailureMessage(code));
            messages.add(OfflineSetupPolicy.failureMessageForCode(code, null, 90));
        }
        assertEquals(codes.length, messages.size());
        assertFalse(OfflineSetupPolicy.hasDistinctFailureMessage("INTERNAL"));
        assertFalse(OfflineSetupPolicy.hasDistinctFailureMessage(null));
    }

    @Test
    public void rateLimitedMessageNamesWait() {
        assertTrue(OfflineSetupPolicy.failureMessageForCode(
                "RATE_LIMITED", null, 45).contains("45 seconds"));
        assertTrue(OfflineSetupPolicy.failureMessageForCode(
                "RATE_LIMITED", null, 90).contains("about 2 minutes"));
        assertTrue(OfflineSetupPolicy.failureMessageForCode(
                "RATE_LIMITED", null, 0).contains("a few minutes"));
        assertTrue(OfflineSetupPolicy.failureMessageForCode(
                "RATE_LIMITED", null, 60).contains("about 1 minute"));
    }

    @Test
    public void unknownCodeFallsBackToServerMessage() {
        assertEquals("Server said no.", OfflineSetupPolicy
                .failureMessageForCode("SOMETHING_ELSE", "Server said no.", 0));
        assertTrue(OfflineSetupPolicy.failureMessageForCode(null, null, 0)
                .contains("did not finish"));
    }

    @Test
    public void returnRouteRoundTripsOnlyPlainShellRouteKeys() {
        // A results deep link gated by PIN unlock must reopen on
        // Report cards, not Overview.
        assertEquals("reports",
                OfflineSetupActivity.sanitizedReturnRoute("reports"));
        assertEquals("analysis",
                OfflineSetupActivity.sanitizedReturnRoute(" analysis "));
        assertEquals("home",
                OfflineSetupActivity.sanitizedReturnRoute(null));
        assertEquals("home",
                OfflineSetupActivity.sanitizedReturnRoute(""));
        assertEquals("home", OfflineSetupActivity
                .sanitizedReturnRoute("https://example.invalid/x"));
        assertEquals("home", OfflineSetupActivity
                .sanitizedReturnRoute("../reports"));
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
