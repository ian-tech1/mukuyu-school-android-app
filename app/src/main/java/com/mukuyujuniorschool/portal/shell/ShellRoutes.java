package com.mukuyujuniorschool.portal.shell;

/**
 * Route keys for the native shell. Tab route keys are owned by
 * {@link ShellTabs} (existing portal terminology); this class adds the
 * internal (non-tab) routes the shell wiring needs and names the
 * external module entry points owned by other tranches.
 *
 * <p>External module contract (learners / reports tranches): a public
 * class with a public no-argument constructor implementing
 * {@link ShellTabModule}, at exactly the class names below. The shell
 * loads them reflectively so this tranche compiles and behaves
 * honestly (portal fallback / internet-required) before those modules
 * land, and picks them up with no shell change once they do. See
 * docs/shell-wiring.md.
 */
public final class ShellRoutes {
    /** Sync centre: pending/failed/blocked counts + conflict inbox. */
    public static final String SYNC_CENTRE = "sync-centre";
    /** Alias route that opens the sync centre scrolled to conflicts. */
    public static final String CONFLICTS = "conflicts";
    /** First-sync / OFFLINE MODE READY surface. */
    public static final String FIRST_SYNC = "first-sync";
    /** Native attendance register (also reached from School Services). */
    public static final String ATTENDANCE = "attendance";
    /** Portal-style full menu (More) page. */
    public static final String MORE = "more";
    /** Registry v2 native screens reached from School Services. */
    public static final String HOMEWORK = "homework";
    public static final String EVENTS = "events";
    public static final String TEXTBOOKS = "textbooks";
    public static final String MEETINGS = "meetings";
    public static final String DOCUMENTS = "documents";

    public static final String LEARNERS_MODULE_CLASS =
            "com.mukuyujuniorschool.portal.learners.LearnersModule";
    public static final String REPORTS_MODULE_CLASS =
            "com.mukuyujuniorschool.portal.reports.ReportsModule";

    private ShellRoutes() { }

    public static boolean isInternalRoute(String routeKey) {
        return SYNC_CENTRE.equals(routeKey) || CONFLICTS.equals(routeKey)
                || FIRST_SYNC.equals(routeKey) || ATTENDANCE.equals(routeKey)
                || MORE.equals(routeKey) || HOMEWORK.equals(routeKey)
                || EVENTS.equals(routeKey) || TEXTBOOKS.equals(routeKey)
                || MEETINGS.equals(routeKey) || DOCUMENTS.equals(routeKey);
    }

    public static String titleFor(String routeKey) {
        if (SYNC_CENTRE.equals(routeKey)) return "Sync and conflicts";
        if (CONFLICTS.equals(routeKey)) return "Conflicts";
        if (FIRST_SYNC.equals(routeKey)) return "Offline setup";
        if (ATTENDANCE.equals(routeKey)) return "Attendance";
        if (MORE.equals(routeKey)) return "More";
        if (HOMEWORK.equals(routeKey)) return "Homework";
        if (EVENTS.equals(routeKey)) return "School events";
        if (TEXTBOOKS.equals(routeKey)) return "Textbooks";
        if (MEETINGS.equals(routeKey)) return "Meeting requests";
        if (DOCUMENTS.equals(routeKey)) return "Documents";
        ShellTabs.Tab tab = ShellTabs.byRouteKey(routeKey);
        return tab == null ? "Mukuyu Junior School" : tab.title;
    }

    /** External module class expected for a tab route, or null. */
    public static String externalModuleClassFor(String routeKey) {
        if ("learners".equals(routeKey)) return LEARNERS_MODULE_CLASS;
        if ("reports".equals(routeKey)) return REPORTS_MODULE_CLASS;
        return null;
    }
}
