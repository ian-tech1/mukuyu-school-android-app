package com.mukuyujuniorschool.portal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Native registry for every portal view; visibility is evaluated from the validated workspace. */
public enum NativePortalTab {
    OVERVIEW("home", "Overview"),
    LEARNERS("learners", "Learners"),
    ENTER_MARKS("marks", "Enter marks"),
    ANALYSIS("analysis", "Analysis"),
    REPORT_CARDS("reports", "Report cards"),
    MARK_LISTS("marklists", "Mark lists"),
    STUDENTS_PROGRESS("students-progress", "Students progress"),
    STAFF("staff", "Staff"),
    MAIL_LOG("mail", "Mail log"),
    NOTIFICATIONS("notifications", "Notifications"),
    NEWSLETTERS("newsletters", "Newsletters"),
    TIMETABLE("timetable", "Timetable"),
    SCHOOL_SERVICES("services", "School Services"),
    PARENTS_FEEDBACK("parent-feedback", "Parents Feedback"),
    SETTINGS("settings", "Settings"),
    UPDATES("updates", "Download / update app"),
    MY_RESULTS("results", "My results");

    private final String routeKey;
    private final String title;

    NativePortalTab(String routeKey, String title) {
        this.routeKey = routeKey;
        this.title = title;
    }

    public String routeKey() { return routeKey; }
    public String title() { return title; }

    public boolean visibleFor(NativeWorkspaceDto workspace) {
        if (workspace == null || !workspace.active) return false;
        String role = workspace.role;
        if ("student".equals(role) || "parent".equals(role)) {
            return (this == MY_RESULTS && workspace.canViewFamilyResults()) || this == NOTIFICATIONS || this == NEWSLETTERS
                || this == TIMETABLE || this == SCHOOL_SERVICES || this == SETTINGS || this == UPDATES;
        }
        if (this == OVERVIEW || this == LEARNERS || this == ENTER_MARKS || this == TIMETABLE
            || this == SCHOOL_SERVICES || this == PARENTS_FEEDBACK || this == NOTIFICATIONS
            || this == NEWSLETTERS || this == SETTINGS || this == UPDATES) return true;
        if (this == ANALYSIS) return workspace.canView("analysis");
        if (this == REPORT_CARDS) return workspace.canView("reports");
        if (this == MARK_LISTS) return workspace.canView("marklists");
        if (this == STUDENTS_PROGRESS) return "teacher".equals(role) || "admin".equals(role) || "super_admin".equals(role);
        if (this == STAFF) return "super_admin".equals(role)
            || (workspace.isDeputy && (workspace.delegatedResponsibilities.isEmpty()
                || workspace.delegatedResponsibilities.contains("staff")))
            || ("admin".equals(role) && workspace.privStaff);
        if (this == MAIL_LOG) return "super_admin".equals(role) || workspace.isDeputy;
        return false;
    }

    public static List<NativePortalTab> visibleTabs(NativeWorkspaceDto workspace) {
        List<NativePortalTab> result = new ArrayList<>();
        for (NativePortalTab tab : values()) if (tab.visibleFor(workspace)) result.add(tab);
        return Collections.unmodifiableList(result);
    }
}
