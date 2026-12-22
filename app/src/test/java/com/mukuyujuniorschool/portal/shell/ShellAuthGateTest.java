package com.mukuyujuniorschool.portal.shell;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.mukuyujuniorschool.portal.offlineauth.OfflineAuthManager.SessionStatus;
import org.junit.Test;

/** READY/account/flag state never substitutes for a live session. */
public final class ShellAuthGateTest {

    @Test
    public void onlyValidSessionOpensShell() {
        assertTrue(NativeShellActivity.sessionAllowsShell(SessionStatus.VALID));
        assertFalse(NativeShellActivity.sessionAllowsShell(SessionStatus.NONE));
        assertFalse(NativeShellActivity.sessionAllowsShell(SessionStatus.EXPIRED));
        assertFalse(NativeShellActivity.sessionAllowsShell(
                SessionStatus.AUTHORISATION_EXPIRED));
        assertFalse(NativeShellActivity.sessionAllowsShell(
                SessionStatus.ACCOUNT_MISMATCH));
        assertFalse(NativeShellActivity.sessionAllowsShell(
                SessionStatus.SCOPE_MISMATCH));
        assertFalse(NativeShellActivity.sessionAllowsShell(SessionStatus.CORRUPT));
        assertFalse(NativeShellActivity.sessionAllowsShell(null));
    }

    @Test
    public void resumeRecheckGatesExpiredOrSignedOutSession() {
        // Still live while backgrounded: resume normally.
        assertFalse(NativeShellActivity.resumeRequiresSessionGate(
                true, false, SessionStatus.VALID));
        // Expired / signed out / lapsed / mismatched / corrupt
        // while backgrounded: back through PIN setup, no resume
        // onto rendered cached data.
        assertTrue(NativeShellActivity.resumeRequiresSessionGate(
                true, false, SessionStatus.EXPIRED));
        assertTrue(NativeShellActivity.resumeRequiresSessionGate(
                true, false, SessionStatus.NONE));
        assertTrue(NativeShellActivity.resumeRequiresSessionGate(
                true, false, SessionStatus.AUTHORISATION_EXPIRED));
        assertTrue(NativeShellActivity.resumeRequiresSessionGate(
                true, false, SessionStatus.ACCOUNT_MISMATCH));
        assertTrue(NativeShellActivity.resumeRequiresSessionGate(
                true, false, SessionStatus.SCOPE_MISMATCH));
        assertTrue(NativeShellActivity.resumeRequiresSessionGate(
                true, false, SessionStatus.CORRUPT));
        assertTrue(NativeShellActivity.resumeRequiresSessionGate(
                true, false, null));
    }

    @Test
    public void resumeRecheckKeepsNoAccountAndTestGatewayBehaviour() {
        // No account-bound gateway: no cached data surface to gate
        // (same as onCreate). Instrumentation gateway likewise.
        assertFalse(NativeShellActivity.resumeRequiresSessionGate(
                false, false, SessionStatus.NONE));
        assertFalse(NativeShellActivity.resumeRequiresSessionGate(
                true, true, SessionStatus.EXPIRED));
    }
}
