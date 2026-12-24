package com.mukuyujuniorschool.portal.shell;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Native shell tab registry: existing portal terminology preserved
 * (design section 6), role-filtered. Route keys match the existing
 * NativePortalTab registry so per-tab WebView fallback flags and deep
 * links keep meaning the same thing during cutover.
 */
public final class ShellTabs {
    public static final class Tab {
        public final String routeKey;
        public final String title;
        /** Roles that may see the tab; empty means all signed-in roles. */
        public final String[] roles;
        public final boolean primary;

        Tab(String routeKey, String title, boolean primary, String... roles) {
            this.routeKey = routeKey;
            this.title = title;
            this.primary = primary;
            this.roles = roles;
        }

        public boolean visibleFor(String role) {
            if (role == null || role.trim().isEmpty()) return false;
            if (roles.length == 0) return true;
            for (String allowed : roles) if (allowed.equals(role)) return true;
            return false;
        }
    }

    private static final String[] STAFF = {"super_admin", "admin", "teacher"};
    private static final String[] FAMILY = {"parent", "student"};

    public static final List<Tab> ALL = build();

    private ShellTabs() { }

    private static List<Tab> build() {
        List<Tab> tabs = new ArrayList<Tab>();
        // Portal drawer order (mukuyujs visibleViews): Overview,
        // Textbooks, Learners, Enter marks, Timetable, School
        // Services, Parents Feedback, Notifications, Newsletters,
        // Documents, Analysis, Report cards, Mark lists, Students
        // progress, Staff, Mail log, Settings. Family order differs
        // (see orderFor); My results leads for family accounts.
        tabs.add(new Tab("home", "Overview", true, STAFF));
        tabs.add(new Tab("results", "My results", true, FAMILY));
        tabs.add(new Tab("textbooks", "Textbooks", false,
                "super_admin", "admin", "teacher", "student"));
        tabs.add(new Tab("learners", "Learners", true, STAFF));
        tabs.add(new Tab("marks", "Enter marks", true, STAFF));
        tabs.add(new Tab("timetable", "Timetable", true));
        tabs.add(new Tab("services", "School Services", false));
        tabs.add(new Tab("parent-feedback", "Parents Feedback", false, STAFF));
        tabs.add(new Tab("notifications", "Notifications", false));
        tabs.add(new Tab("newsletters", "Newsletters", false));
        tabs.add(new Tab("documents", "Documents", false));
        tabs.add(new Tab("analysis", "Analysis", false, STAFF));
        tabs.add(new Tab("reports", "Report cards", false, STAFF));
        tabs.add(new Tab("marklists", "Mark lists", false, STAFF));
        tabs.add(new Tab("students-progress", "Students progress", false, STAFF));
        tabs.add(new Tab("staff", "Staff", false, "super_admin", "admin"));
        tabs.add(new Tab("mail", "Mail log", false, "super_admin"));
        tabs.add(new Tab("settings", "Settings", false));
        // Manual fallback if automatic update does not run:
        // visible to every signed-in role, opens UpdatesActivity
        // (check / download / install) instead of a shell route.
        tabs.add(new Tab("updates", "Download / update app", false));
        return Collections.unmodifiableList(tabs);
    }

    /** Portal drawer order for the role (family order differs). */
    private static String[] orderFor(String role) {
        if ("student".equals(role)) {
            return new String[]{"results", "textbooks", "documents",
                    "notifications", "newsletters", "timetable",
                    "services", "settings", "updates"};
        }
        if (!"super_admin".equals(role) && !"admin".equals(role)
                && !"teacher".equals(role) && !"parent".equals(role)
                && !"student".equals(role)) {
            return new String[]{"results", "documents",
                    "notifications", "settings", "updates"};
        }
        if ("parent".equals(role)) {
            return new String[]{"results", "documents", "notifications",
                    "newsletters", "timetable", "services", "settings",
                    "updates"};
        }
        return new String[]{"home", "textbooks", "learners", "marks",
                "timetable", "services", "documents", "parent-feedback",
                "notifications", "newsletters", "analysis", "reports",
                "marklists", "students-progress", "staff", "mail",
                "settings", "updates"};
    }

    public static List<Tab> visibleFor(String role) {
        List<Tab> visible = new ArrayList<Tab>();
        for (String routeKey : orderFor(role)) {
            Tab tab = byRouteKey(routeKey);
            if (tab != null && tab.visibleFor(role)) visible.add(tab);
        }
        return visible;
    }

    public static Tab byRouteKey(String routeKey) {
        for (Tab tab : ALL) if (tab.routeKey.equals(routeKey)) return tab;
        return null;
    }
}
