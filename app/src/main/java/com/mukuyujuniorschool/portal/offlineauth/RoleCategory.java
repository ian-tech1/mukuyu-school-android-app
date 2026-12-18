package com.mukuyujuniorschool.portal.offlineauth;

import java.util.Locale;

/**
 * Offline authorisation window category. Staff may unlock offline for
 * 30 days from last server contact; parents/students for 14 days
 * (Phase 1 design section 5; server-configurable in a later tranche).
 */
public enum RoleCategory {
    STAFF(30L),
    PARENT_STUDENT(14L);

    private static final long DAY_MILLIS = 24L * 60L * 60L * 1000L;

    private final long windowDays;

    RoleCategory(long windowDays) {
        this.windowDays = windowDays;
    }

    public long windowMillis() {
        return windowDays * DAY_MILLIS;
    }

    /**
     * Maps an existing portal role name onto a window category. Unknown or
     * missing roles deliberately fall into the shorter parent/student window
     * (fail closed: a shorter offline window, never a longer one). The
     * authoritative mapping should come from the server offline grant when
     * provisioning is wired up; this is only a local default.
     */
    public static RoleCategory fromRoleName(String roleName) {
        if (roleName == null) return PARENT_STUDENT;
        String role = roleName.trim().toLowerCase(Locale.ROOT);
        if (role.contains("parent") || role.contains("student") || role.contains("guardian")
                || role.contains("learner")) {
            return PARENT_STUDENT;
        }
        if (role.contains("admin") || role.contains("teacher") || role.contains("staff")
                || role.contains("deputy") || role.contains("head") || role.contains("bursar")
                || role.contains("secretary") || role.contains("librarian")) {
            return STAFF;
        }
        return PARENT_STUDENT;
    }
}
