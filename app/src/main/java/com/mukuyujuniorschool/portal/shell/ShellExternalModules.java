package com.mukuyujuniorschool.portal.shell;

import android.view.View;

/**
 * Reflective loader for external tab modules (learners/reports).
 * Absent module is a normal state during staged cutover, not an
 * error: the shell shows its interim honest surface / portal fallback
 * and never a fake native screen. A module that exists but fails to
 * build is reported distinctly so it is not mistaken for "not built".
 */
public final class ShellExternalModules {
    public static final class Result {
        /** Non-null only when the module built a view. */
        public final View view;
        /** True when no module class exists in this build. */
        public final boolean absent;
        /** Human message when the module exists but failed. */
        public final String error;

        Result(View view, boolean absent, String error) {
            this.view = view;
            this.absent = absent;
            this.error = error;
        }
    }

    private ShellExternalModules() { }

    public static Result load(String routeKey, ShellModuleContext context) {
        String className = ShellRoutes.externalModuleClassFor(routeKey);
        if (className == null) return new Result(null, true, null);
        Object instance;
        try {
            Class<?> type = Class.forName(className);
            instance = type.getDeclaredConstructor().newInstance();
        } catch (ClassNotFoundException absent) {
            return new Result(null, true, null);
        } catch (Throwable failure) {
            return new Result(null, false,
                    "This section could not be opened in the app yet.");
        }
        if (!(instance instanceof ShellTabModule)) {
            return new Result(null, false,
                    "This section could not be opened in the app yet.");
        }
        try {
            View view = ((ShellTabModule) instance).createView(context);
            if (view == null) {
                return new Result(null, false,
                        "This section could not be opened in the app yet.");
            }
            return new Result(view, false, null);
        } catch (Throwable failure) {
            return new Result(null, false,
                    "This section could not be opened in the app yet.");
        }
    }
}
