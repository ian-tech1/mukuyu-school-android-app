package com.mukuyujuniorschool.portal.shell;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ShellRoutingTest {
    @Test
    public void webViewTabOfflineStatesInternetRequiredHonestly() {
        TabRouter router = TabRouter.defaults();
        assertEquals(TabRouter.Resolution.WEBVIEW_ONLINE, router.resolve("learners", true));
        assertEquals(TabRouter.Resolution.INTERNET_REQUIRED,
                router.resolve("learners", false));
    }

    @Test
    public void serverFlagsRoutePerTabAndCorruptCacheFallsBack() {
        TabRouter router = TabRouter.fromJson(
                "{\"learners\":\"native\",\"marks\":\"native_readonly_offline\","
                        + "\"mail\":\"hidden\",\"bogus\":\"native\"}");
        assertEquals(TabRouter.Resolution.NATIVE, router.resolve("learners", false));
        assertEquals(TabRouter.Resolution.NATIVE_READONLY, router.resolve("marks", false));
        assertEquals(TabRouter.Resolution.NATIVE, router.resolve("marks", true));
        assertEquals(TabRouter.Resolution.HIDDEN, router.resolve("mail", true));
        TabRouter corrupt = TabRouter.fromJson("not json");
        assertEquals(TabRouter.Resolution.INTERNET_REQUIRED,
                corrupt.resolve("learners", false));
    }

    @Test
    public void tabsAreRoleFilteredWithExistingTerminology() {
        assertTrue(ShellTabs.byRouteKey("marks").visibleFor("teacher"));
        assertFalse(ShellTabs.byRouteKey("marks").visibleFor("parent"));
        assertTrue(ShellTabs.byRouteKey("results").visibleFor("parent"));
        assertFalse(ShellTabs.byRouteKey("results").visibleFor("teacher"));
        assertEquals("Enter marks", ShellTabs.byRouteKey("marks").title);
        assertEquals(16, ShellTabs.ALL.size());
    }

    @Test
    public void brandContrastMeetsWcagForTextPairs() {
        assertTrue(BrandTokens.contrastRatio(BrandTokens.INK, BrandTokens.CARD) >= 4.5);
        assertTrue(BrandTokens.contrastRatio(BrandTokens.ON_NAVY, BrandTokens.NAVY) >= 4.5);
        assertTrue(BrandTokens.contrastRatio(BrandTokens.BRASS_SOFT, BrandTokens.NAVY) >= 4.5);
        assertTrue(BrandTokens.contrastRatio(BrandTokens.BAD, BrandTokens.CARD) >= 4.5);
    }

    @Test
    public void syncStatusTextIsHonestAndNotColourOnly() {
        assertEquals("✓ Synced",
                SyncStatusFormatter.headline(SyncStatusFormatter.State.SYNCED, 0, 0, 0));
        assertTrue(SyncStatusFormatter.headline(
                SyncStatusFormatter.State.PENDING, 3, 0, 0).contains("3 changes"));
        assertTrue(SyncStatusFormatter.lastSyncLine(null).contains("never"));
        // 2026-12-18T04:36:00Z is 07:36 EAT.
        assertEquals("Last synced 18 Dec 2026, 07:36 EAT",
                SyncStatusFormatter.lastSyncLine(1797568560000L));
    }
}
