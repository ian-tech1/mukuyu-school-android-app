package com.mukuyujuniorschool.portal.shell;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.mukuyujuniorschool.portal.MainActivity;
import com.mukuyujuniorschool.portal.attendance.AttendanceRegisterView;
import com.mukuyujuniorschool.portal.attendance.AttendanceRepository;
import com.mukuyujuniorschool.portal.conflicts.ConflictResolver;
import com.mukuyujuniorschool.portal.conflicts.SyncCentreView;
import com.mukuyujuniorschool.portal.marks.MarksCalculator;
import com.mukuyujuniorschool.portal.marks.MarksEntryView;
import com.mukuyujuniorschool.portal.marks.MarksRepository;
import com.mukuyujuniorschool.portal.provisioning.FirstSyncView;
import com.mukuyujuniorschool.portal.provisioning.OfflineSetupActivity;
import com.mukuyujuniorschool.portal.provisioning.ProvisioningState;
import com.mukuyujuniorschool.portal.provisioning.ReadinessVerifier;
import com.mukuyujuniorschool.portal.structured.ConflictEntity;
import com.mukuyujuniorschool.portal.sync.SyncStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Native shell (design section 6) with tab wiring: one shell online
 * and offline, WebView remains the per-tab fallback. Bottom navigation
 * + More, role-filtered tabs, persistent sync-status header (tap for
 * sync centre/conflicts), back stack and process-death restoration of
 * route + class/subject/exam/date/learner selection.
 *
 * <p>Native surfaces wired here, each only when TabRouter routes the
 * tab native (server/cached flags): Overview dashboard-lite, Enter
 * marks (selection + MarksEntryView + merit DenseTable), School
 * Services attendance register, Learners and Report cards via the
 * external-module contract ({@link ShellRoutes} class names, honest
 * interim surface until those modules land), Settings-lite (density,
 * table zoom, sync centre, offline setup). Internal routes:
 * sync-centre, conflicts, first-sync, attendance. Every other tab
 * keeps WebView-online / internet-required-offline behaviour; nothing
 * is presented as working offline that does not.
 *
 * <p>FLAG-GATED: if the shell flag is off this activity finishes
 * immediately; default behaviour is unchanged. Offline-setup wiring:
 * OfflineSetupActivity enables the shell flag and launches this
 * activity only after a verified READY first sync, which itself
 * requires the server enrolment gate and the structured-database
 * encryption decision (docs/structured-db-encryption-decision.md) to
 * allow real-account enrolment. Native data surfaces additionally
 * require an enrolled account id extra and only read the structured
 * replica through {@link ShellDataGateway}.
 */
public final class NativeShellActivity extends Activity {
    public static final String EXTRA_ROLE = "shell_role";
    public static final String EXTRA_ONLINE = "shell_online";
    public static final String EXTRA_ACCOUNT_ID = "shell_account_id";
    public static final String EXTRA_SCHOOL_ID = "shell_school_id";
    public static final String EXTRA_ROUTE = "shell_route";
    /** Extra handed to MainActivity for portal deep-linking (integrator hook). */
    public static final String EXTRA_PORTAL_ROUTE = "shell_route_key";
    private static final String STATE_TAB = "shell_selected_tab";
    private static final String STATE_SELECTION = "shell_selection_";

    /** Instrumentation seam only; production never sets this. */
    private static ShellDataGateway gatewayForTest;

    public static void setGatewayForTest(ShellDataGateway gateway) {
        gatewayForTest = gateway;
    }

    private String role = "teacher";
    private boolean online;
    private String accountId;
    private String schoolId = "";
    private ShellFlags flags = ShellFlags.disabled();
    private TabRouter router = TabRouter.defaults();
    private ShellDataGateway gateway;
    private ShellSelection selection = new ShellSelection();
    private SyncStatusView syncStatusView;
    private FrameLayout content;
    private LinearLayout bottomBar;
    private String selectedRouteKey = "home";
    private final List<String> backStack = new ArrayList<String>();
    private int loadToken;

    private abstract class ShellCallback<T> implements ShellDataGateway.Callback<T> {
        @Override public void onError(String message) {
            showMessage(message);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        flags = ShellFlags.fromContext(this);
        if (!flags.shellEnabled()) {
            finish();
            return;
        }
        Intent intent = getIntent();
        if (intent != null) {
            String intentRole = intent.getStringExtra(EXTRA_ROLE);
            if (intentRole != null) role = intentRole;
            accountId = intent.getStringExtra(EXTRA_ACCOUNT_ID);
            String intentSchool = intent.getStringExtra(EXTRA_SCHOOL_ID);
            if (intentSchool != null) schoolId = intentSchool;
            online = intent.hasExtra(EXTRA_ONLINE)
                    ? intent.getBooleanExtra(EXTRA_ONLINE, false)
                    : isOnlineNow();
            String route = intent.getStringExtra(EXTRA_ROUTE);
            if (route != null) selectedRouteKey = route;
        } else {
            online = isOnlineNow();
        }
        SharedPreferences prefs = getSharedPreferences(ShellFlags.PREFS, MODE_PRIVATE);
        router = TabRouter.fromJson(prefs.getString(ShellFlags.KEY_TAB_ROUTES_JSON, null));
        selection = loadSelection(prefs);
        if (savedInstanceState != null) {
            String restored = savedInstanceState.getString(STATE_TAB);
            if (restored != null) selectedRouteKey = restored;
            selection = ShellSelection.readFrom(savedInstanceState, STATE_SELECTION);
        }
        if (selection.date == null) {
            selection.date = AttendanceRepository.todayNairobi();
        }
        if (gatewayForTest != null) {
            gateway = gatewayForTest;
        } else if (accountId != null && !accountId.isEmpty()) {
            gateway = new StructuredShellDataGateway(this, accountId, schoolId);
        }

        LinearLayout root = new LinearLayout(this);
        // Keep the sync header below the status bar on devices/themes
        // that draw edge-to-edge (header overlapped the clock).
        root.setFitsSystemWindows(true);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BrandTokens.PAPER);

        root.addView(brandHeader());
        syncStatusView = new SyncStatusView(this);
        syncStatusView.setOnClickListener(view -> selectRoute(ShellRoutes.SYNC_CENTRE, true));
        root.addView(syncStatusView);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setBackgroundColor(BrandTokens.CARD);
        bottomBar.setPadding(dp(8), dp(8), dp(8), dp(10));
        root.addView(bottomBar);

