package com.mukuyujuniorschool.portal.shell;

import android.content.Context;

/**
 * Everything an external tab module (learners/reports) may use: the
 * enrolled account scope, the shared selection, the async data
 * gateway, and navigation back into the shell. No credentials, tokens
 * or PIN material ever pass through here.
 */
public final class ShellModuleContext {
    public interface Navigator {
        /** Select a tab route key or an internal {@link ShellRoutes} route. */
        void selectRoute(String routeKey);
        /** Transient honest message (also announced for accessibility). */
        void showMessage(String message);
        /** Open the existing WebView portal (online fallback). */
        void openPortal(String routeKey);
    }

    public final Context context;
    /** Enrolled account id, or null when offline mode is not set up. */
    public final String accountId;
    public final String schoolId;
    public final String role;
    public final boolean online;
    /** True under native_readonly_offline routing while offline. */
    public final boolean readOnly;
    public final ShellSelection selection;
    /** Null when no enrolled account; modules must say so honestly. */
    public final ShellDataGateway gateway;
    public final Navigator navigator;
    public final boolean compactDensity;
    public final float tableZoom;

    public ShellModuleContext(Context context, String accountId, String schoolId,
                              String role, boolean online, boolean readOnly,
                              ShellSelection selection, ShellDataGateway gateway,
                              Navigator navigator, boolean compactDensity,
                              float tableZoom) {
        this.context = context;
        this.accountId = accountId;
        this.schoolId = schoolId == null ? "" : schoolId;
        this.role = role;
        this.online = online;
        this.readOnly = readOnly;
        this.selection = selection == null ? new ShellSelection() : selection;
        this.gateway = gateway;
        this.navigator = navigator;
        this.compactDensity = compactDensity;
        this.tableZoom = tableZoom;
    }

    public boolean enrolled() {
        return accountId != null && !accountId.isEmpty() && gateway != null;
    }
}
