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
}
