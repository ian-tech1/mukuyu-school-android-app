package com.mukuyujuniorschool.portal.shell;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ShellRoutingTest {
    @Test
    public void implementedTabsRouteNativeByDefaultOffline() {
        // Nothing ever wrote server tab-route flags; the old
        // all-WebView default made marks/reports demand internet
        // inside the offline shell after READY (2026-12-20).
        TabRouter router = TabRouter.defaults();
        for (String route : new String[]{"home", "learners", "marks",
                "reports", "services", "settings", "timetable",
                "analysis", "results", "marklists", "students-progress",
                "staff", "notifications", "newsletters", "textbooks",
                "documents", "mail"}) {
            assertEquals(route, TabRouter.Resolution.NATIVE,
                    router.resolve(route, false));
            assertEquals(route, TabRouter.Resolution.NATIVE,
                    router.resolve(route, true));
        }
        // Mail log has a native honest online-only screen
        // (ParityScreens.mailLog); routing it WebView showed a
        // generic blank "needs internet" page offline instead.
        assertEquals(TabRouter.Resolution.NATIVE,
                router.resolve("mail", true));
        assertEquals(TabRouter.Resolution.NATIVE,
                router.resolve("mail", false));
        // Registry v2: parent feedback is native offline now.
        assertEquals(TabRouter.Resolution.NATIVE,
                router.resolve("parent-feedback", false));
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
        assertEquals(TabRouter.Resolution.NATIVE,
                corrupt.resolve("learners", false));
        assertEquals(TabRouter.Resolution.NATIVE,
                corrupt.resolve("mail", false));
        assertEquals(TabRouter.Resolution.NATIVE,
                corrupt.resolve("analysis", false));
    }

    @Test
    public void tabsAreRoleFilteredWithExistingTerminology() {
        assertTrue(ShellTabs.byRouteKey("marks").visibleFor("teacher"));
        assertFalse(ShellTabs.byRouteKey("marks").visibleFor("parent"));
        assertTrue(ShellTabs.byRouteKey("results").visibleFor("parent"));
        assertFalse(ShellTabs.byRouteKey("results").visibleFor("teacher"));
        assertEquals("Enter marks", ShellTabs.byRouteKey("marks").title);
        assertEquals(19, ShellTabs.ALL.size());
        // Portal drawer order for staff (portal-spec.md section 2).
        StringBuilder order = new StringBuilder();
        for (ShellTabs.Tab tab : ShellTabs.visibleFor("super_admin")) {
            if (order.length() > 0) order.append(",");
            order.append(tab.routeKey);
        }
        assertEquals("home,textbooks,learners,marks,timetable,services,"
                + "documents,parent-feedback,notifications,newsletters,"
                + "analysis,reports,marklists,students-progress,staff,"
                + "mail,settings,updates",
                order.toString());
        // Family drawer order differs online: results first, then
        // comms, documents, timetable, services, settings.
        StringBuilder student = new StringBuilder();
        for (ShellTabs.Tab tab : ShellTabs.visibleFor("student")) {
            if (student.length() > 0) student.append(",");
            student.append(tab.routeKey);
        }
        assertEquals("results,textbooks,documents,notifications,"
                + "newsletters,timetable,services,settings,updates",
                student.toString());
        StringBuilder parent = new StringBuilder();
        for (ShellTabs.Tab tab : ShellTabs.visibleFor("parent")) {
            if (parent.length() > 0) parent.append(",");
            parent.append(tab.routeKey);
        }
        assertEquals("results,documents,notifications,newsletters,"
                + "timetable,services,settings,updates", parent.toString());
    }

    @Test
    public void unknownRoleFailsClosedWithNoTabs() {
        // Missing persisted role must never become staff: no drawer
        // tabs at all (Analysis/Report cards/Mark lists included).
        assertTrue(ShellTabs.visibleFor(null).isEmpty());
        assertTrue(ShellTabs.visibleFor("").isEmpty());
        assertFalse(ShellTabs.byRouteKey("analysis").visibleFor(null));
        assertFalse(ShellTabs.byRouteKey("reports").visibleFor(null));
        assertFalse(ShellTabs.byRouteKey("marklists").visibleFor(null));
        assertFalse(ShellTabs.byRouteKey("results").visibleFor(null));
    }

    @Test
    public void offlineColdStartCoreTabsAreNativeForStaffAndFamily() {
        // Cold start (READY + PIN) lands in this shell offline; the
        // core portal tabs must render natively with no network,
        // in portal drawer order, for staff and family alike.
        TabRouter router = TabRouter.defaults();
        for (String role : new String[]{"super_admin", "teacher"}) {
            java.util.List<String> visible = new java.util.ArrayList<String>();
            for (ShellTabs.Tab tab : ShellTabs.visibleFor(role)) {
                visible.add(tab.routeKey);
            }
            for (String core : new String[]{"home", "learners", "marks",
                    "timetable", "services", "notifications", "analysis",
                    "reports", "settings"}) {
                assertTrue(role + " sees " + core, visible.contains(core));
                assertEquals(role + " " + core, TabRouter.Resolution.NATIVE,
                        router.resolve(core, false));
            }
        }
        for (String core : new String[]{"results", "timetable",
                "services", "notifications", "settings"}) {
            assertTrue("parent sees " + core,
                    ShellTabs.byRouteKey(core).visibleFor("parent"));
            assertEquals(core, TabRouter.Resolution.NATIVE,
                    router.resolve(core, false));
        }
    }

    @Test
    public void updatesTabVisibleToEveryRoleAfterSettings() {
        // Manual download/update fallback under the dashboard
        // tabs (Ian 2026-12-23), whatever the role.
        assertEquals("Download / update app",
                ShellTabs.byRouteKey("updates").title);
        for (String role : new String[]{"super_admin", "admin",
                "teacher", "parent", "student"}) {
            java.util.List<ShellTabs.Tab> visible =
                    ShellTabs.visibleFor(role);
            assertEquals(role + " last tab is updates", "updates",
                    visible.get(visible.size() - 1).routeKey);
            assertEquals(role + " settings before updates", "settings",
                    visible.get(visible.size() - 2).routeKey);
        }
        assertFalse(ShellTabs.byRouteKey("updates").visibleFor(null));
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
