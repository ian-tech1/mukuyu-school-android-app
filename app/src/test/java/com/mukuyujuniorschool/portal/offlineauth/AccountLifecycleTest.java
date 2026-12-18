package com.mukuyujuniorschool.portal.offlineauth;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class AccountLifecycleTest {

    private static AccountLifecycle.PendingWorkProvider counts(int pending, int conflicted, int blocked) {
        return () -> new AccountLifecycle.PendingCounts(pending, conflicted, blocked);
    }

    @Test
    public void logoutWithoutPendingWorkClearsSessionOnly() {
        AtomicBoolean cleared = new AtomicBoolean(false);
        AccountLifecycle.LogoutResult result = AccountLifecycle.logout(
                counts(0, 0, 0), () -> cleared.set(true), false);
        assertEquals(AccountLifecycle.LogoutStatus.LOGGED_OUT, result.status);
        assertFalse(result.warnPendingWork);
        assertTrue(cleared.get());
    }

    @Test
    public void logoutWithPendingWorkWarnsAndNeedsConfirmation() {
        AtomicBoolean cleared = new AtomicBoolean(false);
        AccountLifecycle.LogoutResult result = AccountLifecycle.logout(
                counts(3, 1, 0), () -> cleared.set(true), false);
        assertEquals(AccountLifecycle.LogoutStatus.NEEDS_CONFIRMATION_PENDING_WORK, result.status);
        assertTrue(result.warnPendingWork);
        assertEquals(4, result.counts.total());
        assertFalse("session must not be cleared before confirmation", cleared.get());
    }

    @Test
    public void confirmedLogoutPreservesPendingCounts() {
        AtomicInteger pendingRecords = new AtomicInteger(7);
        AtomicBoolean cleared = new AtomicBoolean(false);
        // The clearer models session-only clearing: it cannot touch records.
        AccountLifecycle.LogoutResult result = AccountLifecycle.logout(
                counts(pendingRecords.get(), 0, 0), () -> cleared.set(true), true);
        assertEquals(AccountLifecycle.LogoutStatus.LOGGED_OUT, result.status);
        assertTrue(result.warnPendingWork);
        assertTrue(cleared.get());
        assertEquals("pending work is preserved across logout", 7, pendingRecords.get());
        assertEquals(7, result.counts.pending);
    }

    @Test
    public void switchAllowedWhenNoWorkOutstanding() {
        AccountLifecycle.SwitchDecision decision =
                AccountLifecycle.evaluateSwitch(counts(0, 0, 0));
        assertEquals(AccountLifecycle.SwitchStatus.ALLOWED, decision.status);
        assertEquals(0, decision.options.length);
    }

    @Test
    public void switchBlockedByPendingConflictedOrBlockedWork() {
        assertBlocked(counts(1, 0, 0));
        assertBlocked(counts(0, 1, 0));
        assertBlocked(counts(0, 0, 1));
        AccountLifecycle.SwitchDecision decision =
                AccountLifecycle.evaluateSwitch(counts(2, 3, 4));
        assertEquals(9, decision.counts.total());
    }

    private static void assertBlocked(AccountLifecycle.PendingWorkProvider provider) {
        AccountLifecycle.SwitchDecision decision = AccountLifecycle.evaluateSwitch(provider);
        assertEquals(AccountLifecycle.SwitchStatus.BLOCKED_PENDING_WORK, decision.status);
        assertEquals(3, decision.options.length);
        assertEquals(AccountLifecycle.SwitchOption.SYNC_NOW, decision.options[0]);
        assertEquals(AccountLifecycle.SwitchOption.EXPORT_PENDING_WORK, decision.options[1]);
        assertEquals(AccountLifecycle.SwitchOption.CANCEL, decision.options[2]);
        // No discard option exists in the enum at all.
        for (AccountLifecycle.SwitchOption option : AccountLifecycle.SwitchOption.values()) {
            assertFalse(option.name().contains("DISCARD"));
        }
    }
}