        setContentView(root);
        buildBottomBar();
        if (!ShellRoutes.isInternalRoute(selectedRouteKey)) {
            ShellTabs.Tab initial = ShellTabs.byRouteKey(selectedRouteKey);
            if (initial == null || !initial.visibleFor(role)) {
                List<ShellTabs.Tab> visible = ShellTabs.visibleFor(role);
                selectedRouteKey = visible.isEmpty() ? "settings"
                        : visible.get(0).routeKey;
            }
        }
        selectRoute(selectedRouteKey, false);
        refreshSyncStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Never trust the launch-time connectivity snapshot: it went
        // stale (toast claimed offline setup needed internet while
        // the phone was online and already READY).
        online = isOnlineNow();
        if (syncStatusView != null) refreshSyncStatus();
    }

    @Override
    protected void onDestroy() {
        if (gateway != null && gateway != gatewayForTest) gateway.close();
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_TAB, selectedRouteKey);
        selection.writeTo(outState, STATE_SELECTION);
    }

    @Override
    public void onBackPressed() {
        if (!backStack.isEmpty()) {
            String previous = backStack.remove(backStack.size() - 1);
            selectRoute(previous, false);
            return;
        }
        super.onBackPressed();
    }

    /** Visible for tests and provisioning wiring. */
    public String selectedRouteKey() { return selectedRouteKey; }

    public ShellSelection selection() { return selection; }

    public void selectTab(String routeKey, boolean pushBackStack) {
        selectRoute(routeKey, pushBackStack);
    }

    public void selectRoute(String routeKey, boolean pushBackStack) {
        if (routeKey == null) return;
        if (!ShellRoutes.isInternalRoute(routeKey)) {
            ShellTabs.Tab tab = ShellTabs.byRouteKey(routeKey);
            if (tab == null || !tab.visibleFor(role)) return;
        }
        if (pushBackStack && !routeKey.equals(selectedRouteKey)) {
            backStack.add(selectedRouteKey);
        }
        selectedRouteKey = routeKey;
        loadToken++;
        content.removeAllViews();
        content.addView(routeContent(routeKey), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        buildBottomBar();
        content.announceForAccessibility(ShellRoutes.titleFor(routeKey));
    }

    // ------------------------------------------------------------------
    // Routing
    // ------------------------------------------------------------------

    private View routeContent(String routeKey) {
        if (ShellRoutes.SYNC_CENTRE.equals(routeKey)
                || ShellRoutes.CONFLICTS.equals(routeKey)) {
            return syncCentreContent();
        }
        if (ShellRoutes.FIRST_SYNC.equals(routeKey)) return firstSyncContent();
        if (ShellRoutes.MORE.equals(routeKey)) return moreContent();
        if (ShellRoutes.ATTENDANCE.equals(routeKey)) {
            if (!isStaff()) return messageContent("Attendance",
                    "Attendance registers are for staff accounts.", true);
            return attendanceContent(false);
        }
        ShellTabs.Tab tab = ShellTabs.byRouteKey(routeKey);
        if (tab == null) return messageContent("Mukuyu Junior School",
                "This section is not available.", true);
        TabRouter.Resolution resolution = router.resolve(tab.routeKey, online);
        switch (resolution) {
            case HIDDEN:
                return messageContent(tab.title,
                        tab.title + " is not available for your role.", false);
            case WEBVIEW_ONLINE:
                return portalFallbackContent(tab);
            case INTERNET_REQUIRED:
                return messageContent(tab.title,
                        tab.title + " needs an internet connection. "
                                + "It is not available offline yet.", false);
            case NATIVE:
                return nativeTabContent(tab, false);
            case NATIVE_READONLY:
            default:
                return nativeTabContent(tab, true);
        }
    }

    private View nativeTabContent(ShellTabs.Tab tab, boolean readOnly) {
        switch (tab.routeKey) {
            case "home":
                return dashboardContent();
            case "marks":
                return marksContent(readOnly);
            case "services":
                if (!isStaff()) {
                    return messageContent(tab.title,
                            "School Services on this device currently covers the "
                                    + "staff attendance register. Other services "
                                    + "open in the school portal.", online);
                }
                return attendanceContent(readOnly);
            case "learners":
                return learnersContent(readOnly);
            case "reports":
                return reportsContent(readOnly);
            case "settings":
                return settingsContent();
            default:
                return messageContent(tab.title,
                        tab.title + " is not built into the app yet. "
                                + (online
                                        ? "Open it in the school portal."
                                        : "It needs an internet connection for now."),
                        online);
        }
    }

    private boolean isStaff() {
        return "super_admin".equals(role) || "admin".equals(role)
                || "teacher".equals(role);
    }

    private ShellModuleContext moduleContext(boolean readOnly) {
        return new ShellModuleContext(this, accountId, schoolId, role, online,
                readOnly, selection, gateway, new ShellModuleContext.Navigator() {
                    @Override public void selectRoute(String routeKey) {
                        NativeShellActivity.this.selectRoute(routeKey, true);
                    }
                    @Override public void showMessage(String message) {
                        NativeShellActivity.this.showMessage(message);
                    }
                    @Override public void openPortal(String routeKey) {
                        NativeShellActivity.this.openPortal(routeKey);
                    }
                }, flags.compactDensity(), flags.tableZoom());
    }

    // ------------------------------------------------------------------
    // Dashboard / settings / fallback surfaces
    // ------------------------------------------------------------------

    private View dashboardContent() {
        // Portal Overview parity: eyebrow, viewing line, serif
        // greeting, date/role/school line, Notifications and
        // Newsletters cards with unread chips, segmented tabs, then
        // the overview workspace card. All values from local Room.
        LinearLayout column = pageColumn();
        column.addView(PortalUi.eyebrow(this, "SCHOOL OVERVIEW", BrandTokens.INFO));
        final TextView viewing = PortalUi.muted(this, "");
        viewing.setTextColor(BrandTokens.BRASS);
        PortalUi.topMargin(viewing, 6);
        column.addView(viewing);
        final TextView greeting = PortalUi.serifHeading(this,
                greetingWord() + ",", 30);
        PortalUi.topMargin(greeting, 10);
        column.addView(greeting);
        final TextView meta = PortalUi.muted(this, metaLine(null, null));
        PortalUi.topMargin(meta, 8);
        column.addView(meta);

        LinearLayout notifications = PortalUi.card(this);
        LinearLayout notifRow = PortalUi.row(this);
        notifRow.addView(PortalUi.cardTitle(this, "Notifications"),
                PortalUi.weighted());
        final TextView unreadChip = PortalUi.chip(this, "0 unread");
        notifRow.addView(unreadChip);
        notifications.addView(notifRow);
        TextView notifBody = PortalUi.muted(this,
                "In-app notices, parent messages and read receipts");
        PortalUi.topMargin(notifBody, 6);
        notifications.addView(notifBody);
        notifications.setOnClickListener(
                view -> selectRoute("notifications", true));
        column.addView(notifications);

        LinearLayout newsletters = PortalUi.card(this);
        LinearLayout newsRow = PortalUi.row(this);
        newsRow.addView(PortalUi.cardTitle(this, "Newsletters"),
                PortalUi.weighted());
        newsRow.addView(PortalUi.chip(this, "0 unread"));
        newsletters.addView(newsRow);
        TextView newsBody = PortalUi.muted(this,
                "Publish class or school updates for parents and students");
        PortalUi.topMargin(newsBody, 6);
        newsletters.addView(newsBody);
        newsletters.setOnClickListener(
                view -> selectRoute("newsletters", true));
        column.addView(newsletters);

        LinearLayout tabs = PortalUi.row(this);
        tabs.setBackground(PortalUi.rounded(0xFFEEE8DA, 0, 999, this));
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        PortalUi.topMargin(tabs, 16);
        tabs.addView(segmentTab("Overview", true, null), PortalUi.weighted());
        tabs.addView(segmentTab("Performance", false,
                () -> selectRoute("analysis", true)), PortalUi.weighted());
        tabs.addView(segmentTab("Data quality", false,
                () -> showMessage("Data quality opens in the school portal "
                        + "for now.")), PortalUi.weighted());
        tabs.addView(segmentTab("Interventions", false,
                () -> showMessage("Interventions open in the school portal "
                        + "for now.")), PortalUi.weighted());
        column.addView(tabs);

        LinearLayout workspace = PortalUi.card(this);
        workspace.addView(eyebrow("OVERVIEW WORKSPACE"));
        TextView workspaceTitle = PortalUi.serifHeading(this,
                "Work faster with your school data", 24);
        PortalUi.topMargin(workspaceTitle, 6);
        workspace.addView(workspaceTitle);
        final TextView summary = PortalUi.muted(this, gateway == null
                ? "Offline mode is not set up on this device yet. "
                        + "Sign in online and finish offline setup before "
                        + "relying on this app without internet."
                : "Loading your offline records\u2026");
        PortalUi.topMargin(summary, 8);
        workspace.addView(summary);
        LinearLayout kpis = PortalUi.row(this);
        PortalUi.topMargin(kpis, 14);
        final TextView learnerTile = kpiTile(kpis, "Learners in selected scope", "\u2014");
        final TextView classTile = kpiTile(kpis, "Classes on this device", "\u2014");
        workspace.addView(kpis);
        column.addView(workspace);

        if (gateway != null) {
            final int token = loadToken;
            gateway.loadDashboard(new ShellCallback<ShellDataGateway.DashboardData>() {
                @Override public void onResult(ShellDataGateway.DashboardData data) {
                    if (token != loadToken) return;
                    if (data.viewingLabel != null) viewing.setText(data.viewingLabel);
                    if (data.fullName != null && !data.fullName.trim().isEmpty()) {
                        greeting.setText(greetingWord() + ", "
                                + data.fullName.trim().toUpperCase(Locale.US));
                    }
                    meta.setText(metaLine(data.schoolName, data.fullName));
                    unreadChip.setText(data.unreadNotifications + " unread");
                    StringBuilder text = new StringBuilder();
                    if (data.readiness != null && data.readiness.isReady()) {
                        text.append("OFFLINE MODE READY\n");
                    } else if (data.readiness != null) {
                        text.append("Offline mode not ready: ")
                                .append(data.readiness.state.name()).append("\n");
                    }
                    text.append(data.learnerCount).append(" learners \u00b7 ")
                            .append(data.gradeCount).append(" classes on this device\n");
                    text.append(SyncStatusFormatter.headline(
                            ShellSyncStatusMapper.stateFor(data.status, online),
                            ShellSyncStatusMapper.pendingCount(data.status),
                            ShellSyncStatusMapper.conflictCount(data.status),
                            ShellSyncStatusMapper.blockedCount(data.status)));
                    text.append("\n").append(SyncStatusFormatter.lastSyncLine(
                            ShellSyncStatusMapper.lastSyncEpochMs(data.status)));
                    learnerTile.setText(Integer.toString(data.learnerCount));
                    classTile.setText(Integer.toString(data.gradeCount));
                    summary.setText(text.toString());
                    summary.setContentDescription(text.toString());
                }
            });
        }
        if (isStaff()) {
            column.addView(primaryButton("Enter marks",
                    () -> selectRoute("marks", true)));
            column.addView(actionButton("Attendance register",
                    () -> selectRoute(ShellRoutes.ATTENDANCE, true)));
            column.addView(actionButton("Learners",
                    () -> selectRoute("learners", true)));
            column.addView(actionButton("Report cards",
                    () -> selectRoute("reports", true)));
        }
        column.addView(actionButton("Sync and conflicts",
                () -> selectRoute(ShellRoutes.SYNC_CENTRE, true)));
        column.addView(actionButton("Offline setup",
                () -> selectRoute(ShellRoutes.FIRST_SYNC, true)));
        column.addView(actionButton("Open school portal",
                () -> openPortal(selectedRouteKey)));
        return scroll(column);
    }

    private TextView kpiTile(LinearLayout row, String label, String value) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, 14, this));
        tile.setPadding(dp(14), dp(12), dp(14), dp(12));
        TextView labelView = PortalUi.muted(this, label);
        labelView.setTextSize(12);
        tile.addView(labelView);
        TextView valueView = PortalUi.serifHeading(this, value, 30);
        PortalUi.topMargin(valueView, 6);
        tile.addView(valueView);
        LinearLayout.LayoutParams params = PortalUi.weighted();
        params.rightMargin = dp(6);
        row.addView(tile, params);
        return valueView;
    }

    private Button segmentTab(String label, boolean selected,
            final Runnable action) {
        Button tab = new Button(this);
        tab.setText(label);
        tab.setAllCaps(false);
        tab.setTextSize(14);
        tab.setMinHeight(dp(44));
        tab.setPadding(dp(4), 0, dp(4), 0);
        tab.setTextColor(selected ? BrandTokens.ON_NAVY : BrandTokens.NAVY);
        if (selected) tab.setTypeface(Typeface.DEFAULT_BOLD);
        tab.setBackground(PortalUi.rounded(
                selected ? BrandTokens.NAVY : 0xFFEEE8DA, 0, 999, this));
        tab.setContentDescription(label + (selected ? ", selected" : ""));
        if (action != null) tab.setOnClickListener(view -> action.run());
        return tab;
    }

    private String greetingWord() {
        int hour = java.util.Calendar.getInstance(
                java.util.TimeZone.getTimeZone("Africa/Nairobi"))
                .get(java.util.Calendar.HOUR_OF_DAY);
        if (hour < 12) return "Good morning";
        if (hour < 17) return "Good afternoon";
        return "Good evening";
    }

    private String metaLine(String schoolName, String fullName) {
        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat(
                "EEEE, d MMMM yyyy \u00b7 HH:mm", Locale.UK);
        format.setTimeZone(java.util.TimeZone.getTimeZone("Africa/Nairobi"));
        String roleLabel = "super_admin".equals(role) ? "Super admin"
                : role == null ? "" : role.replace('_', ' ');
        return format.format(new java.util.Date()) + " \u00b7 " + roleLabel
                + " \u00b7 " + (schoolName == null || schoolName.trim().isEmpty()
                        ? "MUKUYU JUNIOR SECONDARY SCHOOL"
                        : schoolName.trim().toUpperCase(Locale.US));
    }

    private View settingsContent() {
        LinearLayout column = pageColumn();
        column.addView(eyebrow("SCHOOL PORTAL"));
        column.addView(heading("Settings"));
        column.addView(bodyText("Signed in as " + role
                + (accountId == null ? " · offline mode not set up"
                        : " · offline account on this device")
                + (online ? " · online" : " · offline")));
        final Button density = actionButton(densityLabel(), null);
        density.setOnClickListener(view -> {
            boolean compact = !ShellFlags.fromContext(this).compactDensity();
            ShellFlags.saveCompactDensity(this, compact);
            flags = ShellFlags.fromContext(this);
            density.setText(densityLabel());
            showMessage(compact ? "Compact tables on" : "Comfortable tables on");
        });
        column.addView(density);
        final TextView zoomLabel = bodyText(zoomLabel());
        column.addView(zoomLabel);
        LinearLayout zoomRow = new LinearLayout(this);
        zoomRow.setOrientation(LinearLayout.HORIZONTAL);
        Button zoomOut = actionButton("Table zoom −", () -> {
            ShellFlags.saveTableZoom(this, flags.tableZoom() - 0.1f);
            flags = ShellFlags.fromContext(this);
            zoomLabel.setText(zoomLabel());
        });
        Button zoomIn = actionButton("Table zoom +", () -> {
            ShellFlags.saveTableZoom(this, flags.tableZoom() + 0.1f);
            flags = ShellFlags.fromContext(this);
            zoomLabel.setText(zoomLabel());
        });
        zoomRow.addView(zoomOut, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        zoomRow.addView(zoomIn, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        column.addView(zoomRow);
        column.addView(actionButton("Sync and conflicts",
                () -> selectRoute(ShellRoutes.SYNC_CENTRE, true)));
        column.addView(actionButton("Offline setup",
                () -> selectRoute(ShellRoutes.FIRST_SYNC, true)));
        column.addView(actionButton("Open school portal",
                () -> openPortal("settings")));
        column.addView(bodyText("School settings, staff accounts and policy "
                + "remain in the school portal for now."));
        return scroll(column);
    }

    private String densityLabel() {
        return flags.compactDensity()
                ? "Tables: compact (tap for comfortable)"
                : "Tables: comfortable (tap for compact)";
    }

    private String zoomLabel() {
        return "Table zoom " + Math.round(flags.tableZoom() * 100) + "%";
    }

    private View portalFallbackContent(ShellTabs.Tab tab) {
        LinearLayout column = pageColumn();
        column.addView(heading(tab.title));
        column.addView(bodyText(tab.title + " opens in the school portal. "
                + "It is not a native offline section yet."));
        column.addView(actionButton("Open in school portal",
                () -> openPortal(tab.routeKey)));
        return scroll(column);
    }

    private View messageContent(String title, String message, boolean portalButton) {
        LinearLayout column = pageColumn();
        column.addView(heading(title));
        TextView body = bodyText(message);
        body.setContentDescription(message);
        column.addView(body);
        if (portalButton && online) {
            column.addView(actionButton("Open school portal",
                    () -> openPortal(selectedRouteKey)));
        }
        return scroll(column);
    }

    private View notEnrolledContent(String title) {
        LinearLayout column = pageColumn();
        column.addView(heading(title));
        column.addView(bodyText("Offline mode is not set up on this device yet, "
                + "so there are no native records to show. Finish offline "
                + "setup while online first."));
        column.addView(actionButton("Offline setup",
                () -> selectRoute(ShellRoutes.FIRST_SYNC, true)));
        if (online) {
            column.addView(actionButton("Open school portal",
                    () -> openPortal(selectedRouteKey)));
        }
        return scroll(column);
    }

    // ------------------------------------------------------------------
    // Marks
    // ------------------------------------------------------------------

    private View marksContent(final boolean readOnly) {
        if (gateway == null) return notEnrolledContent("Enter marks");
        LinearLayout column = pageColumn();
        column.addView(PortalUi.eyebrow(this, "ENTER MARKS", BrandTokens.INFO));
        column.addView(heading("Enter marks"));
        if (readOnly) {
            column.addView(bodyText("Offline, read-only. Marks can be viewed "
                    + "but not changed until this section is enabled for "
                    + "offline entry."));
        }
        final TextView status = bodyText("");
        final MarksEntryView sheet = new MarksEntryView(this);
        final DenseTableView meritTable = new DenseTableView(this);
        meritTable.setCompact(flags.compactDensity());
        meritTable.setZoom(flags.tableZoom());
        meritTable.setVisibility(View.GONE);
        final int token = loadToken;
        ShellSelectionView picker = new ShellSelectionView(this, gateway, selection,
                new ShellSelectionView.Listener() {
                    @Override public void onSelectionChanged(ShellSelection changed) {
                        persistSelection();
                        if (!"marks".equals(selectedRouteKey)) return;
                        loadMarksSheet(token, status, sheet);
                    }
                },
                ShellSelectionView.Field.GRADE, ShellSelectionView.Field.STREAM,
                ShellSelectionView.Field.SUBJECT, ShellSelectionView.Field.EXAM,
                ShellSelectionView.Field.YEAR, ShellSelectionView.Field.TERM);
        column.addView(picker);
        column.addView(status);
        sheet.setListener(new MarksEntryView.Listener() {
            @Override public void onSave(List<MarksRepository.Entry> entries) {
                if (readOnly) {
                    showMessage("Read-only offline. Marks were not changed.");
                    return;
                }
                if (!selection.completeForMarks()) {
                    showMessage("Choose " + joinMissing(selection.missingForMarks())
                            + " first.");
                    return;
                }
                status.setText("Saving on this device…");
                gateway.saveMarks(selection.copy(), entries,
                        new ShellCallback<MarksRepository.SaveResult>() {
                            @Override public void onResult(
                                    MarksRepository.SaveResult result) {
                                status.setText("Saved on this device: "
                                        + result.saved + " changed, "
                                        + result.cleared + " cleared, "
                                        + result.unchanged + " unchanged. "
                                        + "Waiting to sync until you are online.");
                                refreshSyncStatus();
                                loadMarksSheet(loadToken, status, sheet);
                            }
                        });
            }
        });
        column.addView(sheet);
        column.addView(actionButton("Show merit list for this exam", () -> {
            if (!selection.completeForMarks()) {
                showMessage("Choose " + joinMissing(selection.missingForMarks())
                        + " first.");
                return;
            }
            gateway.loadMerit(selection.copy(),
                    new ShellCallback<List<MarksCalculator.LearnerResult>>() {
                        @Override public void onResult(
                                List<MarksCalculator.LearnerResult> merit) {
                            List<String[]> rows = new ArrayList<String[]>();
                            for (MarksCalculator.LearnerResult result : merit) {
                                rows.add(new String[]{
                                        result.position == 0 ? "—"
                                                : Integer.toString(result.position),
                                        result.fullName,
                                        formatScore(result.total),
                                        // average is null for a learner with
                                        // no recorded marks; never unbox it.
                                        result.average == null ? "—"
                                                : formatScore(result.average),
                                        result.grade == null ? "" : result.grade});
                            }
                            meritTable.setData(new String[]{"Position", "Learner",
                                    "Total", "Average", "Grade"}, rows);
                            meritTable.setVisibility(View.VISIBLE);
                        }
                    });
        }));
        column.addView(meritTable, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(360)));
        return scroll(column);
    }

    private void loadMarksSheet(final int token, final TextView status,
                                final MarksEntryView sheet) {
        if (!selection.completeForMarks()) {
            status.setText("Choose " + joinMissing(selection.missingForMarks())
                    + " to load the marks sheet.");
            return;
        }
        final int request = ++loadToken;
        status.setText("Loading marks from this device…");
        gateway.loadMarksSheet(selection.copy(),
                new ShellCallback<ShellDataGateway.MarksSheet>() {
                    @Override public void onResult(ShellDataGateway.MarksSheet data) {
                        if (request != loadToken) return;
                        sheet.showSheet(selection.marksTitle(), data.rows, data.bands);
                        status.setText(data.rows.isEmpty()
                                ? "No learners in this class on this device yet."
                                : data.rows.size() + " learners. Blank means missing, "
                                        + "never zero.");
                    }
                });
    }

    // ------------------------------------------------------------------
    // Attendance
    // ------------------------------------------------------------------

    private View attendanceContent(final boolean readOnly) {
        if (gateway == null) return notEnrolledContent("Attendance");
        LinearLayout column = pageColumn();
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setBackground(PortalUi.rounded(BrandTokens.NAVY, 0, 24, this));
        hero.setPadding(dp(24), dp(24), dp(24), dp(24));
        hero.addView(PortalUi.eyebrow(this,
                "SCHOOL OFFICE \u00b7 CONNECTED WORKFLOWS", BrandTokens.BRASS_SOFT));
        TextView heroTitle = PortalUi.serifHeading(this, "School Services", 30);
        heroTitle.setTextColor(BrandTokens.ON_NAVY);
        PortalUi.topMargin(heroTitle, 8);
        hero.addView(heroTitle);
        TextView heroSub = PortalUi.muted(this,
                "Attendance, homework, family engagement, staff requests, "
                        + "learner support and progress tools.");
        heroSub.setTextColor(0xFFD8DEE8);
        PortalUi.topMargin(heroSub, 8);
        hero.addView(heroSub);
        column.addView(hero);
        TextView section = PortalUi.eyebrow(this, "01 \u00b7 DAILY ROLL");
        PortalUi.topMargin(section, 20);
        column.addView(section);
        column.addView(heading("Learner attendance"));
        column.addView(bodyText("Daily register from records on this device. "
                + "Other School Services remain in the school portal."));
        if (readOnly) {
            column.addView(bodyText("Offline, read-only. The register can be "
                    + "viewed but not changed in this mode."));
        }
        final TextView status = bodyText("");
        final AttendanceRegisterView register = new AttendanceRegisterView(this);
        ShellSelectionView picker = new ShellSelectionView(this, gateway, selection,
                new ShellSelectionView.Listener() {
                    @Override public void onSelectionChanged(ShellSelection changed) {
                        persistSelection();
                        if (!ShellRoutes.ATTENDANCE.equals(selectedRouteKey)
                                && !"services".equals(selectedRouteKey)) return;
                        loadRegister(status, register);
                    }
                },
                ShellSelectionView.Field.GRADE, ShellSelectionView.Field.STREAM,
                ShellSelectionView.Field.DATE);
        column.addView(picker);
        column.addView(status);
        register.setListener(new AttendanceRegisterView.Listener() {
            @Override public void onSave(Map<String, String> entries) {
                if (readOnly) {
                    showMessage("Read-only offline. Register was not changed.");
                    return;
                }
                if (!selection.completeForAttendance()) {
                    showMessage("Choose "
                            + joinMissing(selection.missingForAttendance()) + " first.");
                    return;
                }
                status.setText("Saving register on this device…");
                gateway.saveRegister(selection.copy(), entries,
                        new ShellCallback<AttendanceRepository.SaveResult>() {
                            @Override public void onResult(
                                    AttendanceRepository.SaveResult result) {
                                status.setText("Saved on this device: "
                                        + result.saved + " marked, "
                                        + result.unchanged + " unchanged, "
                                        + result.unmarked + " not marked. "
                                        + "Waiting to sync until you are online.");
                                refreshSyncStatus();
                                loadRegister(status, register);
                            }
                        });
            }
        });
        column.addView(register);
        return scroll(column);
    }

    private void loadRegister(final TextView status,
                              final AttendanceRegisterView register) {
        if (!selection.completeForAttendance()) {
            status.setText("Choose " + joinMissing(selection.missingForAttendance())
                    + " to load the register.");
            return;
        }
        final int request = ++loadToken;
        status.setText("Loading register from this device…");
        gateway.loadRegister(selection.copy(),
                new ShellCallback<List<AttendanceRepository.RegisterRow>>() {
                    @Override public void onResult(
                            List<AttendanceRepository.RegisterRow> rows) {
                        if (request != loadToken) return;
                        register.showRegister(selection.attendanceTitle(), rows);
                        status.setText(rows.isEmpty()
                                ? "No learners in this class on this device yet."
                                : rows.size() + " learners. Unmarked stays unmarked.");
                    }
                });
    }

    // ------------------------------------------------------------------
    // Learners / reports (external modules with interim surfaces)
    // ------------------------------------------------------------------

    private View learnersContent(boolean readOnly) {
        ShellExternalModules.Result external =
                ShellExternalModules.load("learners", moduleContext(readOnly));
        if (external.view != null) return external.view;
        if (gateway == null) return notEnrolledContent("Learners");
        LinearLayout column = pageColumn();
        column.addView(eyebrow("LEARNERS"));
        column.addView(heading("Learners"));
        column.addView(bodyText(external.absent
                ? "Learner records on this device (read-only list). Registering, "
                        + "editing and moving learners are not in the app yet; "
                        + "use the school portal online."
                : external.error + " Use the school portal online."));
        final TextView status = bodyText("");
        final DenseTableView roster = new DenseTableView(this);
        roster.setCompact(flags.compactDensity());
        roster.setZoom(flags.tableZoom());
        ShellSelectionView picker = new ShellSelectionView(this, gateway, selection,
                new ShellSelectionView.Listener() {
                    @Override public void onSelectionChanged(ShellSelection changed) {
                        persistSelection();
                        if (!"learners".equals(selectedRouteKey)) return;
                        loadRoster(status, roster);
                    }
                },
                ShellSelectionView.Field.GRADE, ShellSelectionView.Field.STREAM);
        column.addView(picker);
        column.addView(status);
        column.addView(roster, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(420)));
        if (online) {
            column.addView(actionButton("Open learners in school portal",
                    () -> openPortal("learners")));
        }
        return scroll(column);
    }

    private void loadRoster(final TextView status, final DenseTableView roster) {
        if (selection.gradeId == null || selection.streamId == null) {
            status.setText("Choose class and stream.");
            return;
        }
        final int request = ++loadToken;
        gateway.loadLearners(selection.gradeId, selection.streamId,
                new ShellCallback<List<ShellDataGateway.Option>>() {
                    @Override public void onResult(List<ShellDataGateway.Option> learners) {
                        if (request != loadToken) return;
                        List<String[]> rows = new ArrayList<String[]>();
                        for (int i = 0; i < learners.size(); i++) {
                            rows.add(new String[]{Integer.toString(i + 1),
                                    learners.get(i).label});
                        }
                        roster.setData(new String[]{"#", "Learner"}, rows);
                        status.setText(learners.size() + " learners in "
                                + selection.classLabel() + " on this device.");
                    }
                });
    }

    private View reportsContent(boolean readOnly) {
        ShellExternalModules.Result external =
                ShellExternalModules.load("reports", moduleContext(readOnly));
        if (external.view != null) return external.view;
        if (gateway == null) return notEnrolledContent("Report cards");
        LinearLayout column = pageColumn();
        column.addView(eyebrow("REPORTS"));
        column.addView(heading("Report cards"));
        column.addView(bodyText(external.absent
                ? "Choose the learner and period. Generating report-card PDFs "
                        + "in the app is not in this build yet; use the school "
                        + "portal online. Nothing here claims a report is ready."
                : external.error + " Use the school portal online."));
        final TextView status = bodyText("");
        ShellSelectionView picker = new ShellSelectionView(this, gateway, selection,
                new ShellSelectionView.Listener() {
                    @Override public void onSelectionChanged(ShellSelection changed) {
                        persistSelection();
                        status.setText(selection.completeForReport()
                                ? "Selected " + selection.learnerLabel + " · "
                                        + selection.termLabel + " "
                                        + selection.yearLabel + " · "
                                        + selection.examLabel + "."
                                : "Choose " + joinMissing(selection.missingForReport())
                                        + ".");
                    }
                },
                ShellSelectionView.Field.GRADE, ShellSelectionView.Field.STREAM,
                ShellSelectionView.Field.LEARNER, ShellSelectionView.Field.YEAR,
                ShellSelectionView.Field.TERM, ShellSelectionView.Field.EXAM);
        column.addView(picker);
        column.addView(status);
        if (online) {
            column.addView(actionButton("Open report cards in school portal",
                    () -> openPortal("reports")));
        } else {
            column.addView(bodyText("Report cards need an internet connection "
                    + "until the native report module is in the app."));
        }
        return scroll(column);
    }

    // ------------------------------------------------------------------
    // Sync centre / first sync
    // ------------------------------------------------------------------

    private View syncCentreContent() {
        if (gateway == null) return notEnrolledContent("Sync and conflicts");
        LinearLayout column = pageColumn();
        final TextView status = bodyText("Loading sync status from this device…");
        column.addView(status);
        final SyncCentreView centre = new SyncCentreView(this);
        centre.setListener(new SyncCentreView.Listener() {
            @Override public void onRetryRequested() {
                gateway.retryFailed(new ShellCallback<Integer>() {
                    @Override public void onResult(Integer moved) {
                        showMessage(moved == 0
                                ? "No failed changes to retry."
                                : moved + " change(s) queued to send again. "
                                        + "They send when sync runs online.");
                        loadSyncCentre(status, centre);
                        refreshSyncStatus();
                    }
                });
            }
            @Override public void onKeepMine(ConflictEntity conflict) {
                resolveConflict(status, centre, conflict, true);
            }
            @Override public void onUseServer(ConflictEntity conflict) {
                resolveConflict(status, centre, conflict, false);
            }
        });
        column.addView(centre, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        loadSyncCentre(status, centre);
        return column;
    }

    private void loadSyncCentre(final TextView status, final SyncCentreView centre) {
        final int request = ++loadToken;
        gateway.loadSyncCentre(new ShellCallback<ShellDataGateway.SyncCentreData>() {
            @Override public void onResult(ShellDataGateway.SyncCentreData data) {
                if (request != loadToken) return;
                ConflictResolver.Counts counts = data.counts;
                centre.show(counts, data.conflicts);
                status.setText(SyncStatusFormatter.headline(
                        ShellSyncStatusMapper.stateFor(data.status, online),
                        ShellSyncStatusMapper.pendingCount(data.status),
                        ShellSyncStatusMapper.conflictCount(data.status),
                        ShellSyncStatusMapper.blockedCount(data.status))
                        + "\n" + SyncStatusFormatter.lastSyncLine(
                                ShellSyncStatusMapper.lastSyncEpochMs(data.status))
                        + (online ? "" : "\nOffline: changes stay safely on "
                                + "this device until you reconnect."));
            }
        });
    }

    private void resolveConflict(final TextView status, final SyncCentreView centre,
                                 ConflictEntity conflict, boolean keepMine) {
        gateway.resolveConflict(conflict, keepMine, new ShellCallback<Boolean>() {
            @Override public void onResult(Boolean done) {
                showMessage(keepMine
                        ? "Your version will be sent again on the next sync."
                        : "School system version applied on this device.");
                loadSyncCentre(status, centre);
                refreshSyncStatus();
            }
        });
    }

    private View firstSyncContent() {
        // Holder so the listener can reference the view it is passed to
        // during construction (a direct self-reference does not compile).
        final FirstSyncView[] viewRef = new FirstSyncView[1];
        // Last verified report for this surface. When READY, the
        // primary button is "Open offline app": it must open the
        // native shell Overview, never loop back into setup or demand
        // internet (the READY dead-end Ian hit on 2026-12-20).
        final boolean[] readyRef = new boolean[1];
        final FirstSyncView view = new FirstSyncView(this, new FirstSyncView.Listener() {
            @Override public void onRetryOrResume() {
                if (readyRef[0]) {
                    openOverview();
                    return;
                }
                // The shell never collects a password itself; the setup
                // activity owns capabilities check, sign-in, PIN and
                // first sync, and shows the plain gate status when
                // enrolment is closed.
                online = isOnlineNow();
                if (online) {
                    startActivity(new Intent(NativeShellActivity.this,
                            OfflineSetupActivity.class));
                } else {
                    showMessage("Offline setup needs an internet connection. "
                            + "Records already on this device are kept.");
                }
            }
            @Override public void onTestReadiness() {
                if (gateway == null) {
                    showMessage("Offline mode is not set up on this device yet.");
                    return;
                }
                // Local re-check only: no connection is required, and
                // a verified READY result opens the offline app.
                gateway.loadReadiness(
                        new ShellCallback<ReadinessVerifier.ReadyReport>() {
                            @Override public void onResult(
                                    ReadinessVerifier.ReadyReport report) {
                                readyRef[0] = report != null && report.isReady();
                                if (viewRef[0] != null) {
                                    viewRef[0].showReport(report);
                                }
                                if (readyRef[0]) {
                                    showMessage("Offline mode ready. "
                                            + "Opening the offline app.");
                                    openOverview();
                                }
                            }
                        });
            }
        });
        viewRef[0] = view;
        if (gateway != null) {
            gateway.loadReadiness(new ShellCallback<ReadinessVerifier.ReadyReport>() {
                @Override public void onResult(ReadinessVerifier.ReadyReport report) {
                    readyRef[0] = report != null && report.isReady();
                    view.showReport(report);
                }
            });
        } else {
            ProvisioningState state = new ProvisioningState(this);
            view.showStage(state.stage, state.failureMessage == null
                    ? "Offline mode not set up. Sign in online to begin; "
                            + "enrolment opens only when the school enables it."
                    : state.failureMessage);
        }
        return view;
    }

    // ------------------------------------------------------------------
    // Header, navigation, helpers
    // ------------------------------------------------------------------

    /** Open the native shell home (Overview, or first visible tab). */
    private void openOverview() {
        backStack.clear();
        ShellTabs.Tab home = ShellTabs.byRouteKey("home");
        if (home != null && home.visibleFor(role)) {
            selectRoute("home", false);
            return;
        }
        List<ShellTabs.Tab> visible = ShellTabs.visibleFor(role);
        if (!visible.isEmpty()) selectRoute(visible.get(0).routeKey, false);
    }

    /** Portal header: card background, hamburger, logo, network pill. */
    private View brandHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(BrandTokens.CARD);
        header.setPadding(dp(16), dp(12), dp(16), dp(12));
        Button menu = new Button(this);
        menu.setText("\u2630");
        menu.setTextSize(18);
        menu.setTextColor(BrandTokens.NAVY);
        menu.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, 8, this));
        menu.setContentDescription("Open menu");
        menu.setOnClickListener(view -> selectRoute(ShellRoutes.MORE, true));
        header.addView(menu, new LinearLayout.LayoutParams(dp(40), dp(40)));
        ImageView logo = new ImageView(this);
        logo.setImageResource(com.mukuyujuniorschool.portal.R.drawable.mukuyu_school_brand);
        logo.setContentDescription("Mukuyu Junior School");
        LinearLayout.LayoutParams logoParams =
                new LinearLayout.LayoutParams(dp(40), dp(40));
        logoParams.leftMargin = dp(10);
        header.addView(logo, logoParams);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(10), 0, 0, 0);
        TextView school = new TextView(this);
        school.setText("Mukuyu JSS");
        school.setTextColor(BrandTokens.NAVY);
        school.setTextSize(17);
        school.setTypeface(Typeface.create("serif", Typeface.BOLD));
        titles.addView(school);
        TextView motto = new TextView(this);
        motto.setText(online ? "Exam portal" : "Exam portal \u00b7 offline");
        motto.setTextColor(BrandTokens.BRASS);
        motto.setTextSize(12);
        titles.addView(motto);
        header.addView(titles, PortalUi.weighted());
        TextView network = PortalUi.chip(this, online ? "\u25cf Network" : "\u25cf Offline");
        network.setTextColor(online ? BrandTokens.GOOD : BrandTokens.WARN);
        header.addView(network);
        return header;
    }

    private void refreshSyncStatus() {
        if (syncStatusView == null) return;
        if (gateway == null) {
            syncStatusView.show(SyncStatusFormatter.State.NOT_SET_UP, 0, 0, 0, null);
            return;
        }
        gateway.loadSyncStatus(new ShellDataGateway.Callback<SyncStatus>() {
            @Override public void onResult(SyncStatus status) {
                syncStatusView.show(status, online);
            }
            @Override public void onError(String message) {
                syncStatusView.show(SyncStatusFormatter.State.ERROR, 0, 0, 0, null);
            }
        });
    }

    private void openPortal(String routeKey) {
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(EXTRA_PORTAL_ROUTE, routeKey);
        startActivity(intent);
    }

    private boolean isOnlineNow() {
        try {
            ConnectivityManager manager =
                    (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (manager == null) return false;
            NetworkInfo info = manager.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (RuntimeException failure) {
            return false;
        }
    }

    private void buildBottomBar() {
        bottomBar.removeAllViews();
        List<ShellTabs.Tab> visible = ShellTabs.visibleFor(role);
        List<ShellTabs.Tab> primary = new ArrayList<ShellTabs.Tab>();
        final List<ShellTabs.Tab> more = new ArrayList<ShellTabs.Tab>();
        for (ShellTabs.Tab tab : visible) {
            if (tab.primary && primary.size() < 4) primary.add(tab);
            else more.add(tab);
        }
        for (ShellTabs.Tab tab : primary) {
            bottomBar.addView(navButton(tab.title, tab.routeKey.equals(selectedRouteKey),
                    () -> selectRoute(tab.routeKey, true)));
        }
        if (!more.isEmpty()) {
            bottomBar.addView(navButton("More",
                    ShellRoutes.MORE.equals(selectedRouteKey),
                    () -> selectRoute(ShellRoutes.MORE, true)));
        }
    }

    private Button navButton(String label, boolean selected, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setEnabled(true);
        button.setAlpha(1f);
        button.setPadding(0, 0, 0, 0);
        button.setTextSize(12);
        button.setMinHeight(dp(48));
        button.setTextColor(selected ? BrandTokens.PAPER : BrandTokens.NAVY);
        if (selected) button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setBackground(selected
                ? PortalUi.rounded(BrandTokens.NAVY, 0, 999, this)
                : PortalUi.rounded(BrandTokens.CARD, 0, 999, this));
        button.setContentDescription(label + (selected ? ", selected tab" : " tab"));
        button.setOnClickListener(view -> action.run());
        button.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return button;
    }

    /** Portal drawer menu: navy page, serif title, large nav rows. */
    private View moreContent() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(BrandTokens.NAVY);
        column.setPadding(dp(20), dp(20), dp(20), dp(28));
        LinearLayout head = PortalUi.row(this);
        ImageView logo = new ImageView(this);
        logo.setImageResource(com.mukuyujuniorschool.portal.R.drawable.mukuyu_school_brand);
        logo.setContentDescription("Mukuyu Junior School");
        head.addView(logo, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(12), 0, 0, 0);
        TextView title = PortalUi.serifHeading(this, "Mukuyu JSS", 20);
        title.setTextColor(BrandTokens.PAPER);
        titles.addView(title);
        TextView sub = new TextView(this);
        sub.setText("Exam portal");
        sub.setTextColor(BrandTokens.BRASS_SOFT);
        sub.setTextSize(14);
        titles.addView(sub);
        head.addView(titles, PortalUi.weighted());
        column.addView(head);
        TextView menuLabel = PortalUi.eyebrow(this, "MENU", BrandTokens.BRASS_SOFT);
        PortalUi.topMargin(menuLabel, 20);
        column.addView(menuLabel);
        for (ShellTabs.Tab tab : ShellTabs.visibleFor(role)) {
            column.addView(menuRow(tab.title, tab.routeKey.equals(selectedRouteKey),
                    () -> selectRoute(tab.routeKey, true)));
        }
        column.addView(menuRow("Sync and conflicts", false,
                () -> selectRoute(ShellRoutes.SYNC_CENTRE, true)));
        column.addView(menuRow("Offline setup", false,
                () -> selectRoute(ShellRoutes.FIRST_SYNC, true)));
        if (online) {
            column.addView(menuRow("Open school portal", false,
                    () -> openPortal(selectedRouteKey)));
        }
        TextView footer = new TextView(this);
        footer.setText(role == null ? "" : role.replace('_', ' '));
        footer.setTextColor(BrandTokens.BRASS_SOFT);
        footer.setTextSize(13);
        PortalUi.topMargin(footer, 20);
        column.addView(footer);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BrandTokens.NAVY);
        scroll.addView(column);
        return scroll;
    }

    private View menuRow(String label, boolean selected, final Runnable action) {
        Button row = new Button(this);
        row.setText(label);
        row.setAllCaps(false);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setTextSize(20);
        row.setTypeface(Typeface.DEFAULT_BOLD);
        row.setTextColor(BrandTokens.PAPER);
        row.setMinHeight(dp(56));
        row.setPadding(dp(16), 0, dp(16), 0);
        row.setBackground(PortalUi.rounded(
                selected ? BrandTokens.NAVY_LIGHT : BrandTokens.NAVY,
                selected ? 0xFFF4C96B : 0, 12, this));
        row.setContentDescription(label + (selected ? ", selected" : ""));
        row.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        row.setLayoutParams(params);
        return row;
    }

    private LinearLayout pageColumn() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(BrandTokens.PAPER);
        int pad = dp(20);
        column.setPadding(pad, dp(18), pad, dp(28));
        return column;
    }

    private ScrollView scroll(View child) {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BrandTokens.PAPER);
        scroll.addView(child);
        return scroll;
    }

    private TextView heading(String text) {
        TextView view = PortalUi.serifHeading(this, text, 30);
        view.setGravity(Gravity.START);
        view.setContentDescription(text);
        PortalUi.topMargin(view, 4);
        return view;
    }

    private TextView eyebrow(String text) {
        return PortalUi.eyebrow(this, text);
    }

    private TextView bodyText(String text) {
        TextView view = PortalUi.muted(this, text);
        PortalUi.topMargin(view, 8);
        return view;
    }

    private Button actionButton(String label, final Runnable action) {
        Button button = PortalUi.secondaryButton(this, label);
        if (action != null) {
            button.setOnClickListener(view -> action.run());
        }
        return button;
    }

    private Button primaryButton(String label, final Runnable action) {
        Button button = PortalUi.primaryButton(this, label);
        if (action != null) {
            button.setOnClickListener(view -> action.run());
        }
        return button;
    }

    private void showMessage(String message) {
        if (message == null || message.isEmpty()) return;
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        if (content != null) content.announceForAccessibility(message);
    }

    private static String joinMissing(List<String> missing) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < missing.size(); i++) {
            if (i > 0) out.append(i == missing.size() - 1 ? " and " : ", ");
            out.append(missing.get(i));
        }
        return out.toString();
    }

    private static String formatScore(double value) {
        if (value == Math.floor(value)) {
            return String.format(Locale.US, "%d", (long) value);
        }
        return String.format(Locale.US, "%.1f", value);
    }

    private ShellSelection loadSelection(SharedPreferences prefs) {
        ShellSelection out = new ShellSelection();
        String prefix = ShellFlags.KEY_SELECTION_PREFIX;
        out.gradeId = prefs.getString(prefix + "gradeId", null);
        out.gradeLabel = prefs.getString(prefix + "gradeLabel", null);
        out.streamId = prefs.getString(prefix + "streamId", null);
        out.streamLabel = prefs.getString(prefix + "streamLabel", null);
        out.subjectId = prefs.getString(prefix + "subjectId", null);
        out.subjectLabel = prefs.getString(prefix + "subjectLabel", null);
        out.examId = prefs.getString(prefix + "examId", null);
        out.examLabel = prefs.getString(prefix + "examLabel", null);
        out.yearId = prefs.getString(prefix + "yearId", null);
        out.yearLabel = prefs.getString(prefix + "yearLabel", null);
        out.termId = prefs.getString(prefix + "termId", null);
        out.termLabel = prefs.getString(prefix + "termLabel", null);
        out.date = prefs.getString(prefix + "date", null);
        out.learnerId = prefs.getString(prefix + "learnerId", null);
        out.learnerLabel = prefs.getString(prefix + "learnerLabel", null);
        return out;
    }

    private void persistSelection() {
        String prefix = ShellFlags.KEY_SELECTION_PREFIX;
        getSharedPreferences(ShellFlags.PREFS, MODE_PRIVATE).edit()
                .putString(prefix + "gradeId", selection.gradeId)
                .putString(prefix + "gradeLabel", selection.gradeLabel)
                .putString(prefix + "streamId", selection.streamId)
                .putString(prefix + "streamLabel", selection.streamLabel)
                .putString(prefix + "subjectId", selection.subjectId)
                .putString(prefix + "subjectLabel", selection.subjectLabel)
                .putString(prefix + "examId", selection.examId)
                .putString(prefix + "examLabel", selection.examLabel)
                .putString(prefix + "yearId", selection.yearId)
                .putString(prefix + "yearLabel", selection.yearLabel)
                .putString(prefix + "termId", selection.termId)
                .putString(prefix + "termLabel", selection.termLabel)
                .putString(prefix + "date", selection.date)
                .putString(prefix + "learnerId", selection.learnerId)
                .putString(prefix + "learnerLabel", selection.learnerLabel)
                .apply();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
